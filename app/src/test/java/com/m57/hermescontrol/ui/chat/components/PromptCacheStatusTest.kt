package com.m57.hermescontrol.ui.chat.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PromptCacheStatusTest {
    @Test
    fun `live follows the warm deadline boundary`() {
        assertNull(promptCacheLive(null, 1_000_000L))
        assertNull(promptCacheLive(Double.NaN, 1_000_000L))
        assertEquals(true, promptCacheLive(1_100.0, 1_099_999L))
        assertEquals(false, promptCacheLive(1_100.0, 1_100_000L))
        assertEquals(false, promptCacheLive(0.0, 0L))
    }

    @Test
    fun `time left matches desktop minute rounding`() {
        val now = 1_000_000_000L
        assertEquals("<1m", promptCacheTimeLeft(now / 1000.0 + 59.9, now))
        assertEquals("1m", promptCacheTimeLeft(now / 1000.0 + 60.0, now))
        assertEquals("4m", promptCacheTimeLeft(now / 1000.0 + 299.9, now))
        assertEquals("1h", promptCacheTimeLeft(now / 1000.0 + 3600.0, now))
        assertEquals("1h 5m", promptCacheTimeLeft(now / 1000.0 + 3900.0, now))
        assertEquals("2h", promptCacheTimeLeft(now / 1000.0 + 7200.0, now))
    }

    @Test
    fun `next change fires at the next minute boundary and deadline`() {
        assertEquals(1_000_059_000L, promptCacheNextChangeMs(1_000_299.0, 1_000_000_000L))
        assertEquals(1_000_299_000L, promptCacheNextChangeMs(1_000_299.0, 1_000_400_000L))
    }

    @Test
    fun `inline context bar cache indicator shows only when cold or surprises occurred`() {
        assertEquals(false, shouldShowInlinePromptCache(isCold = false, surprises = 0L))
        assertEquals(true, shouldShowInlinePromptCache(isCold = true, surprises = 0L))
        assertEquals(true, shouldShowInlinePromptCache(isCold = false, surprises = 2L))
        assertEquals(true, shouldShowInlinePromptCache(isCold = true, surprises = 1L))
    }
}
