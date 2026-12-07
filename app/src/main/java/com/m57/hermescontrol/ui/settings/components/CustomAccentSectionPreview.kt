package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.supporter.LocalSupporterPackEntitled
import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.CustomThemeOptions
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset

@Preview(widthDp = 390, heightDp = 740)
@Composable
private fun CustomAccentLightPreview() {
    CustomThemePickerPreview(
        ThemePreference.LIGHT,
        CustomThemeOptions(0xFFBBD6, ChatBubbleStyle.SOFT, backgroundRgb = 0x60A5FA),
    )
}

@Preview(widthDp = 320, heightDp = 740, fontScale = 1.5f, locale = "ar")
@Composable
private fun CustomAccentRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        CustomThemePickerPreview(
            ThemePreference.DARK,
            CustomThemeOptions(0x381054, ChatBubbleStyle.NEUTRAL, backgroundRgb = 0xD4BCFF),
        )
    }
}

@Preview(widthDp = 390)
@Composable
private fun CustomBackgroundModesPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CustomBackgroundSamples(ThemePreset.DEFAULT, 0x60A5FA, ChatBubbleStyle.SOFT)
            }
        }
    }
}

@Composable
private fun CustomThemePickerPreview(
    mode: ThemePreference,
    options: CustomThemeOptions,
) {
    CompositionLocalProvider(LocalSupporterPackEntitled provides true) {
        HermesControlTheme(themePreference = mode, customTheme = options) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.padding(16.dp)) {
                    CustomThemeSection(
                        preset = ThemePreset.DEFAULT,
                        saved = options,
                        usesDynamicColors = false,
                        onThemeChange = {},
                    )
                }
            }
            CustomThemePickerDialog(
                preset = ThemePreset.DEFAULT,
                saved = options,
                usesDynamicColors = false,
                onDismiss = {},
                onApply = {},
            )
        }
    }
}
