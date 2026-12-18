package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.ws.WsEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatWsEventFirewallTest {
    private val nonBoundConversations =
        listOf(
            ActiveConversation.Unbound(generation = 1L),
            ActiveConversation.Draft(generation = 2L),
            ActiveConversation.Minting(generation = 3L),
        )

    @Test
    fun nonBoundConversationsDropAllSessionScopedEventsEvenWhenUnscoped() {
        val events =
            listOf(
                WsEvent.ThinkingDelta("pondering", sessionId = "sess-a"),
                WsEvent.ThinkingDelta("pondering", sessionId = null),
                WsEvent.ReasoningDelta("step", sessionId = "sess-a"),
                WsEvent.ReasoningAvailable(sessionId = "sess-a", text = "full trace"),
                WsEvent.ReasoningAvailable(sessionId = null, text = "full trace"),
                WsEvent.MessageStart(sessionId = "sess-a"),
                WsEvent.MessageToken("hello", sessionId = "sess-a"),
                WsEvent.MessageToken("hello", sessionId = null),
                WsEvent.MessageComplete("done", sessionId = "sess-a", storedSessionId = "stored-a"),
                WsEvent.ToolStart("shell", null, sessionId = "sess-a"),
                WsEvent.TodoUpdated(todos = listOf(TodoItem("1", "task", "pending")), sessionId = "sess-a"),
                WsEvent.TodoUpdated(todos = listOf(TodoItem("1", "task", "pending")), sessionId = null),
                WsEvent.SessionInfo(data = mapOf("model" to "x"), sessionId = "sess-a"),
                WsEvent.SessionInfo(data = mapOf("model" to "x"), sessionId = null),
                WsEvent.ApprovalRequest(
                    command = "rm -rf /",
                    description = "delete",
                    patternKeys = null,
                    sessionId = "sess-a",
                    requestId = "r1",
                ),
                WsEvent.SudoRequest(requestId = "s1", sessionId = "sess-a"),
                WsEvent.SecretRequest(requestId = "sec1", sessionId = "sess-a", envVar = "API_KEY"),
                WsEvent.VaultUnlockRequest(requestId = "v1", sessionId = "sess-a"),
                WsEvent.ClarifyRequest(text = "which?", options = null, sessionId = "sess-a", clarifyId = "c1"),
                WsEvent.StatusUpdate(status = "compressing", data = null, sessionId = "sess-a"),
                WsEvent.ReactionEvent(kind = "sparkle"),
            )

        for (conversation in nonBoundConversations) {
            for (event in events) {
                assertFalse(
                    "Expected $event to be dropped in $conversation",
                    ChatWsEventFirewall.shouldAccept(event, conversation, allowUnscopedLegacyEvents = true),
                )
            }
        }
    }

    @Test
    fun boundConversationMatchesBothRuntimeAndStorageIdsAndDropsForeignSessions() {
        val bound =
            ActiveConversation.Bound(
                generation = 4L,
                storageId = "stored-1",
                runtimeId = "runtime-1",
                persistence = SessionPersistence.CONFIRMED,
            )

        assertTrue(
            ChatWsEventFirewall.shouldAccept(
                WsEvent.ThinkingDelta("ok", sessionId = "runtime-1"),
                bound,
                allowUnscopedLegacyEvents = false,
            ),
        )
        assertTrue(
            ChatWsEventFirewall.shouldAccept(
                WsEvent.ReasoningAvailable(sessionId = "stored-1", text = "trace"),
                bound,
                allowUnscopedLegacyEvents = false,
            ),
        )
        assertTrue(
            ChatWsEventFirewall.shouldAccept(
                WsEvent.MessageComplete("done", sessionId = "other-runtime", storedSessionId = "stored-1"),
                bound,
                allowUnscopedLegacyEvents = false,
            ),
        )
        assertFalse(
            ChatWsEventFirewall.shouldAccept(
                WsEvent.ThinkingDelta("leak", sessionId = "runtime-other"),
                bound,
                allowUnscopedLegacyEvents = true,
            ),
        )
        assertFalse(
            ChatWsEventFirewall.shouldAccept(
                WsEvent.TodoUpdated(todos = emptyList(), sessionId = "stored-other"),
                bound,
                allowUnscopedLegacyEvents = true,
            ),
        )
    }

    @Test
    fun boundConversationGatesUnscopedEventsByLegacyFlag() {
        val bound =
            ActiveConversation.Bound(
                generation = 4L,
                storageId = "stored-1",
                runtimeId = "runtime-1",
                persistence = SessionPersistence.CONFIRMED,
            )
        val unscopedToken = WsEvent.MessageToken("hi", sessionId = null)

        assertFalse(ChatWsEventFirewall.shouldAccept(unscopedToken, bound, allowUnscopedLegacyEvents = false))
        assertTrue(ChatWsEventFirewall.shouldAccept(unscopedToken, bound, allowUnscopedLegacyEvents = true))
        assertTrue(
            ChatWsEventFirewall.shouldAccept(
                WsEvent.ReactionEvent("sparkle"),
                bound,
                allowUnscopedLegacyEvents = false,
            ),
        )
    }

    @Test
    fun globalEventsPassInAllConversationStates() {
        val globalEvents =
            listOf(
                WsEvent.GatewayReady(null),
                WsEvent.SessionUpdated(null),
                WsEvent.SessionTitle(storedSessionId = "stored-1", title = "Renamed"),
                WsEvent.RpcResult(id = "req-1", result = emptyMap<String, Any>()),
            )
        for (conversation in nonBoundConversations) {
            for (event in globalEvents) {
                assertTrue(
                    "Expected global $event to pass in $conversation",
                    ChatWsEventFirewall.shouldAccept(event, conversation, allowUnscopedLegacyEvents = false),
                )
            }
        }
    }

    @Test
    fun promptSuggestionIsSessionScoped() {
        val bound =
            ActiveConversation.Bound(
                generation = 4L,
                storageId = "stored-1",
                runtimeId = "runtime-1",
                persistence = SessionPersistence.CONFIRMED,
            )
        val matching = WsEvent.PromptSuggestion(text = "Ship it", turnId = "t-1", sessionId = "runtime-1")
        val other = WsEvent.PromptSuggestion(text = "Ship it", turnId = "t-1", sessionId = "runtime-2")

        assertTrue(ChatWsEventFirewall.shouldAccept(matching, bound, allowUnscopedLegacyEvents = false))
        assertFalse(ChatWsEventFirewall.shouldAccept(other, bound, allowUnscopedLegacyEvents = false))
        for (conversation in nonBoundConversations) {
            assertFalse(ChatWsEventFirewall.shouldAccept(matching, conversation, allowUnscopedLegacyEvents = false))
        }
    }
}
