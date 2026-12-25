package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.model.DelegationOutcome

internal const val MAX_DELEGATION_HISTORY_CALLS = 32
internal const val MAX_DELEGATION_HISTORY_TASKS = 512

private val TRAILING_UNIT_SUFFIX_RE = Regex("""-\d+$""")

/**
 * The call a child or outcome belongs to; async units of one call (`…-1`, `…-2`) share it.
 */
internal fun delegationCallKey(delegationId: String): String = delegationId.trim().replace(TRAILING_UNIT_SUFFIX_RE, "")

/**
 * True when [candidateDelegationId] belongs to [callDelegationId] (exact id or an async
 * split unit `<callDelegationId>-<n>`).
 */
internal fun sameDelegation(
    candidateDelegationId: String?,
    callDelegationId: String,
): Boolean {
    val candidate = candidateDelegationId?.trim().orEmpty()
    val call = callDelegationId.trim()
    if (candidate.isEmpty() || call.isEmpty()) return false
    return candidate == call || candidate.startsWith("$call-")
}

/**
 * Normalizes a wire status into a terminal outcome status, or returns null for non-terminal
 * / empty statuses (`running`, `queued`, `dispatched`, blank) so unfinished rows stay parked.
 */
internal fun normalizeDelegationOutcomeStatus(raw: String?): String? {
    val status = raw?.trim()?.lowercase().orEmpty()
    if (status.isEmpty() || status == "running" || status == "queued" || status == "dispatched") {
        return null
    }
    return when (status) {
        "ok", "done", "completed" -> "completed"
        "cancelled", "canceled", "stopped" -> "cancelled"
        "interrupted" -> "interrupted"
        "failed", "failure", "timeout", "error" -> "failed"
        else -> "failed"
    }
}

/**
 * Normalizes raw [incoming] outcomes (dropping invalid/non-terminal entries), replaces any
 * prior entry for the same `(delegationId, taskIndex)`, and bounds history to whole recent
 * calls (oldest evicted first) matching desktop's `keepRecentCalls`.
 */
internal fun mergeDelegationOutcomes(
    existing: List<DelegationOutcome>,
    incoming: List<DelegationOutcome>,
): List<DelegationOutcome> {
    val validIncoming =
        incoming.mapNotNull { raw ->
            val delegationId = raw.delegationId.trim()
            val status = normalizeDelegationOutcomeStatus(raw.status)
            if (delegationId.isEmpty() || raw.taskIndex < 0 || status == null) {
                null
            } else {
                DelegationOutcome(
                    delegationId = delegationId,
                    taskIndex = raw.taskIndex,
                    status = status,
                )
            }
        }
    if (validIncoming.isEmpty()) return existing

    // Deduplicate incoming while preserving the latest entry for each (delegationId, taskIndex).
    val dedupedIncoming = LinkedHashMap<Pair<String, Int>, DelegationOutcome>(validIncoming.size)
    for (item in validIncoming) {
        val key = item.delegationId to item.taskIndex
        dedupedIncoming.remove(key)
        dedupedIncoming[key] = item
    }
    val incomingKeys = dedupedIncoming.keys
    val merged = existing.filterNot { (it.delegationId to it.taskIndex) in incomingKeys } + dedupedIncoming.values
    return keepRecentDelegationCalls(merged)
}

/**
 * Keeps whole calls while they fall within the newest [MAX_DELEGATION_HISTORY_CALLS] calls OR
 * the newest [MAX_DELEGATION_HISTORY_TASKS] tasks; preserves item order.
 */
internal fun keepRecentDelegationCalls(
    items: List<DelegationOutcome>,
    maxCalls: Int = MAX_DELEGATION_HISTORY_CALLS,
    maxTasks: Int = MAX_DELEGATION_HISTORY_TASKS,
): List<DelegationOutcome> {
    if (items.isEmpty()) return items
    // Newest call first (by its latest item), with its total task count.
    val sizes = LinkedHashMap<String, Int>()
    for (index in items.lastIndex downTo 0) {
        val call = delegationCallKey(items[index].delegationId)
        sizes[call] = (sizes[call] ?: 0) + 1
    }

    val kept = HashSet<String>()
    var tasks = 0
    for ((call, size) in sizes) {
        tasks += size
        if (kept.size >= maxCalls && tasks > maxTasks) {
            break
        }
        kept.add(call)
    }

    return if (kept.size == sizes.size) {
        items
    } else {
        items.filter { delegationCallKey(it.delegationId) in kept }
    }
}
