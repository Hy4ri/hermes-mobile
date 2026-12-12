package com.m57.hermescontrol.widget

import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.icu.text.DateFormat
import android.icu.util.TimeZone
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import com.m57.hermescontrol.R
import java.text.NumberFormat
import java.util.Date

internal fun sessionActivityViews(
    context: Context,
    running: Int?,
    status: String,
    open: PendingIntent? = null,
    configure: PendingIntent? = null,
    waiting: Int? = null,
    finished: Int? = null,
    failed: Int? = null,
    displayedDay: Long? = null,
): RemoteViews =
    RemoteViews(context.packageName, R.layout.widget_session_activity).apply {
        setCount(context, R.id.widget_session_running_value, running)
        setCount(context, R.id.widget_session_waiting_value, waiting)
        setCount(context, R.id.widget_session_finished_value, finished)
        setCount(context, R.id.widget_session_failed_value, failed)
        setTextViewText(R.id.widget_session_status, status)
        // Launchers can retain RemoteViews past process death. Date any terminal counts explicitly.
        val heading =
            if (displayedDay == null) {
                context.getString(R.string.widget_sessions_today)
            } else {
                val date = DateFormat.getInstanceForSkeleton("MMMd", context.resources.configuration.locales[0])
                date.timeZone = TimeZone.getTimeZone("UTC")
                context.getString(R.string.widget_sessions_day, date.format(Date(displayedDay * 1_000L)))
            }
        setTextViewText(R.id.widget_session_today_heading, heading)
        if (open != null) setOnClickPendingIntent(R.id.widget_session_root, open)
        if (configure != null) setOnClickPendingIntent(R.id.widget_session_config, configure)
    }

private fun RemoteViews.setCount(
    context: Context,
    id: Int,
    count: Int?,
) {
    val value = count?.let { NumberFormat.getIntegerInstance().format(it) }
    setTextViewText(id, value ?: context.getString(R.string.widget_sessions_unknown))
    setContentDescription(id, value ?: context.getString(R.string.widget_sessions_unknown_cd))
}

@Preview(name = "Populated demo", widthDp = 252, heightDp = 288)
@Preview(name = "Populated demo dark", widthDp = 252, heightDp = 288, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SessionActivityPopulatedPreview() {
    SessionActivityPreviewFrame { context ->
        sessionActivityViews(
            context,
            running = 3,
            status = "Demo data · Updated 11:09",
            waiting = 1,
            finished = 12,
            failed = 2,
            displayedDay = 1_796_515_200L,
        )
    }
}

@Preview(name = "Unavailable", widthDp = 252, heightDp = 288)
@Preview(
    name = "Unavailable large text",
    widthDp = 220,
    heightDp = 288,
    fontScale = 1.5f,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun SessionActivityWidgetPreview() {
    SessionActivityPreviewFrame { context ->
        sessionActivityViews(context, null, context.getString(R.string.widget_sessions_no_snapshot))
    }
}

@Preview(name = "Large count stress test", widthDp = 220, heightDp = 288, fontScale = 1.5f)
@Composable
private fun SessionActivityLargeCountPreview() {
    SessionActivityPreviewFrame { context ->
        sessionActivityViews(
            context,
            running = 1_999,
            status = "Stale · Sep 23, 11:09 AM",
        )
    }
}

@Composable
private fun SessionActivityPreviewFrame(views: (Context) -> RemoteViews) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            val parent = FrameLayout(context)
            parent.addView(views(context).apply(context, parent), -1, -1)
            parent
        },
    )
}
