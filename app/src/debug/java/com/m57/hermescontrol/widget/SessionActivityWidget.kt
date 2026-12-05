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
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.shortcuts.LauncherShortcuts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

class SessionActivityWidget : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) {
        val pending = goAsync()
        SessionActivityWidgets.update(context) { pending.finish() }
    }

    override fun onDeleted(
        context: Context,
        ids: IntArray,
    ) {
        ids.forEach { SessionActivityWidgetSettings.remove(context, it) }
        SessionActivityWidgets.update(context)
    }

    override fun onRestored(
        context: Context,
        oldWidgetIds: IntArray,
        newWidgetIds: IntArray,
    ) {
        // Never carry a profile selection into a restored launcher's widget IDs.
        (oldWidgetIds + newWidgetIds).forEach { SessionActivityWidgetSettings.remove(context, it) }
    }
}

internal object SessionActivityWidgetSettings {
    private fun prefs(context: Context) = context.getSharedPreferences("session_activity_widgets", Context.MODE_PRIVATE)

    fun get(
        context: Context,
        id: Int,
    ): SessionActivityChoice? {
        val settings = prefs(context)
        val key = settings.getString("$id.connection", null) ?: return null
        val profile = settings.getString("$id.profile", null) ?: return null
        return SessionActivityChoice(key, profile)
    }

    fun set(
        context: Context,
        id: Int,
        choice: SessionActivityChoice,
    ) {
        prefs(
            context,
        ).edit().putString("$id.connection", choice.connectionKey).putString("$id.profile", choice.profile).apply()
    }

    fun remove(
        context: Context,
        id: Int,
    ) {
        prefs(context)
            .edit()
            .remove("$id.connection")
            .remove("$id.profile")
            .apply()
    }
}

/** Canonical authority form, distinct from the historically stored legacy session.list. */
@Serializable
private data class LiveInventoryParams(
    val profile: String,
    val scope: String,
    val limit: Int,
)

internal object SessionActivityWidgets {
    private val listLive = RpcMethod(WsMethods.SESSION_LIST, LiveInventoryParams.serializer(), JsonElement.serializer())
    private const val REFRESH_TIMEOUT_MS = 5_000L
    private const val AUTH_WAIT_MS = 1_500L
    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private lateinit var appScope: CoroutineScope
    private val refreshLock = Mutex()
    private var expiry: Job? = null

    // Main-owned, scoped to the current authenticated generation. No session content or counts on disk.
    private var owner: DataScope? = null
    private var ownerRevision = 0L
    private val snapshots = mutableMapOf<String, SessionActivitySnapshot>()
    private val refreshFailed = mutableSetOf<String>()

    fun initialize(
        context: Context,
        scope: CoroutineScope,
    ) {
        appScope = scope
        scope.launch(Dispatchers.Main.immediate) {
            AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
            val privacy =
                combine(
                    ProfileLock.state,
                    AppLockStore.enabledChanges(context),
                ) { profile, app -> profile.locked || app }
            combine(
                AuthManager.dataScopeFlow,
                AuthManager.tokenFlow,
                privacy,
                AuthManager.serverStore.stateFlow
                    .map { it.hiddenProfiles }
                    .distinctUntilChanged(),
                HermesWsClient.connectionStatus,
            ) { _, _, _, _, connection -> Triple(currentOwner(context), AuthManager.getHiddenProfiles(), connection) }
                .distinctUntilChanged()
                .collect { (current, hidden, connection) ->
                    adoptOwner(current)
                    snapshots.keys.removeAll(hidden.toSet())
                    render(context)
                    if (connection == ConnectionStatus.CONNECTED && current != null) update(context)
                }
        }
    }

    fun privateOnLauncher(context: Context): Boolean =
        ProfileLock.isLocked || AppLockStore.blocksNotificationReplies(context)

    fun currentOwner(context: Context): DataScope? =
        if (privateOnLauncher(context) ||
            HermesWsClient.connectionStatus.value == ConnectionStatus.AUTH_EXPIRED
        ) {
            null
        } else {
            LauncherShortcuts.authenticatedScope()
        }

    fun update(
        context: Context,
        finished: () -> Unit = {},
    ) {
        appScope.launch(Dispatchers.Main.immediate) {
            try {
                withTimeoutOrNull(AUTH_WAIT_MS) {
                    AuthManager.initializationState.first { it != AuthManager.InitializationState.Loading }
                }
                render(context)
                withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                    refreshLock.withLock { refresh(context) }
                }
            } finally {
                try {
                    render(context)
                    scheduleExpiry(context)
                } finally {
                    finished()
                }
            }
        }
    }

    private fun adoptOwner(current: DataScope?) {
        if (owner == current) return
        owner = current
        ownerRevision++
        snapshots.clear()
        refreshFailed.clear()
        expiry?.cancel()
    }

    private fun visibleProfiles(
        context: Context,
        current: DataScope,
    ): Set<String> {
        val hidden = AuthManager.getHiddenProfiles()
        return ids(context)
            .asSequence()
            .mapNotNull { id ->
                SessionActivityWidgetSettings.get(context, id)?.takeIf { it.matches(current, hidden) }?.profile
            }.toSet()
    }

    private suspend fun refresh(context: Context) {
        val current = currentOwner(context)
        adoptOwner(current)
        if (current == null) return
        val revision = ownerRevision
        val profiles = visibleProfiles(context, current)
        snapshots.keys.retainAll(profiles)
        refreshFailed.retainAll(profiles)
        if (profiles.isEmpty()) return
        refreshFailed.addAll(profiles)
        // Don't start a competing WS connection or borrow the notification service's lease.
        if (HermesWsClient.connectionStatus.value != ConnectionStatus.CONNECTED) return
        coroutineScope {
            profiles
                .map { profile ->
                    async {
                        val result = fetch(profile)
                        if (ownerRevision == revision && currentOwner(context) == current &&
                            !AuthManager.isProfileHidden(profile)
                        ) {
                            when (result) {
                                is Refresh.Count -> {
                                    snapshots[profile] =
                                        SessionActivitySnapshot(
                                            result.value,
                                            System.currentTimeMillis(),
                                            SystemClock.elapsedRealtime(),
                                        )
                                    refreshFailed.remove(profile)
                                }

                                Refresh.Unsupported -> {
                                    snapshots.remove(profile)
                                }

                                Refresh.Offline -> {
                                    Unit
                                } // Retain a same-owner snapshot, already marked stale.
                            }
                        }
                    }
                }.awaitAll()
        }
    }

    private suspend fun fetch(profile: String): Refresh =
        try {
            val payload =
                HermesWsClient.call(
                    listLive,
                    LiveInventoryParams(profile, "live", SESSION_ACTIVITY_LIVE_LIMIT),
                    REFRESH_TIMEOUT_MS,
                    suppressErrorEvent = true,
                )
            runningSessionCount(payload)?.let { Refresh.Count(it) } ?: Refresh.Unsupported
        } catch (e: CancellationException) {
            throw e
        } catch (e: HermesWsClient.HermesRpcException) {
            if (e.code == 0) Refresh.Offline else Refresh.Unsupported
        } catch (_: Exception) {
            Refresh.Offline
        }

    private sealed interface Refresh {
        data class Count(
            val value: Int,
        ) : Refresh

        data object Unsupported : Refresh

        data object Offline : Refresh
    }

    private fun scheduleExpiry(context: Context) {
        expiry?.cancel()
        val now = SystemClock.elapsedRealtime()
        val next =
            snapshots.values
                .map { it.elapsedAt + SESSION_ACTIVITY_REFRESH_MS }
                .filter { it > now }
                .minOrNull()
                ?: return
        expiry =
            appScope.launch(Dispatchers.Main.immediate) {
                delay(next - now)
                expiry = null
                render(context)
                scheduleExpiry(context)
            }
    }

    private fun ids(context: Context) =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, SessionActivityWidget::class.java))

    private fun render(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val current = currentOwner(context)
        val hidden = if (current == null) emptyList() else AuthManager.getHiddenProfiles()
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), FLAGS)
        ids(context).forEach { id ->
            val choice = SessionActivityWidgetSettings.get(context, id)
            val scoped = current != null && choice?.matches(current, hidden) == true
            val snapshot = if (scoped && current == owner) snapshots[choice?.profile] else null
            val status =
                when {
                    privateOnLauncher(context) -> {
                        context.getString(R.string.widget_sessions_locked)
                    }

                    current == null -> {
                        context.getString(R.string.widget_no_connection)
                    }

                    !scoped -> {
                        context.getString(R.string.widget_sessions_choose_profile)
                    }

                    snapshot == null -> {
                        context.getString(R.string.widget_sessions_no_snapshot)
                    }

                    else -> {
                        snapshotStatus(context, snapshot, choice?.profile in refreshFailed)
                    }
                }
            val config =
                PendingIntent.getActivity(
                    context,
                    id,
                    Intent(
                        context,
                        SessionActivityWidgetSettingsActivity::class.java,
                    ).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                    FLAGS,
                )
            manager.updateAppWidget(id, sessionActivityViews(context, snapshot?.running, status, open, config))
        }
    }

    private fun snapshotStatus(
        context: Context,
        snapshot: SessionActivitySnapshot,
        failed: Boolean,
    ): String {
        val stale = snapshot.isStale(SystemClock.elapsedRealtime(), failed)
        val resource =
            if (stale) {
                R.string.widget_stale_at
            } else {
                R.string.widget_updated_at
            }
        // The launcher can retain this RemoteViews after process death; always show the date.
        val flags = DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
        return context.getString(resource, DateUtils.formatDateTime(context, snapshot.updatedAt, flags))
    }
}
