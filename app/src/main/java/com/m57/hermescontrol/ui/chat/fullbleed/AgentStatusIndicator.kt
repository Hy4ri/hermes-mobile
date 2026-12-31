package com.m57.hermescontrol.ui.chat.fullbleed

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.LocalModelProgress
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.ui.chat.ToolSchemaRegistry
import com.m57.hermescontrol.ui.chat.components.TypingIndicator
import com.m57.hermescontrol.ui.chat.isToolRunning
import com.m57.hermescontrol.ui.chat.isUserTurnBoundary
import com.m57.hermescontrol.ui.chat.orb.activity.ActivityOrb
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator

/** Live status for an agent turn. */
internal sealed interface AgentStatus {
    data object Activity : AgentStatus

    data object Typing : AgentStatus

    data object Thinking : AgentStatus

    data object Finishing : AgentStatus

    data class ModelProgress(
        val progress: LocalModelProgress,
    ) : AgentStatus

    data class NetworkWait(
        val host: String,
    ) : AgentStatus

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
        streamingState.localModelProgress != null -> AgentStatus.ModelProgress(streamingState.localModelProgress)
        streamingState.networkWaitHost != null -> AgentStatus.NetworkWait(streamingState.networkWaitHost)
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

private fun statusTestTag(status: AgentStatus): String =
    when (status) {
        AgentStatus.Thinking -> {
            "agent_status_thinking"
        }

        AgentStatus.Finishing -> {
            "agent_status_finishing"
        }

        is AgentStatus.ModelProgress -> {
            if (status.progress is LocalModelProgress.LoadingModel) {
                "agent_status_model_load"
            } else {
                "agent_status_prompt_prefill"
            }
        }

        is AgentStatus.NetworkWait -> {
            "agent_status_network_wait"
        }

        is AgentStatus.Tool -> {
            "agent_status_tool"
        }

        else -> {
            "agent_status_activity"
        }
    }

@Composable
private fun statusLabel(status: AgentStatus): String? =
    when (status) {
        AgentStatus.Thinking -> stringResource(R.string.chat_agent_status_thinking)
        AgentStatus.Finishing -> stringResource(R.string.chat_agent_status_finishing)
        is AgentStatus.ModelProgress -> modelProgressLabel(status.progress)
        is AgentStatus.NetworkWait -> stringResource(R.string.chat_agent_status_waiting_for_network, status.host)
        is AgentStatus.Tool -> stringResource(toolStatusLabelRes(status.name))
        else -> null
    }

@Composable
private fun modelProgressLabel(progress: LocalModelProgress): String =
    when (progress) {
        is LocalModelProgress.LoadingModel -> {
            stringResource(R.string.chat_agent_status_loading_model, progress.model)
        }

        is LocalModelProgress.ProcessingPrompt -> {
            stringResource(R.string.chat_agent_status_processing_prompt)
        }
    }

@Composable
private fun StatusLeadingVisual(
    status: AgentStatus,
    label: String?,
    orbListState: LazyListState?,
) {
    // Keep the same composition slot across tool changes and gaps in streaming.
    if (orbListState != null) {
        ActivityOrb(
            listState = orbListState,
            contentDescription = if (label == null) stringResource(R.string.chat_agent_status_working) else null,
        )
        return
    }
    val icon =
        when (status) {
            is AgentStatus.Tool -> {
                ToolSchemaRegistry.getDisplayConfig(status.name).icon
            }

            is AgentStatus.ModelProgress -> {
                if (status.progress is LocalModelProgress.LoadingModel) {
                    Icons.Outlined.Memory
                } else {
                    Icons.Outlined.Settings
                }
            }

            is AgentStatus.NetworkWait -> {
                Icons.Outlined.CloudOff
            }

            else -> {
                null
            }
        } ?: return
    Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
    val label = statusLabel(status)
    Row(
        modifier = modifier.testTag(statusTestTag(status)).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusLeadingVisual(status = status, label = label, orbListState = orbListState)
        if (status is AgentStatus.ModelProgress && label != null) {
            LocalModelProgressContent(
                label = label,
                percent = status.progress.percent,
                modifier = Modifier.weight(1f),
            )
        } else if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = if (status is AgentStatus.NetworkWait) Modifier.weight(1f) else Modifier,
            )
        }
    }
}

@Composable
private fun LocalModelProgressContent(
    label: String,
    percent: Int?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (percent != null) {
                Text(
                    text = stringResource(R.string.chat_agent_status_progress_percent, percent),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (percent != null) {
            val targetProgress = (percent.coerceIn(0, 100) / 100f)
            val animatedProgress by animateFloatAsState(
                targetValue = targetProgress,
                animationSpec = tween(durationMillis = 300),
                label = "local_model_progress",
            )
            ExpressiveLinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth().testTag("agent_status_progress_bar"),
            )
        }
    }
}

@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow Arabic large text", widthDp = 320, fontScale = 1.5f, locale = "ar")
@Composable
private fun AgentStatusLocalModelProgressPreview() {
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
                    modifier = Modifier.padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AgentStatusIndicator(
                        status =
                            AgentStatus.ModelProgress(
                                LocalModelProgress.LoadingModel(
                                    model = "Qwen3.6-35B-A3B-UD-Q4_K_M",
                                    percent = 42,
                                ),
                            ),
                        orbListState = null,
                    )
                    AgentStatusIndicator(
                        status =
                            AgentStatus.ModelProgress(
                                LocalModelProgress.ProcessingPrompt(percent = 68),
                            ),
                        orbListState = null,
                    )
                    AgentStatusIndicator(
                        status =
                            AgentStatus.ModelProgress(
                                LocalModelProgress.ProcessingPrompt(percent = null),
                            ),
                        orbListState = null,
                    )
                    AgentStatusIndicator(
                        status = AgentStatus.NetworkWait(host = "api.example.com:443"),
                        orbListState = null,
                    )
                }
            }
        }
    }
}
