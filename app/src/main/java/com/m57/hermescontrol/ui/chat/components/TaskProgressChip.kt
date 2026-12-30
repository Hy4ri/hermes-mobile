package com.m57.hermescontrol.ui.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.ProcessInfo
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.ui.chat.SubagentIndicator
import com.m57.hermescontrol.ui.chat.TodoItem
import com.m57.hermescontrol.ui.chat.isUserTurnBoundary
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator

/**
 * Compact, glanceable progress strip shown above the chat timeline while work is
 * active. This replaces the old inline [TodoTaskCard] (removed per #942 follow-up):
 * instead of a duplicate card in the message list, the only persistent record is the
 * tool message itself, and this chip is the temporary "what is happening right now"
 * surface. Bound to the same hydrated [todos] / [indicators] state, so a resumed
 * session rebuilds it for free.
 *
 * Visibility is driven by [visible]; the caller keeps it true only while at least
 * one todo is incomplete or a subagent is running, and hides it automatically when
 * all work completes or is cancelled.
 *
 * The spinner shows only while [running]. A plan the agent left unfinished when its turn
 * ended (for example while a Kanban card waits on the user) keeps the chip, with a static
 * plan icon, so it never reads as work in progress.
 */
@Composable
internal fun TaskProgressChip(
    visible: Boolean,
    running: Boolean,
    todos: List<TodoItem>,
    indicators: List<SubagentIndicator>,
    processes: List<ProcessInfo>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        val display = computeChipDisplay(todos, indicators, processes)
        val layoutDirection = LocalLayoutDirection.current
        val label =
            buildString {
                if (display.hasTodos) {
                    append(stringResource(R.string.task_progress_count, display.currentTaskNumber, display.total))
                    display.currentTaskContent?.let {
                        append(" · ")
                        append(it)
                    }
                } else if (display.activeAgents > 0) {
                    append(
                        pluralStringResource(
                            R.plurals.task_progress_agent_running,
                            display.activeAgents,
                            display.activeAgents,
                        ),
                    )
                    if (display.activeAgents == 1 && !display.activeToolName.isNullOrBlank()) {
                        append(" · ")
                        append(display.activeToolName)
                    }
                }
                if (display.hasTodos && display.activeAgents > 0) {
                    append(" · ")
                    append(
                        pluralStringResource(
                            R.plurals.task_progress_agents,
                            display.activeAgents,
                            display.activeAgents,
                        ),
                    )
                }
                if (display.runningProcesses > 0) {
                    if (isNotEmpty()) append(" · ")
                    append(
                        pluralStringResource(
                            R.plurals.task_progress_processes,
                            display.runningProcesses,
                            display.runningProcesses,
                        ),
                    )
                }
            }

        Surface(
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onClick)
                    .testTag("task_progress_chip"),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            tonalElevation = 2.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (running) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = stringResource(R.string.task_progress_open_details),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier =
                        Modifier
                            .size(18.dp)
                            .scale(
                                scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f,
                                scaleY = 1f,
                            ),
                )
            }
        }
    }
}

/**
 * Pure, testable projection of the progress chip's data. The composable turns
 * this into a localized label; keeping the math here lets unit tests cover the
 * progress/resume/visibility rules without a Compose host.
 */
internal data class ChipDisplay(
    val hasTodos: Boolean,
    val currentTaskNumber: Int,
    val total: Int,
    val currentTaskContent: String?,
    val activeAgents: Int,
    val runningProcesses: Int = 0,
    val activeToolName: String? = null,
)

internal fun computeChipDisplay(
    todos: List<TodoItem>,
    indicators: List<SubagentIndicator>,
    processes: List<ProcessInfo> = emptyList(),
): ChipDisplay {
    // Select the task the chip should surface: prefer the in_progress one, then
    // fall back to the first unfinished/non-cancelled todo. Both the number and
    // the content are derived from THIS same selected item so they can never
    // disagree (e.g. a pending task 1 + in_progress task 2 must read "2/N · task2",
    // not "1/N · task2").
    val selectedIndex =
        todos.indexOfFirst { it.isInProgress }.let { idx ->
            if (idx >= 0) idx else todos.indexOfFirst { !it.isCompleted && !it.isCancelled }
        }
    val currentTaskNumber = if (selectedIndex >= 0) selectedIndex + 1 else todos.count { it.isCompleted }
    val selected = if (selectedIndex >= 0) todos[selectedIndex] else null
    val runningIndicators = indicators.filter { it.isRunning }
    val activeAgents = runningIndicators.size
    val activeToolName = if (activeAgents == 1) runningIndicators.first().latestToolName else null
    return ChipDisplay(
        hasTodos = todos.isNotEmpty(),
        currentTaskNumber = currentTaskNumber,
        total = todos.size,
        currentTaskContent = selected?.content,
        activeAgents = activeAgents,
        runningProcesses = processes.count { it.isRunning },
        activeToolName = activeToolName,
    )
}

/**
 * Whether the chip should be visible: there is at least one unfinished,
 * non-cancelled todo, or a subagent is still running. Cancelled/completed-only
 * state hides it.
 */
internal fun shouldShowProgressChip(
    todos: List<TodoItem>,
    indicators: List<SubagentIndicator>,
    processes: List<ProcessInfo> = emptyList(),
): Boolean =
    todos.any { !it.isCompleted && !it.isCancelled } ||
        indicators.any { it.isRunning } ||
        processes.any { it.isRunning }

/**
 * Whether the chip's work is actually running: the main turn, a subagent or a background process. Unfinished
 * todos alone are not running work: the agent may have ended its turn with them open (for example while its
 * Kanban card waits on the user). A turn that waits on the user's answer (approval, clarify, sudo, secret or vault
 * prompt) is not running either, although the gateway keeps it busy.
 */
internal fun isChipWorkRunning(
    state: ChatUiState,
    streaming: StreamingState,
): Boolean {
    val turnBusy =
        state.isMainTurnBusy ||
            state.isAgentTyping ||
            state.isSending ||
            streaming.streamingMessage != null ||
            streaming.isThinking ||
            streaming.isReasoning
    return (turnBusy && !state.isWaitingOnUserPrompt()) ||
        state.subagentIndicators.any { it.isRunning } ||
        state.backgroundProcesses.any { it.isRunning }
}

/**
 * A prompt card waits on the user: clarify, sudo, secret, vault, or an unanswered approval in the current turn.
 * Scans back from the newest message and stops at the turn boundary, because this runs on every streamed token.
 */
private fun ChatUiState.isWaitingOnUserPrompt(): Boolean {
    if (clarifyRequest != null || sudoPrompt != null || secretPrompt != null) return true
    if (vaultUnlockPrompt != null || vaultSaveLoginPrompt != null || vaultCodePrompt != null) return true
    for (i in messages.indices.reversed()) {
        val message = messages[i]
        if (message.isUserTurnBoundary()) return false
        // An expired approval only keeps its card for the rule proposal; nothing waits on it.
        if (message.approvalInfo?.expired == false) return true
    }
    return false
}
