package com.m57.hermescontrol.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Regression coverage for #2064: merging must sum additive fields, merge daily
// series by day (so activeDays/calendarSeries stay correct), keep missing pricing
// null, and recompute derived rates from merged totals instead of averaging rates.
class AnalyticsAggregatorTest {
    @Test
    fun mergesDailyByDayAndCountsDistinctActiveDays() {
        val a =
            AnalyticsResponse(
                daily =
                    listOf(
                        AnalyticsDailyEntry(
                            day = "2026-12-01",
                            input_tokens = 100,
                            output_tokens = 50,
                            api_calls = 2,
                            sessions = 1,
                        ),
                        AnalyticsDailyEntry(day = "2026-12-02", input_tokens = 10, output_tokens = 5, api_calls = 0),
                    ),
                totals = AnalyticsTotals(total_input = 110, total_output = 55, total_sessions = 1, total_api_calls = 2),
                period_days = 30,
            )
        val b =
            AnalyticsResponse(
                daily =
                    listOf(
                        AnalyticsDailyEntry(
                            day = "2026-12-01",
                            input_tokens = 200,
                            output_tokens = 100,
                            api_calls = 3,
                            sessions = 2,
                        ),
                        AnalyticsDailyEntry(
                            day = "2026-12-03",
                            input_tokens = 20,
                            output_tokens = 10,
                            api_calls = 1,
                            sessions = 1,
                        ),
                    ),
                totals =
                    AnalyticsTotals(
                        total_input = 220,
                        total_output = 110,
                        total_sessions = 3,
                        total_api_calls = 4,
                    ),
                period_days = 30,
            )

        val merged = mergeAnalyticsResponses(listOf(a, b), periodDays = 30)

        assertEquals(listOf("2026-12-01", "2026-12-02", "2026-12-03"), merged.daily.map { it.day })
        assertEquals(300L, merged.daily[0].input_tokens)
        assertEquals(5, merged.daily[0].api_calls)
        assertEquals(2, merged.summary().activeDays)
        assertEquals(
            listOf("2026-12-01", "2026-12-02", "2026-12-03"),
            merged.calendarSeries().map { it.day },
        )
        assertEquals(495L, merged.summary().tokens)
        assertEquals(4, merged.totals.total_sessions)
        assertEquals(30, merged.period_days)
    }

    @Test
    fun preservesMissingPricingInsteadOfReportingZero() {
        val unpriced =
            AnalyticsResponse(
                totals = AnalyticsTotals(total_input = 10, total_estimated_cost = null, total_actual_cost = 0.0),
            )
        val zeroPriced =
            AnalyticsResponse(
                totals = AnalyticsTotals(total_input = 10, total_estimated_cost = 0.0, total_actual_cost = null),
            )

        val noPricing = mergeAnalyticsResponses(listOf(unpriced, zeroPriced), periodDays = 7)
        assertNull(noPricing.totals.total_estimated_cost)
        assertNull(noPricing.totals.total_actual_cost)
        assertNull(noPricing.summary().estimatedCost)

        val priced =
            AnalyticsResponse(
                totals = AnalyticsTotals(total_input = 10, total_estimated_cost = 0.25, total_actual_cost = 0.2),
            )
        val withPricing = mergeAnalyticsResponses(listOf(unpriced, priced), periodDays = 7)
        assertEquals(0.25, withPricing.totals.total_estimated_cost!!, 0.0)
        assertEquals(0.2, withPricing.totals.total_actual_cost!!, 0.0)
    }

    @Test
    fun recomputesSkillAndToolPercentagesFromMergedTotals() {
        val a =
            AnalyticsResponse(
                skills =
                    AnalyticsSkills(
                        summary =
                            AnalyticsSkillsSummary(
                                total_skill_loads = 3,
                                total_skill_edits = 1,
                                total_skill_actions = 80,
                                distinct_skills_used = 1,
                            ),
                        top_skills =
                            listOf(
                                AnalyticsSkillEntry(
                                    skill = "a",
                                    view_count = 3,
                                    manage_count = 1,
                                    total_count = 4,
                                    percentage = 5.0,
                                ),
                            ),
                    ),
                tools = listOf(AnalyticsToolUsage(tool = "search", count = 90, percentage = 90.0)),
            )
        val b =
            AnalyticsResponse(
                skills =
                    AnalyticsSkills(
                        summary =
                            AnalyticsSkillsSummary(
                                total_skill_loads = 1,
                                total_skill_edits = 1,
                                total_skill_actions = 20,
                                distinct_skills_used = 2,
                            ),
                        top_skills =
                            listOf(
                                AnalyticsSkillEntry(
                                    skill = "a",
                                    view_count = 1,
                                    manage_count = 1,
                                    total_count = 6,
                                    percentage = 30.0,
                                ),
                                AnalyticsSkillEntry(skill = "b", total_count = 90, percentage = 90.0),
                            ),
                    ),
                tools =
                    listOf(
                        AnalyticsToolUsage(tool = "search", count = 10, percentage = 100.0),
                        AnalyticsToolUsage(tool = "read", count = 60, percentage = 6.0),
                    ),
            )

        val merged = mergeAnalyticsResponses(listOf(a, b), periodDays = 30)

        assertEquals(4, merged.skills.summary.total_skill_loads)
        assertEquals(100, merged.skills.summary.total_skill_actions)
        assertEquals(2, merged.skills.summary.distinct_skills_used)
        assertEquals(listOf("b", "a"), merged.skills.top_skills.map { it.skill })
        assertEquals(
            10.0,
            merged.skills.top_skills
                .first { it.skill == "a" }
                .percentage,
            0.0,
        )
        assertEquals(
            90.0,
            merged.skills.top_skills
                .first { it.skill == "b" }
                .percentage,
            0.0,
        )
        assertEquals(listOf("search", "read"), merged.tools.map { it.tool })
        assertEquals(100, merged.tools.first().count)
        assertEquals(100.0 * 100 / 160, merged.tools.first().percentage, 1e-9)
    }

    @Test
    fun mergesModelsByModelAndProviderRecomputesAvgAndDistinct() {
        val a =
            ModelsAnalyticsResponse(
                models =
                    listOf(
                        ModelsAnalyticsModelEntry(
                            model = "m1",
                            provider = "p1",
                            input_tokens = 100,
                            output_tokens = 100,
                            sessions = 1,
                            api_calls = 2,
                            avg_tokens_per_session = 200.0,
                        ),
                    ),
                totals =
                    ModelsAnalyticsTotals(
                        distinct_models = 1,
                        total_input = 100,
                        total_output = 100,
                        total_sessions = 1,
                        total_api_calls = 2,
                    ),
            )
        val b =
            ModelsAnalyticsResponse(
                models =
                    listOf(
                        ModelsAnalyticsModelEntry(
                            model = "m1",
                            provider = "p1",
                            input_tokens = 300,
                            output_tokens = 300,
                            sessions = 3,
                            api_calls = 6,
                            avg_tokens_per_session = 200.0,
                        ),
                        ModelsAnalyticsModelEntry(
                            model = "m1",
                            provider = "p2",
                            input_tokens = 50,
                            output_tokens = 50,
                            sessions = 1,
                            api_calls = 1,
                        ),
                    ),
                totals =
                    ModelsAnalyticsTotals(
                        distinct_models = 2,
                        total_input = 350,
                        total_output = 350,
                        total_sessions = 4,
                        total_api_calls = 7,
                    ),
            )

        val merged = mergeModelsAnalyticsResponses(listOf(a, b), periodDays = 30)

        assertEquals(2, merged.models.size)
        assertEquals(1, merged.totals.distinct_models)
        val p1 = merged.models.first { it.provider == "p1" }
        assertEquals(400L, p1.input_tokens)
        assertEquals(4, p1.sessions)
        assertEquals(200.0, p1.avg_tokens_per_session!!, 0.0)
        assertEquals(450L, merged.totals.total_input)
        assertEquals(5, merged.totals.total_sessions)
    }

    @Test
    fun mergesByModelAuxTasksAndEmptyInput() {
        assertEquals(7, mergeAnalyticsResponses(emptyList(), periodDays = 7).period_days)
        assertEquals(7, mergeModelsAnalyticsResponses(emptyList(), periodDays = 7).period_days)

        fun aux(tokens: Long) =
            AnalyticsAuxiliaryTask(
                task = "title",
                input_tokens = tokens,
                output_tokens = 0,
                api_calls = 1,
                models = listOf("x"),
            )
        val a =
            AnalyticsResponse(
                by_model =
                    listOf(
                        AnalyticsModelEntry(model = "m", input_tokens = 100, aux_tasks = listOf(aux(10))),
                    ),
                by_task = listOf(aux(10)),
            )
        val b =
            AnalyticsResponse(
                by_model =
                    listOf(
                        AnalyticsModelEntry(
                            model = "m",
                            input_tokens = 300,
                            aux_tasks =
                                listOf(
                                    AnalyticsAuxiliaryTask(
                                        task = "title",
                                        input_tokens = 30,
                                        output_tokens = 0,
                                        api_calls = 2,
                                        models = listOf("y", "x"),
                                    ),
                                ),
                        ),
                    ),
                by_task =
                    listOf(
                        AnalyticsAuxiliaryTask(
                            task = "title",
                            input_tokens = 30,
                            output_tokens = 0,
                            api_calls = 2,
                            models = listOf("y"),
                        ),
                    ),
            )

        val merged = mergeAnalyticsResponses(listOf(a, b), periodDays = 30)

        assertEquals(1, merged.by_model.size)
        assertEquals(400L, merged.by_model[0].input_tokens)
        assertEquals(
            40L,
            merged.by_model[0]
                .aux_tasks
                .single()
                .input_tokens,
        )
        assertEquals(
            3,
            merged.by_model[0]
                .aux_tasks
                .single()
                .api_calls,
        )
        assertEquals(
            listOf("x", "y"),
            merged.by_model[0]
                .aux_tasks
                .single()
                .models,
        )
        assertEquals(40L, merged.by_task.single().input_tokens)
    }
}
