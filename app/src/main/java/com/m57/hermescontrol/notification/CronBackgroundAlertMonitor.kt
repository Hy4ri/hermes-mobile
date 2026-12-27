package com.m57.hermescontrol.notification

import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import com.m57.hermescontrol.CronJobsScreen
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.CronJob
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

private const val TAG = "CronBackgroundAlerts"
private const val BACKSTOP_MS = 60_000L
private const val READ_TIMEOUT_MS = 10_000L
private const val RECHECK_DELAY_MS = 500L

internal enum class CronRunOutcome { Completed, Failed, DeliveryFailed }

internal data class CronRunAlert(
    val jobId: String,
    val name: String,
    val outcome: CronRunOutcome,
    val lastRunAt: Instant,
)

/** last_run_at is the scheduler's terminal timestamp, not the job's current state or next run. */
internal class CronCompletionTracker {
    private var state: CronSnapshotState? = null

    fun observe(jobs: List<CronJob>): List<CronRunAlert> =
        CronSnapshotReducer.reduce(state, jobs).let {
            state = it.state
            it.alerts
        }
}

internal suspend fun watchCronCompletions(
    refreshes: Flow<Unit>,
    canMonitor: () -> Boolean,
    isConnected: () -> Boolean,
    loadJobs: suspend () -> List<CronJob>?,
    notify: (CronRunAlert) -> Unit,
) {
    var tracker = CronCompletionTracker()
    refreshes.conflate().collect {
        if (!canMonitor()) {
            tracker = CronCompletionTracker()
            return@collect
        }
        if (!isConnected()) return@collect
        val jobs = loadJobs()
        currentCoroutineContext().ensureActive()
        if (!canMonitor()) {
            tracker = CronCompletionTracker()
            return@collect
        }
        if (jobs == null || !isConnected()) return@collect
        tracker.observe(jobs).forEach { alert ->
            if (canMonitor()) notify(alert)
        }
    }
}

internal fun startCronBackgroundAlerts(
    context: Context,
    scope: CoroutineScope,
    delivery: CronSnapshotDelivery = CronSnapshotDelivery.process,
) {
    scope.launch {
        AuthManager.dataScopeFlow.collectLatest { owner ->
            owner ?: return@collectLatest
            val canMonitor = {
                AuthManager.currentDataScope() == owner &&
                    (
                        ChatNotificationService.isAppInForeground() ||
                            ChatNotificationService.activeServiceInstance != null
                    ) &&
                    AuthManager.isNotifyCronCompletions() &&
                    ProfileLock.allows(CronJobsScreen)
            }
            cronRefreshes().conflate().collect {
                if (!canMonitor() || HermesWsClient.connectionStatus.value != ConnectionStatus.CONNECTED) {
                    return@collect
                }
                delivery.refreshAndDeliver(
                    context = context,
                    owner = owner,
                    isEligible = {
                        canMonitor() && HermesWsClient.connectionStatus.value == ConnectionStatus.CONNECTED
                    },
                    loadJobs = { loadCronJobs(owner) },
                    postAlert = { alert ->
                        val label =
                            if (AuthManager.isNotifyCronAcrossConnections()) {
                                AuthManager
                                    .getConnectionProfiles()
                                    .firstOrNull { profile ->
                                        profile.id == owner.connectionProfileId &&
                                            profile.baseUrl?.trimEnd('/') == owner.baseUrl.trimEnd('/')
                                    }?.name
                            } else {
                                null
                            }
                        postCronAlert(context, owner, alert, label)
                    },
                )
            }
        }
    }
}

private fun cronRefreshes(): Flow<Unit> =
    merge(
        ChangeEventHub.events.filter { it.type == ChangeEvents.CRON }.map { Unit },
        ProfileLock.state.map { Unit },
        HermesWsClient.connectionStatus.filter { it == ConnectionStatus.CONNECTED }.map { Unit },
        ChatNotificationService.appForeground.map { Unit },
        AuthManager.serverStore.stateFlow
            .map { it.notifyCronCompletions }
            .distinctUntilChanged()
            .filter { it }
            .map { Unit },
        flow {
            while (true) {
                delay(BACKSTOP_MS)
                if (!ChatNotificationService.isAppInForeground() &&
                    ChatNotificationService.activeServiceInstance != null
                ) {
                    emit(Unit)
                }
            }
        },
    )

private suspend fun loadCronJobs(owner: DataScope): List<CronJob>? {
    // jobs.json also moves for claim/heartbeat writes. Briefly coalesce a burst around a run.
    delay(RECHECK_DELAY_MS)
    if (AuthManager.currentDataScope() != owner) return null
    return when (
        val result =
            withTimeoutOrNull(READ_TIMEOUT_MS) {
                safeApiRead(retries = 0) { ApiClient.hermesApi.getCronJobs(profile = owner.activeProfileId) }
            }
    ) {
        is NetworkResult.Success -> {
            result.data
        }

        else -> {
            Log.d(TAG, "Cron job refresh unavailable")
            null
        }
    }
}

internal fun postCronAlert(
    context: Context,
    owner: DataScope,
    alert: CronRunAlert,
    gatewayLabel: String? = null,
): Boolean {
    if (!LiveNotificationPostingBoundary.isChannelEnabled(
            context,
            NotificationChannels.AUTOMATIONS,
        )
    ) {
        return false
    }
    NotificationChannels.ensureChannel(context, NotificationChannels.AUTOMATIONS)
    val enrollment = AuthManager.notificationEnrollment(owner) ?: return false
    val openCron =
        NotificationDestination
            .Cron(
                NotificationGatewayTarget(
                    owner.connectionProfileId,
                    owner.baseUrl,
                    owner.activeProfileId,
                    enrollment,
                ),
            ).toIntent(context)
    val openIntent =
        PendingIntent.getActivity(context, 0, openCron, PendingIntent.FLAG_IMMUTABLE)
    val body =
        context.getString(
            when (alert.outcome) {
                CronRunOutcome.Completed -> R.string.notif_cron_completed
                CronRunOutcome.Failed -> R.string.notif_cron_failed
                CronRunOutcome.DeliveryFailed -> R.string.notif_cron_delivery_failed
            },
        )
    val notification =
        NotificationCompat
            .Builder(context, NotificationChannels.AUTOMATIONS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                alert.name
                    .lineSequence()
                    .first()
                    .take(120),
            ).setContentText(body)
            .setSubText(gatewayLabel?.lineSequence()?.firstOrNull()?.take(80))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .markNotificationEnrollment(enrollment)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setSilent(alert.lastRunAt.isBefore(Instant.now().minusSeconds(300)))
            .setContentIntent(openIntent)
            .build()
    return AndroidNotificationSink.post(
        context,
        owner.persistentKey("cron:$enrollment:${alert.jobId.length}:${alert.jobId}:${alert.lastRunAt}"),
        0,
        notification,
    )
}
