package com.m57.hermescontrol.notification

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.m57.hermescontrol.CronJobsScreen
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.profilelock.ProfileLock

internal data class CronGatewayTarget(
    val profileId: String,
    val baseUrl: String,
    val activeProfileId: String,
) {
    fun notificationIntent(context: Context): Intent =
        Intent(context, CronGatewayNotificationActivity::class.java).apply {
            // PendingIntent ignores extras for identity. Keep gateways and endpoint edits distinct.
            data =
                Uri
                    .Builder()
                    .scheme("hermes-cron")
                    .appendPath(profileId)
                    .appendPath(baseUrl)
                    .appendPath(activeProfileId)
                    .build()
        }

    suspend fun applySelection(): Boolean {
        if (!canOpen()) return false
        if (AuthManager.getSelectedProfileId() != profileId) {
            ProfileSwitchCoordinator.switchConnectionProfile(profileId)
        }
        if (!canOpen() || !isSelected(AuthManager.currentDataScope())) return false
        if (AuthManager.destructiveProfileId() != activeProfileId) {
            ProfileSwitchCoordinator.switchProfile(activeProfileId)
        }
        val actual = AuthManager.currentDataScope()
        return canOpen() && isSelected(actual) && actual?.activeProfileId == activeProfileId
    }

    private fun isSelected(actual: DataScope?): Boolean =
        actual?.connectionProfileId == profileId && actual.baseUrl.trimEnd('/') == baseUrl.trimEnd('/')

    private fun canOpen(): Boolean =
        ProfileLock.allows(CronJobsScreen) &&
            ProfileLock.allowsConnection(profileId) &&
            ProfileLock.allowsActiveProfile(activeProfileId) &&
            AuthManager.isNotifyCronCompletions() &&
            AuthManager.isNotifyCronAcrossConnections() &&
            !AuthManager.getProfileToken(profileId).isNullOrBlank() &&
            AuthManager.getConnectionProfiles().any {
                it.id == profileId && it.baseUrl?.trimEnd('/') == baseUrl.trimEnd('/')
            }
}

/** Non-exported endpoint for intents that can switch the selected gateway. */
class CronGatewayNotificationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val segments = intent?.data?.pathSegments
        if (savedInstanceState == null && segments?.size == 3 && segments.all { it.isNotBlank() }) {
            NavigationController.openCronJobsFromGatewayNotification(
                CronGatewayTarget(segments[0], segments[1], segments[2]),
            )
            startActivity(
                Intent(this, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    ),
            )
        }
        finish()
    }
}
