package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.KanbanColumn
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.LiveWorkRoster
import com.m57.hermescontrol.data.model.SessionLiveStatus

/**
 * Open Kanban cards per conversation. A card records the conversation that filed it in `session_id`, and
 * decomposer children inherit it, so one board read shows which conversations still wait on the board after
 * their own turn ended.
 */
object BoardLiveWork {
    private val CLOSED = setOf("done", "archived")
    private const val BLOCKED = "blocked"

    /** Open and blocked card counts keyed by stored session id; cards without a session id are skipped. */
    fun countBySession(columns: List<KanbanColumn>): Map<String, LiveWorkCounts> {
        val counts = mutableMapOf<String, LiveWorkCounts>()
        for (task in columns.asSequence().flatMap { it.tasks.asSequence() }.distinctBy { it.id }) {
            val sessionId = task.sessionId?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val status = task.status.trim().lowercase()
            if (status in CLOSED) continue
            val current = counts[sessionId] ?: LiveWorkCounts()
            counts[sessionId] =
                current.copy(
                    boardCards = current.boardCards + 1,
                    boardBlocked = current.boardBlocked + if (status == BLOCKED) 1 else 0,
                )
        }
        return counts
    }

    /**
     * Adds [board] counts to a roster read. A gateway without `subagent.roster` still reports board work; a failed
     * board read ([board] null) leaves the roster as it is, so neither source hides the other.
     */
    fun merge(
        roster: LiveWorkRoster,
        board: Map<String, LiveWorkCounts>?,
    ): LiveWorkRoster {
        if (board.isNullOrEmpty()) return roster
        val base = (roster as? LiveWorkRoster.Counts)?.bySessionId.orEmpty()
        val merged = base.toMutableMap()
        for ((sessionId, work) in board) {
            val existing = merged[sessionId] ?: LiveWorkCounts()
            merged[sessionId] = existing.copy(boardCards = work.boardCards, boardBlocked = work.boardBlocked)
        }
        return LiveWorkRoster.Counts(merged)
    }

    /**
     * The status a session row shows. A conversation that handed its work to the board ended its own turn, so its
     * unseen-finished mark would read as "done" while cards still run: hide [SessionLiveStatus.DONE] until they close.
     */
    fun statusShownWith(
        status: SessionLiveStatus?,
        work: LiveWorkCounts?,
    ): SessionLiveStatus? = if (status == SessionLiveStatus.DONE && (work?.boardCards ?: 0) > 0) null else status
}
