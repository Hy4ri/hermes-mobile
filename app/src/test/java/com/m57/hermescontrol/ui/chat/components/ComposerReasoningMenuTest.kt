package com.m57.hermescontrol.ui.chat.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerReasoningMenuTest {
    @Test
    fun composerReasoningMenuLevels_fallsBackToFullLadderWhenUnsetOrEmpty() {
        val expected = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra")
        assertEquals(expected, composerReasoningMenuLevels(null).map { it.first })
        assertEquals(expected, composerReasoningMenuLevels(emptyList()).map { it.first })
    }

    @Test
    fun composerReasoningMenuLevels_filtersToAdvertisedEffortsInCanonicalOrder() {
        val levels = composerReasoningMenuLevels(listOf("xhigh", "low", "none", "high", "typo"))
        assertEquals(
            listOf("none" to "None", "low" to "Low", "high" to "High", "xhigh" to "XHigh"),
            levels,
        )
    }

    @Test
    fun checkedReasoningEffort_fallsBackToWireLevelWhenRequestedLevelIsNotInMenu() {
        val available = listOf("none", "low", "high", "xhigh")
        assertEquals(
            "low",
            checkedReasoningEffort(
                requestedLevel = "medium",
                wireLevel = "low",
                availableLevels = available,
            ),
        )
        assertEquals(
            "high",
            checkedReasoningEffort(
                requestedLevel = "high",
                wireLevel = "low",
                availableLevels = available,
            ),
        )
        assertEquals(
            "medium",
            checkedReasoningEffort(
                requestedLevel = "medium",
                wireLevel = null,
                availableLevels = available,
            ),
        )
    }

    @Test
    fun effectiveReasoningEffort_prefersPendingThenSessionThenConfiguredEffort() {
        assertEquals(
            "xhigh",
            effectiveReasoningEffort(
                pendingReasoningLevel = "xhigh",
                reasoningLevel = "low",
                configuredEffort = "medium",
            ),
        )
        assertEquals(
            "low",
            effectiveReasoningEffort(
                pendingReasoningLevel = null,
                reasoningLevel = "low",
                configuredEffort = "medium",
            ),
        )
        assertEquals(
            "medium",
            effectiveReasoningEffort(
                pendingReasoningLevel = null,
                reasoningLevel = null,
                configuredEffort = " MEDIUM ",
            ),
        )
        assertEquals(
            "Med",
            buildReasoningLabel(
                effectiveReasoningEffort(
                    pendingReasoningLevel = null,
                    reasoningLevel = null,
                    configuredEffort = "MEDIUM",
                ),
            ),
        )
        assertEquals(
            null,
            effectiveReasoningEffort(
                pendingReasoningLevel = null,
                reasoningLevel = null,
                configuredEffort = "   ",
            ),
        )
    }
}
