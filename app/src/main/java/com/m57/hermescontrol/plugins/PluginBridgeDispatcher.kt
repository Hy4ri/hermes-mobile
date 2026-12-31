package com.m57.hermescontrol.plugins

import android.webkit.WebView
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.ws.HermesWsClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Locale

/**
 * Routes messages emitted by plugin WebViews (`window.HermesMobileBridge.postMessage`)
 * to the appropriate native handler in [PluginHostRuntime].
 */
internal object PluginBridgeDispatcher {
    private val json = Json { ignoreUnknownKeys = true }

    // Safe read-only / plugin-facing JSON-RPC allowlist for host.rpc
    private val ALLOWED_HOST_RPC_METHODS =
        setOf(
            "sessions.list",
            "session.get",
            "models.list",
            "skills.list",
            "plugins.manage",
            "plugins.catalog.lookup",
            "i18n.languages",
            "i18n.catalog",
            "complete.path",
            "agents.list",
            "projects.list",
            "kanban.list",
        )

    fun dispatch(
        raw: String,
        targetWebView: WebView,
        wsBridge: PluginWebSocketBridge?,
        isCoordinator: Boolean,
        onHeightChanged: ((Int) -> Unit)?,
        onHostReady: (() -> Unit)?,
        scope: CoroutineScope,
    ) {
        val envelope = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val type = envelope.str("type") ?: return
        val payload = envelope["payload"] as? JsonObject ?: buildJsonObject {}

        val handled =
            handleLifecycle(type, payload, isCoordinator, onHeightChanged, onHostReady) ||
                handleComposer(type, payload) ||
                handleNavigationAndNotify(type, payload) ||
                handleHostUtilities(type, payload, scope) ||
                handleStorageAndSocket(type, payload, wsBridge) ||
                handleAsyncCallbacks(type, payload)

        if (!handled) {
            when (type) {
                "plugin.rest" -> handlePluginRestRpc(payload, targetWebView, scope)
                "host.rpc" -> handleHostRpc(payload, targetWebView, scope)
            }
        }
    }

    private fun handleLifecycle(
        type: String,
        payload: JsonObject,
        isCoordinator: Boolean,
        onHeightChanged: ((Int) -> Unit)?,
        onHostReady: (() -> Unit)?,
    ): Boolean =
        when (type) {
            "host.ready" -> {
                if (isCoordinator) PluginHostRuntime.onCoordinatorReady()
                onHostReady?.invoke()
                true
            }

            "plugin.loaded" -> {
                if (isCoordinator) {
                    payload.str("id")?.let { id ->
                        PluginHostRuntime.onPluginLoaded(
                            id = id,
                            ok = payload.bool("ok") == true,
                            error = payload.str("error"),
                        )
                    }
                }
                true
            }

            "contrib.snapshot" -> {
                if (isCoordinator) PluginHostRuntime.onContributionSnapshot(payload)
                true
            }

            "surface.resize" -> {
                payload["height"]?.jsonPrimitive?.intOrNull?.let { onHeightChanged?.invoke(it) }
                true
            }

            else -> {
                false
            }
        }

    private fun handleComposer(
        type: String,
        payload: JsonObject,
    ): Boolean =
        when (type) {
            "host.composer.submit" -> {
                val text = payload.str("text")?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    PluginHostRuntime.dispatchComposerAction(
                        PluginComposerAction.Submit(
                            sessionId = payload.str("sessionId"),
                            text = text,
                            steer = payload.bool("steer") == true,
                            hidden = payload.bool("hidden") == true,
                        ),
                    )
                }
                true
            }

            "host.composer.insert" -> {
                val text = payload.str("text").orEmpty()
                if (text.isNotEmpty()) {
                    PluginHostRuntime.dispatchComposerAction(
                        PluginComposerAction.Insert(
                            text = text,
                            mode = payload.str("mode") ?: "inline",
                        ),
                    )
                }
                true
            }

            "host.composer.setDraft" -> {
                PluginHostRuntime.dispatchComposerAction(
                    PluginComposerAction.SetDraft(payload.str("text").orEmpty()),
                )
                true
            }

            "host.composer.focus" -> {
                PluginHostRuntime.dispatchComposerAction(PluginComposerAction.Focus)
                true
            }

            else -> {
                false
            }
        }

    private fun handleNavigationAndNotify(
        type: String,
        payload: JsonObject,
    ): Boolean =
        when (type) {
            "host.notify", "plugin.os.notify" -> {
                val message = payload.str("message") ?: payload.str("body")
                if (message != null) {
                    PluginHostRuntime.emitNotification(
                        PluginToastNotification(
                            message = message,
                            kind = payload.str("kind") ?: "info",
                            title = payload.str("title"),
                        ),
                    )
                }
                true
            }

            "host.navigate" -> {
                val path = payload.str("path")
                val route =
                    path?.let { p ->
                        PluginHostRuntime.snapshot.value.routes
                            .firstOrNull { it.path == p }
                    }
                if (route != null) {
                    PluginHostRuntime.emitNavigation(
                        PluginNavigationRequest.OpenDesktopSurface(
                            contributionId = route.id,
                            title = route.title,
                            path = route.path,
                        ),
                    )
                }
                true
            }

            "host.openSurface" -> {
                payload.str("id")?.let { id ->
                    PluginHostRuntime.emitNavigation(
                        PluginNavigationRequest.OpenDesktopSurface(
                            contributionId = id,
                            title = payload.str("title") ?: id,
                        ),
                    )
                }
                true
            }

            "host.sessions.open" -> {
                payload.str("storedSessionId")?.let { id ->
                    PluginHostRuntime.emitNavigation(PluginNavigationRequest.OpenSession(id))
                }
                true
            }

            "host.runAction" -> {
                payload.str("actionId")?.let { id ->
                    PluginHostRuntime.emitNavigation(PluginNavigationRequest.RunAppAction(id))
                }
                true
            }

            else -> {
                false
            }
        }

    private fun handleHostUtilities(
        type: String,
        payload: JsonObject,
        scope: CoroutineScope,
    ): Boolean =
        when (type) {
            "host.clipboard.copy" -> {
                val text = payload.str("text")
                val ctx = PluginHostRuntime.currentAppContext()
                if (text != null && ctx != null) PluginExportBridge.copyToClipboard(ctx, text)
                true
            }

            "host.openExternal" -> {
                val url = payload.str("url")
                val ctx = PluginHostRuntime.currentAppContext()
                if (url != null && ctx != null) PluginExportBridge.openExternalUrl(ctx, url)
                true
            }

            "host.export" -> {
                val base64 = payload.str("base64")
                val ctx = PluginHostRuntime.currentAppContext()
                if (base64 != null && ctx != null) {
                    val filename = payload.str("filename") ?: "export.bin"
                    val mimeType = payload.str("mimeType") ?: "application/octet-stream"
                    scope.launch(Dispatchers.IO) {
                        val saved = PluginExportBridge.exportBase64(ctx, filename, mimeType, base64)
                        if (saved != null) {
                            PluginHostRuntime.emitNotification(PluginToastNotification("Exported $saved", "success"))
                        }
                    }
                }
                true
            }

            "host.theme.request" -> {
                PluginThemeRegistry.selectTheme(payload.str("id"))
                true
            }

            else -> {
                false
            }
        }

    private fun handleStorageAndSocket(
        type: String,
        payload: JsonObject,
        wsBridge: PluginWebSocketBridge?,
    ): Boolean =
        when (type) {
            "plugin.storage.set" -> {
                val pluginId = payload.str("pluginId")
                val key = payload.str("key")
                if (pluginId != null && key != null) {
                    PluginHostRuntime.putPluginStorage(pluginId, key, payload["value"]?.toString() ?: "null")
                }
                true
            }

            "plugin.storage.remove" -> {
                val pluginId = payload.str("pluginId")
                val key = payload.str("key")
                if (pluginId != null && key != null) {
                    PluginHostRuntime.removePluginStorage(pluginId, key)
                }
                true
            }

            "plugin.ws.open" -> {
                val socketId = payload.str("socketId")
                val pluginId = payload.str("pluginId")
                if (socketId != null && pluginId != null) {
                    wsBridge?.open(socketId, pluginId, payload.str("path").orEmpty(), payload.str("profile"))
                }
                true
            }

            "plugin.ws.send" -> {
                payload.str("socketId")?.let { wsBridge?.send(it, payload.str("data").orEmpty()) }
                true
            }

            "plugin.ws.close" -> {
                payload.str("socketId")?.let { wsBridge?.close(it) }
                true
            }

            else -> {
                false
            }
        }

    private fun handleAsyncCallbacks(
        type: String,
        payload: JsonObject,
    ): Boolean =
        when (type) {
            "plugin.request.register" -> {
                payload.str("pluginId")?.let { PluginHostRuntime.registerRequestHandler(it, payload.str("name")) }
                true
            }

            "plugin.request.unregister" -> {
                payload.str("pluginId")?.let { PluginHostRuntime.unregisterRequestHandler(it, payload.str("name")) }
                true
            }

            "plugin.request.response" -> {
                payload.str("requestId")?.let { reqId ->
                    PluginHostRuntime.completePluginRequest(
                        reqId,
                        buildJsonObject {
                            put("ok", payload.bool("ok") == true)
                            payload["result"]?.let { put("result", it) }
                            payload.str("reason")?.let { put("reason", it) }
                        },
                    )
                }
                true
            }

            "composer.middleware.result" -> {
                val reqId = payload.str("requestId")
                val text = payload.str("text")
                if (reqId != null && text != null) PluginHostRuntime.completeMiddleware(reqId, text)
                true
            }

            "badges.eval.result" -> {
                payload.str("requestId")?.let { reqId ->
                    val badges =
                        (payload["badges"] as? JsonArray)
                            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                            .orEmpty()
                    PluginHostRuntime.completeBadges(reqId, badges)
                }
                true
            }

            else -> {
                false
            }
        }

    private fun handlePluginRestRpc(
        payload: JsonObject,
        targetWebView: WebView,
        scope: CoroutineScope,
    ) {
        val rpcId = payload.str("rpcId") ?: return
        val pluginId = payload.str("pluginId")?.trim().orEmpty()
        val path =
            payload
                .str("path")
                ?.trim()
                ?.trimStart('/')
                .orEmpty()
        val method = (payload.str("method") ?: "GET").uppercase(Locale.ROOT)
        val bodyStr = payload.str("body")
        val reqHeaders = payload["headers"] as? JsonObject

        val relativePath = "/api/plugins/$pluginId/$path"
        val decision =
            PluginNetworkProxy.classifyRequest(
                host = PluginNetworkProxy.HOST_DOMAIN,
                encodedPath = relativePath.substringBefore('?'),
                query = relativePath.substringAfter('?', "").takeIf { it.isNotEmpty() },
                method = method,
                allowedPluginId = pluginId,
            )
        if (decision !is PluginNetworkProxy.RouteDecision.GatewayProxy) {
            replyRpcError(targetWebView, rpcId, "Blocked plugin REST route: $relativePath")
            return
        }

        scope.launch(Dispatchers.IO) {
            executePluginRest(targetWebView, rpcId, decision.gatewayRelativePath, method, bodyStr, reqHeaders)
        }
    }

    private fun executePluginRest(
        targetWebView: WebView,
        rpcId: String,
        gatewayRelativePath: String,
        method: String,
        bodyStr: String?,
        reqHeaders: JsonObject?,
    ) {
        val baseUrl = AuthManager.getBaseUrl().trimEnd('/')
        if (baseUrl.isBlank()) {
            replyRpcError(targetWebView, rpcId, "Gateway not connected")
            return
        }
        try {
            val builder = Request.Builder().url("$baseUrl$gatewayRelativePath")
            var contentType = "application/json; charset=utf-8"
            reqHeaders?.forEach { (k, v) ->
                val value = v.jsonPrimitive.contentOrNull ?: return@forEach
                val lower = k.lowercase(Locale.ROOT)
                if (lower == "content-type") {
                    contentType = value
                    builder.header(k, value)
                } else if (lower == "accept") {
                    builder.header(k, value)
                }
            }
            val token = AuthManager.getToken()
            if (!token.isNullOrBlank() && !AuthManager.isGatedMode()) {
                builder.header("Authorization", "Bearer $token")
            }
            if (method == "GET" || method == "HEAD") {
                builder.method(method, null)
            } else {
                builder.method(method, (bodyStr ?: "").toRequestBody(contentType.toMediaTypeOrNull()))
            }
            OkHttpProvider.base.newCall(builder.build()).execute().use { resp ->
                val text = resp.body.string()
                if (!resp.isSuccessful) {
                    replyRpcError(targetWebView, rpcId, text.ifBlank { "HTTP ${resp.code}" })
                    return
                }
                val isJson = resp.header("Content-Type")?.contains("application/json", ignoreCase = true) == true
                replyRpcSuccess(
                    targetWebView,
                    rpcId,
                    buildJsonObject {
                        put("status", resp.code)
                        put("isJson", isJson)
                        put("body", text)
                    },
                )
            }
        } catch (e: IOException) {
            replyRpcError(targetWebView, rpcId, e.message ?: "Plugin REST failed")
        } catch (e: IllegalArgumentException) {
            replyRpcError(targetWebView, rpcId, e.message ?: "Invalid plugin REST request")
        }
    }

    private fun handleHostRpc(
        payload: JsonObject,
        targetWebView: WebView,
        scope: CoroutineScope,
    ) {
        val rpcId = payload.str("rpcId") ?: return
        val method = payload.str("method")?.trim().orEmpty()
        if (method !in ALLOWED_HOST_RPC_METHODS) {
            replyRpcError(targetWebView, rpcId, "RPC method not permitted for plugins: $method")
            return
        }
        val paramsObj = payload["params"] as? JsonObject ?: buildJsonObject {}
        val paramsMap = PluginDiscoverySupport.jsonObjectToAnyMap(paramsObj)

        scope.launch(Dispatchers.IO) {
            runCatching { HermesWsClient.request(method, paramsMap).await() }
                .onSuccess { replyRpcSuccess(targetWebView, rpcId, PluginDiscoverySupport.anyToJsonElement(it)) }
                .onFailure { replyRpcError(targetWebView, rpcId, it.message ?: "RPC error") }
        }
    }

    private fun replyRpcSuccess(
        webView: WebView,
        rpcId: String,
        result: JsonElement,
    ) {
        PluginHostRuntime.sendToWebView(
            webView,
            "rpc.response",
            buildJsonObject {
                put("rpcId", rpcId)
                put("ok", true)
                put("result", result)
            },
        )
    }

    private fun replyRpcError(
        webView: WebView,
        rpcId: String,
        error: String,
    ) {
        PluginHostRuntime.sendToWebView(
            webView,
            "rpc.response",
            buildJsonObject {
                put("rpcId", rpcId)
                put("ok", false)
                put("error", error)
            },
        )
    }

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? = this[key]?.jsonPrimitive?.booleanOrNull
}
