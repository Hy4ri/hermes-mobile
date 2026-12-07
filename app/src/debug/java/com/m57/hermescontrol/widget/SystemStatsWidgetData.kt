package com.m57.hermescontrol.widget

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.SystemStatsResponse
import com.m57.hermescontrol.supporter.SupporterAccess

internal const val STATS_REFRESH_PERIOD_MS = 1_800_000L

internal data class SystemStatsReading(
    val hostname: String?,
    val cpu: Double?,
    val ram: Double?,
    val disk: Double?,
)

internal fun SystemStatsResponse.widgetReading(): SystemStatsReading? {
    val cpu = cpu_percent.validPercent()
    val ram = memory?.percent.validPercent()
    val disk = disk?.percent.validPercent()
    if (cpu == null && ram == null && disk == null) return null
    val host = hostname?.trim()?.takeIf { it.isNotEmpty() }?.take(128)
    return SystemStatsReading(host, cpu, ram, disk)
}

private fun Double?.validPercent(): Double? = this?.takeIf { it in 0.0..100.0 }

internal enum class StatsAccess { Ready, Locked, SupporterRequired, Restore, SignIn }

internal fun statsAccess(
    access: SupporterAccess?,
    locked: Boolean,
    owner: DataScope?,
): StatsAccess =
    when {
        locked -> StatsAccess.Locked

        access == SupporterAccess.NotOwned -> StatsAccess.SupporterRequired

        // A null billing source is only allowed because the entire provider is debug-only.
        access != null && access != SupporterAccess.Granted -> StatsAccess.Restore

        owner == null -> StatsAccess.SignIn

        else -> StatsAccess.Ready
    }

internal sealed interface StatsRefresh {
    data class Sample(
        val values: SystemStatsReading,
        val wallAt: Long,
        val elapsedAt: Long,
    ) : StatsRefresh

    data object Offline : StatsRefresh

    data object RetryableFailure : StatsRefresh

    data object Unsupported : StatsRefresh

    data object SignIn : StatsRefresh

    data object Unavailable : StatsRefresh
}

internal enum class StatsNotice { Loading, Offline, RefreshFailed, Unsupported, SignIn, Unavailable }

internal data class StatsReadout(
    val sample: StatsRefresh.Sample? = null,
    val notice: StatsNotice = StatsNotice.Loading,
) {
    fun apply(result: StatsRefresh): StatsReadout =
        when (result) {
            is StatsRefresh.Sample -> StatsReadout(sample = result)
            StatsRefresh.Offline -> copy(notice = StatsNotice.Offline)
            StatsRefresh.RetryableFailure -> copy(notice = StatsNotice.RefreshFailed)
            StatsRefresh.Unsupported -> StatsReadout(notice = StatsNotice.Unsupported)
            StatsRefresh.SignIn -> StatsReadout(notice = StatsNotice.SignIn)
            StatsRefresh.Unavailable -> StatsReadout(notice = StatsNotice.Unavailable)
        }

    fun isStale(now: Long): Boolean {
        val last = sample ?: return false
        return notice == StatsNotice.Offline || notice == StatsNotice.RefreshFailed ||
            now - last.elapsedAt >= STATS_REFRESH_PERIOD_MS
    }
}

internal fun statsHttpFailure(code: Int): StatsRefresh =
    when (code) {
        401, 403 -> StatsRefresh.SignIn
        404, 405, 410, 501 -> StatsRefresh.Unsupported
        408, 429, in 500..599 -> StatsRefresh.RetryableFailure
        else -> StatsRefresh.Unavailable
    }
