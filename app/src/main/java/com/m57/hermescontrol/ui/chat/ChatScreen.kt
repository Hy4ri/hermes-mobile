package com.m57.hermescontrol.ui.chat

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.ExternalActivityLifecycleGuard
import com.m57.hermescontrol.HistoryScreen
import com.m57.hermescontrol.InboxScreen
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.PetScreen
import com.m57.hermescontrol.R
import com.m57.hermescontrol.SettingsConnection
import com.m57.hermescontrol.SettingsScreen
import com.m57.hermescontrol.SystemLogsKey
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.applock.LocalPrivateWindowsBlocked
import com.m57.hermescontrol.assistant.AssistantLaunch
import com.m57.hermescontrol.assistant.AssistantLaunchMode
import com.m57.hermescontrol.assistant.AssistantLauncher
import com.m57.hermescontrol.assistant.panel.AssistantPanelPresence
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.AttachmentSource
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.data.model.reasoningSupport
import com.m57.hermescontrol.data.session.ActiveSessionHolder
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionExportParams
import com.m57.hermescontrol.launchExternalActivityWithLease
import com.m57.hermescontrol.plugins.PluginComposerAction
import com.m57.hermescontrol.plugins.PluginComposerExtras
import com.m57.hermescontrol.plugins.PluginHostRuntime
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.share.ShareInbox
import com.m57.hermescontrol.theme.LocalChatFontScale
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.chatFontScaleForIndex
import com.m57.hermescontrol.theme.chatFontScaleIndex
import com.m57.hermescontrol.ui.chat.artifacts.ArtifactModel
import com.m57.hermescontrol.ui.chat.artifacts.ArtifactPreviewDialog
import com.m57.hermescontrol.ui.chat.artifacts.ChatArtifactsButton
import com.m57.hermescontrol.ui.chat.artifacts.ChatArtifactsSheet
import com.m57.hermescontrol.ui.chat.artifacts.SessionArtifactExtractor
import com.m57.hermescontrol.ui.chat.components.ChatActivityBellButton
import com.m57.hermescontrol.ui.chat.components.ChatActivitySheet
import com.m57.hermescontrol.ui.chat.components.ChatAppUpdateSection
import com.m57.hermescontrol.ui.chat.components.ChatConnectionBanner
import com.m57.hermescontrol.ui.chat.components.ChatFooterRow
import com.m57.hermescontrol.ui.chat.components.ChatHistoryWindowBanner
import com.m57.hermescontrol.ui.chat.components.ChatInputBar
import com.m57.hermescontrol.ui.chat.components.ChatLifecycleEffects
import com.m57.hermescontrol.ui.chat.components.ChatLoadingOverlay
import com.m57.hermescontrol.ui.chat.components.ChatOverflowMenuContent
import com.m57.hermescontrol.ui.chat.components.ChatResumeErrorOverlay
import com.m57.hermescontrol.ui.chat.components.ChatScrollToBottomFab
import com.m57.hermescontrol.ui.chat.components.ChatSeenEffect
import com.m57.hermescontrol.ui.chat.components.ChatSessionActions
import com.m57.hermescontrol.ui.chat.components.ChatTimelineSheet
import com.m57.hermescontrol.ui.chat.components.ConnectionQuickSwitcherSheet
import com.m57.hermescontrol.ui.chat.components.ConnectionSetupSheet
import com.m57.hermescontrol.ui.chat.components.ContextDetailSheet
import com.m57.hermescontrol.ui.chat.components.ContextUsageChip
import com.m57.hermescontrol.ui.chat.components.McpQuickToggleSheet
import com.m57.hermescontrol.ui.chat.components.MediaViewerDialog
import com.m57.hermescontrol.ui.chat.components.PendingSendRecovery
import com.m57.hermescontrol.ui.chat.components.ProjectBadge
import com.m57.hermescontrol.ui.chat.components.ProjectPickerChip
import com.m57.hermescontrol.ui.chat.components.ProjectPickerSheet
import com.m57.hermescontrol.ui.chat.components.ProviderUsageChip
import com.m57.hermescontrol.ui.chat.components.ProviderUsageDetailSheet
import com.m57.hermescontrol.ui.chat.components.ReactionHeartsOverlay
import com.m57.hermescontrol.ui.chat.components.ReloginDialog
import com.m57.hermescontrol.ui.chat.components.ReplyErrorCard
import com.m57.hermescontrol.ui.chat.components.SearchBarRow
import com.m57.hermescontrol.ui.chat.components.SessionControlSheet
import com.m57.hermescontrol.ui.chat.components.SessionControlStrip
import com.m57.hermescontrol.ui.chat.components.SessionIntegrationsSheet
import com.m57.hermescontrol.ui.chat.components.SideQuestionSheet
import com.m57.hermescontrol.ui.chat.components.SpeechRequest
import com.m57.hermescontrol.ui.chat.components.SpeechText
import com.m57.hermescontrol.ui.chat.components.SubagentInspectionSheet
import com.m57.hermescontrol.ui.chat.components.TaskProgressChip
import com.m57.hermescontrol.ui.chat.components.VoiceLiveFloatingPill
import com.m57.hermescontrol.ui.chat.components.VoiceLiveSheet
import com.m57.hermescontrol.ui.chat.components.activeConnectionProfile
import com.m57.hermescontrol.ui.chat.components.appendSharedComposerDraft
import com.m57.hermescontrol.ui.chat.components.connectionDisplayName
import com.m57.hermescontrol.ui.chat.components.isChipWorkRunning
import com.m57.hermescontrol.ui.chat.components.pinchToChatFontScale
import com.m57.hermescontrol.ui.chat.components.rememberChatImagePaste
import com.m57.hermescontrol.ui.chat.components.rememberChatMediaLaunchers
import com.m57.hermescontrol.ui.chat.components.rememberChatScrollController
import com.m57.hermescontrol.ui.chat.components.rememberChatSpeech
import com.m57.hermescontrol.ui.chat.components.rememberChatTimelineListState
import com.m57.hermescontrol.ui.chat.components.rememberPersistentComposerDraft
import com.m57.hermescontrol.ui.chat.components.replaceComposerDraft
import com.m57.hermescontrol.ui.chat.components.restoreRejectedComposerDraft
import com.m57.hermescontrol.ui.chat.components.shouldShowLiveCallButton
import com.m57.hermescontrol.ui.chat.components.shouldShowProgressChip
import com.m57.hermescontrol.ui.chat.components.tailContentKey
import com.m57.hermescontrol.ui.chat.fullbleed.FullBleedChatList
import com.m57.hermescontrol.ui.chat.fullbleed.JumpToMessageRequest
import com.m57.hermescontrol.ui.chat.fullbleed.TranscriptActions
import com.m57.hermescontrol.ui.common.ActionProgressDialog
import com.m57.hermescontrol.ui.common.AutoScrollingTitleText
import com.m57.hermescontrol.ui.common.CredentialWarningBanner
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.HermesUpdateConfirmationDialog
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.ReadableContentMaxWidth
import com.m57.hermescontrol.ui.model.components.ModelPickerDialog
import com.m57.hermescontrol.ui.pet.ChatPetCompanion
import com.m57.hermescontrol.ui.pet.PetBubble
import com.m57.hermescontrol.ui.pet.PetViewModel
import com.m57.hermescontrol.ui.sessions.SessionActivityViewModel
import com.m57.hermescontrol.ui.settings.SettingsViewModel
import com.m57.hermescontrol.ui.wrapped.ChatWrappedBannerSection
import com.m57.hermescontrol.util.ConnectorUrlValidator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

private const val SESSION_SYNC_INTERVAL_MS = 30_000L

/** Desktop-parity cadence for `process.list` polling (issue #1503). */
private const val BACKGROUND_PROCESS_POLL_MS = 5_000L

internal fun acceptedSaveDestination(
    resultCode: Int,
    destination: Uri?,
): Uri? = destination.takeIf { resultCode == Activity.RESULT_OK }

internal fun canStartAttachmentSave(
    pendingSavePath: String?,
    savingAttachmentPath: String?,
): Boolean = pendingSavePath == null && savingAttachmentPath == null

/**
 * Chat screen — the primary conversation surface of Hermes Control.
 *
 * This file is a thin compositor that delegates all UI rendering to focused
 * composable components under `ui/chat/components/`. See issue #621 for the
 * rationale behind the split and the full file→content mapping.
 *
 * The original 2,267-line god file was split into 11 single-purpose files;
 * this entry point handles only state hoisting, scaffold wiring, and the
 * remembered launchers that need to be activity-scoped.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    sessionId: String? = null,
    viewModel: ChatViewModel = viewModel<ChatViewModelLease>().chat,
    onOpenPetSettings: (() -> Unit)? = null,
    onOpenPetCreate: ((initialPrompt: String) -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val profileLocked =
        ProfileLock.state
            .collectAsStateWithLifecycle()
            .value.locked
    val streamingState by viewModel.streamingState.collectAsStateWithLifecycle()
    val timelineState by viewModel.timelineState.collectAsStateWithLifecycle()
    val transcriptState by viewModel.transcriptState.collectAsStateWithLifecycle()
    val credentialWarning by HermesWsClient.credentialWarning.collectAsStateWithLifecycle()
    val connectorsViewModel: ChatConnectorsViewModel = viewModel()
    val connectorsState by connectorsViewModel.uiState.collectAsStateWithLifecycle()
    val actionProgressState by viewModel.serverUpdate.progress.state
        .collectAsStateWithLifecycle()
    val updateConfirmation by viewModel.serverUpdate.confirmation.collectAsStateWithLifecycle()
    val connectionOperationState by viewModel.connectionOperationState.collectAsStateWithLifecycle()
    val sessionControlState by viewModel.sessionControlState.collectAsStateWithLifecycle()
    val settingsViewModel: SettingsViewModel = viewModel()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val activityViewModel: SessionActivityViewModel = viewModel()
    val activityState by activityViewModel.uiState.collectAsStateWithLifecycle()
    val profileLockState by ProfileLock.state.collectAsStateWithLifecycle()
    // Settings → General → Chat top bar: user can hide the Artifacts button and the
    // activity bell. Read straight off the store flows so the bar reacts immediately.
    val showArtifactsButton by AuthManager.chatArtifactsButtonShownFlow.collectAsStateWithLifecycle()
    val showActivityBell by AuthManager.chatActivityBellShownFlow.collectAsStateWithLifecycle()
    val voiceNoteMaxDuration by AuthManager.voiceNoteMaxDurationFlow.collectAsStateWithLifecycle()
    var showActivitySheet by remember { mutableStateOf(false) }
    LaunchedEffect(activityViewModel) {
        activityViewModel.startObserving()
    }
    ChatKeepScreenAwakeEffect(enabled = settingsState.keepScreenAwake)
    androidx.lifecycle.compose.LifecycleResumeEffect(settingsViewModel) {
        settingsViewModel.refreshKeepScreenAwake()
        onPauseOrDispose { }
    }
    ChatSeenEffect(state.currentSessionId)
    // The assistant panel shows the same chat and call above this screen.
    val panelShowing = AssistantPanelPresence.isShowing
    // Snapshot-backed search state — read directly so only the scopes that
    // read its fields recompose on search changes (bar, matched bubbles).
    val searchState = viewModel.searchState
    val localeTag = LocalConfiguration.current.locales.toLanguageTags()
    LaunchedEffect(localeTag) { viewModel.onLocaleObserved(localeTag) }
    val displayedMessages = transcriptState.messages
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val focusManager = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                        connectorsViewModel.browserPaused()
                        viewModel.connectionBrowserPaused()
                        connectorsViewModel.onPause()
                    }

                    Lifecycle.Event.ON_RESUME -> {
                        viewModel.refreshSettings()
                        connectorsViewModel.onResume()
                        val legacyBrowserReturned = connectorsViewModel.browserReturned()
                        val operationId = viewModel.connectionBrowserReturned()
                        if (legacyBrowserReturned || operationId != null) {
                            ExternalActivityLifecycleGuard.externalActivityReturned()
                        }
                        operationId?.let(viewModel::wakeConnectionOperation)
                    }

                    else -> {}
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val activity =
                generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                    .filterIsInstance<Activity>()
                    .firstOrNull()
            val isChangingConfigs = activity?.isChangingConfigurations == true
            if (!isChangingConfigs) {
                val legacyOutstanding = connectorsViewModel.abandonBrowser()
                val connectionOutstanding = viewModel.abandonConnectionBrowser()
                if (legacyOutstanding || connectionOutstanding) {
                    ExternalActivityLifecycleGuard.externalActivityReturned()
                }
                connectorsViewModel.onPause()
                connectorsViewModel.hide()
            }
        }
    }

    val browserEvent = connectorsState.browserLaunchEvent
    val speechController = rememberChatSpeech(ttsMode = state.ttsMode)
    val speakingMessageId by speechController.speakingId.collectAsStateWithLifecycle()
    val preparingSpeechId by speechController.preparingId.collectAsStateWithLifecycle()
    val dataScope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()
    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val petViewModel: PetViewModel = viewModel(factory = remember(context) { PetViewModel.factory(context) })
    val petInfo by petViewModel.petInfo.collectAsStateWithLifecycle()
    val petPendingScale by petViewModel.pendingScale.collectAsStateWithLifecycle()
    val petShowOnDevice by petViewModel.showOnDevice.collectAsStateWithLifecycle()
    val petShowBubble by petViewModel.showBubble.collectAsStateWithLifecycle()
    val petRoamEnabled by petViewModel.roamEnabled.collectAsStateWithLifecycle()
    val petState by viewModel.petState.collectAsStateWithLifecycle()
    val petUnread by viewModel.petUnread.collectAsStateWithLifecycle()

    LaunchedEffect(dataScope) {
        petViewModel.onScopeChanged(dataScope)
    }

    DisposableEffect(lifecycleOwner, petViewModel, viewModel) {
        val petLifecycleObserver =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        petViewModel.setChatVisible(true)
                        viewModel.setPetChatVisible(true)
                    }

                    Lifecycle.Event.ON_PAUSE -> {
                        petViewModel.setChatVisible(false)
                        viewModel.setPetChatVisible(false)
                    }

                    else -> {}
                }
            }
        lifecycleOwner.lifecycle.addObserver(petLifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(petLifecycleObserver)
            petViewModel.setChatVisible(false)
            viewModel.setPetChatVisible(false)
        }
    }
    val activeSessionId by ActiveSessionHolder.activeSessionId.collectAsStateWithLifecycle()
    val listState = rememberChatTimelineListState()
    val scrollScope = rememberCoroutineScope()
    val scrollController = rememberChatScrollController(listState, scrollScope)
    SideEffect { scrollController.autoFollowEnabled = state.autoScrollEnabled }
    var showContextSheet by remember { mutableStateOf(false) }
    var showProviderUsageSheet by remember { mutableStateOf(false) }
    var pendingSavePath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingSaveName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingSaveMimeType by rememberSaveable { mutableStateOf<String?>(null) }
    val saveAttachmentLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            try {
                ExternalActivityLifecycleGuard.externalActivityReturned()
                val path = pendingSavePath
                val destination = acceptedSaveDestination(result.resultCode, result.data?.data)
                if (destination != null && path != null) {
                    viewModel.saveAttachment(
                        Attachment(
                            uri = "gateway:$path",
                            name = pendingSaveName ?: "download",
                            mimeType = pendingSaveMimeType ?: "application/octet-stream",
                            size = 0,
                            source = AttachmentSource.GATEWAY,
                        ),
                        destination,
                    )
                }
            } finally {
                pendingSavePath = null
                pendingSaveName = null
                pendingSaveMimeType = null
            }
        }

    // Periodic session sync while connected.
    LaunchedEffect(lifecycleOwner, state.currentSessionId, state.connectionStatus) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (state.currentSessionId != null && state.connectionStatus == ConnectionStatus.CONNECTED) {
                viewModel.syncCurrentSession()
                viewModel.fetchContextUsage()
            }
            while (state.currentSessionId != null && state.connectionStatus == ConnectionStatus.CONNECTED) {
                delay(SESSION_SYNC_INTERVAL_MS)
                viewModel.syncCurrentSession()
                viewModel.fetchContextUsage()
            }
        }
    }

    // /resume · /history (issue #864): open the session history tab so the
    // user picks a past session — client-side, no gateway round-trip.
    LaunchedEffect(state.openHistoryRequested) {
        if (state.openHistoryRequested) {
            NavigationController.navigateTo(HistoryScreen)
            viewModel.consumeOpenHistoryRequest()
        }
    }

    // /pet (issue #2005): open Pet settings.
    LaunchedEffect(state.openPetSettingsRequested) {
        if (state.openPetSettingsRequested) {
            if (onOpenPetSettings != null) {
                onOpenPetSettings()
            } else {
                NavigationController.navigateTo(PetScreen)
            }
            viewModel.consumeOpenPetSettingsRequest()
        }
    }

    // /hatch [prompt] (issue #2005): open Pet creation screen with prefilled prompt.
    LaunchedEffect(state.openPetCreatePrompt) {
        val prompt = state.openPetCreatePrompt
        if (prompt != null) {
            if (onOpenPetCreate != null) {
                onOpenPetCreate(prompt)
            } else {
                NavigationController.navigateToPetCreate(prompt)
            }
            viewModel.consumeOpenPetCreateRequest()
        }
    }

    // FullBleedChatList preserves the live lazy row key and pixel offset on prepend.
    // Never restore a message index captured before an asynchronous fetch: it is not
    // a lazy row index and the reader may have moved in the meantime.

    // Continuous bottom-follow tracking from LazyListState (issue #682).
    LaunchedEffect(Unit) {
        scrollController.observeUserScrollPosition()
    }

    // Drive follow + unseen tracking from a stable tail-content key covering
    // messages, streaming, thinking, subagent cards, and clarify prompts
    // (issue #682). Replaces the old item-count heuristic that ignored the
    // streaming tail.
    LaunchedEffect(
        timelineState.isHistorical,
        displayedMessages,
        streamingState.streamingMessage,
        streamingState.isThinking,
        state.subagentIndicators,
        state.todos,
        state.clarifyRequest,
    ) {
        if (timelineState.isHistorical) {
            scrollController.pauseFollowing()
            return@LaunchedEffect
        }
        scrollController.onTailChanged(
            tailKey =
                tailContentKey(
                    messages = displayedMessages,
                    streamingMessage = streamingState.streamingMessage,
                    isThinking = streamingState.isThinking,
                    subagentIndicators = state.subagentIndicators,
                    clarifyRequest = state.clarifyRequest,
                ),
            messageCount = displayedMessages.size,
        )
    }
    LaunchedEffect(timelineState.historyAnchorRowId) {
        if (timelineState.isHistorical && displayedMessages.isNotEmpty()) {
            scrollController.jumpToHistoryStart()
        }
    }
    val showScrollToBottom by remember(timelineState.isHistorical, displayedMessages) {
        derivedStateOf {
            !timelineState.isHistorical && scrollController.showFab(displayedMessages.isNotEmpty())
        }
    }
    val composerDraft =
        rememberPersistentComposerDraft(
            owner = viewModel,
            scope = state.composerScope,
            generation = state.composerGeneration,
            // Unsaved gateway sessions disappear on restart; retain the new-chat slot until a send.
            sessionId = state.composerDraftSessionId,
            onFailure = viewModel::reportComposerDraftFailure,
        )
    val inputState = composerDraft.input

    LaunchedEffect(inputState, state.pendingPrefillText) {
        val prefill = state.pendingPrefillText
        if (prefill != null) {
            inputState.replaceComposerDraft(prefill)
            viewModel.consumePendingPrefill()
        }
    }
    // #1601: stage shared-in content once the session is usable, so a cold-start restore or
    // a reconnect cannot reset the new chat out from under it. Nothing is ever auto-sent.
    val parkedShare = ShareInbox.pending
    // A new-chat draft also accepts shared content. The first message creates the session.
    val shareTargetReady = state.isSessionReady || state.isDraftSession
    LaunchedEffect(parkedShare, shareTargetReady, state.connectionStatus) {
        if (parkedShare != null && shareTargetReady && state.connectionStatus == ConnectionStatus.CONNECTED) {
            ShareInbox.take()?.let(viewModel::stageSharedContent)
        }
    }
    LaunchedEffect(inputState, state.pendingSharedText) {
        state.pendingSharedText?.let { shared ->
            inputState.appendSharedComposerDraft(shared)
            viewModel.consumePendingSharedText()
        }
    }
    LaunchedEffect(inputState, state.composerTextToRestore, panelShowing) {
        if (panelShowing) return@LaunchedEffect
        state.composerTextToRestore?.let { text ->
            inputState.restoreRejectedComposerDraft(text)
            viewModel.consumeComposerTextRestore()
        }
    }
    val reloginState by viewModel.reloginState.collectAsStateWithLifecycle()
    var showSubagentInspectionSheet by rememberSaveable { mutableStateOf(false) }
    var showSessionControlSheet by rememberSaveable { mutableStateOf(false) }
    var showConnectionSwitcher by rememberSaveable { mutableStateOf(false) }
    var showMcpToggle by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showSubagentInspectionSheet) {
        if (showSubagentInspectionSheet) {
            viewModel.hydrateSubagents()
        }
    }
    LaunchedEffect(showSessionControlSheet) {
        if (showSessionControlSheet) {
            viewModel.hydrateSessionControl(background = false)
        }
    }
    LaunchedEffect(showMcpToggle) {
        if (showMcpToggle) {
            viewModel.openMcpToggle()
        }
    }
    // Issue #1503: the gateway has no push event for background process start/exit,
    // so poll process.list (desktop uses 5s) while the chat is on screen.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.refreshBackgroundProcesses()
                delay(BACKGROUND_PROCESS_POLL_MS)
            }
        }
    }
    var viewingImage by rememberSaveable { mutableStateOf<ImageViewerModel?>(null) }
    var viewingArtifact by remember { mutableStateOf<ArtifactModel?>(null) }
    var showArtifactsSheet by remember { mutableStateOf(false) }
    var jumpToMessageRequest by remember { mutableStateOf<JumpToMessageRequest?>(null) }
    val sessionArtifacts =
        remember(transcriptState.messages, settingsState.baseUrl, settingsState.selectedProfileId) {
            SessionArtifactExtractor.extract(transcriptState.messages)
        }
    val snackbarHostState = remember { SnackbarHostState() }
    val imagePaste =
        rememberChatImagePaste(viewModel) { message ->
            scrollScope.launch { snackbarHostState.showSnackbar(message) }
        }
    val launchExternalActivity: (() -> Unit) -> Unit = { launch ->
        launchExternalActivityWithLease(context, launch)
    }
    val onSaveAttachment: (com.m57.hermescontrol.data.model.Attachment) -> Unit = { attachment ->
        if (canStartAttachmentSave(pendingSavePath, state.savingAttachmentPath)) {
            pendingSavePath = viewModel.gatewayPathFor(attachment)
            pendingSaveName = attachment.name
            pendingSaveMimeType = attachment.mimeType
            launchExternalActivity {
                saveAttachmentLauncher.launch(
                    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type =
                            attachment.mimeType
                                .substringBefore(';')
                                .trim()
                                .takeIf { it.isNotBlank() } ?: "application/octet-stream"
                        putExtra(
                            Intent.EXTRA_TITLE,
                            attachment.name
                                .substringAfterLast('/')
                                .substringAfterLast('\\')
                                .ifBlank { "download" },
                        )
                    },
                )
            }
        }
    }

    val invalidResponseError = stringResource(R.string.session_integrations_err_invalid_response)
    val browserLaunchError = stringResource(R.string.session_integrations_err_browser_launch)

    LaunchedEffect(browserEvent) {
        if (browserEvent != null) {
            val eventId = browserEvent.eventId
            val taken = connectorsViewModel.takeBrowserEvent(eventId)
            if (taken != null) {
                if (!ConnectorUrlValidator.isValidHttpsUrl(taken.url)) {
                    connectorsViewModel.launchError(invalidResponseError)
                    return@LaunchedEffect
                }
                try {
                    val intent =
                        Intent(Intent.ACTION_VIEW, Uri.parse(taken.url)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    launchExternalActivity {
                        connectorsViewModel.browserLaunched()
                        context.startActivity(intent)
                    }
                } catch (_: ActivityNotFoundException) {
                    connectorsViewModel.browserLaunchFailed()
                    connectorsViewModel.launchError(browserLaunchError)
                } catch (_: SecurityException) {
                    connectorsViewModel.browserLaunchFailed()
                    connectorsViewModel.launchError(browserLaunchError)
                } catch (_: Exception) {
                    connectorsViewModel.browserLaunchFailed()
                    connectorsViewModel.launchError(browserLaunchError)
                }
            }
        }
    }

    val voiceLiveStatus by viewModel.voiceLiveStatus.collectAsStateWithLifecycle()
    val voiceLiveStatusSettled by viewModel.voiceLiveStatusSettled.collectAsStateWithLifecycle()
    val voiceLiveState by viewModel.voiceLiveState.collectAsStateWithLifecycle()
    LaunchedEffect(voiceLiveState.isActive, speechController) {
        if (voiceLiveState.isActive) {
            speechController.stop()
        }
    }
    val currentAutoSpeak by rememberUpdatedState(state.autoSpeakReplies)
    val currentVoiceLiveActive by rememberUpdatedState(voiceLiveState.isActive)
    val currentSpeechScopeKey by rememberUpdatedState(
        "${dataScope?.inMemoryKey(localKey = activeSessionId ?: "none")}",
    )
    val currentActiveSessionId by rememberUpdatedState(activeSessionId)
    LaunchedEffect(viewModel, speechController, lifecycleOwner) {
        var lastGeneration = AssistantPanelPresence.speech.value.generation

        fun syncSpeechGate(): AssistantPanelPresence.SpeechGate {
            val gate = AssistantPanelPresence.speech.value
            if (gate.suppressed || gate.generation != lastGeneration) speechController.stop()
            lastGeneration = gate.generation
            return gate
        }
        launch { AssistantPanelPresence.speech.collect { syncSpeechGate() } }
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.autoSpeakEvents.collect { event ->
                val gate = syncSpeechGate()
                if (gate.suppressed || event.speechGeneration != gate.generation) return@collect
                if (!currentAutoSpeak || currentVoiceLiveActive) return@collect
                if (event.sessionId != null &&
                    currentActiveSessionId != null &&
                    event.sessionId != currentActiveSessionId
                ) {
                    return@collect
                }
                val spokenText = SpeechText.stripMarkdownForSpeech(event.content)
                if (spokenText.isNotBlank()) {
                    speechController.speak(
                        SpeechRequest(
                            scopeKey = currentSpeechScopeKey,
                            messageId = event.messageId,
                            text = spokenText,
                        ),
                    )
                }
            }
        }
    }
    LaunchedEffect(voiceLiveState.errorMessage, panelShowing) {
        if (panelShowing) return@LaunchedEffect
        val err = voiceLiveState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(err)
        viewModel.dismissLiveCallError()
    }
    val liveCallPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
        ) { results ->
            if (results[Manifest.permission.RECORD_AUDIO] == true) {
                viewModel.startLiveCall()
            }
        }
    val requestStartLiveCall: () -> Unit = {
        val hasMic =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            viewModel.startLiveCall()
        } else {
            val perms =
                buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            liveCallPermissionLauncher.launch(perms.toTypedArray())
        }
    }

    val mediaLaunchers =
        rememberChatMediaLaunchers(
            inputState = inputState,
            voiceInputMode = state.voiceInputMode,
            voiceNoteMaxDurationMs = voiceNoteMaxDuration.durationMs,
            onAddAttachment = { uri, name, mimeType, size ->
                viewModel.addAttachment(uri, name, mimeType, size)
            },
            onAddAttachments = { attachments ->
                viewModel.addAttachments(attachments)
            },
            onVoiceNoteRecorded = { file ->
                viewModel.sendVoiceNote(file)
            },
            onShowMessage = { msg ->
                scrollScope.launch {
                    snackbarHostState.showSnackbar(msg)
                }
            },
            launchExternalActivity = launchExternalActivity,
            isTranscribingVoiceNote = state.isTranscribingVoiceNote,
            context = context,
        )

    // Assist gesture: consume the one-shot launch request parked by
    // AssistantLauncher once the session can actually honour it — straight into
    // listening, never an empty chat. Gated on the app-lock and relogin state
    // so a gesture (or any external ACTION_ASSIST) cannot arm the mic behind
    // the lock screen, and on the live-engine status having settled so a cold
    // start does not consume the request before the delegate knows whether
    // Live Voice is available.
    val pendingAssistantLaunch = AssistantLaunch.pending
    val privateWindowsBlocked = LocalPrivateWindowsBlocked.current
    // Only a visible chat can take over the microphone. Resuming on History or a startup gate cannot.
    val canReceiveCall = !privateWindowsBlocked && !reloginState.visible && !panelShowing
    androidx.lifecycle.compose.LifecycleResumeEffect(canReceiveCall) {
        ChatViewModelLease.handOver.setReceiverReady(canReceiveCall)
        onPauseOrDispose { ChatViewModelLease.handOver.setReceiverReady(false) }
    }
    LaunchedEffect(
        pendingAssistantLaunch,
        state.connectionStatus,
        state.isSessionReady,
        state.isDraftSession,
        voiceLiveStatusSettled,
        privateWindowsBlocked,
        reloginState.visible,
    ) {
        if (!pendingAssistantLaunch) return@LaunchedEffect
        if (privateWindowsBlocked || reloginState.visible) return@LaunchedEffect
        if (state.connectionStatus != ConnectionStatus.CONNECTED) return@LaunchedEffect
        if (!(state.isSessionReady || state.isDraftSession)) return@LaunchedEffect
        val mode = AssistantLauncher.resolveMode()
        if (mode == AssistantLaunchMode.LIVE_VOICE && !voiceLiveStatusSettled) return@LaunchedEffect
        if (!AssistantLaunch.take()) return@LaunchedEffect
        when (mode) {
            AssistantLaunchMode.LIVE_VOICE -> {
                if (voiceLiveStatus?.activeLiveEngine != null) {
                    requestStartLiveCall()
                } else {
                    // Gateway has no Live Voice engine — fall back to mic dictation.
                    mediaLaunchers.onMicTap()
                }
            }

            AssistantLaunchMode.NEW_CHAT -> {
                viewModel.startNewChat(null)
                mediaLaunchers.onMicTap()
            }

            AssistantLaunchMode.OPEN_CHAT -> {
                // Intentionally do not start Live Voice or arm the microphone.
            }
        }
    }

    val isChatContentReadable =
        !reloginState.visible &&
            updateConfirmation == null &&
            !actionProgressState.visible &&
            !state.showModelPicker &&
            state.modelSwitchConfirmMessage == null &&
            state.sudoPrompt == null &&
            state.secretPrompt == null &&
            !showContextSheet &&
            !showProviderUsageSheet &&
            !showSubagentInspectionSheet &&
            !showSessionControlSheet &&
            !showConnectionSwitcher &&
            !showMcpToggle &&
            state.btwState == null &&
            viewingImage == null &&
            !connectorsState.isVisible &&
            !timelineState.isOpen &&
            connectionOperationState.operation == null

    // Lifecycle effects, permissions, session switching, auto-scroll, errors
    ChatLifecycleEffects(
        sessionId = sessionId,
        connectionStatus = state.connectionStatus,
        currentSessionId = state.currentSessionId,
        messages = state.messages,
        errorMessage = state.errorMessage.takeUnless { panelShowing },
        backgroundCompleteMessage = state.backgroundCompleteMessage,
        openError = state.openError,
        clarifyRequest = state.clarifyRequest,
        sudoPrompt = state.sudoPrompt,
        secretPrompt = state.secretPrompt,
        listState = listState,
        scrollController = scrollController,
        snackbarHostState = snackbarHostState,
        viewModel = viewModel,
        isOverlayActive = !isChatContentReadable,
        hasUnsentWork =
            inputState.text.isNotEmpty() || state.pendingAttachments.isNotEmpty() ||
                state.pendingSends.isNotEmpty() || state.pendingPrefillText != null ||
                state.pendingSharedText != null || state.composerTextToRestore != null || parkedShare != null,
        deferTileNavigation =
            state.isLoading || mediaLaunchers.isListening || mediaLaunchers.isRecordingVoice ||
                state.isTranscribingVoiceNote,
        onClearDraft = { inputState.replaceComposerDraft("") },
    )

    val savedSessionId =
        state.currentSessionId?.takeIf {
            dataScope != null && state.isConnected && !state.isDraftSession && state.hasConversation
        }
    var showTitleActions by remember(dataScope, savedSessionId) { mutableStateOf(false) }
    val canCloseSession = !state.isMainTurnBusy && !state.isAgentTyping && !state.isSending

    HermesScaffold(
        showConnectionBanner = false,
        modifier = modifier,
        pinTopBar = true,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // #1747: an untitled chat shows the active profile's agent name.
                val agentName by AgentDisplayName.current.collectAsStateWithLifecycle()
                Box(modifier = Modifier.weight(1f)) {
                    AutoScrollingTitleText(
                        text = state.chatTitle.ifBlank { agentName },
                        modifier = Modifier.testTag("chat_session_title"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        onLongClickLabel = stringResource(R.string.chat_session_actions_open),
                        onLongClick = if (savedSessionId == null) null else ({ showTitleActions = true }),
                    )
                    ChatSessionActions(
                        owner = dataScope,
                        sessionId = savedSessionId,
                        expanded = showTitleActions,
                        onDismiss = { showTitleActions = false },
                        canCloseSession = canCloseSession,
                        snackbar = snackbarHostState,
                        projects = state.allProjects,
                        onRenamed = viewModel::onChatTitleRenamed,
                        onArchived = viewModel::onChatArchived,
                        onProjectChanged = viewModel::onSessionProjectChanged,
                    )
                }
                // Connection status dot — red when offline, hidden when connected
                if (!state.isConnected) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier =
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(LocalHermesStatusColors.current.error),
                    )
                }
                // Terminal backend chip (issue #860) — ssh/docker/... next to the
                // title; hidden when local (default) or absent.
                val terminalBackend = state.terminalBackend
                if (!terminalBackend.isNullOrBlank() && terminalBackend != "local") {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        Text(
                            text = terminalBackend,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                }
            }
        },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
        snackbarHost = {
            SnackbarHost(snackbarHostState, modifier = Modifier.imePadding()) { data ->
                val statusColors = LocalHermesStatusColors.current
                val isSuccess = data.visuals is SuccessSnackbarVisuals || data.visuals.message.startsWith("Saved ")
                Snackbar(
                    snackbarData = data,
                    containerColor =
                        if (isSuccess) statusColors.success else MaterialTheme.colorScheme.errorContainer,
                    contentColor =
                        if (isSuccess) statusColors.onSuccess else MaterialTheme.colorScheme.onErrorContainer,
                    actionColor =
                        if (isSuccess) statusColors.onSuccess else MaterialTheme.colorScheme.onErrorContainer,
                    dismissActionContentColor =
                        if (isSuccess) statusColors.onSuccess else MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        },
        actions = {
            if (showArtifactsButton) {
                ChatArtifactsButton(
                    count = sessionArtifacts.size,
                    onClick = {
                        focusManager.clearFocus(force = true)
                        softwareKeyboard?.hide()
                        showArtifactsSheet = true
                    },
                )
            }

            if (showActivityBell) {
                val activityBadgeItems =
                    remember(activityState.items, state.currentSessionId) {
                        activityState.badgeItemsExcluding(state.currentSessionId)
                    }
                ChatActivityBellButton(
                    badgeItems = activityBadgeItems,
                    onClick = {
                        focusManager.clearFocus(force = true)
                        softwareKeyboard?.hide()
                        activityViewModel.refresh()
                        showActivitySheet = true
                    },
                )
            }

            HermesIconButton(
                imageVector = Icons.Filled.Add,
                label = stringResource(R.string.content_desc_new_chat),
                onClick = { viewModel.createNewSession() },
            )

            // Session actions overflow menu (issue #1091, #1886)
            var showSessionMenu by remember { mutableStateOf(false) }
            Box {
                HermesIconButton(
                    imageVector = Icons.Filled.MoreVert,
                    label = stringResource(R.string.content_desc_session_options),
                    onClick = {
                        settingsViewModel.refreshConnectionProfiles()
                        settingsViewModel.refreshKeepScreenAwake()
                        settingsViewModel.refreshKeepConnectedInBackground()
                        showSessionMenu = true
                    },
                    modifier = Modifier.testTag("chat_session_menu_button"),
                )
                DropdownMenu(
                    expanded = showSessionMenu,
                    onDismissRequest = { showSessionMenu = false },
                ) {
                    val activeConnection =
                        activeConnectionProfile(settingsState.profiles, settingsState.selectedProfileId)
                    val activeConnectionName =
                        connectionDisplayName(activeConnection, settingsState.baseUrl)
                    val exportShareTitle = stringResource(R.string.chat_export_share_chooser)
                    val exportFailedMessage = stringResource(R.string.chat_export_failed)

                    ChatOverflowMenuContent(
                        activeConnectionName = activeConnectionName,
                        profileLocked = profileLocked,
                        hasCurrentSession = state.currentSessionId != null,
                        isSearchActive = searchState.isActive,
                        isHistoricalTimeline = timelineState.isHistorical,
                        canManageSession = savedSessionId != null,
                        artifactsCount = sessionArtifacts.size,
                        keepScreenAwake = settingsState.keepScreenAwake,
                        keepConnectedInBackground = settingsState.keepConnectedInBackground,
                        onOpenConnectionSwitcher = {
                            showSessionMenu = false
                            showConnectionSwitcher = true
                        },
                        onOpenArtifacts = {
                            showSessionMenu = false
                            focusManager.clearFocus(force = true)
                            softwareKeyboard?.hide()
                            showArtifactsSheet = true
                        },
                        onOpenMcpToggle = {
                            showSessionMenu = false
                            showMcpToggle = true
                        },
                        onOpenTimeline = {
                            showSessionMenu = false
                            viewModel.openTimeline()
                        },
                        onToggleSearch = {
                            showSessionMenu = false
                            viewModel.toggleSearch()
                        },
                        onOpenIntegrations = {
                            showSessionMenu = false
                            connectorsViewModel.show()
                        },
                        onExportChat = {
                            showSessionMenu = false
                            val sessionId = state.currentSessionId
                            if (sessionId != null) {
                                scrollScope.launch {
                                    try {
                                        val result =
                                            HermesWsClient.call(
                                                RpcMethods.SESSION_EXPORT,
                                                SessionExportParams(
                                                    sessionId = sessionId,
                                                    format = "md",
                                                    redact = true,
                                                ),
                                            )
                                        val text =
                                            result.content ?: result.file
                                                ?: resources.getString(R.string.chat_export_completed)
                                        val sendIntent =
                                            Intent().apply {
                                                action = Intent.ACTION_SEND
                                                putExtra(Intent.EXTRA_TEXT, text)
                                                type = "text/plain"
                                            }
                                        launchExternalActivity {
                                            context.startActivity(Intent.createChooser(sendIntent, exportShareTitle))
                                        }
                                    } catch (e: Exception) {
                                        val msg = e.message ?: "Unknown error"
                                        Toast
                                            .makeText(
                                                context,
                                                String.format(exportFailedMessage, msg),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                    }
                                }
                            }
                        },
                        onManageSession = {
                            showSessionMenu = false
                            showTitleActions = true
                        },
                        onKeepScreenAwakeChange = settingsViewModel::onKeepScreenAwakeChange,
                        onKeepConnectedInBackgroundChange = settingsViewModel::onKeepConnectedInBackgroundChange,
                    )
                }
            }
        },
    ) { _ ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .imePadding()
                    .wrapContentWidth(Alignment.CenterHorizontally)
                    .widthIn(max = ReadableContentMaxWidth),
        ) {
            ChatConnectionBanner(
                connectionStatus = state.connectionStatus,
                onReconnect = viewModel::reconnect,
                onReloginClick = viewModel.relogin::open,
            )

            // Issue #942: compact glanceable progress strip while work is active.
            // Bound to the same hydrated todos / subagentIndicators state.
            // Auto-hides when all todos complete/cancel and no subagent is running.
            val workActive = shouldShowProgressChip(state.todos, state.subagentIndicators, state.backgroundProcesses)
            TaskProgressChip(
                visible = workActive,
                running = isChipWorkRunning(state, streamingState),
                todos = state.todos,
                indicators = state.subagentIndicators,
                processes = state.backgroundProcesses,
                onClick = {
                    showSubagentInspectionSheet = true
                    scrollController.resumeFollowing()
                },
            )

            // Issue #1247: compact live strip for active session goal, loop, or heartbeat.
            SessionControlStrip(
                state = sessionControlState,
                onClick = { showSessionControlSheet = true },
            )

            credentialWarning?.let { warning ->
                CredentialWarningBanner(
                    warning = warning,
                    onFix =
                        { NavigationController.navigateTo(com.m57.hermescontrol.ProvidersScreen) }
                            .takeUnless { profileLocked },
                    onDismiss = { HermesWsClient.clearCredentialWarning() },
                )
            }

            // Issue #890: launch update check — non-blocking banner when a
            // newer release exists. Tapping "Update" opens the in-place dialog.
            ChatAppUpdateSection()

            // Seasonal Dec 20 to Jan 3 Wrapped 2026 banner, dismissible until reset.
            ChatWrappedBannerSection()

            AnimatedVisibility(
                visible = searchState.isActive,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp,
                    border =
                        BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f),
                        ),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        SearchBarRow(
                            searchQuery = searchState.query,
                            onQueryChange = { viewModel.setSearchQuery(it) },
                            searchMatchCount = searchState.matchTotal,
                            searchMatchCapped = searchState.matchCapped,
                            currentMatchIndex = searchState.currentIndex,
                            onNavigateUp = { viewModel.navigateSearchMatch(-1) },
                            onNavigateDown = { viewModel.navigateSearchMatch(1) },
                            onClose = { viewModel.clearSearch() },
                        )
                    }
                }
            }

            if (timelineState.isHistorical) {
                ChatHistoryWindowBanner(
                    hasOlder = timelineState.historyHasOlder,
                    hasNewer = timelineState.historyHasNewer,
                    onReturnToLatest = {
                        viewModel.returnToLatestMessages()
                        scrollController.jumpToBottom()
                    },
                )
            }

            // Pinch-to-zoom steps through the same presets as Settings → Chat,
            // so whatever the gesture applies is exactly what the settings
            // slider shows. Opt-in from Settings → Chat.
            val pinchZoomEnabled by AuthManager.chatPinchZoomEnabledFlow.collectAsStateWithLifecycle()
            val savedChatFontScale = LocalChatFontScale.current
            val savedChatFontIndex = chatFontScaleIndex(savedChatFontScale)
            var pinchChatFontIndex by remember { mutableStateOf<Int?>(null) }
            val chatFontIndex = pinchChatFontIndex ?: savedChatFontIndex
            // pointerInput captures its first composition; read the live index
            // and callback through updated state so a second pinch continues
            // from the current size instead of snapping back.
            val currentChatFontIndex = rememberUpdatedState(chatFontIndex)
            val onChatFontIndexChange =
                rememberUpdatedState<(Int) -> Unit>({ index ->
                    pinchChatFontIndex = index
                    AuthManager.setChatFontScale(chatFontScaleForIndex(index))
                })
            // Release the pinch override only once the persisted scale arrives
            // through LocalChatFontScale (a recomposition later); clearing it
            // immediately would flash the old size for a frame.
            LaunchedEffect(savedChatFontIndex, pinchChatFontIndex) {
                val pinched = pinchChatFontIndex
                if (pinched != null && pinched == savedChatFontIndex) {
                    pinchChatFontIndex = null
                }
            }
            val chatFontScale = chatFontScaleForIndex(chatFontIndex)
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pinchToChatFontScale(
                            enabled = pinchZoomEnabled,
                            currentIndex = { currentChatFontIndex.value },
                            onIndexChange = { onChatFontIndexChange.value(it) },
                        ),
            ) {
                // Full-bleed chat renderer (issue #866) — the single chat
                // surface since the bubble renderer was removed.
                FullBleedChatList(
                    transcript =
                        transcriptState.copy(
                            savingAttachmentPath = pendingSavePath ?: transcriptState.savingAttachmentPath,
                            speakingMessageId = speakingMessageId,
                            preparingSpeechId = preparingSpeechId,
                        ),
                    actions =
                        TranscriptActions(
                            onLoadOlder = viewModel::loadOlderMessages,
                            onOpenAttachment = viewModel::openAttachment,
                            onSaveAttachment = onSaveAttachment,
                            onImageClick = { viewingImage = it },
                            onArtifactClick = { viewingArtifact = it },
                            onRespondApproval = { action, requestId, reason, include ->
                                viewModel.respondToApproval(action, requestId, reason, include)
                            },
                            onRespondClarify = viewModel::respondToClarify,
                            onRespondClarifyBatch = viewModel::respondToClarifyBatch,
                            onDismissClarify = viewModel::dismissClarify,
                            onClarifyActivity = viewModel::reportClarifyActivity,
                            onShowMessage = { message ->
                                scrollScope.launch { snackbarHostState.showSnackbar(message) }
                            },
                            onRespondVaultUnlock = viewModel::respondToVaultUnlock,
                            onDismissVaultUnlock = viewModel::dismissVaultUnlock,
                            onRespondVaultSaveLogin = viewModel::respondToVaultSaveLogin,
                            onDismissVaultSaveLogin = viewModel::dismissVaultSaveLogin,
                            onRespondVaultCode = viewModel::respondToVaultCode,
                            onDismissVaultCode = viewModel::dismissVaultCode,
                            onToggleSpeak = { message ->
                                val scopeKey = "${dataScope?.inMemoryKey(localKey = activeSessionId ?: "none")}"
                                speechController.toggle(
                                    SpeechRequest(
                                        scopeKey = scopeKey,
                                        messageId = message.id,
                                        text = SpeechText.stripMarkdownForSpeech(message.content),
                                    ),
                                )
                            },
                            onReplyToMessage = { message ->
                                viewModel.setReplyToMessage(message)
                            },
                        ),
                    searchState = searchState,
                    listState = listState,
                    scrollController = scrollController,
                    // Pinch-to-zoom text scale: live value while pinching,
                    // persisted value otherwise.
                    chatFontScale = chatFontScale,
                    jumpToMessageRequest = jumpToMessageRequest,
                    onJumpToMessageHandled = { jumpToMessageRequest = null },
                    replyErrorContent =
                        state.replyFailure?.takeUnless { timelineState.isHistorical }?.let { failure ->
                            {
                                @Suppress("DEPRECATION")
                                val clipboard = LocalClipboardManager.current
                                val copiedMessage = stringResource(R.string.chat_reply_failed_copied)
                                val shareTitle = stringResource(R.string.chat_reply_failed_share)
                                val shareUnavailable = stringResource(R.string.chat_reply_failed_share_unavailable)
                                ReplyErrorCard(
                                    failure = failure,
                                    onDismiss = { viewModel.dismissReplyFailure(failure.id) },
                                    onOpenLogs =
                                        {
                                            NavigationController.navigateTo(
                                                SystemLogsKey,
                                            )
                                        }.takeUnless { profileLocked },
                                    onCopy = { details ->
                                        clipboard.setText(AnnotatedString(details))
                                        scrollScope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                                    },
                                    onShare = { details ->
                                        val report = "Hermes Mobile ${BuildConfig.VERSION_NAME}\n\n$details"
                                        val intent =
                                            Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, report)
                                            }
                                        try {
                                            launchExternalActivity {
                                                context.startActivity(Intent.createChooser(intent, shareTitle))
                                            }
                                        } catch (_: ActivityNotFoundException) {
                                            scrollScope.launch { snackbarHostState.showSnackbar(shareUnavailable) }
                                        }
                                    },
                                )
                            }
                        },
                )

                // Loading overlay
                ChatLoadingOverlay(
                    isLoading = state.isLoading && state.resumeError == null && !timelineState.isHistorical,
                )

                // Resume-exhausted overlay — explicit error + Retry instead
                // of an infinite spinner (desktop parity).
                if (!timelineState.isHistorical) {
                    ChatResumeErrorOverlay(
                        errorMessage = state.resumeError,
                        onRetry = viewModel::retryResumeSession,
                    )
                }

                // Scroll-to-bottom FAB (issue #682): shows while follow is
                // paused and renders the unseen-message badge.
                ChatScrollToBottomFab(
                    show = showScrollToBottom,
                    pendingCount = scrollController.pendingCount,
                    onScrollToBottom = scrollController::resumeFollowing,
                )

                // Reaction heartsanimation (purely cosmetic — fades out
                // automatically after the ViewModel clears the state)
                if (!timelineState.isHistorical) {
                    key(state.reactionTriggerId) {
                        ReactionHeartsOverlay(
                            reactionKind = state.reactionKind,
                        )
                    }
                }

                // In-chat Petdex companion (issue #2005).
                val petOverlayVisible =
                    petShowOnDevice &&
                        !timelineState.isHistorical &&
                        !searchState.isActive &&
                        viewingImage == null &&
                        viewingArtifact == null &&
                        !state.showSessionPicker &&
                        !state.showModelPicker
                ChatPetCompanion(
                    info = if (petPendingScale != null) petInfo.copy(scale = petPendingScale!!) else petInfo,
                    state = petState,
                    preferences = petViewModel.preferences,
                    unread = petUnread,
                    visible = petOverlayVisible,
                    roamEnabled = petRoamEnabled,
                    onTap = {
                        if (petUnread) {
                            viewModel.clearPetUnread()
                            scrollController.resumeFollowing()
                        } else {
                            petViewModel.toggleBubble()
                        }
                    },
                    onLongPress = {
                        if (onOpenPetSettings != null) {
                            onOpenPetSettings()
                        } else {
                            NavigationController.navigateTo(PetScreen)
                        }
                    },
                    onScaleCommit = petViewModel::onScalePreviewChanged,
                    bubbleContent =
                        if (petShowBubble) {
                            { PetBubble(state = petState) }
                        } else {
                            null
                        },
                )
            }

            // Workspace: load active projects whenever connected so both draft picker and Manage chat have them.
            LaunchedEffect(state.isConnected, dataScope) {
                if (state.isConnected) viewModel.loadStartableProjects()
            }
            LaunchedEffect(
                state.isConnected,
                state.isSessionReady,
                state.isAgentTyping,
                state.currentSessionId,
                state.currentSessionModel,
                state.sessionUsage,
                timelineState.isHistorical,
            ) {
                if (state.isConnected && state.isSessionReady && !state.isAgentTyping && !timelineState.isHistorical) {
                    viewModel.refreshAccountUsage()
                }
            }
            // #2030: equal weighted shares so the long provider chip cannot starve
            // the workspace label into a per-character vertical wrap.
            ChatFooterRow(
                workspace = {
                    if (!state.hasConversation && !timelineState.isHistorical) {
                        ProjectPickerChip(
                            projects = state.startableProjects,
                            selected = state.stagedProject,
                            onSelect = viewModel::selectStagedProject,
                        )
                    } else {
                        val sessionProject =
                            remember(
                                state.explicitProjectId,
                                state.sessionProjectId,
                                state.stagedProject,
                                state.allProjects,
                            ) {
                                when (val explicit = state.explicitProjectId?.trim()) {
                                    "" -> {
                                        null
                                    }

                                    null -> {
                                        state.allProjects.firstOrNull { it.id == state.sessionProjectId }
                                            ?: state.stagedProject
                                    }

                                    else -> {
                                        state.allProjects.firstOrNull { it.id == explicit }
                                            ?: state.allProjects.firstOrNull { it.id == state.sessionProjectId }
                                            ?: state.stagedProject
                                    }
                                }
                            }
                        var showMoveSheet by remember { mutableStateOf(false) }
                        if (state.startableProjects.isNotEmpty() && !timelineState.isHistorical) {
                            ProjectBadge(
                                project = sessionProject,
                                onLongClick = { showMoveSheet = true },
                            )
                        } else {
                            sessionProject?.let { ProjectBadge(it) }
                        }
                        if (showMoveSheet) {
                            ProjectPickerSheet(
                                title = stringResource(R.string.chat_project_move_title),
                                projects = state.startableProjects,
                                selected = sessionProject,
                                allowDefault = false,
                                onSelect = { it?.let(viewModel::moveSessionToProject) },
                                onDismiss = { showMoveSheet = false },
                            )
                        }
                    }
                },
                providerUsage = {
                    ProviderUsageChip(
                        accountUsage = state.accountUsage,
                        sessionUsage = state.sessionUsage,
                        onClick = { showProviderUsageSheet = true },
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
            )

            // Context-window meter (used / full) — sits above the composer so it
            // stays visible while the session is active, grouped with the model
            // it belongs to without crowding the title or the control row.
            ContextUsageChip(
                usedTokens = state.usedContextTokens,
                fullTokens = state.fullContextTokens,
                compressionCount = state.compressionCount,
                promptCacheMiss = state.sessionUsage?.promptCacheMiss,
                promptCacheWarmUntil = state.sessionUsage?.promptCacheWarmUntil,
                onClick = {
                    showContextSheet = true
                    viewModel.fetchSessionDetailBreakdown()
                },
            )

            if (!timelineState.isHistorical) {
                PendingSendRecovery(
                    sends = state.pendingSends,
                    canSend = state.isConnected && state.isSessionReady,
                    mainTurnBusy = state.isMainTurnBusy,
                    onSendAgain = viewModel::sendQueuedNow,
                    onNewConversation = viewModel::sendPendingInNewConversation,
                    onDiscard = viewModel::discardPendingSend,
                    onAcknowledge = viewModel::acknowledgePendingSend,
                    onRemoveAcknowledged = viewModel::removeAcknowledgedPendingSend,
                    onOpenAttachment = viewModel::openAttachment,
                    onImageClick = { viewingImage = it },
                    queueHeld = state.queueHeld,
                    onResumeQueue = viewModel::resumeQueue,
                )
            }

            if (voiceLiveState.isActive && !voiceLiveState.isExpanded && !panelShowing) {
                VoiceLiveFloatingPill(
                    state = voiceLiveState,
                    onExpand = { viewModel.setLiveCallExpanded(true) },
                    onToggleMute = viewModel::toggleLiveCallMute,
                    onHangUp = viewModel::endLiveCall,
                )
            }

            if (state.isReadOnlyTranscript) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 2.dp,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("chat_read_only_transcript_banner"),
                ) {
                    Text(
                        text = stringResource(R.string.chat_cron_running_read_only_banner),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                }
            } else if (state.freeTierLimitCard != null) {
                val limitCard = state.freeTierLimitCard
                if (limitCard != null) {
                    com.m57.hermescontrol.ui.chat.components.FreeTierNoticeCard(
                        notice = limitCard,
                        compact = false,
                        onDismiss =
                            if (limitCard.dismissible == true) {
                                { viewModel.dismissFreeTierNotice(limitCard.id) }
                            } else {
                                null
                            },
                    )
                }
            } else {
                state.freeTierTrayNotice?.let { trayNotice ->
                    com.m57.hermescontrol.ui.chat.components.FreeTierNoticeCard(
                        notice = trayNotice,
                        compact = true,
                        onDismiss =
                            if (trayNotice.dismissible == true) {
                                { viewModel.dismissFreeTierNotice(trayNotice.id) }
                            } else {
                                null
                            },
                    )
                }
                PluginComposerExtras(
                    inputState = inputState,
                    isConnected = state.isConnected,
                )
                LaunchedEffect(state.currentSessionId, state.currentSessionModel) {
                    PluginHostRuntime.patchHostState(
                        sessionId = state.currentSessionId,
                        model = state.currentSessionModel,
                    )
                }
                LaunchedEffect(viewModel, inputState) {
                    PluginHostRuntime.composerActions.collect { action ->
                        when (action) {
                            is PluginComposerAction.Submit -> {
                                val modeOverride = if (action.steer) BusySendMode.GUIDE else null
                                if (viewModel.sendMessage(action.text, modeOverride = modeOverride)) {
                                    scrollController.jumpToBottom(animated = true)
                                }
                            }

                            is PluginComposerAction.Insert -> {
                                inputState.edit {
                                    val sep =
                                        if (length == 0) {
                                            ""
                                        } else if (action.mode == "block") {
                                            "\n"
                                        } else {
                                            " "
                                        }
                                    append("$sep${action.text}")
                                }
                            }

                            is PluginComposerAction.SetDraft -> {
                                inputState.edit {
                                    replace(0, length, action.text)
                                }
                            }

                            PluginComposerAction.Focus -> {}
                        }
                    }
                }
                ChatInputBar(
                    inputState = inputState,
                    receiveContentListener = imagePaste,
                    isReceivingContent = imagePaste.isReceiving,
                    onSend = {
                        if (!imagePaste.isReceiving) {
                            val rawText = inputState.text.toString()
                            if (PluginHostRuntime.snapshot.value.hasComposerMiddleware) {
                                scrollScope.launch {
                                    val transformed =
                                        PluginHostRuntime.runComposerMiddleware(
                                            text = rawText,
                                            sessionId = state.currentSessionId,
                                        )
                                    if (viewModel.sendMessage(transformed)) {
                                        composerDraft.accepted()
                                        focusManager.clearFocus(force = true)
                                        softwareKeyboard?.hide()
                                        scrollController.jumpToBottom(animated = true)
                                    }
                                }
                            } else if (viewModel.sendMessage(rawText)) {
                                composerDraft.accepted()
                                focusManager.clearFocus(force = true)
                                softwareKeyboard?.hide()
                                // Jump only after an accepted send. A readiness race keeps the draft intact.
                                scrollController.jumpToBottom(animated = true)
                            }
                        }
                    },
                    onMicTap = mediaLaunchers.onMicTap,
                    onMicHoldStart = mediaLaunchers.onMicHoldStart,
                    onMicHoldEnd = mediaLaunchers.onMicHoldEnd,
                    onMicHoldCancel = mediaLaunchers.onMicHoldCancel,
                    onMicLock = mediaLaunchers.onMicLock,
                    isRecordingVoice = mediaLaunchers.isRecordingVoice,
                    isVoiceNoteLocked = mediaLaunchers.isVoiceNoteLocked,
                    isTranscribingVoiceNote = state.isTranscribingVoiceNote,
                    enableVoiceNoteHold = state.voiceInputMode == VoiceInputMode.GATEWAY,
                    showLiveCallButton =
                        shouldShowLiveCallButton(
                            isConnected = state.isConnected,
                            status = voiceLiveStatus,
                            isRecordingVoice = mediaLaunchers.isRecordingVoice,
                            isTranscribingVoiceNote = state.isTranscribingVoiceNote,
                        ) && !voiceLiveState.isActive,
                    onLiveCallTap = requestStartLiveCall,
                    amplitudeProvider = mediaLaunchers.amplitudeProvider,
                    onStopGeneration = { viewModel.interruptSession() },
                    isAgentTyping = state.isAgentTyping,
                    canInterrupt = state.canInterrupt,
                    isConnected = state.isConnected,
                    // In a draft the composer is enabled although no server session exists.
                    isSessionReady = (state.isSessionReady || state.isDraftSession) && !timelineState.isHistorical,
                    sessionPreparationFailed = state.resumeError != null,
                    commandCatalog = state.commandCatalog,
                    slashUsageCounts = state.slashUsageCounts,
                    promptHistory = state.promptHistory,
                    promptHistorySuggestionsEnabled = state.promptHistorySuggestionsEnabled,
                    promptSuggestion = state.promptSuggestion,
                    onDismissPromptSuggestion = viewModel::dismissPromptSuggestion,
                    replyTarget = state.replyTarget,
                    onDismissReplyTarget = viewModel::clearReplyTarget,
                    pendingAttachments = state.pendingAttachments,
                    onCameraTap = mediaLaunchers.onCameraTap,
                    onImageTap = mediaLaunchers.onImageTap,
                    onFileTap = mediaLaunchers.onFileTap,
                    onRemoveAttachment = viewModel::removeAttachment,
                    onSendOriginalChange = viewModel::setAttachmentSendOriginal,
                    onPreviewAttachment = { attachment ->
                        if (attachment.isImage) {
                            viewingImage =
                                ImageViewerModel(
                                    model = attachment.uri,
                                    name = attachment.name,
                                    mimeType = attachment.mimeType,
                                )
                        }
                    },
                    // Composer toolbar wiring (PR 1)
                    currentSessionModel = state.currentSessionModel,
                    showModelProvider = state.showModelProvider,
                    reasoningLevel = state.reasoningLevel,
                    reasoningWireLevel = state.reasoningWireLevel,
                    pendingReasoningLevel = state.pendingReasoningLevel,
                    onModelTap = { viewModel.openModelPicker() },
                    onReasoningTap = { level -> viewModel.setReasoningLevel(level) },
                    canDisableReasoning = state.currentModelCapabilities?.can_disable_reasoning,
                    supportsReasoning = state.currentModelCapabilities?.reasoningSupport,
                    reasoningEfforts = state.currentModelCapabilities?.reasoning_efforts,
                    configuredEffort = state.currentModelCapabilities?.configured_effort,
                    fastMode = state.fastMode,
                    fastSupported = state.currentModelCapabilities?.fast == true,
                    isFastModeChanging = state.isFastModeChanging,
                    onToggleFastMode = { viewModel.toggleFastMode() },
                )
            }
        }

        ChatTimelineSheet(
            state = timelineState,
            onDismiss = viewModel::closeTimeline,
            onJump = viewModel::jumpToTimelineEntry,
            onLoadMore = viewModel::loadMoreTimeline,
            onRetry = viewModel::retryTimeline,
        )

        if (reloginState.visible) {
            ReloginDialog(
                state = reloginState,
                onDismiss = viewModel.relogin::dismiss,
                onRetry = viewModel.relogin::retry,
                onSelectProvider = viewModel.relogin::selectProvider,
                onSubmitPassword = viewModel.relogin::submitPassword,
                onStartBrowser = viewModel.relogin::startBrowser,
            )
        }

        // /update from chat (issue #862): confirm, then the shared progress
        // popup tracks the background update (live log tail + final state).
        updateConfirmation?.let {
            HermesUpdateConfirmationDialog(
                confirmation = it,
                onDismiss = viewModel.serverUpdate::closeConfirmation,
                onConfirm = viewModel.serverUpdate::applyConfirmedUpdate,
                onOpenChat = NavigationController::openChatSession,
            )
        }
        ActionProgressDialog(
            controller = viewModel.serverUpdate.progress,
            title = stringResource(R.string.system_update_progress_title),
            onOpenChat = NavigationController::openChatSession,
        )

        if (showActivitySheet) {
            ChatActivitySheet(
                state = activityState,
                currentSessionId = state.currentSessionId,
                showOpenInbox = !profileLockState.locked || ProfileLock.allows(InboxScreen),
                onDismiss = { showActivitySheet = false },
                onRefresh = { activityViewModel.refresh() },
                onOpenSession = { targetSessionId ->
                    showActivitySheet = false
                    if (targetSessionId != state.currentSessionId) {
                        viewModel.switchSession(targetSessionId)
                    }
                },
                onMarkRead = { targetSessionId ->
                    activityViewModel.markRead(targetSessionId)
                },
                onMarkAllRead = {
                    activityViewModel.markAllRead()
                },
                onOpenHistory = {
                    showActivitySheet = false
                    NavigationController.navigateTo(HistoryScreen)
                },
                onOpenInbox = {
                    showActivitySheet = false
                    NavigationController.navigateTo(InboxScreen)
                },
            )
        }

        // In-session model picker (issue #589) — opens on "/model".
        if (state.showModelPicker) {
            ModelPickerDialog(
                providers = state.modelPickerProviders,
                title = stringResource(R.string.chat_switch_model_title),
                isLoading = state.modelPickerLoading && state.modelPickerProviders.isEmpty(),
                pinnedModels = state.modelPickerPinned,
                onPinToggle = { provider, model -> viewModel.togglePinModel(provider, model) },
                showUseDefaultOption = state.modelPickerCanUseDefault,
                useDefaultEnabled = !state.isModelResetPending,
                onUseDefault = { viewModel.resetSessionModel() },
                servingFallback = state.modelPickerServingFallback,
                daybreakEnabled = state.daybreakEnabled,
                daybreakPending = state.daybreakPending,
                onDaybreakToggle = { viewModel.setDaybreak(it) },
                onSelect = { provider, model ->
                    viewModel.sendSlashModel(provider, model)
                },
                onDismiss = { viewModel.closeModelPicker() },
            )
        }

        // Expensive / Data-policy model confirmation dialog (issue #589 follow-up)
        if (state.modelSwitchConfirmMessage != null) {
            AlertDialog(
                onDismissRequest = { viewModel.dismissModelSwitchConfirm() },
                title = { Text(stringResource(R.string.model_expensive_title)) },
                text = { Text(state.modelSwitchConfirmMessage!!) },
                confirmButton = {
                    Button(onClick = { viewModel.confirmModelSwitchExpensive() }) {
                        Text(stringResource(R.string.model_confirm_continue))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissModelSwitchConfirm() }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }

        // #1588: multi-turn /undo N archives history; confirm before dispatching.
        state.undoConfirmCount?.let { turns ->
            AlertDialog(
                onDismissRequest = viewModel::dismissUndoConfirm,
                title = { Text(stringResource(R.string.chat_undo_confirm_title, turns)) },
                text = { Text(stringResource(R.string.chat_undo_confirm_desc)) },
                confirmButton = {
                    Button(onClick = viewModel::confirmUndo) {
                        Text(stringResource(R.string.chat_undo_confirm_action))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissUndoConfirm) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }

        if (showContextSheet) {
            ContextDetailSheet(
                breakdown = state.contextBreakdown,
                usedTokens = state.usedContextTokens,
                fullTokens = state.fullContextTokens,
                promptCacheMiss = state.sessionUsage?.promptCacheMiss,
                promptCacheWarmUntil = state.sessionUsage?.promptCacheWarmUntil,
                isLoading = state.isContextDetailLoading,
                errorMessage = state.contextDetailError,
                onRetry = viewModel::fetchSessionDetailBreakdown,
                onDismiss = { showContextSheet = false },
            )
        }

        if (showProviderUsageSheet) {
            ProviderUsageDetailSheet(
                accountUsage = state.accountUsage,
                sessionUsage = state.sessionUsage,
                fetchedAtMs = state.accountUsageFetchedAtMs,
                isLoading = state.isAccountUsageLoading,
                onRefresh = { viewModel.refreshAccountUsage(force = true) },
                onDismiss = { showProviderUsageSheet = false },
            )
        }

        if (showSessionControlSheet) {
            SessionControlSheet(
                state = sessionControlState,
                sessionBusy =
                    streamingState.streamingMessage != null ||
                        streamingState.isThinking ||
                        streamingState.isReasoning ||
                        state.isSending,
                onRefresh = { viewModel.hydrateSessionControl(background = false) },
                onAction = { action, args -> viewModel.runSessionControlAction(action, args) },
                onDismissError = viewModel::dismissSessionControlError,
                onDismissNotice = viewModel::dismissSessionControlNotice,
                onDismiss = { showSessionControlSheet = false },
            )
        }

        if (showSubagentInspectionSheet) {
            SubagentInspectionSheet(
                indicators = state.subagentIndicators,
                todos = state.todos,
                processes = state.backgroundProcesses,
                killingProcessId = state.killingProcessId,
                onKillProcess = { id -> viewModel.killBackgroundProcess(id) },
                inspectingSubagentId = state.inspectingSubagentId,
                subagentTranscript = state.subagentTranscript,
                onToggleTranscript = { subagentId -> viewModel.toggleSubagentTranscript(subagentId) },
                onRetryTranscript = { viewModel.retrySubagentTranscript() },
                onSteerSubagent = { indicator, msg -> viewModel.steerSubagent(indicator, msg) },
                onStopSubagent = { indicator -> viewModel.stopSubagent(indicator) },
                onDismiss = {
                    showSubagentInspectionSheet = false
                    viewModel.closeSubagentTranscript()
                },
            )
        }

        state.btwState?.let { btw ->
            SideQuestionSheet(
                state = btw,
                onDismiss = { viewModel.dismissBtw() },
            )
        }

        viewingImage?.let { image ->
            MediaViewerDialog(
                mediaUri = image.model,
                onDismissRequest = { viewingImage = null },
                title = image.name.ifBlank { null },
                mimeType = image.mimeType,
            )
        }

        viewingArtifact?.let { artifact ->
            ArtifactPreviewDialog(
                artifact = artifact,
                onDismissRequest = { viewingArtifact = null },
            )
        }

        if (showArtifactsSheet) {
            @Suppress("DEPRECATION")
            val artifactsClipboard = LocalClipboardManager.current
            val copiedToast = stringResource(R.string.chat_artifacts_copied_toast)
            val openLinkFailedToast = stringResource(R.string.chat_artifacts_open_link_failed)
            ChatArtifactsSheet(
                artifacts = sessionArtifacts,
                savingAttachmentPath = pendingSavePath ?: transcriptState.savingAttachmentPath,
                openingAttachmentPath = transcriptState.openingAttachmentPath,
                onDismiss = { showArtifactsSheet = false },
                onOpenImage = { viewingImage = it },
                onOpenPreview = { viewingArtifact = it },
                onOpenFile = viewModel::openAttachment,
                onSaveAttachment = onSaveAttachment,
                onOpenUrl = { url ->
                    if (url.startsWith("http://", ignoreCase = true) ||
                        url.startsWith("https://", ignoreCase = true)
                    ) {
                        try {
                            launchExternalActivity {
                                val intent =
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                context.startActivity(intent)
                            }
                        } catch (_: Exception) {
                            scrollScope.launch { snackbarHostState.showSnackbar(openLinkFailedToast) }
                        }
                    }
                },
                onCopyText = { text ->
                    artifactsClipboard.setText(AnnotatedString(text))
                    scrollScope.launch {
                        snackbarHostState.showSnackbar(SuccessSnackbarVisuals(copiedToast))
                    }
                },
                onJumpToMessage = { messageId ->
                    jumpToMessageRequest = JumpToMessageRequest(messageId = messageId)
                },
            )
        }

        if (connectionOperationState.operation != null) {
            val openConnectionBrowser: (String, String) -> Unit = { operationId, url ->
                if (ConnectorUrlValidator.isValidHttpsUrl(url)) {
                    try {
                        launchExternalActivity {
                            viewModel.connectionBrowserLaunched(operationId)
                            val intent =
                                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            context.startActivity(intent)
                        }
                    } catch (_: Exception) {
                        viewModel.connectionBrowserLaunchFailed()
                        scrollScope.launch { snackbarHostState.showSnackbar(browserLaunchError) }
                    }
                }
            }
            ConnectionSetupSheet(
                state = connectionOperationState,
                onRespond = viewModel::respondToConnection,
                onContinue = viewModel::continueConnectionOperation,
                onOpenBrowser = openConnectionBrowser,
                onSignIn = { targetName, fallbackUrl ->
                    viewModel.signInConnection(targetName, fallbackUrl, openConnectionBrowser)
                },
                onDismiss = viewModel::continueConnectionOperation,
                locked = profileLocked,
            )
        }

        SessionIntegrationsSheet(
            uiState = connectorsState,
            sessionId = connectorsState.sessionId,
            onDismiss = connectorsViewModel::hide,
            onRefresh = { connectorsViewModel.refresh(force = true) },
            onConnect = { slug, reconnect -> connectorsViewModel.connect(slug, reconnect) },
            onClearError = connectorsViewModel::clearError,
        )

        if (showConnectionSwitcher && !profileLocked) {
            ConnectionQuickSwitcherSheet(
                profiles = settingsState.profiles,
                selectedProfileId = settingsState.selectedProfileId,
                fallbackBaseUrl = settingsState.baseUrl,
                onSelectProfile = { profileId ->
                    showConnectionSwitcher = false
                    if (profileId != settingsState.selectedProfileId) {
                        settingsViewModel.selectProfile(profileId)
                    }
                },
                onOpenConnectionSettings = {
                    showConnectionSwitcher = false
                    NavigationController.navigateTo(SettingsConnection)
                },
                onDismiss = { showConnectionSwitcher = false },
            )
        }

        if (showMcpToggle && !profileLocked) {
            McpQuickToggleSheet(
                toolsets = mcpState.toolsets,
                mcpServers = mcpState.mcpServers,
                isLoading = mcpState.isLoading,
                errorMessage = mcpState.errorMessage,
                onToggleToolset = viewModel::toggleMcpToolset,
                onToggleMcpServer = viewModel::toggleMcpServer,
                onDismiss = {
                    showMcpToggle = false
                },
            )
        }

        if (voiceLiveState.isActive && voiceLiveState.isExpanded && !panelShowing) {
            VoiceLiveSheet(
                state = voiceLiveState,
                onCollapse = { viewModel.setLiveCallExpanded(false) },
                onToggleMute = viewModel::toggleLiveCallMute,
                onSelectAudioRoute = viewModel::selectLiveCallAudioRoute,
                onHangUp = viewModel::endLiveCall,
            )
        }
    }
}

@Composable
internal fun ChatBackgroundConnectionMenuItem(
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.settings_keep_connected_in_background_title)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.CloudSync,
                contentDescription = null,
            )
        },
        trailingIcon = {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                Box(
                    modifier = Modifier.size(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = onToggle,
                        modifier = Modifier.testTag("chat_menu_keep_connected_checkbox"),
                    )
                }
            }
        },
        onClick = { onToggle(!checked) },
        modifier = Modifier.testTag("chat_menu_keep_connected"),
    )
}

/** Marks a snackbar as a confirmation, so the host picks the success colours without guessing from its action. */
internal class SuccessSnackbarVisuals(
    override val message: String,
    override val actionLabel: String? = null,
    override val withDismissAction: Boolean = false,
    override val duration: SnackbarDuration = SnackbarDuration.Short,
) : SnackbarVisuals
