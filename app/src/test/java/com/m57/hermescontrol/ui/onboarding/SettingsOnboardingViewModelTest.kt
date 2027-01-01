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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeOnboardingStore(
    initial: SettingsOnboardingUiState = SettingsOnboardingUiState(),
) : SettingsOnboardingStore {
    var snapshot: SettingsOnboardingUiState = initial
    var completedCalls: Int = 0

    override fun loadSnapshot(): SettingsOnboardingUiState = snapshot

    override fun setThemePreference(theme: ThemePreference) {
        snapshot = snapshot.copy(themePreference = theme)
    }

    override fun setUseDynamicColors(enabled: Boolean) {
        snapshot = snapshot.copy(useDynamicColors = enabled)
    }

    override fun setThemePreset(preset: ThemePreset) {
        snapshot = snapshot.copy(themePreset = preset)
    }

    override fun setCustomTheme(options: CustomThemeOptions) {
        snapshot = snapshot.copy(customTheme = options)
    }

    override fun setChatFontScale(scale: Float) {
        snapshot = snapshot.copy(chatFontScale = scale)
    }

    override fun setWelcomeOrbEnabled(enabled: Boolean) {
        snapshot = snapshot.copy(welcomeOrbEnabled = enabled)
    }

    override fun setActivityOrb(enabled: Boolean) {
        snapshot = snapshot.copy(activityOrb = enabled)
    }

    override fun setMessageStatsEnabled(enabled: Boolean) {
        snapshot = snapshot.copy(messageStatsEnabled = enabled)
    }

    override fun setAutoScrollEnabled(enabled: Boolean) {
        snapshot = snapshot.copy(autoScrollEnabled = enabled)
    }

    override fun setGroupConsecutiveTools(enabled: Boolean) {
        snapshot = snapshot.copy(groupConsecutiveTools = enabled)
    }

    override fun setTypingEffectEnabled(enabled: Boolean) {
        snapshot = snapshot.copy(typingEffectEnabled = enabled)
    }

    override fun setBusySendMode(mode: BusySendMode) {
        snapshot = snapshot.copy(busySendMode = mode)
    }

    override fun setDefaultStartScreen(screen: DefaultStartScreen) {
        snapshot = snapshot.copy(defaultStartScreen = screen)
    }

    override fun setRestoreLastSession(enabled: Boolean) {
        snapshot = snapshot.copy(restoreLastSession = enabled)
    }

    override fun setNotifySessionCompletions(enabled: Boolean) {
        snapshot = snapshot.copy(notifySessionCompletions = enabled)
    }

    override fun setKeepConnectedInBackground(enabled: Boolean) {
        snapshot = snapshot.copy(keepConnectedInBackground = enabled)
    }

    override fun setAppLanguage(code: String) {
        snapshot = snapshot.copy(appLanguage = code)
    }

    override fun setVoiceInputMode(mode: VoiceInputMode) {
        snapshot = snapshot.copy(voiceInputMode = mode)
    }

    override fun setTtsMode(mode: TtsMode) {
        snapshot = snapshot.copy(ttsMode = mode)
    }

    override fun setAutoSpeakReplies(enabled: Boolean) {
        snapshot = snapshot.copy(autoSpeakReplies = enabled)
    }

    override fun markCompleted() {
        completedCalls += 1
    }
}

class SettingsOnboardingViewModelTest {
    @Test
    fun `initializes from existing user preferences and preserves custom accent on bubble change`() {
        val store =
            FakeOnboardingStore(
                SettingsOnboardingUiState(
                    themePreference = ThemePreference.DARK,
                    themePreset = ThemePreset.CUSTOM,
                    customTheme =
                        CustomThemeOptions(
                            accentRgb = 0x336699,
                            bubbleStyle = ChatBubbleStyle.SOLID,
                            backgroundRgb = 0x111111,
                        ),
                    chatFontScale = 1.3f,
                ),
            )
        val viewModel = SettingsOnboardingViewModel(store)

        assertEquals(ThemePreference.DARK, viewModel.uiState.value.themePreference)
        assertEquals(1.3f, viewModel.uiState.value.chatFontScale)

        viewModel.onBubbleStyleChange(ChatBubbleStyle.SOFT)

        assertEquals(ChatBubbleStyle.SOFT, viewModel.uiState.value.bubbleStyle)
        assertEquals(0x336699, store.snapshot.customTheme.accentRgb)
        assertEquals(0x111111, store.snapshot.customTheme.backgroundRgb)
        assertEquals(ChatBubbleStyle.SOFT, store.snapshot.customTheme.bubbleStyle)
    }

    @Test
    fun `persists changes immediately across all four stages`() {
        val store = FakeOnboardingStore()
        val viewModel = SettingsOnboardingViewModel(store)

        viewModel.onThemePreferenceChange(ThemePreference.DARK)
        viewModel.onUseDynamicColorsChange(true)
        viewModel.onThemePresetChange(ThemePreset.NORD)
        viewModel.onChatFontScaleChange(1.15f)
        viewModel.onWelcomeOrbEnabledChange(true)
        viewModel.onActivityOrbChange(true)
        viewModel.onMessageStatsEnabledChange(true)
        viewModel.onGroupConsecutiveToolsChange(true)
        viewModel.onTypingEffectEnabledChange(false)
        viewModel.onBusySendModeChange(BusySendMode.GUIDE)
        viewModel.onDefaultStartScreenChange(DefaultStartScreen.HISTORY)
        viewModel.onRestoreLastSessionChange(true)
        viewModel.onNotifySessionCompletionsChange(true)
        viewModel.onKeepConnectedInBackgroundChange(true)
        viewModel.onAppLanguageChange("ja")
        viewModel.onVoiceInputModeChange(VoiceInputMode.ON_DEVICE)
        viewModel.onTtsModeChange(TtsMode.ON_DEVICE)
        viewModel.onAutoSpeakRepliesChange(true)

        assertEquals(ThemePreference.DARK, store.snapshot.themePreference)
        assertTrue(store.snapshot.useDynamicColors)
        assertEquals(ThemePreset.NORD, store.snapshot.themePreset)
        assertEquals(1.15f, store.snapshot.chatFontScale)
        assertTrue(store.snapshot.welcomeOrbEnabled)
        assertTrue(store.snapshot.activityOrb)
        assertTrue(store.snapshot.messageStatsEnabled)
        assertTrue(store.snapshot.groupConsecutiveTools)
        assertFalse(store.snapshot.typingEffectEnabled)
        assertEquals(BusySendMode.GUIDE, store.snapshot.busySendMode)
        assertEquals(DefaultStartScreen.HISTORY, store.snapshot.defaultStartScreen)
        assertTrue(store.snapshot.restoreLastSession)
        assertTrue(store.snapshot.notifySessionCompletions)
        assertTrue(store.snapshot.keepConnectedInBackground)
        assertEquals("ja", store.snapshot.appLanguage)
        assertEquals(VoiceInputMode.ON_DEVICE, store.snapshot.voiceInputMode)
        assertEquals(TtsMode.ON_DEVICE, store.snapshot.ttsMode)
        assertTrue(store.snapshot.autoSpeakReplies)
    }

    @Test
    fun `finish applies pending launcher icon change and marks onboarding completed`() {
        val store = FakeOnboardingStore()
        val viewModel = SettingsOnboardingViewModel(store)
        viewModel.bindLauncherIconState(available = true, active = LauncherIcon.Default)
        viewModel.onLauncherIconSelect(LauncherIcon.Ember)

        val applied = mutableListOf<LauncherIcon>()
        viewModel.finishOnboarding { applied += it }

        assertEquals(listOf(LauncherIcon.Ember), applied)
        assertEquals(1, store.completedCalls)
    }

    @Test
    fun `stage transitions clamp cleanly at first and last stages`() {
        val viewModel = SettingsOnboardingViewModel(FakeOnboardingStore())
        assertEquals(OnboardingStage.THEME, viewModel.uiState.value.currentStage)
        assertFalse(viewModel.goPrevious())
        assertTrue(viewModel.goNext())
        assertEquals(OnboardingStage.CHAT, viewModel.uiState.value.currentStage)
        assertTrue(viewModel.goNext())
        assertEquals(OnboardingStage.NAVIGATION_AND_ALERTS, viewModel.uiState.value.currentStage)
        assertTrue(viewModel.goNext())
        assertEquals(OnboardingStage.EXTRAS, viewModel.uiState.value.currentStage)
        assertFalse(viewModel.goNext())
        assertTrue(viewModel.goPrevious())
        assertEquals(OnboardingStage.NAVIGATION_AND_ALERTS, viewModel.uiState.value.currentStage)
    }

    @Test
    fun `skip marks completed without applying an unconfirmed launcher icon change`() {
        val store = FakeOnboardingStore()
        val viewModel = SettingsOnboardingViewModel(store)
        viewModel.bindLauncherIconState(available = true, active = LauncherIcon.Default)
        viewModel.onLauncherIconSelect(LauncherIcon.Glacier)

        viewModel.skipOnboarding()

        assertEquals(1, store.completedCalls)
    }
}
