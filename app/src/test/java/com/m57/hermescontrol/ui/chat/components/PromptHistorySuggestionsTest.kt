package com.m57.hermescontrol.ui.chat.components

import org.junit.Assert.assertEquals
import org.junit.Test

class PromptHistorySuggestionsTest {
    private val history =
        listOf(
            "deploy the staging build",
            "delete the old branch",
            "deploy the staging build", // duplicate newest-first entries must collapse
            "Design the new onboarding",
            "/model opus",
        )

    @Test
    fun prefixMatchesNewestFirstAndDedupes() {
        assertEquals(
            listOf("deploy the staging build"),
            promptHistorySuggestions(history, "depl"),
        )
        assertEquals(
            listOf("deploy the staging build", "delete the old branch", "Design the new onboarding"),
            promptHistorySuggestions(history, "de"),
        )
    }

    @Test
    fun exactSlashAndBlankDraftsSuggestNothing() {
        assertEquals(emptyList<String>(), promptHistorySuggestions(history, "deploy the staging build"))
        assertEquals(emptyList<String>(), promptHistorySuggestions(history, "/mo"))
        assertEquals(emptyList<String>(), promptHistorySuggestions(history, "  "))
        assertEquals(emptyList<String>(), promptHistorySuggestions(history, ""))
    }

    @Test
    fun matchingIsCaseInsensitiveAndIgnoresLeadingWhitespace() {
        assertEquals(
            listOf("Design the new onboarding"),
            promptHistorySuggestions(history, "  desi"),
        )
    }

    @Test
    fun disabledSettingSuppressesPromptHistorySuggestions() {
        assertEquals(
            emptyList<String>(),
            promptHistorySuggestions(history, "depl", enabled = false),
        )
        assertEquals(
            emptyList<String>(),
            promptHistorySuggestions(history, "de", enabled = false),
        )
    }
}
