package com.m57.hermescontrol.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `session.account_usage`: account blocks for the provider route used by this session. */
@Serializable
data class AccountUsageResponse(
    val lines: List<String> = emptyList(),
    @SerialName("nous_lines") val nousLines: List<String> = emptyList(),
    @SerialName("nous_route") val nousRoute: Boolean = false,
    @SerialName("nous_usage") val nousUsage: NousUsageDollars? = null,
)

/** Structured dollar model returned for a Nous route; unknown optional values remain null. */
@Serializable
data class NousUsageDollars(
    val available: Boolean = false,
    val status: String = "free",
    @SerialName("plan_name") val planName: String? = null,
    @SerialName("renews_at") val renewsAt: String? = null,
    @SerialName("renews_display") val renewsDisplay: String? = null,
    @SerialName("subscription_remaining_usd") val subscriptionRemainingUsd: Double? = null,
    @SerialName("topup_remaining_usd") val topupRemainingUsd: Double? = null,
    @SerialName("total_spendable_usd") val totalSpendableUsd: Double? = null,
    @SerialName("plan_bar") val planBar: NousUsageBar? = null,
    @SerialName("topup_bar") val topupBar: NousUsageBar? = null,
)

@Serializable
data class NousUsageBar(
    val kind: String? = null,
    @SerialName("remaining_usd") val remainingUsd: Double,
    @SerialName("total_usd") val totalUsd: Double,
)

private val BLANK_PARAGRAPH_SPLIT = Regex("""\r?\n\s*\r?\n""")
private val NOUS_PROVIDER_LINE = Regex("""(?i)^\s*provider\s*:\s*nous\b""")

/**
 * Parses legacy `slash.exec` `/usage` text output into an [AccountUsageResponse].
 *
 * Legacy non-authority gateways do not register `session.account_usage` (`-32601`),
 * but `slash.exec` `usage` emits the token summary paragraph followed by the exact
 * `account_limit_lines` + `nous_usage_lines` blocks. Off a Nous route, the backend
 * appends a separate-account Nous section headed with `a separate account`, which is
 * split into `nousLines` with `nousRoute = false` so it never leaks into another
 * provider's chip.
 */
fun parseSlashUsageAccountUsage(output: String): AccountUsageResponse? {
    val trimmed = output.trim()
    if (trimmed.isEmpty()) return null

    val accountLines =
        trimmed
            .split(BLANK_PARAGRAPH_SPLIT)
            .filterNot { paragraph ->
                val firstLine =
                    paragraph
                        .lineSequence()
                        .firstOrNull()
                        ?.trim()
                        .orEmpty()
                firstLine.startsWith("Session Token Usage", ignoreCase = true) ||
                    firstLine.startsWith("No usage data", ignoreCase = true) ||
                    firstLine.startsWith("No active session", ignoreCase = true)
            }.flatMap { paragraph ->
                paragraph
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }

    if (accountLines.isEmpty()) return null

    val separateNousIndex =
        accountLines.indexOfFirst { line ->
            val plain = line.removePrefix("**").removeSuffix("**").trim()
            plain.contains("a separate account", ignoreCase = true) ||
                plain.startsWith("Nous Portal balance", ignoreCase = true)
        }

    if (separateNousIndex >= 0) {
        val providerLines = accountLines.subList(0, separateNousIndex)
        val separateNousLines = accountLines.subList(separateNousIndex, accountLines.size)
        return AccountUsageResponse(
            lines = providerLines,
            nousLines = separateNousLines,
            nousRoute = false,
        )
    }

    val isNousRoute =
        accountLines.any { line ->
            NOUS_PROVIDER_LINE.containsMatchIn(line) ||
                line.contains("Nous credits", ignoreCase = true)
        }
    return if (isNousRoute) {
        AccountUsageResponse(
            lines = emptyList(),
            nousLines = accountLines,
            nousRoute = true,
        )
    } else {
        AccountUsageResponse(
            lines = accountLines,
            nousLines = emptyList(),
            nousRoute = false,
        )
    }
}
