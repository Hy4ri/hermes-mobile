package com.m57.hermescontrol.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class OAuthProviderExpiryTest {
    @Test
    fun `daysUntilExpiryWithin handles iso, epoch seconds, expired, and boundary windows`() {
        val now = Instant.parse("2026-12-20T00:00:00Z").toEpochMilli()
        val day = 86_400_000L

        assertEquals(0, OAuthProviderStatus(expiresAt = "2026-12-19T23:59:59Z").daysUntilExpiryWithin(7, now))
        assertEquals(1, OAuthProviderStatus(expiresAt = "2026-12-20T12:00:00Z").daysUntilExpiryWithin(7, now))
        assertEquals(7, OAuthProviderStatus(expiresAt = "2026-12-27T00:00:00Z").daysUntilExpiryWithin(7, now))
        assertNull(OAuthProviderStatus(expiresAt = "2026-12-27T00:00:01Z").daysUntilExpiryWithin(7, now))
        assertEquals(
            3,
            OAuthProviderStatus(expiresAt = ((now + 3 * day) / 1000L).toString()).daysUntilExpiryWithin(7, now),
        )
        assertNull(OAuthProviderStatus(expiresAt = "not-a-date").daysUntilExpiryWithin(7, now))
        assertNull(OAuthProviderStatus(expiresAt = null).daysUntilExpiryWithin(7, now))
    }
}
