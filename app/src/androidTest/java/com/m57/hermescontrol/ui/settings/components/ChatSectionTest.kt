package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.VoiceNoteMaxDuration
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class ChatSectionTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun voiceNoteMaxDurationSelectorRoutesSelection() {
        var chosen: VoiceNoteMaxDuration? = null
        composeTestRule.setContent {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ChatSection(
                    typingEffectEnabled = false,
                    onTypingEffectEnabledChange = {},
                    typingEffectDelayMs = 30,
                    onTypingEffectDelayMsChange = {},
                    voiceNoteMaxDuration = VoiceNoteMaxDuration.TWO_MINUTES,
                    onVoiceNoteMaxDurationChange = { chosen = it },
                )
            }
        }
        composeTestRule.onNodeWithTag("voice_note_max_duration_selector").performScrollTo()
        val tenMinLabel =
            InstrumentationRegistry.getInstrumentation().targetContext.getString(
                R.string.settings_voice_note_max_duration_ten_minutes,
            )
        composeTestRule.onNodeWithText(tenMinLabel).performClick()
        assertEquals(VoiceNoteMaxDuration.TEN_MINUTES, chosen)
    }

    @Test
    fun voiceNoteMaxDurationSelectorHiddenWhenOnDevice() {
        composeTestRule.setContent {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ChatSection(
                    typingEffectEnabled = false,
                    onTypingEffectEnabledChange = {},
                    typingEffectDelayMs = 30,
                    onTypingEffectDelayMsChange = {},
                    voiceInputMode = VoiceInputMode.ON_DEVICE,
                    voiceNoteMaxDuration = VoiceNoteMaxDuration.TWO_MINUTES,
                )
            }
        }
        composeTestRule.onNodeWithTag("voice_note_max_duration_selector").assertDoesNotExist()
    }

    @Test
    fun busySendDefaultDropdownRoutesSelection() {
        var chosen: BusySendMode? = null
        composeTestRule.setContent {
            ChatSection(
                typingEffectEnabled = false,
                onTypingEffectEnabledChange = {},
                typingEffectDelayMs = 30,
                onTypingEffectDelayMsChange = {},
                busySendMode = BusySendMode.CORRECT,
                onBusySendModeChange = { chosen = it },
            )
        }
        composeTestRule.onNodeWithTag("busy_send_default").performClick()
        val queueLabel = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.chat_busy_queue)
        composeTestRule.onNodeWithText(queueLabel).performClick()
        assertEquals(BusySendMode.QUEUE, chosen)
    }

    @Test
    fun messageStatsMasterOff_keepsChildrenVisibleCheckedAndDisabled() {
        composeTestRule.setContent {
            ChatSection(
                typingEffectEnabled = false,
                onTypingEffectEnabledChange = {},
                typingEffectDelayMs = 30,
                onTypingEffectDelayMsChange = {},
                messageStatsEnabled = false,
                showUserMessageTokens = true,
                showAssistantMessageTokens = true,
                showTokensPerSecond = true,
            )
        }

        composeTestRule.onNodeWithTag("settings_message_stats").assertIsOff().assertIsEnabled()
        composeTestRule.onNodeWithTag("settings_user_message_tokens").assertIsOn().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_assistant_message_tokens").assertIsOn().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_tps").assertIsOn().assertIsNotEnabled()
    }

    @Test
    fun messageStatsMasterOn_enablesChildrenAndRoutesCallbacks() {
        var masterChanges = 0
        var userChanges = 0
        var assistantChanges = 0
        var tpsChanges = 0
        composeTestRule.setContent {
            // PR #1254: match the real settings page's scrollable viewport.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ChatSection(
                    typingEffectEnabled = false,
                    onTypingEffectEnabledChange = {},
                    typingEffectDelayMs = 30,
                    onTypingEffectDelayMsChange = {},
                    messageStatsEnabled = true,
                    onMessageStatsEnabledChange = { masterChanges++ },
                    showUserMessageTokens = true,
                    onUserMessageTokensChange = { userChanges++ },
                    showAssistantMessageTokens = true,
                    onAssistantMessageTokensChange = { assistantChanges++ },
                    showTokensPerSecond = true,
                    onTokensPerSecondChange = { tpsChanges++ },
                )
            }
        }

        composeTestRule
            .onNodeWithTag("settings_user_message_tokens")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeTestRule
            .onNodeWithTag(
                "settings_assistant_message_tokens",
            ).performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeTestRule
            .onNodeWithTag("settings_tps")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(0, masterChanges)
        assertEquals(1, userChanges)
        assertEquals(1, assistantChanges)
        assertEquals(1, tpsChanges)

        composeTestRule.onNodeWithTag("settings_message_stats").performScrollTo().performClick()
        assertEquals(1, masterChanges)
        assertEquals(1, userChanges)
        assertEquals(1, assistantChanges)
        assertEquals(1, tpsChanges)
    }

    @Test
    fun pinchToZoom_togglesStateAndRoutesCallback() {
        var toggled: Boolean? = null
        composeTestRule.setContent {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ChatSection(
                    typingEffectEnabled = false,
                    onTypingEffectEnabledChange = {},
                    typingEffectDelayMs = 30,
                    onTypingEffectDelayMsChange = {},
                    chatPinchZoomEnabled = false,
                    onChatPinchZoomEnabledChange = { toggled = it },
                )
            }
        }

        composeTestRule
            .onNodeWithTag("settings_chat_pinch_zoom")
            .performScrollTo()
            .assertIsOff()
            .performClick()
        assertEquals(true, toggled)
    }

    @Test
    fun groupConsecutiveTools_togglesStateAndRoutesCallback() {
        var toggled = false
        composeTestRule.setContent {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ChatSection(
                    typingEffectEnabled = false,
                    onTypingEffectEnabledChange = {},
                    typingEffectDelayMs = 30,
                    onTypingEffectDelayMsChange = {},
                    groupConsecutiveTools = false,
                    onGroupConsecutiveToolsChange = { toggled = it },
                )
            }
        }

        composeTestRule
            .onNodeWithTag("settings_group_consecutive_tools")
            .performScrollTo()
            .assertIsOff()
            .performClick()
        assertEquals(true, toggled)
    }

    @Test
    fun ttsModeAndAutoSpeak_routeCallbacks() {
        var selectedTtsMode: TtsMode? = null
        var autoSpeakToggled: Boolean? = null
        composeTestRule.setContent {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ChatSection(
                    typingEffectEnabled = false,
                    onTypingEffectEnabledChange = {},
                    typingEffectDelayMs = 30,
                    onTypingEffectDelayMsChange = {},
                    ttsMode = TtsMode.GATEWAY,
                    onTtsModeChange = { selectedTtsMode = it },
                    autoSpeakReplies = false,
                    onAutoSpeakRepliesChange = { autoSpeakToggled = it },
                )
            }
        }

        val onDeviceLabel =
            InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.settings_tts_mode_on_device)
        composeTestRule
            .onNode(hasAnyAncestor(hasTestTag("tts_mode_selector")) and hasText(onDeviceLabel))
            .performScrollTo()
            .performClick()
        assertEquals(TtsMode.ON_DEVICE, selectedTtsMode)

        composeTestRule
            .onNodeWithTag("settings_auto_speak_replies")
            .performScrollTo()
            .assertIsOff()
            .performClick()
        assertEquals(true, autoSpeakToggled)
    }
}
