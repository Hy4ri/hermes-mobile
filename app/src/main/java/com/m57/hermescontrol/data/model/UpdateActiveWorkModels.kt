package com.m57.hermescontrol.data.model

import kotlinx.serialization.Serializable

/**
 * Active work unit reported by Hermes Agent v1.0.0 update preflight and drain status
 * (`GET /api/hermes/update/active-work` and `ActionStatusResponse.active_work`).
 */
@Serializable
data class UpdateActiveWorkUnit(
    val kind: String = "chat",
    val session_key: String? = null,
    val session_id: String? = null,
    val profile: String? = null,
    val title: String? = null,
    val model: String? = null,
    val current_tool: String? = null,
    val elapsed_s: Double? = null,
    val waiting_for_user: Boolean = false,
    val pid: Int? = null,
    val job_id: String? = null,
    val work_id: String? = null,
) {
    /** Session ID that can be opened in Chat, when this blocker is a chat session. */
    val chatSessionId: String?
        get() = session_id?.takeIf { it.isNotBlank() }

    /** Best human-readable label for the blocking work unit. */
    val displayTitle: String
        get() =
            title?.takeIf { it.isNotBlank() }
                ?: current_tool?.takeIf { it.isNotBlank() }
                ?: job_id?.takeIf { it.isNotBlank() }
                ?: kind.replaceFirstChar { it.uppercase() }
}

@Serializable
data class UpdateActiveWorkResponse(
    val active_work: List<UpdateActiveWorkUnit> = emptyList(),
    val count: Int = active_work.size,
)

@Serializable
data class CancelHermesUpdateRequest(
    val action_id: String? = null,
)

@Serializable
data class CancelUpdateResponse(
    val ok: Boolean = false,
    val cancelled: Boolean = false,
    val pending_exit: Boolean? = null,
)
