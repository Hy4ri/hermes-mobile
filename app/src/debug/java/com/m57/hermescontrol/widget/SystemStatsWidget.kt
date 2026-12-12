package com.m57.hermescontrol.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.text.format.DateUtils
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AppLockStore
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.shortcuts.LauncherShortcuts
import com.m57.hermescontrol.supporter.SupporterPackAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import java.io.IOException

private const val REFRESH_ACTION = "com.m57.hermescontrol.widget.REFRESH_SYSTEM_STATS"
private const val AUTH_WAIT_MS = 1_500L
private const val REQUEST_TIMEOUT_MS = 5_000L
private const val BROADCAST_REFRESH_WAIT_MS = 7_000L

class SystemStatsWidget : AppWidgetProvider() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action == REFRESH_ACTION) {
            requestUpdate(context)
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) = requestUpdate(context)

    override fun onDisabled(context: Context) {
        SystemStatsWidgets.removeLastWidget(context.applicationContext)
    }

    private fun requestUpdate(context: Context) {
        val pending = goAsync()
        SystemStatsWidgets.update(context.applicationContext) { pending.finish() }
    }
}

/** One in-memory sample for all instances of the selected-host widget. Main-thread owned. */
internal object SystemStatsWidgets {
    private lateinit var appScope: CoroutineScope
    private var environment: Environment? = null
    private var readout = StatsReadout()
    private var refreshJob: Job? = null
    private var expiryJob: Job? = null

    private data class Environment(
        val access: StatsAccess,
        val owner: DataScope?,
    )

    fun initialize(
        context: Context,
        scope: CoroutineScope,
    ) {
        appScope = scope
        val privacy =
            combine(ProfileLock.state, AppLockStore.enabledChanges(context)) { _, _ -> Unit }
        scope.launch(Dispatchers.Main.immediate) {
            combine(
                AuthManager.initializationState,
                AuthManager.dataScopeFlow,
                AuthManager.tokenFlow,
                privacy,
                SupporterPackAccess.state,
            ) { _, _, _, _, _ -> Unit }
                .collect {
                    if (environment != currentEnvironment(context)) refresh(context)
                }
        }
    }

    fun update(
        context: Context,
        finished: () -> Unit,
    ) {
        appScope.launch(Dispatchers.Main.immediate) {
            try {
                withTimeoutOrNull(AUTH_WAIT_MS) {
                    AuthManager.initializationState.first { it != AuthManager.InitializationState.Loading }
                }
                val job = refresh(context)
                withTimeoutOrNull(BROADCAST_REFRESH_WAIT_MS) { job?.join() }
            } finally {
                finished()
            }
        }
    }

    fun removeLastWidget(context: Context) {
        appScope.launch(Dispatchers.Main.immediate) {
            if (ids(context).isEmpty()) clear()
        }
    }

    private fun currentEnvironment(context: Context): Environment {
        val owner = LauncherShortcuts.authenticatedScope()
        val locked = ProfileLock.isLocked || AppLockStore.blocksNotificationReplies(context)
        val access = statsAccess(SupporterPackAccess.state.value, locked, owner)
        return Environment(access, owner.takeIf { access == StatsAccess.Ready })
    }

    private fun clear() {
        refreshJob?.cancel()
        refreshJob = null
        expiryJob?.cancel()
        expiryJob = null
        readout = StatsReadout()
        environment = null
    }

    private fun refresh(context: Context): Job? {
        val widgetIds = ids(context)
        if (widgetIds.isEmpty()) {
            clear()
            return null
        }
        val current = currentEnvironment(context)
        if (environment != current) {
            clear()
            environment = current
        }
        render(context, current, widgetIds)
        val owner = current.owner ?: return null
        refreshJob?.takeIf { it.isActive }?.let { return it }
        return appScope
            .launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
                val result = withTimeoutOrNull(REQUEST_TIMEOUT_MS) { fetch(owner) } ?: StatsRefresh.Offline
                if (currentEnvironment(context) == current && environment == current && ids(context).isNotEmpty()) {
                    readout = readout.apply(result)
                    render(context, current, ids(context))
                    scheduleExpiry(context, current)
                }
            }.also {
                refreshJob = it
                it.start()
            }
    }

    private suspend fun fetch(owner: DataScope): StatsRefresh =
        try {
            val token = if (AuthManager.isGatedMode()) null else AuthManager.getProfileToken(owner.connectionProfileId)
            val endpoint = ServerEndpoint.parseForBuild(owner.baseUrl).baseUrl
            val url = requireNotNull(endpoint.resolve("api/system/stats"))
            val cookies =
                if (CookieManager.isInitialized()) {
                    CookieManager.cookieJar.snapshotForRequest(owner.connectionProfileId, url)
                } else {
                    emptyList()
                }
            val response = ApiClient.createScopedService(owner, token, cookies, REQUEST_TIMEOUT_MS).getSystemStats()
            if (response.isSuccessful) {
                response.body()?.widgetReading()?.let { reading ->
                    StatsRefresh.Sample(reading, System.currentTimeMillis(), SystemClock.elapsedRealtime())
                } ?: StatsRefresh.Unsupported
            } else {
                statsHttpFailure(response.code()).also { response.errorBody()?.close() }
            }
        } catch (_: SerializationException) {
            StatsRefresh.Unavailable
        } catch (_: IOException) {
            StatsRefresh.Offline
        } catch (_: IllegalArgumentException) {
            StatsRefresh.Unavailable
        }

    private fun scheduleExpiry(
        context: Context,
        current: Environment,
    ) {
        expiryJob?.cancel()
        val sample = readout.sample ?: return
        val remaining = sample.elapsedAt + STATS_REFRESH_PERIOD_MS - SystemClock.elapsedRealtime()
        if (remaining <= 0) return
        expiryJob =
            appScope.launch(Dispatchers.Main.immediate) {
                delay(remaining)
                if (currentEnvironment(context) == current && environment == current) {
                    render(context, current, ids(context))
                }
            }
    }

    private fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, SystemStatsWidget::class.java))

    private fun render(
        context: Context,
        current: Environment,
        widgetIds: IntArray,
    ) {
        val refreshIntent =
            current.owner?.let {
                PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent(context, SystemStatsWidget::class.java).setAction(REFRESH_ACTION),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            }
        val sample = readout.sample.takeIf { current.owner != null }
        val status =
            if (sample == null) {
                emptyStatus(context, current.access)
            } else {
                val date =
                    DateUtils.formatDateTime(
                        context,
                        sample.wallAt,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
                    )
                val label =
                    when {
                        readout.notice == StatsNotice.Offline -> R.string.widget_stats_offline_at
                        readout.isStale(SystemClock.elapsedRealtime()) -> R.string.widget_stale_at
                        else -> R.string.widget_stats_sampled_at
                    }
                context.getString(label, date)
            }
        val views = systemStatsViews(context, sample?.values, status, refreshIntent)
        AppWidgetManager.getInstance(context).updateAppWidget(widgetIds, views)
    }

    private fun emptyStatus(
        context: Context,
        access: StatsAccess,
    ): String =
        context.getString(
            when (access) {
                StatsAccess.Locked -> {
                    R.string.widget_sessions_locked
                }

                StatsAccess.SupporterRequired -> {
                    R.string.widget_stats_supporter_required
                }

                StatsAccess.Restore -> {
                    R.string.widget_stats_restore
                }

                StatsAccess.SignIn -> {
                    R.string.widget_no_connection
                }

                StatsAccess.Ready -> {
                    when (readout.notice) {
                        StatsNotice.Loading -> R.string.widget_loading
                        StatsNotice.Offline -> R.string.widget_stats_offline
                        StatsNotice.RefreshFailed -> R.string.widget_stats_unavailable
                        StatsNotice.Unsupported -> R.string.widget_stats_unsupported
                        StatsNotice.SignIn -> R.string.widget_stats_sign_in
                        StatsNotice.Unavailable -> R.string.widget_stats_unavailable
                    }
                }
            },
        )
}
