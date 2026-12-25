package com.m57.hermescontrol.data.remote

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/** A null owner explicitly disables native auth (e.g. password-login ticket verification). */
internal class NativeRequestOwner(
    val scope: DataScope?,
    val sessionLineage: Any? = null,
)

internal class NativeExchange(
    val baseUrl: HttpUrl,
    val tokens: NativeTokens,
    val isCurrent: () -> Boolean,
) {
    fun permits(url: HttpUrl): Boolean =
        url.scheme == baseUrl.scheme &&
            url.host == baseUrl.host &&
            url.port == baseUrl.port &&
            url.encodedPath.startsWith(baseUrl.encodedPath + "api/")
}

/** Stamps the bearer after OkHttp's CookieJar and checks every redirect, including same-host siblings. */
internal val nativeSessionNetworkInterceptor =
    Interceptor { chain ->
        val request = chain.request()
        val exchange = request.tag(NativeExchange::class.java) ?: return@Interceptor chain.proceed(request)
        if (!exchange.isCurrent()) throw IOException("Native session owner changed")
        if (!exchange.permits(request.url)) throw IOException("Native session request left its gateway API")
        chain.proceed(
            request
                .newBuilder()
                .removeHeader("Cookie")
                .header("Authorization", "Bearer ${exchange.tokens.accessToken}")
                .build(),
        )
    }

/** Owns one retry after a native 401; neither password cookies nor the loopback token use this path. */
internal class NativeSessionInterceptor(
    private val refreshClient: () -> OkHttpClient,
    private val activeScope: () -> DataScope? = {
        runCatching { AuthManager.currentDataScope()?.takeIf { AuthManager.isGatedMode() } }.getOrNull()
    },
    private val authGeneration: () -> Long = { AuthManager.authGenerationFlow.value },
) : Interceptor {
    private val refreshLocks = Array(16) { Any() }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val owner = request.tag(NativeRequestOwner::class.java)
        val scope = (if (owner == null) activeScope() else owner.scope) ?: return chain.proceed(request)
        val baseUrl = (scope.baseUrl.trimEnd('/') + "/").toHttpUrlOrNull() ?: return chain.proceed(request)
        val session = NativeSessionStore.getSession(scope.connectionProfileId, baseUrl)
        if (owner?.sessionLineage != null && session?.lineage !== owner.sessionLineage) {
            throw IOException("Native session owner changed")
        }
        if (session == null || (owner != null && owner.sessionLineage == null)) return chain.proceed(request)

        fun isCurrent(): Boolean {
            val scopeMatches =
                if (owner ==
                    null
                ) {
                    activeScope() == scope
                } else {
                    authGeneration() == scope.inMemoryAuthGeneration
                }
            return scopeMatches &&
                NativeSessionStore.getSession(scope.connectionProfileId, baseUrl)?.lineage === session.lineage
        }

        fun using(credential: NativeTokens): Request =
            request
                .newBuilder()
                .tag(
                    NativeExchange::class.java,
                    NativeExchange(baseUrl, credential, ::isCurrent),
                ).build()

        if (!NativeExchange(baseUrl, session.tokens, ::isCurrent).permits(request.url)) return chain.proceed(request)
        val response = chain.proceed(using(session.tokens))
        if (response.code != 401 || request.body?.isOneShot() == true || !isCurrent() || chain.call().isCanceled()) {
            return response
        }
        val next =
            try {
                refresh(scope.connectionProfileId, baseUrl, session, ::isCurrent)
            } catch (e: IOException) {
                response.close()
                throw e
            }
        if (next == null || !isCurrent() || chain.call().isCanceled()) return response
        response.close()
        return chain.proceed(using(next))
    }

    private fun refresh(
        profileId: String,
        baseUrl: HttpUrl,
        rejected: NativeSessionStore.Session,
        isCurrent: () -> Boolean,
    ): NativeTokens? =
        synchronized(refreshLocks[(profileId.hashCode() and Int.MAX_VALUE) % refreshLocks.size]) {
            if (!isCurrent()) return null
            val current = NativeSessionStore.getSession(profileId, baseUrl) ?: return null
            if (current.lineage !== rejected.lineage) return null
            if (current !== rejected) return current.tokens
            if (current.tokens.refreshToken.isBlank()) return null
            val json =
                JsonObject(
                    mapOf(
                        "refresh_token" to JsonPrimitive(current.tokens.refreshToken),
                        "provider" to JsonPrimitive(current.tokens.provider),
                    ),
                )
            val request =
                Request
                    .Builder()
                    .url(checkNotNull(baseUrl.resolve("auth/native/refresh")))
                    .post(json.toString().toRequestBody("application/json".toMediaType()))
                    .build()
            refreshClient().newCall(request).execute().use { response ->
                if (response.code == 401 || response.code == 403 || response.code == 404) return null
                if (!response.isSuccessful) throw IOException("Native session refresh failed: HTTP ${response.code}")
                val refreshed =
                    (parseNativeTokens(response.body.string()) as? NativeTokenResult.Success)?.tokens
                        ?: throw IOException("Native session refresh returned an invalid response")
                if (!NativeSessionStore.rotate(profileId, baseUrl, current, refreshed)) return null
                refreshed
            }
        }
}

/** Token and refresh calls must never follow redirects or carry cookies. */
internal fun OkHttpClient.nativeAuthClient(): OkHttpClient =
    newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
