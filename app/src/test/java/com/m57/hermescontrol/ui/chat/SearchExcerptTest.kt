package com.m57.hermescontrol.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchExcerptTest {
    @Test
    fun `mixed case hits retain offsets across line breaks and Unicode case folding`() {
        val excerpt = searchExcerpt("İ Priya\nPRIYA", "priya", 8)
        assertEquals("İ Priya PRIYA", excerpt.text)
        assertEquals(listOf(2..6, 8..12), excerpt.highlights)
    }

    @Test
    fun `a distant hit remains highlighted after trimming both ends`() {
        val excerpt = searchExcerpt("a".repeat(300) + "Needle" + "b".repeat(300), "needle", 300)
        assertTrue(excerpt.text.startsWith("…") && excerpt.text.endsWith("…"))
        assertEquals("Needle", excerpt.text.substring(excerpt.highlights.single()))
    }

    @Test
    fun `blank input yields no highlight ranges`() {
        assertTrue(searchExcerpt("hello", "", 0).highlights.isEmpty())
        assertTrue(searchExcerpt("hello world", " ", 5).highlights.isEmpty())
    }
}
