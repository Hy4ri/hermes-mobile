package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.contract.ApprovalRespondParams
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalActionHandlerTest {
    private class FakeTransport(
        override var isConnected: Boolean = true,
        override var generation: Int = 1,
        var queueOk: Boolean = true,
        var resolved: Int = 1,
        var legacyThrows: Boolean = false,
    ) : ApprovalTransport {
        val sent = mutableListOf<Pair<String, JsonElement>>()
        val legacy = mutableListOf<ApprovalRespondParams>()

        override fun respondServerRequest(
            id: String,
            result: JsonElement,
        ): Boolean {
            sent += id to result
            return queueOk
        }

        override suspend fun respondLegacy(params: ApprovalRespondParams): Int {
            legacy += params
            if (legacyThrows) error("boom")
            return resolved
        }
    }

    private fun approval(
        id: String,
        choices: List<String>? = listOf("once", "session", "always", "deny"),
        session: String? = "rt1",
    ) = WsEvent.ServerRequest(
        id,
        "approval",
        buildMap {
            put("session_id", session)
            put("request_id", "rid-$id")
            put("description", "rm -rf build")
            if (choices != null) put("choices", choices)
        },
    )

    private fun setup(
        notice: RequestNotice,
        generation: Int = 1,
    ): Pair<PendingRequestNotices, String> {
        val notices = PendingRequestNotices()
        assertTrue(notices.register(notice, generation))
        return notices to notice.key
    }

    private fun run(
        notices: PendingRequestNotices,
        key: String,
        choice: String,
        transport: FakeTransport,
        scope: String = "default",
        locked: Boolean = false,
    ) = runBlocking {
        ApprovalActionHandler.handle(key, choice, scope, locked, transport, notices)
    }

    @Test
    fun classifiesModernKinds() {
        val approvalNotice = requestNoticeFor(approval("a"), "default")!!
        assertEquals(RequestNoticeKind.APPROVAL, approvalNotice.kind)
        assertTrue(approvalNotice.answerable)
        assertEquals(
            RequestNoticeKind.CLARIFY,
            requestNoticeFor(WsEvent.ServerRequest("c", "clarify"), "default")!!.kind,
        )
        val secret = requestNoticeFor(WsEvent.ServerRequest("s", "secret", mapOf("prompt" to "token?")), "default")!!
        assertEquals(RequestNoticeKind.CREDENTIAL, secret.kind)
        assertNull(secret.preview)
        assertFalse(secret.answerable)
        assertNull(requestNoticeFor(WsEvent.ServerRequest("t", "terminal.read"), "default"))
    }

    @Test
    fun replayDoesNotAlertAgainAndCancelClosesOnlyMatching() {
        val notices = PendingRequestNotices()
        val a = requestNoticeFor(approval("a"), "default")!!
        val b = requestNoticeFor(approval("b"), "default")!!
        assertTrue(notices.register(a, 1))
        assertFalse(notices.register(a, 2))
        assertTrue(notices.register(b, 1))
        assertNotNull(notices.closeServerRequest("a"))
        assertNull(notices.find(a.key))
        assertNotNull(notices.find(b.key))
        // Replay after cancel stays silent.
        assertFalse(notices.register(a, 3))
    }

    @Test
    fun canonicalApprovalSettledClosesLegacyRequestIdNoticeAndResultStatusParses() {
        val notices = PendingRequestNotices()
        val canonical =
            requestNoticeFor(
                WsEvent.ApprovalRequest(
                    command = "rm -rf /tmp/test",
                    description = "delete in root path",
                    patternKeys = null,
                    sessionId = "local-1",
                    requestId = "prompt-123",
                    choices = listOf("once", "deny"),
                ),
                "default",
            )!!
        assertTrue(notices.register(canonical, 1))
        assertEquals(canonical, notices.closeServerRequest("prompt-123", "default"))
        assertNull(notices.find(canonical.key))
        assertFalse(notices.register(canonical, 2))

        assertEquals(
            1,
            parseApprovalRespondResolvedCount(
                JsonObject(
                    mapOf(
                        "status" to JsonPrimitive("resolved"),
                        "prompt_id" to JsonPrimitive("prompt-123"),
                    ),
                ),
            ),
        )
        assertEquals(
            0,
            parseApprovalRespondResolvedCount(
                JsonObject(
                    mapOf(
                        "status" to JsonPrimitive("already_resolved"),
                        "prompt_id" to JsonPrimitive("prompt-123"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun cancelBeforeAlertSuppressesIt() {
        val notices = PendingRequestNotices()
        assertNull(notices.closeServerRequest("a"))
        assertFalse(notices.register(requestNoticeFor(approval("a"), "default")!!, 1))
    }

    @Test
    fun withdrawalBeforePostIsScopedToTheOriginalRequestOwner() {
        val notices = PendingRequestNotices()
        val old = requestNoticeFor(approval("same-id"), "gateway-a")!!
        val other = requestNoticeFor(approval("same-id"), "gateway-b")!!
        assertTrue(notices.register(old, 1))
        assertTrue(notices.register(other, 2))
        assertEquals(old, notices.closeServerRequest("same-id", "gateway-a"))
        assertFalse(notices.postIfOpen(old.key, 1) { error("withdrawn request must not post") })
        assertTrue(notices.postIfOpen(other.key, 2) { true })
    }

    @Test
    fun waitingForLegacyResponseDoesNotDelayAnotherApproval() =
        runBlocking {
            val legacy =
                RequestNotice(
                    RequestNoticeKind.APPROVAL,
                    null,
                    "legacy-id",
                    "runtime",
                    "default",
                    null,
                    canApproveOnce = true,
                    canDeny = true,
                )
            val (notices, key) = setup(legacy)
            val ready = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Int>()
            val transport =
                object : ApprovalTransport {
                    override val isConnected = true
                    override val generation = 1

                    override fun respondServerRequest(
                        id: String,
                        result: JsonElement,
                    ): Boolean = error("wrong route")

                    override suspend fun respondLegacy(params: ApprovalRespondParams): Int {
                        ready.complete(Unit)
                        return reply.await()
                    }
                }
            val first = async { ApprovalActionHandler.handle(key, "once", "default", false, transport, notices) }
            ready.await()
            val modern = requestNoticeFor(approval("modern"), "default")!!
            assertTrue(notices.register(modern, 1))
            val second =
                kotlinx.coroutines.withTimeout(1_000) {
                    ApprovalActionHandler.handle(modern.key, "once", "default", false, FakeTransport(), notices)
                }
            assertEquals(ApprovalActionOutcome.SENT, second)
            notices.close(key)
            reply.complete(1)
            assertEquals(ApprovalActionOutcome.STALE, first.await())
        }

    @Test
    fun approveOnceSendsExactRequestAndNeverAll() {
        val (notices, key) = setup(requestNoticeFor(approval("a"), "default")!!)
        requestNoticeFor(approval("b"), "default")!!.let { notices.register(it, 1) }
        val t = FakeTransport()
        assertEquals(ApprovalActionOutcome.SENT, run(notices, key, "once", t))
        assertEquals(1, t.sent.size)
        assertEquals("a", t.sent[0].first)
        val body = t.sent[0].second as JsonObject
        assertEquals(JsonPrimitive("once"), body["choice"])
        assertEquals(JsonPrimitive(false), body["all"])
        assertNull(notices.find(key))
        // Second tap is stale and sends nothing.
        assertEquals(ApprovalActionOutcome.STALE, run(notices, key, "once", t))
        assertEquals(1, t.sent.size)
    }

    @Test
    fun permanentChoicesAreRefused() {
        val (notices, key) = setup(requestNoticeFor(approval("a"), "default")!!)
        val t = FakeTransport()
        for (choice in listOf("always", "session", "all")) {
            assertEquals(ApprovalActionOutcome.REFUSED, run(notices, key, choice, t))
        }
        assertTrue(t.sent.isEmpty())
    }

    @Test
    fun onceOnlyRequestRejectsDeny() {
        val (notices, key) = setup(requestNoticeFor(approval("a", choices = listOf("once")), "default")!!)
        assertEquals(ApprovalActionOutcome.REFUSED, run(notices, key, "deny", FakeTransport()))
    }

    @Test
    fun appLockScopeChangeAndDisconnectNeverSend() {
        val (notices, key) = setup(requestNoticeFor(approval("a"), "default")!!)
        val t = FakeTransport()
        assertEquals(ApprovalActionOutcome.REFUSED, run(notices, key, "once", t, locked = true))
        assertEquals(ApprovalActionOutcome.SCOPE_CHANGED, run(notices, key, "once", t, scope = "other"))
        t.isConnected = false
        assertEquals(ApprovalActionOutcome.DISCONNECTED, run(notices, key, "once", t))
        t.isConnected = true
        t.generation = 2
        assertEquals(ApprovalActionOutcome.DISCONNECTED, run(notices, key, "once", t))
        assertTrue(t.sent.isEmpty())
        assertNotNull(notices.find(key))
    }

    @Test
    fun failedQueueReportsFailureAndKeepsRequestOpen() {
        val (notices, key) = setup(requestNoticeFor(approval("a"), "default")!!)
        val t = FakeTransport(queueOk = false)
        assertEquals(ApprovalActionOutcome.FAILED, run(notices, key, "deny", t))
        assertNotNull(notices.find(key))
    }

    @Test
    fun legacyUsesAwaitedRespondWithExactRequestId() {
        val event =
            WsEvent.ApprovalRequest(
                command = "ls",
                description = null,
                patternKeys = null,
                sessionId = "rt1",
                requestId = "rid-1",
            )
        val (notices, key) = setup(requestNoticeFor(event, "default")!!)
        val t = FakeTransport()
        assertEquals(ApprovalActionOutcome.RESOLVED, run(notices, key, "deny", t))
        assertEquals(ApprovalRespondParams("rt1", "deny", false, "rid-1"), t.legacy.single())
    }

    @Test
    fun legacyNotResolvedIsStaleNotSuccess() {
        val event = WsEvent.ApprovalRequest("ls", null, null, "rt1", requestId = "rid-1")
        val (notices, key) = setup(requestNoticeFor(event, "default")!!)
        assertEquals(ApprovalActionOutcome.STALE, run(notices, key, "once", FakeTransport(resolved = 0)))
    }

    @Test
    fun legacyErrorIsFailureAndKeepsOpen() {
        val event = WsEvent.ApprovalRequest("ls", null, null, "rt1", requestId = "rid-1")
        val (notices, key) = setup(requestNoticeFor(event, "default")!!)
        assertEquals(ApprovalActionOutcome.FAILED, run(notices, key, "once", FakeTransport(legacyThrows = true)))
        assertNotNull(notices.find(key))
    }

    @Test
    fun legacyWithoutRequestIdHasNoActions() {
        val event = WsEvent.ApprovalRequest("ls", null, null, "rt1", requestId = null)
        assertFalse(requestNoticeFor(event, "default")!!.answerable)
    }
}
