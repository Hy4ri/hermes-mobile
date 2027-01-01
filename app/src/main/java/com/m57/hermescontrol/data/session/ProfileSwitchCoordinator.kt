package com.m57.hermescontrol.data.session

import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.NativeSessionStore
import com.m57.hermescontrol.data.remote.NativeTokens
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.HttpUrl

/**
 * The single flow that performs a profile switch — the mobile equivalent of
 * desktop's re-home (``requestFreshSession`` + socket swap). Every surface
 * that switches profiles goes through here, so the switch is atomic instead
 * of a pile of scattered patches.
 *
 * Order matters:
 *  1. (No server call: the active profile is local to this device, #1764.)
 *  2. Persist the LOCAL selection — the REST interceptor (``?profile=``) and
 *     the WS params injector (``params.profile``) now scope everything to the
 *     new profile. The per-server token fallback (phase 1) keeps auth intact:
 *     no re-login, restart-safe.
 *  3. Emit [switched] BEFORE the socket re-dial, so chat wipes its stale
 *     conversation first — when the reconnected socket delivers
 *     ``gateway.ready``, ``handleGatewayReady`` sees no open session and
 *     auto-creates a FRESH session in the new profile (desktop parity).
 *  4. Re-dial the WebSocket so the gateway re-homes chat to the new profile.
 */
object ProfileSwitchCoordinator {
    /**
     * Dispatcher for the blocking network hops below.
     *
     * Injectable so tests can drive the whole switch on a TestDispatcher. With the
     * real Dispatchers.IO these paths hop to a live thread pool and the ORDER of
     * the mocked calls becomes load-dependent -- ProfileSwitchCoordinatorTest's
     * Ordering.SEQUENCE checks passed on an idle machine but lost 2 tests while the
     * emulator saturated the CPU, and its setMain-less sibling tests failed
     * outright whenever another class had left Dispatchers.Main broken.
     */
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    private val _switched = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val switched: SharedFlow<String> = _switched.asSharedFlow()

    private val _connectionSwitched = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val connectionSwitched: SharedFlow<String> = _connectionSwitched.asSharedFlow()
    private val switchMutex = Mutex()

    suspend fun switchProfile(name: String): NetworkResult<Unit> = switchProfileGuarded(name) { true }

    /** Recheck a launcher target after acquiring the same mutex as all connection/profile switches. */
    internal suspend fun switchProfileIf(
        name: String,
        stillValid: () -> Boolean,
    ): Boolean = switchProfileGuarded(name, stillValid) is NetworkResult.Success

    private suspend fun switchProfileGuarded(
        name: String,
        stillValid: () -> Boolean,
    ): NetworkResult<Unit> =
        switchMutex.withLock {
            if (!stillValid()) return@withLock NetworkResult.Failure(NetworkError.Http(409, "Profile scope changed"))
            // #1643: refuse before the REST call so the server's sticky profile never flips.
            if (!ProfileLock.allowsActiveProfile(name)) return@withLock lockedFailure()
            // Once committed, finish the re-dial even if the caller (such as a widget tap) is replaced.
            withContext(NonCancellable) {
                // #1764: the active profile is local to this device, not the server's sticky profile.
                AuthManager.setActiveProfileId(name)
                _switched.emit(name)
                // connect() may perform blocking ticket mint I/O.
                withContext(ioDispatcher) {
                    HermesWsClient.disconnect(clearPendingMessages = true)
                    HermesWsClient.connect()
                }
            }
            NetworkResult.Success(Unit)
        }

    /**
     * Switches the CONNECTION profile — which server the app talks to (e.g.
     * LAN "default" vs a Tailscale host). Unlike [switchProfile] (which only
     * re-scopes the SERVER-side Hermes profile over the same socket), this
     * re-points Retrofit AND re-dials the WebSocket, because the socket stays
     * glued to the old server otherwise: after a switch every REST tab talks
     * to the new server while chat keeps streaming from the old gateway
     * (split-brain reproduced live 2026-08-12 on the hyari emulator).
     *
     * Order matters:
     *  1. Persist the LOCAL selection — the token cache, cookie scope and
     *     [AuthManager.contextFlow] re-home to the new profile.
     *  2. Rebuild Retrofit so REST targets the new server.
     *  3. Emit [connectionSwitched] BEFORE the socket re-dial, so chat wipes
     *     its stale conversation first; the re-dialed socket then delivers
     *     gateway.ready → handleGatewayReady auto-creates a FRESH session on
     *     the new server (desktop requestFreshSession parity).
     *  4. Re-dial the WebSocket off the main thread (the ticket mint does
     *     blocking I/O — NetworkOnMainThreadException otherwise).
     */
    suspend fun switchConnectionProfile(profileId: String?) {
        switchMutex.withLock {
            if (!ProfileLock.allowsConnection(profileId)) return@withLock
            HermesWsClient.disconnect(clearPendingMessages = true)
            prepareConnectionProfileUnlocked(profileId)
            withContext(ioDispatcher) {
                HermesWsClient.connect()
            }
        }
    }

    /**
     * Selects one agent on any saved gateway as a single switch with a single dial. Selecting the agent that is
     * already selected re-homes the app: chat and queued messages are wiped and the socket signs in again.
     *
     * The switch always finishes consistently, but it leaves the app disconnected when [mayDial] is false by then.
     */
    internal suspend fun switchAgent(
        connectionProfileId: String,
        profileName: String,
        mayDial: () -> Boolean,
    ): Boolean =
        switchMutex.withLock {
            val isDefaultConnection = connectionProfileId == AuthManager.DEFAULT_PROFILE_ID
            // A lock made on the unnamed default connection stores null for it.
            val connectionAllowed =
                ProfileLock.allowsConnection(connectionProfileId) ||
                    (isDefaultConnection && ProfileLock.allowsConnection(null))
            // Both are checked first: a refusal must not leave the app half way, on the wrong agent.
            if (!connectionAllowed || !ProfileLock.allowsActiveProfile(profileName)) return@withLock false
            withContext(NonCancellable) {
                HermesWsClient.disconnect(clearPendingMessages = true)
                val selected = AuthManager.getSelectedProfileId() ?: AuthManager.DEFAULT_PROFILE_ID
                if (selected != connectionProfileId) prepareConnectionProfileUnlocked(connectionProfileId)
                AuthManager.setActiveProfileId(profileName)
                _switched.emit(profileName)
                withContext(ioDispatcher) {
                    if (mayDial()) HermesWsClient.connect()
                }
            }
            true
        }

    /** Promote an authenticated draft, never exposing it as the active profile without credentials. */
    internal suspend fun addConnectionProfile(
        profile: ConnectionProfile,
        expectedSelection: String?,
        url: HttpUrl,
        token: String,
        cookies: List<Cookie>,
        expectedAuthGeneration: Long,
        nativeTokens: NativeTokens? = null,
    ): Boolean =
        switchMutex.withLock {
            if (!ProfileLock.allowsConnection(profile.id) ||
                AuthManager.getSelectedProfileId() != expectedSelection ||
                AuthManager.authGenerationFlow.value != expectedAuthGeneration
            ) {
                return@withLock false
            }
            withContext(NonCancellable) {
                if (nativeTokens != null) NativeSessionStore.install(profile.id, url, nativeTokens)
                if (cookies.isNotEmpty()) CookieManager.cookieJar.stageNewProfile(profile.id, url, cookies)
                AuthManager.setProfileToken(profile.id, token)
                AuthManager.appendConnectionProfile(profile)
                HermesWsClient.disconnect(clearPendingMessages = true)
                prepareConnectionProfileUnlocked(profile.id)
                withContext(ioDispatcher) { HermesWsClient.connect() }
            }
            true
        }

    /** Re-home REST/auth state without opening a socket (used by the login flow). */
    suspend fun prepareConnectionProfile(profileId: String?) {
        switchMutex.withLock {
            if (!ProfileLock.allowsConnection(profileId)) return@withLock
            HermesWsClient.disconnect(clearPendingMessages = true)
            prepareConnectionProfileUnlocked(profileId)
        }
    }

    private fun lockedFailure(): NetworkResult<Unit> =
        NetworkResult.Failure(NetworkError.Http(LOCKED_HTTP_CODE, "Profile lock is on"))

    /** Synthetic status for a switch refused by the local profile lock (#1643); never sent by a server. */
    const val LOCKED_HTTP_CODE = 423

    private suspend fun prepareConnectionProfileUnlocked(profileId: String?) {
        AuthManager.setSelectedProfileId(profileId)
        withContext(ioDispatcher) {
            AuthManager.syncCookieStoreForProfile(profileId)
            ApiClient.rebuild()
        }
        _connectionSwitched.emit(profileId.orEmpty())
    }
}
