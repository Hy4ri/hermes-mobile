package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.theme.HermesControlTheme
import kotlin.math.max

/**
 * Single-row footer above the composer: workspace picker/badge on the start side and
 * provider usage chip on the end side.
 *
 * Keeps both chips vertically centered on one horizontal line. When both fit naturally
 * they sit at opposite ends untouched; when their combined width exceeds the row (e.g. a
 * long provider slug from #2030), each side gets a fair single-line width cap so neither
 * wraps vertically or crushes the other to a single character. Collapses to 0 dp height
 * when both slots render nothing.
 */
@Composable
fun ChatFooterRow(
    workspace: @Composable () -> Unit,
    providerUsage: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 8.dp.roundToPx() }
    val horizontalPadPx = with(density) { 12.dp.roundToPx() }
    val verticalPadPx = with(density) { 2.dp.roundToPx() }
    Layout(
        content = {
            Box(contentAlignment = Alignment.CenterStart) { workspace() }
            Box(contentAlignment = Alignment.CenterEnd) { providerUsage() }
        },
        modifier = modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val maxWidth = constraints.maxWidth
        val contentWidth = (maxWidth - horizontalPadPx * 2).coerceAtLeast(0)
        val workspaceMeasurable = measurables[0]
        val providerMeasurable = measurables[1]

        // Decide widths from intrinsics so each child is measured exactly once.
        val workspaceNatural = workspaceMeasurable.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(contentWidth)
        val providerNatural = providerMeasurable.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(contentWidth)
        val both = workspaceNatural > 0 && providerNatural > 0
        var workspaceMax = contentWidth
        var providerMax = contentWidth
        if (both && workspaceNatural + gapPx + providerNatural > contentWidth) {
            val available = (contentWidth - gapPx).coerceAtLeast(0)
            val workspaceFloor = workspaceNatural.coerceAtMost((available * 38) / 100)
            providerMax = providerNatural.coerceAtMost((available - workspaceFloor).coerceAtLeast(0))
            workspaceMax = (available - providerMax).coerceAtLeast(0)
        }
        val workspacePlaceable = workspaceMeasurable.measure(Constraints(0, workspaceMax, 0, constraints.maxHeight))
        val providerPlaceable = providerMeasurable.measure(Constraints(0, providerMax, 0, constraints.maxHeight))

        val hasWorkspace = workspacePlaceable.width > 0 && workspacePlaceable.height > 0
        val hasProvider = providerPlaceable.width > 0 && providerPlaceable.height > 0

        if (!hasWorkspace && !hasProvider) {
            return@Layout layout(0, 0) {}
        }

        val rowHeight = max(workspacePlaceable.height, providerPlaceable.height)
        val totalHeight = rowHeight + verticalPadPx * 2
        layout(maxWidth, totalHeight) {
            if (hasWorkspace) {
                workspacePlaceable.placeRelative(
                    x = horizontalPadPx,
                    y = verticalPadPx + (rowHeight - workspacePlaceable.height) / 2,
                )
            }
            if (hasProvider) {
                providerPlaceable.placeRelative(
                    x = (maxWidth - horizontalPadPx - providerPlaceable.width).coerceAtLeast(horizontalPadPx),
                    y = verticalPadPx + (rowHeight - providerPlaceable.height) / 2,
                )
            }
        }
    }
}

@Preview(name = "Dark single row", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Light single row", widthDp = 360)
@Preview(name = "Narrow large font", widthDp = 320, fontScale = 1.5f)
@Preview(name = "Arabic RTL", widthDp = 360, locale = "ar")
@Composable
private fun ChatFooterRowSingleLinePreview() {
    val sampleProjects =
        listOf(
            ProjectInfo(id = "hermes", name = "hermes-mobile", color = "#3B82F6"),
        )
    HermesControlTheme {
        Surface {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatFooterRow(
                    workspace = {
                        ProjectPickerChip(
                            projects = sampleProjects,
                            selected = sampleProjects.first(),
                            onSelect = {},
                        )
                    },
                    providerUsage = {
                        ProviderUsageChip(
                            accountUsage =
                                AccountUsageResponse(
                                    lines =
                                        listOf(
                                            "Provider: anthropic",
                                            "5-hour window: 80% remaining",
                                            "Weekly: 65% remaining",
                                        ),
                                ),
                            sessionUsage = null,
                        )
                    },
                )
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
                        )
                    },
                )
            }
        }
    }
}
