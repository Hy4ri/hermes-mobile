package com.m57.hermescontrol.data.wrapped

import com.m57.hermescontrol.data.model.AnalyticsResponse
import com.m57.hermescontrol.data.model.ModelsAnalyticsResponse
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionStatsResponse
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

internal val WRAPPED_2026_START: LocalDate = LocalDate.of(2026, 12, 20)
internal val WRAPPED_2026_END: LocalDate = LocalDate.of(2027, 1, 3)
internal const val WRAPPED_WINDOW_DAYS: Int = 365
internal const val WRAPPED_TOP_LIST_LIMIT: Int = 5

internal data class WrappedDayCell(
    val date: LocalDate,
    val tokens: Long,
    val apiCalls: Int,
    /** 0 = inactive, 1..4 = activity intensity bucket relative to the user's peak. */
    val level: Int,
)

internal data class WrappedMonthBucket(
    val month: YearMonth,
    val tokens: Long,
    val apiCalls: Int,
    val activeDays: Int,
)

internal data class WrappedWeekdayBucket(
    val dayOfWeek: DayOfWeek,
    val value: Long,
    val activeDays: Int,
)

internal data class WrappedHourBucket(
    val hour: Int,
    val count: Int,
)

internal enum class WrappedPersona {
    NIGHT_OWL,
    EARLY_BIRD,
    STREAK_MACHINE,
    TOOL_SMITH,
    WEEKEND_WARRIOR,
    DAYTIME_BUILDER,
}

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
    val topModels: List<WrappedBreakdown> = listOfNotNull(topModel),
    val topTools: List<WrappedBreakdown> = listOfNotNull(topTool),
    val topSkills: List<WrappedBreakdown> = listOfNotNull(topSkill),
    val monthlyActivity: List<WrappedMonthBucket> = emptyList(),
    val busiestMonth: YearMonth? = null,
    val busiestMonthTokens: Long = 0L,
    val busiestMonthCalls: Int = 0,
    val favoriteWeekday: DayOfWeek? = null,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val cacheHitPercent: Int = 0,
    val avgTokensPerActiveDay: Long = 0L,
    val avgCallsPerSession: Int = 0,
    val distinctModels: Int = 0,
    val distinctTools: Int = 0,
    val distinctSkills: Int = 0,
    val totalToolCalls: Long = 0L,
    val totalSkillLoads: Int = 0,
    val totalSkillEdits: Int = 0,
    val topTasks: List<WrappedBreakdown> = emptyList(),
    val weekdayActivity: List<WrappedWeekdayBucket> = emptyList(),
    val longestBreakDays: Int = 0,
    val totalMessages: Int = 0,
    val totalStoredSessions: Int = 0,
    val avgMessagesPerSession: Int = 0,
    val topProviders: List<WrappedBreakdown> = emptyList(),
    val topSources: List<WrappedBreakdown> = emptyList(),
    val hourlyActivity: List<WrappedHourBucket> = emptyList(),
    val peakHour: Int? = null,
    val persona: WrappedPersona = WrappedPersona.DAYTIME_BUILDER,
) {
    val hasEnoughHistory: Boolean
        get() = activeDays > 0 || recordedTokens > 0L || sessions > 0 || apiCalls > 0

    val isPartialYear: Boolean
        get() = firstObservedDate != null && firstObservedDate.isAfter(periodStart.plusDays(14))

    val inputSharePercent: Int
        get() = if (recordedTokens > 0L) ((inputTokens * 100.0) / recordedTokens).toInt().coerceIn(0, 100) else 0

    val outputSharePercent: Int
        get() = if (recordedTokens > 0L) (100 - inputSharePercent).coerceIn(0, 100) else 0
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
    sessionStats: SessionStatsResponse? = null,
    modelsAnalytics: ModelsAnalyticsResponse? = null,
    recentSessions: List<SessionInfo> = emptyList(),
    zoneId: ZoneId = ZoneId.systemDefault(),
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

    val totalModelTokens =
        usage.by_model
            .sumOf {
                (it.input_tokens ?: 0L).coerceAtLeast(0L) + (it.output_tokens ?: 0L).coerceAtLeast(0L)
            }.coerceAtLeast(recordedTokens)
            .coerceAtLeast(1L)
    val topModels =
        usage.by_model
            .filter { it.model.isNotBlank() }
            .map { entry ->
                val modelTokens =
                    (entry.input_tokens ?: 0L).coerceAtLeast(0L) + (entry.output_tokens ?: 0L).coerceAtLeast(0L)
                entry.model to modelTokens
            }.filter { it.second > 0L }
            .sortedByDescending { it.second }
            .take(WRAPPED_TOP_LIST_LIMIT)
            .map { (name, modelTokens) ->
                WrappedBreakdown(
                    name = name,
                    value = modelTokens,
                    percent = ((modelTokens * 100.0) / totalModelTokens).toInt().coerceIn(0, 100),
                    isTokenMetric = true,
                )
            }
    val topModel = topModels.firstOrNull()

    val totalToolCalls = usage.tools.sumOf { it.count.coerceAtLeast(0) }.coerceAtLeast(1)
    val topTools =
        usage.tools
            .filter { it.tool.isNotBlank() && it.count > 0 }
            .sortedByDescending { it.count }
            .take(WRAPPED_TOP_LIST_LIMIT)
            .map { entry ->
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
    val topTool = topTools.firstOrNull()

    val totalSkillUses =
        usage.skills.top_skills
            .sumOf { it.total_count.coerceAtLeast(0) }
            .coerceAtLeast(1)
    val topSkills =
        usage.skills.top_skills
            .filter { it.skill.isNotBlank() && it.total_count > 0 }
            .sortedByDescending { it.total_count }
            .take(WRAPPED_TOP_LIST_LIMIT)
            .map { entry ->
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
    val topSkill = topSkills.firstOrNull()

    val distinctModels =
        usage.by_model
            .filter {
                val modelTokens = (it.input_tokens ?: 0L) + (it.output_tokens ?: 0L)
                it.model.isNotBlank() && (modelTokens > 0L || it.api_calls > 0)
            }.map { it.model }
            .distinct()
            .size
    val distinctTools =
        usage.tools
            .filter { it.tool.isNotBlank() && it.count > 0 }
            .map { it.tool }
            .distinct()
            .size
    val rawTotalToolCalls = usage.tools.sumOf { it.count.coerceAtLeast(0).toLong() }
    val distinctSkills =
        usage.skills.summary.distinct_skills_used
            .takeIf { it > 0 }
            ?: usage.skills.top_skills
                .filter { it.skill.isNotBlank() && it.total_count > 0 }
                .map { it.skill }
                .distinct()
                .size
    val totalSkillLoads =
        usage.skills.summary.total_skill_loads
            .coerceAtLeast(0)
    val totalSkillEdits =
        usage.skills.summary.total_skill_edits
            .coerceAtLeast(0)

    val taskEntries =
        usage.by_task
            .filter { it.task.isNotBlank() }
            .map { entry ->
                val input = (entry.input_tokens ?: 0L).coerceAtLeast(0L)
                val output = (entry.output_tokens ?: 0L).coerceAtLeast(0L)
                Triple(entry.task, input + output, entry.api_calls.coerceAtLeast(0).toLong())
            }.filter { it.second > 0L || it.third > 0L }
    val taskUsesTokens = taskEntries.any { it.second > 0L }
    val taskTotal =
        taskEntries
            .sumOf { if (taskUsesTokens) it.second else it.third }
            .coerceAtLeast(1L)
    val topTasks =
        taskEntries
            .sortedByDescending { if (taskUsesTokens) it.second else it.third }
            .take(WRAPPED_TOP_LIST_LIMIT)
            .map { (name, tokens, calls) ->
                val metric = if (taskUsesTokens) tokens else calls
                WrappedBreakdown(
                    name = name,
                    value = metric,
                    percent = ((metric * 100.0) / taskTotal).toInt().coerceIn(0, 100),
                    isTokenMetric = taskUsesTokens,
                )
            }

    val cacheDenom = inputTokens + cacheReadTokens
    val cacheHitPercent =
        if (cacheDenom > 0L && cacheReadTokens > 0L) {
            ((cacheReadTokens * 100.0) / cacheDenom).toInt().coerceIn(0, 100)
        } else {
            0
        }
    val avgTokensPerActiveDay = if (activeDays > 0) recordedTokens / activeDays else 0L
    val avgCallsPerSession = if (sessions > 0) apiCalls / sessions else 0

    var longestBreakDays = 0
    if (firstObservedDate != null) {
        var currentBreak = 0
        for (cell in days) {
            if (cell.date.isBefore(firstObservedDate)) continue
            val isActive = cell.apiCalls > 0 || cell.tokens > 0L
            if (isActive) {
                currentBreak = 0
            } else {
                currentBreak++
                if (currentBreak > longestBreakDays) longestBreakDays = currentBreak
            }
        }
    }

    val monthlyBuckets = mutableListOf<WrappedMonthBucket>()
    val firstMonth = YearMonth.from(periodStart)
    val lastMonth = YearMonth.from(periodEnd)
    val daysByMonth = days.groupBy { YearMonth.from(it.date) }
    var cursorMonth = firstMonth
    while (!cursorMonth.isAfter(lastMonth)) {
        val monthDays = daysByMonth[cursorMonth].orEmpty()
        monthlyBuckets.add(
            WrappedMonthBucket(
                month = cursorMonth,
                tokens = monthDays.sumOf { it.tokens },
                apiCalls = monthDays.sumOf { it.apiCalls },
                activeDays = monthDays.count { it.apiCalls > 0 || it.tokens > 0L },
            ),
        )
        cursorMonth = cursorMonth.plusMonths(1)
    }
    val peakMonthBucket =
        monthlyBuckets
            .filter { it.tokens > 0L || it.apiCalls > 0 }
            .maxWithOrNull(compareBy<WrappedMonthBucket>({ it.tokens }, { it.apiCalls }))

    val useTokensForWeekday = days.any { it.tokens > 0L }
    val weekdayGrouped = days.groupBy { it.date.dayOfWeek }
    val weekdayActivity =
        DayOfWeek.entries.map { dow ->
            val list = weekdayGrouped[dow].orEmpty()
            val value =
                if (useTokensForWeekday) {
                    list.sumOf { it.tokens }
                } else {
                    list.sumOf { it.apiCalls.toLong() }
                }
            val dowActive = list.count { it.apiCalls > 0 || it.tokens > 0L }
            WrappedWeekdayBucket(
                dayOfWeek = dow,
                value = value,
                activeDays = dowActive,
            )
        }
    val favoriteWeekday =
        weekdayActivity
            .filter { it.value > 0L }
            .maxByOrNull { it.value }
            ?.dayOfWeek

    val totalMessages = (sessionStats?.messages ?: 0).coerceAtLeast(0)
    val totalStoredSessions = (sessionStats?.total ?: 0).coerceAtLeast(0)
    val avgMsgDenom = if (totalStoredSessions > 0) totalStoredSessions else sessions
    val avgMessagesPerSession = if (avgMsgDenom > 0 && totalMessages > 0) totalMessages / avgMsgDenom else 0

    val providerGrouped =
        modelsAnalytics
            ?.models
            ?.filter { it.provider.isNotBlank() }
            ?.groupBy { it.provider.trim().lowercase(Locale.US) }
            .orEmpty()
    val providerTotals =
        providerGrouped
            .map { (name, list) ->
                val tokens =
                    list.sumOf {
                        (it.input_tokens ?: 0L).coerceAtLeast(0L) + (it.output_tokens ?: 0L).coerceAtLeast(0L)
                    }
                val calls = list.sumOf { it.api_calls.coerceAtLeast(0).toLong() }
                Triple(name, tokens, calls)
            }.filter { it.second > 0L || it.third > 0L }
    val providerUsesTokens = providerTotals.any { it.second > 0L }
    val providerSum =
        providerTotals
            .sumOf { if (providerUsesTokens) it.second else it.third }
            .coerceAtLeast(1L)
    val topProviders =
        providerTotals
            .sortedByDescending { if (providerUsesTokens) it.second else it.third }
            .take(WRAPPED_TOP_LIST_LIMIT)
            .map { (name, tokens, calls) ->
                val value = if (providerUsesTokens) tokens else calls
                WrappedBreakdown(
                    name = name,
                    value = value,
                    percent = ((value * 100.0) / providerSum).toInt().coerceIn(0, 100),
                    isTokenMetric = providerUsesTokens,
                )
            }

    val windowedSessions =
        recentSessions.filter { info ->
            val epoch = info.last_active ?: info.started_at ?: return@filter false
            if (epoch <= 0.0) return@filter false
            val date =
                Instant
                    .ofEpochSecond(epoch.toLong())
                    .atZone(zoneId)
                    .toLocalDate()
            !date.isBefore(periodStart) && !date.isAfter(periodEnd)
        }
    val hourCounts = IntArray(24)
    for (info in windowedSessions) {
        val epoch = info.last_active ?: info.started_at ?: continue
        val hour =
            Instant
                .ofEpochSecond(epoch.toLong())
                .atZone(zoneId)
                .hour
        if (hour in 0..23) hourCounts[hour]++
    }
    val hourlyActivity = (0..23).map { hour -> WrappedHourBucket(hour = hour, count = hourCounts[hour]) }
    val peakHour =
        hourlyActivity
            .filter { it.count > 0 }
            .maxByOrNull { it.count }
            ?.hour

    val sourceCounts =
        windowedSessions
            .mapNotNull { it.source?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .groupingBy { it }
            .eachCount()
    val totalSourceCount = sourceCounts.values.sum().coerceAtLeast(1)
    val topSources =
        sourceCounts.entries
            .sortedByDescending { it.value }
            .take(WRAPPED_TOP_LIST_LIMIT)
            .map { (name, count) ->
                WrappedBreakdown(
                    name = name,
                    value = count.toLong(),
                    percent = ((count * 100.0) / totalSourceCount).toInt().coerceIn(0, 100),
                    isTokenMetric = false,
                )
            }

    val persona =
        computeWrappedPersona(
            peakHour = peakHour,
            bestStreakDays = bestStreak,
            totalToolCalls = rawTotalToolCalls,
            favoriteWeekday = favoriteWeekday,
        )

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
        topModels = topModels,
        topTools = topTools,
        topSkills = topSkills,
        monthlyActivity = monthlyBuckets,
        busiestMonth = peakMonthBucket?.month,
        busiestMonthTokens = peakMonthBucket?.tokens ?: 0L,
        busiestMonthCalls = peakMonthBucket?.apiCalls ?: 0,
        favoriteWeekday = favoriteWeekday,
        inputTokens = inputTokens,
        outputTokens = outputTokens,
        cacheHitPercent = cacheHitPercent,
        avgTokensPerActiveDay = avgTokensPerActiveDay,
        avgCallsPerSession = avgCallsPerSession,
        distinctModels = distinctModels,
        distinctTools = distinctTools,
        distinctSkills = distinctSkills,
        totalToolCalls = rawTotalToolCalls,
        totalSkillLoads = totalSkillLoads,
        totalSkillEdits = totalSkillEdits,
        topTasks = topTasks,
        weekdayActivity = weekdayActivity,
        longestBreakDays = longestBreakDays,
        totalMessages = totalMessages,
        totalStoredSessions = totalStoredSessions,
        avgMessagesPerSession = avgMessagesPerSession,
        topProviders = topProviders,
        topSources = topSources,
        hourlyActivity = hourlyActivity,
        peakHour = peakHour,
        persona = persona,
    )
}

private fun computeWrappedPersona(
    peakHour: Int?,
    bestStreakDays: Int,
    totalToolCalls: Long,
    favoriteWeekday: DayOfWeek?,
): WrappedPersona =
    when {
        peakHour != null && (peakHour >= 22 || peakHour <= 4) -> WrappedPersona.NIGHT_OWL
        peakHour != null && peakHour in 5..9 -> WrappedPersona.EARLY_BIRD
        bestStreakDays >= 14 -> WrappedPersona.STREAK_MACHINE
        totalToolCalls >= 500L -> WrappedPersona.TOOL_SMITH
        favoriteWeekday == DayOfWeek.SATURDAY || favoriteWeekday == DayOfWeek.SUNDAY -> WrappedPersona.WEEKEND_WARRIOR
        else -> WrappedPersona.DAYTIME_BUILDER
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

internal fun formatWrappedMonthShort(month: YearMonth): String =
    month.format(DateTimeFormatter.ofPattern("MMM", Locale.US))

internal fun formatWrappedMonthFull(month: YearMonth): String =
    month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))

internal fun formatWrappedWeekday(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, Locale.US)

internal fun formatWrappedHour(hour: Int): String {
    val normalized = ((hour % 24) + 24) % 24
    return when {
        normalized == 0 -> "12 AM"
        normalized < 12 -> "$normalized AM"
        normalized == 12 -> "12 PM"
        else -> "${normalized - 12} PM"
    }
}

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
