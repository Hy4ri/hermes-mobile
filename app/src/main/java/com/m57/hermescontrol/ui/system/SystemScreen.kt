package com.m57.hermescontrol.ui.system

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.chat.MediaImageStore
import com.m57.hermescontrol.ui.common.ActionProgressDialog
import com.m57.hermescontrol.ui.common.ConfirmDialog
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.HermesUpdateConfirmationDialog
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.PressureBanner
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.resolvedToastMessage
import com.m57.hermescontrol.ui.common.selectPressureTrigger
import com.m57.hermescontrol.ui.config.ConfigActions
import com.m57.hermescontrol.ui.config.ConfigBody
import com.m57.hermescontrol.ui.config.ConfigViewModel
import com.m57.hermescontrol.ui.keys.KeysActions
import com.m57.hermescontrol.ui.keys.KeysBody
import com.m57.hermescontrol.ui.keys.KeysViewModel
import com.m57.hermescontrol.ui.logs.LogsActions
import com.m57.hermescontrol.ui.logs.LogsBody
import com.m57.hermescontrol.ui.logs.LogsViewModel
import com.m57.hermescontrol.ui.logs.shareLogs
import com.m57.hermescontrol.ui.system.components.HookCreateDialog
import com.m57.hermescontrol.ui.system.components.actionLogSection
import com.m57.hermescontrol.ui.system.components.checkpointsSection
import com.m57.hermescontrol.ui.system.components.credentialsSection
import com.m57.hermescontrol.ui.system.components.curatorSection
import com.m57.hermescontrol.ui.system.components.gatewaySection
import com.m57.hermescontrol.ui.system.components.hostSection
import com.m57.hermescontrol.ui.system.components.operationsSection
import com.m57.hermescontrol.ui.system.components.portalSection
import com.m57.hermescontrol.ui.system.components.shellHooksSection
import com.m57.hermescontrol.util.uploadMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SystemTab(
    @param:StringRes val labelRes: Int,
    val testTag: String,
) {
    OVERVIEW(R.string.system_tab_overview, "system_tab_overview"),
    LOGS(R.string.screen_logs, "system_tab_logs"),
    KEYS(R.string.screen_keys, "system_tab_keys"),
    CONFIG(R.string.screen_config, "system_tab_config"),
}

/** Staged SAF-picked backup archive for the restore flow (issue #786). */
private data class PendingImport(
    val uri: Uri,
    val name: String,
    val mime: String,
)

@Composable
fun SystemScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    initialTab: SystemTab = SystemTab.OVERVIEW,
    viewModel: SystemViewModel? = null,
) {
    val app = LocalContext.current.applicationContext as Application
    val resolvedViewModel = viewModel ?: viewModel { SystemViewModel(app) }
    val state by resolvedViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
    val tabState = rememberSaveableStateHolder()

    val logsViewModel: LogsViewModel = viewModel { LogsViewModel() }
    val keysViewModel: KeysViewModel = viewModel { KeysViewModel() }
    val configViewModel: ConfigViewModel = viewModel { ConfigViewModel() }

    val logsState by logsViewModel.uiState.collectAsStateWithLifecycle()
    val keysState by keysViewModel.uiState.collectAsStateWithLifecycle()
    val configState by configViewModel.uiState.collectAsStateWithLifecycle()

    var logsPauseScroll by remember { mutableStateOf(false) }
    var logsExportText by remember { mutableStateOf("") }

    val isRefreshing =
        when (selectedTab) {
            SystemTab.OVERVIEW -> state.isLoading
            SystemTab.LOGS -> logsState.isLoading
            SystemTab.KEYS -> keysState.isLoading
            SystemTab.CONFIG -> configState.isLoading
        }

    val onRefresh: () -> Unit = {
        when (selectedTab) {
            SystemTab.OVERVIEW -> resolvedViewModel.loadAll()
            SystemTab.LOGS -> logsViewModel.loadLogs(forceRefresh = true)
            SystemTab.KEYS -> keysViewModel.loadKeys(forceRefresh = true)
            SystemTab.CONFIG -> configViewModel.loadAll(forceRefresh = true)
        }
    }

    val navIcon =
        when {
            onBack != null -> NavIcon.Back(onBack)
            onOpenDrawer != null -> NavIcon.Menu(onOpenDrawer)
            else -> null
        }

    HermesScaffold(
        modifier = modifier,
        title = { Text(stringResource(R.string.screen_system)) },
        navigationIcon = navIcon,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        actions = {
            when (selectedTab) {
                SystemTab.OVERVIEW -> {}

                SystemTab.LOGS -> {
                    LogsActions(
                        pauseScroll = logsPauseScroll,
                        onTogglePause = { logsPauseScroll = !logsPauseScroll },
                        exportEnabled = logsExportText.isNotEmpty(),
                        onExport = { shareLogs(context, logsExportText) },
                    )
                }

                SystemTab.KEYS -> {
                    KeysActions(viewModel = keysViewModel)
                }

                SystemTab.CONFIG -> {
                    ConfigActions(viewModel = configViewModel)
                }
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTab.ordinal,
                edgePadding = 16.dp,
                modifier = Modifier.fillMaxWidth().testTag("system_tabs"),
            ) {
                SystemTab.entries.forEach { tab ->
                    Tab(
                        selected = tab == selectedTab,
                        onClick = { selectedTab = tab },
                        modifier = Modifier.heightIn(min = 48.dp).testTag(tab.testTag),
                        text = {
                            Text(
                                text = stringResource(tab.labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            tabState.SaveableStateProvider(selectedTab.name) {
                when (selectedTab) {
                    SystemTab.OVERVIEW -> {
                        SystemOverviewBody(
                            resolvedViewModel = resolvedViewModel,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    SystemTab.LOGS -> {
                        LogsBody(
                            viewModel = logsViewModel,
                            pauseScroll = logsPauseScroll,
                            onExportTextChange = { logsExportText = it },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    SystemTab.KEYS -> {
                        KeysBody(
                            viewModel = keysViewModel,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    SystemTab.CONFIG -> {
                        ConfigBody(
                            viewModel = configViewModel,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemOverviewBody(
    resolvedViewModel: SystemViewModel,
    modifier: Modifier = Modifier,
) {
    val state by resolvedViewModel.uiState.collectAsStateWithLifecycle()
    val spacing = LocalSpacing.current
    val uriHandler = LocalUriHandler.current

    LaunchedEffect(Unit) {
        resolvedViewModel.loadAll()
    }

    ToastEffect(
        toastMessage = resolvedToastMessage(state.toastRes, state.toastArgs, state.toastMessage),
        onClearToast = resolvedViewModel::clearToast,
    )

    // ── Backup import (issue #786) ────────────────────────────────────────
    val context = LocalContext.current
    val resources = LocalResources.current
    val importScope = rememberCoroutineScope()
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    val importPickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            importScope.launch {
                val meta =
                    runCatching {
                        context.contentResolver.uploadMetadata(uri, fallbackName = "backup.zip")
                    }
                meta.fold(
                    onSuccess = {
                        pendingImport = PendingImport(uri = uri, name = it.name, mime = it.mimeType)
                        resolvedViewModel.setImportFile(it.name)
                    },
                    onFailure = {
                        resolvedViewModel.showToast(resources.getString(R.string.system_file_read_failed, it.message))
                    },
                )
            }
        }

    // ── Confirmation dialogs ──────────────────────────────────────────────

    val updateConfirmation by resolvedViewModel.serverUpdate.confirmation.collectAsStateWithLifecycle()
    updateConfirmation?.let {
        HermesUpdateConfirmationDialog(
            confirmation = it,
            onDismiss = resolvedViewModel.serverUpdate::closeConfirmation,
            onConfirm = resolvedViewModel.serverUpdate::applyConfirmedUpdate,
            onOpenChat = NavigationController::openChatSession,
        )
    }
    ActionProgressDialog(
        controller = resolvedViewModel.serverUpdate.progress,
        title = stringResource(R.string.system_update_progress_title),
        onOpenChat = NavigationController::openChatSession,
    )
    ActionProgressDialog(
        controller = resolvedViewModel.migrationProgress,
        title = stringResource(R.string.system_migration_progress_title),
    )

    // Credential remove confirmation using ConfirmDialog
    var credToRemove by remember { mutableStateOf<Pair<String, Int>?>(null) }
    credToRemove?.let { (provider, index) ->
        ConfirmDialog(
            title = stringResource(R.string.system_credentials_remove_confirm_title),
            message = stringResource(R.string.system_credentials_remove_confirm_desc),
            onConfirm = {
                resolvedViewModel.removeCredential(provider, index)
                credToRemove = null
            },
            onDismiss = { credToRemove = null },
            confirmText = stringResource(R.string.action_delete),
            isDestructive = true,
            icon = Icons.Filled.Delete,
        )
    }

    // Prune checkpoints confirmation
    var pruneConfirm by remember { mutableStateOf(false) }
    if (pruneConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.system_checkpoints_prune_confirm_title),
            message = stringResource(R.string.system_checkpoints_prune_confirm_desc),
            onConfirm = {
                pruneConfirm = false
                resolvedViewModel.pruneCheckpoints()
            },
            onDismiss = { pruneConfirm = false },
            confirmText = stringResource(R.string.action_ok),
            isDestructive = true,
        )
    }

    // Restore confirmation
    var importConfirm by remember { mutableStateOf(false) }
    if (importConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.system_op_import_confirm_title),
            message = stringResource(R.string.system_op_import_confirm_desc),
            onConfirm = {
                importConfirm = false
                val pending = pendingImport
                pendingImport = null
                if (pending != null) {
                    resolvedViewModel.importArchive(pending.uri, context.contentResolver)
                }
            },
            onDismiss = { importConfirm = false },
            confirmText = stringResource(R.string.system_confirm_restore),
            isDestructive = true,
        )
    }

    // Hook creation modal (hoisted out of LazyColumn item)
    HookCreateDialog(
        isOpen = state.hookModalOpen,
        event = state.hookEvent,
        command = state.hookCommand,
        matcher = state.hookMatcher,
        timeout = state.hookTimeout,
        approve = state.hookApprove,
        isCreating = state.creatingHook,
        onEventChange = resolvedViewModel::updateHookEvent,
        onCommandChange = resolvedViewModel::updateHookCommand,
        onMatcherChange = resolvedViewModel::updateHookMatcher,
        onTimeoutChange = resolvedViewModel::updateHookTimeout,
        onApproveChange = resolvedViewModel::updateHookApprove,
        onCreate = resolvedViewModel::createHook,
        onDismiss = resolvedViewModel::toggleHookModal,
    )

    when {
        state.isLoading && state.stats == null && state.status == null -> {
            SkeletonListState()
        }

        state.errorMessage != null -> {
            ErrorState(
                message = state.errorMessage ?: stringResource(R.string.error_unknown),
                onRetry = { resolvedViewModel.loadAll() },
            )
        }

        state.stats == null && state.status == null -> {
            EmptyState(
                title = stringResource(R.string.system_empty_title),
                subtitle = stringResource(R.string.system_empty_desc),
            )
        }

        else -> {
            LazyColumn(
                modifier = modifier.fillMaxWidth(),
                contentPadding =
                    PaddingValues(
                        horizontal = spacing.md,
                        vertical = spacing.sm,
                    ),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                // Host-health advisory (issue #903): memory/disk pressure
                state.status?.let { s ->
                    if (selectPressureTrigger(s.memory, s.disk) != null) {
                        item(key = "pressure_banner") {
                            PressureBanner(memory = s.memory, disk = s.disk)
                        }
                    }
                }

                // ── 1. Host ──
                hostSection(state, spacing, resolvedViewModel)

                // ── 2. Portal ──
                portalSection(state, spacing, uriHandler)

                // ── 3. Curator ──
                curatorSection(state, spacing, resolvedViewModel)

                // ── 4. Gateway ──
                gatewaySection(state, spacing, resolvedViewModel)

                // ── 6. Credentials ──
                credentialsSection(state, spacing, resolvedViewModel) { credToRemove = it }

                // ── 7. Operations ──
                operationsSection(
                    state = state,
                    spacing = spacing,
                    viewModel = resolvedViewModel,
                    onImportConfirm = { importConfirm = it },
                    onImportPick = {
                        importPickerLauncher.launch(
                            arrayOf(
                                "application/zip",
                                "application/x-zip-compressed",
                                "application/octet-stream",
                                "*/*",
                            ),
                        )
                    },
                    downloadBackup = {
                        resolvedViewModel.downloadBackup { body, fileName ->
                            importScope.launch {
                                val uri =
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            MediaImageStore.saveToDownloads(
                                                context,
                                                body.byteStream(),
                                                body.contentLength().takeIf { it >= 0 },
                                                fileName,
                                                "application/zip",
                                            )
                                        }.getOrNull()
                                    }
                                if (uri != null) {
                                    resolvedViewModel.showToast(
                                        resources.getString(R.string.system_backup_saved_downloads),
                                    )
                                } else {
                                    resolvedViewModel.showToast(resources.getString(R.string.system_backup_save_failed))
                                }
                            }
                        }
                    },
                )

                // ── 8. Checkpoints ──
                checkpointsSection(state, spacing) { pruneConfirm = it }

                // ── 9. Shell Hooks ──
                shellHooksSection(state, spacing, resolvedViewModel)

                // ── 10. Action Log ──
                if (state.activeAction != null) {
                    actionLogSection(state, spacing, resolvedViewModel)
                }
            }
        }
    }
}
