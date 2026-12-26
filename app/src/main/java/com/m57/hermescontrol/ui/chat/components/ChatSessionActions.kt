package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.chat.SuccessSnackbarVisuals
import com.m57.hermescontrol.ui.sessions.SessionsViewModel
import com.m57.hermescontrol.ui.sessions.components.DeleteSessionDialog
import com.m57.hermescontrol.ui.sessions.components.RenameSessionDialog
import com.m57.hermescontrol.ui.sessions.components.SessionActionItems
import com.m57.hermescontrol.ui.sessions.components.SessionActionMenu
import com.m57.hermescontrol.ui.sessions.resolveSessionProject

private val sessionActionsFactory = viewModelFactory { initializer { SessionsViewModel(actionsOnly = true) } }

/** An exact-session target, independent of whichever page (if any) History has loaded. */
@Composable
internal fun ChatSessionActions(
    owner: DataScope?,
    sessionId: String?,
    expanded: Boolean,
    onDismiss: () -> Unit,
    canCloseSession: Boolean,
    snackbar: SnackbarHostState,
    projects: List<ProjectInfo> = emptyList(),
    onRenamed: (DataScope, String, String) -> Unit,
    onArchived: (DataScope, String) -> Unit,
    onProjectChanged: (DataScope, String, String?) -> Unit = { _, _, _ -> },
) {
    val actions: SessionsViewModel = viewModel(key = "chatSessionActions", factory = sessionActionsFactory)
    val state by actions.uiState.collectAsStateWithLifecycle()
    var target by remember(owner, sessionId, expanded) { mutableStateOf<SessionInfo?>(null) }
    var didLoad by remember(owner, sessionId, expanded) { mutableStateOf(false) }
    var attempt by remember(owner, sessionId, expanded) { mutableIntStateOf(0) }
    var dialogTarget by remember(owner, sessionId) { mutableStateOf<SessionInfo?>(null) }
    var projectSheetTarget by remember(owner, sessionId) { mutableStateOf<SessionInfo?>(null) }
    val isBusy = state.isChangingHistory || state.isRenaming || state.deletingSessionIds.isNotEmpty()

    LaunchedEffect(owner, sessionId, expanded, attempt, isBusy) {
        if (owner == null || sessionId == null || !expanded || isBusy) return@LaunchedEffect
        didLoad = false
        target = null
        val loadedSession = actions.readActionTarget(sessionId, owner)
        target = loadedSession
        didLoad = true
        if (loadedSession != null) {
            onProjectChanged(owner, sessionId, loadedSession.project_id)
        }
    }
    LaunchedEffect(owner, sessionId, canCloseSession) {
        if (!canCloseSession || actions.uiState.value.sessionToDeleteConfirm != sessionId) actions.cancelDeleteSession()
        if (actions.uiState.value.renamingSessionId != sessionId) actions.closeRenameDialog()
    }

    val feedback = state.historyFeedback
    val message =
        feedback?.let {
            if (it.messageArg != null) {
                stringResource(it.messageRes, it.messageArg)
            } else {
                stringResource(it.messageRes)
            }
        }
    val undoLabel = stringResource(R.string.sessions_undo_action)
    LaunchedEffect(owner, feedback, message, undoLabel) {
        if (owner == null || feedback == null || message == null ||
            AuthManager.currentDataScope() != owner
        ) {
            return@LaunchedEffect
        }
        val result =
            snackbar.showSnackbar(
                SuccessSnackbarVisuals(
                    message = message,
                    actionLabel = if (feedback.canUndo) undoLabel else null,
                    withDismissAction = true,
                ),
            )
        if (result == SnackbarResult.ActionPerformed) {
            actions.undoHistoryChange(feedback.id)
        } else {
            actions.dismissHistoryFeedback(feedback.id)
        }
    }
    val errorOrNotice = state.toastMessage
    LaunchedEffect(owner, errorOrNotice) {
        if (errorOrNotice != null) {
            snackbar.showSnackbar(errorOrNotice)
            actions.clearToast()
        }
    }

    if (owner == null || sessionId == null) return
    val loaded = target
    SessionActionMenu(expanded = expanded, onDismiss = onDismiss) {
        when {
            isBusy || !didLoad -> {
                val status =
                    if (isBusy) R.string.chat_session_actions_updating else R.string.chat_session_actions_loading
                Text(
                    text = stringResource(status),
                    modifier = Modifier.padding(LocalSpacing.current.lg),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            loaded == null -> {
                Text(
                    text = stringResource(R.string.chat_session_actions_unavailable),
                    modifier = Modifier.padding(LocalSpacing.current.lg),
                    style = MaterialTheme.typography.bodyMedium,
                )
                DropdownMenuItem(text = { Text(stringResource(R.string.action_retry)) }, onClick = { attempt++ })
            }

            else -> {
                val namedProject =
                    remember(loaded, projects) {
                        resolveSessionProject(loaded, projects)?.takeIf { it.id != null }
                    }
                val canChooseProject = projects.isNotEmpty() || namedProject != null
                SessionActionItems(
                    title = loaded.title.orEmpty(),
                    onDismiss = onDismiss,
                    isDeleting = false,
                    onRename = {
                        dialogTarget = loaded
                        actions.openRenameDialog(sessionId, loaded.title.orEmpty(), owner)
                    },
                    onDelete = {
                        dialogTarget = loaded
                        actions.requestDeleteSession(sessionId, owner)
                    },
                    isPinned = loaded.pinned == true,
                    onTogglePin = { actions.togglePin(loaded, owner) },
                    isArchived = loaded.archived == true,
                    onToggleArchive = { actions.toggleArchive(loaded, owner) { onArchived(owner, sessionId) } },
                    projectLabel = namedProject?.label,
                    projectColor = namedProject?.color,
                    onChooseProject = if (canChooseProject) ({ projectSheetTarget = loaded }) else null,
                    canCloseSession = canCloseSession,
                    canCloseSessionHint = stringResource(R.string.chat_session_actions_turn_busy),
                )
            }
        }
    }
    val projectTarget = projectSheetTarget
    if (projectTarget != null) {
        val currentProject =
            remember(projectTarget, projects) {
                resolveSessionProject(projectTarget, projects)?.takeIf { it.id != null }
            }
        ProjectMembershipSheet(
            projects = projects,
            selectedProjectId = currentProject?.id,
            hasAttachedProject = currentProject != null,
            onSelectProject = { project ->
                actions.setSessionProject(sessionId, project, owner) { storedProjectId ->
                    onProjectChanged(owner, sessionId, storedProjectId)
                }
            },
            onRemoveProject = {
                actions.setSessionProject(sessionId, null, owner) { storedProjectId ->
                    onProjectChanged(owner, sessionId, storedProjectId)
                }
            },
            onDismiss = { projectSheetTarget = null },
        )
    }
    val dialog = dialogTarget ?: return
    if (state.renamingSessionId == sessionId) {
        RenameSessionDialog(
            draft = state.renameDraft,
            isSaving = state.isRenaming,
            error = state.renameError,
            onDraftChange = actions::updateRenameDraft,
            onConfirm = {
                val title = state.renameDraft.trim()
                actions.renameSession(sessionId, title) { onRenamed(owner, sessionId, title) }
            },
            onDismiss = actions::closeRenameDialog,
        )
    }
    if (canCloseSession && state.sessionToDeleteConfirm == sessionId) {
        DeleteSessionDialog(dialog.title.orEmpty(), actions::confirmDeleteSession, actions::cancelDeleteSession)
    }
}
