package com.m57.hermescontrol.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ActiveSessionsResponse
import com.m57.hermescontrol.data.remote.NetworkMonitor
import com.m57.hermescontrol.data.session.ActiveSessionHolder
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.MALFORMED_APPROVAL_CODE
import com.m57.hermescontrol.data.ws.MALFORMED_APPROVAL_MESSAGE
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionActiveListParams
import com.m57.hermescontrol.data.ws.isMalformedApprovalRequest
import com.m57.hermescontrol.ui.chat.replyFailureFromPayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer

internal data class MessageCompleteNotificationPlan(
    val text: String,
    val sessionId: String?,
    val isReplyMessage: Boolean,
    val completionId: String?,
    val correlationText: String?,
    val allowInlineReply: Boolean,
)

internal data class CompletedSessionRef(
    val storedId: String,
    val title: String?,
    val source: String? = null,
) {
    val isCron: Boolean
        get() = source?.trim().equals("cron", ignoreCase = true)

    val isSubagent: Boolean
        get() = source?.trim().equals("subagent", ignoreCase = true)
}

private const val TAG = "ChatNotificationService"

/** Short cap so a slow `session.active_list` cannot hold a completion alert hostage. */
private const val ACTIVE_LIST_TIMEOUT_MS = 5_000L

/** Where a background `message.complete` goes. */
internal sealed interface MessageCompleteRoute {
    /** The reply flow: reply notification, then the foreground service is retired. */
    data object Reply : MessageCompleteRoute

    /** A session the phone did not submit finished; the opt-in alert fires. */
    data object ForeignSession : MessageCompleteRoute
}

/**
 * Route a completion the way the service did before the opt-in existed:
 * toggle OFF must keep the legacy behavior exactly — every completion uses
 * the reply path, even when `ActiveSessionHolder` was cleared by a background
 * reconnect (dropping the completion would both hide the reply notification
 * and strand the foreground service).
 */
internal fun messageCompleteRoute(
    holderSessionId: String?,
    toggleOn: Boolean,
    eventSessionId: String?,
): MessageCompleteRoute =
    if (!toggleOn || (!eventSessionId.isNullOrBlank() && eventSessionId == holderSessionId)) {
        MessageCompleteRoute.Reply
    } else {
        MessageCompleteRoute.ForeignSession
    }

/**
 * Map a WS event's runtime session id to the STORED session row the app can
 * open. The gateway emits `message.complete` with its ephemeral transport id
 * (`uuid4().hex[:8]`), while History/`switchSession` use the persisted
 * `session_key` — a runtime id taps into a blank chat. `session.active_list`
 * lists every live session (idle included) with both ids plus the title.
 *
 * Accepts the typed RPC result (`JsonElement`) and its pre-JSON `Map` shape,
 * mirroring `SessionLiveStatusDecoder.decodeResponse`.
 */
internal fun parseActiveSessionLookup(
    raw: Any?,
    runtimeId: String,
): CompletedSessionRef? {
    if (runtimeId.isBlank()) return null
    val element =
        when (raw) {
            is JsonObject -> {
                raw
            }

            is String -> {
                runCatching { lookupJson.parseToJsonElement(raw) }.getOrNull() ?: return null
            }

            else -> {
                return null
            }
        }
    val response =
        runCatching {
            lookupJson.decodeFromJsonElement(serializer<ActiveSessionsResponse>(), element)
        }.getOrNull() ?: return null
    for (item in response.sessions) {
        if (item.id?.trim() != runtimeId) continue
        val storedId = item.sessionKey?.trim().orEmpty()
        if (storedId.isBlank()) return null
        return CompletedSessionRef(
            storedId = storedId,
            title = item.title?.trim()?.takeIf { it.isNotEmpty() },
            source = item.source?.trim()?.takeIf { it.isNotEmpty() },
        )
    }
    return null
}

private val lookupJson = Json { ignoreUnknownKeys = true }

internal fun messageCompleteNotificationPlan(
    event: WsEvent.MessageComplete,
    targetSessionId: String?,
    newMessageText: String,
    failureText: String,
): MessageCompleteNotificationPlan {
    if (replyFailureFromPayload(event.rawPayload, fallback = "") != null) {
        return MessageCompleteNotificationPlan(
            text = failureText,
            sessionId = targetSessionId,
            isReplyMessage = false,
            completionId = null,
            correlationText = null,
            allowInlineReply = false,
        )
    }

    return MessageCompleteNotificationPlan(
        text =
            event.text
                .take(100)
                .replace("\n", " ")
                .ifBlank { newMessageText },
        sessionId = targetSessionId,
        isReplyMessage = true,
        completionId = event.completionId,
        correlationText = event.text,
        allowInlineReply = true,
    )
}

/**
 * Foreground service that keeps the WebSocket connection alive while the app
 * is backgrounded and posts a notification when a new assistant reply
 * completes (MessageComplete event) while the app is not in the foreground.
 *
 * FGS type: `remoteMessaging` — indefinite listener that maintains a
 * long-lived connection to a remote server for receiving messages. This is
 * the correct type per Android 14+ policy (dataSync has a time budget and
 * is intended for finite sync operations).
 *
 * Channel importance: IMPORTANCE_MIN — the ongoing notification is a
 * persistent indicator, not an alert. PRIORITY_MIN matches.
 * The separate `hermes_chat` channel uses IMPORTANCE_HIGH for actual
 * message notifications, which is correct.
 *
 * Lifecycle:
 * - Started by [NotificationHelper.start] when the app goes to the background
 *   either while a reply is still pending (issue #794) or when persistent background
 *   connection ([com.m57.hermescontrol.data.local.AuthManager.isKeepConnectedInBackground])
 *   is enabled.
 * - In persistent keep-connected mode, the service stays alive across idle states
 *   and updates its ongoing notification truthfully ([BackgroundNotificationState]).
 * - In replies-only mode (default), the service retires itself once the pending reply
 *   completes in the background.
 * - Stopped by [NotificationHelper.stop] when the app returns to the foreground, or
 *   retired automatically upon auth expiry or terminal disconnection.
 *
 * The service collects [WsEvent]s from [HermesWsClient] — the same stream
 * the ChatViewModel collects — and watches for [WsEvent.MessageComplete]
 * events that indicate the agent has finished replying.
 */
class ChatNotificationService : Service() {
    companion object {
        internal const val SERVICE_CHANNEL_ID = "hermes_service"
        internal const val CHAT_CHANNEL_ID = "hermes_chat"
        internal const val NOTIFICATION_ID = 1
        internal const val PENDING_NOTIFICATION_ID = 2

        /** Session-complete notifications: one fixed id, tagged per stored session. */
        private const val SESSION_COMPLETE_NOTIFICATION_ID = 10_000

        private val foregroundState = MutableStateFlow(false)
        internal val appForeground = foregroundState.asStateFlow()
        internal val lifecycle = ForegroundServiceLifecycle()

        /**
         * Turn-row correlation used when a reply completes in the background.
         * Injectable so the resolution path can be exercised without REST.
         */
        internal var turnRowResolver: TurnRowResolver = defaultTurnRowResolver

        /**
         * Fallback latest-assistant-row lookup used strictly for cross-transport
         * ledger deduplication when [turnRowResolver] cannot prove a strict turn
         * boundary (e.g. non-mobile-originated turn or correlation miss).
         */
        internal var latestAssistantRowResolver: suspend (String) -> Int? = { sessionId ->
            latestAssistantMessageId(fetchTurnRows(sessionId))
        }

        @Volatile
        internal var activeServiceInstance: ChatNotificationService? = null

        fun setAppForeground(foreground: Boolean) {
            foregroundState.value = foreground
        }

        /** The chat shows open requests itself, so retire their shade alerts on return. */
        internal fun retireRequestNotifications(context: Context) {
            RequestNoticeCoordinator.notices.clearOpen().forEach { RequestNotifications.cancel(context, it.key) }
            RequestNoticeCoordinator.clearActions()
        }

        fun isAppInForeground(): Boolean = foregroundState.value

        fun updateForegroundNotification(state: BackgroundNotificationState) {
            activeServiceInstance?.updateNotification(state)
        }
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var eventCollector: Job? = null
    private var statusCollector: Job? = null
    private val kanbanAlertMonitor by lazy { KanbanBackgroundAlertMonitor(this) }

    override fun onCreate() {
        super.onCreate()
        activeServiceInstance = this
        createNotificationChannels()
        startEventCollection()
        startStatusCollection()
        kanbanAlertMonitor.start(serviceScope)
        startOtherGatewayCronAlerts(this, serviceScope)
    }

    private fun startEventCollection() {
        eventCollector =
            serviceScope.launch {
                HermesWsClient.events.collect { event ->
                    if (!foregroundState.value) {
                        val generation = lifecycle.generation
                        val eventOwner = AuthManager.currentDataScope() ?: return@collect
                        val socketGeneration = HermesWsClient.connectionGeneration

                        fun isCurrent() =
                            !foregroundState.value &&
                                eventOwner == AuthManager.currentDataScope() &&
                                socketGeneration == HermesWsClient.connectionGeneration
                        launch {
                            if (event !is WsEvent.ServerRequestCancelled) delay(500)
                            if (isCurrent()) {
                                when (event) {
                                    is WsEvent.MessageComplete -> {
                                        if (event.paused) return@launch
                                        val owner = event.admissionOwner
                                        val sessionId = event.storedSessionId ?: event.sessionId
                                        val admissionId = event.admissionId
                                        val admission =
                                            if (owner != null && sessionId != null && admissionId != null) {
                                                ReplyAdmissionKey(owner, sessionId, admissionId)
                                            } else {
                                                null
                                            }
                                        if (owner != null && sessionId != null && admissionId != null &&
                                            (
                                                owner != AuthManager.currentDataScope() ||
                                                    DetachedReplyAdmissions.process.alreadyAlerted(
                                                        ReplyAdmissionKey(owner, sessionId, admissionId),
                                                    )
                                            )
                                        ) {
                                            return@launch
                                        }
                                        when (
                                            val route =
                                                if (admission != null &&
                                                    DetachedReplyAdmissions.process.knows(admission)
                                                ) {
                                                    MessageCompleteRoute.Reply
                                                } else {
                                                    messageCompleteRoute(
                                                        holderSessionId = ActiveSessionHolder.activeSessionId.value,
                                                        toggleOn = AuthManager.isNotifySessionCompletions(),
                                                        eventSessionId = event.sessionId,
                                                    )
                                                }
                                        ) {
                                            MessageCompleteRoute.Reply -> {
                                                val targetSessionId =
                                                    event.storedSessionId
                                                        ?: ActiveSessionHolder.resolveStoredSessionId(event.sessionId)
                                                val plan =
                                                    messageCompleteNotificationPlan(
                                                        event = event,
                                                        targetSessionId = targetSessionId,
                                                        newMessageText = getString(R.string.notif_new_message),
                                                        failureText = getString(R.string.chat_reply_failed_title),
                                                    )
                                                // Resolve against the existing turn boundary before posting; both
                                                // the lookup and the background delay can span a profile switch.
                                                val rowId =
                                                    plan.correlationText?.let {
                                                        coalesceTurnRow(
                                                            plan.sessionId,
                                                            it,
                                                        )
                                                    }
                                                if (!isCurrent()) return@launch
                                                val destination = plan.sessionId
                                                val dedupeRowId =
                                                    rowId ?: if (destination != null) {
                                                        resolveLatestAssistantRow(destination)
                                                    } else {
                                                        null
                                                    }
                                                if (!isCurrent()) return@launch
                                                val enrollment = AuthManager.notificationEnrollment(eventOwner)
                                                val rowSourceKey =
                                                    if (destination != null && dedupeRowId != null) {
                                                        replyMessageRowSourceKey(destination, dedupeRowId)
                                                    } else {
                                                        null
                                                    }
                                                val eventKey =
                                                    when {
                                                        destination != null && !admissionId.isNullOrBlank() -> {
                                                            replyCompletionSourceKey(destination, admissionId)
                                                        }

                                                        rowSourceKey != null -> {
                                                            rowSourceKey
                                                        }

                                                        else -> {
                                                            null
                                                        }
                                                    }
                                                val aliasKeys =
                                                    if (rowSourceKey != null && rowSourceKey != eventKey) {
                                                        listOf(rowSourceKey)
                                                    } else {
                                                        emptyList()
                                                    }
                                                val publish = {
                                                    showReplyNotification(
                                                        text = plan.text,
                                                        sessionId = destination,
                                                        notificationOwner = eventOwner,
                                                        isReplyMessage = plan.isReplyMessage,
                                                        completionId = plan.completionId,
                                                        allowInlineReply = plan.allowInlineReply,
                                                        serverMessageId = rowId,
                                                    )
                                                }
                                                val delivered =
                                                    if (eventKey == null || enrollment == null || destination == null) {
                                                        isCurrent() && publish()
                                                    } else {
                                                        val result =
                                                            NotificationDeliveryCoordinator.process.deliver(
                                                                this@ChatNotificationService,
                                                                NotificationEvent(
                                                                    eventOwner,
                                                                    enrollment,
                                                                    eventKey,
                                                                    "reply",
                                                                    destination,
                                                                ),
                                                                isEligible = ::isCurrent,
                                                                aliasKeys = aliasKeys,
                                                                post = publish,
                                                            )
                                                        result == DeliveryResult.POSTED ||
                                                            result == DeliveryResult.ALREADY_OBSERVED
                                                    }
                                                if (delivered && admission != null) {
                                                    DetachedReplyAdmissions.process.primarySettled(admission)
                                                }
                                                // The wait is over: retire the foreground service
                                                // (issue #794). A delayed completion must not
                                                // retire a newer turn/start.
                                                BackgroundConnectionController.default.onReplyCompleted(
                                                    generation,
                                                    anotherReplyPending =
                                                        DetachedReplyAdmissions.process.hasPending(
                                                            eventOwner,
                                                        ),
                                                )
                                            }

                                            MessageCompleteRoute.ForeignSession -> {
                                                // Another session finished. Resolve its runtime
                                                // id to the STORED session row (the gateway's
                                                // transport id means nothing to History/chat);
                                                // without the stored id the tap would open a
                                                // blank chat, so skip instead. The notification
                                                // is plain — no inline reply, no reply-tracker
                                                // registration — and the service keeps listening
                                                // for the next completion (the opt-in demand
                                                // holds it).
                                                val ref =
                                                    try {
                                                        parseActiveSessionLookup(
                                                            HermesWsClient.call(
                                                                RpcMethods.SESSION_ACTIVE_LIST,
                                                                SessionActiveListParams(),
                                                                timeoutMs = ACTIVE_LIST_TIMEOUT_MS,
                                                            ),
                                                            event.sessionId.orEmpty(),
                                                        )
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (_: Exception) {
                                                        null
                                                    }
                                                if (!isCurrent()) return@launch
                                                val allowSessionAlert =
                                                    ref != null &&
                                                        !ref.isCron &&
                                                        (!ref.isSubagent || AuthManager.isNotifySubagentCompletions())
                                                if (allowSessionAlert && isCurrent()) {
                                                    // A failed turn must not read as success.
                                                    val failure =
                                                        replyFailureFromPayload(
                                                            event.rawPayload,
                                                            fallback = "Unknown gateway error",
                                                        )
                                                    val snippet =
                                                        (failure?.details ?: event.text)
                                                            .take(100)
                                                            .replace("\n", " ")
                                                            .ifBlank { getString(R.string.notif_new_message) }
                                                    val body =
                                                        if (failure != null) {
                                                            getString(R.string.notif_session_failed, snippet)
                                                        } else {
                                                            getString(R.string.notif_session_complete, snippet)
                                                        }
                                                    val dedupeRowId = resolveLatestAssistantRow(ref.storedId)
                                                    if (!isCurrent()) return@launch
                                                    val enrollment = AuthManager.notificationEnrollment(eventOwner)
                                                    val sessionEligible = {
                                                        isCurrent() &&
                                                            (
                                                                !ref.isSubagent ||
                                                                    AuthManager.isNotifySubagentCompletions()
                                                            )
                                                    }
                                                    if (enrollment != null && dedupeRowId != null) {
                                                        NotificationDeliveryCoordinator.process.deliver(
                                                            this@ChatNotificationService,
                                                            NotificationEvent(
                                                                eventOwner,
                                                                enrollment,
                                                                replyMessageRowSourceKey(ref.storedId, dedupeRowId),
                                                                "reply",
                                                                ref.storedId,
                                                            ),
                                                            isEligible = sessionEligible,
                                                            post = {
                                                                showSessionCompleteNotification(
                                                                    ref,
                                                                    body,
                                                                    eventOwner,
                                                                    sessionEligible,
                                                                )
                                                                true
                                                            },
                                                        )
                                                    } else {
                                                        showSessionCompleteNotification(
                                                            ref,
                                                            body,
                                                            eventOwner,
                                                            sessionEligible,
                                                        )
                                                    }
                                                } else if (ref?.isCron == true) {
                                                    Log.d(
                                                        TAG,
                                                        "Session-complete notification skipped: cron session ${ref.storedId}",
                                                    )
                                                } else if (ref?.isSubagent == true) {
                                                    Log.d(
                                                        TAG,
                                                        "Session-complete notification skipped: subagent session ${ref.storedId}",
                                                    )
                                                } else {
                                                    Log.w(
                                                        TAG,
                                                        "Session-complete notification skipped: no stored id for runtime ${event.sessionId}",
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    is WsEvent.ServerRequest -> {
                                        // Modern requests: classified, deduplicated, and posted per
                                        // request identity. Replays do not alert again.
                                        // No chat handles it while the app is backgrounded: refuse a
                                        // malformed folder/site request here so the gateway need not
                                        // wait out its deadline.
                                        if (isMalformedApprovalRequest(event)) {
                                            HermesWsClient.respondToServerRequestError(
                                                event.id,
                                                MALFORMED_APPROVAL_CODE,
                                                MALFORMED_APPROVAL_MESSAGE,
                                            )
                                        } else {
                                            requestNoticeFor(event, replyNotificationScopeId(eventOwner))?.let {
                                                alertRequest(it, eventOwner, socketGeneration, ::isCurrent)
                                            }
                                        }
                                    }

                                    is WsEvent.ServerRequestCancelled -> {
                                        RequestNoticeCoordinator.notices
                                            .closeServerRequest(event.id, replyNotificationScopeId(eventOwner))
                                            ?.let {
                                                RequestNoticeCoordinator.revokeActionsForKey(it.key)
                                                RequestNotifications.cancel(this@ChatNotificationService, it.key)
                                            }
                                    }

                                    is WsEvent.ApprovalRequest -> {
                                        requestNoticeFor(event, replyNotificationScopeId(eventOwner))?.let {
                                            alertRequest(it, eventOwner, socketGeneration, ::isCurrent)
                                        }
                                    }

                                    // Legacy credential/clarify events (not wrapped in a server request).
                                    is WsEvent.ClarifyRequest -> {
                                        showReplyNotification(
                                            getString(R.string.notif_clarification_needed),
                                            null,
                                            eventOwner,
                                        )
                                    }

                                    is WsEvent.SudoRequest -> {
                                        showReplyNotification(getString(R.string.notif_input_needed), null, eventOwner)
                                    }

                                    is WsEvent.SecretRequest -> {
                                        val body =
                                            event.prompt?.takeIf { it.isNotBlank() }
                                                ?: event.envVar?.takeIf { it.isNotBlank() }
                                                ?: getString(R.string.notif_input_needed)
                                        showReplyNotification(body, null, eventOwner)
                                    }

                                    is WsEvent.VaultUnlockRequest,
                                    is WsEvent.VaultSaveLoginRequest,
                                    is WsEvent.VaultCodeRequest,
                                    -> {
                                        showReplyNotification(getString(R.string.notif_input_needed), null, eventOwner)
                                    }

                                    else -> {}
                                }
                            }
                        }
                    }
                }
            }
    }

    private suspend fun alertRequest(
        notice: RequestNotice,
        owner: DataScope,
        generation: Int,
        isOwnerEligible: () -> Boolean,
    ) {
        val enrollment = AuthManager.notificationEnrollment(owner) ?: return
        LiveNotificationPostingBoundary.withLock {
            LiveNotificationPostingBoundary.postIfEligible(
                context = this,
                channelId = CHAT_CHANNEL_ID,
                isOwnerEligible = { isOwnerEligible() && AuthManager.notificationEnrollment(owner) == enrollment },
                canPost = { RequestNoticeCoordinator.notices.register(notice, generation) },
                onEligiblePost = {
                    RequestNoticeCoordinator.notices.postIfOpen(notice.key, generation) {
                        if (!isOwnerEligible()) return@postIfOpen false
                        RequestNotifications.post(this, notice, enrollment)
                    }
                },
            )
        }
    }

    /**
     * Names the exact REST row this completion produced, using the turn
     * boundary armed before the prompt was submitted. Any failure to prove that
     * identity returns null — the notification is still posted, it just will not
     * be auto-dismissed from REST hydration.
     */
    private suspend fun coalesceTurnRow(
        sessionId: String?,
        completionText: String,
    ): Int? {
        if (sessionId.isNullOrBlank()) return null
        return try {
            correlateCompletedTurnRow(
                scopeId = correlationScopeId(),
                sessionId = sessionId,
                completionText = completionText,
                resolver = turnRowResolver,
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun resolveLatestAssistantRow(sessionId: String): Int? {
        if (sessionId.isBlank()) return null
        return try {
            latestAssistantRowResolver(sessionId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun showReplyNotification(
        text: String,
        sessionId: String?,
        notificationOwner: DataScope,
        isReplyMessage: Boolean = false,
        completionId: String? = null,
        serverMessageId: Int? = null,
        allowInlineReply: Boolean = true,
    ): Boolean {
        if (AuthManager.currentDataScope() != notificationOwner ||
            !LiveNotificationPostingBoundary.isChannelEnabled(this, CHAT_CHANNEL_ID)
        ) {
            return false
        }
        val scopeId = replyNotificationScopeId(notificationOwner)
        val builder =
            NotificationCompat
                .Builder(this, CHAT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(AgentDisplayName.current.value)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .markNotificationEnrollment(AuthManager.notificationEnrollment(notificationOwner))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setContentIntent(buildContentIntent(sessionId, scopeId))

        var replyGeneration: Long? = null
        if (isReplyMessage && !sessionId.isNullOrBlank() && !completionId.isNullOrBlank()) {
            val generation =
                ReplyNotificationTracker.registerPendingReply(
                    scopeId = scopeId,
                    sessionId = sessionId,
                    completionId = completionId,
                    textSnippet = text,
                    serverMessageId = serverMessageId,
                )
            replyGeneration = generation
            builder.addExtras(
                android.os.Bundle().apply {
                    putString(ReplyNotificationTracker.EXTRA_NOTIF_KIND, ReplyNotificationTracker.KIND_REPLY)
                    putString(ReplyNotificationTracker.EXTRA_SCOPE_ID, scopeId)
                    putString(ReplyNotificationTracker.EXTRA_SESSION_ID, sessionId)
                    putString(ReplyNotificationTracker.EXTRA_COMPLETION_ID, completionId)
                    putString(ReplyNotificationTracker.EXTRA_TEXT_SNIPPET, text)
                    putLong(ReplyNotificationTracker.EXTRA_GENERATION, generation)
                    serverMessageId?.let {
                        putInt(ReplyNotificationTracker.EXTRA_SERVER_MESSAGE_ID, it)
                    }
                },
            )
        } else {
            builder.addExtras(
                android.os.Bundle().apply {
                    putString(ReplyNotificationTracker.EXTRA_NOTIF_KIND, ReplyNotificationTracker.KIND_ACTION)
                },
            )
        }

        val actionAddress =
            sessionId?.takeIf(String::isNotBlank)?.let {
                ReplyNotificationActions.process.replace(
                    notificationOwner,
                    it,
                    allowInlineReply &&
                        !com.m57.hermescontrol.applock.AppLockStore
                            .blocksNotificationReplies(this),
                )
            }
        if (actionAddress != null) {
            val replyLabel = getString(R.string.notif_reply_placeholder)
            val remoteInput =
                RemoteInput
                    .Builder(NotificationReplyReceiver.KEY_TEXT_REPLY)
                    .setLabel(replyLabel)
                    .build()

            val replyIntent =
                Intent(this, NotificationReplyReceiver::class.java).apply {
                    action = "$packageName.ACTION_NOTIFICATION_REPLY"
                    component =
                        android.content.ComponentName(
                            this@ChatNotificationService,
                            NotificationReplyReceiver::class.java,
                        )
                    setPackage(packageName)
                    data = android.net.Uri.parse(actionAddress)
                }

            val replyPendingIntent =
                PendingIntent.getBroadcast(
                    this,
                    0,
                    replyIntent,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT,
                )

            val action =
                NotificationCompat.Action
                    .Builder(
                        R.drawable.ic_notification,
                        getString(R.string.action_reply),
                        replyPendingIntent,
                    ).addRemoteInput(remoteInput)
                    .build()

            builder.addAction(action)
        }

        val notification = builder.build()
        return if (replyGeneration != null) {
            ReplyNotificationTracker.postReplyNotification(
                context = this,
                notification = notification,
                generation = replyGeneration,
            )
        } else {
            ReplyNotificationTracker.postActionNotification(
                context = this,
                notification = notification,
                scopeId = scopeId,
                sessionId = sessionId,
            )
        }
    }

    /**
     * A completion from a session the phone did not submit (cron, another
     * client). Fires only when "notify on session completion" is on, with the
     * session's STORED id (tap opens the real transcript) and its title when
     * the gateway reported one. Plain alert, auto-cancel; the notification
     * uses the tag overload — per-session tag with one shared id — so tags
     * never collide and no session's alert can clobber a live reply
     * notification or tombstone the tracker.
     */
    private fun showSessionCompleteNotification(
        ref: CompletedSessionRef,
        body: String,
        owner: DataScope,
        isOwnerEligible: () -> Boolean,
    ) {
        LiveNotificationPostingBoundary.postIfEligible(
            context = this,
            channelId = CHAT_CHANNEL_ID,
            isOwnerEligible = isOwnerEligible,
            onEligiblePost = {
                val scopeId = replyNotificationScopeId(owner)
                val enrollment = AuthManager.notificationEnrollment(owner)
                val notification =
                    NotificationCompat
                        .Builder(this, CHAT_CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setContentTitle(ref.title ?: AgentDisplayName.current.value)
                        .setContentText(body)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .setAutoCancel(true)
                        .setContentIntent(buildContentIntent(ref.storedId, scopeId))
                        .markNotificationEnrollment(enrollment)
                        .build()
                AndroidNotificationSink.post(
                    this,
                    owner.inMemoryKey(ref.storedId),
                    SESSION_COMPLETE_NOTIFICATION_ID,
                    notification,
                )
            },
        )
    }

    private fun buildContentIntent(
        sessionId: String?,
        scopeId: String,
    ): PendingIntent {
        val intent =
            Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_SCOPED_CHAT_FROM_NOTIFICATION
                data = android.net.Uri.parse("hermes-chat://open/" + java.util.UUID.randomUUID())
                putExtra(ReplyNotificationTracker.EXTRA_SCOPE_ID, scopeId)
                component = android.content.ComponentName(this@ChatNotificationService, MainActivity::class.java)
                setPackage(packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!sessionId.isNullOrBlank()) {
                    putExtra(NotificationReplyReceiver.EXTRA_SESSION_ID, sessionId)
                }
            }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
        )
    }

    private fun buildForegroundNotification(text: String): Notification {
        val openIntent =
            Intent(this, MainActivity::class.java).apply {
                setPackage(packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        val builder =
            NotificationCompat
                .Builder(this, SERVICE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setOngoing(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        this,
                        0,
                        openIntent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )

        if (AuthManager.isKeepConnectedInBackground()) {
            val stopIntent =
                Intent(this, StopKeepConnectedReceiver::class.java).apply {
                    action = StopKeepConnectedReceiver.ACTION_STOP_KEEP_CONNECTED
                    setPackage(packageName)
                }
            builder.addAction(
                R.drawable.ic_notification,
                getString(R.string.notif_action_turn_off),
                PendingIntent.getBroadcast(
                    this,
                    0,
                    stopIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        return builder.build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel =
                NotificationChannel(
                    SERVICE_CHANNEL_ID,
                    getString(R.string.notif_channel_service_name),
                    NotificationManager.IMPORTANCE_MIN,
                ).apply {
                    description = getString(R.string.notif_channel_service_desc)
                }

            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(serviceChannel)
            ensureChatNotificationChannel(this, manager)
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val initialDecision =
            BackgroundConnectionPolicy.evaluate(BackgroundConnectionController.defaultSnapshot(isDeparting = true))
        val initialText = resolveNotificationText(initialDecision.notificationState)
        lifecycle.onStart(
            owner = this,
            promote = {
                startForeground(NOTIFICATION_ID, buildForegroundNotification(initialText))
            },
            // Do not remove foreground status before Android accepts retirement:
            // a newer start may already be queued, but not delivered to us yet.
            stopLatest = { stopSelfResult(startId) },
        )
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (activeServiceInstance === this) {
            activeServiceInstance = null
            retireRequestNotifications(this)
        }
        lifecycle.onDestroyed(this)
        eventCollector?.cancel()
        statusCollector?.cancel()
        kanbanAlertMonitor.stop()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startStatusCollection() {
        statusCollector =
            serviceScope.launch {
                launch {
                    NetworkMonitor.networkChanges.collect {
                        if (!foregroundState.value) {
                            BackgroundConnectionController.default.reconcileState()
                        }
                    }
                }
                launch {
                    HermesWsClient.connectionStatus.collect {
                        if (!foregroundState.value) {
                            BackgroundConnectionController.default.reconcileState()
                        }
                    }
                }
            }
    }

    internal fun updateNotification(state: BackgroundNotificationState) {
        if (foregroundState.value) return
        val text = resolveNotificationText(state)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(NOTIFICATION_ID, buildForegroundNotification(text))
    }

    private fun resolveNotificationText(state: BackgroundNotificationState): String =
        when (state) {
            BackgroundNotificationState.WaitingForNetwork -> getString(R.string.notif_waiting_network)
            BackgroundNotificationState.Connecting -> getString(R.string.notif_connecting)
            BackgroundNotificationState.Reconnecting -> getString(R.string.notif_reconnecting)
            BackgroundNotificationState.WaitingForReplies -> getString(R.string.notif_waiting_replies)
            BackgroundNotificationState.ConnectedInBackground -> getString(R.string.notif_connected_in_background)
            BackgroundNotificationState.None -> getString(R.string.notif_waiting_replies)
        }
}

/**
 * Helper to start/stop the notification service from the UI layer.
 */
object NotificationHelper {
    fun start(context: Context) {
        val intent = Intent(context, ChatNotificationService::class.java)
        BackgroundConnectionController.default.onAppPause {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    fun stop(context: Context) {
        BackgroundConnectionController.default.onAppResume()
    }

    fun setAppForeground(
        context: Context,
        foreground: Boolean,
    ) {
        ChatNotificationService.setAppForeground(foreground)
        if (foreground) ChatNotificationService.retireRequestNotifications(context)
        HermesWsClient.setAppForeground(foreground)
        if (!foreground) {
            BackgroundConnectionController.default.reconcileState()
        }
    }

    fun isAppInForeground(): Boolean = ChatNotificationService.isAppInForeground()
}
