package com.m57.hermescontrol.ui.chat.components

import com.m57.hermescontrol.data.model.AccountUsageResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderUsageDetailParserTest {
    @Test
    fun parsesAnthropicWindowsWithExactResetTimestampAndExtraLines() {
        val response =
            AccountUsageResponse(
                lines =
                    listOf(
                        "Provider: anthropic",
                        "Current session: 80% remaining (20% used) • resets in 2h 14m (2026-01-01 15:00 CET)",
                        "Current week: 45% remaining (55% used) • resets in 3d 4h (2026-01-04 17:00 CET)",
                        "Extra usage: $4.20 remaining",
                    ),
            )

        val detail = parseProviderUsageDetail(response, sessionUsage = null)!!

        assertEquals("anthropic", detail.providerName)
        assertEquals(2, detail.windows.size)
        assertEquals(
            ProviderUsageWindow(
                label = "Current session",
                remainingPercent = 80,
                usedPercent = 20,
                resetText = "Resets 2026-01-01 15:00 CET",
            ),
            detail.windows[0],
        )
        assertEquals(
            ProviderUsageWindow(
                label = "Current week",
                remainingPercent = 45,
                usedPercent = 55,
                resetText = "Resets 2026-01-04 17:00 CET",
            ),
            detail.windows[1],
        )
        assertEquals(listOf("Extra usage: $4.20 remaining"), detail.extraLines)
    }

    @Test
    fun fallsBackToRelativeResetWhenNoExactTimestampPresent() {
        val response =
            AccountUsageResponse(
                lines = listOf("5-hour window: 75% used • resets in 1h 30m"),
            )

        val detail = parseProviderUsageDetail(response, sessionUsage = null)!!

        assertEquals(
            listOf(
                ProviderUsageWindow(
                    label = "5-hour window",
                    remainingPercent = 25,
                    usedPercent = 75,
                    resetText = "Resets in 1h 30m",
                ),
            ),
            detail.windows,
        )
    }

    @Test
    fun hidesSeparateAccountNousLinesWhenNotOnNousRoute() {
        val response =
            AccountUsageResponse(
                lines =
                    listOf(
                        "Provider: openai-codex",
                        "5-hour window: 60% remaining",
                    ),
                nousLines = listOf("Nous Portal balance: $12.34"),
                nousRoute = false,
            )

        val detail = parseProviderUsageDetail(response, sessionUsage = null)!!

        assertEquals("openai-codex", detail.providerName)
        assertEquals(emptyList<String>(), detail.extraLines)
    }

    @Test
    fun returnsNullWhenUsageIsEmptyOrAbsent() {
        assertNull(parseProviderUsageDetail(null, sessionUsage = null))
        assertNull(parseProviderUsageDetail(AccountUsageResponse(), sessionUsage = null))
        assertNull(parseProviderUsageDetail(AccountUsageResponse(lines = listOf("   ")), sessionUsage = null))
    }
}
