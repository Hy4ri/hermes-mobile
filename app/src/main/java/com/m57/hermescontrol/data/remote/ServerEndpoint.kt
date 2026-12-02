package com.m57.hermescontrol.data.remote

import com.m57.hermescontrol.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Policy applied when a complete dashboard base URL uses cleartext HTTP. */
enum class CleartextPolicy {
    DENY,
    LOOPBACK_ONLY,
    ALLOW_WITH_WARNING,
}

/**
 * Canonical representation of a Hermes dashboard endpoint.
 *
 * The base URL always has an HTTP(S) scheme and a trailing slash. All REST,
 * authentication, cookie, and WebSocket URLs are derived from this value so a
 * reverse-proxy path prefix cannot be dropped by an individual caller.
 */
class ServerEndpoint private constructor(
    val baseUrl: HttpUrl,
    val securityWarning: String?,
) {
    // Value equality on the base URL: callers (e.g. the kanban events stream) compare endpoints captured at
    // different times, and every AuthManager.endpointForBuild() call builds a fresh instance.
    override fun equals(other: Any?): Boolean = other is ServerEndpoint && other.baseUrl == baseUrl

    override fun hashCode(): Int = baseUrl.hashCode()

    fun resolve(relativePath: String): HttpUrl {
        val path = relativePath.trim().trimStart('/')
        require(path.isNotEmpty()) { "Endpoint path must not be blank" }
        require(path.split('/').none { it == ".." }) {
            "Endpoint path must not escape the configured base path"
        }
        return baseUrl.newBuilder().addPathSegments(path).build()
    }

    fun webSocketUrl(
        authParameter: String,
        credential: String,
    ): String =
        webSocketUrl(
            path = "api/ws",
            authParameter = authParameter,
            credential = credential,
        )

    /**
     * Build a WebSocket URL for an arbitrary dashboard WS endpoint (e.g. the
     * kanban plugin's live-events stream), preserving the reverse-proxy path
     * prefix, converting http(s) to ws(s), and appending the auth parameter
     * plus any extra query parameters (e.g. `since`, `board`).
     */
    fun webSocketUrl(
        path: String,
        authParameter: String,
        credential: String,
        extraParams: Map<String, String> = emptyMap(),
    ): String {
        require(authParameter == "token" || authParameter == "ticket") {
            "Unsupported WebSocket authentication parameter"
        }
        val builder = resolve(path).newBuilder().addQueryParameter(authParameter, credential)
        extraParams.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val socketHttpUrl = builder.build()
        val socketScheme = if (baseUrl.isHttps) "wss" else "ws"
        return replaceScheme(socketHttpUrl.toString(), socketScheme)
    }

    /** Return a request path relative to this endpoint's proxy prefix. */
    fun relativeRequestPath(requestUrl: HttpUrl): String {
        if (!sameOrigin(requestUrl)) return requestUrl.encodedPath
        val prefix = baseUrl.encodedPath
        if (!requestUrl.encodedPath.startsWith(prefix)) {
            return requestUrl.encodedPath
        }
        return "/" + requestUrl.encodedPath.removePrefix(prefix)
    }

    private fun sameOrigin(other: HttpUrl): Boolean =
        baseUrl.scheme == other.scheme &&
            baseUrl.host == other.host &&
            baseUrl.port == other.port

    companion object {
        const val DEFAULT_BASE_URL = "https://127.0.0.1:9119/"
        const val CLEARTEXT_WARNING =
            "Cleartext HTTP exposes credentials and messages. " +
                "Use HTTPS unless this is a trusted development network."

        fun parse(
            rawValue: String,
            cleartextPolicy: CleartextPolicy = CleartextPolicy.DENY,
        ): ServerEndpoint {
            val raw = rawValue.trim()
            require(raw.isNotEmpty()) { "Base URL is required" }
            require(
                raw.startsWith("https://", ignoreCase = true) ||
                    raw.startsWith("http://", ignoreCase = true),
            ) { "Base URL must use https:// or http://" }

            val parsed =
                raw.toHttpUrlOrNull()
                    ?: throw IllegalArgumentException("Malformed base URL")
            require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
                "Base URL must not contain credentials"
            }
            require(parsed.encodedQuery == null) {
                "Base URL must not contain a query"
            }
            require(parsed.encodedFragment == null) {
                "Base URL must not contain a fragment"
            }

            val normalized =
                if (parsed.encodedPath.endsWith('/')) {
                    parsed
                } else {
                    parsed.newBuilder().addPathSegment("").build()
                }

            if (!normalized.isHttps) {
                val allowed =
                    when (cleartextPolicy) {
                        CleartextPolicy.DENY -> false
                        CleartextPolicy.LOOPBACK_ONLY -> normalized.host == "127.0.0.1" || normalized.host == "::1"
                        CleartextPolicy.ALLOW_WITH_WARNING -> true
                    }
                require(allowed) { "Use HTTPS for dashboard connections outside this device." }
            }
            val warning = if (normalized.isHttps) null else CLEARTEXT_WARNING
            return ServerEndpoint(normalized, warning)
        }

        fun parseForBuild(rawValue: String): ServerEndpoint =
            parse(
                rawValue,
                if (BuildConfig.ALLOW_CLEARTEXT) {
                    CleartextPolicy.ALLOW_WITH_WARNING
                } else {
                    CleartextPolicy.LOOPBACK_ONLY
                },
            )

        /** Preserve the pre-migration HTTP behavior for an existing install. */
        fun fromLegacy(
            host: String,
            port: Int,
        ): ServerEndpoint {
            require(port in 1..65535) { "Legacy port is out of range" }
            val normalizedHost =
                host.trim().removePrefix("[").removeSuffix("]")
            val url =
                HttpUrl
                    .Builder()
                    .scheme("http")
                    .host(normalizedHost)
                    .port(port)
                    .build()
            return parse(
                url.toString(),
                CleartextPolicy.ALLOW_WITH_WARNING,
            )
        }

        fun redactWebSocketUrlForLog(rawUrl: String): String {
            val httpScheme =
                when {
                    rawUrl.startsWith("wss://", ignoreCase = true) -> "https"
                    rawUrl.startsWith("ws://", ignoreCase = true) -> "http"
                    else -> return "<invalid-websocket-url>"
                }
            val socketScheme = if (httpScheme == "https") "wss" else "ws"
            val converted =
                replaceScheme(rawUrl, httpScheme).toHttpUrlOrNull()
                    ?: return "<invalid-websocket-url>"
            val redacted =
                converted
                    .newBuilder()
                    .query(null)
                    .build()
                    .toString()
            return replaceScheme(redacted, socketScheme)
        }

        private fun replaceScheme(
            url: String,
            scheme: String,
        ): String = url.replaceBefore("://", scheme)
    }
}
