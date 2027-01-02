package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.theme.HermesControlTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression for #2030: a long provider slug in the composer footer consumed
 * nearly the full row width, leaving the workspace label a few dp where it
 * wrapped one character per line (~400 px tall).
 */
@RunWith(AndroidJUnit4::class)
@MediumTest
class ChatFooterRowTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun longProviderChip_doesNotSqueezeWorkspaceLabelIntoVerticalWrap() {
        composeTestRule.setContent {
            HermesControlTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    ChatFooterRow(
                        workspace = { ProjectBadge(project = null) },
                        providerUsage = {
                            ProviderUsageChip(
                                accountUsage =
                                    AccountUsageResponse(
                                        lines =
                                            listOf(
                                                "Provider: claude-subscription-directsdk-experimental",
                                                "5-hour window: 20% remaining",
                                                "Weekly: 23% remaining",
                                            ),
                                    ),
                                sessionUsage = null,
                            )
                        },
                    )
                }
            }
        }

        // Single line: labelMedium is ~16 dp tall; the #2030 vertical wrap was
        // ~400 dp. 40 dp leaves room for font scaling in the test environment.
        val maxHeightPx = with(composeTestRule.density) { 40.dp.toPx() }
        val workspace = composeTestRule.onNodeWithText("Default workspace")
        workspace.assertIsDisplayed()
        assertTrue(
            "workspace label wrapped vertically: ${workspace.fetchSemanticsNode().boundsInRoot}",
            workspace.fetchSemanticsNode().boundsInRoot.height <= maxHeightPx,
        )

        val providerChip = composeTestRule.onNodeWithTag("chat_provider_usage_chip")
        providerChip.assertIsDisplayed()
        assertTrue(
            "provider chip is not a single row: ${providerChip.fetchSemanticsNode().boundsInRoot}",
            providerChip.fetchSemanticsNode().boundsInRoot.height <= maxHeightPx,
        )

        // Both chips share one horizontal row without wrapping vertically or colliding.
        val workspaceBounds = workspace.fetchSemanticsNode().boundsInRoot
        val providerBounds = providerChip.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "chips did not stay on the same row: workspace=$workspaceBounds provider=$providerBounds",
            providerBounds.top < workspaceBounds.bottom && workspaceBounds.top < providerBounds.bottom,
        )
        assertTrue(
            "chips overlapped horizontally: workspace=$workspaceBounds provider=$providerBounds",
            workspaceBounds.right <= providerBounds.left,
        )
    }
}
