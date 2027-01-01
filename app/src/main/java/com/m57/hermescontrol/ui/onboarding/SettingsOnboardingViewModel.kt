package com.m57.hermescontrol.ui.onboarding

import androidx.lifecycle.ViewModel
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.shortcuts.LauncherIcon
import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.CustomThemeOptions
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal object AuthManagerOnboardingStore : SettingsOnboardingStore {
    override fun loadSnapshot(): SettingsOnboardingUiState =
        SettingsOnboardingUiState(
            themePreference = AuthManager.getThemePreference(),
            useDynamicColors = AuthManager.isUseDynamicColors(),
            themePreset = AuthManager.getThemePreset(),
            customTheme = AuthManager.customThemeFlow.value,
            chatFontScale = AuthManager.getChatFontScale(),
            welcomeOrbEnabled = AuthManager.isWelcomeOrbEnabled(),
            activityOrb = AuthManager.isActivityOrb(),
            messageStatsEnabled = AuthManager.isMessageStatsEnabled(),
            groupConsecutiveTools = AuthManager.isGroupConsecutiveTools(),
            typingEffectEnabled = AuthManager.isTypingEffectEnabled(),
            autoScrollEnabled = AuthManager.isAutoScrollEnabled(),
            busySendMode = AuthManager.getBusySendMode(),
            defaultStartScreen = AuthManager.getDefaultStartScreen(),
            restoreLastSession = AuthManager.isRestoreLastSession(),
            notifySessionCompletions = AuthManager.isNotifySessionCompletions(),
            keepConnectedInBackground = AuthManager.isKeepConnectedInBackground(),
            appLanguage = AuthManager.getAppLanguage(),
            voiceInputMode = AuthManager.getVoiceInputMode(),
            ttsMode = AuthManager.getTtsMode(),
            autoSpeakReplies = AuthManager.isAutoSpeakRepliesEnabled(),
        )

    override fun setThemePreference(theme: ThemePreference) = AuthManager.setThemePreference(theme)

    override fun setUseDynamicColors(enabled: Boolean) = AuthManager.setUseDynamicColors(enabled)

    override fun setThemePreset(preset: ThemePreset) = AuthManager.setThemePreset(preset)

    override fun setCustomTheme(options: CustomThemeOptions) = AuthManager.setCustomTheme(options)

    override fun setChatFontScale(scale: Float) = AuthManager.setChatFontScale(scale)

    override fun setWelcomeOrbEnabled(enabled: Boolean) = AuthManager.setWelcomeOrbEnabled(enabled)

    override fun setActivityOrb(enabled: Boolean) = AuthManager.setActivityOrb(enabled)

    override fun setMessageStatsEnabled(enabled: Boolean) = AuthManager.setMessageStatsEnabled(enabled)

    override fun setGroupConsecutiveTools(enabled: Boolean) = AuthManager.setGroupConsecutiveTools(enabled)

    override fun setTypingEffectEnabled(enabled: Boolean) = AuthManager.setTypingEffectEnabled(enabled)

    override fun setAutoScrollEnabled(enabled: Boolean) = AuthManager.setAutoScrollEnabled(enabled)

    override fun setBusySendMode(mode: BusySendMode) = AuthManager.setBusySendMode(mode)

    override fun setDefaultStartScreen(screen: DefaultStartScreen) = AuthManager.setDefaultStartScreen(screen)

    override fun setRestoreLastSession(enabled: Boolean) = AuthManager.setRestoreLastSession(enabled)

    override fun setNotifySessionCompletions(enabled: Boolean) = AuthManager.setNotifySessionCompletions(enabled)

    override fun setKeepConnectedInBackground(enabled: Boolean) = AuthManager.setKeepConnectedInBackground(enabled)

    override fun setAppLanguage(code: String) = AuthManager.setAppLanguage(code)

    override fun setVoiceInputMode(mode: VoiceInputMode) = AuthManager.setVoiceInputMode(mode)

    override fun setTtsMode(mode: TtsMode) = AuthManager.setTtsMode(mode)

    override fun setAutoSpeakReplies(enabled: Boolean) = AuthManager.setAutoSpeakRepliesEnabled(enabled)

    override fun markCompleted() = AuthManager.setSettingsOnboardingCompleted(true)
}

internal class SettingsOnboardingViewModel(
    private val store: SettingsOnboardingStore = AuthManagerOnboardingStore,
) : ViewModel() {
    private val _uiState = MutableStateFlow(store.loadSnapshot())
    val uiState: StateFlow<SettingsOnboardingUiState> = _uiState.asStateFlow()

    fun bindLauncherIconState(
        available: Boolean,
        active: LauncherIcon?,
    ) {
        _uiState.update { current ->
            val hasPendingSelection =
                current.selectedLauncherIcon != null &&
                    current.selectedLauncherIcon != current.activeLauncherIcon
            val currentSelected = if (hasPendingSelection) current.selectedLauncherIcon else active
            current.copy(
                launcherIconAvailable = available,
                activeLauncherIcon = active,
                selectedLauncherIcon = currentSelected,
            )
        }
    }

    fun goNext(): Boolean {
        val next = _uiState.value.currentStage.next() ?: return false
        _uiState.update { it.copy(currentStage = next) }
        return true
    }

    fun goPrevious(): Boolean {
        val prev = _uiState.value.currentStage.previous() ?: return false
        _uiState.update { it.copy(currentStage = prev) }
        return true
    }

    fun onThemePreferenceChange(theme: ThemePreference) {
        _uiState.update { it.copy(themePreference = theme) }
        store.setThemePreference(theme)
    }

    fun onUseDynamicColorsChange(enabled: Boolean) {
        _uiState.update { it.copy(useDynamicColors = enabled) }
        store.setUseDynamicColors(enabled)
    }

    fun onThemePresetChange(preset: ThemePreset) {
        _uiState.update { it.copy(themePreset = preset) }
        store.setThemePreset(preset)
    }

    fun onBubbleStyleChange(style: ChatBubbleStyle) {
        val updated = _uiState.value.customTheme.copy(bubbleStyle = style)
        _uiState.update { it.copy(customTheme = updated) }
        store.setCustomTheme(updated)
    }

    fun onChatFontScaleChange(scale: Float) {
        _uiState.update { it.copy(chatFontScale = scale) }
        store.setChatFontScale(scale)
    }

    fun onWelcomeOrbEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(welcomeOrbEnabled = enabled) }
        store.setWelcomeOrbEnabled(enabled)
    }

    fun onActivityOrbChange(enabled: Boolean) {
        _uiState.update { it.copy(activityOrb = enabled) }
        store.setActivityOrb(enabled)
    }

    fun onMessageStatsEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(messageStatsEnabled = enabled) }
        store.setMessageStatsEnabled(enabled)
    }

    fun onGroupConsecutiveToolsChange(enabled: Boolean) {
        _uiState.update { it.copy(groupConsecutiveTools = enabled) }
        store.setGroupConsecutiveTools(enabled)
    }

    fun onAutoScrollEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(autoScrollEnabled = enabled) }
        store.setAutoScrollEnabled(enabled)
    }

    fun onTypingEffectEnabledChange(enabled: Boolean) {
        _uiState.update { it.copy(typingEffectEnabled = enabled) }
        store.setTypingEffectEnabled(enabled)
    }

    fun onBusySendModeChange(mode: BusySendMode) {
        _uiState.update { it.copy(busySendMode = mode) }
        store.setBusySendMode(mode)
    }

    fun onDefaultStartScreenChange(screen: DefaultStartScreen) {
        _uiState.update { it.copy(defaultStartScreen = screen) }
        store.setDefaultStartScreen(screen)
    }

    fun onRestoreLastSessionChange(enabled: Boolean) {
        _uiState.update { it.copy(restoreLastSession = enabled) }
        store.setRestoreLastSession(enabled)
    }

    fun onNotifySessionCompletionsChange(enabled: Boolean) {
        _uiState.update { it.copy(notifySessionCompletions = enabled) }
        store.setNotifySessionCompletions(enabled)
    }

    fun onKeepConnectedInBackgroundChange(enabled: Boolean) {
        _uiState.update { it.copy(keepConnectedInBackground = enabled) }
        store.setKeepConnectedInBackground(enabled)
    }

    fun onAppLanguageChange(code: String) {
        _uiState.update { it.copy(appLanguage = code) }
        store.setAppLanguage(code)
    }

    fun onLauncherIconSelect(icon: LauncherIcon) {
        _uiState.update { it.copy(selectedLauncherIcon = icon) }
    }

    fun onVoiceInputModeChange(mode: VoiceInputMode) {
        _uiState.update { it.copy(voiceInputMode = mode) }
        store.setVoiceInputMode(mode)
    }

    fun onTtsModeChange(mode: TtsMode) {
        _uiState.update { it.copy(ttsMode = mode) }
        store.setTtsMode(mode)
    }

    fun onAutoSpeakRepliesChange(enabled: Boolean) {
        _uiState.update { it.copy(autoSpeakReplies = enabled) }
        store.setAutoSpeakReplies(enabled)
    }

    fun finishOnboarding(applyLauncherIcon: (LauncherIcon) -> Unit = {}) {
        val current = _uiState.value
        val selected = current.selectedLauncherIcon
        if (current.launcherIconAvailable && selected != null && selected != current.activeLauncherIcon) {
            applyLauncherIcon(selected)
        }
        store.markCompleted()
    }

    fun skipOnboarding() {
        store.markCompleted()
    }
}
