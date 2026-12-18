package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.model.CanonicalSessionInfo
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfileSessionSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneBotSnippetTest {
    @Test
    fun comparesGatewaySecondsWithLocalMillisecondsAndKeepsTheLatestText() {
        val profile =
            ProfileInfo(
                "work",
                last_session = ProfileSessionSummary("a", preview = "Old", last_active = 10.0),
                canonical_session = CanonicalSessionInfo("b", preview = "Latest", last_active = 12.5),
            )
        assertEquals(BotSnippet("Latest", 12500), profile.botSnippet(BotSnippet("Cached", 12000)))
        assertEquals(BotSnippet("New reply", 13000), profile.botSnippet(BotSnippet("New reply", 13000)))
    }

    @Test
    fun blankServerPreviewKeepsActivityTimeAndFallsBackToLocalText() {
        val profile =
            ProfileInfo("work", last_session = ProfileSessionSummary("a", preview = "  ", last_active = 42.0))
        assertEquals(BotSnippet("Cached", 42000), profile.botSnippet(BotSnippet("Cached", 41000)))
        assertNull(ProfileInfo("new").botSnippet())
    }
}
