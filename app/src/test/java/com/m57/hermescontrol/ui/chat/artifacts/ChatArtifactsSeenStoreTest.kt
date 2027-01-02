package com.m57.hermescontrol.ui.chat.artifacts

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ChatArtifactsSeenStoreTest {
    @Before
    fun setUp() {
        ChatArtifactsSeenStore.clearForTests()
    }

    @After
    fun tearDown() {
        ChatArtifactsSeenStore.clearForTests()
    }

    private fun linkArtifact(id: String) =
        SessionArtifact.Link(
            id = id,
            title = id,
            subtitle = "https://example.com/$id",
            messageId = "m1",
            timestamp = 1L,
            url = "https://example.com/$id",
        )

    @Test
    fun badgeCountsUnseenArtifactsClearsOnViewAndRebadgesNewOnes() {
        val key = ChatArtifactsSeenStore.sessionKey("scope", "s1")
        val initial = listOf(linkArtifact("link:1"), linkArtifact("link:2"))

        assertEquals(2, ChatArtifactsSeenStore.unseenCount(ChatArtifactsSeenStore.seenBySession.value, key, initial))

        ChatArtifactsSeenStore.markSeen(key, initial)
        assertEquals(0, ChatArtifactsSeenStore.unseenCount(ChatArtifactsSeenStore.seenBySession.value, key, initial))

        val withNew = initial + linkArtifact("link:3")
        assertEquals(1, ChatArtifactsSeenStore.unseenCount(ChatArtifactsSeenStore.seenBySession.value, key, withNew))
    }

    @Test
    fun seenStateIsIsolatedPerSession() {
        val s1 = ChatArtifactsSeenStore.sessionKey("scope", "s1")
        val s2 = ChatArtifactsSeenStore.sessionKey("scope", "s2")
        val shared = listOf(linkArtifact("link:1"))

        ChatArtifactsSeenStore.markSeen(s1, shared)

        assertEquals(0, ChatArtifactsSeenStore.unseenCount(ChatArtifactsSeenStore.seenBySession.value, s1, shared))
        assertEquals(1, ChatArtifactsSeenStore.unseenCount(ChatArtifactsSeenStore.seenBySession.value, s2, shared))
    }
}
