package com.m57.hermescontrol.assistant.panel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class AssistantPanelLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun shortPanelKeepsTextModeAndAttachmentRemovalReachable() {
        val clicks = mutableListOf<String>()
        val file = Attachment("content://file", "notes.pdf", "application/pdf")
        compose.setContent {
            HermesControlTheme {
                Box(Modifier.width(360.dp).height(320.dp)) {
                    AssistantPanelContent(
                        state =
                            AssistantPanelState(
                                stage = PanelStage.READY,
                                agent = PanelAgent(PanelAgentRef("pc", "default"), "Atlas"),
                            ),
                        chat = ChatUiState(pendingAttachments = listOf(file)),
                        call = VoiceLiveUiState(phase = VoiceLivePhase.LISTENING),
                        reply = null,
                        input = remember { TextFieldState() },
                        actions =
                            PanelActions(
                                onChooseText = { clicks += "text" },
                                onRemoveAttachment = { clicks += "remove $it" },
                            ),
                    )
                }
            }
        }
        node("text_mode").performTouchInput { click() }
        node("remove_0").assertHeightIsAtLeast(48.dp).performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("text", "remove 0"), clicks) }
    }

    @Test
    fun expandedComposerAndCallControlsDoNotOverlapWhenAvailableHeightChanges() {
        val height = mutableStateOf(340.dp)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val clicked = mutableListOf<String>()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
                LocalLayoutDirection provides direction.value,
            ) {
                HermesControlTheme {
                    Box(Modifier.width(320.dp).height(height.value)) {
                        AssistantPanelContent(
                            state = AssistantPanelState(stage = PanelStage.READY),
                            chat = ChatUiState(),
                            call = VoiceLiveUiState(phase = VoiceLivePhase.LISTENING),
                            reply = null,
                            input = remember { TextFieldState("A draft") },
                            actions =
                                PanelActions(
                                    onClose = { clicked += "close" },
                                    onToggleMute = { clicked += "mute" },
                                    onToggleSpeaker = { clicked += "speaker" },
                                ),
                        )
                    }
                }
            }
        }
        val tags = listOf("close", "mute", "speaker", "message_box")
        for (layoutDirection in LayoutDirection.entries) {
            // Tall, just enough for two rows, and less than two buttons plus their gap (e.g. above an IME).
            for (available in listOf(340.dp, 192.dp, 84.dp)) {
                compose.runOnIdle {
                    height.value = available
                    direction.value = layoutDirection
                }
                val bounds = tags.map { node(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
                for (first in bounds.indices) {
                    for (second in first + 1 until bounds.size) {
                        val a = bounds[first]
                        val b = bounds[second]
                        assertTrue(
                            "${tags[first]} $a overlaps ${tags[second]} $b at $available, $layoutDirection",
                            a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top,
                        )
                    }
                }
            }
        }
        node("mute").performTouchInput { click() }
        node("speaker").performTouchInput { click() }
        node("close").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("mute", "speaker", "close"), clicked) }
    }

    @Test
    fun textModeDoesNotOfferReadAloud() {
        compose.setContent {
            HermesControlTheme {
                AssistantPanelContent(
                    state = AssistantPanelState(stage = PanelStage.READY),
                    chat = ChatUiState(autoSpeakReplies = true),
                    call = VoiceLiveUiState(),
                    reply = null,
                    actions = PanelActions(),
                    textMode = true,
                )
            }
        }
        node("speaker").assertDoesNotExist()
        node("close").assertIsDisplayed()
    }

    @Test
    fun floatingScreenShortcutTakesOnlyItsOwnTapAndHidesWhenThePanelFillsTheWindow() {
        val height = mutableStateOf(300.dp)
        var added = 0
        var closed = 0
        compose.setContent {
            HermesControlTheme {
                Box(Modifier.width(320.dp).height(height.value).testTag("panel_host")) {
                    PanelFrame(
                        onClose = { closed++ },
                        abovePanel = { ScreenShortcutButton(thumbnail = null, onAdd = { added++ }) },
                    ) {
                        Box(Modifier.height(160.dp))
                    }
                }
            }
        }
        val shortcut = node("add_this_screen").assertIsDisplayed()
        val panel = compose.onNodeWithTag("assistant_panel")
        assertTrue(shortcut.getUnclippedBoundsInRoot().bottom <= panel.getUnclippedBoundsInRoot().top)
        shortcut.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, added)
            assertEquals(0, closed)
        }
        compose.onNodeWithTag("panel_host").performTouchInput { click(Offset(width - 16.dp.toPx(), 48.dp.toPx())) }
        compose.runOnIdle {
            assertEquals(1, added)
            assertEquals(1, closed)
            height.value = 170.dp
        }
        shortcut.assertIsNotDisplayed()
    }

    private fun node(tag: String) = compose.onNodeWithTag("assistant_panel_$tag", useUnmergedTree = true)

    @Test
    fun callLimitKeepsRetryWithoutShowingTransportDetails() {
        val rawMessage = "POST /internal/voice: HTTP 429"
        var retries = 0
        compose.setContent {
            HermesControlTheme {
                AssistantPanelContent(
                    state = AssistantPanelState(stage = PanelStage.READY),
                    chat = ChatUiState(),
                    call =
                        VoiceLiveUiState(
                            phase = VoiceLivePhase.ERROR,
                            errorMessage = rawMessage,
                            isLimitError = true,
                        ),
                    reply = null,
                    actions = PanelActions(onRetry = { retries++ }),
                )
            }
        }
        compose.onNodeWithText(rawMessage).assertDoesNotExist()
        compose.onNodeWithText("Live voice has reached its limit for now. You can still type.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }
}
