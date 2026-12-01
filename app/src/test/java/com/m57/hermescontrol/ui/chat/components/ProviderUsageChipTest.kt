package com.m57.hermescontrol.ui.chat.components

import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.model.NousUsageDollars
import com.m57.hermescontrol.data.model.UsageSnapshotResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderUsageChipTest {
    @Test
    fun `openrouter session spend and credits render compact readout`() {
        val accountUsage =
            AccountUsageResponse(
                lines =
                    listOf(
                        "OpenRouter",
                        "Provider: openrouter",
                        "Credits balance: $6.43",
                        "API key usage: $3.57 total",
                    ),
            )
        val sessionUsage = UsageSnapshotResponse(provider = "openrouter", costUsd = 0.0813, costStatus = "estimated")

        assertEquals("OR $0.0813 / $6.43", providerUsageChipText(accountUsage, sessionUsage))
    }

    @Test
    fun `usage at one dollar uses two decimals`() {
        val accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $6.43"))
        val sessionUsage = UsageSnapshotResponse(provider = "openrouter", costUsd = 1.234, costStatus = "exact")

        assertEquals("OR $1.23 / $6.43", providerUsageChipText(accountUsage, sessionUsage))
    }

    @Test
    fun `nous structured dollar model renders total spendable balance`() {
        val accountUsage =
            AccountUsageResponse(
                nousRoute = true,
                nousUsage = NousUsageDollars(available = true, totalSpendableUsd = 14.0),
            )
        val sessionUsage = UsageSnapshotResponse(provider = "nous", costUsd = 0.25, costStatus = "estimated")

        assertEquals("Nous $0.2500 / $14.00", providerUsageChipText(accountUsage, sessionUsage))
    }

    @Test
    fun `balance renders without session spend when cost is missing or unknown`() {
        val accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $6.43"))

        assertEquals("OR $6.43", providerUsageChipText(accountUsage, null))
        assertEquals(
            "OR $6.43",
            providerUsageChipText(
                accountUsage,
                UsageSnapshotResponse(provider = "openrouter", costUsd = 1.0, costStatus = "unknown"),
            ),
        )
    }

    @Test
    fun `provider line with plan suffix parses provider name`() {
        val accountUsage =
            AccountUsageResponse(
                lines = listOf("Provider: openai-codex (Plus)", "Credits balance: $12.50"),
            )

        assertEquals("Codex $12.50", providerUsageChipText(accountUsage, null))
    }

    @Test
    fun `openai codex rate limit windows render compact remaining percentages`() {
        val accountUsage =
            AccountUsageResponse(
                lines =
                    listOf(
                        "📈 Codex Account Usage",
                        "Provider: openai-codex (Plus)",
                        "5-hour: 88% remaining (12% used) • resets in 3h",
                        "Weekly: 96% remaining (4% used) • resets Dec 7",
                    ),
            )

        assertEquals("Codex 5h 88% · 7d 96%", providerUsageChipText(accountUsage, null))
    }

    @Test
    fun `anthropic oauth usage windows render compact remaining percentages`() {
        val accountUsage =
            AccountUsageResponse(
                lines =
                    listOf(
                        "📈 Claude Account Usage",
                        "Provider: anthropic",
                        "Current session: 85% remaining (15% used) • resets in 2h",
                        "Current week: 92% remaining (8% used) • resets Dec 8",
                    ),
            )

        assertEquals("Claude 5h 85% · 7d 92%", providerUsageChipText(accountUsage, null))
    }

    @Test
    fun `usage window bar lines with percent used render remaining percentage`() {
        val accountUsage =
            AccountUsageResponse(
                lines =
                    listOf(
                        "Provider: openai-codex",
                        "5-hour  ████░░░░  25% used  ·  resets in 4h",
                    ),
            )

        assertEquals("Codex 5h 75%", providerUsageChipText(accountUsage, null))
    }

    @Test
    fun `unsupported providers render nothing`() {
        assertNull(providerUsageChipText(AccountUsageResponse(), UsageSnapshotResponse(costUsd = 1.0)))
    }

    @Test
    fun `supported account without numeric balance renders nothing`() {
        assertNull(
            providerUsageChipText(
                AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: unlimited")),
                UsageSnapshotResponse(provider = "openrouter", costUsd = 1.0),
            ),
        )
    }
}
