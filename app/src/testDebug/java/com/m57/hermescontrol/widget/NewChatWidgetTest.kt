package com.m57.hermescontrol.widget

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.supporter.SupporterAccess
import org.junit.Assert.assertEquals
import org.junit.Test

class NewChatWidgetTest {
    private val owner = DataScope("home", "http://gateway", "default", 7)
    private val research = NewChatWidgetChoice.forProfile(owner, "research")
    private val work = NewChatWidgetChoice.forProfile(owner, "work")
    private val ready = NewChatWidgetEnvironment(SupporterAccess.Granted, false, owner, emptyList())

    @Test
    fun `each binding resolves only its selected profile regardless of active profile`() {
        val moved = ready.copy(owner = owner.copy(activeProfileId = "unrelated"))
        assertEquals(NewChatWidgetAction.Start, moved.action(research, setOf("research", "work")))
        assertEquals(NewChatWidgetAction.Start, moved.action(work, setOf("research", "work")))
        assertEquals(NewChatWidgetAction.ChooseProfile, moved.action(work, setOf("research")))
    }

    @Test
    fun `never follow a changed connection or an edited endpoint`() {
        assertEquals(
            NewChatWidgetAction.UseOriginalConnection,
            ready.copy(owner = owner.copy(connectionProfileId = "away")).action(research),
        )
        assertEquals(
            NewChatWidgetAction.UseOriginalConnection,
            ready.copy(owner = owner.copy(baseUrl = "http://different")).action(research),
        )
    }

    @Test
    fun `only an authoritative roster can prove a profile is missing`() {
        assertEquals(NewChatWidgetAction.Start, ready.action(research))
        assertEquals(NewChatWidgetAction.ChooseProfile, ready.action(research, emptySet()))
        assertEquals(NewChatWidgetAction.ChooseProfile, ready.copy(hidden = listOf("research")).action(research))
        assertEquals(NewChatWidgetAction.ChooseProfile, ready.action(null))
    }

    @Test
    fun `privacy sign-in and entitlement have distinct recovery paths`() {
        assertEquals(NewChatWidgetAction.Locked, ready.copy(locked = true).action(research))
        assertEquals(NewChatWidgetAction.SignIn, ready.copy(owner = null).action(research))
        assertEquals(
            NewChatWidgetAction.SupporterRequired,
            ready.copy(access = SupporterAccess.NotOwned).action(research),
        )
        assertEquals(NewChatWidgetAction.Restore, ready.copy(access = SupporterAccess.RestoreRequired).action(research))
        assertEquals(NewChatWidgetAction.Restore, ready.copy(access = SupporterAccess.Unverified).action(research))
    }
}
