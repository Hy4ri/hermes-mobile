package com.m57.hermescontrol.ui.chat

import android.content.pm.PackageManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.VoiceLiveStatusResponse
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.ui.chat.fullbleed.TranscriptUiState
import com.m57.hermescontrol.ui.common.HermesUpdateController
import com.m57.hermescontrol.ui.pet.PetState
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Compose UI tests for ChatScreen composable (TEST-09, issue #292).
 *
 * Validates that the chat screen renders correctly, its send button is
 * displayed, and the input field accepts text.
 */
@RunWith(AndroidJUnit4::class)
@MediumTest
class ChatScreenTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        // Suppress the POST_NOTIFICATIONS runtime permission dialog that
        // the ChatScreen's LaunchedEffect(Unit) would otherwise trigger.
        // On the emulator this dialog pauses the activity and disposes the
        // compose hierarchy, making subsequent node lookups fail.
        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(any(), any())
        } returns PackageManager.PERMISSION_GRANTED
    }

    @Test
    fun chatScreen_renders_and_acceptsInput() {
        // Default ChatUiState has connectionStatus=DISCONNECTED which
        // disables the input field and hides the send button.  Override
        // so the interactive controls are active.
        val uiState =
            ChatUiState(
                connectionStatus = ConnectionStatus.CONNECTED,
            )
        val mockViewModel = mockk<ChatViewModel>(relaxed = true)
        every { mockViewModel.uiState } returns MutableStateFlow(uiState).asStateFlow()
        every { mockViewModel.streamingState } returns MutableStateFlow(StreamingState()).asStateFlow()
        every { mockViewModel.timelineState } returns MutableStateFlow(ChatTimelineState()).asStateFlow()
        every { mockViewModel.reloginState } returns MutableStateFlow(ReloginUiState()).asStateFlow()
        every { mockViewModel.transcriptState } returns
            MutableStateFlow(
                TranscriptUiState.resolve(uiState, ChatTimelineState(), StreamingState(), null, null),
            ).asStateFlow()
        every { mockViewModel.connectionOperationState } returns
            MutableStateFlow(ConnectionOperationUiState()).asStateFlow()
        every { mockViewModel.sessionControlState } returns
            MutableStateFlow(SessionControlUiState()).asStateFlow()
        // ActionProgressDialog collects the controller's StateFlow — a relaxed
        // mock proxy would crash the cast inside collectAsStateWithLifecycle.
        // A real controller (never started here) stays invisible.
        every { mockViewModel.serverUpdate } returns
            HermesUpdateController(scope = CoroutineScope(Dispatchers.Main))
        every { mockViewModel.petState } returns MutableStateFlow(PetState.IDLE).asStateFlow()
        every { mockViewModel.petUnread } returns MutableStateFlow(false).asStateFlow()
        every { mockViewModel.voiceLiveStatus } returns MutableStateFlow<VoiceLiveStatusResponse?>(null).asStateFlow()
        every { mockViewModel.voiceLiveStatusSettled } returns MutableStateFlow(false).asStateFlow()
        every { mockViewModel.voiceLiveState } returns MutableStateFlow(VoiceLiveUiState()).asStateFlow()
        every { mockViewModel.autoSpeakEvents } returns emptyFlow()

        composeTestRule.setContent {
            ChatScreen(
                onOpenDrawer = {},
                sessionId = null,
                viewModel = mockViewModel,
            )
        }

        // Verify the mic button is displayed initially and send button is not
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("send_button").assertDoesNotExist()

        // Verify entering text shows send button in input row
        // Mic stays visible in toolbar row (new two-row layout)
        composeTestRule.onNodeWithTag("chat_input").performTextInput("Hello Hermes")
        composeTestRule.onNodeWithTag("send_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed()
    }

    @Test
    fun chatScreen_sendButtonShownForAttachmentWithEmptyInput() {
        // Issue #956: an attachment queued with an EMPTY input must still show
        // the send button — the old AnimatedContent gate required non-blank
        // text even though ChatInputPolicy.canSend already allowed
        // attachment-only sends.
        val uiState =
            ChatUiState(
                connectionStatus = ConnectionStatus.CONNECTED,
                pendingAttachments =
                    listOf(
                        Attachment(
                            uri = "content://test/photo.jpg",
                            name = "photo.jpg",
                            mimeType = "image/jpeg",
                        ),
                    ),
            )
        val mockViewModel = mockk<ChatViewModel>(relaxed = true)
        every { mockViewModel.uiState } returns MutableStateFlow(uiState).asStateFlow()
        every { mockViewModel.streamingState } returns MutableStateFlow(StreamingState()).asStateFlow()
        every { mockViewModel.timelineState } returns MutableStateFlow(ChatTimelineState()).asStateFlow()
        every { mockViewModel.reloginState } returns MutableStateFlow(ReloginUiState()).asStateFlow()
        every { mockViewModel.transcriptState } returns
            MutableStateFlow(
                TranscriptUiState.resolve(uiState, ChatTimelineState(), StreamingState(), null, null),
            ).asStateFlow()
        every { mockViewModel.connectionOperationState } returns
            MutableStateFlow(ConnectionOperationUiState()).asStateFlow()
        every { mockViewModel.sessionControlState } returns
            MutableStateFlow(SessionControlUiState()).asStateFlow()
        every { mockViewModel.serverUpdate } returns
            HermesUpdateController(scope = CoroutineScope(Dispatchers.Main))
        every { mockViewModel.petState } returns MutableStateFlow(PetState.IDLE).asStateFlow()
        every { mockViewModel.petUnread } returns MutableStateFlow(false).asStateFlow()
        every { mockViewModel.voiceLiveStatus } returns MutableStateFlow<VoiceLiveStatusResponse?>(null).asStateFlow()
        every { mockViewModel.voiceLiveStatusSettled } returns MutableStateFlow(false).asStateFlow()
        every { mockViewModel.voiceLiveState } returns MutableStateFlow(VoiceLiveUiState()).asStateFlow()
        every { mockViewModel.autoSpeakEvents } returns emptyFlow()

        composeTestRule.setContent {
            ChatScreen(
                onOpenDrawer = {},
                sessionId = null,
                viewModel = mockViewModel,
            )
        }

        composeTestRule.onNodeWithTag("chat_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("send_button").assertIsDisplayed()
    }

    @Test
    fun chatScreen_acceptedSendHidesKeyboardAndClearsFocus() {
        val keyboard = FakeKeyboardController()
        val mockViewModel = chatViewModel(sendResult = true)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                ChatScreen(
                    onOpenDrawer = {},
                    sessionId = null,
                    viewModel = mockViewModel,
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_input").performClick()
        composeTestRule.onNodeWithTag("chat_input").performTextInput("Hello Hermes")
        composeTestRule.onNodeWithTag("chat_input").assertIsFocused()
        composeTestRule.onNodeWithTag("send_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input").assertIsNotFocused()
        assertTrue("accepted send must hide the keyboard", keyboard.hideCount > 0)
    }

    @Test
    fun chatScreen_rejectedSendKeepsFocusAndKeyboardOpen() {
        val keyboard = FakeKeyboardController()
        val mockViewModel = chatViewModel(sendResult = false)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                ChatScreen(
                    onOpenDrawer = {},
                    sessionId = null,
                    viewModel = mockViewModel,
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_input").performClick()
        composeTestRule.onNodeWithTag("chat_input").performTextInput("Hello Hermes")
        composeTestRule.onNodeWithTag("chat_input").assertIsFocused()
        composeTestRule.onNodeWithTag("send_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_input").assertIsFocused()
        assertEquals("rejected send must keep the keyboard open", 0, keyboard.hideCount)
    }

    private fun chatViewModel(sendResult: Boolean): ChatViewModel {
        val uiState =
            ChatUiState(
                connectionStatus = ConnectionStatus.CONNECTED,
                isSessionReady = true,
            )
        val mockViewModel = mockk<ChatViewModel>(relaxed = true)
        every { mockViewModel.uiState } returns MutableStateFlow(uiState).asStateFlow()
        every { mockViewModel.streamingState } returns MutableStateFlow(StreamingState()).asStateFlow()
        every { mockViewModel.timelineState } returns MutableStateFlow(ChatTimelineState()).asStateFlow()
        every { mockViewModel.reloginState } returns MutableStateFlow(ReloginUiState()).asStateFlow()
        every { mockViewModel.transcriptState } returns
            MutableStateFlow(
                TranscriptUiState.resolve(uiState, ChatTimelineState(), StreamingState(), null, null),
            ).asStateFlow()
        every { mockViewModel.connectionOperationState } returns
            MutableStateFlow(ConnectionOperationUiState()).asStateFlow()
        every { mockViewModel.sessionControlState } returns
            MutableStateFlow(SessionControlUiState()).asStateFlow()
        every { mockViewModel.serverUpdate } returns
            HermesUpdateController(scope = CoroutineScope(Dispatchers.Main))
        every { mockViewModel.petState } returns MutableStateFlow(PetState.IDLE).asStateFlow()
        every { mockViewModel.petUnread } returns MutableStateFlow(false).asStateFlow()
        every { mockViewModel.voiceLiveStatus } returns MutableStateFlow<VoiceLiveStatusResponse?>(null).asStateFlow()
        every { mockViewModel.voiceLiveStatusSettled } returns MutableStateFlow(false).asStateFlow()
        every { mockViewModel.voiceLiveState } returns MutableStateFlow(VoiceLiveUiState()).asStateFlow()
        every { mockViewModel.autoSpeakEvents } returns emptyFlow()
        every { mockViewModel.sendMessage(any()) } returns sendResult
        return mockViewModel
    }

    private class FakeKeyboardController : SoftwareKeyboardController {
        var hideCount = 0
            private set

        override fun show() = Unit

        override fun hide() {
            hideCount++
        }
    }
}
