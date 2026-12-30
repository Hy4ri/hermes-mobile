package com.m57.hermescontrol.ui.settings.components

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.m57.hermescontrol.R
import com.m57.hermescontrol.assistant.AssistantLaunchMode
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.notification.ChatNotificationService
import com.m57.hermescontrol.notification.MAX_MONITORED_BOARDS
import com.m57.hermescontrol.ui.common.ExpressiveChoiceRow
import com.m57.hermescontrol.ui.settings.SectionCard
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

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

@Composable
internal fun AssistantLaunchSection(
    assistantLaunchMode: AssistantLaunchMode,
    onAssistantLaunchModeChange: (AssistantLaunchMode) -> Unit,
) {
    SectionCard {
        Text(
            text = stringResource(R.string.settings_assistant_launch_title),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text =
                stringResource(
                    when (assistantLaunchMode) {
                        AssistantLaunchMode.LIVE_VOICE -> R.string.settings_assistant_launch_desc_live_voice
                        AssistantLaunchMode.NEW_CHAT -> R.string.settings_assistant_launch_desc_new_chat
                        AssistantLaunchMode.OPEN_CHAT -> R.string.settings_assistant_launch_desc_open_chat
                    },
                ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        ExpressiveChoiceRow(
            options =
                listOf(
                    stringResource(R.string.settings_assistant_launch_live_voice),
                    stringResource(R.string.settings_assistant_launch_new_chat),
                    stringResource(R.string.settings_assistant_launch_open_chat),
                ),
            selectedIndex = AssistantLaunchMode.entries.indexOf(assistantLaunchMode),
            onSelect = { onAssistantLaunchModeChange(AssistantLaunchMode.entries[it]) },
            modifier = Modifier.fillMaxWidth().testTag("assistant_launch_mode_selector"),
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
    kanbanHasActiveBoards: Boolean = false,
    keepConnectedInBackground: Boolean = false,
    notifySubagentCompletions: Boolean = true,
    onNotifySubagentCompletionsChange: (Boolean) -> Unit = {},
    notifySessionPushOnly: Boolean = false,
    onNotifySessionPushOnlyChange: (Boolean) -> Unit = {},
    pushEndpointRegistered: Boolean = false,
) {
    val context = LocalContext.current
    val sessionCompletionsLabel = stringResource(R.string.settings_notify_session_completions_title)
    val subagentCompletionsLabel = stringResource(R.string.settings_notify_subagent_completions_title)
    val sessionPushOnlyLabel = stringResource(R.string.settings_notify_session_push_only_title)
    val cronCompletionsLabel = stringResource(R.string.settings_notify_cron_completions_title)
    val acrossConnectionsLabel = stringResource(R.string.settings_notify_cron_across_connections_title)
    val kanbanAlertsLabel = stringResource(R.string.settings_notify_kanban_alerts_title)
    val showSubagentCompletions = notifySessionCompletions
    val showSessionPushOnly = notifySessionCompletions && (pushEndpointRegistered || notifySessionPushOnly)
    val sessionPushOnlyActive = notifySessionCompletions && notifySessionPushOnly && pushEndpointRegistered
    val sessionNeedsConnection = notifySessionCompletions && !sessionPushOnlyActive
    var pendingNotificationEnable by remember { mutableStateOf<(() -> Unit)?>(null) }
    val preview = LocalInspectionMode.current
    var androidState by remember(context, preview) { mutableStateOf(if (preview) null else androidAlertState(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (!preview) androidState = androidAlertState(context)
    }
    val connected =
        if (preview) {
            true
        } else {
            val connection by HermesWsClient.connectionStatus.collectAsStateWithLifecycle()
            connection == ConnectionStatus.CONNECTED
        }
    val statusText =
        androidState ?: when {
            notifyKanbanAlerts &&
                !kanbanHasActiveBoards &&
                !keepConnectedInBackground &&
                !sessionNeedsConnection &&
                !notifyCronCompletions -> {
                R.string.settings_notification_kanban_needs_connection
            }

            (sessionNeedsConnection || notifyCronCompletions || (notifyKanbanAlerts && kanbanHasActiveBoards)) &&
                !connected -> {
                R.string.settings_notification_gateway_disconnected
            }

            else -> {
                null
            }
        }

    // Turning background completion alerts on needs POST_NOTIFICATIONS (Android
    // 13+). Gate here so enabling never lands in a state where the OS silently
    // blocks what the user just asked for. Denial reverts the toggle.
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val onGranted = pendingNotificationEnable
            pendingNotificationEnable = null
            if (granted) onGranted?.invoke()
            if (!preview) androidState = androidAlertState(context)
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

    val totalItems =
        3 +
            (if (showSubagentCompletions) 1 else 0) +
            (if (showSessionPushOnly) 1 else 0) +
            (if (notifyCronCompletions) 1 else 0)
    var nextIndex = 0

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        statusText?.let {
            Text(
                text = stringResource(it),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (androidState != null) {
            TextButton(onClick = {
                val intent =
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                context.startActivity(intent)
            }) {
                Text(stringResource(R.string.settings_notification_open_android))
            }
        }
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
        if (showSubagentCompletions) {
            SettingsSegmentedSwitchItem(
                title = subagentCompletionsLabel,
                subtitle = stringResource(R.string.settings_notify_subagent_completions_desc),
                checked = notifySubagentCompletions,
                onCheckedChange = onNotifySubagentCompletionsChange,
                index = nextIndex++,
                count = totalItems,
                switchContentDescription = subagentCompletionsLabel,
            )
        }
        if (showSessionPushOnly) {
            SettingsSegmentedSwitchItem(
                title = sessionPushOnlyLabel,
                subtitle =
                    stringResource(
                        if (pushEndpointRegistered) {
                            R.string.settings_notify_session_push_only_desc
                        } else {
                            R.string.settings_notify_session_push_only_unregistered_desc
                        },
                    ),
                checked = notifySessionPushOnly,
                onCheckedChange = onNotifySessionPushOnlyChange,
                index = nextIndex++,
                count = totalItems,
                switchContentDescription = sessionPushOnlyLabel,
            )
        }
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
            subtitle = stringResource(R.string.settings_notify_kanban_alerts_desc, MAX_MONITORED_BOARDS),
            checked = notifyKanbanAlerts,
            onCheckedChange = onNotifyKanbanAlertsChange,
            index = nextIndex,
            count = totalItems,
            switchContentDescription = kanbanAlertsLabel,
        )
    }
}

private fun androidAlertState(context: Context): Int? {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
        return R.string.settings_notification_android_blocked
    }
    val manager = context.getSystemService(NotificationManager::class.java) ?: return null
    val alerts = manager.getNotificationChannel(ChatNotificationService.CHAT_CHANNEL_ID)
    return R.string.settings_notification_channel_blocked.takeIf {
        alerts?.importance ==
            NotificationManager.IMPORTANCE_NONE
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ChatTopBarSection(
    showArtifactsButton: Boolean,
    onShowArtifactsButtonChange: (Boolean) -> Unit,
    showActivityBell: Boolean,
    onShowActivityBellChange: (Boolean) -> Unit,
) {
    val artifactsLabel = stringResource(R.string.settings_chat_artifacts_button_title)
    val bellLabel = stringResource(R.string.settings_chat_activity_bell_title)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SettingsSegmentedSwitchItem(
            title = artifactsLabel,
            subtitle = stringResource(R.string.settings_chat_artifacts_button_desc),
            checked = showArtifactsButton,
            onCheckedChange = onShowArtifactsButtonChange,
            index = 0,
            count = 2,
            switchContentDescription = artifactsLabel,
            modifier = Modifier.testTag("settings_chat_artifacts_button_switch"),
        )
        SettingsSegmentedSwitchItem(
            title = bellLabel,
            subtitle = stringResource(R.string.settings_chat_activity_bell_desc),
            checked = showActivityBell,
            onCheckedChange = onShowActivityBellChange,
            index = 1,
            count = 2,
            switchContentDescription = bellLabel,
            modifier = Modifier.testTag("settings_chat_activity_bell_switch"),
        )
    }
}

@Composable
internal fun StartScreenSection(
    defaultStartScreen: DefaultStartScreen,
    onDefaultStartScreenChange: (DefaultStartScreen) -> Unit,
) {
    SectionCard {
        Text(
            text = stringResource(R.string.settings_default_start_screen_title),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.settings_default_start_screen_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        ExpressiveChoiceRow(
            options =
                listOf(
                    stringResource(R.string.settings_default_start_screen_chat),
                    stringResource(R.string.settings_default_start_screen_history),
                ),
            selectedIndex = DefaultStartScreen.entries.indexOf(defaultStartScreen),
            onSelect = { onDefaultStartScreenChange(DefaultStartScreen.entries[it]) },
            modifier = Modifier.fillMaxWidth().testTag("default_start_screen_selector"),
        )
    }
}
