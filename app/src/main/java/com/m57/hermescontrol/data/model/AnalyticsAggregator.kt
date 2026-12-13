package com.m57.hermescontrol.data.model

/**
 * Client-side cross-profile aggregation for issue #2064.
 *
 * The backend analytics endpoints are per-profile with no aggregate mode, so the
 * "All profiles" view fans out once per profile and merges here. Additive fields
 * are summed, derived values (distinct active days, rates, percentages,
 * distinct-model counts) are recomputed from merged raw data, and missing pricing
 * stays null rather than collapsing to a combined total of 0.
 */

internal fun mergeAnalyticsResponses(
    responses: List<AnalyticsResponse>,
    periodDays: Int,
): AnalyticsResponse {
    if (responses.isEmpty()) return AnalyticsResponse(period_days = periodDays)

    val daily =
        responses
            .flatMap { it.daily }
            .filter { it.day.isNotBlank() }
            .groupBy { it.day }
            .entries
            .sortedBy { it.key }
            .map { (day, entries) ->
                AnalyticsDailyEntry(
                    day = day,
                    input_tokens = sumNullableLong(entries.map { it.input_tokens }),
                    output_tokens = sumNullableLong(entries.map { it.output_tokens }),
                    cache_read_tokens = sumNullableLong(entries.map { it.cache_read_tokens }),
                    reasoning_tokens = sumNullableLong(entries.map { it.reasoning_tokens }),
                    estimated_cost = sumRecordedCosts(entries.map { it.estimated_cost }),
                    actual_cost = sumRecordedCosts(entries.map { it.actual_cost }),
                    sessions = entries.sumOf { it.sessions },
                    api_calls = entries.sumOf { it.api_calls },
                )
            }

    val byTask = mergeAuxiliaryTasks(responses.flatMap { it.by_task })

    val byModel =
        responses
            .flatMap { it.by_model }
            .groupBy { it.model }
            .values
            .map { entries ->
                AnalyticsModelEntry(
                    model = entries.first().model,
                    input_tokens = sumNullableLong(entries.map { it.input_tokens }),
                    output_tokens = sumNullableLong(entries.map { it.output_tokens }),
                    estimated_cost = sumRecordedCosts(entries.map { it.estimated_cost }),
                    sessions = entries.sumOf { it.sessions },
                    api_calls = entries.sumOf { it.api_calls },
                    aux_tasks = mergeAuxiliaryTasks(entries.flatMap { it.aux_tasks }),
                )
            }.sortedWith(
                compareByDescending<AnalyticsModelEntry> { (it.input_tokens ?: 0L) + (it.output_tokens ?: 0L) }
                    .thenByDescending { it.api_calls }
                    .thenBy { it.model },
            )

    val topSkillsRaw =
        responses
            .flatMap { it.skills.top_skills }
            .groupBy { it.skill }
            .values
            .map { entries ->
                AnalyticsSkillEntry(
                    skill = entries.first().skill,
                    view_count = entries.sumOf { it.view_count },
                    manage_count = entries.sumOf { it.manage_count },
                    total_count = entries.sumOf { it.total_count },
                    percentage = 0.0,
                    last_used_at = entries.mapNotNull { it.last_used_at }.maxOrNull(),
                )
            }
    val skillSummary =
        AnalyticsSkillsSummary(
            total_skill_loads = responses.sumOf { it.skills.summary.total_skill_loads },
            total_skill_edits = responses.sumOf { it.skills.summary.total_skill_edits },
            total_skill_actions = responses.sumOf { it.skills.summary.total_skill_actions },
            distinct_skills_used =
                if (topSkillsRaw.isNotEmpty()) {
                    topSkillsRaw.size
                } else {
                    responses.maxOf { it.skills.summary.distinct_skills_used }
                },
        )
    val skillDenominator =
        skillSummary.total_skill_actions.takeIf { it > 0 }
            ?: topSkillsRaw.sumOf { it.total_count }
    val topSkills =
        topSkillsRaw
            .map { entry ->
                entry.copy(
                    percentage =
                        if (skillDenominator > 0) {
                            entry.total_count * 100.0 / skillDenominator
                        } else {
                            0.0
                        },
                )
            }.sortedWith(
                compareByDescending<AnalyticsSkillEntry> { it.total_count }.thenBy { it.skill },
            )

    val toolsRaw =
        responses
            .flatMap { it.tools }
            .groupBy { it.tool }
            .values
            .map { entries ->
                AnalyticsToolUsage(
                    tool = entries.first().tool,
                    count = entries.sumOf { it.count },
                    percentage = 0.0,
                )
            }
    val toolTotal = toolsRaw.sumOf { it.count }
    val tools =
        toolsRaw
            .map { entry ->
                entry.copy(
                    percentage = if (toolTotal > 0) entry.count * 100.0 / toolTotal else 0.0,
                )
            }.sortedWith(
                compareByDescending<AnalyticsToolUsage> { it.count }.thenBy { it.tool },
            )

    return AnalyticsResponse(
        daily = daily,
        by_model = byModel,
        by_task = byTask,
        totals =
            AnalyticsTotals(
                total_input = sumNullableLong(responses.map { it.totals.total_input }),
                total_output = sumNullableLong(responses.map { it.totals.total_output }),
                total_cache_read = sumNullableLong(responses.map { it.totals.total_cache_read }),
                total_reasoning = sumNullableLong(responses.map { it.totals.total_reasoning }),
                total_estimated_cost = sumRecordedCosts(responses.map { it.totals.total_estimated_cost }),
                total_actual_cost = sumRecordedCosts(responses.map { it.totals.total_actual_cost }),
                total_sessions = responses.sumOf { it.totals.total_sessions },
                total_api_calls = sumNullableInt(responses.map { it.totals.total_api_calls }),
            ),
        period_days = periodDays,
        calendar_today =
            responses
                .mapNotNull { it.calendar_today?.takeIf { day -> day.isNotBlank() } }
                .maxOrNull(),
        skills = AnalyticsSkills(summary = skillSummary, top_skills = topSkills),
        tools = tools,
    )
}

internal fun mergeModelsAnalyticsResponses(
    responses: List<ModelsAnalyticsResponse>,
    periodDays: Int,
): ModelsAnalyticsResponse {
    if (responses.isEmpty()) return ModelsAnalyticsResponse(period_days = periodDays)

    val models =
        responses
            .flatMap { it.models }
            .groupBy { it.model to it.provider }
            .values
            .map { entries ->
                val input = sumNullableLong(entries.map { it.input_tokens })
                val output = sumNullableLong(entries.map { it.output_tokens })
                val sessions = entries.sumOf { it.sessions }
                ModelsAnalyticsModelEntry(
                    model = entries.first().model,
                    provider = entries.first().provider,
                    input_tokens = input,
                    output_tokens = output,
                    cache_read_tokens = sumNullableLong(entries.map { it.cache_read_tokens }),
                    reasoning_tokens = sumNullableLong(entries.map { it.reasoning_tokens }),
                    estimated_cost = sumRecordedCosts(entries.map { it.estimated_cost }),
                    actual_cost = sumRecordedCosts(entries.map { it.actual_cost }),
                    sessions = sessions,
                    api_calls = entries.sumOf { it.api_calls },
                    tool_calls = sumNullableInt(entries.map { it.tool_calls }),
                    last_used_at = entries.mapNotNull { it.last_used_at }.maxOrNull(),
                    avg_tokens_per_session =
                        if (sessions > 0 && (input != null || output != null)) {
                            ((input ?: 0L) + (output ?: 0L)).toDouble() / sessions
                        } else {
                            null
                        },
                    capabilities =
                        entries.firstOrNull { it.capabilities?.hasMetadata == true }?.capabilities
                            ?: entries.firstNotNullOfOrNull { it.capabilities },
                )
            }.sortedWith(
                compareByDescending<ModelsAnalyticsModelEntry> {
                    (it.input_tokens ?: 0L) + (it.output_tokens ?: 0L)
                }.thenByDescending { it.api_calls }
                    .thenBy { it.model }
                    .thenBy { it.provider },
            )

    return ModelsAnalyticsResponse(
        models = models,
        totals =
            ModelsAnalyticsTotals(
                distinct_models = models.map { it.model }.distinct().size,
                total_input = sumNullableLong(responses.map { it.totals.total_input }),
                total_output = sumNullableLong(responses.map { it.totals.total_output }),
                total_cache_read = sumNullableLong(responses.map { it.totals.total_cache_read }),
                total_reasoning = sumNullableLong(responses.map { it.totals.total_reasoning }),
                total_estimated_cost = sumRecordedCosts(responses.map { it.totals.total_estimated_cost }),
                total_actual_cost = sumRecordedCosts(responses.map { it.totals.total_actual_cost }),
                total_sessions = responses.sumOf { it.totals.total_sessions },
                total_api_calls = responses.sumOf { it.totals.total_api_calls },
            ),
        period_days = periodDays,
    )
}

private fun mergeAuxiliaryTasks(tasks: List<AnalyticsAuxiliaryTask>): List<AnalyticsAuxiliaryTask> =
    tasks
        .groupBy { it.task }
        .values
        .map { entries ->
            AnalyticsAuxiliaryTask(
                task = entries.first().task,
                input_tokens = sumNullableLong(entries.map { it.input_tokens }),
                output_tokens = sumNullableLong(entries.map { it.output_tokens }),
                estimated_cost = sumRecordedCosts(entries.map { it.estimated_cost }),
                api_calls = entries.sumOf { it.api_calls },
                models = entries.flatMap { it.models }.distinct().sorted(),
            )
        }.sortedWith(
            compareByDescending<AnalyticsAuxiliaryTask> { (it.input_tokens ?: 0L) + (it.output_tokens ?: 0L) }
                .thenByDescending { it.api_calls }
                .thenBy { it.task },
        )

private fun sumNullableLong(values: List<Long?>): Long? {
    val present = values.filterNotNull()
    return if (present.isEmpty()) null else present.sum()
}

private fun sumNullableInt(values: List<Int?>): Int? {
    val present = values.filterNotNull()
    return if (present.isEmpty()) null else present.sum()
}

private fun sumRecordedCosts(values: List<Double?>): Double? {
    val present = values.mapNotNull { positiveRecordedAmount(it) }
    return if (present.isEmpty()) null else present.sum()
}
