package com.m57.hermescontrol.ui.cron

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.notification.NotificationChannels
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/** True only when the user asked for cron alerts and Android would drop them. */
internal fun cronAlertsBlocked(
    alertsEnabled: Boolean,
    appNotificationsAllowed: Boolean,
    channelImportance: Int?,
): Boolean =
    alertsEnabled &&
        (!appNotificationsAllowed || channelImportance == NotificationManager.IMPORTANCE_NONE)

private fun cronAlertsBlocked(context: Context): Boolean =
    cronAlertsBlocked(
        alertsEnabled = AuthManager.isNotifyCronCompletions(),
        appNotificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled(),
        channelImportance =
            context
                .getSystemService(NotificationManager::class.java)
                ?.getNotificationChannel(NotificationChannels.AUTOMATIONS)
                ?.importance,
    )

/** Re-checked on resume, so the notice leaves when the user returns from Android settings. */
@Composable
internal fun rememberCronAlertsBlocked(): Boolean {
    val context = LocalContext.current
    var blocked by remember(context) { mutableStateOf(cronAlertsBlocked(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { blocked = cronAlertsBlocked(context) }
    return blocked
}

@Composable
internal fun CronAlertsBlockedNotice(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val spacing = LocalSpacing.current
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(spacing.md)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = LocalHermesStatusColors.current.warning,
                )
                Text(
                    text = stringResource(R.string.cron_alerts_blocked),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(stringResource(R.string.settings_notification_open_android))
            }
        }
    }
}
