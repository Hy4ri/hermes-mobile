package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.text.BidiFormatter
import androidx.core.text.TextDirectionHeuristicsCompat
import com.m57.hermescontrol.R
import com.m57.hermescontrol.supporter.LocalSupporterPackEntitled
import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.CustomThemeOptions
import com.m57.hermescontrol.theme.DEFAULT_CUSTOM_ACCENT_RGB
import com.m57.hermescontrol.theme.ThemePreset
import com.m57.hermescontrol.theme.accentColor
import com.m57.hermescontrol.theme.accentHex
import com.m57.hermescontrol.theme.isAccentRgb

internal val accentSwatches =
    listOf(
        R.string.settings_custom_accent_violet to DEFAULT_CUSTOM_ACCENT_RGB,
        R.string.settings_custom_accent_blue to 0x2868BC,
        R.string.settings_custom_accent_teal to 0x008477,
        R.string.settings_custom_accent_amber to 0xCA7900,
        R.string.settings_custom_accent_rose to 0xB94767,
    )

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CustomThemeSection(
    preset: ThemePreset,
    saved: CustomThemeOptions,
    usesDynamicColors: Boolean,
    onThemeChange: (CustomThemeOptions) -> Unit,
) {
    if (!LocalSupporterPackEntitled.current) return
    val rgb = saved.accentRgb?.takeIf(::isAccentRgb)
    val backgroundRgb = saved.backgroundRgb?.takeIf(::isAccentRgb)
    val bidi = BidiFormatter.getInstance(LocalLayoutDirection.current == LayoutDirection.Rtl)
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val summary =
        when {
            usesDynamicColors -> {
                stringResource(R.string.settings_item_use_dynamic_colors)
            }

            rgb == null -> {
                stringResource(R.string.settings_custom_accent_preset)
            }

            else -> {
                val name = accentSwatches.firstOrNull { (_, swatch) -> swatch == rgb }?.first
                if (name == null) {
                    bidi.unicodeWrap(accentHex(rgb), TextDirectionHeuristicsCompat.LTR)
                } else {
                    stringResource(name)
                }
            }
        }

    Column {
        SettingsGroupHeader(title = stringResource(R.string.settings_custom_theme_group))
        ListItem(
            onClick = { pickerOpen = true },
            modifier = Modifier.fillMaxWidth(),
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
            colors = ListItemDefaults.segmentedColors(),
            content = { Text(stringResource(R.string.settings_custom_theme_title)) },
            supportingContent = {
                val label = stringResource(R.string.settings_custom_theme_summary, summary, saved.bubbleStyle.label())
                if (backgroundRgb == null || usesDynamicColors) {
                    Text(label)
                } else {
                    val backgroundHex =
                        bidi.unicodeWrap(
                            accentHex(backgroundRgb),
                            TextDirectionHeuristicsCompat.LTR,
                        )
                    Text(stringResource(R.string.settings_custom_theme_background_summary, label, backgroundHex))
                }
            },
            leadingContent = {
                if (rgb != null && !usesDynamicColors) {
                    Surface(
                        modifier = Modifier.size(24.dp),
                        shape = CircleShape,
                        color = accentColor(rgb),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        content = {},
                    )
                } else {
                    Icon(Icons.Default.Palette, contentDescription = null)
                }
            },
        )
    }

    if (pickerOpen) {
        CustomThemePickerDialog(
            preset = preset,
            saved = saved.copy(accentRgb = rgb, backgroundRgb = backgroundRgb),
            usesDynamicColors = usesDynamicColors,
            onDismiss = { pickerOpen = false },
            onApply = {
                onThemeChange(it)
                pickerOpen = false
            },
        )
    }
}

@Composable
internal fun ChatBubbleStyle.label(): String =
    stringResource(
        when (this) {
            ChatBubbleStyle.SOLID -> R.string.settings_chat_bubble_solid
            ChatBubbleStyle.SOFT -> R.string.settings_chat_bubble_soft
            ChatBubbleStyle.NEUTRAL -> R.string.settings_chat_bubble_neutral
        },
    )
