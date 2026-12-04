package com.m57.hermescontrol.ui.chat.fullbleed

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.components.ReasoningCard

/** Static fixtures for the streaming chat flow (reasoning, live prose, settled turn). */
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow Arabic large text", widthDp = 320, fontScale = 1.5f, locale = "ar")
@Composable
private fun ChatStreamingFlowPreview() {
    val direction =
        if (LocalConfiguration.current.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) {
            LayoutDirection.Rtl
        } else {
            LayoutDirection.Ltr
        }
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        HermesControlTheme {
            Surface {
                Column(
                    modifier = Modifier.padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 1. Live streaming reasoning chip ("Thinking..." + inline pulsing dot)
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        ReasoningCard(
                            reasoningText = "Inspecting streaming buffer.\n\nChecking markdown split boundaries.",
                            isStreaming = true,
                        )
                    }

                    // 2. Settled reasoning chip (logical paragraph count)
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        ReasoningCard(
                            reasoningText =
                                "First step with a wrapped\nsecond line.\n\nSecond step.\n\nThird step.",
                            isStreaming = false,
                        )
                    }

                    // 3. Streaming full-bleed message with incremental markdown + render-layer caret
                    StreamingFullBleedWithTypingEffect(
                        streaming =
                            ChatMessage(
                                id = "stream-1",
                                role = MessageRole.ASSISTANT,
                                content =
                                    "Settled paragraph above the tail.\n\n" +
                                        "```kotlin\nval status = \"smooth\"\n```\n\n" +
                                        "Streaming **bold** tail cleanly",
                                isStreaming = true,
                            ),
                        typingDelayMs = 0,
                        showReasoning = false,
                    )

                    // 4. Settled full-bleed message with footer controls and stats
                    FullBleedAgentMessage(
                        message =
                            ChatMessage(
                                id = "done-1",
                                role = MessageRole.ASSISTANT,
                                content = "Finished reply with smooth footer reveal.",
                                isStreaming = false,
                                tokenCount = 128,
                                tps = 42.5,
                            ),
                        showReasoning = false,
                        messageStatsEnabled = true,
                        showAssistantMessageTokens = true,
                        showTokensPerSecond = true,
                    )
                }
            }
        }
    }
}
