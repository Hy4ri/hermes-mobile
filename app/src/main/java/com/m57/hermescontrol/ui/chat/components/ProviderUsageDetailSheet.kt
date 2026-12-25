package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.model.UsageSnapshotResponse
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.HermesTooltip
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton

private const val LOW_REMAINING_PERCENT = 20
private const val CRITICAL_REMAINING_PERCENT = 10

private val providerLinePattern = Regex("""(?i)^\s*provider\s*:\s*(.+?)\s*$""")
private val detailRemainingPattern =
    Regex("""(?i)^\s*([^:]+?)\s*:\s*(\d{1,3})%\s+remaining\b(?:\s*\(\s*(\d{1,3})%\s+used\s*\))?(.*)$""")
private val detailUsedPattern =
    Regex("""(?i)^\s*([^:]+?)(?::|\s{2,}).*?(\d{1,3})%\s+used\b(.*)$""")
private val exactResetTimestampPattern = Regex("""\(([^()]+)\)""")
private val resetsClausePattern = Regex("""(?i)\bresets\b\s*(.*)$""")
private val leadingSeparatorPattern = Regex("""^[\s•·|,\-–—]+""")

internal data class ProviderUsageWindow(
    val label: String,
    val remainingPercent: Int,
    val usedPercent: Int,
    val resetText: String?,
)

internal data class ProviderUsageDetail(
    val providerName: String?,
    val windows: List<ProviderUsageWindow>,
    val extraLines: List<String>,
)

/**
 * Pure projection of `session.account_usage` lines for the detail sheet.
 * Prefers the exact parenthesized reset timestamp when present because the
 * relative "resets in X" countdown freezes at fetch time.
 */
internal fun parseProviderUsageDetail(
    accountUsage: AccountUsageResponse?,
    sessionUsage: UsageSnapshotResponse?,
): ProviderUsageDetail? {
    if (accountUsage == null) return null

    val lines = accountUsage.lines.map { it.trim() }.filter { it.isNotEmpty() }
    val nousLines =
        if (accountUsage.nousRoute) {
            accountUsage.nousLines.map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
    val hasAccountBlock =
        lines.isNotEmpty() || nousLines.isNotEmpty() || accountUsage.nousUsage != null || accountUsage.nousRoute
    if (!hasAccountBlock) return null

    val providerName =
        (lines + nousLines)
            .firstNotNullOfOrNull { line ->
                providerLinePattern
                    .find(line)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.trim()
            }?.takeIf { it.isNotEmpty() }
            ?: if (accountUsage.nousRoute || accountUsage.nousUsage != null) {
                "Nous"
            } else {
                sessionUsage?.provider?.trim()?.takeIf { it.isNotEmpty() }
            }

    val windows = mutableListOf<ProviderUsageWindow>()
    val extraLines = mutableListOf<String>()

    for (line in lines) {
        if (providerLinePattern.containsMatchIn(line)) continue
        val window = parseWindowLine(line)
        if (window != null) {
            windows.add(window)
        } else {
            extraLines.add(line)
        }
    }

    for (line in nousLines) {
        if (providerLinePattern.containsMatchIn(line)) continue
        if (line !in extraLines) {
            extraLines.add(line)
        }
    }

    if (windows.isEmpty() && extraLines.isEmpty()) {
        val nousUsage = accountUsage.nousUsage
        if (nousUsage != null) {
            nousUsage.planName?.takeIf { it.isNotBlank() }?.let { extraLines.add("Plan: $it") }
            nousUsage.totalSpendableUsd?.takeIf { it.isFinite() }?.let {
                extraLines.add(String.format(Locale.US, "Total spendable: $%.2f", it.coerceAtLeast(0.0)))
            }
            nousUsage.subscriptionRemainingUsd?.takeIf { it.isFinite() }?.let {
                extraLines.add(String.format(Locale.US, "Subscription remaining: $%.2f", it.coerceAtLeast(0.0)))
            }
            nousUsage.topupRemainingUsd?.takeIf { it.isFinite() }?.let {
                extraLines.add(String.format(Locale.US, "Top-up remaining: $%.2f", it.coerceAtLeast(0.0)))
            }
            nousUsage.renewsDisplay?.takeIf { it.isNotBlank() }?.let { extraLines.add("Renews: $it") }
        }
    }

    if (windows.isEmpty() && extraLines.isEmpty()) return null
    return ProviderUsageDetail(
        providerName = providerName,
        windows = windows,
        extraLines = extraLines,
    )
}

private fun parseWindowLine(line: String): ProviderUsageWindow? {
    val remainingMatch = detailRemainingPattern.find(line)
    if (remainingMatch != null) {
        val label = remainingMatch.groupValues[1].trim()
        val remaining = remainingMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 100) ?: return null
        val used = remainingMatch.groupValues[3].toIntOrNull()?.coerceIn(0, 100) ?: (100 - remaining)
        val resetText = extractResetText(remainingMatch.groupValues[4])
        return ProviderUsageWindow(
            label = label,
            remainingPercent = remaining,
            usedPercent = used,
            resetText = resetText,
        )
    }

    val usedMatch = detailUsedPattern.find(line) ?: return null
    val label = usedMatch.groupValues[1].trim()
    val used = usedMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 100) ?: return null
    val remaining = (100 - used).coerceIn(0, 100)
    val resetText = extractResetText(usedMatch.groupValues[3])
    return ProviderUsageWindow(
        label = label,
        remainingPercent = remaining,
        usedPercent = used,
        resetText = resetText,
    )
}

private fun extractResetText(tail: String): String? {
    val cleaned = tail.replace(leadingSeparatorPattern, "").trim()
    if (cleaned.isEmpty()) return null

    val resetsMatch = resetsClausePattern.find(cleaned) ?: return null
    val afterResets = resetsMatch.groupValues[1].trim()
    if (afterResets.isEmpty()) return null

    val exactTimestamp =
        exactResetTimestampPattern
            .find(afterResets)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    return if (exactTimestamp != null) {
        "Resets $exactTimestamp"
    } else {
        "Resets $afterResets"
    }
}

/**
 * Detail sheet shown when the provider usage chip above the composer is tapped (#2133).
 * Displays each limit window with remaining vs used percentages, reset time (preferring
 * exact timestamps when provided), extra gateway lines/credits, last fetch time, and refresh.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderUsageDetailSheet(
    accountUsage: AccountUsageResponse?,
    sessionUsage: UsageSnapshotResponse?,
    fetchedAtMs: Long?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden),
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        ProviderUsageDetailContent(
            accountUsage = accountUsage,
            sessionUsage = sessionUsage,
            fetchedAtMs = fetchedAtMs,
            isLoading = isLoading,
            onRefresh = onRefresh,
        )
    }
}

@Composable
internal fun ProviderUsageDetailContent(
    accountUsage: AccountUsageResponse?,
    sessionUsage: UsageSnapshotResponse?,
    fetchedAtMs: Long?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val detail =
        remember(accountUsage, sessionUsage) {
            parseProviderUsageDetail(accountUsage, sessionUsage)
        }
    val updatedText =
        remember(fetchedAtMs) {
            fetchedAtMs?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("provider_usage_detail_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.provider_usage_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                detail?.providerName?.let { provider ->
                    Text(
                        text = provider,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HermesTooltip(stringResource(R.string.provider_usage_refresh)) {
                IconButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier.testTag("provider_usage_refresh_button"),
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.provider_usage_refresh),
                        )
                    }
                }
            }
        }

        if (detail == null) {
            EmptyState(
                title = stringResource(R.string.provider_usage_title),
                subtitle = stringResource(R.string.provider_usage_unavailable),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
            )
        } else {
            if (detail.windows.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    detail.windows.forEach { window ->
                        ProviderUsageWindowRow(window = window)
                    }
                }
            }

            if (detail.extraLines.isNotEmpty()) {
                if (detail.windows.isNotEmpty()) {
                    HorizontalDivider()
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.provider_usage_extra_details),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    detail.extraLines.forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        updatedText?.let { formattedTime ->
            Text(
                text = stringResource(R.string.provider_usage_updated, formattedTime),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProviderUsageWindowRow(window: ProviderUsageWindow) {
    val statusColors = LocalHermesStatusColors.current
    val fraction = window.remainingPercent.coerceIn(0, 100) / 100f
    val barColor =
        when {
            window.remainingPercent <= CRITICAL_REMAINING_PERCENT -> statusColors.error
            window.remainingPercent <= LOW_REMAINING_PERCENT -> statusColors.warning
            else -> MaterialTheme.colorScheme.primary
        }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = window.label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Text(
                text =
                    stringResource(
                        R.string.provider_usage_window_percentages,
                        window.remainingPercent,
                        window.usedPercent,
                    ),
                style = MaterialTheme.typography.labelSmall,
                color = barColor,
            )
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(3.dp),
                    ),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(6.dp)
                        .background(
                            color = barColor,
                            shape = RoundedCornerShape(3.dp),
                        ),
            )
        }
        window.resetText?.let { reset ->
            Text(
                text = reset,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(name = "Light windows", widthDp = 360)
@Preview(name = "Dark windows", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow large font", widthDp = 320, fontScale = 1.5f)
@Composable
private fun ProviderUsageDetailPreview() {
    HermesControlTheme {
        Surface {
            ProviderUsageDetailContent(
                accountUsage =
                    AccountUsageResponse(
                        lines =
                            listOf(
                                "Provider: anthropic",
                                "Current session: 80% remaining (20% used) • resets in 2h 14m (2026-01-01 15:00 CET)",
                                "Current week: 18% remaining (82% used) • resets in 3d 4h (2026-01-04 17:00 CET)",
                                "Extra usage: $4.20 remaining",
                            ),
                    ),
                sessionUsage = null,
                fetchedAtMs = 1767276000000L,
                isLoading = false,
                onRefresh = {},
            )
        }
    }
}
