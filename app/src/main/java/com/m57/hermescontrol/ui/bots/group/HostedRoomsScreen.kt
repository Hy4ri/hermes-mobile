package com.m57.hermescontrol.ui.bots.group

import android.content.Intent
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedAttachmentManifestEntry
import com.m57.hermescontrol.data.ws.HostedEvent
import com.m57.hermescontrol.data.ws.HostedRoom
import com.m57.hermescontrol.data.ws.HostedRoomSnapshot
import com.m57.hermescontrol.data.ws.HostedTask
import com.m57.hermescontrol.data.ws.contract.HostedRoomMemberInput
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.bots.group.components.HostedRoomContextDialog
import com.m57.hermescontrol.ui.bots.group.components.HostedRoomMembersDialog
import com.m57.hermescontrol.ui.bots.group.components.contextLabel
import com.m57.hermescontrol.ui.chat.MarkdownText
import com.m57.hermescontrol.ui.chat.components.ChatScrollToBottomFab
import com.m57.hermescontrol.ui.chat.components.rememberChatScrollController
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.LoadingState
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.extractInitials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.Base64
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
fun HostedRoomsScreen(
    onBack: () -> Unit,
    initialRoomId: String? = null,
    viewModel: HostedRoomsViewModel = viewModel { HostedRoomsViewModel() },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pickAttachmentLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val read =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val cr = context.contentResolver
                            val mime = cr.getType(uri)
                            var name = "attachment"
                            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                                if (cursor.moveToFirst()) {
                                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                    if (idx >= 0) {
                                        cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { name = it }
                                    }
                                }
                            }
                            val bytes =
                                cr.openInputStream(uri)?.use { it.readBytes() }
                                    ?: error("Could not read file")
                            Triple(name, mime, bytes)
                        }
                    }
                read.fold(
                    onSuccess = { (name, mime, bytes) ->
                        viewModel.uploadAttachment(name, mime, bytes).onFailure { err ->
                            Toast
                                .makeText(
                                    context,
                                    err.message ?: "Attachment upload failed",
                                    Toast.LENGTH_SHORT,
                                ).show()
                        }
                    },
                    onFailure = { err ->
                        Toast.makeText(context, err.message ?: "Could not read file", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    var appliedInitialRoom by remember(initialRoomId) { mutableStateOf(false) }
    LaunchedEffect(initialRoomId, state.rooms) {
        if (initialRoomId != null && !appliedInitialRoom && state.rooms.any { it.roomId == initialRoomId }) {
            appliedInitialRoom = true
            viewModel.select(initialRoomId)
        }
    }
    LaunchedEffect(lifecycle, viewModel) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            combine(AuthManager.dataScopeFlow, HermesWsClient.connectionStatus) { dataScope, connection ->
                dataScope to connection
            }.collectLatest {
                viewModel.syncOwner()
                val gate = GroupsChangedGate()
                val kick = Channel<Unit>(Channel.CONFLATED)
                coroutineScope {
                    launch {
                        ChangeEventHub.groupsChanged.collect {
                            if (gate.shouldRead(it, viewModel.state.value.selectedRoomId)) kick.trySend(Unit)
                        }
                    }
                    while (true) {
                        viewModel.refresh()
                        val current = viewModel.state.value
                        val wait =
                            hostedPollIntervalMs(
                                backendPushes = current.snapshot?.changeEvents == true,
                                lastReadFailed = current.error != null,
                            )
                        withTimeoutOrNull(wait) { kick.receive() }
                    }
                }
            }
        }
    }
    var confirmLeave by remember(state.owner?.scopeKey, state.selectedRoomId) { mutableStateOf(false) }
    val requestBack: () -> Unit = {
        when {
            state.selectedRoomId == null -> onBack()
            state.pendingSend != null -> confirmLeave = true
            initialRoomId != null -> onBack()
            else -> viewModel.select(null)
        }
    }
    BackHandler(
        enabled = state.selectedRoomId != null && (initialRoomId == null || state.pendingSend != null),
        onBack = requestBack,
    )
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.hosted_leave_title)) },
            text = { Text(stringResource(R.string.hosted_leave_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    onBack()
                }) {
                    Text(stringResource(R.string.hosted_leave))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    HostedRoomsContent(
        state = state,
        onBack = requestBack,
        onRefresh = { scope.launch { viewModel.refresh() } },
        onSelect = viewModel::select,
        onSend = viewModel::send,
        onRetrySend = viewModel::retrySend,
        onDiscardSend = viewModel::cancelPendingSend,
        onStop = viewModel::stop,
        onContinueDiscussion = viewModel::continueDiscussion,
        onRenameRoom = viewModel::renameRoom,
        onPickAttachment = { pickAttachmentLauncher.launch(arrayOf("*/*")) },
        onRemoveStagedAttachment = viewModel::removeStagedAttachment,
        onDownloadAttachment = { eventId, entry ->
            scope.launch {
                viewModel.downloadAttachment(eventId, entry.attachmentId).fold(
                    onSuccess = { downloaded ->
                        val openResult =
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    val dir = File(context.cacheDir, "hosted-attachments").apply { mkdirs() }
                                    val safeName =
                                        downloaded.name
                                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                                            .ifBlank { downloaded.attachmentId }
                                    val file = File(dir, "${downloaded.attachmentId}_$safeName")
                                    file.writeBytes(Base64.getDecoder().decode(downloaded.dataBase64))
                                    FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file,
                                    )
                                }
                            }
                        openResult.fold(
                            onSuccess = { contentUri ->
                                val intent =
                                    Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(contentUri, downloaded.mime)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                runCatching { context.startActivity(intent) }.onFailure {
                                    Toast
                                        .makeText(
                                            context,
                                            resources.getString(R.string.hosted_attachment_no_viewer, downloaded.name),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                }
                            },
                            onFailure = { err ->
                                Toast
                                    .makeText(
                                        context,
                                        err.message ?: "Could not open attachment",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                            },
                        )
                    },
                    onFailure = { err ->
                        Toast.makeText(context, err.message ?: "Attachment download failed", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        },
        onRetry = viewModel::retry,
        onApprove = viewModel::approve,
        onLoadContext = viewModel::loadContext,
        onSaveContext = viewModel::saveContext,
        onLoadMembersEditor = viewModel::loadMembersEditor,
        onSaveMembers = viewModel::saveMembers,
    )
}

@Composable
internal fun HostedRoomsContent(
    state: HostedRoomsState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSelect: (String) -> Unit,
    onSend: (String) -> Unit,
    onRetrySend: () -> Unit,
    onDiscardSend: () -> Unit,
    onStop: () -> Unit,
    onRetry: (HostedTask) -> Unit,
    onApprove: (HostedTask, String) -> Unit,
    onLoadContext: suspend (HostedOwner, String) -> Result<HostedRoomSnapshot>,
    onSaveContext: suspend (HostedOwner, String, String, String, String?, String?, Boolean) -> Result<Unit>,
    onLoadMembersEditor: suspend (HostedOwner, String) -> Result<HostedMembersEditorLoad> = { _, _ ->
        Result.failure(IllegalStateException("Manage members is unavailable"))
    },
    onSaveMembers: suspend (
        HostedOwner,
        String,
        Int,
        List<HostedRoomMemberInput>,
        Boolean,
    ) -> Result<Unit> = { _, _, _, _, _ ->
        Result.failure(IllegalStateException("Manage members is unavailable"))
    },
    onContinueDiscussion: () -> Unit = {},
    onRenameRoom: suspend (HostedOwner, String, String) -> Result<Unit> = { _, _, _ ->
        Result.failure(IllegalStateException("Room rename is unavailable"))
    },
    onPickAttachment: () -> Unit = {},
    onRemoveStagedAttachment: (String) -> Unit = {},
    onDownloadAttachment: (eventId: String, entry: HostedAttachmentManifestEntry) -> Unit = { _, _ -> },
) {
    val spacing = LocalSpacing.current
    val contextScope = androidx.compose.runtime.rememberCoroutineScope()
    val contextOwner = state.owner
    val contextRoom = state.selectedRoomId
    var editorOpen by remember(contextOwner, contextRoom) { mutableStateOf(false) }
    var editorOpening by remember(contextOwner, contextRoom) { mutableLongStateOf(0L) }
    var editorSnapshot by remember(contextOwner, contextRoom) { mutableStateOf<HostedRoomSnapshot?>(null) }
    var editorLoading by remember(contextOwner, contextRoom) { mutableStateOf(false) }
    var editorSaving by remember(contextOwner, contextRoom) { mutableStateOf(false) }
    var editorError by remember(contextOwner, contextRoom) { mutableStateOf<String?>(null) }
    var membersEditorOpen by remember(contextOwner, contextRoom) { mutableStateOf(false) }
    var membersOpening by remember(contextOwner, contextRoom) { mutableLongStateOf(0L) }
    var membersLoad by remember(contextOwner, contextRoom) { mutableStateOf<HostedMembersEditorLoad?>(null) }
    var membersLoading by remember(contextOwner, contextRoom) { mutableStateOf(false) }
    var membersSaving by remember(contextOwner, contextRoom) { mutableStateOf(false) }
    var membersLoadError by remember(contextOwner, contextRoom) { mutableStateOf<String?>(null) }
    var membersSaveError by remember(contextOwner, contextRoom) { mutableStateOf<HostedMembersError?>(null) }
    var renameDialogOpen by remember(contextOwner, contextRoom) { mutableStateOf(false) }
    var renameDraft by remember(contextOwner, contextRoom) { mutableStateOf("") }
    var renameError by remember(contextOwner, contextRoom) { mutableStateOf<String?>(null) }
    var renameSaving by remember(contextOwner, contextRoom) { mutableStateOf(false) }
    val contextEnabled =
        contextOwner?.connected == true &&
            state.capabilities?.contextSupported == true &&
            state.snapshot?.room?.disbandedAt == null &&
            !state.busy &&
            !state.contextSaving &&
            !state.membersSaving
    val membersEditorAvailable =
        contextOwner?.connected == true &&
            state.capabilities?.membersUpdateSupported == true &&
            state.snapshot?.room?.let { it.disbandedAt == null && it.revision != null } == true
    val loadMembers: () -> Unit = {
        if (contextOwner != null && contextRoom != null) {
            membersEditorOpen = true
            membersOpening++
            val opening = membersOpening
            membersLoad = null
            membersLoading = true
            membersLoadError = null
            membersSaveError = null
            contextScope.launch {
                val result = onLoadMembersEditor(contextOwner, contextRoom)
                if (membersEditorOpen && membersOpening == opening) {
                    membersLoad = result.getOrNull()
                    membersLoadError = result.exceptionOrNull()?.message
                    membersLoading = false
                }
            }
        }
    }
    if (membersEditorOpen && contextOwner != null && contextRoom != null) {
        androidx.compose.runtime.key(contextOwner, contextRoom, membersOpening) {
            val loaded = membersLoad
            val activeRoom = loaded?.snapshot?.room
            val leadMemberId =
                (state.snapshot?.context ?: loaded?.snapshot?.context)
                    ?.takeIf { it.routing == "lead" }
                    ?.leadMemberId
            HostedRoomMembersDialog(
                room = activeRoom,
                leadMemberId = leadMemberId,
                profiles = loaded?.profiles.orEmpty(),
                seatableProfiles = loaded?.seatableProfiles,
                profilesLoadFailed = loaded?.profilesLoadFailed == true,
                loading = membersLoading,
                saving = membersSaving,
                error = membersSaveError ?: state.membersError,
                loadError = membersLoadError,
                roomBusy = !state.roomIdle,
                onDismiss = { if (!membersSaving) membersEditorOpen = false },
                onReload = loadMembers,
                onSave = { expectedRevision, members, retry ->
                    val opening = membersOpening
                    membersSaving = true
                    membersSaveError = null
                    contextScope.launch {
                        val result = onSaveMembers(contextOwner, contextRoom, expectedRevision, members, retry)
                        if (membersEditorOpen && membersOpening == opening) {
                            membersSaving = false
                            if (result.isSuccess) {
                                membersEditorOpen = false
                            } else {
                                membersSaveError =
                                    state.membersError ?: result.exceptionOrNull()?.let(::classifyHostedMembersError)
                            }
                        }
                    }
                },
            )
        }
    }
    val loadEditor: () -> Unit = {
        if (contextOwner != null && contextRoom != null) {
            editorOpen = true
            editorOpening++
            val opening = editorOpening
            editorSnapshot = null
            editorLoading = true
            editorError = null
            contextScope.launch {
                val result = onLoadContext(contextOwner, contextRoom)
                if (editorOpen && editorOpening == opening) {
                    editorSnapshot = result.getOrNull()
                    editorError = result.exceptionOrNull()?.message
                    editorLoading = false
                }
            }
        }
    }
    if (editorOpen && contextOwner != null && contextRoom != null) {
        androidx.compose.runtime.key(contextOwner, contextRoom, editorOpening) {
            HostedRoomContextDialog(
                context = editorSnapshot?.context,
                members = state.snapshot?.room?.members ?: editorSnapshot?.room?.members.orEmpty(),
                loading = editorLoading,
                saving = editorSaving,
                error = editorError,
                writable = contextEnabled,
                pendingContextSave = state.pendingContextSave,
                onDismiss = { if (!editorSaving) editorOpen = false },
                onReload = loadEditor,
                onSave = { purpose, notes, routing, leadMemberId ->
                    val opening = editorOpening
                    val retry = editorError != null
                    editorSaving = true
                    editorError = null
                    contextScope.launch {
                        val result =
                            onSaveContext(contextOwner, contextRoom, purpose, notes, routing, leadMemberId, retry)
                        if (editorOpen && editorOpening == opening) {
                            editorSaving = false
                            if (result.isSuccess) {
                                editorOpen = false
                            } else {
                                editorError = result.exceptionOrNull()?.message
                            }
                        }
                    }
                },
            )
        }
    }
    var draft by remember(state.owner?.scopeKey, state.selectedRoomId) { mutableStateOf("") }
    var confirmation by remember(state.owner, state.selectedRoomId) { mutableStateOf<Pair<HostedTask, String?>?>(null) }
    var confirmStop by remember(state.owner, state.selectedRoomId) { mutableStateOf(false) }
    var confirmDiscard by remember(state.owner, state.selectedRoomId) { mutableStateOf(false) }
    confirmation?.let { (task, choice) ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = {
                Text(
                    stringResource(
                        if (choice ==
                            null
                        ) {
                            R.string.hosted_retry_title
                        } else {
                            R.string.hosted_approval_title
                        },
                    ),
                )
            },
            text = {
                Text(
                    if (choice == null) {
                        stringResource(R.string.hosted_retry_warning)
                    } else {
                        listOf(task.memberId, task.approval?.command.orEmpty(), task.approval?.reason.orEmpty())
                            .filter(String::isNotBlank)
                            .joinToString("\n")
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmation = null
                        if (choice == null) onRetry(task) else onApprove(task, choice)
                    },
                    enabled =
                        state.writable &&
                            task in
                            state.snapshot
                                ?.driverStatus
                                ?.pendingActions
                                .orEmpty(),
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmation = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text(stringResource(R.string.hosted_stop_title)) },
            text = { Text(stringResource(R.string.hosted_stop_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmStop = false
                        onStop()
                    },
                    enabled = state.writable,
                ) {
                    Text(stringResource(R.string.hosted_stop_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmStop = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    if (confirmDiscard && state.pendingSend != null) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.hosted_discard_title)) },
            text = { Text(stringResource(R.string.hosted_discard_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        onDiscardSend()
                    },
                ) {
                    Text(stringResource(R.string.hosted_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    if (renameDialogOpen && contextOwner != null && contextRoom != null) {
        AlertDialog(
            onDismissRequest = { if (!renameSaving) renameDialogOpen = false },
            title = { Text(stringResource(R.string.hosted_rename_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    OutlinedTextField(
                        value = renameDraft,
                        onValueChange = {
                            renameDraft = it
                            renameError = null
                        },
                        label = { Text(stringResource(R.string.hosted_rename_label)) },
                        singleLine = true,
                        enabled = !renameSaving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    renameError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        renameSaving = true
                        renameError = null
                        contextScope.launch {
                            onRenameRoom(contextOwner, contextRoom, renameDraft).fold(
                                onSuccess = {
                                    renameSaving = false
                                    renameDialogOpen = false
                                },
                                onFailure = { err ->
                                    renameSaving = false
                                    renameError = err.message ?: "Could not rename room"
                                },
                            )
                        }
                    },
                    enabled = !renameSaving && renameDraft.isNotBlank(),
                ) {
                    Text(stringResource(R.string.hosted_rename_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameDialogOpen = false }, enabled = !renameSaving) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
    HermesScaffold(
        title = { Text(state.snapshot?.room?.name ?: stringResource(R.string.hosted_rooms_title)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
        onRefresh = onRefresh,
        isRefreshing = state.loading,
        actions = {
            if (contextRoom != null && state.capabilities?.renameSupported == true) {
                HermesIconButton(
                    imageVector = Icons.Default.Edit,
                    label = stringResource(R.string.hosted_rename_title),
                    onClick = {
                        renameDraft =
                            state.snapshot
                                ?.room
                                ?.name
                                .orEmpty()
                        renameError = null
                        renameDialogOpen = true
                    },
                    enabled = state.renameWritable && !renameDialogOpen,
                )
            }
            if (contextRoom != null && membersEditorAvailable) {
                HermesIconButton(
                    imageVector = Icons.Default.Group,
                    label = stringResource(R.string.hosted_members_manage),
                    onClick = loadMembers,
                    enabled = !membersEditorOpen && !state.membersSaving && !state.contextSaving,
                )
            }
            if (contextRoom != null && state.capabilities?.contextSupported == true) {
                HermesIconButton(
                    imageVector = Icons.Default.Settings,
                    label = stringResource(R.string.hosted_context_settings),
                    onClick = loadEditor,
                    enabled = contextEnabled && !editorOpen,
                )
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().consumeWindowInsets(padding).imePadding(),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            when {
                state.owner?.connected != true -> {
                    EmptyState(title = stringResource(R.string.hosted_offline), modifier = Modifier.fillMaxSize())
                }

                state.unsupported -> {
                    EmptyState(
                        title = stringResource(R.string.hosted_unavailable),
                        subtitle = stringResource(R.string.hosted_legacy_unchanged),
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                state.loading && state.capabilities == null -> {
                    LoadingState()
                }

                state.error != null && state.capabilities == null -> {
                    ErrorState(message = state.error, onRetry = onRefresh)
                }

                state.selectedRoomId == null -> {
                    if (state.error !=
                        null
                    ) {
                        Text(
                            state.error,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(spacing.md),
                        )
                    }
                    if (state.rooms.isEmpty()) {
                        EmptyState(
                            title = stringResource(R.string.hosted_rooms_empty),
                            subtitle = stringResource(R.string.hosted_rooms_setup),
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(horizontal = spacing.md),
                            verticalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            items(state.rooms, key = { it.roomId }) { room ->
                                HostedRoomListRow(room = room, onClick = { onSelect(room.roomId) })
                            }
                        }
                    }
                }

                else -> {
                    val target = state.snapshot?.driverStatus?.let(::hostedRoomTarget)
                    val pendingActions =
                        state.snapshot
                            ?.driverStatus
                            ?.pendingActions
                            .orEmpty()
                    state.snapshot?.context?.takeIf { state.capabilities?.contextSupported == true }?.let { confirmed ->
                        Column(
                            modifier = Modifier.padding(horizontal = spacing.md),
                            verticalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            if (confirmed.purpose.isNotBlank()) {
                                Text(
                                    confirmed.purpose,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (confirmed.routing == "lead") {
                                state.snapshot
                                    .room
                                    .members
                                    .orEmpty()
                                    .find { !it.memberId.isNullOrBlank() && it.memberId == confirmed.leadMemberId }
                                    ?.let { lead ->
                                        Text(
                                            stringResource(R.string.hosted_context_confirmed_lead, lead.contextLabel()),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                            }
                        }
                    }
                    if (state.error !=
                        null
                    ) {
                        Text(
                            state.error,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(spacing.md),
                        )
                    }
                    if (state.capabilities?.driver != true || state.snapshot?.driverStatus?.running != true) {
                        Text(
                            stringResource(R.string.hosted_read_only),
                            modifier = Modifier.padding(horizontal = spacing.md),
                        )
                    }
                    if (target != null && target.state != HostedRoomTargetState.UNAVAILABLE) {
                        HostedRoomTargetLine(
                            target = target,
                            modifier = Modifier.padding(horizontal = spacing.md),
                        )
                    }
                    key(state.owner, state.selectedRoomId) {
                        val listState = rememberLazyListState()
                        val scrollScope = rememberCoroutineScope()
                        val scrollController = rememberChatScrollController(listState, scrollScope)
                        val scrollConnection =
                            remember(listState, scrollController) {
                                object : NestedScrollConnection {
                                    override fun onPreScroll(
                                        available: Offset,
                                        source: NestedScrollSource,
                                    ): Offset {
                                        if (
                                            source == NestedScrollSource.UserInput &&
                                            available.y > 0f &&
                                            listState.canScrollBackward
                                        ) {
                                            scrollController.onUserScrollUp()
                                        }
                                        return Offset.Zero
                                    }
                                }
                            }
                        val tailKey =
                            remember(state.events, pendingActions) {
                                hostedRoomTailKey(
                                    events = state.events,
                                    pendingActions = pendingActions,
                                )
                            }

                        LaunchedEffect(scrollController) {
                            scrollController.observeUserScrollPosition()
                        }

                        LaunchedEffect(tailKey) {
                            scrollController.onTailChanged(
                                tailKey = tailKey,
                                messageCount = state.events.size,
                            )
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(
                                state = listState,
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .nestedScroll(scrollConnection)
                                        .padding(horizontal = spacing.md),
                                verticalArrangement = Arrangement.spacedBy(spacing.md),
                            ) {
                                item {
                                    HostedMemberProgress(
                                        driver = state.snapshot?.driverStatus,
                                        owner = state.owner,
                                        roomId = state.selectedRoomId,
                                    )
                                }
                                if (state.events.isEmpty()) {
                                    item { Text(stringResource(R.string.hosted_log_empty)) }
                                }
                                items(state.events, key = { it.seq }) { event ->
                                    HostedTimelineEvent(
                                        event = event,
                                        downloadingAttachmentIds = state.downloadingAttachmentIds,
                                        attachmentsSupported = state.capabilities?.attachmentsSupported == true,
                                        onDownloadAttachment = onDownloadAttachment,
                                    )
                                }
                                items(
                                    pendingActions,
                                    key = {
                                        "action:${it.kind}:${it.memberId}:${it.taskId}:${it.executionGeneration}:${it.requestId}"
                                    },
                                ) { task ->
                                    HostedPendingActionCard(
                                        task = task,
                                        writable = state.writable,
                                        onRetry = { confirmation = task to null },
                                        onApprove = { choice -> confirmation = task to choice },
                                    )
                                }
                            }

                            ChatScrollToBottomFab(
                                show =
                                    scrollController.showFab(
                                        state.events.isNotEmpty() || pendingActions.isNotEmpty(),
                                    ),
                                pendingCount = scrollController.pendingCount,
                                onScrollToBottom = { scrollController.resumeFollowing() },
                            )
                        }

                        state.pendingSend?.let { pending ->
                            HostedPendingSendCard(
                                text = pending.text,
                                attachmentCount = pending.attachments.size,
                                writable = state.writable,
                                onRetry = onRetrySend,
                                onDiscard = { confirmDiscard = true },
                            )
                        }
                        if (state.canContinueDiscussion) {
                            HostedContinueCard(
                                enabled = state.canContinueDiscussion,
                                onContinue = {
                                    scrollController.jumpToBottom()
                                    onContinueDiscussion()
                                },
                            )
                        }

                        HostedComposer(
                            draft = draft,
                            onDraftChange = { draft = it },
                            stagedAttachments = state.stagedAttachments,
                            uploading = state.uploadingAttachment,
                            writable = state.writable,
                            pendingSend = state.pendingSend != null,
                            attachmentsSupported = state.capabilities?.attachmentsSupported == true,
                            attachmentsWritable = state.attachmentsWritable,
                            onPickAttachment = onPickAttachment,
                            onRemoveStagedAttachment = onRemoveStagedAttachment,
                            onSend = {
                                scrollController.jumpToBottom()
                                onSend(draft)
                                draft = ""
                            },
                            canStop = state.writable && target?.canCancel == true,
                            onStop = { confirmStop = true },
                        )
                    }
                }
            }
        }
    }
}

/** One line for what the room is doing or waiting on, beside the live roster. */
@Composable
private fun HostedRoomTargetLine(
    target: HostedRoomTarget,
    modifier: Modifier = Modifier,
) {
    val label =
        stringResource(
            when (target.state) {
                HostedRoomTargetState.UNAVAILABLE -> R.string.hosted_read_only
                HostedRoomTargetState.IDLE -> R.string.hosted_target_idle
                HostedRoomTargetState.WORKING -> R.string.hosted_target_working
                HostedRoomTargetState.WAITING_APPROVAL -> R.string.hosted_target_waiting_approval
                HostedRoomTargetState.WAITING_RETRY -> R.string.hosted_target_waiting_retry
                HostedRoomTargetState.BLOCKED -> R.string.hosted_target_blocked
            },
        )
    val approvals =
        if (target.approvals > 0) {
            pluralStringResource(R.plurals.hosted_target_approvals, target.approvals, target.approvals)
        } else {
            null
        }
    val retries =
        if (target.retries > 0) {
            pluralStringResource(R.plurals.hosted_target_retries, target.retries, target.retries)
        } else {
            null
        }
    val cancellable =
        if (target.cancellable > 0) {
            pluralStringResource(R.plurals.hosted_target_cancellable, target.cancellable, target.cancellable)
        } else {
            null
        }
    val details = listOfNotNull(approvals, retries, cancellable).joinToString(" · ")
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(LocalSpacing.current.xs)) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color =
                if (target.hasAttention) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
        )
        if (details.isNotEmpty()) {
            Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun hostedActorKind(event: HostedEvent): String =
    (event.actor["kind"] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun hostedActorId(event: HostedEvent): String = (event.actor["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()

@Composable
private fun hostedActorLabel(event: HostedEvent): String {
    val kind = hostedActorKind(event)
    return when (kind) {
        "user" -> {
            stringResource(R.string.hosted_actor_you)
        }

        "gateway" -> {
            stringResource(R.string.hosted_actor_gateway)
        }

        "system" -> {
            stringResource(R.string.hosted_actor_system)
        }

        "member" -> {
            (event.actor["display_name"] as? JsonPrimitive)?.contentOrNull
                ?: (event.actor["profile"] as? JsonPrimitive)?.contentOrNull
                ?: hostedActorId(event).ifBlank { stringResource(R.string.hosted_actor_member) }
        }

        else -> {
            kind.replaceFirstChar { it.uppercase() }.ifBlank { stringResource(R.string.hosted_actor_member) }
        }
    }
}

@Composable
private fun hostedEventSummary(event: HostedEvent): String {
    val actor = hostedActorLabel(event)
    return when (event.kind) {
        "room.created" -> {
            stringResource(R.string.hosted_event_room_created)
        }

        "room.renamed" -> {
            val renamedTo = (event.payload["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            stringResource(R.string.hosted_event_renamed, renamedTo)
        }

        "room.continued" -> {
            stringResource(R.string.hosted_event_continued)
        }

        "room.activity" -> {
            when ((event.payload["status"] as? JsonPrimitive)?.contentOrNull) {
                "bounded" -> stringResource(R.string.hosted_event_bounded)
                "settled" -> stringResource(R.string.hosted_event_settled)
                else -> event.kind
            }
        }

        "room.stop_requested" -> {
            stringResource(R.string.hosted_event_stop_requested)
        }

        "turn.started" -> {
            stringResource(R.string.hosted_event_turn_started, actor)
        }

        "turn.settled" -> {
            stringResource(R.string.hosted_event_turn_settled, actor)
        }

        "turn.failed" -> {
            stringResource(R.string.hosted_event_turn_failed, actor)
        }

        "turn.cancelled" -> {
            stringResource(R.string.hosted_event_turn_cancelled, actor)
        }

        "turn.deferred" -> {
            stringResource(R.string.hosted_event_turn_deferred, actor)
        }

        "member.unavailable" -> {
            stringResource(R.string.hosted_event_member_unavailable, actor)
        }

        "room.routed", "room.assignment" -> {
            stringResource(R.string.hosted_event_routed)
        }

        "authority.claimed" -> {
            stringResource(R.string.hosted_event_authority_claimed)
        }

        "authority.lost" -> {
            stringResource(R.string.hosted_event_authority_lost)
        }

        else -> {
            event.kind
        }
    }
}

private fun hostedStatusIcon(event: HostedEvent): ImageVector =
    when {
        event.kind == "room.activity" &&
            (event.payload["status"] as? JsonPrimitive)?.contentOrNull == "bounded" -> {
            Icons.Filled.PauseCircle
        }

        event.kind == "room.activity" -> {
            Icons.Filled.CheckCircle
        }

        event.kind == "turn.started" || event.kind == "room.continued" -> {
            Icons.Filled.PlayArrow
        }

        event.kind == "turn.settled" -> {
            Icons.Filled.CheckCircle
        }

        event.kind == "turn.failed" || event.kind == "member.unavailable" || event.kind == "authority.lost" -> {
            Icons.Filled.ErrorOutline
        }

        event.kind == "room.stop_requested" || event.kind == "turn.cancelled" -> {
            Icons.Filled.StopCircle
        }

        else -> {
            Icons.Filled.Info
        }
    }

@Composable
private fun hostedStatusTint(event: HostedEvent): Color =
    when {
        event.kind == "turn.failed" || event.kind == "member.unavailable" || event.kind == "authority.lost" -> {
            MaterialTheme.colorScheme.error
        }

        event.kind == "turn.started" || event.kind == "room.continued" -> {
            MaterialTheme.colorScheme.primary
        }

        event.kind == "room.activity" &&
            (event.payload["status"] as? JsonPrimitive)?.contentOrNull == "bounded" -> {
            MaterialTheme.colorScheme.tertiary
        }

        else -> {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

/** Small initials chip that survives large font scales because the text is sized from dp. */
@Composable
private fun MemberInitials(
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val fontSize = with(LocalDensity.current) { (size * 0.36f).toSp() }
    Box(
        modifier =
            modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = extractInitials(name),
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun HostedRoomListRow(
    room: HostedRoom,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalSpacing.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Group,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(spacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = room.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (room.members.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.bots_group_members_count, room.members.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HostedTimelineEvent(
    event: HostedEvent,
    downloadingAttachmentIds: Set<String>,
    attachmentsSupported: Boolean,
    onDownloadAttachment: (String, HostedAttachmentManifestEntry) -> Unit,
) {
    val text = (event.payload["text"] as? JsonPrimitive)?.contentOrNull
    val attachments = parseHostedEventAttachments(event)
    val membersChanged = parseMembersChangedEvent(event)
    when {
        event.kind == "message.user" || event.kind == "message.member" -> {
            HostedMessageBubble(
                event = event,
                text = text,
                attachments = attachments,
                own = event.kind == "message.user",
                downloadingAttachmentIds = downloadingAttachmentIds,
                attachmentsSupported = attachmentsSupported,
                onDownloadAttachment = onDownloadAttachment,
            )
        }

        membersChanged != null -> {
            HostedMembersChangedNote(membersChanged)
        }

        else -> {
            HostedStatusEvent(event)
        }
    }
}

@Composable
private fun HostedMessageBubble(
    event: HostedEvent,
    text: String?,
    attachments: List<HostedAttachmentManifestEntry>,
    own: Boolean,
    downloadingAttachmentIds: Set<String>,
    attachmentsSupported: Boolean,
    onDownloadAttachment: (String, HostedAttachmentManifestEntry) -> Unit,
) {
    val spacing = LocalSpacing.current
    val label = hostedActorLabel(event)
    val bubbleColor =
        if (own) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor =
        if (own) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val shape =
        if (own) {
            RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp)
        } else {
            RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp)
        }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (own) Alignment.End else Alignment.Start,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            if (!own) MemberInitials(name = label, size = 24.dp)
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Surface(
            shape = shape,
            color = bubbleColor,
            modifier = Modifier.fillMaxWidth(0.92f),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                if (!text.isNullOrBlank()) {
                    MarkdownText(text = text, textColor = contentColor)
                }
                if (attachments.isNotEmpty()) {
                    HostedAttachmentChips(
                        eventId = event.eventId,
                        attachments = attachments,
                        downloadingAttachmentIds = downloadingAttachmentIds,
                        enabled = attachmentsSupported,
                        onDownloadAttachment = onDownloadAttachment,
                    )
                }
            }
        }
    }
}

@Composable
private fun HostedAttachmentChips(
    eventId: String,
    attachments: List<HostedAttachmentManifestEntry>,
    downloadingAttachmentIds: Set<String>,
    enabled: Boolean,
    onDownloadAttachment: (String, HostedAttachmentManifestEntry) -> Unit,
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(LocalSpacing.current.xs),
    ) {
        attachments.forEach { entry ->
            val downloading = entry.attachmentId in downloadingAttachmentIds
            AssistChip(
                onClick = { if (!downloading && enabled) onDownloadAttachment(eventId, entry) },
                enabled = !downloading && enabled,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.AttachFile,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text =
                            if (downloading) {
                                stringResource(R.string.hosted_attachment_downloading)
                            } else {
                                entry.name
                            },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun HostedStatusEvent(event: HostedEvent) {
    val tint = hostedStatusTint(event)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = hostedStatusIcon(event),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = hostedEventSummary(event),
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun HostedMembersChangedNote(summary: HostedMembersChangedSummary) {
    val lines =
        summary.removed.map { stringResource(R.string.hosted_members_removed, it) } +
            summary.added.map { stringResource(R.string.hosted_members_added, it) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        lines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun HostedPendingActionCard(
    task: HostedTask,
    writable: Boolean,
    onRetry: () -> Unit,
    onApprove: (String) -> Unit,
) {
    val spacing = LocalSpacing.current
    val approval = task.kind == "approval"
    Card(
        shape = RoundedCornerShape(16.dp),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (approval) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
            ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = if (approval) Icons.Filled.ErrorOutline else Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = task.memberId,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text =
                        stringResource(
                            if (approval) {
                                R.string.hosted_pending_approval
                            } else {
                                R.string.hosted_pending_retry
                            },
                        ),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            when (task.kind) {
                "retry" -> {
                    Text(
                        text = stringResource(R.string.hosted_retry_warning),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = onRetry, enabled = writable) {
                        Text(stringResource(R.string.hosted_retry_title))
                    }
                }

                "approval" -> {
                    task.approval
                        ?.command
                        ?.takeIf(String::isNotBlank)
                        ?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    task.approval
                        ?.reason
                        ?.takeIf(String::isNotBlank)
                        ?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        task.approval
                            ?.choices
                            .orEmpty()
                            .filter { it == "once" || it == "deny" }
                            .forEach { choice ->
                                TextButton(onClick = { onApprove(choice) }, enabled = writable) {
                                    Text(
                                        stringResource(
                                            if (choice == "once") {
                                                R.string.hosted_allow_once
                                            } else {
                                                R.string.hosted_deny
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

@Composable
private fun HostedPendingSendCard(
    text: String,
    attachmentCount: Int,
    writable: Boolean,
    onRetry: () -> Unit,
    onDiscard: () -> Unit,
) {
    val spacing = LocalSpacing.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.hosted_send_uncertain),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (text.isNotBlank()) {
                Text(text = text, style = MaterialTheme.typography.bodyMedium)
            }
            if (attachmentCount > 0) {
                Text(
                    text = stringResource(R.string.hosted_attach_file) + " × $attachmentCount",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                TextButton(onClick = onRetry, enabled = writable) {
                    Text(stringResource(R.string.hosted_resend_same))
                }
                TextButton(onClick = onDiscard) {
                    Text(stringResource(R.string.hosted_discard_send))
                }
            }
        }
    }
}

@Composable
private fun HostedContinueCard(
    enabled: Boolean,
    onContinue: () -> Unit,
) {
    val spacing = LocalSpacing.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Icon(
                imageVector = Icons.Filled.PauseCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = stringResource(R.string.hosted_continue_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onContinue, enabled = enabled) {
                Text(stringResource(R.string.hosted_continue_action))
            }
        }
    }
}

@Composable
private fun HostedComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    stagedAttachments: List<HostedAttachmentManifestEntry>,
    uploading: Boolean,
    writable: Boolean,
    pendingSend: Boolean,
    attachmentsSupported: Boolean,
    attachmentsWritable: Boolean,
    onPickAttachment: () -> Unit,
    onRemoveStagedAttachment: (String) -> Unit,
    onSend: () -> Unit,
    canStop: Boolean,
    onStop: () -> Unit,
) {
    val spacing = LocalSpacing.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        if (stagedAttachments.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                stagedAttachments.forEach { entry ->
                    InputChip(
                        selected = false,
                        onClick = { onRemoveStagedAttachment(entry.attachmentId) },
                        label = {
                            Text(
                                text = entry.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.hosted_attachment_remove),
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.sm, vertical = spacing.xs),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                if (attachmentsSupported) {
                    HermesIconButton(
                        imageVector = Icons.Filled.AttachFile,
                        label = stringResource(R.string.hosted_attach_file),
                        onClick = onPickAttachment,
                        enabled = attachmentsWritable,
                    )
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    placeholder = { Text(stringResource(R.string.hosted_composer_hint)) },
                    modifier = Modifier.weight(1f),
                    enabled = writable && !pendingSend,
                    maxLines = 5,
                    shape = RoundedCornerShape(20.dp),
                )
                HermesTooltip(stringResource(R.string.hosted_send)) {
                    FilledIconButton(
                        onClick = onSend,
                        enabled =
                            writable &&
                                !pendingSend &&
                                !uploading &&
                                (draft.isNotBlank() || stagedAttachments.isNotEmpty()),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.hosted_send),
                        )
                    }
                }
            }
        }
        if (canStop) {
            TextButton(
                onClick = onStop,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(
                    text = stringResource(R.string.hosted_stop),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

internal fun hostedRoomTailKey(
    events: List<HostedEvent>,
    pendingActions: List<HostedTask>,
): Any =
    listOf(
        events.lastOrNull()?.seq,
        events.size,
        pendingActions.map { task ->
            "${task.kind}:${task.memberId}:${task.taskId}:${task.executionGeneration}:${task.requestId}"
        },
    )

internal fun parseHostedEventAttachments(event: HostedEvent): List<HostedAttachmentManifestEntry> {
    val array = event.payload["attachments"] as? JsonArray ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = (obj["attachment_id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val kind = (obj["kind"] as? JsonPrimitive)?.contentOrNull ?: "file"
        val name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: id
        val size = (obj["size"] as? JsonPrimitive)?.longOrNull ?: 0L
        val mime = (obj["mime"] as? JsonPrimitive)?.contentOrNull ?: "application/octet-stream"
        HostedAttachmentManifestEntry(
            attachmentId = id,
            kind = kind,
            name = name,
            size = size,
            mime = mime,
        )
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun HostedRoomsUnsupportedPreview() {
    HostedRoomsContent(
        state = HostedRoomsState(owner = HostedOwner("preview", "default", 1, true), unsupported = true),
        onBack = {},
        onRefresh = {},
        onSelect = {},
        onSend = {},
        onRetrySend = {},
        onDiscardSend = {},
        onStop = {},
        onRetry = {},
        onApprove = {
            _,
            _,
            ->
        },
        onLoadContext = { _, _ -> Result.failure(IllegalStateException("Preview")) },
        onSaveContext = { _, _, _, _, _, _, _ -> Result.success(Unit) },
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Preview(showBackground = true, widthDp = 320, heightDp = 640, fontScale = 1.5f, locale = "ar")
@Composable
private fun HostedRoomComposerPreview() {
    val direction =
        if (LocalConfiguration.current.locales[0].language ==
            "ar"
        ) {
            LayoutDirection.Rtl
        } else {
            LayoutDirection.Ltr
        }
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        com.m57.hermescontrol.theme.HermesControlTheme(
            themePreference = com.m57.hermescontrol.theme.ThemePreference.DARK,
        ) {
            HostedRoomsContent(
                state =
                    HostedRoomsState(
                        owner = HostedOwner("preview", "default", 1, true),
                        capabilities =
                            com.m57.hermescontrol.data.ws
                                .HostedCapabilities(
                                    supported = true,
                                    driver = true,
                                    maxLogLimit = 100,
                                    continueSupported = true,
                                    attachmentsSupported = true,
                                ),
                        selectedRoomId = "room-preview",
                        events =
                            listOf(
                                HostedEvent(
                                    roomId = "room-preview",
                                    seq = 1L,
                                    eventId = "evt-user-1",
                                    kind = "message.user",
                                    actor =
                                        JsonObject(
                                            mapOf(
                                                "kind" to JsonPrimitive("user"),
                                                "id" to JsonPrimitive("m57"),
                                            ),
                                        ),
                                    payload =
                                        JsonObject(
                                            mapOf(
                                                "text" to
                                                    JsonPrimitive(
                                                        "Package the release notes and attach the changelog screenshot.",
                                                    ),
                                            ),
                                        ),
                                    createdAt = 1.0,
                                ),
                                HostedEvent(
                                    roomId = "room-preview",
                                    seq = 2L,
                                    eventId = "evt-member-1",
                                    kind = "message.member",
                                    actor =
                                        JsonObject(
                                            mapOf(
                                                "kind" to JsonPrimitive("member"),
                                                "id" to JsonPrimitive("Researcher"),
                                                "display_name" to JsonPrimitive("Researcher"),
                                            ),
                                        ),
                                    payload =
                                        JsonObject(
                                            mapOf(
                                                "text" to
                                                    JsonPrimitive(
                                                        "On it. I'll verify the version numbers before packaging.",
                                                    ),
                                                "attachments" to
                                                    JsonArray(
                                                        listOf(
                                                            JsonObject(
                                                                mapOf(
                                                                    "attachment_id" to JsonPrimitive("att-preview"),
                                                                    "kind" to JsonPrimitive("image"),
                                                                    "name" to JsonPrimitive("changelog.png"),
                                                                    "size" to JsonPrimitive(48_000),
                                                                    "mime" to JsonPrimitive("image/png"),
                                                                ),
                                                            ),
                                                        ),
                                                    ),
                                            ),
                                        ),
                                    createdAt = 2.0,
                                ),
                                HostedEvent(
                                    roomId = "room-preview",
                                    seq = 3L,
                                    eventId = "evt-activity-1",
                                    kind = "room.activity",
                                    actor =
                                        JsonObject(
                                            mapOf(
                                                "kind" to JsonPrimitive("gateway"),
                                                "id" to JsonPrimitive("gateway"),
                                            ),
                                        ),
                                    payload =
                                        JsonObject(
                                            mapOf(
                                                "status" to JsonPrimitive("bounded"),
                                                "discussion_event_id" to JsonPrimitive("evt-user-1"),
                                                "thread_id" to JsonPrimitive("thread-1"),
                                            ),
                                        ),
                                    createdAt = 3.0,
                                ),
                                HostedEvent(
                                    roomId = "room-preview",
                                    seq = 4L,
                                    eventId = "evt-turn-1",
                                    kind = "turn.started",
                                    actor =
                                        JsonObject(
                                            mapOf(
                                                "kind" to JsonPrimitive("member"),
                                                "id" to JsonPrimitive("Reviewer"),
                                                "display_name" to JsonPrimitive("Reviewer"),
                                            ),
                                        ),
                                    payload = JsonObject(emptyMap()),
                                    createdAt = 4.0,
                                ),
                                HostedEvent(
                                    roomId = "room-preview",
                                    seq = 5L,
                                    eventId = "evt-turn-2",
                                    kind = "turn.failed",
                                    actor =
                                        JsonObject(
                                            mapOf(
                                                "kind" to JsonPrimitive("member"),
                                                "id" to JsonPrimitive("Reviewer"),
                                                "display_name" to JsonPrimitive("Reviewer"),
                                            ),
                                        ),
                                    payload = JsonObject(emptyMap()),
                                    createdAt = 5.0,
                                ),
                            ),
                        stagedAttachments =
                            listOf(
                                HostedAttachmentManifestEntry(
                                    attachmentId = "att-staged",
                                    kind = "file",
                                    name = "release-notes.pdf",
                                    size = 120_000,
                                    mime = "application/pdf",
                                ),
                            ),
                        snapshot =
                            com.m57.hermescontrol.data.ws.HostedRoomSnapshot(
                                room =
                                    com.m57.hermescontrol.data.ws
                                        .HostedRoom("room-preview", "Hosted room"),
                                driverStatus =
                                    com.m57.hermescontrol.data.ws
                                        .HostedDriverStatus(
                                            running = true,
                                            maxRounds = 8,
                                            memberActivity =
                                                listOf(
                                                    com.m57.hermescontrol.data.ws.HostedMemberActivity(
                                                        memberId = "Researcher",
                                                        status = "running",
                                                        threadId = "thread-1",
                                                        roundIndex = 1,
                                                        startedAt = System.currentTimeMillis() / 1_000.0 - 12,
                                                        tool = "web_search",
                                                        progressAt = null,
                                                    ),
                                                    com.m57.hermescontrol.data.ws.HostedMemberActivity(
                                                        memberId = "Reviewer",
                                                        status = "queued",
                                                    ),
                                                ),
                                        ),
                            ),
                    ),
                onBack = {},
                onRefresh = {},
                onSelect = {},
                onSend = {},
                onRetrySend = {},
                onDiscardSend = {},
                onStop = {},
                onRetry = {},
                onApprove = { _, _ -> },
                onLoadContext = { _, _ -> Result.failure(IllegalStateException("Preview")) },
                onSaveContext = { _, _, _, _, _, _, _ -> Result.success(Unit) },
            )
        }
    }
}
