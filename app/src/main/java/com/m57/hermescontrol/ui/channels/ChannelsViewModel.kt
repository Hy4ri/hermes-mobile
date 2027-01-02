package com.m57.hermescontrol.ui.channels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.MessagingCatalogInstallRequest
import com.m57.hermescontrol.data.model.MessagingCatalogPlatform
import com.m57.hermescontrol.data.model.MessagingPlatform
import com.m57.hermescontrol.data.model.MessagingPlatformUpdate
import com.m57.hermescontrol.data.model.MessagingPlatformUpdateResponse
import com.m57.hermescontrol.data.model.TelegramOnboardingApplyRequest
import com.m57.hermescontrol.data.model.TelegramOnboardingStartRequest
import com.m57.hermescontrol.data.model.TelegramOnboardingStartResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.ui.common.ToastHost
import com.m57.hermescontrol.ui.common.refreshOnChange
import com.m57.hermescontrol.ui.common.safeLaunchLoad
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.Response

enum class OnboardingPhase {
    IDLE,
    STARTING,
    WAITING,
    READY,
    APPLYING,
}

data class ChannelsUiState(
    val isLoading: Boolean = false,
    val platforms: List<MessagingPlatform> = emptyList(),
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    val restartPendingPlatforms: Set<String> = emptySet(),
    val isRestarting: Boolean = false,
    val togglingId: String? = null,
    val installingName: String? = null,
    val highlightedPlatformId: String? = null,
    val available: List<MessagingCatalogPlatform> = emptyList(),
    val testingId: String? = null,
    val removingId: String? = null,
    val gatewayStartCommand: String = "hermes gateway start",
    // Telegram onboarding
    val onboardingPhase: OnboardingPhase = OnboardingPhase.IDLE,
    val onboardingSetup: TelegramOnboardingStartResponse? = null,
    val onboardingQrDataUrl: String? = null,
    val onboardingBotUsername: String? = null,
    val onboardingAllowedIds: List<String> = emptyList(),
    val onboardingDetectedOwnerId: String? = null,
    val onboardingNewAllowedId: String = "",
    val onboardingError: String? = null,
    val onboardingExpiresIn: String = "",
    // Admin section
    val envPath: String = "~/.hermes/.env",
) {
    val restartNeeded: Boolean
        get() = restartPendingPlatforms.isNotEmpty()
}

class ChannelsViewModel :
    ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(ChannelsUiState())
    val uiState: StateFlow<ChannelsUiState> = _uiState.asStateFlow()

    private var launchJob: Job? = null

    init {
        // Issue #784: gateway broadcasts platforms.changed — refresh silently
        // (no spinner) instead of waiting for a manual pull.
        refreshOnChange(
            eventType = ChangeEvents.PLATFORMS,
            apiCall = { safeApiRead { ApiClient.hermesApi.getMessagingPlatforms() } },
            onSuccess = { data ->
                _uiState.update {
                    it.copy(
                        platforms = data.platforms.orEmpty(),
                        available = data.available,
                        gatewayStartCommand = data.gatewayStartCommand,
                        envPath = data.envPath,
                    )
                }
            },
        )
    }

    fun loadPlatforms() {
        safeLaunchLoad(
            apiCall = { safeApiRead { ApiClient.hermesApi.getMessagingPlatforms() } },
            onStart = {
                _uiState.update {
                    it.copy(isLoading = true, errorMessage = null)
                }
            },
            onSuccess = { data ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        platforms = data.platforms.orEmpty(),
                        available = data.available,
                        gatewayStartCommand = data.gatewayStartCommand,
                        envPath = data.envPath,
                    )
                }
            },
            onError = { errorMsg ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Failed to load platforms: $errorMsg",
                    )
                }
            },
        )
    }

    /** Toggle a platform's enabled state without a full reload. */
    fun togglePlatform(
        platformId: String,
        enabled: Boolean,
    ) {
        _uiState.update { it.copy(togglingId = platformId) }
        safeLaunchLoad(
            apiCall = {
                safeApiCall {
                    ApiClient.hermesApi.configurePlatform(
                        platformId,
                        MessagingPlatformUpdate(enabled = enabled),
                    )
                }
            },
            onStart = {},
            onSuccess = { response ->
                val applied = appliedLive(response)
                val detail = liveDetail(response)
                _uiState.update { state ->
                    val configured = state.platforms.firstOrNull { it.id == platformId }?.configured == true
                    state.copy(
                        platforms =
                            state.platforms.map { p ->
                                if (p.id == platformId) {
                                    p.copy(
                                        enabled = enabled,
                                        state = optimisticToggleState(enabled, configured, response),
                                    )
                                } else {
                                    p
                                }
                            },
                        restartPendingPlatforms =
                            restartPendingAfter(
                                state.restartPendingPlatforms,
                                platformId,
                                response,
                            ),
                        togglingId = null,
                        toastRes =
                            when {
                                applied -> R.string.channels_updated_live
                                !detail.isNullOrBlank() -> R.string.channels_saved_restart_detail
                                else -> 0
                            },
                        toastArgs =
                            when {
                                applied -> listOf(platformId)
                                !detail.isNullOrBlank() -> listOf(platformId, detail)
                                else -> emptyList()
                            },
                        toastMessage = null,
                    )
                }
                loadPlatforms()
            },
            onError = { error ->
                _uiState.update {
                    it.copy(
                        togglingId = null,
                        toastRes = R.string.channels_toggle_failed,
                        toastArgs = listOf(error),
                    )
                }
            },
        )
    }

    /** Issue #1468: disconnect a catalog platform using its supported configuration endpoint. */
    fun removePlatform(platformId: String) {
        val scope = AuthManager.currentDataScope()
        val profile = AuthManager.activeProfileId.value ?: "default"
        val api = ApiClient.hermesApi
        _uiState.update { it.copy(removingId = platformId) }
        safeLaunchLoad(
            apiCall = {
                // Do not replay a credential mutation after the active connection changes.
                safeApiCall(retries = 0) {
                    val catalog = api.getMessagingPlatforms(profile)
                    if (!catalog.isSuccessful) {
                        Response.error<MessagingPlatformUpdateResponse>(
                            catalog.code(),
                            requireNotNull(catalog.errorBody()),
                        )
                    } else {
                        val platform =
                            catalog.body()?.platforms?.firstOrNull { it.id == platformId }
                                ?: error("Platform is unavailable in the selected profile")
                        val fields = platform.envVars ?: error("Platform credential metadata is unavailable")
                        check(
                            AuthManager.currentDataScope() == scope &&
                                (AuthManager.activeProfileId.value ?: "default") == profile,
                        ) { "Connection or profile changed; retry disconnect" }
                        val response =
                            api.configurePlatform(
                                platformId,
                                MessagingPlatformUpdate(
                                    enabled = false,
                                    clearEnv = fields.map { it.key }.distinct(),
                                    profile = profile,
                                ),
                            )
                        if (response.isSuccessful) {
                            check(response.body()?.ok == true) { "Gateway did not confirm platform disconnection" }
                        }
                        response
                    }
                }
            },
            onStart = {},
            onSuccess = { response ->
                val detail = liveDetail(response)
                _uiState.update { state ->
                    state.copy(
                        removingId = null,
                        restartPendingPlatforms =
                            restartPendingAfter(state.restartPendingPlatforms, platformId, response),
                        toastRes =
                            when {
                                appliedLive(response) -> R.string.channels_disconnected_live
                                detail.isNullOrBlank() -> R.string.channels_disconnected_restart
                                else -> R.string.channels_disconnected_restart_detail
                            },
                        toastArgs = if (!detail.isNullOrBlank()) listOf(detail) else emptyList(),
                        toastMessage = null,
                    )
                }
                loadPlatforms()
            },
            onError = { error ->
                _uiState.update {
                    it.copy(
                        removingId = null,
                        toastRes = R.string.channels_disconnect_failed,
                        toastArgs = listOf(error),
                    )
                }
            },
        )
    }

    /** Configure a platform's env vars and/or settings. Reloads on success. */
    fun configurePlatform(
        platformId: String,
        update: MessagingPlatformUpdate,
    ) {
        safeLaunchLoad(
            apiCall = {
                safeApiCall {
                    ApiClient.hermesApi.configurePlatform(platformId, update)
                }
            },
            onStart = {
                _uiState.update {
                    it.copy(isLoading = true, errorMessage = null)
                }
            },
            onSuccess = { response ->
                val applied = appliedLive(response)
                val detail = liveDetail(response)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        restartPendingPlatforms = restartPendingAfter(it.restartPendingPlatforms, platformId, response),
                        toastRes =
                            when {
                                applied -> R.string.channels_configured_live
                                detail.isNullOrBlank() -> R.string.channels_configured_restart
                                else -> R.string.channels_configured_restart_detail
                            },
                        toastArgs =
                            if (detail.isNullOrBlank()) {
                                listOf(platformId)
                            } else {
                                listOf(platformId, detail)
                            },
                        toastMessage = null,
                    )
                }
                loadPlatforms()
            },
            onError = { errorMsg ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        toastRes = R.string.channels_configure_failed,
                        toastArgs = listOf(errorMsg),
                    )
                }
            },
        )
    }

    /** Convenience: configure a platform's env vars via a Map<String,String>. */
    fun configurePlatform(
        platformId: String,
        config: Map<String, String>,
    ) {
        configurePlatform(platformId, MessagingPlatformUpdate(env = config))
    }

    /** Test connectivity for a platform. */
    fun testPlatform(platformId: String) {
        _uiState.update { it.copy(testingId = platformId) }
        safeLaunchLoad(
            apiCall = { safeApiCall { ApiClient.hermesApi.testMessagingPlatform(platformId) } },
            onStart = {},
            onSuccess = { result ->
                val msg = result.message
                _uiState.update {
                    // Server-side connectivity verdict — shown verbatim.
                    it.copy(testingId = null, toastRes = 0, toastArgs = emptyList(), toastMessage = msg)
                }
            },
            onError = { error ->
                _uiState.update {
                    it.copy(
                        testingId = null,
                        toastRes = R.string.channels_test_failed,
                        toastArgs = listOf(error),
                    )
                }
            },
        )
    }

    /** Install an official/verified catalog platform into the active profile. */
    fun installCatalogPlatform(name: String) {
        if (_uiState.value.installingName != null) return
        _uiState.update { it.copy(installingName = name) }
        safeLaunchLoad(
            apiCall = {
                safeApiCall(retries = 0) {
                    ApiClient.messagingCatalogApi().installMessagingCatalogPlatform(
                        name,
                        MessagingCatalogInstallRequest(),
                    )
                }
            },
            onStart = {},
            onSuccess = { response ->
                if (!response.ok) {
                    val command = response.installCommand?.takeIf { it.isNotBlank() }
                    val serverError = response.error?.takeIf { it.isNotBlank() }
                    _uiState.update {
                        it.copy(
                            installingName = null,
                            // The gateway's own error text passes through verbatim;
                            // only the client-side "install refused" fallback is localized.
                            toastRes =
                                when {
                                    serverError != null -> 0
                                    command != null -> R.string.channels_install_refused_command
                                    else -> R.string.channels_install_refused
                                },
                            toastArgs =
                                if (serverError == null && command != null) {
                                    listOf(command)
                                } else {
                                    emptyList()
                                },
                            toastMessage =
                                if (serverError != null) {
                                    if (command != null) "$serverError\n$command" else serverError
                                } else {
                                    null
                                },
                        )
                    }
                } else {
                    val warning = response.warnings.filter { it.isNotBlank() }.joinToString("; ")
                    val highlight = response.platforms.firstOrNull { it.isNotBlank() }
                    _uiState.update {
                        it.copy(
                            installingName = null,
                            highlightedPlatformId = highlight,
                            toastRes =
                                if (warning.isEmpty()) {
                                    R.string.channels_installed
                                } else {
                                    R.string.channels_installed_warning
                                },
                            toastArgs =
                                if (warning.isEmpty()) {
                                    listOf(name)
                                } else {
                                    listOf(name, warning)
                                },
                        )
                    }
                    loadPlatforms()
                }
            },
            onError = { error ->
                _uiState.update {
                    it.copy(
                        installingName = null,
                        toastRes = R.string.channels_install_failed,
                        toastArgs = listOf(error),
                    )
                }
            },
        )
    }

    /** Restart the whole gateway. Reloads platforms after a 4s delay. */
    fun restartGateway() {
        safeLaunchLoad(
            apiCall = { safeApiCall { ApiClient.hermesApi.restartGateway() } },
            onStart = {
                _uiState.update {
                    it.copy(isRestarting = true, errorMessage = null)
                }
            },
            onSuccess = {
                _uiState.update {
                    it.copy(isRestarting = false, restartPendingPlatforms = emptySet())
                }
                viewModelScope.launch {
                    delay(4000)
                    loadPlatforms()
                }
            },
            onError = { error ->
                _uiState.update {
                    it.copy(
                        isRestarting = false,
                        toastRes = R.string.channels_restart_failed,
                        toastArgs = listOf(error),
                    )
                }
            },
        )
    }

    // ── Telegram onboarding ────────────────────────────────────────────────

    fun startTelegramOnboarding() {
        val state = _uiState.value
        if (state.onboardingPhase == OnboardingPhase.STARTING ||
            state.onboardingPhase == OnboardingPhase.WAITING
        ) {
            return
        }
        _uiState.update {
            it.copy(
                onboardingPhase = OnboardingPhase.STARTING,
                onboardingError = null,
                onboardingBotUsername = null,
                onboardingAllowedIds = emptyList(),
                onboardingDetectedOwnerId = null,
                onboardingNewAllowedId = "",
            )
        }
        viewModelScope.launch {
            val result =
                safeApiCall {
                    ApiClient.hermesApi.startTelegramOnboarding(
                        TelegramOnboardingStartRequest(botName = "Hermes Agent"),
                    )
                }
            _uiState.update {
                when (result) {
                    is com.m57.hermescontrol.data.remote.NetworkResult.Success -> {
                        val setup = result.data
                        it.copy(
                            onboardingPhase = OnboardingPhase.WAITING,
                            onboardingSetup = setup,
                            onboardingQrDataUrl = setup.qrPayload,
                            onboardingExpiresIn = formatExpiry(setup.expiresAt),
                        )
                    }

                    is com.m57.hermescontrol.data.remote.NetworkResult.Failure -> {
                        it.copy(
                            onboardingPhase = OnboardingPhase.IDLE,
                            onboardingError = result.error.message,
                        )
                    }
                }
            }
            if (_uiState.value.onboardingPhase == OnboardingPhase.WAITING) {
                pollOnboardingStatus()
            }
        }
    }

    private fun pollOnboardingStatus() {
        launchJob?.cancel()
        launchJob =
            viewModelScope.launch {
                while (_uiState.value.onboardingPhase == OnboardingPhase.WAITING) {
                    delay(2000)
                    val pairingId = _uiState.value.onboardingSetup?.pairingId ?: break
                    val result =
                        safeApiCall {
                            ApiClient.hermesApi.getTelegramOnboardingStatus(pairingId)
                        }
                    when (result) {
                        is com.m57.hermescontrol.data.remote.NetworkResult.Success -> {
                            val status = result.data
                            if (status.status == "ready") {
                                _uiState.update {
                                    it.copy(
                                        onboardingPhase = OnboardingPhase.READY,
                                        onboardingBotUsername = status.botUsername,
                                        onboardingError = null,
                                    )
                                }
                                val ownerId = status.ownerUserId
                                if (ownerId != null && TELEGRAM_USER_ID_RE.matches(ownerId)) {
                                    _uiState.update {
                                        it.copy(
                                            onboardingDetectedOwnerId = ownerId,
                                            onboardingAllowedIds = listOf(ownerId),
                                        )
                                    }
                                }
                                return@launch
                            }
                            _uiState.update { it.copy(onboardingError = null) }
                        }

                        is com.m57.hermescontrol.data.remote.NetworkResult.Failure -> {
                            val expired = isOnboardingExpired(_uiState.value.onboardingSetup)
                            if (expired) {
                                _uiState.update {
                                    it.copy(
                                        onboardingPhase = OnboardingPhase.IDLE,
                                        onboardingSetup = null,
                                        onboardingQrDataUrl = null,
                                        onboardingError =
                                            "Telegram pairing expired. " +
                                                "Start a new QR setup to try again.",
                                    )
                                }
                                return@launch
                            }
                            _uiState.update {
                                it.copy(
                                    onboardingError = "Still waiting for Telegram. Retrying…",
                                )
                            }
                        }
                    }
                    // Update expiry countdown
                    _uiState.update {
                        it.copy(
                            onboardingExpiresIn = formatExpiry(it.onboardingSetup?.expiresAt),
                        )
                    }
                }
            }
    }

    fun cancelTelegramOnboarding() {
        val pairingId = _uiState.value.onboardingSetup?.pairingId
        launchJob?.cancel()
        if (pairingId != null) {
            viewModelScope.launch {
                safeApiCall {
                    ApiClient.hermesApi.cancelTelegramOnboarding(pairingId)
                }
            }
        }
        resetOnboarding()
    }

    fun setOnboardingNewAllowedId(id: String) {
        _uiState.update { it.copy(onboardingNewAllowedId = id) }
    }

    fun addOnboardingAllowedId() {
        val trimmed = _uiState.value.onboardingNewAllowedId.trim()
        if (!TELEGRAM_USER_ID_RE.matches(trimmed)) {
            _uiState.update {
                it.copy(
                    onboardingError = "Allowed Telegram user IDs must be numeric.",
                )
            }
            return
        }
        _uiState.update { state ->
            val ids = state.onboardingAllowedIds
            state.copy(
                onboardingError = null,
                onboardingNewAllowedId = "",
                onboardingAllowedIds =
                    if (ids.contains(trimmed)) ids else ids + trimmed,
            )
        }
    }

    fun removeOnboardingAllowedId(id: String) {
        _uiState.update { state ->
            state.copy(
                onboardingAllowedIds = state.onboardingAllowedIds.filter { it != id },
            )
        }
    }

    fun applyTelegramOnboarding() {
        val setup = _uiState.value.onboardingSetup ?: return
        val allowedIds = _uiState.value.onboardingAllowedIds
        if (allowedIds.isEmpty()) {
            _uiState.update {
                it.copy(
                    onboardingError = "Add at least one allowed Telegram user ID.",
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                onboardingPhase = OnboardingPhase.APPLYING,
                onboardingError = null,
            )
        }
        viewModelScope.launch {
            val result =
                safeApiCall {
                    ApiClient.hermesApi.applyTelegramOnboarding(
                        setup.pairingId,
                        TelegramOnboardingApplyRequest(
                            allowedUserIds = allowedIds,
                        ),
                    )
                }
            when (result) {
                is com.m57.hermescontrol.data.remote.NetworkResult.Success -> {
                    val applyResult = result.data
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.channels_telegram_saved,
                        )
                    }
                    resetOnboarding()
                    if (applyResult.needsRestart) {
                        restartGateway()
                    } else {
                        loadPlatforms()
                    }
                }

                is com.m57.hermescontrol.data.remote.NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            onboardingPhase = OnboardingPhase.READY,
                            onboardingError = result.error.message,
                        )
                    }
                }
            }
        }
    }

    private fun resetOnboarding() {
        launchJob?.cancel()
        _uiState.update {
            it.copy(
                onboardingPhase = OnboardingPhase.IDLE,
                onboardingSetup = null,
                onboardingQrDataUrl = null,
                onboardingBotUsername = null,
                onboardingAllowedIds = emptyList(),
                onboardingDetectedOwnerId = null,
                onboardingNewAllowedId = "",
                onboardingError = null,
                onboardingExpiresIn = "",
            )
        }
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }
}

private val TELEGRAM_USER_ID_RE = Regex("^\\d+$")

private val isoTimestampParser =
    java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
    }

private fun formatExpiry(expiresAt: String?): String {
    if (expiresAt == null) return ""
    val ms =
        try {
            isoTimestampParser
                .parse(expiresAt)
                ?.time
                ?.minus(System.currentTimeMillis())
        } catch (_: Exception) {
            null
        }
            ?: return ""
    if (ms <= 0) return "expired"
    val seconds = (ms / 1000).toInt()
    val mins = seconds / 60
    val secs = seconds % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}

private fun isOnboardingExpired(setup: com.m57.hermescontrol.data.model.TelegramOnboardingStartResponse?): Boolean {
    val expiresAt = setup?.expiresAt ?: return false
    val ms =
        try {
            isoTimestampParser
                .parse(expiresAt)
                ?.time
        } catch (_: Exception) {
            null
        }
            ?: return false
    return System.currentTimeMillis() >= ms
}
