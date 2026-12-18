package com.m57.hermescontrol.data.local

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class MascotSelectionTest {
    @After
    fun cleanUp() = AgentDisplayName.resetForTest()

    @Test
    fun overridesFollowTheProfileAndStayOnTheirOwnGateway() {
        AgentDisplayName.setMascot("home", "work", 3)
        AgentDisplayName.setMascot("away", "work", 1)
        AgentDisplayName.set("home", "work", "Studio")
        assertEquals(3, AgentDisplayName.mascotVariant("home", "work"))

        AgentDisplayName.rename("home", "work", "design")
        assertEquals(0, AgentDisplayName.mascotVariant("home", "work"))
        assertEquals(3, AgentDisplayName.mascotVariant("home", "design"))
        assertEquals(1, AgentDisplayName.mascotVariant("away", "work"))
    }
}
