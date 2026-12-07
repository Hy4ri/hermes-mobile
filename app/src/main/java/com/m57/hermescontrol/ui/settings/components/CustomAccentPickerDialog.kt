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
import com.m57.hermescontrol.theme.DEFAULT_CUSTOM_BACKGROUND_RGB
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.ThemePreset
import com.m57.hermescontrol.theme.UserMessageBubbleShape
import com.m57.hermescontrol.theme.accentColor
import com.m57.hermescontrol.theme.accentHex
import com.m57.hermescontrol.theme.accentHsv
import com.m57.hermescontrol.theme.accentOnColor
import com.m57.hermescontrol.theme.parseAccentHex
import com.m57.hermescontrol.theme.resolveCustomThemePalette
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
    val accent = rememberThemeColorDraft(saved.accentRgb, DEFAULT_CUSTOM_ACCENT_RGB)
    val background = rememberThemeColorDraft(saved.backgroundRgb, DEFAULT_CUSTOM_BACKGROUND_RGB)
    var bubbleStyle by rememberSaveable(saved.bubbleStyle) { mutableStateOf(saved.bubbleStyle) }
    val draft =
        CustomThemeOptions(
            accentRgb = if (usesDynamicColors && accent.hex != null) saved.accentRgb else accent.parsed,
            bubbleStyle = bubbleStyle,
            backgroundRgb = if (usesDynamicColors && background.hex != null) saved.backgroundRgb else background.parsed,
        )
    val canApply = draft != saved && (usesDynamicColors || (accent.valid && background.valid))
    val spacing = LocalSpacing.current

    val preview = rememberThemePreview(preset, accent.previewRgb, background.previewRgb, usesDynamicColors)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_custom_theme_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                // Fixed above the scroll area so contrast feedback remains visible even
                // when both HEX editors are expanded or the keyboard is open.
                preview.accentWarning?.let { ContrastWarning(it) }
                preview.backgroundWarning?.let { ContrastWarning(it) }
                Column(
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(spacing.md),
                ) {
                    if (usesDynamicColors) {
                        Text(stringResource(R.string.settings_custom_colors_material_you))
                    }
                    ThemeColorEditor(
                        color = accent,
                        title = R.string.settings_custom_accent_picker,
                        openLabel = R.string.settings_custom_accent_open_picker,
                        resetLabel = R.string.settings_custom_accent_reset,
                        paused = usesDynamicColors,
                        swatches = true,
                    )
                    ThemeColorEditor(
                        color = background,
                        title = R.string.settings_custom_background_picker,
                        openLabel = R.string.settings_custom_background_open_picker,
                        resetLabel = R.string.settings_custom_background_reset,
                        paused = usesDynamicColors,
                        closeLabel = R.string.settings_custom_background_hide_controls,
                    )
                    BubbleStylePicker(selected = bubbleStyle, onSelect = { bubbleStyle = it })
                    ThemeSamplePair(preview.light, preview.dark, bubbleStyle)
                }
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

private class ThemeColorDraft(
    val hsv: AccentHsv,
    val hex: String?,
    val onHsvChange: (AccentHsv) -> Unit,
    val onHexChange: (String?) -> Unit,
) {
    val parsed = hex?.let(::parseAccentHex)
    val valid = hex == null || parsed != null
    val previewRgb = hex?.let { parsed ?: hsv.toRgb() }

    fun select(rgb: Int) = onHexChange(accentHex(rgb))
}

@Composable
private fun rememberThemeColorDraft(
    saved: Int?,
    fallback: Int,
): ThemeColorDraft {
    val initial = remember(saved, fallback) { accentHsv(saved ?: fallback) }
    var hue by rememberSaveable(saved) { mutableFloatStateOf(initial.hue) }
    var saturation by rememberSaveable(saved) { mutableFloatStateOf(initial.saturation) }
    var brightness by rememberSaveable(saved) { mutableFloatStateOf(initial.value) }
    var hex by rememberSaveable(saved) { mutableStateOf(saved?.let(::accentHex)) }

    fun update(value: AccentHsv) {
        hue = value.hue
        saturation = value.saturation
        brightness = value.value
    }

    return ThemeColorDraft(
        hsv = AccentHsv(hue, saturation, brightness),
        hex = hex,
        onHsvChange = {
            update(it)
            hex = accentHex(it.toRgb())
        },
        onHexChange = {
            hex = it
            it?.let(::parseAccentHex)?.let { rgb -> update(accentHsv(rgb)) }
        },
    )
}

@Composable
private fun ThemeColorEditor(
    color: ThemeColorDraft,
    title: Int,
    openLabel: Int,
    resetLabel: Int,
    paused: Boolean,
    closeLabel: Int = R.string.settings_custom_accent_hide_controls,
    swatches: Boolean = false,
) {
    if (paused && color.hex == null) return
    val spacing = LocalSpacing.current
    var showControls by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
        if (!paused) {
            if (swatches) AccentSwatchPicker(checkedRgb = color.parsed, onSelect = color::select)
            TextButton(onClick = {
                if (showControls && !color.valid) color.select(color.hsv.toRgb())
                showControls = !showControls
            }) {
                Text(stringResource(if (showControls) closeLabel else openLabel))
            }
            if (showControls) {
                CustomColorControls(
                    hsv = color.hsv,
                    hex = color.hex,
                    onHsvChange = color.onHsvChange,
                    onHexChange = color.onHexChange,
                )
            }
        }
        if (color.hex != null) {
            TextButton(onClick = {
                color.onHexChange(null)
                showControls = false
            }) {
                Text(stringResource(resetLabel))
            }
        }
    }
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

private data class ThemePreview(
    val light: ColorScheme,
    val dark: ColorScheme,
    val accentWarning: Int? = null,
    val backgroundWarning: Int? = null,
)

@Composable
private fun rememberThemePreview(
    preset: ThemePreset,
    accentRgb: Int?,
    backgroundRgb: Int?,
    usesDynamicColors: Boolean,
): ThemePreview {
    if (usesDynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        return ThemePreview(
            resolveDynamicColorScheme(context, darkTheme = false),
            resolveDynamicColorScheme(context, darkTheme = true),
        )
    }
    return remember(preset, accentRgb, backgroundRgb) {
        val light = resolveCustomThemePalette(preset, false, accentRgb, backgroundRgb)
        val dark = resolveCustomThemePalette(preset, true, accentRgb, backgroundRgb)
        ThemePreview(
            light = light.scheme,
            dark = dark.scheme,
            accentWarning =
                when {
                    // Swatches are color families, not requests for an exact tone.
                    accentSwatches.any { (_, rgb) -> rgb == accentRgb } -> null

                    light.accentAdjusted && dark.accentAdjusted -> R.string.settings_custom_accent_contrast_both

                    light.accentAdjusted -> R.string.settings_custom_accent_contrast_light

                    dark.accentAdjusted -> R.string.settings_custom_accent_contrast_dark

                    else -> null
                },
            backgroundWarning =
                when {
                    light.backgroundAdjusted && dark.backgroundAdjusted -> R.string.settings_background_contrast_both
                    light.backgroundAdjusted -> R.string.settings_background_contrast_light
                    dark.backgroundAdjusted -> R.string.settings_background_contrast_dark
                    else -> null
                },
        )
    }
}

@Composable
internal fun CustomBackgroundSamples(
    preset: ThemePreset,
    rgb: Int,
    bubbleStyle: ChatBubbleStyle,
) {
    val preview = rememberThemePreview(preset, null, rgb, usesDynamicColors = false)
    preview.backgroundWarning?.let { ContrastWarning(it) }
    ThemeSamplePair(preview.light, preview.dark, bubbleStyle)
}

@Composable
private fun ThemeSamplePair(
    lightScheme: ColorScheme,
    darkScheme: ColorScheme,
    bubbleStyle: ChatBubbleStyle,
) {
    val spacing = LocalSpacing.current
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
private fun ContrastWarning(label: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(LocalSpacing.current.sm)) {
        Icon(
            imageVector = Icons.Default.Warning,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = LocalHermesStatusColors.current.warning,
        )
        Text(
            text = stringResource(label),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
        )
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
        color = scheme.background,
        contentColor = scheme.onBackground,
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
