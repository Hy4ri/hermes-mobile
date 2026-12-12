package com.m57.hermescontrol.widget

import android.content.res.Configuration
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import com.m57.hermescontrol.data.model.AnalyticsDailyEntry
import java.time.LocalDate

@Preview(widthDp = 170, heightDp = 152)
@Preview(widthDp = 170, heightDp = 152, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TokenWidgetPreview() {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            val parent = FrameLayout(context)
            val card =
                AnalyticsWidgetViews.tokens(
                    context = context,
                    range = "7 days",
                    input = 120_000,
                    output = 34_200,
                    estimate = null,
                    status = "Updated 10:30 AM",
                    open = null,
                    configure = null,
                )
            parent.addView(card.apply(context, parent), -1, -1)
            parent
        },
    )
}

@Preview(widthDp = 335, heightDp = 152)
@Preview(widthDp = 335, heightDp = 152, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(widthDp = 250, heightDp = 128)
@Composable
private fun ActivityWidgetPreview() {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            val parent = FrameLayout(context)
            val calls =
                listOf(
                    "2025-08-21" to 37,
                    "2025-09-08" to 5,
                    "2025-10-07" to 12,
                    "2025-10-08" to 4,
                    "2025-12-16" to 15,
                    "2025-12-28" to 32,
                    "2025-12-31" to 22,
                ).map { (day, count) -> AnalyticsDailyEntry(day = day, api_calls = count) }
            val card =
                AnalyticsWidgetViews.activity(
                    context,
                    widgetCalendar(calls, LocalDate.parse("2026-01-02")),
                    "Updated 10:30 AM",
                    open = null,
                )
            parent.addView(card.apply(context, parent), -1, -1)
            parent
        },
    )
}
