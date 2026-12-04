package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.chat.fullbleed.AgentEntry
import com.m57.hermescontrol.ui.chat.fullbleed.AgentStatus
import com.m57.hermescontrol.ui.chat.fullbleed.ChatTurn
import com.m57.hermescontrol.ui.chat.fullbleed.currentMatchMessageId
import com.m57.hermescontrol.ui.chat.fullbleed.deriveAgentStatus
import com.m57.hermescontrol.ui.chat.fullbleed.groupIntoTurns
import com.m57.hermescontrol.ui.chat.fullbleed.groupIntoTurnsWithStreaming
import com.m57.hermescontrol.ui.chat.fullbleed.matchedMessageIds
import com.m57.hermescontrol.ui.chat.fullbleed.messageIdToLazyIndex
import com.m57.hermescontrol.ui.chat.fullbleed.toolStatusLabelRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FullBleedTurnsTest {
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
        assertNull(
            deriveAgentStatus(true, StreamingState(), messages.map { it.copy(isHistoricalCache = false) }),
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
    }

    @Test
    fun `empty list produces no turns`() {
        assertEquals(emptyList<ChatTurn>(), groupIntoTurns(emptyList()))
    }

    @Test
    fun `single user message is its own turn`() {
        val m = msg("u1", MessageRole.USER)
        assertEquals(listOf<ChatTurn>(ChatTurn.User(m)), groupIntoTurns(listOf(m)))
    }

    @Test
    fun `single assistant message is an agent turn with prose`() {
        val m = msg("a1", MessageRole.ASSISTANT)
        assertEquals(listOf<ChatTurn>(entries(AgentEntry.Prose(m))), groupIntoTurns(listOf(m)))
    }

    @Test
    fun `user then assistant-tool-assistant groups into user turn plus agent turn`() {
        val u = msg("u1", MessageRole.USER)
        val a1 = msg("a1", MessageRole.ASSISTANT)
        val t = msg("t1", MessageRole.TOOL, toolStatus = ToolStatus.COMPLETED)
        val a2 = msg("a2", MessageRole.ASSISTANT)
        val result = groupIntoTurns(listOf(u, a1, t, a2))
        assertEquals(
            listOf(
                ChatTurn.User(u),
                entries(AgentEntry.Prose(a1), AgentEntry.ToolRow(t), AgentEntry.Prose(a2)),
            ),
            result,
        )
    }

    @Test
    fun `two consecutive user messages produce two user turns`() {
        val u1 = msg("u1", MessageRole.USER)
        val u2 = msg("u2", MessageRole.USER)
        assertEquals(listOf(ChatTurn.User(u1), ChatTurn.User(u2)), groupIntoTurns(listOf(u1, u2)))
    }

    @Test
    fun `leading tool and system messages before any assistant become an agent turn`() {
        val t = msg("t0", MessageRole.TOOL, toolStatus = ToolStatus.COMPLETED)
        val s = msg("s0", MessageRole.SYSTEM)
        val a = msg("a0", MessageRole.ASSISTANT)
        val result = groupIntoTurns(listOf(t, s, a))
        assertEquals(
            listOf(entries(AgentEntry.ToolRow(t), AgentEntry.SystemEvent(s), AgentEntry.Prose(a))),
            result,
        )
    }

    @Test
    fun `system event is preserved as a SystemEvent entry not prose`() {
        val s = msg("s1", MessageRole.SYSTEM, content = "Self-improvement review: patched skill")
        val result = groupIntoTurns(listOf(s))
        assertEquals(listOf(entries(AgentEntry.SystemEvent(s))), result)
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
    fun `local feedback display kind remains assistant prose`() {
        val feedback =
            msg("a1", MessageRole.ASSISTANT, content = "Command completed successfully")
                .copy(displayKind = "local_feedback")
        val result = groupIntoTurns(listOf(feedback))

        assertEquals(listOf<ChatTurn>(entries(AgentEntry.Prose(feedback))), result)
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
    fun `marker between assistant and user does not close the agent turn`() {
        val a = msg("a1", MessageRole.ASSISTANT)
        val marker =
            msg("m1", MessageRole.USER, content = "marker")
                .copy(displayKind = "personality_switch")
        val u = msg("u1", MessageRole.USER)
        val result = groupIntoTurns(listOf(a, marker, u))
        assertEquals(
            listOf(
                entries(AgentEntry.Prose(a), AgentEntry.SystemEvent(marker)),
                ChatTurn.User(u),
            ),
            result,
        )
    }

    @Test
    fun `marker only closes nothing and trailing marker lands in agent turn`() {
        val u = msg("u1", MessageRole.USER)
        val marker =
            msg("m1", MessageRole.USER, content = "marker")
                .copy(displayKind = "auto_continue")
        val result = groupIntoTurns(listOf(u, marker))
        assertEquals(
            listOf(ChatTurn.User(u), entries(AgentEntry.SystemEvent(marker))),
            result,
        )
    }

    @Test
    fun `user message closes the current agent turn`() {
        val a1 = msg("a1", MessageRole.ASSISTANT)
        val u = msg("u1", MessageRole.USER)
        val a2 = msg("a2", MessageRole.ASSISTANT)
        val result = groupIntoTurns(listOf(a1, u, a2))
        assertEquals(
            listOf(
                entries(AgentEntry.Prose(a1)),
                ChatTurn.User(u),
                entries(AgentEntry.Prose(a2)),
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
    fun `consecutive tools stay individual rows when grouping is disabled`() {
        val tools = (1..3).map { msg("t$it", MessageRole.TOOL) }
        assertEquals(
            listOf(entries(AgentEntry.ToolRow(tools[0]), AgentEntry.ToolRow(tools[1]), AgentEntry.ToolRow(tools[2]))),
            groupIntoTurns(tools, groupConsecutiveTools = false),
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
    fun `null streaming message falls back to plain grouping`() {
        val u = msg("u1", MessageRole.USER)
        val a = msg("a1", MessageRole.ASSISTANT)
        assertEquals(
            groupIntoTurns(listOf(u, a)),
            groupIntoTurnsWithStreaming(listOf(u, a), null),
        )
    }

    @Test
    fun `streaming prose appends to the current agent turn`() {
        val u = msg("u1", MessageRole.USER)
        val t = msg("t1", MessageRole.TOOL, toolStatus = ToolStatus.COMPLETED)
        val s = msg("s1", MessageRole.ASSISTANT, content = "partial", isStreaming = true)
        val result = groupIntoTurnsWithStreaming(listOf(u, t), s)
        assertEquals(
            listOf(ChatTurn.User(u), entries(AgentEntry.ToolRow(t), AgentEntry.Prose(s))),
            result,
        )
    }

    @Test
    fun `streaming prose after a user turn opens a new agent turn`() {
        val u = msg("u1", MessageRole.USER)
        val s = msg("s1", MessageRole.ASSISTANT, content = "partial", isStreaming = true)
        val result = groupIntoTurnsWithStreaming(listOf(u), s)
        assertEquals(
            listOf(ChatTurn.User(u), entries(AgentEntry.Prose(s))),
            result,
        )
    }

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

    @Test
    fun `empty messages with streaming produce a single agent turn`() {
        val s = msg("s1", MessageRole.ASSISTANT, content = "partial", isStreaming = true)
        assertEquals(listOf(entries(AgentEntry.Prose(s))), groupIntoTurnsWithStreaming(emptyList(), s))
    }

    // ── deriveAgentStatus ──────────────────────────────────────────────────

    @Test
    fun `agent typing with no visible content shows dots`() {
        assertEquals(
            AgentStatus.Typing,
            deriveAgentStatus(
                isAgentTyping = true,
                streamingState = StreamingState(),
                messages = emptyList(),
            ),
        )
    }

    @Test
    fun `reasoning without visible card shows thinking status`() {
        assertEquals(
            AgentStatus.Thinking,
            deriveAgentStatus(
                isAgentTyping = true,
                streamingState = StreamingState(isReasoning = true),
                messages = emptyList(),
            ),
        )
    }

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
    fun `visible streaming content removes the temporary status`() {
        val streaming = msg("s1", MessageRole.ASSISTANT, content = "answer", isStreaming = true)
        assertNull(
            deriveAgentStatus(
                isAgentTyping = true,
                streamingState = StreamingState(streamingMessage = streaming, isThinking = true),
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
    fun `completed current turn tool falls back to dots`() {
        val messages =
            listOf(
                msg("new-user", MessageRole.USER),
                msg(
                    "completed-tool",
                    MessageRole.TOOL,
                    toolStatus = ToolStatus.COMPLETED,
                ).copy(toolName = "web_search"),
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
    fun `timeline marker does not create a new tool-status turn`() {
        val marker =
            msg("marker", MessageRole.USER, content = "model changed")
                .copy(displayKind = "model_switch")
        val messages =
            listOf(
                msg("new-user", MessageRole.USER),
                marker,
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
    fun `browser tools use browsing label while read_file keeps file label`() {
        assertEquals(R.string.chat_agent_status_browsing, toolStatusLabelRes("browser_navigate"))
        assertEquals(R.string.chat_agent_status_browsing, toolStatusLabelRes("web_extract"))
        assertEquals(R.string.chat_agent_status_reading, toolStatusLabelRes("read_file"))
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

    @Test
    fun `lazy index maps simple user turns one to one`() {
        val u1 = msg("u1", MessageRole.USER)
        val u2 = msg("u2", MessageRole.USER)
        val map = messageIdToLazyIndex(groupIntoTurns(listOf(u1, u2)))
        assertEquals(2, map.size)
        assertEquals(0, map["u1"])
        assertEquals(1, map["u2"])
    }

    @Test
    fun `lazy index accounts for the reasoning hoist item`() {
        val a1 = ChatMessage(id = "a1", role = MessageRole.ASSISTANT, content = "prose", reasoningText = "thinking")
        val t1 = msg("t1", MessageRole.TOOL)
        val a2 = msg("a2", MessageRole.ASSISTANT)
        val map = messageIdToLazyIndex(groupIntoTurns(listOf(a1, t1, a2)))
        // reasoning-a1 item at lazy 0, prose a1 at 1, tool t1 at 2, prose a2 at 3
        assertEquals(1, map["a1"])
        assertEquals(3, map["a2"])
        // tool rows are items but never map (not searchable).
        assertNull(map["t1"])
    }

    @Test
    fun `lazy index skips empty assistant placeholders`() {
        val u1 = msg("u1", MessageRole.USER)
        val placeholder = msg("empty", MessageRole.ASSISTANT, content = "", isStreaming = true)
        val tool = msg("t1", MessageRole.TOOL)
        val answer = msg("a1", MessageRole.ASSISTANT, content = "answer")
        val map = messageIdToLazyIndex(groupIntoTurns(listOf(u1, placeholder, tool, answer)))
        // user u1 at 0, empty assistant omitted, tool at 1, answer at 2.
        assertEquals(0, map["u1"])
        assertEquals(2, map["a1"])
        assertNull(map["empty"])
    }

    @Test
    fun `lazy index offsets by leading items`() {
        val u1 = msg("u1", MessageRole.USER)
        val u2 = msg("u2", MessageRole.USER)
        // loading-older spinner occupies lazy item 0.
        val map = messageIdToLazyIndex(groupIntoTurns(listOf(u1, u2)), leadingItems = 1)
        assertEquals(1, map["u1"])
        assertEquals(2, map["u2"])
    }

    // ── currentMatchMessageId / matchedMessageIds ─────────────────────────

    @Test
    fun `currentMatchMessageId resolves once for the current index`() {
        val u1 = msg("u1", MessageRole.USER)
        val a1 = msg("a1", MessageRole.ASSISTANT)
        val msgs = listOf(u1, a1)
        assertEquals("a1", currentMatchMessageId(msgs, listOf(0, 1), 1))
        assertEquals("u1", currentMatchMessageId(msgs, listOf(0, 1), 0))
        assertNull(currentMatchMessageId(msgs, listOf(0, 1), -1))
        assertNull(currentMatchMessageId(msgs, emptyList(), 0))
        assertNull(currentMatchMessageId(msgs, listOf(9), 0))
    }

    @Test
    fun `matchedMessageIds returns unique ids for match indices`() {
        val u1 = msg("u1", MessageRole.USER)
        val a1 = msg("a1", MessageRole.ASSISTANT)
        val a2 = msg("a2", MessageRole.ASSISTANT)
        val msgs = listOf(u1, a1, a2)
        assertEquals(setOf("u1", "a2"), matchedMessageIds(msgs, listOf(0, 2, 0)))
        assertEquals(emptySet<String>(), matchedMessageIds(msgs, listOf(9)))
    }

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
}
