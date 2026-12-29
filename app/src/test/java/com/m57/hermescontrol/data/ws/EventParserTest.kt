package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.MessageReaction
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@Suppress("FunctionName")
private fun createJsonRpcResponse(
    jsonrpc: String,
    id: String?,
    result: Any? = null,
    error: JsonRpcError? = null,
    method: String? = null,
    params: Any? = null,
): JsonRpcResponse =
    JsonRpcResponse(
        jsonrpc = jsonrpc,
        id = id,
        result = result?.toJsonElement(),
        error = error,
        method = method,
        params = params?.toJsonElement() as? JsonObject,
    )

class EventParserTest {
    @Before
    fun setUp() {
        mockkStatic(android.util.Log::class)
        every { android.util.Log.w(any<String>(), any<String>()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun testParseServerRequest_withIdAndMethod_isNotRpcResult() {
        val event =
            EventParser.parse(
                createJsonRpcResponse(
                    jsonrpc = "2.0",
                    id = "srq-123",
                    method = "clarify",
                    params = mapOf("session_id" to "session-1", "question" to "Continue?"),
                ),
            )

        assertTrue(event is WsEvent.ServerRequest)
        assertFalse(event is WsEvent.RpcResult)
        val request = event as WsEvent.ServerRequest
        assertEquals("srq-123", request.id)
        assertEquals("clarify", request.method)
        assertEquals("session-1", request.params["session_id"])
        assertEquals("Continue?", request.params["question"])
    }

    @Test
    fun testParseRequestCancel_notification_returnsCancellationEvent() {
        val event =
            EventParser.parse(
                createJsonRpcResponse(
                    jsonrpc = "2.0",
                    id = null,
                    method = "event",
                    params =
                        mapOf(
                            "type" to "request.cancel",
                            "session_id" to "session-1",
                            "payload" to
                                mapOf(
                                    "id" to "srq-123",
                                    "method" to "clarify",
                                    "reason" to "timeout",
                                ),
                        ),
                ),
            )

        assertTrue(event is WsEvent.ServerRequestCancelled)
        val cancelled = event as WsEvent.ServerRequestCancelled
        assertEquals("srq-123", cancelled.id)
        assertEquals("clarify", cancelled.method)
        assertEquals("timeout", cancelled.reason)
        assertEquals("session-1", cancelled.sessionId)
    }

    @Test
    fun testParseGroupsChanged_readsRoomIdsAndBroadcastId() {
        fun parse(payload: Map<String, Any?>?) =
            EventParser.parse(
                createJsonRpcResponse(
                    jsonrpc = "2.0",
                    id = null,
                    result = null,
                    error = null,
                    method = "event",
                    params = mapOf("type" to "groups.changed", "payload" to payload),
                ),
            )

        assertEquals(
            WsEvent.GroupsChanged(listOf("r1", "r2"), "b-1"),
            parse(mapOf("room_ids" to listOf("r1", "r2"), "broadcast_id" to "b-1")),
        )
        assertEquals(WsEvent.GroupsChanged(null, null), parse(mapOf("broadcast_id" to "")))
        assertEquals(WsEvent.GroupsChanged(null, null), parse(null))
    }

    @Test
    fun testParseChangeEvents_returnsChangeEvent() {
        // Issue #784: gateway broadcasts change events. All must map to
        // ChangeEvent with the type preserved and the payload attached.
        // #1562: projects.changed added; #2005: pet.changed added.
        val cases =
            mapOf(
                "cron.changed" to mapOf("a" to "1"),
                "sessions.changed" to mapOf("b" to "2"),
                "platforms.changed" to mapOf("c" to "3"),
                "pairing.changed" to mapOf("d" to "4"),
                "projects.changed" to mapOf("e" to "5"),
                "pet.changed" to mapOf("enabled" to true, "slug" to "boba", "spritesheetRevision" to "1:2"),
            )
        cases.forEach { (type, payload) ->
            val response =
                createJsonRpcResponse(
                    jsonrpc = "2.0",
                    id = null,
                    result = null,
                    error = null,
                    method = "event",
                    params = mapOf("type" to type, "payload" to payload),
                )
            val event = EventParser.parse(response)
            assertTrue("expected ChangeEvent for $type, got $event", event is WsEvent.ChangeEvent)
            val changeEvent = event as WsEvent.ChangeEvent
            assertEquals(type, changeEvent.type)
            assertEquals(payload, changeEvent.data)
        }
    }

    @Test
    fun testParseMessageToken_withSessionIdInParams_returnsMessageTokenEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "message.token",
                        "session_id" to "session-params-1",
                        "payload" to mapOf("text" to "hello"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.MessageToken)
        val tokenEvent = event as WsEvent.MessageToken
        assertEquals("hello", tokenEvent.token)
        assertEquals("session-params-1", tokenEvent.sessionId)
    }

    @Test
    fun clarify1779_parsesCanonicalOwnerPromptAndSettled() {
        val request =
            EventParser.parseParams(
                mapOf(
                    "type" to "clarify.request",
                    "session_id" to "s1",
                    "payload" to
                        mapOf(
                            "kind" to "clarify",
                            "prompt_id" to "prompt-9",
                            "execution_generation" to 5,
                            "question" to "Fix now?",
                            "choices" to listOf("Yes", "No"),
                            "multi_select" to false,
                        ),
                ),
            ) as WsEvent.ClarifyRequest
        assertEquals("prompt-9", request.clarifyId)
        assertEquals(5, request.executionGeneration)
        assertEquals("Fix now?", request.text)

        val settled =
            EventParser.parseParams(
                mapOf(
                    "type" to "clarify.settled",
                    "session_id" to "s1",
                    "payload" to mapOf("prompt_id" to "prompt-9", "execution_generation" to 5),
                ),
            )
        assertEquals(WsEvent.ClarifyExpire("prompt-9", "s1", settled = true), settled)
    }

    @Test
    fun testParseClarifyRequest_withQuestionFields_parsesSuccessfully() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "clarify.request",
                        "payload" to
                            mapOf(
                                "question" to "Which environment?",
                                "choices" to listOf("staging", "production"),
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ClarifyRequest)
        val clarifyEvent = event as WsEvent.ClarifyRequest
        assertEquals("Which environment?", clarifyEvent.text)
        assertEquals(listOf("staging", "production"), clarifyEvent.options)
    }

    @Test
    fun testParseClarifyRequest_withBatchQuestions_parsesSuccessfully() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "clarify.request",
                        "payload" to
                            mapOf(
                                "request_id" to "req-batch-1",
                                "questions" to
                                    listOf(
                                        mapOf(
                                            "qid" to "q0",
                                            "question" to "Which database?",
                                            "choices" to listOf("Postgres", "SQLite"),
                                            "multi_select" to false,
                                        ),
                                    ),
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ClarifyRequest)
        val clarifyEvent = event as WsEvent.ClarifyRequest
        assertEquals("Which database?", clarifyEvent.text)
        assertEquals(listOf("Postgres", "SQLite"), clarifyEvent.options)
        assertEquals("req-batch-1", clarifyEvent.clarifyId)
        assertEquals("q0", clarifyEvent.questionId)
    }

    @Test
    fun testParseClarifyRequest_withMultiSelectAndMultipleQuestions() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "clarify.request",
                        "payload" to
                            mapOf(
                                "request_id" to "req-batch-2",
                                "questions" to
                                    listOf(
                                        mapOf(
                                            "qid" to "q0",
                                            "question" to "Pick languages:",
                                            "choices" to listOf("Python", "Go", "Rust"),
                                            "multi_select" to true,
                                        ),
                                        mapOf(
                                            "qid" to "q1",
                                            "question" to "Any comments?",
                                            "choices" to emptyList<String>(),
                                            "multi_select" to false,
                                        ),
                                    ),
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ClarifyRequest)
        val clarifyEvent = event as WsEvent.ClarifyRequest
        assertEquals("req-batch-2", clarifyEvent.clarifyId)
        assertEquals(2, clarifyEvent.questions.size)

        val q0 = clarifyEvent.questions[0]
        assertEquals("q0", q0.qid)
        assertEquals("Pick languages:", q0.question)
        assertEquals(listOf("Python", "Go", "Rust"), q0.choices)
        assertTrue(q0.multiSelect)

        val q1 = clarifyEvent.questions[1]
        assertEquals("q1", q1.qid)
        assertEquals("Any comments?", q1.question)
        assertTrue(q1.choices.isEmpty())
        assertFalse(q1.multiSelect)
    }

    // ── Approval requests (full support) ───────────────────────────────

    @Test
    fun testParseApprovalRequest_canonicalPromptIdIsTheRequestId() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "approval.request",
                        "payload" to mapOf("prompt_id" to "p-1", "execution_generation" to 3, "command" to "ls"),
                    ),
            )
        assertEquals("p-1", (EventParser.parse(response) as WsEvent.ApprovalRequest).requestId)
    }

    @Test
    fun testParseApprovalRequest_withChoicesAndRequestId() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "approval.request",
                        "payload" to
                            mapOf(
                                "command" to "rm -rf /tmp/x",
                                "description" to "dangerous command",
                                "request_id" to "req-1",
                                "choices" to listOf("once", "session", "always", "deny"),
                                "allow_permanent" to true,
                                "pattern_keys" to listOf("shell:rm"),
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ApprovalRequest)
        val approval = event as WsEvent.ApprovalRequest
        assertEquals("rm -rf /tmp/x", approval.command)
        assertEquals("req-1", approval.requestId)
        assertEquals(listOf("once", "session", "always", "deny"), approval.choices)
        assertEquals(true, approval.allowPermanent)
        assertEquals(listOf("shell:rm"), approval.patternKeys)
    }

    @Test
    fun testParseApprovalRequest_smartDeniedDefaultsToOnceDeny() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "approval.request",
                        "payload" to
                            mapOf(
                                "command" to "rm -rf /",
                                "smart_denied" to true,
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ApprovalRequest)
        val approval = event as WsEvent.ApprovalRequest
        assertEquals(listOf("once", "deny"), approval.choices)
        assertEquals(true, approval.smartDenied)
    }

    @Test
    fun testParseApprovalRequest_legacyDefaultsToFullChoices() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "approval.request",
                        "payload" to mapOf("command" to "ls"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ApprovalRequest)
        val approval = event as WsEvent.ApprovalRequest
        assertEquals(listOf("once", "session", "always", "deny"), approval.choices)
    }

    @Test
    fun testParseApprovalRequest_allowPermanentFalseStillParses() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "approval.request",
                        "payload" to
                            mapOf(
                                "command" to "rm",
                                "choices" to listOf("once", "session", "always", "deny"),
                                "allow_permanent" to false,
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ApprovalRequest)
        val approval = event as WsEvent.ApprovalRequest
        assertEquals(false, approval.allowPermanent)
    }

    // ── Vault prompt events (issue #1090) ───────────────────────────────

    @Test
    fun testParseVaultUnlockRequest_andExpire() {
        val reqResponse =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "vault.unlock.request",
                        "session_id" to "sess-123",
                        "payload" to
                            mapOf(
                                "request_id" to "req-unlock-1",
                                "backend" to "onepassword",
                                "display_name" to "1Password",
                            ),
                    ),
            )
        val reqEvent = EventParser.parse(reqResponse)
        assertTrue(reqEvent is WsEvent.VaultUnlockRequest)
        val unlock = reqEvent as WsEvent.VaultUnlockRequest
        assertEquals("req-unlock-1", unlock.requestId)
        assertEquals("sess-123", unlock.sessionId)
        assertEquals("onepassword", unlock.backend)
        assertEquals("1Password", unlock.displayName)

        val expResponse =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "vault.unlock.expire",
                        "session_id" to "sess-123",
                        "payload" to mapOf("request_id" to "req-unlock-1"),
                    ),
            )
        val expEvent = EventParser.parse(expResponse)
        assertTrue(expEvent is WsEvent.VaultUnlockExpire)
        assertEquals("req-unlock-1", (expEvent as WsEvent.VaultUnlockExpire).requestId)
    }

    @Test
    fun testParseVaultSaveLoginRequest_andExpire() {
        val reqResponse =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "vault.save_login.request",
                        "session_id" to "sess-123",
                        "payload" to
                            mapOf(
                                "request_id" to "req-save-1",
                                "origin" to "https://github.com",
                                "site" to "GitHub",
                            ),
                    ),
            )
        val reqEvent = EventParser.parse(reqResponse)
        assertTrue(reqEvent is WsEvent.VaultSaveLoginRequest)
        val save = reqEvent as WsEvent.VaultSaveLoginRequest
        assertEquals("req-save-1", save.requestId)
        assertEquals("https://github.com/login", "https://github.com/login")
        assertEquals("https://github.com", save.origin)
        assertEquals("GitHub", save.site)

        val expResponse =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "vault.save_login.expire",
                        "session_id" to "sess-123",
                        "payload" to mapOf("request_id" to "req-save-1"),
                    ),
            )
        val expEvent = EventParser.parse(expResponse)
        assertTrue(expEvent is WsEvent.VaultSaveLoginExpire)
        assertEquals("req-save-1", (expEvent as WsEvent.VaultSaveLoginExpire).requestId)
    }

    @Test
    fun testParseVaultCodeRequest_andExpire() {
        val reqResponse =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "vault.code.request",
                        "session_id" to "sess-123",
                        "payload" to
                            mapOf(
                                "request_id" to "req-code-1",
                                "site" to "GitHub",
                                "hint" to "SMS to +1234",
                            ),
                    ),
            )
        val reqEvent = EventParser.parse(reqResponse)
        assertTrue(reqEvent is WsEvent.VaultCodeRequest)
        val code = reqEvent as WsEvent.VaultCodeRequest
        assertEquals("req-code-1", code.requestId)
        assertEquals("GitHub", code.site)
        assertEquals("SMS to +1234", code.hint)

        val expResponse =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "vault.code.expire",
                        "session_id" to "sess-123",
                        "payload" to mapOf("request_id" to "req-code-1"),
                    ),
            )
        val expEvent = EventParser.parse(expResponse)
        assertTrue(expEvent is WsEvent.VaultCodeExpire)
        assertEquals("req-code-1", (expEvent as WsEvent.VaultCodeExpire).requestId)
    }

    // ── TEST-07: Untested subtypes ─────────────────────────────────────

    @Test
    fun testParseMessageDelta_returnsMessageTokenEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to "message.delta", "payload" to mapOf("text" to "delta-token")),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.MessageToken)
        val tokenEvent = event as WsEvent.MessageToken
        assertEquals("delta-token", tokenEvent.token)
    }

    @Test
    fun testParseStampedMessageFrames_carrySegmentIdentity() {
        val start =
            EventParser.parse(
                createJsonRpcResponse(
                    jsonrpc = "2.0",
                    id = null,
                    method = "event",
                    params =
                        mapOf(
                            "type" to "message.start",
                            "session_id" to "s",
                            "payload" to mapOf("turn_id" to "t1"),
                        ),
                ),
            )
        assertEquals(WsEvent.MessageStart("s", "t1"), start)

        val deltaParams =
            mapOf(
                "type" to "message.delta",
                "session_id" to "s",
                "payload" to mapOf("text" to "lo", "turn_id" to "t1", "segment" to 1, "offset" to 3),
            )
        val expected = WsEvent.MessageToken("lo", "s", SegmentStamp("t1", 1, 3))
        // Live fast path and session.events.since replay path agree.
        assertEquals(
            expected,
            EventParser.parse(
                createJsonRpcResponse(jsonrpc = "2.0", id = null, method = "event", params = deltaParams),
            ),
        )
        assertEquals(expected, EventParser.parseParams(deltaParams))

        val interim =
            EventParser.parseParams(
                mapOf(
                    "type" to "message.interim",
                    "session_id" to "s",
                    "payload" to mapOf("text" to "x", "already_streamed" to true, "turn_id" to "t1", "segment" to 0),
                ),
            )
        assertEquals(
            WsEvent.MessageInterim("s", SegmentStamp("t1", 0), text = "x", alreadyStreamed = true),
            interim,
        )

        val unstreamedInterim =
            EventParser.parseParams(
                mapOf(
                    "type" to "message.interim",
                    "session_id" to "s",
                    "payload" to
                        mapOf(
                            "text" to "Running step 2",
                            "already_streamed" to false,
                            "turn_id" to "t1",
                            "segment" to 1,
                        ),
                ),
            )
        assertEquals(
            WsEvent.MessageInterim("s", SegmentStamp("t1", 1), text = "Running step 2", alreadyStreamed = false),
            unstreamedInterim,
        )
    }

    @Test
    fun testParseUnstampedOrInvalidStamp_keepsOldShape() {
        assertEquals(
            WsEvent.MessageStart("s", null),
            EventParser.parseParams(mapOf("type" to "message.start", "session_id" to "s")),
        )
        assertEquals(
            WsEvent.MessageToken("hi", "s", null),
            EventParser.parseParams(
                mapOf(
                    "type" to "message.delta",
                    "session_id" to "s",
                    "payload" to mapOf("text" to "hi"),
                ),
            ),
        )
        // A negative segment or empty turn id is not a usable stamp.
        for (payload in listOf(
            mapOf("text" to "hi", "turn_id" to "t1", "segment" to -1, "offset" to 0),
            mapOf("text" to "hi", "turn_id" to "", "segment" to 0, "offset" to 0),
        )) {
            assertEquals(
                WsEvent.MessageToken("hi", "s", null),
                EventParser.parseParams(mapOf("type" to "message.delta", "session_id" to "s", "payload" to payload)),
            )
        }
        assertEquals(
            WsEvent.MessageInterim("s", null, text = "x", alreadyStreamed = false),
            EventParser.parseParams(
                mapOf(
                    "type" to "message.interim",
                    "session_id" to "s",
                    "payload" to mapOf("text" to "x"),
                ),
            ),
        )
    }

    private fun pushEvent(
        type: String,
        payload: Map<String, Any?>?,
        envelopeSessionId: String? = null,
    ): WsEvent {
        val params = mutableMapOf<String, Any?>("type" to type, "payload" to payload)
        if (envelopeSessionId != null) params["session_id"] = envelopeSessionId
        return EventParser.parse(
            createJsonRpcResponse(jsonrpc = "2.0", id = null, method = "event", params = params),
        )
    }

    @Test
    fun testParseSessionTitle_keepsStoredAndRuntimeIdsSeparate() {
        val event =
            pushEvent("session.title", mapOf("session_id" to "stored-1", "title" to " New title "), "runtime-1")
        assertEquals(WsEvent.SessionTitle("stored-1", "New title", "runtime-1"), event)
    }

    @Test
    fun testParseSessionTitle_withoutEnvelopeId_hasNullRuntimeId() {
        val event = pushEvent("session.title", mapOf("session_id" to "stored-1", "title" to "T"))
        assertEquals(WsEvent.SessionTitle("stored-1", "T", null), event)
    }

    @Test
    fun testParseSessionTitle_missingStoredIdOrTitle_isUnknown() {
        assertTrue(pushEvent("session.title", mapOf("title" to "T")) is WsEvent.Unknown)
        assertTrue(pushEvent("session.title", mapOf("session_id" to "stored-1")) is WsEvent.Unknown)
        assertTrue(pushEvent("session.title", mapOf("session_id" to "stored-1", "title" to " ")) is WsEvent.Unknown)
        assertTrue(pushEvent("session.title", null) is WsEvent.Unknown)
    }

    @Test
    fun testParseSessionReclaimed_carriesBothIdsAndReason() {
        val event =
            pushEvent(
                "session.reclaimed",
                mapOf("session_id" to "runtime-1", "stored_session_id" to "stored-1", "reason" to "idle_timeout"),
            )
        assertEquals(WsEvent.SessionReclaimed("runtime-1", "stored-1", "idle_timeout"), event)
    }

    @Test
    fun testParseSessionReclaimed_withoutAnyIdentity_isUnknown() {
        assertTrue(pushEvent("session.reclaimed", mapOf("reason" to "lru_evict")) is WsEvent.Unknown)
        assertTrue(pushEvent("session.reclaimed", null) is WsEvent.Unknown)
    }

    @Test
    fun testParseGatewayError_missingMessage_returnsNullMessage() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to "error", "payload" to mapOf<String, String>()),
            )
        val event = EventParser.parse(response, "")
        assertTrue(event is WsEvent.GatewayError)
        assertEquals(null, (event as WsEvent.GatewayError).message)
    }

    @Test
    fun testParseMessageReaction_returnsMessageReactionUpdated() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "message.reaction",
                        "session_id" to "s1",
                        "payload" to
                            mapOf(
                                "row_id" to 42,
                                "role" to "user",
                                "reactions" to
                                    listOf(
                                        mapOf("emoji" to "\uD83D\uDE02", "author" to "agent", "at" to 1.0),
                                        mapOf("emoji" to "", "author" to "user"),
                                    ),
                            ),
                    ),
            )
        val event = EventParser.parse(response, "") as WsEvent.MessageReactionUpdated
        assertEquals(42L, event.rowId)
        assertEquals("user", event.role)
        assertEquals("s1", event.sessionId)
        assertEquals(listOf(MessageReaction("\uD83D\uDE02", "agent")), event.reactions)
    }

    @Test
    fun testParseMessageReaction_withoutRowId_isUnknown() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to "message.reaction", "payload" to mapOf("reactions" to emptyList<Any>())),
            )
        assertTrue(EventParser.parse(response, "") is WsEvent.Unknown)
    }

    @Test
    fun testParseUnknownType_returnsUnknownEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to "bogus.event"),
            )
        val event = EventParser.parse(response, """{"raw": true}""")
        assertTrue(event is WsEvent.Unknown)
    }

    @Test
    fun testParseNullParams_returnsUnknownEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = null,
            )
        val event = EventParser.parse(response, """{"no":"params"}""")
        assertTrue(event is WsEvent.Unknown)
    }

    @Test
    fun testParseNullTypeInParams_returnsUnknownEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to null, "payload" to mapOf<String, String>()),
            )
        val event = EventParser.parse(response, """{"null":"type"}""")
        assertTrue(event is WsEvent.Unknown)
    }

    @Test
    fun testParseParams_parsesBareEventMap() {
        val params =
            mapOf(
                "type" to "message.token",
                "session_id" to "sess-replay-1",
                "seq" to 42,
                "payload" to mapOf("text" to "hello replay"),
            )
        val event = EventParser.parseParams(params)
        assertTrue(event is WsEvent.MessageToken)
        val tokenEvent = event as WsEvent.MessageToken
        assertEquals("hello replay", tokenEvent.token)
        assertEquals("sess-replay-1", tokenEvent.sessionId)
    }

    @Test
    fun testParseParams_parsesToolEvent() {
        val params =
            mapOf(
                "type" to "tool.start",
                "session_id" to "sess-replay-2",
                "seq" to 43,
                "payload" to mapOf("name" to "terminal", "tool_id" to "t1"),
            )
        val event = EventParser.parseParams(params)
        assertTrue(event is WsEvent.ToolStart)
        val toolEvent = event as WsEvent.ToolStart
        assertEquals("terminal", toolEvent.name)
        assertEquals("sess-replay-2", toolEvent.sessionId)
    }

    @Test
    fun testParseAgentStep_handledSilentlyWithoutLogWarning() {
        val params =
            mapOf(
                "type" to "agent.step",
                "session_id" to "sess-step-1",
                "payload" to mapOf("step" to 1, "action" to "thought"),
            )
        val event = EventParser.parseParams(params)
        assertTrue(event is WsEvent.Unknown)
        io.mockk.verify(exactly = 0) {
            android.util.Log.w(any<String>(), any<String>())
        }
    }

    @Test
    fun testParseTrulyUnknownType_logsWarning() {
        val params =
            mapOf(
                "type" to "truly.unknown.type.xyz",
                "session_id" to "sess-unknown-1",
                "payload" to mapOf("key" to "value"),
            )
        val event = EventParser.parseParams(params)
        assertTrue(event is WsEvent.Unknown)
        io.mockk.verify(atLeast = 1) {
            android.util.Log.w("EventParser", match<String> { it.contains("truly.unknown.type.xyz") })
        }
    }

    @Test
    fun testParsePetGenerateProgress_initAndDraftFrames() {
        val initEvent =
            EventParser.parseParams(
                mapOf(
                    "type" to "pet.generate.progress",
                    "payload" to mapOf("token" to "tok-1", "count" to 4),
                ),
            )
        assertEquals(
            WsEvent.PetGenerateProgress(token = "tok-1", count = 4, index = null, dataUri = null),
            initEvent,
        )

        val draftEvent =
            EventParser.parseParams(
                mapOf(
                    "type" to "pet.generate.progress",
                    "payload" to
                        mapOf(
                            "token" to "tok-1",
                            "count" to 4,
                            "index" to 2,
                            "dataUri" to "data:image/png;base64,AAA",
                        ),
                ),
            )
        assertEquals(
            WsEvent.PetGenerateProgress(
                token = "tok-1",
                count = 4,
                index = 2,
                dataUri = "data:image/png;base64,AAA",
            ),
            draftEvent,
        )
    }

    @Test
    fun testParsePetHatchProgress_numericAndStringCounts() {
        val rowEvent =
            EventParser.parseParams(
                mapOf(
                    "type" to "pet.hatch.progress",
                    "payload" to
                        mapOf(
                            "event" to "row",
                            "state" to "waving",
                            "done" to "3",
                            "total" to 9,
                        ),
                ),
            )
        assertEquals(
            WsEvent.PetHatchProgress(
                event = "row",
                detail = null,
                state = "waving",
                done = 3,
                total = 9,
            ),
            rowEvent,
        )
    }

    @Test
    fun testParsePromptSuggestion_validAndMissingFields() {
        val valid =
            EventParser.parseParams(
                mapOf(
                    "type" to "prompt.suggestion",
                    "session_id" to "sess-42",
                    "payload" to
                        mapOf(
                            "text" to "  Run the tests next  ",
                            "turn_id" to "turn-7",
                        ),
                ),
            )
        assertEquals(
            WsEvent.PromptSuggestion(
                text = "Run the tests next",
                turnId = "turn-7",
                sessionId = "sess-42",
            ),
            valid,
        )

        val blankText =
            EventParser.parseParams(
                mapOf(
                    "type" to "prompt.suggestion",
                    "session_id" to "sess-42",
                    "payload" to mapOf("text" to "   ", "turn_id" to "turn-7"),
                ),
            )
        assertTrue(blankText is WsEvent.Unknown)

        val missingTurnId =
            EventParser.parseParams(
                mapOf(
                    "type" to "prompt.suggestion",
                    "session_id" to "sess-42",
                    "payload" to mapOf("text" to "Continue"),
                ),
            )
        assertTrue(missingTurnId is WsEvent.Unknown)
    }

    @Test
    fun parseParams_parsesSubagentThinkingAndToolEvents() {
        val thinking =
            EventParser.parseParams(
                mapOf(
                    "type" to "subagent.thinking",
                    "session_id" to "sess-parent",
                    "payload" to
                        mapOf(
                            "child_session_id" to "child-1",
                            "text" to "Inspecting parser contract",
                        ),
                ),
            )
        assertTrue(thinking is WsEvent.SubagentEvent)
        val thinkingEvent = thinking as WsEvent.SubagentEvent
        assertEquals("subagent.thinking", thinkingEvent.type)
        assertEquals("sess-parent", thinkingEvent.sessionId)
        assertEquals("Inspecting parser contract", thinkingEvent.payload?.get("text"))

        val tool =
            EventParser.parseParams(
                mapOf(
                    "type" to "subagent.tool",
                    "session_id" to "sess-parent",
                    "payload" to
                        mapOf(
                            "subagent_id" to "sub-1",
                            "tool_name" to "read_file",
                            "tool_preview" to "EventParser.kt",
                            "tool_count" to 3,
                        ),
                ),
            )
        assertTrue(tool is WsEvent.SubagentEvent)
        val toolEvent = tool as WsEvent.SubagentEvent
        assertEquals("subagent.tool", toolEvent.type)
        assertEquals("sess-parent", toolEvent.sessionId)
        assertEquals("read_file", toolEvent.payload?.get("tool_name"))
        assertEquals("EventParser.kt", toolEvent.payload?.get("tool_preview"))
    }

    @Test
    fun parseParams_handlesReasoningStartedAndMessageCompleteSilentAndRuntimeFooter() {
        val started =
            EventParser.parseParams(
                mapOf(
                    "type" to "reasoning.started",
                    "session_id" to "sess-1",
                    "payload" to emptyMap<String, Any?>(),
                ),
            )
        assertTrue(started is WsEvent.ReasoningStarted)
        assertEquals("sess-1", (started as WsEvent.ReasoningStarted).sessionId)

        val complete =
            EventParser.parseParams(
                mapOf(
                    "type" to "message.complete",
                    "session_id" to "sess-1",
                    "payload" to
                        mapOf(
                            "text" to "Done.\n\nclaude-opus-4-6 · 12% ctx",
                            "silent" to true,
                            "runtime_footer" to "claude-opus-4-6 · 12% ctx",
                        ),
                ),
            )
        assertTrue(complete is WsEvent.MessageComplete)
        val mc = complete as WsEvent.MessageComplete
        assertTrue(mc.silent)
        assertEquals("claude-opus-4-6 · 12% ctx", mc.runtimeFooter)

        val status =
            EventParser.parseParams(
                mapOf(
                    "type" to "status.update",
                    "session_id" to "sess-1",
                    "payload" to
                        mapOf(
                            "kind" to "compacted",
                            "text" to "Compaction failed",
                            "outcome" to "failed",
                        ),
                ),
            )
        assertTrue(status is WsEvent.StatusUpdate)
        assertEquals("failed", (status as WsEvent.StatusUpdate).outcome)
    }
}
