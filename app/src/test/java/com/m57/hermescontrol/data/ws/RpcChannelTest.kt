package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.ws.contract.ApprovalRespondParams
import com.m57.hermescontrol.data.ws.contract.CanonicalAttachment
import com.m57.hermescontrol.data.ws.contract.PromptBtwParams
import com.m57.hermescontrol.data.ws.contract.PromptSubmitParams
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionArchiveParams
import com.m57.hermescontrol.data.ws.contract.SessionBranchParams
import com.m57.hermescontrol.data.ws.contract.SessionCorrectionParams
import com.m57.hermescontrol.data.ws.contract.SessionEventsSinceResult
import com.m57.hermescontrol.data.ws.contract.SessionInterruptParams
import com.m57.hermescontrol.data.ws.contract.SessionWorkspaceMoveParams
import com.m57.hermescontrol.data.ws.contract.SideAttachment
import com.m57.hermescontrol.data.ws.contract.SlashExecParams
import com.m57.hermescontrol.notification.DetachedReplyAdmissions
import com.m57.hermescontrol.notification.ReplyAdmissionKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RpcChannelTest {
    private val testJson =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

    @Serializable
    private data class SampleRequestParams(
        val message: String,
        val count: Int? = null,
    )

    @Serializable
    private data class SampleResult(
        val status: String,
        val total: Int,
    )

    private val sampleMethod =
        RpcMethod("test.sample", SampleRequestParams.serializer(), SampleResult.serializer())

    private class FakeGateway(
        scope: CoroutineScope,
        json: Json,
        outboundLock: Any = Any(),
        val onResultCallback: (String) -> Unit = {},
        val onErrorCallback: (String) -> Unit = {},
        resolveStoredSessionId: (String?) -> String? = { it },
        val logParseFailureCallback: (Exception) -> Unit = {},
        decorateParams: (String, Map<String, Any>) -> Map<String, Any> = { _, p -> p },
        createSourceHost: () -> String = { "" },
        detachedAdmissions: DetachedReplyAdmissions? = null,
        detachedAdmissionOwner: () -> DataScope? = { null },
    ) {
        var gatewayMessages = 0
        val sentRequests = mutableListOf<SentRequestRecord>()
        val sentFrames = mutableListOf<String>()
        val removedQueuedIds = mutableListOf<String>()
        val rejectedLogs = mutableListOf<Pair<String, String>>()
        var idleCheckCount = 0
        var sendFrameReturnValue = true

        var immediateResolveOnSend: ((id: String, onSent: ((String) -> Unit)?) -> Unit)? = null

        val channel: RpcChannel =
            RpcChannel(
                scope = scope,
                json = json,
                sendRequest = { method, params, onSent ->
                    val id = "req-${sentRequests.size + 1}"
                    sentRequests.add(SentRequestRecord(id, method, params))
                    onSent?.invoke(id)
                    immediateResolveOnSend?.invoke(id, onSent)
                    id
                },
                sendFrame = { frame ->
                    sentFrames.add(frame)
                    sendFrameReturnValue
                },
                removeQueuedMessage = { id ->
                    removedQueuedIds.add(id)
                },
                onIdleCheck = {
                    idleCheckCount++
                },
                logRejected = { method, id ->
                    rejectedLogs.add(method to id)
                },
                outboundLock = outboundLock,
                onResult = onResultCallback,
                onError = onErrorCallback,
                resolveStoredSessionId = resolveStoredSessionId,
                logParseFailure = logParseFailureCallback,
                decorateParams = decorateParams,
                createSourceHost = createSourceHost,
                detachedAdmissions = detachedAdmissions,
                detachedAdmissionOwner = detachedAdmissionOwner,
                onGatewayMessage = { gatewayMessages++ },
            )

        data class SentRequestRecord(
            val id: String,
            val method: String,
            val params: Map<String, Any>,
        )
    }

    @Test
    fun canonicalSubmitAckArmsOnlyTheExactPhoneTurn() =
        runTest {
            val admissions = DetachedReplyAdmissions()
            val scope = DataScope("a", "https://a.test", "default", 1)
            val gateway =
                FakeGateway(
                    backgroundScope,
                    testJson,
                    detachedAdmissions = admissions,
                    detachedAdmissionOwner = { scope },
                )
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})
            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                tracker,
            ) {}

            fun ack(
                id: String,
                admission: String,
            ) {
                gateway.channel.handleIncomingFrame(
                    """{"jsonrpc":"2.0","id":"$id","result":{"status":"started","admission_id":"$admission","ref":{"session_id":"s"}}}""",
                    tracker,
                ) {}
            }

            val unrelated = gateway.channel.createRequest(WsMethods.SESSION_LIST, emptyMap())
            ack(unrelated.id, "desktop")
            assertTrue(admissions.pending.value.isEmpty())

            val submit = gateway.channel.createRequest(WsMethods.PROMPT_SUBMIT, mapOf("session_id" to "s"))
            ack(submit.id, "mobile")
            assertEquals(
                ReplyAdmissionKey(scope, "s", "mobile"),
                admissions.pending.value
                    .single()
                    .key,
            )
        }

    @Test
    fun nextIdProducesIncreasingNonBlankStrings() {
        val gateway = FakeGateway(CoroutineScope(CompletableDeferred<Unit>()), testJson)
        val firstId = gateway.channel.nextId()
        val secondId = gateway.channel.nextId()

        assertEquals("1", firstId)
        assertTrue(firstId.isNotBlank())
        assertTrue(secondId.isNotBlank())
        val firstNum = firstId.toLong()
        val secondNum = secondId.toLong()
        assertTrue(secondNum > firstNum)
        assertEquals(firstNum + 1L, secondNum)
    }

    @Test
    fun requestSuccessResolvesDeferredAndCleansUpInOrder() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val deferred = gateway.channel.request("user.ping", mapOf("key" to "value"))
            val id = gateway.sentRequests.first().id

            assertTrue(gateway.channel.hasPendingCalls())
            assertTrue(gateway.channel.pendingCallIdsForTest().contains(id))
            assertNotNull(gateway.channel.pendingCallTimeoutForTest(id))

            val dummyResult = JsonPrimitive("pong")
            gateway.channel.resolvePending(id, dummyResult, null)

            val resolved = deferred.await()
            assertEquals(dummyResult, resolved)
            assertFalse(gateway.channel.hasPendingCalls())
            assertEquals(listOf(id), gateway.removedQueuedIds)
            assertEquals(1, gateway.idleCheckCount)
            assertNull(gateway.channel.pendingCallTimeoutForTest(id))
        }

    @Test
    fun requestErrorResolvesWithHermesRpcExceptionAndErrorData() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val deferred = gateway.channel.request("user.fail")
            val id = gateway.sentRequests.first().id

            val errorData = buildJsonObject { put("reason", "auth_failed") }
            val rpcError = JsonRpcError(code = 401, message = "Unauthorized", data = errorData)

            gateway.channel.resolvePending(id, null, rpcError)

            try {
                deferred.await()
                fail("Expected HermesRpcException")
            } catch (e: HermesWsClient.HermesRpcException) {
                assertEquals("Unauthorized", e.message)
                assertEquals(401, e.code)
                assertEquals(errorData, e.data)
            }

            assertFalse(gateway.channel.hasPendingCalls())
            assertEquals(listOf(id), gateway.removedQueuedIds)
            assertEquals(1, gateway.idleCheckCount)
        }

    @Test
    fun requestTimeoutFailsWithExactMessageAndCodeMinusOne() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val timeoutMs = 5_000L
            val deferred = gateway.channel.request("agent.turn", timeoutMs = timeoutMs)
            val id = gateway.sentRequests.first().id

            runCurrent()
            advanceTimeBy(4_999L)
            runCurrent()
            assertTrue(gateway.channel.hasPendingCalls())
            assertFalse(deferred.isCompleted)

            advanceTimeBy(1L)
            runCurrent()

            assertTrue(deferred.isCompleted)
            assertFalse(gateway.channel.hasPendingCalls())
            assertEquals(listOf(id), gateway.removedQueuedIds)
            assertEquals(1, gateway.idleCheckCount)

            try {
                deferred.await()
                fail("Expected HermesRpcException on timeout")
            } catch (e: HermesWsClient.HermesRpcException) {
                assertEquals("Request timed out: agent.turn", e.message)
                assertEquals(-1, e.code)
                assertNull(e.data)
            }
        }

    @Test
    fun deferredCancellationCancelsTimerRemovesQueuedAndTriggersIdle() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val deferred = gateway.channel.request("slow.method", timeoutMs = 60_000L)
            val id = gateway.sentRequests.first().id

            val timeoutJob = gateway.channel.pendingCallTimeoutForTest(id)
            assertNotNull(timeoutJob)
            assertFalse(timeoutJob!!.isCancelled)

            deferred.cancel()
            runCurrent()

            assertTrue(deferred.isCancelled)
            assertFalse(gateway.channel.hasPendingCalls())
            assertTrue(timeoutJob.isCancelled)
            assertEquals(listOf(id), gateway.removedQueuedIds)
            assertEquals(1, gateway.idleCheckCount)

            // Advancing past original timeout should do nothing further
            advanceTimeBy(70_000L)
            runCurrent()
            assertEquals(1, gateway.idleCheckCount)
        }

    @Test
    fun suppressionFlagReflectedInIsErrorEventSuppressed() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            gateway.channel.request("normal.call", suppressErrorEvent = false)
            val normalId = gateway.sentRequests[0].id

            gateway.channel.request("silent.call", suppressErrorEvent = true)
            val silentId = gateway.sentRequests[1].id

            assertFalse(gateway.channel.isErrorEventSuppressed(normalId))
            assertTrue(gateway.channel.isErrorEventSuppressed(silentId))
            assertFalse(gateway.channel.isErrorEventSuppressed("non-existent-id"))
        }

    @Test
    fun rejectAllPendingFailsAllCallsWithProvidedExceptionAndNoIdleCheck() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val deferred1 = gateway.channel.request("method.one")
            val deferred2 = gateway.channel.request("method.two")
            val id1 = gateway.sentRequests[0].id
            val id2 = gateway.sentRequests[1].id

            val customException = HermesWsClient.HermesRpcException("Socket terminated abruptly", code = 1006)

            gateway.channel.rejectAllPending(customException)

            assertFalse(gateway.channel.hasPendingCalls())
            // Verified contract: rejectAllPending performs NO onIdleCheck
            assertEquals(0, gateway.idleCheckCount)
            assertEquals(setOf(id1, id2), gateway.removedQueuedIds.toSet())
            assertEquals(setOf("method.one" to id1, "method.two" to id2), gateway.rejectedLogs.toSet())

            try {
                deferred1.await()
                fail("deferred1 should have failed")
            } catch (e: HermesWsClient.HermesRpcException) {
                assertSame(customException, e)
            }

            try {
                deferred2.await()
                fail("deferred2 should have failed")
            } catch (e: HermesWsClient.HermesRpcException) {
                assertSame(customException, e)
            }
        }

    @Test
    fun rejectAllPendingDefaultExceptionMatchesExpectedMessage() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val deferred = gateway.channel.request("some.call")

            gateway.channel.rejectAllPending()

            try {
                deferred.await()
                fail("Expected default exception")
            } catch (e: HermesWsClient.HermesRpcException) {
                assertEquals("Connection lost — request cancelled", e.message)
            }
        }

    @Test
    fun immediateResolutionDuringOnSentHandledSafely() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            gateway.immediateResolveOnSend = { id, _ ->
                gateway.channel.resolvePending(id, "instant-result", null)
            }

            val deferred = gateway.channel.request("instant.call")
            val id = gateway.sentRequests.first().id

            assertTrue(deferred.isCompleted)
            assertEquals("instant-result", deferred.await())
            assertFalse(gateway.channel.hasPendingCalls())
            assertEquals(listOf(id), gateway.removedQueuedIds)
            assertEquals(1, gateway.idleCheckCount)
        }

    @Test
    fun typedCallSerializesParamsOmittingDefaultsAndDecodesResult() =
        runTest {
            val gateway = FakeGateway(this, testJson)

            val job =
                async {
                    gateway.channel.call(
                        sampleMethod,
                        SampleRequestParams(message = "hello", count = null),
                    )
                }

            runCurrent()
            assertEquals(1, gateway.sentRequests.size)
            val sent = gateway.sentRequests.first()
            assertEquals("test.sample", sent.method)
            // encodeDefaults = false means count (null) is omitted from params
            val encodedParams =
                gateway.channel.encodeParams(
                    sampleMethod,
                    SampleRequestParams(message = "hello", count = null),
                )
            assertFalse(encodedParams.containsKey("count"))
            assertTrue(encodedParams.containsKey("message"))

            // Resolve pending with raw json representation
            val rawResult =
                buildJsonObject {
                    put("status", "ok")
                    put("total", 42)
                    put("extra_ignored_key", "bonus")
                }
            gateway.channel.resolvePending(sent.id, rawResult, null)

            val result = job.await()
            assertEquals("ok", result.status)
            assertEquals(42, result.total)
        }

    @Test
    fun typedCallCancellationPropagatesAndCancelsDeferred() =
        runTest {
            val gateway = FakeGateway(this, testJson)

            val job =
                launch {
                    gateway.channel.call(
                        sampleMethod,
                        SampleRequestParams(message = "cancel-me"),
                    )
                }

            runCurrent()
            val id = gateway.sentRequests.first().id
            assertTrue(gateway.channel.hasPendingCalls())

            job.cancel()
            runCurrent()

            assertFalse(gateway.channel.hasPendingCalls())
            assertEquals(listOf(id), gateway.removedQueuedIds)
            assertEquals(1, gateway.idleCheckCount)
        }

    @Test
    fun rawJsonNumericFidelityPreservedIntoResolve() =
        runTest {
            val gateway = FakeGateway(this, testJson)

            val deferred =
                gateway.channel.requestTyped(
                    sampleMethod,
                    SampleRequestParams(message = "precision"),
                )
            val id = gateway.sentRequests.first().id

            // Map with integer-value double, e.g. 177.0 -> preserves int semantics in toJsonElement
            val mapResult = mapOf("status" to "precise", "total" to 177.0)
            gateway.channel.resolvePending(id, mapResult, null)

            val raw = deferred.await()
            val jsonElement = raw.toJsonElement() as JsonObject
            assertEquals(177, jsonElement["total"]?.jsonPrimitive?.int)

            // Direct decode with injected channel json to verify round-trip
            val decoded = testJson.decodeFromJsonElement(sampleMethod.result, jsonElement)
            assertEquals(177, decoded.total)
            assertEquals("precise", decoded.status)
        }

    @Test
    fun respondToServerRequestFormatsExactJsonRpcResponseAndPropagatesSink() {
        val gateway = FakeGateway(CoroutineScope(CompletableDeferred<Unit>()), testJson)
        val serverReqId = "srv-999"
        val payload = buildJsonObject { put("pong", true) }

        gateway.sendFrameReturnValue = true
        val result = gateway.channel.respondToServerRequest(serverReqId, payload)
        assertTrue(result)
        assertEquals(1, gateway.sentFrames.size)

        val frame = testJson.decodeFromString<JsonObject>(gateway.sentFrames.first())
        assertEquals("2.0", frame["jsonrpc"]?.jsonPrimitive?.content)
        assertEquals(serverReqId, frame["id"]?.jsonPrimitive?.content)
        assertEquals(payload, frame["result"])
        assertFalse(frame.containsKey("method"))
        assertFalse(frame.containsKey("params"))

        // Blank id returns false immediately without sending frame
        val blankResult = gateway.channel.respondToServerRequest("   ", payload)
        assertFalse(blankResult)
        assertEquals(1, gateway.sentFrames.size)

        // Sink returning false is propagated
        gateway.sendFrameReturnValue = false
        val falseResult = gateway.channel.respondToServerRequest("srv-1000", payload)
        assertFalse(falseResult)
        assertEquals(2, gateway.sentFrames.size)
    }

    @Test
    fun respondToServerRequestErrorFormatsExactJsonRpcErrorAndPropagatesSink() {
        val gateway = FakeGateway(CoroutineScope(CompletableDeferred<Unit>()), testJson)
        val serverReqId = "srv-888"

        gateway.sendFrameReturnValue = true
        val result = gateway.channel.respondToServerRequestError(serverReqId, -32601, "Method not found")
        assertTrue(result)
        assertEquals(1, gateway.sentFrames.size)

        val frame = testJson.decodeFromString<JsonObject>(gateway.sentFrames.first())
        assertEquals("2.0", frame["jsonrpc"]?.jsonPrimitive?.content)
        assertEquals(serverReqId, frame["id"]?.jsonPrimitive?.content)
        assertFalse(frame.containsKey("result"))
        val errorObj = frame["error"] as JsonObject
        assertEquals(-32601, errorObj["code"]?.jsonPrimitive?.int)
        assertEquals("Method not found", errorObj["message"]?.jsonPrimitive?.content)

        // Blank id returns false without sending frame
        assertFalse(gateway.channel.respondToServerRequestError("", -1, "Bad"))
        assertEquals(1, gateway.sentFrames.size)

        // Sink returning false is propagated
        gateway.sendFrameReturnValue = false
        val falseResult = gateway.channel.respondToServerRequestError("srv-889", -32000, "Error")
        assertFalse(falseResult)
        assertEquals(2, gateway.sentFrames.size)
    }

    @Test
    fun createRequestDecoratesOnceAllocatesIdAndEncodesOmittingDefaults() {
        var decorateCount = 0
        val gateway =
            FakeGateway(
                scope = CoroutineScope(CompletableDeferred<Unit>()),
                json = testJson,
                decorateParams = { method, params ->
                    decorateCount++
                    params + ("decoratedMethod" to method)
                },
            )

        val request = gateway.channel.createRequest("test.action", mapOf("key" to "value"))
        assertEquals("1", request.id)
        assertEquals("test.action", request.method)
        assertEquals(1, decorateCount)
        assertEquals(JsonPrimitive("value"), request.params["key"])
        assertEquals(JsonPrimitive("test.action"), request.params["decoratedMethod"])

        val encoded = gateway.channel.encodeRequest(request)
        // Injected json with encodeDefaults = false omits default jsonrpc ("2.0")
        assertFalse(encoded.contains("\"jsonrpc\""))
        assertTrue(encoded.contains("\"id\":\"1\"") || encoded.contains("\"id\": \"1\""))
        assertTrue(encoded.contains("\"method\":\"test.action\"") || encoded.contains("\"method\": \"test.action\""))

        // An empty params map is omitted by encodeRequest under encodeDefaults = false
        val plainGateway = FakeGateway(CoroutineScope(CompletableDeferred<Unit>()), testJson)
        val emptyParamsReq = plainGateway.channel.createRequest("test.empty", emptyMap())
        val encodedEmpty = plainGateway.channel.encodeRequest(emptyParamsReq)
        assertFalse(encodedEmpty.contains("\"params\""))
    }

    @Test
    fun handleIncomingFrameOrderRawJsonResolvedBeforeEventEmittedAndDoubleOnResult() =
        runTest {
            val onResultCalls = mutableListOf<String>()
            val events = mutableListOf<WsEvent>()
            val gateway =
                FakeGateway(
                    scope = this,
                    json = testJson,
                    onResultCallback = { onResultCalls.add(it) },
                )
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )

            val deferred = gateway.channel.request("client.calc")
            val id = gateway.sentRequests.first().id

            var rawResolvedAtEventTime: Boolean? = null
            var onResultCallsAtEventTime = 0
            val emitSink: (WsEvent) -> Unit = { event ->
                events.add(event)
                rawResolvedAtEventTime = deferred.isCompleted
                onResultCallsAtEventTime = onResultCalls.size
            }

            val incomingFrame = """{"jsonrpc":"2.0","id":"$id","result":{"ans":42.0}}"""
            gateway.channel.handleIncomingFrame(incomingFrame, replayTracker, emitSink)

            // onResult is invoked twice baseline: once before raw resolve, and again before parsed RpcResult resolution
            assertEquals(2, onResultCalls.size)
            assertEquals(listOf(id, id), onResultCalls)
            assertEquals(2, onResultCallsAtEventTime)

            // Raw deferred was settled BEFORE emitEvent was called
            assertEquals(true, rawResolvedAtEventTime)
            assertTrue(deferred.isCompleted)

            // Numeric fidelity preserved on result
            val rawResult = deferred.await()
            assertTrue(rawResult is JsonObject)
            val rawObj = rawResult as JsonObject
            assertEquals(JsonPrimitive(42.0), rawObj["ans"])

            // Event emitted was RpcResult
            assertEquals(1, events.size)
            val rpcResult = events.first() as WsEvent.RpcResult
            assertEquals(id, rpcResult.id)
        }

    @Test
    fun handleIncomingFrameRpcErrorInvokesCallbackAndRespectsSuppression() =
        runTest {
            val onErrorCalls = mutableListOf<String>()
            val events = mutableListOf<WsEvent>()
            val gateway =
                FakeGateway(
                    scope = this,
                    json = testJson,
                    onErrorCallback = { onErrorCalls.add(it) },
                )
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )

            // 1. Normal unsuppressed error
            val normalDeferred = gateway.channel.request("call.normal", suppressErrorEvent = false)
            val normalId = gateway.sentRequests[0].id
            val errorFrame1 =
                """{"jsonrpc":"2.0","id":"$normalId","error":{"code":-32603,"message":"Internal error"}}"""
            gateway.channel.handleIncomingFrame(errorFrame1, replayTracker) { events.add(it) }

            assertEquals(listOf(normalId), onErrorCalls)
            assertTrue(normalDeferred.isCompleted)
            try {
                normalDeferred.await()
                fail("Expected HermesRpcException")
            } catch (e: HermesWsClient.HermesRpcException) {
                assertEquals(-32603, e.code)
                assertEquals("Internal error", e.message)
            }
            assertEquals(1, events.size)
            assertTrue(events.first() is WsEvent.RpcError)
            assertEquals(normalId, (events.first() as WsEvent.RpcError).id)

            // 2. Suppressed error resolves deferred but emits NONE
            val silentDeferred = gateway.channel.request("call.silent", suppressErrorEvent = true)
            val silentId = gateway.sentRequests[1].id
            val errorFrame2 =
                """{"jsonrpc":"2.0","id":"$silentId","error":{"code":404,"message":"Not found"}}"""
            gateway.channel.handleIncomingFrame(errorFrame2, replayTracker) { events.add(it) }

            assertEquals(listOf(normalId, silentId), onErrorCalls)
            assertTrue(silentDeferred.isCompleted)
            try {
                silentDeferred.await()
                fail("Expected HermesRpcException on silent deferred")
            } catch (e: HermesWsClient.HermesRpcException) {
                assertEquals(404, e.code)
            }
            // Event list size remains 1 (no RpcError event emitted for suppressed call)
            assertEquals(1, events.size)
        }

    @Test
    fun handleIncomingFrameCapabilitySuppressionHidesEventUntilCleared() =
        runTest {
            val events = mutableListOf<WsEvent>()
            val gateway = FakeGateway(this, testJson)
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )

            val capId = "cap-42"
            gateway.channel.registerCapabilityRequest(capId)

            val capResponseFrame = """{"jsonrpc":"2.0","id":"$capId","result":{"supported":true}}"""
            gateway.channel.handleIncomingFrame(capResponseFrame, replayTracker) { events.add(it) }

            // Registered capability response is hidden from events
            assertTrue(events.isEmpty())

            // After clearing capabilities, subsequent responses with that ID are visible
            gateway.channel.registerCapabilityRequest(capId)
            gateway.channel.clearCapabilityRequests()
            gateway.channel.handleIncomingFrame(capResponseFrame, replayTracker) { events.add(it) }

            assertEquals(1, events.size)
            val rpcResult = events.first() as WsEvent.RpcResult
            assertEquals(capId, rpcResult.id)
        }

    @Test
    fun consumeCapabilityResponseSetsCanonicalClarifyBatchFlag() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val capId = "cap-99"
            gateway.channel.registerCapabilityRequest(capId)

            assertFalse(gateway.channel.canonicalClarifyBatch)
            assertFalse(gateway.channel.declinesNotShown)

            val event =
                WsEvent.RpcResult(
                    id = capId,
                    result =
                        mapOf(
                            "declines_not_shown" to true,
                            "canonical_clarify_batch" to true,
                        ),
                )
            val consumed = gateway.channel.consumeCapabilityResponse(event)
            assertTrue(consumed)
            assertTrue(gateway.channel.canonicalClarifyBatch)
            assertTrue(gateway.channel.declinesNotShown)
            assertEquals(listOf(capId), gateway.removedQueuedIds)

            gateway.channel.clearCapabilityRequests()
            assertFalse(gateway.channel.canonicalClarifyBatch)
            assertFalse(gateway.channel.declinesNotShown)
        }

    @Test
    fun gatewayReadyLearnsOnlyBooleanAuthorityBeforeEmittingAndResetRejectsStaleCapabilities() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})
            assertFalse(gateway.channel.sessionAuthority)
            for (payload in listOf(
                "{}",
                "null",
                "false",
                """{"session_authority":false}""",
                """{"session_authority":null}""",
                """{"session_authority":"true"}""",
                """{"session_authority":1}""",
                """{"session_authority":{}}""",
            )) {
                gateway.channel.handleIncomingFrame(
                    """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                    tracker,
                ) { assertTrue(gateway.channel.sessionAuthority) }
                var emitted = false
                gateway.channel.handleIncomingFrame(
                    """{"method":"event","params":{"type":"gateway.ready","payload":$payload}}""",
                    tracker,
                ) {
                    assertTrue(it is WsEvent.GatewayReady)
                    assertFalse("payload=$payload", gateway.channel.sessionAuthority)
                    emitted = true
                }
                assertTrue(emitted)
            }
            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                tracker,
            ) {}
            gateway.channel.registerCapabilityRequest("late")
            gateway.channel.clearCapabilityRequests()
            assertFalse(gateway.channel.sessionAuthority)
            gateway.channel.handleIncomingFrame(
                """{"id":"late","result":{"canonical_clarify_batch":true,"session_authority":true}}""",
                tracker,
            ) {}
            assertFalse(gateway.channel.sessionAuthority)
            assertFalse(gateway.channel.canonicalClarifyBatch)
        }

    @Test
    fun promptSubmitIdentityIsMintedOnlyOnTheSessionAuthorityRoute() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})
            val bare = PromptSubmitParams(sessionId = "s1", text = "hi")

            fun encode(params: PromptSubmitParams) = gateway.channel.encodeParams(RpcMethods.PROMPT_SUBMIT, params)

            assertFalse(encode(bare).containsKey("submission_id"))

            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                tracker,
            ) {}
            val first = encode(bare)["submission_id"]?.jsonPrimitive?.content
            val second = encode(bare)["submission_id"]?.jsonPrimitive?.content
            assertTrue(!first.isNullOrEmpty() && !second.isNullOrEmpty())
            assertTrue("each send gets its own id", first != second)
            val explicit = PromptSubmitParams(sessionId = "s1", text = "hi", submissionId = "caller-send-42")
            assertEquals("caller-send-42", encode(explicit)["submission_id"]?.jsonPrimitive?.content)
            // Other methods never gain the key.
            val other = gateway.channel.encodeParams(sampleMethod, SampleRequestParams("m"))
            assertFalse(other.containsKey("submission_id"))
        }

    @Test
    fun legacyPromptSubmitStripsExplicitSubmissionId() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val explicit = PromptSubmitParams(sessionId = "s1", text = "hi", submissionId = "caller-send-42")
            val encoded = gateway.channel.encodeParams(RpcMethods.PROMPT_SUBMIT, explicit)
            assertFalse(encoded.containsKey("submission_id"))
        }

    @Test
    fun authorityControlsCarryTheTurnsExecutionGeneration() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})

            fun frame(text: String) = gateway.channel.handleIncomingFrame(text, tracker) {}

            fun interrupt() = gateway.channel.encodeParams(RpcMethods.SESSION_INTERRUPT, SessionInterruptParams("s1"))

            fun approve() =
                gateway.channel.encodeParams(
                    RpcMethods.APPROVAL_RESPOND,
                    ApprovalRespondParams(sessionId = "s1", choice = "once", all = false, requestId = "p-1"),
                )

            // Legacy route: untouched.
            assertEquals(setOf("session_id"), interrupt().keys)
            assertEquals(setOf("session_id", "choice", "all", "request_id"), approve().keys)

            frame("""{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""")
            // No generation seen yet: nothing to add.
            assertEquals(setOf("session_id"), interrupt().keys)

            frame(
                """{"method":"event","params":{"type":"session.info","session_id":"s1","seq":1,""" +
                    """"payload":{"execution_generation":4}}}""",
            )
            frame(
                """{"method":"event","params":{"type":"session.info","session_id":"s1","seq":2,""" +
                    """"payload":{"execution_generation":2}}}""",
            )
            assertEquals(4, interrupt()["execution_generation"]?.jsonPrimitive?.int)
            val steer =
                gateway.channel.encodeParams(RpcMethods.SESSION_STEER, SessionCorrectionParams("s1", "go"))
            assertEquals(setOf("session_id", "text", "execution_generation"), steer.keys)
            val approval = approve()
            assertEquals(setOf("session_id", "execution_generation", "prompt_id", "choice"), approval.keys)
            assertEquals("p-1", approval["prompt_id"]?.jsonPrimitive?.content)
            assertEquals(4, approval["execution_generation"]?.jsonPrimitive?.int)

            // Another session's generation is not borrowed.
            val other = gateway.channel.encodeParams(RpcMethods.SESSION_INTERRUPT, SessionInterruptParams("s2"))
            assertEquals(setOf("session_id"), other.keys)
            // A reconnect forgets every generation.
            frame("""{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""")
            assertEquals(setOf("session_id"), interrupt().keys)
        }

    @Test
    fun sideAndCorrectionAttachmentsOmitEmptyListsAndForwardNonEmpty() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})
            val side = listOf(SideAttachment(path = "/tmp/a.png", mime = "image/png"))
            val corr = listOf(CanonicalAttachment(path = "/tmp/b.mp3", mime = "audio/mpeg"))

            // Legacy route: empty lists stripped; non-empty forwarded verbatim.
            assertFalse(
                "attachments" in
                    gateway.channel.encodeParams(RpcMethods.PROMPT_BTW, PromptBtwParams("s1", "hi", emptyList())),
            )
            assertFalse(
                "attachments" in
                    gateway.channel.encodeParams(RpcMethods.SLASH_EXEC, SlashExecParams("s1", "cmd", emptyList())),
            )
            assertFalse(
                "attachments" in
                    gateway.channel.encodeParams(
                        RpcMethods.SESSION_STEER,
                        SessionCorrectionParams("s1", "go", emptyList()),
                    ),
            )
            assertTrue(
                "attachments" in
                    gateway.channel.encodeParams(RpcMethods.PROMPT_BTW, PromptBtwParams("s1", "hi", side)),
            )
            assertTrue(
                "attachments" in
                    gateway.channel.encodeParams(RpcMethods.SLASH_EXEC, SlashExecParams("s1", "cmd", side)),
            )

            // Authority route: empty lists stripped; non-empty forwarded with execution_generation.
            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                tracker,
            ) {}
            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"session.info","session_id":"s1","seq":1,""" +
                    """"payload":{"execution_generation":7}}}""",
                tracker,
            ) {}
            val redirectEmpty =
                gateway.channel.encodeParams(
                    RpcMethods.SESSION_REDIRECT,
                    SessionCorrectionParams("s1", "stop", emptyList()),
                )
            assertEquals(setOf("session_id", "text", "execution_generation"), redirectEmpty.keys)

            val steerWithMedia =
                gateway.channel.encodeParams(
                    RpcMethods.SESSION_STEER,
                    SessionCorrectionParams("s1", "listen", corr),
                )
            assertEquals(setOf("session_id", "text", "attachments", "execution_generation"), steerWithMedia.keys)
            assertEquals(7, steerWithMedia["execution_generation"]?.jsonPrimitive?.int)
        }

    @Test
    fun stopHoldRidesOnlyOnTheAuthorityRoute() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})

            fun encode(hold: Boolean) =
                gateway.channel.encodeParams(
                    RpcMethods.SESSION_INTERRUPT,
                    SessionInterruptParams("s1", holdQueue = hold),
                )

            // Legacy route: the authority-only key is dropped.
            assertEquals(setOf("session_id"), encode(hold = true).keys)

            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                tracker,
            ) {}
            assertEquals(JsonPrimitive(true), encode(hold = true)["hold_queue"])
            assertFalse(encode(hold = false).containsKey("hold_queue"))
        }

    @Test
    fun stopGenerationOverrideRidesOnlyOnAuthorityAndDoesNotMutateCache() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})

            val legacyEncoded =
                gateway.channel.encodeParams(
                    RpcMethods.SESSION_INTERRUPT,
                    SessionInterruptParams("s1", holdQueue = true, executionGeneration = 7),
                )
            assertEquals(setOf("session_id"), legacyEncoded.keys)

            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                tracker,
            ) {}
            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"message.start","session_id":"s1","payload":{"execution_generation":4}}}""",
                tracker,
            ) {}

            val retryEncoded =
                gateway.channel.encodeParams(
                    RpcMethods.SESSION_INTERRUPT,
                    SessionInterruptParams("s1", holdQueue = true, executionGeneration = 7),
                )
            assertEquals(JsonPrimitive(7), retryEncoded["execution_generation"])
            assertEquals(JsonPrimitive(true), retryEncoded["hold_queue"])

            // Cached generation stays at 4 until a real turn event or snapshot advances it.
            val nextEncoded =
                gateway.channel.encodeParams(
                    RpcMethods.SESSION_INTERRUPT,
                    SessionInterruptParams("s1"),
                )
            assertEquals(JsonPrimitive(4), nextEncoded["execution_generation"])
        }

    @Test
    fun authorityBranchUsesResumeSnapshotFencesWithoutSessionInfoEvent() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})
            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                tracker,
            ) {}
            gateway.channel.handleIncomingFrame(
                """{"id":"resume","result":{"session_id":"parent","revision":7,"execution_generation":3}}""",
                tracker,
            ) {}
            val request =
                gateway.channel.createRequest(
                    WsMethods.SESSION_BRANCH,
                    gateway.channel.encodeParams(RpcMethods.SESSION_BRANCH, SessionBranchParams("parent", "Child")),
                )
            assertEquals(WsMethods.SESSION_MUTATE, request.method)
            assertEquals(JsonPrimitive(7), request.params["expected_revision"])
            assertEquals(JsonPrimitive(3), request.params["expected_generation"])
        }

    @Test
    fun authorityBranchRetainsFencesAndMapsReceiptForEventConsumers() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})
            val events = mutableListOf<WsEvent>()

            fun frame(text: String) = gateway.channel.handleIncomingFrame(text, tracker, events::add)

            fun branch(method: RpcMethod<SessionBranchParams, JsonElement>) =
                gateway.channel.createRequest(
                    method.name,
                    gateway.channel.encodeParams(
                        method,
                        SessionBranchParams("s1", "Child"),
                    ),
                )
            frame("""{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""")
            frame(
                """{"method":"event","params":{"type":"session.info","session_id":"s1","seq":1,""" +
                    """"payload":{"revision":7,"execution_generation":2}}}""",
            )
            val first = branch(RpcMethods.SESSION_BRANCH)
            assertEquals(WsMethods.SESSION_MUTATE, first.method)
            assertEquals(JsonPrimitive("branch"), first.params["operation"])
            assertEquals(JsonPrimitive(7), first.params["expected_revision"])
            assertEquals(JsonPrimitive(2), first.params["expected_generation"])
            assertEquals(buildJsonObject { put("title", "Child") }, first.params["payload"])
            assertEquals(first.params, branch(RpcMethods.SESSION_BRANCH).params)
            frame(
                """{"id":"${first.id}","result":{"session_id":"s1","operation":"branch","revision":8,""" +
                    """"branched_session_id":"child-id","copied_messages":3}}""",
            )
            val result = (events.last() as WsEvent.RpcResult).result as Map<*, *>
            assertEquals("child-id", result["session_id"])
            assertEquals("child-id", result["stored_session_id"])
            assertEquals("s1", result["parent_session_id"])
            assertEquals("Child", result["title"])
            assertEquals(3, (result["message_count"] as Number).toInt())
            val next = branch(RpcMethods.SESSION_BRANCH)
            assertNotEquals(first.params["request_id"], next.params["request_id"])
            assertEquals(JsonPrimitive(8), next.params["expected_revision"])
        }

    @Test
    fun authorityArchiveAndMoveAreRevisionFencedMutations() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker = ReplayTracker(this, { SessionEventsSinceResult() }, {})

            fun frame(text: String) = gateway.channel.handleIncomingFrame(text, tracker) {}

            fun <P, R> send(
                method: String,
                wire: RpcMethod<P, R>,
                params: P,
            ) = gateway.channel.createRequest(method, gateway.channel.encodeParams(wire, params))

            fun archive() = send(WsMethods.SESSION_ARCHIVE, RpcMethods.SESSION_ARCHIVE, SessionArchiveParams("s1"))

            fun move() =
                send(
                    WsMethods.SESSION_WORKSPACE_MOVE,
                    RpcMethods.SESSION_WORKSPACE_MOVE,
                    SessionWorkspaceMoveParams(sessionKey = "s1", cwd = "/work"),
                )

            fun JsonRpcRequest.param(key: String) = (params[key] as? JsonPrimitive)?.content

            assertEquals(WsMethods.SESSION_ARCHIVE, archive().method)

            frame("""{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""")
            // Fences not known yet: the call stays as sent.
            assertEquals(WsMethods.SESSION_ARCHIVE, archive().method)

            frame(
                """{"method":"event","params":{"type":"session.info","session_id":"s1","seq":1,""" +
                    """"payload":{"revision":7,"execution_generation":2}}}""",
            )
            val first = archive()
            assertEquals(WsMethods.SESSION_MUTATE, first.method)
            assertEquals(
                setOf("session_id", "request_id", "expected_revision", "operation", "payload"),
                first.params.keys,
            )
            assertEquals("archive", first.param("operation"))
            assertEquals("7", first.param("expected_revision"))

            // A lost reply: the retry re-sends the same request id.
            assertEquals(first.param("request_id"), archive().param("request_id"))

            val moved = move()
            assertEquals(WsMethods.SESSION_MUTATE, moved.method)
            assertEquals("workspace", moved.param("operation"))
            assertEquals("2", moved.param("expected_generation"))
            assertNotEquals(first.param("request_id"), moved.param("request_id"))

            // Applied: its revision becomes the next fence and the request is spent.
            frame("""{"id":"${first.id}","result":{"session_id":"s1","operation":"archive","revision":8}}""")
            val next = archive()
            assertNotEquals(first.param("request_id"), next.param("request_id"))
            assertEquals("8", next.param("expected_revision"))

            // A revision conflict wrote nothing: the refusal's revision is adopted by a fresh request.
            frame(
                """{"id":"${next.id}","error":{"code":4009,"message":"conflict",""" +
                    """"data":{"reason":"revision_conflict","revision":11}}}""",
            )
            val after = archive()
            assertNotEquals(next.param("request_id"), after.param("request_id"))
            assertEquals("11", after.param("expected_revision"))
        }

    @Test
    fun onlyDecodedRpcMessagesCountForHeartbeat() =
        runTest {
            val gateway = FakeGateway(this, testJson)
            val tracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = {},
                )

            fun frame(text: String) = gateway.channel.handleIncomingFrame(text, tracker) {}

            frame("{")
            frame("{}")
            frame("""{"id":"1"}""")
            assertEquals(0, gateway.gatewayMessages)
            frame("""{"method":"event","params":{"type":"gateway.ready"}}""")
            frame("""{"id":"1","result":{}}""")
            frame("""{"id":"2","error":{"code":-32603,"message":"Internal error"}}""")
            frame("""{"id":"srq-1","method":"clarify","params":{"text":"Confirm?"}}""")
            assertEquals(4, gateway.gatewayMessages)
        }

    @Test
    fun handleIncomingFrameMalformedJsonInvokesParseFailureAndEmitsUnknown() =
        runTest {
            val parseFailures = mutableListOf<Exception>()
            val events = mutableListOf<WsEvent>()
            val gateway =
                FakeGateway(
                    scope = this,
                    json = testJson,
                    logParseFailureCallback = { parseFailures.add(it) },
                )
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )

            val malformed = "{ invalid json frame ::"
            gateway.channel.handleIncomingFrame(malformed, replayTracker) { events.add(it) }

            assertEquals(1, parseFailures.size)
            assertEquals(1, events.size)
            val unknown = events.first() as WsEvent.Unknown
            assertEquals(malformed, unknown.raw)
        }

    @Test
    fun handleIncomingFrameServerRequestClassifiedCorrectlyOverRpcResult() =
        runTest {
            val events = mutableListOf<WsEvent>()
            val gateway = FakeGateway(this, testJson)
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )

            // Normal srq frame with id + method should emit ServerRequest, not RpcResult
            val srqFrame = """{"jsonrpc":"2.0","id":"srq-101","method":"clarify","params":{"text":"Confirm?"}}"""
            gateway.channel.handleIncomingFrame(srqFrame, replayTracker) { events.add(it) }

            assertEquals(1, events.size)
            val event = events.first()
            assertTrue("Expected ServerRequest, got: $event", event is WsEvent.ServerRequest)
            val srq = event as WsEvent.ServerRequest
            assertEquals("srq-101", srq.id)
            assertEquals("clarify", srq.method)
            assertFalse(srq.replayed)
        }

    @Test
    fun handleIncomingFrameSequencedNotificationDeduplicatesViaReplayTracker() =
        runTest {
            val events = mutableListOf<WsEvent>()
            val gateway = FakeGateway(this, testJson)
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )

            val seqFrame =
                """{"method":"events","params":{"type":"message.token","session_id":"s1","seq":11,"payload":{"text":"fresh"}}}"""

            // First delivery (fresh seq) emits once
            gateway.channel.handleIncomingFrame(seqFrame, replayTracker) { events.add(it) }
            assertEquals(1, events.size)
            val tokenEvent = events.first() as WsEvent.MessageToken
            assertEquals("fresh", tokenEvent.token)
            assertEquals("s1", tokenEvent.sessionId)

            // Duplicate delivery (same seq 11) is dropped, emits none
            gateway.channel.handleIncomingFrame(seqFrame, replayTracker) { events.add(it) }
            assertEquals(1, events.size)
        }

    @Test
    fun handleIncomingFrameSettlesRawResultBeforeReplayingOpenRequests() =
        runTest {
            val order = mutableListOf<String>()
            val gateway = FakeGateway(this, testJson, onResultCallback = { order.add("result:$it") })
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = {},
                )
            val deferred = gateway.channel.request("session.resume")
            val id = gateway.sentRequests.first().id
            deferred.invokeOnCompletion { order.add("resolved") }
            val frame =
                """{"id":"$id","result":{"open_requests":[{"id":"srq-open","method":"clarify","params":{"text":"replayed"}}]}}"""

            gateway.channel.handleIncomingFrame(frame, replayTracker) { event ->
                assertTrue("Raw deferred must settle before either event", deferred.isCompleted)
                when (event) {
                    is WsEvent.ServerRequest -> {
                        assertTrue(event.replayed)
                        assertEquals("clarify", event.method)
                        assertEquals("replayed", event.params["text"])
                        order.add("server:${event.id}")
                    }

                    is WsEvent.RpcResult -> {
                        order.add("rpc:${event.id}")
                    }

                    else -> {
                        fail("Unexpected event: $event")
                    }
                }
            }

            assertEquals(listOf("result:$id", "resolved", "server:srq-open", "result:$id", "rpc:$id"), order)
            assertTrue(deferred.await() is JsonObject)
            assertFalse(gateway.channel.hasPendingCalls())
        }

    @Test
    fun handleIncomingFrameDecoratesStoredSessionIdOnMessageComplete() =
        runTest {
            val events = mutableListOf<WsEvent>()
            val gateway =
                FakeGateway(
                    scope = this,
                    json = testJson,
                    resolveStoredSessionId = { sid -> "stored-$sid" },
                )
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )

            val completeFrame =
                """{"method":"events","params":{"type":"message.complete","session_id":"active-session","payload":{"text":"done","reasoning":"reason"}}}"""
            gateway.channel.handleIncomingFrame(completeFrame, replayTracker) { events.add(it) }

            assertEquals(1, events.size)
            val completeEvent = events.first() as WsEvent.MessageComplete
            assertEquals("done", completeEvent.text)
            assertEquals("reason", completeEvent.reasoning)
            assertEquals("active-session", completeEvent.sessionId)
            assertEquals("stored-active-session", completeEvent.storedSessionId)
        }

    private fun sourceRefusal(
        id: String,
        field: String = "source",
    ) = """{"jsonrpc":"2.0","id":"$id","error":{"code":4001,"message":"invalid_params",""" +
        """"data":{"reason":"invalid_params","fields":["$field"]}}}"""

    private fun sentSource(frame: String): String? =
        (testJson.decodeFromString<JsonRpcRequest>(frame).params["source"] as? JsonPrimitive)?.content

    @Test
    fun sessionCreateRefusedForDesktopSourceIsResentOnceWithGuiAndHostKeepsGui() =
        runTest {
            val events = mutableListOf<WsEvent>()
            var host = "https://gateway.example/"
            val gateway = FakeGateway(scope = this, json = testJson, createSourceHost = { host })
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )
            val desktop = mapOf("source" to JsonPrimitive("desktop"))

            val first = gateway.channel.createRequest(WsMethods.SESSION_CREATE, desktop)
            assertEquals(JsonPrimitive("desktop"), first.params["source"])

            gateway.channel.handleIncomingFrame(sourceRefusal(first.id), replayTracker) { events.add(it) }

            assertTrue("the refusal is not shown to callers", events.isEmpty())
            val retry = testJson.decodeFromString<JsonRpcRequest>(gateway.sentFrames.single())
            assertEquals(first.id, retry.id)
            assertEquals(JsonPrimitive("gui"), retry.params["source"])

            // A refusal of the retry itself reaches callers: there is no second retry.
            gateway.channel.handleIncomingFrame(sourceRefusal(first.id), replayTracker) { events.add(it) }
            assertTrue(events.single() is WsEvent.RpcError)

            val next = gateway.channel.createRequest(WsMethods.SESSION_CREATE, desktop)
            assertEquals(JsonPrimitive("gui"), next.params["source"])

            host = "https://standalone.example/"
            val other = gateway.channel.createRequest(WsMethods.SESSION_CREATE, desktop)
            assertEquals(JsonPrimitive("desktop"), other.params["source"])
            assertEquals(1, gateway.sentFrames.size)
            assertEquals("gui", sentSource(gateway.sentFrames.single()))
        }

    @Test
    fun sessionCreateRefusalForAnotherFieldOrMethodIsNotRetried() =
        runTest {
            val events = mutableListOf<WsEvent>()
            val gateway = FakeGateway(scope = this, json = testJson)
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )
            val desktop = mapOf("source" to JsonPrimitive("desktop"))

            val create = gateway.channel.createRequest(WsMethods.SESSION_CREATE, desktop)
            gateway.channel.handleIncomingFrame(
                sourceRefusal(create.id, field = "cwd"),
                replayTracker,
            ) { events.add(it) }
            val resume = gateway.channel.createRequest(WsMethods.SESSION_RESUME, desktop)
            gateway.channel.handleIncomingFrame(sourceRefusal(resume.id), replayTracker) { events.add(it) }

            assertTrue(gateway.sentFrames.isEmpty())
            assertEquals(2, events.count { it is WsEvent.RpcError })
            val later = gateway.channel.createRequest(WsMethods.SESSION_CREATE, desktop)
            assertEquals(JsonPrimitive("desktop"), later.params["source"])
        }

    private fun methodNotFound(
        id: String,
        method: String = WsMethods.SESSION_USAGE,
    ): String =
        """{"jsonrpc":"2.0","id":"$id","error":{"code":-32601,"message":"unknown method: $method","data":{"reason":"unknown_method"}}}"""

    @Test
    fun sessionUsageBeforeGatewayReadyRetriesOnceAsSessionStatsOnMethodNotFound() =
        runTest {
            val events = mutableListOf<WsEvent>()
            val gateway = FakeGateway(scope = this, json = testJson)
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )
            lateinit var first: JsonRpcRequest
            val deferred =
                gateway.channel.requestOnSocket(
                    method = WsMethods.SESSION_USAGE,
                    params = mapOf("session_id" to "s1"),
                ) { method, params, onSent ->
                    first = gateway.channel.createRequest(method, params)
                    onSent(first.id)
                    first.id
                }
            assertEquals(WsMethods.SESSION_USAGE, first.method)

            // openSocket() clears capabilities before draining queued frames; keep the retry entry alive.
            gateway.channel.clearCapabilityRequests()

            gateway.channel.handleIncomingFrame(methodNotFound(first.id), replayTracker) { events.add(it) }

            assertTrue("retried -32601 must not emit an error event", events.isEmpty())
            assertFalse("pending call stays open while retry is in flight", deferred.isCompleted)
            val retry = testJson.decodeFromString<JsonRpcRequest>(gateway.sentFrames.single())
            assertEquals(first.id, retry.id)
            assertEquals(WsMethods.SESSION_STATS, retry.method)
            assertEquals(JsonPrimitive("s1"), retry.params["session_id"])

            gateway.channel.handleIncomingFrame(
                """{"jsonrpc":"2.0","id":"${first.id}","result":{"total_tokens":4200,"prompt_tokens":3000}}""",
                replayTracker,
            ) { events.add(it) }

            val result = deferred.await() as JsonObject
            assertEquals(4200, result["total_tokens"]?.jsonPrimitive?.int)
            assertEquals(1, events.count { it is WsEvent.RpcResult })
        }

    @Test
    fun sessionUsageStatsRetryStopsAfterOneAttemptAndSkipsNonMethodNotFoundOrAuthorityCalls() =
        runTest {
            val events = mutableListOf<WsEvent>()
            val gateway = FakeGateway(scope = this, json = testJson)
            val replayTracker =
                ReplayTracker(
                    scope = this,
                    fetchEventsSince = { SessionEventsSinceResult() },
                    emitEvent = { events.add(it) },
                )

            fun startUsage(sid: String): Pair<JsonRpcRequest, CompletableDeferred<Any?>> {
                lateinit var req: JsonRpcRequest
                val deferred =
                    gateway.channel.requestOnSocket(
                        method = WsMethods.SESSION_USAGE,
                        params = mapOf("session_id" to sid),
                    ) { method, params, onSent ->
                        req = gateway.channel.createRequest(method, params)
                        onSent(req.id)
                        req.id
                    }
                return req to deferred
            }

            // A second -32601 on the retried session.stats reaches callers without looping.
            val (doubleMiss, doubleMissDeferred) = startUsage("s-both-missing")
            gateway.channel.handleIncomingFrame(methodNotFound(doubleMiss.id), replayTracker) { events.add(it) }
            assertEquals(1, gateway.sentFrames.size)
            gateway.channel.handleIncomingFrame(
                methodNotFound(doubleMiss.id, WsMethods.SESSION_STATS),
                replayTracker,
            ) { events.add(it) }
            assertEquals(1, gateway.sentFrames.size)
            assertTrue(doubleMissDeferred.isCompleted)
            assertTrue(events.single() is WsEvent.RpcError)

            // Non--32601 errors (e.g. 4001 session not found) are never retried.
            val (notFound, notFoundDeferred) = startUsage("s-4001")
            gateway.channel.handleIncomingFrame(
                """{"jsonrpc":"2.0","id":"${notFound.id}","error":{"code":4001,"message":"session not found"}}""",
                replayTracker,
            ) { events.add(it) }
            assertEquals(1, gateway.sentFrames.size)
            assertTrue(notFoundDeferred.isCompleted)

            // A failed sendFrame settles the pending call immediately instead of hanging.
            gateway.sendFrameReturnValue = false
            val (sendFailed, sendFailedDeferred) = startUsage("s-send-fail")
            gateway.channel.handleIncomingFrame(methodNotFound(sendFailed.id), replayTracker) { events.add(it) }
            assertTrue(sendFailedDeferred.isCompleted)
            gateway.sendFrameReturnValue = true

            // Once GatewayReady sets sessionAuthority=true, the request is already session.stats and never retries.
            gateway.channel.handleIncomingFrame(
                """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                replayTracker,
            ) {}
            val framesBeforeAuthority = gateway.sentFrames.size
            val (alreadyStats, alreadyStatsDeferred) = startUsage("s-authority")
            assertEquals(WsMethods.SESSION_STATS, alreadyStats.method)
            gateway.channel.handleIncomingFrame(
                methodNotFound(alreadyStats.id, WsMethods.SESSION_STATS),
                replayTracker,
            ) { events.add(it) }
            assertEquals(framesBeforeAuthority, gateway.sentFrames.size)
            assertTrue(alreadyStatsDeferred.isCompleted)
        }
}
