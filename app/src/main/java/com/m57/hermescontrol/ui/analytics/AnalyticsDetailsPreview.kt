package com.m57.hermescontrol.ui.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.AnalyticsAuxiliaryTask
import com.m57.hermescontrol.data.model.AnalyticsDailyEntry
import com.m57.hermescontrol.theme.HermesControlTheme

@Preview(name = "Analytics detail cards", widthDp = 360, heightDp = 680)
@Preview(name = "Analytics detail cards large text", widthDp = 320, heightDp = 760, fontScale = 1.5f)
@Composable
private fun AnalyticsDetailCardsPreview() {
    HermesControlTheme {
        Surface {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnalyticsDisclosure(
                    stringResource(R.string.analytics_daily_details),
                    stringResource(R.string.analytics_recorded_dates, 3),
                    expanded = true,
                    onToggle = {},
                )
                DailyUsageCard(
                    AnalyticsDailyEntry(
                        day = "2026-12-01",
                        input_tokens = 3587,
                        output_tokens = 712,
                        cache_read_tokens = 2000,
                        reasoning_tokens = 0,
                        sessions = 2,
                        api_calls = 13,
                        estimated_cost = 0.032102,
                        actual_cost = 0.006872,
                    ),
                )
                AnalyticsDisclosure(
                    stringResource(R.string.analytics_auxiliary_usage),
                    stringResource(R.string.analytics_auxiliary_note),
                    expanded = true,
                    onToggle = {},
                )
                AuxiliaryTaskCard(
                    AnalyticsAuxiliaryTask(
                        task = "compression",
                        models = listOf("Example model"),
                        input_tokens = 2345,
                        output_tokens = 110,
                        api_calls = 2,
                        estimated_cost = 0.0012,
                    ),
                )
            }
        }
    }
}
