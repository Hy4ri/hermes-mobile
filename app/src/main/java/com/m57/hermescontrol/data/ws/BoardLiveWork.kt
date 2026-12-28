package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.KanbanColumn
import com.m57.hermescontrol.data.model.LiveWorkCounts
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
    fun countBySession(columns: List<KanbanColumn>): Map<String, LiveWorkCounts> =
        columns
            .asSequence()
            .flatMap { it.tasks.asSequence() }
            .distinctBy { it.id }
            .mapNotNull { task ->
                val sessionId = task.sessionId?.trim()?.takeIf { it.isNotEmpty() }
                val status = task.status.trim().lowercase()
                if (sessionId == null || status in CLOSED) null else sessionId to status
            }.groupBy({ it.first }, { it.second })
            .mapValues { (_, statuses) ->
                LiveWorkCounts(boardCards = statuses.size, boardBlocked = statuses.count { it == BLOCKED })
            }

    /**
     * Roster counts with each conversation's board counts added. The two are read and kept apart, so a roster
     * failure or a gateway without `subagent.roster` never hides board work, and the reverse.
     */
    fun merge(
        roster: Map<String, LiveWorkCounts>,
        board: Map<String, LiveWorkCounts>,
    ): Map<String, LiveWorkCounts> {
        if (board.isEmpty()) return roster
        val merged = roster.toMutableMap()
        for ((sessionId, work) in board) {
            val existing = merged[sessionId] ?: LiveWorkCounts()
            merged[sessionId] = existing.copy(boardCards = work.boardCards, boardBlocked = work.boardBlocked)
        }
        return merged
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
