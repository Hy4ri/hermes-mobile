package com.m57.hermescontrol.ui.settings.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.settings.SectionCard
import com.m57.hermescontrol.ui.common.ExpressiveSwitch as Switch

@Composable
internal fun BehaviorSection(
    keepScreenAwake: Boolean,
    onKeepScreenAwakeChange: (Boolean) -> Unit,
    autoReconnect: Boolean,
    onAutoReconnectChange: (Boolean) -> Unit,
    keepConnectedInBackground: Boolean,
    onKeepConnectedInBackgroundChange: (Boolean) -> Unit,
    notifySessionCompletions: Boolean,
    onNotifySessionCompletionsChange: (Boolean) -> Unit,
    notifyCronCompletions: Boolean,
    onNotifyCronCompletionsChange: (Boolean) -> Unit,
    notifyCronAcrossConnections: Boolean,
    onNotifyCronAcrossConnectionsChange: (Boolean) -> Unit,
    notifyKanbanAlerts: Boolean,
    onNotifyKanbanAlertsChange: (Boolean) -> Unit,
    restoreLastSession: Boolean,
    onRestoreLastSessionChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val keepAwakeLabel = stringResource(R.string.settings_keep_screen_awake_title)
    val sessionCompletionsLabel = stringResource(R.string.settings_notify_session_completions_title)
    val cronCompletionsLabel = stringResource(R.string.settings_notify_cron_completions_title)
    val kanbanAlertsLabel = stringResource(R.string.settings_notify_kanban_alerts_title)
    var pendingNotificationEnable by remember { mutableStateOf<(() -> Unit)?>(null) }
    // Turning background completion alerts on needs POST_NOTIFICATIONS (Android
    // 13+). The chat screen requests it on open, but the toggles live in
    // Settings — gate here so enabling never lands in a state where the OS
    // silently blocks what the user just asked for. Denial reverts the toggle.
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
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_keep_screen_awake_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_keep_screen_awake_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = keepScreenAwake,
                onCheckedChange = onKeepScreenAwakeChange,
                modifier =
                    Modifier.semantics {
                        contentDescription = keepAwakeLabel
                    },
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_item_auto_reconnect),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_desc_auto_reconnect),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = autoReconnect,
                onCheckedChange = onAutoReconnectChange,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_keep_connected_in_background_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_keep_connected_in_background_desc),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = keepConnectedInBackground,
                onCheckedChange = onKeepConnectedInBackgroundChange,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_notify_session_completions_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_notify_session_completions_desc),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = notifySessionCompletions,
                onCheckedChange = { enabled ->
                    toggleWithNotificationPermission(enabled, onNotifySessionCompletionsChange)
                },
                modifier = Modifier.semantics { contentDescription = sessionCompletionsLabel },
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_notify_cron_completions_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_notify_cron_completions_desc),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = notifyCronCompletions,
                onCheckedChange = { enabled ->
                    toggleWithNotificationPermission(enabled, onNotifyCronCompletionsChange)
                },
                modifier = Modifier.semantics { contentDescription = cronCompletionsLabel },
            )
        }

        if (notifyCronCompletions) {
            Spacer(modifier = Modifier.height(12.dp))
            val acrossConnectionsLabel = stringResource(R.string.settings_notify_cron_across_connections_title)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(acrossConnectionsLabel, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = stringResource(R.string.settings_notify_cron_across_connections_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = notifyCronAcrossConnections,
                    onCheckedChange = { enabled ->
                        toggleWithNotificationPermission(enabled, onNotifyCronAcrossConnectionsChange)
                    },
                    modifier = Modifier.semantics { contentDescription = acrossConnectionsLabel },
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_notify_kanban_alerts_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_notify_kanban_alerts_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = notifyKanbanAlerts,
                onCheckedChange = onNotifyKanbanAlertsChange,
                modifier = Modifier.semantics { contentDescription = kanbanAlertsLabel },
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_item_restore_session),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_desc_restore_session),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = restoreLastSession,
                onCheckedChange = onRestoreLastSessionChange,
            )
        }
    }
}
