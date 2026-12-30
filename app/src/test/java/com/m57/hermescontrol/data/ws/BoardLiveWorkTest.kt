package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.KanbanColumn
import com.m57.hermescontrol.data.model.KanbanTask
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.SessionLiveStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Open Kanban cards per conversation, read from the board's `session_id`. */
class BoardLiveWorkTest {
    private fun card(
        id: String,
        status: String,
        sessionId: String?,
        blockKind: String? = null,
    ) = KanbanTask(id = id, title = id, status = status, sessionId = sessionId, blockKind = blockKind)

    @Test
    fun `counts open cards per session and the running and needs-input ones among them`() {
        val columns =
            listOf(
                KanbanColumn("running", listOf(card("t1", "running", "chat-a"), card("t2", "ready", "chat-a"))),
                KanbanColumn(
                    "blocked",
                    listOf(
                        card("t3", "blocked", "chat-a", "needs_input"),
                        card("t4", "blocked", "chat-b", "capability"),
                    ),
                ),
                KanbanColumn("done", listOf(card("t5", "done", "chat-a"), card("t6", "archived", "chat-c"))),
            )
        assertEquals(
            mapOf(
                "chat-a" to LiveWorkCounts(boardCards = 3, boardNeedsInput = 1, boardWorking = 1),
                "chat-b" to LiveWorkCounts(boardCards = 1, boardNeedsInput = 1),
            ),
            BoardLiveWork.countBySession(columns),
        )
    }

    @Test
    fun `every block but a transient failure waits on the user, and a kind left after an unblock is ignored`() {
        val columns =
            listOf(
                KanbanColumn(
                    "blocked",
                    listOf(
                        card("t1", "blocked", "s", "transient"),
                        // Untyped: gateways before block_kind, or the failure breaker. Still waits on the user.
                        card("t2", "blocked", "s", null),
                        card("t3", "blocked", "s", "some_future_kind"),
                    ),
                ),
                // The gateway keeps block_kind after an unblock: this todo card no longer waits on anyone.
                KanbanColumn("todo", listOf(card("t4", "todo", "s", "needs_input"))),
            )
        assertEquals(
            mapOf("s" to LiveWorkCounts(boardCards = 4, boardNeedsInput = 2)),
            BoardLiveWork.countBySession(columns),
        )
    }

    @Test
    fun `a card in review is held by a worker, a queued card is not`() {
        val columns =
            listOf(
                KanbanColumn("review", listOf(card("t1", "review", "s"))),
                KanbanColumn("ready", listOf(card("t2", "ready", "s"), card("t3", "scheduled", "s"))),
                KanbanColumn("triage", listOf(card("t4", "triage", "s"))),
            )
        val counts = BoardLiveWork.countBySession(columns).getValue("s")
        assertEquals(LiveWorkCounts(boardCards = 4, boardWorking = 1), counts)
        assertTrue(counts.isLive)
        assertFalse(LiveWorkCounts(boardCards = 3).isLive)
    }

    @Test
    fun `skips cards without a session and counts a card listed twice once`() {
        val columns =
            listOf(
                KanbanColumn(
                    "todo",
                    listOf(card("t1", "todo", null), card("t2", "todo", " "), card("t3", "triage", "s")),
                ),
                KanbanColumn("triage", listOf(card("t3", "triage", "s"))),
            )
        assertEquals(mapOf("s" to LiveWorkCounts(boardCards = 1)), BoardLiveWork.countBySession(columns))
    }

    @Test
    fun `merge adds board counts to roster rows and new sessions`() {
        val roster = mapOf("s1" to LiveWorkCounts(subagents = 2))
        val board =
            mapOf(
                "s1" to LiveWorkCounts(boardCards = 1),
                "s2" to LiveWorkCounts(boardCards = 2, boardNeedsInput = 1, boardWorking = 1),
            )
        assertEquals(
            mapOf(
                "s1" to LiveWorkCounts(subagents = 2, boardCards = 1),
                "s2" to LiveWorkCounts(boardCards = 2, boardNeedsInput = 1, boardWorking = 1),
            ),
            BoardLiveWork.merge(roster, board),
        )
    }

    @Test
    fun `merge with no board cards is the roster`() {
        val roster = mapOf("s1" to LiveWorkCounts(background = 1))
        assertEquals(roster, BoardLiveWork.merge(roster, emptyMap()))
        assertEquals(
            mapOf("s2" to LiveWorkCounts(boardCards = 1)),
            BoardLiveWork.merge(
                emptyMap(),
                mapOf("s2" to LiveWorkCounts(boardCards = 1)),
            ),
        )
    }

    @Test
    fun `open board cards hide only the finished badge`() {
        val open = LiveWorkCounts(boardCards = 1)
        assertNull(BoardLiveWork.statusShownWith(SessionLiveStatus.DONE, open))
        assertEquals(SessionLiveStatus.DONE, BoardLiveWork.statusShownWith(SessionLiveStatus.DONE, LiveWorkCounts()))
        assertEquals(SessionLiveStatus.DONE, BoardLiveWork.statusShownWith(SessionLiveStatus.DONE, null))
        assertEquals(SessionLiveStatus.FAILED, BoardLiveWork.statusShownWith(SessionLiveStatus.FAILED, open))
        assertEquals(SessionLiveStatus.WAITING, BoardLiveWork.statusShownWith(SessionLiveStatus.WAITING, open))
    }

    @Test
    fun `a card waiting on the user reads needs input over the conversation's own status`() {
        val needsInput = LiveWorkCounts(boardCards = 2, boardNeedsInput = 1)
        assertEquals(SessionLiveStatus.WAITING, BoardLiveWork.statusShownWith(null, needsInput))
        assertEquals(SessionLiveStatus.WAITING, BoardLiveWork.statusShownWith(SessionLiveStatus.WORKING, needsInput))
        assertEquals(SessionLiveStatus.WAITING, BoardLiveWork.statusShownWith(SessionLiveStatus.DONE, needsInput))
        assertEquals(SessionLiveStatus.WAITING, BoardLiveWork.statusShownWith(SessionLiveStatus.FAILED, needsInput))
        // A prompt the conversation itself shows names the reason, so it is kept.
        assertEquals(
            SessionLiveStatus.WAITING_APPROVAL,
            BoardLiveWork.statusShownWith(SessionLiveStatus.WAITING_APPROVAL, needsInput),
        )
        // Open cards that are not waiting on the user change nothing.
        assertNull(BoardLiveWork.statusShownWith(null, LiveWorkCounts(boardCards = 1, boardWorking = 1)))
        assertEquals(
            SessionLiveStatus.WORKING,
            BoardLiveWork.statusShownWith(SessionLiveStatus.WORKING, LiveWorkCounts(boardCards = 1)),
        )
    }
}
