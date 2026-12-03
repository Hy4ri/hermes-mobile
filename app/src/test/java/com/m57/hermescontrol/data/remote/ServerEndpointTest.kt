package com.m57.hermescontrol.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class ServerEndpointTest {
    @Test
    fun `gateway builds support explicit LAN HTTP and WS with a security warning`() {
        val endpoint = ServerEndpoint.parseForBuild("http://192.168.1.10:9119/hermes")

        assertEquals("http://192.168.1.10:9119/hermes/api/status", endpoint.resolve("api/status").toString())
        assertEquals("ws://192.168.1.10:9119/hermes/api/ws?ticket=test", endpoint.webSocketUrl("ticket", "test"))
        assertEquals(ServerEndpoint.CLEARTEXT_WARNING, endpoint.securityWarning)
        assertEquals(true, endpoint.isOffDeviceHttp)
    }

    @Test
    fun `only off-device HTTP needs confirmation`() {
        listOf("https://example.com", "http://127.0.0.1:9119", "http://[::1]:9119").forEach { url ->
            assertEquals(false, ServerEndpoint.parseForBuild(url).isOffDeviceHttp)
        }
        assertEquals(true, ServerEndpoint.parseForBuild("http://127.0.0.1.example.com").isOffDeviceHttp)
    }

    @Test
    fun `endpoints parsed separately from the same url are equal`() {
        // The kanban events stream compares a captured endpoint with a freshly built one (#628).
        val a = ServerEndpoint.parse("http://192.168.1.57:9119", CleartextPolicy.ALLOW_WITH_WARNING)
        val b = ServerEndpoint.parse("http://192.168.1.57:9119/", CleartextPolicy.ALLOW_WITH_WARNING)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, ServerEndpoint.parse("http://192.168.1.58:9119", CleartextPolicy.ALLOW_WITH_WARNING))
    }

    @Test
    fun `parse accepts https with trailing slash normalization`() {
        val ep = ServerEndpoint.parse("https://example.com/hermes", CleartextPolicy.ALLOW_WITH_WARNING)
        assertEquals("https://example.com/hermes/", ep.baseUrl.toString())
        assertNull(ep.securityWarning)
    }

    @Test
    fun `parse accepts http with warning`() {
        val ep = ServerEndpoint.parse("http://127.0.0.1:9119/", CleartextPolicy.ALLOW_WITH_WARNING)
        assertEquals("http://127.0.0.1:9119/", ep.baseUrl.toString())
        assertEquals(ServerEndpoint.CLEARTEXT_WARNING, ep.securityWarning)
    }

    @Test
    fun `parse rejects non http scheme`() {
        assertThrows<IllegalArgumentException> {
            ServerEndpoint.parse("ftp://example.com/", CleartextPolicy.ALLOW_WITH_WARNING)
        }
    }

    @Test
    fun `parse rejects embedded credentials`() {
        assertThrows<IllegalArgumentException> {
            ServerEndpoint.parse("https://user:pass@example.com/", CleartextPolicy.ALLOW_WITH_WARNING)
        }
    }

    @Test
    fun `parse rejects query string`() {
        assertThrows<IllegalArgumentException> {
            ServerEndpoint.parse("https://example.com/?token=abc", CleartextPolicy.ALLOW_WITH_WARNING)
        }
    }

    @Test
    fun `parse rejects fragment`() {
        assertThrows<IllegalArgumentException> {
            ServerEndpoint.parse("https://example.com/#frag", CleartextPolicy.ALLOW_WITH_WARNING)
        }
    }

    @Test
    fun `webSocketUrl with custom path and extra params`() {
        val ep = ServerEndpoint.parse("https://example.com/hermes", CleartextPolicy.ALLOW_WITH_WARNING)
        val url =
            ep.webSocketUrl(
                path = "api/plugins/kanban/events",
                authParameter = "token",
                credential = "secret",
                extraParams = mapOf("since" to "0", "board" to "work"),
            )
        assertEquals("wss://example.com/hermes/api/plugins/kanban/events?token=secret&since=0&board=work", url)
    }

    @Test
    fun `webSocketUrl with custom path keeps http scheme as ws`() {
        val ep = ServerEndpoint.parse("http://127.0.0.1:9119/", CleartextPolicy.ALLOW_WITH_WARNING)
        val url = ep.webSocketUrl("api/plugins/kanban/events", "ticket", "t1", mapOf("board" to "default"))
        assertEquals("ws://127.0.0.1:9119/api/plugins/kanban/events?ticket=t1&board=default", url)
    }

    @Test
    fun `DENY policy rejects http`() {
        assertThrows<IllegalArgumentException> {
            ServerEndpoint.parse("http://127.0.0.1:9119/", CleartextPolicy.DENY)
        }
    }

    @Test
    fun `DENY policy accepts https`() {
        val ep = ServerEndpoint.parse("https://example.com/", CleartextPolicy.DENY)
        assertNull(ep.securityWarning)
    }

    @Test
    fun `resolve builds prefixed url and rejects path escape`() {
        val ep = ServerEndpoint.parse("https://example.com/hermes/", CleartextPolicy.ALLOW_WITH_WARNING)
        assertEquals("https://example.com/hermes/api/status", ep.resolve("api/status").toString())
        assertThrows<IllegalArgumentException> {
            ep.resolve("../etc/passwd")
        }
        assertThrows<IllegalArgumentException> {
            ep.resolve("  ")
        }
    }

    @Test
    fun `webSocketUrl converts https to wss and http to ws`() {
        val https = ServerEndpoint.parse("https://example.com/hermes/", CleartextPolicy.ALLOW_WITH_WARNING)
        assertEquals(
            "wss://example.com/hermes/api/ws?token=abc",
            https.webSocketUrl("token", "abc"),
        )
        val http = ServerEndpoint.parse("http://127.0.0.1:9119/", CleartextPolicy.ALLOW_WITH_WARNING)
        assertEquals(
            "ws://127.0.0.1:9119/api/ws?ticket=xyz",
            http.webSocketUrl("ticket", "xyz"),
        )
    }

    @Test
    fun `webSocketUrl rejects unsupported auth param`() {
        val ep = ServerEndpoint.parse("https://example.com/", CleartextPolicy.ALLOW_WITH_WARNING)
        assertThrows<IllegalArgumentException> {
            ep.webSocketUrl("cookie", "abc")
        }
    }

    @Test
    fun `relativeRequestPath strips proxy prefix`() {
        val ep = ServerEndpoint.parse("https://example.com/hermes/", CleartextPolicy.ALLOW_WITH_WARNING)
        val request = ep.resolve("api/status")
        assertEquals("/api/status", ep.relativeRequestPath(request))
    }

    @Test
    fun `relativeRequestPath passes through non matching origin`() {
        val ep = ServerEndpoint.parse("https://example.com/hermes/", CleartextPolicy.ALLOW_WITH_WARNING)
        val other = ServerEndpoint.parse("https://other.com/x/", CleartextPolicy.ALLOW_WITH_WARNING)
        val request = other.resolve("api/status")
        assertEquals("/x/api/status", ep.relativeRequestPath(request))
    }

    @Test
    fun `redactWebSocketUrlForLog strips query`() {
        assertEquals(
            "wss://example.com/hermes/api/ws",
            ServerEndpoint.redactWebSocketUrlForLog("wss://example.com/hermes/api/ws?token=secret"),
        )
        assertEquals(
            "ws://127.0.0.1:9119/api/ws",
            ServerEndpoint.redactWebSocketUrlForLog("ws://127.0.0.1:9119/api/ws?ticket=secret"),
        )
    }

    @Test
    fun `fromLegacy preserves http host and port`() {
        val ep = ServerEndpoint.fromLegacy("10.0.0.1", 8080)
        assertEquals("http://10.0.0.1:8080/", ep.baseUrl.toString())
    }

    @Test
    fun `DEFAULT_BASE_URL is https localhost 9119`() {
        assertEquals("https://127.0.0.1:9119/", ServerEndpoint.DEFAULT_BASE_URL)
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try {
            block()
            fail("Expected ${T::class.simpleName} but nothing was thrown")
        } catch (e: Throwable) {
            if (e !is T) throw e
        }
    }
}
