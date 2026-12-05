package com.m57.hermescontrol.data.remote

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.profilelock.FakeSharedPreferences
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException

class NativeSessionInterceptorTest {
    private val gateway = MockWebServer()
    private val prefs = FakeSharedPreferences()
    private val baseUrl get() = gateway.url("/hermes/")
    private val scope get() = DataScope("connection-a", baseUrl.toString().trimEnd('/'), "default")
    private val tokens = NativeTokens("access", "refresh", "oidc")
    private val client =
        OkHttpClient
            .Builder()
            .cookieJar(CookieJarWithSession())
            .addInterceptor(NativeSessionInterceptor({ OkHttpClient().nativeAuthClient() }, { scope }, { 0 }))
            .addNetworkInterceptor(nativeSessionNetworkInterceptor)
            .build()

    @Before
    fun setUp() {
        gateway.start()
        NativeSessionStore.initialize(prefs)
    }

    @After
    fun tearDown() {
        NativeSessionStore.initialize(FakeSharedPreferences())
        gateway.close()
    }

    @Test
    fun restAndTicketRequestsUseBearerAndSuppressStaleCookies() {
        NativeSessionStore.install(scope.connectionProfileId, baseUrl, tokens)
        for (path in listOf("api/sessions", "api/auth/ws-ticket")) {
            gateway.enqueue(MockResponse().setBody("{}"))
            client.newCall(request(path)).execute().use { assertEquals(200, it.code) }
            val sent = gateway.takeRequest()
            assertEquals("/hermes/$path", sent.path)
            assertEquals("Bearer access", sent.getHeader("Authorization"))
            assertNull(sent.getHeader("Cookie"))
        }
    }

    @Test
    fun explicitOwnerUsesItsScopeInsteadOfTheAmbientOne() {
        NativeSessionStore.install(scope.connectionProfileId, baseUrl, tokens)
        val session = checkNotNull(NativeSessionStore.getSession(scope.connectionProfileId, baseUrl))
        // The app is looking at another profile: the ambient fallback resolves elsewhere.
        val ambientElsewhere = scope.copy(connectionProfileId = "connection-b")
        val mismatchedClient =
            OkHttpClient
                .Builder()
                .addInterceptor(
                    NativeSessionInterceptor(
                        { OkHttpClient().nativeAuthClient() },
                        { ambientElsewhere },
                        { 0 },
                    ),
                ).addNetworkInterceptor(nativeSessionNetworkInterceptor)
                .build()

        // Untagged request follows the ambient scope and silently loses the bearer.
        gateway.enqueue(MockResponse().setBody("{}"))
        mismatchedClient.newCall(request("api/auth/ws-ticket")).execute().use { assertEquals(200, it.code) }
        assertNull(gateway.takeRequest().getHeader("Authorization"))

        // An explicit owner wins over the ambient scope and keeps the session lineage.
        gateway.enqueue(MockResponse().setBody("{}"))
        val owned =
            request("api/auth/ws-ticket")
                .newBuilder()
                .tag(NativeRequestOwner::class.java, NativeRequestOwner(scope, session.lineage))
                .build()
        mismatchedClient.newCall(owned).execute().use { assertEquals(200, it.code) }
        assertEquals("Bearer access", gateway.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun expiredAccessRefreshesOnceAndPersistsRotatedTokens() {
        NativeSessionStore.install(scope.connectionProfileId, baseUrl, tokens)
        gateway.enqueue(MockResponse().setResponseCode(401))
        gateway.enqueue(
            MockResponse().setBody("""{"access_token":"next","refresh_token":"rotated","provider":"oidc"}"""),
        )
        gateway.enqueue(MockResponse().setBody("{}"))
        client.newCall(request("api/auth/ws-ticket")).execute().use { assertEquals(200, it.code) }

        assertEquals("Bearer access", gateway.takeRequest().getHeader("Authorization"))
        val refresh = gateway.takeRequest()
        assertEquals("/hermes/auth/native/refresh", refresh.path)
        assertEquals("""{"refresh_token":"refresh","provider":"oidc"}""", refresh.body.readUtf8())
        assertNull(refresh.getHeader("Authorization"))
        assertNull(refresh.getHeader("Cookie"))
        assertEquals("Bearer next", gateway.takeRequest().getHeader("Authorization"))

        NativeSessionStore.initialize(prefs)
        assertEquals("rotated", NativeSessionStore.get(scope.connectionProfileId, baseUrl)?.refreshToken)
    }

    @Test
    fun rejectedRefreshRetainsOriginal401AndDoesNotRetry() {
        NativeSessionStore.install(scope.connectionProfileId, baseUrl, tokens)
        gateway.enqueue(MockResponse().setResponseCode(401).setBody("original"))
        gateway.enqueue(MockResponse().setResponseCode(401))
        client.newCall(request("api/sessions")).execute().use {
            assertEquals(401, it.code)
            assertEquals("original", it.body.string())
        }
        assertEquals(2, gateway.requestCount)
    }

    @Test
    fun nativeBearerCannotFollowSameHostRedirectToSiblingGateway() {
        NativeSessionStore.install(scope.connectionProfileId, baseUrl, tokens)
        gateway.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/other/api/sessions"))
        assertThrows(IOException::class.java) { client.newCall(request("api/sessions")).execute().close() }
        assertEquals(1, gateway.requestCount)
    }

    @Test
    fun passwordTicketBypassesNativeBearerAndSendsTheCookie() {
        NativeSessionStore.install(scope.connectionProfileId, baseUrl, tokens)
        gateway.enqueue(MockResponse().setBody("{}"))
        val passwordTicket =
            request("api/auth/ws-ticket")
                .newBuilder()
                .tag(NativeRequestOwner::class.java, NativeRequestOwner(null))
                .build()
        client.newCall(passwordTicket).execute().use { assertEquals(200, it.code) }

        val sent = gateway.takeRequest()
        assertEquals("hermes_session_at=old", sent.getHeader("Cookie"))
        assertNull(sent.getHeader("Authorization"))
    }

    @Test
    fun sessionsAreProfileAndEndpointScopedAndLogoutBlocksStaleRotation() {
        NativeSessionStore.install(scope.connectionProfileId, baseUrl, tokens)
        assertNull(NativeSessionStore.get("connection-b", baseUrl))
        assertNull(NativeSessionStore.get(scope.connectionProfileId, gateway.url("/other/")))
        val previous = checkNotNull(NativeSessionStore.getSession(scope.connectionProfileId, baseUrl))
        NativeSessionStore.clear(scope.connectionProfileId)
        assertEquals(false, NativeSessionStore.rotate(scope.connectionProfileId, baseUrl, previous, tokens))
        NativeSessionStore.initialize(prefs)
        assertNull(NativeSessionStore.get(scope.connectionProfileId, baseUrl))
    }

    @Test
    fun staleScopedClientCannotSendAReplacementLogin() {
        NativeSessionStore.install(scope.connectionProfileId, baseUrl, tokens)
        val session = checkNotNull(NativeSessionStore.getSession(scope.connectionProfileId, baseUrl))
        val oldRequest =
            request("api/sessions")
                .newBuilder()
                .tag(NativeRequestOwner::class.java, NativeRequestOwner(scope, session.lineage))
                .build()
        NativeSessionStore.install(
            scope.connectionProfileId,
            baseUrl,
            NativeTokens("new-login", "other-refresh", "oidc"),
        )

        assertThrows(IOException::class.java) { client.newCall(oldRequest).execute().close() }
        assertEquals(0, gateway.requestCount)
    }

    @Test
    fun refreshOutageIsNotReportedAsAnExpiredLogin() {
        NativeSessionStore.install(scope.connectionProfileId, baseUrl, tokens)
        gateway.enqueue(MockResponse().setResponseCode(401))
        gateway.enqueue(MockResponse().setResponseCode(503))

        val error = assertThrows(IOException::class.java) { client.newCall(request("api/sessions")).execute().close() }
        assertEquals("Native session refresh failed: HTTP 503", error.message)
        assertEquals("refresh", NativeSessionStore.get(scope.connectionProfileId, baseUrl)?.refreshToken)
    }

    private fun request(path: String): Request = Request.Builder().url(checkNotNull(baseUrl.resolve(path))).build()

    private class CookieJarWithSession : CookieJar {
        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            listOf(
                Cookie
                    .Builder()
                    .name("hermes_session_at")
                    .value("old")
                    .hostOnlyDomain(url.host)
                    .build(),
            )

        override fun saveFromResponse(
            url: HttpUrl,
            cookies: List<Cookie>,
        ) = Unit
    }
}
