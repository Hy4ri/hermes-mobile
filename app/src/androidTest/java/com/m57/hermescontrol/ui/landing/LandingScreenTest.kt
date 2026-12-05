package com.m57.hermescontrol.ui.landing

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.util.LocaleContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LandingScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun languageCanBeSelectedBeforeSignIn() {
        var selectedLanguage: String? = null
        composeRule.setContent {
            HermesControlTheme {
                LandingScreen(
                    onAuthLogin = { error("Language selection must not start sign-in") },
                    appLanguage = LocaleContextWrapper.SYSTEM_LANGUAGE,
                    onAppLanguageChange = { selectedLanguage = it },
                )
            }
        }

        val activity = composeRule.activity
        composeRule
            .onNodeWithText(activity.getString(R.string.settings_item_language))
            .assertIsDisplayed()
            .performClick()
        composeRule
            .onNodeWithText(activity.getString(R.string.language_arabic))
            .assertIsDisplayed()
            .performClick()

        composeRule.runOnIdle { assertEquals("ar", selectedLanguage) }
        composeRule.onNodeWithText(activity.getString(R.string.language_arabic)).assertDoesNotExist()
    }
}
