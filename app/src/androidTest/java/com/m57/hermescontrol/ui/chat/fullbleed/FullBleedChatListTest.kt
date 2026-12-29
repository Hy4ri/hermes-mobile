package com.m57.hermescontrol.ui.chat.fullbleed

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.ChatSearchState
import com.m57.hermescontrol.ui.chat.ChatTimelineState
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.SearchTarget
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.ui.chat.ToolStatus
import com.m57.hermescontrol.ui.chat.components.ChatScrollController
import com.m57.hermescontrol.ui.chat.components.rememberChatScrollController
import com.m57.hermescontrol.ui.chat.components.rememberChatTimelineListState
import com.m57.hermescontrol.ui.chat.components.tailContentKey
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Compose UI tests for the full-bleed chat renderer (issue #866).
 *
 * Validates the parallel renderer's hierarchy contract:
 * - user messages KEEP the bubble (universal anchor)
 * - assistant prose renders full-bleed (no bubble), one turn header per turn
 * - tool rows render as distinct compact rows, NOT full-bleed prose
 * - streaming + clarify still render
 */
@RunWith(AndroidJUnit4::class)
@MediumTest
class FullBleedChatListTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun msg(
        id: String,
        role: MessageRole,
        content: String = "content-$id",
        toolStatus: ToolStatus? = null,
        isStreaming: Boolean = false,
        tokenCount: Int? = null,
        tps: Double? = null,
    ) = ChatMessage(
        id = id,
        role = role,
        content = content,
        toolStatus = toolStatus,
        isStreaming = isStreaming,
        tokenCount = tokenCount,
        tps = tps,
    )

    private fun render(
        messages: List<ChatMessage>,
        streamingMessage: ChatMessage? = null,
        streamingState: StreamingState = StreamingState(streamingMessage = streamingMessage),
        isAgentTyping: Boolean = streamingMessage?.isStreaming == true,
        clarify: Boolean = false,
        messageStatsEnabled: Boolean = false,
        showUserMessageTokens: Boolean = true,
        showAssistantMessageTokens: Boolean = true,
        showTokensPerSecond: Boolean = true,
        searchState: ChatSearchState = ChatSearchState(),
        onController: (ChatScrollController) -> Unit = {},
    ) {
        composeTestRule.setContent {
            val listState = remember { LazyListState() }
            // Frame-clocked scope, matching ChatScreen: animated scrolls need a MonotonicFrameClock.
            val scrollController = rememberChatScrollController(listState, rememberCoroutineScope())
            SideEffect { onController(scrollController) }
            FullBleedChatList(
                transcript =
                    TranscriptUiState.resolve(
                        chat =
                            ChatUiState(
                                messages = messages,
                                isAgentTyping = isAgentTyping,
                                typingEffectEnabled = false,
                                typingEffectDelayMs = 30,
                                messageStatsEnabled = messageStatsEnabled,
                                showUserMessageTokens = showUserMessageTokens,
                                showAssistantMessageTokens = showAssistantMessageTokens,
                                showTokensPerSecond = showTokensPerSecond,
                                clarifyRequest =
                                    if (clarify) {
                                        com.m57.hermescontrol.ui.chat.ClarifyUi(
                                            text = "pick",
                                            options = listOf("a"),
                                        )
                                    } else {
                                        null
                                    },
                            ),
                        timeline = ChatTimelineState(),
                        streaming = streamingState,
                        savingAttachmentPath = null,
                        speakingMessageId = null,
                    ),
                actions = testTranscriptActions(),
                searchState = searchState,
                listState = listState,
                scrollController = scrollController,
            )
        }
    }

    @Test
    fun upwardUserGesture_pausesBottomFollow() {
        lateinit var scrollController: ChatScrollController
        render(
            messages = List(40) { index -> msg("u$index", MessageRole.USER) },
            onController = { scrollController = it },
        )
        composeTestRule.runOnIdle { scrollController.jumpToBottom() }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().performTouchInput { swipeDown() }
        composeTestRule.runOnIdle { assertFalse(scrollController.isFollowingBottom) }
    }

    @Test
    fun searchNavigatesToToolRowBeyondInitialViewport() {
        val search =
            ChatSearchState().apply {
                isActive = true
                query = "terminal"
                matchIndices = listOf(30)
                matchOffsets = listOf(0)
                matchTargets = listOf(SearchTarget.TOOL)
                currentIndex = 0
                matchedIds = setOf("tool")
                currentMatchId = "tool"
            }
        render(
            messages =
                List(30) { index -> msg("user-$index", MessageRole.USER) } +
                    ChatMessage("tool", MessageRole.TOOL, "opaque", toolName = "terminal"),
            searchState = search,
        )

        composeTestRule.onNodeWithTag("fullbleed_tool_row").assertIsDisplayed()
        composeTestRule.onNodeWithText("terminal").assertIsDisplayed()
    }

    @Test
    fun userMessages_keepBubble_agentProse_isFullBleed() {
        render(
            listOf(
                msg("u1", MessageRole.USER),
                msg("a1", MessageRole.ASSISTANT),
            ),
        )
        composeTestRule.onNodeWithTag("chat_bubble_user").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fullbleed_agent_message").assertIsDisplayed()
    }

    @Test
    fun agentProse_hasNoBubbleContainer() {
        render(listOf(msg("a1", MessageRole.ASSISTANT)))
        composeTestRule.onNodeWithTag("chat_bubble_assistant").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_agent_message").assertIsDisplayed()
    }

    @Test
    fun toolRows_renderCompact_notFullBleed() {
        render(
            listOf(
                msg("a1", MessageRole.ASSISTANT),
                msg("t1", MessageRole.TOOL, toolStatus = ToolStatus.COMPLETED),
            ),
        )
        composeTestRule.onNodeWithTag("fullbleed_tool_row").assertIsDisplayed()
        // exactly one full-bleed message (the prose), not the tool row
        composeTestRule.onAllNodesWithTag("fullbleed_agent_message").assertCountEquals(1)
    }

    @Test
    fun assistantHeader_isRemovedFromEveryAgentTurn() {
        render(
            listOf(
                msg("a1", MessageRole.ASSISTANT),
                msg("t1", MessageRole.TOOL, toolStatus = ToolStatus.COMPLETED),
                msg("a2", MessageRole.ASSISTANT),
                msg("u2", MessageRole.USER),
                msg("a3", MessageRole.ASSISTANT),
            ),
        )
        composeTestRule.onAllNodesWithTag("fullbleed_agent_header").assertCountEquals(0)
        composeTestRule.onNodeWithTag("fullbleed_finish_time").assertDoesNotExist()
    }

    @Test
    fun messageStats_masterOff_hidesAllMetadata() {
        render(
            messages =
                listOf(
                    msg("u1", MessageRole.USER, tokenCount = 123),
                    msg("a1", MessageRole.ASSISTANT, tokenCount = 456, tps = 42.5),
                ),
        )
        composeTestRule.onNodeWithTag("bubble_token_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_token_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_tps").assertDoesNotExist()
    }

    @Test
    fun messageStats_userTokensOnly_showsOnlyUserTokens() {
        render(
            messages =
                listOf(
                    msg("u1", MessageRole.USER, tokenCount = 123),
                    msg("a1", MessageRole.ASSISTANT, tokenCount = 456, tps = 42.5),
                ),
            messageStatsEnabled = true,
            showAssistantMessageTokens = false,
            showTokensPerSecond = false,
        )
        composeTestRule.onNodeWithTag("bubble_token_count").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fullbleed_token_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_tps").assertDoesNotExist()
    }

    @Test
    fun messageStats_assistantTokensOnly_showsOnlyAssistantTokens() {
        render(
            messages =
                listOf(
                    msg("u1", MessageRole.USER, tokenCount = 123),
                    msg("a1", MessageRole.ASSISTANT, tokenCount = 456, tps = 42.5),
                ),
            messageStatsEnabled = true,
            showUserMessageTokens = false,
            showTokensPerSecond = false,
        )
        composeTestRule.onNodeWithTag("bubble_token_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_token_count").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fullbleed_tps").assertDoesNotExist()
    }

    @Test
    fun messageStats_tpsOnly_showsOnlyAssistantTps() {
        render(
            messages =
                listOf(
                    msg("u1", MessageRole.USER, tokenCount = 123),
                    msg("a1", MessageRole.ASSISTANT, tokenCount = 456, tps = 42.5),
                ),
            messageStatsEnabled = true,
            showUserMessageTokens = false,
            showAssistantMessageTokens = false,
        )
        composeTestRule.onNodeWithTag("bubble_token_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_token_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_tps").assertIsDisplayed()
    }

    @Test
    fun messageStats_allEnabled_showsUserTokensAssistantTokensAndTps() {
        render(
            messages =
                listOf(
                    msg("u1", MessageRole.USER, tokenCount = 123),
                    msg("a1", MessageRole.ASSISTANT, tokenCount = 456, tps = 42.5),
                ),
            messageStatsEnabled = true,
        )
        composeTestRule.onNodeWithTag("bubble_token_count").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fullbleed_token_count").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fullbleed_tps").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("fullbleed_agent_header").assertCountEquals(0)
        composeTestRule.onNodeWithTag("fullbleed_finish_time").assertDoesNotExist()
    }

    @Test
    fun messageStats_nullAndZeroValues_areHidden() {
        render(
            messages =
                listOf(
                    msg("u1", MessageRole.USER, tokenCount = 0),
                    msg("a1", MessageRole.ASSISTANT, tokenCount = 0, tps = 0.0),
                ),
            messageStatsEnabled = true,
        )
        composeTestRule.onNodeWithTag("bubble_token_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_token_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_tps").assertDoesNotExist()
    }

    @Test
    fun messageStats_streamingAssistant_hidesFinalMetadata() {
        render(
            messages = listOf(msg("u1", MessageRole.USER)),
            streamingMessage =
                msg(
                    "s1",
                    MessageRole.ASSISTANT,
                    content = "",
                    isStreaming = true,
                    tokenCount = 456,
                    tps = 42.5,
                ),
            isAgentTyping = true,
            messageStatsEnabled = true,
        )
        composeTestRule.onNodeWithTag("fullbleed_token_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fullbleed_tps").assertDoesNotExist()
        composeTestRule.onNodeWithTag("typing_indicator").assertIsDisplayed()
    }

    @Test
    fun assistantStats_wrapInsideConstrainedWidth() {
        composeTestRule.setContent {
            Box(
                modifier = Modifier.width(220.dp).testTag("stats_host"),
            ) {
                FullBleedAgentMessage(
                    message = msg("a1", MessageRole.ASSISTANT, tokenCount = 123456789, tps = 9876.5),
                    messageStatsEnabled = true,
                )
            }
        }
        composeTestRule.waitForIdle()
        val host = composeTestRule.onNodeWithTag("stats_host").getUnclippedBoundsInRoot()
        val token = composeTestRule.onNodeWithTag("fullbleed_token_count").getUnclippedBoundsInRoot()
        val tps = composeTestRule.onNodeWithTag("fullbleed_tps").getUnclippedBoundsInRoot()
        assert(token.left >= host.left)
        assert(token.right <= host.right)
        assert(tps.left >= host.left)
        assert(tps.right <= host.right)
    }

    @Test
    fun streaming_and_clarify_stillRender() {
        render(
            messages = listOf(msg("u1", MessageRole.USER)),
            streamingMessage = msg("s1", MessageRole.ASSISTANT, content = "streaming", isStreaming = true),
            clarify = true,
        )
        composeTestRule.onNodeWithTag("fullbleed_agent_message").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clarify_bubble").assertIsDisplayed()
    }

    @Test
    fun coldOpenWithReasoningAndViewportShrink_keepsFinalAnswerVisible() {
        var messages by mutableStateOf<List<ChatMessage>>(emptyList())
        var showBottomChrome by mutableStateOf(false)
        val longCronPrompt =
            "[IMPORTANT: You are running as a scheduled cron job.]\n\n" +
                List(28) { idx -> "Cron instruction line $idx explaining delivery rules and context." }
                    .joinToString("\n") +
                "\n\nReply with exactly: \"Race check result.\""
        val assistantReply =
            ChatMessage(
                id = "rest-2",
                role = MessageRole.ASSISTANT,
                content = "Race check result.",
                reasoningText = "The task says reply with Race check result.",
            )

        composeTestRule.setContent {
            val listState = rememberChatTimelineListState()
            val scrollController = rememberChatScrollController(listState, rememberCoroutineScope())
            LaunchedEffect(Unit) {
                scrollController.observeUserScrollPosition()
            }
            LaunchedEffect(messages) {
                scrollController.onTailChanged(
                    tailKey = tailContentKey(messages, null, false, emptyList<Any>(), null),
                    messageCount = messages.size,
                )
            }
            Column(modifier = Modifier.width(360.dp).height(420.dp)) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    FullBleedChatList(
                        transcript =
                            TranscriptUiState.resolve(
                                chat =
                                    ChatUiState(
                                        messages = messages,
                                        isLoading = messages.isEmpty(),
                                        typingEffectEnabled = false,
                                        typingEffectDelayMs = 30,
                                        currentSessionId = "cron-session-2187",
                                    ),
                                timeline = ChatTimelineState(),
                                streaming = StreamingState(),
                                savingAttachmentPath = null,
                                speakingMessageId = null,
                            ),
                        actions = testTranscriptActions(),
                        searchState = ChatSearchState(),
                        listState = listState,
                        scrollController = scrollController,
                    )
                }
                if (showBottomChrome) {
                    Spacer(modifier = Modifier.fillMaxWidth().height(100.dp))
                }
            }
        }
        composeTestRule.waitForIdle()

        // Cold transcript page lands: long user prompt + hoisted reasoning + short answer.
        messages =
            listOf(
                ChatMessage(id = "rest-1", role = MessageRole.USER, content = longCronPrompt),
                assistantReply,
            )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Race check result.").assertIsDisplayed()

        // ContextUsageChip + warm cache row appear below the list, shrinking the viewport.
        showBottomChrome = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Race check result.").assertIsDisplayed()
    }

    @Test
    fun emptyStreamingMessage_showsTypingStatus_withoutEmptyAssistantProse() {
        render(
            messages = listOf(msg("u1", MessageRole.USER)),
            streamingMessage = msg("s1", MessageRole.ASSISTANT, content = "", isStreaming = true),
            isAgentTyping = true,
        )
        composeTestRule.onNodeWithTag("typing_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fullbleed_agent_message").assertDoesNotExist()
    }

    @Test
    fun reasoningStreaming_showsReasoningCard_withoutDuplicateThinkingStatus() {
        val streaming =
            msg(
                "s1",
                MessageRole.ASSISTANT,
                content = "",
                isStreaming = true,
            ).copy(reasoningText = "step")
        render(
            messages = listOf(msg("u1", MessageRole.USER)),
            streamingMessage = streaming,
            streamingState =
                StreamingState(
                    streamingMessage = streaming,
                    isReasoning = true,
                    reasoningText = "step",
                ),
            isAgentTyping = true,
        )
        composeTestRule.onNodeWithTag("reasoning_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("agent_status_thinking").assertDoesNotExist()
        composeTestRule.onNodeWithTag("typing_indicator").assertDoesNotExist()
    }

    @Test
    fun runningVisibleTool_doesNotDuplicateWithTailStatus() {
        render(
            messages =
                listOf(
                    msg("u1", MessageRole.USER),
                    msg("t1", MessageRole.TOOL, toolStatus = ToolStatus.RUNNING).copy(toolName = "web_search"),
                ),
            isAgentTyping = true,
        )
        composeTestRule.onNodeWithTag("fullbleed_tool_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("agent_status_tool").assertDoesNotExist()
        composeTestRule.onNodeWithTag("typing_indicator").assertDoesNotExist()
    }
}
