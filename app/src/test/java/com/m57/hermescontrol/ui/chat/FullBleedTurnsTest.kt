package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.ui.chat.fullbleed.AgentEntry
import com.m57.hermescontrol.ui.chat.fullbleed.AgentStatus
import com.m57.hermescontrol.ui.chat.fullbleed.ChatTurn
import com.m57.hermescontrol.ui.chat.fullbleed.TranscriptUiState
import com.m57.hermescontrol.ui.chat.fullbleed.currentMatchMessageId
import com.m57.hermescontrol.ui.chat.fullbleed.deriveAgentStatus
import com.m57.hermescontrol.ui.chat.fullbleed.groupIntoTurns
import com.m57.hermescontrol.ui.chat.fullbleed.groupIntoTurnsWithStreaming
import com.m57.hermescontrol.ui.chat.fullbleed.matchedMessageIds
import com.m57.hermescontrol.ui.chat.fullbleed.messageIdToLazyIndex
import com.m57.hermescontrol.ui.chat.fullbleed.shouldShowChatEmptyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FullBleedTurnsTest {
    @Test
    fun `activity orb keeps a single tail through streaming gaps only during live turns`() {
        val stream = StreamingState(streamingMessage = msg("s", MessageRole.ASSISTANT, isStreaming = true))
        assertNull(deriveAgentStatus(true, stream, emptyList()))
        assertEquals(AgentStatus.Activity, deriveAgentStatus(true, stream, emptyList(), activityOrb = true))
        assertNull(deriveAgentStatus(false, stream, emptyList(), activityOrb = true))
        assertEquals(AgentStatus.Activity, deriveAgentStatus(true, StreamingState(), emptyList(), activityOrb = true))
        val thinking = StreamingState(isThinking = true)
        assertEquals(AgentStatus.Thinking, deriveAgentStatus(true, thinking, emptyList(), activityOrb = true))
    }

    private fun msg(
        id: String,
        role: MessageRole,
        content: String = "c-$id",
        toolStatus: ToolStatus? = null,
        isStreaming: Boolean = false,
    ) = ChatMessage(id = id, role = role, content = content, toolStatus = toolStatus, isStreaming = isStreaming)

    private fun entries(vararg e: AgentEntry) = ChatTurn.Agent(e.toList())

    @Test
    fun historicalRunningToolDoesNotClaimLiveActivity() {
        val messages =
            listOf(
                msg("user", MessageRole.USER),
                msg("old-tool", MessageRole.TOOL, toolStatus = ToolStatus.RUNNING)
                    .copy(toolName = "terminal", isHistoricalCache = true),
            )
        assertEquals(AgentStatus.Typing, deriveAgentStatus(true, StreamingState(), messages))
        // Live visible tool row already displays its own spinner; no duplicate tail status.
        val live = messages.map { it.copy(isHistoricalCache = false) }
        assertNull(deriveAgentStatus(true, StreamingState(), live))
        assertEquals(
            AgentStatus.Activity,
            deriveAgentStatus(true, StreamingState(), live, activityOrb = true),
        )
        // Live hidden tool has no row, so it claims the tail status.
        val hiddenLive =
            listOf(
                msg("user", MessageRole.USER),
                msg("hidden-tool", MessageRole.TOOL, toolStatus = ToolStatus.RUNNING)
                    .copy(toolName = "react_to_message", isHistoricalCache = false),
            )
        assertEquals(
            AgentStatus.Tool("react_to_message"),
            deriveAgentStatus(true, StreamingState(), hiddenLive),
        )
        assertEquals(
            AgentStatus.Tool("react_to_message"),
            deriveAgentStatus(true, StreamingState(), hiddenLive, activityOrb = true),
        )
    }

    @Test
    fun `display_kind marker is a SystemEvent entry not a user turn`() {
        val marker =
            msg("m1", MessageRole.USER, content = "[System: The active model has changed to gpt-5]")
                .copy(displayKind = "model_switch")
        val result = groupIntoTurns(listOf(marker))
        assertEquals(listOf<ChatTurn>(entries(AgentEntry.SystemEvent(marker))), result)
    }

    @Test
    fun `steer message with display_kind steer is a User turn not a SystemEvent entry`() {
        val steer =
            msg("u1", MessageRole.USER, content = "Stop and run tests")
                .copy(displayKind = "steer")
        val result = groupIntoTurns(listOf(steer))
        assertEquals(listOf<ChatTurn>(ChatTurn.User(steer)), result)
    }

    @Test
    fun `max-iterations nudge is a SystemEvent not a user bubble`() {
        // Backend persists the max-iterations notice as a plain role=user row
        // with NO display_kind (it's stripped on SessionDB persistence); the
        // mobile must still treat it as a system event so it renders with the
        // distinct system design instead of a fake user bubble.
        val content =
            "You've reached the maximum number of tool-calling iterations allowed. " +
                "Please provide a final response."
        val nudge = msg("n1", MessageRole.USER, content = content)
        val result = groupIntoTurns(listOf(nudge))
        assertEquals(
            listOf<ChatTurn>(
                entries(AgentEntry.SystemEvent(nudge.copy(displayKind = "max_iterations_reached"))),
            ),
            result,
        )
    }

    @Test
    fun `consecutive tools group without crossing prose system or user boundaries`() {
        val tools = (1..8).map { msg("t$it", MessageRole.TOOL) }
        val prose = msg("a", MessageRole.ASSISTANT)
        val system = msg("s", MessageRole.SYSTEM)
        val user = msg("u", MessageRole.USER)
        assertEquals(
            listOf(
                entries(
                    AgentEntry.ToolGroup(tools.take(2).map { AgentEntry.ToolRow(it) }),
                    AgentEntry.Prose(prose),
                    AgentEntry.ToolGroup(tools.subList(2, 4).map { AgentEntry.ToolRow(it) }),
                    AgentEntry.SystemEvent(system),
                    AgentEntry.ToolGroup(tools.subList(4, 6).map { AgentEntry.ToolRow(it) }),
                ),
                ChatTurn.User(user),
                entries(AgentEntry.ToolGroup(tools.takeLast(2).map { AgentEntry.ToolRow(it) })),
            ),
            groupIntoTurns(
                tools.take(2) + prose + tools.subList(2, 4) + system + tools.subList(4, 6) +
                    user + tools.takeLast(2),
                groupConsecutiveTools = true,
            ),
        )
    }

    @Test
    fun `empty assistant placeholders still break tool runs`() {
        val first = msg("t1", MessageRole.TOOL)
        val placeholder = msg("empty", MessageRole.ASSISTANT, content = "")
        val second = msg("t2", MessageRole.TOOL)
        assertEquals(
            listOf(entries(AgentEntry.ToolRow(first), AgentEntry.Prose(placeholder), AgentEntry.ToolRow(second))),
            groupIntoTurns(listOf(first, placeholder, second), groupConsecutiveTools = true),
        )
    }

    @Test
    fun `hidden rows draw nothing and do not break tool runs`() {
        val first = msg("t1", MessageRole.TOOL)
        val second = msg("t2", MessageRole.TOOL)
        val hiddenRows =
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.TOOL)
                .map { msg("hidden-$it", it).copy(displayKind = DisplayKind.HIDDEN) }
        val tools = listOf(AgentEntry.ToolRow(first), AgentEntry.ToolRow(second))

        assertEquals(
            listOf<ChatTurn>(entries(AgentEntry.ToolGroup(tools))),
            groupIntoTurns(listOf(first) + hiddenRows + second, groupConsecutiveTools = true),
        )
        assertEquals(emptyList<ChatTurn>(), groupIntoTurns(hiddenRows))
    }

    @Test
    fun `streaming prose preserves a settled tool group`() {
        val tools = (1..3).map { msg("t$it", MessageRole.TOOL) }
        val streaming = msg("stream", MessageRole.ASSISTANT, isStreaming = true)
        assertEquals(
            listOf(entries(AgentEntry.ToolGroup(tools.map { AgentEntry.ToolRow(it) }), AgentEntry.Prose(streaming))),
            groupIntoTurnsWithStreaming(tools, streaming, groupConsecutiveTools = true),
        )
    }

    // ── groupIntoTurnsWithStreaming ────────────────────────────────────────

    @Test
    fun `streaming message already present in messages is not duplicated`() {
        val u = msg("u1", MessageRole.USER)
        val s = msg("s1", MessageRole.ASSISTANT, content = "done", isStreaming = false)
        // Commit race: the same id exists in both messages and streamingMessage.
        val result = groupIntoTurnsWithStreaming(listOf(u, s), s.copy(isStreaming = true))
        assertEquals(
            listOf(ChatTurn.User(u), entries(AgentEntry.Prose(s))),
            result,
        )
    }

    // ── deriveAgentStatus ──────────────────────────────────────────────────

    @Test
    fun `reasoning with visible reasoning card does not duplicate thinking status`() {
        val streaming =
            msg("s1", MessageRole.ASSISTANT, content = "", isStreaming = true)
                .copy(reasoningText = "Analyzing the request...")
        assertNull(
            deriveAgentStatus(
                isAgentTyping = true,
                streamingState =
                    StreamingState(
                        streamingMessage = streaming,
                        isReasoning = true,
                        reasoningText = "Analyzing the request...",
                    ),
                messages = emptyList(),
            ),
        )
    }

    @Test
    fun `stale running tool from a previous turn is ignored`() {
        val messages =
            listOf(
                msg("old-user", MessageRole.USER),
                msg("old-tool", MessageRole.TOOL, toolStatus = ToolStatus.RUNNING).copy(toolName = "terminal"),
                msg("old-assistant", MessageRole.ASSISTANT, content = "previous response"),
                msg("new-user", MessageRole.USER),
            )
        assertEquals(
            AgentStatus.Typing,
            deriveAgentStatus(
                isAgentTyping = true,
                streamingState = StreamingState(),
                messages = messages,
            ),
        )
    }

    @Test
    fun `visible running tool in current turn does not duplicate tail status`() {
        val messages =
            listOf(
                msg("old-user", MessageRole.USER),
                msg("old-tool", MessageRole.TOOL, toolStatus = ToolStatus.COMPLETED).copy(toolName = "terminal"),
                msg("old-assistant", MessageRole.ASSISTANT, content = "previous response"),
                msg("new-user", MessageRole.USER),
                msg("current-tool", MessageRole.TOOL, toolStatus = ToolStatus.RUNNING).copy(toolName = "web_search"),
            )
        assertNull(
            deriveAgentStatus(
                isAgentTyping = true,
                streamingState = StreamingState(),
                messages = messages,
            ),
        )
    }

    @Test
    fun `hidden running tool in current turn surfaces tail tool status`() {
        val messages =
            listOf(
                msg("new-user", MessageRole.USER),
                msg("hidden-tool", MessageRole.TOOL, toolStatus = ToolStatus.RUNNING)
                    .copy(toolName = "react_to_message"),
            )
        assertEquals(
            AgentStatus.Tool("react_to_message"),
            deriveAgentStatus(
                isAgentTyping = true,
                streamingState = StreamingState(),
                messages = messages,
            ),
        )
    }

    @Test
    fun `inactive generation ignores even a running historical tool`() {
        val messages =
            listOf(
                msg("old-user", MessageRole.USER),
                msg("old-tool", MessageRole.TOOL, toolStatus = ToolStatus.RUNNING).copy(toolName = "terminal"),
            )
        assertNull(
            deriveAgentStatus(
                isAgentTyping = false,
                streamingState = StreamingState(),
                messages = messages,
            ),
        )
    }

    // ── messageIdToLazyIndex ───────────────────────────────────────────────

    // ── currentMatchMessageId / matchedMessageIds ─────────────────────────

    @Test
    fun `react_to_message tool rows are hidden but other tools stay`() {
        val messages =
            listOf(
                msg("u1", MessageRole.USER),
                msg("react", MessageRole.TOOL).copy(toolName = "react_to_message"),
                msg("term", MessageRole.TOOL).copy(toolName = "terminal"),
                msg("a1", MessageRole.ASSISTANT),
            )
        val agent = groupIntoTurns(messages).filterIsInstance<ChatTurn.Agent>().single()
        assertEquals(
            listOf("term", "a1"),
            agent.entries.map {
                when (it) {
                    is AgentEntry.Prose -> it.message.id
                    is AgentEntry.ToolRow -> it.message.id
                    is AgentEntry.ToolGroup -> it.entries.joinToString { row -> row.message.id }
                    is AgentEntry.SystemEvent -> it.message.id
                }
            },
        )
        assertEquals(emptyList<SearchMatch>(), ChatSearchController().findMatches(messages.take(2), "react").matches)
    }

    @Test
    fun `turn finishing surfaces Finishing status even over visible streaming prose`() {
        val finishing =
            StreamingState(
                streamingMessage = msg("a1", MessageRole.ASSISTANT).copy(content = "Final answer", isStreaming = true),
                isFinishing = true,
            )
        assertEquals(AgentStatus.Finishing, deriveAgentStatus(true, finishing, emptyList()))
        assertEquals(AgentStatus.Finishing, deriveAgentStatus(true, finishing, emptyList(), activityOrb = true))
        assertNull(deriveAgentStatus(false, finishing, emptyList()))
    }

    @Test
    fun `local model load and prefill progress surface ModelProgress until prose or finishing`() {
        val loading = LocalModelProgress.LoadingModel(model = "qwen3", percent = 42)
        val loadingState = StreamingState(isThinking = true, localModelProgress = loading)
        assertEquals(AgentStatus.ModelProgress(loading), deriveAgentStatus(true, loadingState, emptyList()))
        assertEquals(
            AgentStatus.ModelProgress(loading),
            deriveAgentStatus(true, loadingState, emptyList(), activityOrb = true),
        )
        assertNull(deriveAgentStatus(false, loadingState, emptyList()))

        val withProse =
            loadingState.copy(
                streamingMessage = msg("a1", MessageRole.ASSISTANT).copy(content = "Answer", isStreaming = true),
            )
        assertNull(deriveAgentStatus(true, withProse, emptyList()))

        val finishing = loadingState.copy(isFinishing = true)
        assertEquals(AgentStatus.Finishing, deriveAgentStatus(true, finishing, emptyList()))
    }

    @Test
    fun `network wait surfaces NetworkWait until local model progress, prose, or finishing`() {
        val waitState = StreamingState(isThinking = true, networkWaitHost = "api.example.com:443")
        assertEquals(
            AgentStatus.NetworkWait("api.example.com:443"),
            deriveAgentStatus(true, waitState, emptyList()),
        )
        assertEquals(
            AgentStatus.NetworkWait("api.example.com:443"),
            deriveAgentStatus(true, waitState, emptyList(), activityOrb = true),
        )
        assertNull(deriveAgentStatus(false, waitState, emptyList()))

        val withProse =
            waitState.copy(
                streamingMessage = msg("a1", MessageRole.ASSISTANT).copy(content = "Back online", isStreaming = true),
            )
        assertNull(deriveAgentStatus(true, withProse, emptyList()))

        val finishing = waitState.copy(isFinishing = true)
        assertEquals(AgentStatus.Finishing, deriveAgentStatus(true, finishing, emptyList()))
    }

    @Test
    fun `legacy Session created marker is hidden while Session branched remains visible`() {
        val created = msg("s1", MessageRole.SYSTEM).copy(content = "Session created")
        val branched = msg("s2", MessageRole.SYSTEM).copy(content = "Session branched")
        val user = msg("u1", MessageRole.USER).copy(content = "Hello")

        val turns = groupIntoTurns(listOf(created, branched, user))
        assertEquals(2, turns.size)
        val systemEntries = (turns[0] as ChatTurn.Agent).entries
        assertEquals(1, systemEntries.size)
        assertEquals("Session branched", (systemEntries[0] as AgentEntry.SystemEvent).message.content)
        assertEquals("Hello", (turns[1] as ChatTurn.User).message.content)

        val emptyWithCreatedOnly =
            TranscriptUiState.resolve(
                ChatUiState(messages = listOf(created)),
                ChatTimelineState(),
                StreamingState(),
                null,
                null,
            )
        assertEquals(true, shouldShowChatEmptyState(emptyWithCreatedOnly, hasReplyError = false))
    }
}
