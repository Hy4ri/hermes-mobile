package com.m57.hermescontrol.ui.chat.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.ws.CommandCatalog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Interaction coverage for the chat composer controls: the morphing action
 * button (voice note / send), tap-to-record locking, the single-flight
 * transcription progress state, and both halves of the combined
 * model/reasoning pill.
 */
@RunWith(AndroidJUnit4::class)
@MediumTest
class ComposerInteractionTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private companion object {
        const val LONG_MODEL = "openai/some-long-model-name-preview"
    }

    private var micTaps = 0
    private var sends = 0
    private var stops = 0
    private var modelTaps = 0
    private var selectedLevel: String? = null
    private var cameraTaps = 0
    private var photosTaps = 0
    private var fileTaps = 0

    @Test
    fun composerActionsMeetTouchTargetMinimumAtNarrowWidth() {
        setComposer(composerWidth = 320.dp)
        composeTestRule
            .onNodeWithTag("attachment_button")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule
            .onNodeWithTag("mic_button")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("chat_input").performTextInput("next")
        composeTestRule
            .onNodeWithTag("send_button")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule
            .onNodeWithTag("mic_button")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun narrowLargeTextKeepsModelReadableAndActionsReachableInRtl() {
        setComposer(composerWidth = 320.dp, fontScale = 1.5f, layoutDirection = LayoutDirection.Rtl)
        composeTestRule.onNodeWithTag("chat_input").performTextInput("next")
        composeTestRule.onNodeWithTag("model_chip").assertWidthIsAtLeast(72.dp).assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("reasoning_chip").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("send_button").assertWidthIsAtLeast(48.dp).performClick()
        assertEquals(1, sends)
    }

    /** Renders the real input bar with live text and a mic that toggles like ChatMediaLaunchers. */
    @OptIn(ExperimentalFoundationApi::class)
    private fun setComposer(
        reasoningLevel: String? = "medium",
        model: String = "openai/gpt-5.5",
        composerWidth: Dp? = null,
        modelAfterTap: String? = null,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        showModelProvider: Boolean = false,
        fontScale: Float = 1f,
        initiallyTranscribing: Boolean = false,
        canInterrupt: Boolean = false,
        fastMode: Boolean = false,
        showLiveCallButton: Boolean = false,
    ) {
        composeTestRule.setContent {
            val input = rememberTextFieldState()
            var recording by remember { mutableStateOf(false) }
            var locked by remember { mutableStateOf(false) }
            var currentModel by remember { mutableStateOf(model) }
            // Mirror ChatMediaLaunchers.onMicTap: a tap starts a locked voice
            // note when idle, cancels an unlocked recording, and finishes a
            // locked one.
            val onMicTap = {
                micTaps++
                if (locked) {
                    locked = false
                    recording = false
                } else if (!recording) {
                    recording = true
                    locked = true
                } else {
                    recording = false
                }
            }

            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides layoutDirection,
                LocalDensity provides Density(density.density, fontScale),
            ) {
                val composer: @Composable () -> Unit = {
                    ChatInputBar(
                        inputState = input,
                        onSend = {
                            sends++
                            input.clearText()
                        },
                        onMicTap = onMicTap,
                        isRecordingVoice = recording,
                        isVoiceNoteLocked = locked,
                        isTranscribingVoiceNote = initiallyTranscribing,
                        isAgentTyping = canInterrupt,
                        canInterrupt = canInterrupt,
                        onStopGeneration = { stops++ },
                        isConnected = true,
                        isSessionReady = true,
                        commandCatalog = CommandCatalog(),
                        currentSessionModel = currentModel,
                        reasoningLevel = reasoningLevel,
                        onModelTap = {
                            modelTaps++
                            modelAfterTap?.let { currentModel = it }
                        },
                        onReasoningTap = { selectedLevel = it },
                        onCameraTap = { cameraTaps++ },
                        onImageTap = { photosTaps++ },
                        onFileTap = { fileTaps++ },
                        showModelProvider = showModelProvider,
                        fastMode = fastMode,
                        showLiveCallButton = showLiveCallButton,
                    )
                }
                if (composerWidth == null) {
                    composer()
                } else {
                    Box(Modifier.width(composerWidth).testTag("composer_toolbar")) { composer() }
                }
            }
        }
    }

    private fun openAttachmentTray() {
        composeTestRule.onNodeWithTag("attachment_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.onNodeWithTag("attachment_tray").assertIsDisplayed()
    }

    private fun closeAttachmentTray() {
        composeTestRule.onNodeWithTag("attachment_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.onNodeWithTag("attachment_tray").assertDoesNotExist()
    }

    @Test
    fun emptyInput_actionButtonStartsLockedVoiceNote_andSendFinishes() {
        setComposer()

        composeTestRule.onNodeWithTag("send_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mic_button").performClick()

        composeTestRule.runOnIdle {
            assertEquals("action button must start a voice note", 1, micTaps)
            assertEquals("action button must not send without input", 0, sends)
        }
        composeTestRule.onNodeWithTag("voice_note_recording_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("voice_note_send_button").performClick()
        composeTestRule.runOnIdle {
            assertEquals("start + send must both reach onMicTap", 2, micTaps)
            assertEquals("finishing the voice note must not send text", 0, sends)
        }
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed()
    }

    @Test
    fun typedInput_actionButtonSends_andMicStartsVoiceNote() {
        setComposer()

        composeTestRule.onNodeWithTag("chat_input").performTextInput("Hello Hermes")
        composeTestRule.onNodeWithTag("send_button").performClick()
        composeTestRule.runOnIdle {
            assertEquals("send button must send", 1, sends)
            assertEquals("send must not trigger the mic", 0, micTaps)
        }

        composeTestRule.onNodeWithTag("chat_input").performTextInput("Again")
        composeTestRule.onNodeWithTag("mic_button").performClick()
        composeTestRule.runOnIdle {
            assertEquals("mic next to send must start a voice note", 1, micTaps)
            assertEquals("mic must not send", 1, sends)
        }
        composeTestRule.onNodeWithTag("voice_note_send_button").assertIsDisplayed()
    }

    @Test
    fun typedInput_lockedRecordingHidesDuplicateMic_andSendFinishesWithoutSending() {
        setComposer()

        composeTestRule.onNodeWithTag("chat_input").performTextInput("Hello Hermes")
        composeTestRule.onNodeWithTag("mic_button").performClick()

        composeTestRule.onNodeWithTag("voice_note_recording_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("send_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mic_stop_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mic_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("voice_note_send_button").performClick()

        composeTestRule.runOnIdle {
            assertEquals("start + finish must both reach onMicTap", 2, micTaps)
            assertEquals("finishing the voice note must not send the draft", 0, sends)
        }
        composeTestRule.onNodeWithTag("send_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat_input").assertTextEquals("Hello Hermes")
    }

    @Test
    fun transcribingVoiceNoteWithEmptyDraft_showsProgressInsteadOfStop() {
        setComposer(initiallyTranscribing = true)

        composeTestRule.onNodeWithTag("mic_stop_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("stop_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("voice_transcribing_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsNotEnabled().performClick()
        composeTestRule.runOnIdle { assertEquals("transcription is single-flight", 0, micTaps) }
    }

    @Test
    fun transcribingVoiceNoteWithDraft_showsProgressInFlatMicSlot() {
        setComposer(initiallyTranscribing = true)

        composeTestRule.onNodeWithTag("chat_input").performTextInput("Hello Hermes")
        composeTestRule.onNodeWithTag("mic_stop_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("voice_transcribing_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsNotEnabled().performClick()
        composeTestRule.runOnIdle { assertEquals("transcription is single-flight", 0, micTaps) }
        composeTestRule.onNodeWithTag("send_button").assertIsDisplayed()
    }

    @Test
    fun emptyDraftWhileStreaming_micTapStartsLockedVoiceNote_andFinishDoesNotStop() {
        setComposer(canInterrupt = true)

        composeTestRule.onNodeWithTag("stop_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed().performClick()

        composeTestRule.onNodeWithTag("voice_note_recording_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stop_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mic_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("voice_note_send_button").assertIsDisplayed().performClick()

        composeTestRule.runOnIdle {
            assertEquals("start + finish must both reach onMicTap", 2, micTaps)
            assertEquals("voice note flow must not stop generation", 0, stops)
        }
        composeTestRule.onNodeWithTag("stop_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed()
    }

    @Test
    fun transcribingVoiceNoteWhileStreaming_showsProgressInFlatSlot_andKeepsStopEnabled() {
        setComposer(initiallyTranscribing = true, canInterrupt = true)

        composeTestRule.onNodeWithTag("voice_transcribing_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsNotEnabled().performClick()
        composeTestRule
            .onNodeWithTag("stop_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        composeTestRule.runOnIdle {
            assertEquals("transcription is single-flight", 0, micTaps)
            assertEquals("stop must stay active while transcribing", 1, stops)
        }
    }

    @Test
    fun modelSideOfPill_opensModelPicker_only() {
        setComposer()

        composeTestRule.onNodeWithTag("model_chip").performClick()

        composeTestRule.onNodeWithText("REASONING").assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertEquals("model side must open the picker", 1, modelTaps)
            assertEquals("model side must not change reasoning", null, selectedLevel)
        }
    }

    @Test
    fun reasoningSideOfPill_opensMenu_andSelectsLevel() {
        setComposer(reasoningLevel = "medium")

        composeTestRule.onNodeWithTag("reasoning_chip").performClick()
        composeTestRule.onNodeWithText("REASONING").assertIsDisplayed()
        composeTestRule.onNodeWithText("High").performClick()

        composeTestRule.onNodeWithText("REASONING").assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertEquals("reasoning menu must report the picked level", "high", selectedLevel)
            assertEquals("reasoning side must not open the model picker", 0, modelTaps)
        }
    }

    /** The model text scrolls, so its own bounds include the part hidden behind the level half. */
    private fun assertVisibleModelWidthIsAtLeast(expected: Dp) {
        val modelLeft = composeTestRule.onNodeWithTag("model_chip").getUnclippedBoundsInRoot().left
        val levelLeft = composeTestRule.onNodeWithTag("reasoning_chip").getUnclippedBoundsInRoot().left
        val visible = levelLeft - modelLeft
        check(visible >= expected) { "visible model width is $visible, expected at least $expected" }
    }

    @Test
    fun fastModeWithDefaultLevel_showsLevelAndKeepsModelReadable() {
        setComposer(
            reasoningLevel = null,
            fastMode = true,
            composerWidth = 376.dp,
            showLiveCallButton = true,
            model = LONG_MODEL,
        )

        assertVisibleModelWidthIsAtLeast(71.dp)
        composeTestRule.onNodeWithText("Default").assertIsDisplayed()
    }

    @Test
    fun fastModeWithLongLevel_keepsModelReadable() {
        setComposer(
            reasoningLevel = "a-very-long-gateway-level",
            fastMode = true,
            composerWidth = 376.dp,
            showLiveCallButton = true,
            model = LONG_MODEL,
        )

        assertVisibleModelWidthIsAtLeast(71.dp)
        composeTestRule.onNodeWithTag("reasoning_chip").assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun longModelName_remainsScrollableAndDoesNotTriggerPicker() {
        val longModel = "openrouter/some-extremely-long-model-name-preview-2026-with-extra-characters"
        setComposer(model = longModel, composerWidth = 280.dp, showModelProvider = true)

        composeTestRule.onNodeWithTag("reasoning_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed()
        val modelText = composeTestRule.onNodeWithText(longModel)
        val leftBefore = modelText.getUnclippedBoundsInRoot().left

        composeTestRule.onNodeWithTag("model_chip").performTouchInput { swipeLeft() }
        val leftAfter = modelText.getUnclippedBoundsInRoot().left

        composeTestRule.runOnIdle {
            assertEquals("swiping the model must not open the picker", 0, modelTaps)
        }
        check(leftAfter < leftBefore) { "model text did not move after horizontal swipe" }
        composeTestRule.onNodeWithTag("reasoning_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed()
    }

    @Test
    fun shortModelName_wideComposerKeepsPillCompact() {
        setComposer(composerWidth = 420.dp)

        val toolbarBounds =
            composeTestRule
                .onNodeWithTag("composer_toolbar", useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
        val toolbarWidth = toolbarBounds.right - toolbarBounds.left
        val modelChip = composeTestRule.onNodeWithTag("model_chip").getUnclippedBoundsInRoot()
        val reasoningChip = composeTestRule.onNodeWithTag("reasoning_chip").getUnclippedBoundsInRoot()
        val actionButton = composeTestRule.onNodeWithTag("mic_button").getUnclippedBoundsInRoot()
        val pillWidth = maxOf(modelChip.right, reasoningChip.right) - minOf(modelChip.left, reasoningChip.left)

        check(pillWidth < toolbarWidth * 0.8f) {
            "short model pill should remain content-sized, width=$pillWidth toolbar=$toolbarWidth"
        }
        check(actionButton.right > toolbarBounds.right - 32.dp) {
            "trailing action should stay near the toolbar edge, " +
                "right=${actionButton.right} toolbarRight=${toolbarBounds.right}"
        }
    }

    @Test
    fun changingModel_resetsScrolledLabelToTheStart() {
        val firstModel = "openrouter/some-extremely-long-model-name-preview-2026-with-extra-characters"
        val secondModel = "anthropic/another-extremely-long-model-name-preview-2026-with-extra-characters"
        setComposer(model = firstModel, modelAfterTap = secondModel, composerWidth = 280.dp, showModelProvider = true)

        val firstText = composeTestRule.onNodeWithText(firstModel)
        val leftBefore = firstText.getUnclippedBoundsInRoot().left
        composeTestRule.onNodeWithTag("model_chip").performTouchInput { swipeLeft() }
        check(firstText.getUnclippedBoundsInRoot().left < leftBefore) {
            "first model text did not move after horizontal swipe"
        }

        composeTestRule.onNodeWithTag("model_chip").performClick()
        val secondText = composeTestRule.onNodeWithText(secondModel)
        val leftAfterModelChange = secondText.getUnclippedBoundsInRoot().left

        check(leftAfterModelChange >= leftBefore - 1.dp) {
            "new model label should reset to its initial left position"
        }
        composeTestRule.onNodeWithTag("reasoning_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed()
        composeTestRule.runOnIdle {
            assertEquals("model selection should still invoke the picker", 1, modelTaps)
        }
    }

    @Test
    fun attachmentButton_togglesHorizontalTray() {
        setComposer()

        openAttachmentTray()
        composeTestRule.onNodeWithText("Camera").assertIsDisplayed()
        composeTestRule.onNodeWithText("Photos").assertIsDisplayed()
        composeTestRule.onNodeWithText("File").assertIsDisplayed()

        closeAttachmentTray()
    }

    @Test
    fun attachmentTray_shrinksWithinConstrainedWidth() {
        setComposer(composerWidth = 180.dp)

        openAttachmentTray()
        composeTestRule.onNodeWithText("Camera").assertIsDisplayed()
        composeTestRule.onNodeWithText("Photos").assertIsDisplayed()
        composeTestRule.onNodeWithText("File").assertIsDisplayed()
    }

    @Test
    fun attachmentTray_rtlKeepsActionsAccessible() {
        setComposer(layoutDirection = LayoutDirection.Rtl)

        openAttachmentTray()
        composeTestRule.onNodeWithText("Camera").assertIsDisplayed()
        composeTestRule.onNodeWithText("Photos").assertIsDisplayed()
        composeTestRule.onNodeWithText("File").assertIsDisplayed()
    }

    @Test
    fun attachmentTray_actionsDispatchAndCloseTray() {
        setComposer()

        openAttachmentTray()
        composeTestRule.onNodeWithTag("attachment_action_camera").performClick()
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.runOnIdle {
            assertEquals("Camera must dispatch its callback", 1, cameraTaps)
            assertEquals("Camera must not dispatch Photos", 0, photosTaps)
            assertEquals("Camera must not dispatch File", 0, fileTaps)
        }
        composeTestRule.onNodeWithTag("attachment_tray").assertDoesNotExist()

        openAttachmentTray()
        composeTestRule.onNodeWithTag("attachment_action_photos").performClick()
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.runOnIdle { assertEquals("Photos must dispatch its callback", 1, photosTaps) }
        composeTestRule.onNodeWithTag("attachment_tray").assertDoesNotExist()

        openAttachmentTray()
        composeTestRule.onNodeWithTag("attachment_action_file").performClick()
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.runOnIdle { assertEquals("File must dispatch its callback", 1, fileTaps) }
        composeTestRule.onNodeWithTag("attachment_tray").assertDoesNotExist()
    }

    @Test
    fun attachmentTray_dismissesOnActivityBack() {
        setComposer()

        openAttachmentTray()
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.mainClock.advanceTimeBy(300)

        composeTestRule.onNodeWithTag("attachment_tray").assertDoesNotExist()
    }

    @Test
    fun defaultComposer_showsOnlyModelNameWithoutProvider() {
        setComposer(model = "openai/gpt-5.5", showModelProvider = false)

        composeTestRule.onNodeWithText("gpt-5.5").assertIsDisplayed()
        composeTestRule.onNodeWithText("openai/gpt-5.5").assertDoesNotExist()
    }

    @Test
    fun enabledComposer_showsProviderAndModelName() {
        setComposer(model = "openai/gpt-5.5", showModelProvider = true)

        composeTestRule.onNodeWithText("openai/gpt-5.5").assertIsDisplayed()
        composeTestRule.onNodeWithText("gpt-5.5").assertDoesNotExist()
    }

    @Test
    fun defaultComposer_showsOnlyFinalModelSegmentForNestedProvider() {
        setComposer(model = "openrouter/openai/gpt-5", showModelProvider = false)

        composeTestRule.onNodeWithText("gpt-5").assertIsDisplayed()
        composeTestRule.onNodeWithText("openai/gpt-5").assertDoesNotExist()
        composeTestRule.onNodeWithText("openrouter/openai/gpt-5").assertDoesNotExist()
    }
}
