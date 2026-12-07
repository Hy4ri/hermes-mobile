package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.m57.hermescontrol.supporter.LocalSupporterPackEntitled
import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.CustomThemeOptions
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalChatBubbleStyle
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset
import com.m57.hermescontrol.theme.resolveColorScheme
import com.m57.hermescontrol.theme.resolveCustomAccent
import com.m57.hermescontrol.theme.resolveStatusColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class CustomAccentSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private val saved = mutableStateOf(CustomThemeOptions())
    private val entitled = mutableStateOf(true)
    private val materialYou = mutableStateOf(false)
    private val preset = ThemePreset.MONOCHROME
    private var primary = Color.Unspecified
    private var success = Color.Unspecified
    private var style = ChatBubbleStyle.SOLID

    private fun showSettings() {
        compose.setContent {
            CompositionLocalProvider(LocalSupporterPackEntitled provides entitled.value) {
                HermesControlTheme(
                    themePreference = ThemePreference.LIGHT,
                    useDynamicColors = materialYou.value,
                    themePreset = preset,
                    customTheme = saved.value,
                ) {
                    val currentPrimary = MaterialTheme.colorScheme.primary
                    val currentSuccess = LocalHermesStatusColors.current.success
                    val currentStyle = LocalChatBubbleStyle.current
                    SideEffect {
                        primary = currentPrimary
                        success = currentSuccess
                        style = currentStyle
                    }
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        CustomThemeSection(preset, saved.value, materialYou.value) { saved.value = it }
                    }
                }
            }
        }
    }

    @Test
    fun previewWarnsForPalePinkAndAppliesTheReadableAccentOnlyOnConfirmation() {
        showSettings()
        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithContentDescription("Violet").assertIsNotSelected()
        compose
            .onNodeWithContentDescription("Blue")
            .assertIsNotSelected()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(CustomThemeOptions(), saved.value) }

        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithContentDescription("Violet").assertIsNotSelected()
        compose.onNodeWithText("Custom color").performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("#FFB")
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("#FFBBD6")
        compose.onNodeWithText("Low contrast in light mode", substring = true).assertExists()
        compose.onNodeWithText("Light preview").assertExists()
        compose.onNodeWithText("Dark preview").assertExists()
        compose.runOnIdle {
            assertEquals(CustomThemeOptions(), saved.value)
            assertEquals(resolveColorScheme(preset, false).primary, primary)
        }
        compose.onNodeWithText("Apply").assertIsEnabled().performClick()
        val seed = 0xFFBBD6
        compose.runOnIdle {
            assertEquals(CustomThemeOptions(seed), saved.value)
            assertEquals(resolveCustomAccent(preset, false, seed).scheme.primary, primary)
            assertEquals(resolveStatusColors(ThemePreset.DEFAULT, false).success, success)
            entitled.value = false
        }
        compose.onNodeWithText("Custom theme").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(CustomThemeOptions(seed), saved.value)
            assertEquals(resolveColorScheme(preset, false).primary, primary)
        }
    }

    @Test
    fun stylePreviewAppliesWithoutChangingTheAccentOrStatus() {
        showSettings()
        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithText("Solid").assertIsSelected()
        compose
            .onNodeWithText("Soft")
            .assertIsNotSelected()
            .performClick()
            .assertIsSelected()
        compose.runOnIdle {
            assertEquals(CustomThemeOptions(), saved.value)
            assertEquals(ChatBubbleStyle.SOLID, style)
        }
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithText("Solid").assertIsSelected()
        compose.onNodeWithText("Neutral").performClick().assertIsSelected()
        compose.onNodeWithText("Apply").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(CustomThemeOptions(bubbleStyle = ChatBubbleStyle.NEUTRAL), saved.value)
            assertEquals(ChatBubbleStyle.NEUTRAL, style)
            assertEquals(resolveColorScheme(preset, false).primary, primary)
            assertEquals(resolveStatusColors(preset, false).success, success)
            entitled.value = false
        }
        compose.runOnIdle { assertEquals(ChatBubbleStyle.SOLID, style) }
    }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun materialYouPausesAccentButDoesNotDisableBubbleStyle() {
        saved.value = CustomThemeOptions(0xFFBBD6)
        materialYou.value = true
        showSettings()
        val dynamicPrimary = compose.runOnIdle { primary }
        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithContentDescription("Blue").assertDoesNotExist()
        compose.onNodeWithText("Dynamic Colors sets the accent", substring = true).assertExists()
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithText("Soft").performClick()
        compose.onNodeWithText("Apply").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(CustomThemeOptions(0xFFBBD6, ChatBubbleStyle.SOFT), saved.value)
            assertEquals(ChatBubbleStyle.SOFT, style)
            assertEquals(dynamicPrimary, primary)
        }

        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithText("Reset accent").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(CustomThemeOptions(0xFFBBD6, ChatBubbleStyle.SOFT), saved.value) }
        compose.onNodeWithText("Apply").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(CustomThemeOptions(bubbleStyle = ChatBubbleStyle.SOFT), saved.value)
            assertEquals(ChatBubbleStyle.SOFT, style)
        }
    }
}
