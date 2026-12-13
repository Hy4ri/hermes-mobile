package com.m57.hermescontrol.widget

import com.m57.hermescontrol.data.model.AnalyticsDailyEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class AnalyticsWidgetDataTest {
    @Test
    fun rangesUseBoundedDaysAndMigrateLegacyLifetimePreference() {
        assertEquals(listOf(1, 7, 30, 90, 365), TokenWidgetRange.entries.map { it.days })
        assertEquals(TokenWidgetRange.WEEK, TokenWidgetRange.fromPreference(null))
        assertEquals(TokenWidgetRange.WEEK, TokenWidgetRange.fromPreference("unknown"))
        assertEquals(TokenWidgetRange.YEAR, TokenWidgetRange.fromPreference("LIFETIME"))
        assertEquals(TokenWidgetRange.YEAR, TokenWidgetRange.fromPreference("YEAR"))
        assertEquals(TokenWidgetRange.QUARTER, TokenWidgetRange.fromPreference("QUARTER"))
    }

    @Test
    fun heatmapUsesGatewayDatesAndOnlyShowsObservedCalendarDays() {
        val today = LocalDate.parse("2026-12-04")
        val daily =
            listOf(
                AnalyticsDailyEntry(day = "2026-06-21", api_calls = 99),
                AnalyticsDailyEntry(day = "2026-11-15", api_calls = 52),
                AnalyticsDailyEntry(day = "2026-12-03", api_calls = 30),
                AnalyticsDailyEntry(day = "2026-12-05", api_calls = 150),
                AnalyticsDailyEntry(day = "invalid", api_calls = 100),
            )
        val cells = widgetCalendar(daily, today)
        assertEquals(168, cells.size)
        assertEquals(171, ACTIVITY_LOOKBACK_DAYS)
        assertEquals(LocalDate.parse("2026-06-22") to 0, cells.first())
        assertEquals(LocalDate.parse("2026-12-06") to null, cells.last())
        val days = cells.toMap()
        assertEquals(52, days[LocalDate.parse("2026-11-15")])
        assertEquals(30, days[today.minusDays(1)])
        assertEquals(0, days[today])
        assertNull(days[today.plusDays(1)])
        assertEquals(2, cells.count { (_, calls) -> calls != null && calls > 0 })
    }

    @Test
    fun serverCalendarDateOverridesTheDeviceWithGracefulFallbackForOlderGateways() {
        val deviceToday = LocalDate.parse("2026-12-05")
        val gatewayToday = LocalDate.parse("2026-12-04")
        assertEquals(gatewayToday, gatewayCalendarToday("2026-12-04", deviceToday))
        assertEquals(deviceToday, gatewayCalendarToday("bad", deviceToday))
        assertEquals(deviceToday, gatewayCalendarToday(null, deviceToday))
    }
}
