package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.accentColor
import com.m57.hermescontrol.theme.accentHex
import com.m57.hermescontrol.theme.accentHsv
import com.m57.hermescontrol.theme.accentOnColor
import com.m57.hermescontrol.theme.parseAccentHex
import com.m57.hermescontrol.ui.common.rememberControlledSliderState
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
internal fun CustomAccentPickerDialog(
    initialRgb: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val initial = remember(initialRgb) { accentHsv(initialRgb) }
    var hue by rememberSaveable(initialRgb) { mutableFloatStateOf(initial.hue) }
    var saturation by rememberSaveable(initialRgb) { mutableFloatStateOf(initial.saturation) }
    var brightness by rememberSaveable(initialRgb) { mutableFloatStateOf(initial.value) }
    var hex by rememberSaveable(initialRgb) { mutableStateOf(accentHex(initialRgb)) }
    val hsv = AccentHsv(hue, saturation, brightness)
    val parsed = parseAccentHex(hex)

    fun updateHsv(value: AccentHsv) {
        hue = value.hue
        saturation = value.saturation
        brightness = value.value
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_custom_accent_dialog_title)) },
        text = {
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
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onPick) }, enabled = parsed != null) {
                Text(stringResource(R.string.settings_custom_accent_use_color))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomColorControls(
    hsv: AccentHsv,
    hex: String,
    onHsvChange: (AccentHsv) -> Unit,
    onHexChange: (String) -> Unit,
) {
    val spacing = LocalSpacing.current
    val fill = accentColor(hsv.toRgb())
    val hueLabel = stringResource(R.string.settings_custom_accent_hue)
    val saturationLabel = stringResource(R.string.settings_custom_accent_saturation)
    val brightnessLabel = stringResource(R.string.settings_custom_accent_brightness)
    val hexInvalid = parseAccentHex(hex) == null
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = fill,
            contentColor = accentOnColor(fill),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Text(
                text = stringResource(R.string.settings_custom_accent_sample),
                modifier = Modifier.padding(spacing.md),
            )
        }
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
            value = hex,
            onValueChange = onHexChange,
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
