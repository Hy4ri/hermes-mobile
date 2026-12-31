package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.model.UsageSnapshotResponse

data class StreamingState(
    val streamingMessage: ChatMessage? = null,
    /** Sealed by an interrupt acknowledgement; late completion must update this row, not append another. */
    val interruptedMessage: ChatMessage? = null,
    val isThinking: Boolean = false,
    val thinkingText: String = "",
    /** Live local-model weight load or prompt prefill progress parsed from gateway wait frames. */
    val localModelProgress: LocalModelProgress? = null,
    /** Unreachable host when the running turn is waiting for network (`thinking.delta` / `wait_notice`). */
    val networkWaitHost: String? = null,
    val isReasoning: Boolean = false,
    val reasoningText: String = "",
    /** True after `turn.finishing` while end-of-turn hooks/saving run before `message.complete`. */
    val isFinishing: Boolean = false,
    /**
     * Ids of assistant messages sealed at tool.start during the CURRENT turn
     * (interim commentary before a tool call). Consumed by
     * [com.m57.hermescontrol.ui.chat.ChatWsEventReducer.onMessageComplete] to
     * strip the repeated prefix from the final text (issue #842). Reset on
     * every fresh StreamingState (message.start / interrupt / session switch).
     */
    val sealedOrphanIds: List<String> = emptyList(),
    /**
     * Reasoning traces already sealed onto segment rows at tool.start during
     * the CURRENT turn (#1832). Some gateways re-send the whole turn's trace in
     * reasoning.available / message.complete; that sealed part is stripped so
     * each trace renders once. Reset with every fresh StreamingState.
     */
    val sealedReasoning: List<String> = emptyList(),
    /** Cumulative usage before the current turn; retained across tool-loop message segments. */
    val turnUsageBaseline: UsageSnapshotResponse? = null,
    /** Distinguishes a captured-but-unavailable baseline from a not-yet-captured one. */
    val turnUsageBaselineCaptured: Boolean = false,
    /** True when the turn's prompt was deferred by the gateway and needs post-turn hydration. */
    val deferredPeerPrompt: Boolean = false,
    /** True when a deferred compiled queue batch covers multiple sends. */
    val deferredBatchPrompt: Boolean = false,
)
