package com.m57.hermescontrol.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountUsageResponseTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `empty payload parses without throwing`() {
        val parsed = json.decodeFromString<AccountUsageResponse>("{}")

        assertTrue(parsed.lines.isEmpty())
        assertTrue(parsed.nousLines.isEmpty())
        assertEquals(false, parsed.nousRoute)
        assertNull(parsed.nousUsage)
    }

    @Test
    fun `openrouter payload and unknown extra fields parse`() {
        val parsed =
            json.decodeFromString<AccountUsageResponse>(
                """{"lines":["Provider: openrouter","Credits balance: $6.43"],"nous_lines":[],"nous_route":false,"extra":123}""",
            )

        assertEquals(listOf("Provider: openrouter", "Credits balance: $6.43"), parsed.lines)
        assertEquals(false, parsed.nousRoute)
    }

    @Test
    fun `nous structured payload parses optional dollar fields`() {
        val parsed =
            json.decodeFromString<AccountUsageResponse>(
                """{"lines":[],"nous_lines":["Nous"],"nous_route":true,"nous_usage":{"available":true,"total_spendable_usd":14.0,"plan_bar":{"kind":"plan","remaining_usd":8.0,"total_usd":10.0},"unknown":true}}""",
            )

        assertEquals(listOf("Nous"), parsed.nousLines)
        assertTrue(parsed.nousRoute)
        assertEquals(14.0, parsed.nousUsage?.totalSpendableUsd ?: 0.0, 0.001)
        assertEquals(8.0, parsed.nousUsage?.planBar?.remainingUsd ?: 0.0, 0.001)
    }
}
