package com.m57.hermescontrol.data.ws

import android.util.Log
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.DashboardSessionTokenRefresher
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.buildFakePersistentCookieJar
import com.m57.hermescontrol.data.remote.mockPlatformServerTrust
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionBranchWholeParams
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class HermesWsClientSessionMiscTest {
    private lateinit var mockWebServer: MockWebServer
    private val serverClosed = CountDownLatch(1)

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

        HermesWsClient.disconnect(clearPendingMessages = true)
        HermesWsClient.releaseExternalActivityConnectionLease()
        HermesWsClient.releaseBackgroundConnectionLease()
        HermesWsClient.setAppForeground(true)
        AuthManager.resetAuthStateForTest()
    }

    @After
    fun tearDown() {
        try {
            AuthManager.resetAuthStateForTest()
            HermesWsClient.releaseExternalActivityConnectionLease()
            HermesWsClient.releaseBackgroundConnectionLease()
            HermesWsClient.disconnect(clearPendingMessages = true)
            HermesWsClient.awaitOpenSocketIdleForTest()
            runBlocking {
                withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.DISCONNECTED } }
            }
            assertTrue("Server WebSocket must finish closing", serverClosed.await(5, TimeUnit.SECONDS))
        } finally {
            try {
                mockWebServer.shutdown()
            } finally {
                unmockkAll()
            }
        }
    }

    private fun enqueueWebSocketUpgrade(listener: WebSocketListener) {
        mockWebServer.enqueue(
            MockResponse().withClosingWebSocketUpgrade(
                delegate = listener,
                onClosed = { _, _, _ -> serverClosed.countDown() },
            ),
        )
    }

    private fun connectClient() {
        HermesWsClient.connect()
        runBlocking {
            withTimeout(5000) { HermesWsClient.connectionStatus.first { it == ConnectionStatus.CONNECTED } }
        }
    }

    @Test
    fun authorityBranchWholeTypedCallReturnsMappedChildReceipt() =
        runBlocking {
            val info =
                async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeout(5000) {
                        HermesWsClient.events.first { it is WsEvent.SessionInfo && it.sessionId == "parent" }
                    }
                }
            val frameRef = AtomicReference<JsonObject?>(null)
            enqueueWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        webSocket.send(
                            """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
                        )
                        webSocket.send(
                            """{"method":"event","params":{"type":"session.info","session_id":"parent","seq":1,""" +
                                """"payload":{"revision":7,"execution_generation":2}}}""",
                        )
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        val frame = OkHttpProvider.json.parseToJsonElement(text) as? JsonObject ?: return
                        when ((frame["method"] as? JsonPrimitive)?.content) {
                            "session.mutate" -> {
                                frameRef.set(frame)
                                val id = (frame["id"] as JsonPrimitive).content
                                webSocket.send(
                                    """{"id":"$id","result":{"session_id":"parent","revision":8,""" +
                                        """"operation":"branch","branched_session_id":"child","copied_messages":3}}""",
                                )
                            }
                        }
                    }
                },
            )
            connectClient()
            info.await()
            val result =
                HermesWsClient.call(
                    RpcMethods.SESSION_BRANCH_WHOLE,
                    SessionBranchWholeParams("parent", "Child"),
                ) as JsonObject
            val params = requireNotNull(frameRef.get())["params"] as JsonObject
            assertEquals(JsonPrimitive("branch"), params["operation"])
            assertEquals(JsonPrimitive(7), params["expected_revision"])
            assertEquals(JsonPrimitive(2), params["expected_generation"])
            assertEquals(buildJsonObject { put("title", "Child") }, params["payload"])
            assertEquals(JsonPrimitive("child"), result["session_id"])
            assertEquals(JsonPrimitive("child"), result["stored_session_id"])
            assertEquals(JsonPrimitive("Child"), result["title"])
            assertEquals(JsonPrimitive(3), result["message_count"])
        }
}
