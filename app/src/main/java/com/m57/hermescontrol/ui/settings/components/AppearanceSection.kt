package com.m57.hermescontrol.ui.settings.components

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.theme.CHAT_FONT_SCALE_PRESETS
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset
import com.m57.hermescontrol.theme.ThemeRegistry
import com.m57.hermescontrol.theme.chatFontScaleIndex
import com.m57.hermescontrol.ui.chat.label
import com.m57.hermescontrol.ui.common.ExpressiveChoiceRow
import com.m57.hermescontrol.ui.common.rememberControlledSliderState
import com.m57.hermescontrol.ui.settings.SectionCard
import kotlin.math.roundToInt
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveSwitch as Switch

@Composable
internal fun AppearanceSection(
    themePreference: ThemePreference,
    onThemeChange: (ThemePreference) -> Unit,
    useDynamicColors: Boolean,
    onUseDynamicColorsChange: (Boolean) -> Unit,
    themePreset: ThemePreset,
    onThemePresetChange: (ThemePreset) -> Unit,
) {
    val dynamicAvailable = useDynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    SectionCard {
        Text(
            text = stringResource(R.string.settings_item_theme),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        ExpressiveChoiceRow(
            options =
                listOf(
                    stringResource(R.string.theme_system),
                    stringResource(R.string.theme_light),
                    stringResource(R.string.theme_dark),
                ),
            selectedIndex = ThemePreference.entries.indexOf(themePreference),
            onSelect = { onThemeChange(ThemePreference.entries[it]) },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_item_use_dynamic_colors),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_desc_use_dynamic_colors),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = useDynamicColors,
                onCheckedChange = onUseDynamicColorsChange,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.settings_item_theme_preset),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (dynamicAvailable) {
            Text(
                text = stringResource(R.string.settings_desc_theme_preset_dynamic),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        var presetsExpanded by remember { mutableStateOf(false) }
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { presetsExpanded = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(themePreset.label())
            }
            DropdownMenu(
                expanded = presetsExpanded,
                onDismissRequest = { presetsExpanded = false },
                modifier = Modifier.fillMaxWidth(0.85f),
            ) {
                ThemeRegistry.forEach { (preset, _) ->
                    DropdownMenuItem(
                        text = { Text(preset.label()) },
                        onClick = {
                            onThemePresetChange(preset)
                            presetsExpanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemePreset.label(): String =
    stringResource(
        when (this) {
            ThemePreset.DEFAULT -> R.string.theme_preset_default
            ThemePreset.MONOCHROME -> R.string.theme_preset_monochrome
            ThemePreset.GRUVBOX -> R.string.theme_preset_gruvbox
            ThemePreset.CATPPUCCIN -> R.string.theme_preset_catppuccin
            ThemePreset.AMOLED -> R.string.theme_preset_amoled
            ThemePreset.NORD -> R.string.theme_preset_nord
            ThemePreset.GARNET -> R.string.theme_preset_garnet
        },
    )

@Composable
internal fun ChatSection(
    typingEffectEnabled: Boolean,
    onTypingEffectEnabledChange: (Boolean) -> Unit,
    typingEffectDelayMs: Int,
    onTypingEffectDelayMsChange: (Int) -> Unit,
    chatFontScale: Float = 1.0f,
    onChatFontScaleChange: (Float) -> Unit = {},
    chatPinchZoomEnabled: Boolean = false,
    onChatPinchZoomEnabledChange: (Boolean) -> Unit = {},
    messageStatsEnabled: Boolean = false,
    onMessageStatsEnabledChange: (Boolean) -> Unit = {},
    showUserMessageTokens: Boolean = true,
    onUserMessageTokensChange: (Boolean) -> Unit = {},
    showAssistantMessageTokens: Boolean = true,
    onAssistantMessageTokensChange: (Boolean) -> Unit = {},
    showTokensPerSecond: Boolean = true,
    onTokensPerSecondChange: (Boolean) -> Unit = {},
    showModelProvider: Boolean = false,
    onShowModelProviderChange: (Boolean) -> Unit = {},
    groupConsecutiveTools: Boolean = false,
    onGroupConsecutiveToolsChange: (Boolean) -> Unit = {},
    busySendMode: BusySendMode = BusySendMode.CORRECT,
    onBusySendModeChange: (BusySendMode) -> Unit = {},
) {
    // Shared with the pinch gesture so both controls always agree on the size.
    val fontScaleOptions = CHAT_FONT_SCALE_PRESETS
    val currentIndex = chatFontScaleIndex(chatFontScale)

    SectionCard {
        var busyModeExpanded by remember { mutableStateOf(false) }
        Text(
            text = stringResource(R.string.chat_busy_mode_title),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = stringResource(R.string.chat_busy_mode_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box {
            OutlinedButton(onClick = { busyModeExpanded = true }, modifier = Modifier.testTag("busy_send_default")) {
                Text(busySendMode.label())
            }
            DropdownMenu(expanded = busyModeExpanded, onDismissRequest = { busyModeExpanded = false }) {
                BusySendMode.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = { Text(mode.label()) },
                        onClick = {
                            onBusySendModeChange(mode)
                            busyModeExpanded = false
                        },
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.chat_busy_interrupt_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_item_chat_font_size),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_desc_chat_font_size),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            val scaleLabel =
                when (currentIndex) {
                    0 -> stringResource(R.string.settings_font_scale_small)
                    1 -> stringResource(R.string.settings_font_scale_default)
                    2 -> stringResource(R.string.settings_font_scale_large)
                    3 -> stringResource(R.string.settings_font_scale_xlarge)
                    else -> stringResource(R.string.settings_font_scale_huge)
                }
            Text(
                text = scaleLabel,
                style =
                    MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    ),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        val fontScaleSliderState =
            rememberControlledSliderState(
                value = currentIndex.toFloat(),
                valueRange = 0f..(fontScaleOptions.size - 1).toFloat(),
                steps = fontScaleOptions.size - 2,
            )
        Slider(
            state = fontScaleSliderState,
            onValueChange = { onChatFontScaleChange(fontScaleOptions[it.roundToInt()]) },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "0.85×",
                style =
                    MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
            )
            Text(
                text = "1.0×",
                style =
                    MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
            )
            Text(
                text = "1.5×",
                style =
                    MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.settings_chat_preview_title),
            style =
                MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
        )

        Spacer(modifier = Modifier.height(8.dp))

        val currentDensity = LocalDensity.current
        val previewDensity =
            remember(currentDensity, chatFontScale) {
                Density(
                    density = currentDensity.density,
                    fontScale = currentDensity.fontScale * chatFontScale,
                )
            }

        CompositionLocalProvider(LocalDensity provides previewDensity) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // User bubble preview
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Surface(
                            shape =
                                RoundedCornerShape(
                                    topStart = 14.dp,
                                    topEnd = 14.dp,
                                    bottomStart = 14.dp,
                                    bottomEnd = 4.dp,
                                ),
                            color = MaterialTheme.colorScheme.primary,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_chat_preview_user),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }

                    // Assistant bubble preview
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        Surface(
                            shape =
                                RoundedCornerShape(
                                    topStart = 14.dp,
                                    topEnd = 14.dp,
                                    bottomStart = 4.dp,
                                    bottomEnd = 14.dp,
                                ),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_chat_preview_agent),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Text(
                    text = stringResource(R.string.settings_item_chat_pinch_zoom),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_desc_chat_pinch_zoom),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = chatPinchZoomEnabled,
                onCheckedChange = onChatPinchZoomEnabledChange,
                modifier = Modifier.testTag("settings_chat_pinch_zoom"),
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = stringResource(R.string.settings_item_message_stats),
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_desc_message_stats),
                modifier = Modifier.weight(1f),
                style =
                    MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
            )
            Switch(
                checked = messageStatsEnabled,
                onCheckedChange = onMessageStatsEnabledChange,
                modifier = Modifier.testTag("settings_message_stats"),
            )
        }
        MessageStatsOption(
            label = stringResource(R.string.settings_item_user_message_tokens),
            checked = showUserMessageTokens,
            enabled = messageStatsEnabled,
            onCheckedChange = onUserMessageTokensChange,
            testTag = "settings_user_message_tokens",
        )
        MessageStatsOption(
            label = stringResource(R.string.settings_item_assistant_message_tokens),
            checked = showAssistantMessageTokens,
            enabled = messageStatsEnabled,
            onCheckedChange = onAssistantMessageTokensChange,
            testTag = "settings_assistant_message_tokens",
        )
        MessageStatsOption(
            label = stringResource(R.string.settings_item_tokens_per_second),
            checked = showTokensPerSecond,
            enabled = messageStatsEnabled,
            onCheckedChange = onTokensPerSecondChange,
            testTag = "settings_tps",
        )

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Text(
                    text = stringResource(R.string.settings_item_show_model_provider),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_desc_show_model_provider),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = showModelProvider,
                onCheckedChange = onShowModelProviderChange,
                modifier = Modifier.testTag("settings_show_model_provider"),
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Text(
                    text = stringResource(R.string.settings_item_group_consecutive_tools),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_desc_group_consecutive_tools),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = groupConsecutiveTools,
                onCheckedChange = onGroupConsecutiveToolsChange,
                modifier = Modifier.testTag("settings_group_consecutive_tools"),
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = stringResource(R.string.settings_item_typing_effect),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_desc_typing_effect),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
            Switch(
                checked = typingEffectEnabled,
                onCheckedChange = onTypingEffectEnabledChange,
            )
        }

        // Delay slider — only visible when effect is enabled
        AnimatedVisibility(visible = typingEffectEnabled) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                Text(
                    text =
                        stringResource(
                            R.string.settings_item_typing_delay,
                            typingEffectDelayMs,
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                val typingDelaySliderState =
                    rememberControlledSliderState(
                        value = typingEffectDelayMs.toFloat(),
                        valueRange = 10f..100f,
                        steps = 8, // 10, 20, 30, 40, 50, 60, 70, 80, 90, 100
                    )
                Slider(
                    state = typingDelaySliderState,
                    onValueChange = { onTypingEffectDelayMsChange(it.toInt()) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.settings_delay_10ms),
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                    )
                    Text(
                        text = stringResource(R.string.settings_delay_100ms),
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageStatsOption(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style =
                MaterialTheme.typography.bodyMedium.copy(
                    color =
                        if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        },
                ),
        )
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}
