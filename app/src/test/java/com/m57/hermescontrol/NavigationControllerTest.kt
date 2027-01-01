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
        NavigationController.rootScreen = ChatScreen
        NavigationController.consumePendingSessionId()
        NavigationController.consumePendingNewChatNavigation()
        NavigationController.consumeChatReturnScreen()
    }

    @After
    fun tearDown() {
        NavigationController.backStack = null
        NavigationController.rootScreen = ChatScreen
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

    // ── Primary-screen behaviour: resets stack to [ChatScreen, Target] ───────

    // ── Subscreen behaviour: appends to stack ───────────────────────────────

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
    fun `cold panel draft supersedes a tile without starting a new chat or selecting a saved session`() {
        NavigationController.queueNewChatFromTile()
        NavigationController.openPanelDraft(null)
        assertNull(NavigationController.pendingNewChatNavigation)
        val request = requireNotNull(NavigationController.consumePendingChatNavigation())
        assertNull(request.sessionId)
        assertNull(NavigationController.consumePendingChatNavigation())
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

        // User opens the drawer and picks Capabilities instead of pressing back.
        NavigationController.navigateTo(CapabilitiesScreen)

        assertNull("explicit navigation must invalidate the return", NavigationController.consumeChatReturnScreen())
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

    // ── goBack: pops stack, preserves chat root ───────────────────────────

    // ── primaryScreens ────────────────────────────────────────────────────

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

    // ── History start screen: History is root, Chat stacks above it ───────

    @Test
    fun `history root keeps history underneath chat and never falls back to chat`() {
        val stack = NavBackStack<NavKey>(HistoryScreen)
        NavigationController.backStack = stack
        NavigationController.rootScreen = HistoryScreen

        // Opening a session from root History stacks Chat on top without arming chatReturnScreen.
        NavigationController.openChatSession("stored-session")
        assertEquals(listOf(HistoryScreen, ChatScreen), stack.toList())
        assertNull(NavigationController.chatReturnScreen)

        // System Back pops cleanly back to root History instead of pushing Chat underneath.
        NavigationController.goBack()
        assertEquals(listOf(HistoryScreen), stack.toList())

        // A fallback goBack on root History stays on History rather than jumping to Chat.
        NavigationController.goBack()
        assertEquals(listOf(HistoryScreen), stack.toList())

        // Navigating back to History from another primary screen collapses to root History.
        NavigationController.navigateTo(SettingsScreen)
        assertEquals(listOf(HistoryScreen, SettingsScreen), stack.toList())
        NavigationController.navigateTo(HistoryScreen)
        assertEquals(listOf(HistoryScreen), stack.toList())
    }

    @Test
    fun `history root still returns to bots when a chat was opened from bots`() {
        val stack = NavBackStack<NavKey>(HistoryScreen, BotsScreen)
        NavigationController.backStack = stack
        NavigationController.rootScreen = HistoryScreen

        NavigationController.openChatSession("bot-session")
        assertEquals(listOf(HistoryScreen, ChatScreen), stack.toList())
        assertEquals(BotsScreen, NavigationController.chatReturnScreen)

        NavigationController.goBack()
        assertEquals(listOf(HistoryScreen, BotsScreen), stack.toList())
        assertNull(NavigationController.chatReturnScreen)

        NavigationController.goBack()
        assertEquals(listOf(HistoryScreen), stack.toList())
    }
}
