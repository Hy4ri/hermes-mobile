package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.theme.HermesControlTheme

/**
 * Footer row above the composer: workspace badge on the start side, provider
 * usage chip at the end side (issue #2030).
 *
 * A plain `Row` measured the unweighted provider chip first, so a long
 * provider slug could claim nearly the full width and squeeze the workspace
 * label into a few dp, where it wrapped one character per line. [FlowRow]
 * instead wraps whole chips: when both fit they share one row (start/end),
 * otherwise the provider chip moves to its own line intact instead of
 * ellipsizing its usage percentages away. The labels also cap at one line
 * (see `ProjectBadge` / `ProviderUsageChip`), so neither can ever wrap
 * per-character when its line is narrow.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatFooterRow(
    workspace: @Composable () -> Unit,
    providerUsage: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        workspace()
        providerUsage()
    }
}

/** Reporter's #2030 shape: a provider slug long enough to starve a plain Row. */
@Preview(name = "Dark long provider", widthDp = 360, heightDp = 160, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow large text", widthDp = 320, heightDp = 160, fontScale = 1.5f)
@Composable
private fun ChatFooterRowPreview() {
    HermesControlTheme {
        Surface {
            Column {
                ChatFooterRow(
                    workspace = { ProjectBadge(project = null) },
                    providerUsage = {
                        ProviderUsageChip(
                            accountUsage =
                                AccountUsageResponse(
                                    lines =
                                        listOf(
                                            "Provider: claude-subscription-directsdk-experimental",
                                            "5-hour window: 20% remaining",
                                            "Weekly: 23% remaining",
                                        ),
                                ),
                            sessionUsage = null,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    },
                )
                ContextUsageChip(usedTokens = 21_100L, fullTokens = 1_000_000L)
            }
        }
    }
}
