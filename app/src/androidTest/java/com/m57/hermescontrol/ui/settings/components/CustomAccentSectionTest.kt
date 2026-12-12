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
import com.m57.hermescontrol.theme.resolveCustomThemePalette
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
    private var background = Color.Unspecified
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
                    val currentBackground = MaterialTheme.colorScheme.background
                    val currentSuccess = LocalHermesStatusColors.current.success
                    val currentStyle = LocalChatBubbleStyle.current
                    SideEffect {
                        primary = currentPrimary
                        background = currentBackground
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
        compose.onNodeWithText("Accent color").performClick()
        compose.onNodeWithContentDescription("Violet").assertIsNotSelected()
        compose
            .onNodeWithContentDescription("Blue")
            .assertIsNotSelected()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(CustomThemeOptions(), saved.value) }

        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithText("Accent color").performClick()
        compose.onNodeWithContentDescription("Violet").assertIsNotSelected()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("#FFB")
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("#FFBBD6")
        compose.onNodeWithText("Some tones were adjusted for contrast.", substring = true).assertExists()
        compose.onNodeWithText("Light mode").assertExists()
        compose.onNodeWithText("Dark mode").assertExists()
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
            .performScrollTo()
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
        compose
            .onNodeWithText("Neutral")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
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
    fun backgroundWarnsAndChangesOnlyAfterApplyAndResetLeavesOtherChoicesAlone() {
        val initial = CustomThemeOptions(accentRgb = 0xFFBBD6, bubbleStyle = ChatBubbleStyle.NEUTRAL)
        saved.value = initial
        showSettings()
        val startingBackground = compose.runOnIdle { background }
        val startingPrimary = compose.runOnIdle { primary }
        val startingSuccess = compose.runOnIdle { success }
        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithText("Background color").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("#60")
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("#60A5FA")
        compose.onNodeWithText("Some tones were adjusted for contrast.", substring = true).assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertEquals(initial, saved.value)
            assertEquals(startingBackground, background)
        }

        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithText("Background color").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("#60A5FA")
        compose.onNodeWithText("Apply").assertIsEnabled().performClick()
        compose.runOnIdle {
            val updated = initial.copy(backgroundRgb = 0x60A5FA)
            assertEquals(updated, saved.value)
            assertEquals(
                resolveCustomThemePalette(preset, false, updated.accentRgb, updated.backgroundRgb).scheme.background,
                background,
            )
            assertEquals(startingPrimary, primary)
            assertEquals(startingSuccess, success)
            assertEquals(ChatBubbleStyle.NEUTRAL, style)
            entitled.value = false
        }
        compose.onNodeWithText("Custom theme").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(startingBackground, background)
            entitled.value = true
        }

        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithText("Background color").performScrollTo().performClick()
        compose.onNodeWithText("Reset background").performScrollTo().performClick()
        compose.onNodeWithText("Apply").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(initial, saved.value)
            assertEquals(startingBackground, background)
        }
    }

    @Test
    fun switchingColorRowsClosesThePreviousEditorAndDropsOnlyInvalidInput() {
        showSettings()
        compose.onNodeWithText("Custom theme").performClick()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Accent color").performClick()
        compose.onNodeWithContentDescription("Blue").performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("#123")
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithText("Background color").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Blue").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertExists()
        compose.onNodeWithText("Apply").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(CustomThemeOptions(accentRgb = 0x2868BC), saved.value) }
    }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    fun materialYouPausesBothColorsButDoesNotDisableBubbleStyle() {
        val initial = CustomThemeOptions(accentRgb = 0xFFBBD6, backgroundRgb = 0x60A5FA)
        saved.value = initial
        materialYou.value = true
        showSettings()
        val dynamicPrimary = compose.runOnIdle { primary }
        val dynamicBackground = compose.runOnIdle { background }
        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithContentDescription("Blue").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Dynamic Colors sets the accent and background", substring = true).assertExists()
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithText("Soft").performScrollTo().performClick()
        compose.onNodeWithText("Apply").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(initial.copy(bubbleStyle = ChatBubbleStyle.SOFT), saved.value)
            assertEquals(ChatBubbleStyle.SOFT, style)
            assertEquals(dynamicPrimary, primary)
            assertEquals(dynamicBackground, background)
        }

        compose.onNodeWithText("Custom theme").performClick()
        compose.onNodeWithText("Accent color").performScrollTo().performClick()
        compose.onNodeWithText("Reset accent").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(initial.copy(bubbleStyle = ChatBubbleStyle.SOFT), saved.value) }
        compose.onNodeWithText("Apply").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(initial.copy(accentRgb = null, bubbleStyle = ChatBubbleStyle.SOFT), saved.value)
            assertEquals(ChatBubbleStyle.SOFT, style)
            assertEquals(dynamicBackground, background)
            materialYou.value = false
        }
        compose.runOnIdle {
            assertEquals(
                resolveCustomThemePalette(preset, false, null, initial.backgroundRgb).scheme.background,
                background,
            )
        }
    }
}
