package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.chat.SuccessSnackbarVisuals
import com.m57.hermescontrol.ui.sessions.SessionsViewModel
import com.m57.hermescontrol.ui.sessions.components.DeleteSessionDialog
import com.m57.hermescontrol.ui.sessions.components.RenameSessionDialog
import com.m57.hermescontrol.ui.sessions.components.SessionActionItems
import com.m57.hermescontrol.ui.sessions.components.SessionActionMenu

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
    onRenamed: (DataScope, String, String) -> Unit,
    onArchived: (DataScope, String) -> Unit,
    projectName: String? = null,
    projects: List<com.m57.hermescontrol.data.model.ProjectInfo> = emptyList(),
    onAttach: (com.m57.hermescontrol.data.model.ProjectInfo) -> Unit = {},
    onDetach: () -> Unit = {},
    onRefreshProject: () -> Unit = {},
) {
    // Re-run the attachment adoption every time the sheet opens so open-time
    // ordering can never leave the row stale.
    LaunchedEffect(expanded) {
        android.util.Log.i("HermesProj", "sheet expanded=" + expanded)
        if (expanded) onRefreshProject()
    }
    val actions: SessionsViewModel = viewModel(key = "chatSessionActions", factory = sessionActionsFactory)
    val state by actions.uiState.collectAsStateWithLifecycle()
    var target by remember(owner, sessionId, expanded) { mutableStateOf<SessionInfo?>(null) }
    var didLoad by remember(owner, sessionId, expanded) { mutableStateOf(false) }
    var attempt by remember(owner, sessionId, expanded) { mutableIntStateOf(0) }
    var dialogTarget by remember(owner, sessionId) { mutableStateOf<SessionInfo?>(null) }
    val isBusy = state.isChangingHistory || state.isRenaming || state.deletingSessionIds.isNotEmpty()

    LaunchedEffect(owner, sessionId, expanded, attempt, isBusy) {
        if (owner == null || sessionId == null || !expanded || isBusy) return@LaunchedEffect
        didLoad = false
        target = null
        target = actions.readActionTarget(sessionId, owner)
        didLoad = true
    }
    LaunchedEffect(owner, sessionId, canCloseSession) {
        if (!canCloseSession || actions.uiState.value.sessionToDeleteConfirm != sessionId) actions.cancelDeleteSession()
        if (actions.uiState.value.renamingSessionId != sessionId) actions.closeRenameDialog()
    }

    val feedback = state.historyFeedback
    val message = feedback?.let { stringResource(it.messageRes) }
    val undoLabel = stringResource(R.string.sessions_undo_action)
    LaunchedEffect(owner, feedback, message, undoLabel) {
        if (owner == null || feedback == null || message == null ||
            AuthManager.currentDataScope() != owner
        ) {
            return@LaunchedEffect
        }
        val result =
            if (feedback.canUndo) {
                snackbar.showSnackbar(
                    SuccessSnackbarVisuals(
                        message = message,
                        actionLabel = undoLabel,
                        withDismissAction = true,
                    ),
                )
            } else {
                snackbar.showSnackbar(message)
            }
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
        loaded?.title?.takeIf { it.isNotBlank() }?.let { title ->
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .padding(horizontal = LocalSpacing.current.lg)
                        .padding(top = LocalSpacing.current.sm),
            )
        }
        var projectAddOpen by remember(expanded) { mutableStateOf(false) }
        DropdownMenuItem(
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.chat_session_project_section) +
                            " - " +
                            (projectName ?: stringResource(R.string.chat_session_project_none)),
                    )
                    Spacer(Modifier.weight(1f))
                    if (projectName == null) {
                        Text(
                            stringResource(R.string.chat_session_project_add),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { projectAddOpen = !projectAddOpen },
                        )
                    } else {
                        Text(
                            stringResource(R.string.chat_session_project_remove),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.clickable { onDetach() },
                        )
                    }
                }
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Workspaces,
                    contentDescription = null,
                )
            },
            onClick = { if (projectName == null) projectAddOpen = !projectAddOpen },
        )
        if (projectName == null && projectAddOpen) {
            projects.forEach { project ->
                DropdownMenuItem(
                    text = { Text(project.name) },
                    onClick = {
                        projectAddOpen = false
                        onAttach(project)
                    },
                )
            }
        }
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
                SessionActionItems(
                    title = loaded.title.orEmpty(),
                    showTitle = false,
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
                    canCloseSession = canCloseSession,
                    canCloseSessionHint = stringResource(R.string.chat_session_actions_turn_busy),
                )
            }
        }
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
