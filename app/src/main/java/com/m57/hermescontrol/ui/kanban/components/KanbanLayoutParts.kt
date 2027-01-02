package com.m57.hermescontrol.ui.kanban.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.KanbanBlockKind
import com.m57.hermescontrol.data.model.KanbanStatus
import com.m57.hermescontrol.theme.LocalHermesStatusColors

/** Localized column name for the well-known statuses; other names fall back to a capitalized raw name. */
@Composable
internal fun kanbanColumnLabel(name: String): String {
    val res =
        when (name.lowercase()) {
            KanbanStatus.TRIAGE -> R.string.kanban_column_triage
            KanbanStatus.TODO -> R.string.kanban_column_todo
            KanbanStatus.SCHEDULED -> R.string.kanban_column_scheduled
            KanbanStatus.READY -> R.string.kanban_column_ready
            KanbanStatus.RUNNING -> R.string.kanban_column_running
            KanbanStatus.BLOCKED -> R.string.kanban_column_blocked
            KanbanStatus.REVIEW -> R.string.kanban_column_review
            KanbanStatus.DONE -> R.string.kanban_column_done
            else -> null
        }
    return res?.let { stringResource(it) } ?: name.replaceFirstChar { it.uppercase() }
}

/** Localized workspace-kind name for the task detail meta row; unknown kinds pass through. */
@Composable
internal fun kanbanWorkspaceKindLabel(name: String): String =
    when (name.lowercase()) {
        "scratch" -> stringResource(R.string.kanban_workspace_scratch)
        "worktree" -> stringResource(R.string.kanban_workspace_worktree)
        "dir" -> stringResource(R.string.kanban_workspace_dir)
        else -> name
    }

/** Status dot and label color shared by a card and its column header; other statuses use the outline color. */
@Composable
internal fun kanbanStatusTone(status: String): Color {
    val statusColors = LocalHermesStatusColors.current
    return when (status.lowercase()) {
        KanbanStatus.READY -> statusColors.info
        KanbanStatus.RUNNING -> statusColors.success
        KanbanStatus.BLOCKED -> statusColors.error
        KanbanStatus.REVIEW -> statusColors.warning
        KanbanStatus.DONE -> statusColors.success
        else -> MaterialTheme.colorScheme.outline
    }
}

/**
 * A card's status label: a blocked card names why it is blocked, the same "Needs input" History and Agents show;
 * any other card shows its status.
 */
@Composable
internal fun kanbanCardStatusLabel(
    status: String,
    blockKind: String?,
): String =
    when (KanbanBlockKind.of(status, blockKind)) {
        KanbanBlockKind.NEEDS_INPUT -> stringResource(R.string.sessions_live_status_waiting)
        KanbanBlockKind.CAPABILITY -> stringResource(R.string.kanban_block_capability)
        KanbanBlockKind.TRANSIENT -> stringResource(R.string.sessions_live_status_failed)
        KanbanBlockKind.UNKNOWN, null -> status
    }.uppercase()

/**
 * The detail screen's status: the server status, then the block reason when there is one ("BLOCKED · NEEDS INPUT"),
 * so the screen that offers Unblock still says the card is blocked.
 */
@Composable
internal fun kanbanDetailStatusLabel(
    status: String,
    blockKind: String?,
): String {
    val kind = KanbanBlockKind.of(status, blockKind)
    return if (kind == null || kind == KanbanBlockKind.UNKNOWN) {
        status.uppercase()
    } else {
        stringResource(
            R.string.kanban_status_with_reason,
            kanbanColumnLabel(status).uppercase(),
            kanbanCardStatusLabel(status, blockKind),
        )
    }
}

/** A card's status color: waiting on the user is the warning color History uses for "Needs input". */
@Composable
internal fun kanbanCardStatusTone(
    status: String,
    blockKind: String?,
): Color {
    val kind = KanbanBlockKind.of(status, blockKind)
    val statusColors = LocalHermesStatusColors.current
    return when {
        kind?.needsUser == true -> statusColors.warning
        kind == KanbanBlockKind.TRANSIENT -> statusColors.error
        else -> kanbanStatusTone(status)
    }
}

/** Expanded column header title: full localized name plus the task count, one line. */
@Composable
internal fun KanbanColumnTitle(
    name: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = "${kanbanColumnLabel(name)} ($count)",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Collapsed column label: full localized name, rotated to read along the narrow rail. */
@Composable
internal fun KanbanCollapsedColumnLabel(
    name: String,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = kanbanColumnLabel(name),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.requiredWidth(maxHeight).rotate(90f),
        )
    }
}

/** Board selector tabs with explicit start padding so the first tab is fully visible at rest. */
@Composable
internal fun KanbanBoardTabs(
    boardNames: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    PrimaryScrollableTabRow(
        selectedTabIndex = selectedIndex,
        edgePadding = 16.dp,
        modifier = modifier,
    ) {
        boardNames.forEachIndexed { index, name ->
            Tab(
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                text = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}
