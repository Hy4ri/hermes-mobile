package com.m57.hermescontrol.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.AchievementsScreen
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ScreenRegistry
import com.m57.hermescontrol.SettingsAbout
import com.m57.hermescontrol.SettingsAppearance
import com.m57.hermescontrol.SettingsBehavior
import com.m57.hermescontrol.SettingsChat
import com.m57.hermescontrol.SettingsConnection
import com.m57.hermescontrol.SettingsNotifications
import com.m57.hermescontrol.SettingsSecurity
import com.m57.hermescontrol.SettingsSidebar
import com.m57.hermescontrol.SettingsVault
import com.m57.hermescontrol.applock.LocalAppLockController
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.wrapped.Wrapped2026Notice
import com.m57.hermescontrol.notification.push.ConnectorPushManager
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.profilelock.ProfileLockCard
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.chat.label
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.languageLabel
import com.m57.hermescontrol.ui.settings.components.KO_FI_URL
import com.m57.hermescontrol.ui.settings.components.SettingsGroupHeader
import com.m57.hermescontrol.ui.settings.components.label
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    onOpenDrawer: (() -> Unit)? = null,
    onNavigateToLogin: () -> Unit = {},
    onLogout: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel { SettingsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val liveChatFontScale by AuthManager.chatFontScaleFlow.collectAsStateWithLifecycle()
    val profileLocked =
        ProfileLock.state
            .collectAsStateWithLifecycle()
            .value.locked
    val appLockEnabled =
        LocalAppLockController.current
            ?.session
            ?.policy
            ?.enabled == true
    val context = LocalContext.current

    val effectiveState = state.copy(chatFontScale = liveChatFontScale)
    val sections =
        settingsSections(
            state = effectiveState,
            profileLocked = profileLocked,
            appLockEnabled = appLockEnabled,
            onSupportClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KO_FI_URL)))
                }
            },
            onRecapClick = { Wrapped2026Notice.openManually() },
        )

    HermesScaffold(
        title = { Text(stringResource(R.string.screen_settings)) },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
    ) {
        Column(
            modifier =
                modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (profileLocked) {
                ProfileLockCard()
            }
            SettingsHubContent(sections = sections)
        }
    }
}

@Composable
internal fun SettingsHubContent(
    sections: List<SettingsSection>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        sections.forEach { section ->
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingsGroupHeader(title = section.title)
                SettingsCategoryCard(items = section.items)
            }
        }
    }
}

internal data class SettingsSection(
    val title: String,
    val items: List<SettingsRow>,
)

internal data class SettingsRow(
    val icon: ImageVector,
    val label: String,
    val summary: String? = null,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsCategoryCard(
    items: List<SettingsRow>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        items.forEachIndexed { index, row ->
            ListItem(
                onClick = row.onClick,
                modifier = Modifier.fillMaxWidth(),
                shapes = ListItemDefaults.segmentedShapes(index = index, count = items.size),
                colors = ListItemDefaults.segmentedColors(),
                leadingContent = {
                    Icon(
                        imageVector = row.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                content = {
                    Text(
                        text = row.label,
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                supportingContent =
                    row.summary?.let { summary ->
                        {
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                trailingContent = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
    }
}

@Composable
internal fun InfoRow(
    label: String,
    value: String,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SectionCard(content: @Composable () -> Unit) {
    val colors = ListItemDefaults.segmentedColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.containerColor,
        contentColor = colors.contentColor,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun connectionSummary(state: SettingsUiState): String {
    if (state.profiles.isEmpty()) {
        return stringResource(R.string.settings_summary_not_configured)
    }
    val activeName =
        state.profiles.firstOrNull { it.id == state.selectedProfileId }?.name
            ?: state.profiles.firstOrNull()?.name
    return if (!activeName.isNullOrBlank()) {
        stringResource(R.string.settings_summary_profile_active, activeName, state.profiles.size)
    } else {
        stringResource(R.string.settings_summary_profiles, state.profiles.size)
    }
}

@Composable
private fun securitySummary(
    profileLocked: Boolean,
    appLockEnabled: Boolean,
): String =
    when {
        profileLocked -> stringResource(R.string.settings_summary_security_profile_locked)
        appLockEnabled -> stringResource(R.string.settings_summary_security_app_lock_on)
        else -> stringResource(R.string.settings_summary_security_default)
    }

@Composable
private fun appearanceSummary(state: SettingsUiState): String {
    val mode =
        when (state.themePreference) {
            ThemePreference.SYSTEM -> stringResource(R.string.settings_summary_theme_system)
            ThemePreference.LIGHT -> stringResource(R.string.settings_summary_theme_light)
            ThemePreference.DARK -> stringResource(R.string.settings_summary_theme_dark)
        }
    val style =
        if (state.useDynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            stringResource(R.string.settings_item_use_dynamic_colors)
        } else {
            state.themePreset.label()
        }
    return stringResource(R.string.settings_summary_appearance_detail, mode, style)
}

@Composable
private fun chatSummary(state: SettingsUiState): String {
    val scalePercent = (state.chatFontScale * 100f).roundToInt()
    val busyMode = state.busySendMode.label()
    return stringResource(R.string.settings_summary_chat_detail, scalePercent, busyMode)
}

@Composable
private fun notificationsSummary(state: SettingsUiState): String {
    val preview = LocalInspectionMode.current
    val registeredEndpoints by ConnectorPushManager.registeredEndpoints.collectAsStateWithLifecycle()
    val pushEndpointRegistered =
        if (preview) {
            false
        } else {
            val scope = AuthManager.currentDataScope()
            remember(scope, registeredEndpoints) {
                scope != null && ConnectorPushManager.hasRegisteredEndpoint(scope)
            }
        }
    val showSubagentCompletions = state.notifySessionCompletions
    val showPushOnly = state.notifySessionCompletions && (pushEndpointRegistered || state.notifySessionPushOnly)
    val total =
        3 +
            (if (showSubagentCompletions) 1 else 0) +
            (if (showPushOnly) 1 else 0) +
            (if (state.notifyCronCompletions) 1 else 0)
    val enabled =
        listOf(
            state.notifySessionCompletions,
            showSubagentCompletions && state.notifySubagentCompletions,
            showPushOnly && state.notifySessionPushOnly,
            state.notifyCronCompletions,
            state.notifyCronCompletions && state.notifyCronAcrossConnections,
            state.notifyKanbanAlerts,
        ).count { it }
    return if (enabled == 0) {
        stringResource(R.string.settings_summary_notifications_off)
    } else {
        stringResource(R.string.settings_summary_notifications_count, enabled, total)
    }
}

@Composable
private fun behaviorSummary(state: SettingsUiState): String {
    val lang = languageLabel(state.appLanguage)
    val activeCount =
        listOf(
            state.keepScreenAwake,
            state.autoReconnect,
            state.keepConnectedInBackground,
            state.restoreLastSession,
        ).count { it }
    return if (activeCount == 0) {
        lang
    } else {
        stringResource(R.string.settings_summary_behavior_active, lang, activeCount)
    }
}

@Composable
private fun sidebarSummary(state: SettingsUiState): String {
    val hiddenCount = state.hiddenSidebarEntries.count { id -> id in ScreenRegistry.HIDEABLE_SIDEBAR_IDS }
    return if (hiddenCount == 0) {
        stringResource(R.string.settings_summary_sidebar_all_shown)
    } else {
        stringResource(R.string.settings_summary_sidebar_hidden_count, hiddenCount)
    }
}

@Composable
internal fun settingsSections(
    state: SettingsUiState,
    profileLocked: Boolean,
    appLockEnabled: Boolean = false,
    showSupportRow: Boolean = true,
    onSupportClick: () -> Unit = {},
    onRecapClick: (() -> Unit)? = null,
): List<SettingsSection> {
    val workspaceItems =
        listOfNotNull(
            SettingsRow(
                icon = Icons.Filled.Dns,
                label = stringResource(R.string.settings_sec_connection),
                summary = connectionSummary(state),
                onClick = { NavigationController.navigateTo(SettingsConnection) },
            ).takeUnless { profileLocked },
            SettingsRow(
                icon = Icons.Filled.Shield,
                label = stringResource(R.string.settings_sec_security),
                summary = securitySummary(profileLocked, appLockEnabled),
                onClick = { NavigationController.navigateTo(SettingsSecurity) },
            ),
            SettingsRow(
                icon = Icons.Filled.Lock,
                label = stringResource(R.string.settings_sec_vault),
                summary = stringResource(R.string.settings_summary_vault),
                onClick = { NavigationController.navigateTo(SettingsVault) },
            ).takeUnless { profileLocked },
        )

    val experienceItems =
        listOf(
            SettingsRow(
                icon = Icons.Filled.Palette,
                label = stringResource(R.string.settings_sec_appearance),
                summary = appearanceSummary(state),
                onClick = { NavigationController.navigateTo(SettingsAppearance) },
            ),
            SettingsRow(
                icon = Icons.Filled.ChatBubbleOutline,
                label = stringResource(R.string.settings_sec_chat),
                summary = chatSummary(state),
                onClick = { NavigationController.navigateTo(SettingsChat) },
            ),
            SettingsRow(
                icon = Icons.Filled.Notifications,
                label = stringResource(R.string.settings_sec_notifications),
                summary = notificationsSummary(state),
                onClick = { NavigationController.navigateTo(SettingsNotifications) },
            ),
            SettingsRow(
                icon = Icons.Filled.Tune,
                label = stringResource(R.string.settings_sec_general),
                summary = behaviorSummary(state),
                onClick = { NavigationController.navigateTo(SettingsBehavior) },
            ),
            SettingsRow(
                icon = Icons.AutoMirrored.Filled.ViewSidebar,
                label = stringResource(R.string.settings_sidebar_title),
                summary = sidebarSummary(state),
                onClick = { NavigationController.navigateTo(SettingsSidebar) },
            ),
        )

    val appItems =
        listOfNotNull(
            SettingsRow(
                icon = Icons.Filled.EmojiEvents,
                label = stringResource(R.string.screen_achievements),
                summary = stringResource(R.string.settings_summary_achievements),
                onClick = { NavigationController.navigateTo(AchievementsScreen) },
            ),
            SettingsRow(
                icon = Icons.Filled.Info,
                label = stringResource(R.string.settings_sec_about),
                summary = "v${BuildConfig.VERSION_NAME}",
                onClick = { NavigationController.navigateTo(SettingsAbout) },
            ),
            onRecapClick?.let { click ->
                SettingsRow(
                    icon = Icons.Filled.DateRange,
                    label = stringResource(R.string.wrapped_2026_settings_title),
                    summary = stringResource(R.string.wrapped_2026_settings_summary),
                    onClick = click,
                )
            },
            SettingsRow(
                icon = Icons.Filled.FavoriteBorder,
                label = stringResource(R.string.settings_support_title),
                summary = stringResource(R.string.settings_summary_support),
                onClick = onSupportClick,
            ).takeIf { showSupportRow },
        )

    return listOf(
        SettingsSection(
            title = stringResource(R.string.settings_group_workspace),
            items = workspaceItems,
        ),
        SettingsSection(
            title = stringResource(R.string.settings_group_experience),
            items = experienceItems,
        ),
        SettingsSection(
            title = stringResource(R.string.settings_group_app),
            items = appItems,
        ),
    )
}

@Composable
internal fun settingsRows(
    state: SettingsUiState,
    profileLocked: Boolean,
): List<SettingsRow> =
    settingsSections(
        state = state,
        profileLocked = profileLocked,
        showSupportRow = false,
    ).flatMap { it.items }
