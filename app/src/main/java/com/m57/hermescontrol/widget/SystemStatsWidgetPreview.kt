package com.m57.hermescontrol.widget

import android.content.res.Configuration
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import com.m57.hermescontrol.R

@Preview(name = "Sampled", widthDp = 252, heightDp = 216)
@Composable
private fun SystemStatsSamplePreview() {
    SystemStatsPreview(SystemStatsReading("demo-host", 7.0, 61.0, 39.0), "Demo · Sampled Dec 7, 6:11 AM")
}

@Preview(
    name = "Offline, large text",
    widthDp = 220,
    heightDp = 216,
    fontScale = 1.5f,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun SystemStatsOfflinePreview() {
    SystemStatsPreview(SystemStatsReading("demo-host", 0.0, null, 100.0), "Offline · Dec 7, 6:11 AM")
}

@Preview(name = "Unsupported, RTL", widthDp = 220, heightDp = 216, locale = "ar")
@Composable
private fun SystemStatsUnavailablePreview() {
    SystemStatsPreview(null, "Host doesn’t report system stats", rtl = true)
}

@Composable
private fun SystemStatsPreview(
    stats: SystemStatsReading?,
    status: String,
    rtl: Boolean = false,
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            val parent = FrameLayout(context)
            val view = systemStatsViews(context, stats, status).apply(context, parent)
            // Layoutlib's embedded Android View context can retain the host's layout direction.
            if (rtl) view.layoutDirection = View.LAYOUT_DIRECTION_RTL
            // Include the refresh icon without constructing a real PendingIntent in Layoutlib.
            view.findViewById<View>(R.id.widget_stats_refresh).visibility = View.VISIBLE
            parent.addView(view, -1, -1)
            parent
        },
    )
}
