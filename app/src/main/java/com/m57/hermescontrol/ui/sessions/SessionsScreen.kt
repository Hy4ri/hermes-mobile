package com.m57.hermescontrol.ui.sessions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.ChatScreen
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionTreeItem
import com.m57.hermescontrol.data.model.flattenSessionsWithBranches
import com.m57.hermescontrol.data.model.startable
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.chat.components.ProjectMembershipSheet
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SearchBar
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.StatCard
import com.m57.hermescontrol.ui.common.StatusBadge
import com.m57.hermescontrol.ui.common.StatusBadgeType
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.listItemSpacing
import com.m57.hermescontrol.ui.common.resolvedToastMessage
import com.m57.hermescontrol.ui.sessions.components.BranchRow
import com.m57.hermescontrol.ui.sessions.components.DeleteSessionDialog
import com.m57.hermescontrol.ui.sessions.components.PinnedSectionHeader
import com.m57.hermescontrol.ui.sessions.components.ProjectGroupHeader
import com.m57.hermescontrol.ui.sessions.components.RenameSessionDialog
import com.m57.hermescontrol.ui.sessions.components.SearchResultCard
import com.m57.hermescontrol.ui.sessions.components.SessionCard
import com.m57.hermescontrol.ui.sessions.components.SessionsBulkActionBar
import com.m57.hermescontrol.ui.sessions.components.SessionsStatsRow
import com.m57.hermescontrol.ui.sessions.components.automationGroups
import com.m57.hermescontrol.ui.sessions.components.sourceLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveFilledTonalButton as FilledTonalButton
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Auto-load the next history page when the user scrolls to within this many
 * items of the end — a pre-load buffer so paging feels continuous.
 */
private const val AUTO_LOAD_THRESHOLD = 6
private const val AGE_TICK_MS = 60_000L

/**
 * Builds an annotated string with search term highlighting.
 */
private fun highlightText(
    text: String,
    query: String,
    highlightBackground: Color,
    highlightForeground: Color,
): AnnotatedString =
    buildAnnotatedString {
        if (query.isBlank()) {
            append(text)
            return@buildAnnotatedString
        }
        val lowerText = text.lowercase()
        val lowerQuery = query.lowercase()
        var currentIndex = 0
        while (currentIndex < text.length) {
            val matchIndex = lowerText.indexOf(lowerQuery, currentIndex)
            if (matchIndex == -1) {
                append(text.substring(currentIndex))
                break
            }
            if (matchIndex > currentIndex) {
                append(text.substring(currentIndex, matchIndex))
            }
            withStyle(
                SpanStyle(
                    background = highlightBackground,
                    color = highlightForeground,
                    fontWeight = FontWeight.Bold,
                ),
            ) {
                append(text.substring(matchIndex, matchIndex + query.length))
            }
            currentIndex = matchIndex + query.length
        }
    }

internal fun displayedSessions(state: SessionsUiState): List<SessionTreeItem> =
    if (state.isSearchMode) {
        state.searchResults
            .map { result -> result.toSessionInfo() }
            .filter { session ->
                state.activeSourceFilter?.let { session.source?.lowercase() == it } ?: true
            }.map { session ->
                SessionTreeItem(
                    session = session,
                    depth = 0,
                    branchStem = null,
                    // Null falls through to the localized "Untitled" at render time.
                    displayTitle =
                        session.title?.takeIf(String::isNotBlank)
                            ?: session.display_name?.takeIf(String::isNotBlank)
                            ?: session.preview?.takeIf(String::isNotBlank)?.take(80),
                )
            }
    } else {
        flattenSessionsWithBranches(state.displaySessions)
    }

@Composable
private fun SessionTreeItem.resolvedDisplayTitle(): String =
    displayTitle?.takeIf(String::isNotBlank)
        ?: branchNumber?.let { stringResource(R.string.sessions_branch_label, it) }
        ?: stringResource(R.string.history_untitled)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SessionsScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    viewModel: SessionsViewModel = viewModel { SessionsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val spacing = LocalSpacing.current
    val statusColors = LocalHermesStatusColors.current
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer

    var expandedAutomationGroups by remember { mutableStateOf(emptySet<String>()) }
    var projectPickerSession by remember { mutableStateOf<SessionInfo?>(null) }
    val activeProjects = remember(state.projects) { state.projects.filterNot { it.isArchived } }

    val sessionsToDisplay =
        remember(
            state.isSearchMode,
            state.searchQuery,
            state.sessions,
            state.showHidden,
            state.searchResults,
            state.sourceFilter,
            state.projectFilter,
            state.projects,
        ) {
            displayedSessions(state)
        }

    val pinnedItems =
        remember(
            state.isSearchMode,
            state.pinnedSessions,
            state.showHidden,
        ) {
            if (state.isSearchMode) {
                emptyList()
            } else {
                flattenSessionsWithBranches(state.pinnedSessions, preserveOrder = true)
            }
        }

    val projectGroups =
        remember(sessionsToDisplay, state.projects, state.groupByProject) {
            if (state.groupByProject) groupSessionsByProject(sessionsToDisplay, state.projects) else emptyList()
        }

    val noProjectLabel = stringResource(R.string.sessions_project_none)
    val hasSelection = state.selectedIds.isNotEmpty()
    val loadedMessageCount = state.sessions.sumOf { it.message_count ?: 0 }
    val automationSessionGroups = remember(sessionsToDisplay) { automationGroups(sessionsToDisplay.map { it.session }) }
    val sessionItemsById = remember(sessionsToDisplay) { sessionsToDisplay.associateBy { it.session.id } }
    val visibleSessionIds =
        remember(sessionsToDisplay) {
            sessionsToDisplay.mapTo(linkedSetOf()) { it.session.id }
        }
    val allVisibleSessionsSelected =
        visibleSessionIds.isNotEmpty() && visibleSessionIds.all { it in state.selectedIds }
    val listPadding =
        PaddingValues(
            start = 12.dp,
            top = 8.dp,
            end = 12.dp,
            bottom = if (hasSelection) 72.dp else 8.dp,
        )

    LaunchedEffect(Unit) {
        viewModel.loadSessions()
    }

    DisposableEffect(Unit) {
        viewModel.startLiveStatusTracking()
        onDispose {
            viewModel.stopLiveStatusTracking()
            viewModel.clearHistoryFeedback()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.clearHistoryFeedback() }

    // Toast effect
    ToastEffect(
        toastMessage = resolvedToastMessage(state.toastRes, state.toastArgs, state.toastMessage),
        onClearToast = { viewModel.clearToast() },
    )

    // Empty-session cleanup dialog (issue #787)
    if (state.showEmptyCleanupDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.hideEmptyCleanupDialog() },
            title = { Text(stringResource(R.string.sessions_empty_cleanup_title)) },
            text = { Text(stringResource(R.string.sessions_empty_cleanup_message, state.emptyCount)) },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmEmptyCleanup() }) {
                    if (state.isCleaningEmpty) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.sessions_empty_cleanup_confirm))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.hideEmptyCleanupDialog() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // Prune dialog
    if (state.showPruneDialog) {
        val progress = state.pruneProgress
        val preview = state.prunePreview
        val canPrune = !state.isPruning && preview != 0
        val runPrune = {
            val days = state.pruneDays.toIntOrNull()
            if (days != null && days > 0) viewModel.pruneSessions(days)
        }
        AlertDialog(
            onDismissRequest = { viewModel.hidePruneDialog() },
            title = { Text(stringResource(R.string.sessions_prune_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.sessions_prune_desc))
                    Spacer(modifier = Modifier.height(spacing.md))
                    OutlinedTextField(
                        value = state.pruneDays,
                        onValueChange = viewModel::setPruneDays,
                        enabled = !state.isPruning,
                        label = { Text(stringResource(R.string.sessions_prune_days_label)) },
                        placeholder = { Text("7") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (canPrune) runPrune() }),
                    )
                    Spacer(modifier = Modifier.height(spacing.sm))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked = state.pruneIncludeArchived,
                            onCheckedChange = viewModel::setPruneIncludeArchived,
                            enabled = !state.isPruning,
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.sessions_prune_include_archived),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(R.string.sessions_prune_include_archived_help),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(spacing.sm))
                    Text(
                        text =
                            when {
                                progress != null -> {
                                    stringResource(
                                        R.string.sessions_prune_progress,
                                        progress.first,
                                        progress.second,
                                    )
                                }

                                state.isPrunePreviewLoading -> {
                                    stringResource(R.string.sessions_prune_preview_loading)
                                }

                                preview == null -> {
                                    ""
                                }

                                preview == 0 -> {
                                    stringResource(R.string.sessions_prune_preview_none)
                                }

                                else -> {
                                    stringResource(R.string.sessions_prune_preview, preview)
                                }
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color =
                            if (preview == 0) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                statusColors.warning
                            },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { runPrune() },
                    enabled = canPrune,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = statusColors.error,
                        ),
                ) {
                    if (state.isPruning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.sessions_prune_confirm))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.hidePruneDialog() }, enabled = !state.isPruning) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // Single-session delete confirmation dialog
    if (state.sessionToDeleteConfirm != null) {
        val sessionToDelete = state.sessionToDeleteConfirm
        val sessionTitle =
            state.sessions
                .find { it.id == sessionToDelete }
                ?.title
                ?.takeIf { it.isNotBlank() }
                ?: state.searchResults
                    .find { it.session_id == sessionToDelete }
                    ?.snippet
                    ?.let(::cleanSearchSnippet)
                    ?.take(80)
                ?: stringResource(R.string.history_untitled)
        DeleteSessionDialog(
            title = sessionTitle,
            onConfirm = viewModel::confirmDeleteSession,
            onDismiss = viewModel::cancelDeleteSession,
        )
    }

    // Bulk delete confirmation dialog
    if (state.showBulkDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelBulkDelete() },
            title = { Text(stringResource(R.string.sessions_bulk_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.sessions_bulk_delete_message,
                        state.selectedIds.size,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmBulkDelete() },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = statusColors.error,
                        ),
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelBulkDelete() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    state.renamingSessionId?.let { sessionId ->
        RenameSessionDialog(
            draft = state.renameDraft,
            isSaving = state.isRenaming,
            error = state.renameError,
            onDraftChange = viewModel::updateRenameDraft,
            onConfirm = { viewModel.renameSession(sessionId, state.renameDraft.trim()) },
            onDismiss = viewModel::closeRenameDialog,
        )
    }

    val projectTarget = projectPickerSession
    if (projectTarget != null) {
        val currentProject =
            remember(projectTarget, state.projects) {
                resolveSessionProject(projectTarget, state.projects)?.takeIf { it.id != null }
            }
        ProjectMembershipSheet(
            projects = activeProjects,
            selectedProjectId = currentProject?.id,
            hasAttachedProject = currentProject != null,
            onSelectProject = { project -> viewModel.setSessionProject(projectTarget.id, project) },
            onRemoveProject = { viewModel.setSessionProject(projectTarget.id, null) },
            onDismiss = { projectPickerSession = null },
        )
    }

    HermesScaffold(
        title = { Text(stringResource(R.string.screen_history)) },
        snackbarHost = {
            HistoryActionSnackbarHost(
                feedback = state.historyFeedback,
                onUndo = viewModel::undoHistoryChange,
                onDismiss = viewModel::dismissHistoryFeedback,
            )
        },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
        isRefreshing = state.isLoading,
        onRefresh = { viewModel.loadSessions(forceRefresh = true) },
        actions = {
            HermesIconButton(
                imageVector = Icons.Filled.Add,
                label = stringResource(R.string.content_desc_new_chat),
                onClick = { NavigationController.openNewChat() },
                modifier = Modifier.testTag("sessions_action_new_chat"),
            )
            if (state.hasHiddenSessions) {
                HermesIconButton(
                    imageVector =
                        if (state.showHidden) {
                            Icons.Filled.VisibilityOff
                        } else {
                            Icons.Filled.Visibility
                        },
                    label =
                        stringResource(
                            if (state.showHidden) {
                                R.string.sessions_hide_hidden
                            } else {
                                R.string.sessions_show_hidden
                            },
                        ),
                    onClick = { viewModel.toggleShowHidden() },
                    modifier = Modifier.testTag("sessions_action_toggle_hidden"),
                )
            }
        },
        modifier = modifier,
    ) {
        // Single scrolling column: search bar pinned on top, list fills below.
        // (The scaffold already applies top-bar padding via its inner Box, so we
        //  must NOT re-apply paddingValues here.)
        Column(modifier = Modifier.fillMaxSize()) {
            // Prune can take a while on large histories — show it's working.
            if (state.isPruning) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.md, vertical = spacing.sm)
                            .testTag("sessions_pruning_indicator"),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Text(
                        text = stringResource(R.string.sessions_pruning),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            LazyRow(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = spacing.sm),
                contentPadding = PaddingValues(horizontal = spacing.md),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                item {
                    FilterChip(
                        selected = state.section == HistorySection.CONVERSATIONS,
                        onClick = { viewModel.selectSection(HistorySection.CONVERSATIONS) },
                        label = { Text(stringResource(R.string.sessions_tab_conversations)) },
                        modifier = Modifier.testTag("history_tab_conversations"),
                    )
                }
                item {
                    FilterChip(
                        selected = state.section == HistorySection.AUTOMATIONS,
                        onClick = { viewModel.selectSection(HistorySection.AUTOMATIONS) },
                        label = { Text(stringResource(R.string.sessions_tab_automations)) },
                        modifier = Modifier.testTag("history_tab_automations"),
                    )
                }
                item {
                    FilterChip(
                        selected = state.showArchived,
                        onClick = { viewModel.toggleShowArchived() },
                        label = { Text(stringResource(R.string.sessions_tab_archived)) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (state.showArchived) Icons.Filled.Unarchive else Icons.Filled.Archive,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        },
                        modifier = Modifier.testTag("sessions_action_toggle_archived"),
                    )
                }
            }

            // Source chips: hidden until a loaded row actually carries that source.
            val sources = state.availableSources
            if (sources.size > 1) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().testTag("history_source_chips"),
                    contentPadding = PaddingValues(horizontal = spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    items(sources, key = { it }) { source ->
                        FilterChip(
                            selected = state.activeSourceFilter == source,
                            onClick = { viewModel.selectSourceFilter(source) },
                            label = { Text(sourceLabel(source)) },
                            modifier = Modifier.testTag("history_source_chip_$source"),
                        )
                    }
                }
            }

            // Project chips (issue #1526): only for projects present in the rows currently shown.
            val projectChoices = state.availableProjects
            if (state.section == HistorySection.CONVERSATIONS && projectChoices.size > 1) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().testTag("history_project_chips"),
                    contentPadding = PaddingValues(horizontal = spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    item(key = "group_toggle") {
                        FilterChip(
                            selected = state.groupByProject,
                            onClick = { viewModel.toggleGroupByProject() },
                            label = { Text(stringResource(R.string.sessions_group_by_project)) },
                            modifier = Modifier.testTag("history_group_by_project"),
                        )
                    }
                    items(projectChoices, key = { "project_${it.key}" }) { choice ->
                        FilterChip(
                            selected = state.activeProjectFilter == choice.key,
                            onClick = { viewModel.selectProjectFilter(choice.key) },
                            label = {
                                Text(
                                    if (choice.key == NO_PROJECT_KEY) {
                                        stringResource(R.string.sessions_project_none)
                                    } else {
                                        choice.key
                                    },
                                )
                            },
                            modifier = Modifier.testTag("history_project_chip_${choice.key}"),
                        )
                    }
                }
            }

            // ── Search + bulk toggle (always visible) ─────────────
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.md, vertical = spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchBar(
                    query = state.searchQuery,
                    onQueryChange = { viewModel.setSearchQuery(it) },
                    placeholder = stringResource(R.string.sessions_search_placeholder),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(spacing.sm))
                // This API operates on all history, so do not present it as scoped
                // to the Automations tab.
                if (state.section == HistorySection.CONVERSATIONS) {
                    BadgedBox(
                        badge = {
                            if (state.emptyCount > 0) {
                                Badge { Text("${state.emptyCount}") }
                            }
                        },
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.requestEmptyCleanup() },
                            enabled = state.emptyCount > 0,
                            contentPadding = PaddingValues(horizontal = spacing.md, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(spacing.xs))
                            Text(stringResource(R.string.sessions_empty_cleanup_desc))
                        }
                    }
                }
            }

            // List/state area takes all remaining height below the search bar.
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when {
                    state.isSearchMode -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            when {
                                state.isSearching && state.searchResults.isEmpty() -> {
                                    SkeletonListState()
                                }

                                state.searchError != null -> {
                                    ErrorState(
                                        message =
                                            state.searchError
                                                ?: stringResource(R.string.error_unknown),
                                        onRetry = { viewModel.setSearchQuery(state.searchQuery) },
                                    )
                                }

                                state.searchResults.isEmpty() -> {
                                    EmptyState(
                                        title = stringResource(R.string.sessions_search_empty_title),
                                        subtitle =
                                            stringResource(
                                                R.string.sessions_search_empty_desc,
                                                state.searchQuery,
                                            ),
                                        icon = Icons.Filled.Search,
                                    )
                                }

                                else -> {
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        Text(
                                            text =
                                                stringResource(
                                                    R.string.sessions_search_results_header,
                                                    state.searchResults.size,
                                                    state.searchQuery,
                                                ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(
                                                        horizontal = spacing.md,
                                                        vertical = spacing.sm,
                                                    ),
                                        )
                                        LazyColumn(
                                            modifier = Modifier.fillMaxSize(),
                                            contentPadding = listPadding,
                                            verticalArrangement = listItemSpacing,
                                        ) {
                                            items(sessionsToDisplay, key = { it.session.id }) { item ->
                                                val session = item.session
                                                SearchResultCard(
                                                    session = session,
                                                    query = state.searchQuery,
                                                    isSelecting = state.isSelecting,
                                                    isSelected = session.id in state.selectedIds,
                                                    isDeleting = session.id in state.deletingSessionIds,
                                                    liveStatus = state.statusFor(session.id),
                                                    highlightBackground = primaryContainer,
                                                    highlightForeground = onPrimaryContainer,
                                                    onCardClick = {
                                                        if (state.isSelecting) {
                                                            viewModel.toggleSessionSelection(session.id)
                                                        } else {
                                                            NavigationController.openChatSession(session.id)
                                                        }
                                                    },
                                                    onToggleSelection = {
                                                        viewModel.toggleSessionSelection(
                                                            session.id,
                                                        )
                                                    },
                                                    onSelect = {
                                                        viewModel.toggleSelecting()
                                                        viewModel.toggleSessionSelection(session.id)
                                                    },
                                                    onRename = {
                                                        viewModel.openRenameDialog(
                                                            session.id,
                                                            session.title.orEmpty(),
                                                        )
                                                    },
                                                    onDelete = { viewModel.requestDeleteSession(session.id) },
                                                )
                                            }
                                            if (state.searchHasMore) {
                                                item(key = "search_paging_footer") {
                                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                        state.searchLoadMoreError?.let { error ->
                                                            Text(error, color = MaterialTheme.colorScheme.error)
                                                        }
                                                        TextButton(
                                                            onClick = viewModel::loadMoreSearch,
                                                            enabled = !state.isLoadingMoreSearch,
                                                            modifier =
                                                                Modifier.fillMaxWidth().testTag(
                                                                    "search_load_more",
                                                                ),
                                                        ) {
                                                            if (state.isLoadingMoreSearch) {
                                                                CircularProgressIndicator(Modifier.size(20.dp))
                                                            } else {
                                                                Text(
                                                                    stringResource(
                                                                        if (state.searchLoadMoreError != null) {
                                                                            R.string.action_retry
                                                                        } else {
                                                                            R.string.history_load_more
                                                                        },
                                                                    ),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    state.isLoading && state.sessions.isEmpty() -> {
                        SkeletonListState()
                    }

                    state.errorMessage != null -> {
                        val errorMsg = state.errorMessage
                        ErrorState(
                            message = errorMsg ?: stringResource(R.string.error_unknown),
                            onRetry = { viewModel.loadSessions() },
                        )
                    }

                    state.sessions.isEmpty() && state.corruptStorageProfiles.isNotEmpty() -> {
                        ErrorState(
                            message =
                                stringResource(
                                    R.string.sessions_storage_corrupt,
                                    state.corruptStorageProfiles.sorted().joinToString(", "),
                                ),
                            onRetry = { viewModel.loadSessions(forceRefresh = true) },
                        )
                    }

                    state.sessions.isEmpty() && state.showArchived -> {
                        EmptyState(
                            title = stringResource(R.string.sessions_archived_empty_title),
                            subtitle = stringResource(R.string.sessions_archived_empty_desc),
                            icon = Icons.Filled.Archive,
                        )
                    }

                    state.sessions.isEmpty() -> {
                        EmptyState(
                            title =
                                stringResource(
                                    if (state.section == HistorySection.AUTOMATIONS) {
                                        R.string.sessions_automations_empty_title
                                    } else {
                                        R.string.history_empty_title
                                    },
                                ),
                            subtitle =
                                stringResource(
                                    if (state.section == HistorySection.AUTOMATIONS) {
                                        R.string.sessions_automations_empty_desc
                                    } else {
                                        R.string.history_empty_desc
                                    },
                                ),
                            icon = Icons.Filled.History,
                            actionLabel =
                                if (state.section == HistorySection.CONVERSATIONS) {
                                    stringResource(R.string.empty_action_start_chat)
                                } else {
                                    null
                                },
                            onAction = { NavigationController.navigateTo(ChatScreen) },
                        )
                    }

                    state.displaySessions.isEmpty() -> {
                        EmptyState(
                            title = stringResource(R.string.history_empty_title),
                            subtitle = stringResource(R.string.sessions_all_hidden_desc),
                            icon = Icons.Filled.VisibilityOff,
                            actionLabel = stringResource(R.string.sessions_show_hidden),
                            onAction = { viewModel.toggleShowHidden() },
                        )
                    }

                    else -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (state.corruptStorageProfiles.isNotEmpty()) {
                                Text(
                                    text =
                                        stringResource(
                                            R.string.sessions_storage_corrupt,
                                            state.corruptStorageProfiles.sorted().joinToString(", "),
                                        ),
                                    color = statusColors.warning,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(spacing.md),
                                )
                            }
                            // ── Stats row ───────────────────────────────────────
                            SessionsStatsRow(
                                total = state.total,
                                loadedMessageCount = loadedMessageCount,
                                section = state.section,
                                spacing = spacing,
                                statusColors = statusColors,
                                onPruneClick = { viewModel.showPruneDialog() },
                            )

                            // ── Session list ────────────────────────────────────
                            val listState = rememberLazyListState()
                            // Opening (or switching section) always starts at the top. Keyed items otherwise
                            // keep the old anchor row when fresher sessions land above it after the refresh.
                            var userScrolled by remember(state.section) { mutableStateOf(false) }
                            LaunchedEffect(state.section) {
                                snapshotFlow { listState.isScrollInProgress }.first { it }
                                userScrolled = true
                            }
                            val firstSessionId = sessionsToDisplay.firstOrNull()?.session?.id
                            LaunchedEffect(state.section, firstSessionId, userScrolled) {
                                if (!userScrolled && firstSessionId != null) listState.scrollToItem(0)
                            }
                            // Fluid infinite scroll: once the user reaches within
                            // AUTO_LOAD_THRESHOLD items of the end, pull the next
                            // page automatically. Driven by real scroll position
                            // (layoutInfo is snapshot state), so it recomputes on
                            // every scroll — not a frozen first-composition read.
                            val nearListEnd by remember {
                                derivedStateOf {
                                    val info = listState.layoutInfo
                                    val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                                    if (lastVisible < 0 || info.totalItemsCount == 0) {
                                        false
                                    } else if (info.totalItemsCount <= AUTO_LOAD_THRESHOLD) {
                                        lastVisible >= info.totalItemsCount - 1
                                    } else {
                                        lastVisible >= info.totalItemsCount - AUTO_LOAD_THRESHOLD
                                    }
                                }
                            }
                            LaunchedEffect(
                                nearListEnd,
                                state.isLoadingMore,
                                state.hasMore,
                                state.isSearchMode,
                            ) {
                                if (
                                    state.section == HistorySection.CONVERSATIONS &&
                                    nearListEnd &&
                                    !state.isLoadingMore &&
                                    state.hasMore &&
                                    !state.isSearchMode
                                ) {
                                    viewModel.loadMore()
                                }
                            }
                            // One clock for every row's "15m" age, re-read on each minute boundary.
                            val nowMillis by produceState(System.currentTimeMillis()) {
                                while (true) {
                                    delay(AGE_TICK_MS - value % AGE_TICK_MS)
                                    value = System.currentTimeMillis()
                                }
                            }
                            val sessionCard: @Composable (SessionTreeItem) -> Unit = { item ->
                                val session = item.session
                                val displayTitle = item.resolvedDisplayTitle()
                                val project =
                                    remember(session.project_id, session.cwd, session.git_repo_root, state.projects) {
                                        resolveSessionProject(session, state.projects)
                                    }
                                BranchRow(item = item) {
                                    SessionCard(
                                        session = session,
                                        displayTitle = displayTitle,
                                        branchStem = null,
                                        isFork = item.isFork,
                                        forkDepth = item.forkDepth,
                                        query = state.searchQuery,
                                        isSelecting = state.isSelecting,
                                        isSelected = session.id in state.selectedIds,
                                        isDeleting = session.id in state.deletingSessionIds,
                                        isPinned = session.pinned == true,
                                        isArchived = session.archived == true,
                                        historyActionsEnabled = !state.isChangingHistory,
                                        liveStatus = state.statusFor(session.id),
                                        liveWork = state.liveWork[session.id],
                                        project = project,
                                        nowMillis = nowMillis,
                                        highlightBackground = primaryContainer,
                                        highlightForeground = onPrimaryContainer,
                                        onCardClick = {
                                            if (state.isSelecting) {
                                                viewModel.toggleSessionSelection(session.id)
                                            } else {
                                                NavigationController.openChatSession(session.id)
                                            }
                                        },
                                        onToggleSelection = { viewModel.toggleSessionSelection(session.id) },
                                        onSelect = {
                                            viewModel.toggleSelecting()
                                            viewModel.toggleSessionSelection(session.id)
                                        },
                                        onRename = {
                                            viewModel.openRenameDialog(
                                                session.id,
                                                displayTitle,
                                            )
                                        },
                                        onTogglePin = { viewModel.togglePin(session.id) },
                                        onToggleArchive = { viewModel.toggleArchive(session.id) },
                                        onChooseProject = { projectPickerSession = session },
                                        onDelete = { viewModel.requestDeleteSession(session.id) },
                                    )
                                }
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = listPadding,
                                verticalArrangement = listItemSpacing,
                            ) {
                                if (state.section == HistorySection.AUTOMATIONS) {
                                    automationGroups(
                                        groups = automationSessionGroups,
                                        expandedGroups = expandedAutomationGroups,
                                        sessionItemsById = sessionItemsById,
                                        spacing = spacing,
                                        onToggleGroup = { groupKey ->
                                            expandedAutomationGroups =
                                                if (groupKey in expandedAutomationGroups) {
                                                    expandedAutomationGroups - groupKey
                                                } else {
                                                    expandedAutomationGroups + groupKey
                                                }
                                        },
                                        renderSessionCard = sessionCard,
                                    )
                                } else {
                                    if (pinnedItems.isNotEmpty() && !state.isSearchMode) {
                                        item(key = "pinned_header") {
                                            PinnedSectionHeader(
                                                count = pinnedItems.size,
                                                expanded = state.pinnedExpanded,
                                                onToggle = { viewModel.togglePinnedExpanded() },
                                            )
                                        }
                                        if (state.pinnedExpanded) {
                                            items(pinnedItems, key = { "pin_${it.session.id}" }) { item ->
                                                sessionCard(item)
                                            }
                                        }
                                        item(key = "history_header") {
                                            Text(
                                                text = stringResource(R.string.screen_history),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(vertical = spacing.xs),
                                            )
                                        }
                                    }
                                    if (state.groupByProject && !state.isSearchMode) {
                                        projectGroups.forEach { group ->
                                            val expanded = group.key !in state.collapsedProjectGroups
                                            item(key = "project_header_${group.key}") {
                                                ProjectGroupHeader(
                                                    label =
                                                        if (group.key ==
                                                            NO_PROJECT_KEY
                                                        ) {
                                                            noProjectLabel
                                                        } else {
                                                            group.key
                                                        },
                                                    color = group.color,
                                                    count = group.items.size,
                                                    expanded = expanded,
                                                    onToggle = { viewModel.toggleProjectGroup(group.key) },
                                                    onNewChat =
                                                        state.projects
                                                            .startable()
                                                            .firstOrNull { it.id == group.projectId }
                                                            ?.let { project ->
                                                                { NavigationController.openNewChat(project) }
                                                            },
                                                )
                                            }
                                            if (expanded) {
                                                items(
                                                    group.items,
                                                    key = { "project_${group.key}_${it.session.id}" },
                                                ) { item ->
                                                    sessionCard(item)
                                                }
                                            }
                                        }
                                    } else {
                                        items(sessionsToDisplay, key = { it.session.id }) { item ->
                                            sessionCard(item)
                                        }
                                    }
                                }

                                // Load more
                                if (state.hasMore || state.isLoadingMore) {
                                    item {
                                        Box(
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = spacing.sm),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (state.isLoadingMore) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(24.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                            } else {
                                                Text(
                                                    text = stringResource(R.string.history_load_more),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier =
                                                        Modifier
                                                            .testTag("load_more_sessions")
                                                            .clickable(role = Role.Button) {
                                                                viewModel.loadMore()
                                                            },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── Bulk action toolbar (animated) ──────────────────────────────────
        SessionsBulkActionBar(
            visible = state.isSelecting && hasSelection,
            allVisibleSessionsSelected = allVisibleSessionsSelected,
            selectedCount = state.selectedIds.size,
            isDeletingBulk = state.isDeletingBulk,
            spacing = spacing,
            statusColors = statusColors,
            onSelectAllToggle = {
                if (allVisibleSessionsSelected) {
                    viewModel.clearSelection()
                } else {
                    viewModel.selectAll(visibleSessionIds)
                }
            },
            onDeleteSelected = { viewModel.requestBulkDelete() },
        )
    }
}
