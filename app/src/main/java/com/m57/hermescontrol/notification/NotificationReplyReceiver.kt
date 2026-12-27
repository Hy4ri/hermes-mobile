package com.m57.hermescontrol.notification

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AppLockStore
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.ComposerDraftKey
import com.m57.hermescontrol.data.local.ComposerDraftStore
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.session.ActiveSessionHolder
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.DESKTOP_SESSION_SOURCE
import com.m57.hermescontrol.data.ws.contract.PromptSubmitParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionResumeParams
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

open class NotificationReplyReceiver : BroadcastReceiver() {
    companion object {
        const val KEY_TEXT_REPLY = "key_text_reply"
        const val EXTRA_SESSION_ID = "extra_session_id"
        private const val REPLY_TIMEOUT_MS = 5_000L

        /** Overall deadline for persisting and submitting one notification reply. */
        private const val PERSISTENCE_TIMEOUT_MS = 8_000L

        /** Bounded reconnect budget when the background socket closed after FGS retirement. */
        private const val RECONNECT_TIMEOUT_MS = 3_500L

        /** Bounded draft-save budget on reply failure so pendingResult.finish() always runs. */
        private const val DRAFT_SAVE_TIMEOUT_MS = 2_000L

        /**
         * Turn-boundary read budget inside the reply deadline. Deliberately tight:
         * the probe sits on the reply path, so a slow or unreachable gateway must
         * cost the user's reply only a sliver of its deadline.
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

    /** Overridable so tests can prove the timeout path without waiting 8s. */
    internal open val persistenceTimeoutMs: Long get() = PERSISTENCE_TIMEOUT_MS

    /**
     * Awaits [AuthManager] initialization on cold-start broadcasts. Overridable in tests
     * where [AuthManager] is mocked without running real `init()`.
     */
    internal open suspend fun awaitAuthReady() {
        val state = AuthManager.initializationState
        if (state.value != AuthManager.InitializationState.Ready) {
            state.first { it == AuthManager.InitializationState.Ready }
        }
    }

    /**
     * Ensures a live WebSocket connection exists for [owner], attempting a bounded
     * reconnect when the socket closed after idle foreground-service retirement.
     */
    internal open suspend fun ensureSocketConnected(owner: DataScope): Boolean {
        if (HermesWsClient.isConnected) return AuthManager.currentDataScope() == owner
        if (AuthManager.currentDataScope() != owner) return false
        HermesWsClient.connect()
        val terminal =
            withTimeoutOrNull(RECONNECT_TIMEOUT_MS) {
                HermesWsClient.connectionStatus.first {
                    it == ConnectionStatus.CONNECTED || it == ConnectionStatus.AUTH_EXPIRED
                }
            }
        return terminal == ConnectionStatus.CONNECTED && AuthManager.currentDataScope() == owner
    }

    /** Saves unsent reply text so user input is never silently dropped on failure. */
    internal open suspend fun saveFailedReplyDraft(
        context: Context,
        owner: DataScope,
        sessionId: String,
        replyText: String,
    ) {
        runCatching {
            ComposerDraftStore.get(context).save(ComposerDraftKey(owner, sessionId), replyText).await()
        }
    }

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

    internal open fun buildReplyFailedNotification(
        context: Context,
        owner: DataScope,
        sessionId: String,
    ): Notification {
        val scopeId = replyNotificationScopeId(owner)
        val openIntent =
            Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_SCOPED_CHAT_FROM_NOTIFICATION
                data = android.net.Uri.parse("hermes-chat://open/" + java.util.UUID.randomUUID())
                putExtra(ReplyNotificationTracker.EXTRA_SCOPE_ID, scopeId)
                putExtra(EXTRA_SESSION_ID, sessionId)
                component = ComponentName(context, MainActivity::class.java)
                setPackage(context.packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        val contentIntent =
            PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
            )
        return NotificationCompat
            .Builder(context, ChatNotificationService.CHAT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(AgentDisplayName.current.value)
            .setContentText(context.getString(R.string.notif_reply_failed_draft_saved))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .markNotificationEnrollment(AuthManager.notificationEnrollment(owner))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .addExtras(
                android.os.Bundle().apply {
                    putString(ReplyNotificationTracker.EXTRA_NOTIF_KIND, ReplyNotificationTracker.KIND_ACTION)
                },
            ).build()
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        // #1604: block stale RemoteInput actions too; UI authorization is never a background send lease.
        if (AppLockStore.blocksNotificationReplies(context)) return
        val remoteInput = RemoteInput.getResultsFromIntent(intent)
        val replyText = remoteInput?.getCharSequence(KEY_TEXT_REPLY)?.toString()
        if (replyText.isNullOrBlank()) return

        val actionAddress = intent.dataString
        if (actionAddress.isNullOrBlank()) return
        val appContext = context.applicationContext ?: context
        val pendingResult = goAsyncCompat()
        replyScope.launch {
            var claimedOwner: DataScope? = null
            var claimedSessionId: String? = null
            var submitted = false
            try {
                withTimeout(persistenceTimeoutMs) {
                    withContext(Dispatchers.IO) {
                        awaitAuthReady()
                        if (AppLockStore.blocksNotificationReplies(context)) return@withContext
                        ReplyNotificationActions.process.attach(appContext)
                        val currentOwner = AuthManager.currentDataScope() ?: return@withContext
                        val currentEnrollment = AuthManager.notificationEnrollment(currentOwner)
                        val action =
                            ReplyNotificationActions.process.claim(
                                address = actionAddress,
                                owner = currentOwner,
                                currentEnrollment = currentEnrollment,
                            ) ?: return@withContext
                        val sessionId = action.sessionId
                        val owner = action.owner
                        claimedOwner = owner
                        claimedSessionId = sessionId

                        val db =
                            com.m57.hermescontrol.data.local.HermesDatabase
                                .get(context)
                        val dao = db.chatMessageDao()
                        if (!dao.sessionExists(sessionId)) {
                            android.util.Log.w(
                                "NotificationReply",
                                "Ignoring reply for unknown session: $sessionId",
                            )
                            claimedOwner = null
                            claimedSessionId = null
                            return@withContext
                        }

                        if (!ensureSocketConnected(owner)) {
                            error("Could not connect to gateway for notification reply")
                        }
                        val socketGeneration = HermesWsClient.connectionGeneration

                        fun stillCurrent() =
                            AuthManager.currentDataScope() == owner &&
                                HermesWsClient.connectionGeneration == socketGeneration

                        if (!stillCurrent()) return@withContext

                        // Mobile-originated follow-up turn: arm its durable
                        // boundary BEFORE prompt.submit. Budgeted tighter
                        // than the chat composer's — this receiver has its
                        // own deadline and a failed capture must only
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
                        submitted = true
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
                            replyNotificationScopeId(owner),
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
            } catch (e: TimeoutCancellationException) {
                handleReplyFailure(
                    context = context,
                    appContext = appContext,
                    error = e,
                    submitted = submitted,
                    owner = claimedOwner,
                    sessionId = claimedSessionId,
                    replyText = replyText,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleReplyFailure(
                    context = context,
                    appContext = appContext,
                    error = e,
                    submitted = submitted,
                    owner = claimedOwner,
                    sessionId = claimedSessionId,
                    replyText = replyText,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleReplyFailure(
        context: Context,
        appContext: Context,
        error: Throwable,
        submitted: Boolean,
        owner: DataScope?,
        sessionId: String?,
        replyText: String,
    ) {
        android.util.Log.e("NotificationReply", "Failed to process reply", error)
        if (!submitted && owner != null && !sessionId.isNullOrBlank() &&
            AuthManager.currentDataScope() == owner &&
            !AppLockStore.blocksNotificationReplies(context)
        ) {
            withTimeoutOrNull(DRAFT_SAVE_TIMEOUT_MS) {
                saveFailedReplyDraft(appContext, owner, sessionId, replyText)
            }
            runCatching {
                val failedNotification = buildReplyFailedNotification(context, owner, sessionId)
                ReplyNotificationTracker.postActionNotification(
                    context,
                    failedNotification,
                    replyNotificationScopeId(owner),
                    sessionId,
                )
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
