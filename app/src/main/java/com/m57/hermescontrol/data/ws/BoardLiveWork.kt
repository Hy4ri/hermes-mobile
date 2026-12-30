package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.KanbanBlockKind
import com.m57.hermescontrol.data.model.KanbanColumn
import com.m57.hermescontrol.data.model.KanbanStatus
import com.m57.hermescontrol.data.model.KanbanTask
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.SessionLiveStatus

/**
 * Open Kanban cards per conversation. A card records the conversation that filed it in `session_id`, and
 * decomposer children inherit it, so one board read shows which conversations still wait on the board after
 * their own turn ended.
 */
object BoardLiveWork {
    /** Statuses whose card a worker holds right now: running, or claimed for review. */
    private val WORKER_HELD = setOf(KanbanStatus.RUNNING, KanbanStatus.REVIEW)

    /**
     * A blocked card waits on the user unless the gateway typed it as a transient failure. An untyped block counts:
     * gateways before `block_kind` (and the failure breaker) block cards with no kind, and #2186 showed those
     * conversations as waiting.
     */
    private fun waitsOnUser(task: KanbanTask): Boolean {
        val kind = KanbanBlockKind.of(task.status, task.blockKind) ?: return false
        return kind != KanbanBlockKind.TRANSIENT
    }

    /**
     * Open card counts keyed by stored session id, with the cards that wait on the user and the ones a worker holds
     * among them; cards without a session id are skipped.
     */
    fun countBySession(columns: List<KanbanColumn>): Map<String, LiveWorkCounts> =
        columns
            .asSequence()
            .flatMap { it.tasks.asSequence() }
            .distinctBy { it.id }
            .mapNotNull { task ->
                val sessionId = task.sessionId?.trim()?.takeIf { it.isNotEmpty() }
                val status = task.status.trim().lowercase()
                if (sessionId == null || status in KanbanStatus.CLOSED) null else sessionId to task
            }.groupBy({ it.first }, { it.second })
            .mapValues { (_, tasks) ->
                LiveWorkCounts(
                    boardCards = tasks.size,
                    boardNeedsInput = tasks.count { waitsOnUser(it) },
                    boardWorking = tasks.count { it.status.trim().lowercase() in WORKER_HELD },
                )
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
            merged[sessionId] =
                existing.copy(
                    boardCards = work.boardCards,
                    boardNeedsInput = work.boardNeedsInput,
                    boardWorking = work.boardWorking,
                )
        }
        return merged
    }

    /**
     * A card that waits on the user outranks the conversation's own status: it reads "Needs input" rather than
     * running, done or failed. A prompt the conversation already shows (approval, clarify, input) is kept.
     */
    fun withBoardNeedsInput(
        status: SessionLiveStatus?,
        work: LiveWorkCounts?,
    ): SessionLiveStatus? =
        if ((work?.boardNeedsInput ?: 0) > 0 && status?.isWaiting != true) SessionLiveStatus.WAITING else status

    /**
     * The status a session row shows. A card waiting on the user reads "Needs input" ([withBoardNeedsInput]). A
     * conversation that handed its work to the board ended its own turn, so its unseen-finished mark would read as
     * "done" while cards are still open: hide [SessionLiveStatus.DONE] until they close.
     */
    fun statusShownWith(
        status: SessionLiveStatus?,
        work: LiveWorkCounts?,
    ): SessionLiveStatus? {
        val shown = withBoardNeedsInput(status, work)
        return if (shown == SessionLiveStatus.DONE && (work?.boardCards ?: 0) > 0) null else shown
    }
}
