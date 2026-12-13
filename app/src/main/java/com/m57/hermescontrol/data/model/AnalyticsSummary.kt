package com.m57.hermescontrol.data.model

import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/** Local main-session usage, not provider billing. Cache and reasoning are not added again. */
data class AnalyticsSummary(
    val inputTokens: Long,
    val outputTokens: Long,
    val activeDays: Int,
    val estimatedCost: Double?,
) {
    val tokens: Long get() = inputTokens + outputTokens
}

fun AnalyticsResponse.summary(): AnalyticsSummary =
    AnalyticsSummary(
        inputTokens = totals.total_input ?: 0,
        outputTokens = totals.total_output ?: 0,
        activeDays =
            daily
                .asSequence()
                .filter { it.api_calls > 0 }
                .mapNotNull { analyticsDate(it.day) }
                .distinct()
                .count(),
        estimatedCost = recordedEstimate(totals.total_estimated_cost),
    )

// The backend coalesces missing estimates to zero. Zero cannot distinguish
// genuinely free usage from missing pricing, so only expose positive estimates.
internal fun recordedEstimate(value: Double?): Double? = positiveRecordedAmount(value)

// The same backend contract collapses missing actuals to zero. A positive
// recorded amount is usable but not a reconciliation against provider billing.
internal fun recordedActualCost(value: Double?): Double? = positiveRecordedAmount(value)

internal fun positiveRecordedAmount(value: Double?): Double? = value?.takeIf { it.isFinite() && it > 0 }

internal fun AnalyticsResponse.calendarSeries(): List<AnalyticsDailyEntry> {
    val dated = daily.mapNotNull { entry -> analyticsDate(entry.day)?.let { it to entry } }.toMap()
    val end = dated.keys.maxOrNull() ?: return emptyList()
    // Fill gaps between observed dates without pretending that the client knows
    // the server's current local date. Bound the series even for malformed data.
    val start = maxOf(dated.keys.minOrNull() ?: end, end.minusDays(365))
    return List(ChronoUnit.DAYS.between(start, end).toInt() + 1) { index ->
        val date = start.plusDays(index.toLong())
        dated[date] ?: AnalyticsDailyEntry(day = date.toString())
    }
}

private fun analyticsDate(value: String): LocalDate? =
    try {
        LocalDate.parse(value)
    } catch (_: DateTimeParseException) {
        null
    }
