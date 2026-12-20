package com.m57.hermescontrol

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.update.WhatsNewNotice
import com.m57.hermescontrol.data.wrapped.Wrapped2026Notice
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.CronInboxBadgeStore
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsCronInboxSource
import com.m57.hermescontrol.data.ws.isInboxMethodUnsupported
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.profilelock.ProfileLockEnforcer
import com.m57.hermescontrol.shortcuts.LauncherShortcutNavigationEffect
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.common.BotAvatar
import com.m57.hermescontrol.ui.common.DisableDrawerGestures
import com.m57.hermescontrol.ui.common.DrawerGestureController
import com.m57.hermescontrol.ui.common.ExpandedSidebarBreakpoint
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator
import com.m57.hermescontrol.ui.common.LocalDrawerGestureController
import com.m57.hermescontrol.ui.common.SidebarWidth
import com.m57.hermescontrol.ui.common.WhatsNewDialog
import com.m57.hermescontrol.ui.plugins.MemoryProviderDetailScreen
import com.m57.hermescontrol.ui.profiles.AgentNameDialog
import com.m57.hermescontrol.ui.profiles.AgentSwitcherMenu
import com.m57.hermescontrol.ui.profiles.AgentSwitcherViewModel
import com.m57.hermescontrol.ui.settings.ClientCertificatesPage
import com.m57.hermescontrol.ui.settings.SettingsAboutPage
import com.m57.hermescontrol.ui.settings.SettingsAppearancePage
import com.m57.hermescontrol.ui.settings.SettingsBehaviorPage
import com.m57.hermescontrol.ui.settings.SettingsChatPage
import com.m57.hermescontrol.ui.settings.SettingsConnectionPage
import com.m57.hermescontrol.ui.settings.SettingsLanguagePage
import com.m57.hermescontrol.ui.settings.SettingsNotificationsPage
import com.m57.hermescontrol.ui.settings.SettingsSecurityPage
import com.m57.hermescontrol.ui.settings.SettingsVaultPage
import com.m57.hermescontrol.ui.settings.SettingsViewModel
import com.m57.hermescontrol.ui.settings.components.KO_FI_URL
import com.m57.hermescontrol.ui.toolsets.ToolsetDetailScreen
import com.m57.hermescontrol.ui.wrapped.Wrapped2026SheetHost
import com.m57.hermescontrol.widget.NewChatWidgetNavigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import com.m57.hermescontrol.ui.authlogin.AuthLoginScreen as AuthLoginScreenContent
import com.m57.hermescontrol.ui.common.ExpressiveFilledTonalButton as FilledTonalButton
import com.m57.hermescontrol.ui.landing.LandingScreen as LandingScreenContent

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
    val startScreen: NavKey = if (hasToken) ChatScreen else LandingScreen

    val backStack = remember(startScreen) { NavBackStack(startScreen) }
    NavigationController.backStack = backStack
    LauncherShortcutNavigationEffect(hasToken)
    NewChatWidgetNavigation()
    ProfileLockEnforcer(hasToken)
    CronInboxBadgeEffect(hasToken)

    val pendingNewChat = NavigationController.pendingNewChatNavigation
    LaunchedEffect(pendingNewChat, hasToken) {
        if (pendingNewChat?.fromTile == true) {
            NavigationController.navigateTo(if (hasToken) ChatScreen else AuthLoginScreen)
        }
    }

    val pendingCronNotification = NavigationController.pendingCronNotification
    LaunchedEffect(pendingCronNotification, hasToken) {
        if (pendingCronNotification != null && hasToken) {
            if (pendingCronNotification.target?.applySelection() != false) {
                NavigationController.navigateTo(CronJobsScreen)
            }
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

    val pendingDetachedReply = NavigationController.pendingDetachedReply
    LaunchedEffect(pendingDetachedReply, hasToken) {
        if (pendingDetachedReply != null && hasToken) {
            val owner = pendingDetachedReply.applySelection()
            if (owner != null) {
                NavigationController.openChatSessionFromShortcut(pendingDetachedReply.sessionId, owner)
            }
            NavigationController.consumeDetachedReplyNotification(pendingDetachedReply)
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
    // permanent sidebar; narrow windows keep the modal drawer (issue #1607).
    // The NavDisplay stays at one composition position so resizing never
    // recreates the current screen.
    val wideWindow = hasToken && LocalConfiguration.current.screenWidthDp.dp >= ExpandedSidebarBreakpoint
    var sidebarVisible by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(wideWindow) {
        if (wideWindow) drawerState.close()
    }

    val openDrawer: () -> Unit = {
        if (wideWindow) {
            sidebarVisible = !sidebarVisible
        } else {
            scope.launch { drawerState.open() }
        }
    }

    val context = LocalContext.current
    var lastBackPressTime by remember { mutableLongStateOf(0L) }
    val backToastText = stringResource(R.string.press_back_again_to_exit)

    // Double-back to exit on root ChatScreen — unless the chat was opened from
    // a list (History, Bots): then the first back returns to that list (Telegram
    // chat-list parity) and only a further double-back exits.
    BackHandler(enabled = currentScreen == ChatScreen && backStack.size == 1) {
        val pendingReturn = NavigationController.chatReturnScreen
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

    // Safety fallback: if a non-chat screen somehow sits alone on stack, swipe back returns to ChatScreen
    BackHandler(
        enabled = currentScreen != ChatScreen && currentScreen != LandingScreen && backStack.size == 1,
    ) {
        NavigationController.goBack()
    }

    CompositionLocalProvider(LocalDrawerGestureController provides gestureController) {
        AdaptiveNavigationShell(
            wideWindow = wideWindow,
            sidebarVisible = sidebarVisible,
            drawerState = drawerState,
            gesturesEnabled = gestureController.enabled,
            drawerBody = { onItemClick ->
                NavigationDrawerBody(
                    currentScreen = currentScreen,
                    hasToken = hasToken,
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

        val whatsNewShowing = !BuildConfig.PLAY_DISTRIBUTION && WhatsNewNotice.release != null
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
            PermanentDrawerSheet(
                modifier = Modifier.width(SidebarWidth).fillMaxHeight().verticalScroll(rememberScrollState()),
            ) {
                drawerBody { dismissKeyboard() }
            }
        }
        // A closed modal sheet sits at -sheetWidth inside this Box. Without the clip it draws
        // over the permanent sidebar and pushes its labels off-screen (issues #1639, #1640).
        Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = gesturesEnabled && !wideWindow,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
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

/** Drawer content shared by the modal drawer (narrow) and the permanent sidebar (wide). */
@Composable
private fun NavigationDrawerBody(
    currentScreen: NavKey,
    hasToken: Boolean,
    onItemClick: () -> Unit,
) {
    val context = LocalContext.current
    val connectionStatus by HermesWsClient.connectionStatus.collectAsState()
    val statusColor =
        when (connectionStatus) {
            ConnectionStatus.CONNECTED -> LocalHermesStatusColors.current.success

            ConnectionStatus.CONNECTING,
            ConnectionStatus.RECONNECTING,
            -> LocalHermesStatusColors.current.warning

            ConnectionStatus.DISCONNECTED,
            ConnectionStatus.NO_NETWORK,
            ConnectionStatus.AUTH_EXPIRED,
            -> LocalHermesStatusColors.current.error
        }
    val agentName by AgentDisplayName.current.collectAsState()
    val dataScope by AuthManager.dataScopeFlow.collectAsState()
    // #1643: a profile lock keeps only its allowed destinations; drop now-empty section headers too.
    val lockState by ProfileLock.state.collectAsState()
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
    val activeAgentAvatar =
        remember(agentProfiles, activeAgentProfileId) {
            agentProfiles
                .firstOrNull { it.name == activeAgentProfileId }
                ?.displayAvatarMeta
                ?.copy(shape = "circle")
        }
    val canSwitchAgent = hasToken && !lockState.locked
    var editAgentName by remember { mutableStateOf(false) }
    if (editAgentName) {
        AgentNameDialog(
            connectionProfileId = dataScope?.connectionProfileId,
            profileName = dataScope?.activeProfileId ?: AuthManager.DEFAULT_PROFILE_ID,
            onDismiss = { editAgentName = false },
        )
    }
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 2.dp),
        ) {
            BotAvatar(
                name = agentName,
                avatar = activeAgentAvatar,
                size = 40.dp,
                showPresence = false,
                contentDescription = null,
            )
            Spacer(modifier = Modifier.width(10.dp))
            // #1747: the active profile's agent name; long-press sets a device-local custom name.
            // Tap opens the agent switcher popup (hidden while the profile lock is on).
            Text(
                text = agentName,
                modifier =
                    Modifier
                        .combinedClickable(
                            onClick = {
                                if (canSwitchAgent) {
                                    showAgentMenu = true
                                    if (agentProfiles.isEmpty()) agentSwitcherViewModel.loadAgents()
                                }
                            },
                            onClickLabel = stringResource(R.string.agent_switcher_label),
                            onLongClick = { editAgentName = true },
                            onLongClickLabel = stringResource(R.string.agent_name_title),
                        ).testTag("drawer_agent_name")
                        .weight(1f, fill = false),
                style =
                    MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (canSwitchAgent) {
                if (agentSwitchLoading) {
                    ExpressiveCircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .background(color = statusColor, shape = CircleShape),
            )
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
        )
    }
    Text(
        text = stringResource(R.string.nav_drawer_subtitle),
        modifier = Modifier.padding(start = 16.dp, bottom = 8.dp, end = 16.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    val inboxBadgeState by CronInboxBadgeStore.state.collectAsState()
    val attentionMarks by SessionAttentionStore.marks.collectAsState()
    val inboxUnreadTotal =
        inboxBadgeState.unreadCountFor(dataScope) +
            (dataScope?.persistentKey()?.let { attentionMarks[it]?.size } ?: 0)
    for (section in DrawerSection.entries) {
        val entries =
            ScreenRegistry.ALL_SCREENS.filter {
                it.drawerSection == section && hasToken && (!lockState.locked || ProfileLock.allows(it.key))
            }
        if (entries.isEmpty()) continue
        Text(
            text = stringResource(section.titleRes).uppercase(),
            modifier =
                Modifier.padding(
                    start = 16.dp,
                    top = 8.dp,
                    bottom = 4.dp,
                    end = 16.dp,
                ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
        entries
            .forEach { entry ->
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
                    colors =
                        NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
    }

    Spacer(modifier = Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(modifier = Modifier.height(12.dp))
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
        Text(stringResource(R.string.nav_drawer_support))
    }
    Spacer(modifier = Modifier.height(12.dp))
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
