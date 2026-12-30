package com.m57.hermescontrol.notification

import android.app.Notification
import android.content.Context
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.DataScope

/**
 * Normalized notification event routed through [NotificationHub].
 */
internal data class AppNotificationEvent(
    val owner: DataScope,
    val enrollment: String,
    val sourceKey: String,
    val aliasKeys: List<String> = emptyList(),
    val kind: String,
    val channelId: String,
    val title: String,
    val body: String,
    val sessionId: String? = null,
    val foregroundTarget: ForegroundTarget,
    val replyTransport: ReplyAlertTransport? = null,
)

internal enum class NotificationHubOutcome {
    POSTED,
    DEDUPED,
    SUPPRESSED,
    UNAVAILABLE,
}

/**
 * Central notification pipeline that enforces foreground suppression, Room delivery
 * ledger deduplication, cross-transport reply coalescing, and consistent posting.
 */
internal class NotificationHub(
    private val coordinator: NotificationDeliveryCoordinator = NotificationDeliveryCoordinator.process,
    private val suppressionPolicy: ForegroundSuppressionPolicy = ForegroundSuppressionPolicy.process,
    private val coalescer: SessionReplyCoalescer = SessionReplyCoalescer.process,
) {
    suspend fun deliver(
        context: Context,
        event: AppNotificationEvent,
        isEligible: () -> Boolean = { true },
        post: (silent: Boolean) -> Boolean,
    ): NotificationHubOutcome {
        if (suppressionPolicy.shouldSuppress(event.owner, event.foregroundTarget)) {
            return NotificationHubOutcome.SUPPRESSED
        }
        val scopeId = event.owner.persistentKey("reply-notifications:${event.enrollment}")
        var coalescedSuppressed = false
        val result =
            coordinator.deliver(
                context = context,
                event =
                    NotificationEvent(
                        owner = event.owner,
                        enrollment = event.enrollment,
                        sourceKey = event.sourceKey,
                        kind = event.kind,
                        destinationKey = event.sessionId ?: event.kind,
                    ),
                isEligible = {
                    isEligible() && !suppressionPolicy.shouldSuppress(event.owner, event.foregroundTarget)
                },
                aliasKeys = event.aliasKeys,
                post = {
                    val decision =
                        if (event.replyTransport != null && !event.sessionId.isNullOrBlank()) {
                            coalescer.evaluate(
                                scopeId = scopeId,
                                sessionId = event.sessionId,
                                body = event.body,
                                transport = event.replyTransport,
                                genericPlaceholders = genericReplyTexts(context),
                            )
                        } else {
                            ReplyCoalesceDecision.ALERT
                        }
                    if (decision == ReplyCoalesceDecision.SUPPRESS) {
                        coalescedSuppressed = true
                        false
                    } else {
                        NotificationChannels.ensureChannel(context, event.channelId)
                        post(decision == ReplyCoalesceDecision.UPDATE_SILENT)
                    }
                },
            )
        return when {
            coalescedSuppressed -> NotificationHubOutcome.DEDUPED
            result == DeliveryResult.POSTED -> NotificationHubOutcome.POSTED
            result == DeliveryResult.ALREADY_OBSERVED -> NotificationHubOutcome.DEDUPED
            result == DeliveryResult.SUPPRESSED -> NotificationHubOutcome.SUPPRESSED
            else -> NotificationHubOutcome.UNAVAILABLE
        }
    }

    companion object {
        val process = NotificationHub()
    }
}

/**
 * Shared notification builder helpers so every transport tags reply cards consistently
 * for unified read-dismissal via [ReplyNotificationTracker].
 */
internal object NotificationPresenter {
    fun baseBuilder(
        context: Context,
        channelId: String,
        title: String,
        body: String,
        enrollment: String?,
        priority: Int = NotificationCompat.PRIORITY_HIGH,
        silent: Boolean = false,
    ): NotificationCompat.Builder {
        NotificationChannels.ensureChannel(context, channelId)
        return NotificationCompat
            .Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .markNotificationEnrollment(enrollment)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            // Replies of one chat share a card, so only repeated copies ([silent]) may update it quietly.
            .setOnlyAlertOnce(silent)
            .apply { if (silent) setSilent(true) }
    }

    fun attachReplyReadDismissalExtras(
        builder: NotificationCompat.Builder,
        scopeId: String,
        sessionId: String,
        body: String,
    ): NotificationCompat.Builder =
        builder.addExtras(
            Bundle().apply {
                putString(ReplyNotificationTracker.EXTRA_NOTIF_KIND, ReplyNotificationTracker.KIND_REPLY)
                putString(ReplyNotificationTracker.EXTRA_SCOPE_ID, scopeId)
                putString(ReplyNotificationTracker.EXTRA_SESSION_ID, sessionId)
                putString(ReplyNotificationTracker.EXTRA_TEXT_SNIPPET, body)
            },
        )

    fun postSharedSessionReply(
        context: Context,
        scopeId: String,
        sessionId: String,
        notification: Notification,
    ): Boolean =
        AndroidNotificationSink.post(
            context,
            sharedSessionReplyTag(scopeId, sessionId),
            ChatNotificationService.PENDING_NOTIFICATION_ID,
            notification,
        )
}
