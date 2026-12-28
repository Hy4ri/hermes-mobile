package com.m57.hermescontrol.ui.settings

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.assistant.AssistantLaunchMode
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.settings.components.AssistantLaunchSection
import com.m57.hermescontrol.ui.settings.components.BehaviorSection
import com.m57.hermescontrol.ui.settings.components.NotificationsSection
import com.m57.hermescontrol.ui.settings.components.SettingsGroupHeader

@Preview(name = "Light", widthDp = 360, heightDp = 1240)
@Preview(name = "Dark", widthDp = 360, heightDp = 1240, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow large text", widthDp = 320, heightDp = 2500, fontScale = 1.5f)
@Preview(name = "Narrow Arabic large text", widthDp = 320, heightDp = 2500, fontScale = 1.5f, locale = "ar")
@Composable
private fun BehaviorSectionPreview() {
    HermesControlTheme {
        Surface {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column {
                    SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_session))
                    BehaviorSection(
                        keepScreenAwake = false,
                        onKeepScreenAwakeChange = {},
                        autoReconnect = true,
                        onAutoReconnectChange = {},
                        keepConnectedInBackground = false,
                        onKeepConnectedInBackgroundChange = {},
                        restoreLastSession = false,
                        onRestoreLastSessionChange = {},
                    )
                }
                Column {
                    SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_assistant))
                    AssistantLaunchSection(
                        assistantLaunchMode = AssistantLaunchMode.OPEN_CHAT,
                        onAssistantLaunchModeChange = {},
                    )
                }
                Column {
                    SettingsGroupHeader(title = stringResource(R.string.settings_notifications_group_alerts))
                    NotificationsSection(
                        notifySessionCompletions = true,
                        onNotifySessionCompletionsChange = {},
                        notifyCronCompletions = true,
                        onNotifyCronCompletionsChange = {},
                        notifyCronAcrossConnections = false,
                        onNotifyCronAcrossConnectionsChange = {},
                        notifyKanbanAlerts = true,
                        onNotifyKanbanAlertsChange = {},
                        notifySubagentCompletions = true,
                        onNotifySubagentCompletionsChange = {},
                        notifySessionPushOnly = true,
                        onNotifySessionPushOnlyChange = {},
                        pushEndpointRegistered = true,
                    )
                }
            }
        }
    }
}

@Preview(name = "Push only unregistered", widthDp = 360, heightDp = 760)
@Composable
private fun NotificationsPushOnlyUnregisteredPreview() {
    HermesControlTheme {
        Surface {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                SettingsGroupHeader(title = stringResource(R.string.settings_notifications_group_alerts))
                NotificationsSection(
                    notifySessionCompletions = true,
                    onNotifySessionCompletionsChange = {},
                    notifyCronCompletions = false,
                    onNotifyCronCompletionsChange = {},
                    notifyCronAcrossConnections = false,
                    onNotifyCronAcrossConnectionsChange = {},
                    notifyKanbanAlerts = true,
                    onNotifyKanbanAlertsChange = {},
                    notifySubagentCompletions = false,
                    onNotifySubagentCompletionsChange = {},
                    notifySessionPushOnly = true,
                    onNotifySessionPushOnlyChange = {},
                    pushEndpointRegistered = false,
                )
            }
        }
    }
}
