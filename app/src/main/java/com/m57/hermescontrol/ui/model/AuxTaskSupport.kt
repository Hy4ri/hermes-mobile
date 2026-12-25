package com.m57.hermescontrol.ui.model

import com.m57.hermescontrol.data.model.AuxiliaryTaskAssignment
import com.m57.hermescontrol.data.model.CANONICAL_REASONING_EFFORTS
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.ReasoningEffortUpdate
import com.m57.hermescontrol.data.model.normalizeAdvertisedReasoningEfforts
import com.m57.hermescontrol.data.model.reasoningSupport

data class AuxTaskInfo(
    val key: String,
    val label: String,
    val hint: String,
)

data class AuxTasksSummary(
    val totalCount: Int,
    val overrideCount: Int,
    val autoCount: Int,
)

private val KNOWN_AUX_TASK_META: Map<String, Pair<String, String>> =
    mapOf(
        "vision" to ("Vision" to "Image analysis"),
        "compression" to ("Compression" to "Context compaction"),
        "approval" to ("Approval" to "Smart auto-approve"),
        "mcp" to ("MCP" to "MCP tool routing"),
        "title_generation" to ("Title generation" to "Session titles"),
        "review" to ("Review" to "/review subagent"),
        "memory_query_rewrite" to ("Memory query rewrite" to "Memory retrieval queries"),
        "tts_audio_tags" to ("TTS audio tags" to "TTS tag insertion"),
        "voice_chat" to ("Voice chat" to "Spoken voice-mode replies"),
        "triage_specifier" to ("Triage specifier" to "Kanban spec fleshing"),
        "kanban_decomposer" to ("Kanban decomposer" to "Task decomposition"),
        "profile_describer" to ("Profile describer" to "Auto profile descriptions"),
        "curator" to ("Curator" to "Skill-usage review"),
        "group_router" to ("Group router" to "Auto-routed group chats"),
        "delegation" to ("Delegation" to "Subagent model"),
        // Legacy keys from older gateway releases
        "session_search" to ("Session search" to "Past conversation search"),
        "summarizer" to ("Compression" to "Context compression"),
        "code_exec" to ("Code execution" to "Runtime for code blocks"),
        "computer_use" to ("Computer use" to "Desktop/browser automation"),
        "web_search" to ("Web search" to "Live search queries"),
        "web_extract" to ("Web extract" to "Web page extraction"),
    )

fun summarizeAuxTasks(tasks: List<AuxiliaryTaskAssignment>): AuxTasksSummary {
    val total = tasks.size
    val overrides = tasks.count { !it.isAuto }
    return AuxTasksSummary(
        totalCount = total,
        overrideCount = overrides,
        autoCount = (total - overrides).coerceAtLeast(0),
    )
}

fun formatAuxTaskKey(key: String): String =
    key
        .split('_', '-', '.')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
            part.replaceFirstChar { ch -> ch.uppercaseChar() }
        }.ifBlank { key }

fun resolveAuxTaskInfo(task: AuxiliaryTaskAssignment): AuxTaskInfo {
    val known = KNOWN_AUX_TASK_META[task.task]
    val label =
        task.label?.trim()?.takeIf { it.isNotEmpty() }
            ?: known?.first
            ?: formatAuxTaskKey(task.task)
    val hint =
        task.hint?.trim()?.takeIf { it.isNotEmpty() }
            ?: known?.second
            ?: ""
    return AuxTaskInfo(key = task.task, label = label, hint = hint)
}

fun resolveAuxTaskLabel(
    tasks: List<AuxiliaryTaskAssignment>,
    key: String,
): String {
    val existing = tasks.firstOrNull { it.task == key }
    if (existing != null) return resolveAuxTaskInfo(existing).label
    return KNOWN_AUX_TASK_META[key]?.first ?: formatAuxTaskKey(key)
}

fun normalizeAuxReasoningEffort(raw: String?): String = raw?.trim()?.lowercase().orEmpty()

fun supportedAuxReasoningEfforts(
    currentEffort: String?,
    provider: String,
    model: String,
    providers: List<ModelProvider>,
): List<String> {
    val current = normalizeAuxReasoningEffort(currentEffort)
    val isPinned = provider.isNotBlank() && !provider.equals("auto", ignoreCase = true) && model.isNotBlank()
    val capabilities =
        if (isPinned) {
            providers.firstOrNull { it.slug == provider }?.capabilities?.get(model)
        } else {
            null
        }
    val base =
        if (capabilities?.reasoningSupport == false) {
            emptyList()
        } else {
            val advertised = normalizeAdvertisedReasoningEfforts(capabilities?.reasoning_efforts)
            val levels = advertised ?: CANONICAL_REASONING_EFFORTS
            if (capabilities?.can_disable_reasoning == false) {
                levels.filterNot { it == "none" }
            } else {
                levels
            }
        }
    val ordered =
        buildList {
            add("")
            addAll(base)
            if (current.isNotEmpty() && none { it.equals(current, ignoreCase = true) }) {
                add(current)
            }
        }
    return ordered
}

fun computeReasoningEffortUpdate(
    originalEffort: String?,
    draftEffort: String,
): ReasoningEffortUpdate {
    val original = normalizeAuxReasoningEffort(originalEffort)
    val draft = normalizeAuxReasoningEffort(draftEffort)
    if (draft == original) return ReasoningEffortUpdate.Unchanged
    return if (draft.isEmpty()) {
        ReasoningEffortUpdate.Inherit
    } else {
        ReasoningEffortUpdate.Level(draft)
    }
}
