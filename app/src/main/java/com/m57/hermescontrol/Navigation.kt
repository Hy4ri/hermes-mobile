package com.m57.hermescontrol

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.runtime.serialization.NavKeySerializer
import androidx.navigation3.ui.NavDisplay
import com.m57.hermescontrol.assistant.AssistantLaunch
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.BotLocalAvatarStore
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.session.sessionAttentionScopeKey
import com.m57.hermescontrol.data.update.WhatsNewNotice
import com.m57.hermescontrol.data.wrapped.Wrapped2026Notice
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.CronInboxBadgeStore
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsCronInboxSource
import com.m57.hermescontrol.data.ws.isInboxMethodUnsupported
import com.m57.hermescontrol.plugins.PluginDeepLinkInbox
import com.m57.hermescontrol.plugins.PluginHostRuntime
import com.m57.hermescontrol.plugins.PluginNavigationRequest
import com.m57.hermescontrol.plugins.PluginSurfaceScreen
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.profilelock.ProfileLockEnforcer
import com.m57.hermescontrol.share.ShareInbox
import com.m57.hermescontrol.shortcuts.LauncherShortcutNavigationEffect
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.common.BotAvatar
import com.m57.hermescontrol.ui.common.DisableDrawerGestures
import com.m57.hermescontrol.ui.common.DrawerGestureController
import com.m57.hermescontrol.ui.common.ExpandedSidebarBreakpoint
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.LocalDrawerGestureController
import com.m57.hermescontrol.ui.common.SidebarRailWidth
import com.m57.hermescontrol.ui.common.SidebarWidth
import com.m57.hermescontrol.ui.common.WhatsNewDialog
import com.m57.hermescontrol.ui.onboarding.SettingsOnboardingOverlay
import com.m57.hermescontrol.ui.onboarding.shouldShowSettingsOnboarding
import com.m57.hermescontrol.ui.plugins.MemoryProviderDetailScreen
import com.m57.hermescontrol.ui.profiles.AgentNameDialog
import com.m57.hermescontrol.ui.profiles.AgentSwitcherMenu
import com.m57.hermescontrol.ui.profiles.AgentSwitcherViewModel
import com.m57.hermescontrol.ui.profiles.DrawerAgentHeader
import com.m57.hermescontrol.ui.settings.ClientCertificatesPage
import com.m57.hermescontrol.ui.settings.SettingsAboutPage
import com.m57.hermescontrol.ui.settings.SettingsAppearancePage
import com.m57.hermescontrol.ui.settings.SettingsBehaviorPage
import com.m57.hermescontrol.ui.settings.SettingsChatPage
import com.m57.hermescontrol.ui.settings.SettingsConnectionPage
import com.m57.hermescontrol.ui.settings.SettingsLanguagePage
import com.m57.hermescontrol.ui.settings.SettingsNotificationsPage
import com.m57.hermescontrol.ui.settings.SettingsSecurityPage
import com.m57.hermescontrol.ui.settings.SettingsSidebarPage
import com.m57.hermescontrol.ui.settings.SettingsVaultPage
import com.m57.hermescontrol.ui.settings.SettingsViewModel
import com.m57.hermescontrol.ui.settings.components.KO_FI_URL
import com.m57.hermescontrol.ui.toolsets.ToolsetDetailScreen
import com.m57.hermescontrol.ui.wrapped.Wrapped2026SheetHost
import com.m57.hermescontrol.widget.NewChatWidgetNavigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.m57.hermescontrol.ui.authlogin.AuthLoginScreen as AuthLoginScreenContent
import com.m57.hermescontrol.ui.common.ExpressiveFilledTonalButton as FilledTonalButton
import com.m57.hermescontrol.ui.landing.LandingScreen as LandingScreenContent

private const val SIDEBAR_PREFS_NAME = "navigation_prefs"
private const val KEY_SIDEBAR_COLLAPSED = "sidebar_collapsed"

/**
 * Start destination for [MainNavigation]. History (the session list) is used only when the
 * user picked it as the default start screen and there is a token to show it with.
 */
internal fun resolveStartScreen(
    hasToken: Boolean,
    defaultStartScreen: DefaultStartScreen,
): NavKey =
    when {
        !hasToken -> LandingScreen
        defaultStartScreen == DefaultStartScreen.HISTORY -> HistoryScreen
        else -> ChatScreen
    }

internal data class SessionNavigationState(
    val hasToken: Boolean,
    val startScreenPref: DefaultStartScreen,
    val startScreen: NavKey,
    val backStack: NavBackStack<NavKey>,
)

private object NavKeyBackStackSerializer :
    KSerializer<NavBackStack<NavKey>> by NavBackStackSerializer(NavKeySerializer())

@Serializable
private data class SavedSessionNavigation(
    val hasToken: Boolean,
    val startScreenPref: DefaultStartScreen,
    @Serializable(with = NavKeyBackStackSerializer::class)
    val backStack: NavBackStack<NavKey>,
)

private val navStateJson = Json { ignoreUnknownKeys = true }

internal fun encodeSessionNavigationState(state: SessionNavigationState): String =
    navStateJson.encodeToString(
        SavedSessionNavigation.serializer(),
        SavedSessionNavigation(
            hasToken = state.hasToken,
            startScreenPref = state.startScreenPref,
            backStack = state.backStack,
        ),
    )

internal fun decodeSessionNavigationState(
    encoded: String,
    expectedHasToken: Boolean,
): SessionNavigationState? {
    val saved =
        runCatching {
            navStateJson.decodeFromString(SavedSessionNavigation.serializer(), encoded)
        }.getOrNull() ?: return null
    if (saved.hasToken != expectedHasToken || saved.backStack.isEmpty()) return null
    return SessionNavigationState(
        hasToken = expectedHasToken,
        startScreenPref = saved.startScreenPref,
        startScreen = resolveStartScreen(expectedHasToken, saved.startScreenPref),
        backStack = saved.backStack,
    )
}

/**
 * Owns the navigation back stack and session start screen in Compose SavedState, keyed on
 * [hasToken]:
 * - Activity recreation (rotation, locale/theme/font change) and process death restore the
 *   back stack and original session root even if [defaultStartScreen] changed mid-session.
 * - Auth flips (login/logout) invalidate [rememberSaveable]'s `hasToken` input, creating a
 *   fresh [NavBackStack] instead of mutating the old instance in place (#424).
 * - Auth loss across process death consumes and discards the stale saved state so a later
 *   login starts cleanly instead of resurrecting a previous session's screens.
 * - Fresh launches after `Activity.finish()` start cleanly from the resolved start screen.
 */
@Composable
internal fun rememberSessionNavigationState(
    hasToken: Boolean,
    defaultStartScreen: DefaultStartScreen,
): SessionNavigationState {
    val saver =
        remember(hasToken) {
            Saver<SessionNavigationState, String>(
                save = { encodeSessionNavigationState(it) },
                restore = { decodeSessionNavigationState(it, expectedHasToken = hasToken) },
            )
        }
    return rememberSaveable(hasToken, saver = saver) {
        val startScreen = resolveStartScreen(hasToken, defaultStartScreen)
        SessionNavigationState(
            hasToken = hasToken,
            startScreenPref = defaultStartScreen,
            startScreen = startScreen,
            backStack = NavBackStack(startScreen),
        )
    }
}

private fun appEntryProvider(
    sessionId: String?,
    openDrawer: () -> Unit,
) = entryProvider {
    entry<LandingScreen> {
        // B7 (Jun 30 2026, kanban t_424): route landing screen buttons through navigateTo to prevent duplicate screens
        val activity = LocalActivity.current
        LandingScreenContent(
            appLanguage = AuthManager.getAppLanguage(),
            onAppLanguageChange = { code ->
                AuthManager.setAppLanguage(code)
                // MainActivity applies the stored locale when it attaches its base context.
                activity?.recreate()
            },
            locked =
                ProfileLock.state
                    .collectAsState()
                    .value.locked,
            onConnections = { NavigationController.navigateTo(ConnectionsScreen) },
            onAuthLogin = {
                NavigationController.navigateTo(AuthLoginScreen)
            },
        )
        // Landing doesn't use HermesScaffold — opt out of drawer gestures explicitly (issue #619).
        DisableDrawerGestures()
    }

    entry<AuthLoginScreen> {
        AuthLoginScreenContent(
            onConnected = {
                NavigationController.resetTo(ChatScreen)
            },
            onBack = {
                NavigationController.goBack()
            },
            onOpenConnections = {
                NavigationController.navigateTo(ConnectionsScreen)
            },
        )
        DisableDrawerGestures()
    }

    entry<AddGatewayScreen> {
        AuthLoginScreenContent(
            onConnected = { NavigationController.resetTo(ChatScreen) },
            onBack = { NavigationController.goBack() },
            addGateway = true,
        )
        DisableDrawerGestures()
    }

    ScreenRegistry.ALL_SCREENS.forEach { screen ->
        addEntryProvider(clazz = screen.key::class) {
            screen.content(sessionId, openDrawer)
        }
    }

    // ── Settings drill-down sub-pages ───────────────────────────────────
    // Each passes drawerGesturesEnabled = false to HermesScaffold — this is the
    // single source of truth that prevents the drawer-scrim stuck-open bug
    // (issue #619). No global gesture set, no closeDrawer callback, no
    // LaunchedEffect(snapTo(Closed)) — the scaffold reconciles automatically.
    entry<ClientCertificatesScreen> {
        ClientCertificatesPage(onBack = { NavigationController.goBack() })
    }
    entry<SettingsConnection> {
        SettingsConnectionPage(
            onBack = { NavigationController.goBack() },
            onLogout = { /* handled by caller via goBack fallback */ },
            viewModel = viewModel { SettingsViewModel() },
        )
    }
    entry<SettingsAppearance> {
        SettingsAppearancePage(
            onBack = { NavigationController.goBack() },
            viewModel = viewModel { SettingsViewModel() },
        )
    }
    entry<PetScreen> {
        com.m57.hermescontrol.ui.pet.PetSettingsScreen(
            onBack = { NavigationController.goBack() },
            onBrowsePets = { NavigationController.navigateTo(PetGalleryScreen) },
        )
    }
    entry<PetGalleryScreen> {
        com.m57.hermescontrol.ui.pet.PetGalleryScreen(
            onBack = { NavigationController.goBack() },
        )
    }
    entry<SettingsLanguage> {
        SettingsLanguagePage(
            onBack = { NavigationController.goBack() },
            viewModel = viewModel { SettingsViewModel() },
        )
    }
    entry<SettingsChat> {
        SettingsChatPage(
            onBack = { NavigationController.goBack() },
            viewModel = viewModel { SettingsViewModel() },
        )
    }
    entry<SettingsBehavior> {
        SettingsBehaviorPage(
            onBack = { NavigationController.goBack() },
            viewModel = viewModel { SettingsViewModel() },
        )
    }
    entry<SettingsSidebar> {
        SettingsSidebarPage(
            onBack = { NavigationController.goBack() },
            viewModel = viewModel { SettingsViewModel() },
        )
    }
    entry<SettingsNotifications> {
        SettingsNotificationsPage(
            onBack = { NavigationController.goBack() },
            viewModel = viewModel { SettingsViewModel() },
        )
    }
    entry<SettingsSecurity> {
        SettingsSecurityPage(
            onBack = { NavigationController.goBack() },
        )
    }
    entry<SettingsVault> {
        SettingsVaultPage(
            onBack = { NavigationController.goBack() },
        )
    }
    entry<SettingsAbout> {
        SettingsAboutPage(
            onBack = { NavigationController.goBack() },
        )
    }
    // ── Petdex create & hatch (issue #2005) ────────────────────────────
    entry<PetCreateScreen> {
        com.m57.hermescontrol.ui.pet.create.PetCreateScreen(
            onBack = { NavigationController.goBack() },
        )
    }

    // ── Toolset detail drill-down (issue #782) ────────────────────────
    entry<ToolsetDetailKey> { key ->
        ToolsetDetailScreen(
            name = key.name,
            label = key.label,
            onBack = { NavigationController.goBack() },
        )
    }

    // ── Memory provider detail drill-down (issue #783) ─────────────────
    entry<MemoryProviderDetailKey> { key ->
        MemoryProviderDetailScreen(
            name = key.name,
            label = key.label,
            onBack = { NavigationController.goBack() },
        )
    }

    // ── Plugin UI Surface (Desktop SDK routes/panes/settings & legacy dashboard tabs) ──
    entry<PluginSurfaceKey> { key ->
        PluginSurfaceScreen(
            surfaceKind = key.surfaceKind,
            surfaceId = key.surfaceId,
            title = key.title,
            onBack = { NavigationController.goBack() },
        )
    }

    entry<HostedRoomsKey> { key ->
        com.m57.hermescontrol.ui.bots.group.HostedRoomsScreen(
            initialRoomId = key.roomId,
            onBack = { NavigationController.goBack() },
        )
    }

    // ── Kanban Task Detail ─────────────────────────────────────────────
    entry<KanbanTaskDetailKey> { key ->
        com.m57.hermescontrol.ui.kanban.KanbanTaskScreen(
            boardSlug = key.boardSlug,
            taskId = key.taskId,
            onBack = { NavigationController.goBack() },
        )
    }

    // ── System Logs quick jump (from Chat error card) ──────────────────
    entry<SystemLogsKey> {
        com.m57.hermescontrol.ui.system.SystemScreen(
            initialTab = com.m57.hermescontrol.ui.system.SystemTab.LOGS,
            onBack = { NavigationController.goBack() },
        )
    }
}

@Composable
fun MainNavigation(sessionId: String? = null) {
    val token by AuthManager.tokenFlow.collectAsState()
    val hasToken = !token.isNullOrBlank()
    // Default start destination (Settings → General → Start screen). Captured once per
    // auth state in SavedState: flipping the pref mid-session must not rebuild the back
    // stack, even across activity recreation.
    val defaultStartScreen by AuthManager.defaultStartScreenFlow.collectAsState()
    val sessionNav =
        rememberSessionNavigationState(
            hasToken = hasToken,
            defaultStartScreen = defaultStartScreen,
        )
    val startScreen = sessionNav.startScreen
    val backStack = sessionNav.backStack
    NavigationController.backStack = backStack
    NavigationController.rootScreen = if (startScreen == LandingScreen) ChatScreen else startScreen
    LauncherShortcutNavigationEffect(hasToken)
    NewChatWidgetNavigation()
    ProfileLockEnforcer(hasToken)
    CronInboxBadgeEffect(hasToken)

    // Cold-start chat notifications queue pendingChatNavigation before MainNavigation
    // binds backStack. When the start screen is History, bring Chat forward once ready.
    // Guard on lastOrNull() != ChatScreen so warm openChatSession() calls keep chatReturnScreen.
    val pendingChat = NavigationController.pendingChatNavigation
    LaunchedEffect(pendingChat, hasToken) {
        if (pendingChat != null && hasToken && backStack.lastOrNull() != ChatScreen) {
            NavigationController.navigateTo(ChatScreen)
        }
    }

    // Incoming Android Share intents park in ShareInbox; ChatScreen consumes them.
    // Ensure Chat is opened when the user starts on History or shares while on another screen.
    val pendingShare = ShareInbox.pending
    LaunchedEffect(pendingShare, hasToken) {
        if (pendingShare != null && hasToken && backStack.lastOrNull() != ChatScreen) {
            NavigationController.navigateTo(ChatScreen)
        }
    }

    val pendingNewChat = NavigationController.pendingNewChatNavigation
    LaunchedEffect(pendingNewChat, hasToken) {
        if (pendingNewChat?.fromTile == true) {
            NavigationController.navigateTo(if (hasToken) ChatScreen else AuthLoginScreen)
        }
    }

    // Assist gesture: bring the app to Chat so the chat can consume the parked
    // launch request and open Live Voice / a mic-armed chat. Not consumed here —
    // ChatScreen takes it once connected (see AssistantLaunch).
    val pendingAssistantLaunch = AssistantLaunch.pending
    LaunchedEffect(pendingAssistantLaunch, hasToken) {
        if (pendingAssistantLaunch && hasToken) {
            NavigationController.navigateTo(ChatScreen)
        }
    }

    val pendingCronNotification = NavigationController.pendingCronNotification
    LaunchedEffect(pendingCronNotification, hasToken) {
        if (pendingCronNotification && hasToken) {
            NavigationController.navigateTo(CronJobsScreen)
            NavigationController.consumeCronNotification()
        }
    }

    val pendingPetCreateNotification = NavigationController.pendingPetCreateNotification
    LaunchedEffect(pendingPetCreateNotification, hasToken) {
        if (pendingPetCreateNotification && hasToken) {
            NavigationController.navigateTo(PetCreateScreen)
            NavigationController.consumePetCreateNotification()
        }
    }

    val pendingKanban = NavigationController.pendingKanbanNavigation
    LaunchedEffect(pendingKanban, hasToken) {
        if (hasToken && pendingKanban != null) {
            NavigationController.navigateTo(KanbanScreen)
            NavigationController.navigateTo(KanbanTaskDetailKey(pendingKanban.boardSlug, pendingKanban.taskId))
            NavigationController.consumePendingKanbanNavigation()
        }
    }

    // Plugin install deep links (`hermes://plugin/install?...`) open the interactive Plugins
    // inspect + consent UI; they never auto-install.
    val pendingPluginDeepLink by PluginDeepLinkInbox.pending.collectAsState()
    LaunchedEffect(pendingPluginDeepLink, hasToken) {
        if (hasToken && pendingPluginDeepLink != null && backStack.lastOrNull() != CapabilitiesScreen) {
            NavigationController.navigateTo(CapabilitiesScreen)
        }
    }

    // Plugin UI host navigation requests (`host.navigate`, `host.openSurface`, `host.sessions.open`)
    // and toast notifications (`host.notify`, `plugin.os.notify`).
    val appContextForPlugins = LocalContext.current
    LaunchedEffect(hasToken) {
        if (!hasToken) return@LaunchedEffect
        PluginHostRuntime.navigationRequests.collect { req ->
            when (req) {
                is PluginNavigationRequest.OpenDesktopSurface -> {
                    NavigationController.navigateTo(
                        PluginSurfaceKey(
                            surfaceKind = "desktop",
                            surfaceId = req.contributionId,
                            title = req.title,
                        ),
                    )
                }

                is PluginNavigationRequest.OpenLegacyDashboardTab -> {
                    NavigationController.navigateTo(
                        PluginSurfaceKey(
                            surfaceKind = "legacy",
                            surfaceId = req.tab.pluginName,
                            title = req.tab.label,
                        ),
                    )
                }

                is PluginNavigationRequest.OpenSession -> {
                    NavigationController.openChatSession(req.storedSessionId)
                }

                is PluginNavigationRequest.RunAppAction -> {}
            }
        }
    }
    LaunchedEffect(hasToken) {
        if (!hasToken) return@LaunchedEffect
        PluginHostRuntime.notifications.collect { notice ->
            val msg =
                if (!notice.title.isNullOrBlank()) {
                    "${notice.title}: ${notice.message}"
                } else {
                    notice.message
                }
            Toast.makeText(appContextForPlugins, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val currentScreen = backStack.lastOrNull() ?: startScreen
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // Single source of truth for drawer gestures (issue #619).
    // HermesScaffold / DisableDrawerGestures reconcile each screen's preference
    // into this controller via SideEffect; ModalNavigationDrawer reads .enabled
    // below. No DRAWER_GESTURE_SCREENS set, no LaunchedEffect(snapTo(Closed)),
    // no closeDrawer callback — the controller closes the drawer itself when a
    // screen opts out.
    val gestureController =
        remember(drawerState, scope) {
            DrawerGestureController(drawerState, scope)
        }

    // Wide windows (unfolded phones, tablets, split-screen) get a collapsible
    // permanent sidebar that shrinks to an icon rail; narrow windows keep the
    // modal drawer (issue #1607). The NavDisplay stays at one composition
    // position so resizing never recreates the current screen.
    val context = LocalContext.current
    val sidebarPrefs =
        remember(context) {
            context.applicationContext.getSharedPreferences(SIDEBAR_PREFS_NAME, Context.MODE_PRIVATE)
        }
    val wideWindow = hasToken && LocalConfiguration.current.screenWidthDp.dp >= ExpandedSidebarBreakpoint
    var sidebarCollapsed by remember {
        mutableStateOf(sidebarPrefs.getBoolean(KEY_SIDEBAR_COLLAPSED, false))
    }
    val setSidebarCollapsed: (Boolean) -> Unit = { collapsed ->
        sidebarCollapsed = collapsed
        sidebarPrefs.edit().putBoolean(KEY_SIDEBAR_COLLAPSED, collapsed).apply()
    }
    LaunchedEffect(wideWindow) {
        if (wideWindow) drawerState.close()
    }

    val openDrawer: () -> Unit = {
        if (wideWindow) {
            setSidebarCollapsed(!sidebarCollapsed)
        } else {
            scope.launch { drawerState.open() }
        }
    }

    var lastBackPressTime by remember { mutableLongStateOf(0L) }
    val backToastText = stringResource(R.string.press_back_again_to_exit)

    // Double-back to exit on the signed-in root screen (Chat or History) — unless
    // a root Chat was opened from a list (History, Bots): then the first back returns
    // to that list (Telegram chat-list parity) and only a further double-back exits.
    val isSignedInRoot = currentScreen == startScreen && startScreen != LandingScreen
    BackHandler(enabled = isSignedInRoot && backStack.size == 1) {
        val pendingReturn =
            if (currentScreen == ChatScreen) {
                NavigationController.chatReturnScreen
            } else {
                null
            }
        if (pendingReturn != null) {
            NavigationController.consumeChatReturnScreen()
            NavigationController.navigateTo(pendingReturn)
        } else {
            val now = System.currentTimeMillis()
            if (now - lastBackPressTime < 2000L) {
                (context as? Activity)?.finish()
            } else {
                lastBackPressTime = now
                Toast.makeText(context, backToastText, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Safety fallback: if a non-root screen somehow sits alone on stack, swipe back returns to root
    BackHandler(
        enabled = currentScreen != startScreen && currentScreen != LandingScreen && backStack.size == 1,
    ) {
        NavigationController.goBack()
    }

    val settingsOnboardingCompleted by AuthManager.settingsOnboardingCompletedFlow.collectAsState()
    val hasPendingExternalAction =
        pendingChat != null ||
            pendingShare != null ||
            pendingNewChat?.fromTile == true ||
            pendingAssistantLaunch ||
            pendingCronNotification ||
            pendingPetCreateNotification ||
            pendingKanban != null ||
            pendingPluginDeepLink != null
    var settingsOnboardingOpen by rememberSaveable { mutableStateOf(false) }
    val showSettingsOnboarding =
        shouldShowSettingsOnboarding(
            hasToken = hasToken,
            onboardingCompleted = settingsOnboardingCompleted,
            currentScreen = currentScreen,
            hasPendingExternalAction = hasPendingExternalAction,
            alreadyOpen = settingsOnboardingOpen,
        )
    val onboardingFocusManager = LocalFocusManager.current
    val onboardingKeyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(showSettingsOnboarding, settingsOnboardingCompleted, hasToken) {
        if (showSettingsOnboarding) {
            settingsOnboardingOpen = true
            onboardingFocusManager.clearFocus(force = true)
            onboardingKeyboard?.hide()
            drawerState.close()
        } else if (settingsOnboardingCompleted || !hasToken) {
            settingsOnboardingOpen = false
        }
    }

    CompositionLocalProvider(LocalDrawerGestureController provides gestureController) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Keep the navigation shell composed underneath while onboarding is open so the
            // session stays connected, without placing it or exposing covered accessibility nodes.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .then(if (showSettingsOnboarding) Modifier.clearAndSetSemantics {} else Modifier)
                        .onPreviewKeyEvent { showSettingsOnboarding }
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) {
                                if (!showSettingsOnboarding) placeable.placeRelative(0, 0)
                            }
                        },
            ) {
                AdaptiveNavigationShell(
                    wideWindow = wideWindow,
                    sidebarVisible = true,
                    sidebarCollapsed = sidebarCollapsed,
                    drawerState = drawerState,
                    gesturesEnabled = gestureController.enabled && !showSettingsOnboarding,
                    drawerBody = { onItemClick ->
                        NavigationDrawerBody(
                            currentScreen = currentScreen,
                            hasToken = hasToken,
                            onItemClick = onItemClick,
                            onCollapseSidebar =
                                if (wideWindow) {
                                    { setSidebarCollapsed(true) }
                                } else {
                                    null
                                },
                        )
                    },
                    railBody = { onItemClick ->
                        NavigationRailBody(
                            currentScreen = currentScreen,
                            hasToken = hasToken,
                            onExpandSidebar = { setSidebarCollapsed(false) },
                            onItemClick = onItemClick,
                        )
                    },
                    onModalItemClick = { scope.launch { drawerState.close() } },
                ) {
                    Scaffold(
                        contentWindowInsets = WindowInsets.navigationBars,
                    ) { paddingValues ->
                        NavDisplay(
                            backStack = backStack,
                            onBack = { NavigationController.goBack() },
                            entryProvider =
                                appEntryProvider(sessionId, openDrawer),
                            modifier =
                                Modifier
                                    .padding(paddingValues)
                                    .consumeWindowInsets(paddingValues)
                                    .fillMaxSize(),
                        )
                    }
                }
            }

            if (showSettingsOnboarding) {
                SettingsOnboardingOverlay(
                    onFinished = { settingsOnboardingOpen = false },
                )
            }
        }

        val whatsNewShowing = !BuildConfig.PLAY_DISTRIBUTION && WhatsNewNotice.release != null
        if (!showSettingsOnboarding) {
            if (whatsNewShowing) {
                WhatsNewNotice.release?.let { release ->
                    WhatsNewDialog(
                        tag = release.tagName,
                        releaseNotes = release.body,
                        releaseUrl = release.htmlUrl,
                        onDismiss = { WhatsNewNotice.dismiss() },
                    )
                }
            } else if (Wrapped2026Notice.isOpen) {
                Wrapped2026SheetHost()
            }
        }
    }
}

/**
 * Wide windows show [drawerBody] in a permanent sidebar; narrow windows show it in a modal
 * drawer. The modal drawer stays composed in both modes so resizing never recreates [content].
 */
@Composable
internal fun AdaptiveNavigationShell(
    wideWindow: Boolean,
    sidebarVisible: Boolean,
    drawerState: DrawerState,
    gesturesEnabled: Boolean,
    drawerBody: @Composable (onItemClick: () -> Unit) -> Unit,
    onModalItemClick: () -> Unit,
    sidebarCollapsed: Boolean = false,
    railBody: (@Composable (onItemClick: () -> Unit) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    val dismissKeyboard: () -> Unit = {
        focusManager.clearFocus(force = true)
        softwareKeyboard?.hide()
    }
    // #2079: opening the modal drawer must not leave the IME covering the sheet.
    LaunchedEffect(drawerState.targetValue, drawerState.isOpen) {
        if (drawerState.targetValue == DrawerValue.Open || drawerState.isOpen) {
            dismissKeyboard()
        }
    }
    Row(modifier = Modifier.fillMaxSize()) {
        if (wideWindow && sidebarVisible) {
            if (sidebarCollapsed && railBody != null) {
                PermanentDrawerSheet(
                    modifier = Modifier.width(SidebarRailWidth).fillMaxHeight(),
                ) {
                    railBody { dismissKeyboard() }
                }
            } else {
                PermanentDrawerSheet(
                    modifier = Modifier.width(SidebarWidth).fillMaxHeight(),
                ) {
                    drawerBody { dismissKeyboard() }
                }
            }
        }
        // A closed modal sheet sits at -sheetWidth inside this Box. Without the clip it draws
        // over the permanent sidebar and pushes its labels off-screen (issues #1639, #1640).
        Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = gesturesEnabled && !wideWindow,
                drawerContent = {
                    ModalDrawerSheet {
                        drawerBody {
                            dismissKeyboard()
                            onModalItemClick()
                        }
                    }
                },
                content = content,
            )
        }
    }
}

@Composable
private fun connectionStatusPair(connectionStatus: ConnectionStatus): Pair<Color, String> {
    val statusColors = LocalHermesStatusColors.current
    return when (connectionStatus) {
        ConnectionStatus.CONNECTED -> {
            statusColors.success to stringResource(R.string.session_integrations_status_connected)
        }

        ConnectionStatus.CONNECTING -> {
            statusColors.warning to stringResource(R.string.mcp_servers_status_connecting)
        }

        ConnectionStatus.RECONNECTING -> {
            statusColors.warning to stringResource(R.string.chat_status_reconnecting)
        }

        ConnectionStatus.DISCONNECTED -> {
            statusColors.error to stringResource(R.string.chat_status_disconnected)
        }

        ConnectionStatus.NO_NETWORK -> {
            statusColors.error to stringResource(R.string.chat_status_no_network)
        }

        ConnectionStatus.AUTH_EXPIRED -> {
            statusColors.error to stringResource(R.string.chat_status_auth_expired)
        }
    }
}

/** Drawer content shared by the modal drawer (narrow) and the permanent sidebar (wide). */
@Composable
private fun NavigationDrawerBody(
    currentScreen: NavKey,
    hasToken: Boolean,
    onItemClick: () -> Unit,
    onCollapseSidebar: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val connectionStatus by HermesWsClient.connectionStatus.collectAsState()
    val (statusColor, statusLabel) = connectionStatusPair(connectionStatus)
    val agentName by AgentDisplayName.current.collectAsState()
    val dataScope by AuthManager.dataScopeFlow.collectAsState()
    // #1643: a profile lock keeps only its allowed destinations; drop now-empty section headers too.
    val lockState by ProfileLock.state.collectAsState()
    // Settings → Sidebar: user-hidden entries (ScreenDefinition.id) drop out of the drawer.
    val hiddenSidebarEntries by AuthManager.hiddenSidebarEntriesFlow.collectAsState()
    val hiddenSidebarIds = remember(hiddenSidebarEntries) { hiddenSidebarEntries.toSet() }
    val agentSwitcherViewModel: AgentSwitcherViewModel = viewModel()
    val agentProfiles by agentSwitcherViewModel.agentProfiles.collectAsState()
    val agentSwitchLoading by agentSwitcherViewModel.agentSwitchLoading.collectAsState()
    val agentSwitchError by agentSwitcherViewModel.switchError.collectAsState()
    var showAgentMenu by remember { mutableStateOf(false) }
    LaunchedEffect(dataScope) {
        if (hasToken) agentSwitcherViewModel.loadAgents()
    }
    LaunchedEffect(agentSwitchError) {
        agentSwitchError?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            agentSwitcherViewModel.clearSwitchError()
        }
    }
    val activeAgentProfileId = dataScope?.activeProfileId ?: AuthManager.DEFAULT_PROFILE_ID
    val localAvatars by BotLocalAvatarStore.avatars.collectAsState()
    val activeAgentAvatar =
        remember(agentProfiles, activeAgentProfileId, localAvatars, dataScope) {
            val baseAvatar =
                agentProfiles
                    .firstOrNull { it.name == activeAgentProfileId }
                    ?.displayAvatarMeta
            BotLocalAvatarStore
                .withLocalAvatar(
                    baseAvatar,
                    BotLocalAvatarStore.resolve(dataScope?.connectionProfileId, activeAgentProfileId, localAvatars),
                )?.copy(shape = "circle")
        }
    val canSwitchAgent = hasToken && !lockState.locked
    val statusLine =
        if (hasToken && activeAgentProfileId.isNotBlank()) {
            "$statusLabel · @$activeAgentProfileId"
        } else {
            statusLabel
        }
    var editAgentName by remember { mutableStateOf(false) }
    if (editAgentName) {
        AgentNameDialog(
            connectionProfileId = dataScope?.connectionProfileId,
            profileName = dataScope?.activeProfileId ?: AuthManager.DEFAULT_PROFILE_ID,
            onDismiss = { editAgentName = false },
        )
    }
    val itemColors =
        NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )

    Column(modifier = Modifier.fillMaxHeight()) {
        // Pinned header: agent switcher + New chat + optional collapse toggle
        Box {
            DrawerAgentHeader(
                agentName = agentName,
                avatar = activeAgentAvatar,
                statusColor = statusColor,
                statusText = statusLine,
                canSwitchAgent = canSwitchAgent,
                isLoading = agentSwitchLoading,
                onClick = {
                    showAgentMenu = true
                    if (agentProfiles.isEmpty()) agentSwitcherViewModel.loadAgents()
                },
                onLongClick = { editAgentName = true },
                trailingActions = {
                    if (hasToken) {
                        HermesIconButton(
                            imageVector = Icons.Filled.Add,
                            label = stringResource(R.string.content_desc_new_chat),
                            onClick = {
                                onItemClick()
                                NavigationController.openNewChat()
                            },
                            modifier = Modifier.testTag("nav_drawer_new_chat"),
                        )
                    }
                    if (onCollapseSidebar != null) {
                        HermesIconButton(
                            imageVector = Icons.AutoMirrored.Filled.MenuOpen,
                            label = stringResource(R.string.nav_drawer_collapse_sidebar),
                            onClick = onCollapseSidebar,
                            modifier = Modifier.testTag("nav_drawer_collapse_sidebar"),
                        )
                    }
                },
            )
            AgentSwitcherMenu(
                expanded = showAgentMenu,
                onDismissRequest = { showAgentMenu = false },
                profiles = agentProfiles,
                activeProfileId = activeAgentProfileId,
                connectionProfileId = dataScope?.connectionProfileId,
                onSelect = { name ->
                    showAgentMenu = false
                    agentSwitcherViewModel.onAgentSelected(name)
                },
                onManageProfiles =
                    if (canSwitchAgent) {
                        {
                            onItemClick()
                            NavigationController.navigateTo(ProfilesScreen)
                        }
                    } else {
                        null
                    },
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Scrollable destinations
        val inboxBadgeState by CronInboxBadgeStore.state.collectAsState()
        val attentionMarks by SessionAttentionStore.marks.collectAsState()
        val inboxUnreadTotal =
            inboxBadgeState.unreadCountFor(dataScope) +
                (sessionAttentionScopeKey(dataScope)?.let { attentionMarks[it]?.size } ?: 0)
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
        ) {
            var renderedSection = false
            for (section in DrawerSection.entries) {
                val entries =
                    ScreenRegistry.drawerScreens(
                        section = section,
                        hasToken = hasToken,
                        locked = lockState.locked,
                        hiddenIds = hiddenSidebarIds,
                    )
                if (entries.isEmpty()) continue
                if (renderedSection) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                renderedSection = true
                Text(
                    text = stringResource(section.titleRes),
                    modifier =
                        Modifier.padding(
                            start = 20.dp,
                            top = 6.dp,
                            bottom = 4.dp,
                            end = 16.dp,
                        ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
                entries.forEach { entry ->
                    NavigationDrawerItem(
                        icon = { Icon(entry.icon, contentDescription = null) },
                        label = { Text(stringResource(entry.labelRes)) },
                        badge =
                            if (entry.key == InboxScreen && inboxUnreadTotal > 0) {
                                {
                                    Badge(modifier = Modifier.testTag("nav_drawer_inbox_badge")) {
                                        Text(if (inboxUnreadTotal > 99) "99+" else inboxUnreadTotal.toString())
                                    }
                                }
                            } else {
                                null
                            },
                        selected = currentScreen == entry.key,
                        onClick = {
                            onItemClick()
                            NavigationController.navigateTo(entry.key)
                        },
                        colors = itemColors,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                    )
                }
            }

            // Family B SIDEBAR_NAV_AREA + legacy dashboard plugin tabs
            val pluginHostState by PluginHostRuntime.snapshot.collectAsState()
            val pluginNavEntries =
                remember(pluginHostState) {
                    buildList {
                        if (!pluginHostState.safeMode) {
                            pluginHostState.sidebarNav.forEach { nav ->
                                add(
                                    PluginSurfaceKey(
                                        surfaceKind = "desktop",
                                        surfaceId = nav.path.ifBlank { nav.id },
                                        title = nav.title,
                                    ),
                                )
                            }
                            pluginHostState.routes
                                .filter { route -> pluginHostState.sidebarNav.none { it.path == route.path } }
                                .forEach { route ->
                                    add(
                                        PluginSurfaceKey(
                                            surfaceKind = "desktop",
                                            surfaceId = route.id,
                                            title = route.title,
                                        ),
                                    )
                                }
                            pluginHostState.legacyDashboardTabs
                                .filter { !it.hidden }
                                .forEach { tab ->
                                    add(
                                        PluginSurfaceKey(
                                            surfaceKind = "legacy",
                                            surfaceId = tab.pluginName,
                                            title = tab.label,
                                        ),
                                    )
                                }
                        }
                    }
                }
            if (ScreenRegistry.isPluginsSectionShown(
                    hasToken = hasToken,
                    hasPluginEntries = pluginNavEntries.isNotEmpty(),
                    locked = lockState.locked,
                    hiddenIds = hiddenSidebarIds,
                )
            ) {
                if (renderedSection) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                Text(
                    text = stringResource(R.string.screen_plugins),
                    modifier =
                        Modifier.padding(
                            start = 20.dp,
                            top = 6.dp,
                            bottom = 4.dp,
                            end = 16.dp,
                        ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
                pluginNavEntries.forEach { pluginKey ->
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Filled.Extension, contentDescription = null) },
                        label = {
                            Text(
                                text = pluginKey.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        selected = currentScreen == pluginKey,
                        onClick = {
                            onItemClick()
                            NavigationController.navigateTo(pluginKey)
                        },
                        colors = itemColors,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                    )
                }
            }
        }

        // Pinned footer: Settings + external Support link
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(6.dp))
        if (hasToken && (!lockState.locked || ProfileLock.allows(SettingsScreen))) {
            NavigationDrawerItem(
                icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                label = { Text(stringResource(R.string.screen_settings)) },
                selected = currentScreen == SettingsScreen,
                onClick = {
                    onItemClick()
                    NavigationController.navigateTo(SettingsScreen)
                },
                colors = itemColors,
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        FilledTonalButton(
            onClick = {
                onItemClick()
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KO_FI_URL)))
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            Icon(
                Icons.Filled.Favorite,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
            Text(
                text = stringResource(R.string.nav_drawer_support),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}

/** Compact icon rail shown on wide windows when the sidebar is collapsed. */
@Composable
private fun NavigationRailBody(
    currentScreen: NavKey,
    hasToken: Boolean,
    onExpandSidebar: () -> Unit,
    onItemClick: () -> Unit,
) {
    val connectionStatus by HermesWsClient.connectionStatus.collectAsState()
    val (statusColor, statusLabel) = connectionStatusPair(connectionStatus)
    val agentName by AgentDisplayName.current.collectAsState()
    val dataScope by AuthManager.dataScopeFlow.collectAsState()
    val lockState by ProfileLock.state.collectAsState()
    val hiddenSidebarEntries by AuthManager.hiddenSidebarEntriesFlow.collectAsState()
    val hiddenSidebarIds = remember(hiddenSidebarEntries) { hiddenSidebarEntries.toSet() }
    val agentSwitcherViewModel: AgentSwitcherViewModel = viewModel()
    val agentProfiles by agentSwitcherViewModel.agentProfiles.collectAsState()
    var showAgentMenu by remember { mutableStateOf(false) }
    val activeAgentProfileId = dataScope?.activeProfileId ?: AuthManager.DEFAULT_PROFILE_ID
    val localAvatars by BotLocalAvatarStore.avatars.collectAsState()
    val activeAgentAvatar =
        remember(agentProfiles, activeAgentProfileId, localAvatars, dataScope) {
            val baseAvatar =
                agentProfiles
                    .firstOrNull { it.name == activeAgentProfileId }
                    ?.displayAvatarMeta
            BotLocalAvatarStore
                .withLocalAvatar(
                    baseAvatar,
                    BotLocalAvatarStore.resolve(dataScope?.connectionProfileId, activeAgentProfileId, localAvatars),
                )?.copy(shape = "circle")
        }
    val canSwitchAgent = hasToken && !lockState.locked
    val inboxBadgeState by CronInboxBadgeStore.state.collectAsState()
    val attentionMarks by SessionAttentionStore.marks.collectAsState()
    val inboxUnreadTotal =
        inboxBadgeState.unreadCountFor(dataScope) +
            (sessionAttentionScopeKey(dataScope)?.let { attentionMarks[it]?.size } ?: 0)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxHeight().padding(vertical = 8.dp),
    ) {
        HermesIconButton(
            imageVector = Icons.Filled.Menu,
            label = stringResource(R.string.nav_drawer_expand_sidebar),
            onClick = onExpandSidebar,
            modifier = Modifier.testTag("nav_drawer_expand_sidebar"),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box {
            HermesTooltip("$agentName, $statusLabel") {
                Box(
                    modifier =
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canSwitchAgent) {
                                showAgentMenu = true
                                if (agentProfiles.isEmpty()) agentSwitcherViewModel.loadAgents()
                            }.semantics { contentDescription = "$agentName, $statusLabel" },
                    contentAlignment = Alignment.Center,
                ) {
                    BotAvatar(
                        name = agentName,
                        avatar = activeAgentAvatar,
                        size = 34.dp,
                        showPresence = false,
                        contentDescription = null,
                    )
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(5.dp)
                                .size(11.dp)
                                .background(color = statusColor, shape = CircleShape)
                                .border(2.dp, MaterialTheme.colorScheme.surfaceContainerLow, CircleShape),
                    )
                }
            }
            AgentSwitcherMenu(
                expanded = showAgentMenu,
                onDismissRequest = { showAgentMenu = false },
                profiles = agentProfiles,
                activeProfileId = activeAgentProfileId,
                connectionProfileId = dataScope?.connectionProfileId,
                onSelect = { name ->
                    showAgentMenu = false
                    agentSwitcherViewModel.onAgentSelected(name)
                },
                onManageProfiles =
                    if (canSwitchAgent) {
                        {
                            onItemClick()
                            NavigationController.navigateTo(ProfilesScreen)
                        }
                    } else {
                        null
                    },
            )
        }
        if (hasToken) {
            HermesIconButton(
                imageVector = Icons.Filled.Add,
                label = stringResource(R.string.content_desc_new_chat),
                onClick = {
                    onItemClick()
                    NavigationController.openNewChat()
                },
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        ) {
            var renderedSection = false
            for (section in DrawerSection.entries) {
                val entries =
                    ScreenRegistry.drawerScreens(
                        section = section,
                        hasToken = hasToken,
                        locked = lockState.locked,
                        hiddenIds = hiddenSidebarIds,
                    )
                if (entries.isEmpty()) continue
                if (renderedSection) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                renderedSection = true
                entries.forEach { entry ->
                    RailNavItem(
                        icon = entry.icon,
                        label = stringResource(entry.labelRes),
                        selected = currentScreen == entry.key,
                        badgeCount = if (entry.key == InboxScreen) inboxUnreadTotal else 0,
                        badgeTag = if (entry.key == InboxScreen) "nav_drawer_inbox_badge" else null,
                        onClick = {
                            onItemClick()
                            NavigationController.navigateTo(entry.key)
                        },
                    )
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        if (hasToken && (!lockState.locked || ProfileLock.allows(SettingsScreen))) {
            RailNavItem(
                icon = Icons.Filled.Settings,
                label = stringResource(R.string.screen_settings),
                selected = currentScreen == SettingsScreen,
                onClick = {
                    onItemClick()
                    NavigationController.navigateTo(SettingsScreen)
                },
            )
        }
    }
}

@Composable
private fun RailNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    badgeCount: Int = 0,
    badgeTag: String? = null,
) {
    HermesTooltip(label) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier =
                    Modifier
                        .padding(vertical = 2.dp)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.Transparent
                            },
                        ).clickable(onClick = onClick)
                        .semantics {
                            contentDescription = label
                            this.selected = selected
                        },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint =
                        if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            }
            if (badgeCount > 0) {
                Badge(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 4.dp, end = 2.dp)
                            .then(if (badgeTag != null) Modifier.testTag(badgeTag) else Modifier),
                ) {
                    Text(if (badgeCount > 99) "99+" else badgeCount.toString())
                }
            }
        }
    }
}

@Composable
private fun CronInboxBadgeEffect(hasToken: Boolean) {
    val dataScope by AuthManager.dataScopeFlow.collectAsState()
    val wsStatus by HermesWsClient.connectionStatus.collectAsState()

    LaunchedEffect(hasToken, dataScope, wsStatus) {
        val scope = dataScope
        if (!hasToken || scope == null) {
            CronInboxBadgeStore.clear(null)
            return@LaunchedEffect
        }
        CronInboxBadgeStore.clear(scope)
        if (wsStatus != ConnectionStatus.CONNECTED) return@LaunchedEffect

        val profile = scope.activeProfileId.takeIf { it.isNotBlank() }

        suspend fun refreshBadge(): Boolean =
            try {
                val result = WsCronInboxSource.list(profile = profile)
                if (AuthManager.currentDataScope() == scope) {
                    CronInboxBadgeStore.publish(scope, supported = true, unreadCount = result.unreadCount)
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isInboxMethodUnsupported(e) && AuthManager.currentDataScope() == scope) {
                    CronInboxBadgeStore.publish(scope, supported = false, unreadCount = 0)
                }
                false
            }

        if (!refreshBadge()) return@LaunchedEffect

        ChangeEventHub.events
            .filter { it.type == ChangeEvents.CRON || it.type == ChangeEvents.SESSIONS }
            .collect {
                if (AuthManager.currentDataScope() == scope) {
                    refreshBadge()
                }
            }
    }
}

@Composable
private fun SidebarExpandedPreviewContent(showCollapseButton: Boolean = true) {
    val itemColors =
        NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    PermanentDrawerSheet(modifier = Modifier.width(SidebarWidth).fillMaxHeight()) {
        Column(modifier = Modifier.fillMaxHeight()) {
            DrawerAgentHeader(
                agentName = "Luna",
                avatar = null,
                statusColor = LocalHermesStatusColors.current.success,
                statusText = "${stringResource(R.string.session_integrations_status_connected)} · @luna",
                canSwitchAgent = true,
                isLoading = false,
                onClick = {},
                onLongClick = {},
                trailingActions = {
                    HermesIconButton(
                        imageVector = Icons.Filled.Add,
                        label = stringResource(R.string.content_desc_new_chat),
                        onClick = {},
                    )
                    if (showCollapseButton) {
                        HermesIconButton(
                            imageVector = Icons.AutoMirrored.Filled.MenuOpen,
                            label = stringResource(R.string.nav_drawer_collapse_sidebar),
                            onClick = {},
                        )
                    }
                },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
            ) {
                var renderedSection = false
                for (section in DrawerSection.entries) {
                    val entries = ScreenRegistry.ALL_SCREENS.filter { it.drawerSection == section }
                    if (entries.isEmpty()) continue
                    if (renderedSection) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                    renderedSection = true
                    Text(
                        text = stringResource(section.titleRes),
                        modifier = Modifier.padding(start = 20.dp, top = 6.dp, bottom = 4.dp, end = 16.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                    )
                    entries.forEach { entry ->
                        NavigationDrawerItem(
                            icon = { Icon(entry.icon, contentDescription = null) },
                            label = { Text(stringResource(entry.labelRes)) },
                            badge =
                                if (entry.key == InboxScreen) {
                                    { Badge { Text("3") } }
                                } else {
                                    null
                                },
                            selected = entry.key == ChatScreen,
                            onClick = {},
                            colors = itemColors,
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(6.dp))
            NavigationDrawerItem(
                icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                label = { Text(stringResource(R.string.screen_settings)) },
                selected = false,
                onClick = {},
                colors = itemColors,
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
            )
            Spacer(modifier = Modifier.height(4.dp))
            FilledTonalButton(
                onClick = {},
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Icon(
                    Icons.Filled.Favorite,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text(
                    text = stringResource(R.string.nav_drawer_support),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Preview(name = "Sidebar Expanded Dark", widthDp = 272, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SidebarExpandedDarkPreview() {
    HermesControlTheme {
        SidebarExpandedPreviewContent()
    }
}

@Preview(name = "Sidebar Expanded Light", widthDp = 272, heightDp = 780)
@Composable
private fun SidebarExpandedLightPreview() {
    HermesControlTheme {
        SidebarExpandedPreviewContent()
    }
}

@Preview(name = "Sidebar Expanded RTL", widthDp = 272, heightDp = 780, locale = "ar")
@Composable
private fun SidebarExpandedRtlPreview() {
    HermesControlTheme {
        SidebarExpandedPreviewContent()
    }
}

@Preview(name = "Sidebar Rail Dark", widthDp = 72, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SidebarRailDarkPreview() {
    HermesControlTheme {
        PermanentDrawerSheet(modifier = Modifier.width(SidebarRailWidth).fillMaxHeight()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxHeight().padding(vertical = 8.dp),
            ) {
                HermesIconButton(
                    imageVector = Icons.Filled.Menu,
                    label = stringResource(R.string.nav_drawer_expand_sidebar),
                    onClick = {},
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BotAvatar(
                        name = "Luna",
                        avatar = null,
                        size = 34.dp,
                        showPresence = false,
                        contentDescription = null,
                    )
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(5.dp)
                                .size(11.dp)
                                .background(color = LocalHermesStatusColors.current.success, shape = CircleShape)
                                .border(2.dp, MaterialTheme.colorScheme.surfaceContainerLow, CircleShape),
                    )
                }
                HermesIconButton(
                    imageVector = Icons.Filled.Add,
                    label = stringResource(R.string.content_desc_new_chat),
                    onClick = {},
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                ) {
                    var renderedSection = false
                    for (section in DrawerSection.entries) {
                        val entries = ScreenRegistry.ALL_SCREENS.filter { it.drawerSection == section }
                        if (entries.isEmpty()) continue
                        if (renderedSection) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                        renderedSection = true
                        entries.forEach { entry ->
                            RailNavItem(
                                icon = entry.icon,
                                label = stringResource(entry.labelRes),
                                selected = entry.key == ChatScreen,
                                badgeCount = if (entry.key == InboxScreen) 3 else 0,
                                onClick = {},
                            )
                        }
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                RailNavItem(
                    icon = Icons.Filled.Settings,
                    label = stringResource(R.string.screen_settings),
                    selected = false,
                    onClick = {},
                )
            }
        }
    }
}
