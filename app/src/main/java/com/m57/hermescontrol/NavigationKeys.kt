package com.m57.hermescontrol

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation depth can be resolved without loading every dashboard composable in ScreenRegistry. */
interface PrimaryScreen : NavKey

@Serializable data object LandingScreen : NavKey

@Serializable data object AuthLoginScreen : NavKey

@Serializable data object AddGatewayScreen : NavKey

@Serializable data object PhoneBotsScreen : NavKey

@Serializable data object ChatScreen : PrimaryScreen

@Serializable data object SettingsScreen : PrimaryScreen

@Serializable data object SkillsScreen : PrimaryScreen

@Serializable data object CronJobsScreen : PrimaryScreen

@Serializable data object GatewayScreen : PrimaryScreen

@Serializable data object HistoryScreen : PrimaryScreen

@Serializable data object ProjectsScreen : PrimaryScreen

@Serializable data object ProfilesScreen : PrimaryScreen

@Serializable data object BotsScreen : PrimaryScreen

@Serializable data class HostedRoomsKey(
    val roomId: String? = null,
) : NavKey

@Serializable data class GroupChatKey(
    val groupName: String,
) : NavKey

@Serializable data object ToolsetsScreen : PrimaryScreen

@Serializable data class ToolsetDetailKey(
    val name: String,
    val label: String? = null,
) : NavKey

@Serializable data class MemoryProviderDetailKey(
    val name: String,
    val label: String? = null,
) : NavKey

@Serializable data object AchievementsScreen : PrimaryScreen

@Serializable data object ConfigScreen : PrimaryScreen

@Serializable data object ConnectorsScreen : PrimaryScreen

@Serializable data object MemoryScreen : PrimaryScreen

@Serializable data object WebhooksScreen : PrimaryScreen

@Serializable data object ModelScreen : PrimaryScreen

@Serializable data object LocalModelsScreen : PrimaryScreen

@Serializable data object PairingScreen : PrimaryScreen

@Serializable data object LogsScreen : PrimaryScreen

@Serializable data object PluginsScreen : PrimaryScreen

@Serializable data object ChannelsScreen : PrimaryScreen

@Serializable data object KeysScreen : PrimaryScreen

@Serializable data object SystemScreen : PrimaryScreen

@Serializable data object KanbanScreen : PrimaryScreen

@Serializable data class KanbanTaskDetailKey(
    val boardSlug: String,
    val taskId: String,
) : NavKey

@Serializable data object ProvidersScreen : PrimaryScreen

@Serializable data object AnalyticsScreen : PrimaryScreen

@Serializable data object BillingScreen : PrimaryScreen

@Serializable data object FilesScreen : PrimaryScreen

// ── Settings drill-down sub-pages ──────────────────────────────────────

@Serializable data object SettingsConnection : NavKey

@Serializable data object SettingsAppearance : NavKey

@Serializable data object PetScreen : NavKey

@Serializable data object PetGalleryScreen : NavKey

@Serializable data object SettingsLanguage : NavKey

@Serializable data object SettingsChat : NavKey

@Serializable data object SettingsBehavior : NavKey

@Serializable data object SettingsNotifications : NavKey

@Serializable data object SettingsSecurity : NavKey

@Serializable data object SettingsVault : NavKey

@Serializable data object SettingsAbout : NavKey

@Serializable data object ConnectionsScreen : PrimaryScreen

@Serializable data object ClientCertificatesScreen : NavKey

// ── Petdex (issue #2005) ───────────────────────────────────────────────

@Serializable data object PetCreateScreen : NavKey
