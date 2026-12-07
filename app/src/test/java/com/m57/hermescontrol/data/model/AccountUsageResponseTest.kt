package com.m57.hermescontrol.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountUsageResponseTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `slash usage parser isolates active codex block from separate nous account`() {
        val output =
            """
            Session Token Usage
            ────────────────────
            Model: gpt-6-luna
            Input tokens:                 14,333

            📈 Account limits
            Provider: openai-codex (Free)
            Session: 100% remaining (0% used) • resets in 13d 14h (2026-12-15 12:20 +03)
            Nous Portal balance (a separate account: this session runs on another provider)
            📈 Nous credits
            Provider: nous (Free)
            Subscription credits: $0.00
            """.trimIndent()

        val parsed = parseSlashUsageAccountUsage(output)

        assertEquals(
            listOf(
                "📈 Account limits",
                "Provider: openai-codex (Free)",
                "Session: 100% remaining (0% used) • resets in 13d 14h (2026-12-15 12:20 +03)",
            ),
            parsed?.lines,
        )
        assertEquals(false, parsed?.nousRoute)
        assertTrue(parsed?.nousLines?.first()?.contains("separate account") == true)
    }

    @Test
    fun `slash usage parser detects nous route when no separate account header is present`() {
        val output =
            """
            Session Token Usage
            ────────────────────
            Model: nous-hermes

            📈 Nous credits
            Provider: nous (Plus)
            Total usable: $14.00
            """.trimIndent()

        val parsed = parseSlashUsageAccountUsage(output)

        assertTrue(parsed?.lines?.isEmpty() == true)
        assertEquals(true, parsed?.nousRoute)
        assertEquals(listOf("📈 Nous credits", "Provider: nous (Plus)", "Total usable: $14.00"), parsed?.nousLines)
    }

    @Test
    fun `slash usage parser hides separate nous block when active provider has no limits`() {
        val output =
            """
            Session Token Usage
            ────────────────────
            Model: local-ollama

            Nous Portal balance (a separate account: this session runs on another provider)
            📈 Nous credits
            Provider: nous (Free)
            Total usable: $0.00
            """.trimIndent()

        val parsed = parseSlashUsageAccountUsage(output)

        assertTrue(parsed?.lines?.isEmpty() == true)
        assertEquals(false, parsed?.nousRoute)
    }

    @Test
    fun `slash usage parser returns null for token-only output`() {
        val output =
            """
            Session Token Usage
            ────────────────────
            Model: local-ollama
            Input tokens:                 100
            """.trimIndent()

        assertNull(parseSlashUsageAccountUsage(output))
    }
}
