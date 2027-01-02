package com.m57.hermescontrol

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.ViewKanban
import androidx.compose.material.icons.filled.Webhook
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.ui.common.NeurologyIcon
import com.m57.hermescontrol.ui.settings.ConnectionsPage
import com.m57.hermescontrol.ui.achievements.AchievementsScreen as AchievementsScreenContent
import com.m57.hermescontrol.ui.analytics.AnalyticsScreen as AnalyticsScreenContent
import com.m57.hermescontrol.ui.bots.BotsScreen as BotsScreenContent
import com.m57.hermescontrol.ui.capabilities.CapabilitiesScreen as CapabilitiesScreenContent
import com.m57.hermescontrol.ui.channels.ChannelsScreen as ChannelsScreenContent
import com.m57.hermescontrol.ui.chat.ChatScreen as ChatScreenContent
import com.m57.hermescontrol.ui.cron.CronJobsScreen as CronJobsScreenContent
import com.m57.hermescontrol.ui.files.FilesScreen as FilesScreenContent
import com.m57.hermescontrol.ui.inbox.InboxScreen as InboxScreenContent
import com.m57.hermescontrol.ui.kanban.KanbanScreen as KanbanScreenContent
import com.m57.hermescontrol.ui.memory.MemoryScreen as MemoryScreenContent
import com.m57.hermescontrol.ui.model.ModelScreen as ModelScreenContent
import com.m57.hermescontrol.ui.profiles.ProfilesScreen as ProfilesScreenContent
import com.m57.hermescontrol.ui.projects.ProjectsScreen as ProjectsScreenContent
import com.m57.hermescontrol.ui.providers.ProvidersScreen as ProvidersScreenContent
import com.m57.hermescontrol.ui.sessions.SessionsScreen as HistoryScreenContent
import com.m57.hermescontrol.ui.settings.SettingsScreen as SettingsScreenContent
import com.m57.hermescontrol.ui.system.SystemScreen as SystemScreenContent
import com.m57.hermescontrol.ui.webhooks.WebhooksScreen as WebhooksScreenContent

enum class DrawerSection(
    @param:StringRes val titleRes: Int,
) {
    CONVERSE(R.string.nav_drawer_section_converse),
    AUTOMATE(R.string.nav_drawer_section_automate),
    CONFIGURE(R.string.nav_drawer_section_configure),
    INSPECT(R.string.nav_drawer_section_inspect),
}

data class ScreenDefinition(
    val key: NavKey,
    /** Stable id persisted by preference toggles (e.g. hidden sidebar entries). Never rename. */
    val id: String,
    @param:StringRes val labelRes: Int,
    val icon: ImageVector,
    val drawerSection: DrawerSection?,
    val content: @Composable (sessionId: String?, openDrawer: () -> Unit) -> Unit,
)

object ScreenRegistry {
    internal const val CHAT_SCREEN_ID = "chat"

    /**
     * Sidebar toggle id for the plugin entries group. Plugins are discovered at
     * runtime, so they are not [ScreenDefinition]s; this id gates the whole
     * Plugins section in the drawer.
     */
    internal const val PLUGINS_SECTION_ID = "plugins"

    /** Screen ids that a sidebar toggle may hide. Chat stays pinned — it is the root. */
    val HIDEABLE_SIDEBAR_IDS: List<String>
        get() = hideableSidebarIds(locked = false)

    /**
     * Hideable sidebar screen ids, respecting [ProfileLock] when [locked] is true.
     * The Plugins section id is appended while unlocked; a profile lock hides that
     * section outright, so there is nothing to toggle.
     */
    fun hideableSidebarIds(locked: Boolean = false): List<String> =
        ALL_SCREENS
            .filter { screen ->
                screen.drawerSection != null &&
                    screen.id != CHAT_SCREEN_ID &&
                    (!locked || ProfileLock.isAllowedWhileLocked(screen.key))
            }.map { it.id } + if (locked) emptyList() else listOf(PLUGINS_SECTION_ID)

    /** Hideable sidebar screens in [section], respecting [ProfileLock] when [locked] is true. */
    fun hideableSidebarScreens(
        section: DrawerSection,
        locked: Boolean = false,
    ): List<ScreenDefinition> =
        ALL_SCREENS.filter { screen ->
            screen.drawerSection == section &&
                screen.id != CHAT_SCREEN_ID &&
                (!locked || ProfileLock.isAllowedWhileLocked(screen.key))
        }

    /**
     * Whether the runtime plugin entries group shows in the drawer: signed in,
     * unlocked, has entries, and not hidden from the Sidebar settings.
     */
    fun isPluginsSectionShown(
        hasToken: Boolean,
        hasPluginEntries: Boolean,
        locked: Boolean,
        hiddenIds: Set<String>,
    ): Boolean {
        if (!hasToken || locked || !hasPluginEntries) return false
        return PLUGINS_SECTION_ID !in hiddenIds
    }

    /**
     * Drawer / rail entries for [section] after auth, profile-lock and the user's
     * hidden-sidebar-entry preferences are applied. Chat is always pinned.
     */
    fun drawerScreens(
        section: DrawerSection,
        hasToken: Boolean,
        locked: Boolean,
        hiddenIds: Set<String>,
    ): List<ScreenDefinition> =
        ALL_SCREENS.filter { screen ->
            screen.drawerSection == section &&
                hasToken &&
                (!locked || ProfileLock.isAllowedWhileLocked(screen.key)) &&
                (screen.id == CHAT_SCREEN_ID || screen.id !in hiddenIds)
        }

    val ALL_SCREENS =
        listOfNotNull(
            ScreenDefinition(
                ChatScreen,
                "chat",
                R.string.screen_chat,
                Icons.AutoMirrored.Filled.Chat,
                DrawerSection.CONVERSE,
            ) { sessionId, openDrawer -> ChatScreenContent(onOpenDrawer = openDrawer, sessionId = sessionId) },
            ScreenDefinition(
                HistoryScreen,
                "history",
                R.string.screen_history,
                Icons.Filled.History,
                DrawerSection.CONVERSE,
            ) { sessionId, openDrawer -> HistoryScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                InboxScreen,
                "inbox",
                R.string.screen_inbox,
                Icons.Filled.Inbox,
                DrawerSection.CONVERSE,
            ) { sessionId, openDrawer -> InboxScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                ProjectsScreen,
                "projects",
                R.string.screen_projects,
                Icons.Filled.Workspaces,
                DrawerSection.CONVERSE,
            ) { sessionId, openDrawer -> ProjectsScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                ProfilesScreen,
                "profiles",
                R.string.screen_profiles,
                Icons.Filled.AccountCircle,
                null,
            ) { sessionId, openDrawer -> ProfilesScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                BotsScreen,
                "bots",
                R.string.screen_bots,
                Icons.Filled.SmartToy,
                DrawerSection.AUTOMATE,
            ) { sessionId, openDrawer -> BotsScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                CronJobsScreen,
                "cron",
                R.string.screen_cron,
                Icons.Filled.Schedule,
                DrawerSection.AUTOMATE,
            ) { sessionId, openDrawer -> CronJobsScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                WebhooksScreen,
                "webhooks",
                R.string.screen_webhooks,
                Icons.Filled.Webhook,
                DrawerSection.AUTOMATE,
            ) { sessionId, openDrawer -> WebhooksScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                KanbanScreen,
                "kanban",
                R.string.screen_kanban,
                Icons.Filled.ViewKanban,
                DrawerSection.AUTOMATE,
            ) { sessionId, openDrawer -> KanbanScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                CapabilitiesScreen,
                "capabilities",
                R.string.screen_capabilities,
                Icons.Filled.Extension,
                DrawerSection.CONFIGURE,
            ) { sessionId, openDrawer -> CapabilitiesScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                MemoryScreen,
                "memory",
                R.string.screen_memory,
                NeurologyIcon,
                DrawerSection.CONFIGURE,
            ) { sessionId, openDrawer -> MemoryScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                ModelScreen,
                "models",
                R.string.screen_models,
                Icons.Filled.Psychology,
                DrawerSection.CONFIGURE,
            ) { sessionId, openDrawer -> ModelScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                ChannelsScreen,
                "channels",
                R.string.screen_channels,
                Icons.Filled.Sensors,
                DrawerSection.CONFIGURE,
            ) { sessionId, openDrawer -> ChannelsScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                ProvidersScreen,
                "providers",
                R.string.screen_providers,
                Icons.Filled.Cloud,
                DrawerSection.CONFIGURE,
            ) { sessionId, openDrawer -> ProvidersScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                SystemScreen,
                "system",
                R.string.screen_system,
                Icons.Filled.Dns,
                DrawerSection.INSPECT,
            ) { sessionId, openDrawer -> SystemScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                AnalyticsScreen,
                "analytics",
                R.string.screen_analytics,
                Icons.Filled.BarChart,
                DrawerSection.INSPECT,
            ) { sessionId, openDrawer -> AnalyticsScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                FilesScreen,
                "files",
                R.string.screen_files,
                Icons.Filled.Folder,
                DrawerSection.INSPECT,
            ) { sessionId, openDrawer -> FilesScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                AchievementsScreen,
                "achievements",
                R.string.screen_achievements,
                Icons.Filled.EmojiEvents,
                null,
            ) { sessionId, openDrawer -> AchievementsScreenContent(onOpenDrawer = openDrawer) },
            ScreenDefinition(
                ConnectionsScreen,
                "connections",
                R.string.screen_connections,
                Icons.Filled.Dns,
                null,
            ) { _, _ -> ConnectionsPage() },
            ScreenDefinition(
                SettingsScreen,
                "settings",
                R.string.screen_settings,
                Icons.Filled.Settings,
                null,
            ) { sessionId, openDrawer ->
                SettingsScreenContent(
                    onOpenDrawer = openDrawer,
                    onNavigateToLogin = {
                        NavigationController.navigateTo(AuthLoginScreen)
                    },
                )
            },
        )
}
