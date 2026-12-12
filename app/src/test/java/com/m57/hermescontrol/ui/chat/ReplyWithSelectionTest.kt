package com.m57.hermescontrol.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplyWithSelectionTest {
    @Test
    fun quoteSelectionTextPrefixesEachLineAsBlockquote() {
        assertEquals("", quoteSelectionText(""))
        assertEquals("> hello", quoteSelectionText("hello"))
        assertEquals("> a\n> b", quoteSelectionText("a\nb"))
        assertEquals("> a", quoteSelectionText("a\n"))
    }
}
