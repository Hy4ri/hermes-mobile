package com.m57.hermescontrol.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Item returned in the [SubagentListResponse] from `subagent.list` (issue #1089).
 */
@Serializable
data class SubagentListItem(
    @SerialName("subagent_id") val subagentId: String = "",
    val goal: String? = null,
    val status: String? = null,
    val model: String? = null,
    @SerialName("elapsed_seconds") val elapsedSeconds: Double? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    @SerialName("parent_id") val parentId: String? = null,
    val depth: Int? = null,
    @SerialName("delegation_id") val delegationId: String? = null,
    @SerialName("task_index") val taskIndex: Int? = null,
    @SerialName("tool_count") val toolCount: Int? = null,
    @SerialName("last_tool") val lastTool: String? = null,
    @SerialName("accepting_steer") val acceptingSteer: Boolean? = null,
    @SerialName("child_session_id") val childSessionId: String? = null,
)

/**
 * Recently failed async delegation task returned in `subagent.list` (`delegations`).
 */
@Serializable
data class FailedDelegation(
    @SerialName("delegation_id") val delegationId: String = "",
    @SerialName("task_index") val taskIndex: Int = 0,
    val status: String = "",
    val goal: String = "",
    val error: String? = null,
    @SerialName("dispatched_at") val dispatchedAt: Double? = null,
    @SerialName("completed_at") val completedAt: Double? = null,
)

/**
 * Durable finished-task outcome returned in `subagent.list` (`outcomes`), so a fan-out
 * card or subagent row settles after a process/app reload.
 */
@Serializable
data class DelegationOutcome(
    @SerialName("delegation_id") val delegationId: String = "",
    @SerialName("task_index") val taskIndex: Int = -1,
    val status: String = "",
)

/**
 * Response returned from `subagent.list` (issue #1089).
 */
@Serializable
data class SubagentListResponse(
    val subagents: List<SubagentListItem> = emptyList(),
    val delegations: List<FailedDelegation> = emptyList(),
    val outcomes: List<DelegationOutcome> = emptyList(),
)

/**
 * Response returned from `subagent.tail` (issue #1089).
 *
 * Backend returns either `text` (desktop/TUI gateway) or `tail` (contract).
 * [content] returns the authoritative transcript text from whichever field is present.
 */
@Serializable
data class SubagentTailResponse(
    @SerialName("subagent_id") val subagentId: String = "",
    val tail: String? = null,
    val text: String? = null,
    val available: Boolean? = null,
    val truncated: Boolean? = null,
    @SerialName("bytes_read") val bytesRead: Long? = null,
) {
    /** Returns authoritative transcript text across backend schema variants. */
    fun content(): String = text ?: tail ?: ""
}

/**
 * Live work owned by one stored conversation: `subagent.roster` (#387) plus the Kanban cards it filed that are
 * still open ([boardCards]). Of those, [boardNeedsInput] are blocked waiting on the user (any block but a transient
 * failure) and [boardWorking] are held by a worker (running or in review).
 */
data class LiveWorkCounts(
    val subagents: Int = 0,
    val background: Int = 0,
    val boardCards: Int = 0,
    val boardNeedsInput: Int = 0,
    val boardWorking: Int = 0,
) {
    val isEmpty: Boolean get() = subagents <= 0 && background <= 0 && boardCards <= 0

    /**
     * Something runs or waits on the user right now. Open cards that only wait their turn (triage, todo, scheduled,
     * ready) do not count.
     */
    val isLive: Boolean get() = subagents > 0 || background > 0 || boardWorking > 0 || boardNeedsInput > 0

    /** Only board cards: nothing of this conversation runs on the gateway right now. */
    val boardOnly: Boolean get() = boardCards > 0 && subagents <= 0 && background <= 0
}

/** Outcome of one `subagent.roster` read (#387). */
sealed interface LiveWorkRoster {
    /** Counts keyed by stored session id; a conversation with no live work is absent. */
    data class Counts(
        val bySessionId: Map<String, LiveWorkCounts>,
    ) : LiveWorkRoster

    /** The gateway has no `subagent.roster` (-32601): stop asking on this connection. */
    data object Unsupported : LiveWorkRoster

    /** Any other failure (timeout, disconnect, malformed reply): counts are unknown, not zero. */
    data object Unavailable : LiveWorkRoster
}
