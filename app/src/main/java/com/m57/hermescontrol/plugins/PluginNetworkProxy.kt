package com.m57.hermescontrol.plugins

import android.content.Context
import android.net.Uri
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.OkHttpProvider
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.Locale

/**
 * Security boundary between plugin WebViews and the connected Hermes gateway.
 *
 * Plugin JS runs on a synthetic origin (`https://plugin-host.hermes.internal/`) and NEVER sees
 * `AuthManager` Bearer tokens, `hermes_session_at` cookies, or Android's shared `CookieManager`.
 * Every allowlisted API/asset request is executed through [OkHttpProvider.base] (inheriting
 * session auth, custom TLS certs, mTLS, SSH tunnel, and `ProfileScopeInterceptor`).
 */
object PluginNetworkProxy {
    private const val TAG = "PluginNetworkProxy"
    const val HOST_ORIGIN = "https://plugin-host.hermes.internal"
    const val HOST_DOMAIN = "plugin-host.hermes.internal"

    private val BLOCKED_PREFIXES =
        listOf(
            "/api/auth/",
            "/api/auth",
            "/api/env",
            "/api/config/env",
            "/api/webapp/window-ticket",
            "/api/webapp/window-session",
            "/api/webapp/socket-ticket",
            "/api/credentials/",
        )

    sealed class RouteDecision {
        data class LocalAsset(
            val assetPath: String,
        ) : RouteDecision()

        data class GatewayProxy(
            val gatewayRelativePath: String,
        ) : RouteDecision()

        data class Forbidden(
            val reason: String,
        ) : RouteDecision()

        data object Passthrough : RouteDecision()
    }

    /**
     * Pure classification function for a request URL + HTTP method, unit-tested independently
     * of Android WebView internals.
     */
    fun classifyRequest(
        host: String?,
        encodedPath: String?,
        query: String?,
        method: String = "GET",
        allowedPluginId: String? = null,
    ): RouteDecision {
        if (!host.equals(HOST_DOMAIN, ignoreCase = true)) {
            return RouteDecision.Passthrough
        }
        val rawPath = encodedPath?.takeIf { it.isNotEmpty() } ?: "/"
        return when {
            hasPathTraversal(rawPath) -> {
                RouteDecision.Forbidden("Path traversal denied")
            }

            rawPath.startsWith("/host/") -> {
                classifyHostAsset(rawPath)
            }

            BLOCKED_PREFIXES.any { rawPath == it || rawPath.startsWith(it) } -> {
                RouteDecision.Forbidden("Sensitive core route blocked for plugins")
            }

            else -> {
                classifyGatewayPath(rawPath, query, method.uppercase(Locale.ROOT), allowedPluginId)
            }
        }
    }

    private fun hasPathTraversal(rawPath: String): Boolean =
        rawPath.contains("..") || rawPath.contains("\\") || rawPath.contains("%2e%2e", ignoreCase = true)

    private fun classifyHostAsset(rawPath: String): RouteDecision {
        val file = rawPath.removePrefix("/host/").trimStart('/')
        return if (file.isEmpty() || file.contains('/')) {
            RouteDecision.Forbidden("Invalid host asset path")
        } else {
            RouteDecision.LocalAsset("plugin_hosts/$file")
        }
    }

    private fun classifyGatewayPath(
        rawPath: String,
        query: String?,
        upperMethod: String,
        allowedPluginId: String?,
    ): RouteDecision {
        val withQuery = if (query.isNullOrEmpty()) rawPath else "$rawPath?$query"
        return when {
            rawPath.startsWith("/api/desktop-plugins/") -> {
                readOnlyProxyOrForbid(upperMethod, withQuery, "Read-only desktop-plugins proxy")
            }

            rawPath.startsWith("/dashboard-plugins/") -> {
                readOnlyProxyOrForbid(upperMethod, withQuery, "Read-only dashboard-plugins proxy")
            }

            rawPath.startsWith("/api/plugins/") -> {
                classifyPluginApiPath(rawPath, withQuery, allowedPluginId)
            }

            rawPath.startsWith("/api/files/") || rawPath.startsWith("/api/fs/") -> {
                readOnlyProxyOrForbid(upperMethod, withQuery, "Read-only file proxy")
            }

            else -> {
                RouteDecision.Forbidden("Route not allowlisted for plugins: $rawPath")
            }
        }
    }

    private fun readOnlyProxyOrForbid(
        upperMethod: String,
        withQuery: String,
        reason: String,
    ): RouteDecision =
        if (upperMethod == "GET") RouteDecision.GatewayProxy(withQuery) else RouteDecision.Forbidden(reason)

    private fun classifyPluginApiPath(
        rawPath: String,
        withQuery: String,
        allowedPluginId: String?,
    ): RouteDecision {
        val targetPlugin = rawPath.removePrefix("/api/plugins/").substringBefore('/')
        return when {
            targetPlugin.isEmpty() -> {
                RouteDecision.Forbidden("Missing plugin id")
            }

            allowedPluginId != null && !targetPlugin.equals(allowedPluginId, ignoreCase = true) -> {
                RouteDecision.Forbidden("Cross-plugin API access denied")
            }

            else -> {
                RouteDecision.GatewayProxy(withQuery)
            }
        }
    }

    fun shouldInterceptRequest(
        context: Context,
        request: WebResourceRequest,
        allowedPluginId: String? = null,
    ): WebResourceResponse? {
        val uri = request.url ?: return null
        val decision =
            classifyRequest(
                host = uri.host,
                encodedPath = uri.encodedPath,
                query = uri.encodedQuery,
                method = request.method ?: "GET",
                allowedPluginId = allowedPluginId,
            )

        return when (decision) {
            RouteDecision.Passthrough -> null
            is RouteDecision.Forbidden -> forbiddenResponse(decision.reason)
            is RouteDecision.LocalAsset -> serveAsset(context, decision.assetPath)
            is RouteDecision.GatewayProxy -> proxyToGateway(decision.gatewayRelativePath, request)
        }
    }

    private fun serveAsset(
        context: Context,
        assetPath: String,
    ): WebResourceResponse =
        try {
            val stream = context.assets.open(assetPath)
            WebResourceResponse(
                mimeTypeFor(assetPath),
                "UTF-8",
                200,
                "OK",
                mapOf(
                    "Access-Control-Allow-Origin" to HOST_ORIGIN,
                    "Cache-Control" to "no-store",
                ),
                stream,
            )
        } catch (e: IOException) {
            Log.w(TAG, "Asset not found: $assetPath", e)
            notFoundResponse("Asset not found: $assetPath")
        }

    private fun proxyToGateway(
        relativePath: String,
        request: WebResourceRequest,
    ): WebResourceResponse {
        val baseUrl = AuthManager.getBaseUrl().trimEnd('/')
        if (baseUrl.isBlank()) {
            return errorResponse(503, "Gateway not connected")
        }
        val targetUrl = "$baseUrl$relativePath"
        return try {
            val builder = Request.Builder().url(targetUrl)
            // Forward safe headers only (never accept Cookie/Authorization from plugin JS)
            request.requestHeaders?.forEach { (k, v) ->
                val lower = k.lowercase(Locale.ROOT)
                if (lower == "accept" || lower == "content-type" || lower == "range") {
                    builder.header(k, v)
                }
            }
            val token = AuthManager.getToken()
            if (!token.isNullOrBlank() && !AuthManager.isGatedMode()) {
                builder.header("Authorization", "Bearer $token")
            }
            val method = request.method?.uppercase(Locale.ROOT) ?: "GET"
            if (method != "GET" && method != "HEAD") {
                // Note: WebView's shouldInterceptRequest does not expose POST body bytes;
                // non-GET plugin REST calls use the Kotlin bridge (`plugin.rest`) instead.
                builder.method(method, ByteArray(0).toRequestBody(null))
            } else {
                builder.get()
            }

            val response = OkHttpProvider.base.newCall(builder.build()).execute()
            val bodyBytes = response.body.bytes()
            val rawContentType = response.header("Content-Type") ?: mimeTypeFor(relativePath)
            val mime = rawContentType.substringBefore(';').trim().ifEmpty { "application/octet-stream" }
            val charset =
                rawContentType
                    .split(';')
                    .firstOrNull { it.trim().startsWith("charset=", ignoreCase = true) }
                    ?.substringAfter('=')
                    ?.trim()
                    ?: "UTF-8"
            val headers =
                mapOf(
                    "Access-Control-Allow-Origin" to HOST_ORIGIN,
                    "Cache-Control" to "no-store",
                )
            WebResourceResponse(
                mime,
                charset,
                response.code,
                response.message.ifBlank { "OK" },
                headers,
                ByteArrayInputStream(bodyBytes),
            )
        } catch (e: IOException) {
            Log.w(TAG, "Gateway proxy failed for $relativePath: ${e.message}")
            errorResponse(502, e.message ?: "Proxy error")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid gateway proxy URL for $relativePath: ${e.message}")
            errorResponse(400, e.message ?: "Invalid proxy URL")
        }
    }

    internal fun mimeTypeFor(path: String): String {
        val clean = path.substringBefore('?').lowercase(Locale.ROOT)
        return when {
            clean.endsWith(".html") || clean.endsWith(".htm") -> "text/html"
            clean.endsWith(".js") || clean.endsWith(".mjs") -> "text/javascript"
            clean.endsWith(".css") -> "text/css"
            clean.endsWith(".json") -> "application/json"
            clean.endsWith(".svg") -> "image/svg+xml"
            clean.endsWith(".png") -> "image/png"
            clean.endsWith(".jpg") || clean.endsWith(".jpeg") -> "image/jpeg"
            clean.endsWith(".webp") -> "image/webp"
            clean.endsWith(".woff2") -> "font/woff2"
            clean.endsWith(".ttf") -> "font/ttf"
            else -> "application/octet-stream"
        }
    }

    private fun forbiddenResponse(reason: String): WebResourceResponse = errorResponse(403, reason)

    private fun notFoundResponse(reason: String): WebResourceResponse = errorResponse(404, reason)

    private fun errorResponse(
        code: Int,
        reason: String,
    ): WebResourceResponse =
        WebResourceResponse(
            "application/json",
            "UTF-8",
            code,
            reason.take(80),
            mapOf("Access-Control-Allow-Origin" to HOST_ORIGIN),
            ByteArrayInputStream("""{"error":${kotlinx.serialization.json.JsonPrimitive(reason)}}""".toByteArray()),
        )

    fun buildHostUrl(
        file: String,
        queryParams: Map<String, String> = emptyMap(),
    ): String {
        val builder = Uri.parse("$HOST_ORIGIN/host/$file").buildUpon()
        queryParams.forEach { (k, v) -> builder.appendQueryParameter(k, v) }
        return builder.build().toString()
    }
}
