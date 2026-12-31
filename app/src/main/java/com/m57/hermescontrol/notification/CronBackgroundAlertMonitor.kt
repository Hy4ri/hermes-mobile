package com.m57.hermescontrol.notification

import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import com.m57.hermescontrol.CronJobsScreen
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AppLockStore
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.CronJob
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.CronInboxSource
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsCronInboxSource
import com.m57.hermescontrol.data.ws.contract.InboxItem
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CancellationException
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
private const val INBOX_LOOKUP_LIMIT = 20

/** Older results only get a silent card. Must stay above the 15-minute retry pause for other gateways. */
private const val LATE_SILENT_SECONDS = 6 * 60 * 60L

/** The gateway queues an Inbox delivery and files it after stamping `last_run_at`; a slow queue gets ten minutes. */
internal const val INBOX_MATCH_WINDOW_S = 600.0

/** Absorbs `last_run_at` cut to whole seconds here; far shorter than any job interval, so never an earlier run. */
internal const val INBOX_MATCH_SLACK_S = 5.0

/** Text with nothing to read: blank, bare markers, or images and links without a description. */
private val ONLY_SYNTAX = Regex("""(?:!?\[]\([^)]*\)|[\s>#*_~`|•+-])*""")

internal enum class CronRunOutcome { Completed, Failed, DeliveryFailed }

internal data class CronRunAlert(
    val jobId: String,
    val name: String,
    val outcome: CronRunOutcome,
    val lastRunAt: Instant,
    /** The run's Inbox item (`deliver: inbox`), which the alert opens instead of the Cron list. */
    val inboxSessionId: String? = null,
    /** What the run said, as kept by that item. */
    val preview: String? = null,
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
                // Per refresh: which jobs file to the Inbox, and at most one `inbox.list` read, shared by their
                // completed alerts. A failed read is not retried in the same refresh.
                var inboxJobIds = emptySet<String>()
                var inboxItems: List<InboxItem>? = null
                var inboxRead = false
                delivery.refreshAndDeliver(
                    context = context,
                    owner = owner,
                    isEligible = {
                        canMonitor() && HermesWsClient.connectionStatus.value == ConnectionStatus.CONNECTED
                    },
                    loadJobs = {
                        loadCronJobs(owner)?.also { jobs ->
                            inboxJobIds = jobs.filter(CronJob::deliversToInbox).mapTo(mutableSetOf()) { it.id }
                        }
                    },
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
                    inboxItemFor = { alert ->
                        if (alert.jobId !in inboxJobIds) {
                            null
                        } else {
                            if (!inboxRead) {
                                inboxItems = loadInboxItems(owner)
                                inboxRead = true
                            }
                            inboxItems?.let { inboxItemForRun(it, alert) }
                        }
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

/** A job whose `deliver` names the Inbox (it may list several comma-separated targets). */
internal fun CronJob.deliversToInbox(): Boolean =
    deliver.orEmpty().split(',').any { it.trim().equals("inbox", ignoreCase = true) }

/** The profile's Inbox items, or null when the read fails, so the alert falls back to the Cron list. */
private suspend fun loadInboxItems(
    owner: DataScope,
    inbox: CronInboxSource = WsCronInboxSource,
): List<InboxItem>? {
    // The Inbox source reads through the active socket: skip if the scope moved since this refresh began.
    if (AuthManager.currentDataScope() != owner) return null
    return try {
        withTimeoutOrNull(
            READ_TIMEOUT_MS,
        ) { inbox.list(profile = owner.activeProfileId, limit = INBOX_LOOKUP_LIMIT).items }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/**
 * The newest finished Inbox item of [alert]'s job filed from the run (less [INBOX_MATCH_SLACK_S]) up to
 * [INBOX_MATCH_WINDOW_S] after it, else null. An item filed before the run belongs to an earlier run, even for a job
 * that runs every few minutes. With several candidates the text could be the next run's, so it is left out.
 */
internal fun inboxItemForRun(
    items: List<InboxItem>,
    alert: CronRunAlert,
): InboxItem? {
    val runAt = alert.lastRunAt.epochSecond.toDouble()
    val candidates =
        items
            .filter { it.jobId == alert.jobId && !it.running }
            .filter { it.deliveredAt >= runAt - INBOX_MATCH_SLACK_S && it.deliveredAt <= runAt + INBOX_MATCH_WINDOW_S }
    return candidates.singleOrNull() ?: candidates.maxByOrNull { it.deliveredAt }?.copy(preview = "")
}

/** An old result still gets its card, but without sound. */
internal fun isCronAlertSilent(
    lastRunAt: Instant,
    now: Instant,
): Boolean = lastRunAt.isBefore(now.minusSeconds(LATE_SILENT_SECONDS))

/** What the run said, or its status when that is empty, only Markdown syntax, or the app lock is on. */
internal fun cronAlertBody(
    context: Context,
    alert: CronRunAlert,
): String =
    alert.preview
        ?.let(::notificationText)
        ?.takeUnless { ONLY_SYNTAX.matches(it) || AppLockStore.blocksNotificationReplies(context) }
        ?: context.getString(
            when (alert.outcome) {
                CronRunOutcome.Completed -> R.string.notif_cron_completed
                CronRunOutcome.Failed -> R.string.notif_cron_failed
                CronRunOutcome.DeliveryFailed -> R.string.notif_cron_delivery_failed
            },
        )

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
    val gateway =
        NotificationGatewayTarget(
            owner.connectionProfileId,
            owner.baseUrl,
            owner.activeProfileId,
            enrollment,
        )
    val openIntent =
        PendingIntent.getActivity(
            context,
            0,
            NotificationDestination.Cron(gateway, alert.inboxSessionId).toIntent(context),
            PendingIntent.FLAG_IMMUTABLE,
        )
    val body = cronAlertBody(context, alert)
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
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSubText(gatewayLabel?.lineSequence()?.firstOrNull()?.take(80))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .markNotificationEnrollment(enrollment)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setSilent(isCronAlertSilent(alert.lastRunAt, Instant.now()))
            .setContentIntent(openIntent)
            .build()
    return AndroidNotificationSink.post(
        context,
        owner.persistentKey("cron:$enrollment:${alert.jobId.length}:${alert.jobId}:${alert.lastRunAt}"),
        0,
        notification,
    )
}
