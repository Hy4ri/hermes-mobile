package com.m57.hermescontrol.widget

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.DiskStats
import com.m57.hermescontrol.data.model.MemoryStats
import com.m57.hermescontrol.data.model.SystemStatsResponse
import com.m57.hermescontrol.supporter.SupporterAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemStatsWidgetDataTest {
    private val host = DataScope("first", "https://first.example", "default")
    private val reading = SystemStatsReading("first", 0.0, 44.2, 100.0)

    @Test
    fun missingAndInvalidMetricsAreNotReportedAsZero() {
        val stats =
            SystemStatsResponse(
                cpu_percent = 0.0,
                memory = MemoryStats(used = 42, total = 100),
                disk = DiskStats(percent = Double.NaN),
            ).widgetReading()
        assertEquals(SystemStatsReading(null, 0.0, null, null), stats)
        assertNull(SystemStatsResponse(cpu_percent = -0.1, disk = DiskStats(percent = 101.0)).widgetReading())
    }

    @Test
    fun acceptsEachReportedPercentageIndependently() {
        val source =
            SystemStatsResponse(
                hostname = "first",
                cpu_percent = 0.0,
                memory = MemoryStats(percent = 44.2),
                disk = DiskStats(percent = 100.0),
            )
        assertEquals(reading, source.widgetReading())
        assertEquals(
            SystemStatsReading(null, null, 0.0, null),
            SystemStatsResponse(
                memory = MemoryStats(percent = 0.0),
            ).widgetReading(),
        )
    }

    @Test
    fun onlyAnUnwiredDebugEntitlementMayDefaultToGranted() {
        assertEquals(StatsAccess.Ready, statsAccess(null, locked = false, owner = host))
        assertEquals(StatsAccess.Locked, statsAccess(SupporterAccess.Granted, locked = true, owner = host))
        assertEquals(StatsAccess.SupporterRequired, statsAccess(SupporterAccess.NotOwned, locked = false, owner = host))
        for (access in listOf(SupporterAccess.Unverified, SupporterAccess.RestoreRequired)) {
            assertEquals(StatsAccess.Restore, statsAccess(access, locked = false, owner = host))
        }
        assertEquals(StatsAccess.SignIn, statsAccess(SupporterAccess.Granted, locked = false, owner = null))
    }

    @Test
    fun offlineRetainsTheSampleButAgeOrFailureMarksItStale() {
        val result = StatsRefresh.Sample(reading, wallAt = 1_000L, elapsedAt = 100L)
        val fresh = StatsReadout().apply(result)
        assertFalse(fresh.isStale(100L + STATS_REFRESH_PERIOD_MS - 1))
        assertTrue(fresh.isStale(100L + STATS_REFRESH_PERIOD_MS))
        val offline = fresh.apply(StatsRefresh.Offline)
        assertEquals(result, offline.sample)
        assertTrue(offline.isStale(101L))
        assertEquals(StatsNotice.Offline, StatsReadout().apply(StatsRefresh.Offline).notice)
        assertFalse(offline.apply(result.copy(elapsedAt = 200)).isStale(200))
    }

    @Test
    fun confirmedUnsupportedOrUnauthorizedNeverKeepsOldValues() {
        val fresh = StatsReadout().apply(StatsRefresh.Sample(reading, 1_000L, 100L))
        for (code in listOf(404, 405, 410, 501)) {
            val unavailable = fresh.apply(statsHttpFailure(code))
            assertNull(unavailable.sample)
            assertEquals(StatsNotice.Unsupported, unavailable.notice)
        }
        for (code in listOf(401, 403)) {
            val unauthorized = fresh.apply(statsHttpFailure(code))
            assertNull(unauthorized.sample)
            assertEquals(StatsNotice.SignIn, unauthorized.notice)
        }
        for (code in listOf(408, 429, 503)) {
            val retryable = fresh.apply(statsHttpFailure(code))
            assertEquals(fresh.sample, retryable.sample)
            assertEquals(StatsNotice.RefreshFailed, retryable.notice)
            assertTrue(retryable.isStale(101L))
        }
    }
}
