package com.m57.hermescontrol.ui.settings.components

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.m57.hermescontrol.R
import com.m57.hermescontrol.shortcuts.LauncherIcon
import com.m57.hermescontrol.theme.HermesControlTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherIconPickerTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun selectingOnlyPreviewsAndFailedApplyKeepsCurrentIcon() {
        val applied = mutableListOf<LauncherIcon>()
        compose.setContent {
            HermesControlTheme {
                LauncherIconPicker(LauncherIcon.Default, entitled = true) {
                    applied += it
                    false
                }
            }
        }
        val apply = compose.onNodeWithText(context.getString(R.string.settings_launcher_icon_apply))
        apply.assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.settings_launcher_icon_dusk)).performClick()
        compose.runOnIdle { assertEquals(emptyList<LauncherIcon>(), applied) }
        apply.assertIsEnabled().performClick()
        compose.onNodeWithText(context.getString(R.string.settings_launcher_icon_error)).assertExists()
        compose.onNodeWithText(context.getString(R.string.settings_launcher_icon_reset)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(LauncherIcon.Dusk), applied) }
    }

    @Test
    fun withoutEntitlementAnExistingAlternateCanStillBeReset() {
        val active = mutableStateOf(LauncherIcon.Ember)
        compose.setContent {
            HermesControlTheme {
                LauncherIconPicker(active.value, entitled = false) {
                    active.value = it
                    true
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.settings_launcher_icon_apply)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.settings_launcher_icon_reset)).performClick()
        compose.runOnIdle { assertEquals(LauncherIcon.Default, active.value) }
        compose.onNodeWithText(context.getString(R.string.settings_launcher_icon_title)).assertDoesNotExist()
    }
}
