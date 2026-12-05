package com.m57.hermescontrol.data.remote

import kotlinx.coroutines.test.runTest
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [CookieManager] — the issue #470 coordinator.
 *
 * Injects a [FakePersistentCookieJar] via the test seam so no Android deps
 * are needed. Covers:
 * - session cookie set/get round-trip (host-scoped)
 * - clearing the session cookie
 * - prune/clear pass-through to the jar
 */
class CookieManagerTest {
    private fun fakeJar(): PersistentCookieJar {
        val jar = buildFakePersistentCookieJar()
        runTest { jar.useStore(PersistentCookieJar.DEFAULT_SERVER_ID) }
        CookieManager.setJarForTest(jar)
        return jar
    }

    private fun ep(host: String): ServerEndpoint = ServerEndpoint.fromLegacy(host, 9119)

    private fun httpsEp(
        host: String,
        path: String = "/",
    ): ServerEndpoint =
        ServerEndpoint.parse(
            "https://$host:9119$path",
            CleartextPolicy.ALLOW_WITH_WARNING,
        )

    @After
    fun tearDown() {
        CookieManager.resetForTest()
    }

    @Test
    fun getSessionCookie_recognizesHostPrefixedCookie() =
        runTest {
            val jar = buildFakePersistentCookieJar()
            jar.useStore(PersistentCookieJar.DEFAULT_SERVER_ID)
            CookieManager.setJarForTest(jar)
            // Server stored a __Host- prefixed cookie (HTTPS deployment).
            jar.saveFromResponse(
                "https://dash.local/".toHttpUrl(),
                listOf(
                    Cookie
                        .Builder()
                        .name("__Host-hermes_session_at")
                        .value("prefixed-value")
                        .expiresAt(System.currentTimeMillis() + 10L * 365 * 24 * 60 * 60 * 1000)
                        .hostOnlyDomain("dash.local")
                        .path("/")
                        .secure()
                        .httpOnly()
                        .build(),
                ),
            )

            assertEquals("prefixed-value", CookieManager.getSessionCookie())
        }

    @Test
    fun setSessionCookie_httpsMarksSecureAndHonorsPath() =
        runTest {
            val jar = fakeJar()
            // Proxy-prefixed HTTPS endpoint.
            CookieManager.setSessionCookie("sess-secure", httpsEp("dash.local", "/hermes/"))

            val cookies =
                jar.loadForRequest(
                    "https://dash.local/hermes/api/status".toHttpUrl(),
                )
            assertEquals(1, cookies.size)
            assertEquals("__Secure-$SESSION_COOKIE_NAME", cookies[0].name)
            assertTrue("HTTPS session cookie must be Secure", cookies[0].secure)
            assertTrue("HTTPS session cookie must be HttpOnly", cookies[0].httpOnly)
            assertTrue("HTTPS session cookie must be host-only", cookies[0].hostOnly)
            assertEquals("/hermes", cookies[0].path)
            assertEquals("sess-secure", CookieManager.getSessionCookie())
        }

    @Test
    fun setSessionCookie_httpsRootUsesHostPrefix() =
        runTest {
            val jar = fakeJar()
            CookieManager.setSessionCookie("sess-host", httpsEp("dash.local", "/"))

            val cookies =
                jar.loadForRequest(
                    "https://dash.local/api/status".toHttpUrl(),
                )
            assertEquals(1, cookies.size)
            assertEquals("__Host-$SESSION_COOKIE_NAME", cookies[0].name)
            assertTrue("__Host- cookie must be Secure", cookies[0].secure)
            assertTrue("__Host- cookie must be HttpOnly", cookies[0].httpOnly)
            assertTrue("__Host- cookie must be host-only", cookies[0].hostOnly)
            assertEquals("/", cookies[0].path)
            assertEquals("sess-host", CookieManager.getSessionCookie())
        }

    @Test
    fun setThenGetSessionCookie_roundTrips() {
        fakeJar()
        CookieManager.setSessionCookie("sess-xyz", ep("dashboard.local"))

        assertEquals("sess-xyz", CookieManager.getSessionCookie())
    }

    @Test
    fun setSessionCookie_nullClearsValue() {
        fakeJar()
        CookieManager.setSessionCookie("sess-xyz", ep("dashboard.local"))
        assertEquals("sess-xyz", CookieManager.getSessionCookie())

        CookieManager.setSessionCookie(null, ep("dashboard.local"))
        assertNull(CookieManager.getSessionCookie())
    }

    @Test
    fun setSessionCookie_isRestrictedToServerHost() =
        runTest {
            val jar = fakeJar()
            CookieManager.setSessionCookie("sess-xyz", ep("dashboard.local"))

            val onHost =
                jar.loadForRequest(
                    "http://dashboard.local/api/status".toHttpUrl(),
                )
            assertEquals(1, onHost.size)
            assertEquals("sess-xyz", onHost[0].value)

            // #1628: the wildcard mirror must not authenticate an unrelated attachment host.
            val offHost = jar.loadForRequest("http://other.local/".toHttpUrl())
            assertTrue("Session cookies must not leak to unrelated hosts", offHost.isEmpty())
        }

    @Test
    fun pruneServerCache_delegatesToJar() =
        runTest {
            val jar = fakeJar()
            CookieManager.setSessionCookie("keep-me", ep("dashboard.local"))
            CookieManager.pruneServerCache()
            // Session cookie is preserved by prune.
            assertEquals("keep-me", CookieManager.getSessionCookie())
        }

    @Test
    fun clearAll_wipesSession() =
        runTest {
            val jar = fakeJar()
            CookieManager.setSessionCookie("bye", ep("dashboard.local"))
            CookieManager.clearAll()
            assertNull(CookieManager.getSessionCookie())
        }

    @Test
    fun webappSuffixedCookies_recognizedForSessionProviderAndReadOnlyAuthFilter() =
        runTest {
            val jar = fakeJar()
            val suffix = "0123456789abcdef"
            val farFuture = System.currentTimeMillis() + 10L * 365 * 24 * 60 * 60 * 1000
            jar.saveFromResponse(
                "https://dash.local/".toHttpUrl(),
                listOf(
                    Cookie
                        .Builder()
                        .name("__Host-hermes_session_at_$suffix")
                        .value("webapp-at")
                        .expiresAt(farFuture)
                        .hostOnlyDomain("dash.local")
                        .path("/")
                        .secure()
                        .httpOnly()
                        .build(),
                    Cookie
                        .Builder()
                        .name("__Host-hermes_session_provider_$suffix")
                        .value("ldap")
                        .expiresAt(farFuture)
                        .hostOnlyDomain("dash.local")
                        .path("/")
                        .secure()
                        .httpOnly()
                        .build(),
                    Cookie
                        .Builder()
                        .name("__Host-hermes_webapp_signin_$suffix")
                        .value("signin-hmac")
                        .expiresAt(farFuture)
                        .hostOnlyDomain("dash.local")
                        .path("/")
                        .secure()
                        .httpOnly()
                        .build(),
                    Cookie
                        .Builder()
                        .name("__Host-hermes_session_rt_$suffix")
                        .value("refresh-secret")
                        .expiresAt(farFuture)
                        .hostOnlyDomain("dash.local")
                        .path("/")
                        .secure()
                        .httpOnly()
                        .build(),
                ),
            )

            assertEquals("webapp-at", CookieManager.getSessionCookie())
            assertEquals("ldap", CookieManager.getSessionProvider())

            assertTrue(isSessionCookieName("__Host-hermes_session_at_$suffix"))
            assertTrue(isSessionCookieName("__Secure-hermes_session_at_$suffix"))
            assertTrue(isSessionCookieName("hermes_session_at_$suffix"))
            assertTrue(isWebappSigninCookieName("__Host-hermes_webapp_signin_$suffix"))
            assertTrue(isGatewayAuthCookieName("__Host-hermes_session_at_$suffix"))
            assertTrue(isGatewayAuthCookieName("__Host-hermes_webapp_signin_$suffix"))

            // Refresh tokens and malformed suffixes must never match read-only gateway auth filters.
            assertFalse(isGatewayAuthCookieName("__Host-hermes_session_rt_$suffix"))
            assertFalse(isSessionCookieName("hermes_session_at_short"))
            assertFalse(isSessionCookieName("hermes_session_at_0123456789ABCDEF"))
            assertFalse(isSessionCookieName("__Other-hermes_session_at_$suffix"))
        }
}
