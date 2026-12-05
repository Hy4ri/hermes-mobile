package com.m57.hermescontrol.widget

import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import com.m57.hermescontrol.R
import java.text.NumberFormat

internal fun sessionActivityViews(
    context: Context,
    running: Int?,
    status: String,
    open: PendingIntent? = null,
    configure: PendingIntent? = null,
): RemoteViews =
    RemoteViews(context.packageName, R.layout.widget_session_activity).apply {
        setCount(context, R.id.widget_session_running_value, running)
        setTextViewText(R.id.widget_session_status, status)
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
        // Preview fixture only. Runtime must not infer waiting or terminal counts.
        sessionActivityViews(context, running = 3, status = "Demo data · Updated 11:09").apply {
            setCount(context, R.id.widget_session_waiting_value, 1)
            setCount(context, R.id.widget_session_finished_value, 12)
            setCount(context, R.id.widget_session_failed_value, 2)
        }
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
            running = SESSION_ACTIVITY_LIVE_LIMIT - 1,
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
