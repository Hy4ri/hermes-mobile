package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class SessionInterruptParams(
    @SerialName("session_id") val sessionId: String,
    /**
     * Hold the owner's shared queue after this stop (desktop Stop parity, #1142).
     *
     * The shared contract has no such key, so it stays out of the typed schema
     * and travels as [AuthorityWireExtras] on the authority route only.
     */
    @Transient val holdQueue: Boolean = false,
    /**
     * One-shot execution generation override from a `stale_generation` refusal (#1418).
     * Rides on the authority route only and never mutates `RpcChannel.generations`.
     */
    @Transient val executionGeneration: Int? = null,
) : AuthorityWireExtras {
    override fun extras(): Map<String, JsonElement> =
        buildMap {
            if (holdQueue) put("hold_queue", JsonPrimitive(true))
            if (executionGeneration != null) {
                put("execution_generation", JsonPrimitive(executionGeneration))
            }
        }
}

/** One staged media file (`{path, mime}`) attached to a mid-turn correction. */
@Serializable
data class CanonicalAttachment(
    @SerialName("path") val path: String,
    @SerialName("mime") val mime: String,
)

@Serializable
data class SessionCorrectionParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("text") val text: String,
    @SerialName("attachments") val attachments: List<CanonicalAttachment>? = null,
)

@Serializable
data class SessionInterruptResult(
    val status: String? = null,
)

@Serializable
data class SessionCorrectionResult(
    val status: String? = null,
    val text: String? = null,
    /** Session authority only: the id of the row the text becomes once the turn reads it. */
    @SerialName("submission_id") val submissionId: String? = null,
    /** False only on a `rejected` that no agent saw. A plain `rejected` may follow delivery. */
    @SerialName("delivered") val delivered: Boolean? = null,
)

/** Allowlisted `session.control` action names (desktop parity, #1247). */
object SessionControlAction {
    const val GOAL_PAUSE = "goal.pause"
    const val GOAL_RESUME = "goal.resume"
    const val GOAL_EDIT = "goal.edit"
    const val GOAL_CLEAR = "goal.clear"
    const val GOAL_UNWAIT = "goal.unwait"
    const val SUBGOAL_ADD = "subgoal.add"
    const val SUBGOAL_REMOVE = "subgoal.remove"
    const val SUBGOAL_CLEAR = "subgoal.clear"
    const val LOOP_PAUSE = "loop.pause"
    const val LOOP_RESUME = "loop.resume"
    const val LOOP_STOP = "loop.stop"
    const val HEARTBEAT_PAUSE = "heartbeat.pause"
    const val HEARTBEAT_RESUME = "heartbeat.resume"
    const val HEARTBEAT_CLEAR = "heartbeat.clear"
}

@Serializable
data class SessionControlReadParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
)

@Serializable
data class SessionControlArgs(
    val text: String? = null,
    val index: Int? = null,
    @SerialName("expected_title") val expectedTitle: String? = null,
)

@Serializable
data class SessionControlParams(
    @SerialName("session_id") val sessionId: String,
    val action: String,
    val args: SessionControlArgs? = null,
    val profile: String? = null,
)

@Serializable
data class GoalContractSnapshot(
    val outcome: String = "",
    val verification: String = "",
    val constraints: String = "",
    val boundaries: String = "",
    @SerialName("stop_when") val stopWhen: String = "",
) {
    val isEmpty: Boolean
        get() =
            outcome.isBlank() &&
                verification.isBlank() &&
                constraints.isBlank() &&
                boundaries.isBlank() &&
                stopWhen.isBlank()
}

@Serializable
data class GoalGateSnapshot(
    val command: String,
    @SerialName("timeout_seconds") val timeoutSeconds: Int = 0,
    @SerialName("max_retries") val maxRetries: Int = 0,
    val attempts: Int = 0,
    @SerialName("last_exit_code") val lastExitCode: Int? = null,
)

/**
 * Discriminated union in OpenRPC (`WaitBarrierUntil` vs `WaitBarrierTarget`):
 * - `type == "until"` carries `until_at` (epoch seconds)
 * - `type == "session"` or `"pid"` carries `target` (string or integer)
 */
@Serializable
data class WaitBarrierSnapshot(
    val type: String,
    @SerialName("until_at") val untilAt: Double? = null,
    val target: JsonPrimitive? = null,
    val reason: String = "",
) {
    val targetLabel: String?
        get() = target?.content?.takeIf { it.isNotBlank() }
}

@Serializable
data class GoalSnapshot(
    val title: String,
    val status: String,
    @SerialName("turns_used") val turnsUsed: Int = 0,
    @SerialName("max_turns") val maxTurns: Int = 0,
    val contract: GoalContractSnapshot = GoalContractSnapshot(),
    val subgoals: List<String> = emptyList(),
    val gates: List<GoalGateSnapshot> = emptyList(),
    @SerialName("created_at") val createdAt: Double? = null,
    @SerialName("updated_at") val updatedAt: Double? = null,
    @SerialName("paused_reason") val pausedReason: String? = null,
    @SerialName("last_verdict") val lastVerdict: String? = null,
    @SerialName("last_reason") val lastReason: String? = null,
    @SerialName("wait_barrier") val waitBarrier: WaitBarrierSnapshot? = null,
)

@Serializable
data class LoopSnapshot(
    val prompt: String = "",
    val status: String = "",
    val mode: String = "",
    @SerialName("interval_seconds") val intervalSeconds: Double = 0.0,
    @SerialName("current_delay") val currentDelay: Double = 0.0,
    val times: Int = 0,
    val until: String = "",
    @SerialName("max_ticks") val maxTicks: Int = 0,
    @SerialName("ticks_fired") val ticksFired: Int = 0,
    @SerialName("created_at") val createdAt: Double = 0.0,
    @SerialName("last_fired_at") val lastFiredAt: Double = 0.0,
    @SerialName("next_due_at") val nextDueAt: Double = 0.0,
    @SerialName("awaiting_response") val awaitingResponse: Boolean = false,
    @SerialName("deferred_by_goal") val deferredByGoal: Boolean = false,
    @SerialName("paused_reason") val pausedReason: String? = null,
    @SerialName("last_stop_reason") val lastStopReason: String? = null,
)

@Serializable
data class HeartbeatSnapshot(
    val prompt: String = "",
    val status: String = "",
    @SerialName("interval_seconds") val intervalSeconds: Int = 0,
    @SerialName("created_at") val createdAt: Double = 0.0,
    @SerialName("last_fired_at") val lastFiredAt: Double = 0.0,
    @SerialName("fire_count") val fireCount: Int = 0,
)

@Serializable
data class SessionControlSnapshot(
    val goal: GoalSnapshot? = null,
    val loop: LoopSnapshot? = null,
    val heartbeat: HeartbeatSnapshot? = null,
    val revision: String = "",
    @SerialName("updated_at") val updatedAt: Double = 0.0,
) {
    val hasAny: Boolean
        get() = goal != null || loop != null || heartbeat != null

    val activeCount: Int
        get() = listOfNotNull(goal, loop, heartbeat).size
}

@Serializable
data class SessionControlDispatch(
    val type: String? = null,
    val output: String? = null,
    val notice: String? = null,
    val message: String? = null,
    val display: String? = null,
) {
    fun primaryMessage(): String? =
        listOf(notice, message, output, display)
            .firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }
}

@Serializable
data class SessionControlReadResult(
    val control: SessionControlSnapshot,
)

@Serializable
data class SessionControlResult(
    val control: SessionControlSnapshot,
    val dispatch: SessionControlDispatch,
    @SerialName("goal_resume") val goalResume: String? = null,
)

/** Epoch-second metadata for a detached-hold check on `CanonicalPendingAdmission` (v1.0.8). */
@Serializable
data class DetachedHoldSnapshot(
    @SerialName("first_detected_at") val firstDetectedAt: Double,
    @SerialName("check_deadline_at") val checkDeadlineAt: Double,
    @SerialName("remaining_s") val remainingS: Double,
)

/** Timing metadata attached to `CanonicalPendingPrompt` approval/clarify rows (v1.0.8). */
@Serializable
data class PendingPromptTiming(
    @SerialName("created_at") val createdAt: Double? = null,
    @SerialName("deadline_at") val deadlineAt: Double? = null,
    @SerialName("remaining_s") val remainingS: Double? = null,
    val restored: Boolean? = null,
)

@Serializable
data class SessionControlUpdatePayload(
    val control: SessionControlSnapshot,
)

/**
 * Parses untyped `Map<String, Any?>` payloads from `EventParser` (`session.control.update`
 * live frames and `session.events.since` replay) into [SessionControlSnapshot].
 */
object SessionControlParser {
    @Suppress("UNCHECKED_CAST")
    fun parseSnapshot(raw: Any?): SessionControlSnapshot? {
        val map = raw as? Map<String, Any?> ?: return null
        val hasExpectedKey =
            map.containsKey("goal") ||
                map.containsKey("loop") ||
                map.containsKey("heartbeat") ||
                map.containsKey("revision") ||
                map.containsKey("updated_at")
        if (!hasExpectedKey) return null
        return SessionControlSnapshot(
            goal = parseGoal(map["goal"]),
            loop = parseLoop(map["loop"]),
            heartbeat = parseHeartbeat(map["heartbeat"]),
            revision = map["revision"] as? String ?: "",
            updatedAt = (map["updated_at"] as? Number)?.toDouble() ?: 0.0,
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseGoal(raw: Any?): GoalSnapshot? {
        val map = raw as? Map<String, Any?> ?: return null
        val title = map["title"] as? String ?: return null
        val status = map["status"] as? String ?: return null
        val contractMap = map["contract"] as? Map<String, Any?>
        val contract =
            if (contractMap != null) {
                GoalContractSnapshot(
                    outcome = contractMap["outcome"] as? String ?: "",
                    verification = contractMap["verification"] as? String ?: "",
                    constraints = contractMap["constraints"] as? String ?: "",
                    boundaries = contractMap["boundaries"] as? String ?: "",
                    stopWhen = contractMap["stop_when"] as? String ?: "",
                )
            } else {
                GoalContractSnapshot()
            }
        val subgoals =
            (map["subgoals"] as? List<*>)
                ?.mapNotNull { it as? String }
                ?: emptyList()
        val gates =
            (map["gates"] as? List<*>)
                ?.mapNotNull { parseGate(it) }
                ?: emptyList()
        return GoalSnapshot(
            title = title,
            status = status,
            turnsUsed = (map["turns_used"] as? Number)?.toInt() ?: 0,
            maxTurns = (map["max_turns"] as? Number)?.toInt() ?: 0,
            contract = contract,
            subgoals = subgoals,
            gates = gates,
            createdAt = (map["created_at"] as? Number)?.toDouble(),
            updatedAt = (map["updated_at"] as? Number)?.toDouble(),
            pausedReason = map["paused_reason"] as? String,
            lastVerdict = map["last_verdict"] as? String,
            lastReason = map["last_reason"] as? String,
            waitBarrier = parseWaitBarrier(map["wait_barrier"]),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseGate(raw: Any?): GoalGateSnapshot? {
        val map = raw as? Map<String, Any?> ?: return null
        val command = map["command"] as? String ?: return null
        return GoalGateSnapshot(
            command = command,
            timeoutSeconds = (map["timeout_seconds"] as? Number)?.toInt() ?: 0,
            maxRetries = (map["max_retries"] as? Number)?.toInt() ?: 0,
            attempts = (map["attempts"] as? Number)?.toInt() ?: 0,
            lastExitCode = (map["last_exit_code"] as? Number)?.toInt(),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseWaitBarrier(raw: Any?): WaitBarrierSnapshot? {
        val map = raw as? Map<String, Any?> ?: return null
        val type = map["type"] as? String ?: return null
        val targetPrimitive =
            when (val target = map["target"]) {
                is String -> JsonPrimitive(target)
                is Number -> JsonPrimitive(target)
                else -> null
            }
        return WaitBarrierSnapshot(
            type = type,
            untilAt = (map["until_at"] as? Number)?.toDouble(),
            target = targetPrimitive,
            reason = map["reason"] as? String ?: "",
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseLoop(raw: Any?): LoopSnapshot? {
        val map = raw as? Map<String, Any?> ?: return null
        val status = map["status"] as? String ?: return null
        return LoopSnapshot(
            prompt = map["prompt"] as? String ?: "",
            status = status,
            mode = map["mode"] as? String ?: "",
            intervalSeconds = (map["interval_seconds"] as? Number)?.toDouble() ?: 0.0,
            currentDelay = (map["current_delay"] as? Number)?.toDouble() ?: 0.0,
            times = (map["times"] as? Number)?.toInt() ?: 0,
            until = map["until"] as? String ?: "",
            maxTicks = (map["max_ticks"] as? Number)?.toInt() ?: 0,
            ticksFired = (map["ticks_fired"] as? Number)?.toInt() ?: 0,
            createdAt = (map["created_at"] as? Number)?.toDouble() ?: 0.0,
            lastFiredAt = (map["last_fired_at"] as? Number)?.toDouble() ?: 0.0,
            nextDueAt = (map["next_due_at"] as? Number)?.toDouble() ?: 0.0,
            awaitingResponse = map["awaiting_response"] as? Boolean ?: false,
            deferredByGoal = map["deferred_by_goal"] as? Boolean ?: false,
            pausedReason = map["paused_reason"] as? String,
            lastStopReason = map["last_stop_reason"] as? String,
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseHeartbeat(raw: Any?): HeartbeatSnapshot? {
        val map = raw as? Map<String, Any?> ?: return null
        val status = map["status"] as? String ?: return null
        return HeartbeatSnapshot(
            prompt = map["prompt"] as? String ?: "",
            status = status,
            intervalSeconds = (map["interval_seconds"] as? Number)?.toInt() ?: 0,
            createdAt = (map["created_at"] as? Number)?.toDouble() ?: 0.0,
            lastFiredAt = (map["last_fired_at"] as? Number)?.toDouble() ?: 0.0,
            fireCount = (map["fire_count"] as? Number)?.toInt() ?: 0,
        )
    }
}
