package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.text.BidiFormatter
import androidx.core.text.TextDirectionHeuristicsCompat
import com.m57.hermescontrol.R
import com.m57.hermescontrol.supporter.LocalSupporterPackEntitled
import com.m57.hermescontrol.theme.DEFAULT_CUSTOM_ACCENT_RGB
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.ThemePreset
import com.m57.hermescontrol.theme.accentColor
import com.m57.hermescontrol.theme.accentHex
import com.m57.hermescontrol.theme.accentOnColor
import com.m57.hermescontrol.theme.customAccentScheme
import com.m57.hermescontrol.theme.isAccentRgb
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

@Composable
internal fun CustomAccentSection(
    preset: ThemePreset,
    savedRgb: Int?,
    usesDynamicColors: Boolean,
    onAccentChange: (Int?) -> Unit,
) {
    if (!LocalSupporterPackEntitled.current) return
    val saved = savedRgb?.takeIf(::isAccentRgb)
    var seed by rememberSaveable(saved) { mutableStateOf(saved ?: DEFAULT_CUSTOM_ACCENT_RGB) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val spacing = LocalSpacing.current

    if (pickerOpen) {
        CustomAccentPickerDialog(
            initialRgb = seed,
            onDismiss = { pickerOpen = false },
            onPick = {
                seed = it
                pickerOpen = false
            },
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsGroupHeader(title = stringResource(R.string.settings_custom_accent_title))
        SettingsSegmentedCard(index = 0, count = 1) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                Text(
                    text = stringResource(R.string.settings_custom_accent_description),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (saved != null) {
                    val hex =
                        BidiFormatter.getInstance().unicodeWrap(
                            accentHex(saved),
                            TextDirectionHeuristicsCompat.LTR,
                        )
                    Text(
                        text = stringResource(R.string.settings_custom_accent_saved, hex),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (usesDynamicColors) {
                    Text(
                        text = stringResource(R.string.settings_custom_accent_material_you),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                AccentSwatchPicker(checkedRgb = seed, onSelect = { seed = it }, onCustom = { pickerOpen = true })
                val light = remember(preset, seed) { customAccentScheme(preset, false, seed) }
                val dark = remember(preset, seed) { customAccentScheme(preset, true, seed) }
                AccentSample(light, stringResource(R.string.settings_custom_accent_preview_light))
                AccentSample(dark, stringResource(R.string.settings_custom_accent_preview_dark))
                Button(
                    onClick = { onAccentChange(seed) },
                    enabled = seed != saved && !usesDynamicColors,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.settings_custom_accent_apply))
                }
                if (savedRgb != null) {
                    OutlinedButton(
                        onClick = { onAccentChange(null) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.settings_custom_accent_reset))
                    }
                }
            }
        }
    }
}

private val accentSwatches =
    listOf(
        R.string.settings_custom_accent_violet to DEFAULT_CUSTOM_ACCENT_RGB,
        R.string.settings_custom_accent_blue to 0x2868BC,
        R.string.settings_custom_accent_teal to 0x008477,
        R.string.settings_custom_accent_amber to 0xCA7900,
        R.string.settings_custom_accent_rose to 0xB94767,
    )

@Composable
private fun AccentSwatchPicker(
    checkedRgb: Int,
    onSelect: (Int) -> Unit,
    onCustom: () -> Unit,
) {
    val isCustom = accentSwatches.none { (_, rgb) -> rgb == checkedRgb }
    Column {
        Text(
            text = stringResource(R.string.settings_custom_accent_picker),
            style = MaterialTheme.typography.labelLarge,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                maxItemsInEachRow = if (maxWidth < 300.dp) 3 else 6,
            ) {
                accentSwatches.forEach { (name, rgb) ->
                    val label = stringResource(name)
                    val checked = checkedRgb == rgb
                    SwatchCell(
                        fill = accentColor(rgb),
                        checked = checked,
                        icon = if (checked) Icons.Default.Check else null,
                        modifier =
                            Modifier
                                .selectable(selected = checked, role = Role.RadioButton, onClick = { onSelect(rgb) })
                                .semantics { contentDescription = label },
                    )
                }
                val customLabel = stringResource(R.string.settings_custom_accent_open_picker)
                SwatchCell(
                    fill = if (isCustom) accentColor(checkedRgb) else MaterialTheme.colorScheme.surfaceContainerHighest,
                    checked = isCustom,
                    icon = Icons.Default.Palette,
                    modifier =
                        Modifier.clickable(role = Role.Button, onClick = onCustom).semantics {
                            contentDescription = customLabel
                            selected = isCustom
                        },
                )
            }
        }
    }
}

@Composable
private fun SwatchCell(
    fill: Color,
    checked: Boolean,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
) {
    val outline = MaterialTheme.colorScheme.outline
    Box(
        modifier = Modifier.size(48.dp).clip(CircleShape).then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier.size(44.dp).then(
                    if (checked) Modifier.border(2.dp, outline, CircleShape) else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(34.dp)
                        .background(fill, CircleShape)
                        .border(1.dp, outline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = accentOnColor(fill), modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun AccentSample(
    scheme: ColorScheme,
    label: String,
) {
    val spacing = LocalSpacing.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = scheme.surface,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, scheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            Surface(
                shape = MaterialTheme.shapes.small,
                color = scheme.primary,
                contentColor = scheme.onPrimary,
            ) {
                Text(
                    text = stringResource(R.string.settings_custom_accent_sample),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
                )
            }
        }
    }
}
