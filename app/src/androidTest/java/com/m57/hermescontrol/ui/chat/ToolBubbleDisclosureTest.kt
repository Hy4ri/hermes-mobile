package com.m57.hermescontrol.ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.m57.hermescontrol.theme.HermesControlTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #1082: the collapsed tool row is one flat line; the card is one tap away. */
@RunWith(AndroidJUnit4::class)
@MediumTest
class ToolBubbleDisclosureTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun collapsedRowIsOneLineWithoutCardChromeOrTimestamp() {
        showBubble()

        composeRule.onNodeWithTag("tool_row_collapsed").assertIsDisplayed()
        composeRule.onNodeWithTag("tool_row_expanded").assertDoesNotExist()
        composeRule.onNodeWithText("Ran ls · wiring.tsx", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("tool_timestamp").assertDoesNotExist()
    }

    @Test
    fun tappingSummaryExpandsTheCardAndHeaderCollapsesIt() {
        showBubble()

        composeRule.onNodeWithText("Ran ls", substring = true).performClick()
        composeRule.onNodeWithTag("tool_row_expanded").assertIsDisplayed()
        composeRule.onNodeWithTag("tool_timestamp").assertIsDisplayed()

        composeRule.onNodeWithText("terminal").performClick()
        composeRule.onNodeWithTag("tool_row_collapsed").assertIsDisplayed()
        composeRule.onNodeWithTag("tool_row_expanded").assertDoesNotExist()
    }

    @Test
    fun rawJsonToggleRoundTrips() {
        showBubble()

        composeRule.onNodeWithText("Ran ls", substring = true).performClick()
        composeRule.onNodeWithTag("chat_tool_show_raw").performClick()
        composeRule.onNodeWithTag("chat_tool_show_parsed").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_tool_show_parsed").performClick()
        composeRule.onNodeWithTag("chat_tool_show_raw").assertIsDisplayed()
    }

    @Test
    fun riskyOutputKeepsAWarningOnTheCollapsedLine() {
        showBubble(
            risk = ToolOutputRiskData(risk = "high", findings = listOf("secret"), redacted = false),
        )

        composeRule.onNodeWithContentDescription("Risky tool output").assertIsDisplayed()
        composeRule.onNodeWithTag("tool_row_collapsed").assertIsDisplayed()
    }

    private fun showBubble(risk: ToolOutputRiskData? = null) {
        composeRule.setContent {
            HermesControlTheme {
                ToolBubble(
                    ChatMessage(
                        role = MessageRole.TOOL,
                        content =
                            """{"args":{"command":"ls"},"result":{"output":"wiring.tsx","exit_code":0}}""",
                        toolName = "terminal",
                        toolStatus = ToolStatus.COMPLETED,
                        toolOutputRiskData = risk,
                    ),
                )
            }
        }
    }
}
