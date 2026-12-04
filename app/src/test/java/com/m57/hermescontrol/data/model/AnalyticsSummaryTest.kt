package com.m57.hermescontrol.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnalyticsSummaryTest {
    @Test
    fun countsDistinctValidServerDatesWithRecordedCalls() {
        val usage =
            AnalyticsResponse(
                daily =
                    listOf(
                        AnalyticsDailyEntry(day = "2026-12-01", api_calls = 3),
                        AnalyticsDailyEntry(day = "2026-12-01", api_calls = 1),
                        AnalyticsDailyEntry(day = "2026-12-03", sessions = 2),
                        AnalyticsDailyEntry(day = "", api_calls = 2),
                    ),
                totals = AnalyticsTotals(total_input = 12, total_output = 8, total_cache_read = 4, total_reasoning = 2),
            )
        assertEquals(20L, usage.summary().tokens)
        assertEquals(1, usage.summary().activeDays)
        assertEquals(listOf("2026-12-01", "2026-12-02", "2026-12-03"), usage.calendarSeries().map { it.day })
    }

    @Test
    fun doesNotPresentMissingActualCostAsFree() {
        for (cost in listOf(null, 0.0, -0.3, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(recordedActualCost(cost))
        }
        assertEquals(0.0004, requireNotNull(recordedActualCost(0.0004)), 0.0)
    }

    @Test
    fun doesNotPresentUnknownCostAsFree() {
        for (cost in listOf(null, 0.0, -0.3, Double.NaN)) {
            assertNull(AnalyticsResponse(totals = AnalyticsTotals(total_estimated_cost = cost)).summary().estimatedCost)
        }
        assertEquals(0.3, recordedEstimate(0.3)!!, 0.0)
        assertEquals(0, AnalyticsResponse().summary().activeDays)
    }
}
