package com.m57.hermescontrol.ui.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.SwrCache
import com.m57.hermescontrol.data.model.OAuthCliAccount
import com.m57.hermescontrol.data.model.OAuthPollResponse
import com.m57.hermescontrol.data.model.OAuthProvider
import com.m57.hermescontrol.data.model.OAuthProvidersResponse
import com.m57.hermescontrol.data.model.OAuthStartRequest
import com.m57.hermescontrol.data.model.OAuthStartResponse
import com.m57.hermescontrol.data.model.OAuthSubmitRequest
import com.m57.hermescontrol.data.model.isCliLoginCapable
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.ui.common.ToastHost
import com.m57.hermescontrol.ui.common.safeLaunchLoad
import com.m57.hermescontrol.ui.common.safeLaunchSwrLoad
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Re-auth flow phase shown in the OAuth dialog. */
enum class OAuthFlowPhase {
    IDLE,
    STARTING,

    /** pkce: browser opened, waiting for the user to paste the callback code. */
    WAITING_CODE,

    /** device_code: user_code + verification_url shown, background poll running. */
    POLLING,

    /** terminal: success — dialog shows a confirmation + Done button. */
    DONE,

    /** terminal: error — dialog stays mounted so the user can read flowErrorMessage + Close. */
    ERROR,

    /** external provider: show the CLI setup command (no network call). */
    SHOW_CLI,
}

data class ProvidersUiState(
    val isLoading: Boolean = false,
    val providers: List<OAuthProvider> = emptyList(),
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    val actingId: String? = null,
    // ── Re-auth flow ──
    val flowPhase: OAuthFlowPhase = OAuthFlowPhase.IDLE,
    val flowProvider: OAuthProvider? = null,
    val flowStart: OAuthStartResponse? = null,
    val flowSessionId: String = "",
    val flowProviderId: String = "",
    val flowCodeInput: String = "",
    val flowStatus: String = "pending",
    val flowErrorMessage: String? = null,
    val flowExpiresIn: String = "",
    // `cli_login` relay fields: the sign-in URL the gateway-hosted CLI published and its latest line.
    val flowAuthUrl: String? = null,
    val flowCallbackUrl: String? = null,
    val flowCliMessage: String? = null,
    // Pooled accounts for CLI-backed providers, keyed by provider id; expanded provider id or null.
    val accountsByProvider: Map<String, List<OAuthCliAccount>> = emptyMap(),
    val expandedAccountsProviderId: String? = null,
)

class ProvidersViewModel :
    ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(ProvidersUiState())
    val uiState: StateFlow<ProvidersUiState> = _uiState.asStateFlow()

    private var pollJob: Job? = null
    private val providersCache = SwrCache<String, OAuthProvidersResponse>()

    fun clearScopeOwnedState() {
        pollJob?.cancel()
        _uiState.update {
            it.copy(
                isLoading = false,
                providers = emptyList(),
                errorMessage = null,
                flowPhase = OAuthFlowPhase.IDLE,
                flowProvider = null,
                flowErrorMessage = null,
                flowAuthUrl = null,
                flowCallbackUrl = null,
                flowCliMessage = null,
                accountsByProvider = emptyMap(),
                expandedAccountsProviderId = null,
            )
        }
    }

    fun load(forceRefresh: Boolean = false) {
        safeLaunchSwrLoad(
            cache = providersCache,
            forceRefresh = forceRefresh,
            onCacheHit = { data ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        providers = data.providers.orEmpty(),
                        errorMessage = null,
                    )
                }
            },
            apiCall = { safeApiRead { ApiClient.hermesApi.getOAuthProviders() } },
            onStart = {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            },
            onSuccess = { data ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        providers = data.providers.orEmpty(),
                    )
                }
            },
            onError = { errorMsg ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Failed to load providers: $errorMsg",
                    )
                }
            },
        )
    }

    /** Disconnect a provider whose credentials are app-managed. */
    fun disconnectProvider(providerId: String) {
        _uiState.update { it.copy(actingId = providerId) }
        safeLaunchLoad(
            apiCall = { safeApiCall { ApiClient.hermesApi.disconnectOAuthProvider(providerId) } },
            onStart = {},
            onSuccess = {
                _uiState.update {
                    it.copy(
                        actingId = null,
                        toastRes = R.string.providers_disconnected,
                    )
                }
                load(forceRefresh = true)
            },
            onError = { error ->
                _uiState.update {
                    it.copy(
                        actingId = null,
                        toastRes = R.string.providers_disconnect_failed,
                        toastArgs = listOf(error),
                    )
                }
            },
        )
    }

    // ── Re-auth flow ────────────────────────────────────────────────────

    fun startOAuthFlow(
        provider: OAuthProvider,
        account: String? = null,
    ) {
        // External providers the gateway can sign in itself (`cli_login`) run the CLI's own
        // login on the host and relay it here. Only providers without that capability fall
        // back to showing the CLI command (their /start still returns 400).
        if (provider.flow == "external" && !provider.isCliLoginCapable) {
            _uiState.update {
                it.copy(
                    flowPhase = OAuthFlowPhase.SHOW_CLI,
                    flowProvider = provider,
                    flowProviderId = provider.id,
                    flowStart = null,
                    flowSessionId = "",
                    flowCodeInput = "",
                    flowStatus = "pending",
                    flowErrorMessage = null,
                    flowAuthUrl = null,
                    flowCallbackUrl = null,
                    flowCliMessage = null,
                )
            }
            return
        }
        val phase = _uiState.value.flowPhase
        if (phase == OAuthFlowPhase.STARTING || phase == OAuthFlowPhase.WAITING_CODE ||
            phase == OAuthFlowPhase.POLLING
        ) {
            return
        }
        _uiState.update {
            it.copy(
                flowPhase = OAuthFlowPhase.STARTING,
                flowProvider = provider,
                flowProviderId = provider.id,
                flowStart = null,
                flowSessionId = "",
                flowCodeInput = "",
                flowStatus = "pending",
                flowErrorMessage = null,
                flowAuthUrl = null,
                flowCallbackUrl = null,
                flowCliMessage = null,
            )
        }
        viewModelScope.launch {
            val result =
                safeApiCall {
                    ApiClient.hermesApi.startOAuthLogin(
                        provider.id,
                        OAuthStartRequest(account = account),
                    )
                }
            when (result) {
                is NetworkResult.Success -> {
                    val start = result.data
                    _uiState.update {
                        it.copy(
                            flowPhase =
                                when (start.flow) {
                                    "pkce" -> OAuthFlowPhase.WAITING_CODE
                                    "device_code", "cli_login" -> OAuthFlowPhase.POLLING
                                    else -> OAuthFlowPhase.IDLE
                                },
                            flowStart = start,
                            flowSessionId = start.sessionId,
                            flowExpiresIn = formatExpiry(start.expiresIn),
                        )
                    }
                    if (start.flow == "device_code" || start.flow == "cli_login") {
                        pollSession(provider.id, start.sessionId)
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            flowPhase = OAuthFlowPhase.IDLE,
                            flowErrorMessage = null,
                            toastRes = R.string.providers_sign_in_start_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun onCodeInputChange(code: String) {
        _uiState.update { it.copy(flowCodeInput = code) }
    }

    fun submitOAuthCode() {
        val state = _uiState.value
        val code = state.flowCodeInput.trim()
        if (code.isEmpty()) {
            _uiState.update { it.copy(flowErrorMessage = "Paste the authorization code first.") }
            return
        }
        _uiState.update { it.copy(flowStatus = "pending", flowErrorMessage = null) }
        viewModelScope.launch {
            val result =
                safeApiCall {
                    ApiClient.hermesApi.submitOAuthCode(
                        state.flowProviderId,
                        OAuthSubmitRequest(sessionId = state.flowSessionId, code = code),
                    )
                }
            when (result) {
                is NetworkResult.Success -> {
                    val submit = result.data
                    if (submit.ok && state.flowStart?.flow == "cli_login") {
                        // The code went to the gateway-hosted CLI's stdin; the flow ends by
                        // exit status, which the poll loop reports. Keep polling.
                        _uiState.update {
                            it.copy(flowCodeInput = "", flowStatus = submit.status ?: "pending")
                        }
                        pollSession(state.flowProviderId, state.flowSessionId)
                    } else if (submit.ok) {
                        finishFlow("approved")
                    } else {
                        _uiState.update {
                            it.copy(
                                flowStatus = submit.status ?: "error",
                                flowErrorMessage = submit.message ?: "Submission rejected",
                            )
                        }
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            flowStatus = "error",
                            flowErrorMessage = result.error.message,
                        )
                    }
                }
            }
        }
    }

    private fun pollSession(
        providerId: String,
        sessionId: String,
    ) {
        pollJob?.cancel()
        pollJob =
            viewModelScope.launch {
                while (_uiState.value.flowPhase == OAuthFlowPhase.POLLING) {
                    delay((_uiState.value.flowStart?.pollInterval ?: 5).toLong() * 1000)
                    val result =
                        safeApiCall {
                            ApiClient.hermesApi.pollOAuthSession(providerId, sessionId)
                        }
                    when (result) {
                        is NetworkResult.Success -> {
                            val poll: OAuthPollResponse? = result.data
                            val status = poll?.status ?: "pending"
                            _uiState.update {
                                it.copy(
                                    flowStatus = status,
                                    flowAuthUrl = poll?.authUrl ?: it.flowAuthUrl,
                                    flowCallbackUrl = poll?.callbackUrl ?: it.flowCallbackUrl,
                                    flowCliMessage = poll?.cliMessage ?: it.flowCliMessage,
                                )
                            }
                            when (status) {
                                "approved" -> {
                                    finishFlow("approved")
                                    return@launch
                                }

                                "denied", "expired", "error", "cancelled" -> {
                                    _uiState.update {
                                        it.copy(
                                            flowPhase = OAuthFlowPhase.ERROR,
                                            flowStatus = status,
                                            flowErrorMessage =
                                                poll?.errorMessage
                                                    ?: "OAuth flow ended ($status)",
                                        )
                                    }
                                    return@launch
                                }

                                else -> { /* still pending — keep polling */ }
                            }
                        }

                        is NetworkResult.Failure -> {
                            // Tokenless endpoint; a transient failure shouldn't kill the flow.
                            // Continue polling unless it's a hard 4xx.
                            val code = (result.error as? NetworkError.Http)?.code ?: -1
                            if (code in 400..499) {
                                _uiState.update {
                                    it.copy(
                                        flowPhase = OAuthFlowPhase.ERROR,
                                        flowErrorMessage = result.error.message,
                                    )
                                }
                                return@launch
                            }
                        }
                    }
                }
            }
    }

    private fun finishFlow(status: String) {
        pollJob?.cancel()
        load(forceRefresh = true)
        _uiState.value.expandedAccountsProviderId?.let { loadAccounts(it) }
        // Stay on DONE so the dialog can show a success confirmation; the Screen's
        // Done button calls dismissFlow() to reset to IDLE. (Setting IDLE here would
        // conflate with DONE via StateFlow and unmount the dialog before the user sees it.)
        _uiState.update {
            it.copy(
                flowPhase = OAuthFlowPhase.DONE,
                flowStatus = status,
                flowErrorMessage = null,
                toastRes = R.string.providers_oauth_connected,
            )
        }
    }

    // ── Pooled CLI accounts ───────────────────────────────────────────────

    fun toggleAccounts(providerId: String) {
        val expanded = _uiState.value.expandedAccountsProviderId == providerId
        _uiState.update {
            it.copy(expandedAccountsProviderId = if (expanded) null else providerId)
        }
        if (!expanded) loadAccounts(providerId)
    }

    fun loadAccounts(providerId: String) {
        viewModelScope.launch {
            val result = safeApiRead { ApiClient.hermesApi.getOAuthCliAccounts(providerId) }
            if (result is NetworkResult.Success) {
                _uiState.update {
                    it.copy(
                        accountsByProvider =
                            it.accountsByProvider + (providerId to result.data.accounts),
                    )
                }
            } else if (result is NetworkResult.Failure) {
                _uiState.update {
                    it.copy(
                        toastRes = R.string.providers_accounts_unavailable,
                        toastArgs = listOf(result.error.message),
                    )
                }
            }
        }
    }

    fun removeCliAccount(
        providerId: String,
        entryId: String,
    ) {
        _uiState.update { it.copy(actingId = entryId) }
        viewModelScope.launch {
            val result = safeApiCall { ApiClient.hermesApi.removeOAuthCliAccount(providerId, entryId) }
            _uiState.update { it.copy(actingId = null) }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(toastRes = R.string.providers_account_removed) }
                    loadAccounts(providerId)
                    load(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.providers_remove_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    /** Reset the re-auth flow to IDLE, clearing all flow-specific state. */
    fun dismissFlow() {
        pollJob?.cancel()
        _uiState.update {
            it.copy(
                flowPhase = OAuthFlowPhase.IDLE,
                flowProvider = null,
                flowStart = null,
                flowSessionId = "",
                flowCodeInput = "",
                flowStatus = "pending",
                flowErrorMessage = null,
                flowAuthUrl = null,
                flowCallbackUrl = null,
                flowCliMessage = null,
            )
        }
    }

    fun cancelOAuthFlow() {
        val sessionId = _uiState.value.flowSessionId
        pollJob?.cancel()
        _uiState.update {
            it.copy(
                flowPhase = OAuthFlowPhase.IDLE,
                flowStart = null,
                flowSessionId = "",
                flowCodeInput = "",
                flowStatus = "pending",
                flowErrorMessage = null,
                flowAuthUrl = null,
                flowCallbackUrl = null,
                flowCliMessage = null,
            )
        }
        if (sessionId.isNotEmpty()) {
            viewModelScope.launch {
                safeApiCall { ApiClient.hermesApi.cancelOAuthSession(sessionId) }
            }
        }
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }

    private fun formatExpiry(seconds: Int?): String {
        if (seconds == null) return ""
        val m = seconds / 60
        val s = seconds % 60
        return if (m > 0) "$m min ${s}s" else "${s}s"
    }
}
