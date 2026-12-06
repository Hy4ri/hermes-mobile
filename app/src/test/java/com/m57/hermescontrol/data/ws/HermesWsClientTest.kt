package com.m57.hermescontrol.data.ws

import android.util.Log
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.CleartextPolicy
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.DashboardSessionTokenRefresher
import com.m57.hermescontrol.data.remote.NetworkMonitor
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.buildFakePersistentCookieJar
import com.m57.hermescontrol.data.remote.mockPlatformServerTrust
import com.m57.hermescontrol.data.session.ActiveSessionHolder
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SubagentInterruptParams
import com.m57.hermescontrol.data.ws.contract.SubagentSteerParams
import com.m57.hermescontrol.profilelock.FakeSharedPreferences
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.profilelock.ProfileLockStore
import com.m57.hermescontrol.profilelock.ProfileLockTarget
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class HermesWsClientTest {
    private lateinit var mockWebServer: MockWebServer

    @Before
    fun setUp() {
        mockPlatformServerTrust()
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockWebServer = MockWebServer()
        mockWebServer.start()

        mockkObject(AuthManager)
        every { AuthManager.wsUrl() } returns mockWebServer.url("/").toString().replace("http://", "ws://")
        every { AuthManager.isAutoReconnect() } returns false
        every { AuthManager.getSessionCookie() } returns null
        // Non-gated by default (token mode) so the gated ticket path is exercised
        // only by the explicit gated-mode test below.
        every { AuthManager.serverStore } returns
            mockk<com.m57.hermescontrol.data.config.ServerStore>().also {
                every { it.getLatestState() } returns
                    com.m57.hermescontrol.data.config
                        .ServerStoreState()
            }

        // Issue #470: clients are built through OkHttpProvider, which now
        // resolves the shared CookieManager.cookieJar. Inject a fake jar so
        // the WS stack can build its OkHttp clients without app context.
        CookieManager.setJarForTest(buildFakePersistentCookieJar())

        mockkObject(DashboardSessionTokenRefresher)
        coEvery { DashboardSessionTokenRefresher.refreshAsync() } returns null
        every { DashboardSessionTokenRefresher.refresh() } returns null

        // Reset state
        HermesWsClient.connectedForTest.set(false)
        HermesWsClient.connectionStatusForTest.value = ConnectionStatus.DISCONNECTED
        HermesWsClient.messageQueueForTest.clear()

        HermesWsClient.disconnect(clearPendingMessages = true) // Ensure it starts clean
        HermesWsClient.releaseExternalActivityConnectionLease()
        HermesWsClient.releaseBackgroundConnectionLease()
        HermesWsClient.setAppForeground(true)
        HermesWsClient.acceptQueuedMessagesForTest.set(true)
    }

    @After
    fun tearDown() {
        try {
            HermesWsClient.releaseExternalActivityConnectionLease()
            HermesWsClient.releaseBackgroundConnectionLease()
            HermesWsClient.disconnect(clearPendingMessages = true)
            HermesWsClient.awaitOpenSocketIdleForTest()
        } finally {
            try {
                mockWebServer.shutdown()
            } finally {
                unmockkAll()
            }
        }
    }

    @Test
    fun childControlsSendExactDedicatedWireRequests() =
        runBlocking {
            val frames = ConcurrentLinkedQueue<JsonObject>()
            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val frame = Json.parseToJsonElement(text).jsonObject
                            frames.add(frame)
                            val method = frame.getValue("method").jsonPrimitive.content
                            val result =
                                buildJsonObject {
                                    put("subagent_id", "child-1")
                                    if (method == "subagent.steer") {
                                        put("status", "queued")
                                        put("text", "Use the index")
                                    } else {
                                        put("found", true)
                                    }
                                }
                            webSocket.send(
                                buildJsonObject {
                                    put("jsonrpc", "2.0")
                                    put("id", frame.getValue("id"))
                                    put("result", result)
                                }.toString(),
                            )
                        }
                    },
                ),
            )
            HermesWsClient.connect()
            withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } }
            val steer =
                HermesWsClient.call(
                    RpcMethods.SUBAGENT_STEER,
                    SubagentSteerParams("parent-1", "child-1", "Use the index"),
                    timeoutMs = 5000,
                    suppressErrorEvent = true,
                )
            val stop =
                HermesWsClient.call(
                    RpcMethods.SUBAGENT_INTERRUPT,
                    SubagentInterruptParams("parent-1", "child-1"),
                    timeoutMs = 5000,
                    suppressErrorEvent = true,
                )
            assertEquals("queued", steer.status)
            assertEquals(true, stop.found)
            assertEquals(
                listOf("subagent.steer", "subagent.interrupt"),
                frames.map {
                    it.getValue("method").jsonPrimitive.content
                },
            )
            assertEquals(
                buildJsonObject {
                    put("session_id", "parent-1")
                    put("subagent_id", "child-1")
                    put("text", "Use the index")
                },
                frames.first().getValue("params"),
            )
            assertEquals(
                buildJsonObject {
                    put("session_id", "parent-1")
                    put("subagent_id", "child-1")
                },
                frames.last().getValue("params"),
            )
            HermesWsClient.disconnect(clearPendingMessages = true)
            withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.DISCONNECTED } }
            assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
        }

    @Test
    fun testConnectAndSend() {
        var serverWebSocket: WebSocket? = null
        val serverLatch = CountDownLatch(1)
        val messageLatch = CountDownLatch(1)
        var receivedMessage: String? = null

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverWebSocket = webSocket
                        serverLatch.countDown()
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        receivedMessage = text
                        messageLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }
        assertTrue("Server failed to accept connection", serverLatch.await(5, TimeUnit.SECONDS))
        assertTrue(HermesWsClient.isConnected)
        assertEquals(ConnectionStatus.CONNECTED, HermesWsClient.connectionStatus.value)

        // Send a message
        val id = HermesWsClient.send("test_method", mapOf("param" to "value"))

        // Verify message received by server
        assertTrue("Message not received", messageLatch.await(5, TimeUnit.SECONDS))
        assertNotNull(receivedMessage)
        val msg = receivedMessage ?: ""
        assertTrue(msg.contains("test_method"))
        assertTrue(msg.contains("value"))
        assertTrue(msg.contains(id))
    }

    @Test
    fun gatewayReadyAdvertisesServerRequestCapability() {
        val capabilityLatch = CountDownLatch(1)
        var capabilityFrame: String? = null

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        webSocket.send(
                            """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{}}}""",
                        )
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        val frame = Json.parseToJsonElement(text).jsonObject
                        if (frame["method"]?.jsonPrimitive?.content == WsMethods.CLIENT_CAPABILITIES) {
                            capabilityFrame = text
                            capabilityLatch.countDown()
                        }
                    }
                },
            ),
        )

        HermesWsClient.connect()

        assertTrue("Capability advertisement not sent", capabilityLatch.await(5, TimeUnit.SECONDS))
        val frame = Json.parseToJsonElement(capabilityFrame ?: "{}").jsonObject
        assertEquals(WsMethods.CLIENT_CAPABILITIES, frame["method"]?.jsonPrimitive?.content)
        assertTrue(
            frame["params"]
                ?.jsonObject
                ?.get("server_requests")
                ?.jsonPrimitive
                ?.content == "true",
        )
    }

    @Test
    fun gatewayReadyCapabilityResponsesAreNotPublished() =
        runBlocking {
            val capabilityLatch = CountDownLatch(1)
            val capabilitySuccessLatch = CountDownLatch(1)
            val ordinaryErrorLatch = CountDownLatch(1)
            var serverWebSocket: WebSocket? = null
            var ordinaryRequestId: String? = null
            val capabilityResponseCount = AtomicInteger(0)

            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: okhttp3.Response,
                        ) {
                            serverWebSocket = webSocket
                            webSocket.send(
                                """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{}}}""",
                            )
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val frame = Json.parseToJsonElement(text).jsonObject
                            val method = frame["method"]?.jsonPrimitive?.content
                            val id = frame["id"]?.jsonPrimitive?.content ?: return
                            when (method) {
                                WsMethods.CLIENT_CAPABILITIES -> {
                                    if (capabilityResponseCount.getAndIncrement() == 0) {
                                        webSocket.send(
                                            """{"jsonrpc":"2.0","id":"$id","error":{"code":-32601,"message":"unknown method: client.capabilities"}}""",
                                        )
                                        capabilityLatch.countDown()
                                    } else {
                                        webSocket.send(
                                            """{"jsonrpc":"2.0","id":"$id","result":{"server_requests":["clarify"]}}""",
                                        )
                                        capabilitySuccessLatch.countDown()
                                    }
                                }

                                "ordinary_method" -> {
                                    ordinaryRequestId = id
                                    webSocket.send(
                                        """{"jsonrpc":"2.0","id":"$id","error":{"code":4000,"message":"ordinary test failure"}}""",
                                    )
                                    ordinaryErrorLatch.countDown()
                                }
                            }
                        }
                    },
                ),
            )

            val firstRpcResponse =
                async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeout(5_000) {
                        HermesWsClient.events.first { it is WsEvent.RpcError || it is WsEvent.RpcResult }
                    }
                }

            HermesWsClient.connect()

            assertTrue("Capability request not rejected", capabilityLatch.await(5, TimeUnit.SECONDS))
            assertTrue(
                "Second gateway.ready was not sent",
                serverWebSocket?.send(
                    """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{}}}""",
                ) == true,
            )
            assertTrue("Capability success was not received", capabilitySuccessLatch.await(5, TimeUnit.SECONDS))
            val sentOrdinaryRequestId = HermesWsClient.send("ordinary_method")
            assertTrue("Ordinary request not rejected", ordinaryErrorLatch.await(5, TimeUnit.SECONDS))

            val publishedEvent = firstRpcResponse.await()
            assertTrue("Capability response leaked into the event stream", publishedEvent is WsEvent.RpcError)
            val publishedError = publishedEvent as WsEvent.RpcError
            assertEquals(sentOrdinaryRequestId, publishedError.id)
            assertEquals(ordinaryRequestId, publishedError.id)
            assertEquals(4000, publishedError.error.code)
            assertEquals("ordinary test failure", publishedError.error.message)
        }

    @Test
    fun testOpenRequestsReplayUsesTheLiveServerRequestDispatcher() =
        runBlocking {
            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: okhttp3.Response,
                        ) {
                            webSocket.send(
                                """{"jsonrpc":"2.0","id":"42","result":{"open_requests":[{"id":"srq-secret",""" +
                                    """"method":"secret","params":{"session_id":"session-1","env_var":"API_KEY",""" +
                                    """"prompt":"Enter API key"}}]}}""",
                            )
                        }
                    },
                ),
            )

            // events has no replay: subscribe before connect() so the frame cannot be missed.
            val received =
                async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeout(15_000) {
                        HermesWsClient.events.first {
                            it is WsEvent.ServerRequest && it.id == "srq-secret"
                        }
                    }
                }
            HermesWsClient.connect()
            val event = received.await() as WsEvent.ServerRequest

            assertEquals("secret", event.method)
            assertEquals("session-1", event.params["session_id"])
            assertEquals("API_KEY", event.params["env_var"])
        }

    @Test
    fun testRespondToServerRequest_preservesIdAndOmitsMethod() {
        val socket = mockk<WebSocket>()
        every { socket.send(any<String>()) } returns true
        every { socket.close(any(), any()) } returns true
        HermesWsClient.webSocketForTest = socket
        HermesWsClient.connectedForTest.set(true)

        val sent =
            HermesWsClient.respondToServerRequest(
                "srq-abc123",
                buildJsonObject { put("value", "hello") },
            )

        assertTrue(sent)
        verify {
            socket.send(
                match<String> { raw ->
                    val frame = Json.parseToJsonElement(raw).jsonObject
                    frame["jsonrpc"]?.jsonPrimitive?.content == "2.0" &&
                        frame["id"]?.jsonPrimitive?.content == "srq-abc123" &&
                        frame["result"]
                            ?.jsonObject
                            ?.get("value")
                            ?.jsonPrimitive
                            ?.content == "hello" &&
                        !frame.containsKey("method")
                },
            )
        }
    }

    @Test
    fun testRespondToServerRequestError_preservesIdAndErrorShape() {
        val socket = mockk<WebSocket>()
        every { socket.send(any<String>()) } returns true
        every { socket.close(any(), any()) } returns true
        HermesWsClient.webSocketForTest = socket
        HermesWsClient.connectedForTest.set(true)

        assertTrue(HermesWsClient.respondToServerRequestError("srq-abc123", -32601, "unsupported"))
        verify {
            socket.send(
                match<String> { raw ->
                    val frame = Json.parseToJsonElement(raw).jsonObject
                    frame["id"]?.jsonPrimitive?.content == "srq-abc123" &&
                        frame["error"]
                            ?.jsonObject
                            ?.get("code")
                            ?.jsonPrimitive
                            ?.content == "-32601" &&
                        frame["error"]
                            ?.jsonObject
                            ?.get("message")
                            ?.jsonPrimitive
                            ?.content == "unsupported" &&
                        !frame.containsKey("method")
                },
            )
        }
    }

    @Test
    fun testFailedSocketSendQueuesMessageForReconnect() {
        val staleSocket = mockk<WebSocket>(relaxed = true)
        every { staleSocket.send(any<String>()) } returns false

        HermesWsClient.webSocketForTest = staleSocket
        HermesWsClient.connectedForTest.set(true)
        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectionStatusForTest.value = ConnectionStatus.CONNECTED

        HermesWsClient.send(WsMethods.PROMPT_SUBMIT, mapOf("session_id" to "s1", "text" to "hello"))

        val queue = HermesWsClient.messageQueueForTest
        assertFalse(HermesWsClient.isConnected)
        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
        assertEquals(1, queue.size)
    }

    @Test
    fun testSendRegistersRequestIdWhileOutboundLockHeld() {
        val outboundLock = HermesWsClient.outboundLockForTest
        var callbackHeldLock = false

        HermesWsClient.send("test.method", onSent = { callbackHeldLock = Thread.holdsLock(outboundLock) })

        assertTrue(callbackHeldLock)
    }

    @Test
    fun testNetworkChangeInvalidatesOldSocketAndOpensReplacementImmediately() {
        every { AuthManager.isAutoReconnect() } returns true
        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectedForTest.set(true)
        val socket = mockk<WebSocket>(relaxed = true)
        every { socket.send(any<String>()) } returns true
        HermesWsClient.webSocketForTest = socket
        val oldGeneration = HermesWsClient.connectionGenerationForTest.get()
        val staleListener = HermesWsClient.createListenerForTest(oldGeneration)
        var replacementOpens = 0
        val deferred = HermesWsClient.request(WsMethods.PROCESS_LIST, mapOf("session_id" to "s1"))

        HermesWsClient.reconnectForNetworkChange { replacementOpens++ }
        staleListener.onClosing(socket, 4401, "expired")
        staleListener.onFailure(socket, IOException("old network lost"), null)

        verify(exactly = 1) { socket.cancel() }
        assertEquals(1, replacementOpens)
        assertEquals(oldGeneration + 1, HermesWsClient.connectionGenerationForTest.get())
        assertFalse(HermesWsClient.isConnected)
        assertEquals(ConnectionStatus.RECONNECTING, HermesWsClient.connectionStatus.value)
        assertEquals(null, HermesWsClient.webSocketForTest)
        assertTrue(deferred.isCompleted)
    }

    @Test
    fun testNetworkLossPreservesAuthExpiredStatus() =
        runBlocking {
            every { AuthManager.isAutoReconnect() } returns true
            HermesWsClient.intentionalCloseForTest.set(false)
            HermesWsClient.connectionStatusForTest.value = ConnectionStatus.AUTH_EXPIRED
            val socket = mockk<WebSocket>(relaxed = true)
            HermesWsClient.webSocketForTest = socket

            HermesWsClient.reconnectForNetworkChange(false)
            HermesWsClient.reconnectForNetworkChange(true)

            assertEquals(ConnectionStatus.AUTH_EXPIRED, HermesWsClient.connectionStatus.value)
            verify(exactly = 0) { socket.cancel() }
        }

    @Test
    fun testBreakBeforeMakeDoesNotReplayAcceptedRequest() {
        every { AuthManager.isAutoReconnect() } returns true
        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectedForTest.set(true)
        val oldSocket = mockk<WebSocket>(relaxed = true)
        every { oldSocket.send(any<String>()) } returns true
        HermesWsClient.webSocketForTest = oldSocket
        HermesWsClient.send(WsMethods.SUBSCRIPTION_CHANGE, mapOf("cancel" to true))
        val queue = HermesWsClient.messageQueueForTest
        assertTrue(queue.isEmpty())

        HermesWsClient.reconnectForNetworkChange(false)
        assertTrue(queue.isEmpty())

        var replacementOpens = 0
        HermesWsClient.reconnectForNetworkChange(true) { replacementOpens++ }
        val replacementSocket = mockk<WebSocket>(relaxed = true)
        every { replacementSocket.send(any<String>()) } returns true
        val replacementListener = HermesWsClient.createListenerForTest(HermesWsClient.connectionGenerationForTest.get())
        replacementListener.onOpen(replacementSocket, mockk(relaxed = true))

        assertEquals(1, replacementOpens)
        assertTrue(queue.isEmpty())
        verify(exactly = 1) { oldSocket.cancel() }
        verify(exactly = 0) { replacementSocket.send(any<String>()) }
    }

    @Test
    fun testNetworkChangePreservesAuthExpiredSocket() {
        every { AuthManager.isAutoReconnect() } returns true
        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectionStatusForTest.value = ConnectionStatus.AUTH_EXPIRED
        val socket = mockk<WebSocket>(relaxed = true)
        HermesWsClient.webSocketForTest = socket

        HermesWsClient.reconnectForNetworkChange()

        assertEquals(ConnectionStatus.AUTH_EXPIRED, HermesWsClient.connectionStatus.value)
        verify(exactly = 0) { socket.cancel() }
    }

    @Test
    fun testReconnectSchedulingIsIdempotentWhilePending() {
        mockkObject(NetworkMonitor)
        every { AuthManager.isAutoReconnect() } returns true
        every { NetworkMonitor.isConnected } returns MutableStateFlow(true)

        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.currentBackoffForTest = 1_000L

        HermesWsClient.scheduleReconnectForTest()
        HermesWsClient.scheduleReconnectForTest()

        assertEquals(2_000L, HermesWsClient.currentBackoffForTest)
    }

    @Test
    fun testCompletedReconnectDoesNotClearReplacementJob() {
        mockkObject(NetworkMonitor)
        every { AuthManager.isAutoReconnect() } returns true
        every { NetworkMonitor.isConnected } returns MutableStateFlow(true)

        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectedForTest.set(false)
        HermesWsClient.currentBackoffForTest = 0L

        val replacementJob = mockk<Job>(relaxed = true)

        val lock = HermesWsClient.outboundLockForTest

        synchronized(lock) {
            HermesWsClient.scheduleReconnectForTest()
            HermesWsClient.reconnectJobForTest = replacementJob
        }

        Thread.sleep(100)
        assertSame(replacementJob, HermesWsClient.reconnectJobForTest)
    }

    @Test
    fun testOversizedRejectedMessageIsNotQueued() {
        val staleSocket = mockk<WebSocket>(relaxed = true)
        every { staleSocket.send(any<String>()) } returns false

        HermesWsClient.webSocketForTest = staleSocket
        HermesWsClient.connectedForTest.set(true)

        HermesWsClient.send(
            WsMethods.PROMPT_SUBMIT,
            mapOf("session_id" to "s1", "text" to "x".repeat(16 * 1024 * 1024 + 1)),
        )

        val queue = HermesWsClient.messageQueueForTest
        assertTrue(queue.isEmpty())
        io.mockk.verify(exactly = 0) { staleSocket.cancel() }
    }

    @Test
    fun testDisconnectedOversizedMessageIsNotQueued() {
        HermesWsClient.send(
            WsMethods.PROMPT_SUBMIT,
            mapOf("session_id" to "s1", "text" to "x".repeat(16 * 1024 * 1024 + 1)),
        )

        val queue = HermesWsClient.messageQueueForTest
        assertTrue(queue.isEmpty())
    }

    @Test
    fun testQueuePressureDoesNotCancelAcceptedFrames() {
        val pressuredSocket = mockk<WebSocket>(relaxed = true)
        every { pressuredSocket.send(any<String>()) } returns false
        every { pressuredSocket.queueSize() } returns 1024L

        HermesWsClient.webSocketForTest = pressuredSocket
        HermesWsClient.connectedForTest.set(true)
        HermesWsClient.intentionalCloseForTest.set(false)

        HermesWsClient.send(WsMethods.PROMPT_SUBMIT, mapOf("session_id" to "s1", "text" to "hello"))

        io.mockk.verify(exactly = 0) { pressuredSocket.cancel() }
        assertNotNull(HermesWsClient.outboundDrainJobForTest)
    }

    @Test
    fun testFailureDuringOutboundDrainSchedulesReconnect() {
        mockkObject(NetworkMonitor)
        every { AuthManager.isAutoReconnect() } returns true
        every { NetworkMonitor.isConnected } returns MutableStateFlow(true)

        val pressuredSocket = mockk<WebSocket>(relaxed = true)
        every { pressuredSocket.send(any<String>()) } returns false
        every { pressuredSocket.queueSize() } returns 1024L

        HermesWsClient.webSocketForTest = pressuredSocket
        HermesWsClient.connectedForTest.set(true)
        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectionGenerationForTest.set(1)
        HermesWsClient.currentBackoffForTest = 1_000L

        HermesWsClient.send(WsMethods.PROMPT_SUBMIT, mapOf("session_id" to "s1", "text" to "hello"))

        val listener = HermesWsClient.createListenerForTest(1)
        listener.onFailure(pressuredSocket, IOException("connection lost"), null)

        assertEquals(2_000L, HermesWsClient.currentBackoffForTest)
    }

    @Test
    fun testReplayPressureSchedulesRecoveryWithoutDroppingHead() {
        val pressuredSocket = mockk<WebSocket>(relaxed = true)
        every { pressuredSocket.send(any<String>()) } returnsMany listOf(true, false)
        every { pressuredSocket.queueSize() } returns 1024L

        val queue = HermesWsClient.messageQueueForTest
        queue.add("{\"jsonrpc\":\"2.0\",\"id\":\"1\"}")
        queue.add("{\"jsonrpc\":\"2.0\",\"id\":\"2\"}")

        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectionGenerationForTest.set(1)
        HermesWsClient.webSocketForTest = pressuredSocket

        val listener = HermesWsClient.createListenerForTest(1)
        listener.onOpen(pressuredSocket, mockk(relaxed = true))

        assertFalse(HermesWsClient.isConnected)
        assertEquals(1, queue.size)
        assertTrue(queue.peek()?.contains("\"2\"") == true)
        io.mockk.verify(exactly = 0) { pressuredSocket.cancel() }
        assertNotNull(HermesWsClient.outboundDrainJobForTest)
    }

    @Test
    fun testStaleOnOpenDoesNotReplayQueue() {
        val staleSocket = mockk<WebSocket>(relaxed = true)
        val currentSocket = mockk<WebSocket>(relaxed = true)
        every { currentSocket.send(any<String>()) } returns true

        HermesWsClient.webSocketForTest = currentSocket
        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectionGenerationForTest.set(2)

        val queue = HermesWsClient.messageQueueForTest
        queue.add("{\"jsonrpc\":\"2.0\",\"id\":\"1\"}")

        val staleListener = HermesWsClient.createListenerForTest(1)
        val currentListener = HermesWsClient.createListenerForTest(2)
        val response = mockk<okhttp3.Response>(relaxed = true)

        staleListener.onOpen(staleSocket, response)
        currentListener.onOpen(currentSocket, response)

        io.mockk.verify(exactly = 0) { staleSocket.send(any<String>()) }
        io.mockk.verify(exactly = 1) { currentSocket.send(any<String>()) }
        assertTrue(queue.isEmpty())
    }

    @Test
    fun testRejectedSendAfterDisconnectIsNotQueued() {
        val staleSocket = mockk<WebSocket>(relaxed = true)
        every { staleSocket.send(any<String>()) } answers {
            HermesWsClient.disconnect(clearPendingMessages = true)
            false
        }

        HermesWsClient.webSocketForTest = staleSocket
        HermesWsClient.connectedForTest.set(true)
        HermesWsClient.intentionalCloseForTest.set(false)

        HermesWsClient.send(WsMethods.PROMPT_SUBMIT, mapOf("session_id" to "s1", "text" to "hello"))

        val queue = HermesWsClient.messageQueueForTest
        assertTrue(queue.isEmpty())
        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
    }

    // PR #1457: queue-only tests still exercise connect(), but own every handshake job so
    // none can touch AuthManager after tearDown removes its mock. No real socket is needed.
    private fun withSuspendedHandshakes(
        expectedCount: Int,
        assertions: () -> Unit,
    ) {
        val started = CountDownLatch(expectedCount)
        val jobs = ConcurrentLinkedQueue<Job>()
        coEvery { DashboardSessionTokenRefresher.refreshAsync() } coAnswers {
            jobs.add(requireNotNull(currentCoroutineContext()[Job]))
            started.countDown()
            awaitCancellation()
        }
        try {
            assertions()
        } finally {
            try {
                assertTrue("Expected connection attempts did not start", started.await(5, TimeUnit.SECONDS))
            } finally {
                HermesWsClient.disconnect(clearPendingMessages = true)
                runBlocking { withTimeout(5_000) { jobs.forEach { it.cancelAndJoin() } } }
            }
        }
        assertEquals(expectedCount, jobs.size)
        assertTrue("Handshake jobs must finish before auth mocks are removed", jobs.all { it.isCompleted })
    }

    @Test
    fun testDisconnectPreservesQueuedMessagesUnlessExplicitlyCleared() =
        withSuspendedHandshakes(expectedCount = 2) {
            HermesWsClient.intentionalCloseForTest.set(false)

            HermesWsClient.send(WsMethods.PROMPT_SUBMIT, mapOf("session_id" to "s1", "text" to "hello"))

            val queue = HermesWsClient.messageQueueForTest
            assertEquals(1, queue.size)

            HermesWsClient.disconnect()
            assertEquals(1, queue.size)

            HermesWsClient.send(WsMethods.PROMPT_SUBMIT, mapOf("session_id" to "s1", "text" to "during reconnect"))
            assertEquals(2, queue.size)

            HermesWsClient.disconnect(clearPendingMessages = true)
            assertTrue(queue.isEmpty())

            HermesWsClient.send(WsMethods.PROMPT_SUBMIT, mapOf("session_id" to "s1", "text" to "after logout"))
            assertTrue(queue.isEmpty())
        }

    @Test
    fun testRejectAllPendingRemovesQueuedAwaitedRpc() =
        withSuspendedHandshakes(expectedCount = 1) {
            HermesWsClient.intentionalCloseForTest.set(false)

            val deferred = HermesWsClient.request(WsMethods.PROCESS_LIST, mapOf("session_id" to "s1"))

            val queue = HermesWsClient.messageQueueForTest
            assertEquals(1, queue.size)

            HermesWsClient.rejectAllPending()

            assertTrue(deferred.isCompleted)
            assertTrue(queue.isEmpty())
        }

    @Test
    fun testAuthClosingCodeSurvivesRejectedSendRecovery() {
        val socket = mockk<WebSocket>(relaxed = true)
        every { socket.send(any<String>()) } returns false
        every { socket.queueSize() } returns 0L

        HermesWsClient.webSocketForTest = socket
        HermesWsClient.connectedForTest.set(true)
        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectionGenerationForTest.set(1)

        val listener = HermesWsClient.createListenerForTest(1)

        listener.onClosing(socket, 4401, "expired")
        HermesWsClient.send(WsMethods.PROMPT_SUBMIT, mapOf("session_id" to "s1", "text" to "hello"))

        assertEquals(ConnectionStatus.AUTH_EXPIRED, HermesWsClient.connectionStatus.value)
        io.mockk.verify(exactly = 0) { socket.cancel() }
    }

    @Test
    fun testSocketFailureDoesNotOverwriteAuthExpired() {
        val socket = mockk<WebSocket>(relaxed = true)
        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectionGenerationForTest.set(1)
        HermesWsClient.connectionStatusForTest.value = ConnectionStatus.AUTH_EXPIRED
        val listener = HermesWsClient.createListenerForTest(1)

        listener.onFailure(socket, IOException("network changed"), null)

        assertEquals(ConnectionStatus.AUTH_EXPIRED, HermesWsClient.connectionStatus.value)
    }

    @Test
    fun testExplicitConnectRetriesAfterAuthExpired() =
        runBlocking {
            HermesWsClient.connectionStatusForTest.value = ConnectionStatus.AUTH_EXPIRED
            HermesWsClient.connectedForTest.set(true)
            val oldSocket = mockk<WebSocket>(relaxed = true)
            HermesWsClient.webSocketForTest = oldSocket
            mockWebServer.enqueue(MockResponse().withClosingWebSocketUpgrade(object : WebSocketListener() {}))

            HermesWsClient.connect()

            withTimeout(5_000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }
            verify(exactly = 1) { oldSocket.cancel() }
        }

    @Test
    fun testDisconnectThenConnectSupersedesBlockedSocketOpen() =
        runBlocking {
            every { AuthManager.baseUrl() } returns mockWebServer.url("/").toString()
            val refreshStarted = CountDownLatch(1)
            val releaseRefresh = CountDownLatch(1)
            val refreshCalls = AtomicInteger(0)
            coEvery { DashboardSessionTokenRefresher.refreshAsync() } answers {
                if (refreshCalls.getAndIncrement() == 0) {
                    refreshStarted.countDown()
                    releaseRefresh.await(5, TimeUnit.SECONDS)
                    "stale-token"
                } else {
                    null
                }
            }
            val staleConnect = thread { HermesWsClient.connect() }
            assertTrue(refreshStarted.await(5, TimeUnit.SECONDS))

            HermesWsClient.disconnect(clearPendingMessages = true)
            mockWebServer.enqueue(MockResponse().withClosingWebSocketUpgrade(object : WebSocketListener() {}))
            val disconnectedGeneration = HermesWsClient.connectionGenerationForTest.get()
            val replacementConnect = thread { HermesWsClient.connect() }
            val generationDeadline = System.currentTimeMillis() + 5_000
            while (HermesWsClient.connectionGenerationForTest.get() == disconnectedGeneration &&
                System.currentTimeMillis() < generationDeadline
            ) {
                Thread.sleep(10)
            }
            assertTrue(HermesWsClient.connectionGenerationForTest.get() > disconnectedGeneration)
            val currentGeneration = HermesWsClient.connectionGenerationForTest.get()

            releaseRefresh.countDown()
            staleConnect.join(5_000)
            replacementConnect.join(5_000)
            withTimeout(5_000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }

            assertFalse(staleConnect.isAlive)
            assertFalse(replacementConnect.isAlive)
            assertEquals(currentGeneration, HermesWsClient.connectionGenerationForTest.get())
            assertEquals(ConnectionStatus.CONNECTED, HermesWsClient.connectionStatus.value)
            verify(exactly = 0) { AuthManager.setRefreshedSocketToken("stale-token") }
        }

    @Test
    fun testReceiveMessage() {
        var serverWebSocket: WebSocket? = null
        val serverLatch = CountDownLatch(1)

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverWebSocket = webSocket
                        serverLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }
        assertTrue(serverLatch.await(5, TimeUnit.SECONDS))

        // Server sends a message to client
        val jsonResponse =
            """
            {
                "jsonrpc": "2.0",
                "id": "1",
                "result": "success"
            }
            """.trimIndent()

        val receivedEvent =
            runBlocking {
                withTimeout(5000) {
                    launch { serverWebSocket?.send(jsonResponse) }
                    HermesWsClient.events.first { it is WsEvent.RpcResult }
                }
            }

        assertTrue(receivedEvent is WsEvent.RpcResult)
        assertEquals("1", (receivedEvent as WsEvent.RpcResult).id)
    }

    @Test
    fun testBackgroundWithoutPendingWorkDisconnects() {
        mockWebServer.enqueue(MockResponse().withClosingWebSocketUpgrade(object : WebSocketListener() {}))
        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }

        HermesWsClient.setAppForeground(false)

        assertFalse(HermesWsClient.isConnected)
        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
    }

    @Test
    fun testExternalActivityLeaseKeepsIdleBackgroundSocketUntilReleased() {
        mockWebServer.enqueue(MockResponse().withClosingWebSocketUpgrade(object : WebSocketListener() {}))
        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }

        HermesWsClient.acquireExternalActivityConnectionLease()
        HermesWsClient.setAppForeground(false)

        assertTrue(HermesWsClient.isConnected)

        HermesWsClient.releaseExternalActivityConnectionLease()

        assertFalse(HermesWsClient.isConnected)
        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
    }

    @Test
    fun testBackgroundConnectionLeaseKeepsIdleBackgroundSocketUntilReleased() {
        mockWebServer.enqueue(MockResponse().withClosingWebSocketUpgrade(object : WebSocketListener() {}))
        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }

        HermesWsClient.acquireBackgroundConnectionLease()
        HermesWsClient.setAppForeground(false)

        assertTrue(HermesWsClient.isConnected)

        HermesWsClient.releaseBackgroundConnectionLease()

        assertFalse(HermesWsClient.isConnected)
        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
    }

    @Test
    fun testBackgroundWithPendingReplyStaysConnected() {
        mockWebServer.enqueue(MockResponse().withClosingWebSocketUpgrade(object : WebSocketListener() {}))
        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }
        HermesWsClient.sendMessage("session-1", "hello")

        HermesWsClient.setAppForeground(false)

        assertTrue(HermesWsClient.isConnected)
    }

    @Test
    fun testRejectedPromptDisconnectsIdleBackgroundSocket() {
        lateinit var serverSocket: WebSocket
        val connectedLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        serverSocket = webSocket
                        connectedLatch.countDown()
                    }
                },
            ),
        )
        HermesWsClient.connect()
        assertTrue(connectedLatch.await(5, TimeUnit.SECONDS))
        val requestId = HermesWsClient.sendMessage("deleted-session", "hello")
        HermesWsClient.setAppForeground(false)

        assertTrue(HermesWsClient.pendingReply)
        serverSocket.send(
            """{"jsonrpc":"2.0","id":"$requestId","error":{"code":4001,"message":"Session not found"}}""",
        )

        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.DISCONNECTED }
            }
        }
        assertFalse(HermesWsClient.pendingReply)
        assertFalse(HermesWsClient.isConnected)
    }

    @Test
    fun testBackgroundQueuedSendDisconnectsAfterFlush() {
        val messageLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        messageLatch.countDown()
                    }
                },
            ),
        )
        HermesWsClient.setAppForeground(false)

        HermesWsClient.send(WsMethods.SESSION_REDIRECT)

        assertTrue(messageLatch.await(5, TimeUnit.SECONDS))
        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.DISCONNECTED }
            }
        }
        assertFalse(HermesWsClient.isConnected)
    }

    @Test
    fun testMessageCompleteDisconnectsIdleBackgroundSocket() {
        lateinit var serverSocket: WebSocket
        val connectedLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        serverSocket = webSocket
                        connectedLatch.countDown()
                    }
                },
            ),
        )
        HermesWsClient.connect()
        assertTrue(connectedLatch.await(5, TimeUnit.SECONDS))
        ActiveSessionHolder.set("runtime-session", "stored-session")
        HermesWsClient.sendMessage("session-1", "hello")
        HermesWsClient.setAppForeground(false)

        val completeEvent =
            """
            {"jsonrpc":"2.0","method":"event","params":{"type":"message.complete",
            "payload":{"text":"done","session_id":"runtime-session"}}}
            """.trimIndent()
        val receivedEvent =
            runBlocking {
                withTimeout(5000) {
                    launch { serverSocket.send(completeEvent) }
                    HermesWsClient.events.first { it is WsEvent.MessageComplete } as WsEvent.MessageComplete
                }
            }

        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.DISCONNECTED }
            }
        }
        assertFalse(HermesWsClient.isConnected)
        assertEquals("stored-session", receivedEvent.storedSessionId)
    }

    @Test
    fun testDisconnect() {
        val serverLatch = CountDownLatch(1)
        val closedLatch = CountDownLatch(1)

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverLatch.countDown()
                    }

                    override fun onClosing(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        closedLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }
        assertTrue(serverLatch.await(5, TimeUnit.SECONDS))

        HermesWsClient.disconnect(clearPendingMessages = true)
        assertFalse(HermesWsClient.isConnected)
        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)

        // Verify server received close frame
        assertTrue(closedLatch.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun testSendMessage() {
        var serverWebSocket: WebSocket? = null
        val serverLatch = CountDownLatch(1)
        val messageLatch = CountDownLatch(1)
        var receivedMessage: String? = null

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverWebSocket = webSocket
                        serverLatch.countDown()
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        receivedMessage = text
                        messageLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }
        assertTrue("Server failed to accept connection", serverLatch.await(5, TimeUnit.SECONDS))

        // Use the convenience method
        HermesWsClient.sendMessage("test_session_id", "Hello Hermes!")

        // Verify message received by server
        assertTrue("Message not received", messageLatch.await(5, TimeUnit.SECONDS))
        assertNotNull(receivedMessage)
        val msg = receivedMessage ?: ""
        assertTrue(msg.contains(WsMethods.PROMPT_SUBMIT))
        assertTrue(msg.contains("test_session_id"))
        assertTrue(msg.contains("Hello Hermes!"))
    }

    @Test
    fun testAutoReconnect() {
        every { AuthManager.isAutoReconnect() } returns true
        // Deterministic reconnect: zero backoff removes the real-time race
        // that flaked this test on loaded CI runners (1s backoff + fixed
        // 5-6s latch windows routinely overshoot under parallel load).
        HermesWsClient.setReconnectBackoffForTest(0L)
        // The reconnect path refreshes the WS token over the network before
        // opening the socket. Stubbed in setUp() so no real HTTP call sits inside the
        // test's timing window (CI network latency was the dominant flake).

        var serverSocket1: WebSocket? = null
        var serverSocket2: WebSocket? = null

        val connect1Latch = CountDownLatch(1)
        val connect2Latch = CountDownLatch(1)

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverSocket1 = webSocket
                        connect1Latch.countDown()
                    }
                },
            ),
        )

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverSocket2 = webSocket
                        connect2Latch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()

        assertTrue("Failed initial connection", connect1Latch.await(15, TimeUnit.SECONDS))
        runBlocking {
            withTimeout(15_000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } }
        }
        assertEquals(ConnectionStatus.CONNECTED, HermesWsClient.connectionStatus.value)

        // Force server to close socket 1 to trigger reconnect
        serverSocket1?.close(1001, "Server shutting down")

        // Wait for the reconnect to trigger. With the test backoff forced to
        // 0ms the RECONNECTING state is transient and can be emitted + consumed
        // before this collector attaches, so we don't gate on the exact
        // intermediate state — we require it to have progressed (RECONNECTING
        // or later). The definitive proof is the second socket opening below.
        val statusNow = HermesWsClient.connectionStatus.value
        assertTrue(
            "Expected reconnect to trigger (RECONNECTING or later), was $statusNow",
            statusNow == ConnectionStatus.RECONNECTING ||
                statusNow == ConnectionStatus.CONNECTING ||
                statusNow == ConnectionStatus.CONNECTED,
        )

        // The client should now attempt to reconnect after the (0ms) backoff.
        // Wait for the second connection to hit the server. Generous ceiling:
        // loaded CI runners routinely stretch short wall-clock windows.
        try {
            assertTrue("Failed to reconnect", connect2Latch.await(30, TimeUnit.SECONDS))
            runBlocking {
                withTimeout(15_000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } }
            }
            assertEquals(ConnectionStatus.CONNECTED, HermesWsClient.connectionStatus.value)
        } finally {
            // Restore production backoff so later tests see the default, even
            // if an assertion above threw.
            HermesWsClient.setReconnectBackoffForTest(1_000L)
        }
    }

    // ── TEST-10: WS reconnect state recovery ────────────────────────────

    @Test
    fun testBackoffResetsOnSuccessfulConnect() {
        every { AuthManager.isAutoReconnect() } returns true
        // Pin the initial backoff so this test's reset assertion is
        // deterministic regardless of what earlier tests configured.
        HermesWsClient.setReconnectBackoffForTest(1_000L)

        val serverLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }

        // After connect, backoff should be back to initial
        assertEquals(
            "Backoff should reset to initial after successful connect",
            1000L,
            HermesWsClient.currentBackoffForTest,
        )
    }

    @Test
    fun testIntentionalClosePreventsReconnect() {
        every { AuthManager.isAutoReconnect() } returns true

        val serverLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }

        // Disconnect — this sets intentionalClose = true and cancels reconnect
        HermesWsClient.disconnect(clearPendingMessages = true)
        var replacementOpens = 0
        HermesWsClient.reconnectForNetworkChange(false)
        HermesWsClient.reconnectForNetworkChange(true) { replacementOpens++ }

        assertFalse(HermesWsClient.isConnected)
        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
        assertEquals(0, replacementOpens)
    }

    @Test
    fun testDoubleConnect_ignoresSecondCallWhenConnected() {
        val serverLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }
        assertTrue(HermesWsClient.isConnected)

        // Second connect call should be a no-op
        HermesWsClient.connect()
        assertTrue(HermesWsClient.isConnected)
        assertEquals(ConnectionStatus.CONNECTED, HermesWsClient.connectionStatus.value)
    }

    @Test
    fun testStatusTransitionOnConnect() {
        val letUpgradeProceed = CountDownLatch(1)
        mockWebServer.dispatcher =
            object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                    if (!letUpgradeProceed.await(5, TimeUnit.SECONDS)) return MockResponse().setResponseCode(503)
                    return MockResponse().withClosingWebSocketUpgrade(object : WebSocketListener() {})
                }
            }

        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
        try {
            HermesWsClient.connect()
            assertEquals(ConnectionStatus.CONNECTING, HermesWsClient.connectionStatus.value)
        } finally {
            letUpgradeProceed.countDown()
        }

        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }
        assertEquals(ConnectionStatus.CONNECTED, HermesWsClient.connectionStatus.value)
    }

    @Test
    fun testDisconnectWhileReconnecting_transitionsToDisconnected() {
        every { AuthManager.isAutoReconnect() } returns true

        val connectLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        connectLatch.countDown()
                    }
                },
            ),
        )

        // Enqueue a second response for reconnect attempt
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        // No-op — should be cancelled
                    }
                },
            ),
        )

        HermesWsClient.connect()
        assertTrue(connectLatch.await(5, TimeUnit.SECONDS))
        runBlocking { withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } } }

        // Disconnect (sets intentionalClose) — after this, reconnect should be prevented
        HermesWsClient.disconnect(clearPendingMessages = true)
        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
        assertFalse(HermesWsClient.isConnected)
    }

    // ── Issue #635: gated-mode WS ticket fetch must not be blocked by a
    // missing bare-name session cookie (HTTPS deployments prefix it with
    // __Host- / __Secure-). ────────────────────────────────────────────────

    @Test
    fun testGatedMode_attemptsTicketFetchWithoutBareCookie() {
        // Force gated mode (ws auth via ticket, not loopback token).
        every { AuthManager.serverStore } returns
            mockk<com.m57.hermescontrol.data.config.ServerStore>().also {
                every { it.getLatestState() } returns
                    com.m57.hermescontrol.data.config
                        .ServerStoreState(wsAuthParam = "ticket")
            }
        every { AuthManager.currentDataScope() } returns null
        // No bare-name session cookie present (the prefixed one is server-side).
        every { AuthManager.getSessionCookie() } returns null
        // setToken is exercised by the ticket refresh; stub it (AuthManager is
        // a mocked object, so unstubbed calls throw).
        every { AuthManager.setRefreshedSocketToken(any()) } returns Unit

        // Separate server for the ticket endpoint so its queue can't interleave
        // with the WebSocket upgrade on the main mockWebServer.
        val ticketServer = MockWebServer()
        ticketServer.start()
        every { AuthManager.endpointForBuild() } returns
            ServerEndpoint.parse(
                ticketServer.url("/").toString(),
                CleartextPolicy.ALLOW_WITH_WARNING,
            )
        ticketServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ticket":"refreshed-ticket"}"""),
        )

        val connectLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        connectLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()

        // Before the fix, a null bare cookie short-circuited to AUTH_EXPIRED and
        // the ticket endpoint was NEVER called. After the fix it is attempted,
        // so the connection reaches CONNECTED.
        assertTrue(
            "Gated WS ticket fetch should be attempted even without a bare cookie",
            connectLatch.await(5, TimeUnit.SECONDS),
        )
        // The server-side onOpen latch fires a hair before the client receives
        // the 101 handshake and WsListenerImpl sets CONNECTED — await the real
        // status transition (as every other connect test does) instead of a
        // racy read that can observe CONNECTING.
        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }
        }
        assertEquals(ConnectionStatus.CONNECTED, HermesWsClient.connectionStatus.value)

        ticketServer.shutdown()
    }

    @Test
    fun testGatedMode_permanentTicketFailureStopsRetrying() {
        every { AuthManager.isAutoReconnect() } returns true
        every { AuthManager.serverStore } returns
            mockk<com.m57.hermescontrol.data.config.ServerStore>().also {
                every { it.getLatestState() } returns
                    com.m57.hermescontrol.data.config
                        .ServerStoreState(wsAuthParam = "ticket")
            }
        every { AuthManager.currentDataScope() } returns null

        val ticketServer = MockWebServer()
        ticketServer.start()
        ticketServer.enqueue(MockResponse().setResponseCode(400))
        every { AuthManager.endpointForBuild() } returns
            ServerEndpoint.parse(
                ticketServer.url("/").toString(),
                CleartextPolicy.ALLOW_WITH_WARNING,
            )

        HermesWsClient.connect()

        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.DISCONNECTED }
            }
        }
        assertEquals(ConnectionStatus.DISCONNECTED, HermesWsClient.connectionStatus.value)
        ticketServer.shutdown()
    }

    @Test
    fun testGatedMode_transientTicketFailureKeepsReconnectFlow() {
        every { AuthManager.isAutoReconnect() } returns true
        every { AuthManager.serverStore } returns
            mockk<com.m57.hermescontrol.data.config.ServerStore>().also {
                every { it.getLatestState() } returns
                    com.m57.hermescontrol.data.config
                        .ServerStoreState(wsAuthParam = "ticket")
            }
        every { AuthManager.currentDataScope() } returns null

        val unavailableTicketServer = MockWebServer()
        unavailableTicketServer.start()
        val unavailableEndpoint = unavailableTicketServer.url("/").toString()
        unavailableTicketServer.shutdown()
        every { AuthManager.endpointForBuild() } returns
            ServerEndpoint.parse(
                unavailableEndpoint,
                CleartextPolicy.ALLOW_WITH_WARNING,
            )

        HermesWsClient.connect()

        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.RECONNECTING }
            }
        }
        assertEquals(ConnectionStatus.RECONNECTING, HermesWsClient.connectionStatus.value)
    }

    @Test
    fun testGatedMode_parsesEscapedTicketFromRealJsonShape() {
        every { AuthManager.isAutoReconnect() } returns true
        every { AuthManager.serverStore } returns
            mockk<com.m57.hermescontrol.data.config.ServerStore>().also {
                every { it.getLatestState() } returns
                    com.m57.hermescontrol.data.config
                        .ServerStoreState(wsAuthParam = "ticket")
            }
        every { AuthManager.currentDataScope() } returns null
        every { AuthManager.setRefreshedSocketToken(any()) } returns Unit

        val ticketServer = MockWebServer()
        ticketServer.start()
        // Real backend shape with an ESCAPED QUOTE inside the ticket value.
        // Built from char vals so nobody has to count backslashes again:
        //   wire body == {"ticket":"a<backslash><dquote>y","ttl_seconds":30}
        // The old regex ([^"]+) stops at the inner dquote and extracts "a<bs>",
        // which never equals the real ticket — only the JSON parser survives.
        val bs = 92.toChar() // backslash
        val dq = 34.toChar() // dquote
        val wireTicket = "a" + bs + dq + "y"

        fun jsonEscape(s: String): String = s.replace("$bs", "$bs$bs").replace("$dq", "$bs$dq")
        val wireBody = """{"ticket":"${jsonEscape(wireTicket)}","ttl_seconds":30}"""
        ticketServer.enqueue(MockResponse().setResponseCode(200).setBody(wireBody))
        every { AuthManager.endpointForBuild() } returns
            ServerEndpoint.parse(
                ticketServer.url("/").toString(),
                CleartextPolicy.ALLOW_WITH_WARNING,
            )

        HermesWsClient.connect()

        io.mockk.verify(timeout = 5000) { AuthManager.setRefreshedSocketToken(wireTicket) }
        ticketServer.shutdown()
    }

    @Test
    fun testStaleSocketIsCancelledByWatchdog() {
        var serverWebSocket: WebSocket? = null
        val serverLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverWebSocket = webSocket
                        serverLatch.countDown()
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        // Any inbound frame refreshes liveness — send nothing,
                        // simulating a dead NAT'd link where only client pings flow.
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }
        }
        assertTrue(serverLatch.await(5, TimeUnit.SECONDS))
        assertTrue(HermesWsClient.isConnected)

        // Backdate liveness past the staleness threshold, then force one
        // synchronous watchdog pass. Deterministic — no real-time waiting.
        HermesWsClient.forceHealthCheckForTest(staleMillis = 200_000L)

        // Cancel fires onFailure on an OkHttp thread; with auto-reconnect off
        // (setUp default) the terminal state settles away from CONNECTED. onFailure clears
        // `connected` before it publishes the status, so wait for both, not the flag alone.
        val deadline = System.currentTimeMillis() + 5000
        while (
            (HermesWsClient.isConnected || HermesWsClient.connectionStatus.value == ConnectionStatus.CONNECTED) &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(25)
        }
        assertFalse("Stale socket was not cancelled", HermesWsClient.isConnected)
        assertTrue(
            "Status stuck at CONNECTED after stale cancel",
            HermesWsClient.connectionStatus.value != ConnectionStatus.CONNECTED,
        )
    }

    @Test
    fun testSequenceNumberDeduplication() {
        var serverWebSocket: WebSocket? = null
        val serverLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverWebSocket = webSocket
                        serverLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }
        }
        assertTrue(serverLatch.await(5, TimeUnit.SECONDS))
        val ws = serverWebSocket
        assertNotNull(ws)

        val receivedTokens = Collections.synchronizedList(mutableListOf<String>())
        val tokenALatch = CountDownLatch(1)
        val tokenBLatch = CountDownLatch(1)
        val collectorJob =
            // Subscribe before sending A: this SharedFlow does not replay missed tokens (#1163).
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch(
                start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED,
            ) {
                HermesWsClient.events.collect { event ->
                    if (event is WsEvent.MessageToken) {
                        receivedTokens.add(event.token)
                        when (event.token) {
                            "A" -> tokenALatch.countDown()
                            "B" -> tokenBLatch.countDown()
                        }
                    }
                }
            }

        // Send seq 1
        ws!!.send(
            """{"method":"event","params":{"type":"message.token","session_id":"s1","seq":1,"payload":{"text":"A"}}}""",
        )
        assertTrue(tokenALatch.await(5, TimeUnit.SECONDS))
        assertEquals(1, HermesWsClient.getSeqWatermarks()["s1"])
        assertEquals(listOf("A"), receivedTokens)

        // Send duplicate seq 1 -> should be dropped
        ws.send(
            """{"method":"event","params":{"type":"message.token","session_id":"s1","seq":1,""" +
                """"payload":{"text":"A-dup"}}}""",
        )
        Thread.sleep(100)
        assertEquals(1, HermesWsClient.getSeqWatermarks()["s1"])
        assertEquals(listOf("A"), receivedTokens)

        // Send seq 2 -> should be accepted
        ws.send(
            """{"method":"event","params":{"type":"message.token","session_id":"s1","seq":2,"payload":{"text":"B"}}}""",
        )
        assertTrue(tokenBLatch.await(5, TimeUnit.SECONDS))
        assertEquals(2, HermesWsClient.getSeqWatermarks()["s1"])
        assertEquals(listOf("A", "B"), receivedTokens)

        collectorJob.cancel()
    }

    @Test
    fun testEpochChangeClearsWatermarks() {
        var serverWebSocket: WebSocket? = null
        val serverLatch = CountDownLatch(1)
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverWebSocket = webSocket
                        serverLatch.countDown()
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }
        }
        assertTrue(serverLatch.await(5, TimeUnit.SECONDS))
        val ws = serverWebSocket
        assertNotNull(ws)

        // Initial gateway.ready with epoch-1
        ws!!.send(
            """{"method":"event","params":{"type":"gateway.ready","payload":{"replay_epoch":"epoch-1"}}}""",
        )
        Thread.sleep(100)
        HermesWsClient.setSeqWatermark("s1", 10)
        assertEquals(10, HermesWsClient.getSeqWatermarks()["s1"])

        // Second gateway.ready with new epoch-2 -> backend restarted, watermarks cleared
        ws.send(
            """{"method":"event","params":{"type":"gateway.ready","payload":{"replay_epoch":"epoch-2"}}}""",
        )
        Thread.sleep(100)
        assertTrue(HermesWsClient.getSeqWatermarks().isEmpty())
    }

    @Test
    fun testReplayOnReconnectFlow() {
        var serverWebSocket: WebSocket? = null
        val serverLatch = CountDownLatch(1)
        val requestLatch = CountDownLatch(1)
        var receivedMethod: String? = null
        var receivedRequest: JsonObject? = null
        val receivedTokens = Collections.synchronizedList(mutableListOf<String>())
        val collectorJob =
            CoroutineScope(Dispatchers.IO).launch {
                HermesWsClient.events.collect { event ->
                    if (event is WsEvent.MessageToken) receivedTokens.add(event.token)
                }
            }

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverWebSocket = webSocket
                        serverLatch.countDown()
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        if (text.contains(WsMethods.SESSION_EVENTS_SINCE)) {
                            receivedRequest = OkHttpProvider.json.parseToJsonElement(text) as JsonObject
                            receivedMethod = WsMethods.SESSION_EVENTS_SINCE
                            // Extract ID from JSON-RPC request
                            val id = Regex(""""id":"([^"]+)"""").find(text)?.groupValues?.get(1) ?: "1"
                            webSocket.send(
                                """{"jsonrpc":"2.0","id":"$id","result":{"epoch":"ep1","events":""" +
                                    """[{"type":"message.token","session_id":"s1","seq":6,""" +
                                    """"payload":{"text":"replayed"}}]}}""",
                            )
                            requestLatch.countDown()
                        }
                    }
                },
            ),
        )

        HermesWsClient.setSeqWatermark("s1", 5)
        HermesWsClient.connect()
        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }
        }
        assertTrue(serverLatch.await(5, TimeUnit.SECONDS))
        assertTrue(requestLatch.await(5, TimeUnit.SECONDS))
        assertEquals(WsMethods.SESSION_EVENTS_SINCE, receivedMethod)
        val request = requireNotNull(receivedRequest)
        assertEquals(WsMethods.SESSION_EVENTS_SINCE, request["method"]?.jsonPrimitive?.content)
        val params = requireNotNull(request["params"] as? JsonObject)
        assertEquals("s1", params["session_id"]?.jsonPrimitive?.content)
        assertEquals("5", params["last_seen"]?.jsonPrimitive?.content)
        assertFalse(params.containsKey("since_seq"))

        // Wait for replay processing
        Thread.sleep(200)
        assertEquals(6, HermesWsClient.getSeqWatermarks()["s1"])
        assertEquals(listOf("replayed"), receivedTokens)
        collectorJob.cancel()
    }

    @Test
    fun testStreamingDedupPreservesSessionFallbackAndNumericSequenceSemantics() {
        // Issue #1163: exercise the real listener, including the early duplicate return.
        val socket = mockk<WebSocket>(relaxed = true)
        HermesWsClient.intentionalCloseForTest.set(false)
        val listener = HermesWsClient.createListenerForTest(HermesWsClient.connectionGenerationForTest.get())
        // Directly install the transport listener so onMessage runs even
        // though this test never performed a real OkHttp connect.
        HermesWsClient.webSocketForTest = socket
        mockkObject(EventParser)

        val seqValues = listOf("6", "6.9", "4294967302", "\"6\"", "null", "true", "{}", "[]")
        for ((index, seq) in seqValues.withIndex()) {
            val sid = "stream-$index"
            HermesWsClient.setSeqWatermark(sid, 5)
            val text =
                """{"method":"event","params":{"type":"message.token","session_id":false,"seq":$seq,""" +
                    """"payload":{"session_id":"$sid","text":"chunk"}}}"""
            listener.onMessage(socket, text)
            listener.onMessage(socket, text)
            val numeric = index < 3
            assertEquals(if (numeric) 6 else 5, HermesWsClient.getSeqWatermarks()[sid])
            verify(exactly = if (numeric) 1 else 2) { EventParser.parse(any(), text) }
        }
    }

    @Test
    fun testTerminalCloseCode4403SetsAuthExpired() {
        val socket = mockk<WebSocket>(relaxed = true)
        HermesWsClient.intentionalCloseForTest.set(false)
        HermesWsClient.connectionGenerationForTest.set(1)

        val listener = HermesWsClient.createListenerForTest(1)

        listener.onClosing(socket, 4403, "forbidden origin")
        assertEquals(ConnectionStatus.AUTH_EXPIRED, HermesWsClient.connectionStatus.value)
    }

    @Test
    fun testReplayTruncatedEmitsTranscriptResyncRequired() {
        var serverWebSocket: WebSocket? = null
        val serverLatch = CountDownLatch(1)
        val requestLatch = CountDownLatch(1)
        var receivedMethod: String? = null
        val receivedEvents = Collections.synchronizedList(mutableListOf<WsEvent>())

        val collectJob =
            CoroutineScope(Dispatchers.IO).launch {
                HermesWsClient.events.collect { receivedEvents.add(it) }
            }

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverWebSocket = webSocket
                        serverLatch.countDown()
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        if (text.contains(WsMethods.SESSION_EVENTS_SINCE)) {
                            receivedMethod = WsMethods.SESSION_EVENTS_SINCE
                            val id = Regex(""""id":"([^"]+)"""").find(text)?.groupValues?.get(1) ?: "1"
                            webSocket.send(
                                """{"jsonrpc":"2.0","id":"$id","result":""" +
                                    """{"epoch":"ep1","truncated":true,"latest_seq":100,"events":[]}}""",
                            )
                            requestLatch.countDown()
                        }
                    }
                },
            ),
        )

        HermesWsClient.setSeqWatermark("s1", 5)
        HermesWsClient.connect()
        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }
        }
        assertTrue(serverLatch.await(5, TimeUnit.SECONDS))
        assertTrue(requestLatch.await(5, TimeUnit.SECONDS))
        assertEquals(WsMethods.SESSION_EVENTS_SINCE, receivedMethod)

        // Wait for replay processing
        Thread.sleep(300)
        assertEquals(100, HermesWsClient.getSeqWatermarks()["s1"])
        val resyncEvent = receivedEvents.filterIsInstance<WsEvent.TranscriptResyncRequired>().firstOrNull()
        assertNotNull(resyncEvent)
        assertEquals("s1", resyncEvent?.sessionId)
        collectJob.cancel()
    }

    @Test
    fun testPingMethodConstant() {
        assertEquals("ping", WsMethods.PING)
        assertEquals("gateway.ping", WsMethods.GATEWAY_PING)
    }

    @Test
    fun testPingMeasuresLatencyAndUpdatesTimestamp() {
        var serverWebSocket: WebSocket? = null
        val serverLatch = CountDownLatch(1)
        val pingLatch = CountDownLatch(1)
        var pingReceived = false

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverWebSocket = webSocket
                        serverLatch.countDown()
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        if (text.contains(""""method":"ping"""") || text.contains(""""method":"gateway.ping"""")) {
                            pingReceived = true
                            val id = Regex(""""id":"([^"]+)"""").find(text)?.groupValues?.get(1) ?: "1"
                            webSocket.send(
                                """{"jsonrpc":"2.0","id":"$id","result":{"pong":true,"timestamp":1700000000.0}}""",
                            )
                            pingLatch.countDown()
                        }
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }
        }
        assertTrue(serverLatch.await(5, TimeUnit.SECONDS))

        val latency =
            runBlocking {
                HermesWsClient.ping(timeoutMs = 5000)
            }

        assertTrue(pingLatch.await(5, TimeUnit.SECONDS))
        assertTrue(pingReceived)
        assertTrue(latency >= 0)
        assertNotNull(HermesWsClient.lastLatencyMs.value)
        assertEquals(latency, HermesWsClient.lastLatencyMs.value)
        assertTrue(HermesWsClient.lastPongTimestamp > 0)
    }

    @Test
    fun testProbeLivenessOnTransportChangeCancelsSocketWhenPingFails() {
        HermesWsClient.connectedForTest.set(true)

        val failureLatch = CountDownLatch(1)
        HermesWsClient.probeLivenessOnTransportChange(
            timeoutMs = 50L,
            onFailureAction = {
                failureLatch.countDown()
            },
        )

        assertTrue("Expected failure action to be invoked on failed ping", failureLatch.await(3, TimeUnit.SECONDS))
    }

    @Test
    fun testProbeLivenessOnTransportChangeSkipsWhenDisconnected() {
        HermesWsClient.connectedForTest.set(false)

        var failureInvoked = false
        HermesWsClient.probeLivenessOnTransportChange(
            onFailureAction = {
                failureInvoked = true
            },
        )

        Thread.sleep(100)
        assertFalse(failureInvoked)
    }

    @Test
    fun testProbeLivenessOnTransportChangeSucceedsWhenServerAnswers() {
        val serverLatch = CountDownLatch(1)

        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: okhttp3.Response,
                    ) {
                        serverLatch.countDown()
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        if (text.contains(""""method":"gateway.ping"""") || text.contains(""""method":"ping"""")) {
                            val id = Regex(""""id":"([^"]+)"""").find(text)?.groupValues?.get(1) ?: "1"
                            webSocket.send(
                                """{"jsonrpc":"2.0","id":"$id","result":{"pong":true,"timestamp":1700000000.0}}""",
                            )
                        }
                    }
                },
            ),
        )

        HermesWsClient.connect()
        runBlocking {
            withTimeout(5000) {
                HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED }
            }
        }
        assertTrue(serverLatch.await(5, TimeUnit.SECONDS))

        var failureInvoked = false
        HermesWsClient.probeLivenessOnTransportChange(
            onFailureAction = {
                failureInvoked = true
            },
        )

        Thread.sleep(500)
        assertFalse("Expected socket to remain connected when ping succeeds", failureInvoked)
    }

    @Test
    fun `profile lock fails global config writes locally and keeps session writes`() {
        ProfileLock.setStoreForTest(ProfileLockStore(FakeSharedPreferences()))
        try {
            ProfileLock.enable(ProfileLockTarget(null, "kids"), "4826")

            val global =
                HermesWsClient.request(
                    WsMethods.CONFIG_SET,
                    mapOf(
                        "key" to "reasoning",
                        "value" to "high",
                        "scope" to "global",
                    ),
                )
            assertTrue(global.isCompleted)
            val error = runCatching { kotlinx.coroutines.runBlocking { global.await() } }.exceptionOrNull()
            assertEquals(HermesWsClient.PROFILE_LOCKED_MESSAGE, error?.message)

            val sendId =
                HermesWsClient.send(
                    WsMethods.CONFIG_SET,
                    mapOf(
                        "key" to "model",
                        "value" to "x",
                        "scope" to "global",
                    ),
                )
            assertTrue(sendId.startsWith("profile-locked-"))

            val session =
                HermesWsClient.request(
                    WsMethods.CONFIG_SET,
                    mapOf(
                        "key" to "reasoning",
                        "value" to "high",
                        "session_id" to "s1",
                    ),
                )
            // Session writes reach the normal RPC path (queued or failed for the closed test socket), never the lock.
            val sessionError =
                if (session.isCompleted) {
                    runCatching { kotlinx.coroutines.runBlocking { session.await() } }
                        .exceptionOrNull()
                } else {
                    null
                }
            assertNotEquals(HermesWsClient.PROFILE_LOCKED_MESSAGE, sessionError?.message)
            session.cancel()
        } finally {
            ProfileLock.setStoreForTest(null)
        }
    }
}
