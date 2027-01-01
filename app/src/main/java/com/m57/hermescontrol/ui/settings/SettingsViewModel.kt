package com.m57.hermescontrol.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.assistant.AssistantLaunchMode
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.config.VoiceNoteMaxDuration
import com.m57.hermescontrol.data.config.resolveBaseUrl
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.ComposerDraftStore
import com.m57.hermescontrol.data.local.SessionListCacheStore
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NativeSessionStore
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.logoutNativeSession
import com.m57.hermescontrol.data.remote.nativeAuthClient
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.session.SessionMetaCache
import com.m57.hermescontrol.data.tunnel.SshTunnelController
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.ProviderAuthHealthStore
import com.m57.hermescontrol.data.ws.contract.ProviderAuthHealth
import com.m57.hermescontrol.data.ws.contract.ProviderAuthRefreshParams
import com.m57.hermescontrol.data.ws.contract.ProviderAuthStatusParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val baseUrl: String = ServerEndpoint.DEFAULT_BASE_URL,
    val transportWarning: String? = null,
    val token: String = "",
    val autoReconnect: Boolean = true,
    val restoreLastSession: Boolean = false,
    val defaultStartScreen: DefaultStartScreen = DefaultStartScreen.CHAT,
    val showChatArtifactsButton: Boolean = true,
    val showChatActivityBellButton: Boolean = true,
    val hiddenSidebarEntries: List<String> = emptyList(),
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val useDynamicColors: Boolean = false,
    val themePreset: ThemePreset = ThemePreset.DEFAULT,
    val isTesting: Boolean = false,
    val testResult: String? = null,
    val isSaved: Boolean = false,
    val typingEffectEnabled: Boolean = false,
    val autoScrollEnabled: Boolean = false,
    val promptSuggestionsEnabled: Boolean = true,
    val promptHistorySuggestionsEnabled: Boolean = true,
    val busySendMode: BusySendMode = BusySendMode.CORRECT,
    val voiceInputMode: VoiceInputMode = VoiceInputMode.GATEWAY,
    val voiceNoteMaxDuration: VoiceNoteMaxDuration = VoiceNoteMaxDuration.TWO_MINUTES,
    val assistantLaunchMode: AssistantLaunchMode = AssistantLaunchMode.LIVE_VOICE,
    val ttsMode: TtsMode = TtsMode.GATEWAY,
    val autoSpeakReplies: Boolean = false,
    val liveCallNewChatEnabled: Boolean = false,
    val spokenCallControlsEnabled: Boolean = false,
    val assistantPanelEnabled: Boolean = true,
    val typingEffectDelayMs: Int = 30,
    val chatFontScale: Float = 1.0f,
    val chatPinchZoomEnabled: Boolean = false,
    val messageStatsEnabled: Boolean = false,
    val showUserMessageTokens: Boolean = true,
    val showAssistantMessageTokens: Boolean = true,
    val showTokensPerSecond: Boolean = true,
    val showModelProvider: Boolean = false,
    val groupConsecutiveTools: Boolean = false,
    val welcomeOrbEnabled: Boolean = false,
    val activityOrb: Boolean = false,
    val keepScreenAwake: Boolean = false,
    val keepConnectedInBackground: Boolean = false,
    val notifySessionCompletions: Boolean = false,
    val notifySubagentCompletions: Boolean = true,
    val notifySessionPushOnly: Boolean = false,
    val notifyCronCompletions: Boolean = false,
    val notifyCronAcrossConnections: Boolean = false,
    val notifyKanbanAlerts: Boolean = false,
    val profiles: List<ConnectionProfile> = emptyList(),
    val selectedProfileId: String? = null,
    val renameProfileName: String = "",
    val appLanguage: String = "system",
    // Profile add/edit dialog
    val showProfileDialog: Boolean = false,
    val editingProfileId: String? = null,
    val dialogProfileName: String = "",
    val dialogProfileBaseUrl: String = ServerEndpoint.DEFAULT_BASE_URL,
    val dialogProfileToken: String = "",
    val dialogProfileError: String? = null,
    // Delete confirmation
    val showDeleteConfirm: Boolean = false,
    val profileToDeleteId: String? = null,
    val profileToDeleteName: String = "",
    // Provider OAuth health
    val refreshingProvider: String? = null,
)

class SettingsViewModel(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()
    val providerAuthHealth: StateFlow<List<ProviderAuthHealth>> = ProviderAuthHealthStore.providers

    init {
        viewModelScope.launch(ioDispatcher) {
            loadSettings()
        }
    }

    fun loadProviderAuthHealth() {
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                val result =
                    HermesWsClient.call(
                        RpcMethods.PROVIDER_AUTH_STATUS,
                        ProviderAuthStatusParams(),
                        suppressErrorEvent = true,
                    )
                ProviderAuthHealthStore.replaceAll(result.providers)
            }
        }
    }

    fun refreshProviderAuth(provider: String) {
        if (_uiState.value.refreshingProvider != null) return
        _uiState.update { it.copy(refreshingProvider = provider) }
        viewModelScope.launch(ioDispatcher) {
            try {
                runCatching {
                    val result =
                        HermesWsClient.call(
                            RpcMethods.PROVIDER_AUTH_REFRESH,
                            ProviderAuthRefreshParams(provider = provider),
                            suppressErrorEvent = true,
                        )
                    ProviderAuthHealthStore.upsert(result.health)
                }
            } finally {
                _uiState.update { it.copy(refreshingProvider = null) }
            }
        }
    }

    private suspend fun loadSettings() {
        val selectedId = AuthManager.getSelectedProfileId()
        val baseUrl = AuthManager.getBaseUrl()
        val token = AuthManager.getToken() ?: ""
        val autoReconnect = AuthManager.isAutoReconnect()
        val restoreLastSession = AuthManager.isRestoreLastSession()
        val defaultStartScreen = AuthManager.getDefaultStartScreen()
        val showChatArtifactsButton = AuthManager.isChatArtifactsButtonShown()
        val showChatActivityBellButton = AuthManager.isChatActivityBellShown()
        val hiddenSidebarEntries = AuthManager.getHiddenSidebarEntries()
        val themePreference = AuthManager.getThemePreference()
        val useDynamicColors = AuthManager.isUseDynamicColors()
        val themePreset = AuthManager.getThemePreset()
        val typingEffectEnabled = AuthManager.isTypingEffectEnabled()
        val autoScrollEnabled = AuthManager.isAutoScrollEnabled()
        val promptSuggestionsEnabled = AuthManager.isPromptSuggestionsEnabled()
        val promptHistorySuggestionsEnabled = AuthManager.isPromptHistorySuggestionsEnabled()
        val busySendMode = AuthManager.getBusySendMode()
        val voiceInputMode = AuthManager.getVoiceInputMode()
        val voiceNoteMaxDuration = AuthManager.getVoiceNoteMaxDuration()
        val assistantLaunchMode = AuthManager.getAssistantLaunchMode()
        val ttsMode = AuthManager.getTtsMode()
        val autoSpeakReplies = AuthManager.isAutoSpeakRepliesEnabled()
        val liveCallNewChatEnabled = AuthManager.isLiveCallNewChatEnabled()
        val assistantPanelEnabled = AuthManager.isAssistantPanelEnabled()
        val typingEffectDelayMs = AuthManager.getTypingEffectDelayMs()
        val chatFontScale = AuthManager.getChatFontScale()
        val chatPinchZoomEnabled = AuthManager.isChatPinchZoomEnabled()
        val messageStatsEnabled = AuthManager.isMessageStatsEnabled()
        val showUserMessageTokens = AuthManager.isUserMessageTokensEnabled()
        val showAssistantMessageTokens = AuthManager.isAssistantMessageTokensEnabled()
        val showTokensPerSecond = AuthManager.isTokensPerSecondEnabled()
        val showModelProvider = AuthManager.isModelProviderShown()
        val groupConsecutiveTools = AuthManager.isGroupConsecutiveTools()
        val welcomeOrbEnabled = AuthManager.isWelcomeOrbEnabled()
        val activityOrb = AuthManager.isActivityOrb()
        val keepScreenAwake = AuthManager.isKeepScreenAwake()
        val keepConnectedInBackground = AuthManager.isKeepConnectedInBackground()
        val notifySessionCompletions = AuthManager.isNotifySessionCompletions()
        val notifySubagentCompletions = AuthManager.isNotifySubagentCompletions()
        val notifySessionPushOnly = AuthManager.isNotifySessionPushOnly()
        val notifyCronCompletions = AuthManager.isNotifyCronCompletions()
        val notifyKanbanAlerts = AuthManager.isNotifyKanbanAlerts()
        val profiles = AuthManager.getConnectionProfiles()
        val appLanguage = AuthManager.getAppLanguage()
        val renameProfileName =
            profiles.firstOrNull { p -> p.id == selectedId }?.name ?: ""
        val transportWarning =
            runCatching {
                ServerEndpoint.parseForBuild(baseUrl).securityWarning
            }.getOrNull()
        _uiState.update {
            it.copy(
                baseUrl = baseUrl,
                transportWarning = transportWarning,
                token = token,
                autoReconnect = autoReconnect,
                restoreLastSession = restoreLastSession,
                defaultStartScreen = defaultStartScreen,
                showChatArtifactsButton = showChatArtifactsButton,
                showChatActivityBellButton = showChatActivityBellButton,
                hiddenSidebarEntries = hiddenSidebarEntries,
                themePreference = themePreference,
                useDynamicColors = useDynamicColors,
                themePreset = themePreset,
                typingEffectEnabled = typingEffectEnabled,
                autoScrollEnabled = autoScrollEnabled,
                promptSuggestionsEnabled = promptSuggestionsEnabled,
                promptHistorySuggestionsEnabled = promptHistorySuggestionsEnabled,
                busySendMode = busySendMode,
                voiceInputMode = voiceInputMode,
                voiceNoteMaxDuration = voiceNoteMaxDuration,
                assistantLaunchMode = assistantLaunchMode,
                ttsMode = ttsMode,
                autoSpeakReplies = autoSpeakReplies,
                liveCallNewChatEnabled = liveCallNewChatEnabled,
                spokenCallControlsEnabled = AuthManager.isSpokenCallControlsEnabled(),
                assistantPanelEnabled = assistantPanelEnabled,
                typingEffectDelayMs = typingEffectDelayMs,
                chatFontScale = chatFontScale,
                chatPinchZoomEnabled = chatPinchZoomEnabled,
                messageStatsEnabled = messageStatsEnabled,
                showUserMessageTokens = showUserMessageTokens,
                showAssistantMessageTokens = showAssistantMessageTokens,
                showTokensPerSecond = showTokensPerSecond,
                showModelProvider = showModelProvider,
                groupConsecutiveTools = groupConsecutiveTools,
                welcomeOrbEnabled = welcomeOrbEnabled,
                activityOrb = activityOrb,
                keepScreenAwake = keepScreenAwake,
                keepConnectedInBackground = keepConnectedInBackground,
                notifySessionCompletions = notifySessionCompletions,
                notifySubagentCompletions = notifySubagentCompletions,
                notifySessionPushOnly = notifySessionPushOnly,
                notifyCronCompletions = notifyCronCompletions,
                notifyCronAcrossConnections = AuthManager.isNotifyCronAcrossConnections(),
                notifyKanbanAlerts = notifyKanbanAlerts,
                profiles = profiles,
                selectedProfileId = selectedId,
                renameProfileName = renameProfileName,
                appLanguage = appLanguage,
            )
        }
    }

    fun selectProfile(profileId: String?) {
        viewModelScope.launch(ioDispatcher) {
            // The coordinator re-homes EVERYTHING: selection + Retrofit +
            // WebSocket re-dial, so chat doesn't stay glued to the previous
            // server (issue: split-brain after connection-profile switch).
            ProfileSwitchCoordinator.switchConnectionProfile(profileId)
            loadSettings()
        }
    }

    fun deleteProfile(profileId: String) {
        ComposerDraftStore.initialized()?.clearConnection(profileId)
        val updatedProfiles = AuthManager.getConnectionProfiles().filter { it.id != profileId }
        AuthManager.saveConnectionProfiles(updatedProfiles)
        AuthManager.setProfileToken(profileId, null)
        AuthManager.clearLastOpenedSessionIdsForConnection(profileId)
        // Never leave selection null (issue #478): if the deleted profile was selected,
        // fall back to the default profile instead of clearing selection.
        val reselectDefault =
            if (AuthManager.getSelectedProfileId() == profileId) {
                if (updatedProfiles.none { it.id == AuthManager.DEFAULT_PROFILE_ID }) {
                    AuthManager.ensureDefaultProfile()
                }
                true
            } else {
                false
            }
        viewModelScope.launch(ioDispatcher) {
            if (reselectDefault) {
                // Same re-home as a manual switch: the WebSocket must leave
                // the deleted server too, or chat keeps its stale socket.
                ProfileSwitchCoordinator.switchConnectionProfile(AuthManager.DEFAULT_PROFILE_ID)
            } else {
                ApiClient.rebuild()
            }
            loadSettings()
        }
    }

    // ── Profile edit dialog ──────────────────────────────────────────

    fun openEditProfile(profileId: String) {
        val profile = AuthManager.getConnectionProfiles().firstOrNull { it.id == profileId } ?: return
        val token = AuthManager.getProfileToken(profileId) ?: ""
        _uiState.update {
            it.copy(
                showProfileDialog = true,
                editingProfileId = profileId,
                dialogProfileName = profile.name,
                dialogProfileBaseUrl = profile.resolveBaseUrl(AuthManager.getBaseUrl()),
                dialogProfileToken = token,
                dialogProfileError = null,
            )
        }
    }

    fun closeProfileDialog() {
        _uiState.update { it.copy(showProfileDialog = false, editingProfileId = null) }
    }

    fun onDialogProfileNameChange(value: String) {
        _uiState.update { it.copy(dialogProfileName = value) }
    }

    fun onDialogProfileBaseUrlChange(value: String) {
        val trimmed = value.trim()
        val error =
            runCatching {
                ServerEndpoint.parseForBuild(trimmed)
            }.exceptionOrNull()?.message
        _uiState.update { it.copy(dialogProfileBaseUrl = trimmed, dialogProfileError = error) }
    }

    fun onDialogProfileTokenChange(value: String) {
        _uiState.update { it.copy(dialogProfileToken = value.trim()) }
    }

    fun saveProfileFromDialog() {
        val state = _uiState.value
        val name = state.dialogProfileName.trim()
        val baseUrl = state.dialogProfileBaseUrl.trim()

        if (name.isBlank()) return
        val normalized =
            runCatching {
                ServerEndpoint.parseForBuild(baseUrl).baseUrl.toString()
            }.getOrNull() ?: return
        val token = state.dialogProfileToken

        val editingId = state.editingProfileId ?: return
        val profiles = AuthManager.getConnectionProfiles().toMutableList()
        val index = profiles.indexOfFirst { it.id == editingId }
        if (index == -1) return
        val activeEndpointChanged =
            editingId == AuthManager.getSelectedProfileId() &&
                profiles[index].resolveBaseUrl(AuthManager.getBaseUrl()) != normalized

        val oldToken = AuthManager.getProfileToken(editingId)
        profiles[index] = profiles[index].copy(name = name, baseUrl = normalized)
        AuthManager.saveConnectionProfiles(profiles)
        if (token != oldToken) AuthManager.setProfileToken(editingId, token)

        closeProfileDialog()
        viewModelScope.launch(ioDispatcher) {
            withContext(NonCancellable) {
                if (editingId == AuthManager.getSelectedProfileId()) {
                    if (activeEndpointChanged) AuthManager.setActiveProfileId(null)
                    // Endpoint/auth changes on the active connection must move the socket too.
                    ProfileSwitchCoordinator.switchConnectionProfile(editingId)
                } else {
                    ApiClient.rebuild()
                }
            }
            loadSettings()
        }
    }

    fun onCustomHeadersSaved() {
        val editedEndpoint = ServerEndpoint.parseForBuild(_uiState.value.dialogProfileBaseUrl)
        if (editedEndpoint.baseUrl == AuthManager.endpointForBuild().baseUrl) {
            ApiClient.rebuild()
            HermesWsClient.disconnect()
            HermesWsClient.connect()
        }
    }

    // ── Delete confirmation ──────────────────────────────────────────────

    fun requestDeleteProfile(profileId: String) {
        val profile = AuthManager.getConnectionProfiles().firstOrNull { it.id == profileId }
        _uiState.update {
            it.copy(
                showDeleteConfirm = true,
                profileToDeleteId = profileId,
                profileToDeleteName = profile?.name ?: "",
            )
        }
    }

    fun confirmDeleteProfile() {
        val profileId = _uiState.value.profileToDeleteId ?: return
        deleteProfile(profileId)
        _uiState.update {
            it.copy(showDeleteConfirm = false, profileToDeleteId = null, profileToDeleteName = "")
        }
    }

    fun cancelDeleteProfile() {
        _uiState.update {
            it.copy(showDeleteConfirm = false, profileToDeleteId = null, profileToDeleteName = "")
        }
    }

    fun onBaseUrlChange(value: String) {
        val trimmed = value.trim()
        val transportWarning =
            runCatching {
                ServerEndpoint.parseForBuild(trimmed).securityWarning
            }.getOrNull()
        _uiState.update { it.copy(baseUrl = trimmed, transportWarning = transportWarning, isSaved = false) }
    }

    fun onTokenChange(value: String) {
        _uiState.update { it.copy(token = value.trim(), isSaved = false) }
    }

    fun onAutoReconnectChange(enabled: Boolean) {
        _uiState.update { it.copy(autoReconnect = enabled, isSaved = false) }
        AuthManager.setAutoReconnect(enabled)
    }

    fun onRestoreLastSessionChange(enabled: Boolean) {
        _uiState.update { it.copy(restoreLastSession = enabled, isSaved = false) }
        AuthManager.setRestoreLastSession(enabled)
    }

    fun onDefaultStartScreenChange(screen: DefaultStartScreen) {
        _uiState.update { it.copy(defaultStartScreen = screen, isSaved = false) }
        AuthManager.setDefaultStartScreen(screen)
    }

    fun onShowChatArtifactsButtonChange(shown: Boolean) {
        _uiState.update { it.copy(showChatArtifactsButton = shown, isSaved = false) }
        AuthManager.setChatArtifactsButtonShown(shown)
    }

    fun onShowChatActivityBellChange(shown: Boolean) {
        _uiState.update { it.copy(showChatActivityBellButton = shown, isSaved = false) }
        AuthManager.setChatActivityBellShown(shown)
    }

    fun onSidebarEntryHiddenChange(
        id: String,
        hidden: Boolean,
    ) {
        val updated =
            _uiState.value.hiddenSidebarEntries.let { current ->
                when {
                    hidden && id !in current -> current + id
                    !hidden -> current - id
                    else -> current
                }
            }
        _uiState.update { it.copy(hiddenSidebarEntries = updated, isSaved = false) }
        AuthManager.setSidebarEntryHidden(id, hidden)
    }

    fun onThemeChange(theme: ThemePreference) {
        _uiState.update { it.copy(themePreference = theme, isSaved = false) }
        AuthManager.setThemePreference(theme)
    }

    fun onUseDynamicColorsChange(enabled: Boolean) {
        _uiState.update { it.copy(useDynamicColors = enabled, isSaved = false) }
        AuthManager.setUseDynamicColors(enabled)
    }

    fun onThemePresetChange(preset: ThemePreset) {
        _uiState.update { it.copy(themePreset = preset, isSaved = false) }
        AuthManager.setThemePreset(preset)
    }

    fun onAppLanguageChange(code: String) {
        _uiState.update { it.copy(appLanguage = code, isSaved = false) }
        AuthManager.setAppLanguage(code)
    }

    fun onAutoScrollEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(autoScrollEnabled = enabled, isSaved = false) }
        AuthManager.setAutoScrollEnabled(enabled)
    }

    fun onTypingEffectEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(typingEffectEnabled = enabled, isSaved = false) }
        AuthManager.setTypingEffectEnabled(enabled)
    }

    fun onPromptSuggestionsEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(promptSuggestionsEnabled = enabled, isSaved = false) }
        AuthManager.setPromptSuggestionsEnabled(enabled)
    }

    fun onPromptHistorySuggestionsEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(promptHistorySuggestionsEnabled = enabled, isSaved = false) }
        AuthManager.setPromptHistorySuggestionsEnabled(enabled)
    }

    fun onBusySendModeChange(mode: BusySendMode) {
        _uiState.update { it.copy(busySendMode = mode, isSaved = false) }
        AuthManager.setBusySendMode(mode)
    }

    fun onAssistantLaunchModeChange(mode: AssistantLaunchMode) {
        _uiState.update { it.copy(assistantLaunchMode = mode, isSaved = false) }
        AuthManager.setAssistantLaunchMode(mode)
    }

    fun onVoiceInputModeChange(mode: VoiceInputMode) {
        _uiState.update { it.copy(voiceInputMode = mode, isSaved = false) }
        AuthManager.setVoiceInputMode(mode)
    }

    fun onVoiceNoteMaxDurationChange(duration: VoiceNoteMaxDuration) {
        _uiState.update { it.copy(voiceNoteMaxDuration = duration, isSaved = false) }
        AuthManager.setVoiceNoteMaxDuration(duration)
    }

    fun onTtsModeChange(mode: TtsMode) {
        _uiState.update { it.copy(ttsMode = mode, isSaved = false) }
        AuthManager.setTtsMode(mode)
    }

    fun onAutoSpeakRepliesChange(enabled: Boolean) {
        _uiState.update { it.copy(autoSpeakReplies = enabled, isSaved = false) }
        AuthManager.setAutoSpeakRepliesEnabled(enabled)
    }

    fun onLiveCallNewChatEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(liveCallNewChatEnabled = enabled, isSaved = false) }
        AuthManager.setLiveCallNewChatEnabled(enabled)
    }

    fun onSpokenCallControlsEnabledChange(enabled: Boolean) {
        AuthManager.setSpokenCallControlsEnabled(enabled)
        _uiState.update { it.copy(spokenCallControlsEnabled = enabled, isSaved = false) }
    }

    fun onAssistantPanelEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(assistantPanelEnabled = enabled, isSaved = false) }
        AuthManager.setAssistantPanelEnabled(enabled)
    }

    fun onTypingEffectDelayMsChange(delayMs: Int) {
        _uiState.update { it.copy(typingEffectDelayMs = delayMs, isSaved = false) }
        AuthManager.setTypingEffectDelayMs(delayMs)
    }

    fun onChatFontScaleChange(scale: Float) {
        _uiState.update { it.copy(chatFontScale = scale, isSaved = false) }
        AuthManager.setChatFontScale(scale)
    }

    fun onChatPinchZoomEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(chatPinchZoomEnabled = enabled, isSaved = false) }
        AuthManager.setChatPinchZoomEnabled(enabled)
    }

    fun onMessageStatsEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(messageStatsEnabled = enabled, isSaved = false) }
        AuthManager.setMessageStatsEnabled(enabled)
    }

    fun onUserMessageTokensChange(enabled: Boolean) {
        _uiState.update { it.copy(showUserMessageTokens = enabled, isSaved = false) }
        AuthManager.setUserMessageTokensEnabled(enabled)
    }

    fun onAssistantMessageTokensChange(enabled: Boolean) {
        _uiState.update { it.copy(showAssistantMessageTokens = enabled, isSaved = false) }
        AuthManager.setAssistantMessageTokensEnabled(enabled)
    }

    fun onTokensPerSecondChange(enabled: Boolean) {
        _uiState.update { it.copy(showTokensPerSecond = enabled, isSaved = false) }
        AuthManager.setTokensPerSecondEnabled(enabled)
    }

    fun onShowModelProviderChange(enabled: Boolean) {
        _uiState.update { it.copy(showModelProvider = enabled, isSaved = false) }
        AuthManager.setModelProviderShown(enabled)
    }

    fun onGroupConsecutiveToolsChange(enabled: Boolean) {
        _uiState.update { it.copy(groupConsecutiveTools = enabled, isSaved = false) }
        AuthManager.setGroupConsecutiveTools(enabled)
    }

    fun onWelcomeOrbEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(welcomeOrbEnabled = enabled, isSaved = false) }
        AuthManager.setWelcomeOrbEnabled(enabled)
    }

    fun onActivityOrbChange(enabled: Boolean) {
        _uiState.update { it.copy(activityOrb = enabled, isSaved = false) }
        AuthManager.setActivityOrb(enabled)
    }

    fun onKeepScreenAwakeChange(enabled: Boolean) {
        AuthManager.setKeepScreenAwake(enabled)
        _uiState.update { it.copy(keepScreenAwake = enabled) }
    }

    /** Reconcile changes made through the other settings entry point. */
    fun refreshKeepScreenAwake() {
        val enabled = AuthManager.isKeepScreenAwake()
        _uiState.update { it.copy(keepScreenAwake = enabled) }
    }

    fun onKeepConnectedInBackgroundChange(enabled: Boolean) {
        _uiState.update { it.copy(keepConnectedInBackground = enabled) }
        AuthManager.setKeepConnectedInBackground(enabled)
    }

    fun onNotifySessionCompletionsChange(enabled: Boolean) {
        _uiState.update { it.copy(notifySessionCompletions = enabled) }
        AuthManager.setNotifySessionCompletions(enabled)
    }

    fun onNotifySubagentCompletionsChange(enabled: Boolean) {
        _uiState.update { it.copy(notifySubagentCompletions = enabled) }
        AuthManager.setNotifySubagentCompletions(enabled)
    }

    fun onNotifySessionPushOnlyChange(enabled: Boolean) {
        _uiState.update { it.copy(notifySessionPushOnly = enabled) }
        AuthManager.setNotifySessionPushOnly(enabled)
    }

    fun onNotifyCronAcrossConnectionsChange(enabled: Boolean) {
        AuthManager.setNotifyCronAcrossConnections(enabled)
        _uiState.update { it.copy(notifyCronAcrossConnections = enabled) }
    }

    fun onNotifyCronCompletionsChange(enabled: Boolean) {
        _uiState.update { it.copy(notifyCronCompletions = enabled) }
        AuthManager.setNotifyCronCompletions(enabled)
    }

    fun onNotifyKanbanAlertsChange(enabled: Boolean) {
        _uiState.update { it.copy(notifyKanbanAlerts = enabled) }
        AuthManager.setNotifyKanbanAlerts(enabled)
    }

    /** Reconcile the chat shortcut with changes made through Settings or another screen. */
    fun refreshKeepConnectedInBackground() {
        val enabled = AuthManager.isKeepConnectedInBackground()
        _uiState.update { it.copy(keepConnectedInBackground = enabled) }
    }

    /** Reconcile saved connections with changes made through Connection Settings or sign-in. */
    fun refreshConnectionProfiles() {
        val selectedId = AuthManager.getSelectedProfileId()
        val baseUrl = AuthManager.getBaseUrl()
        val profiles = AuthManager.getConnectionProfiles()
        _uiState.update {
            it.copy(
                baseUrl = baseUrl,
                profiles = profiles,
                selectedProfileId = selectedId,
            )
        }
    }

    /** Clear all auth credentials — logs out and returns to landing screen. */
    fun logout() {
        val profileId = AuthManager.getSelectedProfileId() ?: AuthManager.DEFAULT_PROFILE_ID
        val endpoint = runCatching { ServerEndpoint.parseForBuild(AuthManager.getBaseUrl()) }.getOrNull()
        val nativeTokens = endpoint?.let { NativeSessionStore.get(profileId, it.baseUrl) }
        if (endpoint != null && nativeTokens != null) {
            viewModelScope.launch(ioDispatcher + NonCancellable) {
                runCatching {
                    logoutNativeSession(OkHttpProvider.base.nativeAuthClient(), endpoint, nativeTokens)
                }
            }
        }
        AuthManager.setToken(null)
        AuthManager.setSessionCookie(null)
        AuthManager.setWsAuthParam("token")
        AuthManager.clearLastOpenedSessionId()
        SessionListCacheStore.clear()
        SessionAttentionStore.clearAll()
        SessionMetaCache.clearAll()
        ProviderAuthHealthStore.clear()
        HermesWsClient.disconnect(clearPendingMessages = true)
        // The tunnel only carries this dashboard's traffic; drop it with the session.
        SshTunnelController.stop()
        // Don't rebuild ApiClient here — let the navigation complete first
    }

    fun save() {
        val state = _uiState.value
        val normalized =
            runCatching {
                ServerEndpoint.parseForBuild(state.baseUrl).baseUrl.toString()
            }.getOrNull() ?: ServerEndpoint.DEFAULT_BASE_URL

        AuthManager.setBaseUrl(normalized)
        AuthManager.setToken(state.token)
        AuthManager.setAutoReconnect(state.autoReconnect)
        AuthManager.setRestoreLastSession(state.restoreLastSession)
        AuthManager.setDefaultStartScreen(state.defaultStartScreen)
        AuthManager.setChatArtifactsButtonShown(state.showChatArtifactsButton)
        AuthManager.setChatActivityBellShown(state.showChatActivityBellButton)
        // B6 (Jun 18 2026, kanban t_86e9be9b): persist theme choice so it
        // survives a cold start (was previously dropped on save()).
        AuthManager.setThemePreference(state.themePreference)
        AuthManager.setUseDynamicColors(state.useDynamicColors)
        AuthManager.setThemePreset(state.themePreset)
        AuthManager.setTypingEffectEnabled(state.typingEffectEnabled)
        AuthManager.setAutoScrollEnabled(state.autoScrollEnabled)
        AuthManager.setPromptSuggestionsEnabled(state.promptSuggestionsEnabled)
        AuthManager.setPromptHistorySuggestionsEnabled(state.promptHistorySuggestionsEnabled)
        AuthManager.setTypingEffectDelayMs(state.typingEffectDelayMs)
        AuthManager.setMessageStatsEnabled(state.messageStatsEnabled)
        AuthManager.setUserMessageTokensEnabled(state.showUserMessageTokens)
        AuthManager.setAssistantMessageTokensEnabled(state.showAssistantMessageTokens)
        AuthManager.setTokensPerSecondEnabled(state.showTokensPerSecond)
        AuthManager.setModelProviderShown(state.showModelProvider)
        AuthManager.setGroupConsecutiveTools(state.groupConsecutiveTools)
        AuthManager.setWelcomeOrbEnabled(state.welcomeOrbEnabled)
        AuthManager.setActivityOrb(state.activityOrb)
        AuthManager.setKeepConnectedInBackground(state.keepConnectedInBackground)
        ApiClient.rebuild()

        viewModelScope.launch(ioDispatcher) {
            loadSettings()
            _uiState.update { it.copy(isSaved = true, testResult = null) }
        }
    }

    fun testConnection() {
        val state = _uiState.value
        if (state.token.isBlank()) {
            _uiState.update { it.copy(testResult = "❌ Token is required") }
            return
        }

        // Save first so ApiClient uses updated settings
        save()

        _uiState.update { it.copy(isTesting = true, testResult = null) }

        viewModelScope.launch {
            val statusResult =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.getStatus() }
                }
            when (statusResult) {
                is NetworkResult.Success -> {
                    val authResult =
                        withContext(ioDispatcher) {
                            safeApiCall { ApiClient.hermesApi.getSessionStats() }
                        }
                    when (authResult) {
                        is NetworkResult.Success -> {
                            _uiState.update {
                                it.copy(isTesting = false, testResult = "✅ Connected successfully")
                            }
                        }

                        is NetworkResult.Failure -> {
                            val testResult =
                                if (authResult.error is NetworkError.Http && authResult.error.code == 404) {
                                    "✅ Reachable (auth not verified on older server)"
                                } else {
                                    "❌ ${formatTestConnectionError(authResult.error)}"
                                }
                            _uiState.update {
                                it.copy(
                                    isTesting = false,
                                    testResult = testResult,
                                )
                            }
                        }
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isTesting = false,
                            testResult = "❌ ${formatTestConnectionError(statusResult.error)}",
                        )
                    }
                }
            }
        }
    }

    private fun formatTestConnectionError(error: NetworkError): String =
        when (error) {
            is NetworkError.AuthExpired -> {
                "Key rejected by server (401 Unauthorized)"
            }

            is NetworkError.Http -> {
                when (error.code) {
                    401 -> "Key rejected by server (401 Unauthorized)"
                    403 -> "Server refused access (403)"
                    else -> error.message
                }
            }

            else -> {
                error.message
            }
        }
}
