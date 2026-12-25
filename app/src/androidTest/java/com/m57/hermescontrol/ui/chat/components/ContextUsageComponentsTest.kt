package com.m57.hermescontrol.ui.chat.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.m57.hermescontrol.data.model.PromptCacheMiss
import com.m57.hermescontrol.data.model.PromptCacheMissChildren
import com.m57.hermescontrol.data.model.PromptCacheMissReport
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.ContextBreakdown
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression coverage for backend-reported context occupancy.
 *
 * Cumulative REST input-token accounting must never masquerade as the live
 * context-window numerator when the backend has not reported context_used.
 */
@RunWith(AndroidJUnit4::class)
@MediumTest
class ContextUsageComponentsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun chip_missingBackendOccupancy_doesNotShowFakeZeroPercent() {
        composeTestRule.setContent {
            HermesControlTheme {
                ContextUsageChip(
                    usedTokens = null,
                    fullTokens = 128_000L,
                )
            }
        }

        composeTestRule
            .onNodeWithText("— / 128k context")
            .assertIsDisplayed()

        composeTestRule
            .onNodeWithText("0%")
            .assertDoesNotExist()
    }

    @Test
    fun chip_backendOccupancyAvailable_showsDeterminateUsage() {
        composeTestRule.setContent {
            HermesControlTheme {
                ContextUsageChip(
                    usedTokens = 64_000L,
                    fullTokens = 128_000L,
                )
            }
        }

        composeTestRule
            .onNodeWithText("64k / 128k context")
            .assertIsDisplayed()

        composeTestRule
            .onNodeWithText("50%")
            .assertIsDisplayed()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun detailSheet_missingBackendOccupancy_doesNotUseCumulativeInputTokensAsNumerator() {
        composeTestRule.setContent {
            HermesControlTheme {
                ContextDetailSheet(
                    breakdown =
                        ContextBreakdown(
                            inputTokens = 12_300L,
                            outputTokens = 2_000L,
                            cacheReadTokens = 500L,
                            cacheWriteTokens = 250L,
                            reasoningTokens = 100L,
                            messageCount = 4,
                        ),
                    usedTokens = null,
                    fullTokens = 128_000L,
                    onDismiss = {},
                )
            }
        }

        // The live numerator is unavailable, even though cumulative REST
        // input-token accounting exists below in the detail breakdown.
        composeTestRule
            .onNodeWithText("—")
            .assertIsDisplayed()

        composeTestRule
            .onNodeWithText("Context window usage unavailable")
            .assertIsDisplayed()

        // Cumulative accounting is still preserved as informational detail.
        composeTestRule
            .onNodeWithText("12.3k")
            .assertIsDisplayed()

        // Most important regression guard: null occupancy is not rendered as
        // a determinate zero-percent context state.
        composeTestRule
            .onNodeWithText("0% of context window used")
            .assertDoesNotExist()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun detailSheet_promptCacheMiss_rendersLedgerAndUnknownWrite() {
        composeTestRule.setContent {
            HermesControlTheme {
                ContextDetailSheet(
                    breakdown = null,
                    usedTokens = 64_000L,
                    fullTokens = 128_000L,
                    promptCacheMiss =
                        PromptCacheMiss(
                            scope = "main",
                            observed = "miss",
                            requests = 4,
                            expected = 1,
                            surprises = 2,
                            recachedTokens = 4_200,
                            writtenTokens = 3_000,
                            last =
                                PromptCacheMissReport(
                                    at = 1_700_000_000.0,
                                    kind = "surprise",
                                    cause = "tools_changed",
                                    confidence = "likely",
                                    readTokens = 2_000,
                                    writeTokens = null,
                                    promptTokens = 8_192,
                                    divergedAt = "tools",
                                ),
                            children = PromptCacheMissChildren(expected = 1, surprises = 1, writtenTokens = 512),
                        ),
                    onDismiss = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Last miss").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Tool list changed").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Likely", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("2k / —").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Misses").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Rebuilds").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("3k").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("~4.2k").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("1 exp · 1 unexp").performScrollTo().assertIsDisplayed()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun detailSheet_promptCacheUnreported_explainsWhyMissIsHidden() {
        composeTestRule.setContent {
            HermesControlTheme {
                ContextDetailSheet(
                    breakdown = null,
                    usedTokens = 64_000L,
                    fullTokens = 128_000L,
                    promptCacheMiss =
                        PromptCacheMiss(
                            scope = "main",
                            observed = "unreported",
                            requests = 0,
                            expected = 0,
                            surprises = 0,
                            recachedTokens = 0,
                        ),
                    onDismiss = {},
                )
            }
        }

        composeTestRule
            .onNodeWithText("Provider doesn't report cache reads.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("No cache misses yet.").assertDoesNotExist()
        composeTestRule.onNodeWithText("Misses").assertDoesNotExist()
    }
}
