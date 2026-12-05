package com.m57.hermescontrol.widget

import com.m57.hermescontrol.data.local.DataScope
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionActivityWidgetDataTest {
    @Test fun `complete live inventory counts only running sessions and distinguishes zero from unknown`() {
        assertEquals(
            1,
            count(
                """{"scope":"live","sessions":[{"session_id":"a","running":true},{"session_id":"b","running":false}]}""",
            ),
        )
        assertEquals(0, count("""{"scope":"live","sessions":[]}"""))
    }

    @Test fun `legacy stored or incomplete snapshots never imply zero`() {
        listOf(
            """{"sessions":[]}""",
            """{"scope":"stored","sessions":[]}""",
            """{"scope":"live"}""",
            """{"scope":"live","sessions":[{"session_id":"a"}]}""",
            """{"scope":"live","sessions":[{"session_id":"a","running":"true"}]}""",
            """{"scope":"live","sessions":[{"session_id":"a","running":true},{"session_id":"a","running":false}]}""",
            """{"scope":"live","next_cursor":"more","sessions":[]}""",
        ).forEach { assertNull(count(it)) }
        val capped = (1..SESSION_ACTIVITY_LIVE_LIMIT).joinToString(",") { """{"session_id":"$it","running":true}""" }
        assertNull(count("""{"scope":"live","sessions":[$capped]}"""))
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
        val snapshot = SessionActivitySnapshot(2, updatedAt = 5, elapsedAt = 10)
        assertFalse(snapshot.isStale(10))
        assertTrue(snapshot.isStale(10, refreshFailed = true))
        assertTrue(snapshot.isStale(10 + SESSION_ACTIVITY_REFRESH_MS))
    }

    private fun count(payload: String): Int? = runningSessionCount(Json.parseToJsonElement(payload))
}
