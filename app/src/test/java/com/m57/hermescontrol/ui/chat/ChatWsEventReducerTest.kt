package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.AttachmentSource
import com.m57.hermescontrol.data.model.MessageReaction
import com.m57.hermescontrol.data.model.UsageSnapshotResponse
import com.m57.hermescontrol.data.ws.SegmentStamp
import com.m57.hermescontrol.data.ws.WsEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatWsEventReducerTest {
    @Test
    fun sessionTitle_longFallbackTitleIsShortened() {
        val prompt = "Say hello in five words exactly and then keep going for a long while after"
        val state = ChatUiState(currentSessionId = "s1", chatTitle = "")
        val result = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.SessionTitle("s1", prompt, "rt"), "rt")
        assertEquals("Say hello in five words exactly and…", result.state.chatTitle)
        assertEquals("Short", shortSessionTitle(" Short "))
    }

    @Test
    fun statusUpdate_titleGenerationFailureAddsNoTranscriptRow() {
        val event =
            WsEvent.StatusUpdate(
                "warn",
                mapOf("kind" to "warn", "text" to "Auxiliary title generation failed: HTTP 429"),
            )
        val result = ChatWsEventReducer.reduce(ChatUiState(currentSessionId = "s1"), StreamingState(), event, "rt")
        assertTrue(result.state.messages.isEmpty())
        assertTrue(result.effects.isEmpty())
    }

    @Test
    fun draftDefaultModelLabel_usesProviderAndModelOrNull() {
        val info =
            com.m57.hermescontrol.data.model
                .ModelInfoResponse(model = "step-3.7-flash:free", provider = "nous")
        assertEquals("nous/step-3.7-flash:free", draftDefaultModelLabel(info))
        assertNull(draftDefaultModelLabel(null))
    }

    @Test
    fun sessionTitle_updatesChatTitleAndPickerRowForCurrentStoredSession() {
        val state =
            ChatUiState(
                currentSessionId = "stored-1",
                chatTitle = "Old",
                sessions = listOf(SessionUi("stored-1", "Old"), SessionUi("stored-2", "Other")),
            )
        val result =
            ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.SessionTitle("stored-1", "New", "rt-1"), "rt-1")
        assertEquals("New", result.state.chatTitle)
        assertEquals(listOf("New", "Other"), result.state.sessions.map { it.title })
    }

    @Test
    fun sessionTitle_forAnotherSession_renamesOnlyItsPickerRow() {
        val state =
            ChatUiState(
                currentSessionId = "stored-1",
                chatTitle = "Mine",
                sessions = listOf(SessionUi("stored-1", "Mine"), SessionUi("stored-2", "Other")),
            )
        val result =
            ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.SessionTitle("stored-2", "Renamed"), "rt-1")
        assertEquals("Mine", result.state.chatTitle)
        assertEquals(listOf("Mine", "Renamed"), result.state.sessions.map { it.title })
    }

    @Test
    fun sessionTitle_forUnknownSession_isNoOpAndIdempotent() {
        val state = ChatUiState(currentSessionId = "stored-1", chatTitle = "Mine")
        val event = WsEvent.SessionTitle("stored-9", "Ghost")
        val first = ChatWsEventReducer.reduce(state, StreamingState(), event, "rt-1")
        assertEquals(state, first.state)
        val current =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(),
                WsEvent.SessionTitle("stored-1", "Mine"),
                "rt-1",
            )
        assertEquals(state, current.state)
    }

    @Test
    fun interruptedIdentitySurvivesDoneButNotANewStart() {
        val partial = ChatMessage(id = "partial", role = MessageRole.ASSISTANT, content = "old reply")
        val state = ChatUiState(currentSessionId = "session-1", messages = listOf(partial))
        val interrupted = StreamingState(interruptedMessage = partial)
        val done =
            ChatWsEventReducer.reduce(
                state,
                interrupted,
                WsEvent.MessageDone("session-1"),
                "session-1",
            )
        assertEquals(partial, done.streamingState.interruptedMessage)
        val started =
            ChatWsEventReducer.reduce(
                done.state,
                done.streamingState,
                WsEvent.MessageStart("session-1"),
                "session-1",
            )
        assertNull(started.streamingState.interruptedMessage)
        val complete =
            ChatWsEventReducer.reduce(
                started.state,
                started.streamingState,
                WsEvent.MessageComplete("new reply", "session-1"),
                "session-1",
            )
        assertEquals(
            "old reply",
            complete.state.messages
                .first()
                .content,
        )
        assertEquals(2, complete.state.messages.count { it.role == MessageRole.ASSISTANT })
    }

    @Test
    fun testMessageComplete_clearsResolvedClarifyRequest() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                clarifyRequest = ClarifyUi("Old question", emptyList(), "clarify-1"),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = WsEvent.MessageComplete("Done", "session-1"),
                currentSessionId = "session-1",
            )

        assertEquals(null, result.state.clarifyRequest)
    }

    @Test
    fun clarify1779_blankFinalMessageCompleteClearsClarify() {
        // The final text is fully covered by sealed bubbles: the turn still ended.
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                isAgentTyping = true,
                clarifyRequest = ClarifyUi("Old question", emptyList(), "clarify-1"),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = WsEvent.MessageComplete("", "session-1"),
                currentSessionId = "session-1",
            )

        assertNull(result.state.clarifyRequest)
        assertFalse(result.state.isAgentTyping)
    }

    @Test
    fun clarify1779_messageDoneClearsClarify() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                clarifyRequest = ClarifyUi("Old question", emptyList(), "clarify-1"),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = WsEvent.MessageDone("session-1"),
                currentSessionId = "session-1",
            )

        assertNull(result.state.clarifyRequest)
    }

    @Test
    fun clarify1779_clarifySettledMatchesServerRequestIdToo() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                clarifyRequest = ClarifyUi("Q", emptyList(), serverRequestId = "srq-1"),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = WsEvent.ClarifyExpire(clarifyId = "srq-1", sessionId = "session-1", settled = true),
                currentSessionId = "session-1",
            )

        assertNull(result.state.clarifyRequest)
    }

    @Test
    fun clarify1779_canonicalRequestKeepsGenerationAndSession() {
        val result =
            ChatWsEventReducer.reduce(
                state = ChatUiState(currentSessionId = "session-1"),
                streamingState = StreamingState(),
                event =
                    WsEvent.ClarifyRequest(
                        text = "Q",
                        options = listOf("A"),
                        clarifyId = "prompt-1",
                        sessionId = "session-1",
                        executionGeneration = 4,
                    ),
                currentSessionId = "session-1",
            )

        assertEquals(4, result.state.clarifyRequest?.executionGeneration)
        assertEquals("session-1", result.state.clarifyRequest?.sessionId)
    }

    @Test
    fun testClarifyExpire_clearsMatchingClarifyRequest() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                clarifyRequest = ClarifyUi("Expiring question", emptyList(), "clarify-expire-1"),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = WsEvent.ClarifyExpire(clarifyId = "clarify-expire-1", sessionId = "session-1"),
                currentSessionId = "session-1",
            )

        assertEquals(null, result.state.clarifyRequest)
    }

    @Test
    fun testToolProgress_updatesProgressPreviewForMatchingRunningTool() {
        val initialMessage =
            ChatMessage(
                role = MessageRole.TOOL,
                content = "{}",
                toolName = "web_search",
                toolStatus = ToolStatus.RUNNING,
            )
        val state =
            ChatUiState(
                messages = listOf(initialMessage),
                currentSessionId = "session-1",
            )
        val event =
            WsEvent.ToolProgress(
                name = "web_search",
                preview = "fetching google...",
                sessionId = "session-1",
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.messages.size)
        val updatedMessage = result.state.messages.first()
        assertEquals(ToolStatus.RUNNING, updatedMessage.toolStatus)
        assertEquals("fetching google...", updatedMessage.progressPreview)
    }

    @Test
    fun testToolGenerating_clearsProgressPreviewForMatchingRunningTool() {
        val initialMessage =
            ChatMessage(
                role = MessageRole.TOOL,
                content = "{}",
                toolName = "code_writer",
                toolStatus = ToolStatus.RUNNING,
                progressPreview = "writing...",
            )
        val state =
            ChatUiState(
                messages = listOf(initialMessage),
                currentSessionId = "session-1",
            )
        val event =
            WsEvent.ToolGenerating(
                name = "code_writer",
                sessionId = "session-1",
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.messages.size)
        val updatedMessage = result.state.messages.first()
        assertEquals(ToolStatus.RUNNING, updatedMessage.toolStatus)
        assertEquals("", updatedMessage.progressPreview)
    }

    @Test
    fun testSubagentEvent_appendsToSubagentIndicators() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                subagentIndicators = emptyList(),
            )
        val event =
            WsEvent.SubagentEvent(
                type = "subagent.start",
                sessionId = "session-1",
                payload =
                    mapOf(
                        "goal" to "analyze repository",
                        "task_index" to 2,
                        "task_count" to 4,
                        "subagent_id" to "sub-1",
                        "text" to "analyzing files",
                    ),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.subagentIndicators.size)
        val indicator = result.state.subagentIndicators.first()
        assertEquals("subagent.start", indicator.type)
        assertEquals("analyze repository", indicator.goal)
        assertEquals(2, indicator.taskIndex)
        assertEquals(4, indicator.taskCount)
        assertEquals("sub-1", indicator.subagentId)
        assertEquals("analyzing files", indicator.text)
    }

    @Test
    fun testSubagentEvent_updatesExistingIndicatorBySubagentId() {
        val initialIndicator =
            SubagentIndicator(
                type = "subagent.start",
                goal = "analyze repository",
                taskIndex = 1,
                taskCount = 4,
                subagentId = "sub-1",
                text = "starting",
            )
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                subagentIndicators = listOf(initialIndicator),
            )
        val event =
            WsEvent.SubagentEvent(
                type = "subagent.progress",
                sessionId = "session-1",
                payload =
                    mapOf(
                        "task_index" to 2,
                        "subagent_id" to "sub-1",
                        "text" to "in progress",
                    ),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.subagentIndicators.size)
        val indicator = result.state.subagentIndicators.first()
        assertEquals("subagent.progress", indicator.type)
        assertEquals("analyze repository", indicator.goal)
        assertEquals(2, indicator.taskIndex)
        assertEquals(4, indicator.taskCount)
        assertEquals("sub-1", indicator.subagentId)
        assertEquals("in progress", indicator.text)
    }

    @Test
    fun testSubagentComplete_updatesIndicatorToCompleted() {
        val initialIndicator =
            SubagentIndicator(
                type = "subagent.start",
                goal = "analyze repository",
                taskIndex = 1,
                taskCount = 4,
                subagentId = "sub-1",
                text = "starting",
            )
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                subagentIndicators = listOf(initialIndicator),
            )
        val event =
            WsEvent.SubagentEvent(
                type = "subagent.complete",
                sessionId = "session-1",
                payload =
                    mapOf(
                        "subagent_id" to "sub-1",
                        "status" to "completed",
                        "summary" to "done",
                    ),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.subagentIndicators.size)
        val indicator = result.state.subagentIndicators.first()
        assertEquals("subagent.complete", indicator.type)
        assertEquals("completed", indicator.status)
        assertEquals("done", indicator.summary)
        assertTrue(indicator.isComplete)
    }

    @Test
    fun testSessionMismatch_isIgnored() {
        val initialMessage =
            ChatMessage(
                role = MessageRole.TOOL,
                content = "{}",
                toolName = "web_search",
                toolStatus = ToolStatus.RUNNING,
            )
        val state =
            ChatUiState(
                messages = listOf(initialMessage),
                currentSessionId = "session-1",
            )
        val event =
            WsEvent.ToolProgress(
                name = "web_search",
                preview = "fetching google...",
                sessionId = "session-different",
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.messages.size)
        val updatedMessage = result.state.messages.first()
        assertEquals(ToolStatus.RUNNING, updatedMessage.toolStatus)
        assertEquals(null, updatedMessage.progressPreview)
    }

    @Test
    fun testSubagentEvent_accumulatesLiveTranscriptLogs() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                subagentIndicators = emptyList(),
            )
        val startEvent =
            WsEvent.SubagentEvent(
                type = "subagent.start",
                sessionId = "session-1",
                payload =
                    mapOf(
                        "subagent_id" to "sub-1",
                        "goal" to "research api",
                        "text" to "Initializing subagent",
                    ),
            )

        val res1 =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = startEvent,
                currentSessionId = "session-1",
            )

        val progressEvent =
            WsEvent.SubagentEvent(
                type = "subagent.progress",
                sessionId = "session-1",
                payload =
                    mapOf(
                        "subagent_id" to "sub-1",
                        "text" to "Fetching documentation",
                    ),
            )

        val res2 =
            ChatWsEventReducer.reduce(
                state = res1.state,
                streamingState = StreamingState(),
                event = progressEvent,
                currentSessionId = "session-1",
            )

        val indicator = res2.state.subagentIndicators.first()
        assertEquals(2, indicator.logs.size)
        assertEquals("Initializing subagent", indicator.logs[0].text)
        assertEquals("Fetching documentation", indicator.logs[1].text)
        assertTrue(indicator.isRunning)
    }

    @Test
    fun testMessageStart_doesNotSeedReasoningFromPreviousMessage() {
        val previousReasoning = "old reasoning trace"
        val state =
            ChatUiState(
                currentSessionId = "session-1",
            )
        val staleStreaming =
            StreamingState(
                streamingMessage =
                    ChatMessage(
                        role = MessageRole.ASSISTANT,
                        content = "prev",
                        reasoningText = previousReasoning,
                        isStreaming = true,
                    ),
                isReasoning = true,
                reasoningText = previousReasoning,
            )
        val startEvent = WsEvent.MessageStart(sessionId = "session-1")

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = staleStreaming,
                event = startEvent,
                currentSessionId = "session-1",
            )

        // Issue #755: the new message must NOT inherit the previous message's
        // reasoning — the bubble starts blank until real reasoning deltas arrive.
        assertEquals("", result.streamingState.streamingMessage?.reasoningText)
        assertFalse(result.streamingState.isReasoning)
        assertEquals("", result.streamingState.reasoningText)
    }

    @Test
    fun testMessageComplete_withoutNewReasoning_persistsEmptyReasoning() {
        // Simulates: message A reasoned, then a fast reply B with no reasoning.
        val previousReasoning = "old reasoning trace"
        val state =
            ChatUiState(
                currentSessionId = "session-1",
            )
        val staleStreaming =
            StreamingState(
                streamingMessage =
                    ChatMessage(
                        role = MessageRole.ASSISTANT,
                        content = "prev",
                        reasoningText = previousReasoning,
                        isStreaming = true,
                    ),
                isReasoning = true,
                reasoningText = previousReasoning,
            )
        val startEvent = WsEvent.MessageStart(sessionId = "session-1")

        val startResult =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = staleStreaming,
                event = startEvent,
                currentSessionId = "session-1",
            )
        val completeResult =
            ChatWsEventReducer.reduce(
                state = startResult.state,
                streamingState = startResult.streamingState,
                event = WsEvent.MessageComplete(text = "fast reply", sessionId = "session-1"),
                currentSessionId = "session-1",
            )

        // Issue #755: no reasoning tokens arrived for message B, so the
        // finalized message must carry EMPTY reasoning — never the stale trace.
        val persisted = completeResult.state.messages.last()
        assertEquals("fast reply", persisted.content)
        assertEquals("", persisted.reasoningText)
        val persistEffect = completeResult.effects.filterIsInstance<ReducerEffect.PersistMessage>().firstOrNull()
        assertTrue(persistEffect != null)
        assertEquals("", persistEffect?.message?.reasoningText)
    }

    @Test
    fun testMessageComplete_replacesExistingStreamingMessageWithSameId() {
        val streaming =
            ChatMessage(
                id = "037cae0c-494e-4a36-862f-3f3e8a235950",
                role = MessageRole.ASSISTANT,
                content = "partial",
                isStreaming = true,
            )
        val result =
            ChatWsEventReducer.reduce(
                state =
                    ChatUiState(
                        messages =
                            listOf(
                                streaming.copy(content = "stale", isStreaming = false),
                                streaming.copy(isStreaming = false),
                            ),
                    ),
                streamingState = StreamingState(streamingMessage = streaming),
                event = WsEvent.MessageComplete(text = "complete", sessionId = "session-1"),
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.messages.size)
        assertEquals(
            "complete",
            result.state.messages
                .single()
                .content,
        )
    }

    @Test
    fun testMessageComplete_setsCompletionIdOnAssistantMessage() {
        val event =
            WsEvent.MessageComplete(
                text = "hello from assistant",
                sessionId = "session-1",
                completionId = "comp-123",
            )
        val result =
            ChatWsEventReducer.reduce(
                state = ChatUiState(),
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )
        val msg = result.state.messages.single()
        assertEquals("comp-123", msg.completionId)
    }

    @Test
    fun testMessageStart_prunesCompletedSubagents() {
        val completedSubagent =
            SubagentIndicator(
                type = "subagent.complete",
                goal = "finished task",
                subagentId = "sub-1",
                status = "completed",
            )
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                subagentIndicators = listOf(completedSubagent),
            )
        val startEvent = WsEvent.MessageStart(sessionId = "session-1")

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = startEvent,
                currentSessionId = "session-1",
            )

        assertTrue(result.state.subagentIndicators.isEmpty())
    }

    @Test
    fun testToolStart_extractsAgentTodos() {
        val state = ChatUiState(currentSessionId = "session-1")
        val todoEvent =
            WsEvent.ToolStart(
                name = "todo",
                sessionId = "session-1",
                data =
                    mapOf(
                        "todos" to
                            listOf(
                                mapOf("id" to "1", "content" to "Inspect repo", "status" to "completed"),
                                mapOf("id" to "2", "content" to "Implement feature", "status" to "in_progress"),
                            ),
                    ),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = todoEvent,
                currentSessionId = "session-1",
            )

        assertEquals(2, result.state.todos.size)
        assertEquals("Inspect repo", result.state.todos[0].content)
        assertTrue(result.state.todos[0].isCompleted)
        assertEquals("Implement feature", result.state.todos[1].content)
        assertTrue(result.state.todos[1].isInProgress)
    }

    @Test
    fun testToolLifecycle_sameNameUsesToolIdForProgressAndCompletion() {
        val state = ChatUiState(currentSessionId = "session-1")
        val first =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(),
                WsEvent.ToolStart(
                    name = "process_manage",
                    data = mapOf("tool_id" to "call-1", "action" to "wait"),
                    sessionId = "session-1",
                ),
                "session-1",
            )
        val second =
            ChatWsEventReducer.reduce(
                first.state,
                first.streamingState,
                WsEvent.ToolStart(
                    name = "process_manage",
                    data = mapOf("tool_id" to "call-2", "action" to "wait"),
                    sessionId = "session-1",
                ),
                "session-1",
            )

        val progress =
            ChatWsEventReducer.reduce(
                second.state,
                second.streamingState,
                WsEvent.ToolProgress(
                    name = "process_manage",
                    preview = "call-1 is still waiting",
                    sessionId = "session-1",
                    toolId = "call-1",
                ),
                "session-1",
            )
        assertEquals("call-1 is still waiting", progress.state.messages[0].progressPreview)
        assertNull(progress.state.messages[1].progressPreview)

        val completed =
            ChatWsEventReducer.reduce(
                progress.state,
                progress.streamingState,
                WsEvent.ToolComplete(
                    name = "process_manage",
                    data = mapOf("tool_id" to "call-1", "output" to "finished"),
                    sessionId = "session-1",
                ),
                "session-1",
            )
        assertEquals(ToolStatus.COMPLETED, completed.state.messages[0].toolStatus)
        assertEquals(ToolStatus.RUNNING, completed.state.messages[1].toolStatus)
    }

    @Test
    fun testToolOutputRisk_sameNameUsesToolId() {
        val state = ChatUiState(currentSessionId = "session-1")
        val first =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(),
                WsEvent.ToolStart("terminal", mapOf("tool_id" to "call-1"), "session-1"),
                "session-1",
            )
        val second =
            ChatWsEventReducer.reduce(
                first.state,
                first.streamingState,
                WsEvent.ToolStart("terminal", mapOf("tool_id" to "call-2"), "session-1"),
                "session-1",
            )

        val result =
            ChatWsEventReducer.reduce(
                second.state,
                second.streamingState,
                WsEvent.ToolOutputRisk(
                    toolId = "call-1",
                    name = "terminal",
                    risk = "high",
                    findings = listOf("secret"),
                    sessionId = "session-1",
                ),
                "session-1",
            )

        assertEquals(
            "high",
            result.state.messages[0]
                .toolOutputRiskData
                ?.risk,
        )
        assertNull(result.state.messages[1].toolOutputRiskData)
    }

    @Test
    fun testHydrateTodosFromMessages_parsesStoredToolMessage() {
        val todoMessage =
            ChatMessage(
                role = MessageRole.TOOL,
                toolName = "todo",
                content = """{"todos":[{"id":"a","content":"Write tests","status":"completed"}]}""",
            )
        val state = ChatUiState(messages = listOf(todoMessage), currentSessionId = "session-1")
        val event = WsEvent.MessageToken(token = "hello", sessionId = "session-1")

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.todos.size)
        assertEquals("Write tests", result.state.todos[0].content)
        assertTrue(result.state.todos[0].isCompleted)
    }

    @Test
    fun testReviewSummary_addsSystemMessage() {
        val state = ChatUiState(currentSessionId = "session-1")
        val event =
            WsEvent.ReviewSummary(
                text = "💾 Self-improvement review: Skill 'android-ci' patched",
                sessionId = "session-1",
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.messages.size)
        val msg = result.state.messages.first()
        assertEquals(MessageRole.SYSTEM, msg.role)
        assertEquals("💾 Self-improvement review: Skill 'android-ci' patched", msg.content)
    }

    @Test
    fun testBtwComplete_updatesBtwState() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                btwState =
                    BtwUiState(
                        question = "what model?",
                        isLoading = true,
                    ),
            )
        val event =
            WsEvent.BtwComplete(
                taskId = "btw_123456",
                question = "what model?",
                text = "This conversation uses Gemini 3.7.",
                sessionId = "session-1",
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        val btw = result.state.btwState
        org.junit.Assert.assertNotNull(btw)
        assertEquals("btw_123456", btw?.taskId)
        assertEquals("what model?", btw?.question)
        assertEquals("This conversation uses Gemini 3.7.", btw?.answer)
        assertEquals(false, btw?.isLoading)
        // Zero messages appended to transcript!
        assertEquals(0, result.state.messages.size)
    }

    // ── Issue #771 / #1832: reasoning survives a tool call (regression) ───
    //
    // Real gateway capture for `run echo hi` (reasoning model):
    //   message.start
    //   reasoning.delta × N          ← thinking streams BEFORE the tool
    //   tool.generating / tool.start / tool.complete  (terminal)
    //   message.delta × N            ← final answer streams AFTER the tool
    //   reasoning.available (full text)
    //   message.complete (text + reasoning payload field)
    //
    // #771: returning a FRESH StreamingState() at tool.start wiped the
    // reasoning mid-turn. #1832: keeping it on the live message left it
    // hoisted above the tool and let post-tool reasoning replace it. The
    // reasoning-only segment is now sealed as its own row at tool.start, and
    // a whole-turn trace re-sent later is not attached a second time.

    @Test
    fun testToolCallTurn_reasoningOnlySegmentSealedAtToolStart_rendersOnce() {
        val state = ChatUiState(currentSessionId = "session-1")

        // 1. message.start
        val start = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")

        // 2. reasoning.delta — thinking streams before the tool
        val reasoningTokens = listOf("The user just said", " \"run echo hi\".", " Let me run it.")
        val fullReasoning = reasoningTokens.joinToString("")
        var reasoningState = start.streamingState
        for (token in reasoningTokens) {
            reasoningState =
                ChatWsEventReducer
                    .reduce(
                        state,
                        reasoningState,
                        WsEvent.ReasoningDelta(token, "session-1"),
                        "session-1",
                    ).streamingState
        }
        assertEquals(true, reasoningState.isReasoning)
        assertEquals(fullReasoning, reasoningState.reasoningText)
        assertEquals(true, reasoningState.streamingMessage?.isStreaming)

        // 3. tool.start — the reasoning-only segment is sealed ABOVE the tool row
        var result =
            ChatWsEventReducer.reduce(
                state,
                reasoningState,
                WsEvent.ToolStart("terminal", mapOf("args_text" to "echo hi"), "session-1"),
                "session-1",
            )
        assertEquals(listOf(MessageRole.ASSISTANT, MessageRole.TOOL), result.state.messages.map { it.role })
        val sealed = result.state.messages.first()
        assertEquals("", sealed.content)
        assertEquals(fullReasoning, sealed.reasoningText)
        assertFalse(sealed.isStreaming)
        assertTrue(result.effects.any { it is ReducerEffect.PersistMessage && it.message.id == sealed.id })
        assertNull(result.streamingState.streamingMessage)
        assertEquals("", result.streamingState.reasoningText)
        assertEquals(listOf(fullReasoning), result.streamingState.sealedReasoning)
        // Reasoning-only rows have no text prefix to strip from the final reply.
        assertTrue(result.streamingState.sealedOrphanIds.isEmpty())

        // 4. tool.complete
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.ToolComplete("terminal", mapOf("output" to "hi"), "session-1"),
                "session-1",
            )

        // 5. message.complete re-sends the whole turn's trace — not attached twice
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.MessageComplete(
                    text = "done!! `echo hi` ran clean",
                    sessionId = "session-1",
                    reasoning = fullReasoning,
                ),
                "session-1",
            )
        val assistants = result.state.messages.filter { it.role == MessageRole.ASSISTANT }
        assertEquals(2, assistants.size)
        assertEquals("done!! `echo hi` ran clean", assistants.last().content)
        assertFalse(assistants.last().isStreaming)
        assertEquals(listOf(fullReasoning, ""), assistants.map { it.reasoningText })
        assertEquals(
            listOf(MessageRole.ASSISTANT, MessageRole.TOOL, MessageRole.ASSISTANT),
            result.state.messages.map { it.role },
        )
        assertEquals(null, result.streamingState.streamingMessage)
    }

    @Test
    fun testToolCallTurn_postToolReasoning_streamsIntoItsOwnSegment() {
        // #1832 device repro (Hermes 0.23.1, nemotron): one message.start per
        // turn, R1 before the tool, R2 after it, message.complete carries R2.
        val state = ChatUiState(currentSessionId = "session-1")
        val r1 = "The user wants me to run ls."
        val r2 = "The ls output shows the root directory."
        var result = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.ReasoningDelta(r1, "session-1"),
                "session-1",
            )
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.ToolStart("terminal", mapOf("tool_id" to "c1"), "session-1"),
                "session-1",
            )
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.ToolComplete("terminal", mapOf("tool_id" to "c1"), "session-1"),
                "session-1",
            )
        // R2 must not touch the sealed pre-tool row.
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.ReasoningDelta(r2, "session-1"),
                "session-1",
            )
        assertEquals(
            r1,
            result.state.messages
                .first()
                .reasoningText,
        )
        assertEquals(r2, result.streamingState.reasoningText)
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.MessageComplete(text = "Summary.", sessionId = "session-1", reasoning = r2),
                "session-1",
            )
        assertEquals(
            listOf(MessageRole.ASSISTANT to r1, MessageRole.TOOL to "", MessageRole.ASSISTANT to r2),
            result.state.messages.map { it.role to it.reasoningText },
        )
    }

    @Test
    fun testToolCallTurn_textSegmentThenNoPostToolReasoning_reasoningRendersOnce() {
        // #1831 case A: interim text before the tool, no reasoning after it,
        // message.complete without a reasoning field. The sealed segment and
        // the final bubble both used to carry (and persist) the same trace.
        val state = ChatUiState(currentSessionId = "session-1")
        val r1 = "I should inspect the files first."
        var result = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.ReasoningDelta(r1, "session-1"),
                "session-1",
            )
        val withText =
            result.streamingState.copy(
                streamingMessage = result.streamingState.streamingMessage!!.copy(content = "Let me check."),
            )
        result =
            ChatWsEventReducer.reduce(
                result.state,
                withText,
                WsEvent.ToolStart("terminal", mapOf("tool_id" to "c1"), "session-1"),
                "session-1",
            )
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.ToolComplete("terminal", mapOf("tool_id" to "c1"), "session-1"),
                "session-1",
            )
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.MessageComplete(text = "All good.", sessionId = "session-1"),
                "session-1",
            )
        val assistants = result.state.messages.filter { it.role == MessageRole.ASSISTANT }
        assertEquals(listOf("Let me check.", "All good."), assistants.map { it.content })
        assertEquals(listOf(r1, ""), assistants.map { it.reasoningText })
        val persisted =
            result.effects
                .filterIsInstance<ReducerEffect.PersistMessage>()
                .map { it.message }
        assertTrue(persisted.none { it.reasoningText == r1 })
    }

    @Test
    fun stripSealedReasoning_removesOnlyLeadingSealedTraces() {
        assertEquals("", stripSealedReasoning("R1 text", listOf("R1 text")))
        assertEquals("R2 text", stripSealedReasoning("R1 text\n\nR2 text", listOf("R1 text")))
        assertEquals("R3", stripSealedReasoning("R1 R2 R3", listOf("R1", "R2")))
        assertEquals("other trace", stripSealedReasoning("other trace", listOf("R1 text")))
        assertEquals("R2 then R1", stripSealedReasoning("R2 then R1", listOf("R1")))
        assertEquals("anything", stripSealedReasoning("anything", emptyList()))
    }

    @Test
    fun testReasoningAvailable_narrationEcho_notAttachedAsReasoning() {
        // Issue #842 on-device capture (2026-08-08): the gateway re-sends the
        // agent's interim NARRATION as reasoning.available ~40ms before each
        // tool.start — payload text == the streaming message body. Attaching
        // the echo as reasoningText would render every narration bubble's
        // text twice (body + Reasoning card). Real reasoning never equals the
        // message content, so the echo is skipped and the reasoning.delta
        // trace stays authoritative.
        val state = ChatUiState(currentSessionId = "session-1")
        val realReasoning = "The user wants 3 searches"
        val stream =
            StreamingState(
                streamingMessage =
                    ChatMessage(
                        role = MessageRole.ASSISTANT,
                        content = "\n\n✅ search #2 done!! Amman's cookin 🔥",
                        isStreaming = true,
                        reasoningText = realReasoning,
                    ),
                reasoningText = realReasoning,
            )

        // Echo arrives with the CLEANED narration text (backend strips the
        // leading blank lines the raw stream carried).
        val result =
            ChatWsEventReducer.reduce(
                state,
                stream,
                WsEvent.ReasoningAvailable("session-1", "✅ search #2 done!! Amman's cookin 🔥"),
                "session-1",
            )

        // The echo must NOT overwrite the real reasoning trace.
        assertEquals(realReasoning, result.streamingState.reasoningText)
        assertEquals(realReasoning, result.streamingState.streamingMessage?.reasoningText)
    }

    @Test
    fun testMessageInterim_unstreamed_sealsImmediatelyAndSkipsEchoReasoning() {
        val state = ChatUiState(currentSessionId = "session-1")
        val start = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")
        val narration = "Step 1 printed step1; running step 2 next."

        val interim =
            ChatWsEventReducer.reduce(
                start.state,
                start.streamingState,
                WsEvent.MessageInterim(
                    sessionId = "session-1",
                    stamp = SegmentStamp("t1", 0),
                    text = narration,
                    alreadyStreamed = false,
                ),
                "session-1",
            )

        assertEquals(1, interim.state.messages.size)
        assertEquals(narration, interim.state.messages[0].content)
        assertFalse(interim.state.messages[0].isStreaming)
        assertTrue(interim.state.isAgentTyping)
        assertNull(interim.streamingState.streamingMessage)
        assertEquals(listOf(interim.state.messages[0].id), interim.streamingState.sealedOrphanIds)

        // Gateway immediately echoes the same narration as reasoning.available — must be ignored.
        val echo =
            ChatWsEventReducer.reduce(
                interim.state,
                interim.streamingState,
                WsEvent.ReasoningAvailable("session-1", narration),
                "session-1",
            )
        assertNull(echo.streamingState.streamingMessage)
        assertEquals("", echo.streamingState.reasoningText)
        assertFalse(echo.streamingState.isReasoning)

        // Tool runs and completes, then message.complete carries the same narration in `reasoning`.
        val toolStart =
            ChatWsEventReducer.reduce(
                echo.state,
                echo.streamingState,
                WsEvent.ToolStart("terminal", mapOf("tool_id" to "c2"), "session-1"),
                "session-1",
            )
        val complete =
            ChatWsEventReducer.reduce(
                toolStart.state,
                toolStart.streamingState,
                WsEvent.MessageComplete("All done.", "session-1", reasoning = narration),
                "session-1",
            )
        val finalMsg = complete.state.messages.last()
        assertEquals("All done.", finalMsg.content)
        assertEquals("", finalMsg.reasoningText)
    }

    @Test
    fun testReasoningAvailable_afterSealedTool_createsLiveStreamingReasoningMessage() {
        val state = ChatUiState(currentSessionId = "session-1")
        val res =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(streamingMessage = null),
                WsEvent.ReasoningAvailable("session-1", "Analyzing tool output"),
                "session-1",
            )
        assertTrue(res.streamingState.isReasoning)
        assertEquals("Analyzing tool output", res.streamingState.reasoningText)
        assertEquals("Analyzing tool output", res.streamingState.streamingMessage?.reasoningText)
        assertEquals(true, res.streamingState.streamingMessage?.isStreaming)
    }

    @Test
    fun testThinkingDelta_emptyToken_clearsIsThinking() {
        val state = ChatUiState(currentSessionId = "session-1")
        val started =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(),
                WsEvent.ThinkingDelta("brainstorming...", "session-1"),
                "session-1",
            )
        assertTrue(started.streamingState.isThinking)

        val stopped =
            ChatWsEventReducer.reduce(
                started.state,
                started.streamingState,
                WsEvent.ThinkingDelta("", "session-1"),
                "session-1",
            )
        assertFalse(stopped.streamingState.isThinking)
        assertEquals("", stopped.streamingState.thinkingText)
    }

    @Test
    fun testMessageComplete_reasoningPayloadField_isAuthoritativeFallback() {
        // Even if reasoning.delta events were entirely lost (throttled/wipe),
        // the message.complete payload carries the full trace (real gateway
        // capture: payload keys text/usage/status/reasoning).
        val state = ChatUiState(currentSessionId = "session-1")
        val start = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")

        val result =
            ChatWsEventReducer.reduce(
                start.state,
                start.streamingState,
                WsEvent.MessageComplete(text = "answer", sessionId = "session-1", reasoning = "payload reasoning"),
                "session-1",
            )

        assertEquals(
            "payload reasoning",
            result.state.messages
                .last()
                .reasoningText,
        )
    }

    @Test
    fun testToolStart_withInterimText_sealsOrphanAndTracksIt() {
        // Issue #842: interim commentary BEFORE a tool call is sealed as its
        // own bubble (desktop parity) and its id tracked in streamingState so
        // message.complete can strip the repeated prefix from the final text.
        val state = ChatUiState(currentSessionId = "session-1")
        val streaming =
            StreamingState(
                streamingMessage =
                    ChatMessage(
                        role = MessageRole.ASSISTANT,
                        content = "Let me run that for you.",
                        reasoningText = "thinking...",
                        isStreaming = true,
                    ),
                isReasoning = true,
                reasoningText = "thinking...",
            )

        val result =
            ChatWsEventReducer.reduce(
                state,
                streaming,
                WsEvent.ToolStart("terminal", mapOf("args_text" to "echo hi"), "session-1"),
                "session-1",
            )

        // Sealed orphan + tool row.
        assertEquals(2, result.state.messages.size)
        assertEquals("Let me run that for you.", result.state.messages[0].content)
        assertFalse(result.state.messages[0].isStreaming)
        assertEquals("thinking...", result.state.messages[0].reasoningText)
        assertEquals(MessageRole.TOOL, result.state.messages[1].role)
        // Stream tail cleared, orphan id tracked for the complete-strip.
        assertEquals(null, result.streamingState.streamingMessage)
        assertEquals(listOf(result.state.messages[0].id), result.streamingState.sealedOrphanIds)
        // #1831: the sealed bubble owns the reasoning; the next segment starts clean.
        assertEquals("", result.streamingState.reasoningText)
        assertEquals(listOf("thinking..."), result.streamingState.sealedReasoning)
    }

    @Test
    fun testMultiToolCommentaryTurn_noDuplicateInterimText() {
        // Regression for issue #842 (m57 repro, 2026-08-08): a turn where the
        // agent narrates commentary before EACH tool call, and the final
        // message.complete text repeats that commentary as a prefix. Each
        // commentary line used to render TWICE — once as the sealed orphan
        // bubble, once inside the final bubble. Now the final bubble strips
        // the sealed prefix: every line appears exactly once.
        val state = ChatUiState(currentSessionId = "session-1")
        val start =
            ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")

        val line1 = "say less — full scrub it is 🧹 lemme pull context around each hit so the patches land clean:"
        val line2 = "context's clear — patching all 4 spots now:"
        val line3 = "all 4 patches landed ✅ — final verification sweep to make sure zero sandalwood survives anywhere:"
        val answer = "Done — zero sandalwood left. 🫡"
        // The final row is the concatenation of the streamed text — the same
        // characters the sealed orphans hold (no extra separators).
        val fullText = line1 + line2 + line3 + answer

        // Token accumulation is ViewModel-side; the reducer sees flushed content.
        // After a tool.start seals the orphan, post-tool deltas recreate the
        // streaming message via the controller fallback — mirror that here.
        fun withContent(
            content: String,
            streamingState: StreamingState,
        ) = streamingState.copy(
            streamingMessage =
                streamingState.streamingMessage?.copy(content = content)
                    ?: ChatMessage(
                        role = MessageRole.ASSISTANT,
                        content = content,
                        isStreaming = true,
                    ),
        )

        // 1. commentary line 1, then tool call 1 → orphan sealed + tracked
        var result =
            ChatWsEventReducer.reduce(
                start.state,
                withContent(line1, start.streamingState),
                WsEvent.ToolStart("grep", mapOf("args_text" to "sandalwood"), "session-1"),
                "session-1",
            )
        assertEquals(1, result.state.messages.count { it.role == MessageRole.ASSISTANT })
        assertEquals(1, result.state.messages.count { it.role == MessageRole.TOOL })

        // 2. commentary line 2, then tool call 2
        result =
            ChatWsEventReducer.reduce(
                result.state,
                withContent(line2, result.streamingState),
                WsEvent.ToolStart("patch", mapOf("args_text" to "4 spots"), "session-1"),
                "session-1",
            )

        // 3. commentary line 3, then tool call 3
        result =
            ChatWsEventReducer.reduce(
                result.state,
                withContent(line3, result.streamingState),
                WsEvent.ToolStart("grep", mapOf("args_text" to "verify"), "session-1"),
                "session-1",
            )
        val orphans = result.state.messages.filter { it.role == MessageRole.ASSISTANT }
        assertEquals(listOf(line1, line2, line3), orphans.map { it.content })
        assertEquals(3, result.state.messages.count { it.role == MessageRole.TOOL })
        assertEquals(orphans.map { it.id }, result.streamingState.sealedOrphanIds)

        // 4. message.complete repeats the commentary as a prefix → the final
        //    bubble strips it and shows only the answer.
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.MessageComplete(text = fullText, sessionId = "session-1"),
                "session-1",
            )
        val allAssistant = result.state.messages.filter { it.role == MessageRole.ASSISTANT }
        assertEquals(
            "each commentary line exactly once (sealed bubble) + the stripped answer",
            listOf(line1, line2, line3, answer),
            allAssistant.map { it.content },
        )
        assertFalse(allAssistant.last().isStreaming)
        assertEquals(null, result.streamingState.streamingMessage)
    }

    @Test
    fun testMultiToolCommentaryTurn_completeWithoutCommentary_keepsOrphansAndFinal() {
        // Issue #842 variant caught on-device (2026-08-08): some turns emit
        // commentary ONLY as streamed deltas + message.interim — the final
        // message.complete text does NOT contain it. The sealed orphan
        // bubbles must survive and the final bubble must keep its full text
        // (no stripping when there is no prefix overlap).
        val state = ChatUiState(currentSessionId = "session-1")
        val start =
            ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")

        val line1 = "okie let's go!! 🌸 first up — **hummus**:"
        val line2 = "yum yum, got a whole buffet 🥙 **search #2**:"
        val summary = "done!! all three searches landed 🎯 here's your summary."

        fun withContent(
            content: String,
            streamingState: StreamingState,
        ) = streamingState.copy(
            streamingMessage =
                streamingState.streamingMessage?.copy(content = content)
                    ?: ChatMessage(
                        role = MessageRole.ASSISTANT,
                        content = content,
                        isStreaming = true,
                    ),
        )

        var result =
            ChatWsEventReducer.reduce(
                start.state,
                withContent(line1, start.streamingState),
                WsEvent.ToolStart("mcp__ddgs__search_text", mapOf("query" to "hummus"), "session-1"),
                "session-1",
            )
        result =
            ChatWsEventReducer.reduce(
                result.state,
                withContent(line2, result.streamingState),
                WsEvent.ToolStart("mcp__ddgs__search_text", mapOf("query" to "amman"), "session-1"),
                "session-1",
            )

        // Final text does NOT contain the commentary → no stripping.
        result =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.MessageComplete(text = summary, sessionId = "session-1"),
                "session-1",
            )
        val allAssistant = result.state.messages.filter { it.role == MessageRole.ASSISTANT }
        assertEquals(listOf(line1, line2, summary), allAssistant.map { it.content })
        assertEquals(null, result.streamingState.streamingMessage)
    }

    @Test
    fun testSessionUsage_updatesCompressionCountAndContextTokens() {
        val state = ChatUiState(currentSessionId = "session-1")
        val usagePayload =
            mapOf(
                "usage" to
                    mapOf(
                        "compressions" to 2,
                        "context_used" to 8500L,
                        "context_max" to 128000L,
                        "total" to 25000L,
                    ),
            )
        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = WsEvent.SessionUsage(data = usagePayload, sessionId = "session-1"),
                currentSessionId = "session-1",
            )
        assertEquals(2, result.state.compressionCount)
        assertEquals(8500L, result.state.usedContextTokens)
        assertEquals(128000L, result.state.fullContextTokens)
    }

    @Test
    fun testSessionUsage_differentSession_isIgnored() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                compressionCount = 1,
                latestTps = 30.0,
                sessionUsage = UsageSnapshotResponse(outputTokens = 1000, contextMax = 128000),
            )
        val usagePayload =
            mapOf(
                "usage" to
                    mapOf(
                        "compressions" to 5,
                        "context_used" to 99999L,
                    ),
            )
        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState =
                    StreamingState(
                        turnUsageBaseline = state.sessionUsage,
                        turnUsageBaselineCaptured = true,
                    ),
                event = WsEvent.SessionUsage(data = usagePayload, sessionId = "session-other"),
                currentSessionId = "session-1",
            )
        assertEquals(1, result.state.compressionCount)
        assertEquals(null, result.state.usedContextTokens)
        assertEquals(30.0, result.state.latestTps ?: 0.0, 0.001)
        assertEquals(1000L, result.state.sessionUsage?.outputTokens)
        assertTrue(result.streamingState.turnUsageBaselineCaptured)
    }

    @Test
    fun testTodoUpdated_updatesStateTodos() {
        val state = ChatUiState(currentSessionId = "session-1")
        val todos =
            listOf(
                TodoItem(id = "1", content = "Main task", status = "in_progress"),
                TodoItem(id = "2", content = "Subtask 1", status = "completed", parent = "1"),
                TodoItem(id = "3", content = "Subtask 2", status = "pending", parent = "1"),
            )
        val event = WsEvent.TodoUpdated(todos = todos, revision = 1, sessionId = "session-1")

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(3, result.state.todos.size)
        assertEquals("Main task", result.state.todos[0].content)
        assertEquals(null, result.state.todos[0].parent)
        assertEquals("1", result.state.todos[1].parent)
        assertTrue(result.state.todos[1].isCompleted)
        assertTrue(result.state.todos[1].isSubtask)
    }

    @Test
    fun testTodoUpdated_differentSession_isIgnored() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                todos = listOf(TodoItem(id = "orig", content = "Original", status = "pending")),
            )
        val event =
            WsEvent.TodoUpdated(
                todos = listOf(TodoItem(id = "new", content = "New", status = "in_progress")),
                revision = 1,
                sessionId = "session-other",
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertEquals(1, result.state.todos.size)
        assertEquals("Original", result.state.todos[0].content)
    }

    @Test
    fun testExtractTodosFromMap_preservesParentHierarchy() {
        val payload =
            mapOf(
                "todos" to
                    listOf(
                        mapOf("id" to "t1", "content" to "Root", "status" to "in_progress"),
                        mapOf("id" to "t2", "content" to "Child", "status" to "pending", "parent" to "t1"),
                    ),
            )
        val extracted = extractTodosFromMap(payload)
        assertEquals(2, extracted?.size)
        assertEquals("t1", extracted?.get(0)?.id)
        assertEquals(null, extracted?.get(0)?.parent)
        assertEquals("t2", extracted?.get(1)?.id)
        assertEquals("t1", extracted?.get(1)?.parent)
    }

    @Test
    fun testExtractTodosFromJson_preservesParentHierarchy() {
        val json =
            """{"todos":[{"id":"a","content":"Task A","status":"done"},""" +
                """{"id":"b","content":"Task B","status":"pending","parent":"a"}]}"""
        val extracted = extractTodosFromJson(json)
        assertEquals(2, extracted?.size)
        assertEquals("a", extracted?.get(0)?.id)
        assertEquals(null, extracted?.get(0)?.parent)
        assertEquals("b", extracted?.get(1)?.id)
        assertEquals("a", extracted?.get(1)?.parent)
    }

    @Test
    fun testSessionUsage_fallbackModelUpdatesActiveModelAndDenominator() {
        val initialCaps =
            com.m57.hermescontrol.data.model
                .ModelCapabilities(supports_tools = true, fast = true)
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                currentSessionModel = "openai/gpt-4o",
                currentModelCapabilities = initialCaps,
                reasoningLevel = "high",
                reasoningWireLevel = "high-effort",
                fullContextTokens = 128_000L,
            )
        val usagePayload =
            mapOf(
                "usage" to
                    mapOf(
                        "model" to "gemini-2.5-flash",
                        "context_max" to 1_000_000L,
                    ),
            )
        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = WsEvent.SessionUsage(data = usagePayload, sessionId = "session-1"),
                currentSessionId = "session-1",
            )

        assertEquals("gemini-2.5-flash", result.state.currentSessionModel)
        assertEquals(1_000_000L, result.state.fullContextTokens)
        assertEquals("high", result.state.reasoningLevel)
        assertNull(result.state.reasoningWireLevel)
        assertNull(result.state.currentModelCapabilities)
    }

    @Test
    fun testSessionUsage_fallbackModelNamespacedPreservedWithoutStaleProvider() {
        val initialCaps =
            com.m57.hermescontrol.data.model
                .ModelCapabilities(supports_tools = true)
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                currentSessionModel = "openai/gpt-4o",
                currentModelCapabilities = initialCaps,
                fullContextTokens = 128_000L,
            )
        val usagePayload =
            mapOf(
                "usage" to
                    mapOf(
                        "model" to "google/gemini-2.5-flash",
                    ),
            )
        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = WsEvent.SessionUsage(data = usagePayload, sessionId = "session-1"),
                currentSessionId = "session-1",
            )

        assertEquals("google/gemini-2.5-flash", result.state.currentSessionModel)
        assertNull(result.state.fullContextTokens)
        assertNull(result.state.currentModelCapabilities)
    }

    @Test
    fun testSessionUsage_unchangedModelPreservesQualifiedLabelAndWireState() {
        val initialCaps =
            com.m57.hermescontrol.data.model
                .ModelCapabilities(supports_tools = true)
        // Test full match, suffix match, case-insensitive match, and openrouter/anthropic/claude-3-5-sonnet with wire anthropic/claude-3-5-sonnet
        val cases =
            listOf(
                "openai/gpt-4o" to "openai/gpt-4o",
                "openai/gpt-4o" to "gpt-4o",
                "openai/gpt-4o" to "GPT-4O",
                "openrouter/anthropic/claude-3-5-sonnet" to "anthropic/claude-3-5-sonnet",
            )
        for ((currentLabel, wireModel) in cases) {
            val state =
                ChatUiState(
                    currentSessionId = "session-1",
                    currentSessionModel = currentLabel,
                    currentModelCapabilities = initialCaps,
                    reasoningLevel = "high",
                    reasoningWireLevel = "wire-high",
                    fullContextTokens = 128_000L,
                )
            val usagePayload =
                mapOf(
                    "usage" to
                        mapOf(
                            "model" to wireModel,
                        ),
                )
            val result =
                ChatWsEventReducer.reduce(
                    state = state,
                    streamingState = StreamingState(),
                    event = WsEvent.SessionUsage(data = usagePayload, sessionId = "session-1"),
                    currentSessionId = "session-1",
                )

            assertEquals(currentLabel, result.state.currentSessionModel)
            assertEquals("wire-high", result.state.reasoningWireLevel)
            assertEquals(128_000L, result.state.fullContextTokens)
            assertEquals(initialCaps, result.state.currentModelCapabilities)
        }
    }

    @Test
    fun testSessionUsage_blankOrNullModelLeavesModelUntouchedAndUpdatesIncrementalUsage() {
        val initialCaps =
            com.m57.hermescontrol.data.model
                .ModelCapabilities(supports_tools = true)
        for (blankModel in listOf(null, "", "   ")) {
            val state =
                ChatUiState(
                    currentSessionId = "session-1",
                    currentSessionModel = "openai/gpt-4o",
                    currentModelCapabilities = initialCaps,
                    reasoningWireLevel = "wire-high",
                    fullContextTokens = 128_000L,
                    sessionUsage = UsageSnapshotResponse(outputTokens = 500L),
                )
            val usageMap = mutableMapOf<String, Any?>("output" to 750L, "context_used" to 300L)
            if (blankModel != null) usageMap["model"] = blankModel
            val usagePayload = mapOf("usage" to usageMap)
            val result =
                ChatWsEventReducer.reduce(
                    state = state,
                    streamingState = StreamingState(),
                    event = WsEvent.SessionUsage(data = usagePayload, sessionId = "session-1"),
                    currentSessionId = "session-1",
                )

            assertEquals("openai/gpt-4o", result.state.currentSessionModel)
            assertEquals("wire-high", result.state.reasoningWireLevel)
            assertEquals(128_000L, result.state.fullContextTokens)
            assertEquals(initialCaps, result.state.currentModelCapabilities)
            assertEquals(750L, result.state.sessionUsage?.outputTokens)
            assertEquals(300L, result.state.usedContextTokens)
        }
    }

    @Test
    fun testSessionUsage_foreignSessionModelUpdateIsRejected() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                currentSessionModel = "openai/gpt-4o",
            )
        val usagePayload =
            mapOf(
                "usage" to
                    mapOf(
                        "model" to "foreign-fallback-model",
                    ),
            )
        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = WsEvent.SessionUsage(data = usagePayload, sessionId = "session-other"),
                currentSessionId = "session-1",
            )

        assertEquals("openai/gpt-4o", result.state.currentSessionModel)
    }

    @Test
    fun testMessageComplete_foreignSessionModelUpdateIsRejected() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                currentSessionModel = "openai/gpt-4o",
            )
        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageComplete(
                        text = "other session reply",
                        sessionId = "session-other",
                        rawPayload =
                            mapOf(
                                "usage" to
                                    mapOf(
                                        "model" to "foreign-fallback-model",
                                    ),
                            ),
                    ),
                currentSessionId = "session-1",
            )

        assertEquals("openai/gpt-4o", result.state.currentSessionModel)
    }

    @Test
    fun testMessageComplete_fallbackModelUpdatesActiveModel() {
        val initialCaps =
            com.m57.hermescontrol.data.model
                .ModelCapabilities(supports_tools = true)
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                currentSessionModel = "anthropic/claude-3-7-sonnet",
                currentModelCapabilities = initialCaps,
                fullContextTokens = 200_000L,
                reasoningLevel = "low",
                reasoningWireLevel = "clamped-low",
            )
        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageComplete(
                        text = "hello fallback",
                        sessionId = "session-1",
                        rawPayload =
                            mapOf(
                                "usage" to
                                    mapOf(
                                        "model" to "claude-3-5-haiku",
                                        "context_max" to 150_000L,
                                    ),
                            ),
                    ),
                currentSessionId = "session-1",
            )

        assertEquals("claude-3-5-haiku", result.state.currentSessionModel)
        assertEquals(150_000L, result.state.fullContextTokens)
        assertEquals("low", result.state.reasoningLevel)
        assertNull(result.state.reasoningWireLevel)
        assertNull(result.state.currentModelCapabilities)
    }

    @Test
    fun testSessionUsage_retainsCompleteSnapshotAndUpdatesConvenienceState() {
        val state = ChatUiState(currentSessionId = "session-1")
        val result =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(),
                WsEvent.SessionUsage(
                    data =
                        mapOf(
                            "usage" to
                                mapOf(
                                    "model" to "m",
                                    "input" to 1000L,
                                    "output" to 200L,
                                    "reasoning" to 50L,
                                    "prompt" to 1200L,
                                    "completion" to 200L,
                                    "total" to 1200L,
                                    "calls" to 2L,
                                    "compressions" to 3,
                                    "context_used" to 400L,
                                    "context_max" to 2000L,
                                    "avg_tps" to 42.5,
                                ),
                        ),
                    sessionId = "session-1",
                ),
                "session-1",
            )

        assertEquals(1000L, result.state.sessionUsage?.inputTokens)
        assertEquals(200L, result.state.sessionUsage?.outputTokens)
        assertEquals(3, result.state.compressionCount)
        assertEquals(400L, result.state.usedContextTokens)
        assertEquals(2000L, result.state.fullContextTokens)
        assertEquals(42.5, result.state.latestTps ?: 0.0, 0.001)
    }

    @Test
    fun testSessionUsage_partialSnapshotPreservesKnownFields() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                sessionUsage = UsageSnapshotResponse(inputTokens = 100, outputTokens = 200, contextMax = 200_000),
                fullContextTokens = 200_000,
            )
        val result =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(),
                WsEvent.SessionUsage(mapOf("usage" to mapOf("output" to 250L)), "session-1"),
                "session-1",
            )

        assertEquals(100L, result.state.sessionUsage?.inputTokens)
        assertEquals(250L, result.state.sessionUsage?.outputTokens)
        assertEquals(200_000L, result.state.sessionUsage?.contextMax)
        assertEquals(200_000L, result.state.fullContextTokens)
    }

    @Test
    fun testMessageComplete_usesBackendOutputDeltaAndFinalTps() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                sessionUsage = UsageSnapshotResponse(outputTokens = 1000),
            )
        val start = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")
        val result =
            ChatWsEventReducer.reduce(
                state,
                start.streamingState,
                WsEvent.MessageComplete(
                    text = "short",
                    sessionId = "session-1",
                    rawPayload = mapOf("usage" to mapOf("output" to 1250L, "avg_tps" to 42.5)),
                ),
                "session-1",
            )

        val message = result.state.messages.single()
        assertEquals(250, message.tokenCount)
        assertEquals(42.5, message.tps ?: 0.0, 0.001)
        assertEquals(1250L, result.state.sessionUsage?.outputTokens)
        assertTrue(!result.streamingState.turnUsageBaselineCaptured)
    }

    @Test
    fun testMessageComplete_invalidFinalTpsFallsBackToLatestValidTps() {
        fun complete(
            finalTps: Double?,
            latestTps: Double?,
        ): Double? {
            val state =
                ChatUiState(
                    currentSessionId = "session-1",
                    latestTps = latestTps,
                    sessionUsage = UsageSnapshotResponse(outputTokens = 1000),
                )
            val start =
                ChatWsEventReducer.reduce(
                    state,
                    StreamingState(),
                    WsEvent.MessageStart("session-1"),
                    "session-1",
                )
            val usage = mutableMapOf<String, Any?>("output" to 1250L)
            if (finalTps != null) usage["avg_tps"] = finalTps
            return ChatWsEventReducer
                .reduce(
                    state,
                    start.streamingState,
                    WsEvent.MessageComplete("reply", "session-1", rawPayload = mapOf("usage" to usage)),
                    "session-1",
                ).state.messages
                .single()
                .tps
        }

        assertEquals(42.5, complete(42.5, 30.0) ?: 0.0, 0.001)
        assertEquals(37.5, complete(0.0, 37.5) ?: 0.0, 0.001)
        assertEquals(37.5, complete(-2.0, 37.5) ?: 0.0, 0.001)
        assertEquals(37.5, complete(null, 37.5) ?: 0.0, 0.001)
        assertNull(complete(-2.0, null))
        assertNull(complete(0.0, -1.0))
    }

    @Test
    fun testMessageComplete_withoutBaselineFallsBackToVisibleTextEstimate() {
        val result =
            ChatWsEventReducer.reduce(
                ChatUiState(currentSessionId = "session-1"),
                StreamingState(
                    streamingMessage = ChatMessage(role = MessageRole.ASSISTANT, content = "short"),
                ),
                WsEvent.MessageComplete(
                    text = "short",
                    sessionId = "session-1",
                    rawPayload = mapOf("usage" to mapOf("output" to 1250L)),
                ),
                "session-1",
            )

        assertTrue(
            result.state.messages
                .single()
                .tokenCount != 1250,
        )
    }

    @Test
    fun testMessageComplete_counterResetDoesNotProduceNegativeOrCumulativeCount() {
        val state =
            ChatUiState(currentSessionId = "session-1", sessionUsage = UsageSnapshotResponse(outputTokens = 5000))
        val start = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")
        val result =
            ChatWsEventReducer.reduce(
                state,
                start.streamingState,
                WsEvent.MessageComplete("short", "session-1", rawPayload = mapOf("usage" to mapOf("output" to 100L))),
                "session-1",
            )

        assertTrue(
            result.state.messages
                .single()
                .tokenCount != -4900,
        )
        assertTrue(
            result.state.messages
                .single()
                .tokenCount != 100,
        )
    }

    @Test
    fun testMessageComplete_exactZeroDeltaIsNotReplacedByEstimate() {
        val state =
            ChatUiState(currentSessionId = "session-1", sessionUsage = UsageSnapshotResponse(outputTokens = 5000))
        val start = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")
        val result =
            ChatWsEventReducer.reduce(
                state,
                start.streamingState,
                WsEvent.MessageComplete("short", "session-1", rawPayload = mapOf("usage" to mapOf("output" to 5000L))),
                "session-1",
            )

        assertEquals(
            0,
            result.state.messages
                .single()
                .tokenCount,
        )
    }

    @Test
    fun testToolLoop_keepsOriginalPreTurnBaseline() {
        val state =
            ChatUiState(currentSessionId = "session-1", sessionUsage = UsageSnapshotResponse(outputTokens = 1000))
        val first = ChatWsEventReducer.reduce(state, StreamingState(), WsEvent.MessageStart("session-1"), "session-1")
        val live =
            ChatWsEventReducer.reduce(
                state.copy(sessionUsage = UsageSnapshotResponse(outputTokens = 1100)),
                first.streamingState,
                WsEvent.SessionUsage(mapOf("usage" to mapOf("output" to 1100L)), "session-1"),
                "session-1",
            )
        val second =
            ChatWsEventReducer.reduce(
                state.copy(sessionUsage = UsageSnapshotResponse(outputTokens = 1100)),
                live.streamingState.copy(streamingMessage = null),
                WsEvent.MessageStart("session-1"),
                "session-1",
            )
        val result =
            ChatWsEventReducer.reduce(
                state.copy(sessionUsage = UsageSnapshotResponse(outputTokens = 1100)),
                second.streamingState,
                WsEvent.MessageComplete("final", "session-1", rawPayload = mapOf("usage" to mapOf("output" to 1250L))),
                "session-1",
            )

        assertEquals(
            250,
            result.state.messages
                .last()
                .tokenCount,
        )
    }

    @Test
    fun testMessageComplete_blankVisibleTextStillStoresFinalUsageAndClearsBaseline() {
        val orphan = ChatMessage(role = MessageRole.ASSISTANT, content = "already shown", id = "orphan")
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                messages = listOf(orphan),
                sessionUsage = UsageSnapshotResponse(outputTokens = 1000),
            )
        val streaming =
            StreamingState(
                streamingMessage = orphan,
                sealedOrphanIds = listOf("orphan"),
                turnUsageBaseline = state.sessionUsage,
                turnUsageBaselineCaptured = true,
            )
        val result =
            ChatWsEventReducer.reduce(
                state,
                streaming,
                WsEvent.MessageComplete(
                    "already shown",
                    "session-1",
                    rawPayload = mapOf("usage" to mapOf("output" to 1300L)),
                ),
                "session-1",
            )

        assertEquals(1300L, result.state.sessionUsage?.outputTokens)
        assertTrue(result.state.messages.none { it.id != "orphan" })
        assertTrue(!result.streamingState.turnUsageBaselineCaptured)
    }

    @Test
    fun testStatusUpdate_compressingState() {
        val initialMessage = ChatMessage(role = MessageRole.USER, content = "hello")
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                messages = listOf(initialMessage),
                isCompressing = false,
                compressionStatus = null,
            )
        val event =
            WsEvent.StatusUpdate(
                status = null,
                data =
                    mapOf(
                        "kind" to "compressing",
                        "text" to "⏳ Compressing context...",
                    ),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertTrue(result.state.isCompressing)
        assertEquals("⏳ Compressing context...", result.state.compressionStatus)
        assertEquals(listOf(initialMessage), result.state.messages)
    }

    @Test
    fun testStatusUpdate_compactingState() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                isCompressing = false,
                compressionStatus = null,
            )
        val event =
            WsEvent.StatusUpdate(
                status = null,
                data =
                    mapOf(
                        "kind" to "compacting",
                        "text" to "🗜️ Compacting...",
                    ),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertTrue(result.state.isCompressing)
        assertEquals("🗜️ Compacting...", result.state.compressionStatus)
    }

    @Test
    fun testStatusUpdate_compactedState() {
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                isCompressing = true,
                compressionStatus = "🗜️ Compacting...",
            )
        val event =
            WsEvent.StatusUpdate(
                status = null,
                data =
                    mapOf(
                        "kind" to "compacted",
                        "text" to "Finished",
                    ),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertFalse(result.state.isCompressing)
        // Accepts either "Finished" or null if cleared
        assertTrue(result.state.compressionStatus == "Finished" || result.state.compressionStatus == null)
    }

    @Test
    fun testStatusUpdate_unrelatedKindIgnored() {
        val initialMessages = listOf(ChatMessage(role = MessageRole.USER, content = "test"))
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                messages = initialMessages,
                isCompressing = false,
                compressionStatus = "idle",
            )
        val event =
            WsEvent.StatusUpdate(
                status = null,
                data =
                    mapOf(
                        "kind" to "other",
                        "text" to "Something else",
                    ),
            )

        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event = event,
                currentSessionId = "session-1",
            )

        assertFalse(result.state.isCompressing)
        assertEquals("idle", result.state.compressionStatus)
        assertEquals(initialMessages, result.state.messages)
    }

    @Test
    fun messageReactionPaintsOnlyTheRowWithTheMatchingServerId() {
        val target = ChatMessage(id = "a", role = MessageRole.USER, content = "hi", serverRowId = 7L)
        val other = ChatMessage(id = "b", role = MessageRole.ASSISTANT, content = "yo", serverRowId = 8L)
        val state = ChatUiState(currentSessionId = "s", messages = listOf(target, other))
        val reactions = listOf(MessageReaction("\u2764\uFE0F", "agent"))
        val result =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(),
                WsEvent.MessageReactionUpdated(7L, reactions, "user", "s"),
                "s",
            )
        assertEquals(reactions, result.state.messages[0].reactions)
        assertTrue(
            result.state.messages[1]
                .reactions
                .isEmpty(),
        )
        val retracted =
            ChatWsEventReducer.reduce(
                result.state,
                result.streamingState,
                WsEvent.MessageReactionUpdated(7L, emptyList(), "user", "s"),
                "s",
            )
        assertTrue(
            retracted.state.messages[0]
                .reactions
                .isEmpty(),
        )
    }

    @Test
    fun messageReactionForUnknownRowOrOtherSessionIsIgnored() {
        val msg = ChatMessage(id = "a", role = MessageRole.USER, content = "hi", serverRowId = 7L)
        val state = ChatUiState(currentSessionId = "s", messages = listOf(msg))
        val reactions = listOf(MessageReaction("\uD83D\uDC4D", "agent"))
        val unknownRow =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(),
                WsEvent.MessageReactionUpdated(99L, reactions, "user", "s"),
                "s",
            )
        assertEquals(state, unknownRow.state)
        val otherSession =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(),
                WsEvent.MessageReactionUpdated(7L, reactions, "user", "zzz"),
                "s",
            )
        assertEquals(state, otherSession.state)
    }

    // ── #1696: MEDIA directives derive inside the reduction, on every seal path ──

    private val mediaRaw = "Mock ready\nMEDIA:/opt/data/mock.png"

    @Test
    fun messageCompleteAttachesMediaInSameReduction() {
        val state = ChatUiState(currentSessionId = "s")
        val result =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(
                    streamingMessage = ChatMessage(id = "m1", role = MessageRole.ASSISTANT, content = mediaRaw),
                ),
                WsEvent.MessageComplete(mediaRaw, "s"),
                "s",
                mediaUrl = { "gw://$it" },
            )

        val sealed = result.state.messages.single()
        assertEquals("Mock ready", sealed.content)
        assertEquals(listOf("gw:///opt/data/mock.png"), sealed.attachments?.map { it.uri })
        assertEquals(mediaRaw, sealed.persistedContent)
        val persisted = result.effects.filterIsInstance<ReducerEffect.PersistMessage>().single()
        assertEquals(mediaRaw, persisted.message.persistedContent)
        assertEquals("Mock ready", persisted.message.content)
    }

    @Test
    fun messageDoneAttachesMedia() {
        val state = ChatUiState(currentSessionId = "s")
        val result =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(
                    streamingMessage = ChatMessage(id = "m1", role = MessageRole.ASSISTANT, content = mediaRaw),
                ),
                WsEvent.MessageDone("s"),
                "s",
                mediaUrl = { "gw://$it" },
            )

        val sealed = result.state.messages.single()
        assertEquals("Mock ready", sealed.content)
        assertEquals(listOf("gw:///opt/data/mock.png"), sealed.attachments?.map { it.uri })
    }

    @Test
    fun toolStartSealsStreamingMediaOrphanWithAttachment() {
        val state = ChatUiState(currentSessionId = "s")
        val result =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(
                    streamingMessage = ChatMessage(id = "m1", role = MessageRole.ASSISTANT, content = mediaRaw),
                ),
                WsEvent.ToolStart(name = "terminal", data = mapOf("tool_id" to "c1"), sessionId = "s"),
                "s",
                mediaUrl = { "gw://$it" },
            )

        val orphan = result.state.messages.first { it.id == "m1" }
        assertEquals("Mock ready", orphan.content)
        assertEquals(listOf("gw:///opt/data/mock.png"), orphan.attachments?.map { it.uri })
        val persisted = result.effects.filterIsInstance<ReducerEffect.PersistMessage>().first { it.message.id == "m1" }
        assertEquals(mediaRaw, persisted.message.persistedContent)
    }

    @Test
    fun messageStartSealsStreamingMediaOrphanWithAttachment() {
        val state = ChatUiState(currentSessionId = "s")
        val result =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(
                    streamingMessage = ChatMessage(id = "m1", role = MessageRole.ASSISTANT, content = mediaRaw),
                ),
                WsEvent.MessageStart("s"),
                "s",
                mediaUrl = { "gw://$it" },
            )

        val orphan = result.state.messages.single { it.id == "m1" }
        assertEquals("Mock ready", orphan.content)
        assertEquals(listOf("gw:///opt/data/mock.png"), orphan.attachments?.map { it.uri })
    }

    @Test
    fun interruptPartialKeepsMediaAttached() {
        val state = ChatUiState(currentSessionId = "s")
        val result =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(
                    streamingMessage = ChatMessage(id = "m1", role = MessageRole.ASSISTANT, content = mediaRaw),
                ),
                WsEvent.MessageComplete("Operation interrupted.", "s"),
                "s",
                mediaUrl = { "gw://$it" },
            )

        val partial = result.state.messages.first { it.id == "m1" }
        assertEquals("Mock ready", partial.content)
        assertEquals(listOf("gw:///opt/data/mock.png"), partial.attachments?.map { it.uri })
    }

    @Test
    fun completeAfterMediaOrphanDoesNotRepeatCommentary() {
        // The complete payload re-carries the sealed orphan's raw text, so the
        // sealed-prefix strip must compare against persistedContent (#1696) —
        // leaving the final bubble with only the not-yet-rendered part.
        val rawWithNewline = "Mock ready\nMEDIA:/opt/data/mock.png\n"
        val state = ChatUiState(currentSessionId = "s")
        val sealed =
            ChatWsEventReducer.reduce(
                state,
                StreamingState(
                    streamingMessage = ChatMessage(id = "m1", role = MessageRole.ASSISTANT, content = rawWithNewline),
                ),
                WsEvent.ToolStart(name = "terminal", data = mapOf("tool_id" to "c1"), sessionId = "s"),
                "s",
                mediaUrl = { "gw://$it" },
            )
        val complete =
            ChatWsEventReducer.reduce(
                sealed.state,
                sealed.streamingState,
                WsEvent.MessageComplete(rawWithNewline + "Done.", "s"),
                "s",
                mediaUrl = { "gw://$it" },
            )

        val final = complete.state.messages.first { it.id != "m1" && it.role == MessageRole.ASSISTANT }
        assertEquals("Done.", final.content)
    }

    // ── Review follow-up (#1700): interrupt/late-completion and failed-reply media ──

    @Test
    fun lateCompletionAfterInterruptSealedMediaKeepsTheAuthoritativeText() {
        // An interrupt acknowledgement seals the streaming media row via
        // sealStreamingMessageIfAny: visible text stripped, raw kept in
        // persistedContent, attachment attached. A late completion then
        // re-carries the directive PLUS new authoritative text — the fresh
        // payload must win, never the stale raw projection.
        val sealedPartial =
            ChatMessage(
                id = "m1",
                role = MessageRole.ASSISTANT,
                content = "Mock ready",
                persistedContent = "Mock ready\nMEDIA:/opt/data/mock.png",
                attachments =
                    listOf(
                        Attachment(
                            uri = "gw:///opt/data/mock.png",
                            name = "mock.png",
                            mimeType = "image/png",
                            source = AttachmentSource.GATEWAY,
                        ),
                    ),
            )
        val completionText = "Mock ready\nMEDIA:/opt/data/mock.png\nFinal authoritative text"
        val result =
            ChatWsEventReducer.reduce(
                ChatUiState(currentSessionId = "s"),
                StreamingState(interruptedMessage = sealedPartial),
                WsEvent.MessageComplete(completionText, "s"),
                "s",
                mediaUrl = { "gw://$it" },
            )

        val final = result.state.messages.last { it.role == MessageRole.ASSISTANT }
        assertFalse(final.content.contains("MEDIA:"))
        assertTrue(final.content.contains("Mock ready"))
        assertTrue(final.content.contains("Final authoritative text"))
        assertEquals(completionText, final.persistedContent)
        assertEquals(1, final.attachments?.size)
    }

    @Test
    fun failedReplyPartialDerivesMediaWithoutPersisting() {
        val result =
            ChatWsEventReducer.reduce(
                ChatUiState(currentSessionId = "s"),
                StreamingState(
                    streamingMessage =
                        ChatMessage(
                            id = "m1",
                            role = MessageRole.ASSISTANT,
                            content = "Chart incoming\nMEDIA:/opt/data/chart.png",
                        ),
                ),
                WsEvent.MessageComplete(
                    "Chart incoming\nMEDIA:/opt/data/chart.png",
                    "s",
                    rawPayload = mapOf("status" to "error", "partial" to true, "error" to "gateway blew up"),
                ),
                "s",
                mediaUrl = { "gw://$it" },
            )

        val partial = result.state.messages.last { it.role == MessageRole.ASSISTANT }
        assertEquals("Chart incoming", partial.content)
        assertEquals(listOf("gw:///opt/data/chart.png"), partial.attachments?.map { it.uri })
        // Failed-reply projections stay transient: nothing reaches Room.
        assertTrue(result.effects.none { it is ReducerEffect.PersistMessage })
    }

    @Test
    fun retainedReplyFailureDerivesMediaWithoutPersisting() {
        val result =
            ChatWsEventReducer.reduceRetainedReplyFailure(
                ChatUiState(currentSessionId = "s"),
                mapOf(
                    "status" to "error",
                    "assistant" to "Chart incoming\nMEDIA:/opt/data/chart.png",
                ),
                "s",
                mediaUrl = { "gw://$it" },
            )

        val partial = result.state.messages.last { it.role == MessageRole.ASSISTANT }
        assertEquals("Chart incoming", partial.content)
        assertEquals(listOf("gw:///opt/data/chart.png"), partial.attachments?.map { it.uri })
        assertTrue(result.effects.none { it is ReducerEffect.PersistMessage })
    }

    @Test
    fun retainedReplyFailureDoesNotOverwriteCurrentModelWindowOrCapabilities() {
        val initialCaps =
            com.m57.hermescontrol.data.model
                .ModelCapabilities(supports_tools = true)
        val state =
            ChatUiState(
                currentSessionId = "session-1",
                currentSessionModel = "anthropic/claude-3-7-sonnet",
                currentModelCapabilities = initialCaps,
                fullContextTokens = 200_000L,
            )
        val inflight =
            mapOf(
                "status" to "error",
                "assistant" to "Failed turn",
                "usage" to
                    mapOf(
                        "model" to "old-historical-model",
                        "context_max" to 32_000L,
                    ),
            )
        val result =
            ChatWsEventReducer.reduceRetainedReplyFailure(
                state,
                inflight,
                "session-1",
            )

        // Historical error usage must NOT overwrite resumed authoritative model/window/capabilities
        assertEquals("anthropic/claude-3-7-sonnet", result.state.currentSessionModel)
        assertEquals(200_000L, result.state.fullContextTokens)
        assertEquals(initialCaps, result.state.currentModelCapabilities)
        assertTrue(result.state.replyFailureProjection != null)
    }

    // ── #459: tool.complete keeps the top-level image_path ────────────

    @Test
    fun toolComplete_keepsTopLevelImagePathInStoredContent() {
        val started =
            ChatWsEventReducer.reduce(
                ChatUiState(currentSessionId = "session-1"),
                StreamingState(),
                WsEvent.ToolStart("vision_analyze", mapOf("tool_id" to "call-1"), "session-1"),
                "session-1",
            )

        val completed =
            ChatWsEventReducer.reduce(
                started.state,
                started.streamingState,
                WsEvent.ToolComplete(
                    name = "vision_analyze",
                    data =
                        mapOf(
                            "tool_id" to "call-1",
                            "result" to mapOf("description" to "A cat"),
                            "image_path" to "/tmp/photo.png",
                        ),
                    sessionId = "session-1",
                ),
                "session-1",
            )

        val stored = completed.state.messages.single()
        assertEquals(ToolStatus.COMPLETED, stored.toolStatus)
        assertTrue(stored.content.contains("\"image_path\":\"/tmp/photo.png\""))
        assertEquals(
            "/tmp/photo.png",
            parseToolOutput(stored.content, "vision_analyze", false)?.imageUrl,
        )
    }
}
