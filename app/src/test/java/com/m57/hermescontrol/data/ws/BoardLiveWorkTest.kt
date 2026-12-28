package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.KanbanColumn
import com.m57.hermescontrol.data.model.KanbanTask
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.LiveWorkRoster
import com.m57.hermescontrol.data.model.SessionLiveStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Open Kanban cards per conversation, read from the board's `session_id`. */
class BoardLiveWorkTest {
    private fun card(
        id: String,
        status: String,
        sessionId: String?,
    ) = KanbanTask(id = id, title = id, status = status, sessionId = sessionId)

    @Test
    fun `counts open cards per session and the blocked ones among them`() {
        val columns =
            listOf(
                KanbanColumn("running", listOf(card("t1", "running", "chat-a"), card("t2", "ready", "chat-a"))),
                KanbanColumn("blocked", listOf(card("t3", "blocked", "chat-a"), card("t4", "blocked", "chat-b"))),
                KanbanColumn("done", listOf(card("t5", "done", "chat-a"), card("t6", "archived", "chat-c"))),
            )
        assertEquals(
            mapOf(
                "chat-a" to LiveWorkCounts(boardCards = 3, boardBlocked = 1),
                "chat-b" to LiveWorkCounts(boardCards = 1, boardBlocked = 1),
            ),
            BoardLiveWork.countBySession(columns),
        )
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
        val roster = LiveWorkRoster.Counts(mapOf("s1" to LiveWorkCounts(subagents = 2)))
        val board =
            mapOf(
                "s1" to LiveWorkCounts(boardCards = 1),
                "s2" to LiveWorkCounts(boardCards = 2, boardBlocked = 1),
            )
        assertEquals(
            LiveWorkRoster.Counts(
                mapOf(
                    "s1" to LiveWorkCounts(subagents = 2, boardCards = 1),
                    "s2" to LiveWorkCounts(boardCards = 2, boardBlocked = 1),
                ),
            ),
            BoardLiveWork.merge(roster, board),
        )
    }

    @Test
    fun `merge leaves the roster alone when the board read failed or is empty`() {
        val roster = LiveWorkRoster.Counts(mapOf("s1" to LiveWorkCounts(background = 1)))
        assertEquals(roster, BoardLiveWork.merge(roster, null))
        assertEquals(roster, BoardLiveWork.merge(roster, emptyMap()))
        assertEquals(LiveWorkRoster.Unavailable, BoardLiveWork.merge(LiveWorkRoster.Unavailable, null))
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
}
