package com.m57.hermescontrol.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.ViewKanban
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.data.ws.contract.InboxItem
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.StatusBadge
import com.m57.hermescontrol.ui.common.StatusBadgeType
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.listContentPadding
import com.m57.hermescontrol.ui.common.listItemSpacing
import com.m57.hermescontrol.ui.sessions.components.SessionLiveStatusIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    onOpenDrawer: () -> Unit,
    viewModel: InboxViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dataScope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.startObserving()
    }

    LaunchedEffect(dataScope) {
        viewModel.clearScopeOwnedState()
        if (dataScope != null) {
            viewModel.refresh()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (AuthManager.currentDataScope() != null) {
            viewModel.refresh(silent = true)
        }
    }

    ToastEffect(
        toastMessage = state.feedbackMessage,
        onClearToast = viewModel::clearFeedback,
    )

    InboxScreenScaffold(
        state = state,
        onOpenDrawer = onOpenDrawer,
        onRefresh = { viewModel.refresh() },
        onSelectTab = { viewModel.selectTab(it) },
        onSelectFilter = { viewModel.selectFilter(it) },
        onOpenSession = { sessionId, readOnly ->
            NavigationController.openChatSession(sessionId, readOnly = readOnly)
        },
        onOpenCronItem = { item ->
            if (item.unread && !item.running) {
                viewModel.markCronItemRead(item.sessionId, read = true)
            }
            NavigationController.openChatSession(item.sessionId, readOnly = item.running)
        },
        onToggleCronRead = { item ->
            viewModel.markCronItemRead(item.sessionId, read = item.unread)
        },
        onDismissAttention = { sessionId ->
            viewModel.dismissAttention(sessionId)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InboxScreenScaffold(
    state: InboxUiState,
    onOpenDrawer: () -> Unit,
    onRefresh: () -> Unit,
    onSelectTab: (TriageTab) -> Unit,
    onSelectFilter: (InboxFilter) -> Unit,
    onOpenSession: (sessionId: String, readOnly: Boolean) -> Unit,
    onOpenCronItem: (InboxItem) -> Unit,
    onToggleCronRead: (InboxItem) -> Unit,
    onDismissAttention: (String) -> Unit,
    nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
) {
    HermesScaffold(
        title = { Text(stringResource(R.string.screen_inbox)) },
        navigationIcon = NavIcon.Menu(onOpenDrawer),
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TriageTabs(
                activeTab = state.activeTab,
                inboxCount = state.totalInboxBadgeCount,
                agentsCount = state.agentsTotalCount,
                onSelectTab = onSelectTab,
            )

            when (state.activeTab) {
                TriageTab.INBOX -> {
                    UnifiedInboxContent(
                        state = state,
                        onSelectFilter = onSelectFilter,
                        onRetry = onRefresh,
                        onOpenSession = { sessionId -> onOpenSession(sessionId, false) },
                        onOpenCronItem = onOpenCronItem,
                        onToggleCronRead = onToggleCronRead,
                        onDismissAttention = onDismissAttention,
                        nowEpochSeconds = nowEpochSeconds,
                    )
                }

                TriageTab.AGENTS -> {
                    AgentsMonitorContent(
                        activeAgents = state.activeAgents,
                        processes = state.backgroundProcesses,
                        agentsSupported = state.agentsSupported,
                        isLoading = state.agentsLoading,
                        errorMessage = state.agentsErrorMessage,
                        onRetry = onRefresh,
                        onOpenSession = { sessionId -> onOpenSession(sessionId, false) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TriageTabs(
    activeTab: TriageTab,
    inboxCount: Int,
    agentsCount: Int,
    onSelectTab: (TriageTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    PrimaryTabRow(
        selectedTabIndex = activeTab.ordinal,
        modifier = modifier.fillMaxWidth().testTag("triage_tabs"),
    ) {
        Tab(
            selected = activeTab == TriageTab.INBOX,
            onClick = { onSelectTab(TriageTab.INBOX) },
            modifier = Modifier.testTag("triage_tab_inbox"),
            text = {
                TabLabelWithBadge(
                    label = stringResource(R.string.inbox_tab_inbox),
                    count = inboxCount,
                )
            },
            icon = { Icon(Icons.Filled.Inbox, contentDescription = null) },
        )
        Tab(
            selected = activeTab == TriageTab.AGENTS,
            onClick = { onSelectTab(TriageTab.AGENTS) },
            modifier = Modifier.testTag("triage_tab_agents"),
            text = {
                TabLabelWithBadge(
                    label = stringResource(R.string.inbox_tab_agents),
                    count = agentsCount,
                )
            },
            icon = { Icon(Icons.Filled.Memory, contentDescription = null) },
        )
    }
}

@Composable
private fun TabLabelWithBadge(
    label: String,
    count: Int,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count > 0) {
            Badge {
                Text(if (count > 99) "99+" else count.toString())
            }
        }
    }
}

@Composable
internal fun UnifiedInboxContent(
    state: InboxUiState,
    onSelectFilter: (InboxFilter) -> Unit,
    onRetry: () -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenCronItem: (InboxItem) -> Unit,
    onToggleCronRead: (InboxItem) -> Unit,
    onDismissAttention: (String) -> Unit,
    modifier: Modifier = Modifier,
    nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
) {
    val spacing = LocalSpacing.current
    val showAction = state.activeFilter == InboxFilter.ALL || state.activeFilter == InboxFilter.ACTION
    val showFinished = state.activeFilter == InboxFilter.ALL || state.activeFilter == InboxFilter.FINISHED
    val showCron =
        state.cronInboxSupported &&
            (state.activeFilter == InboxFilter.ALL || state.activeFilter == InboxFilter.CRON)

    val visibleAction = if (showAction) state.actionItems else emptyList()
    val visibleFinished = if (showFinished) state.finishedItems else emptyList()
    val visibleCron = if (showCron) state.cronItems else emptyList()
    val hasAnyVisible = visibleAction.isNotEmpty() || visibleFinished.isNotEmpty() || visibleCron.isNotEmpty()
    val hasAnyData = state.attentionItems.isNotEmpty() || state.cronItems.isNotEmpty()

    Column(modifier = modifier.fillMaxSize()) {
        InboxFilterRow(
            activeFilter = state.activeFilter,
            actionCount = state.actionItems.size,
            cronCount = state.cronUnreadCount,
            finishedCount = state.finishedItems.size,
            cronSupported = state.cronInboxSupported,
            onSelectFilter = onSelectFilter,
        )

        when {
            state.isLoading && !hasAnyData -> {
                SkeletonListState()
            }

            state.errorMessage != null && !hasAnyData -> {
                ErrorState(
                    message = state.errorMessage,
                    onRetry = onRetry,
                )
            }

            !hasAnyVisible -> {
                EmptyState(
                    icon = Icons.Filled.Inbox,
                    title = stringResource(R.string.inbox_empty_title),
                    subtitle = stringResource(R.string.inbox_empty_desc),
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().testTag("unified_inbox_list"),
                    contentPadding = listContentPadding,
                    verticalArrangement = listItemSpacing,
                ) {
                    if (visibleAction.isNotEmpty()) {
                        item(key = "section_action") {
                            SectionLabel(
                                text = stringResource(R.string.inbox_section_needs_action, visibleAction.size),
                            )
                        }
                        items(visibleAction, key = { "action_${it.sessionId}" }) { item ->
                            AttentionSessionCard(
                                item = item,
                                canDismiss = false,
                                onOpen = { onOpenSession(item.sessionId) },
                                onDismiss = {},
                            )
                        }
                    }

                    if (visibleFinished.isNotEmpty()) {
                        item(key = "section_finished") {
                            SectionLabel(
                                text = stringResource(R.string.inbox_section_finished, visibleFinished.size),
                                modifier = Modifier.padding(top = if (visibleAction.isNotEmpty()) spacing.sm else 0.dp),
                            )
                        }
                        items(visibleFinished, key = { "finished_${it.sessionId}" }) { item ->
                            AttentionSessionCard(
                                item = item,
                                canDismiss = true,
                                onOpen = { onOpenSession(item.sessionId) },
                                onDismiss = { onDismissAttention(item.sessionId) },
                            )
                        }
                    }

                    if (visibleCron.isNotEmpty()) {
                        item(key = "section_cron") {
                            SectionLabel(
                                text = stringResource(R.string.inbox_section_cron, visibleCron.size),
                                modifier =
                                    Modifier.padding(
                                        top =
                                            if (visibleAction.isNotEmpty() || visibleFinished.isNotEmpty()) {
                                                spacing.sm
                                            } else {
                                                0.dp
                                            },
                                    ),
                            )
                        }
                        items(visibleCron, key = { "cron_${it.sessionId}" }) { item ->
                            CronInboxItemCard(
                                item = item,
                                isTogglingRead = item.sessionId in state.pendingReadIds,
                                nowEpochSeconds = nowEpochSeconds,
                                onOpen = { onOpenCronItem(item) },
                                onToggleRead = { onToggleCronRead(item) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxFilterRow(
    activeFilter: InboxFilter,
    actionCount: Int,
    cronCount: Int,
    finishedCount: Int,
    cronSupported: Boolean,
    onSelectFilter: (InboxFilter) -> Unit,
) {
    val spacing = LocalSpacing.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = spacing.md, vertical = spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        FilterChip(
            selected = activeFilter == InboxFilter.ALL,
            onClick = { onSelectFilter(InboxFilter.ALL) },
            label = { Text(stringResource(R.string.inbox_filter_all)) },
        )
        FilterChip(
            selected = activeFilter == InboxFilter.ACTION,
            onClick = { onSelectFilter(InboxFilter.ACTION) },
            label = {
                val base = stringResource(R.string.inbox_filter_action)
                Text(if (actionCount > 0) "$base ($actionCount)" else base)
            },
        )
        if (cronSupported) {
            FilterChip(
                selected = activeFilter == InboxFilter.CRON,
                onClick = { onSelectFilter(InboxFilter.CRON) },
                label = {
                    val base = stringResource(R.string.inbox_filter_cron)
                    Text(if (cronCount > 0) "$base ($cronCount)" else base)
                },
            )
        }
        FilterChip(
            selected = activeFilter == InboxFilter.FINISHED,
            onClick = { onSelectFilter(InboxFilter.FINISHED) },
            label = {
                val base = stringResource(R.string.inbox_filter_finished)
                Text(if (finishedCount > 0) "$base ($finishedCount)" else base)
            },
        )
    }
}

@Composable
private fun AttentionSessionCard(
    item: AttentionSessionItem,
    canDismiss: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = LocalSpacing.current
    val containerColor =
        if (item.status.isWaiting) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("inbox_attention_${item.sessionId}")
                .clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (item.status.isWaiting) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(spacing.xs))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    SessionLiveStatusIndicator(liveStatus = item.status, sessionId = item.sessionId)
                    item.source?.takeIf { it.isNotBlank() }?.let { source ->
                        Text(
                            text = source,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val boardNeedsInput = item.liveWork?.boardNeedsInput ?: 0
                if (boardNeedsInput > 0) {
                    Spacer(modifier = Modifier.height(spacing.xs))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ViewKanban,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text =
                                pluralStringResource(
                                    R.plurals.inbox_attention_board_needs_input,
                                    boardNeedsInput,
                                    boardNeedsInput,
                                ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (canDismiss) {
                HermesTooltip(label = stringResource(R.string.inbox_action_dismiss)) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("inbox_dismiss_${item.sessionId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.inbox_action_dismiss),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CronInboxItemCard(
    item: InboxItem,
    isTogglingRead: Boolean,
    nowEpochSeconds: Long,
    onOpen: () -> Unit,
    onToggleRead: () -> Unit,
) {
    val spacing = LocalSpacing.current
    val unreadCd = stringResource(R.string.cron_inbox_unread_cd)
    val containerColor =
        if (item.unread) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("cron_inbox_item_${item.sessionId}")
                .clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(modifier = Modifier.padding(spacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                if (item.unread) {
                    Box(
                        modifier =
                            Modifier
                                .size(8.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape,
                                ).semantics { contentDescription = unreadCd },
                    )
                }
                Text(
                    text = item.jobName.ifBlank { item.jobId },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (item.unread) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatInboxRelativeTime(item.deliveredAt, nowEpochSeconds),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Spacer(modifier = Modifier.height(spacing.xs))

            val previewText =
                item.preview.trim().ifEmpty {
                    stringResource(R.string.cron_inbox_no_preview)
                }
            Text(
                text = previewText,
                style = MaterialTheme.typography.bodyMedium,
                color =
                    if (item.unread) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(spacing.xs))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    if (item.running) {
                        StatusBadge(
                            text = stringResource(R.string.cron_status_running),
                            status = StatusBadgeType.INFO,
                        )
                        Text(
                            text = stringResource(R.string.cron_inbox_running_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                }

                if (!item.running) {
                    val actionLabel =
                        if (item.unread) {
                            stringResource(R.string.cron_inbox_action_mark_read)
                        } else {
                            stringResource(R.string.cron_inbox_action_mark_unread)
                        }
                    HermesTooltip(label = actionLabel) {
                        IconButton(
                            onClick = onToggleRead,
                            enabled = !isTogglingRead,
                            modifier = Modifier.testTag("cron_inbox_toggle_${item.sessionId}"),
                        ) {
                            Icon(
                                imageVector =
                                    if (item.unread) {
                                        Icons.Filled.MarkEmailRead
                                    } else {
                                        Icons.Filled.MarkEmailUnread
                                    },
                                contentDescription = actionLabel,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun formatInboxRelativeTime(
    deliveredAtEpochSeconds: Double,
    nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
): String {
    if (deliveredAtEpochSeconds <= 0.0) return ""
    val delta = (nowEpochSeconds - deliveredAtEpochSeconds.toLong()).coerceAtLeast(0L)
    return when {
        delta < 60L -> stringResource(R.string.cron_inbox_just_now)
        delta < 3600L -> stringResource(R.string.cron_inbox_minutes_ago, (delta / 60L).toInt())
        delta < 86400L -> stringResource(R.string.cron_inbox_hours_ago, (delta / 3600L).toInt())
        else -> stringResource(R.string.cron_inbox_days_ago, (delta / 86400L).toInt())
    }
}

private val previewNow = 1_760_000_000L

private val previewInboxState =
    InboxUiState(
        activeTab = TriageTab.INBOX,
        cronInboxSupported = true,
        cronUnreadCount = 1,
        attentionItems =
            listOf(
                AttentionSessionItem(
                    sessionId = "sess-deploy",
                    title = "Deploy staging gateway",
                    status = SessionLiveStatus.WAITING_APPROVAL,
                    source = "chat",
                    lastActive = previewNow - 45.0,
                ),
                AttentionSessionItem(
                    sessionId = "sess-plan",
                    title = "Refactor auth middleware",
                    status = SessionLiveStatus.WAITING_CLARIFY,
                    source = "chat",
                    lastActive = previewNow - 240.0,
                ),
                AttentionSessionItem(
                    sessionId = "sess-board",
                    title = "Finance plan",
                    status = SessionLiveStatus.WAITING,
                    lastActive = previewNow - 480.0,
                    liveWork = LiveWorkCounts(boardCards = 3, boardNeedsInput = 1),
                ),
                AttentionSessionItem(
                    sessionId = "sess-tests",
                    title = "Nightly test sweep",
                    status = SessionLiveStatus.DONE,
                    source = "chat",
                    lastActive = previewNow - 900.0,
                ),
            ),
        cronItems =
            listOf(
                InboxItem(
                    sessionId = "cron-morning",
                    jobId = "job-1",
                    jobName = "Morning Brief",
                    deliveredAt = previewNow - 180.0,
                    preview = "3 open PRs, CI green on main, and 2 calendar events today.",
                    unread = true,
                    running = false,
                ),
                InboxItem(
                    sessionId = "cron-backup",
                    jobId = "job-2",
                    jobName = "Nightly Backup",
                    deliveredAt = previewNow - 7200.0,
                    preview = "Snapshot completed cleanly in 14s.",
                    unread = false,
                    running = false,
                ),
            ),
        activeAgents =
            listOf(
                ActiveAgentItem(
                    sessionId = "sess-deploy",
                    title = "Deploy staging gateway",
                    status = SessionLiveStatus.WAITING_APPROVAL,
                    source = "chat",
                    subagents = 2,
                    backgroundProcesses = 1,
                ),
                ActiveAgentItem(
                    sessionId = "sess-index",
                    title = "Codebase audit",
                    status = SessionLiveStatus.WORKING,
                    source = "chat",
                    subagents = 3,
                    backgroundProcesses = 0,
                ),
            ),
        backgroundProcesses =
            listOf(
                AgentProcessEntry(
                    ownerSessionId = "sess-deploy",
                    ownerTitle = "Deploy staging gateway",
                    processId = "proc-1",
                    command = "./gradlew assembleRelease --no-daemon",
                    status = "running",
                    uptimeSeconds = 142L,
                ),
                AgentProcessEntry(
                    ownerSessionId = "sess-index",
                    ownerTitle = "Codebase audit",
                    processId = "proc-2",
                    command = "pytest tests/gateway -q",
                    status = "running",
                    uptimeSeconds = 38L,
                ),
            ),
    )

@Preview(name = "Unified Inbox Light", showBackground = true, widthDp = 390, heightDp = 780)
@Composable
private fun UnifiedInboxLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            InboxScreenScaffold(
                state = previewInboxState,
                onOpenDrawer = {},
                onRefresh = {},
                onSelectTab = {},
                onSelectFilter = {},
                onOpenSession = { _, _ -> },
                onOpenCronItem = {},
                onToggleCronRead = {},
                onDismissAttention = {},
                nowEpochSeconds = previewNow,
            )
        }
    }
}

@Preview(name = "Unified Inbox Dark", showBackground = true, widthDp = 390, heightDp = 780)
@Composable
private fun UnifiedInboxDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            InboxScreenScaffold(
                state = previewInboxState,
                onOpenDrawer = {},
                onRefresh = {},
                onSelectTab = {},
                onSelectFilter = {},
                onOpenSession = { _, _ -> },
                onOpenCronItem = {},
                onToggleCronRead = {},
                onDismissAttention = {},
                nowEpochSeconds = previewNow,
            )
        }
    }
}

@Preview(name = "Agents Monitor Dark", showBackground = true, widthDp = 390, heightDp = 780)
@Composable
private fun AgentsMonitorDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            InboxScreenScaffold(
                state = previewInboxState.copy(activeTab = TriageTab.AGENTS),
                onOpenDrawer = {},
                onRefresh = {},
                onSelectTab = {},
                onSelectFilter = {},
                onOpenSession = { _, _ -> },
                onOpenCronItem = {},
                onToggleCronRead = {},
                onDismissAttention = {},
                nowEpochSeconds = previewNow,
            )
        }
    }
}

@Preview(name = "Unified Inbox Narrow FontScale", showBackground = true, widthDp = 320, fontScale = 1.5f)
@Composable
private fun UnifiedInboxNarrowPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            InboxScreenScaffold(
                state = previewInboxState,
                onOpenDrawer = {},
                onRefresh = {},
                onSelectTab = {},
                onSelectFilter = {},
                onOpenSession = { _, _ -> },
                onOpenCronItem = {},
                onToggleCronRead = {},
                onDismissAttention = {},
                nowEpochSeconds = previewNow,
            )
        }
    }
}
