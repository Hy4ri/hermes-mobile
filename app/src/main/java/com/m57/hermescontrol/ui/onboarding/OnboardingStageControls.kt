package com.m57.hermescontrol.ui.onboarding

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.shortcuts.LauncherIcon
import com.m57.hermescontrol.theme.CHAT_FONT_SCALE_PRESETS
import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset
import com.m57.hermescontrol.theme.ThemeRegistry
import com.m57.hermescontrol.theme.chatFontScaleIndex
import com.m57.hermescontrol.theme.resolveColorScheme
import com.m57.hermescontrol.ui.chat.label
import com.m57.hermescontrol.ui.common.AppLanguageMenu
import com.m57.hermescontrol.ui.common.ExpressiveChoiceRow
import com.m57.hermescontrol.ui.common.languageLabel
import com.m57.hermescontrol.ui.common.rememberControlledSliderState
import com.m57.hermescontrol.ui.settings.components.SettingsSegmentedCard
import com.m57.hermescontrol.ui.settings.components.SettingsSegmentedSwitchItem
import com.m57.hermescontrol.ui.settings.components.label
import kotlin.math.roundToInt
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

internal data class SettingsOnboardingCallbacks(
    val onThemePreferenceChange: (ThemePreference) -> Unit = {},
    val onUseDynamicColorsChange: (Boolean) -> Unit = {},
    val onThemePresetChange: (ThemePreset) -> Unit = {},
    val onBubbleStyleChange: (ChatBubbleStyle) -> Unit = {},
    val onChatFontScaleChange: (Float) -> Unit = {},
    val onWelcomeOrbEnabledChange: (Boolean) -> Unit = {},
    val onActivityOrbChange: (Boolean) -> Unit = {},
    val onMessageStatsEnabledChange: (Boolean) -> Unit = {},
    val onGroupConsecutiveToolsChange: (Boolean) -> Unit = {},
    val onTypingEffectEnabledChange: (Boolean) -> Unit = {},
    val onAutoScrollEnabledChange: (Boolean) -> Unit = {},
    val onBusySendModeChange: (BusySendMode) -> Unit = {},
    val onDefaultStartScreenChange: (DefaultStartScreen) -> Unit = {},
    val onRestoreLastSessionChange: (Boolean) -> Unit = {},
    val onNotifySessionCompletionsChange: (Boolean) -> Unit = {},
    val onKeepConnectedInBackgroundChange: (Boolean) -> Unit = {},
    val onAppLanguageChange: (String) -> Unit = {},
    val onLauncherIconSelect: (LauncherIcon) -> Unit = {},
    val onVoiceInputModeChange: (VoiceInputMode) -> Unit = {},
    val onTtsModeChange: (TtsMode) -> Unit = {},
    val onAutoSpeakRepliesChange: (Boolean) -> Unit = {},
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ThemeStageControls(
    state: SettingsOnboardingUiState,
    callbacks: SettingsOnboardingCallbacks,
) {
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dynamicActive = state.useDynamicColors && supportsDynamic
    val darkPreview =
        when (state.themePreference) {
            ThemePreference.DARK -> true
            ThemePreference.LIGHT -> false
            ThemePreference.SYSTEM -> isSystemInDarkTheme()
        }
    val cardCount = if (supportsDynamic) 4 else 3
    var cardIndex = 0

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SettingsSegmentedCard(index = cardIndex++, count = cardCount) {
            Text(
                text = stringResource(R.string.settings_item_theme),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(modifier = Modifier.height(10.dp))
            ExpressiveChoiceRow(
                options =
                    listOf(
                        stringResource(R.string.theme_system),
                        stringResource(R.string.theme_light),
                        stringResource(R.string.theme_dark),
                    ),
                selectedIndex = ThemePreference.entries.indexOf(state.themePreference),
                onSelect = { callbacks.onThemePreferenceChange(ThemePreference.entries[it]) },
                modifier = Modifier.fillMaxWidth().testTag("onboarding_theme_mode"),
            )
        }

        if (supportsDynamic) {
            SettingsSegmentedSwitchItem(
                title = stringResource(R.string.settings_item_use_dynamic_colors),
                subtitle = stringResource(R.string.settings_desc_use_dynamic_colors),
                checked = state.useDynamicColors,
                onCheckedChange = callbacks.onUseDynamicColorsChange,
                index = cardIndex++,
                count = cardCount,
            )
        }

        SettingsSegmentedCard(index = cardIndex++, count = cardCount) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_item_theme_preset),
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (state.themePreset == ThemePreset.CUSTOM && !dynamicActive) {
                    Text(
                        text = stringResource(R.string.onboarding_preset_custom_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (dynamicActive) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.settings_desc_theme_preset_dynamic),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            val builtinPresets = remember { ThemeRegistry.filter { it.preset != ThemePreset.CUSTOM } }
            LazyRow(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .alpha(if (dynamicActive) 0.5f else 1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(end = 4.dp),
            ) {
                items(builtinPresets, key = { it.preset.name }) { definition ->
                    val preset = definition.preset
                    val selected = state.themePreset == preset && !dynamicActive
                    val scheme = remember(preset, darkPreview) { resolveColorScheme(preset, darkPreview) }
                    ThemePresetSwatchCard(
                        label = preset.label(),
                        surfaceColor = scheme.surface,
                        primaryColor = scheme.primary,
                        secondaryColor = scheme.secondaryContainer,
                        selected = selected,
                        enabled = !dynamicActive,
                        onSelect = { callbacks.onThemePresetChange(preset) },
                    )
                }
            }
        }

        SettingsSegmentedCard(index = cardIndex, count = cardCount) {
            Text(
                text = stringResource(R.string.settings_chat_bubble_style),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(modifier = Modifier.height(10.dp))
            ExpressiveChoiceRow(
                options = ChatBubbleStyle.entries.map { it.label() },
                selectedIndex = ChatBubbleStyle.entries.indexOf(state.bubbleStyle),
                onSelect = { callbacks.onBubbleStyleChange(ChatBubbleStyle.entries[it]) },
                modifier = Modifier.fillMaxWidth().testTag("onboarding_bubble_style"),
            )
        }
    }
}

@Composable
private fun ThemePresetSwatchCard(
    label: String,
    surfaceColor: androidx.compose.ui.graphics.Color,
    primaryColor: androidx.compose.ui.graphics.Color,
    secondaryColor: androidx.compose.ui.graphics.Color,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color =
            if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        border =
            BorderStroke(
                width = if (selected) 2.dp else 1.dp,
                color =
                    if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
            ),
        modifier =
            Modifier
                .widthIn(min = 84.dp)
                .heightIn(min = 64.dp)
                .clip(RoundedCornerShape(14.dp))
                .selectable(
                    selected = selected,
                    enabled = enabled,
                    role = Role.RadioButton,
                    onClick = onSelect,
                ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(surfaceColor),
                )
                Box(
                    modifier =
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(primaryColor),
                )
                Box(
                    modifier =
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(secondaryColor),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ChatFeelStageControls(
    state: SettingsOnboardingUiState,
    callbacks: SettingsOnboardingCallbacks,
) {
    val fontScaleOptions = CHAT_FONT_SCALE_PRESETS
    val currentScaleIndex = chatFontScaleIndex(state.chatFontScale)
    val scaleLabel =
        when (currentScaleIndex) {
            0 -> stringResource(R.string.settings_font_scale_small)
            1 -> stringResource(R.string.settings_font_scale_default)
            2 -> stringResource(R.string.settings_font_scale_large)
            3 -> stringResource(R.string.settings_font_scale_xlarge)
            else -> stringResource(R.string.settings_font_scale_huge)
        }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SettingsSegmentedCard(index = 0, count = 8) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_item_chat_font_size),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = scaleLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            val sliderState =
                rememberControlledSliderState(
                    value = currentScaleIndex.toFloat(),
                    valueRange = 0f..(fontScaleOptions.size - 1).toFloat(),
                    steps = fontScaleOptions.size - 2,
                )
            Slider(
                state = sliderState,
                onValueChange = { callbacks.onChatFontScaleChange(fontScaleOptions[it.roundToInt()]) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "0.85×",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "1.0×",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "1.5×",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_item_welcome_orb),
            subtitle = stringResource(R.string.settings_desc_welcome_orb),
            checked = state.welcomeOrbEnabled,
            onCheckedChange = callbacks.onWelcomeOrbEnabledChange,
            index = 1,
            count = 8,
        )

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_item_activity_orb),
            subtitle = stringResource(R.string.settings_desc_activity_orb),
            checked = state.activityOrb,
            onCheckedChange = callbacks.onActivityOrbChange,
            index = 2,
            count = 8,
        )

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_item_message_stats),
            subtitle = stringResource(R.string.settings_desc_message_stats),
            checked = state.messageStatsEnabled,
            onCheckedChange = callbacks.onMessageStatsEnabledChange,
            index = 3,
            count = 8,
        )

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_item_group_consecutive_tools),
            subtitle = stringResource(R.string.settings_desc_group_consecutive_tools),
            checked = state.groupConsecutiveTools,
            onCheckedChange = callbacks.onGroupConsecutiveToolsChange,
            index = 4,
            count = 8,
        )

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_item_typing_effect),
            subtitle = stringResource(R.string.settings_desc_typing_effect),
            checked = state.typingEffectEnabled,
            onCheckedChange = callbacks.onTypingEffectEnabledChange,
            index = 5,
            count = 8,
        )

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_item_auto_scroll),
            subtitle = stringResource(R.string.settings_desc_auto_scroll),
            checked = state.autoScrollEnabled,
            onCheckedChange = callbacks.onAutoScrollEnabledChange,
            index = 6,
            count = 8,
        )

        SettingsSegmentedCard(index = 7, count = 8) {
            Text(
                text = stringResource(R.string.chat_busy_mode_title),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = state.busySendMode.label(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BusySendMode.entries.forEach { mode ->
                    val selected = state.busySendMode == mode
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color =
                            if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                        border =
                            BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color =
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                            ),
                        modifier =
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { callbacks.onBusySendModeChange(mode) },
                                ),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = mode.shortOnboardingLabel(),
                                style = MaterialTheme.typography.labelLarge,
                                color =
                                    if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BusySendMode.shortOnboardingLabel(): String =
    stringResource(
        when (this) {
            BusySendMode.CORRECT -> R.string.onboarding_busy_short_correct
            BusySendMode.QUEUE -> R.string.onboarding_busy_short_queue
            BusySendMode.GUIDE -> R.string.onboarding_busy_short_guide
            BusySendMode.INTERRUPT -> R.string.onboarding_busy_short_interrupt
        },
    )

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NavigationAlertsStageControls(
    state: SettingsOnboardingUiState,
    callbacks: SettingsOnboardingCallbacks,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SettingsSegmentedCard(index = 0, count = 4) {
            Text(
                text = stringResource(R.string.settings_default_start_screen_title),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.settings_default_start_screen_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))
            ExpressiveChoiceRow(
                options =
                    listOf(
                        stringResource(R.string.settings_default_start_screen_chat),
                        stringResource(R.string.settings_default_start_screen_history),
                    ),
                selectedIndex = DefaultStartScreen.entries.indexOf(state.defaultStartScreen),
                onSelect = { callbacks.onDefaultStartScreenChange(DefaultStartScreen.entries[it]) },
                modifier = Modifier.fillMaxWidth().testTag("onboarding_start_screen"),
            )
        }

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_item_restore_session),
            subtitle = stringResource(R.string.settings_desc_restore_session),
            checked = state.restoreLastSession,
            onCheckedChange = callbacks.onRestoreLastSessionChange,
            index = 1,
            count = 4,
        )

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_notify_session_completions_title),
            subtitle = stringResource(R.string.settings_notify_session_completions_desc),
            checked = state.notifySessionCompletions,
            onCheckedChange = callbacks.onNotifySessionCompletionsChange,
            index = 2,
            count = 4,
        )

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_keep_connected_in_background_title),
            subtitle = stringResource(R.string.settings_keep_connected_in_background_desc),
            checked = state.keepConnectedInBackground,
            onCheckedChange = callbacks.onKeepConnectedInBackgroundChange,
            index = 3,
            count = 4,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExtrasStageControls(
    state: SettingsOnboardingUiState,
    callbacks: SettingsOnboardingCallbacks,
) {
    val showIcons = state.launcherIconAvailable
    val cardCount = if (showIcons) 5 else 4
    var cardIndex = 0

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SettingsSegmentedCard(index = cardIndex++, count = cardCount) {
            Text(
                text = stringResource(R.string.settings_item_language),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(modifier = Modifier.height(8.dp))
            AppLanguageMenu(
                appLanguage = state.appLanguage,
                onAppLanguageChange = callbacks.onAppLanguageChange,
                modifier = Modifier.fillMaxWidth(),
            ) { openMenu ->
                OutlinedButton(
                    onClick = openMenu,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(languageLabel(state.appLanguage))
                }
            }
        }

        if (showIcons) {
            SettingsSegmentedCard(index = cardIndex++, count = cardCount) {
                Text(
                    text = stringResource(R.string.settings_launcher_icon_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(modifier = Modifier.height(10.dp))
                val selectedIcon = state.selectedLauncherIcon ?: state.activeLauncherIcon ?: LauncherIcon.Default
                Row(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LauncherIcon.entries.forEach { icon ->
                        OnboardingLauncherIconTile(
                            icon = icon,
                            selected = selectedIcon == icon,
                            onSelect = { callbacks.onLauncherIconSelect(icon) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (state.selectedLauncherIcon != null && state.selectedLauncherIcon != state.activeLauncherIcon) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.onboarding_launcher_icon_pending_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        SettingsSegmentedCard(index = cardIndex++, count = cardCount) {
            Text(
                text = stringResource(R.string.settings_voice_input_title),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text =
                    stringResource(
                        when (state.voiceInputMode) {
                            VoiceInputMode.GATEWAY -> R.string.settings_voice_input_desc_gateway
                            VoiceInputMode.ON_DEVICE -> R.string.settings_voice_input_desc_on_device
                        },
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))
            ExpressiveChoiceRow(
                options =
                    listOf(
                        stringResource(R.string.settings_voice_input_gateway),
                        stringResource(R.string.settings_voice_input_on_device),
                    ),
                selectedIndex = VoiceInputMode.entries.indexOf(state.voiceInputMode),
                onSelect = { callbacks.onVoiceInputModeChange(VoiceInputMode.entries[it]) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SettingsSegmentedCard(index = cardIndex++, count = cardCount) {
            Text(
                text = stringResource(R.string.settings_tts_mode_title),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text =
                    stringResource(
                        when (state.ttsMode) {
                            TtsMode.GATEWAY -> R.string.settings_tts_mode_desc_gateway
                            TtsMode.ON_DEVICE -> R.string.settings_tts_mode_desc_on_device
                        },
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))
            ExpressiveChoiceRow(
                options =
                    listOf(
                        stringResource(R.string.settings_tts_mode_gateway),
                        stringResource(R.string.settings_tts_mode_on_device),
                    ),
                selectedIndex = TtsMode.entries.indexOf(state.ttsMode),
                onSelect = { callbacks.onTtsModeChange(TtsMode.entries[it]) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SettingsSegmentedSwitchItem(
            title = stringResource(R.string.settings_auto_speak_title),
            subtitle = stringResource(R.string.settings_auto_speak_desc),
            checked = state.autoSpeakReplies,
            onCheckedChange = callbacks.onAutoSpeakRepliesChange,
            index = cardIndex,
            count = cardCount,
        )
    }
}

@Composable
private fun OnboardingLauncherIconTile(
    icon: LauncherIcon,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val image =
        remember(resources, configuration, icon) {
            runCatching {
                resources.getDrawable(icon.image, null).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
        }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color =
            if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        border =
            BorderStroke(
                width = if (selected) 2.dp else 1.dp,
                color =
                    if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
            ),
        modifier =
            modifier
                .heightIn(min = 76.dp)
                .clip(RoundedCornerShape(14.dp))
                .selectable(
                    selected = selected,
                    role = Role.RadioButton,
                    onClick = onSelect,
                ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Spacer(modifier = Modifier.size(38.dp))
            }
            Text(
                text = stringResource(icon.label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
