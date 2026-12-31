package com.m57.hermescontrol.plugins

import android.util.Log
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.OkHttpProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Relays plugin `ctx.socket` WebSockets through Kotlin [OkHttpProvider.websocket] so plugin JS
 * never touches raw auth credentials and automatically inherits custom CA certs, mTLS, and
 * SSH tunnel routing.
 */
class PluginWebSocketBridge(
    private val scope: CoroutineScope,
    private val onMessageToJs: (socketId: String, data: String) -> Unit,
    private val onCloseToJs: (socketId: String, code: Int, reason: String) -> Unit,
) {
    private val sockets = ConcurrentHashMap<String, WebSocket>()

    fun open(
        socketId: String,
        pluginId: String,
        path: String,
        profile: String?,
    ) {
        close(socketId)
        scope.launch(Dispatchers.IO) {
            try {
                val baseUrl = AuthManager.getBaseUrl().trimEnd('/')
                if (baseUrl.isBlank()) {
                    onCloseToJs(socketId, 1008, "Gateway unavailable")
                    return@launch
                }
                val cleanPlugin = pluginId.trim()
                val cleanPath = path.trim().trimStart('/')
                if (cleanPlugin.isEmpty() || cleanPath.contains("..")) {
                    onCloseToJs(socketId, 1008, "Invalid plugin socket path")
                    return@launch
                }

                // Mint scoped single-use ticket matching apps/desktop/src/lib/browser-plugin-ws.ts
                val ticketResp =
                    runCatching {
                        ApiClient.hermesApi.mintPluginSocketTicket(
                            socket = "plugin",
                            plugin = cleanPlugin,
                            profile = profile?.takeIf { it.isNotBlank() },
                        )
                    }.getOrNull()
                val ticket =
                    ticketResp
                        ?.takeIf { it.isSuccessful }
                        ?.body()
                        ?.ticket
                        ?.takeIf { it.isNotBlank() }

                val wsBase =
                    when {
                        baseUrl.startsWith("https://") -> "wss://" + baseUrl.removePrefix("https://")
                        baseUrl.startsWith("http://") -> "ws://" + baseUrl.removePrefix("http://")
                        else -> baseUrl
                    }
                val profileQuery =
                    profile
                        ?.takeIf { it.isNotBlank() }
                        ?.let {
                            "?profile=${URLEncoder.encode(it, "UTF-8")}"
                        }.orEmpty()
                val url = "$wsBase/api/plugins/${URLEncoder.encode(cleanPlugin, "UTF-8")}/$cleanPath$profileQuery"

                val reqBuilder = Request.Builder().url(url)
                if (ticket != null) {
                    reqBuilder.header("Sec-WebSocket-Protocol", "hermes-plugin-v1, hermes-ticket.$ticket")
                } else {
                    val token = AuthManager.getToken()
                    if (!token.isNullOrBlank() && !AuthManager.isGatedMode()) {
                        reqBuilder.header("Authorization", "Bearer $token")
                    }
                }

                val ws =
                    OkHttpProvider.websocket.newWebSocket(
                        reqBuilder.build(),
                        object : WebSocketListener() {
                            override fun onMessage(
                                webSocket: WebSocket,
                                text: String,
                            ) {
                                onMessageToJs(socketId, text)
                            }

                            override fun onClosing(
                                webSocket: WebSocket,
                                code: Int,
                                reason: String,
                            ) {
                                sockets.remove(socketId)
                                onCloseToJs(socketId, code, reason)
                            }

                            override fun onFailure(
                                webSocket: WebSocket,
                                t: Throwable,
                                response: Response?,
                            ) {
                                sockets.remove(socketId)
                                Log.w(TAG, "Plugin WS $socketId failed: ${t.message}")
                                onCloseToJs(socketId, 1006, t.message ?: "Socket error")
                            }
                        },
                    )
                sockets[socketId] = ws
            } catch (e: IOException) {
                Log.w(TAG, "Failed to open plugin WS $socketId: ${e.message}")
                onCloseToJs(socketId, 1006, e.message ?: "Open failed")
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Invalid plugin WS URL $socketId: ${e.message}")
                onCloseToJs(socketId, 1006, e.message ?: "Invalid socket URL")
            }
        }
    }

    fun send(
        socketId: String,
        data: String,
    ) {
        sockets[socketId]?.send(data)
    }

    fun close(socketId: String) {
        sockets.remove(socketId)?.close(1000, "closed")
    }

    fun closeAll() {
        sockets.keys.toList().forEach(::close)
    }

    companion object {
        private const val TAG = "PluginWebSocketBridge"
    }
}
