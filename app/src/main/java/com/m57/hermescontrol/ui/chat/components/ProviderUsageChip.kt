package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.model.UsageSnapshotResponse
import java.util.Locale

private const val NUMBER = """[-+]?\d[\d,]*(?:\.\d+)?"""

private val creditBalancePatterns =
    listOf(
        Regex("""(?i)(?:credits? balance|credit balance|balance)\s*:\s*\$?\s*($NUMBER)"""),
        Regex("""(?i)(?:credits? balance|credit balance|balance)\s+\$?\s*($NUMBER)"""),
        Regex("""(?i)(?:total spendable|total usable|subscription credits|top-up credits)\s*:\s*\$?\s*($NUMBER)"""),
        Regex("""(?i)remaining\s*:\s*\$?\s*($NUMBER)"""),
        Regex("""(?i)remaining\s+\$?\s*($NUMBER)"""),
    )

private val windowRemainingPattern =
    Regex("""(?i)^\s*([^:]+?)\s*:\s*(\d{1,3})%\s+remaining\b""")

private val windowUsedPattern =
    Regex("""(?i)^\s*([^:]+?)(?::|\s{2,}).*?(\d{1,3})%\s+used\b""")

/**
 * Compact provider readout: `OR $0.0813 / $6.43`; null hides unsupported providers.
 *
 * [showLabel] keeps the provider prefix (`OR`, `Codex`, …) — the composer row
 * needs it to identify the route, but the status bar's spend chip already
 * sits beside the model chip, so the prefix is redundant there.
 */
@Composable
fun ProviderUsageChip(
    accountUsage: AccountUsageResponse?,
    sessionUsage: UsageSnapshotResponse?,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val text = providerUsageChipText(accountUsage, sessionUsage, showLabel) ?: return
    Surface(
        modifier =
            modifier
                .testTag("chat_provider_usage_chip")
                .semantics(mergeDescendants = true) { contentDescription = text },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Pure projection kept separate so supported/unsupported rendering is unit-testable.
 * [showLabel] drops the provider prefix for contexts where the route is
 * already identified elsewhere (the status bar's spend chip).
 */
internal fun providerUsageChipText(
    accountUsage: AccountUsageResponse?,
    sessionUsage: UsageSnapshotResponse?,
    showLabel: Boolean = true,
): String? {
    if (accountUsage == null) return null

    val lines = accountUsage.lines.filter { it.isNotBlank() }
    val nousLines = if (accountUsage.nousRoute) accountUsage.nousLines.filter { it.isNotBlank() } else emptyList()
    val isNousRoute = accountUsage.nousRoute || accountUsage.nousUsage != null
    val provider =
        if (isNousRoute && lines.isEmpty()) {
            "nous"
        } else {
            providerFromLines(lines + nousLines) ?: sessionUsage?.provider?.takeIf { it.isNotBlank() }
        }
    val providerLabel = if (showLabel) providerLabel(provider, isNousRoute) else ""
    val hasAccountBlock =
        lines.isNotEmpty() || nousLines.isNotEmpty() || accountUsage.nousUsage != null || accountUsage.nousRoute
    if (!hasAccountBlock) return null

    val sessionCost = sessionUsage?.costUsd
    val sessionUsageUsd =
        sessionCost?.takeIf { value ->
            value.isFinite() && value >= 0.0 && !sessionUsage.costStatus.equals("unknown", ignoreCase = true)
        }
    val balanceUsd = parseCreditBalance(lines + nousLines) ?: accountUsage.nousUsage?.let { nousBalance(it) }
    if (balanceUsd != null) {
        return if (sessionUsageUsd != null) {
            chipJoin(
                providerLabel,
                "${formatSessionUsage(sessionUsageUsd)} / ${formatBalance(balanceUsd)}",
            )
        } else {
            chipJoin(providerLabel, formatBalance(balanceUsd))
        }
    }

    val windowSummary = parseUsageWindowSummary(lines) ?: return null
    return chipJoin(providerLabel, windowSummary)
}

private fun chipJoin(
    label: String,
    body: String,
): String = if (label.isEmpty()) body else "$label $body"

private fun providerFromLines(lines: List<String>): String? =
    lines
        .firstNotNullOfOrNull { line ->
            Regex("""(?i)^\s*provider\s*:\s*([^\s(]+)""").find(line)?.groupValues?.getOrNull(1)
        }?.trim()
        ?.takeIf { it.isNotBlank() }

private fun providerLabel(
    provider: String?,
    nousRoute: Boolean,
): String {
    val normalized = provider?.trim()?.lowercase(Locale.US).orEmpty()
    return when {
        normalized == "openrouter" -> "OR"
        normalized == "openai-codex" -> "Codex"
        normalized == "anthropic" -> "Claude"
        nousRoute || normalized == "nous" || normalized.startsWith("nous-") -> "Nous"
        normalized.isNotBlank() -> provider?.trim().orEmpty()
        nousRoute -> "Nous"
        else -> "Provider"
    }
}

private fun parseUsageWindowSummary(lines: List<String>): String? {
    val entries =
        lines
            .mapNotNull { line ->
                val remainingMatch = windowRemainingPattern.find(line)
                if (remainingMatch != null) {
                    val label = remainingMatch.groupValues[1].trim()
                    val pct = remainingMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 100) ?: return@mapNotNull null
                    shortWindowLabel(label) to pct
                } else {
                    val usedMatch = windowUsedPattern.find(line) ?: return@mapNotNull null
                    val label = usedMatch.groupValues[1].trim()
                    val used = usedMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 100) ?: return@mapNotNull null
                    shortWindowLabel(label) to (100 - used)
                }
            }.take(2)
    if (entries.isEmpty()) return null
    return entries.joinToString(" · ") { (shortLabel, remainingPct) ->
        if (shortLabel != null) "$shortLabel $remainingPct%" else "$remainingPct% left"
    }
}

private fun shortWindowLabel(rawLabel: String): String? {
    val normalized = rawLabel.trim().lowercase(Locale.US)
    return when {
        normalized.contains("5-hour") || normalized.contains("5h") || normalized.contains("session") -> "5h"
        normalized.contains("week") || normalized.contains("7d") -> "7d"
        normalized.contains("day") || normalized.contains("24h") -> "1d"
        else -> null
    }
}

internal fun nousBalance(usage: com.m57.hermescontrol.data.model.NousUsageDollars): Double? {
    usage.totalSpendableUsd?.takeIf { it.isFinite() }?.let { return it.coerceAtLeast(0.0) }
    val parts = listOfNotNull(usage.subscriptionRemainingUsd, usage.topupRemainingUsd).filter { it.isFinite() }
    return parts.sum().takeIf { parts.isNotEmpty() }?.coerceAtLeast(0.0)
}

/** The account's remaining credits in dollars, or null when the route reports none. */
internal fun accountBalanceUsd(accountUsage: AccountUsageResponse?): Double? {
    if (accountUsage == null) return null
    val lines = accountUsage.lines.filter { it.isNotBlank() }
    val nousLines = if (accountUsage.nousRoute) accountUsage.nousLines.filter { it.isNotBlank() } else emptyList()
    return parseCreditBalance(lines + nousLines) ?: accountUsage.nousUsage?.let { nousBalance(it) }
}

internal fun parseCreditBalance(lines: List<String>): Double? =
    lines
        .firstNotNullOfOrNull { line ->
            creditBalancePatterns.firstNotNullOfOrNull { pattern ->
                pattern
                    .find(line)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.replace(",", "")
                    ?.toDoubleOrNull()
            }
        }?.takeIf { it.isFinite() }
        ?.coerceAtLeast(0.0)

private fun formatSessionUsage(amount: Double): String =
    if (amount < 1.0) {
        String.format(Locale.US, "$%.4f", amount)
    } else {
        String.format(Locale.US, "$%.2f", amount)
    }

private fun formatBalance(amount: Double): String = String.format(Locale.US, "$%.2f", amount)
