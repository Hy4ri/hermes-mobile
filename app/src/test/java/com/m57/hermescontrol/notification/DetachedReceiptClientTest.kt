package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.ws.JsonRpcRequest
import com.m57.hermescontrol.data.ws.WsMethods
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DetachedReceiptClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client =
            OkHttpClient
                .Builder()
                .cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
    }

    @After
    fun tearDown() {
        client.dispatcher.executorService.shutdown()
        server.shutdown()
    }

    private fun wsRequest(): Request =
        Request
            .Builder()
            .url(server.url("/api/ws?token=test-token"))
            .build()

    @Test
    fun readsExactPromptReceiptAndClosesCleanly() =
        runBlocking {
            val receivedFrames = CopyOnWriteArrayList<String>()
            val closedLatch = CountDownLatch(1)

            server.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            receivedFrames.add(text)
                            val req = OkHttpProvider.json.decodeFromString<JsonRpcRequest>(text)
                            webSocket.send(
                                """
                                {
                                  "jsonrpc": "2.0",
                                  "id": "${req.id}",
                                  "result": {
                                    "admission_id": "adm-1",
                                    "ref": { "profile_id": "default", "session_id": "sess-1" },
                                    "status": "terminal",
                                    "outcome": "completed",
                                    "result": { "text": "hello" }
                                  }
                                }
                                """.trimIndent(),
                            )
                        }

                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            webSocket.close(code, reason)
                            closedLatch.countDown()
                        }

                        override fun onClosed(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            closedLatch.countDown()
                        }
                    },
                ),
            )

            val result = DetachedReceiptClient(client, timeoutMs = 5_000L).readReceipt(wsRequest(), "sess-1", "adm-1")

            assertNotNull(result)
            assertEquals("adm-1", result?.admissionId)
            assertEquals("sess-1", result?.ref?.sessionId)
            assertEquals("terminal", result?.status)
            assertEquals(
                "hello",
                result
                    ?.result
                    ?.get("text")
                    ?.jsonPrimitive
                    ?.content,
            )

            assertEquals(1, receivedFrames.size)
            val sent = OkHttpProvider.json.decodeFromString<JsonRpcRequest>(receivedFrames.single())
            assertEquals(WsMethods.PROMPT_RECEIPT, sent.method)
            assertEquals("sess-1", sent.params["session_id"]?.jsonPrimitive?.content)
            assertEquals("adm-1", sent.params["admission_id"]?.jsonPrimitive?.content)
            assertEquals(setOf("session_id", "admission_id"), sent.params.keys)
            assertTrue(closedLatch.await(3, TimeUnit.SECONDS))
        }

    @Test
    fun ignoresServerNotificationsBeforeMatchingReceipt() =
        runBlocking {
            val closedLatch = CountDownLatch(1)

            server.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val req = OkHttpProvider.json.decodeFromString<JsonRpcRequest>(text)
                            webSocket.send("""{"jsonrpc":"2.0","method":"session.event","params":{"kind":"tick"}}""")
                            webSocket.send(
                                """
                                {
                                  "jsonrpc": "2.0",
                                  "id": "${req.id}",
                                  "result": {
                                    "admission_id": "adm-2",
                                    "ref": { "session_id": "sess-2" },
                                    "status": "terminal"
                                  }
                                }
                                """.trimIndent(),
                            )
                        }

                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            webSocket.close(code, reason)
                            closedLatch.countDown()
                        }
                    },
                ),
            )

            val result = DetachedReceiptClient(client, timeoutMs = 5_000L).readReceipt(wsRequest(), "sess-2", "adm-2")
            assertNotNull(result)
            assertEquals("adm-2", result?.admissionId)
            assertTrue(closedLatch.await(3, TimeUnit.SECONDS))
        }

    @Test
    fun returnsNullOnMismatchedSessionOrAdmissionId() =
        runBlocking {
            val closedLatch = CountDownLatch(1)

            server.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val req = OkHttpProvider.json.decodeFromString<JsonRpcRequest>(text)
                            webSocket.send(
                                """
                                {
                                  "jsonrpc": "2.0",
                                  "id": "${req.id}",
                                  "result": {
                                    "admission_id": "adm-other",
                                    "ref": { "session_id": "sess-1" },
                                    "status": "terminal"
                                  }
                                }
                                """.trimIndent(),
                            )
                        }

                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            webSocket.close(code, reason)
                            closedLatch.countDown()
                        }
                    },
                ),
            )

            val result = DetachedReceiptClient(client, timeoutMs = 5_000L).readReceipt(wsRequest(), "sess-1", "adm-1")
            assertNull(result)
            assertTrue(closedLatch.await(3, TimeUnit.SECONDS))
        }

    @Test
    fun returnsNullOnRpcErrorOrMalformedPayload() =
        runBlocking {
            server.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val req = OkHttpProvider.json.decodeFromString<JsonRpcRequest>(text)
                            webSocket.send(
                                """{"jsonrpc":"2.0","id":"${req.id}","error":{"code":-32000,"message":"not found"}}""",
                            )
                        }

                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            webSocket.close(code, reason)
                        }
                    },
                ),
            )

            assertNull(DetachedReceiptClient(client, timeoutMs = 5_000L).readReceipt(wsRequest(), "sess-1", "adm-1"))

            server.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            webSocket.send("not-json")
                        }

                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            webSocket.close(code, reason)
                        }
                    },
                ),
            )

            assertNull(DetachedReceiptClient(client, timeoutMs = 5_000L).readReceipt(wsRequest(), "sess-1", "adm-1"))
        }

    @Test
    fun returnsNullOnHandshakeRefusalAndTimeout() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(401))
            assertNull(DetachedReceiptClient(client, timeoutMs = 5_000L).readReceipt(wsRequest(), "sess-1", "adm-1"))

            server.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            // Never reply to trigger timeout.
                        }
                    },
                ),
            )
            assertNull(DetachedReceiptClient(client, timeoutMs = 150L).readReceipt(wsRequest(), "sess-1", "adm-1"))
        }
}
