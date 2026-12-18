package com.m57.hermescontrol.ui.chat

import android.content.pm.PackageManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.VoiceLiveStatusResponse
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.theme.MessengerTheme
import com.m57.hermescontrol.ui.chat.fullbleed.TranscriptUiState
import com.m57.hermescontrol.ui.common.HermesUpdateController
import com.m57.hermescontrol.ui.pet.PetState
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.After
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

    @After
    fun tearDown() {
        unmockkStatic(ContextCompat::class)
    }

    @Test
    fun chatScreen_renders_and_acceptsInput() {
        val mockViewModel = chatViewModel(sendResult = true)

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
        composeTestRule.onNodeWithTag("chat_input").performTextInput("Hello Hermes")
        composeTestRule.onNodeWithTag("send_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertDoesNotExist()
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
        every { mockViewModel.searchState } returns ChatSearchState()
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
        every { mockViewModel.serverUpdate } returns
            HermesUpdateController(scope = CoroutineScope(Dispatchers.Main))
        every { mockViewModel.petState } returns MutableStateFlow(PetState.IDLE).asStateFlow()
        every { mockViewModel.petUnread } returns MutableStateFlow(false).asStateFlow()
        every { mockViewModel.voiceLiveStatus } returns MutableStateFlow<VoiceLiveStatusResponse?>(null).asStateFlow()
        every { mockViewModel.voiceLiveState } returns MutableStateFlow(VoiceLiveUiState()).asStateFlow()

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

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("capture") != "true") return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        composeTestRule.mainClock.advanceTimeBy(450)
        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        context.cacheDir.resolve("$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun emptyThreadSuggestionOnlyDrafts() {
        val vm = chatViewModel(true)
        composeTestRule.setContent { MessengerTheme(dark = false) { ChatScreen(viewModel = vm) } }
        capture("welcome")
        composeTestRule.onNodeWithText("Find a flight").performClick()
        composeTestRule.onNodeWithTag("chat_input").assertTextContains("Find a flight", substring = true)
        verify(exactly = 0) { vm.sendMessage(any(), any(), any()) }
    }

    @Test
    fun instructionsOnlyAppendToTheOpenDraft() {
        val vm = chatViewModel(true)
        composeTestRule.setContent { MessengerTheme(dark = false) { ChatScreen(viewModel = vm) } }
        composeTestRule.onNodeWithTag("chat_input").performTextInput("Keep my draft")
        composeTestRule.onNodeWithTag("phone_settings").performClick()
        capture("settings")
        composeTestRule.onNodeWithText("Set up interactive replies").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Add to draft").performScrollTo().performClick()
        val input = composeTestRule.onNodeWithTag("chat_input")
        input.assertTextContains("Keep my draft", substring = true)
        input.assertTextContains("For this conversation, my phone", substring = true)
        verify(exactly = 0) { vm.sendMessage(any(), any(), any()) }
    }

    @Test
    fun screenBlockOpensOnlyTheBuiltInViewerOnTap() {
        val handoff =
            """
            ```hermes-ui
            {"title":"Your reservation","blocks":[{"type":"screen"}]}
            ```
            """.trimIndent()
        val vm = chatViewModel(true, listOf(ChatMessage(role = MessageRole.ASSISTANT, content = handoff)))
        composeTestRule.setContent { MessengerTheme { ChatScreen(viewModel = vm) } }
        composeTestRule.onNodeWithText("Take over").assertDoesNotExist()
        composeTestRule.onNodeWithText("View Hermes’s screen").performClick()
        composeTestRule.onNodeWithText("Try again").assertIsDisplayed()
        verify(exactly = 0) { vm.sendMessage(any(), any(), any()) }
    }

    @Test
    fun tappingASearchResultClosesSearch() {
        val messages =
            listOf(
                ChatMessage(
                    id = "u1",
                    role = MessageRole.USER,
                    content = "Tell Priya yes for Saturday lunch, 1 pm works.",
                ),
                ChatMessage(
                    id = "a1",
                    role = MessageRole.ASSISTANT,
                    content = "Here’s the reply to Priya. I’ll send it once you say so.",
                ),
            )
        val search = ChatSearchState()
        val result = ChatSearchController().findMatches(messages, "priya")
        search.isActive = true
        search.query = "priya"
        search.matchIndices = result.matches.map { it.messageIndex }
        search.matchOffsets = result.matches.map { it.contentOffset }
        search.matchTargets = result.matches.map { it.target }
        search.matchedIds = result.matches.map { messages[it.messageIndex].id }.toSet()
        search.matchTotal = result.totalMatches
        search.currentIndex = 0
        val vm = chatViewModel(true, messages)
        every { vm.searchState } returns search
        composeTestRule.setContent { MessengerTheme(dark = false) { ChatScreen(viewModel = vm) } }
        capture("search")
        composeTestRule.onAllNodesWithTag("search_result")[1].performClick()
        verify(exactly = 1) { vm.clearSearch() }
    }

    @Test
    fun interactiveFlightReplyRequiresAnExplicitSend() {
        val flights =
            """
            Two nonstop flights get you there in time.
            ```hermes-ui
            {"title":"Mumbai to Delhi","blocks":[
              {"type":"fact","label":"Departure","value":"Friday, 18 Dec"},
              {"type":"choice","label":"Flight","options":["07:10 · IndiGo · ₹5,420","09:20 · Air India · ₹6,180"]},
              {"type":"details","label":"Baggage and changes","text":"15 kg checked. Changes cost ₹2,500."},
              {"type":"field","label":"Notes"}
            ]}
            ```
            """.trimIndent()
        val messages =
            listOf(
                ChatMessage(role = MessageRole.USER, content = "Can you get me to Delhi before noon on Friday?"),
                ChatMessage(role = MessageRole.ASSISTANT, content = flights),
            )
        val vm = chatViewModel(true, messages)
        composeTestRule.setContent { MessengerTheme(dark = false) { ChatScreen(viewModel = vm) } }
        composeTestRule.onNodeWithText("07:10 · IndiGo · ₹5,420").performClick()
        capture("flight")
        composeTestRule.onNodeWithText("Baggage and changes").performClick()
        composeTestRule.onNodeWithText("15 kg checked. Changes cost ₹2,500.").assertExists()
        composeTestRule.onNodeWithText("Add to draft").performScrollTo().performClick()
        composeTestRule
            .onNodeWithTag(
                "chat_input",
            ).assertTextContains("Flight: 07:10 · IndiGo · ₹5,420", substring = true)
        verify(exactly = 0) { vm.sendMessage(any(), any(), any()) }
    }

    @Test
    fun approvalAlwaysShowsTheUnderlyingActionAndUsesTheRealRequest() {
        val preview =
            """
            ```hermes-ui
            {"title":"Reply to Maya","blocks":[
              {"type":"fact","label":"To","value":"maya@example.org"},
              {"type":"fact","label":"Subject","value":"Re: Lunch on Friday"},
              {"type":"text","text":"Hi Maya, Friday works for me. Shall we meet at 1 near the office?"}
            ]}
            ```
            """.trimIndent()
        val messages =
            listOf(
                ChatMessage(role = MessageRole.USER, content = "What did Maya say about Friday?"),
                ChatMessage(
                    role = MessageRole.ASSISTANT,
                    content = "She’s free for lunch and asked if 1 works for you.",
                ),
                ChatMessage(role = MessageRole.USER, content = "Yes, let’s meet near the office."),
                ChatMessage(
                    role = MessageRole.SYSTEM,
                    content = "Review",
                    approvalInfo = ApprovalInfo("mail send --draft 42", preview, null, requestId = "r42"),
                ),
            )
        val vm = chatViewModel(true, messages)
        composeTestRule.setContent { MessengerTheme(dark = true) { ChatScreen(viewModel = vm) } }
        composeTestRule.onNodeWithText("mail send --draft 42").assertIsDisplayed()
        capture("approval")
        composeTestRule.onNodeWithTag("deny_button").performClick()
        verify(exactly = 1) { vm.respondToApproval("deny", "r42", null) }
    }

    private fun chatViewModel(
        sendResult: Boolean,
        messages: List<ChatMessage> = emptyList(),
    ): ChatViewModel {
        val uiState =
            ChatUiState(
                messages = messages,
                connectionStatus = ConnectionStatus.CONNECTED,
                isSessionReady = true,
            )
        val mockViewModel = mockk<ChatViewModel>(relaxed = true)
        every { mockViewModel.searchState } returns ChatSearchState()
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
        every { mockViewModel.serverUpdate } returns
            HermesUpdateController(scope = CoroutineScope(Dispatchers.Main))
        every { mockViewModel.petState } returns MutableStateFlow(PetState.IDLE).asStateFlow()
        every { mockViewModel.petUnread } returns MutableStateFlow(false).asStateFlow()
        every { mockViewModel.voiceLiveStatus } returns MutableStateFlow<VoiceLiveStatusResponse?>(null).asStateFlow()
        every { mockViewModel.voiceLiveState } returns MutableStateFlow(VoiceLiveUiState()).asStateFlow()
        every { mockViewModel.sendMessage(any(), interpretCommands = false) } returns sendResult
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
