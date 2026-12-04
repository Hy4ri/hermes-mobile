package com.m57.hermescontrol.notification

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.annotation.VisibleForTesting
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

data class ReplyNotificationTarget(
    val scopeId: String,
    val sessionId: String,
    val completionId: String,
    val generation: Long,
    val textSnippet: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    /**
     * Durable REST `messages.id` of the row this reply produced. Resolved by
     * [TurnCorrelationTracker] from the boundary armed before the prompt was
     * submitted — never taken from the completion event, text, or a clock. Null
     * means the turn could not be correlated, and then hydration must not touch
     * this notification at all (fail closed).
     */
    val serverMessageId: Int? = null,
) {
    fun matches(
        candidateScopeId: String?,
        candidateSessionId: String?,
        candidateCompletionId: String?,
    ): Boolean {
        if (scopeId.isNotBlank() && scopeId != candidateScopeId) {
            return false
        }
        if (candidateSessionId.isNullOrBlank() || sessionId != candidateSessionId) {
            return false
        }
        if (candidateCompletionId.isNullOrBlank() || completionId.isBlank()) {
            return false
        }
        return candidateCompletionId == completionId
    }
}

internal data class ActiveReplyInfo(
    val id: Int,
    val kind: String?,
    val scopeId: String?,
    val sessionId: String?,
    val completionId: String?,
    val textSnippet: String?,
    val generation: Long,
    val timestamp: Long,
    val serverMessageId: Int? = null,
    val tag: String? = null,
)

object ReplyNotificationTracker {
    const val EXTRA_NOTIF_KIND = "hermes_notif_kind"
    const val EXTRA_SCOPE_ID = "hermes_scope_id"
    const val EXTRA_SESSION_ID = "hermes_session_id"
    const val EXTRA_COMPLETION_ID = "hermes_completion_id"
    const val EXTRA_TEXT_SNIPPET = "hermes_text_snippet"
    const val EXTRA_GENERATION = "hermes_generation"
    const val EXTRA_SERVER_MESSAGE_ID = "hermes_server_message_id"

    const val KIND_REPLY = "reply"
    const val KIND_ACTION = "action"
    const val KIND_REPLIED = "replied"

    private data class Key(
        val scope: String,
        val session: String,
    ) {
        val tag: String get() = "chat-reply:${scope.length}:$scope:$session"
    }

    private val generationCounter = AtomicLong(System.currentTimeMillis())
    private val targets = mutableMapOf<Key, ReplyNotificationTarget>()
    private var ignoreThrough = 0L

    @VisibleForTesting
    internal var activeNotificationProvider: ((Context) -> ActiveReplyInfo?)? = null

    private fun activeNotifications(context: Context): List<ActiveReplyInfo> {
        activeNotificationProvider?.let { return listOfNotNull(it(context)) }
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return emptyList()
        return runCatching {
            manager.activeNotifications
                .orEmpty()
                .filter {
                    it.id == ChatNotificationService.PENDING_NOTIFICATION_ID
                }.map { sbn ->
                    val extras = sbn.notification?.extras
                    ActiveReplyInfo(
                        id = sbn.id,
                        kind = extras?.getString(EXTRA_NOTIF_KIND),
                        scopeId = extras?.getString(EXTRA_SCOPE_ID),
                        sessionId = extras?.getString(EXTRA_SESSION_ID),
                        completionId = extras?.getString(EXTRA_COMPLETION_ID),
                        textSnippet = extras?.getString(EXTRA_TEXT_SNIPPET),
                        generation = extras?.getLong(EXTRA_GENERATION, 0L) ?: 0L,
                        timestamp = sbn.postTime,
                        serverMessageId = extras?.getInt(EXTRA_SERVER_MESSAGE_ID, -1)?.takeIf { it >= 0 },
                        tag = sbn.tag,
                    )
                }
        }.getOrDefault(emptyList())
    }

    fun nextGeneration(): Long = generationCounter.incrementAndGet()

    @Synchronized
    fun registerPendingReply(
        scopeId: String,
        sessionId: String,
        completionId: String,
        textSnippet: String,
        timestamp: Long = System.currentTimeMillis(),
        serverMessageId: Int? = null,
    ): Long =
        nextGeneration().also {
            onReplyNotificationPosted(scopeId, sessionId, completionId, textSnippet, it, timestamp, serverMessageId)
        }

    @Synchronized
    fun postReplyNotification(
        context: Context,
        notification: Notification,
        generation: Long,
    ): Boolean {
        val key = targets.entries.firstOrNull { it.value.generation == generation }?.key ?: return false
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        manager.notify(key.tag, ChatNotificationService.PENDING_NOTIFICATION_ID, notification)
        return true
    }

    @Synchronized
    fun postActionNotification(
        context: Context,
        notification: Notification,
        scopeId: String? = null,
        sessionId: String? = null,
    ): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        if (scopeId != null && !sessionId.isNullOrBlank()) {
            val key = Key(scopeId, sessionId)
            nextGeneration()
            targets.remove(key)
            manager.notify(key.tag, ChatNotificationService.PENDING_NOTIFICATION_ID, notification)
        } else {
            manager.notify(ChatNotificationService.PENDING_NOTIFICATION_ID, notification)
        }
        return true
    }

    fun postRepliedNotification(
        context: Context,
        notification: Notification,
        scopeId: String? = null,
        sessionId: String? = null,
    ): Boolean = postActionNotification(context, notification, scopeId, sessionId)

    @Synchronized
    fun onReplyNotificationPosted(
        scopeId: String,
        sessionId: String,
        completionId: String,
        textSnippet: String,
        generation: Long,
        timestamp: Long = System.currentTimeMillis(),
        serverMessageId: Int? = null,
    ) {
        val key = Key(scopeId, sessionId)
        if (generation <= ignoreThrough || (targets[key]?.generation ?: 0) > generation) return
        generationCounter.updateAndGet { maxOf(it, generation) }
        targets[key] =
            ReplyNotificationTarget(
                scopeId,
                sessionId,
                completionId,
                generation,
                textSnippet,
                timestamp,
                serverMessageId,
            )
    }

    @VisibleForTesting
    @Synchronized
    fun onNonReplyNotificationPosted() {
        ignoreThrough = nextGeneration()
        targets.clear()
    }

    @Synchronized
    fun getActiveTarget(context: Context? = null): ReplyNotificationTarget? =
        targets.values.maxByOrNull { it.generation } ?: context?.let { ctx ->
            activeNotifications(ctx).mapNotNull { it.toTarget() }.maxByOrNull { it.generation }
        }

    @Synchronized
    fun getTarget(
        context: Context,
        scopeId: String?,
        sessionId: String,
    ): ReplyNotificationTarget? {
        val scope = scopeId ?: return null
        return targets[Key(scope, sessionId)] ?: activeNotifications(context)
            .firstOrNull { it.scopeId == scope && it.sessionId == sessionId }
            ?.toTarget()
    }

    @Synchronized
    fun onMessageVisible(
        context: Context,
        scopeId: String?,
        sessionId: String?,
        completionId: String?,
    ): Boolean {
        if (sessionId.isNullOrBlank()) return false
        val target = getTarget(context, scopeId, sessionId) ?: return false
        return target.matches(scopeId, sessionId, completionId) && cancel(context, target)
    }

    @VisibleForTesting
    @Synchronized
    fun cancelReplyNotification(
        context: Context,
        expectedGeneration: Long,
    ): Boolean {
        val target = getActiveTarget(context)?.takeIf { it.generation == expectedGeneration } ?: return false
        return cancel(context, target)
    }

    private fun cancel(
        context: Context,
        target: ReplyNotificationTarget,
    ): Boolean {
        val key = Key(target.scopeId, target.sessionId)
        val active =
            activeNotifications(context).firstOrNull {
                it.tag == key.tag || (it.tag == null && it.scopeId == key.scope && it.sessionId == key.session)
            }
        if (active != null && (active.kind != KIND_REPLY || active.generation != target.generation)) return false
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        if (active != null && active.tag == null) {
            manager.cancel(ChatNotificationService.PENDING_NOTIFICATION_ID)
        } else {
            manager.cancel(key.tag, ChatNotificationService.PENDING_NOTIFICATION_ID)
        }
        targets.remove(key)
        return true
    }

    private fun ActiveReplyInfo.toTarget(): ReplyNotificationTarget? {
        if (kind != KIND_REPLY || generation <= ignoreThrough || sessionId.isNullOrBlank() ||
            scopeId.isNullOrBlank()
        ) {
            return null
        }
        generationCounter.updateAndGet { maxOf(it, generation) }
        return ReplyNotificationTarget(
            scopeId,
            sessionId,
            completionId.orEmpty(),
            generation,
            textSnippet.orEmpty(),
            timestamp,
            serverMessageId,
        )
    }

    @VisibleForTesting
    @Synchronized
    fun resetForTest() {
        targets.clear()
        ignoreThrough = 0L
        generationCounter.set(0L)
        activeNotificationProvider = null
    }

    @VisibleForTesting
    @Synchronized
    fun setTargetForTest(target: ReplyNotificationTarget?) {
        targets.clear()
        if (target != null) targets[Key(target.scopeId, target.sessionId)] = target
    }
}

private val notificationProcessNonce = UUID.randomUUID().toString()

internal fun replyNotificationScopeId(): String? = AuthManager.currentDataScope()?.let(::replyNotificationScopeId)

internal fun replyNotificationScopeId(owner: DataScope): String =
    AuthManager.notificationEnrollment(owner)?.let { owner.persistentKey("reply-notifications:$it") }
        ?: owner.inMemoryKey("reply-notifications:$notificationProcessNonce")
