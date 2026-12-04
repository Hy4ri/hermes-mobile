package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.supporter.LocalSupporterPackEntitled
import com.m57.hermescontrol.theme.DEFAULT_CUSTOM_ACCENT_RGB
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset

@Preview(widthDp = 390, heightDp = 740)
@Composable
private fun CustomAccentLightPreview() {
    CustomAccentPreviewContent(ThemePreference.LIGHT, savedRgb = null)
}

@Preview(widthDp = 390, heightDp = 740)
@Composable
private fun CustomAccentDarkPreview() {
    CustomAccentPreviewContent(ThemePreference.DARK, savedRgb = DEFAULT_CUSTOM_ACCENT_RGB)
}

@Preview(widthDp = 320, heightDp = 900, fontScale = 1.5f, locale = "ar")
@Composable
private fun CustomAccentRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        CustomAccentPreviewContent(ThemePreference.DARK, savedRgb = DEFAULT_CUSTOM_ACCENT_RGB)
    }
}

@Preview(widthDp = 390, heightDp = 740)
@Composable
private fun CustomColorDialogPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        CustomAccentPickerDialog(initialRgb = 0x9233DD, onDismiss = {}, onPick = {})
    }
}

@Preview(widthDp = 320, heightDp = 740, fontScale = 1.5f, locale = "ar")
@Composable
private fun CustomColorDialogRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        HermesControlTheme(themePreference = ThemePreference.DARK) {
            CustomAccentPickerDialog(initialRgb = 0x9233DD, onDismiss = {}, onPick = {})
        }
    }
}

@Composable
private fun CustomAccentPreviewContent(
    theme: ThemePreference,
    savedRgb: Int?,
) {
    CompositionLocalProvider(LocalSupporterPackEntitled provides true) {
        HermesControlTheme(themePreference = theme, customAccentRgb = savedRgb) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                    CustomAccentSection(
                        preset = ThemePreset.DEFAULT,
                        savedRgb = savedRgb,
                        usesDynamicColors = false,
                        onAccentChange = {},
                    )
                }
            }
        }
    }
}
