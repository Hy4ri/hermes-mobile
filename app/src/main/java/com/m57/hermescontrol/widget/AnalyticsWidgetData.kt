package com.m57.hermescontrol.widget

import androidx.annotation.StringRes
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.AnalyticsDailyEntry
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters

internal typealias ActivityCell = Pair<LocalDate, Int?>

internal enum class TokenWidgetRange(
    val days: Int,
    @param:StringRes val label: Int,
    @param:StringRes val widgetLabel: Int,
) {
    DAY(1, R.string.widget_last_24_hours, R.string.widget_24_hours),
    WEEK(7, R.string.widget_last_7_days, R.string.widget_7_days),
    MONTH(30, R.string.widget_last_30_days, R.string.widget_30_days),
    QUARTER(90, R.string.widget_last_90_days, R.string.widget_90_days),
    YEAR(365, R.string.widget_last_year, R.string.widget_1_year),
    ;

    companion object {
        fun fromPreference(value: String?): TokenWidgetRange =
            if (value == "LIFETIME") {
                YEAR
            } else {
                entries.firstOrNull { it.name == value } ?: WEEK
            }
    }
}

internal const val ACTIVITY_WEEKS = 24
internal const val DAYS_PER_WEEK = 7
internal const val ACTIVITY_CELL_COUNT = ACTIVITY_WEEKS * DAYS_PER_WEEK

// Extra lookback ensures the first visible calendar day isn't partially truncated by a rolling cutoff.
internal const val ACTIVITY_LOOKBACK_DAYS = ACTIVITY_CELL_COUNT + 3

internal fun gatewayCalendarToday(
    value: String?,
    deviceToday: LocalDate,
): LocalDate =
    if (value == null) {
        deviceToday
    } else {
        try {
            LocalDate.parse(value)
        } catch (_: DateTimeParseException) {
            deviceToday
        }
    }

internal fun widgetCalendar(
    daily: List<AnalyticsDailyEntry>,
    today: LocalDate,
): List<ActivityCell> {
    val calls =
        daily
            .mapNotNull {
                val date =
                    try {
                        LocalDate.parse(it.day)
                    } catch (_: DateTimeParseException) {
                        return@mapNotNull null
                    }
                date to it.api_calls.coerceAtLeast(0)
            }.toMap()
    val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(ACTIVITY_WEEKS - 1L)
    return List(ACTIVITY_CELL_COUNT) { index ->
        val day = start.plusDays(index.toLong())
        day to if (day > today) null else calls.getOrDefault(day, 0)
    }
}
