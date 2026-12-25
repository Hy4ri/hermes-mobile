package com.m57.hermescontrol.ui.sessions

import com.m57.hermescontrol.data.model.ActiveSessionItem
import com.m57.hermescontrol.data.model.SessionLiveStatus

/**
 * Ranked session activity row shared by Inbox and the drawer Activity section.
 *
 * [title] is null when neither the live snapshot nor cached History metadata has a usable title;
 * callers decide the display fallback (e.g. localized "Untitled" in the drawer).
 */
data class SessionActivityItem(
    val sessionId: String,
    val title: String?,
    val status: SessionLiveStatus,
    val source: String? = null,
    val lastActive: Double? = null,
)

/** Visible slice plus overflow count for bounded UI containers like the navigation drawer. */
data class RankedActivitySlice(
    val visible: List<SessionActivityItem>,
    val overflowCount: Int,
) {
    val totalCount: Int get() = visible.size + overflowCount
}

/**
 * Pure ranking and title resolution for live and unseen-finished sessions.
 *
 * Order: waiting (approval -> clarify -> generic) -> working -> failed -> done, then most recently
 * active first, then session id for deterministic tie-breaking. Live gateway statuses always
 * override persisted [SessionAttentionStore] marks for the same session.
 */
object SessionActivityRanker {
    const val DEFAULT_DRAWER_LIMIT = 5

    fun rank(
        liveStatuses: Map<String, SessionLiveStatus>,
        attentionMarks: Map<String, SessionLiveStatus>,
        meta: Map<String, ActiveSessionItem> = emptyMap(),
        cachedTitles: Map<String, String> = emptyMap(),
        cachedLastActive: Map<String, Double> = emptyMap(),
    ): List<SessionActivityItem> {
        val allIds = (liveStatuses.keys + attentionMarks.keys).distinct()
        return allIds
            .mapNotNull { sessionId ->
                val status = liveStatuses[sessionId] ?: attentionMarks[sessionId] ?: return@mapNotNull null
                val sessionMeta = meta[sessionId]
                val title =
                    sessionMeta?.title?.trim()?.takeIf { it.isNotEmpty() }
                        ?: cachedTitles[sessionId]?.trim()?.takeIf { it.isNotEmpty() }
                val lastActive =
                    sessionMeta?.lastActive?.takeIf { it > 0.0 }
                        ?: cachedLastActive[sessionId]?.takeIf { it > 0.0 }
                SessionActivityItem(
                    sessionId = sessionId,
                    title = title,
                    status = status,
                    source = sessionMeta?.source,
                    lastActive = lastActive,
                )
            }.sortedWith(
                compareBy<SessionActivityItem> { statusPriority(it.status) }
                    .thenByDescending { it.lastActive ?: 0.0 }
                    .thenBy { it.sessionId },
            )
    }

    fun slice(
        items: List<SessionActivityItem>,
        limit: Int = DEFAULT_DRAWER_LIMIT,
    ): RankedActivitySlice {
        val safeLimit = limit.coerceAtLeast(0)
        return if (items.size <= safeLimit) {
            RankedActivitySlice(visible = items, overflowCount = 0)
        } else {
            RankedActivitySlice(
                visible = items.take(safeLimit),
                overflowCount = items.size - safeLimit,
            )
        }
    }

    /** Highest-urgency status for summary badges and rail dots: waiting > failed > working > done. */
    fun mostUrgentStatus(items: List<SessionActivityItem>): SessionLiveStatus? =
        items.minByOrNull { urgencyPriority(it.status) }?.status

    fun statusPriority(status: SessionLiveStatus): Int =
        when (status) {
            SessionLiveStatus.WAITING_APPROVAL -> 0
            SessionLiveStatus.WAITING_CLARIFY -> 1
            SessionLiveStatus.WAITING -> 2
            SessionLiveStatus.WORKING -> 3
            SessionLiveStatus.FAILED -> 4
            SessionLiveStatus.DONE -> 5
        }

    private fun urgencyPriority(status: SessionLiveStatus): Int =
        when (status) {
            SessionLiveStatus.WAITING_APPROVAL -> 0
            SessionLiveStatus.WAITING_CLARIFY -> 1
            SessionLiveStatus.WAITING -> 2
            SessionLiveStatus.FAILED -> 3
            SessionLiveStatus.WORKING -> 4
            SessionLiveStatus.DONE -> 5
        }
}
