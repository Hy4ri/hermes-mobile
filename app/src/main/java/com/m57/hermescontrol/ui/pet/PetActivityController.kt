package com.m57.hermescontrol.ui.pet

import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.ui.chat.ToolStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Pure snapshot of chat state relevant to pet animation and unread status.
 */
data class ChatPetSignals(
    val sessionKey: String = "",
    val isMainTurnBusy: Boolean = false,
    val isThinking: Boolean = false,
    val isReasoning: Boolean = false,
    val hasRunningTool: Boolean = false,
    val latestFailedToolId: String? = null,
    val replyFailureKey: String? = null,
    val awaitingInput: Boolean = false,
    val todosAllDone: Boolean = false,
)

fun ChatUiState.toPetSignals(streaming: StreamingState): ChatPetSignals {
    val scopeKey = composerScope?.persistentKey("pet-chat").orEmpty()
    val sessionKey = "$scopeKey|${currentSessionId.orEmpty()}"
    val runningTool =
        messages.any { it.role == MessageRole.TOOL && it.toolStatus == ToolStatus.RUNNING } ||
            streaming.streamingMessage?.toolStatus == ToolStatus.RUNNING
    val latestFailedToolId =
        messages.lastOrNull { it.role == MessageRole.TOOL && it.toolStatus == ToolStatus.FAILED }?.let {
            it.toolCallId.ifBlank { it.id }
        }
    val hasPendingApproval = messages.any { it.approvalInfo != null }
    val awaitingInput =
        clarifyRequest != null ||
            sudoPrompt != null ||
            secretPrompt != null ||
            vaultUnlockPrompt != null ||
            vaultSaveLoginPrompt != null ||
            vaultCodePrompt != null ||
            hasPendingApproval
    val failureKey = replyFailure?.id
    return ChatPetSignals(
        sessionKey = sessionKey,
        isMainTurnBusy = isMainTurnBusy,
        isThinking = isThinking || streaming.isThinking,
        isReasoning = streaming.isReasoning,
        hasRunningTool = runningTool,
        latestFailedToolId = latestFailedToolId,
        replyFailureKey = failureKey,
        awaitingInput = awaitingInput,
        todosAllDone = todosAllDone(todos.map { it.status }),
    )
}

/**
 * Bridges chat UI/stream signals into [PetActivity], [PetState], and [unread].
 *
 * Pure coroutine class: flash timers run on [scope] so tests can advance virtual time
 * deterministically. Every new flash cancels the previous flash job so stale timers
 * cannot clear a newer beat.
 */
class PetActivityController(
    private val scope: CoroutineScope,
) {
    private val _activity = MutableStateFlow(PetActivity())
    val activity: StateFlow<PetActivity> = _activity.asStateFlow()

    private val _state = MutableStateFlow(PetState.IDLE)
    val state: StateFlow<PetState> = _state.asStateFlow()

    private fun updateActivity(transform: (PetActivity) -> PetActivity) {
        val next = transform(_activity.value)
        _activity.value = next
        _state.value = derivePetState(next)
    }

    private val _unread = MutableStateFlow(false)
    val unread: StateFlow<Boolean> = _unread.asStateFlow()

    private var flashJob: Job? = null
    private var isChatVisible: Boolean = true
    private var lastSessionKey: String? = null
    private var wasBusy: Boolean = false
    private var lastFailedToolId: String? = null
    private var lastReplyFailureKey: String? = null

    fun onChatSnapshot(snapshot: ChatPetSignals) {
        if (lastSessionKey != null && lastSessionKey != snapshot.sessionKey) {
            reset()
        }
        val isInitialForSession = lastSessionKey != snapshot.sessionKey
        lastSessionKey = snapshot.sessionKey

        val newToolFailure =
            !isInitialForSession &&
                snapshot.latestFailedToolId != null &&
                snapshot.latestFailedToolId != lastFailedToolId
        val newReplyFailure =
            !isInitialForSession &&
                snapshot.replyFailureKey != null &&
                snapshot.replyFailureKey != lastReplyFailureKey
        val completedCleanly =
            !isInitialForSession &&
                wasBusy &&
                !snapshot.isMainTurnBusy &&
                snapshot.replyFailureKey == null &&
                !snapshot.awaitingInput

        lastFailedToolId = snapshot.latestFailedToolId
        lastReplyFailureKey = snapshot.replyFailureKey
        wasBusy = snapshot.isMainTurnBusy

        updateActivity { current ->
            current.copy(
                busy = snapshot.isMainTurnBusy,
                reasoning = snapshot.isThinking || snapshot.isReasoning,
                toolRunning = snapshot.hasRunningTool,
                awaitingInput = snapshot.awaitingInput,
            )
        }

        when {
            newToolFailure || newReplyFailure -> {
                flashError()
            }

            completedCleanly -> {
                if (snapshot.todosAllDone) {
                    flashCelebrate()
                } else {
                    flashJustCompleted()
                }
                if (!isChatVisible) {
                    _unread.value = true
                }
            }
        }
    }

    fun flashError(durationMs: Long = ERROR_FLASH_MS) {
        startFlash(durationMs) { it.copy(error = true, justCompleted = false, celebrate = false) }
    }

    fun flashJustCompleted(durationMs: Long = COMPLETED_FLASH_MS) {
        startFlash(durationMs) { it.copy(error = false, justCompleted = true, celebrate = false) }
    }

    fun flashCelebrate(durationMs: Long = CELEBRATE_FLASH_MS) {
        startFlash(durationMs) { it.copy(error = false, justCompleted = false, celebrate = true) }
    }

    fun setChatVisible(visible: Boolean) {
        isChatVisible = visible
        if (visible) {
            _unread.value = false
        }
    }

    fun clearUnread() {
        _unread.value = false
    }

    fun reset() {
        flashJob?.cancel()
        flashJob = null
        wasBusy = false
        lastFailedToolId = null
        lastReplyFailureKey = null
        _unread.value = false
        updateActivity { PetActivity() }
    }

    private fun startFlash(
        durationMs: Long,
        applyFlash: (PetActivity) -> PetActivity,
    ) {
        flashJob?.cancel()
        updateActivity(applyFlash)
        flashJob =
            scope.launch {
                delay(durationMs)
                updateActivity {
                    it.copy(error = false, justCompleted = false, celebrate = false)
                }
            }
    }

    companion object {
        const val ERROR_FLASH_MS = 1600L
        const val COMPLETED_FLASH_MS = 1600L
        const val CELEBRATE_FLASH_MS = 2200L
    }
}
