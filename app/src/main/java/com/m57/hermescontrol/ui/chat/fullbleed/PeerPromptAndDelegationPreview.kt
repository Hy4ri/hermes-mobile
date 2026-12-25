package com.m57.hermescontrol.ui.chat.fullbleed

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.model.DelegationOutcome
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.DisplayKind
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.ToolStatus

/** Static fixtures for `process_complete` timeline marker and settled `delegate_task` rows. */
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PeerPromptAndDelegationPreview() {
    val dispatchedPayload =
        """
        {
          "name": "delegate_task",
          "args": {
            "tasks": [
              { "goal": "Audit auth endpoints" },
              { "goal": "Verify billing webhooks" }
            ]
          },
          "result": {
            "status": "dispatched",
            "delegation_id": "del-42",
            "count": 2,
            "goals": ["Audit auth endpoints", "Verify billing webhooks"],
            "note": "Running in background"
          }
        }
        """.trimIndent()
    val toolMessage =
        ChatMessage(
            id = "tool-delegate-1",
            role = MessageRole.TOOL,
            toolName = "delegate_task",
            toolStatus = ToolStatus.COMPLETED,
            content = dispatchedPayload,
        )

    HermesControlTheme {
        Surface {
            Column(
                modifier = Modifier.padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TimelineMarkerChip(
                    message =
                        ChatMessage(
                            id = "synthetic-system-turn-1",
                            role = MessageRole.USER,
                            content = "Background build finished",
                            displayKind = DisplayKind.PROCESS_COMPLETE,
                        ),
                )
                FullBleedToolRow(
                    message = toolMessage,
                    delegationOutcomes = emptyList(),
                )
                FullBleedToolRow(
                    message = toolMessage,
                    delegationOutcomes =
                        listOf(
                            DelegationOutcome("del-42-1", 0, "completed"),
                            DelegationOutcome("del-42-2", 1, "completed"),
                        ),
                )
                FullBleedToolRow(
                    message = toolMessage,
                    delegationOutcomes =
                        listOf(
                            DelegationOutcome("del-42-1", 0, "failed"),
                        ),
                )
            }
        }
    }
}
