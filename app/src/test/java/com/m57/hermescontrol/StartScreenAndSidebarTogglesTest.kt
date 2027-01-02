package com.m57.hermescontrol

import com.m57.hermescontrol.data.config.DefaultStartScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Start-screen preference and hidden-sidebar-entry filtering — the parts of the
 * Settings → General / Sidebar toggles that decide what the app actually shows.
 */
class StartScreenAndSidebarTogglesTest {
    @Test
    fun `history start screen only applies once signed in`() {
        assertEquals(
            HistoryScreen,
            resolveStartScreen(hasToken = true, defaultStartScreen = DefaultStartScreen.HISTORY),
        )
        assertEquals(
            LandingScreen,
            resolveStartScreen(hasToken = false, defaultStartScreen = DefaultStartScreen.HISTORY),
        )
        assertEquals(
            ChatScreen,
            resolveStartScreen(hasToken = true, defaultStartScreen = DefaultStartScreen.CHAT),
        )
    }

    @Test
    fun `chat cannot be hidden from the sidebar`() {
        val hideable = ScreenRegistry.HIDEABLE_SIDEBAR_IDS
        assertFalse("chat" in hideable)
        assertTrue("kanban" in hideable)
        assertTrue("history" in hideable)
        // Only drawer entries are listed; non-sidebar destinations stay out.
        assertFalse("settings" in hideable)
        assertFalse("profiles" in hideable)

        // Corrupt persisted preferences containing "chat" must still keep Chat visible.
        val visible =
            ScreenRegistry
                .drawerScreens(
                    section = DrawerSection.CONVERSE,
                    hasToken = true,
                    locked = false,
                    hiddenIds = setOf("chat", "history"),
                ).map { it.id }
        assertTrue("chat" in visible)
        assertFalse("history" in visible)
    }

    @Test
    fun `hideable sidebar list drops locked-out screens when profile lock is active`() {
        val lockedIds = ScreenRegistry.hideableSidebarIds(locked = true)
        assertTrue("history" in lockedIds)
        assertFalse("chat" in lockedIds)
        assertFalse("kanban" in lockedIds)
        assertFalse("cron" in lockedIds)
        assertTrue(ScreenRegistry.hideableSidebarScreens(DrawerSection.AUTOMATE, locked = true).isEmpty())
    }

    @Test
    fun `screen ids are unique`() {
        val ids = ScreenRegistry.ALL_SCREENS.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `hidden entries drop out of their drawer section`() {
        val visible =
            ScreenRegistry.drawerScreens(
                section = DrawerSection.AUTOMATE,
                hasToken = true,
                locked = false,
                hiddenIds = setOf("kanban"),
            )
        val ids = visible.map { it.id }
        assertFalse("kanban" in ids)
        assertTrue("cron" in ids)

        // Hiding every entry empties the section instead of leaving a stub header.
        val all = ScreenRegistry.ALL_SCREENS.filter { it.drawerSection == DrawerSection.AUTOMATE }.map { it.id }
        assertTrue(
            ScreenRegistry
                .drawerScreens(
                    section = DrawerSection.AUTOMATE,
                    hasToken = true,
                    locked = false,
                    hiddenIds = all.toSet(),
                ).isEmpty(),
        )
    }

    @Test
    fun `plugins section is hideable while unlocked only`() {
        assertTrue(ScreenRegistry.PLUGINS_SECTION_ID in ScreenRegistry.HIDEABLE_SIDEBAR_IDS)
        assertFalse(ScreenRegistry.PLUGINS_SECTION_ID in ScreenRegistry.hideableSidebarIds(locked = true))
        assertTrue(ScreenRegistry.isPluginsSectionShown(true, true, false, emptySet()))
        assertFalse(ScreenRegistry.isPluginsSectionShown(true, true, false, setOf("plugins")))
        assertFalse(ScreenRegistry.isPluginsSectionShown(true, true, true, emptySet()))
        assertFalse(ScreenRegistry.isPluginsSectionShown(false, true, false, emptySet()))
    }

    @Test
    fun `signed-out and locked filters still apply alongside hidden entries`() {
        assertTrue(
            ScreenRegistry
                .drawerScreens(
                    section = DrawerSection.CONVERSE,
                    hasToken = false,
                    locked = false,
                    hiddenIds = emptySet(),
                ).isEmpty(),
        )
        // The profile lock keeps History but drops Bots, even with nothing hidden.
        val lockedConversation =
            ScreenRegistry
                .drawerScreens(
                    section = DrawerSection.CONVERSE,
                    hasToken = true,
                    locked = true,
                    hiddenIds = emptySet(),
                ).map { it.id }
        assertTrue("history" in lockedConversation)
        assertTrue(
            ScreenRegistry
                .drawerScreens(
                    section = DrawerSection.AUTOMATE,
                    hasToken = true,
                    locked = true,
                    hiddenIds = emptySet(),
                ).isEmpty(),
        )
    }
}
