package com.m57.hermescontrol

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.profilelock.ProfileLock

data class PendingChatNavigation(
    // Null opens the current shared draft without selecting or creating a session.
    val sessionId: String?,
    val scrollToBottom: Boolean,
    val requestId: Long,
    val scope: DataScope? = null,
    val readOnly: Boolean = false,
)

data class PendingKanbanNavigation(
    val boardSlug: String,
    val taskId: String,
)

data class PendingNewChatNavigation(
    val requestId: Long,
    // Project to start the chat in; null keeps the default workspace.
    val project: ProjectInfo? = null,
    val fromTile: Boolean = false,
    val scope: DataScope? = null,
    internal val canStart: () -> Boolean = { true },
) {
    val protectsDraft: Boolean get() = fromTile || scope != null
}

/**
 * Central navigation controller with deduplication guard.
 *
 * Top-level primary screens (drawer items) clear the back stack and become the new
 * root — this matches navigation drawer patterns where switching top-level sections
 * resets the stack.
 *
 * B7 (Jun 18 2026): Never call `backStack.add()` directly from UI callbacks.
 * Always route through [navigateTo] to prevent stacking duplicate screen
 * entries that compete for touch events.
 */
object NavigationController {
    var backStack: NavBackStack<NavKey>? = null

    /**
     * The [NavKey] the current [backStack] was built for. MainNavigation restores the
     * stack across activity recreation (rotation, locale/theme recreate) while this
     * still matches the resolved start screen; an auth flip changes it, so login/logout
     * and a cold start begin from a clean stack.
     */
    var backStackStartScreen: NavKey? = null

    /**
     * Signed-in root destination for this app session (Chat by default, or History
     * when selected in Settings > General > Start screen). Primary screens stack on
     * top of this root so system Back returns here before double-back exits.
     */
    var rootScreen: NavKey = ChatScreen
    var pendingChatNavigation: PendingChatNavigation? by mutableStateOf(null)
        private set
    var pendingNewChatNavigation: PendingNewChatNavigation? by mutableStateOf(null)
        private set
    var pendingKanbanNavigation: PendingKanbanNavigation? by mutableStateOf(null)
        private set
    internal var pendingCronNotification: Boolean by mutableStateOf(false)
        private set
    internal var pendingPetCreateNotification: Boolean by mutableStateOf(false)
        private set
    internal var pendingPetCreatePrompt: String? by mutableStateOf(null)
        private set

    /**
     * The list screen a chat was opened from (History, Bots). Back out of that
     * chat returns here instead of exiting the app (Telegram chat-list parity).
     * Consumed by MainNavigation's root-chat back handler; cleared by any other
     * navigation so a stale target can never hijack a later back press.
     */
    var chatReturnScreen: NavKey? by mutableStateOf(null)
        private set

    val pendingSessionId: String? get() = pendingChatNavigation?.sessionId

    private var nextChatNavigationRequestId = 0L
    private var nextNewChatNavigationRequestId = 0L

    /**
     * Top-level primary screens (all drawer-accessible screens).
     * Navigating to any of these clears the stack to `[ChatScreen, key]` (or `[ChatScreen]` for Chat),
     * ensuring swiping back returns to ChatScreen.
     */
    fun isPrimaryScreen(key: NavKey): Boolean = key == ChatScreen || ScreenRegistry.ALL_SCREENS.any { it.key == key }

    /** Returns the armed return screen and disarms it. */
    fun consumeChatReturnScreen(): NavKey? = chatReturnScreen.also { chatReturnScreen = null }

    fun navigateTo(key: NavKey) {
        val stack = backStack ?: return
        // #1643: protected destinations are unreachable while a profile lock is on, from any entry point.
        if (!ProfileLock.allows(key)) return

        // Any explicit navigation invalidates the pending chat return — only a
        // session/chat opened from a list arms it again (see [queueChatNavigation]).
        // This must precede the dedup guard: re-selecting Chat in the drawer is
        // still an explicit navigation and must not keep a stale return armed.
        chatReturnScreen = null

        if (stack.lastOrNull() == key) return

        if (key == LandingScreen) {
            stack.clear()
            stack.add(LandingScreen)
            return
        }

        if (key == rootScreen && stack.firstOrNull() != LandingScreen) {
            stack.clear()
            stack.add(rootScreen)
            return
        }

        if (isPrimaryScreen(key)) {
            // Connection management must return to Landing before the first login.
            val root = if (stack.firstOrNull() == LandingScreen) LandingScreen else rootScreen
            stack.clear()
            stack.add(root)
            stack.add(key)
            return
        }

        // Subscreen / drill-down navigation: append to current stack
        stack.add(key)
    }

    fun openChatSession(
        sessionId: String,
        readOnly: Boolean = false,
    ) {
        // Opened from a list (History cards, search results, Bots, Cron Inbox): arm the
        // return so back from the chat lands back on that list instead of
        // exiting the app (Telegram chat-list parity).
        queueChatNavigation(sessionId, scrollToBottom = false, returnToList = true, readOnly = readOnly)
    }

    /** Queue a Kanban task deep link; MainNavigation applies it once a dashboard credential exists. */
    fun openKanbanTaskFromNotification(
        boardSlug: String,
        taskId: String,
    ) {
        if (!Regex("[a-zA-Z0-9][a-zA-Z0-9_-]{0,79}").matches(boardSlug)) return
        if (!Regex("t_[a-zA-Z0-9_-]{4,64}").matches(taskId)) return
        if (!ProfileLock.allows(KanbanTaskDetailKey(boardSlug, taskId))) return
        pendingKanbanNavigation = PendingKanbanNavigation(boardSlug, taskId)
    }

    fun consumePendingKanbanNavigation() {
        pendingKanbanNavigation = null
    }

    fun openCronJobsFromNotification() {
        pendingCronNotification = true
    }

    fun consumeCronNotification() {
        pendingCronNotification = false
    }

    fun openPetCreateFromNotification() {
        pendingPetCreateNotification = true
    }

    fun consumePetCreateNotification() {
        pendingPetCreateNotification = false
    }

    fun navigateToPetCreate(initialPrompt: String = "") {
        pendingPetCreatePrompt = initialPrompt.trim().takeIf { it.isNotEmpty() }
        navigateTo(PetCreateScreen)
    }

    fun consumePetCreatePrompt(): String? {
        val prompt = pendingPetCreatePrompt
        pendingPetCreatePrompt = null
        return prompt
    }

    fun openChatSessionFromNotification(sessionId: String) {
        // A notification open is not a list navigation: back keeps the classic
        // root-chat exit flow.
        queueChatNavigation(sessionId, scrollToBottom = true, returnToList = false)
    }

    fun openChatSessionFromShortcut(
        sessionId: String,
        scope: DataScope,
    ) {
        queueChatNavigation(sessionId, scrollToBottom = true, returnToList = false, scope = scope)
    }

    /** A panel draft may have no session id and the full app may not have a navigation stack yet. */
    internal fun openPanelDraft(scope: DataScope?) {
        pendingNewChatNavigation = null
        pendingChatNavigation =
            PendingChatNavigation(
                null,
                scrollToBottom = false,
                requestId = ++nextChatNavigationRequestId,
                scope = scope,
            )
        navigateTo(ChatScreen)
    }

    fun openNewChat(project: ProjectInfo? = null) {
        pendingChatNavigation = null
        pendingNewChatNavigation =
            PendingNewChatNavigation(
                requestId = ++nextNewChatNavigationRequestId,
                project = project,
            )
        navigateTo(ChatScreen)
    }

    internal fun openScopedNewChat(
        scope: DataScope,
        canStart: () -> Boolean,
    ) {
        pendingChatNavigation = null
        pendingNewChatNavigation =
            PendingNewChatNavigation(++nextNewChatNavigationRequestId, scope = scope, canStart = canStart)
        navigateTo(ChatScreen)
    }

    /** #1603: park the action through authentication; never navigate around the login gate. */
    fun queueNewChatFromTile() {
        if (pendingNewChatNavigation?.fromTile == true) return
        pendingChatNavigation = null
        pendingNewChatNavigation = PendingNewChatNavigation(++nextNewChatNavigationRequestId, fromTile = true)
    }

    private fun queueChatNavigation(
        sessionId: String,
        scrollToBottom: Boolean,
        returnToList: Boolean,
        scope: DataScope? = null,
        readOnly: Boolean = false,
    ) {
        if (sessionId.isBlank()) return
        pendingNewChatNavigation = null
        // Snapshot the origin BEFORE navigateTo resets the stack. When the origin is
        // already rootScreen (e.g. History start screen), Chat stacks directly above it
        // so normal back-pop returns there without arming chatReturnScreen.
        val returnScreen =
            if (returnToList) {
                backStack
                    ?.lastOrNull()
                    ?.takeIf { it != ChatScreen && it != rootScreen && isPrimaryScreen(it) }
            } else {
                null
            }
        pendingChatNavigation =
            PendingChatNavigation(
                sessionId = sessionId,
                scrollToBottom = scrollToBottom,
                requestId = ++nextChatNavigationRequestId,
                scope = scope,
                readOnly = readOnly,
            )
        navigateTo(ChatScreen)
        // Set after navigateTo so the reset itself does not disarm the return.
        chatReturnScreen = returnScreen
    }

    fun consumePendingChatNavigation(): PendingChatNavigation? =
        pendingChatNavigation.also { pendingChatNavigation = null }

    fun consumePendingNewChatNavigation(): PendingNewChatNavigation? =
        pendingNewChatNavigation.also { pendingNewChatNavigation = null }

    fun consumePendingSessionId(): String? = consumePendingChatNavigation()?.sessionId

    /** Clear the stack and navigate to the given screen atomically. */
    fun resetTo(screen: NavKey) {
        val stack = backStack ?: return
        val target = if (ProfileLock.allows(screen)) screen else ChatScreen
        chatReturnScreen = null
        stack.clear()
        stack.add(target)
    }

    /**
     * Drops protected entries left on the stack when a profile lock turns on (#1643), so back
     * presses and return targets can never reach them. Returns true when the stack changed.
     */
    fun dropLockedDestinations(): Boolean {
        val stack = backStack ?: return false
        chatReturnScreen?.let { if (!ProfileLock.allows(it)) chatReturnScreen = null }
        if (pendingKanbanNavigation != null && ProfileLock.isLocked) pendingKanbanNavigation = null
        if (stack.all(ProfileLock::allows)) return false
        val fallbackRoot = if (ProfileLock.allows(rootScreen)) rootScreen else ChatScreen
        val kept = stack.filter(ProfileLock::allows).ifEmpty { listOf(fallbackRoot) }
        stack.clear()
        stack.addAll(kept)
        return true
    }

    /**
     * Navigate back one step, or fall back to [fallback] when the stack has only one item.
     * Never leaves the stack empty.
     */
    fun goBack(fallback: NavKey = rootScreen) {
        val stack = backStack ?: return
        if (stack.lastOrNull() == ChatScreen && chatReturnScreen != null) {
            val target = consumeChatReturnScreen()
            if (target != null) {
                navigateTo(target)
                return
            }
        }
        if (stack.size > 1) {
            stack.removeLastOrNull()
        } else if (stack.size == 1) {
            if (stack.lastOrNull() != fallback && stack.lastOrNull() != LandingScreen) {
                stack.clear()
                stack.add(fallback)
            }
        }
    }
}
