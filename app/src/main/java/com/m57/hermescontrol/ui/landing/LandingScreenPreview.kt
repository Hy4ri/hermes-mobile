package com.m57.hermescontrol.ui.landing

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.util.LocaleContextWrapper

@Preview(name = "Welcome", widthDp = 360, heightDp = 760)
@Preview(
    name = "Arabic · large text",
    widthDp = 320,
    heightDp = 600,
    fontScale = 1.5f,
    locale = "ar",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LandingScreenPreview() {
    HermesControlTheme {
        LandingScreen(
            onAuthLogin = {},
            appLanguage = LocaleContextWrapper.SYSTEM_LANGUAGE,
            onAppLanguageChange = {},
        )
    }
}
