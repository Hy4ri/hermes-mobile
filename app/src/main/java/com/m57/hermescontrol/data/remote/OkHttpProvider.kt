package com.m57.hermescontrol.data.remote

import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.data.tunnel.SshTunnelDns
import com.m57.hermescontrol.data.tunnel.SshTunnelInterceptor
import com.m57.hermescontrol.data.tunnel.SshTunnelProxySelector
import com.m57.hermescontrol.data.tunnel.SshTunnelSocketFactory
import com.m57.hermescontrol.data.ws.ConnectionHealth
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object OkHttpProvider {
    // Single connection pool shared by ALL clients (REST, WS, probes)
    // 5 idle connections, 30s keep-alive — tuned for single-server LAN
    private val connectionPool = ConnectionPool(5, 30, TimeUnit.SECONDS)

    /**
     * Shared [okhttp3.CookieJar] used by every client (REST, WS, probe) so a
     * Set-Cookie from one request is reusable by the others (issue #470).
     *
     * Resolved lazily (per client build) so it is only touched after
     * [CookieManager.initialize] has run at app startup — NOT at
     * [OkHttpProvider] object-init time, which would otherwise throw for unit
     * tests / early access before the app context exists.
     */
    private fun resolveCookieJar(): okhttp3.CookieJar = CookieManager.cookieJar

    internal val nativeSessionInterceptor = NativeSessionInterceptor(refreshClient = { probe.nativeAuthClient() })

    // Base client: connection pool + sensible defaults.
    // Lazily built so the shared CookieJar is only resolved at first use
    // (after CookieManager.initialize), not during object construction.
    // Note: retryOnConnectionFailure(true) lets OkHttp recover from low-level
    // connection/route failures (route timeouts, IPv4/IPv6 fallback), separate
    // from safeApiCall's app-level retries (backoff + 5xx/429/timeouts).
    val base: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .let(ClientCertificates::configure)
            // Keep origin identity, but never dial direct while an enabled tunnel is down.
            .dns(SshTunnelDns)
            .socketFactory(SshTunnelSocketFactory)
            .proxySelector(SshTunnelProxySelector)
            .addInterceptor(SshTunnelInterceptor)
            .addInterceptor(nativeSessionInterceptor)
            .cookieJar(resolveCookieJar())
            .addNetworkInterceptor(ServerHeadersInterceptor())
            .addNetworkInterceptor(nativeSessionNetworkInterceptor)
            .connectionPool(connectionPool)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            // The Play build must never switch to HTTP without the user choosing an HTTP URL.
            .followSslRedirects(!BuildConfig.PLAY_DISTRIBUTION)
            .retryOnConnectionFailure(true)
            .build()
    }

    // Third-party hosts (GitHub update check): never carries the dashboard session or its headers.
    val external: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectionPool(connectionPool)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    // WebSocket-optimized variant (infinite read timeout, ping interval)
    val websocket: OkHttpClient by lazy {
        base
            .newBuilder()
            .cookieJar(resolveCookieJar())
            .apply { interceptors().remove(nativeSessionInterceptor) }
            .readTimeout(0, TimeUnit.MILLISECONDS)
            // A pong may arrive up to one interval late; keep this equal to the app heartbeat's stale limit.
            .pingInterval(ConnectionHealth.STALE_THRESHOLD_MS, TimeUnit.MILLISECONDS)
            .addInterceptor(ServerHeadersInterceptor())
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    // Short-timeout variant for probes and ticket minting
    val probe: OkHttpClient by lazy {
        base
            .newBuilder()
            .cookieJar(resolveCookieJar())
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }

    @OptIn(ExperimentalSerializationApi::class)
    val json: Json =
        Json {
            ignoreUnknownKeys = true
            namingStrategy = JsonNamingStrategy.SnakeCase
        }
}
