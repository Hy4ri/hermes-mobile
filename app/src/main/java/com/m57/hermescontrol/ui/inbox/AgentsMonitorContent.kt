package com.m57.hermescontrol.ui.inbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.ViewKanban
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.StatusBadge
import com.m57.hermescontrol.ui.common.StatusBadgeType
import com.m57.hermescontrol.ui.common.listContentPadding
import com.m57.hermescontrol.ui.common.listItemSpacing

@Composable
internal fun AgentsMonitorContent(
    activeAgents: List<ActiveAgentItem>,
    processes: List<AgentProcessEntry>,
    agentsSupported: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    onOpenSession: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalSpacing.current
    val hasAny = activeAgents.isNotEmpty() || processes.isNotEmpty()

    when {
        isLoading && !hasAny -> {
            SkeletonListState()
        }

        errorMessage != null && !hasAny -> {
            ErrorState(
                message = errorMessage,
                onRetry = onRetry,
            )
        }

        !hasAny -> {
            EmptyState(
                icon = Icons.Filled.Memory,
                title = stringResource(R.string.inbox_agents_empty_title),
                subtitle =
                    if (agentsSupported) {
                        stringResource(R.string.inbox_agents_empty_desc)
                    } else {
                        stringResource(R.string.inbox_agents_unsupported_desc)
                    },
            )
        }

        else -> {
            LazyColumn(
                modifier = modifier.fillMaxSize().testTag("agents_monitor_list"),
                contentPadding = listContentPadding,
                verticalArrangement = listItemSpacing,
            ) {
                if (activeAgents.isNotEmpty()) {
                    item(key = "section_active_agents") {
                        SectionLabel(
                            text = stringResource(R.string.inbox_agents_section_sessions, activeAgents.size),
                        )
                    }
                    items(activeAgents, key = { "agent_${it.sessionId}" }) { agent ->
                        ActiveAgentCard(
                            agent = agent,
                            onClick = { onOpenSession(agent.sessionId) },
                        )
                    }
                }

                if (processes.isNotEmpty()) {
                    item(key = "section_bg_processes") {
                        SectionLabel(
                            text = stringResource(R.string.inbox_agents_section_processes, processes.size),
                            modifier = Modifier.padding(top = if (activeAgents.isNotEmpty()) spacing.sm else 0.dp),
                        )
                    }
                    items(
                        processes,
                        key = { "proc_${it.ownerSessionId}_${it.processId}" },
                    ) { process ->
                        BackgroundProcessCard(
                            process = process,
                            onClick = {
                                if (process.ownerSessionId.isNotBlank()) {
                                    onOpenSession(process.ownerSessionId)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalSpacing.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(horizontal = spacing.xs, vertical = spacing.xs),
    )
}

@Composable
private fun ActiveAgentCard(
    agent: ActiveAgentItem,
    onClick: () -> Unit,
) {
    val spacing = LocalSpacing.current
    val (statusLabel, badgeType) = sessionStatusLabelAndType(agent.status)

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("active_agent_${agent.sessionId}")
                .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(modifier = Modifier.padding(spacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Text(
                    text = agent.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(text = statusLabel, status = badgeType)
            }

            Spacer(modifier = Modifier.height(spacing.xs))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                if (agent.subagents > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Groups,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text =
                                pluralStringResource(
                                    R.plurals.inbox_agents_subagent_count,
                                    agent.subagents,
                                    agent.subagents,
                                ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (agent.backgroundProcesses > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Terminal,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            text =
                                pluralStringResource(
                                    R.plurals.inbox_agents_process_count,
                                    agent.backgroundProcesses,
                                    agent.backgroundProcesses,
                                ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (agent.boardCards > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ViewKanban,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            text =
                                pluralStringResource(
                                    R.plurals.inbox_agents_board_count,
                                    agent.boardCards,
                                    agent.boardCards,
                                ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (agent.subagents == 0 && agent.backgroundProcesses == 0 && agent.boardCards == 0) {
                    Text(
                        text = agent.source?.takeIf { it.isNotBlank() } ?: agent.sessionId,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BackgroundProcessCard(
    process: AgentProcessEntry,
    onClick: () -> Unit,
) {
    val spacing = LocalSpacing.current
    val normalizedStatus = process.status.trim().lowercase()
    val badgeType =
        when (normalizedStatus) {
            "running", "active" -> StatusBadgeType.INFO
            "completed", "done", "exited" -> StatusBadgeType.SUCCESS
            "failed", "error", "killed" -> StatusBadgeType.ERROR
            else -> StatusBadgeType.WARNING
        }

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("agent_process_${process.processId}")
                .clickable(enabled = process.ownerSessionId.isNotBlank(), onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(spacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Filled.Terminal,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = process.command.ifBlank { stringResource(R.string.inbox_agents_unknown_command) },
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(
                    text = process.status.ifBlank { stringResource(R.string.cron_status_running) },
                    status = badgeType,
                )
            }

            Spacer(modifier = Modifier.height(spacing.xs))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = process.ownerTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatUptimeSeconds(process.uptimeSeconds),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun sessionStatusLabelAndType(status: SessionLiveStatus): Pair<String, StatusBadgeType> =
    when (status) {
        SessionLiveStatus.WAITING_APPROVAL -> {
            stringResource(R.string.sessions_live_status_approval) to StatusBadgeType.WARNING
        }

        SessionLiveStatus.WAITING_CLARIFY -> {
            stringResource(R.string.sessions_live_status_clarify) to StatusBadgeType.WARNING
        }

        SessionLiveStatus.WAITING -> {
            stringResource(R.string.inbox_status_waiting) to StatusBadgeType.WARNING
        }

        SessionLiveStatus.WORKING -> {
            stringResource(R.string.sessions_live_status_running) to StatusBadgeType.INFO
        }

        SessionLiveStatus.DONE -> {
            stringResource(R.string.inbox_status_finished) to StatusBadgeType.SUCCESS
        }

        SessionLiveStatus.FAILED -> {
            stringResource(R.string.inbox_status_failed) to StatusBadgeType.ERROR
        }
    }

internal fun formatUptimeSeconds(uptimeSeconds: Long): String {
    val safe = uptimeSeconds.coerceAtLeast(0L)
    return when {
        safe < 60L -> "${safe}s"
        safe < 3600L -> "${safe / 60L}m ${safe % 60L}s"
        else -> "${safe / 3600L}h ${(safe % 3600L) / 60L}m"
    }
}
