package com.m57.hermescontrol.data.display

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.DisplayLease
import com.m57.hermescontrol.data.ws.contract.DisplayViewerParams
import com.m57.hermescontrol.data.ws.contract.EmptyParams
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.Pipe
import okio.buffer
import java.io.Closeable

internal enum class ScreenMode { CONNECTING, STOPPED, UNAVAILABLE, WATCHING, OTHER_VIEWER, CONTROL, LOST }

internal fun DisplayLease.modeFor(viewerId: String): ScreenMode {
    if (holder == "agent") return ScreenMode.WATCHING
    if (holder != "human" || viewerId.isBlank()) return ScreenMode.OTHER_VIEWER
    val expected =
        viewerId
            .encodeUtf8()
            .sha256()
            .hex()
            .take(12)
    return if (viewerHash == expected) ScreenMode.CONTROL else ScreenMode.OTHER_VIEWER
}

/** Each viewer id is bound to the authenticated socket that minted it. Never retry input or a lease change. */
internal class AgentDisplay : Closeable {
    private val owner = AuthManager.currentDataScope()
    private val generation = HermesWsClient.connectionGeneration
    private val pipe = Pipe(512L * 1024)
    private var viewer = ""
    private var epoch = Long.MIN_VALUE
    private var mode = ScreenMode.CONNECTING
    private var changing = false
    private var socket: WebSocket? = null

    @Volatile private var closed = false

    val host = owner?.let { ServerEndpoint.parseForBuild(it.baseUrl).baseUrl.host }.orEmpty()

    private fun current() =
        !closed && owner != null && owner == AuthManager.currentDataScope() &&
            generation == HermesWsClient.connectionGeneration

    private suspend fun <P, R> call(
        method: RpcMethod<P, R>,
        params: P,
    ): R {
        check(current())
        val result =
            HermesWsClient.callOnSocket(
                method,
                params,
                checkNotNull(owner),
                generation,
                timeoutMs = 15_000,
                suppressErrorEvent = true,
            )
        check(current())
        return result
    }

    private fun accept(lease: DisplayLease): ScreenMode {
        if (lease.epoch >= epoch) {
            epoch = lease.epoch
            mode = lease.modeFor(viewer)
        }
        return mode
    }

    suspend fun attach(start: Boolean): ScreenMode {
        val status = call(if (start) RpcMethods.DISPLAY_START else RpcMethods.DISPLAY_STATUS, EmptyParams)
        if (!status.running) {
            return if (status.installed && status.supported && !start) ScreenMode.STOPPED else ScreenMode.UNAVAILABLE
        }
        val observation = call(RpcMethods.DISPLAY_OBSERVE, EmptyParams)
        require(observation.viewerId.isNotBlank() && observation.ticket.isNotBlank())
        viewer = observation.viewerId
        // Resolve solely against the signed-in gateway, never a path/URL from a message or RPC result.
        val url =
            ServerEndpoint
                .parseForBuild(checkNotNull(owner).baseUrl)
                .resolve("api/display/ws")
                .newBuilder()
                .addQueryParameter("display_ticket", observation.ticket)
                .build()
        socket = OkHttpProvider.websocket.newWebSocket(Request.Builder().url(url).build(), StreamListener())
        return accept(observation.lease)
    }

    suspend fun refresh(): ScreenMode {
        val status = call(RpcMethods.DISPLAY_STATUS, EmptyParams)
        check(status.running)
        return accept(status.lease)
    }

    suspend fun changeControl(take: Boolean): ScreenMode {
        check(!changing && viewer.isNotEmpty() && (take || mode == ScreenMode.CONTROL))
        changing = true
        try {
            val method = if (take) RpcMethods.DISPLAY_LEASE_ACQUIRE else RpcMethods.DISPLAY_LEASE_RELEASE
            return accept(call(method, DisplayViewerParams(viewer)).lease)
        } finally {
            changing = false
        }
    }

    fun input(packet: ByteString) {
        if (mode == ScreenMode.CONTROL && !changing && current()) socket?.send(packet)
    }

    suspend fun stream(onFrame: (Int, Int, ShortArray) -> Unit) {
        val active = checkNotNull(socket)
        withContext(Dispatchers.IO) {
            pipe.source.buffer().use { source ->
                val decoder = RemoteFramebuffer(source) { check(active.send(it)) }
                decoder.handshake()
                var first = true
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val pixels = decoder.nextFrame(!first)
                    withContext(Dispatchers.Main.immediate) {
                        check(current())
                        onFrame(decoder.width, decoder.height, pixels)
                    }
                    first = false
                    delay(45)
                }
            }
        }
    }

    // A normal bridge close hands control back. Never signal completion on interrupted sign-in.
    override fun close() {
        closed = true
        pipe.cancel()
        if (mode == ScreenMode.CONTROL || changing) socket?.cancel() else socket?.close(1000, null)
        socket = null
    }

    private inner class StreamListener : WebSocketListener() {
        override fun onMessage(
            webSocket: WebSocket,
            bytes: ByteString,
        ) {
            try {
                val chunk = Buffer().write(bytes)
                pipe.sink.write(chunk, chunk.size)
            } catch (_: java.io.IOException) {
                webSocket.cancel()
            }
        }

        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            pipe.cancel()
            webSocket.close(1000, null)
        }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: okhttp3.Response?,
        ) {
            pipe.cancel()
        }
    }
}
