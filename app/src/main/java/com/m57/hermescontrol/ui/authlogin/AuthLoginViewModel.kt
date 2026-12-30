package com.m57.hermescontrol.ui.authlogin

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.config.resolveBaseUrl
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.AuthPayloads
import com.m57.hermescontrol.data.remote.CertificateOrigin
import com.m57.hermescontrol.data.remote.ClientCertificates
import com.m57.hermescontrol.data.remote.NativeSessionStore
import com.m57.hermescontrol.data.remote.NativeTokens
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ServerCertificateFailure
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.ServerTrust
import com.m57.hermescontrol.data.remote.await
import com.m57.hermescontrol.data.remote.classifyServerCertificateFailure
import com.m57.hermescontrol.data.remote.isClientCertificateAuthenticationFailure
import com.m57.hermescontrol.data.remote.requiresLocalNetworkPermission
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.tunnel.AddGatewayTunnel
import com.m57.hermescontrol.data.tunnel.SshTunnelController
import com.m57.hermescontrol.data.tunnel.SshTunnelState
import com.m57.hermescontrol.ui.common.sshTunnelFailureMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * What auth the dashboard requires. Derived authoritatively from
 * `GET /api/status` (`auth_required` + `auth_providers`), not by sniffing
 * redirects — the status JSON is the source of truth.
 */
enum class DashboardAuthMode {
    /** Dashboard has no auth gate (loopback / `--insecure`) — just needs a session token. */
    TOKEN_ONLY,

    /** Dashboard has basic auth (gated `0.0.0.0` bind) — needs username + password. */
    BASIC_AUTH,

    /** Dashboard requires both basic auth credentials and a session token. */
    ALL,

    /**
     * Dashboard signs in through the system browser (OIDC, Nous Portal, ...): the
     * gateway's RFC 8252 native flow (loopback redirect + PKCE, issue #1515).
     */
    BROWSER,
}

data class AuthLoginUiState(
    val baseUrl: String = ServerEndpoint.DEFAULT_BASE_URL,
    val transportWarning: String? = null,
    val token: String = "",
    val username: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    val probing: Boolean = false,
    val preparing: Boolean = false,
    val canEditTransportOptions: Boolean = true,
    val lanPermissionNeeded: Boolean = false,
    val authMode: DashboardAuthMode? = null,
    /** Interactive sign-in options the dashboard advertises; empty until a gated probe succeeds. */
    val providers: List<AuthProviderOption> = emptyList(),
    val selectedProvider: String? = null,
    /** False when the gateway predates the native (browser) login flow. */
    val browserSupported: Boolean = true,
    /** A browser sign-in is in flight and waiting for the redirect back to the app. */
    val browserWaiting: Boolean = false,
    val connectionSuccess: Boolean = false,
    val errorMessage: String? = null,
    val serverCertificateError: Boolean = false,
    val loggedInProfiles: List<ConnectionProfile> = emptyList(),
)

class AuthLoginViewModel(
    private val app: Application,
    private val addGateway: Boolean = false,
) : ViewModel() {
    private val _uiState =
        MutableStateFlow(
            AuthLoginUiState(
                baseUrl = if (addGateway) "" else AuthManager.getBaseUrl(),
            ),
        )
    val uiState: StateFlow<AuthLoginUiState> = _uiState.asStateFlow()

    internal val addGatewayTunnel = if (addGateway) AddGatewayTunnel(app) else null
    private var draftSelection: String? = null
    private var draftAuthGeneration = 0L
    private var activeTransport: ServerEndpoint? = null
    private var draftAttempt: DraftAttempt? = null
    private var probeJob: Job? = null
    private var connectJob: Job? = null
    private var permissionJob: Job? = null
    private var browserJob: Job? = null

    private data class DraftAttempt(
        val endpoint: ServerEndpoint,
        val cookies: AddGatewayCookies,
        val client: OkHttpClient,
    )

    private fun candidateFor(endpoint: ServerEndpoint): DraftAttempt? {
        val tunnel = addGatewayTunnel ?: return null
        draftAttempt?.takeIf { it.endpoint == endpoint }?.let { return it }
        val cookies = AddGatewayCookies(endpoint.baseUrl)
        val client =
            OkHttpProvider.probe
                .newBuilder()
                .cookieJar(cookies)
                // Even a second login on the same origin must not inherit the active OIDC bearer.
                .apply { interceptors().remove(OkHttpProvider.nativeSessionInterceptor) }
                .let(tunnel::configure)
                .build()
        return DraftAttempt(endpoint, cookies, client).also { draftAttempt = it }
    }

    private suspend fun promote(
        attempt: DraftAttempt,
        token: String,
        authParam: String,
        nativeTokens: NativeTokens? = null,
    ): Boolean {
        val url = attempt.endpoint.baseUrl
        return ProfileSwitchCoordinator.addConnectionProfile(
            profile = ConnectionProfile(name = url.host, baseUrl = url.toString(), wsAuthParam = authParam),
            expectedSelection = draftSelection,
            url = url,
            token = token,
            cookies = if (authParam == "ticket" && nativeTokens == null) attempt.cookies.snapshot() else emptyList(),
            expectedAuthGeneration = draftAuthGeneration,
            nativeTokens = nativeTokens,
        )
    }

    private var refreshedConnectionId: String? = null
    private var refreshedBaseUrl: String? = null
    internal var sdkVersion: Int = Build.VERSION.SDK_INT
    private var permissionAttempt = 0
    private var pendingLanAction: (() -> Unit)? = null
    private var pendingLanUrl: String? = null
    private var pendingLanProfileId: String? = null

    init {
        if (!addGateway) loadLoggedInProfiles()
    }

    /** Refresh cached login state when the selected local connection changes. */
    fun refreshForSelectedConnection() {
        val selectedConnectionId = AuthManager.getSelectedProfileId()
        if (addGateway) {
            draftSelection = selectedConnectionId
            draftAuthGeneration = AuthManager.authGenerationFlow.value
            activeTransport =
                if (AuthManager.getToken().isNullOrBlank()) {
                    null
                } else {
                    runCatching { AuthManager.endpointForBuild() }.getOrNull()
                }
            return
        }
        val currentBaseUrl = AuthManager.getBaseUrl()
        if (selectedConnectionId == refreshedConnectionId && currentBaseUrl == refreshedBaseUrl) {
            loadLoggedInProfiles()
            return
        }

        refreshedConnectionId = selectedConnectionId
        refreshedBaseUrl = currentBaseUrl
        cancelLanPermissionRequest()
        browserJob?.cancel()
        certificatePrompt.reset()
        _uiState.value = AuthLoginUiState(baseUrl = currentBaseUrl)
        loadLoggedInProfiles()
    }

    fun loadLoggedInProfiles() {
        val allProfiles = AuthManager.getConnectionProfiles()
        val loggedIn =
            allProfiles.filter { profile ->
                val token = AuthManager.getProfileToken(profile.id)
                !token.isNullOrBlank()
            }
        _uiState.update { it.copy(loggedInProfiles = loggedIn) }
    }

    fun useExistingProfile(profileId: String) {
        cancelLanPermissionRequest()
        viewModelScope.launch {
            ProfileSwitchCoordinator.switchConnectionProfile(profileId)
            _uiState.update { it.copy(connectionSuccess = true) }
        }
    }

    companion object {
        private const val TAG = "AuthLoginVM"
    }

    private val probeClient: OkHttpClient =
        com.m57.hermescontrol.data.remote.OkHttpProvider.probe

    internal val certificatePrompt = CertificatePromptController()

    internal fun saveCertificate() {
        if (!_uiState.value.canEditTransportOptions) return
        val expected = ClientCertificates.state.value
        certificatePrompt.save(viewModelScope, ClientCertificates::verifyCandidate) { url, alias ->
            val previous = url.takeIf { CertificateOrigin.from(it)!!.storageKey in expected }
            ClientCertificates.save(previous, url, alias, expected)
            _uiState.update { it.copy(errorMessage = null, serverCertificateError = false) }
        }
    }

    fun onBaseUrlChange(value: String) {
        cancelLanPermissionRequest()
        certificatePrompt.reset()
        browserJob?.cancel()
        if (addGateway) {
            probeJob?.cancel()
            connectJob?.cancel()
            draftAttempt = null
            addGatewayTunnel?.close()
        }
        val trimmed = value.trim()
        val endpoint = runCatching { ServerEndpoint.parseForBuild(trimmed) }.getOrNull()
        val sharesTransport =
            endpoint != null &&
                activeTransport?.baseUrl?.let { active ->
                    // The SSH router matches host + port, independent of paths and scheme.
                    active.host == endpoint.baseUrl.host && active.port == endpoint.baseUrl.port
                } == true
        _uiState.update {
            it.copy(
                baseUrl = trimmed,
                transportWarning = endpoint?.securityWarning,
                canEditTransportOptions = !addGateway || !sharesTransport,
                errorMessage = null,
                serverCertificateError = false,
                authMode = null,
                providers = emptyList(),
                selectedProvider = null,
                token = if (addGateway) "" else it.token,
                username = if (addGateway) "" else it.username,
                password = if (addGateway) "" else it.password,
                probing = !addGateway && it.probing,
                browserWaiting = false,
                isLoading = false,
            )
        }
    }

    internal fun resetGatewayDiscovery() {
        if (!addGateway) return
        // A tunnel edit can change the server behind the same URL. Discard discovered credentials.
        onBaseUrlChange(_uiState.value.baseUrl)
    }

    /** Reset ephemeral connection state (called when screen leaves composition). */
    fun clearConnectionState() {
        cancelLanPermissionRequest()
        certificatePrompt.reset()
        if (addGateway) {
            probeJob?.cancel()
            connectJob?.cancel()
            browserJob?.cancel()
            draftAttempt = null
            addGatewayTunnel?.close()
            _uiState.value = AuthLoginUiState(baseUrl = "")
            return
        }
        // A browser sign-in keeps running (and keeps its spinner) while the user is away in the browser.
        _uiState.update {
            it.copy(
                connectionSuccess = false,
                errorMessage = null,
                serverCertificateError = false,
                isLoading = it.browserWaiting,
            )
        }
    }

    fun onProviderSelected(name: String) {
        val state = _uiState.value
        val provider = state.providers.firstOrNull { it.name == name } ?: return
        if (state.browserWaiting) return
        _uiState.update {
            it.copy(selectedProvider = provider.name, authMode = modeForProvider(provider), errorMessage = null)
        }
    }

    fun onTokenChange(value: String) {
        _uiState.update { it.copy(token = value.trim(), errorMessage = null) }
    }

    fun onUsernameChange(value: String) {
        _uiState.update { it.copy(username = value.trim(), errorMessage = null) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value, errorMessage = null) }
    }

    /** Resolve LAN hosts off the UI thread before any dashboard network operation. */
    private fun requestWithLanPermission(
        context: Context,
        url: String,
        profileId: String? = null,
        action: () -> Unit,
    ) {
        if (addGateway &&
            _uiState.value.let { it.preparing || it.probing || it.isLoading || it.lanPermissionNeeded }
        ) {
            return
        }
        val attempt = ++permissionAttempt
        pendingLanAction = null
        pendingLanUrl = null
        pendingLanProfileId = null
        _uiState.update {
            it.copy(
                lanPermissionNeeded = false,
                preparing = addGateway,
                errorMessage = if (addGateway) null else it.errorMessage,
            )
        }
        permissionJob =
            viewModelScope.launch {
                // LAN permission check MUST precede SSH connect/dial.
                // When an SSH tunnel is configured, its host decides the network gate.
                val tunnelHost = withContext(Dispatchers.IO) { SshTunnelController.configFor(url)?.host }
                val required =
                    withContext(Dispatchers.IO) { requiresLocalNetworkPermission(sdkVersion, url, tunnelHost) }
                if (attempt != permissionAttempt || !isCurrentLanTarget(url, profileId)) return@launch
                if (required &&
                    ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_LOCAL_NETWORK) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    pendingLanUrl = url
                    pendingLanProfileId = profileId
                    // Re-enter requestWithLanPermission after grant so prepare is never bypassed.
                    pendingLanAction = { requestWithLanPermission(context, url, profileId, action) }
                    _uiState.update { it.copy(lanPermissionNeeded = true, preparing = false, errorMessage = null) }
                    return@launch
                }

                // An SSH tunnel has to be dialed before the first dashboard request, and it
                // replaces the URL host as the address the platform actually connects to.
                val tunnel =
                    withContext(Dispatchers.IO) {
                        addGatewayTunnel?.prepareForBaseUrl(url) ?: SshTunnelController.prepareForBaseUrl(url)
                    }
                if (attempt != permissionAttempt || !isCurrentLanTarget(url, profileId)) return@launch
                val tunnelFailure =
                    when (tunnel) {
                        is SshTunnelState.Failed -> {
                            app.getString(sshTunnelFailureMessage(tunnel.reason))
                        }

                        is SshTunnelState.AwaitingHostKey -> {
                            app.getString(R.string.ssh_tunnel_error_host_key_unconfirmed, tunnel.fingerprint)
                        }

                        is SshTunnelState.Connecting -> {
                            app.getString(R.string.ssh_tunnel_status_connecting)
                        }

                        is SshTunnelState.Connected, SshTunnelState.Disabled -> {
                            null
                        }
                    }
                _uiState.update { it.copy(preparing = false) }
                if (tunnelFailure != null) {
                    if (isCurrentLanTarget(url, profileId)) {
                        _uiState.update { it.copy(errorMessage = tunnelFailure) }
                    }
                    return@launch
                }

                action()
            }
    }

    private fun isCurrentLanTarget(
        url: String,
        profileId: String?,
    ): Boolean =
        if (profileId == null) {
            _uiState.value.baseUrl == url
        } else {
            AuthManager
                .getConnectionProfiles()
                .firstOrNull { it.id == profileId }
                ?.let { runCatching { it.resolveBaseUrl(AuthManager.getBaseUrl()) }.getOrNull() == url } == true &&
                !AuthManager.getProfileToken(profileId).isNullOrBlank()
        }

    private fun cancelLanPermissionRequest() {
        permissionAttempt++
        if (addGateway) permissionJob?.cancel()
        pendingLanAction = null
        pendingLanUrl = null
        pendingLanProfileId = null
        _uiState.update { it.copy(lanPermissionNeeded = false, preparing = false) }
    }

    fun onLanPermissionResult(granted: Boolean) {
        val action = pendingLanAction ?: return
        val url = pendingLanUrl
        val profileId = pendingLanProfileId
        cancelLanPermissionRequest()
        if (url == null || !isCurrentLanTarget(url, profileId)) return
        if (granted) {
            action()
        } else {
            _uiState.update {
                it.copy(errorMessage = app.getString(R.string.connect_error_lan_permission_denied))
            }
        }
    }

    fun requestProbe(context: Context) {
        requestWithLanPermission(context, _uiState.value.baseUrl, action = ::probe)
    }

    fun requestConnect(context: Context) {
        requestWithLanPermission(context, _uiState.value.baseUrl, action = ::connect)
    }

    fun requestBrowserLogin(
        context: Context,
        openBrowser: (String) -> Unit,
    ) {
        requestWithLanPermission(context, _uiState.value.baseUrl) { startBrowserLogin(openBrowser) }
    }

    fun requestExistingProfile(
        context: Context,
        profileId: String,
    ) {
        val profile = AuthManager.getConnectionProfiles().firstOrNull { it.id == profileId } ?: return
        if (AuthManager.getProfileToken(profileId).isNullOrBlank()) return
        val url = runCatching { profile.resolveBaseUrl(AuthManager.getBaseUrl()) }.getOrNull() ?: return
        requestWithLanPermission(context, url, profileId) { useExistingProfile(profileId) }
    }

    /**
     * Step 1: Probe the dashboard to detect what auth it needs.
     *
     * Uses the public `GET /api/status` endpoint as the authoritative source:
     * it reports `auth_required` (gate engaged on non-loopback binds), the
     * provider names and the advertised `auth_flows`. For a gated dashboard the
     * sign-in options come from `GET /api/auth/providers`; each one maps to a
     * [DashboardAuthMode] (password form or system-browser sign-in).
     */
    fun probe() {
        val certificateAttempt = certificatePrompt.reset()
        val state = _uiState.value
        val endpoint =
            runCatching { ServerEndpoint.parseForBuild(state.baseUrl) }.getOrNull()
        if (endpoint == null) {
            _uiState.update {
                it.copy(
                    errorMessage = app.getString(R.string.connect_error_url_invalid),
                    serverCertificateError = false,
                )
            }
            return
        }

        val draft = candidateFor(endpoint)
        _uiState.update {
            it.copy(probing = true, errorMessage = null, serverCertificateError = false, authMode = null)
        }

        probeJob =
            viewModelScope.launch {
                var probeFailure: ProbeFailure? = null
                val result =
                    withContext(Dispatchers.IO) {
                        probeDashboardInternal(endpoint, draft?.client ?: probeClient) { probeFailure = it }
                    }
                val clientCertificateFailure = probeFailure == ProbeFailure.CLIENT_CERTIFICATE
                val untrustedServerCert = probeFailure == ProbeFailure.SERVER_CERTIFICATE_UNTRUSTED
                val serverCertVerificationFailed = probeFailure == ProbeFailure.SERVER_CERTIFICATE_VERIFICATION
                _uiState.update {
                    it.copy(
                        probing = false,
                        authMode = result?.authMode,
                        providers = result?.providers.orEmpty(),
                        selectedProvider = result?.selectedProvider,
                        browserSupported = result?.browserSupported ?: true,
                        token = result?.extractedToken ?: it.token,
                        serverCertificateError = result == null && untrustedServerCert,
                        errorMessage =
                            if (result == null) {
                                app.getString(
                                    when {
                                        clientCertificateFailure && !state.canEditTransportOptions -> {
                                            R.string.add_gateway_transport_in_use
                                        }

                                        clientCertificateFailure -> {
                                            R.string.mtls_prompt_connection_error
                                        }

                                        untrustedServerCert -> {
                                            serverCertificateErrorResId()
                                        }

                                        serverCertVerificationFailed -> {
                                            R.string.auth_login_error_certificate_failed
                                        }

                                        else -> {
                                            R.string.auth_login_error_unreachable
                                        }
                                    },
                                )
                            } else {
                                null
                            },
                    )
                }
                // Publish the failed probe state before offering the dialog so a fast save cannot be overwritten by it.
                if (clientCertificateFailure && state.canEditTransportOptions) {
                    certificatePrompt.offer(certificateAttempt, endpoint.baseUrl)
                }
                if (addGateway && result?.authMode == DashboardAuthMode.TOKEN_ONLY &&
                    !result.extractedToken.isNullOrBlank()
                ) {
                    connect()
                }
            }
    }

    /**
     * Result of probing the dashboard.
     */
    private enum class ProbeFailure {
        CLIENT_CERTIFICATE,
        SERVER_CERTIFICATE_UNTRUSTED,
        SERVER_CERTIFICATE_VERIFICATION,
    }

    private fun serverCertificateErrorResId(): Int =
        when {
            ServerTrust.activeOrFalse -> R.string.auth_login_error_certificate_failed
            ServerTrust.enabledOrFalse -> R.string.auth_login_error_certificate_restart
            else -> R.string.auth_login_error_certificate_untrusted
        }

    private data class ProbeResult(
        val authMode: DashboardAuthMode,
        val extractedToken: String? = null,
        val providers: List<AuthProviderOption> = emptyList(),
        val selectedProvider: String? = null,
        val browserSupported: Boolean = true,
    )

    /**
     * Derives the initial [DashboardAuthMode] from the authoritative `/api/status` gate flag and the
     * advertised sign-in options.
     *
     * - Gate down (loopback / `--insecure`): session token, extracted from the SPA
     *   when available or entered manually.
     * - Gate up with interactive providers: the first advertised provider decides (password form vs
     *   system browser); the user can switch when several are offered.
     * - Gate up with only the non-interactive `session-token` provider: manual session token entry.
     * - Gate up with no advertised providers at all: keeps the legacy password form.
     *
     * Internal + pure so it is unit-testable without a live server.
     */
    internal fun deriveAuthMode(
        authRequired: Boolean,
        providers: List<AuthProviderOption>,
        sessionTokenSupported: Boolean = false,
    ): DashboardAuthMode =
        when {
            !authRequired -> DashboardAuthMode.TOKEN_ONLY
            providers.isNotEmpty() -> modeForProvider(providers.first())
            sessionTokenSupported -> DashboardAuthMode.TOKEN_ONLY
            else -> DashboardAuthMode.BASIC_AUTH
        }

    /** A provider that takes a password gets the form; every other provider signs in via the browser. */
    internal fun modeForProvider(provider: AuthProviderOption): DashboardAuthMode =
        if (provider.supportsPassword) DashboardAuthMode.BASIC_AUTH else DashboardAuthMode.BROWSER

    /**
     * Probes `GET /api/status` and derives the [DashboardAuthMode] from the
     * authoritative `auth_required` + `auth_providers` fields.
     *
     * Returns null if the dashboard is unreachable. When [ProbeResult.extractedToken]
     * is non-null, the session token was found embedded in the dashboard SPA HTML
     * (loopback mode only) and can be auto-populated.
     */
    private suspend fun probeDashboardInternal(
        endpoint: ServerEndpoint,
        client: OkHttpClient,
        onFailure: (ProbeFailure) -> Unit,
    ): ProbeResult? {
        // Step 1: reachability + sign-in options from the public status endpoint.
        val info =
            try {
                probeGatewayAuth(client, endpoint)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isClientCertificateAuthenticationFailure(endpoint.baseUrl, e)) {
                    onFailure(ProbeFailure.CLIENT_CERTIFICATE)
                } else {
                    when (classifyServerCertificateFailure(endpoint.baseUrl, e)) {
                        ServerCertificateFailure.UNTRUSTED_CHAIN -> {
                            onFailure(ProbeFailure.SERVER_CERTIFICATE_UNTRUSTED)
                        }

                        ServerCertificateFailure.VERIFICATION_FAILED -> {
                            onFailure(ProbeFailure.SERVER_CERTIFICATE_VERIFICATION)
                        }

                        null -> {}
                    }
                }
                Log.w(TAG, "Status probe failed: ${e.message}")
                null
            } ?: return null // Dashboard unreachable or status unreadable

        // No gate (loopback / --insecure): token mode. Try to grab the embedded token.
        if (!info.authRequired) {
            var extractedToken: String? = null
            try {
                val spaReq =
                    Request
                        .Builder()
                        .url(endpoint.baseUrl)
                        .get()
                        .build()
                val body = client.newCall(spaReq).await().use { it.body.string() }
                val tokenMatch = Regex("""__HERMES_SESSION_TOKEN__\s*=\s*"([^"]+)"""").find(body)
                extractedToken = tokenMatch?.groupValues?.getOrNull(1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "SPA token extraction failed: ${e.message}")
            }
            // #1687: extraction is optional; ungated dashboards still accept a manual token.
            return ProbeResult(authMode = DashboardAuthMode.TOKEN_ONLY, extractedToken = extractedToken)
        }

        // Gate engaged (non-loopback bind): each advertised provider maps to a sign-in mode.
        val selected = info.providers.firstOrNull()
        return ProbeResult(
            authMode = deriveAuthMode(true, info.providers, info.sessionTokenSupported),
            providers = info.providers,
            selectedProvider = selected?.name,
            browserSupported = info.browserSupported,
        )
    }

    /**
     * Result of a successful connect attempt.
     */
    private data class ConnectResult(
        /** WS credential: session token (loopback) or WS ticket (gated). */
        val wsCredential: String,
    )

    /**
     * Step 2: Connect using the detected auth mode.
     */
    fun connect() {
        val state = _uiState.value
        val endpoint =
            runCatching { ServerEndpoint.parseForBuild(state.baseUrl) }.getOrNull()
                ?: return

        val draft = candidateFor(endpoint)
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }

        connectJob =
            viewModelScope.launch {
                val result =
                    withContext(Dispatchers.IO) {
                        when (state.authMode) {
                            DashboardAuthMode.TOKEN_ONLY -> {
                                val token = connectTokenOnly(endpoint, state.token, draft?.client)
                                if (token != null) ConnectResult(wsCredential = token) else null
                            }

                            DashboardAuthMode.BASIC_AUTH -> {
                                connectBasicAuth(
                                    endpoint,
                                    state.username,
                                    state.password,
                                    state.selectedProvider,
                                    draft?.client,
                                )
                            }

                            DashboardAuthMode.ALL -> {
                                connectBasicAuth(
                                    endpoint,
                                    state.username,
                                    state.password,
                                    state.selectedProvider,
                                    draft?.client,
                                )
                            }

                            DashboardAuthMode.BROWSER -> {
                                // Started through startBrowserLogin(), which needs an Activity to open the browser.
                                _uiState.update { it.copy(isLoading = false) }
                                null
                            }

                            null -> {
                                null
                            }
                        }
                    }

                if (result != null) {
                    ensureActive()
                    if (draft != null) {
                        val authParam = if (state.authMode == DashboardAuthMode.TOKEN_ONLY) "token" else "ticket"
                        val connected = promote(draft, result.wsCredential, authParam)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                connectionSuccess = connected,
                                errorMessage =
                                    if (connected) {
                                        null
                                    } else {
                                        app.getString(
                                            R.string.add_gateway_selection_changed,
                                        )
                                    },
                            )
                        }
                        return@launch
                    }
                    AuthManager.setBaseUrl(state.baseUrl)
                    NativeSessionStore.clear(AuthManager.getSelectedProfileId() ?: AuthManager.DEFAULT_PROFILE_ID)
                    AuthManager.setToken(result.wsCredential)
                    if (state.authMode == DashboardAuthMode.TOKEN_ONLY) {
                        // Loopback mode — no session cookie; ensure any stale one
                        // is cleared so the jar only sends the Bearer token.
                        AuthManager.setSessionCookie(null)
                        AuthManager.setWsAuthParam("token")
                    } else {
                        // Gated (BASIC_AUTH / ALL): the session cookie was captured
                        // automatically by the shared CookieJar during the login
                        // call (issue #470), so we keep it and switch the WS auth
                        // param to the ticket minted above.
                        AuthManager.setWsAuthParam("ticket")
                    }
                    ProfileSwitchCoordinator.switchConnectionProfile(AuthManager.getSelectedProfileId())
                    _uiState.update { it.copy(isLoading = false, connectionSuccess = true) }
                }
            }
    }

    /**
     * Validate the token by calling /api/status with it.
     */
    private suspend fun connectTokenOnly(
        endpoint: ServerEndpoint,
        token: String,
        candidateClient: OkHttpClient?,
    ): String? {
        if (token.isBlank()) {
            _uiState.update {
                it.copy(isLoading = false, errorMessage = app.getString(R.string.auth_login_error_token_required))
            }
            return null
        }

        val tempApi =
            if (candidateClient == null) {
                ApiClient.createTempService(endpoint.baseUrl.toString(), token)
            } else {
                ApiClient.createTempService(endpoint.baseUrl.toString(), token, candidateClient)
            }
        val result = safeApiCall { tempApi.getSessions() }

        return when (result) {
            is com.m57.hermescontrol.data.remote.NetworkResult.Success -> {
                token
            }

            is com.m57.hermescontrol.data.remote.NetworkResult.Failure -> {
                val msg =
                    when (val err = result.error) {
                        is com.m57.hermescontrol.data.remote.NetworkError.Http -> {
                            when (err.code) {
                                401 -> app.getString(R.string.connect_error_401)
                                403 -> app.getString(R.string.connect_error_403)
                                else -> app.getString(R.string.connect_error_http_code, err.code)
                            }
                        }

                        is com.m57.hermescontrol.data.remote.NetworkError.AuthExpired -> {
                            app.getString(R.string.connect_error_401)
                        }

                        is com.m57.hermescontrol.data.remote.NetworkError.Connection -> {
                            app.getString(R.string.connect_error_connection_failed, err.cause.message ?: "")
                        }

                        is com.m57.hermescontrol.data.remote.NetworkError.Unknown -> {
                            app.getString(R.string.connect_error_connection_failed, err.cause.message ?: "")
                        }
                    }
                _uiState.update { it.copy(isLoading = false, errorMessage = msg) }
                null
            }
        }
    }

    /**
     * Authenticate with basic auth, then mint a WS ticket.
     * Returns the WS ticket and the session cookie for REST auth.
     */
    private suspend fun connectBasicAuth(
        endpoint: ServerEndpoint,
        username: String,
        password: String,
        provider: String?,
        candidateClient: OkHttpClient?,
    ): ConnectResult? {
        if (username.isBlank()) {
            _uiState.update {
                it.copy(isLoading = false, errorMessage = app.getString(R.string.auth_login_error_username_required))
            }
            return null
        }
        if (password.isBlank()) {
            _uiState.update {
                it.copy(isLoading = false, errorMessage = app.getString(R.string.auth_login_error_password_required))
            }
            return null
        }

        val jsonBody = AuthPayloads.passwordLogin(username, password, provider ?: "basic")

        try {
            // Both requests must use the same jar: the existing profile uses the live jar;
            // Add Gateway keeps both requests in its attempt-local jar until promotion.
            val client = candidateClient ?: OkHttpProvider.probe
            val loginReq =
                Request
                    .Builder()
                    .url(endpoint.resolve("auth/password-login").toString())
                    .header("Content-Type", "application/json")
                    .post(jsonBody.toRequestBody())
                    .build()
            val failure = client.newCall(loginReq).await().use { if (it.isSuccessful) null else it.code }

            if (failure != null) {
                val msg =
                    when (failure) {
                        401 -> app.getString(R.string.connect_error_401)
                        403 -> app.getString(R.string.connect_error_403)
                        else -> app.getString(R.string.connect_error_http_code, failure)
                    }
                _uiState.update { it.copy(isLoading = false, errorMessage = msg) }
                return null
            }
            return mintTicket(client, endpoint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = app.getString(R.string.connect_error_connection_failed, e.message ?: ""),
                )
            }
            return null
        }
    }

    private suspend fun mintTicket(
        client: OkHttpClient,
        endpoint: ServerEndpoint,
    ): ConnectResult? =
        when (val result = mintWsTicket(client, endpoint)) {
            is WsTicketResult.Success -> {
                ConnectResult(wsCredential = result.ticket)
            }

            is WsTicketResult.HttpError -> {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = app.getString(R.string.connect_error_http_code, result.code),
                    )
                }
                null
            }

            WsTicketResult.Missing -> {
                _uiState.update { it.copy(isLoading = false, errorMessage = "Failed to obtain WebSocket ticket") }
                null
            }
        }

    /**
     * Sign in through the system browser (RFC 8252: loopback redirect + PKCE) against the selected
     * provider. [openBrowser] receives the authorize URL and must show it in a browser; it may throw
     * if none is available. The flow keeps running while the app is in the background and finishes
     * by storing the native bearer session alongside the WebSocket ticket.
     */
    fun startBrowserLogin(openBrowser: (String) -> Unit) {
        val state = _uiState.value
        val provider = state.selectedProvider ?: return
        if (state.authMode != DashboardAuthMode.BROWSER || state.browserWaiting) return
        if (!state.browserSupported) {
            _uiState.update { it.copy(errorMessage = app.getString(R.string.auth_login_error_browser_unsupported)) }
            return
        }
        val endpoint =
            runCatching { ServerEndpoint.parseForBuild(state.baseUrl) }.getOrNull() ?: return

        val draft = candidateFor(endpoint)
        val profileId = AuthManager.getSelectedProfileId() ?: AuthManager.DEFAULT_PROFILE_ID
        val generation = AuthManager.authGenerationFlow.value
        _uiState.update { it.copy(isLoading = true, browserWaiting = true, errorMessage = null) }
        browserJob =
            viewModelScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        runNativeBrowserLogin(
                            app,
                            draft?.client ?: OkHttpProvider.probe,
                            endpoint,
                            provider,
                            openBrowser,
                        )
                    }
                val connected =
                    if (outcome is BrowserLoginResult.Success) {
                        ensureActive()
                        val sameOwner =
                            profileId == (AuthManager.getSelectedProfileId() ?: AuthManager.DEFAULT_PROFILE_ID) &&
                                generation == AuthManager.authGenerationFlow.value
                        when {
                            !sameOwner -> {
                                false
                            }

                            draft != null -> {
                                promote(draft, outcome.wsTicket, "ticket", outcome.tokens)
                            }

                            else -> {
                                AuthManager.setBaseUrl(state.baseUrl)
                                NativeSessionStore.install(profileId, endpoint.baseUrl, outcome.tokens)
                                AuthManager.setToken(outcome.wsTicket)
                                AuthManager.setWsAuthParam("ticket")
                                ProfileSwitchCoordinator.switchConnectionProfile(AuthManager.getSelectedProfileId())
                                true
                            }
                        }
                    } else {
                        false
                    }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        browserWaiting = false,
                        connectionSuccess = connected,
                        errorMessage =
                            if (outcome is BrowserLoginResult.Success && !connected) {
                                app.getString(R.string.add_gateway_selection_changed)
                            } else {
                                browserLoginErrorText(app, outcome) ?: it.errorMessage
                            },
                    )
                }
            }
    }

    /** Abort a browser sign-in that is waiting for the redirect. */
    fun cancelBrowserLogin() {
        browserJob?.cancel()
        browserJob = null
        _uiState.update { it.copy(isLoading = false, browserWaiting = false, errorMessage = null) }
    }
}

class AuthLoginViewModelFactory(
    private val app: Application,
    private val addGateway: Boolean = false,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = AuthLoginViewModel(app, addGateway) as T
}
