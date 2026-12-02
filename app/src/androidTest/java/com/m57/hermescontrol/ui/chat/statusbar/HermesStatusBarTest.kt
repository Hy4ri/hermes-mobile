package com.m57.hermescontrol.ui.chat.statusbar

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HermesStatusBarTest {
    @get:Rule
    val compose = createComposeRule()

    private fun chip(
        id: String,
        text: String,
    ) = StatusBarChip(id = id, text = text, contentDescription = text)

    @Test
    fun onlineConnectionRendersDotOnly() {
        // Online projects as empty text; the renderer must still show the
        // chip (a bare dot), not an empty pill.
        val projection =
            StatusBarProjection(
                chips = listOf(chip("connection", "")),
                diagnostics = emptyMap(),
            )
        compose.setContent { HermesStatusBar(projection = projection) }
        compose.onNodeWithTag("chat_status_chip_connection").assertIsDisplayed()
    }

    @Test
    fun chipsRenderWithTestTagsAndDescriptions() {
        val projection =
            StatusBarProjection(
                chips =
                    listOf(
                        chip("connection", "online"),
                        chip("model", "claude-sonnet-5"),
                        chip("context", "181k/262k · 69%"),
                    ),
                diagnostics = emptyMap(),
            )
        compose.setContent { HermesStatusBar(projection = projection) }

        compose.onNodeWithTag("chat_status_chip_connection").assertIsDisplayed()
        compose.onNodeWithTag("chat_status_chip_model").assertIsDisplayed()
        compose.onNodeWithTag("chat_status_chip_context").assertIsDisplayed()
        compose.onNodeWithText("claude-sonnet-5", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun emptyBarShowsVisibleTraceNotSilence() {
        val projection =
            StatusBarProjection(
                chips = emptyList(),
                diagnostics = mapOf("spend" to "no provider account block"),
            )
        compose.setContent { HermesStatusBar(projection = projection) }

        compose.onNodeWithTag("chat_status_bar_empty").assertIsDisplayed()
        compose.onNodeWithText("no data").assertIsDisplayed()
    }

    @Test
    fun narrowWidthDropsLowPriorityChips() {
        val projection =
            StatusBarProjection(
                chips =
                    listOf(
                        chip("connection", "online"),
                        chip("model", "a-very-long-model-name-for-testing"),
                        chip("context", "181k/262k · 69%"),
                        chip("tps", "42 tok/s"),
                        chip("cache", "cache 88%"),
                        chip("spend", "$0.0222 / $6.11"),
                    ),
                diagnostics = emptyMap(),
            )
        compose.setContent {
            // ~140 dp: room for connection + model only.
            Box(modifier = Modifier.width(140.dp)) {
                HermesStatusBar(projection = projection)
            }
        }

        compose.onNodeWithTag("chat_status_chip_connection").assertIsDisplayed()
        compose.onNodeWithTag("chat_status_chip_model").assertIsDisplayed()
        // Dropped chips are composed invisibly (for measurement) but must not
        // be visible on screen. (spend is pinned — the balance stays visible —
        // so cache is the one that goes at this width.)
        compose.onNodeWithTag("chat_status_chip_cache", useUnmergedTree = true).assertIsNotDisplayed()
    }
}
