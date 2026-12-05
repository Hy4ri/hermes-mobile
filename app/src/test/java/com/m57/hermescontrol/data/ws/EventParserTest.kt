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
    fun testParseRpcResult_returnsRpcResultEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = "123",
                result = mapOf("status" to "success"),
                error = null,
                method = null,
                params = null,
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.RpcResult)
        val rpcResult = event as WsEvent.RpcResult
        assertEquals("123", rpcResult.id)
        assertEquals(mapOf("status" to "success"), rpcResult.result)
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
    fun testParseRpcError_returnsRpcErrorEvent() {
        val error = JsonRpcError(code = -32600, message = "Invalid Request")
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = "456",
                result = null,
                error = error,
                method = null,
                params = null,
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.RpcError)
        val rpcError = event as WsEvent.RpcError
        assertEquals("456", rpcError.id)
        assertEquals(-32600, rpcError.error.code)
        assertEquals("Invalid Request", rpcError.error.message)
    }

    @Test
    fun testParseGatewayReady_returnsGatewayReadyEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "gateway.ready",
                        "payload" to mapOf("session_id" to "session-1"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.GatewayReady)
        val gatewayReady = event as WsEvent.GatewayReady
        assertEquals(mapOf("session_id" to "session-1"), gatewayReady.data)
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
        // Issue #784: gateway broadcasts change events (pet.changed excluded —
        // mobile has no pet feature). All four must map to ChangeEvent with the
        // type preserved and the payload attached.
        // #1562: projects.changed added
        val cases =
            mapOf(
                "cron.changed" to mapOf("a" to "1"),
                "sessions.changed" to mapOf("b" to "2"),
                "platforms.changed" to mapOf("c" to "3"),
                "pairing.changed" to mapOf("d" to "4"),
                "projects.changed" to mapOf("e" to "5"),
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
    fun testParseMessageToken_returnsMessageTokenEvent() {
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
                        "payload" to mapOf("text" to "hello", "session_id" to "session-1"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.MessageToken)
        val tokenEvent = event as WsEvent.MessageToken
        assertEquals("hello", tokenEvent.token)
        assertEquals("session-1", tokenEvent.sessionId)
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
    fun testParseThinkingDelta_returnsThinkingDeltaEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "thinking.delta",
                        "payload" to mapOf("text" to "thinking token", "session_id" to "session-2"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ThinkingDelta)
        val deltaEvent = event as WsEvent.ThinkingDelta
        assertEquals("thinking token", deltaEvent.token)
        assertEquals("session-2", deltaEvent.sessionId)
    }

    @Test
    fun testParseReasoningDelta_returnsReasoningDeltaEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "reasoning.delta",
                        "payload" to mapOf("text" to "reasoning token", "session_id" to "session-r1"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ReasoningDelta)
        val deltaEvent = event as WsEvent.ReasoningDelta
        assertEquals("reasoning token", deltaEvent.token)
        assertEquals("session-r1", deltaEvent.sessionId)
    }

    @Test
    fun testParseReasoningAvailable_returnsReasoningAvailableEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "reasoning.available",
                        "payload" to mapOf("session_id" to "session-r1"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ReasoningAvailable)
        assertEquals("session-r1", (event as WsEvent.ReasoningAvailable).sessionId)
    }

    @Test
    fun testParseClarifyRequest_returnsClarifyRequestEvent() {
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
                                "text" to "Select option?",
                                "options" to listOf("Yes", "No"),
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ClarifyRequest)
        val clarifyEvent = event as WsEvent.ClarifyRequest
        assertEquals("Select option?", clarifyEvent.text)
        assertEquals(listOf("Yes", "No"), clarifyEvent.options)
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

    @Test
    fun testParseClarifyExpire_parsesSuccessfully() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "clarify.expire",
                        "payload" to mapOf("request_id" to "req-expire-1"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ClarifyExpire)
        val expireEvent = event as WsEvent.ClarifyExpire
        assertEquals("req-expire-1", expireEvent.clarifyId)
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
    fun testParseSessionInfo_returnsSessionInfoEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "session.info",
                        "session_id" to "sess-1",
                        "payload" to mapOf("session_id" to "sess-1"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.SessionInfo)
        assertEquals(mapOf("session_id" to "sess-1"), (event as WsEvent.SessionInfo).data)
        assertEquals("sess-1", event.sessionId)
    }

    @Test
    fun testParseMessageStart_returnsMessageStartEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "message.start",
                        "session_id" to "sess-1",
                        "payload" to mapOf<String, String>(),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.MessageStart)
        assertEquals("sess-1", (event as WsEvent.MessageStart).sessionId)
    }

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

    @Test
    fun testParseMessageComplete_returnsMessageCompleteEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to "message.complete", "payload" to mapOf("text" to "full text")),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.MessageComplete)
        assertEquals("full text", (event as WsEvent.MessageComplete).text)
    }

    @Test
    fun testParseMessageDone_returnsMessageDoneEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to "message.done", "payload" to mapOf("session_id" to "sess-1")),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.MessageDone)
    }

    @Test
    fun testParseToolStart_returnsToolStartEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "tool.start",
                        "payload" to mapOf("name" to "web_search", "query" to "hello"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ToolStart)
        val toolStart = event as WsEvent.ToolStart
        assertEquals("web_search", toolStart.name)
        assertEquals("hello", toolStart.data?.get("query"))
    }

    @Test
    fun testParseToolComplete_returnsToolCompleteEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "tool.complete",
                        "payload" to mapOf("name" to "file_read", "status" to "ok"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ToolComplete)
        val toolComplete = event as WsEvent.ToolComplete
        assertEquals("file_read", toolComplete.name)
        assertEquals("ok", toolComplete.data?.get("status"))
    }

    @Test
    fun testParseStatusUpdate_returnsStatusUpdateEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to "status.update", "payload" to mapOf("status" to "processing")),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.StatusUpdate)
        assertEquals("processing", (event as WsEvent.StatusUpdate).status)
    }

    @Test
    fun testParseSessionUpdated_returnsSessionUpdatedEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to "session.updated", "payload" to mapOf("session_id" to "sess-1")),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.SessionUpdated)
        assertEquals(mapOf("session_id" to "sess-1"), (event as WsEvent.SessionUpdated).data)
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
    fun testParseGatewayError_returnsGatewayErrorEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params = mapOf("type" to "error", "payload" to mapOf("message" to "boom")),
            )
        val event = EventParser.parse(response, "")
        assertTrue(event is WsEvent.GatewayError)
        assertEquals("boom", (event as WsEvent.GatewayError).message)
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
    fun testParseBackgroundComplete_returnsBackgroundCompleteEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "background.complete",
                        "payload" to mapOf("label" to "nightly backup"),
                    ),
            )
        val event = EventParser.parse(response, "")
        assertTrue(event is WsEvent.BackgroundComplete)
        assertEquals(
            "nightly backup",
            (event as WsEvent.BackgroundComplete).data?.get("label"),
        )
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
    fun testParseToolProgress_returnsToolProgressEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "tool.progress",
                        "session_id" to "sess-123",
                        "payload" to
                            mapOf(
                                "tool_id" to "call-progress",
                                "name" to "web_search",
                                "preview" to "downloading content...",
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ToolProgress)
        val toolProgress = event as WsEvent.ToolProgress
        assertEquals("web_search", toolProgress.name)
        assertEquals("downloading content...", toolProgress.preview)
        assertEquals("sess-123", toolProgress.sessionId)
        assertEquals("call-progress", toolProgress.toolId)
    }

    @Test
    fun testParseToolGenerating_returnsToolGeneratingEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "tool.generating",
                        "session_id" to "sess-123",
                        "payload" to mapOf("tool_id" to "call-generating", "name" to "code_writer"),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.ToolGenerating)
        val toolGenerating = event as WsEvent.ToolGenerating
        assertEquals("code_writer", toolGenerating.name)
        assertEquals("sess-123", toolGenerating.sessionId)
        assertEquals("call-generating", toolGenerating.toolId)
    }

    @Test
    fun testParseSubagentStart_returnsSubagentEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "subagent.start",
                        "session_id" to "sess-123",
                        "payload" to
                            mapOf(
                                "goal" to "research oauth providers",
                                "task_index" to 1,
                                "task_count" to 5,
                                "subagent_id" to "sub-456",
                                "text" to "analyzing docs...",
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.SubagentEvent)
        val subagentEvent = event as WsEvent.SubagentEvent
        assertEquals("subagent.start", subagentEvent.type)
        assertEquals("sess-123", subagentEvent.sessionId)
        assertEquals("research oauth providers", subagentEvent.payload?.get("goal"))
        assertEquals(1, (subagentEvent.payload?.get("task_index") as? Number)?.toInt())
        assertEquals(5, (subagentEvent.payload?.get("task_count") as? Number)?.toInt())
        assertEquals("sub-456", subagentEvent.payload?.get("subagent_id"))
        assertEquals("analyzing docs...", subagentEvent.payload?.get("text"))
    }

    @Test
    fun testParseSessionUsage_returnsSessionUsageEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "session.usage",
                        "session_id" to "sess-123",
                        "payload" to
                            mapOf(
                                "usage" to
                                    mapOf(
                                        "compressions" to 3,
                                        "context_used" to 12500,
                                        "context_max" to 128000,
                                        "total" to 45000,
                                    ),
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.SessionUsage)
        val sessionUsage = event as WsEvent.SessionUsage
        assertEquals("sess-123", sessionUsage.sessionId)
        val usage = sessionUsage.data?.get("usage") as? Map<*, *>
        assertEquals(3, (usage?.get("compressions") as? Number)?.toInt())
        assertEquals(12500, (usage?.get("context_used") as? Number)?.toInt())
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
    fun testParseTodoUpdated_returnsTodoUpdatedEvent() {
        val response =
            createJsonRpcResponse(
                jsonrpc = "2.0",
                id = null,
                result = null,
                error = null,
                method = "event",
                params =
                    mapOf(
                        "type" to "todo.updated",
                        "session_id" to "sess-abc",
                        "payload" to
                            mapOf(
                                "revision" to 5,
                                "todos" to
                                    listOf(
                                        mapOf("id" to "1", "content" to "Parent task", "status" to "in_progress"),
                                        mapOf(
                                            "id" to "2",
                                            "content" to "Sub task",
                                            "status" to "pending",
                                            "parent" to "1",
                                        ),
                                    ),
                            ),
                    ),
            )
        val event = EventParser.parse(response)
        assertTrue(event is WsEvent.TodoUpdated)
        val todoUpdated = event as WsEvent.TodoUpdated
        assertEquals("sess-abc", todoUpdated.sessionId)
        assertEquals(5, todoUpdated.revision)
        assertEquals(2, todoUpdated.todos.size)
        assertEquals("1", todoUpdated.todos[0].id)
        assertEquals("Parent task", todoUpdated.todos[0].content)
        assertEquals(null, todoUpdated.todos[0].parent)
        assertFalse(todoUpdated.todos[0].isSubtask)
        assertEquals("2", todoUpdated.todos[1].id)
        assertEquals("Sub task", todoUpdated.todos[1].content)
        assertEquals("1", todoUpdated.todos[1].parent)
        assertTrue(todoUpdated.todos[1].isSubtask)
    }

    @Test
    fun testParseSudoRequest_returnsSudoRequest() {
        val params =
            mapOf(
                "type" to "sudo.request",
                "session_id" to "sess-sudo-1",
                "payload" to mapOf("request_id" to "sudo-1"),
            )
        val event = EventParser.parseParams(params)
        assertTrue(event is WsEvent.SudoRequest)
        val sudo = event as WsEvent.SudoRequest
        assertEquals("sudo-1", sudo.requestId)
        assertEquals("sess-sudo-1", sudo.sessionId)
    }

    @Test
    fun testParseSudoExpire_returnsSudoExpire() {
        val params =
            mapOf(
                "type" to "sudo.expire",
                "session_id" to "sess-sudo-1",
                "payload" to mapOf("request_id" to "sudo-1"),
            )
        val event = EventParser.parseParams(params)
        assertTrue(event is WsEvent.SudoExpire)
        val expire = event as WsEvent.SudoExpire
        assertEquals("sudo-1", expire.requestId)
        assertEquals("sess-sudo-1", expire.sessionId)
    }

    @Test
    fun testParseSecretRequest_withEnvVarAndPrompt() {
        val params =
            mapOf(
                "type" to "secret.request",
                "session_id" to "sess-secret-1",
                "payload" to
                    mapOf(
                        "request_id" to "secret-1",
                        "env_var" to "GITHUB_TOKEN",
                        "prompt" to "Enter your GitHub token to continue",
                    ),
            )
        val event = EventParser.parseParams(params)
        assertTrue(event is WsEvent.SecretRequest)
        val secret = event as WsEvent.SecretRequest
        assertEquals("secret-1", secret.requestId)
        assertEquals("sess-secret-1", secret.sessionId)
        assertEquals("GITHUB_TOKEN", secret.envVar)
        assertEquals("Enter your GitHub token to continue", secret.prompt)
    }

    @Test
    fun testParseSecretExpire_returnsSecretExpire() {
        val params =
            mapOf(
                "type" to "secret.expire",
                "session_id" to "sess-secret-1",
                "payload" to mapOf("request_id" to "secret-1"),
            )
        val event = EventParser.parseParams(params)
        assertTrue(event is WsEvent.SecretExpire)
        val expire = event as WsEvent.SecretExpire
        assertEquals("secret-1", expire.requestId)
        assertEquals("sess-secret-1", expire.sessionId)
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
}
