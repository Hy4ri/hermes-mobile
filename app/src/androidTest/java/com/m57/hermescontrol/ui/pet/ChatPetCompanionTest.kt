package com.m57.hermescontrol.ui.pet

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.local.InMemoryPetPreferencesStore
import com.m57.hermescontrol.theme.HermesControlTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatPetCompanionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun draggingPastComposerClampsAboveComposerAndKeepsA11yLabel() {
        val imeHeight = mutableStateOf(0.dp)
        val info = previewPetInfo()
        val prefs = InMemoryPetPreferencesStore()

        composeRule.setContent {
            HermesControlTheme {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        ChatPetCompanion(
                            info = info,
                            state = PetState.RUN,
                            preferences = prefs,
                            reduceMotion = true,
                        )
                    }
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .testTag("composer_bar"),
                    )
                    if (imeHeight.value > 0.dp) {
                        Box(modifier = Modifier.fillMaxWidth().height(imeHeight.value))
                    }
                }
            }
        }

        val petNode = composeRule.onNodeWithTag(TEST_TAG_COMPANION)
        petNode.assertContentDescriptionEquals("Boba, working")

        // Drag downward well past the composer top edge.
        petNode.performTouchInput {
            swipe(
                start = center,
                end = Offset(centerX, centerY + 600f),
                durationMillis = 200,
            )
        }
        composeRule.waitForIdle()

        val petBounds = petNode.getUnclippedBoundsInRoot()
        val composerBounds = composeRule.onNodeWithTag("composer_bar").getUnclippedBoundsInRoot()
        assertTrue(
            "Pet bottom (${petBounds.bottom}) must stay above composer top (${composerBounds.top})",
            petBounds.bottom <= composerBounds.top,
        )

        // Simulate IME rising by 260 dp: pet moves up and still never overlaps composer.
        imeHeight.value = 260.dp
        composeRule.waitForIdle()

        val petBoundsWithIme = petNode.getUnclippedBoundsInRoot()
        val composerBoundsWithIme = composeRule.onNodeWithTag("composer_bar").getUnclippedBoundsInRoot()
        assertTrue(
            "Pet bottom (${petBoundsWithIme.bottom}) must stay above composer (${composerBoundsWithIme.top}) with IME",
            petBoundsWithIme.bottom <= composerBoundsWithIme.top,
        )
    }
}
