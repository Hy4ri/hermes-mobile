package com.m57.hermescontrol.ui.chat.components

import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.model.NousUsageDollars
import com.m57.hermescontrol.data.model.UsageSnapshotResponse
import com.m57.hermescontrol.data.model.parseSlashUsageAccountUsage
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

    @Test
    fun `legacy slash usage codex output ignores separate nous credits and renders codex window`() {
        val parsed =
            parseSlashUsageAccountUsage(
                """
                Session Token Usage
                ────────────────────
                Model: gpt-6-luna

                📈 Account limits
                Provider: openai-codex (Free)
                Session: 100% remaining (0% used) • resets in 13d 14h (2026-12-15 12:20 +03)
                Nous Portal balance (a separate account: this session runs on another provider)
                📈 Nous credits
                Provider: nous (Free)
                Subscription credits: $0.00
                Total usable: $0.00
                """.trimIndent(),
            )

        assertEquals("Codex 5h 100%", providerUsageChipText(parsed, null))
    }

    @Test
    fun `plan-only codex lines use billing_provider fallback instead of literal Provider`() {
        val accountUsage =
            AccountUsageResponse(
                lines =
                    listOf(
                        "Plus",
                        "5-hour  ████░░░░  25% used  ·  resets in 4h",
                    ),
            )
        val sessionUsage = UsageSnapshotResponse(provider = "openai-codex")

        assertEquals("Codex 5h 75%", providerUsageChipText(accountUsage, sessionUsage))
    }

    @Test
    fun `showLabel false drops the provider prefix`() {
        val accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $6.43"))
        val sessionUsage = UsageSnapshotResponse(provider = "openrouter", costUsd = 0.0813, costStatus = "estimated")

        assertEquals("$0.0813 / $6.43", providerUsageChipText(accountUsage, sessionUsage, showLabel = false))
        assertEquals("$6.43", providerUsageChipText(accountUsage, null, showLabel = false))
        // The label still renders when asked for (composer row unchanged).
        assertEquals("OR $0.0813 / $6.43", providerUsageChipText(accountUsage, sessionUsage, showLabel = true))
    }

    @Test
    fun `fresh account usage provider overrides stale session usage provider after switch`() {
        val staleCodexSession = UsageSnapshotResponse(provider = "openai-codex")
        val nousAccount =
            AccountUsageResponse(
                lines = emptyList(),
                nousLines = listOf("📈 Nous credits", "Provider: nous (Free)", "Total usable: $0.00"),
                nousRoute = true,
            )
        val openRouterAccount =
            AccountUsageResponse(
                lines = listOf("📈 Account limits", "Provider: openrouter", "Credits balance: $6.43"),
                nousRoute = false,
            )

        assertEquals("Nous $0.00", providerUsageChipText(nousAccount, staleCodexSession))
        assertEquals("OR $6.43", providerUsageChipText(openRouterAccount, staleCodexSession))
    }
}
