package com.m57.hermescontrol.data.remote

import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

private const val CATALOG_INSTALL_TIMEOUT_MS = 300_000L

/**
 * Provides a Retrofit-backed [HermesApiService].
 *
 * The client is lazily built using the current [AuthManager] settings and
 * can be rebuilt at any time via [rebuild] (e.g. after the user changes
 * host / port / token).
 */
object ApiClient {
    @Volatile
    private var retrofit: Retrofit? = null

    @Volatile
    private var service: HermesApiService? = null

    @Volatile
    private var okHttpClient: OkHttpClient? = null

    /** The current [HermesApiService] instance. Lazily created on first access. */
    val hermesApi: HermesApiService
        get() {
            return service ?: synchronized(this) {
                service ?: buildService().also { service = it }
            }
        }

    /** The current [KanbanApiService] instance. Reuses [hermesApi]. */
    val kanbanApi: KanbanApiService
        get() = hermesApi

    /** Force-rebuild the Retrofit client (e.g. after settings change). */
    fun rebuild() {
        synchronized(this) {
            retrofit = null
            service = null
            okHttpClient = null
        }
    }

    /** Creates a standalone, temporary [HermesApiService] without modifying the global instance. */
    fun createTempService(
        baseUrl: String,
        token: String,
    ): HermesApiService = createTempService(baseUrl, token, OkHttpProvider.base)

    internal fun createTempService(
        baseUrl: String,
        token: String,
        client: OkHttpClient,
    ): HermesApiService {
        val endpoint = ServerEndpoint.parseForBuild(baseUrl)
        val tempAuthInterceptor =
            Interceptor { chain ->
                val request =
                    if (token.isNotBlank()) {
                        chain
                            .request()
                            .newBuilder()
                            .addHeader("Authorization", "Bearer $token")
                            .build()
                    } else {
                        chain.request()
                    }
                chain.proceed(request)
            }

        val tempOkHttp =
            client
                .newBuilder()
                .apply { interceptors().remove(OkHttpProvider.nativeSessionInterceptor) }
                .addInterceptor(tempAuthInterceptor)
                .build()

        val tempRetrofit =
            Retrofit
                .Builder()
                .baseUrl(endpoint.baseUrl)
                .client(tempOkHttp)
                .addConverterFactory(OkHttpProvider.json.asConverterFactory("application/json".toMediaType()))
                .build()

        return tempRetrofit.create(HermesApiService::class.java)
    }

    /**
     * A flow-owned client whose endpoint, credentials and profile cannot follow a later selection (#1560).
     * Its cookies are read-only and a captured native session can rotate but cannot become another login.
     */
    fun createScopedService(
        scope: DataScope,
        token: String?,
        cookies: List<Cookie>,
        requestTimeoutMs: Long? = null,
        authenticator: okhttp3.Authenticator = okhttp3.Authenticator.NONE,
    ): HermesApiService {
        val endpoint = ServerEndpoint.parseForBuild(scope.baseUrl)
        val capturedCookies = cookies.toList()
        val nativeLineage =
            NativeSessionStore
                .getSession(
                    scope.connectionProfileId,
                    endpoint.baseUrl,
                )?.lineage
                .takeIf { token.isNullOrBlank() }
        val client =
            OkHttpProvider.base
                .newBuilder()
                .apply {
                    if (requestTimeoutMs != null) {
                        readTimeout(requestTimeoutMs, TimeUnit.MILLISECONDS)
                        callTimeout(requestTimeoutMs, TimeUnit.MILLISECONDS)
                    }
                }.apply { interceptors().remove(OkHttpProvider.nativeSessionInterceptor) }
                .cookieJar(
                    object : CookieJar {
                        override fun loadForRequest(url: HttpUrl): List<Cookie> =
                            capturedCookies.filter { it.matches(url) }

                        override fun saveFromResponse(
                            url: HttpUrl,
                            cookies: List<Cookie>,
                        ) = Unit
                    },
                ).addInterceptor { chain ->
                    val request = chain.request()
                    check(
                        request.url.scheme == endpoint.baseUrl.scheme &&
                            request.url.host == endpoint.baseUrl.host &&
                            request.url.port == endpoint.baseUrl.port,
                    ) { "Flow request escaped its captured endpoint" }
                    val url =
                        if (request.url.queryParameter("profile") == null) {
                            request.url
                                .newBuilder()
                                .addQueryParameter("profile", scope.activeProfileId)
                                .build()
                        } else {
                            request.url
                        }
                    val builder = request.newBuilder().url(url).tag(DataScope::class.java, scope)
                    builder.tag(
                        NativeRequestOwner::class.java,
                        NativeRequestOwner(scope, nativeLineage),
                    )
                    if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
                    chain.proceed(builder.build())
                }.addInterceptor(OkHttpProvider.nativeSessionInterceptor)
                .authenticator(authenticator)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        return Retrofit
            .Builder()
            .baseUrl(endpoint.baseUrl)
            .client(client)
            .addConverterFactory(OkHttpProvider.json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(HermesApiService::class.java)
    }

    /**
     * Catalog platform installs clone a plugin and resolve dependencies on the gateway
     * (desktop uses 300s). The shared 30s client would abort a successful install.
     */
    fun messagingCatalogApi(): HermesApiService = transcriptionService(CATALOG_INSTALL_TIMEOUT_MS)

    /**
     * Dedicated [HermesApiService] for the blocking voice-note transcription
     * POST (`/api/audio/transcribe`).
     *
     * STT blocks until the profile's provider finishes, so it cannot run on
     * the shared 30s client, and a re-submitted POST would repeat expensive
     * provider work after the request may already have reached the server
     * (the repository also passes `retries = 0`). The returned service reuses
     * the shared connection pool and the auth/profile interceptor stack. It
     * applies [readTimeoutMs] to reads and writes and keeps transport-level
     * retries on: they re-dial and can resend depending on when a failure
     * struck, so they do not guarantee the absence of duplicate provider
     * work — the risk is small, not zero. Application-level retry stays off
     * (review, PR #1250 / #1280).
     */
    fun transcriptionService(readTimeoutMs: Long): HermesApiService {
        val client =
            OkHttpProvider
                .base
                .newBuilder()
                .addInterceptor(restAuthInterceptor())
                .addInterceptor(ProfileScopeInterceptor)
                .authenticator(TokenRefreshAuthenticator)
                .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
                // Transport-level stale-socket rescue stays ON: the shared pool
                // keeps connections far longer than the dashboard's keep-alive,
                // so the first STT call after an idle spell can ride a socket
                // the server just closed ("unexpected end of stream"). OkHttp
                // re-dials and can resend depending on when the failure struck,
                // and it may retry across routes — duplicate provider work is
                // possible, though rare. Timeouts and 5xx are never replayed
                // (safeApiCall still runs with retries = 0). Risk small, not
                // zero (review, PR #1280).
                .retryOnConnectionFailure(true)
                .build()
        return Retrofit
            .Builder()
            .baseUrl(AuthManager.endpointForBuild().baseUrl)
            .client(client)
            .addConverterFactory(OkHttpProvider.json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(HermesApiService::class.java)
    }

    /**
     * REST auth stamping shared by every client: token mode sends the bearer
     * header; gated (basic-auth cookie) mode leaves the request alone because
     * the shared CookieManager jar carries the session cookie and a stray
     * Authorization header would 401 (issue #470).
     */
    private fun restAuthInterceptor(): Interceptor =
        Interceptor { chain ->
            // #1552: recovery uses the generation which sent this request, not a later profile selection.
            val scope = AuthManager.currentDataScope()
            val expectedScope = chain.request().tag(DataScope::class.java)
            if (expectedScope != null && expectedScope != scope) {
                throw java.io.IOException("Request no longer belongs to the selected data scope")
            }
            val request =
                chain
                    .request()
                    .newBuilder()
                    .tag(DataScope::class.java, scope)
                    .build()
            scope?.baseUrl?.toHttpUrlOrNull()?.let { endpoint ->
                if (request.url.scheme != endpoint.scheme ||
                    request.url.host != endpoint.host ||
                    request.url.port != endpoint.port
                ) {
                    throw java.io.IOException("Request no longer belongs to the selected connection")
                }
            }
            if (AuthManager.isGatedMode()) {
                return@Interceptor chain.proceed(request)
            }
            val token = AuthManager.getToken()
            if (scope != null && AuthManager.currentDataScope() != scope) {
                throw java.io.IOException("Authentication changed while preparing the request")
            }
            if (!token.isNullOrBlank()) {
                chain.proceed(
                    request
                        .newBuilder()
                        .addHeader("Authorization", "Bearer $token")
                        .build(),
                )
            } else {
                chain.proceed(request)
            }
        }

    // ── Internal ─────────────────────────────────────────────────────────

    private fun buildService(): HermesApiService =
        buildRetrofit().create(HermesApiService::class.java).also {
            service = it
        }

    private fun buildRetrofit(): Retrofit {
        val cached = retrofit
        if (cached != null) return cached

        val logging =
            HttpLoggingInterceptor().apply {
                level =
                    if (BuildConfig.DEBUG) {
                        HttpLoggingInterceptor.Level.BASIC
                    } else {
                        HttpLoggingInterceptor.Level.NONE
                    }
            }

        // REST auth header strategy:
        //  - Loopback/token mode: stamp `Authorization: Bearer <token>`.
        //  - Gated (basic-auth cookie) mode: the shared CookieManager jar
        //    attaches the session cookie automatically (issue #470). The
        //    dashboard 401s any request that ALSO carries an
        //    `Authorization: Bearer` header (verified live 2026-07-23), so we
        //    must NOT stamp one here — otherwise every REST tab (skills, cron,
        //    config, ...) fails with "token expired" while the WS chat, which
        //    authenticates via ?ticket=, keeps working.
        val authInterceptor = restAuthInterceptor()

        val okHttp =
            OkHttpProvider
                .base
                .newBuilder()
                .addInterceptor(authInterceptor)
                .addInterceptor(ProfileScopeInterceptor)
                .addInterceptor(logging)
                .authenticator(TokenRefreshAuthenticator)
                .build()

        return Retrofit
            .Builder()
            .baseUrl(AuthManager.endpointForBuild().baseUrl)
            .client(okHttp)
            .addConverterFactory(OkHttpProvider.json.asConverterFactory("application/json".toMediaType()))
            .build()
            .also { retrofit = it }
    }
}
