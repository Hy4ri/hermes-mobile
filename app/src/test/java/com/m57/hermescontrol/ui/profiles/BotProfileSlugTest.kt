package com.m57.hermescontrol.ui.profiles

import org.junit.Assert.assertEquals
import org.junit.Test

class BotProfileSlugTest {
    @Test
    fun displayNameBecomesAValidProfileName() {
        assertEquals("work-stuff", botProfileSlug("  Work / Stuff!! ", emptyList()))
        assertEquals("bot", botProfileSlug("💼", emptyList()))
    }

    @Test
    fun neverReusesAnExistingProfileOrTheDefault() {
        // Reusing a name would hand the new bot another bot's chat and memory.
        assertEquals("work-3", botProfileSlug("Work", listOf("WORK", "work-2")))
        assertEquals("default-2", botProfileSlug("Default", emptyList()))
    }

    @Test
    fun longNamesAreCutWithoutATrailingDash() {
        val slug = botProfileSlug("a".repeat(31) + " b", emptyList())
        assertEquals("a".repeat(31), slug)
    }
}
