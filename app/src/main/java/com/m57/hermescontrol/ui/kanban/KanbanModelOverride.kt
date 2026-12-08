package com.m57.hermescontrol.ui.kanban

import com.m57.hermescontrol.data.model.CANONICAL_REASONING_EFFORTS
import com.m57.hermescontrol.data.model.UpdateTaskBody
import com.m57.hermescontrol.data.model.normalizeAdvertisedReasoningEfforts

fun supportedKanbanReasoningEfforts(
    supportsReasoning: Boolean,
    canDisableReasoning: Boolean,
    advertisedEfforts: List<String>? = null,
): List<String> {
    if (!supportsReasoning) return listOf("")
    val base = normalizeAdvertisedReasoningEfforts(advertisedEfforts) ?: CANONICAL_REASONING_EFFORTS
    val filtered = if (canDisableReasoning) base else base.filterNot { it == "none" }
    return filtered.ifEmpty { listOf("") }
}

fun resolveKanbanEffortForCapabilities(
    currentEffort: String,
    supportsReasoning: Boolean,
    canDisableReasoning: Boolean,
    advertisedEfforts: List<String>? = null,
): String {
    val trimmed = currentEffort.trim()
    if (trimmed.isEmpty()) return ""
    val supported =
        supportedKanbanReasoningEfforts(
            supportsReasoning = supportsReasoning,
            canDisableReasoning = canDisableReasoning,
            advertisedEfforts = advertisedEfforts,
        )
    return if (supported.any { it.equals(trimmed, ignoreCase = true) }) trimmed else ""
}

/**
 * Task model override matching desktop's TaskModelOverride contract:
 * - model: model name or ID
 * - provider: provider name or ID
 * - effort: "" (inherit), "none" (explicitly disabled), or reasoning effort string ("low", "medium", "high")
 */
data class KanbanModelOverride(
    val model: String = "",
    val provider: String = "",
    val effort: String = "",
) {
    val isInherited: Boolean
        get() = model.isBlank() && provider.isBlank() && effort.isBlank()

    fun displayLabel(inheritLabel: String = "Inherit profile"): String {
        if (isInherited) return inheritLabel
        val trimmedModel = model.trim()
        val trimmedProvider = provider.trim()
        val trimmedEffort = effort.trim()

        val base =
            when {
                trimmedModel.isNotEmpty() && trimmedProvider.isNotEmpty() -> "$trimmedProvider: $trimmedModel"
                trimmedModel.isNotEmpty() -> trimmedModel
                else -> inheritLabel
            }

        val effortPart =
            when (trimmedEffort.lowercase()) {
                "none" -> "None"
                "low" -> "Low"
                "medium" -> "Medium"
                "high" -> "High"
                "" -> ""
                else -> trimmedEffort.replaceFirstChar { it.uppercase() }
            }

        return if (effortPart.isNotEmpty() && base != inheritLabel) {
            "$base · $effortPart"
        } else if (effortPart.isNotEmpty()) {
            "Effort: $effortPart"
        } else {
            base
        }
    }

    fun toUpdateTaskBody(): UpdateTaskBody {
        val trimmedModel = model.trim()
        val trimmedProvider = provider.trim()
        val trimmedEffort = effort.trim()

        return UpdateTaskBody(
            modelOverride = trimmedModel.ifEmpty { null },
            providerOverride = if (trimmedModel.isNotEmpty() && trimmedProvider.isNotEmpty()) trimmedProvider else null,
            clearModelOverride = trimmedModel.isEmpty(),
            reasoningEffort = trimmedEffort.ifEmpty { null },
            clearReasoningEffort = trimmedEffort.isEmpty(),
        )
    }

    companion object {
        val EMPTY = KanbanModelOverride()

        fun fromTask(
            model: String?,
            provider: String?,
            effort: String?,
        ): KanbanModelOverride =
            KanbanModelOverride(
                model = model?.trim().orEmpty(),
                provider = provider?.trim().orEmpty(),
                effort = effort?.trim().orEmpty(),
            )
    }
}
