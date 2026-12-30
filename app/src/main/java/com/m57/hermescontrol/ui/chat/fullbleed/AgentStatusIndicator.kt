package com.m57.hermescontrol.ui.chat.fullbleed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.ui.chat.ToolSchemaRegistry
import com.m57.hermescontrol.ui.chat.components.TypingIndicator
import com.m57.hermescontrol.ui.chat.isToolRunning
import com.m57.hermescontrol.ui.chat.isUserTurnBoundary
import com.m57.hermescontrol.ui.chat.orb.activity.ActivityOrb

/** Live status for an agent turn. */
internal sealed interface AgentStatus {
    data object Activity : AgentStatus

    data object Typing : AgentStatus

    data object Thinking : AgentStatus

    data object Finishing : AgentStatus

    data class Tool(
        val name: String?,
    ) : AgentStatus
}

/**
 * Derives the one status that should occupy the agent turn's live tail.
 *
 * With the activity orb enabled, keep a decorative tail even when another row is live.
 * Otherwise, keep strictly one live signal on screen at a time without duplicating an
 * already-visible running tool row, an already-streaming reasoning card, or
 * visible streaming prose:
 * - A running *hidden* tool (no visible ToolRow) surfaces [AgentStatus.Tool].
 * - A running *visible* tool row already renders its own live indicator -> null.
 * - Visible streaming prose already shows live output -> null.
 * - Streaming reasoning with a visible [ReasoningCard] already pulses on the
 *   card itself -> null.
 * - Thinking/reasoning before any card text arrives -> [AgentStatus.Thinking].
 * - Any remaining live gap (post-send or between tool completion and next token)
 *   -> [AgentStatus.Typing].
 */
internal fun deriveAgentStatus(
    isAgentTyping: Boolean,
    streamingState: StreamingState,
    messages: List<ChatMessage>,
    activityOrb: Boolean = false,
): AgentStatus? {
    if (!isAgentTyping) return null

    val currentTurnStart = messages.indexOfLast { it.isUserTurnBoundary() }
    val currentTurnMessages =
        if (currentTurnStart >= 0) {
            messages.drop(currentTurnStart + 1)
        } else {
            emptyList()
        }
    val activeTool =
        currentTurnMessages
            .asReversed()
            .firstOrNull {
                it.role == MessageRole.TOOL &&
                    it.isToolRunning
            }
    val hasVisibleStreamingContent = streamingState.streamingMessage?.content?.isNotBlank() == true
    val hasVisibleReasoningCard = streamingState.streamingMessage?.reasoningText?.isNotBlank() == true

    val fallback = if (activityOrb) AgentStatus.Activity else null
    return when {
        activeTool != null -> if (activeTool.isHiddenTool()) AgentStatus.Tool(activeTool.toolName) else fallback
        streamingState.isFinishing -> AgentStatus.Finishing
        hasVisibleStreamingContent -> fallback
        (streamingState.isThinking || streamingState.isReasoning) && hasVisibleReasoningCard -> fallback
        streamingState.isThinking || streamingState.isReasoning -> AgentStatus.Thinking
        else -> fallback ?: AgentStatus.Typing
    }
}

/** Maps existing canonical tool names to compact, user-facing activity text. */
internal fun toolStatusLabelRes(toolName: String?): Int =
    when (toolName?.lowercase()) {
        "web_search",
        "search_files",
        "session_search",
        "tool_search",
        "x_search",
        -> R.string.chat_agent_status_searching

        "read_file",
        -> R.string.chat_agent_status_reading

        "web_extract",
        "browser_navigate",
        "browser_click",
        "browser_type",
        "browser_scroll",
        "browser_back",
        "browser_press",
        "browser_snapshot",
        "browser_get_images",
        "browser_console",
        "browser_cdp",
        "browser_dialog",
        "browser_vision",
        -> R.string.chat_agent_status_browsing

        "terminal",
        "execute_code",
        "process",
        "process_manage",
        -> R.string.chat_agent_status_running_command

        else -> R.string.chat_agent_status_using_tool
    }

@Composable
internal fun AgentStatusIndicator(
    status: AgentStatus,
    orbListState: LazyListState?,
    modifier: Modifier = Modifier,
) {
    if (status == AgentStatus.Typing) {
        TypingIndicator(modifier = modifier)
        return
    }
    val tag =
        when (status) {
            AgentStatus.Thinking -> "agent_status_thinking"
            AgentStatus.Finishing -> "agent_status_finishing"
            is AgentStatus.Tool -> "agent_status_tool"
            else -> "agent_status_activity"
        }
    Row(
        modifier = modifier.testTag(tag).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val label =
            when (status) {
                AgentStatus.Thinking -> R.string.chat_agent_status_thinking
                AgentStatus.Finishing -> R.string.chat_agent_status_finishing
                is AgentStatus.Tool -> toolStatusLabelRes(status.name)
                else -> null
            }
        // Keep the same composition slot across tool changes and gaps in streaming.
        if (orbListState != null) {
            ActivityOrb(
                listState = orbListState,
                contentDescription = if (label == null) stringResource(R.string.chat_agent_status_working) else null,
            )
        } else if (status is AgentStatus.Tool) {
            Icon(
                imageVector = ToolSchemaRegistry.getDisplayConfig(status.name).icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (label != null) {
            Text(
                text = stringResource(label),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
