@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.m57.hermescontrol.ui.chat

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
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
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.PhoneBotsScreen
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.AttachmentSource
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.session.SessionReadMarker
import com.m57.hermescontrol.data.session.sessionAttentionScopeKey
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.launchExternalActivityWithLease
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.share.ShareInbox
import com.m57.hermescontrol.theme.LocalChatFontScale
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.chat.artifacts.ArtifactModel
import com.m57.hermescontrol.ui.chat.artifacts.ArtifactPreviewDialog
import com.m57.hermescontrol.ui.chat.components.ChatConnectionBanner
import com.m57.hermescontrol.ui.chat.components.ChatInputBar
import com.m57.hermescontrol.ui.chat.components.ChatLifecycleEffects
import com.m57.hermescontrol.ui.chat.components.ChatLoadingOverlay
import com.m57.hermescontrol.ui.chat.components.ChatResumeErrorOverlay
import com.m57.hermescontrol.ui.chat.components.ChatScrollToBottomFab
import com.m57.hermescontrol.ui.chat.components.ConnectionSetupSheet
import com.m57.hermescontrol.ui.chat.components.MediaViewerDialog
import com.m57.hermescontrol.ui.chat.components.PendingSendRecovery
import com.m57.hermescontrol.ui.chat.components.ReloginDialog
import com.m57.hermescontrol.ui.chat.components.ReplyErrorCard
import com.m57.hermescontrol.ui.chat.components.SearchBarRow
import com.m57.hermescontrol.ui.chat.components.VoiceLiveFloatingPill
import com.m57.hermescontrol.ui.chat.components.VoiceLiveSheet
import com.m57.hermescontrol.ui.chat.components.appendSharedComposerDraft
import com.m57.hermescontrol.ui.chat.components.rememberChatImagePaste
import com.m57.hermescontrol.ui.chat.components.rememberChatMediaLaunchers
import com.m57.hermescontrol.ui.chat.components.rememberChatScrollController
import com.m57.hermescontrol.ui.chat.components.rememberChatTimelineListState
import com.m57.hermescontrol.ui.chat.components.rememberPersistentComposerDraft
import com.m57.hermescontrol.ui.chat.components.replaceComposerDraft
import com.m57.hermescontrol.ui.chat.components.restoreRejectedComposerDraft
import com.m57.hermescontrol.ui.chat.components.shouldShowLiveCallButton
import com.m57.hermescontrol.ui.chat.components.tailContentKey
import com.m57.hermescontrol.ui.chat.display.AgentScreen
import com.m57.hermescontrol.ui.chat.display.LocalOpenScreen
import com.m57.hermescontrol.ui.chat.fullbleed.FullBleedChatList
import com.m57.hermescontrol.ui.chat.fullbleed.TranscriptActions
import com.m57.hermescontrol.ui.chat.fullbleed.fullBleedItemKeys
import com.m57.hermescontrol.ui.chat.fullbleed.groupIntoTurns
import com.m57.hermescontrol.ui.chat.fullbleed.searchMatchToLazyIndex
import com.m57.hermescontrol.ui.chat.fullbleed.toolGroupForMessage
import com.m57.hermescontrol.ui.common.CredentialWarningBanner
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.ReadableContentMaxWidth
import com.m57.hermescontrol.util.ConnectorUrlValidator
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SESSION_SYNC_INTERVAL_MS = 30_000L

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
    viewModel: ChatViewModel = viewModel(),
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
    val connectionOperationState by viewModel.connectionOperationState.collectAsStateWithLifecycle()
    // Issue #1642: the open session is "seen". Clear its Done/Failed mark and suppress new ones while it is
    // on screen; leaving Chat or backgrounding the app lets later completions mark it again.
    androidx.lifecycle.compose.LifecycleResumeEffect(state.currentSessionId) {
        SessionAttentionStore.setViewing(
            sessionAttentionScopeKey(AuthManager.currentDataScope()),
            state.currentSessionId,
        )
        // Shared read watermark: mark read now and again on leaving, so every device clears the Done badge.
        val markReadOnLeave = SessionReadMarker.shared.chatOpened(state.currentSessionId)
        onPauseOrDispose {
            SessionAttentionStore.setViewing(null, null)
            markReadOnLeave()
        }
    }
    // Snapshot-backed search state — read directly so only the scopes that
    // read its fields recompose on search changes (bar, matched bubbles).
    val searchState = viewModel.searchState
    val transcriptSearch = remember(state.currentSessionId) { ChatSearchState() }
    val localeTag = LocalConfiguration.current.locales.toLanguageTags()
    LaunchedEffect(localeTag) { viewModel.onLocaleObserved(localeTag) }
    val displayedMessages = remember(transcriptState.messages) { phoneMessages(transcriptState.messages) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> {
                        viewModel.connectionBrowserPaused()
                    }

                    Lifecycle.Event.ON_RESUME -> {
                        viewModel.connectionBrowserReturned()?.let {
                            ExternalActivityLifecycleGuard.externalActivityReturned()
                            viewModel.wakeConnectionOperation(it)
                        }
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
            if (activity?.isChangingConfigurations != true && viewModel.abandonConnectionBrowser()) {
                ExternalActivityLifecycleGuard.externalActivityReturned()
            }
        }
    }
    val listState = rememberChatTimelineListState()
    val scrollScope = rememberCoroutineScope()
    val scrollController = rememberChatScrollController(listState, scrollScope)
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val bots = rememberPhoneBots(connected = state.connectionStatus == ConnectionStatus.CONNECTED)
    var showScreen by remember(state.currentSessionId) { mutableStateOf(false) }
    var showActivity by remember(state.currentSessionId, state.isAgentTyping) { mutableStateOf(false) }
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
            }
            while (state.currentSessionId != null && state.connectionStatus == ConnectionStatus.CONNECTED) {
                delay(SESSION_SYNC_INTERVAL_MS)
                viewModel.syncCurrentSession()
            }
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
    LaunchedEffect(inputState, state.composerTextToRestore) {
        state.composerTextToRestore?.let { text ->
            inputState.restoreRejectedComposerDraft(text)
            viewModel.consumeComposerTextRestore()
        }
    }
    val reloginState by viewModel.reloginState.collectAsStateWithLifecycle()
    var viewingImage by rememberSaveable { mutableStateOf<ImageViewerModel?>(null) }
    var viewingArtifact by remember { mutableStateOf<ArtifactModel?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val imagePaste =
        rememberChatImagePaste(viewModel) { message ->
            scrollScope.launch { snackbarHostState.showSnackbar(message) }
        }
    val launchExternalActivity: (() -> Unit) -> Unit = { launch ->
        launchExternalActivityWithLease(context, launch)
    }

    val browserLaunchError = stringResource(R.string.session_integrations_err_browser_launch)

    // Live voice opens from the header's voice button (design: Sentence + Ink header).
    val voiceLiveStatus by viewModel.voiceLiveStatus.collectAsStateWithLifecycle()
    val voiceLiveState by viewModel.voiceLiveState.collectAsStateWithLifecycle()
    val mascotState =
        when {
            !state.isConnected -> MascotState.Offline
            voiceLiveState.phase == VoiceLivePhase.LISTENING && !voiceLiveState.isMuted -> MascotState.Listening
            state.isAgentTyping || voiceLiveState.phase == VoiceLivePhase.THINKING -> MascotState.Working
            else -> MascotState.Idle
        }
    LaunchedEffect(voiceLiveState.errorMessage) {
        val err = voiceLiveState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(err)
        viewModel.dismissLiveCallError()
    }
    val liveCallPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            if (results[Manifest.permission.RECORD_AUDIO] == true) viewModel.startLiveCall()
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

    val isChatContentReadable =
        !reloginState.visible && state.sudoPrompt == null && state.secretPrompt == null &&
            !showSettings && !showActivity && !showScreen && viewingImage == null && viewingArtifact == null &&
            connectionOperationState.operation == null

    // Lifecycle effects, permissions, session switching, auto-scroll, errors
    ChatLifecycleEffects(
        sessionId = sessionId,
        connectionStatus = state.connectionStatus,
        currentSessionId = state.currentSessionId,
        messages = state.messages,
        errorMessage = state.errorMessage,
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
    )
    androidx.activity.compose.BackHandler(enabled = searchState.isActive) { viewModel.clearSearch() }

    HermesScaffold(
        showConnectionBanner = false,
        modifier = modifier,
        pinTopBar = true,
        drawerGesturesEnabled = false,
        title = {
            val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            AnimatedContent(
                targetState = searchState.isActive,
                transitionSpec = { (fadeIn(effects) togetherWith fadeOut(effects)).using(null) },
                label = "search header",
            ) { searching ->
                if (searching) {
                    SearchBarRow(
                        searchMatchCount = searchState.matchTotal,
                        searchMatchCapped = searchState.matchCapped,
                        searchQuery = searchState.query,
                        onQueryChange = { viewModel.setSearchQuery(it) },
                        onClose = { viewModel.clearSearch() },
                    )
                } else {
                    val canCall =
                        shouldShowLiveCallButton(
                            isConnected = state.isConnected,
                            status = voiceLiveStatus,
                            isRecordingVoice = mediaLaunchers.isRecordingVoice,
                            isTranscribingVoiceNote = state.isTranscribingVoiceNote,
                        ) && !voiceLiveState.isActive
                    PhoneHeader(
                        onSearch = { viewModel.toggleSearch() },
                        onSettings = { showSettings = true },
                        onVoice = if (canCall) requestStartLiveCall else null,
                        bot = bots.current,
                        mascotState = mascotState,
                        onBack =
                            if (profileLocked) {
                                null
                            } else {
                                { NavigationController.goBack(PhoneBotsScreen) }
                            },
                    )
                }
            }
        },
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

            credentialWarning?.let { warning ->
                CredentialWarningBanner(
                    warning = warning,
                    onFix = null,
                    onDismiss = { HermesWsClient.clearCredentialWarning() },
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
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

                CompositionLocalProvider(LocalOpenScreen provides { showScreen = true }) {
                    FullBleedChatList(
                        transcript =
                            transcriptState.copy(
                                savingAttachmentPath = pendingSavePath ?: transcriptState.savingAttachmentPath,
                                messages = displayedMessages,
                                streamingState =
                                    streamingState.copy(
                                        streamingMessage = streamingState.streamingMessage?.let { it.forPhone() },
                                    ),
                                isAgentTyping = false,
                                typingEffectEnabled = false,
                                messageStatsEnabled = false,
                                isCompressing = false,
                                compressionStatus = null,
                            ),
                        actions =
                            TranscriptActions(
                                onLoadOlder = viewModel::loadOlderMessages,
                                onOpenAttachment = viewModel::openAttachment,
                                onSaveAttachment = onSaveAttachment,
                                onImageClick = { viewingImage = it },
                                onArtifactClick = { viewingArtifact = it },
                                onRespondApproval = { action, requestId, reason ->
                                    viewModel.respondToApproval(action, requestId, reason)
                                },
                                onRespondClarify = viewModel::respondToClarify,
                                onRespondClarifyBatch = viewModel::respondToClarifyBatch,
                                onDismissClarify = viewModel::dismissClarify,
                                onShowMessage = { message ->
                                    scrollScope.launch { snackbarHostState.showSnackbar(message) }
                                },
                                onRespondVaultUnlock = viewModel::respondToVaultUnlock,
                                onDismissVaultUnlock = viewModel::dismissVaultUnlock,
                                onRespondVaultSaveLogin = viewModel::respondToVaultSaveLogin,
                                onDismissVaultSaveLogin = viewModel::dismissVaultSaveLogin,
                                onRespondVaultCode = viewModel::respondToVaultCode,
                                onDismissVaultCode = viewModel::dismissVaultCode,
                                onToggleSpeak = {},
                                onDraft = { text ->
                                    inputState.appendSharedComposerDraft(text)
                                    scrollController.jumpToBottom(animated = true)
                                },
                            ),
                        // Typing in the results layer must not move the underlying conversation.
                        searchState = transcriptSearch,
                        listState = listState,
                        scrollController = scrollController,
                        chatFontScale = LocalChatFontScale.current,
                        emptyState = {
                            PhoneWelcome(
                                bot = bots.current,
                                onSuggestion = { text ->
                                    inputState.appendSharedComposerDraft(text)
                                    scrollController.jumpToBottom(animated = true)
                                },
                            )
                        },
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
                                        onOpenLogs = null,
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
                }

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
            }
            val working =
                state.isAgentTyping && state.clarifyRequest == null &&
                    state.messages.none { it.approvalInfo != null }
            if (working || showActivity) {
                PhoneActivity(
                    bot = bots.current,
                    mascotState = mascotState,
                    messages = transcriptState.messages,
                    writing = !streamingState.streamingMessage?.content.isNullOrBlank(),
                    onClick = { showActivity = true },
                    expanded = showActivity,
                    working = working,
                    onScreen = {
                        showActivity = false
                        showScreen = true
                    },
                    onDismiss = { showActivity = false },
                )
            }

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

            VoiceLiveFloatingPill(
                state = voiceLiveState,
                onExpand = { viewModel.setLiveCallExpanded(true) },
                onToggleMute = viewModel::toggleLiveCallMute,
                onHangUp = viewModel::endLiveCall,
            )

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
            } else {
                ChatInputBar(
                    inputState = inputState,
                    receiveContentListener = imagePaste,
                    isReceivingContent = imagePaste.isReceiving,
                    onSend = {
                        if (!imagePaste.isReceiving &&
                            viewModel.sendMessage(inputState.text.toString(), interpretCommands = false)
                        ) {
                            composerDraft.accepted()
                            focusManager.clearFocus(force = true)
                            softwareKeyboard?.hide()
                            // Jump only after an accepted send. A readiness race keeps the draft intact.
                            scrollController.jumpToBottom(animated = true)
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
                    compact = true,
                    amplitudeProvider = mediaLaunchers.amplitudeProvider,
                    onStopGeneration = { viewModel.interruptSession() },
                    isAgentTyping = state.isAgentTyping,
                    canInterrupt = state.canInterrupt,
                    isConnected = state.isConnected,
                    // In a draft the composer is enabled although no server session exists.
                    isSessionReady = (state.isSessionReady || state.isDraftSession) && !timelineState.isHistorical,
                    sessionPreparationFailed = state.resumeError != null,
                    commandCatalog = state.commandCatalog,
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
                )
            }
        }

        AnimatedVisibility(
            visible = searchState.isActive,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
        ) {
            ConversationSearchResults(searchState, displayedMessages) { message, match ->
                val turns = groupIntoTurns(displayedMessages, transcriptState.groupConsecutiveTools)
                val index =
                    searchMatchToLazyIndex(turns, displayedMessages, match)
                        ?: toolGroupForMessage(turns, message.id)?.let { group ->
                            fullBleedItemKeys(turns).indexOf(group.key).takeIf { it >= 0 }
                        }
                if (index != null) {
                    val landing = searchLanding(message, match, searchState.query)
                    transcriptSearch.landing = null
                    viewModel.clearSearch()
                    scrollController.scrollToSearchMatch(
                        index,
                        match.contentOffset,
                        searchTextFor(message, match.target).length,
                        onPositioned = landing?.let { target -> { transcriptSearch.landing = target } },
                    )
                }
            }
        }

        if (showScreen) AgentScreen { showScreen = false }
        if (showSettings) {
            PhoneSettings(
                locked = profileLocked,
                connectionStatus = state.connectionStatus,
                onScreen = {
                    showSettings = false
                    showScreen = true
                },
                onDismiss = { showSettings = false },
                onDraftInstructions = { text ->
                    inputState.appendSharedComposerDraft(text)
                    showSettings = false
                },
                botName = bots.current.name,
                botCat = bots.current.cat,
            )
        }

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

        if (connectionOperationState.operation != null) {
            ConnectionSetupSheet(
                state = connectionOperationState,
                onRespond = viewModel::respondToConnection,
                onContinue = viewModel::continueConnectionOperation,
                onOpenBrowser = { operationId, url ->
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
                },
                onDismiss = viewModel::continueConnectionOperation,
                locked = profileLocked,
            )
        }
        if (voiceLiveState.isActive && voiceLiveState.isExpanded) {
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
