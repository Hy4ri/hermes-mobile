package com.m57.hermescontrol.ui.chat

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.theme.HermesControlTheme

/** Static tool-row fixtures: settled, running and risky collapsed states. */
@Preview(name = "Light", widthDp = 360, heightDp = 220)
@Preview(name = "Dark", widthDp = 360, heightDp = 220, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow Arabic large text", widthDp = 320, heightDp = 260, fontScale = 1.5f, locale = "ar")
@Composable
private fun ToolBubblePreview() {
    HermesControlTheme {
        Surface {
            Column(
                modifier = Modifier.padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ToolBubble(
                    ChatMessage(
                        role = MessageRole.TOOL,
                        content =
                            """{"args":{"command":"ls"},"result":{"output":"wiring.tsx","exit_code":0}}""",
                        toolName = "terminal",
                        toolStatus = ToolStatus.COMPLETED,
                    ),
                )
                ToolBubble(
                    ChatMessage(
                        role = MessageRole.TOOL,
                        content = """{"args":{"query":"cats"},"result":{"results":[]}}""",
                        toolName = "web_search",
                        toolStatus = ToolStatus.RUNNING,
                        progressPreview = "Fetching 3 of 5 results",
                    ),
                )
                ToolBubble(
                    ChatMessage(
                        role = MessageRole.TOOL,
                        content = """{"args":{"path":"/repo/src/Config.json"},"result":{"content":"{}"}}""",
                        toolName = "read_file",
                        toolStatus = ToolStatus.COMPLETED,
                        toolOutputRiskData =
                            ToolOutputRiskData(
                                risk = "high",
                                findings = listOf("token"),
                                redacted = false,
                            ),
                    ),
                )
            }
        }
    }
}
