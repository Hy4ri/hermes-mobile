package com.m57.hermescontrol.notification

import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AppLockStore
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.session.ActiveSessionHolder
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.DESKTOP_SESSION_SOURCE
import com.m57.hermescontrol.data.ws.contract.PromptSubmitParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionResumeParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

open class NotificationReplyReceiver : BroadcastReceiver() {
    companion object {
        const val KEY_TEXT_REPLY = "key_text_reply"
        const val EXTRA_SESSION_ID = "extra_session_id"
        private const val REPLY_TIMEOUT_MS = 5_000L

        /** Overall deadline for persisting and submitting one notification reply. */
        private const val PERSISTENCE_TIMEOUT_MS = 5_000L

        /**
         * Turn-boundary read budget inside the reply deadline. Deliberately tight:
         * the probe sits on the reply path, so a slow or unreachable gateway must
         * cost the user's reply only a sliver of its 5s deadline.
         */
        private const val BOUNDARY_TIMEOUT_MS = 250L
    }

    // Reusable scope for async reply processing — avoids creating a new
    // unmanaged CoroutineScope per broadcast fire. (PERF-15)
    private val replyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Test-friendly wrapper for [BroadcastReceiver.goAsync] which is `final`
     * (Java) and cannot be mocked or overridden directly. Tests override this
     * via anonymous subclass to inject a fake [PendingResult].
     */
    internal open fun goAsyncCompat(): BroadcastReceiver.PendingResult = goAsync()

    /** Overridable so tests can prove the timeout path without waiting 5s. */
    internal open val persistenceTimeoutMs: Long get() = PERSISTENCE_TIMEOUT_MS

    /**
     * Test-friendly wrapper for notification creation. Override in tests to
     * avoid [NotificationCompat.Builder.build()] calling Android framework
     * methods that throw "not mocked" in unit tests.
     */
    internal open fun buildReplyNotification(context: Context): Notification =
        NotificationCompat
            .Builder(context, ChatNotificationService.CHAT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(AgentDisplayName.current.value)
            .setContentText("Replied")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addExtras(
                android.os.Bundle().apply {
                    putString(ReplyNotificationTracker.EXTRA_NOTIF_KIND, ReplyNotificationTracker.KIND_REPLIED)
                },
            ).build()

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        // #1604: block stale RemoteInput actions too; UI authorization is never a background send lease.
        if (AppLockStore.blocksNotificationReplies(context)) return
        val remoteInput = RemoteInput.getResultsFromIntent(intent)
        val replyText = remoteInput?.getCharSequence(KEY_TEXT_REPLY)?.toString()
        if (!replyText.isNullOrBlank()) {
            val action =
                ReplyNotificationActions.process.claim(intent.dataString, AuthManager.currentDataScope()) ?: return
            val sessionId = action.sessionId
            val owner = action.owner
            val socketGeneration = HermesWsClient.connectionGeneration

            fun stillCurrent() =
                AuthManager.currentDataScope() == owner && HermesWsClient.connectionGeneration == socketGeneration
            val pendingResult = goAsyncCompat()
            replyScope.launch {
                try {
                    withTimeout(persistenceTimeoutMs) {
                        withContext(Dispatchers.IO) {
                            if (!stillCurrent()) return@withContext
                            val db =
                                com.m57.hermescontrol.data.local.HermesDatabase
                                    .get(context)
                            val dao = db.chatMessageDao()
                            if (!dao.sessionExists(sessionId)) {
                                android.util.Log.w(
                                    "NotificationReply",
                                    "Ignoring reply for unknown session: $sessionId",
                                )
                                return@withContext
                            }

                            // Mobile-originated follow-up turn: arm its durable
                            // boundary BEFORE prompt.submit. Budgeted tighter
                            // than the chat composer's — this receiver has its
                            // own 5s deadline and a failed capture must only
                            // make the reply uncorrelatable, never lose it.
                            captureTurnBoundary(
                                scopeId = correlationScopeId(),
                                sessionId = sessionId,
                                timeoutMs = BOUNDARY_TIMEOUT_MS,
                            )

                            if (AppLockStore.blocksNotificationReplies(context)) return@withContext
                            val runtimeSessionId =
                                ActiveSessionHolder.resolveRuntimeSessionId(sessionId)
                                    ?: resumeSession(sessionId, owner, socketGeneration)
                            if (AppLockStore.blocksNotificationReplies(context)) return@withContext
                            HermesWsClient.callOnSocket(
                                method = RpcMethods.PROMPT_SUBMIT,
                                params = PromptSubmitParams(sessionId = runtimeSessionId, text = replyText),
                                expectedOwner = owner,
                                expectedGeneration = socketGeneration,
                                timeoutMs = REPLY_TIMEOUT_MS,
                            )
                            if (!stillCurrent()) return@withContext

                            val entity =
                                com.m57.hermescontrol.data.local.ChatMessageEntity(
                                    id =
                                        java.util.UUID
                                            .randomUUID()
                                            .toString(),
                                    sessionId = sessionId,
                                    role = "USER",
                                    content = replyText,
                                    timestamp = System.currentTimeMillis(),
                                )
                            dao.upsert(entity)

                            if (!stillCurrent()) return@withContext
                            val repliedNotification = buildReplyNotification(context)
                            ReplyNotificationTracker.postRepliedNotification(
                                context,
                                repliedNotification,
                                owner.inMemoryKey("reply-notifications"),
                                sessionId,
                            )

                            // The follow-up turn is now pending — keep the
                            // foreground service alive if it retired after the
                            // previous reply completed, so the next
                            // MessageComplete still notifies while backgrounded
                            // (issue #794). No-op when the app is foreground.
                            if (!NotificationHelper.isAppInForeground()) {
                                NotificationHelper.start(context)
                            }
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("NotificationReply", "Failed to process reply", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    private suspend fun resumeSession(
        storedSessionId: String,
        owner: DataScope,
        socketGeneration: Int,
    ): String {
        val profile = owner.activeProfileId.takeUnless { it == AuthManager.DEFAULT_PROFILE_ID }
        val params =
            SessionResumeParams(
                sessionId = storedSessionId,
                source = DESKTOP_SESSION_SOURCE,
                omitMessages = true,
                profile = profile,
            )
        val result =
            HermesWsClient.callOnSocket(
                method = RpcMethods.SESSION_RESUME,
                params = params,
                expectedOwner = owner,
                expectedGeneration = socketGeneration,
                timeoutMs = REPLY_TIMEOUT_MS,
            )
        val runtimeSessionId =
            result.sessionId?.takeIf { it.isNotBlank() }
                ?: error("Resume returned no runtime session id")
        check(AuthManager.currentDataScope() == owner && HermesWsClient.connectionGeneration == socketGeneration)
        ActiveSessionHolder.set(runtimeSessionId, storedSessionId)
        return runtimeSessionId
    }
}
