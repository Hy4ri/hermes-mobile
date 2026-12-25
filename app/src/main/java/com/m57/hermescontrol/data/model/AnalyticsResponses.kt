package com.m57.hermescontrol.data.model

import kotlinx.serialization.Serializable

/**
 * Usage analytics over a trailing window, returned by `GET /api/analytics/usage`.
 * Mirrors `web/src/lib/api.ts` `AnalyticsResponse`.
 */
@Serializable
data class AnalyticsResponse(
    val daily: List<AnalyticsDailyEntry> = emptyList(),
    val by_model: List<AnalyticsModelEntry> = emptyList(),
    val by_task: List<AnalyticsAuxiliaryTask> = emptyList(),
    val totals: AnalyticsTotals = AnalyticsTotals(),
    val period_days: Int = 0,
    val calendar_today: String? = null,
    val skills: AnalyticsSkills = AnalyticsSkills(),
    val tools: List<AnalyticsToolUsage> = emptyList(),
)

@Serializable
data class AnalyticsToolUsage(
    val tool: String = "",
    val count: Int = 0,
    val percentage: Double = 0.0,
)

@Serializable
data class AnalyticsDailyEntry(
    val day: String = "",
    val input_tokens: Long? = null,
    val output_tokens: Long? = null,
    val cache_read_tokens: Long? = null,
    val reasoning_tokens: Long? = null,
    val estimated_cost: Double? = null,
    val actual_cost: Double? = null,
    val sessions: Int = 0,
    val api_calls: Int = 0,
)

@Serializable
data class AnalyticsModelEntry(
    val model: String = "",
    val input_tokens: Long? = null,
    val output_tokens: Long? = null,
    val estimated_cost: Double? = null,
    val sessions: Int = 0,
    val api_calls: Int = 0,
    val aux_tasks: List<AnalyticsAuxiliaryTask> = emptyList(),
)

@Serializable
data class AnalyticsAuxiliaryTask(
    val task: String = "",
    val input_tokens: Long? = null,
    val output_tokens: Long? = null,
    val estimated_cost: Double? = null,
    val api_calls: Int = 0,
    val models: List<String> = emptyList(),
)

@Serializable
data class AnalyticsTotals(
    val total_input: Long? = null,
    val total_output: Long? = null,
    val total_cache_read: Long? = null,
    val total_reasoning: Long? = null,
    val total_estimated_cost: Double? = null,
    val total_actual_cost: Double? = null,
    val total_sessions: Int = 0,
    val total_api_calls: Int? = null,
)

@Serializable
data class AnalyticsSkills(
    val summary: AnalyticsSkillsSummary = AnalyticsSkillsSummary(),
    val top_skills: List<AnalyticsSkillEntry> = emptyList(),
)

@Serializable
data class AnalyticsSkillEntry(
    val skill: String = "",
    val view_count: Int = 0,
    val manage_count: Int = 0,
    val total_count: Int = 0,
    val percentage: Double = 0.0,
    val last_used_at: Double? = null,
)

@Serializable
data class AnalyticsSkillsSummary(
    val total_skill_loads: Int = 0,
    val total_skill_edits: Int = 0,
    val total_skill_actions: Int = 0,
    val distinct_skills_used: Int = 0,
)

/**
 * Per-model analytics over a trailing window, returned by
 * `GET /api/analytics/models`. Mirrors `web/src/lib/api.ts`
 * `ModelsAnalyticsResponse`.
 */
@Serializable
data class ModelsAnalyticsResponse(
    val models: List<ModelsAnalyticsModelEntry> = emptyList(),
    val totals: ModelsAnalyticsTotals = ModelsAnalyticsTotals(),
    val period_days: Int = 0,
)

@Serializable
data class ModelsAnalyticsModelEntry(
    val model: String = "",
    val provider: String = "",
    val input_tokens: Long? = null,
    val output_tokens: Long? = null,
    val cache_read_tokens: Long? = null,
    val reasoning_tokens: Long? = null,
    val estimated_cost: Double? = null,
    val actual_cost: Double? = null,
    val sessions: Int = 0,
    val api_calls: Int = 0,
    val tool_calls: Int? = null,
    val last_used_at: Double? = null,
    val avg_tokens_per_session: Double? = null,
    val capabilities: AnalyticsModelCapabilities? = null,
)

@Serializable
data class AnalyticsModelCapabilities(
    val supports_tools: Boolean? = null,
    val supports_vision: Boolean? = null,
    val supports_reasoning: Boolean? = null,
    val context_window: Long? = null,
    val max_output_tokens: Long? = null,
    val model_family: String? = null,
) {
    val hasMetadata: Boolean
        get() =
            supports_tools != null ||
                supports_vision != null ||
                supports_reasoning != null ||
                context_window != null ||
                max_output_tokens != null ||
                !model_family.isNullOrBlank()
}

@Serializable
data class ModelsAnalyticsTotals(
    val distinct_models: Int = 0,
    val total_input: Long? = null,
    val total_output: Long? = null,
    val total_cache_read: Long? = null,
    val total_reasoning: Long? = null,
    val total_estimated_cost: Double? = null,
    val total_actual_cost: Double? = null,
    val total_sessions: Int = 0,
    val total_api_calls: Int = 0,
)
