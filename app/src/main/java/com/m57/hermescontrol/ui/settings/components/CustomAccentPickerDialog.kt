package com.m57.hermescontrol.ui.settings.components

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.theme.AccentHsv
import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.CustomThemeOptions
import com.m57.hermescontrol.theme.DEFAULT_CUSTOM_ACCENT_RGB
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.ThemePreset
import com.m57.hermescontrol.theme.UserMessageBubbleShape
import com.m57.hermescontrol.theme.accentColor
import com.m57.hermescontrol.theme.accentHex
import com.m57.hermescontrol.theme.accentHsv
import com.m57.hermescontrol.theme.accentOnColor
import com.m57.hermescontrol.theme.parseAccentHex
import com.m57.hermescontrol.theme.resolveColorScheme
import com.m57.hermescontrol.theme.resolveCustomAccent
import com.m57.hermescontrol.theme.resolveDynamicColorScheme
import com.m57.hermescontrol.theme.userBubbleColors
import com.m57.hermescontrol.ui.common.ExpressiveChoiceRow
import com.m57.hermescontrol.ui.common.rememberControlledSliderState
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
internal fun CustomThemePickerDialog(
    preset: ThemePreset,
    saved: CustomThemeOptions,
    usesDynamicColors: Boolean,
    onDismiss: () -> Unit,
    onApply: (CustomThemeOptions) -> Unit,
) {
    val initialRgb = saved.accentRgb ?: DEFAULT_CUSTOM_ACCENT_RGB
    val initial = remember(initialRgb) { accentHsv(initialRgb) }
    var hue by rememberSaveable(initialRgb) { mutableFloatStateOf(initial.hue) }
    var saturation by rememberSaveable(initialRgb) { mutableFloatStateOf(initial.saturation) }
    var brightness by rememberSaveable(initialRgb) { mutableFloatStateOf(initial.value) }
    var hex by rememberSaveable(saved.accentRgb) { mutableStateOf(saved.accentRgb?.let(::accentHex)) }
    var bubbleStyle by rememberSaveable(saved.bubbleStyle) { mutableStateOf(saved.bubbleStyle) }
    var showControls by rememberSaveable { mutableStateOf(false) }
    val hsv = AccentHsv(hue, saturation, brightness)
    val parsed = hex?.let(::parseAccentHex)
    val draftRgb = if (usesDynamicColors && hex != null) saved.accentRgb else parsed
    val previewRgb = if (usesDynamicColors || hex == null) null else parsed ?: hsv.toRgb()
    val draft = CustomThemeOptions(draftRgb, bubbleStyle)
    val canApply = (usesDynamicColors || hex == null || parsed != null) && draft != saved
    val spacing = LocalSpacing.current

    fun updateHsv(value: AccentHsv) {
        hue = value.hue
        saturation = value.saturation
        brightness = value.value
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_custom_theme_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text(
                        stringResource(R.string.settings_custom_accent_picker),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (usesDynamicColors) {
                        Text(stringResource(R.string.settings_custom_accent_material_you))
                    } else {
                        AccentSwatchPicker(checkedRgb = parsed) {
                            updateHsv(accentHsv(it))
                            hex = accentHex(it)
                        }
                        TextButton(onClick = {
                            if (showControls && hex != null && parsed == null) hex = accentHex(hsv.toRgb())
                            showControls = !showControls
                        }) {
                            Text(
                                stringResource(
                                    if (showControls) {
                                        R.string.settings_custom_accent_hide_controls
                                    } else {
                                        R.string.settings_custom_accent_open_picker
                                    },
                                ),
                            )
                        }
                        if (showControls) {
                            CustomColorControls(
                                hsv = hsv,
                                hex = hex,
                                onHsvChange = {
                                    updateHsv(it)
                                    hex = accentHex(it.toRgb())
                                },
                                onHexChange = {
                                    hex = it
                                    parseAccentHex(it)?.let { rgb -> updateHsv(accentHsv(rgb)) }
                                },
                            )
                        }
                    }
                    if (hex != null) {
                        TextButton(onClick = {
                            hex = null
                            showControls = false
                        }) {
                            Text(stringResource(R.string.settings_custom_accent_reset))
                        }
                    }
                }
                BubbleStylePicker(selected = bubbleStyle, onSelect = { bubbleStyle = it })
                CustomThemePreviews(preset, previewRgb, usesDynamicColors, bubbleStyle)
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(draft) }, enabled = canApply) {
                Text(stringResource(R.string.settings_custom_theme_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun BubbleStylePicker(
    selected: ChatBubbleStyle,
    onSelect: (ChatBubbleStyle) -> Unit,
) {
    val spacing = LocalSpacing.current
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(stringResource(R.string.settings_chat_bubble_style), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.settings_chat_bubble_description), style = MaterialTheme.typography.bodySmall)
        ExpressiveChoiceRow(
            options = ChatBubbleStyle.entries.map { it.label() },
            selectedIndex = selected.ordinal,
            onSelect = { onSelect(ChatBubbleStyle.entries[it]) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AccentSwatchPicker(
    checkedRgb: Int?,
    onSelect: (Int) -> Unit,
) {
    FlowRow(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        accentSwatches.forEach { (name, rgb) ->
            val label = stringResource(name)
            val checked = checkedRgb == rgb
            val fill = accentColor(rgb)
            val outline = MaterialTheme.colorScheme.outline
            Box(
                modifier =
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .selectable(selected = checked, role = Role.RadioButton, onClick = { onSelect(rgb) })
                        .semantics { contentDescription = label },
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
                        if (checked) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = accentOnColor(fill))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomThemePreviews(
    preset: ThemePreset,
    rgb: Int?,
    usesDynamicColors: Boolean,
    bubbleStyle: ChatBubbleStyle,
) {
    val light = remember(preset, rgb) { rgb?.let { resolveCustomAccent(preset, false, it) } }
    val dark = remember(preset, rgb) { rgb?.let { resolveCustomAccent(preset, true, it) } }
    val lightAdjusted = light?.primaryAdjusted == true
    val darkAdjusted = dark?.primaryAdjusted == true
    val warning =
        when {
            // Swatches are ready-to-use color families, not requests for an exact tone.
            accentSwatches.any { (_, swatchRgb) -> swatchRgb == rgb } -> null

            lightAdjusted && darkAdjusted -> R.string.settings_custom_accent_contrast_both

            lightAdjusted -> R.string.settings_custom_accent_contrast_light

            darkAdjusted -> R.string.settings_custom_accent_contrast_dark

            else -> null
        }
    val spacing = LocalSpacing.current
    if (warning != null) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = LocalHermesStatusColors.current.warning,
            )
            Text(
                text = stringResource(warning),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    val context = LocalContext.current
    val lightScheme: ColorScheme
    val darkScheme: ColorScheme
    if (usesDynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        lightScheme = resolveDynamicColorScheme(context, darkTheme = false)
        darkScheme = resolveDynamicColorScheme(context, darkTheme = true)
    } else {
        lightScheme = light?.scheme ?: resolveColorScheme(preset, false)
        darkScheme = dark?.scheme ?: resolveColorScheme(preset, true)
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        if (maxWidth < 240.dp || LocalDensity.current.fontScale >= 1.5f) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                ThemeSample(
                    lightScheme,
                    R.string.settings_custom_accent_preview_light,
                    bubbleStyle,
                    Modifier.fillMaxWidth(),
                )
                ThemeSample(
                    darkScheme,
                    R.string.settings_custom_accent_preview_dark,
                    bubbleStyle,
                    Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                ThemeSample(
                    lightScheme,
                    R.string.settings_custom_accent_preview_light,
                    bubbleStyle,
                    Modifier.weight(1f),
                )
                ThemeSample(darkScheme, R.string.settings_custom_accent_preview_dark, bubbleStyle, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ThemeSample(
    scheme: ColorScheme,
    label: Int,
    bubbleStyle: ChatBubbleStyle,
    modifier: Modifier,
) {
    val spacing = LocalSpacing.current
    val colors = userBubbleColors(scheme, bubbleStyle)
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = scheme.surface,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, scheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            Surface(
                modifier = Modifier.align(Alignment.End),
                shape = UserMessageBubbleShape,
                color = colors.container,
                contentColor = colors.content,
            ) {
                Text(
                    text = stringResource(R.string.settings_chat_bubble_sample),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.xs),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomColorControls(
    hsv: AccentHsv,
    hex: String?,
    onHsvChange: (AccentHsv) -> Unit,
    onHexChange: (String) -> Unit,
) {
    val spacing = LocalSpacing.current
    val hueLabel = stringResource(R.string.settings_custom_accent_hue)
    val saturationLabel = stringResource(R.string.settings_custom_accent_saturation)
    val brightnessLabel = stringResource(R.string.settings_custom_accent_brightness)
    val hexInvalid = hex != null && parseAccentHex(hex) == null
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Column {
            Text(hueLabel, style = MaterialTheme.typography.labelLarge)
            Slider(
                state = rememberControlledSliderState(hsv.hue, 0f..360f),
                onValueChange = { onHsvChange(hsv.copy(hue = it)) },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = hueLabel },
                track = { HueTrack() },
            )
            Text(saturationLabel, style = MaterialTheme.typography.labelLarge)
            Slider(
                state = rememberControlledSliderState(hsv.saturation),
                onValueChange = { onHsvChange(hsv.copy(saturation = it)) },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = saturationLabel },
            )
            Text(brightnessLabel, style = MaterialTheme.typography.labelLarge)
            Slider(
                state = rememberControlledSliderState(hsv.value),
                onValueChange = { onHsvChange(hsv.copy(value = it)) },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = brightnessLabel },
            )
        }
        OutlinedTextField(
            value = hex.orEmpty(),
            onValueChange = onHexChange,
            placeholder = { Text(accentHex(hsv.toRgb())) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.settings_custom_accent_hex)) },
            supportingText =
                if (hexInvalid) {
                    { Text(stringResource(R.string.settings_custom_accent_invalid)) }
                } else {
                    null
                },
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
            singleLine = true,
            isError = hexInvalid,
        )
    }
}

private val hueSpectrum = (0..360 step 60).map { Color.hsv(it.toFloat(), 1f, 1f) }

@Composable
private fun HueTrack() {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val brush = remember(rtl) { Brush.horizontalGradient(if (rtl) hueSpectrum.asReversed() else hueSpectrum) }
    Box(Modifier.fillMaxWidth().height(8.dp).background(brush, CircleShape))
}
