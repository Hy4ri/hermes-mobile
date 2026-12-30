package com.m57.hermescontrol.notification

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AppLockStore
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ActiveSessionsResponse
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer
import java.util.UUID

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

private const val WS_SOURCE_TAG = "WsNotificationSource"

/** Short cap so a slow `session.active_list` cannot hold a completion alert hostage. */
private const val ACTIVE_LIST_TIMEOUT_MS = 5_000L

/** Where a background `message.complete` goes. */
internal sealed interface MessageCompleteRoute {
    /** The reply flow: reply notification, then the foreground service is retired. */
    data object Reply : MessageCompleteRoute

    /** A session the phone did not submit finished; the opt-in alert fires. */
    data object ForeignSession : MessageCompleteRoute
}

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

internal fun parseActiveSessionLookup(
    raw: Any?,
    runtimeId: String,
): CompletedSessionRef? {
    if (runtimeId.isBlank()) return null
    val element =
        when (raw) {
            is JsonObject -> raw
            is String -> runCatching { lookupJson.parseToJsonElement(raw) }.getOrNull() ?: return null
            else -> return null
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
 * WebSocket notification ingest source.
 *
 * Collects [WsEvent]s while the app is backgrounded and routes replies, foreign-session
 * completions, modern server requests, cancellations, and legacy prompts into the
 * unified notification channels, delivery ledger, and [SessionReplyCoalescer].
 */
internal class WsNotificationSource(
    private val context: Context,
    private val turnRowResolver: () -> TurnRowResolver = { ChatNotificationService.turnRowResolver },
) {
    private var collectorJob: Job? = null

    fun start(scope: CoroutineScope) {
        collectorJob?.cancel()
        collectorJob =
            scope.launch {
                HermesWsClient.events.collect { event ->
                    if (ChatNotificationService.isAppInForeground()) return@collect
                    val generation = ChatNotificationService.lifecycle.generation
                    val eventOwner = AuthManager.currentDataScope() ?: return@collect
                    val socketGeneration = HermesWsClient.connectionGeneration

                    fun isCurrent(): Boolean =
                        !ChatNotificationService.isAppInForeground() &&
                            eventOwner == AuthManager.currentDataScope() &&
                            socketGeneration == HermesWsClient.connectionGeneration

                    launch {
                        if (!isCurrent()) return@launch
                        handleEvent(
                            event = event,
                            eventOwner = eventOwner,
                            socketGeneration = socketGeneration,
                            lifecycleGeneration = generation,
                            isCurrent = ::isCurrent,
                        )
                    }
                }
            }
    }

    fun stop() {
        collectorJob?.cancel()
        collectorJob = null
    }

    private suspend fun handleEvent(
        event: WsEvent,
        eventOwner: DataScope,
        socketGeneration: Int,
        lifecycleGeneration: Long,
        isCurrent: () -> Boolean,
    ) {
        when (event) {
            is WsEvent.MessageComplete -> {
                handleMessageComplete(
                    event = event,
                    eventOwner = eventOwner,
                    lifecycleGeneration = lifecycleGeneration,
                    isCurrent = isCurrent,
                )
            }

            is WsEvent.ServerRequest -> {
                if (isMalformedApprovalRequest(event)) {
                    HermesWsClient.respondToServerRequestError(
                        event.id,
                        MALFORMED_APPROVAL_CODE,
                        MALFORMED_APPROVAL_MESSAGE,
                    )
                } else {
                    requestNoticeFor(event, replyNotificationScopeId(eventOwner))?.let {
                        alertRequest(it, eventOwner, socketGeneration, isCurrent)
                    }
                }
            }

            is WsEvent.ServerRequestCancelled -> {
                RequestNoticeCoordinator.notices
                    .closeServerRequest(event.id, replyNotificationScopeId(eventOwner))
                    ?.let {
                        RequestNoticeCoordinator.revokeActionsForKey(it.key)
                        RequestNotifications.cancel(context, it.key)
                    }
            }

            is WsEvent.ApprovalRequest -> {
                requestNoticeFor(event, replyNotificationScopeId(eventOwner))?.let {
                    alertRequest(it, eventOwner, socketGeneration, isCurrent)
                }
            }

            is WsEvent.ClarifyRequest -> {
                showLegacyPromptNotification(
                    body = context.getString(R.string.notif_clarification_needed),
                    owner = eventOwner,
                    isCurrent = isCurrent,
                )
            }

            is WsEvent.SudoRequest -> {
                showLegacyPromptNotification(
                    body = context.getString(R.string.notif_input_needed),
                    owner = eventOwner,
                    isCurrent = isCurrent,
                )
            }

            is WsEvent.SecretRequest -> {
                val body =
                    event.prompt?.takeIf { it.isNotBlank() }
                        ?: event.envVar?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.notif_input_needed)
                showLegacyPromptNotification(
                    body = body,
                    owner = eventOwner,
                    isCurrent = isCurrent,
                )
            }

            is WsEvent.VaultUnlockRequest,
            is WsEvent.VaultSaveLoginRequest,
            is WsEvent.VaultCodeRequest,
            -> {
                showLegacyPromptNotification(
                    body = context.getString(R.string.notif_input_needed),
                    owner = eventOwner,
                    isCurrent = isCurrent,
                )
            }

            else -> {}
        }
    }

    private suspend fun handleMessageComplete(
        event: WsEvent.MessageComplete,
        eventOwner: DataScope,
        lifecycleGeneration: Long,
        isCurrent: () -> Boolean,
    ) {
        if (event.paused) return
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
            return
        }
        val route =
            if (admission != null && DetachedReplyAdmissions.process.knows(admission)) {
                MessageCompleteRoute.Reply
            } else {
                messageCompleteRoute(
                    holderSessionId = ActiveSessionHolder.activeSessionId.value,
                    toggleOn = AuthManager.isNotifySessionCompletions(),
                    eventSessionId = event.sessionId,
                )
            }
        when (route) {
            MessageCompleteRoute.Reply -> {
                handleReplyCompletion(event, eventOwner, admission, admissionId, lifecycleGeneration, isCurrent)
            }

            MessageCompleteRoute.ForeignSession -> {
                handleForeignSessionCompletion(event, eventOwner, isCurrent)
            }
        }
    }

    private suspend fun handleReplyCompletion(
        event: WsEvent.MessageComplete,
        eventOwner: DataScope,
        admission: ReplyAdmissionKey?,
        admissionId: String?,
        lifecycleGeneration: Long,
        isCurrent: () -> Boolean,
    ) {
        val targetSessionId =
            event.storedSessionId
                ?: ActiveSessionHolder.resolveStoredSessionId(event.sessionId)
                ?: event.sessionId
        val plan =
            messageCompleteNotificationPlan(
                event = event,
                targetSessionId = targetSessionId,
                newMessageText = context.getString(R.string.notif_new_message),
                failureText = context.getString(R.string.chat_reply_failed_title),
            )
        val rowId = plan.correlationText?.let { coalesceTurnRow(plan.sessionId, it) }
        if (!isCurrent()) return
        val destination = plan.sessionId
        val enrollment = AuthManager.notificationEnrollment(eventOwner)
        val rowSourceKey =
            if (destination != null && rowId != null) {
                replyMessageRowSourceKey(destination, rowId)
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
        val scopeId = replyNotificationScopeId(eventOwner)
        val publish = {
            val decision =
                if (!destination.isNullOrBlank() && plan.isReplyMessage) {
                    SessionReplyCoalescer.process.evaluate(
                        scopeId = scopeId,
                        sessionId = destination,
                        body = plan.text,
                        transport = ReplyAlertTransport.WS_REPLY,
                        genericPlaceholders = genericReplyTexts(context),
                    )
                } else {
                    ReplyCoalesceDecision.ALERT
                }
            if (decision == ReplyCoalesceDecision.SUPPRESS) {
                false
            } else {
                showReplyNotification(
                    text = plan.text,
                    sessionId = destination,
                    notificationOwner = eventOwner,
                    isReplyMessage = plan.isReplyMessage,
                    completionId = plan.completionId,
                    allowInlineReply = plan.allowInlineReply,
                    serverMessageId = rowId,
                    silent = decision == ReplyCoalesceDecision.UPDATE_SILENT,
                )
            }
        }
        val delivered =
            if (enrollment != null && destination != null && eventKey != null) {
                val result =
                    NotificationDeliveryCoordinator.process.deliver(
                        context,
                        NotificationEvent(
                            eventOwner,
                            enrollment,
                            eventKey,
                            "reply",
                            destination,
                        ),
                        isEligible = {
                            isCurrent() &&
                                (
                                    admission == null ||
                                        !DetachedReplyAdmissions.process.alreadyAlerted(admission)
                                )
                        },
                        aliasKeys = aliasKeys,
                        post = publish,
                    )
                result == DeliveryResult.POSTED || result == DeliveryResult.ALREADY_OBSERVED
            } else {
                publish()
            }
        if (delivered && admission != null) {
            DetachedReplyAdmissions.process.primarySettled(admission)
        }
        BackgroundConnectionController.default.onReplyCompleted(
            lifecycleGeneration,
            anotherReplyPending = DetachedReplyAdmissions.process.hasPending(eventOwner),
        )
    }

    private suspend fun handleForeignSessionCompletion(
        event: WsEvent.MessageComplete,
        eventOwner: DataScope,
        isCurrent: () -> Boolean,
    ) {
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
        if (!isCurrent()) return
        val allowSessionAlert =
            ref != null &&
                !ref.isCron &&
                (!ref.isSubagent || AuthManager.isNotifySubagentCompletions())
        if (allowSessionAlert && isCurrent()) {
            val failure = replyFailureFromPayload(event.rawPayload, fallback = "Unknown gateway error")
            val snippet =
                (failure?.details ?: event.text)
                    .take(100)
                    .replace("\n", " ")
                    .ifBlank { context.getString(R.string.notif_new_message) }
            val body =
                if (failure != null) {
                    context.getString(R.string.notif_session_failed, snippet)
                } else {
                    context.getString(R.string.notif_session_complete, snippet)
                }
            val sessionEligible = {
                isCurrent() && (!ref.isSubagent || AuthManager.isNotifySubagentCompletions())
            }
            val scopeId = replyNotificationScopeId(eventOwner)
            val decision =
                SessionReplyCoalescer.process.evaluate(
                    scopeId = scopeId,
                    sessionId = ref.storedId,
                    body = snippet,
                    transport = ReplyAlertTransport.WS_FOREIGN,
                    genericPlaceholders = genericReplyTexts(context),
                )
            if (decision != ReplyCoalesceDecision.SUPPRESS) {
                showSessionCompleteNotification(
                    ref = ref,
                    body = body,
                    owner = eventOwner,
                    isOwnerEligible = sessionEligible,
                    silent = decision == ReplyCoalesceDecision.UPDATE_SILENT,
                )
            }
        } else if (ref?.isCron == true) {
            Log.d(WS_SOURCE_TAG, "Session-complete notification skipped: cron session ${ref.storedId}")
        } else if (ref?.isSubagent == true) {
            Log.d(WS_SOURCE_TAG, "Session-complete notification skipped: subagent session ${ref.storedId}")
        } else {
            Log.w(WS_SOURCE_TAG, "Session-complete notification skipped: no stored id for runtime ${event.sessionId}")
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
                context = context,
                channelId = NotificationChannels.APPROVALS,
                isOwnerEligible = { isOwnerEligible() && AuthManager.notificationEnrollment(owner) == enrollment },
                canPost = { RequestNoticeCoordinator.notices.register(notice, generation) },
                onEligiblePost = {
                    RequestNoticeCoordinator.notices.postIfOpen(notice.key, generation) {
                        if (!isOwnerEligible()) return@postIfOpen false
                        RequestNotifications.post(context, notice, enrollment)
                    }
                },
            )
        }
    }

    private fun showLegacyPromptNotification(
        body: String,
        owner: DataScope,
        isCurrent: () -> Boolean,
    ) {
        LiveNotificationPostingBoundary.postIfEligible(
            context = context,
            channelId = NotificationChannels.APPROVALS,
            isOwnerEligible = isCurrent,
            onEligiblePost = {
                val scopeId = replyNotificationScopeId(owner)
                val enrollment = AuthManager.notificationEnrollment(owner)
                val notification =
                    NotificationPresenter
                        .baseBuilder(
                            context = context,
                            channelId = NotificationChannels.APPROVALS,
                            title = AgentDisplayName.current.value,
                            body = body,
                            enrollment = enrollment,
                        ).setContentIntent(buildContentIntent(null, scopeId))
                        .build()
                ReplyNotificationTracker.postActionNotification(
                    context = context,
                    notification = notification,
                    scopeId = scopeId,
                    sessionId = null,
                )
            },
        )
    }

    private suspend fun coalesceTurnRow(
        sessionId: String?,
        replyText: String,
    ): Int? {
        if (sessionId.isNullOrBlank()) return null
        return try {
            correlateCompletedTurnRow(
                scopeId = correlationScopeId(),
                sessionId = sessionId,
                completionText = replyText,
                resolver = turnRowResolver(),
            )
        } catch (e: CancellationException) {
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
        silent: Boolean = false,
    ): Boolean {
        if (AuthManager.currentDataScope() != notificationOwner ||
            !LiveNotificationPostingBoundary.isChannelEnabled(context, NotificationChannels.CHAT)
        ) {
            return false
        }
        val scopeId = replyNotificationScopeId(notificationOwner)
        val enrollment = AuthManager.notificationEnrollment(notificationOwner)
        val builder =
            NotificationPresenter
                .baseBuilder(
                    context = context,
                    channelId = NotificationChannels.CHAT,
                    title = AgentDisplayName.current.value,
                    body = text,
                    enrollment = enrollment,
                    silent = silent,
                ).setContentIntent(buildContentIntent(sessionId, scopeId))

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
                Bundle().apply {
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
        }

        val actionAddress =
            sessionId?.takeIf(String::isNotBlank)?.let {
                ReplyNotificationActions.process.replace(
                    owner = notificationOwner,
                    sessionId = it,
                    allowReply = allowInlineReply && !AppLockStore.blocksNotificationReplies(context),
                    enrollment = enrollment,
                )
            }
        if (actionAddress != null) {
            val replyLabel = context.getString(R.string.notif_reply_placeholder)
            val remoteInput =
                RemoteInput
                    .Builder(NotificationReplyReceiver.KEY_TEXT_REPLY)
                    .setLabel(replyLabel)
                    .build()

            val replyIntent =
                Intent(context, NotificationReplyReceiver::class.java).apply {
                    action = "${context.packageName}.ACTION_NOTIFICATION_REPLY"
                    component = ComponentName(context, NotificationReplyReceiver::class.java)
                    setPackage(context.packageName)
                    data = Uri.parse(actionAddress)
                }

            val replyPendingIntent =
                PendingIntent.getBroadcast(
                    context,
                    0,
                    replyIntent,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT,
                )

            val action =
                NotificationCompat.Action
                    .Builder(
                        R.drawable.ic_notification,
                        context.getString(R.string.action_reply),
                        replyPendingIntent,
                    ).addRemoteInput(remoteInput)
                    .build()

            builder.addAction(action)
        }

        val notification = builder.build()
        return if (replyGeneration != null) {
            ReplyNotificationTracker.postReplyNotification(
                context = context,
                notification = notification,
                generation = replyGeneration,
            )
        } else {
            ReplyNotificationTracker.postActionNotification(
                context = context,
                notification = notification,
                scopeId = scopeId,
                sessionId = sessionId,
            )
        }
    }

    private fun showSessionCompleteNotification(
        ref: CompletedSessionRef,
        body: String,
        owner: DataScope,
        isOwnerEligible: () -> Boolean,
        silent: Boolean = false,
    ) {
        LiveNotificationPostingBoundary.postIfEligible(
            context = context,
            channelId = NotificationChannels.CHAT,
            isOwnerEligible = isOwnerEligible,
            onEligiblePost = {
                val scopeId = replyNotificationScopeId(owner)
                val enrollment = AuthManager.notificationEnrollment(owner)
                val notification =
                    NotificationPresenter
                        .baseBuilder(
                            context = context,
                            channelId = NotificationChannels.CHAT,
                            title = ref.title ?: AgentDisplayName.current.value,
                            body = body,
                            enrollment = enrollment,
                            silent = silent,
                        ).setContentIntent(buildContentIntent(ref.storedId, scopeId))
                        .apply {
                            NotificationPresenter.attachReplyReadDismissalExtras(
                                builder = this,
                                scopeId = scopeId,
                                sessionId = ref.storedId,
                                body = body,
                            )
                        }.build()
                NotificationPresenter.postSharedSessionReply(
                    context = context,
                    scopeId = scopeId,
                    sessionId = ref.storedId,
                    notification = notification,
                )
            },
        )
    }

    private fun buildContentIntent(
        sessionId: String?,
        scopeId: String,
    ): PendingIntent {
        val intent =
            Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_SCOPED_CHAT_FROM_NOTIFICATION
                data = Uri.parse("hermes-chat://open/" + UUID.randomUUID())
                putExtra(ReplyNotificationTracker.EXTRA_SCOPE_ID, scopeId)
                component = ComponentName(context, MainActivity::class.java)
                setPackage(context.packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!sessionId.isNullOrBlank()) {
                    putExtra(NotificationReplyReceiver.EXTRA_SESSION_ID, sessionId)
                }
            }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
        )
    }
}
