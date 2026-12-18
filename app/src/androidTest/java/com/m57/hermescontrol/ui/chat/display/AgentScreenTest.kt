package com.m57.hermescontrol.ui.chat.display

import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.m57.hermescontrol.data.display.AgentDisplay
import com.m57.hermescontrol.data.display.ScreenMode
import com.m57.hermescontrol.data.display.keyPress
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.DisplayLease
import com.m57.hermescontrol.data.ws.contract.DisplayLeaseResult
import com.m57.hermescontrol.data.ws.contract.DisplayObservation
import com.m57.hermescontrol.data.ws.contract.DisplayStatus
import com.m57.hermescontrol.data.ws.contract.DisplayViewerParams
import com.m57.hermescontrol.data.ws.contract.EmptyParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.ByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AgentScreenTest {
    private val packets = LinkedBlockingQueue<ByteString>()
    private val server = MockWebServer()

    @After
    fun cleanup() {
        unmockkObject(AuthManager, HermesWsClient)
        server.shutdown()
    }

    @Test
    fun viewerUsesOneTicketAndOnlyForwardsKeysDuringControl() {
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        webSocket.send(Buffer().writeUtf8("RFB 003.008\n").readByteString())
                    }

                    private var step = 0

                    override fun onMessage(
                        webSocket: WebSocket,
                        bytes: ByteString,
                    ) {
                        when (step++) {
                            0 -> {
                                webSocket.send(Buffer().writeByte(1).writeByte(1).readByteString())
                            }

                            1 -> {
                                webSocket.send(Buffer().writeInt(0).readByteString())
                            }

                            2 -> {
                                webSocket.send(
                                    Buffer()
                                        .writeShort(2)
                                        .writeShort(2)
                                        .write(ByteArray(20))
                                        .readByteString(),
                                )
                            }

                            3 -> {
                                Unit
                            }

                            4 -> {
                                webSocket.send(
                                    Buffer()
                                        .writeInt(1)
                                        .writeInt(0)
                                        .writeShort(2)
                                        .writeShort(2)
                                        .writeInt(0)
                                        .writeLong(-1)
                                        .readByteString(),
                                )
                            }

                            else -> {
                                if (bytes[0].toInt() == 4) packets.add(bytes)
                            }
                        }
                    }

                    override fun onClosing(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        webSocket.close(1000, null)
                    }
                },
            ),
        )
        val owner = DataScope("test", server.url("/private/").toString(), "default")
        val bot = DisplayLease("agent", null, 10)
        val person = DisplayLease("human", "ba7816bf8f01", 11)
        val viewer = DisplayViewerParams("abc")
        mockkObject(AuthManager, HermesWsClient)
        every { AuthManager.currentDataScope() } returns owner
        every { HermesWsClient.connectionGeneration } returns 41
        coEvery {
            HermesWsClient.callOnSocket(RpcMethods.DISPLAY_STATUS, EmptyParams, owner, 41, any(), true)
        } returns DisplayStatus(true, true, true, bot)
        coEvery {
            HermesWsClient.callOnSocket(RpcMethods.DISPLAY_OBSERVE, EmptyParams, owner, 41, any(), true)
        } returns DisplayObservation("abc", "ticket=1", bot)
        coEvery {
            HermesWsClient.callOnSocket(RpcMethods.DISPLAY_LEASE_ACQUIRE, viewer, owner, 41, any(), true)
        } returns DisplayLeaseResult(person)
        coEvery {
            HermesWsClient.callOnSocket(RpcMethods.DISPLAY_LEASE_RELEASE, viewer, owner, 41, any(), true)
        } returns DisplayLeaseResult(bot.copy(epoch = 12))

        val ready = CompletableDeferred<Unit>()
        runBlocking {
            withTimeout(12_000) {
                withContext(Dispatchers.Main) {
                    val display = AgentDisplay()
                    val context = InstrumentationRegistry.getInstrumentation().targetContext
                    val view = ScreenView(context, display::input)
                    try {
                        assertEquals(ScreenMode.WATCHING, display.attach(false))
                        val stream =
                            launch {
                                display.stream { w, h, pixels ->
                                    view.present(w, h, pixels)
                                    ready.complete(Unit)
                                }
                            }
                        ready.await()
                        assertNull(view.onCreateInputConnection(EditorInfo()))
                        display.input(keyPress('x'.code))
                        assertEquals(ScreenMode.CONTROL, display.changeControl(true))
                        assertEquals(ScreenMode.CONTROL, display.refresh()) // Late snapshot at epoch 10.
                        view.control = true
                        val input = requireNotNull(view.onCreateInputConnection(EditorInfo()))
                        assertTrue(input.commitText("Q", 1))
                        assertEquals(ScreenMode.WATCHING, display.changeControl(false))
                        input.commitText("Z", 1)
                        stream.cancel()
                    } finally {
                        display.close()
                    }
                }
            }
        }
        val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("/private/api/display/ws?display_ticket=ticket%3D1", request.path)
        assertEquals("04010000000000510400000000000051", packets.poll(2, TimeUnit.SECONDS)?.hex())
        assertNull(packets.poll(200, TimeUnit.MILLISECONDS))
    }
}
