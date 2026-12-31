package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.model.DelegationOutcome
import com.m57.hermescontrol.data.model.deltaFrom
import com.m57.hermescontrol.data.model.mergeWith
import com.m57.hermescontrol.data.model.parseUsageSnapshot
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.toJsonElement
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private fun List<ChatMessage>.upsertById(message: ChatMessage): List<ChatMessage> = (this + message).dedupeById()

private fun Long.toIntOrNullSafely(): Int? = takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()

private fun Double?.validTpsOrNull(): Double? = takeIf { it != null && it.isFinite() && it > 0.0 }

internal fun applyUsageSnapshot(
    state: ChatUiState,
    snapshot: com.m57.hermescontrol.data.model.UsageSnapshotResponse,
    allowModelUpdate: Boolean,
): ChatUiState {
    val validTps = snapshot.avgTps?.takeIf { it.isFinite() && it > 0.0 }
    val rawModel = snapshot.model?.trim()
    val isModelNonBlank = !rawModel.isNullOrBlank()

    var newModel = state.currentSessionModel
    var newCapabilities = state.currentModelCapabilities
    var newReasoningWireLevel = state.reasoningWireLevel
    var newFullContextTokens = state.fullContextTokens

    if (allowModelUpdate) {
        if (isModelNonBlank) {
            val currentModel = state.currentSessionModel
            val isUnchanged =
                if (currentModel == null) {
                    false
                } else if (rawModel.equals(currentModel, ignoreCase = true)) {
                    true
                } else if (currentModel.contains('/')) {
                    rawModel.equals(currentModel.substringAfter('/'), ignoreCase = true)
                } else {
                    false
                }

            if (!isUnchanged) {
                newModel = rawModel
                newCapabilities = null
                newReasoningWireLevel = null
                newFullContextTokens = snapshot.contextMax?.takeIf { it > 0L }
            } else {
                newFullContextTokens = snapshot.contextMax?.takeIf { it > 0L } ?: state.fullContextTokens
            }
        } else {
            newFullContextTokens = snapshot.contextMax?.takeIf { it > 0L } ?: state.fullContextTokens
        }
    }

    return state.copy(
        currentSessionModel = newModel,
        currentModelCapabilities = newCapabilities,
        reasoningWireLevel = newReasoningWireLevel,
        sessionUsage = snapshot.mergeWith(state.sessionUsage),
        compressionCount = snapshot.compressions ?: state.compressionCount,
        usedContextTokens = snapshot.contextUsed?.takeIf { it > 0L } ?: state.usedContextTokens,
        fullContextTokens = newFullContextTokens,
        latestTps = validTps ?: state.latestTps,
    )
}

/**
 * Strips this turn's sealed-orphan prefix from the final message text.
 *
 * Issue #842: `message.complete` carries the FULL final assistant text, which
 * often repeats the interim commentary that was already sealed into its own
 * bubble(s) at each `tool.start`. When the complete text begins with the
 * concatenation of those sealed contents, the prefix is removed so the final
 * bubble shows only the not-yet-rendered part — every narration line appears
 * exactly once (sealed orphan bubbles + stripped answer), matching the
 * persisted transcript. Returns the text unchanged when there is no overlap
 * (commentary that is NOT carried in the final row stays in its orphan
 * bubbles and the final bubble keeps its full text).
 */
private fun stripSealedOrphanPrefix(
    text: String,
    messages: List<ChatMessage>,
    sealedOrphanIds: List<String>,
): String {
    if (sealedOrphanIds.isEmpty()) return text
    val prefix =
        sealedOrphanIds
            // #1696: sealed MEDIA orphans render stripped text, but the complete
            // payload repeats the raw directive — compare against the raw copy.
            .mapNotNull { id -> messages.firstOrNull { it.id == id }?.let { it.persistedContent ?: it.content } }
            .joinToString("")
    if (prefix.isEmpty() || !text.startsWith(prefix)) return text
    return text.removePrefix(prefix)
}

/**
 * #1832: strip reasoning already sealed onto this turn's segment rows from a
 * later trace. Gateways that re-send the whole turn's reasoning would
 * otherwise render the sealed trace again on the next segment. Returns the
 * input unchanged when no sealed trace leads it.
 */
internal fun stripSealedReasoning(
    reasoning: String,
    sealedReasoning: List<String>,
): String {
    if (sealedReasoning.isEmpty() || reasoning.isBlank()) return reasoning
    var rest = reasoning.trim()
    var stripped = false
    for (sealed in sealedReasoning) {
        val trace = sealed.trim()
        if (trace.isNotEmpty() && rest.startsWith(trace)) {
            rest = rest.removePrefix(trace).trimStart()
            stripped = true
        }
    }
    return if (stripped) rest else reasoning
}

/**
 * Splits `display.runtime_footer` off a `message.complete` reply body.
 * Gateways append the footer to `text` for viewers that do not render it
 * separately; mobile draws it beneath the bubble outside `content`.
 */
internal fun splitRuntimeFooter(
    text: String,
    footer: String?,
): Pair<String, String?> {
    val cleanFooter = footer?.trim()?.takeIf { it.isNotEmpty() } ?: return text to null
    val trimmed = text.trimEnd()
    val body =
        if (trimmed.endsWith(cleanFooter)) {
            trimmed.dropLast(cleanFooter.length).trimEnd()
        } else {
            text
        }
    return body to cleanFooter
}

/**
 * Pure state reducer for WebSocket events.
 *
 * Transforms [ChatUiState] in response to each [WsEvent] and returns a
 * [ReducerResult] containing the new state plus any side-effects the
 * ViewModel should execute (persistence, navigation, etc.).
 *
 * This is a pure function — no I/O, no mutable state, no dependencies on
 * Android or ViewModel classes. Easy to unit test.
 */
object ChatWsEventReducer {
    /**
     * Projects retained terminal state without consulting any live streaming buffers.
     * Only `inflight.assistant` may become assistant prose; stale UI text, reasoning,
     * and message ids are deliberately excluded.
     */
    fun reduceRetainedReplyFailure(
        state: ChatUiState,
        inflight: Map<String, Any?>,
        currentSessionId: String,
        mediaUrl: (path: String) -> String? = { null },
    ): ReducerResult {
        if (inflight["status"] != "error") return ReducerResult(state, StreamingState())
        val assistant = (inflight["assistant"] as? String).orEmpty()
        val payload = inflight.toMutableMap().apply { put("partial", assistant.isNotBlank()) }
        val cleanState =
            state.copy(
                isAgentTyping = false,
                isThinking = false,
                thinkingText = "",
                streamingMessage = null,
            )
        return reduce(
            cleanState,
            StreamingState(),
            WsEvent.MessageComplete(
                text = assistant,
                sessionId = currentSessionId,
                // Retained inflight has no completion identity; suppress the event's random default.
                completionId = "",
                rawPayload = payload,
            ),
            currentSessionId,
            mediaUrl,
            allowModelUpdate = false,
        )
    }

    fun reduce(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent,
        currentSessionId: String? = null,
        mediaUrl: (path: String) -> String? = { null },
        allowModelUpdate: Boolean = true,
        alternateSessionId: String? = null,
    ): ReducerResult {
        val eventSessionId =
            when (event) {
                is WsEvent.MessageStart -> event.sessionId
                is WsEvent.MessageToken -> event.sessionId
                is WsEvent.MessageInterim -> event.sessionId
                is WsEvent.ThinkingDelta -> event.sessionId
                is WsEvent.ReasoningDelta -> event.sessionId
                is WsEvent.ReasoningStarted -> event.sessionId
                is WsEvent.ReasoningAvailable -> event.sessionId
                is WsEvent.MessageComplete -> event.sessionId
                is WsEvent.MessageDone -> event.sessionId
                is WsEvent.TurnFinishing -> event.sessionId
                is WsEvent.ToolStart -> event.sessionId
                is WsEvent.ToolComplete -> event.sessionId
                is WsEvent.ToolOutputRisk -> event.sessionId
                is WsEvent.ClarifyRequest -> event.sessionId
                is WsEvent.ClarifyExpire -> event.sessionId
                is WsEvent.ToolProgress -> event.sessionId
                is WsEvent.ToolGenerating -> event.sessionId
                is WsEvent.SubagentEvent -> event.sessionId
                is WsEvent.ReviewSummary -> event.sessionId
                is WsEvent.BtwComplete -> event.sessionId
                is WsEvent.PromptSuggestion -> event.sessionId
                is WsEvent.SessionUsage -> event.sessionId
                is WsEvent.SessionControlUpdated -> event.sessionId
                is WsEvent.TodoUpdated -> event.sessionId
                is WsEvent.TranscriptResyncRequired -> event.sessionId
                is WsEvent.MessageReactionUpdated -> event.sessionId
                is WsEvent.VaultUnlockRequest -> event.sessionId
                is WsEvent.VaultUnlockExpire -> event.sessionId
                is WsEvent.VaultSaveLoginRequest -> event.sessionId
                is WsEvent.VaultSaveLoginExpire -> event.sessionId
                is WsEvent.VaultCodeRequest -> event.sessionId
                is WsEvent.VaultCodeExpire -> event.sessionId
                is WsEvent.StatusUpdate -> event.sessionId
                is WsEvent.PluginCard -> event.sessionId
                else -> null
            }
        val secondaryEventSessionId = (event as? WsEvent.MessageComplete)?.storedSessionId
        if (eventSessionId != null) {
            val matchesPrimary =
                (currentSessionId != null && eventSessionId == currentSessionId) ||
                    (alternateSessionId != null && eventSessionId == alternateSessionId)
            val matchesSecondary =
                secondaryEventSessionId != null &&
                    (
                        (currentSessionId != null && secondaryEventSessionId == currentSessionId) ||
                            (alternateSessionId != null && secondaryEventSessionId == alternateSessionId)
                    )
            if (!matchesPrimary && !matchesSecondary) {
                return ReducerResult(state = state, streamingState = streamingState)
            }
        }
        val result = reduceInternal(state, streamingState, event, mediaUrl, allowModelUpdate)
        val hydratedTodos =
            if (result.state.todos.isEmpty() && result.state.messages.isNotEmpty()) {
                hydrateTodosFromMessages(result.state.messages)
            } else {
                result.state.todos
            }
        return if (hydratedTodos !== result.state.todos) {
            result.copy(state = result.state.copy(todos = hydratedTodos))
        } else {
            result
        }
    }

    private fun reduceInternal(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent,
        mediaUrl: (path: String) -> String?,
        allowModelUpdate: Boolean,
    ): ReducerResult =
        when (event) {
            is WsEvent.GatewayReady -> onGatewayReady(state, streamingState)

            is WsEvent.MessageStart -> onMessageStart(state, streamingState, event, mediaUrl)

            is WsEvent.MessageToken -> onMessageToken(state, streamingState, event)

            is WsEvent.ThinkingDelta -> onThinkingDelta(state, streamingState, event)

            is WsEvent.ReasoningDelta -> onReasoningDelta(state, streamingState, event)

            is WsEvent.ReasoningStarted -> onReasoningStarted(state, streamingState)

            is WsEvent.ReasoningAvailable -> onReasoningAvailable(state, streamingState, event)

            is WsEvent.MessageComplete -> onMessageComplete(state, streamingState, event, mediaUrl, allowModelUpdate)

            is WsEvent.MessageDone -> onMessageDone(state, streamingState, mediaUrl)

            is WsEvent.TurnFinishing -> onTurnFinishing(state, streamingState)

            is WsEvent.ToolStart -> onToolStart(state, streamingState, event, mediaUrl)

            is WsEvent.ToolComplete -> onToolComplete(state, streamingState, event)

            is WsEvent.ToolOutputRisk -> onToolOutputRisk(state, streamingState, event)

            is WsEvent.ToolProgress -> onToolProgress(state, streamingState, event)

            is WsEvent.ToolGenerating -> onToolGenerating(state, streamingState, event)

            is WsEvent.SubagentEvent -> onSubagentEvent(state, streamingState, event)

            is WsEvent.ClarifyRequest -> onClarifyRequest(state, streamingState, event)

            is WsEvent.ClarifyExpire -> onClarifyExpire(state, streamingState, event)

            is WsEvent.ReviewSummary -> onReviewSummary(state, streamingState, event)

            is WsEvent.BtwComplete -> onBtwComplete(state, streamingState, event)

            // Handled by ChatViewModel (needs latest completed turn_id and idle state).
            is WsEvent.PromptSuggestion -> ReducerResult(state = state, streamingState = streamingState)

            is WsEvent.SessionUsage -> onSessionUsage(state, streamingState, event, allowModelUpdate)

            // Handled by ChatViewModel -> ChatSessionControlDelegate (#1247).
            is WsEvent.SessionControlUpdated -> ReducerResult(state = state, streamingState = streamingState)

            is WsEvent.TodoUpdated -> onTodoUpdated(state, streamingState, event)

            is WsEvent.RpcError -> onRpcError(state, streamingState, event)

            is WsEvent.GatewayError -> onGatewayError(state, streamingState, event)

            is WsEvent.BackgroundComplete -> onBackgroundComplete(state, streamingState, event)

            is WsEvent.SessionUpdated -> onSessionUpdated(state, streamingState)

            is WsEvent.SessionTitle -> onSessionTitle(state, streamingState, event)

            // Runtime invalidation needs ViewModel context (runtime binding, queue, resume path).
            is WsEvent.SessionReclaimed -> ReducerResult(state = state, streamingState = streamingState)

            is WsEvent.StatusUpdate -> onStatusUpdate(state, streamingState, event)

            is WsEvent.ConnectionRequest,
            is WsEvent.ConnectionUpdate,
            -> ReducerResult(state, streamingState)

            is WsEvent.Unknown -> onUnknown(state, streamingState)

            // SessionInfo is a no-op in the original code
            is WsEvent.SessionInfo -> ReducerResult(state = state, streamingState = streamingState)

            // RpcResult is handled by the ViewModel (needs pending request context)
            is WsEvent.RpcResult -> ReducerResult(state = state, streamingState = streamingState)

            // Server requests are dispatched by ChatViewModel to the existing
            // prompt delegates; the reducer must remain side-effect free.
            is WsEvent.ServerRequest -> ReducerResult(state = state, streamingState = streamingState)

            is WsEvent.ServerRequestCancelled -> ReducerResult(state = state, streamingState = streamingState)

            // ApprovalRequest is handled by the ViewModel (needs active session + WS client)
            is WsEvent.ApprovalRequest -> ReducerResult(state = state, streamingState = streamingState)

            // SudoRequest / SecretRequest are handled by the ViewModel (issue #524)
            is WsEvent.SudoRequest -> ReducerResult(state = state, streamingState = streamingState)

            is WsEvent.SudoExpire -> ReducerResult(state = state, streamingState = streamingState)

            is WsEvent.SecretRequest -> ReducerResult(state = state, streamingState = streamingState)

            is WsEvent.SecretExpire -> ReducerResult(state = state, streamingState = streamingState)

            // Vault prompts are handled by the ViewModel (issue #1090)
            is WsEvent.VaultUnlockRequest,
            is WsEvent.VaultUnlockExpire,
            is WsEvent.VaultSaveLoginRequest,
            is WsEvent.VaultSaveLoginExpire,
            is WsEvent.VaultCodeRequest,
            is WsEvent.VaultCodeExpire,
            -> ReducerResult(state = state, streamingState = streamingState)

            // ReactionEvent is handled by the ViewModel — purely cosmetic animation
            is WsEvent.ReactionEvent -> ReducerResult(state = state, streamingState = streamingState)

            // MessageInterim seals a segment for StreamSegmentGate; reducer is a no-op
            is WsEvent.MessageInterim -> onMessageInterim(state, streamingState, event, mediaUrl)

            is WsEvent.MessageReactionUpdated -> onMessageReaction(state, streamingState, event)

            // Change events (issue #784) and pet creation progress (#2005) are consumed by their screens' ViewModels
            is WsEvent.ChangeEvent,
            is WsEvent.GroupsChanged,
            is WsEvent.PetGenerateProgress,
            is WsEvent.PetHatchProgress,
            -> ReducerResult(state = state, streamingState = streamingState)

            // #1563: ephemeral notifications must never become transcript rows.
            is WsEvent.NotificationShow,
            is WsEvent.NotificationClear,
            -> ReducerResult(state = state, streamingState = streamingState)

            is WsEvent.ProviderAuthChanged -> onProviderAuthChanged(state, streamingState, event)

            // TranscriptResyncRequired is handled by ChatViewModel directly (refetch history on replay gap)
            is WsEvent.TranscriptResyncRequired -> ReducerResult(state = state, streamingState = streamingState)

            is WsEvent.PluginCard -> onPluginCard(state, streamingState, event)

            // PluginEvent is forwarded by PluginHostRuntime; no transcript state mutation.
            is WsEvent.PluginEvent -> ReducerResult(state = state, streamingState = streamingState)
        }

    private fun onProviderAuthChanged(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ProviderAuthChanged,
    ): ReducerResult {
        com.m57.hermescontrol.data.ws.ProviderAuthHealthStore
            .upsert(event.health)
        return ReducerResult(state = state, streamingState = streamingState)
    }

    // ── GatewayReady ──────────────────────────────────────────────────

    private fun onGatewayReady(
        state: ChatUiState,
        streamingState: StreamingState,
    ): ReducerResult = ReducerResult(state = state, streamingState = streamingState)

    // ── MessageStart ──────────────────────────────────────────────────

    private fun onMessageStart(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.MessageStart,
        mediaUrl: (path: String) -> String?,
    ): ReducerResult {
        val previousFailureMessageId = state.replyFailureProjection?.messageId
        val turnState =
            state.copy(
                messages =
                    if (previousFailureMessageId == null) {
                        state.messages
                    } else {
                        state.messages.filterNot { it.id == previousFailureMessageId }
                    },
                replyFailure = null,
                replyFailureProjection = null,
            )
        val msg =
            ChatMessage(
                role = MessageRole.ASSISTANT,
                content = "",
                // Issue #755: never seed a new message with the previous
                // message's reasoning — the card must start blank and only
                // fill once real reasoning deltas arrive.
                reasoningText = "",
                isStreaming = true,
            )
        val effects = mutableListOf<ReducerEffect>()

        val cleanedSubagents =
            if (turnState.subagentIndicators.all { it.isComplete || it.isFailed || it.isCancelled }) {
                emptyList()
            } else {
                turnState.subagentIndicators
            }

        // Build new state: finalize any orphan streaming message, then append any peer prompt or automation notice
        var orphan: ChatMessage? = null
        var messages = turnState.messages
        if (streamingState.streamingMessage?.content?.isNotEmpty() == true) {
            val finalized =
                streamingState.streamingMessage
                    .copy(
                        isStreaming = false,
                        finishTimestamp = System.currentTimeMillis(),
                        tokenCount = null,
                        tps = null,
                    ).withHostMedia(mediaUrl)
            orphan = finalized
            messages = messages.upsertById(finalized)
        }

        val awaitingLocalStart =
            turnState.isSending ||
                turnState.pendingSends.any {
                    it.state == PendingSendState.SENDING || it.state == PendingSendState.ACCEPTED
                }
        val alreadyHasPrompt =
            PeerUserPrompt.hasExistingTurnPrompt(
                messages = messages,
                submissionId = event.userSubmissionId,
                awaitingLocalStart = awaitingLocalStart,
                activeTurn = turnState.isAgentTyping,
            )
        var insertedPeerPrompt: ChatMessage? = null
        val automationNotice = PeerUserPrompt.buildAutomationNotice(event)
        if (automationNotice != null) {
            if (messages.none { it.id == automationNotice.id }) {
                messages = messages + automationNotice
            }
        } else if (!alreadyHasPrompt) {
            val peerMsg = PeerUserPrompt.buildPeerUserMessage(event, mediaUrl)
            if (peerMsg != null) {
                insertedPeerPrompt = peerMsg
                messages = messages + peerMsg
            }
        }

        val preState =
            turnState.copy(
                messages = messages,
                isAgentTyping = true,
                subagentIndicators = cleanedSubagents,
            )
        val newStreamingState =
            StreamingState(
                streamingMessage = msg,
                // Issue #755: the new message starts with a clean reasoning
                // slate — no isReasoning flag, no inherited reasoning text.
                isReasoning = false,
                reasoningText = "",
                turnUsageBaseline =
                    if (streamingState.turnUsageBaselineCaptured) {
                        streamingState.turnUsageBaseline
                    } else {
                        state.sessionUsage
                    },
                turnUsageBaselineCaptured = true,
                deferredPeerPrompt = event.userPromptDeferred && !alreadyHasPrompt,
                deferredBatchPrompt = event.userPromptDeferred && event.userPromptBatch,
            )
        val newState = preState
        val sid = newState.currentSessionId
        if (orphan != null && sid != null) {
            effects.add(ReducerEffect.PersistMessage(orphan, sid))
        }
        if (insertedPeerPrompt != null && sid != null) {
            effects.add(ReducerEffect.PersistMessage(insertedPeerPrompt, sid))
        }

        return ReducerResult(state = newState, streamingState = newStreamingState, effects = effects)
    }

    // ── MessageToken ──────────────────────────────────────────────────

    private fun onMessageToken(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.MessageToken,
    ): ReducerResult {
        // Token accumulation is done by the ViewModel (streaming buffer + flush timer).
        // The reducer only signals that new content arrived — ViewModel owns the timer.
        return ReducerResult(state = state, streamingState = streamingState)
    }

    // ── MessageInterim ────────────────────────────────────────────────

    private fun onMessageInterim(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.MessageInterim,
        mediaUrl: (path: String) -> String?,
    ): ReducerResult {
        val streamingMessage = streamingState.streamingMessage
        val streamingReasoning =
            streamingState.reasoningText.ifBlank { streamingMessage?.reasoningText.orEmpty() }
        val resolvedText =
            when {
                streamingMessage != null && streamingMessage.content.isNotBlank() -> streamingMessage.content
                event.text.isNotBlank() -> event.text
                else -> ""
            }
        if (resolvedText.isBlank()) {
            return ReducerResult(state = state, streamingState = streamingState)
        }
        // Avoid duplicating an identical interim segment already sealed earlier in this turn.
        val lastSealedContent =
            streamingState.sealedOrphanIds
                .lastOrNull()
                ?.let { id ->
                    state.messages
                        .lastOrNull { it.id == id }
                        ?.content
                        ?.trim()
                }
        if (lastSealedContent != null && lastSealedContent == resolvedText.trim()) {
            return ReducerResult(state = state, streamingState = streamingState)
        }

        val base = streamingMessage ?: ChatMessage(role = MessageRole.ASSISTANT, content = "")
        val finalized =
            base
                .copy(
                    content = resolvedText,
                    isStreaming = false,
                    reasoningText = streamingReasoning,
                    finishTimestamp = System.currentTimeMillis(),
                    tokenCount = null,
                    tps = null,
                ).withHostMedia(mediaUrl)
        val effects = mutableListOf<ReducerEffect>()
        state.currentSessionId?.let { sid ->
            effects.add(ReducerEffect.PersistMessage(finalized, sid))
        }
        val nextStreamingState =
            streamingState.copy(
                streamingMessage = null,
                isThinking = false,
                thinkingText = "",
                localModelProgress = null,
                networkWaitHost = null,
                isReasoning = false,
                reasoningText = "",
                sealedReasoning =
                    finalized.reasoningText
                        .takeIf { it.isNotBlank() }
                        ?.let { streamingState.sealedReasoning + it }
                        ?: streamingState.sealedReasoning,
                sealedOrphanIds = streamingState.sealedOrphanIds + finalized.id,
            )
        return ReducerResult(
            state =
                state.copy(
                    messages = state.messages.upsertById(finalized),
                    isAgentTyping = true,
                ),
            streamingState = nextStreamingState,
            effects = effects,
        )
    }

    // ── ThinkingDelta ─────────────────────────────────────────────────

    private fun onThinkingDelta(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ThinkingDelta,
    ): ReducerResult {
        if (event.token.isEmpty()) {
            return ReducerResult(
                state = state,
                streamingState =
                    streamingState.copy(
                        isThinking = false,
                        thinkingText = "",
                        localModelProgress = null,
                        networkWaitHost = null,
                    ),
            )
        }
        val progress = parseLocalModelProgress(event.token)
        if (progress != null) {
            return ReducerResult(
                state = state,
                streamingState =
                    streamingState.copy(
                        isThinking = true,
                        isFinishing = false,
                        localModelProgress = progress,
                        networkWaitHost = null,
                    ),
            )
        }
        val waitHost = parseNetworkWaitHost(event.token)
        if (waitHost != null) {
            return ReducerResult(
                state = state,
                streamingState =
                    streamingState.copy(
                        isThinking = true,
                        isFinishing = false,
                        localModelProgress = null,
                        networkWaitHost = waitHost,
                    ),
            )
        }
        val currentContent = streamingState.thinkingText + event.token
        return ReducerResult(
            state = state,
            streamingState =
                streamingState.copy(
                    isThinking = true,
                    thinkingText = currentContent,
                    localModelProgress = null,
                    networkWaitHost = null,
                ),
        )
    }

    // ── ReasoningDelta ────────────────────────────────────────────────
    private fun onReasoningDelta(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ReasoningDelta,
    ): ReducerResult {
        val currentContent = streamingState.reasoningText + event.token
        return ReducerResult(
            state = state,
            streamingState =
                streamingState.copy(
                    isReasoning = true,
                    reasoningText = currentContent,
                    localModelProgress = null,
                    networkWaitHost = null,
                ),
        )
    }

    // ── ReasoningStarted ──────────────────────────────────────────────
    private fun onReasoningStarted(
        state: ChatUiState,
        streamingState: StreamingState,
    ): ReducerResult =
        ReducerResult(
            state = state.copy(isAgentTyping = true),
            streamingState =
                streamingState.copy(
                    isReasoning = true,
                    localModelProgress = null,
                    networkWaitHost = null,
                ),
        )

    // ── ReasoningAvailable ────────────────────────────────────────────
    private fun onReasoningAvailable(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ReasoningAvailable,
    ): ReducerResult {
        // The gateway sends the FULL reasoning trace in reasoning.available
        // (payload `text`) once reasoning finishes streaming. When the text
        // is present, use it as the authoritative fill — it survives even if
        // per-token reasoning.delta events were dropped or wiped by a
        // mid-turn tool.start. Attach it to the live streaming message so
        // message.complete carries it into the finalized bubble.
        // #1832: drop the part of a whole-turn trace already sealed at tool.start.
        val text = event.text?.let { stripSealedReasoning(it, streamingState.sealedReasoning) }
        if (text.isNullOrBlank()) {
            return ReducerResult(
                state = state,
                streamingState = streamingState.copy(isReasoning = true),
            )
        }
        val trimmedText = text.trim()
        val liveContent = streamingState.streamingMessage?.content?.trim()
        val lastSealedOrphanContent =
            streamingState.sealedOrphanIds
                .lastOrNull()
                ?.let { id ->
                    state.messages
                        .lastOrNull { it.id == id }
                        ?.content
                        ?.trim()
                }
        // Issue #842: the gateway ALSO re-sends the agent's interim NARRATION as
        // reasoning.available ~40ms before each tool.start (either while the
        // narration is still in streamingMessage or right after message.interim
        // sealed it). Skip the exact-content echo so narration is never rendered
        // twice (body + Reasoning card).
        if (trimmedText == liveContent || trimmedText == lastSealedOrphanContent) {
            return ReducerResult(
                state = state,
                streamingState =
                    if (streamingState.streamingMessage != null) {
                        streamingState.copy(isReasoning = true)
                    } else {
                        streamingState
                    },
            )
        }
        val targetMessage =
            streamingState.streamingMessage?.copy(reasoningText = text)
                ?: ChatMessage(
                    role = MessageRole.ASSISTANT,
                    content = "",
                    reasoningText = text,
                    isStreaming = true,
                )
        return ReducerResult(
            state = state,
            streamingState =
                streamingState.copy(
                    isReasoning = true,
                    reasoningText = text,
                    streamingMessage = targetMessage,
                ),
        )
    }

    // ── MessageComplete ───────────────────────────────────────────────

    private fun onMessageComplete(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.MessageComplete,
        mediaUrl: (path: String) -> String?,
        allowModelUpdate: Boolean,
    ): ReducerResult {
        val failure = replyFailureFromPayload(event.rawPayload, event.text)
        if (failure != null) return onReplyFailure(state, streamingState, event, failure, mediaUrl, allowModelUpdate)
        if (GatewayNotice.isInterruptSentinel(
                event.text,
            )
        ) {
            return onInterruptNotice(state, streamingState, event, mediaUrl, allowModelUpdate)
        }
        val finalSnapshot = event.rawPayload?.let(::parseUsageSnapshot)
        val usageState = finalSnapshot?.let { applyUsageSnapshot(state, it, allowModelUpdate) } ?: state
        val turnUsage = finalSnapshot?.deltaFrom(streamingState.turnUsageBaseline)
        val streaming = streamingState.interruptedMessage ?: streamingState.streamingMessage
        // Prefer the authoritative reasoning carried in the message.complete
        // payload (the gateway's assembled full trace), then fall back to
        // whatever reasoning.delta deltas accumulated during streaming.
        // Fixes: a mid-turn tool.start wiping the streaming reasoning used
        // to leave the finalized bubble with no reasoning card at all.
        val rawReasoning =
            stripSealedReasoning(
                event.reasoning
                    ?.takeIf { it.isNotBlank() }
                    ?: streamingState.reasoningText.ifBlank { streaming?.reasoningText ?: "" },
                streamingState.sealedReasoning,
            )
        val sealedOrphanContents =
            if (streamingState.sealedOrphanIds.isEmpty()) {
                emptySet()
            } else {
                usageState.messages
                    .asSequence()
                    .filter { it.id in streamingState.sealedOrphanIds }
                    .map { it.content.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
            }
        val reasoning =
            if (rawReasoning.trim() in sealedOrphanContents) {
                ""
            } else {
                rawReasoning
            }
        // Issue #842: the complete payload carries the FULL final text, which
        // often repeats commentary already sealed into its own bubble(s) at
        // each tool.start. Strip the sealed prefix so the final bubble shows
        // only the part not already rendered — every narration line appears
        // exactly once, matching the persisted transcript (sealed orphans +
        // stripped answer). Turns whose final text does NOT contain the
        // commentary are left untouched (orphans stay, final keeps its text).
        val persistedTurn = parsePersistedTurn(event.rawPayload)
        val boundUserRow =
            PeerUserPrompt.bindPersistedUserRowId(
                messages = usageState.messages,
                persistedTurn = persistedTurn,
                deferredBatchPrompt = streamingState.deferredBatchPrompt,
            )
        val baseMessages = boundUserRow.messages
        if (event.silent) {
            val effects = mutableListOf<ReducerEffect>()
            val sid = state.currentSessionId
            if (sid != null && boundUserRow.updatedMessage != null) {
                effects.add(ReducerEffect.PersistMessage(boundUserRow.updatedMessage, sid))
            }
            val cleanedMessages =
                baseMessages.mapNotNull { row ->
                    val fromThisTurn =
                        row.role == MessageRole.ASSISTANT &&
                            (row.id in streamingState.sealedOrphanIds || row.id == streaming?.id)
                    if (!fromThisTurn) {
                        row
                    } else if (row.content.isBlank()) {
                        null
                    } else {
                        row.copy(reasoningText = "")
                    }
                }
            effects.add(ReducerEffect.RefreshSessions)
            effects.add(ReducerEffect.RefreshContextUsage)
            if (streamingState.deferredPeerPrompt ||
                streamingState.deferredBatchPrompt ||
                PeerUserPrompt.hasMissingPersistedUserRow(cleanedMessages, persistedTurn)
            ) {
                effects.add(ReducerEffect.SyncCurrentSession)
            }
            event.continuedSessionId
                ?.takeIf { it.isNotBlank() && it != state.currentSessionId }
                ?.let { effects.add(ReducerEffect.FollowContinuedSession(it)) }
            return ReducerResult(
                state = usageState.copy(messages = cleanedMessages, isAgentTyping = false, clarifyRequest = null),
                streamingState = StreamingState(),
                effects = effects,
            )
        }
        val (replyBody, runtimeFooter) = splitRuntimeFooter(event.text, event.runtimeFooter)
        val text = stripSealedOrphanPrefix(replyBody, baseMessages, streamingState.sealedOrphanIds)
        // Edge: the complete payload was entirely covered by sealed orphans
        // (the interim text already rendered as its own bubble(s)) — nothing
        // new to show, so don't add an empty final bubble. Usage is applied
        // above before this return because the final snapshot is still needed
        // as the next turn's cumulative baseline.
        if (text.isBlank()) {
            val effects = mutableListOf<ReducerEffect>()
            val sid = state.currentSessionId
            if (sid != null && boundUserRow.updatedMessage != null) {
                effects.add(ReducerEffect.PersistMessage(boundUserRow.updatedMessage, sid))
            }
            var updatedTargetMsg: ChatMessage? = null
            val updatedMessages =
                if (!event.completionId.isNullOrBlank() || runtimeFooter != null) {
                    val lastAssistantIdx =
                        baseMessages
                            .indexOfLast {
                                it.role == MessageRole.ASSISTANT &&
                                    (streamingState.sealedOrphanIds.contains(it.id) || it.id == streaming?.id)
                            }.takeIf { it >= 0 }
                    if (lastAssistantIdx != null) {
                        baseMessages.toMutableList().also { list ->
                            val currentRow = list[lastAssistantIdx]
                            val updated =
                                currentRow.copy(
                                    completionId =
                                        event.completionId.takeIf { it.isNotBlank() }
                                            ?: currentRow.completionId,
                                    runtimeFooter = runtimeFooter ?: currentRow.runtimeFooter,
                                )
                            list[lastAssistantIdx] = updated
                            updatedTargetMsg = updated
                        }
                    } else {
                        baseMessages
                    }
                } else {
                    baseMessages
                }
            if (sid != null && updatedTargetMsg != null) {
                effects.add(ReducerEffect.PersistMessage(updatedTargetMsg, sid))
            }
            if (!event.paused) {
                val spokenOrphan =
                    updatedMessages.lastOrNull {
                        it.role == MessageRole.ASSISTANT &&
                            it.id in streamingState.sealedOrphanIds &&
                            it.content.isNotBlank()
                    }
                if (spokenOrphan != null) {
                    effects.add(ReducerEffect.AutoSpeakReply(spokenOrphan.id, spokenOrphan.content))
                }
            }
            effects.add(ReducerEffect.RefreshSessions)
            effects.add(ReducerEffect.RefreshContextUsage)
            if (streamingState.deferredPeerPrompt ||
                streamingState.deferredBatchPrompt ||
                PeerUserPrompt.hasMissingPersistedUserRow(updatedMessages, persistedTurn)
            ) {
                effects.add(ReducerEffect.SyncCurrentSession)
            }
            event.continuedSessionId
                ?.takeIf { it.isNotBlank() && it != state.currentSessionId }
                ?.let { effects.add(ReducerEffect.FollowContinuedSession(it)) }
            return ReducerResult(
                // #1779: a turn that ends here cannot still wait on a clarify answer.
                state = usageState.copy(messages = updatedMessages, isAgentTyping = false, clarifyRequest = null),
                streamingState = StreamingState(),
                effects = effects,
            )
        }
        // #1285: bind the committed final row only when this bubble carries the whole reply body;
        // a stripped commentary prefix means the local bubble is not that row's exact content.
        val finalRowId = persistedTurn?.finalAssistantRowId?.takeIf { text == replyBody }
        val tps = turnUsage?.avgTps.validTpsOrNull() ?: usageState.latestTps.validTpsOrNull()
        val tokenCount =
            if (turnUsage?.outputTokens != null) {
                turnUsage.outputTokens.toIntOrNullSafely()
            } else {
                TokenEstimator.estimate(text).takeIf { it > 0 }
            }
        // Review P1 (#1700): the completion payload is authoritative. A base row
        // sealed earlier (interrupt acknowledgement) carries a stale
        // persistedContent from its own partial — clear it so withHostMedia
        // derives from the fresh final text, never the old projection.
        val msg =
            (
                streaming?.copy(
                    content = text,
                    isStreaming = false,
                    reasoningText = reasoning,
                    finishTimestamp = System.currentTimeMillis(),
                    tokenCount = tokenCount,
                    tps = tps,
                    completionId = event.completionId,
                    serverRowId = finalRowId ?: streaming.serverRowId,
                    persistedContent = null,
                    runtimeFooter = runtimeFooter,
                ) ?: ChatMessage(
                    role = MessageRole.ASSISTANT,
                    content = text,
                    reasoningText = reasoning,
                    finishTimestamp = System.currentTimeMillis(),
                    tokenCount = tokenCount,
                    tps = tps,
                    completionId = event.completionId,
                    serverRowId = finalRowId,
                    runtimeFooter = runtimeFooter,
                )
            ).withHostMedia(mediaUrl)
        val effects = mutableListOf<ReducerEffect>()
        val sid = state.currentSessionId
        if (sid != null && boundUserRow.updatedMessage != null) {
            effects.add(ReducerEffect.PersistMessage(boundUserRow.updatedMessage, sid))
        }
        if (sid != null) {
            effects.add(ReducerEffect.PersistMessage(msg, sid))
        }
        if (!event.paused) {
            effects.add(ReducerEffect.AutoSpeakReply(msg.id, msg.content))
        }
        effects.add(ReducerEffect.RefreshSessions)
        // Refresh the context meter immediately on completion instead of
        // waiting for the next 5s session-sync poll.
        effects.add(ReducerEffect.RefreshContextUsage)
        val finalMessages = baseMessages.upsertById(msg)
        if (streamingState.deferredPeerPrompt ||
            streamingState.deferredBatchPrompt ||
            PeerUserPrompt.hasMissingPersistedUserRow(finalMessages, persistedTurn)
        ) {
            effects.add(ReducerEffect.SyncCurrentSession)
        }
        event.continuedSessionId
            ?.takeIf { it.isNotBlank() && it != state.currentSessionId }
            ?.let { effects.add(ReducerEffect.FollowContinuedSession(it)) }
        // #724/#1696: `MEDIA:` directives are resolved inside the reduction via
        // withHostMedia — no async attach effect, no id lookup, no missed sites.
        return ReducerResult(
            state =
                usageState.copy(
                    messages = finalMessages,
                    isAgentTyping = false,
                    clarifyRequest = null,
                ),
            streamingState = StreamingState(),
            effects = effects,
        )
    }

    // Keep terminal diagnostics out of normal assistant messages and persistence.
    private fun onReplyFailure(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.MessageComplete,
        failure: ReplyFailure,
        mediaUrl: (path: String) -> String?,
        allowModelUpdate: Boolean,
    ): ReducerResult {
        val usageState =
            event.rawPayload?.let(::parseUsageSnapshot)?.let { applyUsageSnapshot(state, it, allowModelUpdate) }
                ?: state
        val streaming = streamingState.streamingMessage
        val text =
            if (event.rawPayload?.get("partial") == true) {
                event.text
                    .takeIf { it.isNotBlank() }
                    ?.let { stripSealedOrphanPrefix(it, state.messages, streamingState.sealedOrphanIds) }
                    ?: streaming?.content.orEmpty()
            } else {
                streaming?.content.orEmpty()
            }
        val reasoning = streamingState.reasoningText.ifBlank { streaming?.reasoningText.orEmpty() }
        val existingProjection = state.replyFailureProjection
        val completionId = event.completionId.takeIf { it.isNotBlank() } ?: existingProjection?.completionId
        val sessionIdentity = state.currentSessionId ?: event.sessionId.orEmpty()
        val failureId =
            existingProjection?.failureId
                ?: event.completionId.takeIf { it.isNotBlank() }?.let { "reply-failure-$sessionIdentity-$it" }
                ?: failure.id
        val projectionMessageId =
            existingProjection?.messageId
                ?: streaming?.id
                ?: event.completionId.takeIf { it.isNotBlank() }?.let { "reply-failure-message-$it" }
                ?: if (text.isNotBlank() || reasoning.isNotBlank()) "reply-failure-message-$failureId" else null
        val projection = ReplyFailureProjection(projectionMessageId, failureId, completionId)
        val existingProjectedMessage =
            projectionMessageId?.let { id -> usageState.messages.firstOrNull { it.id == id } }
        val partial =
            if (text.isNotBlank() || reasoning.isNotBlank()) {
                val base =
                    streaming
                        ?: existingProjectedMessage
                        ?: ChatMessage(
                            id = checkNotNull(projectionMessageId),
                            role = MessageRole.ASSISTANT,
                            content = "",
                        )
                base
                    .copy(
                        id = checkNotNull(projectionMessageId),
                        content = text,
                        reasoningText = reasoning,
                        isStreaming = false,
                        finishTimestamp = System.currentTimeMillis(),
                        completionId = completionId,
                        // Review P2 (#1700): a failed partial can still carry a bare
                        // MEDIA: line — derive the attachment so the visible text
                        // never keeps the directive. The projection stays transient:
                        // onReplyFailure emits no PersistMessage for it.
                    ).withHostMedia(mediaUrl)
            } else {
                null
            }
        val messagesWithoutOldProjection =
            existingProjection?.messageId?.let { oldId -> usageState.messages.filterNot { it.id == oldId } }
                ?: usageState.messages
        val projectedMessages =
            partial?.let { messagesWithoutOldProjection.upsertById(it) } ?: messagesWithoutOldProjection
        // A failed partial is a transient projection of gateway `inflight`, not a
        // successful transcript row. Persisting it would erase failure provenance on
        // hydration and make a later session reopen look healthy.
        val effects = listOf(ReducerEffect.RefreshSessions, ReducerEffect.RefreshContextUsage)
        return ReducerResult(
            state =
                usageState.copy(
                    messages = projectedMessages,
                    replyFailure = failure.copy(id = failureId),
                    replyFailureProjection = projection,
                    isAgentTyping = false,
                    isThinking = false,
                    streamingMessage = null,
                    clarifyRequest = null,
                ),
            streamingState = StreamingState(),
            effects = effects,
        )
    }

    // ── MessageDone ───────────────────────────────────────────────────

    private fun onMessageDone(
        state: ChatUiState,
        streamingState: StreamingState,
        mediaUrl: (path: String) -> String?,
    ): ReducerResult {
        val streaming =
            streamingState.streamingMessage
                ?: return ReducerResult(
                    state = state.copy(isAgentTyping = false, clarifyRequest = null),
                    streamingState = streamingState.takeIf { it.interruptedMessage != null } ?: StreamingState(),
                )
        val reasoning =
            if (streamingState.reasoningText.isNotBlank()) {
                streamingState.reasoningText
            } else {
                streaming.reasoningText
            }
        val tokenCount = TokenEstimator.estimate(streaming.content).takeIf { it > 0 }
        val msg =
            streaming
                .copy(
                    isStreaming = false,
                    reasoningText = reasoning,
                    finishTimestamp = System.currentTimeMillis(),
                    tokenCount = streaming.tokenCount ?: tokenCount,
                    tps = streaming.tps ?: state.latestTps?.takeIf { it > 0.0 },
                ).withHostMedia(mediaUrl)
        val effects = mutableListOf<ReducerEffect>()
        val sid = state.currentSessionId
        if (sid != null) {
            effects.add(ReducerEffect.PersistMessage(msg, sid))
        }
        if (msg.content.isNotBlank()) {
            effects.add(ReducerEffect.AutoSpeakReply(msg.id, msg.content))
        }
        return ReducerResult(
            state =
                state.copy(
                    messages = state.messages.upsertById(msg),
                    isAgentTyping = false,
                    clarifyRequest = null,
                ),
            streamingState = StreamingState(),
            effects = effects,
        )
    }

    // ── TurnFinishing ─────────────────────────────────────────────────

    private fun onTurnFinishing(
        state: ChatUiState,
        streamingState: StreamingState,
    ): ReducerResult {
        if (!state.isAgentTyping) {
            return ReducerResult(state = state, streamingState = streamingState)
        }
        return ReducerResult(
            state = state,
            streamingState =
                streamingState.copy(
                    isFinishing = true,
                    isThinking = false,
                    localModelProgress = null,
                    networkWaitHost = null,
                    isReasoning = false,
                ),
        )
    }

    // ── ToolStart ─────────────────────────────────────────────────────

    private fun onToolStart(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ToolStart,
        mediaUrl: (path: String) -> String?,
    ): ReducerResult {
        val contentJson =
            event.data?.let {
                OkHttpProvider.json.encodeToString(it.toJsonElement())
            } ?: ""
        val toolMessage =
            ChatMessage(
                role = MessageRole.TOOL,
                content = contentJson,
                toolName = event.name,
                toolStatus = ToolStatus.RUNNING,
                // Issue #842: keep the gateway's call id so REST transcript
                // rows (which carry the same `tool_call_id`) can be matched
                // 1:1 against this live bubble during merges.
                toolCallId = event.data?.get("tool_id") as? String ?: "",
            )

        // Finalize any orphan streaming message (issue #771 + #842): interim
        // text streamed BEFORE the tool is sealed as its own bubble (desktop
        // parity). The sealed id is tracked in StreamingState so
        // onMessageComplete can strip the repeated prefix — the complete
        // payload often re-carries the same commentary text.
        //
        // #1832: a reasoning-only segment (the model thought, then called the
        // tool without narrating) is sealed too. Left live, it stayed hoisted
        // above the tool card and the post-tool reasoning streamed into it,
        // replacing the pre-tool trace until the REST reload split them.
        var orphanToPersist: ChatMessage? = null
        val streamingReasoning =
            streamingState.reasoningText.ifBlank { streamingState.streamingMessage?.reasoningText.orEmpty() }
        val streamingMessage = streamingState.streamingMessage
        val newState =
            if (streamingMessage != null &&
                (streamingMessage.content.isNotEmpty() || streamingReasoning.isNotBlank())
            ) {
                val finalized =
                    streamingMessage
                        .copy(
                            isStreaming = false,
                            reasoningText = streamingReasoning,
                            finishTimestamp = System.currentTimeMillis(),
                            tokenCount = null,
                            tps = null,
                        ).withHostMedia(mediaUrl)
                orphanToPersist = finalized
                state.copy(
                    messages = state.messages.upsertById(finalized),
                )
            } else {
                state
            }
        val sid = newState.currentSessionId
        val effects = mutableListOf<ReducerEffect>()
        if (sid != null) {
            if (orphanToPersist != null) {
                effects.add(ReducerEffect.PersistMessage(orphanToPersist, sid))
            }
            effects.add(ReducerEffect.PersistMessage(toolMessage, sid))
        }

        // Issue #771: KEEP the streaming state across a tool call when the
        // stream has nothing to seal yet — wiping it made the reasoning bubble
        // vanish mid-turn. When a segment WAS sealed, the streaming message is
        // done: null it and remember a text orphan so message.complete can
        // strip the repeated prefix. The sealed row now owns the reasoning, so
        // clear the shared copy (#1832, #1831): otherwise the next segment
        // re-attaches the same trace and it renders (and persists) twice.
        val finalStreamingState =
            if (orphanToPersist != null) {
                streamingState.copy(
                    streamingMessage = null,
                    isReasoning = false,
                    reasoningText = "",
                    localModelProgress = null,
                    networkWaitHost = null,
                    isFinishing = false,
                    sealedReasoning =
                        orphanToPersist.reasoningText
                            .takeIf { it.isNotBlank() }
                            ?.let { streamingState.sealedReasoning + it }
                            ?: streamingState.sealedReasoning,
                    sealedOrphanIds =
                        if (orphanToPersist.content.isNotEmpty()) {
                            streamingState.sealedOrphanIds + orphanToPersist.id
                        } else {
                            streamingState.sealedOrphanIds
                        },
                )
            } else {
                streamingState.copy(
                    isFinishing = false,
                    localModelProgress = null,
                    networkWaitHost = null,
                )
            }

        val parsedTodos = if (event.name == "todo") extractTodosFromMap(event.data) else null
        val nextTodos = parsedTodos ?: newState.todos

        return ReducerResult(
            state =
                newState.copy(
                    messages = newState.messages + toolMessage,
                    isAgentTyping = true,
                    todos = nextTodos,
                ),
            streamingState = finalStreamingState,
            effects = effects,
        )
    }

    // ── ToolComplete ──────────────────────────────────────────────────

    private fun onToolComplete(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ToolComplete,
    ): ReducerResult {
        val contentJson =
            event.data?.let {
                OkHttpProvider.json.encodeToString(it.toJsonElement())
            } ?: ""
        val messages = state.messages.toMutableList()
        val toolIdx = findToolIndex(messages, event.name, event.data?.get("tool_id") as? String, ToolStatus.RUNNING)
        if (toolIdx < 0) return ReducerResult(state = state, streamingState = streamingState)

        val updated =
            messages[toolIdx].copy(
                toolStatus = ToolStatus.COMPLETED,
                content = contentJson,
                isHistoricalCache = false,
            )
        messages[toolIdx] = updated

        val effects = mutableListOf<ReducerEffect>()
        val sid = state.currentSessionId
        if (sid != null) {
            effects.add(ReducerEffect.PersistMessage(updated, sid))
        }

        val parsedTodos = if (event.name == "todo") extractTodosFromMap(event.data) else null
        val nextTodos = parsedTodos ?: state.todos

        return ReducerResult(
            state = state.copy(messages = messages, todos = nextTodos),
            streamingState = streamingState,
            effects = effects,
        )
    }

    // ── ToolOutputRisk ────────────────────────────────────────────────

    /**
     * Attaches [ToolOutputRiskData] to the matching tool message.
     *
     * Finds the matching stable tool ID first. If the event has no ID or no ID
     * match exists, it falls back to the tool name for legacy payloads. It
     * prefers RUNNING tools and then falls back to COMPLETED tools because the
     * risk event may arrive after tool.complete.
     */
    private fun onToolOutputRisk(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ToolOutputRisk,
    ): ReducerResult {
        val riskData =
            ToolOutputRiskData(
                risk = event.risk,
                findings = event.findings,
                redacted = event.redacted,
            )

        val messages = state.messages.toMutableList()

        // Prefer RUNNING tool, fall back to COMPLETED. Stable tool IDs win over
        // name matching so overlapping calls to the same tool stay isolated.
        var toolIdx = findToolIndex(messages, event.name, event.toolId, ToolStatus.RUNNING)
        if (toolIdx < 0) {
            toolIdx = findToolIndex(messages, event.name, event.toolId, ToolStatus.COMPLETED)
        }
        if (toolIdx < 0) return ReducerResult(state = state, streamingState = streamingState)

        messages[toolIdx] = messages[toolIdx].copy(toolOutputRiskData = riskData)

        // No persist — risk data is transient (not stored in SQLite)
        return ReducerResult(
            state = state.copy(messages = messages),
            streamingState = streamingState,
        )
    }

    // ── ClarifyRequest ────────────────────────────────────────────────

    private fun onClarifyRequest(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ClarifyRequest,
    ): ReducerResult {
        val questions =
            if (event.questions.isNotEmpty()) {
                event.questions.map {
                    ClarifyQuestionUi(
                        qid = it.qid,
                        question = it.question,
                        choices = it.choices,
                        multiSelect = it.multiSelect,
                    )
                }
            } else {
                // Legacy single-question payload: keep questions empty so the wire
                // layer can tell legacy apart from a true batch. UI synthesizes
                // via ClarifyUi.resolvedQuestions; wire uses text/options/questionId.
                emptyList()
            }

        return ReducerResult(
            state =
                state.copy(
                    clarifyRequest =
                        ClarifyUi(
                            text = event.text.orEmpty(),
                            options = event.options.orEmpty(),
                            clarifyId = event.clarifyId,
                            questionId = event.questionId,
                            multiSelect = event.multiSelect,
                            questions = questions,
                            serverRequestId = event.serverRequestId,
                            lockedAnswers = event.lockedAnswers,
                            sessionId = event.sessionId,
                            executionGeneration = event.executionGeneration,
                        ),
                    isAgentTyping = false,
                ),
        )
    }

    private fun onClarifyExpire(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ClarifyExpire,
    ): ReducerResult =
        if (event.clarifyId == null || state.clarifyRequest?.requestIds?.contains(event.clarifyId) == true) {
            ReducerResult(
                state = state.copy(clarifyRequest = null),
                streamingState = streamingState,
            )
        } else {
            ReducerResult(state = state, streamingState = streamingState)
        }

    // ── ReviewSummary (Self-improvement background review) ──────────────

    private fun onReviewSummary(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ReviewSummary,
    ): ReducerResult {
        if (event.text.isBlank()) return ReducerResult(state = state, streamingState = streamingState)
        val systemMessage =
            ChatMessage(
                role = MessageRole.SYSTEM,
                content = event.text,
            )
        return ReducerResult(
            state = state.copy(messages = state.messages + systemMessage),
            streamingState = streamingState,
        )
    }

    // ── BtwComplete (Side question completed) ─────────────────────────────

    private fun onBtwComplete(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.BtwComplete,
    ): ReducerResult {
        val currentBtw = state.btwState
        val updatedBtw =
            if (currentBtw != null) {
                currentBtw.copy(
                    taskId = event.taskId.ifBlank { currentBtw.taskId },
                    question = event.question.ifBlank { currentBtw.question },
                    answer = event.text,
                    isLoading = false,
                )
            } else {
                BtwUiState(
                    taskId = event.taskId,
                    question = event.question,
                    answer = event.text,
                    isLoading = false,
                )
            }
        return ReducerResult(
            state = state.copy(btwState = updatedBtw),
            streamingState = streamingState,
        )
    }

    // ── RpcError ──────────────────────────────────────────────────────

    private fun onRpcError(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.RpcError,
    ): ReducerResult =
        ReducerResult(
            state =
                state.copy(
                    isLoading = false,
                    errorMessage = "Error: ${event.error}",
                ),
            streamingState = streamingState,
        )

    // ── GatewayError ──────────────────────────────────────────────────
    // Backend/unhandled failure surfaced by the gateway (issue #527).
    // Mirrors onRpcError: surfaces the message in the existing error banner.
    private fun onGatewayError(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.GatewayError,
    ): ReducerResult =
        ReducerResult(
            state =
                state.copy(
                    isAgentTyping = false,
                    isLoading = false,
                    errorMessage = "Backend error: ${event.message ?: "Unknown gateway error"}",
                ),
            streamingState = StreamingState(),
        )

    // ── BackgroundComplete ────────────────────────────────────────────
    // A scheduled/background job finished (issue #527). The ViewModel turns
    // this into a non-blocking snackbar. No state mutation beyond passing it
    // through; the ViewModel owns the snackbar trigger.
    private fun onBackgroundComplete(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.BackgroundComplete,
    ): ReducerResult {
        val message =
            when (val label = event.data?.get("label")) {
                is String -> label
                else -> event.data?.get("name") as? String
            }?.let { "Background job finished: $it" }
                ?: "Background job finished"
        return ReducerResult(
            state = state.copy(backgroundCompleteMessage = message),
            streamingState = streamingState,
        )
    }

    // ── SessionUpdated / StatusUpdate / Unknown ───────────────────────

    private fun onSessionUpdated(
        state: ChatUiState,
        streamingState: StreamingState,
    ): ReducerResult = ReducerResult(state = state, streamingState = streamingState)

    /** Issue #1463: payload id is the STORED key, so match it against the stored `currentSessionId`. */
    private fun onSessionTitle(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.SessionTitle,
    ): ReducerResult {
        val title = shortSessionTitle(event.title)
        val isCurrent = state.currentSessionId == event.storedSessionId
        val rowKnown = state.sessions.any { it.id == event.storedSessionId }
        if (!isCurrent && !rowKnown) return ReducerResult(state = state, streamingState = streamingState)
        return ReducerResult(
            state =
                state.copy(
                    chatTitle = if (isCurrent) title else state.chatTitle,
                    sessions =
                        state.sessions.map {
                            if (it.id == event.storedSessionId) it.copy(title = title) else it
                        },
                ),
            streamingState = streamingState,
        )
    }

    private fun onStatusUpdate(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.StatusUpdate,
    ): ReducerResult {
        val kind = event.data?.get("kind") as? String
        val text = (event.data?.get("text") as? String)?.trim()
        return when (kind) {
            // In-progress compaction is live state: the tail indicator shows only while it runs.
            "compressing", "compacting" -> {
                ReducerResult(
                    state =
                        state.copy(
                            isCompressing = true,
                            compressionStatus = text?.ifBlank { null } ?: "⏳ Compressing context...",
                        ),
                    streamingState = streamingState,
                )
            }

            // #1433: the done edge is a transcript event, seated where it happened, never a floating tail row.
            "compacted" -> {
                val outcome =
                    (event.outcome ?: event.data["outcome"] as? String)
                        ?.trim()
                        ?.lowercase()
                val clearedState =
                    state.copy(
                        isCompressing = false,
                        compressionStatus = null,
                        errorMessage =
                            if (outcome == "failed") {
                                text?.ifBlank { null } ?: "Context compaction failed"
                            } else {
                                state.errorMessage
                            },
                    )
                appendGatewayNotice(clearedState, streamingState, text)
            }

            "ready" -> {
                ReducerResult(
                    state = state.copy(isCompressing = false, compressionStatus = null),
                    streamingState = streamingState,
                )
            }

            // A wait's own status precedes its wait frame; a lifecycle status afterwards ("Network back ...") ends it.
            "lifecycle" -> {
                ReducerResult(
                    state = state,
                    streamingState = streamingState.copy(localModelProgress = null, networkWaitHost = null),
                )
            }

            // Durable notices the desktop/TUI also paint into the transcript.
            "goal", "loop", "warn", "fallback" -> {
                // Background title-generation failures (e.g. HTTP 429) are not conversation content.
                if (isTitleGenerationFailure(text)) {
                    ReducerResult(state = state, streamingState = streamingState)
                } else {
                    appendGatewayNotice(state, streamingState, text)
                }
            }

            else -> {
                ReducerResult(state = state, streamingState = streamingState)
            }
        }
    }

    /**
     * Appends a gateway notice as a persisted SYSTEM row (#1433). SYSTEM rows are permanently local, so
     * `inTranscriptOrder` anchors them after their preceding confirmed row instead of the transcript tail.
     * A replayed event (reconnect `session.events.since`) re-sends the same text within the current turn;
     * skip it rather than stacking a duplicate.
     */
    private fun appendGatewayNotice(
        state: ChatUiState,
        streamingState: StreamingState,
        text: String?,
        extraEffects: List<ReducerEffect> = emptyList(),
        persist: Boolean = true,
    ): ReducerResult {
        if (text.isNullOrBlank()) {
            return ReducerResult(state = state, streamingState = streamingState, effects = extraEffects)
        }
        val turnStart = state.messages.indexOfLast { it.isUserTurnBoundary() } + 1
        val duplicate =
            state.messages.drop(turnStart).any { it.role == MessageRole.SYSTEM && it.content == text }
        if (duplicate) return ReducerResult(state = state, streamingState = streamingState, effects = extraEffects)
        val notice = ChatMessage(role = MessageRole.SYSTEM, content = text)
        val sid = state.currentSessionId
        return ReducerResult(
            state = state.copy(messages = state.messages + notice),
            streamingState = streamingState,
            effects =
                extraEffects +
                    listOfNotNull(sid?.takeIf { persist }?.let { ReducerEffect.PersistMessage(notice, it) }),
        )
    }

    /**
     * A turn whose final text is a gateway interrupt sentinel ends with a notice, not assistant prose (#1433).
     * For the repetition-loop sentinel the gateway hides the looped partial; drop it here too, including a
     * copy already sealed by Stop, or it lingers as a live-only row that jumps to the tail on every merge.
     */
    private fun onInterruptNotice(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.MessageComplete,
        mediaUrl: (path: String) -> String?,
        allowModelUpdate: Boolean,
    ): ReducerResult {
        val usageState =
            event.rawPayload?.let(::parseUsageSnapshot)?.let { applyUsageSnapshot(state, it, allowModelUpdate) }
                ?: state
        // A paused turn goes on by itself: its closing notice reads "Continuing…" and is not stored.
        val text = if (event.paused) GatewayNotice.CONTINUING else event.text.trim()
        val effects = mutableListOf<ReducerEffect>()
        var messages = usageState.messages
        if (text == GatewayNotice.REPETITION_LOOP_INTERRUPTED) {
            val looped = setOfNotNull(streamingState.interruptedMessage?.id, streamingState.streamingMessage?.id)
            if (looped.isNotEmpty()) {
                messages = messages.filterNot { it.id in looped }
                looped.forEach { effects += ReducerEffect.DeleteLocalMessage(it) }
            }
        } else {
            // Other exits keep any real partial the user already saw.
            streamingState.streamingMessage
                ?.takeIf { it.content.isNotBlank() || it.reasoningText.isNotBlank() }
                ?.copy(isStreaming = false, finishTimestamp = System.currentTimeMillis())
                ?.withHostMedia(mediaUrl)
                ?.let { partial ->
                    messages = messages.upsertById(partial)
                    usageState.currentSessionId?.let { effects += ReducerEffect.PersistMessage(partial, it) }
                }
        }
        effects += ReducerEffect.RefreshSessions
        effects += ReducerEffect.RefreshContextUsage
        val settled = usageState.copy(messages = messages, isAgentTyping = false, clarifyRequest = null)
        return appendGatewayNotice(settled, StreamingState(), text, effects, persist = !event.paused)
    }

    /** Paints a live tapback on the row whose gateway id matches; unmatched rows arrive with the next REST load. */
    private fun onMessageReaction(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.MessageReactionUpdated,
    ): ReducerResult {
        if (state.messages.none { it.serverRowId == event.rowId }) {
            return ReducerResult(state = state, streamingState = streamingState)
        }
        val messages =
            state.messages.map {
                if (it.serverRowId == event.rowId) it.copy(reactions = event.reactions) else it
            }
        return ReducerResult(state = state.copy(messages = messages), streamingState = streamingState)
    }

    private fun onPluginCard(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.PluginCard,
    ): ReducerResult {
        val card =
            PluginCardMeta(
                pluginId = event.pluginId,
                cardId = event.cardId,
                directiveName = event.directiveName,
                directiveAttrs = event.directiveAttrs,
            )
        val id = pluginCardMessageId(event.pluginId, event.cardId)
        val row =
            ChatMessage(
                id = id,
                role = MessageRole.SYSTEM,
                content = event.text,
                pluginCard = card,
            )
        val index =
            state.messages.indexOfFirst { existing ->
                existing.id == id ||
                    (
                        existing.pluginCard?.pluginId == event.pluginId &&
                            existing.pluginCard.cardId == event.cardId
                    )
            }
        val messages =
            if (index < 0) {
                state.messages + row
            } else {
                state.messages.toMutableList().also { list ->
                    val previous = list[index]
                    list[index] =
                        row.copy(
                            id = previous.id,
                            timestamp = previous.timestamp,
                            restId = previous.restId,
                            serverRowId = previous.serverRowId,
                        )
                }
            }
        return ReducerResult(state = state.copy(messages = messages), streamingState = streamingState)
    }

    private fun onUnknown(
        state: ChatUiState,
        streamingState: StreamingState,
    ): ReducerResult = ReducerResult(state = state, streamingState = streamingState)

    private fun onToolProgress(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ToolProgress,
    ): ReducerResult {
        val messages = state.messages.toMutableList()
        val toolIdx = findToolIndex(messages, event.name, event.toolId, ToolStatus.RUNNING)
        if (toolIdx < 0) return ReducerResult(state = state, streamingState = streamingState)

        messages[toolIdx] =
            messages[toolIdx].copy(
                progressPreview = event.preview ?: "",
                isHistoricalCache = false,
            )
        return ReducerResult(
            state = state.copy(messages = messages),
            streamingState = streamingState,
        )
    }

    private fun onToolGenerating(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.ToolGenerating,
    ): ReducerResult {
        val messages = state.messages.toMutableList()
        val toolIdx = findToolIndex(messages, event.name, event.toolId, ToolStatus.RUNNING)
        if (toolIdx < 0) return ReducerResult(state = state, streamingState = streamingState)

        messages[toolIdx] = messages[toolIdx].copy(progressPreview = "", isHistoricalCache = false)
        return ReducerResult(
            state = state.copy(messages = messages),
            streamingState = streamingState,
        )
    }

    /** Match an explicit stable ID exclusively; use name matching only when legacy events omit the ID. */
    private fun findToolIndex(
        messages: List<ChatMessage>,
        name: String?,
        toolId: String?,
        status: ToolStatus,
    ): Int {
        if (!toolId.isNullOrBlank()) {
            val byId =
                messages.indexOfLast {
                    it.role == MessageRole.TOOL &&
                        it.toolCallId == toolId &&
                        it.toolStatus == status
                }
            // An explicit identity must never claim a different historical invocation.
            return byId
        }

        return messages.indexOfLast {
            it.role == MessageRole.TOOL &&
                it.toolName == name &&
                it.toolStatus == status
        }
    }

    private fun onSubagentEvent(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.SubagentEvent,
    ): ReducerResult {
        val goal = event.payload?.get("goal") as? String
        val taskIndex = (event.payload?.get("task_index") as? Number)?.toInt()
        val taskCount = (event.payload?.get("task_count") as? Number)?.toInt()
        val text = event.payload?.get("text") as? String
        val status = event.payload?.get("status") as? String
        val summary = event.payload?.get("summary") as? String
        val durationSeconds = (event.payload?.get("duration_seconds") as? Number)?.toDouble()
        val model = event.payload?.get("model") as? String
        val explicitSubagentId = (event.payload?.get("subagent_id") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val delegationId = (event.payload?.get("delegation_id") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val childSessionId = (event.payload?.get("child_session_id") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val subagentId = explicitSubagentId ?: childSessionId
        val toolName = (event.payload?.get("tool_name") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val toolPreview =
            (event.payload?.get("tool_preview") as? String ?: text)?.trim()?.takeIf { it.isNotEmpty() }
        val payloadToolCount = (event.payload?.get("tool_count") as? Number)?.toInt()

        val indicators = state.subagentIndicators.toMutableList()
        val idx =
            when {
                explicitSubagentId != null -> {
                    indicators.indexOfLast {
                        it.subagentId == explicitSubagentId ||
                            (childSessionId != null && it.childSessionId == childSessionId)
                    }
                }

                childSessionId != null -> {
                    indicators.indexOfLast {
                        it.childSessionId == childSessionId || it.subagentId == childSessionId
                    }
                }

                goal != null -> {
                    indicators.indexOfLast { it.goal == goal }
                }

                else -> {
                    -1
                }
            }

        val existing = indicators.getOrNull(idx)
        val newLogs = (existing?.logs ?: emptyList()).toMutableList()
        val isThinkingEvent = event.type == "subagent.thinking"
        val isToolEvent = event.type == "subagent.tool"
        if (!isThinkingEvent && !isToolEvent && !text.isNullOrBlank() && newLogs.lastOrNull()?.text != text) {
            newLogs.add(SubagentLogLine(text = text, isError = status == "failed"))
        }
        if (event.type == "subagent.complete" && !summary.isNullOrBlank() && newLogs.lastOrNull()?.text != summary) {
            newLogs.add(SubagentLogLine(text = summary, isSummary = true))
        }
        val trimmedLogs = newLogs.takeLast(30)

        val newThinkingChunks = (existing?.thinkingChunks ?: emptyList()).toMutableList()
        if (isThinkingEvent) {
            val chunk = (text ?: event.payload?.get("preview") as? String)?.trim()
            if (!chunk.isNullOrEmpty() && newThinkingChunks.lastOrNull() != chunk) {
                newThinkingChunks.add(chunk)
            }
        }
        val trimmedThinking = newThinkingChunks.takeLast(30)

        val newToolCalls = (existing?.toolCalls ?: emptyList()).toMutableList()
        if (isToolEvent && toolName != null) {
            val toolCall = SubagentToolCall(toolName = toolName, preview = toolPreview)
            val last = newToolCalls.lastOrNull()
            if (last != toolCall) {
                if (last != null && last.toolName == toolName && last.preview == null && toolPreview != null) {
                    newToolCalls[newToolCalls.lastIndex] = toolCall
                } else {
                    newToolCalls.add(toolCall)
                }
            }
        }
        val trimmedToolCalls = newToolCalls.takeLast(20)

        val finalStatus =
            if (event.type == "subagent.complete") {
                status ?: "completed"
            } else {
                status ?: (existing?.status ?: "running")
            }

        val indicator =
            SubagentIndicator(
                type = if (existing?.isComplete == true) existing.type else event.type,
                goal = goal ?: existing?.goal,
                taskIndex = taskIndex ?: existing?.taskIndex,
                taskCount = taskCount ?: existing?.taskCount,
                text =
                    if (isThinkingEvent || isToolEvent) {
                        existing?.text
                    } else {
                        summary ?: text ?: existing?.text
                    },
                status = finalStatus,
                summary = summary ?: existing?.summary,
                subagentId = explicitSubagentId ?: existing?.subagentId ?: subagentId,
                delegationId = delegationId ?: existing?.delegationId,
                childSessionId = childSessionId ?: existing?.childSessionId,
                logs = trimmedLogs,
                thinkingChunks = trimmedThinking,
                toolCalls = trimmedToolCalls,
                toolCount = payloadToolCount ?: existing?.toolCount,
                durationSeconds = durationSeconds ?: existing?.durationSeconds,
                model = model ?: existing?.model,
                lastEventTimestamp = System.currentTimeMillis(),
                controlState =
                    if (event.type == "subagent.complete" ||
                        finalStatus in
                        setOf("completed", "done", "failed", "interrupted", "cancelled", "stopped", "canceled")
                    ) {
                        null
                    } else {
                        existing?.controlState
                    },
            )

        if (idx >= 0) {
            indicators[idx] = indicator
        } else {
            indicators.add(indicator)
        }

        val resolvedDelegationId = indicator.delegationId
        val resolvedTaskIndex = indicator.taskIndex
        val terminalOutcomeStatus =
            if (event.type == "subagent.complete") {
                normalizeDelegationOutcomeStatus(finalStatus) ?: "completed"
            } else {
                normalizeDelegationOutcomeStatus(finalStatus)
            }
        val nextOutcomes =
            if (resolvedDelegationId != null &&
                resolvedTaskIndex != null &&
                resolvedTaskIndex >= 0 &&
                terminalOutcomeStatus != null
            ) {
                mergeDelegationOutcomes(
                    state.delegationOutcomes,
                    listOf(
                        DelegationOutcome(
                            delegationId = resolvedDelegationId,
                            taskIndex = resolvedTaskIndex,
                            status = terminalOutcomeStatus,
                        ),
                    ),
                )
            } else {
                state.delegationOutcomes
            }

        return ReducerResult(
            state =
                state.copy(
                    subagentIndicators = indicators,
                    delegationOutcomes = nextOutcomes,
                ),
            streamingState = streamingState,
        )
    }

    private fun onTodoUpdated(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.TodoUpdated,
    ): ReducerResult =
        ReducerResult(
            state = state.copy(todos = event.todos),
            streamingState = streamingState,
        )

    private fun onSessionUsage(
        state: ChatUiState,
        streamingState: StreamingState,
        event: WsEvent.SessionUsage,
        allowModelUpdate: Boolean,
    ): ReducerResult {
        val snapshot =
            parseUsageSnapshot(event.data)
                ?: return ReducerResult(state = state, streamingState = streamingState)
        return ReducerResult(
            state = applyUsageSnapshot(state, snapshot, allowModelUpdate),
            streamingState = streamingState,
        )
    }
}

/**
 * Result of reducing one event.
 *
 * @param state The new UI state after applying the event.
 * @param streamingState The new streaming state after applying the event.
 * @param effects Side-effects the ViewModel should execute.
 */
data class ReducerResult(
    val state: ChatUiState,
    val streamingState: StreamingState = StreamingState(),
    val effects: List<ReducerEffect> = emptyList(),
)

/**
 * Side-effects that the reducer cannot perform itself (needs I/O or ViewModel context).
 */
sealed class ReducerEffect {
    data class PersistMessage(
        val message: ChatMessage,
        val sessionId: String,
    ) : ReducerEffect()

    data object CreateNewSession : ReducerEffect()

    data object LoadSessions : ReducerEffect()

    data object RefreshSessions : ReducerEffect()

    data object RefreshContextUsage : ReducerEffect()

    /** Hydrate the current session's persisted history after a turn with an off-screen/deferred user prompt. */
    data object SyncCurrentSession : ReducerEffect()

    /** Drop a never-confirmed local row from Room (the DAO refuses rows that carry a REST identity). */
    data class DeleteLocalMessage(
        val messageId: String,
    ) : ReducerEffect()

    /** A newly completed assistant reply eligible for opt-in auto-speak playback. */
    data class AutoSpeakReply(
        val messageId: String,
        val content: String,
    ) : ReducerEffect()

    /** Follow the new ordinary session created when replying inside a scheduled job's chat. */
    data class FollowContinuedSession(
        val sessionId: String,
    ) : ReducerEffect()
}

@Suppress("UNCHECKED_CAST")
fun extractTodosFromMap(data: Map<String, Any?>?): List<TodoItem>? {
    if (data == null) return null
    val rawList =
        (data["todos"] as? List<*>)
            ?: ((data["args"] as? Map<String, Any?>)?.get("todos") as? List<*>)
            ?: ((data["parameters"] as? Map<String, Any?>)?.get("todos") as? List<*>)
            ?: ((data["result"] as? Map<String, Any?>)?.get("todos") as? List<*>)
            ?: return null

    val items = mutableListOf<TodoItem>()
    for (elem in rawList) {
        val map = elem as? Map<String, Any?> ?: continue
        val id = (map["id"] as? String) ?: continue
        val content = (map["content"] as? String) ?: (map["text"] as? String) ?: ""
        val status = (map["status"] as? String) ?: "pending"
        val parent = (map["parent"] as? String)?.takeIf { it.isNotBlank() }
        items.add(TodoItem(id = id, content = content, status = status, parent = parent))
    }
    return items.takeIf { it.isNotEmpty() }
}

fun extractTodosFromJson(content: String): List<TodoItem>? {
    if (content.isBlank()) return null
    return try {
        val element = OkHttpProvider.json.parseToJsonElement(content)
        val obj = element as? JsonObject ?: return null
        val todosArray =
            (obj["todos"] as? JsonArray)
                ?: ((obj["args"] as? JsonObject)?.get("todos") as? JsonArray)
                ?: ((obj["result"] as? JsonObject)?.get("todos") as? JsonArray)
                ?: ((obj["parameters"] as? JsonObject)?.get("todos") as? JsonArray)
                ?: return null

        todosArray
            .mapNotNull { item ->
                val itemObj = item as? JsonObject ?: return@mapNotNull null
                val id = (itemObj["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                val contentStr =
                    (itemObj["content"] as? JsonPrimitive)?.content
                        ?: (itemObj["text"] as? JsonPrimitive)?.content ?: ""
                val status = (itemObj["status"] as? JsonPrimitive)?.content ?: "pending"
                val parent = (itemObj["parent"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                TodoItem(id = id, content = contentStr, status = status, parent = parent)
            }.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }
}

fun hydrateTodosFromMessages(messages: List<ChatMessage>): List<TodoItem> {
    for (msg in messages.asReversed()) {
        if (msg.role == MessageRole.TOOL && (msg.toolName == "todo" || msg.content.contains("\"todos\""))) {
            val todos = extractTodosFromJson(msg.content)
            if (!todos.isNullOrEmpty()) {
                return todos
            }
        }
    }
    return emptyList()
}

private const val SESSION_TITLE_MAX = 40

/** Caps a title at ~40 chars on a word boundary with an ellipsis (a gateway fallback can be the whole prompt). */
internal fun shortSessionTitle(title: String): String {
    val t = title.trim()
    if (t.length <= SESSION_TITLE_MAX) return t
    val cut = t.take(SESSION_TITLE_MAX)
    val word = cut.substringBeforeLast(' ', "").takeIf { it.length >= SESSION_TITLE_MAX / 2 } ?: cut
    return word.trimEnd(' ', ',', '.', ';', ':') + "…"
}

internal fun isTitleGenerationFailure(text: String?): Boolean {
    val t = text?.lowercase() ?: return false
    return "title" in t && ("generat" in t || "auxiliary" in t)
}
