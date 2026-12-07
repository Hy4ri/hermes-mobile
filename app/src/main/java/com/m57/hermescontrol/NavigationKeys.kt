package com.m57.hermescontrol

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object LandingScreen : NavKey

@Serializable data object AuthLoginScreen : NavKey

@Serializable data object AddGatewayScreen : NavKey

@Serializable data object ChatScreen : NavKey

@Serializable data object SettingsScreen : NavKey

@Serializable data object SkillsScreen : NavKey

@Serializable data object CronJobsScreen : NavKey

@Serializable data object GatewayScreen : NavKey

@Serializable data object HistoryScreen : NavKey

@Serializable data object ProjectsScreen : NavKey

@Serializable data object ProfilesScreen : NavKey

@Serializable data object BotsScreen : NavKey

@Serializable data class HostedRoomsKey(
    val roomId: String? = null,
) : NavKey

@Serializable data class GroupChatKey(
    val groupName: String,
) : NavKey

@Serializable data object ToolsetsScreen : NavKey

@Serializable data class ToolsetDetailKey(
    val name: String,
    val label: String? = null,
) : NavKey

@Serializable data class MemoryProviderDetailKey(
    val name: String,
    val label: String? = null,
) : NavKey

@Serializable data object AchievementsScreen : NavKey

@Serializable data object ConfigScreen : NavKey

@Serializable data object ConnectorsScreen : NavKey

@Serializable data object MemoryScreen : NavKey

@Serializable data object WebhooksScreen : NavKey

@Serializable data object ModelScreen : NavKey

@Serializable data object LocalModelsScreen : NavKey

@Serializable data object PairingScreen : NavKey

@Serializable data object LogsScreen : NavKey

@Serializable data object PluginsScreen : NavKey

@Serializable data object ChannelsScreen : NavKey

@Serializable data object KeysScreen : NavKey

@Serializable data object SystemScreen : NavKey

@Serializable data object KanbanScreen : NavKey

@Serializable data class KanbanTaskDetailKey(
    val boardSlug: String,
    val taskId: String,
) : NavKey

@Serializable data object ProvidersScreen : NavKey

@Serializable data object AnalyticsScreen : NavKey

@Serializable data object BillingScreen : NavKey

@Serializable data object FilesScreen : NavKey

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

@Serializable data object SettingsSupporterPack : NavKey

@Serializable data object ConnectionsScreen : NavKey

@Serializable data object ClientCertificatesScreen : NavKey

// ── Petdex (issue #2005) ───────────────────────────────────────────────

@Serializable data object PetCreateScreen : NavKey
