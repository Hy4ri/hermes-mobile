package com.m57.hermescontrol.data.session

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.CanonicalSessionInfo
import com.m57.hermescontrol.data.model.ProfileInfo
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanonicalBotChatRegistryTest {
    @After
    fun tearDown() {
        CanonicalBotChatRegistry.clear()
    }

    @Test
    fun matchesCurrentResolvedAndEarlierIdsScopedByServerAndProfile() {
        val profile =
            ProfileInfo(
                name = "luna",
                canonical_session =
                    CanonicalSessionInfo(
                        id = "root-1",
                        resolved_id = "tip-2",
                        earlier_ids = listOf("old-compacted-0", "pre-reset-1"),
                    ),
            )
        val ownScope = DataScope("conn-a", "https://a.example", "luna")
        val otherProfileScope = DataScope("conn-a", "https://a.example", "default")
        val otherServerScope = DataScope("conn-b", "https://b.example", "luna")

        CanonicalBotChatRegistry.updateFromProfiles(ownScope, listOf(profile))

        assertTrue(CanonicalBotChatRegistry.isCanonicalBotChat(ownScope, "root-1"))
        assertTrue(CanonicalBotChatRegistry.isCanonicalBotChat(ownScope, "tip-2"))
        assertTrue(CanonicalBotChatRegistry.isCanonicalBotChat(ownScope, "old-compacted-0"))
        assertTrue(CanonicalBotChatRegistry.isCanonicalBotChat(ownScope, "pre-reset-1"))
        assertFalse(CanonicalBotChatRegistry.isCanonicalBotChat(ownScope, "unrelated-session"))
        assertFalse(CanonicalBotChatRegistry.isCanonicalBotChat(otherProfileScope, "old-compacted-0"))
        assertFalse(CanonicalBotChatRegistry.isCanonicalBotChat(otherServerScope, "old-compacted-0"))
    }
}
