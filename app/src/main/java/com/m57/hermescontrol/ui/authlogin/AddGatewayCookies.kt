package com.m57.hermescontrol.ui.authlogin

import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.NativeTokens
import com.m57.hermescontrol.data.remote.ServerEndpoint
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** Attempt-local cookies: even two gateways on the same host must not share a sign-in. */
internal class AddGatewayCookies(
    private val origin: HttpUrl,
) : CookieJar {
    private data class Key(
        val name: String,
        val domain: String,
        val path: String,
    )

    private val cookies = mutableMapOf<Key, Cookie>()

    @Synchronized
    override fun saveFromResponse(
        url: HttpUrl,
        cookies: List<Cookie>,
    ) {
        if (!isOrigin(url)) return
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
            val key = Key(cookie.name, cookie.domain, cookie.path)
            if (cookie.expiresAt <= now) this.cookies.remove(key) else this.cookies[key] = cookie
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        if (isOrigin(url)) snapshot().filter { it.matches(url) }.sortedByDescending { it.path.length } else emptyList()

    @Synchronized
    fun snapshot(): List<Cookie> = cookies.values.filter { it.expiresAt > System.currentTimeMillis() }

    @Synchronized
    fun installNativeSession(
        tokens: NativeTokens,
        endpoint: ServerEndpoint,
    ) {
        clear()
        saveFromResponse(endpoint.baseUrl, CookieManager.nativeSessionCookies(tokens, endpoint.baseUrl))
    }

    @Synchronized
    fun clear() = cookies.clear()

    private fun isOrigin(url: HttpUrl): Boolean =
        url.scheme == origin.scheme && url.host == origin.host && url.port == origin.port
}
