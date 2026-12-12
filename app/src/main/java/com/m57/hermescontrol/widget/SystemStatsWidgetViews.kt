package com.m57.hermescontrol.widget

import android.app.PendingIntent
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import androidx.core.text.BidiFormatter
import com.m57.hermescontrol.R
import java.text.NumberFormat

internal fun systemStatsViews(
    context: Context,
    stats: SystemStatsReading?,
    status: String,
    refresh: PendingIntent? = null,
): RemoteViews =
    RemoteViews(context.packageName, R.layout.widget_system_stats).apply {
        val locale = context.resources.configuration.locales[0]
        val percent = NumberFormat.getPercentInstance(locale)
        val host = stats?.hostname?.let { BidiFormatter.getInstance(locale).unicodeWrap(it) }
        setTextViewText(R.id.widget_stats_hostname, host ?: context.getString(R.string.widget_stats_selected_host))
        setTextViewText(R.id.widget_stats_status, status)
        setViewVisibility(R.id.widget_stats_refresh, if (refresh == null) View.INVISIBLE else View.VISIBLE)
        setOnClickPendingIntent(R.id.widget_stats_refresh, refresh)

        fun metric(
            id: Int,
            label: Int,
            unavailable: Int,
            value: Double?,
        ) {
            val text = value?.let { percent.format(it / 100) }
            setTextViewText(id, text ?: context.getString(R.string.widget_sessions_unknown))
            setContentDescription(
                id,
                if (text == null) {
                    context.getString(unavailable)
                } else {
                    context.getString(R.string.widget_stats_value_description, context.getString(label), text)
                },
            )
        }

        metric(R.id.widget_stats_cpu, R.string.widget_stats_cpu, R.string.widget_stats_cpu_unavailable, stats?.cpu)
        metric(R.id.widget_stats_ram, R.string.widget_stats_ram, R.string.widget_stats_ram_unavailable, stats?.ram)
        metric(R.id.widget_stats_disk, R.string.widget_stats_disk, R.string.widget_stats_disk_unavailable, stats?.disk)
    }
