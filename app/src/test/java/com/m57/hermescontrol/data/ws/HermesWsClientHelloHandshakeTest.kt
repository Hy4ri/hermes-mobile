package com.m57.hermescontrol.data.ws

import android.util.Log
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.DashboardSessionTokenRefresher
import com.m57.hermescontrol.data.remote.buildFakePersistentCookieJar
import com.m57.hermescontrol.data.remote.mockPlatformServerTrust
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HermesWsClientHelloHandshakeTest {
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
        every { AuthManager.serverStore } returns
            mockk<com.m57.hermescontrol.data.config.ServerStore>().also {
                every { it.getLatestState() } returns
                    com.m57.hermescontrol.data.config
                        .ServerStoreState()
            }

        CookieManager.setJarForTest(buildFakePersistentCookieJar())

        mockkObject(DashboardSessionTokenRefresher)
        coEvery { DashboardSessionTokenRefresher.refreshAsync() } returns null
        every { DashboardSessionTokenRefresher.refresh() } returns null

        HermesWsClient.connectedForTest.set(false)
        HermesWsClient.connectionStatusForTest.value = ConnectionStatus.DISCONNECTED
        HermesWsClient.messageQueueForTest.clear()
        HermesWsClient.disconnect(clearPendingMessages = true)
        HermesWsClient.clearHelloCapableBackendsForTest()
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
            HermesWsClient.clearHelloCapableBackendsForTest()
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
    fun normalizeWsBackendKeyStripsTicketAndTokenOnly() {
        val base = "ws://192.168.1.57:9119/ws?ticket=one-use-abc&mode=chat"
        val second = "ws://192.168.1.57:9119/ws?mode=chat&token=secret-xyz"
        assertEquals(normalizeWsBackendKey(base), normalizeWsBackendKey(second))
        assertFalse(normalizeWsBackendKey(base).contains("ticket"))
        assertFalse(normalizeWsBackendKey(base).contains("secret-xyz"))
        assertTrue(normalizeWsBackendKey(base).contains("mode=chat"))
        assertFalse(
            normalizeWsBackendKey("ws://192.168.1.57:9119/ws") ==
                normalizeWsBackendKey("wss://192.168.1.57:9119/ws"),
        )
    }

    @Test
    fun resumedHandshakeFoldsCapabilitiesAndReconnectReplayIntoSingleHelloFrame() =
        runBlocking {
            val firstMethods = CopyOnWriteArrayList<String>()
            val firstHelloLatch = CountDownLatch(1)
            val firstCapIdentityLatch = CountDownLatch(1)

            // Connection 1 (cold start): advertises resumed_handshake=true, sends sequenced event to establish watermark.
            val ticketCounter = AtomicInteger(0)
            every { AuthManager.wsUrl() } answers {
                val base = mockWebServer.url("/ws").toString().replace("http://", "ws://")
                "$base?ticket=t-${ticketCounter.incrementAndGet()}"
            }

            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            webSocket.send(
                                """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"resumed_handshake":true,"replay_epoch":"ep-1","session_authority":true}}}""",
                            )
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val frame = Json.parseToJsonElement(text).jsonObject
                            val method = frame["method"]?.jsonPrimitive?.content ?: return
                            val id = frame["id"]?.jsonPrimitive?.content ?: return
                            firstMethods.add(method)
                            when (method) {
                                WsMethods.CLIENT_HELLO -> {
                                    webSocket.send(
                                        """{"jsonrpc":"2.0","id":"$id","result":{"capabilities_result":{"declines_not_shown":true,"canonical_clarify_batch":true,"client_activity":true},"skin_etag":"etag-1","per_session_replay":[],"open_requests":[]}}""",
                                    )
                                    firstHelloLatch.countDown()
                                }

                                WsMethods.CLIENT_CAPABILITIES -> {
                                    webSocket.send("""{"jsonrpc":"2.0","id":"$id","result":{"server_requests":[]}}""")
                                    firstCapIdentityLatch.countDown()
                                }
                            }
                        }
                    },
                ),
            )

            HermesWsClient.connect()
            assertTrue("client.hello not sent on first connect", firstHelloLatch.await(5, TimeUnit.SECONDS))
            assertTrue("client identity capabilities not sent", firstCapIdentityLatch.await(5, TimeUnit.SECONDS))
            assertEquals(WsMethods.CLIENT_HELLO, firstMethods.first())
            withTimeout(5_000) {
                HermesWsClient.rpcChannel.clientActivity.first { it }
            }
            assertTrue(HermesWsClient.declinesNotShown)
            assertTrue(HermesWsClient.canonicalClarifyBatch)
            assertTrue(HermesWsClient.isHelloCapableBackendForTest(AuthManager.wsUrl()))

            // Establish watermark and disconnect WITHOUT clearing watermarks (simulates idle/network reconnect).
            HermesWsClient.setSeqWatermark("sess-1", 10)
            HermesWsClient.disconnect(clearPendingMessages = false)
            HermesWsClient.awaitOpenSocketIdleForTest()

            // Connection 2 (reconnect with a NEW ticket): must NOT fan out session.events.since,
            // must send ONE client.hello carrying watermark=10, and deliver replay + open_requests.
            val reconnectMethods = CopyOnWriteArrayList<String>()
            var reconnectHelloParams: JsonObject? = null
            val reconnectHelloLatch = CountDownLatch(1)

            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            webSocket.send(
                                """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"resumed_handshake":true,"replay_epoch":"ep-1","session_authority":true}}}""",
                            )
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val frame = Json.parseToJsonElement(text).jsonObject
                            val method = frame["method"]?.jsonPrimitive?.content ?: return
                            val id = frame["id"]?.jsonPrimitive?.content ?: return
                            reconnectMethods.add(method)
                            if (method == WsMethods.CLIENT_HELLO) {
                                reconnectHelloParams = frame["params"]?.jsonObject
                                webSocket.send(
                                    """{"jsonrpc":"2.0","id":"$id","result":{"capabilities_result":{"declines_not_shown":true,"canonical_clarify_batch":false,"client_activity":false},"skin_etag":"etag-1","per_session_replay":[{"session_id":"sess-1","events":[{"type":"message.token","session_id":"sess-1","seq":11,"payload":{"text":"folded-token"}}],"latest_seq":11,"last_sequence":11,"epoch":"ep-1","replay_epoch":"ep-1","truncated":false,"snapshot_required":false,"count":1,"open_requests":null,"error":null}],"open_requests":[{"id":"open-req-1","method":"approval","params":{"session_id":"sess-1","command":"ls"}}]}}""",
                                )
                                reconnectHelloLatch.countDown()
                            }
                        }
                    },
                ),
            )

            val replayedTokenDeferred =
                async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeout(5_000) {
                        HermesWsClient.events.first { it is WsEvent.MessageToken && it.token == "folded-token" }
                    }
                }
            val openRequestDeferred =
                async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeout(5_000) {
                        HermesWsClient.events.first { it is WsEvent.ServerRequest && it.id == "open-req-1" }
                    }
                }
            val leakedRpcEvents = CopyOnWriteArrayList<WsEvent>()
            val leakCollector =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    HermesWsClient.events.collect { ev ->
                        if (ev is WsEvent.RpcResult || ev is WsEvent.RpcError) leakedRpcEvents.add(ev)
                    }
                }

            HermesWsClient.connect()
            assertTrue("Reconnect client.hello not sent", reconnectHelloLatch.await(5, TimeUnit.SECONDS))

            val replayedToken = replayedTokenDeferred.await() as WsEvent.MessageToken
            val openRequest = openRequestDeferred.await() as WsEvent.ServerRequest
            leakCollector.cancel()

            assertEquals("sess-1", replayedToken.sessionId)
            assertEquals("approval", openRequest.method)
            assertTrue(openRequest.replayed)
            assertEquals(11, HermesWsClient.getSeqWatermarks()["sess-1"])
            assertFalse(
                "session.events.since must not be sent when client.hello succeeds",
                WsMethods.SESSION_EVENTS_SINCE in reconnectMethods,
            )
            assertEquals(WsMethods.CLIENT_HELLO, reconnectMethods.first())
            val params = reconnectHelloParams
            assertNotNull(params)
            val capsObj = params!!.getValue("capabilities").jsonObject
            val watermarksObj = params.getValue("watermarks").jsonObject
            val epochsObj = params.getValue("session_epochs").jsonObject
            assertEquals(true, capsObj.getValue("server_requests").jsonPrimitive.boolean)
            assertEquals(10, watermarksObj.getValue("sess-1").jsonPrimitive.int)
            assertEquals("ep-1", epochsObj.getValue("sess-1").jsonPrimitive.content)
            assertTrue("client.hello must not leak RpcResult/RpcError into events", leakedRpcEvents.isEmpty())
        }

    @Test
    fun clientHelloMethodNotFoundFallsBackOnSameSocketWithoutRedial() =
        runBlocking {
            val socketOpenCount = AtomicInteger(0)
            val fallbackCapLatch = CountDownLatch(1)
            val fallbackReplayLatch = CountDownLatch(1)

            // Pre-seed fold capability by doing a first connect that advertises resumed_handshake, then reconnecting.
            // Here we test directly: first connect advertises resumed_handshake -> client.hello returns -32601 ->
            // legacy client.capabilities({server_requests: true}) + session.events.since run on SAME socket.
            val seedLatch = CountDownLatch(1)
            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            webSocket.send(
                                """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"resumed_handshake":true,"replay_epoch":"ep-1"}}}""",
                            )
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val frame = Json.parseToJsonElement(text).jsonObject
                            val id = frame["id"]?.jsonPrimitive?.content ?: return
                            if (frame["method"]?.jsonPrimitive?.content == WsMethods.CLIENT_HELLO) {
                                webSocket.send("""{"jsonrpc":"2.0","id":"$id","result":{"capabilities_result":{}}}""")
                                seedLatch.countDown()
                            }
                        }
                    },
                ),
            )
            HermesWsClient.connect()
            assertTrue(seedLatch.await(5, TimeUnit.SECONDS))
            HermesWsClient.setSeqWatermark("sess-fallback", 4)
            HermesWsClient.disconnect(clearPendingMessages = false)
            HermesWsClient.awaitOpenSocketIdleForTest()

            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            socketOpenCount.incrementAndGet()
                            webSocket.send(
                                """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"resumed_handshake":true,"replay_epoch":"ep-1"}}}""",
                            )
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val frame = Json.parseToJsonElement(text).jsonObject
                            val method = frame["method"]?.jsonPrimitive?.content ?: return
                            val id = frame["id"]?.jsonPrimitive?.content ?: return
                            when (method) {
                                WsMethods.CLIENT_HELLO -> {
                                    webSocket.send(
                                        """{"jsonrpc":"2.0","id":"$id","error":{"code":-32601,"message":"unknown method: client.hello"}}""",
                                    )
                                }

                                WsMethods.CLIENT_CAPABILITIES -> {
                                    if (frame["params"]?.jsonObject?.containsKey("server_requests") == true) {
                                        webSocket.send(
                                            """{"jsonrpc":"2.0","id":"$id","result":{"declines_not_shown":true}}""",
                                        )
                                        fallbackCapLatch.countDown()
                                    }
                                }

                                WsMethods.SESSION_EVENTS_SINCE -> {
                                    webSocket.send(
                                        """{"jsonrpc":"2.0","id":"$id","result":{"events":[{"type":"message.token","session_id":"sess-fallback","seq":5,"payload":{"text":"from-fallback"}}],"latest_seq":5,"truncated":false}}""",
                                    )
                                    fallbackReplayLatch.countDown()
                                }
                            }
                        }
                    },
                ),
            )

            val fallbackTokenDeferred =
                async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeout(5_000) {
                        HermesWsClient.events.first { it is WsEvent.MessageToken && it.token == "from-fallback" }
                    }
                }
            val leakedErrors = CopyOnWriteArrayList<WsEvent.RpcError>()
            val errorCollector =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    HermesWsClient.events.collect { ev ->
                        if (ev is WsEvent.RpcError) leakedErrors.add(ev)
                    }
                }

            HermesWsClient.connect()
            assertTrue("Legacy client.capabilities fallback not sent", fallbackCapLatch.await(5, TimeUnit.SECONDS))
            assertTrue("Legacy session.events.since fallback not sent", fallbackReplayLatch.await(5, TimeUnit.SECONDS))
            fallbackTokenDeferred.await()
            errorCollector.cancel()

            assertEquals("Fallback must stay on the same socket", 1, socketOpenCount.get())
            assertFalse(
                "Backend must be removed from hello-capable cache after -32601",
                HermesWsClient.isHelloCapableBackendForTest(AuthManager.wsUrl()),
            )
            assertTrue("client.hello -32601 must not leak into events", leakedErrors.isEmpty())
            assertEquals(5, HermesWsClient.getSeqWatermarks()["sess-fallback"])
        }

    @Test
    fun clientHelloTimeoutFallsBackOnSameSocket() =
        runBlocking {
            HermesWsClient.helloHandshakeTimeoutMsForTest = 150L
            val fallbackCapLatch = CountDownLatch(1)
            val helloSeenLatch = CountDownLatch(1)

            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            webSocket.send(
                                """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"resumed_handshake":true}}}""",
                            )
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val frame = Json.parseToJsonElement(text).jsonObject
                            val method = frame["method"]?.jsonPrimitive?.content ?: return
                            val id = frame["id"]?.jsonPrimitive?.content ?: return
                            when (method) {
                                WsMethods.CLIENT_HELLO -> {
                                    // Intentionally never answer to trigger timeout fallback.
                                    helloSeenLatch.countDown()
                                }

                                WsMethods.CLIENT_CAPABILITIES -> {
                                    if (frame["params"]?.jsonObject?.containsKey("server_requests") == true) {
                                        webSocket.send(
                                            """{"jsonrpc":"2.0","id":"$id","result":{"canonical_clarify_batch":true}}""",
                                        )
                                        fallbackCapLatch.countDown()
                                    }
                                }
                            }
                        }
                    },
                ),
            )

            HermesWsClient.connect()
            assertTrue("client.hello not sent", helloSeenLatch.await(5, TimeUnit.SECONDS))
            assertTrue(
                "Legacy client.capabilities fallback not sent after hello timeout",
                fallbackCapLatch.await(5, TimeUnit.SECONDS),
            )
            assertFalse(HermesWsClient.isHelloCapableBackendForTest(AuthManager.wsUrl()))
        }

    @Test
    fun reconnectWithoutResumedHandshakeFallsBackToLegacyReplayAndDropsCache() =
        runBlocking {
            val seedLatch = CountDownLatch(1)
            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            webSocket.send(
                                """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"resumed_handshake":true,"replay_epoch":"ep-1"}}}""",
                            )
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val frame = Json.parseToJsonElement(text).jsonObject
                            val id = frame["id"]?.jsonPrimitive?.content ?: return
                            if (frame["method"]?.jsonPrimitive?.content == WsMethods.CLIENT_HELLO) {
                                webSocket.send("""{"jsonrpc":"2.0","id":"$id","result":{"capabilities_result":{}}}""")
                                seedLatch.countDown()
                            }
                        }
                    },
                ),
            )
            HermesWsClient.connect()
            assertTrue(seedLatch.await(5, TimeUnit.SECONDS))
            HermesWsClient.setSeqWatermark("sess-downgrade", 2)
            HermesWsClient.disconnect(clearPendingMessages = false)
            HermesWsClient.awaitOpenSocketIdleForTest()

            // Reconnect: backend no longer advertises resumed_handshake -> must release armed hold into session.events.since.
            val legacyReplayLatch = CountDownLatch(1)
            val legacyCapLatch = CountDownLatch(1)
            mockWebServer.enqueue(
                MockResponse().withClosingWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            webSocket.send(
                                """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"replay_epoch":"ep-1"}}}""",
                            )
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val frame = Json.parseToJsonElement(text).jsonObject
                            val method = frame["method"]?.jsonPrimitive?.content ?: return
                            val id = frame["id"]?.jsonPrimitive?.content ?: return
                            when (method) {
                                WsMethods.CLIENT_CAPABILITIES -> {
                                    if (frame["params"]?.jsonObject?.containsKey("server_requests") == true) {
                                        webSocket.send("""{"jsonrpc":"2.0","id":"$id","result":{}}""")
                                        legacyCapLatch.countDown()
                                    }
                                }

                                WsMethods.SESSION_EVENTS_SINCE -> {
                                    webSocket.send(
                                        """{"jsonrpc":"2.0","id":"$id","result":{"events":[{"type":"message.token","session_id":"sess-downgrade","seq":3,"payload":{"text":"legacy-ok"}}],"latest_seq":3,"truncated":false}}""",
                                    )
                                    legacyReplayLatch.countDown()
                                }
                            }
                        }
                    },
                ),
            )

            val tokenDeferred =
                async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeout(5_000) {
                        HermesWsClient.events.first { it is WsEvent.MessageToken && it.token == "legacy-ok" }
                    }
                }
            HermesWsClient.connect()
            assertTrue("Legacy capability probe not sent", legacyCapLatch.await(5, TimeUnit.SECONDS))
            assertTrue("Legacy replay fallback not sent", legacyReplayLatch.await(5, TimeUnit.SECONDS))
            tokenDeferred.await()
            assertFalse(HermesWsClient.isHelloCapableBackendForTest(AuthManager.wsUrl()))
        }
}
