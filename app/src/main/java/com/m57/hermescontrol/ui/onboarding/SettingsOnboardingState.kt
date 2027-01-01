package com.m57.hermescontrol.ui.onboarding

import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.shortcuts.LauncherIcon
import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.CustomThemeOptions
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset

internal data class SettingsOnboardingUiState(
    val currentStage: OnboardingStage = OnboardingStage.THEME,
    // Stage 1: Theme & Look
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val useDynamicColors: Boolean = false,
    val themePreset: ThemePreset = ThemePreset.DEFAULT,
    val customTheme: CustomThemeOptions = CustomThemeOptions(),
    // Stage 2: Chat Feel
    val chatFontScale: Float = 1.0f,
    val welcomeOrbEnabled: Boolean = false,
    val activityOrb: Boolean = false,
    val messageStatsEnabled: Boolean = false,
    val groupConsecutiveTools: Boolean = false,
    val typingEffectEnabled: Boolean = true,
    val autoScrollEnabled: Boolean = false,
    val busySendMode: BusySendMode = BusySendMode.CORRECT,
    // Stage 3: Navigation & Alerts
    val defaultStartScreen: DefaultStartScreen = DefaultStartScreen.CHAT,
    val restoreLastSession: Boolean = false,
    val notifySessionCompletions: Boolean = false,
    val keepConnectedInBackground: Boolean = false,
    // Stage 4: Optional Extras
    val appLanguage: String = "system",
    val activeLauncherIcon: LauncherIcon? = LauncherIcon.Default,
    val selectedLauncherIcon: LauncherIcon? = LauncherIcon.Default,
    val launcherIconAvailable: Boolean = true,
    val voiceInputMode: VoiceInputMode = VoiceInputMode.GATEWAY,
    val ttsMode: TtsMode = TtsMode.GATEWAY,
    val autoSpeakReplies: Boolean = false,
) {
    val bubbleStyle: ChatBubbleStyle get() = customTheme.bubbleStyle
}

internal interface SettingsOnboardingStore {
    fun loadSnapshot(): SettingsOnboardingUiState

    fun setThemePreference(theme: ThemePreference)

    fun setUseDynamicColors(enabled: Boolean)

    fun setThemePreset(preset: ThemePreset)

    fun setCustomTheme(options: CustomThemeOptions)

    fun setChatFontScale(scale: Float)

    fun setWelcomeOrbEnabled(enabled: Boolean)

    fun setActivityOrb(enabled: Boolean)

    fun setMessageStatsEnabled(enabled: Boolean)

    fun setGroupConsecutiveTools(enabled: Boolean)

    fun setTypingEffectEnabled(enabled: Boolean)

    fun setAutoScrollEnabled(enabled: Boolean)

    fun setBusySendMode(mode: BusySendMode)

    fun setDefaultStartScreen(screen: DefaultStartScreen)

    fun setRestoreLastSession(enabled: Boolean)

    fun setNotifySessionCompletions(enabled: Boolean)

    fun setKeepConnectedInBackground(enabled: Boolean)

    fun setAppLanguage(code: String)

    fun setVoiceInputMode(mode: VoiceInputMode)

    fun setTtsMode(mode: TtsMode)

    fun setAutoSpeakReplies(enabled: Boolean)

    fun markCompleted()
}
