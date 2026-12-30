package com.m57.hermescontrol.notification.push

import android.app.PendingIntent
import android.content.Context
import android.util.Log
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.notification.AndroidNotificationSink
import com.m57.hermescontrol.notification.ChatNotificationService
import com.m57.hermescontrol.notification.DeliveryResult
import com.m57.hermescontrol.notification.ForegroundSuppressionPolicy
import com.m57.hermescontrol.notification.ForegroundTarget
import com.m57.hermescontrol.notification.NotificationChannels
import com.m57.hermescontrol.notification.NotificationDeliveryCoordinator
import com.m57.hermescontrol.notification.NotificationDestination
import com.m57.hermescontrol.notification.NotificationEvent
import com.m57.hermescontrol.notification.NotificationGatewayTarget
import com.m57.hermescontrol.notification.NotificationPresenter
import com.m57.hermescontrol.notification.ReplyAlertTransport
import com.m57.hermescontrol.notification.ReplyCoalesceDecision
import com.m57.hermescontrol.notification.SessionReplyCoalescer
import com.m57.hermescontrol.notification.genericReplyTexts
import com.m57.hermescontrol.notification.markNotificationEnrollment
import com.m57.hermescontrol.notification.replyNotificationScopeId
import com.m57.hermescontrol.notification.sharedSessionReplyTag
import kotlinx.serialization.json.Json

internal const val CONNECTOR_PUSH_NOTIFICATION_ID = 10_002
private const val TAG = "ConnectorPushDelivery"

internal fun connectorEventSourceKey(eventId: String): String = "connector-event:$eventId"

internal data class ConnectorAlertPayload(
    val owner: DataScope,
    val enrollment: String,
    val kind: String,
    val title: String,
    val body: String,
    val sessionId: String?,
    val sourceKey: String,
    val silent: Boolean = false,
)

internal enum class ConnectorPushOutcome {
    POSTED,
    DEDUPED,
    SUPPRESSED,
    DROPPED_UNPAIRED,
    DROPPED_STALE_ENROLLMENT,
    DROPPED_CRYPTO_ERROR,
    DROPPED_PROFILE_MISMATCH,
    DROPPED_MALFORMED,
    UNAVAILABLE,
}

/**
 * Processes incoming `hermes-mobile-app-connector` push deliveries:
 * 1. Resolves the paired [ConnectorPushEnrollment] by UnifiedPush instance.
 * 2. Verifies the gateway, profile, and local notification enrollment are still valid
 *    (rejecting stale deliveries after logout, unpair, profile delete, or token rotation).
 * 3. Decrypts the AES-256-GCM sealed preview (failing closed on tamper/key mismatch).
 * 4. Validates cross-profile binding (`sealed.hermes.profile` == paired profile).
 * 5. Posts locally with zero network I/O (beating Doze and UnifiedPush unbind timers),
 *    coalescing `reply` alerts onto the shared per-session notification slot via
 *    [SessionReplyCoalescer] so WebSocket and Push never double-buzz or stack cards.
 * 6. Routes the alert through [NotificationDeliveryCoordinator] with a tap intent that
 *    validates gateway, profile, enrollment, and [com.m57.hermescontrol.profilelock.ProfileLock].
 */
internal class ConnectorPushDeliveryHandler(
    private val storeProvider: (Context) -> ConnectorPushStore? = ConnectorPushStore::getInstance,
    private val coordinator: NotificationDeliveryCoordinator = NotificationDeliveryCoordinator.process,
    private val currentEnrollment: (DataScope) -> String? = AuthManager::notificationEnrollment,
    private val isConnectionValid: (ConnectorPushEnrollment) -> Boolean = ::defaultConnectionValid,
    private val isReplyAlertsEnabled: () -> Boolean = AuthManager::isNotifySessionCompletions,
    private val isSubagentReplyAlertsEnabled: () -> Boolean = AuthManager::isNotifySubagentCompletions,
    private val isViewingSessionInForeground: (DataScope, String?) -> Boolean = ::defaultViewingForeground,
    private val coalescer: SessionReplyCoalescer = SessionReplyCoalescer.process,
    private val postAlert: (Context, ConnectorAlertPayload) -> Boolean = ::postConnectorPushNotification,
) {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    suspend fun handleIncoming(
        context: Context,
        unifiedPushInstance: String,
        rawPayload: ByteArray,
    ): ConnectorPushOutcome {
        val store = storeProvider(context) ?: return ConnectorPushOutcome.UNAVAILABLE
        val enrollment =
            store.findByUnifiedPushInstance(unifiedPushInstance)
                ?: return ConnectorPushOutcome.DROPPED_UNPAIRED

        val owner =
            DataScope(
                connectionProfileId = enrollment.connectionProfileId,
                baseUrl = enrollment.baseUrl,
                activeProfileId = enrollment.activeProfileId,
            )

        if (!isEnrollmentCurrent(owner, enrollment)) {
            return ConnectorPushOutcome.DROPPED_STALE_ENROLLMENT
        }

        val rawText = rawPayload.toString(Charsets.UTF_8).trim()
        if (rawText.isEmpty()) return ConnectorPushOutcome.DROPPED_MALFORMED

        val envelope =
            try {
                json.decodeFromString(ConnectorPushEnvelope.serializer(), rawText)
            } catch (_: Exception) {
                return ConnectorPushOutcome.DROPPED_MALFORMED
            }

        val sealed = envelope.hermes.sealed
        val decrypted: SealedConnectorPreview? =
            if (sealed != null) {
                ConnectorPreviewCrypto.decryptSealedPreview(
                    sealed = sealed,
                    previewKeyBase64 = enrollment.previewKeyBase64,
                    installId = enrollment.installId,
                ) ?: return ConnectorPushOutcome.DROPPED_CRYPTO_ERROR
            } else if (envelope.hermes.privatePreviewUnavailable) {
                null
            } else {
                // Never accept unencrypted plaintext payloads unless the connector explicitly
                // flagged private_preview_unavailable (content-free alert).
                return ConnectorPushOutcome.DROPPED_CRYPTO_ERROR
            }

        // Cross-profile guard: reject if the encrypted routing metadata targets another profile.
        val payloadProfile = decrypted?.hermes?.profile?.takeIf { it.isNotBlank() }
        if (payloadProfile != null && payloadProfile != enrollment.activeProfileId) {
            return ConnectorPushOutcome.DROPPED_PROFILE_MISMATCH
        }

        val rawKind = decrypted?.hermes?.kind?.takeIf { it.isNotBlank() } ?: envelope.kind
        val isReply = envelope.kind == "reply" || rawKind == "reply" || rawKind == "agent_end"
        val kind = if (isReply) "reply" else rawKind
        val isSubagent =
            envelope.hermes.isSubagent ||
                envelope.hermes.source
                    ?.trim()
                    .equals("subagent", ignoreCase = true) ||
                decrypted
                    ?.hermes
                    ?.source
                    ?.trim()
                    .equals("subagent", ignoreCase = true)
        if (!isAlertAllowedForReply(isReply = isReply, isSubagent = isSubagent)) {
            return ConnectorPushOutcome.SUPPRESSED
        }

        val sessionId =
            decrypted?.hermes?.sessionId?.takeIf { it.isNotBlank() }
                ?: decrypted?.hermes?.sessionKey?.takeIf { it.isNotBlank() }
                ?: envelope.hermes.sessionId?.takeIf { it.isNotBlank() }

        val eventId = envelope.hermes.eventId?.takeIf { it.isNotBlank() }
        val requestId = decrypted?.hermes?.requestId?.takeIf { it.isNotBlank() }
        val questionId = decrypted?.hermes?.questionId?.takeIf { it.isNotBlank() }
        val primarySourceKey =
            when {
                eventId != null -> {
                    connectorEventSourceKey(eventId)
                }

                requestId != null -> {
                    "connector-req:$kind:$requestId"
                }

                questionId != null -> {
                    "connector-q:$kind:$questionId"
                }

                else -> {
                    return ConnectorPushOutcome.DROPPED_MALFORMED
                }
            }

        if (isViewingSessionInForeground(owner, sessionId)) {
            return ConnectorPushOutcome.SUPPRESSED
        }

        val title =
            decrypted?.title?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.app_name)
        val body =
            decrypted?.body?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.notif_new_message)

        val scopeId = owner.persistentKey("reply-notifications:${enrollment.notificationEnrollment}")
        var coalescedSuppressed = false

        val result =
            coordinator.deliver(
                context = context,
                event =
                    NotificationEvent(
                        owner = owner,
                        enrollment = enrollment.notificationEnrollment,
                        sourceKey = primarySourceKey,
                        kind = kind,
                        destinationKey = sessionId ?: kind,
                    ),
                isEligible = {
                    isEnrollmentCurrent(owner, enrollment) &&
                        isAlertAllowedForReply(isReply = isReply, isSubagent = isSubagent) &&
                        !isViewingSessionInForeground(owner, sessionId)
                },
                post = {
                    val decision =
                        if (isReply && !sessionId.isNullOrBlank()) {
                            coalescer.evaluate(
                                scopeId = scopeId,
                                sessionId = sessionId,
                                body = body,
                                transport = ReplyAlertTransport.PUSH,
                                genericPlaceholders = genericReplyTexts(context),
                            )
                        } else {
                            ReplyCoalesceDecision.ALERT
                        }
                    if (decision == ReplyCoalesceDecision.SUPPRESS) {
                        coalescedSuppressed = true
                        false
                    } else {
                        val alertPayload =
                            ConnectorAlertPayload(
                                owner = owner,
                                enrollment = enrollment.notificationEnrollment,
                                kind = kind,
                                title = title,
                                body = body,
                                sessionId = sessionId,
                                sourceKey = primarySourceKey,
                                silent = decision == ReplyCoalesceDecision.UPDATE_SILENT,
                            )
                        postAlert(context, alertPayload)
                    }
                },
            )

        val outcome =
            when {
                coalescedSuppressed -> ConnectorPushOutcome.DEDUPED
                result == DeliveryResult.POSTED -> ConnectorPushOutcome.POSTED
                result == DeliveryResult.ALREADY_OBSERVED -> ConnectorPushOutcome.DEDUPED
                result == DeliveryResult.SUPPRESSED -> ConnectorPushOutcome.SUPPRESSED
                else -> ConnectorPushOutcome.UNAVAILABLE
            }
        Log.d(
            TAG,
            "Push delivery: outcome=$outcome kind=$kind sessionId=$sessionId " +
                "primarySourceKey=$primarySourceKey",
        )
        return outcome
    }

    private fun isAlertAllowedForReply(
        isReply: Boolean,
        isSubagent: Boolean,
    ): Boolean {
        if (!isReply) return true
        if (!isReplyAlertsEnabled()) return false
        if (isSubagent && !isSubagentReplyAlertsEnabled()) return false
        return true
    }

    private fun isEnrollmentCurrent(
        owner: DataScope,
        enrollment: ConnectorPushEnrollment,
    ): Boolean =
        currentEnrollment(owner) == enrollment.notificationEnrollment &&
            isConnectionValid(enrollment)
}

private fun defaultConnectionValid(enrollment: ConnectorPushEnrollment): Boolean {
    val profile =
        AuthManager
            .getConnectionProfiles()
            .firstOrNull { it.id == enrollment.connectionProfileId }
            ?: return false
    if (profile.baseUrl?.trimEnd('/') != enrollment.baseUrl.trimEnd('/')) return false
    return !AuthManager.getProfileToken(profile.id).isNullOrBlank()
}

private fun defaultViewingForeground(
    owner: DataScope,
    sessionId: String?,
): Boolean = ForegroundSuppressionPolicy.process.shouldSuppress(owner, ForegroundTarget.ChatSession(sessionId))

private fun postConnectorPushNotification(
    context: Context,
    alert: ConnectorAlertPayload,
): Boolean {
    val channelId = NotificationChannels.channelForPushKind(alert.kind)
    NotificationChannels.ensureChannel(context, channelId)
    val gatewayLabel =
        AuthManager
            .getConnectionProfiles()
            .firstOrNull { it.id == alert.owner.connectionProfileId }
            ?.name
            ?.lineSequence()
            ?.firstOrNull()
            ?.take(80)
    val subText =
        buildString {
            if (!gatewayLabel.isNullOrBlank()) append(gatewayLabel)
            if (alert.owner.activeProfileId != AuthManager.DEFAULT_PROFILE_ID) {
                if (isNotEmpty()) append(" · ")
                append(alert.owner.activeProfileId)
            }
        }.takeIf { it.isNotBlank() }

    val gateway =
        NotificationGatewayTarget(
            profileId = alert.owner.connectionProfileId,
            baseUrl = alert.owner.baseUrl,
            activeProfileId = alert.owner.activeProfileId,
            enrollment = alert.enrollment,
        )
    val destination =
        when (alert.kind.trim().lowercase()) {
            "cron" -> NotificationDestination.Cron(gateway)
            else -> NotificationDestination.Chat(gateway, alert.sessionId)
        }
    val contentIntent =
        PendingIntent.getActivity(
            context,
            0,
            destination.toIntent(context),
            PendingIntent.FLAG_IMMUTABLE,
        )

    val replySessionId = alert.sessionId?.takeIf { alert.kind == "reply" && it.isNotBlank() }
    val scopeId = replyNotificationScopeId(alert.owner)
    val builder =
        NotificationPresenter
            .baseBuilder(
                context = context,
                channelId = channelId,
                title = alert.title,
                body = alert.body,
                enrollment = alert.enrollment,
                silent = alert.silent,
            ).apply {
                if (subText != null) setSubText(subText)
                setContentIntent(contentIntent)
                if (replySessionId != null) {
                    NotificationPresenter.attachReplyReadDismissalExtras(
                        builder = this,
                        scopeId = scopeId,
                        sessionId = replySessionId,
                        body = alert.body,
                    )
                }
            }
    val notification = builder.build()

    val tag =
        if (replySessionId != null) {
            sharedSessionReplyTag(scopeId, replySessionId)
        } else {
            alert.owner.persistentKey("connector:${alert.enrollment}:${alert.sourceKey}")
        }
    val id =
        if (replySessionId != null) {
            ChatNotificationService.PENDING_NOTIFICATION_ID
        } else {
            CONNECTOR_PUSH_NOTIFICATION_ID
        }
    return AndroidNotificationSink.post(
        context = context,
        tag = tag,
        id = id,
        notification = notification,
    )
}
