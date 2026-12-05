package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.NativeSessionStore
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.isGatewayAuthCookieName
import com.m57.hermescontrol.data.remote.isSessionCookieName
import com.m57.hermescontrol.data.tunnel.SshTunnelStore
import com.m57.hermescontrol.data.tunnel.tunnelOriginOf
import com.m57.hermescontrol.data.ws.JsonRpcRequest
import com.m57.hermescontrol.data.ws.JsonRpcResponse
import com.m57.hermescontrol.data.ws.contract.PromptReceiptParams
import com.m57.hermescontrol.data.ws.contract.PromptReceiptResult
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

private const val DETACHED_RECEIPT_TIMEOUT_MS = 10_000L

/**
 * Performs a single bounded `prompt.receipt` read over an isolated
 * `/api/ws` socket for a detached [owner] scope.
 *
 * Returns `null` for unsupported scopes (non-default profiles, unstamped/edited/unsigned profiles,
 * SSH tunnel routes, auth generation changes, or when [owner] is currently selected), refused/failed
 * handshakes, malformed responses, mismatched `ref.sessionId`/`admissionId`, or timeouts.
 * Preserves coroutine cancellation.
 */
internal suspend fun readDetachedReceipt(
    owner: DataScope,
    sessionId: String,
    admissionId: String,
): PromptReceiptResult? {
    if (sessionId.isBlank() || admissionId.isBlank()) return null
    // Only default profile is supported here; named profiles require closed params routing.
    if (owner.activeProfileId != AuthManager.DEFAULT_PROFILE_ID) return null
    if (owner.baseUrl.isBlank()) return null

    val endpoint =
        try {
            ServerEndpoint.parseForBuild(owner.baseUrl)
        } catch (_: IllegalArgumentException) {
            return null
        }

    fun isScopeValid(): Boolean =
        AuthManager.authGenerationFlow.value == owner.inMemoryAuthGeneration &&
            AuthManager.getSelectedProfileId() != owner.connectionProfileId

    if (!isScopeValid()) return null

    val profile =
        AuthManager.serverStore
            .getLatestState()
            .connectionProfiles
            .firstOrNull { it.id == owner.connectionProfileId }
            ?: return null

    val profileBaseUrl = profile.baseUrl ?: return null
    val profileEndpoint =
        try {
            ServerEndpoint.parseForBuild(profileBaseUrl)
        } catch (_: IllegalArgumentException) {
            return null
        }
    if (profileEndpoint.baseUrl.toString() != endpoint.baseUrl.toString()) return null

    if (SshTunnelStore.loadFailed || SshTunnelStore.get(tunnelOriginOf(profileBaseUrl))?.enabled == true) {
        return null
    }

    val storedToken = AuthManager.getProfileToken(profile.id)?.takeIf(String::isNotBlank) ?: return null

    fun hasSameCredentials() =
        isScopeValid() &&
            AuthManager.getProfileToken(profile.id) == storedToken &&
            AuthManager.getConnectionProfiles().any { it == profile } &&
            !SshTunnelStore.loadFailed &&
            SshTunnelStore.get(tunnelOriginOf(profileBaseUrl))?.enabled != true

    return try {
        val (authParam, credential) =
            when (profile.wsAuthParam) {
                "ticket" -> {
                    if (!CookieManager.isInitialized()) return null
                    val mintUrl = endpoint.resolve("api/auth/ws-ticket")
                    val cookies =
                        CookieManager.cookieJar
                            .snapshotForRequest(profile.id, mintUrl)
                            .filter { isGatewayAuthCookieName(it.name) }
                    val hasSessionCookie = cookies.any { isSessionCookieName(it.name) }
                    val native = NativeSessionStore.get(profile.id, endpoint.baseUrl)
                    if ((!hasSessionCookie && native == null) || !hasSameCredentials()) return null
                    val response =
                        ApiClient
                            .createScopedService(
                                scope = owner,
                                token = null,
                                cookies = cookies,
                                requestTimeoutMs = DETACHED_RECEIPT_TIMEOUT_MS,
                                authenticator = Authenticator.NONE,
                            ).mintSpeechTicket()
                    if (!response.isSuccessful) return null
                    val ticket = response.body()?.ticket?.takeIf(String::isNotBlank) ?: return null
                    "ticket" to ticket
                }

                "token" -> {
                    "token" to storedToken
                }

                else -> {
                    return null
                }
            }

        if (!hasSameCredentials()) return null

        val request =
            Request
                .Builder()
                .url(
                    endpoint.webSocketUrl(
                        path = "api/ws",
                        authParameter = authParam,
                        credential = credential,
                    ),
                ).build()

        val wsClient =
            OkHttpProvider.websocket
                .newBuilder()
                .cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false)
                .followSslRedirects(false)
                .authenticator(Authenticator.NONE)
                .build()

        val result = DetachedReceiptClient(wsClient).readReceipt(request, sessionId, admissionId)
        if (!hasSameCredentials()) return null
        result
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

internal class DetachedReceiptClient(
    private val webSocketClient: OkHttpClient,
    private val timeoutMs: Long = DETACHED_RECEIPT_TIMEOUT_MS,
) {
    suspend fun readReceipt(
        request: Request,
        sessionId: String,
        admissionId: String,
    ): PromptReceiptResult? {
        if (sessionId.isBlank() || admissionId.isBlank()) return null
        val requestId = UUID.randomUUID().toString()
        val method = RpcMethods.PROMPT_RECEIPT
        val json = OkHttpProvider.json
        val params = json.encodeToJsonElement(method.params, PromptReceiptParams(sessionId, admissionId)).jsonObject
        val payload = json.encodeToString(JsonRpcRequest(id = requestId, method = method.name, params = params))

        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { continuation ->
                val settled = AtomicBoolean(false)

                fun finish(
                    socket: WebSocket,
                    result: PromptReceiptResult?,
                ) {
                    if (settled.compareAndSet(false, true)) {
                        socket.close(1000, "done")
                        if (continuation.isActive) {
                            continuation.resume(result)
                        }
                    }
                }

                val listener =
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            if (!webSocket.send(payload)) {
                                finish(webSocket, null)
                            }
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            val decoded =
                                try {
                                    OkHttpProvider.json.decodeFromString<JsonRpcResponse>(text)
                                } catch (_: Exception) {
                                    finish(webSocket, null)
                                    return
                                }
                            if (decoded.method != null || decoded.id != requestId) {
                                return
                            }
                            if (decoded.error != null || decoded.result == null) {
                                finish(webSocket, null)
                                return
                            }
                            val receipt =
                                try {
                                    json.decodeFromJsonElement(method.result, decoded.result)
                                } catch (_: Exception) {
                                    finish(webSocket, null)
                                    return
                                }
                            val matches =
                                receipt.ref?.sessionId == sessionId &&
                                    receipt.admissionId == admissionId
                            finish(webSocket, if (matches) receipt else null)
                        }

                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            webSocket.close(code, reason)
                            finish(webSocket, null)
                        }

                        override fun onClosed(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            finish(webSocket, null)
                        }

                        override fun onFailure(
                            webSocket: WebSocket,
                            t: Throwable,
                            response: Response?,
                        ) {
                            finish(webSocket, null)
                        }
                    }

                val socket = webSocketClient.newWebSocket(request, listener)
                continuation.invokeOnCancellation {
                    settled.set(true)
                    socket.cancel()
                }
            }
        }
    }
}
