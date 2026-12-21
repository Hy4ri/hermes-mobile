package com.m57.hermescontrol.data.wrapped

import com.m57.hermescontrol.data.model.AnalyticsAuxiliaryTask
import com.m57.hermescontrol.data.model.AnalyticsDailyEntry
import com.m57.hermescontrol.data.model.AnalyticsModelEntry
import com.m57.hermescontrol.data.model.AnalyticsResponse
import com.m57.hermescontrol.data.model.AnalyticsSkillEntry
import com.m57.hermescontrol.data.model.AnalyticsSkills
import com.m57.hermescontrol.data.model.AnalyticsSkillsSummary
import com.m57.hermescontrol.data.model.AnalyticsToolUsage
import com.m57.hermescontrol.data.model.AnalyticsTotals
import com.m57.hermescontrol.data.model.ModelsAnalyticsModelEntry
import com.m57.hermescontrol.data.model.ModelsAnalyticsResponse
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionStatsResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime

class Wrapped2026SummaryTest {
    @Test
    fun windowCoversDec20ThroughJan3Inclusive() {
        assertFalse(isWrapped2026Window(LocalDate.of(2026, 12, 19)))
        assertTrue(isWrapped2026Window(LocalDate.of(2026, 12, 20)))
        assertTrue(isWrapped2026Window(LocalDate.of(2026, 12, 31)))
        assertTrue(isWrapped2026Window(LocalDate.of(2027, 1, 3)))
        assertFalse(isWrapped2026Window(LocalDate.of(2027, 1, 4)))
    }

    @Test
    fun autoShowGateRejectsEveryBlockedCondition() {
        val inWindow = LocalDate.of(2026, 12, 26)
        assertTrue(
            shouldAutoShowWrapped2026(
                date = inWindow,
                seen = false,
                isFreshInstall = false,
                launchWasDirectIntent = false,
                whatsNewShowing = false,
                appLockBlocked = false,
                hasEnoughHistory = true,
            ),
        )
        assertFalse(shouldAutoShowWrapped2026(LocalDate.of(2026, 12, 19), false, false, false, false, false, true))
        assertFalse(shouldAutoShowWrapped2026(inWindow, true, false, false, false, false, true))
        assertFalse(shouldAutoShowWrapped2026(inWindow, false, true, false, false, false, true))
        assertFalse(shouldAutoShowWrapped2026(inWindow, false, false, true, false, false, true))
        assertFalse(shouldAutoShowWrapped2026(inWindow, false, false, false, true, false, true))
        assertFalse(shouldAutoShowWrapped2026(inWindow, false, false, false, false, true, true))
        assertFalse(shouldAutoShowWrapped2026(inWindow, false, false, false, false, false, false))
    }

    @Test
    fun builds365DaySummaryKeepingCacheAndReasoningSeparate() {
        val end = LocalDate.of(2026, 12, 20)
        val daily =
            listOf(
                AnalyticsDailyEntry(
                    day = "2025-12-21",
                    input_tokens = 10_000,
                    output_tokens = 5_000,
                    api_calls = 4,
                    sessions = 1,
                ),
                AnalyticsDailyEntry(
                    day = "2026-11-16",
                    input_tokens = 30_000,
                    output_tokens = 10_000,
                    api_calls = 8,
                    sessions = 2,
                ),
                AnalyticsDailyEntry(
                    day = "2026-11-17",
                    input_tokens = 40_000,
                    output_tokens = 20_000,
                    api_calls = 10,
                    sessions = 3,
                ),
                AnalyticsDailyEntry(
                    day = "2026-11-18",
                    input_tokens = 150_000,
                    output_tokens = 64_000,
                    api_calls = 40,
                    sessions = 8,
                ),
                AnalyticsDailyEntry(
                    day = "2026-11-19",
                    input_tokens = 20_000,
                    output_tokens = 10_000,
                    api_calls = 6,
                    sessions = 1,
                ),
                AnalyticsDailyEntry(
                    day = "2024-01-01",
                    input_tokens = 999_999,
                    output_tokens = 0,
                    api_calls = 99,
                    sessions = 9,
                ),
                AnalyticsDailyEntry(
                    day = "bad-date",
                    input_tokens = 1_000,
                    output_tokens = 0,
                    api_calls = 2,
                    sessions = 1,
                ),
            )
        val response =
            AnalyticsResponse(
                daily = daily,
                calendar_today = end.toString(),
                totals =
                    AnalyticsTotals(
                        total_input = 7_000_000L,
                        total_output = 2_800_000L,
                        total_cache_read = 4_600_000L,
                        total_reasoning = 1_300_000L,
                        total_sessions = 1_420,
                        total_api_calls = 11_840,
                    ),
                by_model =
                    listOf(
                        AnalyticsModelEntry(
                            model = "claude-sonnet-4-5",
                            input_tokens = 4_000_000L,
                            output_tokens = 1_400_000L,
                        ),
                        AnalyticsModelEntry(model = "gpt-5", input_tokens = 3_000_000L, output_tokens = 1_400_000L),
                    ),
                by_task =
                    listOf(
                        AnalyticsAuxiliaryTask(
                            task = "title_gen",
                            input_tokens = 200_000L,
                            output_tokens = 50_000L,
                            api_calls = 40,
                        ),
                    ),
                tools =
                    listOf(
                        AnalyticsToolUsage(tool = "terminal", count = 2480, percentage = 34.0),
                        AnalyticsToolUsage(tool = "read_file", count = 1200, percentage = 16.0),
                    ),
                skills =
                    AnalyticsSkills(
                        summary =
                            AnalyticsSkillsSummary(
                                total_skill_loads = 210,
                                total_skill_edits = 34,
                                total_skill_actions = 244,
                                distinct_skills_used = 7,
                            ),
                        top_skills =
                            listOf(
                                AnalyticsSkillEntry(
                                    skill = "android-development",
                                    total_count = 164,
                                    percentage = 28.0,
                                ),
                                AnalyticsSkillEntry(skill = "git-workflows", total_count = 80, percentage = 14.0),
                            ),
                    ),
            )

        val summary =
            buildWrapped2026Summary(
                usage = response,
                today = end,
                sessionStats = SessionStatsResponse(total = 1_420, messages = 24_860),
                modelsAnalytics =
                    ModelsAnalyticsResponse(
                        models =
                            listOf(
                                ModelsAnalyticsModelEntry(
                                    model = "claude-sonnet-4-5",
                                    provider = "anthropic",
                                    input_tokens = 4_000_000L,
                                    output_tokens = 1_400_000L,
                                ),
                                ModelsAnalyticsModelEntry(
                                    model = "gpt-5",
                                    provider = "openai",
                                    input_tokens = 3_000_000L,
                                    output_tokens = 1_400_000L,
                                ),
                            ),
                    ),
                recentSessions =
                    listOf(
                        SessionInfo(
                            id = "s1",
                            source = "android",
                            last_active =
                                ZonedDateTime
                                    .of(2026, 11, 18, 23, 15, 0, 0, ZoneOffset.UTC)
                                    .toEpochSecond()
                                    .toDouble(),
                        ),
                        SessionInfo(
                            id = "s2",
                            source = "android",
                            last_active =
                                ZonedDateTime
                                    .of(2026, 11, 19, 23, 45, 0, 0, ZoneOffset.UTC)
                                    .toEpochSecond()
                                    .toDouble(),
                        ),
                        SessionInfo(
                            id = "s3",
                            source = "desktop",
                            last_active =
                                ZonedDateTime
                                    .of(2026, 11, 19, 14, 10, 0, 0, ZoneOffset.UTC)
                                    .toEpochSecond()
                                    .toDouble(),
                        ),
                    ),
                zoneId = ZoneOffset.UTC,
            )

        assertEquals(WRAPPED_WINDOW_DAYS, summary.days.size)
        assertEquals(LocalDate.of(2025, 12, 21), summary.periodStart)
        assertEquals(end, summary.periodEnd)
        assertEquals(9_800_000L, summary.recordedTokens)
        assertEquals(4_600_000L, summary.cacheReadTokens)
        assertEquals(1_300_000L, summary.reasoningTokens)
        assertEquals(5, summary.activeDays)
        assertEquals(4, summary.bestStreakDays)
        assertEquals(LocalDate.of(2026, 11, 18), summary.peakDay)
        assertEquals(214_000L, summary.peakDayTokens)
        assertEquals(6_901L, summary.avgTokensPerSession)
        assertFalse(summary.isPartialYear)
        assertTrue(summary.hasEnoughHistory)

        assertNotNull(summary.topModel)
        assertEquals("claude-sonnet-4-5", summary.topModel?.name)
        assertEquals(5_400_000L, summary.topModel?.value)
        assertEquals(55, summary.topModel?.percent)

        assertEquals("terminal", summary.topTool?.name)
        assertEquals(34, summary.topTool?.percent)

        assertEquals("android-development", summary.topSkill?.name)
        assertEquals(28, summary.topSkill?.percent)

        assertEquals(listOf("claude-sonnet-4-5", "gpt-5"), summary.topModels.map { it.name })
        assertEquals(listOf("terminal", "read_file"), summary.topTools.map { it.name })
        assertEquals(listOf("android-development", "git-workflows"), summary.topSkills.map { it.name })
        assertEquals(java.time.YearMonth.of(2026, 11), summary.busiestMonth)
        assertEquals(344_000L, summary.busiestMonthTokens)
        assertEquals(DayOfWeek.WEDNESDAY, summary.favoriteWeekday)
        assertEquals(71, summary.inputSharePercent)
        assertEquals(29, summary.outputSharePercent)
        assertEquals(39, summary.cacheHitPercent)
        assertEquals(1_960_000L, summary.avgTokensPerActiveDay)
        assertEquals(8, summary.avgCallsPerSession)
        assertEquals(2, summary.distinctModels)
        assertEquals(2, summary.distinctTools)
        assertEquals(7, summary.distinctSkills)
        assertEquals(3_680L, summary.totalToolCalls)
        assertEquals(210, summary.totalSkillLoads)
        assertEquals(34, summary.totalSkillEdits)
        assertEquals(listOf("title_gen"), summary.topTasks.map { it.name })
        assertEquals(7, summary.weekdayActivity.size)
        assertEquals(329, summary.longestBreakDays)
        assertEquals(24_860, summary.totalMessages)
        assertEquals(1_420, summary.totalStoredSessions)
        assertEquals(17, summary.avgMessagesPerSession)
        assertEquals(listOf("anthropic", "openai"), summary.topProviders.map { it.name })
        assertEquals(listOf("android", "desktop"), summary.topSources.map { it.name })
        assertEquals(23, summary.peakHour)
        assertEquals(WrappedPersona.NIGHT_OWL, summary.persona)
        assertEquals("11 PM", formatWrappedHour(23))
    }

    @Test
    fun detectsPartialYearAndEmptyHistory() {
        val end = LocalDate.of(2026, 12, 20)
        val partial =
            buildWrapped2026Summary(
                AnalyticsResponse(
                    daily = listOf(AnalyticsDailyEntry(day = "2026-09-01", input_tokens = 1200, api_calls = 2)),
                    totals = AnalyticsTotals(total_input = 1200, total_sessions = 1, total_api_calls = 2),
                ),
                today = end,
            )
        assertTrue(partial.isPartialYear)
        assertEquals(LocalDate.of(2026, 9, 1), partial.firstObservedDate)
        assertTrue(partial.hasEnoughHistory)

        val empty = buildWrapped2026Summary(AnalyticsResponse(), today = end)
        assertFalse(empty.hasEnoughHistory)
        assertEquals(0, empty.activeDays)
        assertEquals(0, empty.bestStreakDays)
        assertNull(empty.peakDay)
    }

    @Test
    fun formatsTokensAndAlignsHeatmapToSunday() {
        assertEquals("0", formatWrappedTokens(0))
        assertEquals("999", formatWrappedTokens(999))
        assertEquals("1.5K", formatWrappedTokens(1_500))
        assertEquals("9.8M", formatWrappedTokens(9_800_000))
        assertEquals("1.2B", formatWrappedTokens(1_200_000_000))
        assertEquals(DayOfWeek.SUNDAY, heatmapStartSunday(LocalDate.of(2025, 12, 21)).dayOfWeek)
        assertEquals(DayOfWeek.SUNDAY, heatmapStartSunday(LocalDate.of(2026, 12, 20)).dayOfWeek)
        assertEquals(DayOfWeek.SUNDAY, heatmapStartSunday(LocalDate.of(2026, 12, 23)).dayOfWeek)
    }
}
