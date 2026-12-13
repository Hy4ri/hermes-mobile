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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.text.BidiFormatter
import androidx.core.text.TextDirectionHeuristicsCompat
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
    var editing by rememberSaveable { mutableStateOf<ThemeColorTarget?>(null) }
    val draft =
        CustomThemeOptions(
            accentRgb = if (usesDynamicColors && accent.hex != null) saved.accentRgb else accent.parsed,
            bubbleStyle = bubbleStyle,
            backgroundRgb = if (usesDynamicColors && background.hex != null) saved.backgroundRgb else background.parsed,
        )
    val canApply = draft != saved && (usesDynamicColors || (accent.valid && background.valid))
    val spacing = LocalSpacing.current
    val layoutDirection = LocalLayoutDirection.current

    val preview = rememberThemePreview(preset, accent.previewRgb, background.previewRgb, usesDynamicColors)
    val warnsAboutDraft =
        (accent.valid && draft.accentRgb != saved.accentRgb && preview.adjustsAccent) ||
            (background.valid && draft.backgroundRgb != saved.backgroundRgb && preview.adjustsBackground)

    fun selectEditor(target: ThemeColorTarget) {
        when (editing) {
            ThemeColorTarget.ACCENT -> accent.restoreIfInvalid()
            ThemeColorTarget.BACKGROUND -> background.restoreIfInvalid()
            null -> Unit
        }
        editing = if (editing == target) null else target
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Text(stringResource(R.string.settings_custom_theme_dialog_title), Modifier.fillMaxWidth())
            }
        },
        text = {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    if (warnsAboutDraft) ContrastWarning(R.string.settings_theme_preview_adjusted_notice)
                    Column(
                        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(spacing.md),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                            if (usesDynamicColors) {
                                Text(
                                    stringResource(R.string.settings_custom_colors_material_you),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            ThemeColorRow(
                                target = ThemeColorTarget.ACCENT,
                                color = accent,
                                expanded = editing == ThemeColorTarget.ACCENT,
                                paused = usesDynamicColors,
                                onToggle = { selectEditor(ThemeColorTarget.ACCENT) },
                            )
                            ThemeColorRow(
                                target = ThemeColorTarget.BACKGROUND,
                                color = background,
                                expanded = editing == ThemeColorTarget.BACKGROUND,
                                paused = usesDynamicColors,
                                onToggle = { selectEditor(ThemeColorTarget.BACKGROUND) },
                            )
                        }
                        BubbleStylePicker(selected = bubbleStyle, onSelect = { bubbleStyle = it })
                        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                            Text(
                                stringResource(R.string.settings_theme_preview_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            ThemeSamplePair(preview, bubbleStyle)
                        }
                    }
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

@Composable
internal fun CustomThemeInlineEditor(
    preset: ThemePreset,
    saved: CustomThemeOptions,
    onThemeChange: (CustomThemeOptions) -> Unit,
) {
    val spacing = LocalSpacing.current
    var editing by rememberSaveable { mutableStateOf<ThemeColorTarget?>(ThemeColorTarget.ACCENT) }
    var currentAccentRgb by rememberSaveable(saved.accentRgb) { mutableStateOf(saved.accentRgb) }
    var currentBackgroundRgb by rememberSaveable(saved.backgroundRgb) { mutableStateOf(saved.backgroundRgb) }

    val accent =
        rememberThemeColorDraft(saved.accentRgb, DEFAULT_CUSTOM_ACCENT_RGB) { rgb ->
            currentAccentRgb = rgb
            onThemeChange(saved.copy(accentRgb = rgb, backgroundRgb = currentBackgroundRgb))
        }
    val background =
        rememberThemeColorDraft(saved.backgroundRgb, DEFAULT_CUSTOM_BACKGROUND_RGB) { rgb ->
            currentBackgroundRgb = rgb
            onThemeChange(saved.copy(accentRgb = currentAccentRgb, backgroundRgb = rgb))
        }

    val preview = rememberThemePreview(preset, accent.previewRgb, background.previewRgb, usesDynamicColors = false)
    val warnsAboutDraft =
        (accent.valid && preview.adjustsAccent) ||
            (background.valid && preview.adjustsBackground)

    fun selectEditor(target: ThemeColorTarget) {
        when (editing) {
            ThemeColorTarget.ACCENT -> accent.restoreIfInvalid()
            ThemeColorTarget.BACKGROUND -> background.restoreIfInvalid()
            null -> Unit
        }
        editing = if (editing == target) null else target
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        if (warnsAboutDraft) ContrastWarning(R.string.settings_theme_preview_adjusted_notice)
        ThemeColorRow(
            target = ThemeColorTarget.ACCENT,
            color = accent,
            expanded = editing == ThemeColorTarget.ACCENT,
            paused = false,
            onToggle = { selectEditor(ThemeColorTarget.ACCENT) },
        )
        ThemeColorRow(
            target = ThemeColorTarget.BACKGROUND,
            color = background,
            expanded = editing == ThemeColorTarget.BACKGROUND,
            paused = false,
            onToggle = { selectEditor(ThemeColorTarget.BACKGROUND) },
        )
        Text(
            stringResource(R.string.settings_theme_preview_title),
            style = MaterialTheme.typography.titleSmall,
        )
        ThemeSamplePair(preview, saved.bubbleStyle)
    }
}

private enum class ThemeColorTarget(
    val title: Int,
    val resetLabel: Int,
) {
    ACCENT(R.string.settings_custom_accent_picker, R.string.settings_custom_accent_reset),
    BACKGROUND(R.string.settings_custom_background_picker, R.string.settings_custom_background_reset),
}

private class ThemeColorDraft(
    val hsv: AccentHsv,
    val hex: String?,
    private val lastValidRgb: Int?,
    val onHsvChange: (AccentHsv) -> Unit,
    val onHexChange: (String?) -> Unit,
    val onCommit: () -> Unit = {},
) {
    val parsed = hex?.let(::parseAccentHex)
    val valid = hex == null || parsed != null
    val previewRgb = if (valid) parsed else lastValidRgb

    fun select(rgb: Int) {
        onHexChange(accentHex(rgb))
    }

    fun restoreIfInvalid() {
        if (!valid) onHexChange(lastValidRgb?.let(::accentHex))
    }
}

@Composable
private fun rememberThemeColorDraft(
    saved: Int?,
    fallback: Int,
    onCommitted: ((Int?) -> Unit)? = null,
): ThemeColorDraft {
    val initial = remember(saved, fallback) { accentHsv(saved ?: fallback) }
    var hue by rememberSaveable(saved) { mutableFloatStateOf(initial.hue) }
    var saturation by rememberSaveable(saved) { mutableFloatStateOf(initial.saturation) }
    var brightness by rememberSaveable(saved) { mutableFloatStateOf(initial.value) }
    var hex by rememberSaveable(saved) { mutableStateOf(saved?.let(::accentHex)) }
    var lastValidRgb by rememberSaveable(saved) { mutableStateOf(saved) }

    fun update(value: AccentHsv) {
        hue = value.hue
        saturation = value.saturation
        brightness = value.value
    }

    return ThemeColorDraft(
        hsv = AccentHsv(hue, saturation, brightness),
        hex = hex,
        lastValidRgb = lastValidRgb,
        onHsvChange = {
            update(it)
            val rgb = it.toRgb()
            hex = accentHex(rgb)
            lastValidRgb = rgb
        },
        onHexChange = {
            hex = it
            if (it == null) {
                lastValidRgb = null
                onCommitted?.invoke(null)
            } else {
                parseAccentHex(it)?.let { rgb ->
                    lastValidRgb = rgb
                    update(accentHsv(rgb))
                    onCommitted?.invoke(rgb)
                }
            }
        },
        onCommit = {
            onCommitted?.invoke(hex?.let(::parseAccentHex))
        },
    )
}

@Composable
private fun ThemeColorRow(
    target: ThemeColorTarget,
    color: ThemeColorDraft,
    expanded: Boolean,
    paused: Boolean,
    onToggle: () -> Unit,
) {
    if (paused && color.hex == null) return
    val spacing = LocalSpacing.current
    val scheme = MaterialTheme.colorScheme
    val expansionState =
        stringResource(
            if (expanded) R.string.settings_theme_editor_expanded else R.string.settings_theme_editor_collapsed,
        )
    val rgb = color.previewRgb
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = scheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Column {
            Surface(
                onClick = onToggle,
                modifier = Modifier.fillMaxWidth().semantics { stateDescription = expansionState },
                color = scheme.surfaceContainerHigh,
                contentColor = scheme.onSurface,
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = spacing.sm, vertical = spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (rgb != null && !paused) {
                        ColorDot(accentColor(rgb), Modifier.size(24.dp))
                    } else {
                        Icon(Icons.Default.Palette, contentDescription = null, tint = scheme.onSurfaceVariant)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(target.title), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = colorRowValue(target, rgb, paused),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
            if (expanded) {
                Column(
                    Modifier.padding(start = spacing.sm, end = spacing.sm, bottom = spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    if (!paused) {
                        if (target == ThemeColorTarget.ACCENT) {
                            AccentSwatchPicker(checkedRgb = color.parsed, onSelect = color::select)
                        }
                        CustomColorControls(
                            color.hsv,
                            color.hex,
                            color.onHsvChange,
                            color.onHexChange,
                            color.onCommit,
                        )
                    }
                    if (color.hex != null) {
                        TextButton(onClick = { color.onHexChange(null) }) {
                            Text(stringResource(target.resetLabel))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun colorRowValue(
    target: ThemeColorTarget,
    rgb: Int?,
    paused: Boolean,
): String {
    if (paused) return stringResource(R.string.settings_item_use_dynamic_colors)
    if (rgb == null) return stringResource(R.string.settings_theme_color_preset)
    if (target == ThemeColorTarget.ACCENT) {
        accentSwatches.firstOrNull { (_, swatch) -> swatch == rgb }?.let { return stringResource(it.first) }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return BidiFormatter.getInstance(rtl).unicodeWrap(accentHex(rgb), TextDirectionHeuristicsCompat.LTR)
}

@Composable
private fun ColorDot(
    fill: Color,
    modifier: Modifier,
) {
    Box(modifier.background(fill, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

@Composable
internal fun BubbleStylePicker(
    selected: ChatBubbleStyle,
    onSelect: (ChatBubbleStyle) -> Unit,
) {
    val spacing = LocalSpacing.current
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(stringResource(R.string.settings_chat_bubble_style), style = MaterialTheme.typography.titleSmall)
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            if (maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.5f) {
                FlowRow(
                    modifier = Modifier.selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    ChatBubbleStyle.entries.forEach { style ->
                        FilterChip(
                            selected = style == selected,
                            onClick = { onSelect(style) },
                            label = { Text(style.label()) },
                            leadingIcon =
                                if (style == selected) {
                                    {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                        )
                    }
                }
            } else {
                ExpressiveChoiceRow(
                    options = ChatBubbleStyle.entries.map { it.label() },
                    selectedIndex = selected.ordinal,
                    onSelect = { onSelect(ChatBubbleStyle.entries[it]) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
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

private data class PreviewMode(
    val scheme: ColorScheme,
    val accentAdjusted: Boolean = false,
    val backgroundAdjusted: Boolean = false,
) {
    val adjustmentLabel: Int?
        get() =
            when {
                accentAdjusted && backgroundAdjusted -> R.string.settings_theme_preview_colors_adjusted
                accentAdjusted -> R.string.settings_theme_preview_accent_adjusted
                backgroundAdjusted -> R.string.settings_theme_preview_background_adjusted
                else -> null
            }
}

private data class ThemePreview(
    val light: PreviewMode,
    val dark: PreviewMode,
) {
    val adjustsAccent = light.accentAdjusted || dark.accentAdjusted
    val adjustsBackground = light.backgroundAdjusted || dark.backgroundAdjusted
}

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
            PreviewMode(resolveDynamicColorScheme(context, darkTheme = false)),
            PreviewMode(resolveDynamicColorScheme(context, darkTheme = true)),
        )
    }
    return remember(preset, accentRgb, backgroundRgb) {
        val exactAccent = accentSwatches.none { (_, rgb) -> rgb == accentRgb }

        fun mode(dark: Boolean): PreviewMode {
            val palette = resolveCustomThemePalette(preset, dark, accentRgb, backgroundRgb)
            return PreviewMode(palette.scheme, exactAccent && palette.accentAdjusted, palette.backgroundAdjusted)
        }
        ThemePreview(mode(false), mode(true))
    }
}

@Composable
internal fun CustomBackgroundSamples(
    preset: ThemePreset,
    rgb: Int,
    bubbleStyle: ChatBubbleStyle,
) {
    ThemeSamplePair(rememberThemePreview(preset, null, rgb, usesDynamicColors = false), bubbleStyle)
}

@Composable
private fun ThemeSamplePair(
    preview: ThemePreview,
    bubbleStyle: ChatBubbleStyle,
) {
    val spacing = LocalSpacing.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        if (maxWidth < 252.dp || LocalDensity.current.fontScale >= 1.5f) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                ThemeSample(
                    preview.light,
                    R.string.settings_custom_accent_preview_light,
                    bubbleStyle,
                    Modifier.fillMaxWidth(),
                )
                ThemeSample(
                    preview.dark,
                    R.string.settings_custom_accent_preview_dark,
                    bubbleStyle,
                    Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                ThemeSample(
                    preview.light,
                    R.string.settings_custom_accent_preview_light,
                    bubbleStyle,
                    Modifier.weight(1f),
                )
                ThemeSample(
                    preview.dark,
                    R.string.settings_custom_accent_preview_dark,
                    bubbleStyle,
                    Modifier.weight(1f),
                )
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
    mode: PreviewMode,
    label: Int,
    bubbleStyle: ChatBubbleStyle,
    modifier: Modifier,
) {
    val spacing = LocalSpacing.current
    val scheme = mode.scheme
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
            Column {
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                mode.adjustmentLabel?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
            }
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
    onCommit: () -> Unit = {},
) {
    val spacing = LocalSpacing.current
    val hueLabel = stringResource(R.string.settings_custom_accent_hue)
    val saturationLabel = stringResource(R.string.settings_custom_accent_saturation)
    val brightnessLabel = stringResource(R.string.settings_custom_accent_brightness)
    val hexInvalid = hex != null && parseAccentHex(hex) == null
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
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
        Column {
            Text(hueLabel, style = MaterialTheme.typography.labelLarge)
            Slider(
                state = rememberControlledSliderState(hsv.hue, 0f..360f),
                onValueChange = { onHsvChange(hsv.copy(hue = it)) },
                onValueChangeFinished = onCommit,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = hueLabel },
                track = { HueTrack() },
            )
            Text(saturationLabel, style = MaterialTheme.typography.labelLarge)
            Slider(
                state = rememberControlledSliderState(hsv.saturation),
                onValueChange = { onHsvChange(hsv.copy(saturation = it)) },
                onValueChangeFinished = onCommit,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = saturationLabel },
            )
            Text(brightnessLabel, style = MaterialTheme.typography.labelLarge)
            Slider(
                state = rememberControlledSliderState(hsv.value),
                onValueChange = { onHsvChange(hsv.copy(value = it)) },
                onValueChangeFinished = onCommit,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = brightnessLabel },
            )
        }
    }
}

private val hueSpectrum = (0..360 step 60).map { Color.hsv(it.toFloat(), 1f, 1f) }

@Composable
private fun HueTrack() {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val brush = remember(rtl) { Brush.horizontalGradient(if (rtl) hueSpectrum.asReversed() else hueSpectrum) }
    Box(Modifier.fillMaxWidth().height(8.dp).background(brush, CircleShape))
}
