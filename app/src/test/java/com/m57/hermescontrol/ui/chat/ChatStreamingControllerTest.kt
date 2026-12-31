package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.ws.WsEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatStreamingControllerTest {
    @Test
    fun flushPendingTransition_flushesThrottledReasoning() =
        runTest {
            // isTestEnvironment = false so the ~33ms throttle is live. The FIRST delta
            // always flushes (lastFlushMs == 0), but a SECOND delta within 33ms is held
            // in the buffer and only pushed out by flushPendingTransition() (called at
            // streaming transitions) — that is the exact drop we guard against.
            val uiState = MutableStateFlow(ChatUiState())
            val streamingState =
                MutableStateFlow(
                    StreamingState(
                        streamingMessage =
                            ChatMessage(
                                role = MessageRole.ASSISTANT,
                                content = "",
                                isStreaming = true,
                            ),
                    ),
                )
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { false })

            controller.handleReasoningDelta(WsEvent.ReasoningDelta("A", "session"))
            // First delta flushes immediately.
            assertEquals("A", streamingState.value.streamingMessage?.reasoningText)

            // Second delta arrives <33ms later -> throttled, still buffered, not yet shown.
            controller.handleReasoningDelta(WsEvent.ReasoningDelta("B", "session"))
            assertEquals("A", streamingState.value.streamingMessage?.reasoningText)

            // A streaming transition forces the buffered reasoning onto the message.
            controller.flushPendingTransition()

            assertEquals("AB", streamingState.value.streamingMessage?.reasoningText)
        }

    @Test
    fun flushPendingTransition_flushesThrottledTokensBeforeSeal() =
        runTest {
            // Issue #842: a delta landing <33ms before tool.start stays in the
            // throttled buffer; flushing the tokens before the reducer seals the
            // orphan must push the COMPLETE narration onto the message.
            val uiState = MutableStateFlow(ChatUiState())
            val streamingState =
                MutableStateFlow(
                    StreamingState(
                        streamingMessage =
                            ChatMessage(
                                role = MessageRole.ASSISTANT,
                                content = "",
                                isStreaming = true,
                            ),
                    ),
                )
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { false })

            controller.handleMessageToken(WsEvent.MessageToken("tool's loaded! 🔍 now searchin'", "session"))
            // First delta flushes immediately.
            assertEquals("tool's loaded! 🔍 now searchin'", streamingState.value.streamingMessage?.content)

            // Second delta arrives <33ms later -> throttled, still buffered.
            controller.handleMessageToken(WsEvent.MessageToken(" for the best hummus", "session"))
            assertEquals("tool's loaded! 🔍 now searchin'", streamingState.value.streamingMessage?.content)

            // The tool.start transition forces the buffered tokens out so the
            // sealed orphan carries the complete narration.
            controller.flushPendingTransition()

            assertEquals(
                "tool's loaded! 🔍 now searchin' for the best hummus",
                streamingState.value.streamingMessage?.content,
            )
        }

    @Test
    fun resetStreaming_clearsReasoningBufferSoStaleReasoningDoesNotResurrect() =
        runTest {
            val uiState = MutableStateFlow(ChatUiState())
            val streamingState = MutableStateFlow(StreamingState())
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { false })

            // Buffer some reasoning, then reset (e.g. on MessageStart of a new turn).
            controller.handleReasoningDelta(WsEvent.ReasoningDelta("Stale reasoning", "session"))
            controller.resetStreaming()

            // A fresh reasoning delta + flush must carry ONLY the new value, proving the
            // stale buffer was cleared and cannot be resurrected.
            controller.handleReasoningDelta(WsEvent.ReasoningDelta("Fresh reasoning", "session"))
            controller.flushPendingTransition()

            assertEquals("Fresh reasoning", streamingState.value.reasoningText)
        }

    @Test
    fun resetStreaming_clearsStreamingReasoningState() =
        runTest {
            // Issue #755: resetStreaming must ALSO clear the state-level
            // reasoning (text + flag) so the next message can never inherit it.
            val uiState = MutableStateFlow(ChatUiState())
            val streamingState =
                MutableStateFlow(
                    StreamingState(
                        isReasoning = true,
                        reasoningText = "Stale reasoning",
                    ),
                )
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { false })

            controller.resetStreaming()

            assertEquals("", streamingState.value.reasoningText)
            assertEquals(false, streamingState.value.isReasoning)
        }

    @Test
    fun resetStreaming_doesNotClearReasoningOnTheFinalizedMessage() =
        runTest {
            // The finalized message keeps its own reasoning copy (persisted to
            // Room) — only the shared streaming state is reset. This preserves
            // "reasoning card persists after streaming".
            val uiState = MutableStateFlow(ChatUiState())
            val streamingState =
                MutableStateFlow(
                    StreamingState(
                        streamingMessage =
                            ChatMessage(
                                role = MessageRole.ASSISTANT,
                                content = "final answer",
                                reasoningText = "real reasoning trace",
                                isStreaming = false,
                            ),
                        isReasoning = true,
                        reasoningText = "real reasoning trace",
                    ),
                )
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { false })

            controller.resetStreaming()

            assertEquals("real reasoning trace", streamingState.value.streamingMessage?.reasoningText)
        }

    @Test
    fun handleMessageToken_schedulesTrailingFlushForBufferedTail() =
        runTest {
            val uiState = MutableStateFlow(ChatUiState())
            val streamingState = MutableStateFlow(StreamingState())
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { false })

            controller.handleMessageToken(WsEvent.MessageToken("First", "session"))
            assertEquals("First", streamingState.value.streamingMessage?.content)

            // Second token arrives immediately (<33ms) -> held in buffer
            controller.handleMessageToken(WsEvent.MessageToken(" Second", "session"))
            assertEquals("First", streamingState.value.streamingMessage?.content)

            // Advance virtual time by 35ms -> trailing flush executes
            testScheduler.advanceTimeBy(35L)
            assertEquals("First Second", streamingState.value.streamingMessage?.content)
        }

    @Test
    fun thinkingDelta_trailingFlushAndResetDoNotLeakIntoNextTurn() =
        runTest {
            val uiState = MutableStateFlow(ChatUiState())
            val streamingState = MutableStateFlow(StreamingState())
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { false })

            controller.handleThinkingDelta(WsEvent.ThinkingDelta("Think", "session"))
            controller.handleThinkingDelta(WsEvent.ThinkingDelta(" more", "session"))
            assertEquals("Think", streamingState.value.thinkingText)
            testScheduler.advanceTimeBy(35L)
            assertEquals("Think more", streamingState.value.thinkingText)

            controller.resetStreaming()
            controller.handleThinkingDelta(WsEvent.ThinkingDelta("Fresh", "session"))
            assertEquals("Fresh", streamingState.value.thinkingText)
        }

    @Test
    fun reasoningDelta_afterSealedSegment_startsNextSegmentRowWhileTurnIsLive() =
        runTest {
            // #1832: tool.start sealed the pre-tool segment (no streaming message);
            // post-tool reasoning must stream into a new row, not stay invisible.
            val uiState = MutableStateFlow(ChatUiState(isAgentTyping = true))
            val streamingState = MutableStateFlow(StreamingState(sealedReasoning = listOf("R1")))
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { true })

            controller.handleReasoningDelta(WsEvent.ReasoningDelta("R2", "session"))

            val row = streamingState.value.streamingMessage
            assertEquals(MessageRole.ASSISTANT, row?.role)
            assertEquals("", row?.content)
            assertEquals("R2", row?.reasoningText)
            assertEquals(true, row?.isStreaming)
            // A later answer token fills the same row.
            controller.handleMessageToken(WsEvent.MessageToken("Answer", "session"))
            assertEquals(row?.id, streamingState.value.streamingMessage?.id)
            assertEquals("Answer", streamingState.value.streamingMessage?.content)
            assertEquals("R2", streamingState.value.streamingMessage?.reasoningText)
        }

    @Test
    fun reasoningDelta_withoutLiveTurn_doesNotCreateGhostRow() =
        runTest {
            val uiState = MutableStateFlow(ChatUiState(isAgentTyping = false))
            val streamingState = MutableStateFlow(StreamingState())
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { true })

            controller.handleReasoningDelta(WsEvent.ReasoningDelta("late trace", "session"))

            assertEquals(null, streamingState.value.streamingMessage)
            assertEquals("late trace", streamingState.value.reasoningText)
        }

    @Test
    fun thinkingDelta_localModelProgressReplacesAndClearsAcrossLifecycle() =
        runTest {
            val uiState = MutableStateFlow(ChatUiState(isAgentTyping = true))
            val streamingState = MutableStateFlow(StreamingState())
            val controller = controller(this, uiState, streamingState, isTestEnvironment = { true })

            // Load progress frames replace each other rather than concatenating.
            controller.handleThinkingDelta(
                WsEvent.ThinkingDelta(
                    "⏳ loading qwen3 into memory — 15% (responses start once the model is loaded)",
                    "session",
                ),
            )
            controller.handleThinkingDelta(
                WsEvent.ThinkingDelta(
                    "⏳ loading qwen3 into memory — 60% (responses start once the model is loaded)",
                    "session",
                ),
            )
            assertEquals(
                LocalModelProgress.LoadingModel(model = "qwen3", percent = 60),
                streamingState.value.localModelProgress,
            )
            assertEquals(true, streamingState.value.isThinking)

            // Transitions cleanly into prompt prefill progress.
            controller.handleThinkingDelta(WsEvent.ThinkingDelta("⚙ processing prompt — 40%", "session"))
            assertEquals(
                LocalModelProgress.ProcessingPrompt(percent = 40),
                streamingState.value.localModelProgress,
            )

            // Non-progress spinner frame clears the progress bar.
            controller.handleThinkingDelta(WsEvent.ThinkingDelta("◉_◉ cogitating...", "session"))
            assertEquals(null, streamingState.value.localModelProgress)

            // First answer token clears progress immediately.
            controller.handleThinkingDelta(WsEvent.ThinkingDelta("⚙ processing prompt — 90%", "session"))
            controller.handleMessageToken(WsEvent.MessageToken("Hello", "session"))
            assertEquals(null, streamingState.value.localModelProgress)

            // First reasoning delta clears progress immediately.
            controller.handleThinkingDelta(WsEvent.ThinkingDelta("⚙ processing prompt — 50%", "session"))
            controller.handleReasoningDelta(WsEvent.ReasoningDelta("Step 1", "session"))
            assertEquals(null, streamingState.value.localModelProgress)

            // Empty thinking frame clears progress immediately.
            controller.handleThinkingDelta(WsEvent.ThinkingDelta("⚙ processing prompt", "session"))
            controller.handleThinkingDelta(WsEvent.ThinkingDelta("", "session"))
            assertEquals(null, streamingState.value.localModelProgress)
            assertEquals(false, streamingState.value.isThinking)
        }

    private fun controller(
        scope: CoroutineScope,
        uiState: MutableStateFlow<ChatUiState>,
        streamingState: MutableStateFlow<StreamingState>,
        isTestEnvironment: () -> Boolean,
    ) = ChatStreamingController(
        scope = scope,
        uiState = uiState,
        streamingState = streamingState,
        isCurrentSession = { true },
        isTestEnvironment = isTestEnvironment,
    )
}
