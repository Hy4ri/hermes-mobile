package com.m57.hermescontrol.ui.chat.components

import com.m57.hermescontrol.data.model.AccountUsageResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Coverage for the chip text projected from `session.account_usage` lines: a monthly plan window
 * (Mistral Vibe) must render with a window label like the 5h/7d windows do, and the plan's detail
 * lines must not be misparsed as a balance or a second window.
 */
class ProviderUsageChipTest {
    @Test
    fun `monthly plan window renders with a month label`() {
        val accountUsage =
            AccountUsageResponse(
                lines =
                    listOf(
                        "📈 Mistral Vibe plan",
                        "Provider: vibe-cli (Team)",
                        "Vibe Code (monthly): 78% remaining (22% used) • resets in 7d 23h (2027-01-01 01:00 CET)",
                        "Spent: 110.00 of 500.00 EUR",
                        "Pay-as-you-go: off (Vibe Code pauses at 100%)",
                    ),
            )
        assertEquals("Vibe 1mo 78%", providerUsageChipText(accountUsage, null))
    }

    @Test
    fun `30-day window label renders as a month, not a day`() {
        // #2133: the month branch must win over the generic "day" branch.
        val accountUsage =
            AccountUsageResponse(
                lines =
                    listOf(
                        "Provider: vibe-cli (Team)",
                        "30-day window: 10% remaining (90% used) • resets in 30d (2027-01-01 00:00 UTC)",
                    ),
            )
        assertEquals("Vibe 1mo 10%", providerUsageChipText(accountUsage, null))
    }

    @Test
    fun `anthropic session and week windows keep their labels`() {
        val accountUsage =
            AccountUsageResponse(
                lines =
                    listOf(
                        "📈 Account limits",
                        "Provider: anthropic",
                        "Current session: 80% remaining (20% used) • resets in 2h 14m (2026-01-01 15:00 CET)",
                        "Current week: 45% remaining (55% used) • resets in 3d 4h (2026-01-04 17:00 CET)",
                    ),
            )
        assertEquals("Claude 5h 80% · 7d 45%", providerUsageChipText(accountUsage, null))
    }

    @Test
    fun `unlabeled window still renders as a bare percentage`() {
        val accountUsage =
            AccountUsageResponse(
                lines =
                    listOf(
                        "Provider: acme",
                        "Annual quota: 63% remaining (37% used) • resets in 30d (2027-01-01 00:00 UTC)",
                    ),
            )
        assertEquals("acme 63% left", providerUsageChipText(accountUsage, null))
    }

    @Test
    fun `no account block hides the chip`() {
        assertNull(providerUsageChipText(null, null))
        assertNull(providerUsageChipText(AccountUsageResponse(lines = emptyList()), null))
    }
}
