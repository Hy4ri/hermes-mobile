package com.m57.hermescontrol.notification

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.navigation3.runtime.NavKey
import com.m57.hermescontrol.ChatScreen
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
    val enrollment: String? = null,
) {
    private fun gateway() = NotificationGatewayTarget(profileId, baseUrl, activeProfileId, enrollment)

    fun notificationIntent(context: Context): Intent = gateway().notificationIntent(context, "hermes-cron")

    suspend fun applySelection(): Boolean =
        gateway().applySelection(CronJobsScreen) {
            AuthManager.isNotifyCronCompletions() &&
                (AuthManager.isNotifyCronAcrossConnections() || AuthManager.getSelectedProfileId() == profileId)
        }
}

internal data class DetachedReplyTarget(
    val gateway: NotificationGatewayTarget,
    val sessionId: String,
) {
    fun notificationIntent(context: Context): Intent = gateway.notificationIntent(context, "hermes-reply", sessionId)

    suspend fun applySelection(): DataScope? =
        if (gateway.applySelection(ChatScreen) { AuthManager.isNotifySessionCompletions() && !ProfileLock.isLocked }) {
            AuthManager.currentDataScope()
        } else {
            null
        }
}

internal data class NotificationGatewayTarget(
    val profileId: String,
    val baseUrl: String,
    val activeProfileId: String,
    val enrollment: String? = null,
) {
    fun notificationIntent(
        context: Context,
        scheme: String,
        sessionId: String? = null,
    ): Intent =
        Intent(context, CronGatewayNotificationActivity::class.java).apply {
            // PendingIntent ignores extras for identity. Include the full destination in the URI.
            data =
                Uri
                    .Builder()
                    .scheme(scheme)
                    .appendPath(profileId)
                    .appendPath(baseUrl)
                    .appendPath(activeProfileId)
                    .apply {
                        sessionId?.let(::appendPath)
                        enrollment?.let(::appendPath)
                    }.build()
        }

    suspend fun applySelection(
        destination: NavKey,
        enabled: () -> Boolean,
    ): Boolean {
        if (!canOpen(destination, enabled)) return false
        if (AuthManager.getSelectedProfileId() != profileId) {
            ProfileSwitchCoordinator.switchConnectionProfile(profileId)
        }
        if (!canOpen(destination, enabled) || !isSelected(AuthManager.currentDataScope())) return false
        if (AuthManager.destructiveProfileId() != activeProfileId) {
            ProfileSwitchCoordinator.switchProfile(activeProfileId)
        }
        val actual = AuthManager.currentDataScope()
        return canOpen(destination, enabled) && isSelected(actual) && actual?.activeProfileId == activeProfileId
    }

    private fun isSelected(actual: DataScope?): Boolean =
        actual?.connectionProfileId == profileId && actual.baseUrl.trimEnd('/') == baseUrl.trimEnd('/')

    private fun canOpen(
        destination: NavKey,
        enabled: () -> Boolean,
    ): Boolean =
        ProfileLock.allows(destination) &&
            ProfileLock.allowsConnection(profileId) &&
            ProfileLock.allowsActiveProfile(activeProfileId) &&
            enabled() &&
            (
                enrollment == null ||
                    AuthManager.notificationEnrollment(DataScope(profileId, baseUrl, activeProfileId)) == enrollment
            ) &&
            !AuthManager.getProfileToken(profileId).isNullOrBlank() &&
            AuthManager.getConnectionProfiles().any {
                it.id == profileId && it.baseUrl?.trimEnd('/') == baseUrl.trimEnd('/')
            }
}

/** Non-exported endpoint for intents that can switch the selected gateway. */
class CronGatewayNotificationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        if (savedInstanceState == null && uri != null && enqueue(uri)) {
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

    private fun enqueue(uri: Uri): Boolean {
        val segments = uri.pathSegments
        if (segments.any { it.isBlank() }) return false
        return when {
            uri.scheme == "hermes-cron" && segments.size == 4 -> {
                NavigationController.openCronJobsFromGatewayNotification(
                    CronGatewayTarget(segments[0], segments[1], segments[2], segments[3]),
                )
                true
            }

            uri.scheme == "hermes-reply" && segments.size == 5 -> {
                NavigationController.queueDetachedReplyNotification(
                    DetachedReplyTarget(
                        NotificationGatewayTarget(segments[0], segments[1], segments[2], segments[4]),
                        segments[3],
                    ),
                )
                true
            }

            else -> {
                false
            }
        }
    }
}
