package com.m57.hermescontrol.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FreeTierModelsTest {
    @Test
    fun `sanitizePortalUrl allows only https portal origin without userinfo or custom port`() {
        assertEquals(
            "https://portal.nousresearch.com/billing",
            FreeTierNotice.sanitizePortalUrl("https://portal.nousresearch.com/billing"),
        )
        assertEquals(
            "https://portal.nousresearch.com:443/plans",
            FreeTierNotice.sanitizePortalUrl("https://portal.nousresearch.com:443/plans"),
        )
        assertNull(FreeTierNotice.sanitizePortalUrl("http://portal.nousresearch.com/billing"))
        assertNull(FreeTierNotice.sanitizePortalUrl("https://evil.example/billing"))
        assertNull(FreeTierNotice.sanitizePortalUrl("https://portal.nousresearch.com.evil.example/"))
        assertNull(FreeTierNotice.sanitizePortalUrl("https://user@portal.nousresearch.com/billing"))
        assertNull(FreeTierNotice.sanitizePortalUrl("https://portal.nousresearch.com:8443/billing"))
        assertNull(FreeTierNotice.sanitizePortalUrl("javascript:alert(1)"))
    }

    @Test
    fun `validActiveNotices drops malformed and expired entries and strips off-origin links`() {
        val nowMs = 1_760_000_000_000L
        val notices =
            listOf(
                FreeTierNotice(id = " ", placement = FreeTierNoticePlacement.TRAY, title = "Bad id"),
                FreeTierNotice(id = "n0", placement = FreeTierNoticePlacement.TRAY, title = "  "),
                FreeTierNotice(
                    id = "expired_sec",
                    placement = FreeTierNoticePlacement.TRAY,
                    title = "Old",
                    expiresAt = (nowMs / 1000L) - 1L,
                ),
                FreeTierNotice(
                    id = "expired_ms",
                    placement = FreeTierNoticePlacement.TRAY,
                    title = "Old ms",
                    expiresAt = nowMs,
                ),
                FreeTierNotice(
                    id = "active",
                    placement = FreeTierNoticePlacement.LIMIT_CARD,
                    title = " Trial ended ",
                    ctaUrl = "https://evil.example/pay",
                    secondaryCtaUrl = "https://portal.nousresearch.com/plans",
                    expiresAt = (nowMs / 1000L) + 60L,
                ),
            )

        val result = notices.validActiveNotices(nowEpochMs = nowMs)
        assertEquals(1, result.size)
        val active = result.single()
        assertEquals("active", active.id)
        assertEquals("Trial ended", active.title)
        assertNull(active.ctaUrl)
        assertEquals("https://portal.nousresearch.com/plans", active.secondaryCtaUrl)
    }
}
