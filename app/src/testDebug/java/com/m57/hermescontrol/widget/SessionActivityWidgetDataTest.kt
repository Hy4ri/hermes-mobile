package com.m57.hermescontrol.widget

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.buildFakePersistentCookieJar
import com.m57.hermescontrol.data.remote.mockSystemServerTrust
import com.m57.hermescontrol.data.remote.unmockSystemServerTrust
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SessionActivityWidgetDataTest {
    @Before
    fun setUp() {
        mockSystemServerTrust()
        // OkHttpProvider.base resolves the shared jar lazily; the app initializes it at startup.
        CookieManager.setJarForTest(buildFakePersistentCookieJar())
    }

    @After
    fun tearDown() {
        CookieManager.resetForTest()
        unmockSystemServerTrust()
    }

    @Test fun `complete counts distinguish zero from unknown`() {
        val complete = requireNotNull(parse(completePayload))
        assertEquals(2, complete.running)
        assertEquals(3, complete.waiting)
        assertEquals(SessionActivityToday(0, 1), complete.today)
        val incomplete = requireNotNull(parse(completePayload.replace("""{"finished":0,"failed":1}""", "null")))
        assertEquals(2, incomplete.running)
        assertNull(incomplete.today)
    }

    @Test fun `unsupported or incomplete contracts never imply zero`() {
        listOf(
            """{"scope":"live","sessions":[]}""",
            completePayload.replace("canonical_admissions_v1", "canonical_admissions_v2"),
            completePayload.replace(""""running":2,""", ""),
            completePayload.replace(""""waiting":3""", """"waiting":"3""""),
            completePayload.replace(""""waiting":3""", """"waiting":-1"""),
            completePayload.replace(""""finished":0,""", ""),
            completePayload.replace(""""failed":1""", """"failed":null"""),
            completePayload.replace(""","today":{"finished":0,"failed":1}""", ""),
            completePayload.replace("172800", "172801"),
            completePayload.replace("172798", "172800"),
        ).forEach { assertNull(parse(it)) }
    }

    @Test fun `profile choice stays on the original server and hidden profiles are not eligible`() {
        val owner = DataScope("one", "https://hermes.example/", "default", 1)
        val choice = SessionActivityChoice.forProfile(owner, "research")
        assertTrue(choice.matches(owner.copy(activeProfileId = "other"), emptyList()))
        assertFalse(choice.matches(owner.copy(connectionProfileId = "two"), emptyList()))
        assertFalse(choice.matches(owner.copy(baseUrl = "https://elsewhere.example/"), emptyList()))
        assertFalse(choice.matches(owner, listOf("research")))
    }

    @Test fun `refresh failure or elapsed freshness window marks last snapshot as stale`() {
        val snapshot = SessionActivitySnapshot(requireNotNull(parse(completePayload)), requestedAt = 5, elapsedAt = 10)
        assertFalse(snapshot.isStale(10))
        assertTrue(snapshot.isStale(10, refreshFailed = true))
        assertTrue(snapshot.isStale(10 + SESSION_ACTIVITY_REFRESH_MS))
    }

    @Test fun `offline counts stop displaying at UTC midnight even if wall clock moved backward`() {
        val payload = requireNotNull(parse(completePayload)) // Gateway sampled in the penultimate UTC second.
        val snapshot = SessionActivitySnapshot(payload, requestedAt = 100, elapsedAt = 400)
        val midnight = payload.dayEnd * 1_000
        assertEquals(1_100L, snapshot.todayExpiry(midnight - 9_000, elapsedNow = 1_099))
        assertNull(snapshot.todayExpiry(midnight - 9_000, elapsedNow = 1_100))
        assertNull(snapshot.todayExpiry(midnight, elapsedNow = 450))
        assertFalse(snapshot.isStale(1_100)) // Now and Today have separate lifetimes.
    }

    @Test fun `a response received after midnight does not present its counts as today`() {
        val payload = requireNotNull(parse(completePayload))
        val snapshot = SessionActivitySnapshot(payload, requestedAt = 100, elapsedAt = 1_101)
        assertNull(snapshot.todayExpiry(payload.dayEnd * 1_000 - 5_000, elapsedNow = 1_101))
    }

    @Test fun `widget can read the configured profile by HTTP without opening a socket upgrade`() =
        runTest {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(completePayload))
                val owner = DataScope("one", server.url("/").toString(), "active-in-app", 1)
                val service =
                    ApiClient.createScopedService(
                        owner,
                        "widget-token",
                        emptyList(),
                        requestTimeoutMs = 5_000,
                    )

                val response = service.getSessionActivity("widget-profile")
                assertTrue(response.isSuccessful)
                assertEquals(3, parseSessionActivity(requireNotNull(response.body()))?.waiting)
                val request = server.takeRequest()
                assertEquals("GET", request.method)
                assertEquals("/api/sessions/activity?profile=widget-profile", request.path)
                assertEquals("Bearer widget-token", request.getHeader("Authorization"))
                assertNull(request.getHeader("Upgrade"))
                assertEquals(1, server.requestCount)
            }
        }

    private fun parse(payload: String): SessionActivityPayload? = parseSessionActivity(Json.parseToJsonElement(payload))

    private companion object {
        val completePayload =
            """{"coverage":"canonical_admissions_v1","sampled_at":172798,"day_start":86400,"day_end":172800,""" +
                """"now":{"running":2,"waiting":3},"today":{"finished":0,"failed":1}}"""
    }
}
