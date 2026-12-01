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

/** Compact provider readout: `OR $0.0813 / $6.43`; null hides unsupported providers. */
@Composable
fun ProviderUsageChip(
    accountUsage: AccountUsageResponse?,
    sessionUsage: UsageSnapshotResponse?,
    modifier: Modifier = Modifier,
) {
    val text = providerUsageChipText(accountUsage, sessionUsage) ?: return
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

/** Pure projection kept separate so supported/unsupported rendering is unit-testable. */
internal fun providerUsageChipText(
    accountUsage: AccountUsageResponse?,
    sessionUsage: UsageSnapshotResponse?,
): String? {
    if (accountUsage == null) return null

    val lines = accountUsage.lines.filter { it.isNotBlank() }
    val nousLines = if (accountUsage.nousRoute) accountUsage.nousLines.filter { it.isNotBlank() } else emptyList()
    val provider = sessionUsage?.provider?.takeIf { it.isNotBlank() } ?: providerFromLines(lines)
    val providerLabel = providerLabel(provider, accountUsage.nousRoute || accountUsage.nousUsage != null)
    val hasAccountBlock =
        lines.isNotEmpty() || nousLines.isNotEmpty() || accountUsage.nousUsage != null || accountUsage.nousRoute
    if (!hasAccountBlock) return null

    val sessionCost = sessionUsage?.costUsd
    val sessionUsageUsd =
        sessionCost?.takeIf { value ->
            value.isFinite() && value >= 0.0 && !sessionUsage.costStatus.equals("unknown", ignoreCase = true)
        }
    val balanceUsd = parseCreditBalance(lines + nousLines) ?: accountUsage.nousUsage?.let { nousBalance(it) }
    if (balanceUsd == null) return null

    return if (sessionUsageUsd != null) {
        "$providerLabel ${formatSessionUsage(sessionUsageUsd)} / ${formatBalance(balanceUsd)}"
    } else {
        "$providerLabel ${formatBalance(balanceUsd)}"
    }
}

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
        nousRoute || normalized == "nous" || normalized.startsWith("nous-") -> "Nous"
        normalized.isNotBlank() -> provider?.trim().orEmpty()
        nousRoute -> "Nous"
        else -> "Provider"
    }
}

private fun nousBalance(usage: com.m57.hermescontrol.data.model.NousUsageDollars): Double? {
    usage.totalSpendableUsd?.takeIf { it.isFinite() }?.let { return it.coerceAtLeast(0.0) }
    val parts = listOfNotNull(usage.subscriptionRemainingUsd, usage.topupRemainingUsd).filter { it.isFinite() }
    return parts.sum().takeIf { parts.isNotEmpty() }?.coerceAtLeast(0.0)
}

private fun parseCreditBalance(lines: List<String>): Double? =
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
