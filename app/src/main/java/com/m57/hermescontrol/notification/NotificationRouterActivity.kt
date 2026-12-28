package com.m57.hermescontrol.notification

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.navigation3.runtime.NavKey
import com.m57.hermescontrol.ChatScreen
import com.m57.hermescontrol.CronJobsScreen
import com.m57.hermescontrol.KanbanScreen
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Scoped gateway + agent identity carried by notification tap intents.
 * Validates [ProfileLock], enrollment epoch, and saved connection profile before switching.
 */
internal data class NotificationGatewayTarget(
    val profileId: String,
    val baseUrl: String,
    val activeProfileId: String,
    val enrollment: String? = null,
) {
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

/**
 * Unified destination model for notification taps routed through [NotificationRouterActivity].
 */
internal sealed interface NotificationDestination {
    data class Chat(
        val gateway: NotificationGatewayTarget,
        val sessionId: String? = null,
    ) : NotificationDestination

    data class Cron(
        val gateway: NotificationGatewayTarget,
        /** The run's Inbox item, opened the way the Inbox opens it; null opens the Cron list. */
        val inboxSessionId: String? = null,
    ) : NotificationDestination

    data class Kanban(
        val gateway: NotificationGatewayTarget,
        val board: String,
        val taskId: String,
    ) : NotificationDestination

    data object PetCreate : NotificationDestination

    fun toIntent(context: Context): Intent =
        Intent(context, NotificationRouterActivity::class.java).apply {
            data =
                when (this@NotificationDestination) {
                    is Chat -> {
                        Uri
                            .Builder()
                            .scheme(SCHEME_CHAT)
                            .appendPath(gateway.profileId)
                            .appendPath(gateway.baseUrl)
                            .appendPath(gateway.activeProfileId)
                            .appendPath(sessionId.orEmpty())
                            .apply { gateway.enrollment?.let(::appendPath) }
                            .build()
                    }

                    is Cron -> {
                        Uri
                            .Builder()
                            .scheme(SCHEME_CRON)
                            .appendPath(gateway.profileId)
                            .appendPath(gateway.baseUrl)
                            .appendPath(gateway.activeProfileId)
                            .apply { gateway.enrollment?.let(::appendPath) }
                            .apply { inboxSessionId?.let { appendQueryParameter(QUERY_INBOX_SESSION, it) } }
                            .build()
                    }

                    is Kanban -> {
                        Uri
                            .Builder()
                            .scheme(SCHEME_KANBAN)
                            .appendPath(gateway.profileId)
                            .appendPath(gateway.baseUrl)
                            .appendPath(gateway.activeProfileId)
                            .appendPath(board)
                            .appendPath(taskId)
                            .apply { gateway.enrollment?.let(::appendPath) }
                            .build()
                    }

                    PetCreate -> {
                        Uri.Builder().scheme(SCHEME_PET).build()
                    }
                }
        }

    companion object {
        const val SCHEME_CHAT = "hermes-reply"
        const val SCHEME_CRON = "hermes-cron"
        const val SCHEME_KANBAN = "hermes-kanban"
        const val SCHEME_PET = "hermes-pet"
        private const val QUERY_INBOX_SESSION = "inbox"

        fun fromIntent(intent: Intent?): NotificationDestination? {
            val uri = intent?.data ?: return null
            val parts = uri.pathSegments.orEmpty()
            return when (uri.scheme) {
                SCHEME_CHAT -> {
                    val profileId = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
                    val baseUrl = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
                    val activeProfile = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return null
                    val sessionId = parts.getOrNull(3)?.takeIf { it.isNotBlank() }
                    val enrollment = parts.getOrNull(4)?.takeIf { it.isNotBlank() }
                    Chat(
                        gateway = NotificationGatewayTarget(profileId, baseUrl, activeProfile, enrollment),
                        sessionId = sessionId,
                    )
                }

                SCHEME_CRON -> {
                    val profileId = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
                    val baseUrl = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
                    val activeProfile = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return null
                    val enrollment = parts.getOrNull(3)?.takeIf { it.isNotBlank() }
                    Cron(
                        NotificationGatewayTarget(profileId, baseUrl, activeProfile, enrollment),
                        inboxSessionId = uri.getQueryParameter(QUERY_INBOX_SESSION)?.takeIf { it.isNotBlank() },
                    )
                }

                SCHEME_KANBAN -> {
                    val profileId = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
                    val baseUrl = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
                    val activeProfile = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return null
                    val board = parts.getOrNull(3)?.takeIf { it.isNotBlank() } ?: return null
                    val taskId = parts.getOrNull(4)?.takeIf { it.isNotBlank() } ?: return null
                    val enrollment = parts.getOrNull(5)?.takeIf { it.isNotBlank() }
                    Kanban(
                        gateway = NotificationGatewayTarget(profileId, baseUrl, activeProfile, enrollment),
                        board = board,
                        taskId = taskId,
                    )
                }

                SCHEME_PET -> {
                    PetCreate
                }

                else -> {
                    null
                }
            }
        }
    }
}

/**
 * Single non-exported notification tap router.
 *
 * Awaits [AuthManager] initialization, validates [ProfileLock] and enrollment epoch,
 * switches gateway/profile if needed, and launches [MainActivity] onto the exact destination.
 */
class NotificationRouterActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val destination = NotificationDestination.fromIntent(intent)
        if (destination == null) {
            finish()
            return
        }
        val appContext = applicationContext
        routerScope.launch {
            AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
            val launchIntent = routeNotificationDestination(appContext, destination)
            if (launchIntent != null) {
                appContext.startActivity(launchIntent)
            }
        }
        finish()
    }

    internal companion object {
        private val routerScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

        /**
         * The Cron list, or the run's Inbox item when the alert carries one. The item opens through the scoped chat
         * route reply notifications use (scope check, wait for init), behind the same cron-alert gating.
         */
        private suspend fun routeCronDestination(
            context: Context,
            destination: NotificationDestination.Cron,
            intentFactory: (Context) -> Intent,
        ): Intent? {
            val ok =
                destination.gateway.applySelection(CronJobsScreen) {
                    AuthManager.isNotifyCronCompletions() &&
                        (
                            AuthManager.isNotifyCronAcrossConnections() ||
                                AuthManager.getSelectedProfileId() == destination.gateway.profileId
                        )
                }
            val scope = if (ok) AuthManager.currentDataScope() else null
            val inboxSession = destination.inboxSessionId
            return when {
                scope == null -> {
                    null
                }

                inboxSession != null -> {
                    NavigationController.openChatSessionFromNotification(inboxSession)
                    intentFactory(context).apply {
                        action = MainActivity.ACTION_OPEN_SCOPED_CHAT_FROM_NOTIFICATION
                        putExtra(ReplyNotificationTracker.EXTRA_SCOPE_ID, replyNotificationScopeId(scope))
                        putExtra(NotificationReplyReceiver.EXTRA_SESSION_ID, inboxSession)
                        setPackage(context.packageName)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                }

                else -> {
                    NavigationController.openCronJobsFromNotification()
                    intentFactory(context).apply {
                        action = MainActivity.ACTION_OPEN_CRON_FROM_NOTIFICATION
                        setPackage(context.packageName)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                }
            }
        }

        internal suspend fun routeNotificationDestination(
            context: Context,
            destination: NotificationDestination,
            intentFactory: (Context) -> Intent = { Intent(it, MainActivity::class.java) },
        ): Intent? =
            when (destination) {
                is NotificationDestination.Chat -> {
                    val ok = destination.gateway.applySelection(ChatScreen) { !ProfileLock.isLocked }
                    val scope: DataScope? = if (ok) AuthManager.currentDataScope() else null
                    if (scope != null) {
                        if (!destination.sessionId.isNullOrBlank()) {
                            NavigationController.openChatSessionFromNotification(destination.sessionId)
                        }
                        intentFactory(context).apply {
                            if (!destination.sessionId.isNullOrBlank()) {
                                action = MainActivity.ACTION_OPEN_SCOPED_CHAT_FROM_NOTIFICATION
                                putExtra(ReplyNotificationTracker.EXTRA_SCOPE_ID, replyNotificationScopeId(scope))
                                putExtra(NotificationReplyReceiver.EXTRA_SESSION_ID, destination.sessionId)
                            }
                            setPackage(context.packageName)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                    } else {
                        null
                    }
                }

                is NotificationDestination.Cron -> {
                    routeCronDestination(context, destination, intentFactory)
                }

                is NotificationDestination.Kanban -> {
                    val ok =
                        destination.gateway.applySelection(KanbanScreen) {
                            AuthManager.isNotifyKanbanAlerts() && ProfileLock.allows(KanbanScreen)
                        }
                    val scope = if (ok) AuthManager.currentDataScope() else null
                    if (scope != null) {
                        NavigationController.openKanbanTaskFromNotification(destination.board, destination.taskId)
                        intentFactory(context).apply {
                            action = MainActivity.ACTION_OPEN_KANBAN_TASK_FROM_NOTIFICATION
                            putExtra(ReplyNotificationTracker.EXTRA_SCOPE_ID, replyNotificationScopeId(scope))
                            putExtra(MainActivity.EXTRA_KANBAN_BOARD, destination.board)
                            putExtra(MainActivity.EXTRA_KANBAN_TASK, destination.taskId)
                            setPackage(context.packageName)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                    } else {
                        null
                    }
                }

                NotificationDestination.PetCreate -> {
                    NavigationController.openPetCreateFromNotification()
                    intentFactory(context).apply {
                        action = MainActivity.ACTION_OPEN_PET_CREATE_FROM_NOTIFICATION
                        setPackage(context.packageName)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                }
            }
    }
}
