package com.m57.hermescontrol.notification

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.m57.hermescontrol.CronJobsScreen
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.config.ServerStoreState
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.NativeSessionStore
import com.m57.hermescontrol.data.remote.NativeTokens
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.isGatewayAuthCookieName
import com.m57.hermescontrol.data.remote.isSessionCookieName
import com.m57.hermescontrol.data.tunnel.SshTunnelStore
import com.m57.hermescontrol.data.tunnel.tunnelOriginOf
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie

private const val POLL_INTERVAL_MS = 60_000L
private const val MAX_BACKOFF_MS = 15 * 60_000L
private const val CALL_TIMEOUT_MS = 10_000L
private const val CRON_JOBS_PATH = "api/cron/jobs"

internal fun otherCronProfiles(state: ServerStoreState): List<ConnectionProfile> =
    if (state.notifyCronCompletions && state.notifyCronAcrossConnections) {
        state.connectionProfiles.filter {
            it.id != (state.selectedProfileId ?: AuthManager.DEFAULT_PROFILE_ID) &&
                !it.baseUrl.isNullOrBlank() &&
                (it.wsAuthParam == "token" || it.wsAuthParam == "ticket")
        }
    } else {
        emptyList()
    }

internal fun startOtherGatewayCronAlerts(
    context: Context,
    scope: CoroutineScope,
) {
    scope.launch {
        AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
        combine(
            AuthManager.serverStore.stateFlow,
            ChatNotificationService.appForeground,
            ProfileLock.state,
            AuthManager.authGenerationFlow,
        ) { settings, foreground, lock, generation ->
            generation to if (foreground || lock.locked) emptyList() else otherCronProfiles(settings)
        }.distinctUntilChanged()
            .collectLatest { (generation, profiles) ->
                val permits = Semaphore(2)
                coroutineScope {
                    profiles.forEach { profile ->
                        launch { watchOtherGateway(context, profile, generation, permits) }
                    }
                }
            }
    }
}

private suspend fun watchOtherGateway(
    context: Context,
    profile: ConnectionProfile,
    generation: Long,
    permits: Semaphore,
) {
    // Never fall back to the selected server's URL or auth mode for an unstamped profile.
    val baseUrl = profile.baseUrl ?: return
    val endpoint =
        try {
            ServerEndpoint.parseForBuild(baseUrl)
        } catch (_: IllegalArgumentException) {
            return
        }
    val owner = DataScope(profile.id, endpoint.baseUrl.toString(), AuthManager.DEFAULT_PROFILE_ID, generation)
    val canMonitor = {
        ProfileLock.allows(CronJobsScreen) &&
            !ChatNotificationService.isAppInForeground() &&
            AuthManager.authGenerationFlow.value == generation &&
            !AuthManager.getToken().isNullOrBlank() &&
            profile in otherCronProfiles(AuthManager.serverStore.getLatestState()) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    var rejected: SavedGatewayCredentials? = null
    var consecutiveFailures = 0
    while (true) {
        if (!canMonitor()) {
            delay(POLL_INTERVAL_MS)
            continue
        }
        val succeeded =
            CronSnapshotDelivery.process.refreshAndDeliver(
                context = context,
                owner = owner,
                isEligible = canMonitor,
                loadJobs = {
                    permits.withPermit {
                        if (!canMonitor()) return@withPermit null
                        try {
                            withTimeoutOrNull(CALL_TIMEOUT_MS) {
                                val credentials =
                                    savedGatewayCredentials(profile, endpoint, CRON_JOBS_PATH)
                                        ?: return@withTimeoutOrNull null
                                if (credentials == rejected || !canMonitor()) return@withTimeoutOrNull null
                                val response =
                                    ApiClient
                                        .createScopedService(
                                            owner,
                                            credentials.token,
                                            credentials.cookies,
                                            CALL_TIMEOUT_MS,
                                        ).getCronJobs(profile = owner.activeProfileId)
                                if (response.code() == 401 || response.code() == 403) rejected = credentials
                                if (!response.isSuccessful ||
                                    credentials != savedGatewayCredentials(profile, endpoint, CRON_JOBS_PATH)
                                ) {
                                    return@withTimeoutOrNull null
                                }
                                response.body()
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // A failed background read must not trigger selected-profile auth recovery or log credentials.
                            null
                        }
                    }
                },
                postAlert = { alert -> postCronAlert(context, owner, alert, profile.name) },
            )
        consecutiveFailures = if (succeeded) 0 else (consecutiveFailures + 1).coerceAtMost(4)
        val backoffMs =
            if (consecutiveFailures == 0) {
                POLL_INTERVAL_MS
            } else {
                minOf(POLL_INTERVAL_MS shl consecutiveFailures, MAX_BACKOFF_MS)
            }
        delay(backoffMs + kotlin.random.Random.nextLong(500L, 5_001L))
    }
}

internal data class SavedGatewayCredentials(
    val token: String? = null,
    val cookies: List<Cookie> = emptyList(),
    val native: NativeTokens? = null,
) {
    override fun toString(): String = "SavedGatewayCredentials(redacted)"
}

/** The stored credentials for reading [path] on a gateway that is not selected; null when it cannot be read. */
internal suspend fun savedGatewayCredentials(
    profile: ConnectionProfile,
    endpoint: ServerEndpoint,
    path: String,
): SavedGatewayCredentials? {
    // Tunnels are owned by the selected connection. Never try a direct fallback.
    if (SshTunnelStore.loadFailed || SshTunnelStore.get(tunnelOriginOf(profile.baseUrl))?.enabled == true) return null
    // Sign-in installs a dashboard cookie AND a stored WebSocket ticket in gated mode.
    // An old cookie alone is not enough if the app can no longer open that connection.
    val storedCredential = AuthManager.getProfileToken(profile.id)?.takeIf(String::isNotBlank) ?: return null
    return when (profile.wsAuthParam) {
        "ticket" -> {
            NativeSessionStore.get(profile.id, endpoint.baseUrl)?.let { return SavedGatewayCredentials(native = it) }
            if (!CookieManager.isInitialized()) return null
            val url = endpoint.resolve(path)
            val cookies =
                CookieManager.cookieJar
                    .snapshotForRequest(profile.id, url)
                    .filter { isGatewayAuthCookieName(it.name) }
            cookies
                .takeIf { list -> list.any { isSessionCookieName(it.name) } }
                ?.let { SavedGatewayCredentials(cookies = it) }
        }

        "token" -> {
            AuthManager
                .getProfileToken(profile.id)
                ?.takeIf(String::isNotBlank)
                ?.let { SavedGatewayCredentials(token = it) }
        }

        else -> {
            null
        }
    }
}
