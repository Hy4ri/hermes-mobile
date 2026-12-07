package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.shortcuts.LauncherIcon
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference

@Preview(name = "Dark", widthDp = 360, showBackground = true)
@Composable
private fun LauncherIconSectionPreview() = LauncherIconPreviewContent()

@Preview(name = "Arabic at 150%", widthDp = 320, fontScale = 1.5f, locale = "ar", showBackground = true)
@Composable
private fun LauncherIconSectionRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        LauncherIconPreviewContent()
    }
}

@Composable
private fun LauncherIconPreviewContent() {
    HermesControlTheme(themePreference = ThemePreference.DARK, useDynamicColors = false) {
        Surface {
            Box(modifier = Modifier.padding(16.dp)) {
                LauncherIconPicker(active = LauncherIcon.Glacier, entitled = true, onApply = { false })
            }
        }
    }
}
