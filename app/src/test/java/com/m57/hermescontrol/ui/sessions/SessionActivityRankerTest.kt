package com.m57.hermescontrol.ui.sessions

import com.m57.hermescontrol.data.model.ActiveSessionItem
import com.m57.hermescontrol.data.model.SessionLiveStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionActivityRankerTest {
    @Test
    fun `rank orders waiting then working then failed then done and breaks ties by recency`() {
        val ranked =
            SessionActivityRanker.rank(
                liveStatuses =
                    mapOf(
                        "s-work-old" to SessionLiveStatus.WORKING,
                        "s-work-new" to SessionLiveStatus.WORKING,
                        "s-wait" to SessionLiveStatus.WAITING,
                        "s-clarify" to SessionLiveStatus.WAITING_CLARIFY,
                        "s-approve" to SessionLiveStatus.WAITING_APPROVAL,
                    ),
                attentionMarks =
                    mapOf(
                        "s-done" to SessionLiveStatus.DONE,
                        "s-fail" to SessionLiveStatus.FAILED,
                    ),
                meta =
                    mapOf(
                        "s-work-old" to ActiveSessionItem(sessionKey = "s-work-old", lastActive = 100.0),
                        "s-work-new" to ActiveSessionItem(sessionKey = "s-work-new", lastActive = 200.0),
                    ),
            )

        assertEquals(
            listOf("s-approve", "s-clarify", "s-wait", "s-work-new", "s-work-old", "s-fail", "s-done"),
            ranked.map { it.sessionId },
        )
    }

    @Test
    fun `live status overrides persisted attention mark for the same session`() {
        val ranked =
            SessionActivityRanker.rank(
                liveStatuses =
                    mapOf(
                        "s-live-work" to SessionLiveStatus.WORKING,
                        "s-live-wait" to SessionLiveStatus.WAITING_APPROVAL,
                    ),
                attentionMarks =
                    mapOf(
                        "s-live-work" to SessionLiveStatus.DONE,
                        "s-live-wait" to SessionLiveStatus.FAILED,
                        "s-done" to SessionLiveStatus.DONE,
                    ),
            )

        assertEquals(
            listOf(
                "s-live-wait" to SessionLiveStatus.WAITING_APPROVAL,
                "s-live-work" to SessionLiveStatus.WORKING,
                "s-done" to SessionLiveStatus.DONE,
            ),
            ranked.map { it.sessionId to it.status },
        )
    }

    @Test
    fun `title resolves live snapshot title then cached history title then null`() {
        val ranked =
            SessionActivityRanker.rank(
                liveStatuses =
                    mapOf(
                        "s-live-title" to SessionLiveStatus.WORKING,
                        "s-blank-live" to SessionLiveStatus.WORKING,
                        "s-no-title" to SessionLiveStatus.WORKING,
                    ),
                attentionMarks = emptyMap(),
                meta =
                    mapOf(
                        "s-live-title" to ActiveSessionItem(sessionKey = "s-live-title", title = "  Deploy gateway  "),
                        "s-blank-live" to ActiveSessionItem(sessionKey = "s-blank-live", title = "   "),
                    ),
                cachedTitles =
                    mapOf(
                        "s-live-title" to "Stale cached title",
                        "s-blank-live" to "Cached History Title",
                        "s-no-title" to "   ",
                    ),
            )

        val byId = ranked.associateBy { it.sessionId }
        assertEquals("Deploy gateway", byId["s-live-title"]?.title)
        assertEquals("Cached History Title", byId["s-blank-live"]?.title)
        assertNull(byId["s-no-title"]?.title)
    }

    @Test
    fun `slice caps visible rows and computes overflow count`() {
        val items =
            (1..7).map { i ->
                SessionActivityItem(
                    sessionId = "s-$i",
                    title = "Session $i",
                    status = SessionLiveStatus.WORKING,
                )
            }

        val capped = SessionActivityRanker.slice(items, limit = 5)
        assertEquals(5, capped.visible.size)
        assertEquals(2, capped.overflowCount)
        assertEquals(7, capped.totalCount)

        val uncapped = SessionActivityRanker.slice(items.take(3), limit = 5)
        assertEquals(3, uncapped.visible.size)
        assertEquals(0, uncapped.overflowCount)
        assertEquals(3, uncapped.totalCount)
    }

    @Test
    fun `mostUrgentStatus prioritizes waiting over failed over working over done`() {
        val done = SessionActivityItem("s1", "Done", SessionLiveStatus.DONE)
        val working = SessionActivityItem("s2", "Work", SessionLiveStatus.WORKING)
        val failed = SessionActivityItem("s3", "Fail", SessionLiveStatus.FAILED)
        val waiting = SessionActivityItem("s4", "Wait", SessionLiveStatus.WAITING_CLARIFY)

        assertNull(SessionActivityRanker.mostUrgentStatus(emptyList()))
        assertEquals(SessionLiveStatus.DONE, SessionActivityRanker.mostUrgentStatus(listOf(done)))
        assertEquals(SessionLiveStatus.WORKING, SessionActivityRanker.mostUrgentStatus(listOf(done, working)))
        assertEquals(SessionLiveStatus.FAILED, SessionActivityRanker.mostUrgentStatus(listOf(working, failed, done)))
        assertEquals(
            SessionLiveStatus.WAITING_CLARIFY,
            SessionActivityRanker.mostUrgentStatus(listOf(working, failed, waiting, done)),
        )
    }
}
