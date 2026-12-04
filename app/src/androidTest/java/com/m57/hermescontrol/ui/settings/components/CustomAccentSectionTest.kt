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
import androidx.compose.ui.semantics.SemanticsActions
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
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.m57.hermescontrol.supporter.LocalSupporterPackEntitled
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset
import com.m57.hermescontrol.theme.customAccentScheme
import com.m57.hermescontrol.theme.resolveColorScheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class CustomAccentSectionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun draftPreviewsWithoutApplyingAndResetRestoresThePreset() {
        val saved = mutableStateOf<Int?>(null)
        val entitled = mutableStateOf(true)
        val materialYou = mutableStateOf(false)
        val preset = ThemePreset.NORD
        var primary = Color.Unspecified
        compose.setContent {
            CompositionLocalProvider(LocalSupporterPackEntitled provides entitled.value) {
                HermesControlTheme(
                    themePreference = ThemePreference.LIGHT,
                    themePreset = preset,
                    customAccentRgb = saved.value,
                ) {
                    val currentPrimary = MaterialTheme.colorScheme.primary
                    SideEffect { primary = currentPrimary }
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        CustomAccentSection(preset, saved.value, materialYou.value) { saved.value = it }
                    }
                }
            }
        }

        compose.onNodeWithContentDescription("Violet").assertIsSelected()
        compose
            .onNodeWithContentDescription("Blue")
            .assertIsNotSelected()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithContentDescription("Violet").assertIsNotSelected()
        compose.runOnIdle { assertEquals(null, saved.value) }

        val custom = compose.onNodeWithContentDescription("Pick a custom color")
        custom.assertIsNotSelected().performClick()
        compose.onNodeWithContentDescription("Hue").performSemanticsAction(SemanticsActions.SetProgress) { it(280f) }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithContentDescription("Blue").assertIsSelected()
        custom.performClick()

        val seed = 0x9233DD
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("#923")
        compose.onNodeWithText("Use color").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("#9233DD")
        compose.onNodeWithText("Use color").assertIsEnabled().performClick()
        custom.assertIsSelected()
        compose.onNodeWithText("Pick a color").assertDoesNotExist()
        compose.onNodeWithText("Light preview").assertExists()
        compose.onNodeWithText("Dark preview").assertExists()
        compose.runOnIdle {
            assertEquals(null, saved.value)
            assertEquals(resolveColorScheme(preset, false).primary, primary)
            materialYou.value = true
        }
        compose.onNodeWithText("Apply accent").assertIsNotEnabled()
        compose.runOnIdle { materialYou.value = false }
        compose
            .onNodeWithText("Apply accent")
            .assertIsEnabled()
            .performScrollTo()
            .performClick()
        compose.runOnIdle {
            assertEquals(seed, saved.value)
            assertEquals(customAccentScheme(preset, false, seed).primary, primary)
            entitled.value = false
        }
        compose.onNodeWithText("Custom accent").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(seed, saved.value)
            assertEquals(resolveColorScheme(preset, false).primary, primary)
            entitled.value = true
        }
        compose.onNodeWithText("Reset accent").performScrollTo().performClick()
        compose.onNodeWithText("Reset accent").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(null, saved.value)
            assertEquals(resolveColorScheme(preset, false).primary, primary)
        }
    }
}
