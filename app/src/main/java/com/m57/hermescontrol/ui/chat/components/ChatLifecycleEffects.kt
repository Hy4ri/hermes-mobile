package com.m57.hermescontrol.ui.chat.components

import android.Manifest
import android.content.ClipData
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.PendingNewChatNavigation
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.notification.DetachedReplyAdmissions
import com.m57.hermescontrol.notification.ReplyNotificationTracker
import com.m57.hermescontrol.notification.replyNotificationScopeId
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.ChatViewModel
import com.m57.hermescontrol.ui.chat.ClarifyUi
import com.m57.hermescontrol.ui.chat.SecretPromptUi
import com.m57.hermescontrol.ui.chat.SudoPromptUi
import com.m57.hermescontrol.ui.common.ConfirmDialog
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun ChatLifecycleEffects(
    sessionId: String?,
    connectionStatus: ConnectionStatus,
    currentSessionId: String?,
    messages: List<ChatMessage>,
    errorMessage: String?,
    backgroundCompleteMessage: String?,
    openError: String?,
    clarifyRequest: ClarifyUi?,
    sudoPrompt: SudoPromptUi?,
    secretPrompt: SecretPromptUi?,
    listState: LazyListState,
    scrollController: ChatScrollController,
    snackbarHostState: SnackbarHostState,
    viewModel: ChatViewModel,
    isOverlayActive: Boolean = false,
    hasUnsentWork: Boolean = false,
    deferTileNavigation: Boolean = false,
    onClearDraft: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Switch to session from notification/history
    val pendingNavigation = NavigationController.pendingChatNavigation
    val pendingNewChatNavigation = NavigationController.pendingNewChatNavigation

    fun canStart(request: PendingNewChatNavigation): Boolean =
        (request.scope == null || request.scope == AuthManager.currentDataScope()) && request.canStart()

    val tileNavigationAllowed =
        TileNavigationGuard(
            request = pendingNewChatNavigation?.takeIf(::canStart),
            hasUnsentWork = hasUnsentWork,
            deferred = deferTileNavigation || connectionStatus != ConnectionStatus.CONNECTED,
            onConfirm = {
                // Consume and start in the click itself: consent must not be banked while offline,
                // where the user could add more work before a later reconnect (#1603).
                NavigationController.consumePendingNewChatNavigation()?.let { request ->
                    if (canStart(request)) {
                        onClearDraft()
                        viewModel.startNewChat(request.project)
                    }
                }
            },
            onCancel = { NavigationController.consumePendingNewChatNavigation() },
        )
    LaunchedEffect(
        sessionId,
        pendingNavigation,
        pendingNewChatNavigation,
        connectionStatus,
        tileNavigationAllowed,
    ) {
        if (connectionStatus != ConnectionStatus.CONNECTED) return@LaunchedEffect
        if (!tileNavigationAllowed) return@LaunchedEffect
        val newChatRequest = NavigationController.consumePendingNewChatNavigation()
        val request = NavigationController.consumePendingChatNavigation()
        if (newChatRequest != null) {
            if (!canStart(newChatRequest)) return@LaunchedEffect
            if (newChatRequest.protectsDraft) onClearDraft()
            viewModel.startNewChat(newChatRequest.project)
            return@LaunchedEffect
        }
        // A shortcut may have waited for the socket while its server/profile was switched (#1602).
        if (request?.scope != null && request.scope != AuthManager.currentDataScope()) return@LaunchedEffect
        val target = if (request == null) sessionId else request.sessionId
        if (!target.isNullOrBlank()) {
            viewModel.switchSession(target, readOnly = request?.readOnly == true)
        }
        if (request?.scrollToBottom == true) {
            scrollController.jumpToBottom(animated = false)
        }
    }

    // Land instantly at the bottom on a session switch (issue #682).
    LaunchedEffect(currentSessionId) {
        if (currentSessionId != null) {
            scrollController.jumpToBottom(animated = false)
        }
    }

    // Re-sync chat preferences immediately when one-time post-login onboarding closes
    // over an already-composed ChatScreen.
    val settingsOnboardingCompleted by AuthManager.settingsOnboardingCompletedFlow.collectAsStateWithLifecycle()
    LaunchedEffect(settingsOnboardingCompleted) {
        if (settingsOnboardingCompleted) {
            viewModel.refreshSettings()
        }
    }

    // Refresh chat state when the app returns to the foreground.
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        viewModel.refreshSettings()
                        viewModel.refreshCurrentSession()
                    }

                    else -> {}
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val messageMap = remember(messages) { messages.associateBy { it.id } }

    // Auto-dismiss reply notifications when their message is displayed in the viewport
    LaunchedEffect(lifecycleOwner, currentSessionId, messageMap, listState, isOverlayActive) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow<List<ChatMessage>> {
                if (currentSessionId.isNullOrBlank() || isOverlayActive) {
                    emptyList()
                } else {
                    ChatReadObserver.findVisibleAssistantMessages(listState.layoutInfo, messageMap)
                }
            }.distinctUntilChanged()
                .collect { visibleAssistantMsgs ->
                    val owner = AuthManager.currentDataScope()
                    val scopeId = owner?.let(::replyNotificationScopeId)
                    for (msg in visibleAssistantMsgs) {
                        if (owner != null && currentSessionId != null) {
                            msg.completionId?.let {
                                DetachedReplyAdmissions.process.markVisible(
                                    owner,
                                    currentSessionId,
                                    it,
                                )
                            }
                        }
                        ReplyNotificationTracker.onMessageVisible(
                            context = context,
                            scopeId = scopeId,
                            sessionId = currentSessionId,
                            completionId = msg.completionId,
                        )
                    }
                }
        }
    }

    // Request POST_NOTIFICATIONS permission on Android 13+
    val requestNotificationPermission =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { /* granted */ }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            if (ContextCompat.checkSelfPermission(context, permission) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermission.launch(permission)
            }
        }
    }

    // Show error as snackbar
    val clipboard = LocalClipboard.current
    val copyLabel = stringResource(R.string.action_copy_error)
    // Own scope + immediate clear: a later `errorMessage = null` elsewhere must not cancel a visible popup.
    val snackbarScope = rememberCoroutineScope()
    LaunchedEffect(errorMessage) {
        errorMessage?.let { error ->
            viewModel.clearError()
            snackbarScope.launch {
                val result =
                    snackbarHostState.showSnackbar(
                        error,
                        actionLabel = copyLabel,
                        duration = SnackbarDuration.Long,
                        withDismissAction = true,
                    )
                if (result == SnackbarResult.ActionPerformed) {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, error)))
                }
            }
        }
    }

    // Show background-complete as a non-blocking snackbar (issue #527)
    LaunchedEffect(backgroundCompleteMessage) {
        backgroundCompleteMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearBackgroundComplete()
        }
    }

    // Show attachment-open failures as a non-blocking snackbar (issue #724)
    LaunchedEffect(openError) {
        openError?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearOpenError()
        }
    }

    // Sudo / secret prompt dialogs (issue #524)
    sudoPrompt?.let { prompt ->
        SudoPromptDialog(
            onConfirm = viewModel::respondToSudo,
            onDismiss = viewModel::dismissSudo,
        )
    }

    secretPrompt?.let { prompt ->
        SecretPromptDialog(
            onConfirm = viewModel::respondToSecret,
            onDismiss = viewModel::dismissSecret,
            envVar = prompt.envVar,
            prompt = prompt.prompt,
        )
    }
}

/** #1603: require explicit consent before a system action can replace unsent work. */
@Composable
internal fun TileNavigationGuard(
    request: PendingNewChatNavigation?,
    hasUnsentWork: Boolean,
    deferred: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
): Boolean {
    if (request?.protectsDraft != true) return true
    if (deferred) return false
    if (hasUnsentWork) {
        ConfirmDialog(
            title = stringResource(R.string.skills_discard_title),
            message = stringResource(R.string.skills_discard_message),
            confirmText = stringResource(R.string.action_discard),
            isDestructive = true,
            onConfirm = onConfirm,
            onDismiss = onCancel,
        )
    }
    return !hasUnsentWork
}
