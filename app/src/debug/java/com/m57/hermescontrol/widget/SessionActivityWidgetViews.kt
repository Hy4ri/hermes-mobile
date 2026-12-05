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
        val unknown = context.getString(R.string.widget_sessions_unknown)
        val value = running?.let { NumberFormat.getIntegerInstance().format(it) }
        setTextViewText(R.id.widget_session_running_value, value ?: unknown)
        setContentDescription(
            R.id.widget_session_running_value,
            value ?: context.getString(R.string.widget_sessions_unknown_cd),
        )
        setTextViewText(R.id.widget_session_status, status)
        if (open != null) setOnClickPendingIntent(R.id.widget_session_root, open)
        if (configure != null) setOnClickPendingIntent(R.id.widget_session_config, configure)
    }

@Preview(name = "Unavailable", widthDp = 240, heightDp = 190)
@Preview(
    name = "Dark large text",
    widthDp = 220,
    heightDp = 190,
    fontScale = 1.5f,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Preview(name = "RTL", widthDp = 220, heightDp = 190, locale = "ar")
@Composable
private fun SessionActivityWidgetPreview() {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            val parent = FrameLayout(context)
            val card = sessionActivityViews(context, null, context.getString(R.string.widget_sessions_no_snapshot))
            parent.addView(card.apply(context, parent), -1, -1)
            parent
        },
    )
}
