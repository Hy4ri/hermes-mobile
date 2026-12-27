package com.m57.hermescontrol.notification.push

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NativeSessionStore
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.isGatewayAuthCookieName
import com.m57.hermescontrol.data.remote.isSessionCookieName
import com.m57.hermescontrol.data.session.ActiveSessionHolder
import com.m57.hermescontrol.notification.AndroidNotificationSink
import com.m57.hermescontrol.notification.ChatNotificationService
import com.m57.hermescontrol.notification.DeliveryResult
import com.m57.hermescontrol.notification.DetachedReplyTarget
import com.m57.hermescontrol.notification.NotificationDeliveryCoordinator
import com.m57.hermescontrol.notification.NotificationEvent
import com.m57.hermescontrol.notification.NotificationGatewayTarget
import com.m57.hermescontrol.notification.ensureChatNotificationChannel
import com.m57.hermescontrol.notification.latestAssistantMessageId
import com.m57.hermescontrol.notification.markNotificationEnrollment
import com.m57.hermescontrol.notification.replyMessageRowSourceKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.Cookie
import okhttp3.HttpUrl

internal const val CONNECTOR_PUSH_NOTIFICATION_ID = 10_002
private const val REST_RECONCILE_TIMEOUT_MS = 4_000L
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
    val serverMessageId: Int?,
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
 * 5. For `reply` notifications, reconciles the durable server `messages.id` over
 *    authenticated REST when reachable so WebSocket and Push share one ledger identity
 *    ([replyMessageRowSourceKey]) and never double-alert.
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
    private val resolveLatestAssistantMessageId: suspend (DataScope, String) -> Int? = ::fetchLatestAssistantMessageId,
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
                ?: envelope.hermes.sessionId?.takeIf { it.isNotBlank() }

        val eventId = envelope.hermes.eventId?.takeIf { it.isNotBlank() }
        val serverMessageId =
            if (kind == "reply" && sessionId != null) {
                resolveLatestAssistantMessageId(owner, sessionId)
            } else {
                null
            }

        val requestId = decrypted?.hermes?.requestId?.takeIf { it.isNotBlank() }
        val questionId = decrypted?.hermes?.questionId?.takeIf { it.isNotBlank() }
        val primarySourceKey =
            when {
                kind == "reply" && sessionId != null && serverMessageId != null -> {
                    replyMessageRowSourceKey(sessionId, serverMessageId)
                }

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

        val aliasKeys =
            buildList {
                if (eventId != null) {
                    val evKey = connectorEventSourceKey(eventId)
                    if (evKey != primarySourceKey) add(evKey)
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

        val alertPayload =
            ConnectorAlertPayload(
                owner = owner,
                enrollment = enrollment.notificationEnrollment,
                kind = kind,
                title = title,
                body = body,
                sessionId = sessionId,
                sourceKey = primarySourceKey,
                serverMessageId = serverMessageId,
            )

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
                aliasKeys = aliasKeys,
                post = { postAlert(context, alertPayload) },
            )

        val outcome =
            when (result) {
                DeliveryResult.POSTED -> ConnectorPushOutcome.POSTED
                DeliveryResult.ALREADY_OBSERVED -> ConnectorPushOutcome.DEDUPED
                DeliveryResult.SUPPRESSED -> ConnectorPushOutcome.SUPPRESSED
                DeliveryResult.UNAVAILABLE -> ConnectorPushOutcome.UNAVAILABLE
            }
        Log.d(
            TAG,
            "Push delivery: outcome=$outcome kind=$kind sessionId=$sessionId " +
                "serverMessageId=$serverMessageId primarySourceKey=$primarySourceKey aliasKeys=$aliasKeys",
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
): Boolean {
    if (!ChatNotificationService.isAppInForeground()) return false
    val currentScope = AuthManager.currentDataScope() ?: return false
    if (currentScope.connectionProfileId != owner.connectionProfileId ||
        currentScope.baseUrl.trimEnd('/') != owner.baseUrl.trimEnd('/') ||
        currentScope.activeProfileId != owner.activeProfileId
    ) {
        return false
    }
    if (sessionId.isNullOrBlank()) return true
    val activeStored =
        ActiveSessionHolder.resolveStoredSessionId(ActiveSessionHolder.activeSessionId.value)
            ?: ActiveSessionHolder.activeSessionId.value
    return activeStored != null && activeStored == sessionId
}

private suspend fun fetchLatestAssistantMessageId(
    owner: DataScope,
    sessionId: String,
): Int? =
    fetchLatestAssistantMessageId(
        owner = owner,
        sessionId = sessionId,
        currentScope = { AuthManager.currentDataScope() },
        activeApi = { ApiClient.hermesApi },
        connectionProfiles = { AuthManager.getConnectionProfiles() },
        profileToken = { AuthManager.getProfileToken(it) },
        authGeneration = { AuthManager.authGenerationFlow.value },
        snapshotCookies = { profileId, url ->
            if (CookieManager.isInitialized()) {
                CookieManager.cookieJar
                    .snapshotForRequest(profileId, url)
                    .filter { isGatewayAuthCookieName(it.name) }
            } else {
                emptyList()
            }
        },
        hasNativeSession = { profileId, baseUrl ->
            NativeSessionStore.getSession(profileId, baseUrl) != null
        },
    )

internal fun isScopeMatchingCurrentConnection(
    owner: DataScope,
    currentScope: DataScope?,
): Boolean =
    currentScope != null &&
        currentScope.connectionProfileId == owner.connectionProfileId &&
        currentScope.baseUrl.trimEnd('/') == owner.baseUrl.trimEnd('/')

internal suspend fun fetchLatestAssistantMessageId(
    owner: DataScope,
    sessionId: String,
    currentScope: () -> DataScope?,
    activeApi: () -> HermesApiService,
    connectionProfiles: () -> List<ConnectionProfile>,
    profileToken: (String) -> String?,
    authGeneration: () -> Long,
    snapshotCookies: suspend (String, HttpUrl) -> List<Cookie>,
    hasNativeSession: (String, HttpUrl) -> Boolean,
): Int? =
    withTimeoutOrNull(REST_RECONCILE_TIMEOUT_MS) {
        try {
            val active = currentScope()
            val service =
                if (isScopeMatchingCurrentConnection(owner, active)) {
                    // Reuse the live client for the selected gateway so cookie-mode
                    // refresh rotation and native session refresh behave identically
                    // to the WebSocket turn-row lookup (#2134).
                    activeApi()
                } else {
                    val endpoint = ServerEndpoint.parseForBuild(owner.baseUrl)
                    val cookieUrl = endpoint.resolve("api/sessions")
                    val cookies = snapshotCookies(owner.connectionProfileId, cookieUrl)
                    val profile = connectionProfiles().firstOrNull { it.id == owner.connectionProfileId }
                    val gated =
                        when (profile?.wsAuthParam) {
                            "ticket" -> {
                                true
                            }

                            "token" -> {
                                false
                            }

                            else -> {
                                hasNativeSession(owner.connectionProfileId, endpoint.baseUrl) ||
                                    cookies.any { isSessionCookieName(it.name) }
                            }
                        }
                    // Gated dashboards reject any Authorization: Bearer header with 401
                    // (issue #470 / #2134), and createScopedService only attaches
                    // nativeLineage when token is null/blank.
                    val token =
                        if (gated) {
                            null
                        } else {
                            profileToken(owner.connectionProfileId)?.takeIf { it.isNotBlank() }
                        }
                    val scopedOwner = owner.copy(inMemoryAuthGeneration = authGeneration())
                    ApiClient.createScopedService(
                        scope = scopedOwner,
                        token = token,
                        cookies = cookies,
                        requestTimeoutMs = REST_RECONCILE_TIMEOUT_MS,
                        authenticator = Authenticator.NONE,
                    )
                }
            val response =
                service.getSessionMessages(
                    sessionId = sessionId,
                    limit = 10,
                    offset = 0,
                    order = "latest",
                    includeCompacted = true,
                    profile = owner.activeProfileId,
                )
            if (!response.isSuccessful) {
                Log.d(TAG, "Push REST reconcile HTTP ${response.code()} for sessionId=$sessionId")
                return@withTimeoutOrNull null
            }
            latestAssistantMessageId(response.body()?.messages)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

private fun postConnectorPushNotification(
    context: Context,
    alert: ConnectorAlertPayload,
): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    ensureChatNotificationChannel(context, manager)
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

    val contentIntent =
        alert.sessionId?.let { sid ->
            val target =
                DetachedReplyTarget(
                    NotificationGatewayTarget(
                        profileId = alert.owner.connectionProfileId,
                        baseUrl = alert.owner.baseUrl,
                        activeProfileId = alert.owner.activeProfileId,
                        enrollment = alert.enrollment,
                    ),
                    sid,
                )
            PendingIntent.getActivity(
                context,
                0,
                target.notificationIntent(context),
                PendingIntent.FLAG_IMMUTABLE,
            )
        }

    val notification =
        NotificationCompat
            .Builder(context, ChatNotificationService.CHAT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .apply {
                if (subText != null) setSubText(subText)
                if (contentIntent != null) setContentIntent(contentIntent)
            }.markNotificationEnrollment(alert.enrollment)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()

    val tag = alert.owner.persistentKey("connector:${alert.enrollment}:${alert.sourceKey}")
    return AndroidNotificationSink.post(
        context = context,
        tag = tag,
        id = CONNECTOR_PUSH_NOTIFICATION_ID,
        notification = notification,
    )
}
