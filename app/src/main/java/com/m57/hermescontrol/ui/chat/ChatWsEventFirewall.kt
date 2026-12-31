package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.ws.WsEvent

/**
 * Compile-time exhaustive firewall that decides whether an incoming [WsEvent]
 * may touch the active chat viewport.
 *
 * Fail-closed rules:
 * - While [ActiveConversation] is not [ActiveConversation.Bound] (`Draft`, `Minting`, `Unbound`),
 *   EVERY session-scoped event is dropped unconditionally — even when `sessionId == null`.
 * - While [ActiveConversation.Bound], session-scoped events must match either `runtimeId` or
 *   `storageId`. Unscoped legacy events (`sessionId == null`) are only allowed when
 *   [allowUnscopedLegacyEvents] is true (legacy non-authority gateways) or for protocol events
 *   that carry no session id field ([WsEvent.ReactionEvent]).
 */
internal object ChatWsEventFirewall {
    sealed interface EventScope {
        data object Global : EventScope

        data class Session(
            val sessionId: String?,
            val secondarySessionId: String? = null,
        ) : EventScope
    }

    fun classify(event: WsEvent): EventScope =
        when (event) {
            // Global / transport / list-level events
            is WsEvent.GatewayReady,
            is WsEvent.RpcResult,
            is WsEvent.RpcError,
            is WsEvent.GatewayError,
            is WsEvent.ChangeEvent,
            is WsEvent.SessionUpdated,
            is WsEvent.SessionTitle,
            is WsEvent.SessionReclaimed,
            is WsEvent.BackgroundComplete,
            is WsEvent.GroupsChanged,
            is WsEvent.PetGenerateProgress,
            is WsEvent.PetHatchProgress,
            is WsEvent.NotificationShow,
            is WsEvent.NotificationClear,
            is WsEvent.ProviderAuthChanged,
            is WsEvent.ServerRequest,
            is WsEvent.Unknown,
            -> EventScope.Global

            // Session-scoped events
            is WsEvent.SessionInfo -> EventScope.Session(event.sessionId)

            is WsEvent.MessageStart -> EventScope.Session(event.sessionId)

            is WsEvent.MessageToken -> EventScope.Session(event.sessionId)

            is WsEvent.MessageInterim -> EventScope.Session(event.sessionId)

            is WsEvent.ThinkingDelta -> EventScope.Session(event.sessionId)

            is WsEvent.ReasoningDelta -> EventScope.Session(event.sessionId)

            is WsEvent.ReasoningStarted -> EventScope.Session(event.sessionId)

            is WsEvent.ReasoningAvailable -> EventScope.Session(event.sessionId)

            is WsEvent.MessageComplete -> EventScope.Session(event.sessionId, event.storedSessionId)

            is WsEvent.MessageDone -> EventScope.Session(event.sessionId)

            is WsEvent.TurnFinishing -> EventScope.Session(event.sessionId)

            is WsEvent.ToolStart -> EventScope.Session(event.sessionId)

            is WsEvent.ToolComplete -> EventScope.Session(event.sessionId)

            is WsEvent.ToolOutputRisk -> EventScope.Session(event.sessionId)

            is WsEvent.ToolProgress -> EventScope.Session(event.sessionId)

            is WsEvent.ToolGenerating -> EventScope.Session(event.sessionId)

            is WsEvent.SubagentEvent -> EventScope.Session(event.sessionId)

            is WsEvent.ClarifyRequest -> EventScope.Session(event.sessionId)

            is WsEvent.ClarifyExpire -> EventScope.Session(event.sessionId)

            is WsEvent.ReviewSummary -> EventScope.Session(event.sessionId)

            is WsEvent.BtwComplete -> EventScope.Session(event.sessionId)

            is WsEvent.PromptSuggestion -> EventScope.Session(event.sessionId)

            is WsEvent.ConnectionRequest -> EventScope.Session(event.snapshot.sessionId)

            is WsEvent.ConnectionUpdate -> EventScope.Session(event.snapshot.sessionId)

            is WsEvent.StatusUpdate -> EventScope.Session(event.sessionId)

            is WsEvent.SessionUsage -> EventScope.Session(event.sessionId)

            is WsEvent.SessionControlUpdated -> EventScope.Session(event.sessionId)

            is WsEvent.TodoUpdated -> EventScope.Session(event.sessionId)

            is WsEvent.ServerRequestCancelled -> EventScope.Session(event.sessionId)

            is WsEvent.ApprovalRequest -> EventScope.Session(event.sessionId)

            is WsEvent.SudoRequest -> EventScope.Session(event.sessionId)

            is WsEvent.SudoExpire -> EventScope.Session(event.sessionId)

            is WsEvent.SecretRequest -> EventScope.Session(event.sessionId)

            is WsEvent.SecretExpire -> EventScope.Session(event.sessionId)

            is WsEvent.VaultUnlockRequest -> EventScope.Session(event.sessionId)

            is WsEvent.VaultUnlockExpire -> EventScope.Session(event.sessionId)

            is WsEvent.VaultSaveLoginRequest -> EventScope.Session(event.sessionId)

            is WsEvent.VaultSaveLoginExpire -> EventScope.Session(event.sessionId)

            is WsEvent.VaultCodeRequest -> EventScope.Session(event.sessionId)

            is WsEvent.VaultCodeExpire -> EventScope.Session(event.sessionId)

            is WsEvent.ReactionEvent -> EventScope.Session(null)

            is WsEvent.MessageReactionUpdated -> EventScope.Session(event.sessionId)

            is WsEvent.PluginCard -> EventScope.Session(event.sessionId)

            is WsEvent.PluginEvent -> EventScope.Global

            is WsEvent.TranscriptResyncRequired -> EventScope.Session(event.sessionId.ifEmpty { null })
        }

    fun shouldAccept(
        event: WsEvent,
        conversation: ActiveConversation,
        allowUnscopedLegacyEvents: Boolean,
    ): Boolean =
        when (val scope = classify(event)) {
            EventScope.Global -> {
                true
            }

            is EventScope.Session -> {
                if (conversation !is ActiveConversation.Bound) {
                    false
                } else {
                    val primary = scope.sessionId?.takeIf { it.isNotBlank() }
                    val secondary = scope.secondarySessionId?.takeIf { it.isNotBlank() }
                    if (primary == null && secondary == null) {
                        event is WsEvent.ReactionEvent || allowUnscopedLegacyEvents
                    } else {
                        (primary != null && conversation.matchesSessionId(primary)) ||
                            (secondary != null && conversation.matchesSessionId(secondary))
                    }
                }
            }
        }
}
