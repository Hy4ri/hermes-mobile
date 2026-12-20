package com.m57.hermescontrol.data.wrapped

import com.m57.hermescontrol.data.model.AnalyticsResponse
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters
import java.util.Locale

internal val WRAPPED_2026_START: LocalDate = LocalDate.of(2026, 12, 20)
internal val WRAPPED_2026_END: LocalDate = LocalDate.of(2027, 1, 3)
internal const val WRAPPED_WINDOW_DAYS: Int = 365

internal data class WrappedDayCell(
    val date: LocalDate,
    val tokens: Long,
    val apiCalls: Int,
    /** 0 = inactive, 1..4 = activity intensity bucket relative to the user's peak. */
    val level: Int,
)

internal data class WrappedBreakdown(
    val name: String,
    val value: Long,
    val percent: Int,
    val isTokenMetric: Boolean,
)

internal data class Wrapped2026Summary(
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val firstObservedDate: LocalDate?,
    val recordedTokens: Long,
    val cacheReadTokens: Long,
    val reasoningTokens: Long,
    val sessions: Int,
    val apiCalls: Int,
    val activeDays: Int,
    val bestStreakDays: Int,
    val peakDay: LocalDate?,
    val peakDayTokens: Long,
    val peakDayCalls: Int,
    val avgTokensPerSession: Long,
    val days: List<WrappedDayCell>,
    val topModel: WrappedBreakdown?,
    val topTool: WrappedBreakdown?,
    val topSkill: WrappedBreakdown?,
) {
    val hasEnoughHistory: Boolean
        get() = activeDays > 0 || recordedTokens > 0L || sessions > 0 || apiCalls > 0

    val isPartialYear: Boolean
        get() = firstObservedDate != null && firstObservedDate.isAfter(periodStart.plusDays(14))
}

internal fun isWrapped2026Window(date: LocalDate): Boolean =
    !date.isBefore(WRAPPED_2026_START) && !date.isAfter(WRAPPED_2026_END)

internal fun shouldAutoShowWrapped2026(
    date: LocalDate,
    seen: Boolean,
    isFreshInstall: Boolean,
    launchWasDirectIntent: Boolean,
    whatsNewShowing: Boolean,
    appLockBlocked: Boolean,
    hasEnoughHistory: Boolean,
): Boolean =
    isWrapped2026Window(date) &&
        !seen &&
        !isFreshInstall &&
        !launchWasDirectIntent &&
        !whatsNewShowing &&
        !appLockBlocked &&
        hasEnoughHistory

internal fun buildWrapped2026Summary(
    usage: AnalyticsResponse,
    today: LocalDate = LocalDate.now(),
): Wrapped2026Summary {
    val periodEnd = parseAnalyticsDate(usage.calendar_today) ?: today
    val periodStart = periodEnd.minusDays((WRAPPED_WINDOW_DAYS - 1).toLong())

    data class DayTotals(
        val tokens: Long,
        val apiCalls: Int,
        val sessions: Int,
    )

    val byDate = mutableMapOf<LocalDate, DayTotals>()
    for (entry in usage.daily) {
        val date = parseAnalyticsDate(entry.day) ?: continue
        if (date.isBefore(periodStart) || date.isAfter(periodEnd)) continue
        val tokens = (entry.input_tokens ?: 0L).coerceAtLeast(0L) + (entry.output_tokens ?: 0L).coerceAtLeast(0L)
        val prev = byDate[date]
        byDate[date] =
            DayTotals(
                tokens = (prev?.tokens ?: 0L) + tokens,
                apiCalls = (prev?.apiCalls ?: 0) + entry.api_calls.coerceAtLeast(0),
                sessions = (prev?.sessions ?: 0) + entry.sessions.coerceAtLeast(0),
            )
    }

    val positiveScores =
        byDate.values
            .map { if (it.tokens > 0L) it.tokens else it.apiCalls.toLong() }
            .filter { it > 0L }
            .sorted()

    fun levelFor(
        tokens: Long,
        calls: Int,
    ): Int {
        val score = if (tokens > 0L) tokens else calls.toLong()
        if (score <= 0L || positiveScores.isEmpty()) return 0
        val idx = positiveScores.indexOfFirst { it >= score }.coerceAtLeast(0)
        val ratio = (idx + 1).toDouble() / positiveScores.size.toDouble()
        return when {
            ratio <= 0.25 -> 1
            ratio <= 0.50 -> 2
            ratio <= 0.78 -> 3
            else -> 4
        }
    }

    val days =
        List(WRAPPED_WINDOW_DAYS) { offset ->
            val date = periodStart.plusDays(offset.toLong())
            val totals = byDate[date]
            val tokens = totals?.tokens ?: 0L
            val calls = totals?.apiCalls ?: 0
            WrappedDayCell(
                date = date,
                tokens = tokens,
                apiCalls = calls,
                level = levelFor(tokens, calls),
            )
        }

    var activeDays = 0
    var currentStreak = 0
    var bestStreak = 0
    var peakDay: LocalDate? = null
    var peakDayTokens = 0L
    var peakDayCalls = 0
    var firstObservedDate: LocalDate? = null

    for (cell in days) {
        val isActive = cell.apiCalls > 0 || cell.tokens > 0L
        if (isActive) {
            if (firstObservedDate == null) firstObservedDate = cell.date
            activeDays++
            currentStreak++
            if (currentStreak > bestStreak) bestStreak = currentStreak
            val isNewPeak =
                cell.tokens > peakDayTokens ||
                    (cell.tokens == peakDayTokens && cell.apiCalls > peakDayCalls && cell.tokens == 0L)
            if (isNewPeak) {
                peakDay = cell.date
                peakDayTokens = cell.tokens
                peakDayCalls = cell.apiCalls
            }
        } else {
            currentStreak = 0
        }
    }

    val inputTokens = (usage.totals.total_input ?: 0L).coerceAtLeast(0L)
    val outputTokens = (usage.totals.total_output ?: 0L).coerceAtLeast(0L)
    val recordedTokens = inputTokens + outputTokens
    val cacheReadTokens = (usage.totals.total_cache_read ?: 0L).coerceAtLeast(0L)
    val reasoningTokens = (usage.totals.total_reasoning ?: 0L).coerceAtLeast(0L)
    val sessions = usage.totals.total_sessions.coerceAtLeast(0)
    val apiCalls = (usage.totals.total_api_calls ?: byDate.values.sumOf { it.apiCalls }).coerceAtLeast(0)
    val avgTokensPerSession = if (sessions > 0) recordedTokens / sessions else 0L

    val topModelEntry =
        usage.by_model
            .filter { it.model.isNotBlank() }
            .maxByOrNull { (it.input_tokens ?: 0L) + (it.output_tokens ?: 0L) }
    val topModel =
        topModelEntry?.let { entry ->
            val modelTokens =
                (entry.input_tokens ?: 0L).coerceAtLeast(0L) + (entry.output_tokens ?: 0L).coerceAtLeast(0L)
            if (modelTokens <= 0L) {
                null
            } else {
                val totalModelTokens =
                    usage.by_model
                        .sumOf {
                            (it.input_tokens ?: 0L).coerceAtLeast(
                                0L,
                            ) + (it.output_tokens ?: 0L).coerceAtLeast(0L)
                        }.coerceAtLeast(recordedTokens)
                        .coerceAtLeast(1L)
                WrappedBreakdown(
                    name = entry.model,
                    value = modelTokens,
                    percent = ((modelTokens * 100.0) / totalModelTokens).toInt().coerceIn(0, 100),
                    isTokenMetric = true,
                )
            }
        }

    val topToolEntry =
        usage.tools
            .filter { it.tool.isNotBlank() && it.count > 0 }
            .maxByOrNull { it.count }
    val topTool =
        topToolEntry?.let { entry ->
            val totalToolCalls = usage.tools.sumOf { it.count.coerceAtLeast(0) }.coerceAtLeast(1)
            val pct =
                if (entry.percentage > 0.0) {
                    entry.percentage.toInt().coerceIn(0, 100)
                } else {
                    ((entry.count * 100.0) / totalToolCalls).toInt().coerceIn(0, 100)
                }
            WrappedBreakdown(
                name = entry.tool,
                value = entry.count.toLong(),
                percent = pct,
                isTokenMetric = false,
            )
        }

    val topSkillEntry =
        usage.skills.top_skills
            .filter { it.skill.isNotBlank() && it.total_count > 0 }
            .maxByOrNull { it.total_count }
    val topSkill =
        topSkillEntry?.let { entry ->
            val totalSkillUses =
                usage.skills.top_skills
                    .sumOf { it.total_count.coerceAtLeast(0) }
                    .coerceAtLeast(1)
            val pct =
                if (entry.percentage > 0.0) {
                    entry.percentage.toInt().coerceIn(0, 100)
                } else {
                    ((entry.total_count * 100.0) / totalSkillUses).toInt().coerceIn(0, 100)
                }
            WrappedBreakdown(
                name = entry.skill,
                value = entry.total_count.toLong(),
                percent = pct,
                isTokenMetric = false,
            )
        }

    return Wrapped2026Summary(
        periodStart = periodStart,
        periodEnd = periodEnd,
        firstObservedDate = firstObservedDate,
        recordedTokens = recordedTokens,
        cacheReadTokens = cacheReadTokens,
        reasoningTokens = reasoningTokens,
        sessions = sessions,
        apiCalls = apiCalls,
        activeDays = activeDays,
        bestStreakDays = bestStreak,
        peakDay = peakDay,
        peakDayTokens = peakDayTokens,
        peakDayCalls = peakDayCalls,
        avgTokensPerSession = avgTokensPerSession,
        days = days,
        topModel = topModel,
        topTool = topTool,
        topSkill = topSkill,
    )
}

internal fun formatWrappedTokens(value: Long): String =
    when {
        value >= 1_000_000_000_000L -> String.format(Locale.US, "%.1fT", value / 1_000_000_000_000.0)
        value >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", value / 1_000_000_000.0)
        value >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
        value >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> value.toString()
    }

internal fun formatWrappedCount(value: Long): String = String.format(Locale.US, "%,d", value)

internal fun formatWrappedShortDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))

internal fun formatWrappedMonthYear(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.US))

internal fun heatmapStartSunday(startDate: LocalDate): LocalDate =
    startDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))

private fun parseAnalyticsDate(value: String?): LocalDate? {
    if (value.isNullOrBlank()) return null
    return try {
        LocalDate.parse(value)
    } catch (_: DateTimeParseException) {
        null
    }
}
