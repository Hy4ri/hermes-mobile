package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.ws.EventParser
import com.m57.hermescontrol.data.ws.JsonRpcResponse
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.toJsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerUserPromptTest {
    private val mediaUrl: (String) -> String? = { path -> "gw://$path" }

    @Test
    fun parsesMessageStartPeerPromptAndAutomationFields() {
        val response =
            JsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "message.start",
                        "session_id" to "s1",
                        "payload" to
                            mapOf(
                                "turn_id" to "turn-42",
                                "user_text" to "Why is this failing?",
                                "user_attachment_refs" to listOf("@image:/tmp/hermes/err-1.png", "  "),
                                "user_submission_id" to "mob-42",
                                "user_prompt_deferred" to false,
                                "user_prompt_batch" to false,
                                "display_kind" to null,
                            ),
                    ).toJsonElement() as JsonObject,
            )

        val event = EventParser.parse(response) as WsEvent.MessageStart
        assertEquals("s1", event.sessionId)
        assertEquals("turn-42", event.turnId)
        assertEquals("Why is this failing?", event.userText)
        assertEquals(listOf("@image:/tmp/hermes/err-1.png"), event.userAttachmentRefs)
        assertEquals("mob-42", event.userSubmissionId)
        assertFalse(event.userPromptDeferred)
        assertFalse(event.userPromptBatch)
        assertNull(event.displayKind)
    }

    @Test
    fun appendsPeerPromptWithDedupedAttachmentsAndBindsRowIdWithoutHydration() {
        val initial =
            ChatUiState(
                currentSessionId = "s1",
                messages =
                    listOf(
                        ChatMessage(id = "rest-s1-1", role = MessageRole.USER, content = "Earlier", serverRowId = 1L),
                        ChatMessage(
                            id = "rest-s1-2",
                            role = MessageRole.ASSISTANT,
                            content = "Earlier reply",
                            serverRowId = 2L,
                        ),
                    ),
            )

        val startResult =
            ChatWsEventReducer.reduce(
                state = initial,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageStart(
                        sessionId = "s1",
                        turnId = "turn-peer-1",
                        userText = "Why is this failing?\n@image:/tmp/hermes/error-1.png",
                        userAttachmentRefs =
                            listOf(
                                "@image:/tmp/hermes/error-1.png",
                                "@image:\"/tmp/hermes/error 2.png\"",
                                "@file:/tmp/hermes/log.txt",
                            ),
                        userSubmissionId = "desk-1",
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        val users = startResult.state.messages.filter { it.role == MessageRole.USER }
        assertEquals(2, users.size)
        val peer = users[1]
        assertEquals("user-desk-1", peer.id)
        assertEquals("desk-1", peer.submissionId)
        assertEquals("Why is this failing?", peer.content)
        assertEquals(
            listOf("gw:///tmp/hermes/error-1.png", "gw:///tmp/hermes/error 2.png", "gw:///tmp/hermes/log.txt"),
            peer.attachments?.map { it.uri },
        )
        assertTrue(
            startResult.effects.any { it is ReducerEffect.PersistMessage && it.message.id == "user-desk-1" },
        )

        val completeResult =
            ChatWsEventReducer.reduce(
                state = startResult.state,
                streamingState = startResult.streamingState,
                event =
                    WsEvent.MessageComplete(
                        text = "Token expired.",
                        sessionId = "s1",
                        rawPayload =
                            mapOf(
                                "text" to "Token expired.",
                                "persisted_turn" to
                                    mapOf(
                                        "complete" to true,
                                        "user_row_id" to 3,
                                        "user_row_ids" to listOf(3),
                                        "final_assistant_row_id" to 4,
                                        "submission_id" to "desk-1",
                                    ),
                            ),
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        val settledPeer = completeResult.state.messages.first { it.id == "user-desk-1" }
        assertEquals(3L, settledPeer.serverRowId)
        assertTrue(completeResult.effects.none { it is ReducerEffect.SyncCurrentSession })
    }

    @Test
    fun liftsWholeLineAbsoluteMediaOutsideFencesAndKeepsFencedCodeIntact() {
        val rawText =
            """
            Voice note attached
            MEDIA:/tmp/voice/note.ogg
            @file:voice/note.ogg
            ```
            MEDIA:/tmp/inside-code.png
            ```
            """.trimIndent()

        val extracted = PeerUserPrompt.extractContent(rawText, emptyList())
        assertEquals(listOf("/tmp/voice/note.ogg"), extracted.attachmentPaths)
        assertTrue(extracted.text.contains("Voice note attached"))
        assertTrue(extracted.text.contains("MEDIA:/tmp/inside-code.png"))
        assertFalse(extracted.text.contains("MEDIA:/tmp/voice/note.ogg"))
        assertFalse(extracted.text.contains("@file:voice/note.ogg"))
    }

    @Test
    fun queuedDrainAvoidsUserQueuedNamespaceAndBindsBySubmissionId() {
        val initial = ChatUiState(currentSessionId = "s1")
        val startResult =
            ChatWsEventReducer.reduce(
                state = initial,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageStart(
                        sessionId = "s1",
                        turnId = "drain-1",
                        userText = "Next",
                        userSubmissionId = "queued-123-abc",
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        val peer = startResult.state.messages.single()
        assertEquals("user-peer-drain-1", peer.id)
        assertFalse(peer.id.startsWith("user-queued-"))
        assertEquals("queued-123-abc", peer.submissionId)

        val completeResult =
            ChatWsEventReducer.reduce(
                state = startResult.state,
                streamingState = startResult.streamingState,
                event =
                    WsEvent.MessageComplete(
                        text = "Done",
                        sessionId = "s1",
                        rawPayload =
                            mapOf(
                                "text" to "Done",
                                "persisted_turn" to
                                    mapOf(
                                        "complete" to true,
                                        "user_row_id" to 1,
                                        "user_row_ids" to listOf(1),
                                        "final_assistant_row_id" to 2,
                                        "submission_id" to "queued-123-abc",
                                    ),
                            ),
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertEquals(
            1L,
            completeResult.state.messages
                .first { it.id == "user-peer-drain-1" }
                .serverRowId,
        )
        assertTrue(completeResult.effects.none { it is ReducerEffect.SyncCurrentSession })
    }

    @Test
    fun doesNotDuplicateLocalOptimisticBubbleOrHydrateOnNormalLocalSend() {
        val localBubble =
            ChatMessage(
                id = "mob-local-uuid",
                role = MessageRole.USER,
                content = "Local prompt",
                messageProvenance = MessageProvenance.LOCAL_PENDING,
            )
        val initial = ChatUiState(currentSessionId = "s1", messages = listOf(localBubble), isSending = true)

        val startResult =
            ChatWsEventReducer.reduce(
                state = initial,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageStart(
                        sessionId = "s1",
                        turnId = "turn-local-1",
                        userText = "Local prompt",
                        userSubmissionId = "mob-local-uuid",
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertEquals(1, startResult.state.messages.count { it.role == MessageRole.USER })

        val completeResult =
            ChatWsEventReducer.reduce(
                state = startResult.state,
                streamingState = startResult.streamingState,
                event =
                    WsEvent.MessageComplete(
                        text = "Done.",
                        sessionId = "s1",
                        rawPayload =
                            mapOf(
                                "text" to "Done.",
                                "persisted_turn" to
                                    mapOf(
                                        "complete" to true,
                                        "user_row_id" to 10,
                                        "user_row_ids" to listOf(10),
                                        "final_assistant_row_id" to 11,
                                        "submission_id" to "mob-local-uuid",
                                    ),
                            ),
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertEquals(1, completeResult.state.messages.count { it.role == MessageRole.USER })
        assertEquals(
            10L,
            completeResult.state.messages
                .first { it.id == "mob-local-uuid" }
                .serverRowId,
        )
        assertTrue(completeResult.effects.none { it is ReducerEffect.SyncCurrentSession })
    }

    @Test
    fun appendsPeerPromptAheadOfPendingLocalSendWithoutStealingLocalRowId() {
        val localDraft =
            ChatMessage(
                id = "mob-draft-1",
                role = MessageRole.USER,
                content = "Mobile draft",
                messageProvenance = MessageProvenance.LOCAL_PENDING,
            )
        val initial = ChatUiState(currentSessionId = "s1", messages = listOf(localDraft), isSending = true)

        val startResult =
            ChatWsEventReducer.reduce(
                state = initial,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageStart(
                        sessionId = "s1",
                        turnId = "turn-desk-first",
                        userText = "Desktop landed first",
                        userSubmissionId = "desk-first",
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        val users = startResult.state.messages.filter { it.role == MessageRole.USER }
        assertEquals(listOf("mob-draft-1", "user-desk-first"), users.map { it.id })

        val completeResult =
            ChatWsEventReducer.reduce(
                state = startResult.state,
                streamingState = startResult.streamingState,
                event =
                    WsEvent.MessageComplete(
                        text = "Desktop reply",
                        sessionId = "s1",
                        rawPayload =
                            mapOf(
                                "text" to "Desktop reply",
                                "persisted_turn" to
                                    mapOf(
                                        "complete" to true,
                                        "user_row_id" to 4,
                                        "user_row_ids" to listOf(4),
                                        "final_assistant_row_id" to 5,
                                        "submission_id" to "desk-first",
                                    ),
                            ),
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertNull(
            completeResult.state.messages
                .first { it.id == "mob-draft-1" }
                .serverRowId,
        )
        assertEquals(
            4L,
            completeResult.state.messages
                .first { it.id == "user-desk-first" }
                .serverRowId,
        )
    }

    @Test
    fun doesNotDuplicateUserPromptOnRegenerateWithTrailingSystemNotice() {
        val initial =
            ChatUiState(
                currentSessionId = "s1",
                isSending = true,
                messages =
                    listOf(
                        ChatMessage(
                            id = "rest-s1-1",
                            role = MessageRole.USER,
                            content = "Explain this",
                            serverRowId = 1L,
                        ),
                        ChatMessage(id = "btw-1", role = MessageRole.SYSTEM, content = "/btw note"),
                    ),
            )

        val startResult =
            ChatWsEventReducer.reduce(
                state = initial,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageStart(
                        sessionId = "s1",
                        turnId = "turn-regen-1",
                        userText = "Explain this",
                        userSubmissionId = "regen-1",
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertEquals(1, startResult.state.messages.count { it.role == MessageRole.USER })
    }

    @Test
    fun deferredPeerPromptAndBatchPromptTriggerPostTurnSyncWithoutMisbinding() {
        val localDraft =
            ChatMessage(
                id = "mob-batch-1",
                role = MessageRole.USER,
                content = "First queued send",
                messageProvenance = MessageProvenance.LOCAL_PENDING,
            )
        val initial = ChatUiState(currentSessionId = "s1", messages = listOf(localDraft))

        val startResult =
            ChatWsEventReducer.reduce(
                state = initial,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageStart(
                        sessionId = "s1",
                        turnId = "turn-batch",
                        userSubmissionId = "mob-batch-1",
                        userPromptDeferred = true,
                        userPromptBatch = true,
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertTrue(startResult.streamingState.deferredBatchPrompt)
        assertEquals(1, startResult.state.messages.count { it.role == MessageRole.USER })

        val completeResult =
            ChatWsEventReducer.reduce(
                state = startResult.state,
                streamingState = startResult.streamingState,
                event =
                    WsEvent.MessageComplete(
                        text = "Answered both sends.",
                        sessionId = "s1",
                        rawPayload =
                            mapOf(
                                "text" to "Answered both sends.",
                                "persisted_turn" to
                                    mapOf(
                                        "complete" to true,
                                        "user_row_id" to 50,
                                        "user_row_ids" to listOf(50),
                                        "final_assistant_row_id" to 51,
                                        "submission_id" to "mob-batch-1",
                                    ),
                            ),
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertNull(
            completeResult.state.messages
                .first { it.id == "mob-batch-1" }
                .serverRowId,
        )
        assertTrue(completeResult.effects.any { it is ReducerEffect.SyncCurrentSession })
    }

    @Test
    fun missingPersistedUserRowFromPeerSteerTriggersSync() {
        val local = ChatMessage(id = "mob-1", role = MessageRole.USER, content = "First", serverRowId = 20L)
        val initial = ChatUiState(currentSessionId = "s1", messages = listOf(local))

        val completeResult =
            ChatWsEventReducer.reduce(
                state = initial,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageComplete(
                        text = "Switched gears.",
                        sessionId = "s1",
                        rawPayload =
                            mapOf(
                                "text" to "Switched gears.",
                                "persisted_turn" to
                                    mapOf(
                                        "complete" to true,
                                        "user_row_id" to 20,
                                        "user_row_ids" to listOf(20, 21),
                                        "final_assistant_row_id" to 22,
                                        "submission_id" to "mob-1",
                                    ),
                            ),
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertTrue(completeResult.effects.any { it is ReducerEffect.SyncCurrentSession })
    }

    @Test
    fun automationNoticeCreatesSingleMarkerCardAndIgnoresReplay() {
        val initial = ChatUiState(currentSessionId = "s1")
        val noticeEvent =
            WsEvent.MessageStart(
                sessionId = "s1",
                turnId = "auto-turn-9",
                displayKind = DisplayKind.ASYNC_DELEGATION_COMPLETE,
                displayText = "2 delegated tasks finished",
                text = "[Delegation completed raw body]",
                userText = "Should never become a user bubble",
            )

        val first =
            ChatWsEventReducer.reduce(
                state = initial,
                streamingState = StreamingState(),
                event = noticeEvent,
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )
        val second =
            ChatWsEventReducer.reduce(
                state = first.state,
                streamingState = first.streamingState,
                event = noticeEvent,
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertEquals(1, second.state.messages.size)
        val card = second.state.messages.single()
        assertEquals("synthetic-system-turn-auto-turn-9", card.id)
        assertEquals(DisplayKind.ASYNC_DELEGATION_COMPLETE, card.displayKind)
        assertEquals("[Delegation completed raw body]", card.content)
    }

    @Test
    fun lateMessageStartOnAdoptedRunningTurnDoesNotDuplicateHydratedPrompt() {
        val initial =
            ChatUiState(
                currentSessionId = "s1",
                isAgentTyping = true,
                messages =
                    listOf(
                        ChatMessage(
                            id = "rest-s1-1",
                            role = MessageRole.USER,
                            content = "Desktop prompt",
                            serverRowId = 1L,
                        ),
                    ),
            )

        val startResult =
            ChatWsEventReducer.reduce(
                state = initial,
                streamingState = StreamingState(),
                event =
                    WsEvent.MessageStart(
                        sessionId = "s1",
                        turnId = "turn-adopted-1",
                        userText = "Desktop prompt",
                        userSubmissionId = "desk-adopted-1",
                    ),
                currentSessionId = "s1",
                mediaUrl = mediaUrl,
            )

        assertEquals(1, startResult.state.messages.count { it.role == MessageRole.USER })
    }

    @Test
    fun parsesMessageStartAutomationDisplayFields() {
        val response =
            JsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "message.start",
                        "session_id" to "s1",
                        "admission_id" to "adm-7",
                        "payload" to
                            mapOf(
                                "turn_id" to "turn-proc-1",
                                "display_kind" to "process_complete",
                                "display_text" to "Build finished",
                                "notification_category" to "background",
                                "text" to "Process exited 0",
                            ),
                    ).toJsonElement() as JsonObject,
            )

        val event = EventParser.parse(response) as WsEvent.MessageStart
        assertEquals("turn-proc-1", event.turnId)
        assertEquals("process_complete", event.displayKind)
        assertEquals("Build finished", event.displayText)
        assertEquals("background", event.notificationCategory)
        assertEquals("Process exited 0", event.text)
        assertEquals("adm-7", event.admissionId)
    }
}
