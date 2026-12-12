package com.m57.hermescontrol.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.text.format.DateUtils
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AppLockStore
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.AnalyticsTotals
import com.m57.hermescontrol.data.model.recordedEstimate
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.shortcuts.LauncherShortcuts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

class TokenUsageWidget : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) {
        val pending = goAsync()
        AnalyticsWidgetLifecycle.update(context) { pending.finish() }
    }

    override fun onDeleted(
        context: Context,
        ids: IntArray,
    ) {
        ids.forEach { AnalyticsWidgetSettings.remove(context, it) }
    }
}

class DailyActivityWidget : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) {
        val pending = goAsync()
        AnalyticsWidgetLifecycle.update(context) { pending.finish() }
    }
}

internal object AnalyticsWidgetSettings {
    private fun prefs(context: Context) = context.getSharedPreferences("widget_ranges", Context.MODE_PRIVATE)

    fun range(
        context: Context,
        id: Int,
    ): TokenWidgetRange = TokenWidgetRange.fromPreference(prefs(context).getString(id.toString(), null))

    fun set(
        context: Context,
        id: Int,
        range: TokenWidgetRange,
    ) {
        prefs(context).edit().putString(id.toString(), range.name).apply()
    }

    fun remove(
        context: Context,
        id: Int,
    ) {
        prefs(context).edit().remove(id.toString()).apply()
    }
}

internal object AnalyticsWidgetLifecycle {
    private const val AUTH_STARTUP_TIMEOUT_MS = 1500L
    private const val UPDATE_TIMEOUT_MS = 7000L
    private const val PENDING_FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private data class Snapshot<T>(
        val data: T,
        val updatedAt: Long = System.currentTimeMillis(),
        val elapsedAt: Long = SystemClock.elapsedRealtime(),
    )

    private lateinit var appScope: CoroutineScope

    // Main-thread owned. Never persist private usage or republish it under another auth generation.
    private var owner: DataScope? = null
    private val tokens = mutableMapOf<TokenWidgetRange, Snapshot<AnalyticsTotals>>()
    private var activity: Snapshot<List<ActivityCell>>? = null
    private var lifetimeUnsupported = false

    fun initialize(
        context: Context,
        scope: CoroutineScope,
    ) {
        appScope = scope
        SessionActivityWidgets.initialize(context, scope)
        SystemStatsWidgets.initialize(context, scope)
        NewChatWidgets.initialize(context, scope)
        scope.launch(Dispatchers.Main.immediate) {
            combine(
                AuthManager.initializationState,
                AuthManager.dataScopeFlow,
                AuthManager.tokenFlow,
                AppLockStore.enabledChanges(context),
            ) { _, _, _, _ -> currentOwner(context) }
                .collectLatest { current ->
                    adoptOwner(current)
                    render(context, loading = current != null)
                    if (current != null) runRefresh(context, current)
                }
        }
    }

    fun update(
        context: Context,
        finished: () -> Unit = {},
    ) {
        appScope.launch(Dispatchers.Main.immediate) {
            try {
                // Hold the broadcast lease through cold-start auth and refresh, not just the placeholder render.
                withTimeoutOrNull(AUTH_STARTUP_TIMEOUT_MS) {
                    AuthManager.initializationState.first { it != AuthManager.InitializationState.Loading }
                }
                val current = currentOwner(context)
                adoptOwner(current)
                render(context, loading = current != null)
                if (current != null) runRefresh(context, current)
            } finally {
                finished()
            }
        }
    }

    /** Null means reachability/auth was inconclusive, rather than a confirmed older Gateway. */
    suspend fun supportsLifetime(context: Context): Boolean? {
        val current = currentOwner(context) ?: return null
        if (owner == current && lifetimeUnsupported) return false
        if (owner == current && tokens.containsKey(TokenWidgetRange.LIFETIME)) return true
        return withTimeoutOrNull(UPDATE_TIMEOUT_MS) {
            val result = usage(current, TokenWidgetRange.LIFETIME)
            if (current != owner || current != currentOwner(context)) return@withTimeoutOrNull null
            recordTokens(TokenWidgetRange.LIFETIME, result)
            when {
                result is NetworkResult.Success -> true
                lifetimeUnsupported -> false
                else -> null
            }
        }
    }

    private fun adoptOwner(current: DataScope?) {
        if (current == owner) return
        owner = current
        tokens.clear()
        activity = null
        lifetimeUnsupported = false
    }

    private fun currentOwner(context: Context): DataScope? =
        if (AppLockStore.blocksNotificationReplies(context)) null else LauncherShortcuts.authenticatedScope()

    private suspend fun runRefresh(
        context: Context,
        current: DataScope,
    ) {
        val startedAt = SystemClock.elapsedRealtime()
        withTimeoutOrNull(UPDATE_TIMEOUT_MS) { refresh(context, current) }
        if (current == owner && current == currentOwner(context)) render(context, attemptStartedAt = startedAt)
    }

    private suspend fun refresh(
        context: Context,
        current: DataScope,
    ) {
        val manager = AppWidgetManager.getInstance(context)
        val ranges =
            ids(
                context,
                manager,
                TokenUsageWidget::class.java,
            ).map { AnalyticsWidgetSettings.range(context, it) }
        val loadActivity = ids(context, manager, DailyActivityWidget::class.java).isNotEmpty()
        coroutineScope {
            val requests =
                ranges.distinct().map { range ->
                    async {
                        val result = usage(current, range)
                        if (current == owner && current == currentOwner(context)) recordTokens(range, result)
                    }
                }
            val daily =
                if (loadActivity) {
                    async {
                        val result =
                            safeApiRead(retries = 0) {
                                ApiClient.hermesApi.getAnalytics(
                                    ACTIVITY_LOOKBACK_DAYS,
                                    current.activeProfileId,
                                    current,
                                )
                            }
                        if (current == owner && current == currentOwner(context)) {
                            when (result) {
                                is NetworkResult.Success -> {
                                    val today = gatewayCalendarToday(result.data.calendar_today, LocalDate.now())
                                    activity = Snapshot(widgetCalendar(result.data.daily, today))
                                }

                                is NetworkResult.Failure -> {
                                    if (result.error is NetworkError.AuthExpired) activity = null
                                }
                            }
                        }
                    }
                } else {
                    null
                }
            (requests + listOfNotNull(daily)).awaitAll()
        }
    }

    private suspend fun usage(
        current: DataScope,
        range: TokenWidgetRange,
    ): NetworkResult<AnalyticsTotals> {
        val days = range.days
        if (days == null) {
            return safeApiRead(retries = 0) {
                ApiClient.hermesApi.getLifetimeAnalytics(current.activeProfileId, current)
            }
        }
        return when (
            val result =
                safeApiRead(retries = 0) {
                    ApiClient.hermesApi.getAnalytics(days, current.activeProfileId, current)
                }
        ) {
            is NetworkResult.Success -> NetworkResult.Success(result.data.totals)
            is NetworkResult.Failure -> result
        }
    }

    private fun recordTokens(
        range: TokenWidgetRange,
        result: NetworkResult<AnalyticsTotals>,
    ) {
        when (result) {
            is NetworkResult.Success -> {
                tokens[range] = Snapshot(result.data)
                if (range == TokenWidgetRange.LIFETIME) lifetimeUnsupported = false
            }

            is NetworkResult.Failure -> {
                if (result.error is NetworkError.AuthExpired) tokens.remove(range)
                if (range == TokenWidgetRange.LIFETIME && (result.error as? NetworkError.Http)?.code == 404) {
                    lifetimeUnsupported = true
                    tokens.remove(range)
                }
            }
        }
    }

    private fun render(
        context: Context,
        attemptStartedAt: Long? = null,
        loading: Boolean = false,
    ) {
        val manager = AppWidgetManager.getInstance(context)
        val scope = currentOwner(context)
        val scoped = owner == scope && scope != null
        val fallback =
            when {
                AppLockStore.blocksNotificationReplies(context) -> R.string.widget_hidden_by_app_lock
                scope == null -> R.string.widget_no_connection
                loading -> R.string.widget_loading
                else -> R.string.widget_unavailable
            }
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    .setAction(LauncherShortcuts.ACTION_WIDGET_ANALYTICS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PENDING_FLAGS,
            )
        ids(context, manager, TokenUsageWidget::class.java).forEach { id ->
            val range = AnalyticsWidgetSettings.range(context, id)
            val snapshot = if (scoped) tokens[range] else null
            val needsUpgrade = scoped && range == TokenWidgetRange.LIFETIME && lifetimeUnsupported
            val status = if (needsUpgrade) R.string.widget_gateway_upgrade else fallback
            val config =
                PendingIntent.getActivity(
                    context,
                    id,
                    Intent(context, TokenWidgetSettingsActivity::class.java)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                    PENDING_FLAGS,
                )
            manager.updateAppWidget(
                id,
                AnalyticsWidgetViews.tokens(
                    context,
                    context.getString(range.widgetLabel),
                    snapshot?.let { it.data.total_input ?: 0 },
                    snapshot?.let { it.data.total_output ?: 0 },
                    recordedEstimate(snapshot?.data?.total_estimated_cost),
                    snapshotStatus(context, snapshot, status, attemptStartedAt),
                    open,
                    config,
                ),
            )
        }
        val snapshot = if (scoped) activity else null
        ids(context, manager, DailyActivityWidget::class.java).forEach { id ->
            manager.updateAppWidget(
                id,
                AnalyticsWidgetViews.activity(
                    context,
                    snapshot?.data,
                    snapshotStatus(context, snapshot, fallback, attemptStartedAt),
                    open,
                ),
            )
        }
    }

    private fun snapshotStatus(
        context: Context,
        snapshot: Snapshot<*>?,
        fallback: Int,
        attemptStartedAt: Long?,
    ): String {
        if (snapshot == null) return context.getString(fallback)
        val stale = attemptStartedAt != null && snapshot.elapsedAt < attemptStartedAt
        val flags =
            DateUtils.FORMAT_SHOW_TIME or
                if (DateUtils.isToday(snapshot.updatedAt)) {
                    0
                } else {
                    DateUtils.FORMAT_SHOW_DATE or
                        DateUtils.FORMAT_ABBREV_MONTH
                }
        val updated = DateUtils.formatDateTime(context, snapshot.updatedAt, flags)
        return context.getString(if (stale) R.string.widget_stale_at else R.string.widget_updated_at, updated)
    }

    private fun ids(
        context: Context,
        manager: AppWidgetManager,
        provider: Class<*>,
    ): IntArray = manager.getAppWidgetIds(ComponentName(context, provider))
}
