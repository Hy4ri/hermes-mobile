package com.m57.hermescontrol.assistant.panel

import androidx.compose.foundation.text.input.TextFieldState
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.Skill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelPicksTest {
    @Test
    fun `the skill list holds only skills that are turned on and match`() {
        val skills =
            listOf(
                Skill("web-research", "Finds sources", enabled = true),
                Skill("Calendar", "Plans your week", enabled = true),
                Skill("calendar-old", null, enabled = false),
            )

        assertEquals(listOf("Calendar", "web-research"), skills.enabledMatching("").map { it.name })
        assertEquals(listOf("Calendar"), skills.enabledMatching(" CALENDAR ").map { it.name })
        assertEquals(listOf("web-research"), skills.enabledMatching("sources").map { it.name })
        assertTrue(skills.enabledMatching("nothing").isEmpty())
    }

    @Test
    fun `the plugin list holds only plugins that are installed, turned on and match`() {
        val plugins =
            listOf(
                PluginInfo(name = "browser", description = "Opens pages", runtimeStatus = "enabled"),
                PluginInfo(name = "Memory", description = "Keeps notes", runtimeStatus = "Enabled"),
                PluginInfo(name = "old-browser", description = "Retired", runtimeStatus = "disabled"),
                PluginInfo(name = "catalog-only", description = "Not installed", runtimeStatus = "inactive"),
                PluginInfo(name = "unknown", description = "No status"),
            )

        assertEquals(listOf("browser", "Memory"), plugins.enabledMatching("").map { it.name })
        assertEquals(listOf("Memory"), plugins.enabledMatching(" MEMORY ").map { it.name })
        assertEquals(listOf("browser"), plugins.enabledMatching("pages").map { it.name })
        assertTrue(plugins.enabledMatching("retired").isEmpty())
        assertTrue(plugins.enabledMatching("nothing").isEmpty())
    }

    @Test
    fun `picking a plugin keeps the typed text and adds the plugin once`() {
        val input = TextFieldState("sum this up")
        input.addSkillText("Use the browser plugin: ")
        input.addSkillText("Use the browser plugin: ")

        assertEquals("Use the browser plugin: sum this up", input.text.toString())
        assertEquals(input.text.length, input.selection.end)
    }

    @Test
    fun `picking a skill keeps the typed text and adds the skill once`() {
        val input = TextFieldState("sum this up")
        input.addSkillText("Use the web skill: ")
        input.addSkillText("Use the web skill: ")

        assertEquals("Use the web skill: sum this up", input.text.toString())
        assertEquals(input.text.length, input.selection.end)
    }

    @Test
    fun `the panel stays while its own camera or picker covers it`() {
        fun action(
            picking: Boolean,
            fullApp: Boolean = false,
        ) = panelStopAction(
            isChangingConfigurations = false,
            isScreenOn = true,
            isDeviceLocked = false,
            isAuthenticating = false,
            isMainResumed = fullApp,
            isPicking = picking,
        )

        assertEquals(PanelStopAction.KEEP, action(picking = true))
        assertEquals(PanelStopAction.CLOSE, action(picking = false))
        assertEquals(PanelStopAction.HAND_OVER, action(picking = true, fullApp = true))
    }
}
