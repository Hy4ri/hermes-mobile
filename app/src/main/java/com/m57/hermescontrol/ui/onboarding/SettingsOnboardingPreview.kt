package com.m57.hermescontrol.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.shortcuts.LauncherIcon
import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.CustomThemeOptions
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset

@Preview(showBackground = true, widthDp = 412, heightDp = 892)
@Composable
internal fun SettingsOnboardingThemeStagePreview() {
    val state =
        SettingsOnboardingUiState(
            themePreference = ThemePreference.DARK,
            themePreset = ThemePreset.CATPPUCCIN,
            customTheme = CustomThemeOptions(bubbleStyle = ChatBubbleStyle.SOFT),
        )
    HermesControlTheme(
        themePreference = state.themePreference,
        themePreset = state.themePreset,
        customTheme = state.customTheme,
    ) {
        SettingsOnboardingScreen(
            stage = OnboardingStage.THEME,
            state = state,
        )
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 892)
@Composable
internal fun SettingsOnboardingChatStagePreview() {
    val state =
        SettingsOnboardingUiState(
            themePreference = ThemePreference.DARK,
            themePreset = ThemePreset.DEFAULT,
            chatFontScale = 1.15f,
            welcomeOrbEnabled = true,
            activityOrb = true,
            messageStatsEnabled = true,
            groupConsecutiveTools = true,
            typingEffectEnabled = true,
            busySendMode = BusySendMode.QUEUE,
        )
    HermesControlTheme(
        themePreference = state.themePreference,
        themePreset = state.themePreset,
    ) {
        SettingsOnboardingScreen(
            stage = OnboardingStage.CHAT,
            state = state,
        )
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 892)
@Composable
internal fun SettingsOnboardingNavigationStagePreview() {
    val state =
        SettingsOnboardingUiState(
            themePreference = ThemePreference.LIGHT,
            themePreset = ThemePreset.NORD,
            defaultStartScreen = DefaultStartScreen.CHAT,
            restoreLastSession = true,
            notifySessionCompletions = true,
            keepConnectedInBackground = true,
        )
    HermesControlTheme(
        themePreference = state.themePreference,
        themePreset = state.themePreset,
    ) {
        SettingsOnboardingScreen(
            stage = OnboardingStage.NAVIGATION_AND_ALERTS,
            state = state,
        )
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 892)
@Composable
internal fun SettingsOnboardingExtrasStagePreview() {
    val state =
        SettingsOnboardingUiState(
            themePreference = ThemePreference.DARK,
            themePreset = ThemePreset.GRUVBOX,
            appLanguage = "en",
            activeLauncherIcon = LauncherIcon.Default,
            selectedLauncherIcon = LauncherIcon.Dusk,
            launcherIconAvailable = true,
            voiceInputMode = VoiceInputMode.ON_DEVICE,
            ttsMode = TtsMode.GATEWAY,
            autoSpeakReplies = true,
        )
    HermesControlTheme(
        themePreference = state.themePreference,
        themePreset = state.themePreset,
    ) {
        SettingsOnboardingScreen(
            stage = OnboardingStage.EXTRAS,
            state = state,
        )
    }
}

@Preview(showBackground = true, widthDp = 840, heightDp = 640)
@Composable
internal fun SettingsOnboardingWideThemeStagePreview() {
    val state =
        SettingsOnboardingUiState(
            themePreference = ThemePreference.DARK,
            themePreset = ThemePreset.AMOLED,
            customTheme = CustomThemeOptions(bubbleStyle = ChatBubbleStyle.SOLID),
        )
    HermesControlTheme(
        themePreference = state.themePreference,
        themePreset = state.themePreset,
        customTheme = state.customTheme,
    ) {
        SettingsOnboardingScreen(
            stage = OnboardingStage.THEME,
            state = state,
        )
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 892, fontScale = 2f)
@Composable
internal fun SettingsOnboardingLargeFontPreview() {
    val state =
        SettingsOnboardingUiState(
            themePreference = ThemePreference.LIGHT,
            themePreset = ThemePreset.DEFAULT,
            defaultStartScreen = DefaultStartScreen.HISTORY,
            notifySessionCompletions = true,
        )
    HermesControlTheme(
        themePreference = state.themePreference,
        themePreset = state.themePreset,
    ) {
        SettingsOnboardingScreen(
            stage = OnboardingStage.NAVIGATION_AND_ALERTS,
            state = state,
        )
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 892, locale = "ar")
@Composable
internal fun SettingsOnboardingRtlPreview() {
    val state =
        SettingsOnboardingUiState(
            themePreference = ThemePreference.DARK,
            themePreset = ThemePreset.NORD,
            customTheme = CustomThemeOptions(bubbleStyle = ChatBubbleStyle.SOFT),
        )
    HermesControlTheme(
        themePreference = state.themePreference,
        themePreset = state.themePreset,
        customTheme = state.customTheme,
    ) {
        SettingsOnboardingScreen(
            stage = OnboardingStage.THEME,
            state = state,
        )
    }
}
