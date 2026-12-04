package com.m57.hermescontrol.widget

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.m57.hermescontrol.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.ceil

internal object AnalyticsWidgetViews {
    fun tokens(
        context: Context,
        range: String,
        input: Long?,
        output: Long?,
        estimate: Double?,
        status: String?,
        open: PendingIntent?,
        configure: PendingIntent?,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_tokens)
        val emptyValue = context.getString(R.string.widget_tokens_empty_value)

        if (open != null) views.setOnClickPendingIntent(R.id.widget_tokens_root, open)
        if (configure != null) views.setOnClickPendingIntent(R.id.widget_tokens_range_button, configure)
        views.setTextViewText(R.id.widget_tokens_range_button, range)
        views.setContentDescription(
            R.id.widget_tokens_range_button,
            "${context.getString(R.string.widget_tokens_edit_range_cd)}: $range",
        )

        val total = if (input == null && output == null) null else (input ?: 0L) + (output ?: 0L)
        views.setTextViewText(R.id.widget_tokens_headline, total?.let(::formatCompact) ?: emptyValue)
        views.setTextViewText(R.id.widget_tokens_input, input?.let(::formatCompact) ?: emptyValue)
        views.setTextViewText(R.id.widget_tokens_output, output?.let(::formatCompact) ?: emptyValue)

        if (estimate != null) {
            views.setTextViewText(
                R.id.widget_tokens_estimate,
                String.format(Locale.US, "~$%.2f", estimate),
            )
            views.setViewVisibility(R.id.widget_tokens_estimate, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.widget_tokens_estimate, View.GONE)
        }

        if (!status.isNullOrBlank()) {
            views.setTextViewText(R.id.widget_tokens_status, status)
            views.setViewVisibility(R.id.widget_tokens_status, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.widget_tokens_status, View.GONE)
        }

        return views
    }

    fun activity(
        context: Context,
        days: List<Pair<LocalDate, Int?>>?,
        status: String?,
        open: PendingIntent?,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_activity)
        if (open != null) views.setOnClickPendingIntent(R.id.widget_activity_root, open)

        views.setTextViewText(
            R.id.widget_activity_subtitle,
            context.getString(R.string.widget_activity_subtitle, ACTIVITY_WEEKS),
        )
        if (days == null) {
            views.setTextViewText(
                R.id.widget_activity_active_count,
                context.getString(R.string.widget_tokens_empty_value),
            )
            views.setViewVisibility(R.id.widget_activity_grid, View.GONE)
            views.setViewVisibility(R.id.widget_activity_empty, View.VISIBLE)
            views.setViewVisibility(R.id.widget_activity_legend_row, View.GONE)
        } else {
            val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            val start = days.first().first.format(formatter)
            val end = days.last { (_, calls) -> calls != null }.first.format(formatter)
            views.setContentDescription(
                R.id.widget_activity_subtitle,
                context.getString(R.string.widget_activity_date_range_cd, start, end),
            )
            val activeDays = days.count { (_, calls) -> (calls ?: 0) > 0 }
            views.setTextViewText(
                R.id.widget_activity_active_count,
                context.getString(R.string.widget_activity_active_days, activeDays),
            )
            views.setViewVisibility(R.id.widget_activity_grid, View.VISIBLE)
            views.setViewVisibility(R.id.widget_activity_empty, View.GONE)
            views.setViewVisibility(R.id.widget_activity_legend_row, View.VISIBLE)
            views.setImageViewBitmap(R.id.widget_activity_grid, renderActivityGrid(context, days))
            views.setContentDescription(
                R.id.widget_activity_grid,
                context.getString(R.string.widget_activity_grid_cd, ACTIVITY_WEEKS, activeDays),
            )
            views.setImageViewBitmap(R.id.widget_activity_legend, renderLegend(context))
        }

        if (!status.isNullOrBlank()) {
            views.setTextViewText(R.id.widget_activity_status, status)
            views.setViewVisibility(R.id.widget_activity_status, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.widget_activity_status, View.GONE)
        }

        return views
    }

    private fun renderActivityGrid(
        context: Context,
        days: List<Pair<LocalDate, Int?>>,
    ): Bitmap {
        // Keep the cells square and let the column count make the calendar wide.
        val cellSize = 26f
        val gap = 6f
        val radius = 6f
        val width = ceil(ACTIVITY_WEEKS * cellSize + (ACTIVITY_WEEKS - 1) * gap).toInt()
        val height = ceil(DAYS_PER_WEEK * cellSize + (DAYS_PER_WEEK - 1) * gap).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = ContextCompat.getColor(context, R.color.widget_heat_unavailable_stroke)
            }

        val unavailableColor = ContextCompat.getColor(context, R.color.widget_heat_unavailable)
        val zeroColor = ContextCompat.getColor(context, R.color.widget_heat_zero)
        val levelColors =
            intArrayOf(
                ContextCompat.getColor(context, R.color.widget_heat_l1),
                ContextCompat.getColor(context, R.color.widget_heat_l2),
                ContextCompat.getColor(context, R.color.widget_heat_l3),
                ContextCompat.getColor(context, R.color.widget_heat_l4),
            )

        val maxCalls = days.mapNotNull { it.second }.filter { it > 0 }.maxOrNull() ?: 1
        val rect = RectF()

        for (index in 0 until ACTIVITY_CELL_COUNT) {
            val col = index / DAYS_PER_WEEK
            val row = index % DAYS_PER_WEEK
            val left = col * (cellSize + gap)
            val top = row * (cellSize + gap)
            rect.set(left, top, left + cellSize, top + cellSize)

            val calls = days.getOrNull(index)?.second
            when {
                calls == null -> {
                    fillPaint.color = unavailableColor
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                    rect.inset(1f, 1f)
                    canvas.drawRoundRect(rect, radius - 1f, radius - 1f, strokePaint)
                }

                calls <= 0 -> {
                    fillPaint.color = zeroColor
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                }

                else -> {
                    val ratio = calls.toFloat() / maxCalls.toFloat()
                    val bucket =
                        when {
                            ratio <= 0.25f -> 0
                            ratio <= 0.50f -> 1
                            ratio <= 0.75f -> 2
                            else -> 3
                        }
                    fillPaint.color = levelColors[bucket]
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                }
            }
        }

        return bitmap
    }

    private fun renderLegend(context: Context): Bitmap {
        val colors =
            intArrayOf(
                ContextCompat.getColor(context, R.color.widget_heat_zero),
                ContextCompat.getColor(context, R.color.widget_heat_l1),
                ContextCompat.getColor(context, R.color.widget_heat_l2),
                ContextCompat.getColor(context, R.color.widget_heat_l3),
                ContextCompat.getColor(context, R.color.widget_heat_l4),
            )
        val cellSize = 18f
        val gap = 5f
        val radius = 4f
        val width = ceil(colors.size * cellSize + (colors.size - 1) * gap).toInt()
        val height = ceil(cellSize).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val rect = RectF()

        colors.forEachIndexed { index, color ->
            val left = index * (cellSize + gap)
            rect.set(left, 0f, left + cellSize, cellSize)
            paint.color = color
            canvas.drawRoundRect(rect, radius, radius, paint)
        }

        return bitmap
    }

    private fun formatCompact(value: Long): String {
        val abs = kotlin.math.abs(value)
        return when {
            abs >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", value / 1_000_000_000.0)
            abs >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
            abs >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
            else -> value.toString()
        }
    }
}
