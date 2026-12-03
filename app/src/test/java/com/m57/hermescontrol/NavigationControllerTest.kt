package com.m57.hermescontrol

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [NavigationController] — the central navigation guard that
 * prevents duplicate screen entries on the back stack and enforces
 * swipe-back-to-chat hierarchy.
 */
class NavigationControllerTest {
    @Before
    fun setUp() {
        // Start fresh — no pinned back stack from a previous test
        NavigationController.backStack = null
        NavigationController.consumePendingSessionId()
        NavigationController.consumePendingNewChatNavigation()
        NavigationController.consumeChatReturnScreen()
    }

    @After
    fun tearDown() {
        NavigationController.backStack = null
        NavigationController.consumePendingSessionId()
        NavigationController.consumePendingNewChatNavigation()
        NavigationController.consumeChatReturnScreen()
    }

    @Test
    fun `first launch can manage certificates and return to landing without a connection`() {
        val stack = NavBackStack<NavKey>(LandingScreen)
        NavigationController.backStack = stack
        NavigationController.navigateTo(ConnectionsScreen)
        NavigationController.navigateTo(ClientCertificatesScreen)
        NavigationController.navigateTo(ClientCertificatesScreen)
        assertEquals(listOf(LandingScreen, ConnectionsScreen, ClientCertificatesScreen), stack.toList())
        NavigationController.goBack()
        assertEquals(ConnectionsScreen, stack.last())
        NavigationController.goBack()
        assertEquals(listOf(LandingScreen), stack.toList())
    }

    // ── Dedup guard: navigateTo with same key ──────────────────────────────

    @Test
    fun `navigateTo with null backStack does nothing`() {
        NavigationController.backStack = null
        NavigationController.navigateTo(ChatScreen)
        assertNull("backStack should remain null when not initialised", NavigationController.backStack)
    }

    @Test
    fun `navigateTo on same primary screen is a no-op`() {
        val backStack = NavBackStack<NavKey>(ChatScreen, SkillsScreen)
        NavigationController.backStack = backStack
        val sizeBefore = backStack.size

        NavigationController.navigateTo(SkillsScreen)

        assertEquals("stack size should not change when navigating to the same screen", sizeBefore, backStack.size)
        assertEquals("top of stack should still be SkillsScreen", SkillsScreen, backStack.lastOrNull())
    }

    @Test
    fun `navigateTo on same subscreen is a no-op`() {
        val backStack = NavBackStack<NavKey>(ChatScreen, SettingsScreen, SettingsAppearance)
        NavigationController.backStack = backStack

        NavigationController.navigateTo(SettingsAppearance)

        assertEquals(3, backStack.size)
        assertEquals(SettingsAppearance, backStack.lastOrNull())
    }

    // ── Primary-screen behaviour: resets stack to [ChatScreen, Target] ───────

    @Test
    fun `navigateTo on a different primary screen resets stack with ChatScreen as root`() {
        val backStack = NavBackStack<NavKey>(ChatScreen)
        NavigationController.backStack = backStack

        NavigationController.navigateTo(SkillsScreen)
        assertEquals(2, backStack.size)
        assertEquals(ChatScreen, backStack.firstOrNull())
        assertEquals(SkillsScreen, backStack.lastOrNull())

        // Now navigate to another primary screen (e.g. ProfilesScreen)
        NavigationController.navigateTo(ProfilesScreen)
        assertEquals("primary screen navigation should reset stack to [ChatScreen, target]", 2, backStack.size)
        assertEquals(ChatScreen, backStack.firstOrNull())
        assertEquals(ProfilesScreen, backStack.lastOrNull())
    }

    @Test
    fun `navigateTo ChatScreen clears stack to single ChatScreen root`() {
        val backStack = NavBackStack<NavKey>(ChatScreen, ProfilesScreen)
        NavigationController.backStack = backStack

        NavigationController.navigateTo(ChatScreen)

        assertEquals("chat navigation should result in single root entry", 1, backStack.size)
        assertEquals(ChatScreen, backStack.lastOrNull())
    }

    // ── Subscreen behaviour: appends to stack ───────────────────────────────

    @Test
    fun `navigateTo on a subscreen appends to the current stack`() {
        val backStack = NavBackStack<NavKey>(ChatScreen, SettingsScreen)
        NavigationController.backStack = backStack

        NavigationController.navigateTo(SettingsAppearance)
        assertEquals(3, backStack.size)
        assertEquals(SettingsAppearance, backStack.lastOrNull())

        NavigationController.navigateTo(SettingsAbout)
        assertEquals(4, backStack.size)
        assertEquals(SettingsAbout, backStack.lastOrNull())
    }

    @Test
    fun `openChatSession navigates once and exposes a consumable session id`() {
        val backStack = NavBackStack<NavKey>(HistoryScreen)
        NavigationController.backStack = backStack

        NavigationController.openChatSession("stored-session")

        assertEquals(ChatScreen, backStack.lastOrNull())
        assertEquals("stored-session", NavigationController.consumePendingSessionId())
        assertNull(NavigationController.consumePendingSessionId())
    }

    @Test
    fun `openNewChat navigates to chat and exposes a consumable request`() {
        val backStack = NavBackStack<NavKey>(HistoryScreen)
        NavigationController.backStack = backStack

        NavigationController.openNewChat()

        assertEquals(ChatScreen, backStack.lastOrNull())
        assertNotNull(NavigationController.consumePendingNewChatNavigation())
        assertNull(NavigationController.consumePendingNewChatNavigation())
    }

    @Test
    fun `openChatSession ignores blank ids`() {
        val backStack = NavBackStack<NavKey>(HistoryScreen)
        NavigationController.backStack = backStack

        NavigationController.openChatSession("   ")

        assertEquals(HistoryScreen, backStack.lastOrNull())
        assertNull(NavigationController.consumePendingSessionId())
    }

    @Test
    fun `tile request waits through login without navigating around authentication`() {
        val stack = NavBackStack<NavKey>(LandingScreen, AuthLoginScreen)
        NavigationController.backStack = stack
        NavigationController.queueNewChatFromTile()
        assertEquals(listOf(LandingScreen, AuthLoginScreen), stack.toList())
        assertTrue(NavigationController.pendingNewChatNavigation?.fromTile == true)
        NavigationController.resetTo(ChatScreen)
        assertTrue(NavigationController.consumePendingNewChatNavigation()?.fromTile == true)
        assertNull(NavigationController.consumePendingNewChatNavigation())
    }

    @Test
    fun `repeated tile taps coalesce until consumed and cancellation leaves the stack alone`() {
        val stack = NavBackStack<NavKey>(ChatScreen, SettingsScreen)
        NavigationController.backStack = stack
        NavigationController.queueNewChatFromTile()
        val first = NavigationController.pendingNewChatNavigation
        NavigationController.queueNewChatFromTile()
        assertEquals(first, NavigationController.pendingNewChatNavigation)
        NavigationController.consumePendingNewChatNavigation()
        assertEquals(listOf(ChatScreen, SettingsScreen), stack.toList())
        NavigationController.queueNewChatFromTile()
        assertTrue(first?.requestId != NavigationController.pendingNewChatNavigation?.requestId)
    }

    @Test
    fun `cold tile request survives missing navigation and supersedes an old session link`() {
        NavigationController.openChatSessionFromNotification("old-session")
        NavigationController.queueNewChatFromTile()
        assertNull(NavigationController.pendingChatNavigation)
        assertTrue(NavigationController.pendingNewChatNavigation?.fromTile == true)
        NavigationController.backStack = NavBackStack<NavKey>(ChatScreen)
        assertNotNull(NavigationController.consumePendingNewChatNavigation())
    }

    @Test
    fun `notification chat request asks for bottom even when chat is already active`() {
        val backStack = NavBackStack<NavKey>(ChatScreen)
        NavigationController.backStack = backStack

        NavigationController.openChatSessionFromNotification("stored-session")
        val first = NavigationController.consumePendingChatNavigation()
        NavigationController.openChatSessionFromNotification("stored-session")
        val second = NavigationController.consumePendingChatNavigation()

        assertEquals(1, backStack.size)
        assertEquals("stored-session", first?.sessionId)
        assertTrue(first?.scrollToBottom == true)
        assertTrue(second?.scrollToBottom == true)
        assertTrue("repeated taps must be distinct events", first?.requestId != second?.requestId)
    }

    @Test
    fun `history chat request does not force bottom`() {
        NavigationController.backStack = NavBackStack<NavKey>(HistoryScreen)

        NavigationController.openChatSession("stored-session")

        assertFalse(NavigationController.consumePendingChatNavigation()?.scrollToBottom == true)
    }

    // ── Chat return screen: back from a list-opened chat returns to that list ──

    @Test
    fun `openChatSession from a list arms the list as the return screen`() {
        NavigationController.backStack = NavBackStack<NavKey>(HistoryScreen)

        NavigationController.openChatSession("stored-session")

        assertEquals(ChatScreen, NavigationController.backStack?.lastOrNull())
        assertEquals(HistoryScreen, NavigationController.chatReturnScreen)
        assertEquals(HistoryScreen, NavigationController.consumeChatReturnScreen())
        assertNull("consume must disarm", NavigationController.consumeChatReturnScreen())
    }

    @Test
    fun `openChatSession from Bots arms Bots`() {
        NavigationController.backStack = NavBackStack<NavKey>(BotsScreen)

        NavigationController.openChatSession("bot-session")

        assertEquals(BotsScreen, NavigationController.consumeChatReturnScreen())
    }

    @Test
    fun `openChatSession from chat arms nothing`() {
        NavigationController.backStack = NavBackStack<NavKey>(ChatScreen)

        NavigationController.openChatSession("stored-session")

        assertNull(NavigationController.consumeChatReturnScreen())
    }

    @Test
    fun `notification open never arms a return screen`() {
        NavigationController.backStack = NavBackStack<NavKey>(HistoryScreen)

        NavigationController.openChatSessionFromNotification("stored-session")

        assertEquals(ChatScreen, NavigationController.backStack?.lastOrNull())
        assertNull(NavigationController.consumeChatReturnScreen())
    }

    @Test
    fun `drawer navigation disarms a stale return screen`() {
        NavigationController.backStack = NavBackStack<NavKey>(HistoryScreen)
        NavigationController.openChatSession("stored-session")
        assertEquals(HistoryScreen, NavigationController.chatReturnScreen)

        // User opens the drawer and picks Skills instead of pressing back.
        NavigationController.navigateTo(SkillsScreen)

        assertNull("explicit navigation must invalidate the return", NavigationController.consumeChatReturnScreen())
    }

    @Test
    fun `re-tapping chat in the drawer also disarms the return`() {
        NavigationController.backStack = NavBackStack<NavKey>(HistoryScreen)
        NavigationController.openChatSession("stored-session")
        assertEquals(HistoryScreen, NavigationController.chatReturnScreen)

        // Same-screen dedup would skip the body — the clear must still run.
        NavigationController.navigateTo(ChatScreen)

        assertNull(NavigationController.consumeChatReturnScreen())
    }

    @Test
    fun `openNewChat does not arm a return screen`() {
        NavigationController.backStack = NavBackStack<NavKey>(HistoryScreen)

        NavigationController.openNewChat()

        assertNull(NavigationController.consumeChatReturnScreen())
    }

    @Test
    fun `resetTo disarms the return screen`() {
        NavigationController.backStack = NavBackStack<NavKey>(HistoryScreen)
        NavigationController.openChatSession("stored-session")
        assertEquals(HistoryScreen, NavigationController.chatReturnScreen)

        NavigationController.resetTo(ChatScreen)

        assertNull(NavigationController.consumeChatReturnScreen())
    }

    // ── resetTo: atomic clear + navigate ──────────────────────────────────

    @Test
    fun `resetTo clears the stack and sets the target screen`() {
        val backStack = NavBackStack<NavKey>(ChatScreen, ProfilesScreen, KeysScreen)
        NavigationController.backStack = backStack

        NavigationController.resetTo(SettingsScreen)

        assertEquals(1, backStack.size)
        assertEquals(SettingsScreen, backStack.lastOrNull())
    }

    @Test
    fun `resetTo with null backStack does nothing`() {
        NavigationController.backStack = null
        NavigationController.resetTo(ChatScreen)

        assertNull(NavigationController.backStack)
    }

    // ── goBack: pops stack, preserves chat root ───────────────────────────

    @Test
    fun `goBack removes the top screen when stack has more than one`() {
        val backStack = NavBackStack<NavKey>(ChatScreen, SettingsScreen, SettingsAppearance)
        NavigationController.backStack = backStack

        NavigationController.goBack()

        assertEquals(2, backStack.size)
        assertEquals(SettingsScreen, backStack.lastOrNull())

        NavigationController.goBack()

        assertEquals(1, backStack.size)
        assertEquals(ChatScreen, backStack.lastOrNull())
    }

    @Test
    fun `goBack on root ChatScreen keeps ChatScreen`() {
        val backStack = NavBackStack<NavKey>(ChatScreen)
        NavigationController.backStack = backStack

        NavigationController.goBack()

        assertEquals(1, backStack.size)
        assertEquals(ChatScreen, backStack.lastOrNull())
    }

    @Test
    fun `goBack falls back to default screen when non-root stack has one item`() {
        val backStack = NavBackStack<NavKey>(ProfilesScreen)
        NavigationController.backStack = backStack

        NavigationController.goBack()

        assertEquals(1, backStack.size)
        assertEquals("default fallback should be ChatScreen", ChatScreen, backStack.lastOrNull())
    }

    @Test
    fun `goBack with custom fallback uses the given screen`() {
        val backStack = NavBackStack<NavKey>(ProfilesScreen)
        NavigationController.backStack = backStack

        NavigationController.goBack(fallback = SkillsScreen)

        assertEquals(1, backStack.size)
        assertEquals(SkillsScreen, backStack.lastOrNull())
    }

    @Test
    fun `goBack with null backStack does nothing`() {
        NavigationController.backStack = null
        NavigationController.goBack()

        assertNull(NavigationController.backStack)
    }

    // ── primaryScreens ────────────────────────────────────────────────────

    @Test
    fun `isPrimaryScreen returns true for all drawer screens`() {
        assertTrue("ChatScreen should be primary", NavigationController.isPrimaryScreen(ChatScreen))
        assertTrue("SkillsScreen should be primary", NavigationController.isPrimaryScreen(SkillsScreen))
        assertTrue("CronJobsScreen should be primary", NavigationController.isPrimaryScreen(CronJobsScreen))
        assertTrue("SystemScreen should be primary", NavigationController.isPrimaryScreen(SystemScreen))
        assertTrue("SettingsScreen should be primary", NavigationController.isPrimaryScreen(SettingsScreen))
        assertTrue("ProfilesScreen should be primary", NavigationController.isPrimaryScreen(ProfilesScreen))
        assertTrue("LogsScreen should be primary", NavigationController.isPrimaryScreen(LogsScreen))
        assertTrue("ConfigScreen should be primary", NavigationController.isPrimaryScreen(ConfigScreen))
        assertTrue("BotsScreen should be primary", NavigationController.isPrimaryScreen(BotsScreen))
        assertTrue("HistoryScreen should be primary", NavigationController.isPrimaryScreen(HistoryScreen))
    }

    @Test
    fun `isPrimaryScreen returns false for subscreen detail keys`() {
        assertFalse(
            "SettingsAppearance should NOT be primary",
            NavigationController.isPrimaryScreen(SettingsAppearance),
        )
        assertFalse(
            "SettingsConnection should NOT be primary",
            NavigationController.isPrimaryScreen(SettingsConnection),
        )
        assertFalse("SettingsLanguage should NOT be primary", NavigationController.isPrimaryScreen(SettingsLanguage))
        assertFalse("SettingsChat should NOT be primary", NavigationController.isPrimaryScreen(SettingsChat))
        assertFalse("SettingsBehavior should NOT be primary", NavigationController.isPrimaryScreen(SettingsBehavior))
        assertFalse(
            "SettingsNotifications should NOT be primary",
            NavigationController.isPrimaryScreen(SettingsNotifications),
        )
        assertFalse("SettingsSecurity should NOT be primary", NavigationController.isPrimaryScreen(SettingsSecurity))
        assertFalse("SettingsAbout should NOT be primary", NavigationController.isPrimaryScreen(SettingsAbout))
        assertFalse(
            "ToolsetDetailKey should NOT be primary",
            NavigationController.isPrimaryScreen(ToolsetDetailKey("tool")),
        )
        assertFalse(
            "MemoryProviderDetailKey should NOT be primary",
            NavigationController.isPrimaryScreen(MemoryProviderDetailKey("mem")),
        )
        assertFalse("GroupChatKey should NOT be primary", NavigationController.isPrimaryScreen(GroupChatKey("room")))
        assertFalse("AuthLoginScreen should NOT be primary", NavigationController.isPrimaryScreen(AuthLoginScreen))
    }

    @Test
    fun `kanban notification deep link queues a valid task and rejects forged ids`() {
        NavigationController.consumePendingKanbanNavigation()
        NavigationController.openKanbanTaskFromNotification("../evil", "t_1234abcd")
        assertNull(NavigationController.pendingKanbanNavigation)
        NavigationController.openKanbanTaskFromNotification("default", "nope")
        assertNull(NavigationController.pendingKanbanNavigation)

        NavigationController.openKanbanTaskFromNotification("default", "t_1234abcd")
        assertEquals(PendingKanbanNavigation("default", "t_1234abcd"), NavigationController.pendingKanbanNavigation)
        NavigationController.consumePendingKanbanNavigation()
        assertNull(NavigationController.pendingKanbanNavigation)
    }
}
