package com.m57.hermescontrol.ui.settings.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.m57.hermescontrol.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BehaviorSection(
    keepScreenAwake: Boolean,
    onKeepScreenAwakeChange: (Boolean) -> Unit,
    autoReconnect: Boolean,
    onAutoReconnectChange: (Boolean) -> Unit,
    keepConnectedInBackground: Boolean,
    onKeepConnectedInBackgroundChange: (Boolean) -> Unit,
    restoreLastSession: Boolean,
    onRestoreLastSessionChange: (Boolean) -> Unit,
) {
    val keepAwakeLabel = stringResource(R.string.settings_keep_screen_awake_title)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SettingsSegmentedSwitchItem(
            title = keepAwakeLabel,
            subtitle = stringResource(R.string.settings_keep_screen_awake_desc),
            checked = keepScreenAwake,
            onCheckedChange = onKeepScreenAwakeChange,
            index = 0,
            count = 4,
            switchContentDescription = keepAwakeLabel,
        )
        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_item_auto_reconnect),
            subtitle = stringResource(R.string.settings_desc_auto_reconnect),
            checked = autoReconnect,
            onCheckedChange = onAutoReconnectChange,
            index = 1,
            count = 4,
        )
        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_keep_connected_in_background_title),
            subtitle = stringResource(R.string.settings_keep_connected_in_background_desc),
            checked = keepConnectedInBackground,
            onCheckedChange = onKeepConnectedInBackgroundChange,
            index = 2,
            count = 4,
        )
        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_item_restore_session),
            subtitle = stringResource(R.string.settings_desc_restore_session),
            checked = restoreLastSession,
            onCheckedChange = onRestoreLastSessionChange,
            index = 3,
            count = 4,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NotificationsSection(
    notifySessionCompletions: Boolean,
    onNotifySessionCompletionsChange: (Boolean) -> Unit,
    notifyCronCompletions: Boolean,
    onNotifyCronCompletionsChange: (Boolean) -> Unit,
    notifyCronAcrossConnections: Boolean,
    onNotifyCronAcrossConnectionsChange: (Boolean) -> Unit,
    notifyKanbanAlerts: Boolean,
    onNotifyKanbanAlertsChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val sessionCompletionsLabel = stringResource(R.string.settings_notify_session_completions_title)
    val cronCompletionsLabel = stringResource(R.string.settings_notify_cron_completions_title)
    val acrossConnectionsLabel = stringResource(R.string.settings_notify_cron_across_connections_title)
    val kanbanAlertsLabel = stringResource(R.string.settings_notify_kanban_alerts_title)
    var pendingNotificationEnable by remember { mutableStateOf<(() -> Unit)?>(null) }

    // Turning background completion alerts on needs POST_NOTIFICATIONS (Android
    // 13+). Gate here so enabling never lands in a state where the OS silently
    // blocks what the user just asked for. Denial reverts the toggle.
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val onGranted = pendingNotificationEnable
            pendingNotificationEnable = null
            if (granted) onGranted?.invoke()
        }
    val toggleWithNotificationPermission: (Boolean, (Boolean) -> Unit) -> Unit = { enabled, onChange ->
        if (!enabled) {
            onChange(false)
        } else {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            val granted =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, permission) ==
                    PackageManager.PERMISSION_GRANTED
            if (granted) {
                onChange(true)
            } else {
                pendingNotificationEnable = { onChange(true) }
                permissionLauncher.launch(permission)
            }
        }
    }

    val totalItems = if (notifyCronCompletions) 4 else 3
    var nextIndex = 0

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SettingsSegmentedSwitchItem(
            title = sessionCompletionsLabel,
            subtitle = stringResource(R.string.settings_notify_session_completions_desc),
            checked = notifySessionCompletions,
            onCheckedChange = { enabled ->
                toggleWithNotificationPermission(enabled, onNotifySessionCompletionsChange)
            },
            index = nextIndex++,
            count = totalItems,
            switchContentDescription = sessionCompletionsLabel,
        )
        SettingsSegmentedSwitchItem(
            title = cronCompletionsLabel,
            subtitle = stringResource(R.string.settings_notify_cron_completions_desc),
            checked = notifyCronCompletions,
            onCheckedChange = { enabled ->
                toggleWithNotificationPermission(enabled, onNotifyCronCompletionsChange)
            },
            index = nextIndex++,
            count = totalItems,
            switchContentDescription = cronCompletionsLabel,
        )
        if (notifyCronCompletions) {
            SettingsSegmentedSwitchItem(
                title = acrossConnectionsLabel,
                subtitle = stringResource(R.string.settings_notify_cron_across_connections_desc),
                checked = notifyCronAcrossConnections,
                onCheckedChange = { enabled ->
                    toggleWithNotificationPermission(enabled, onNotifyCronAcrossConnectionsChange)
                },
                index = nextIndex++,
                count = totalItems,
                switchContentDescription = acrossConnectionsLabel,
            )
        }
        SettingsSegmentedSwitchItem(
            title = kanbanAlertsLabel,
            subtitle = stringResource(R.string.settings_notify_kanban_alerts_desc),
            checked = notifyKanbanAlerts,
            onCheckedChange = onNotifyKanbanAlertsChange,
            index = nextIndex,
            count = totalItems,
            switchContentDescription = kanbanAlertsLabel,
        )
    }
}
