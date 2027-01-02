package com.m57.hermescontrol.ui.kanban

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.KanbanProfile
import com.m57.hermescontrol.data.model.KanbanRun
import com.m57.hermescontrol.data.model.KanbanRunInspection
import com.m57.hermescontrol.data.model.KanbanStatus
import com.m57.hermescontrol.data.model.KanbanTaskDetailResponse
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.TaskEstimate
import com.m57.hermescontrol.data.model.UpdateTaskBody
import com.m57.hermescontrol.data.model.WorkerLog
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.repository.KanbanRepository
import com.m57.hermescontrol.data.repository.KanbanRepositoryImpl
import com.m57.hermescontrol.data.ws.KanbanEventsClient
import com.m57.hermescontrol.ui.common.ToastHost
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MultipartBody
import okhttp3.ResponseBody

data class KanbanTaskUiState(
    val isLoading: Boolean = false,
    val detail: KanbanTaskDetailResponse? = null,
    val workerLog: WorkerLog? = null,
    val profiles: List<KanbanProfile> = emptyList(),
    val modelProviders: List<ModelProvider> = emptyList(),
    val pinnedModels: List<PinnedModel> = emptyList(),
    val estimate: TaskEstimate? = null,
    val isEstimating: Boolean = false,
    val isDeleting: Boolean = false,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    val isSubmittingComment: Boolean = false,
    val isSavingDescription: Boolean = false,
    val isReclaiming: Boolean = false,
    val isReassigning: Boolean = false,
    val isUpdatingModel: Boolean = false,
    val isUploadingAttachment: Boolean = false,
    val isDeletingAttachment: Boolean = false,
    val isSpecifying: Boolean = false,
    val isLinking: Boolean = false,
    val isInspectingRun: Boolean = false,
    val isTerminatingRun: Boolean = false,
    val selectedRun: KanbanRun? = null,
    val runInspection: KanbanRunInspection? = null,
    val runStateType: String? = null,
    val runStateName: String? = null,
)

class KanbanTaskViewModel(
    private val repository: KanbanRepository = KanbanRepositoryImpl(),
    private val eventsClientProvider: () -> KanbanEventsClient = { KanbanEventsClient() },
    private val enableFallbackPolling: Boolean = true,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) : ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(KanbanTaskUiState())
    val uiState: StateFlow<KanbanTaskUiState> = _uiState.asStateFlow()

    private var eventsClient: KanbanEventsClient? = null
    private var eventsBoard: String? = null
    private var activeTaskId: String? = null
    private var activeBoard: String? = null
    private var currentLoadGen: Int = 0
    private var reloadJob: Job? = null
    private var logPollJob: Job? = null
    private var detailPollJob: Job? = null
    private var boardCursor: Long? = null
    private var boardCursorFetched: Boolean = false
    private var attachmentsLastFreshMs: Long? = null
    private var attachmentRefreshJob: Job? = null

    fun loadTask(
        board: String,
        taskId: String,
    ) {
        val gen = ++currentLoadGen
        reloadJob?.cancel()
        stopLogPolling()
        detailPollJob?.cancel()
        if (activeBoard != board || activeTaskId != taskId) {
            _uiState.update {
                it.copy(
                    runStateType = null,
                    runStateName = null,
                    selectedRun = null,
                    runInspection = null,
                )
            }
        }
        activeTaskId = taskId
        activeBoard = board
        _uiState.update {
            it.copy(
                isLoading = true,
                detail = null,
                workerLog = null,
                estimate = null,
                errorMessage = null,
            )
        }
        loadProfiles()
        loadModelOptions()
        startDetailPolling(board, taskId)

        viewModelScope.launch {
            ensureBoardEventsConnected(board, gen)
            when (
                val result =
                    repository.getTask(
                        taskId,
                        board,
                        _uiState.value.runStateType,
                        _uiState.value.runStateName,
                    )
            ) {
                is NetworkResult.Success -> {
                    if (gen != currentLoadGen) return@launch
                    val taskData = result.data
                    if (taskData.attachments != null) {
                        attachmentsLastFreshMs = nowMs()
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            detail = taskData,
                        )
                    }
                    if (taskData.task.status.equals(KanbanStatus.RUNNING, ignoreCase = true)) {
                        startLogPolling(board, taskId)
                    } else {
                        stopLogPolling()
                        loadLog(board, taskId)
                    }
                }

                is NetworkResult.Failure -> {
                    if (gen != currentLoadGen) return@launch
                    stopLogPolling()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Failed to load task details: ${result.error.message}",
                        )
                    }
                }
            }
        }
    }

    fun loadProfiles() {
        viewModelScope.launch {
            when (val result = repository.getProfiles()) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(profiles = result.data.profiles) }
                }

                is NetworkResult.Failure -> {
                    // Failures to read profiles don't block detail
                }
            }
        }
    }

    fun loadModelOptions() {
        viewModelScope.launch {
            when (val res = safeApiCall { ApiClient.hermesApi.getModelOptions() }) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            modelProviders = res.data.providers,
                            pinnedModels = AuthManager.getPinnedModels(),
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    // Failures to read models don't block detail
                }
            }
        }
    }

    fun loadLog(
        board: String,
        taskId: String,
    ) {
        viewModelScope.launch {
            fetchLogInternal(board, taskId)
        }
    }

    private suspend fun fetchLogInternal(
        board: String,
        taskId: String,
    ) {
        when (val result = repository.getTaskLog(taskId = taskId, board = board)) {
            is NetworkResult.Success -> {
                _uiState.update { it.copy(workerLog = result.data) }
            }

            is NetworkResult.Failure -> {
                // Failures to read log don't blank the task screen
            }
        }
    }

    private fun startLogPolling(
        board: String,
        taskId: String,
    ) {
        logPollJob?.cancel()
        logPollJob =
            viewModelScope.launch {
                fetchLogInternal(board, taskId)
                val isRunning = {
                    _uiState.value.detail
                        ?.task
                        ?.status
                        ?.equals(KanbanStatus.RUNNING, ignoreCase = true) == true
                }
                while (isActive && isRunning()) {
                    delay(POLL_INTERVAL_MS)
                    fetchLogInternal(board, taskId)
                }
            }
    }

    private fun stopLogPolling() {
        logPollJob?.cancel()
        logPollJob = null
    }

    private fun startDetailPolling(
        board: String,
        taskId: String,
    ) {
        if (!enableFallbackPolling) return
        detailPollJob =
            viewModelScope.launch {
                while (isActive) {
                    delay(DETAIL_POLL_INTERVAL_MS)
                    loadTaskSilently(board, taskId)
                }
            }
    }

    private suspend fun ensureBoardEventsConnected(
        board: String,
        loadGen: Int,
    ) {
        if (eventsBoard != board) {
            eventsClient?.disconnect()
            eventsBoard = board
            boardCursor = null
            boardCursorFetched = false
        }
        if (!boardCursorFetched) {
            when (val boardRes = repository.getBoard(board)) {
                is NetworkResult.Success -> {
                    if (loadGen != currentLoadGen || activeBoard != board) return
                    boardCursor = boardRes.data.latestEventId
                    boardCursorFetched = true
                }

                is NetworkResult.Failure -> {
                    // Failed cursor read preserves visible detail/polling, retries later without marking reliable live
                    return
                }
            }
        }
        val cursor = boardCursor
        val client = eventsClient ?: eventsClientProvider().also { eventsClient = it }
        client.connect(
            scope = viewModelScope,
            board = board,
            since = cursor,
            onEvents = { envelope ->
                envelope.cursor?.let { boardCursor = it }
                val current = activeTaskId
                if (current != null && envelope.events.any { it.taskId == current }) {
                    attachmentsLastFreshMs = null
                    scheduleTaskReload(board, current)
                }
            },
            onStatus = {},
        )
    }

    private fun scheduleTaskReload(
        board: String,
        taskId: String,
    ) {
        reloadJob?.cancel()
        reloadJob =
            viewModelScope.launch {
                delay(RELOAD_DEBOUNCE_MS)
                loadTaskSilently(board, taskId)
            }
    }

    private suspend fun loadTaskSilently(
        board: String,
        taskId: String,
    ) {
        val gen = currentLoadGen
        val result = repository.getTask(taskId, board, _uiState.value.runStateType, _uiState.value.runStateName)
        if (gen != currentLoadGen || taskId != activeTaskId || board != activeBoard) return
        if (result is NetworkResult.Success) {
            val taskData = result.data
            if (taskData.attachments != null) {
                attachmentsLastFreshMs = nowMs()
            }
            _uiState.update { state ->
                state.copy(detail = taskData.copy(attachments = taskData.attachments ?: state.detail?.attachments))
            }
            if (taskData.task.status.equals(KanbanStatus.RUNNING, ignoreCase = true)) {
                if (logPollJob == null) startLogPolling(board, taskId)
            } else {
                stopLogPolling()
            }
        } else {
            attachmentsLastFreshMs = null
        }
    }

    fun updateDescription(
        board: String,
        taskId: String,
        newBody: String,
    ) {
        _uiState.update { it.copy(isSavingDescription = true) }
        viewModelScope.launch {
            val result =
                repository.updateTask(
                    taskId = taskId,
                    board = board,
                    body = UpdateTaskBody(body = newBody),
                )
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            isSavingDescription = false,
                            detail =
                                state.detail?.let { d ->
                                    d.copy(task = d.task.copy(body = newBody))
                                },
                            toastRes = R.string.kanban_description_saved,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSavingDescription = false,
                            toastRes = R.string.kanban_description_save_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun reassign(
        board: String,
        taskId: String,
        profile: String?,
    ) {
        _uiState.update { it.copy(isReassigning = true) }
        viewModelScope.launch {
            when (
                val result =
                    repository.reassignTask(
                        taskId = taskId,
                        board = board,
                        profile = profile,
                        reclaimFirst = true,
                    )
            ) {
                is NetworkResult.Success -> {
                    val profileName = profile
                    _uiState.update {
                        it.copy(
                            isReassigning = false,
                            toastRes =
                                if (profileName != null) {
                                    R.string.kanban_task_reassigned
                                } else {
                                    R.string.kanban_task_unassigned
                                },
                            toastArgs = if (profileName != null) listOf(profileName) else emptyList(),
                        )
                    }
                    loadTask(board, taskId)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isReassigning = false,
                            toastRes = R.string.kanban_reassign_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun updateModelOverride(
        board: String,
        taskId: String,
        override: KanbanModelOverride,
    ) {
        _uiState.update { it.copy(isUpdatingModel = true) }
        viewModelScope.launch {
            when (val res = repository.updateTask(taskId = taskId, board = board, body = override.toUpdateTaskBody())) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(isUpdatingModel = false, toastRes = R.string.kanban_model_override_updated)
                    }
                    loadTask(board, taskId)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingModel = false,
                            toastRes = R.string.kanban_model_update_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                }
            }
        }
    }

    fun estimateTask(
        board: String,
        taskId: String,
    ) {
        if (_uiState.value.isEstimating) return
        _uiState.update { it.copy(isEstimating = true) }
        viewModelScope.launch {
            when (val res = repository.estimateTask(taskId = taskId, board = board)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isEstimating = false,
                            estimate = res.data,
                            toastRes = R.string.kanban_estimate_completed,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isEstimating = false,
                            toastRes = R.string.kanban_estimate_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                }
            }
        }
    }

    fun deleteTask(
        board: String,
        taskId: String,
        onSuccess: () -> Unit,
    ) {
        if (_uiState.value.isDeleting) return
        _uiState.update { it.copy(isDeleting = true) }
        viewModelScope.launch {
            when (val res = repository.deleteTask(taskId = taskId, board = board)) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(isDeleting = false, toastRes = R.string.kanban_task_deleted) }
                    onSuccess()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isDeleting = false,
                            toastRes = R.string.kanban_task_delete_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                }
            }
        }
    }

    fun addComment(
        board: String,
        taskId: String,
        body: String,
    ) {
        if (body.isBlank()) return
        _uiState.update { it.copy(isSubmittingComment = true) }
        viewModelScope.launch {
            when (val result = repository.addComment(taskId = taskId, board = board, body = body)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSubmittingComment = false,
                            toastRes = R.string.kanban_comment_added,
                        )
                    }
                    loadTask(board, taskId)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSubmittingComment = false,
                            toastRes = R.string.kanban_comment_add_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun postNoteAndRequeue(
        board: String,
        taskId: String,
        body: String,
    ) {
        if (body.isBlank()) return
        _uiState.update { it.copy(isSubmittingComment = true) }
        viewModelScope.launch {
            val commentRes = repository.addComment(taskId = taskId, board = board, body = body)
            if (commentRes is NetworkResult.Failure) {
                _uiState.update {
                    it.copy(
                        isSubmittingComment = false,
                        toastRes = R.string.kanban_note_post_failed,
                        toastArgs = listOf(commentRes.error.message),
                    )
                }
                return@launch
            }

            val reclaimRes = repository.reclaimTask(taskId = taskId, board = board, reason = "Requeued with note")
            when (reclaimRes) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSubmittingComment = false,
                            toastRes = R.string.kanban_note_posted_requeued,
                        )
                    }
                    loadTask(board, taskId)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSubmittingComment = false,
                            toastRes = R.string.kanban_note_posted_reclaim_failed,
                            toastArgs = listOf(reclaimRes.error.message),
                        )
                    }
                }
            }
        }
    }

    fun reclaim(
        board: String,
        taskId: String,
        reason: String? = null,
    ) {
        _uiState.update { it.copy(isReclaiming = true) }
        viewModelScope.launch {
            when (val result = repository.reclaimTask(taskId = taskId, board = board, reason = reason)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isReclaiming = false,
                            toastRes = R.string.kanban_task_reclaimed,
                        )
                    }
                    loadTask(board, taskId)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isReclaiming = false,
                            toastRes = R.string.kanban_reclaim_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun uploadAttachment(
        board: String,
        taskId: String,
        part: MultipartBody.Part,
    ) {
        _uiState.update { it.copy(isUploadingAttachment = true) }
        viewModelScope.launch {
            when (val result = repository.uploadAttachment(taskId = taskId, board = board, file = part)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isUploadingAttachment = false,
                            toastRes = R.string.kanban_attachment_uploaded,
                        )
                    }
                    if (activeTaskId == taskId && activeBoard == board) {
                        loadTaskSilently(board, taskId)
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUploadingAttachment = false,
                            toastRes = R.string.kanban_upload_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun refreshAttachmentsIfNeeded(
        board: String,
        taskId: String,
        maxAgeMs: Long = 10000L,
    ) {
        if (activeTaskId != taskId || activeBoard != board) return
        val currentAttachments = _uiState.value.detail?.attachments
        val lastFresh = attachmentsLastFreshMs
        val isFresh = currentAttachments != null && lastFresh != null && (nowMs() - lastFresh < maxAgeMs)
        if (isFresh) return

        if (attachmentRefreshJob?.isActive == true) return
        attachmentRefreshJob =
            viewModelScope.launch {
                loadTaskSilently(board, taskId)
            }
    }

    fun refreshAttachments(
        board: String,
        taskId: String,
    ) {
        viewModelScope.launch {
            when (val result = repository.listAttachments(taskId, board)) {
                is NetworkResult.Success -> {
                    attachmentsLastFreshMs = nowMs()
                    _uiState.update { state ->
                        if (activeTaskId != taskId || activeBoard != board) {
                            state
                        } else {
                            state.copy(detail = state.detail?.copy(attachments = result.data.attachments))
                        }
                    }
                }

                is NetworkResult.Failure -> {
                    attachmentsLastFreshMs = null
                    _uiState.update {
                        it.copy(toastMessage = result.error.message, toastRes = 0, toastArgs = emptyList())
                    }
                }
            }
        }
    }

    fun deleteAttachment(
        board: String,
        taskId: String,
        attachmentId: Long,
    ) {
        if (_uiState.value.isDeletingAttachment) return
        _uiState.update { it.copy(isDeletingAttachment = true) }
        viewModelScope.launch {
            when (val result = repository.deleteAttachment(attachmentId, board)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isDeletingAttachment = false,
                            toastRes =
                                if (result.data.ok) {
                                    R.string.kanban_attachment_deleted
                                } else {
                                    R.string.kanban_attachment_not_deleted
                                },
                        )
                    }
                    if (result.data.ok) refreshAttachments(board, taskId)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isDeletingAttachment = false,
                            toastMessage = result.error.message,
                            toastRes = 0,
                            toastArgs = emptyList(),
                        )
                    }
                }
            }
        }
    }

    suspend fun downloadAttachment(
        board: String,
        attachmentId: Long,
    ): NetworkResult<ResponseBody> = repository.downloadAttachment(attachmentId, board)

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message, toastRes = 0, toastArgs = emptyList()) }
    }

    fun inspectRun(
        board: String,
        taskId: String,
        runId: Long,
    ) {
        if (_uiState.value.isInspectingRun) return
        _uiState.update { it.copy(isInspectingRun = true, selectedRun = null, runInspection = null) }
        viewModelScope.launch {
            val run = repository.getRun(runId, board)
            val inspection = if (run is NetworkResult.Success) repository.inspectRun(runId, board) else null
            if (activeTaskId != null && (activeTaskId != taskId || activeBoard != board)) return@launch
            _uiState.update {
                it.copy(
                    isInspectingRun = false,
                    selectedRun = (run as? NetworkResult.Success)?.data?.run,
                    runInspection = (inspection as? NetworkResult.Success)?.data,
                    toastMessage =
                        (run as? NetworkResult.Failure)?.error?.message
                            ?: (inspection as? NetworkResult.Failure)?.error?.message,
                    toastRes = 0,
                    toastArgs = emptyList(),
                )
            }
        }
    }

    fun clearRunInspection() {
        _uiState.update { it.copy(selectedRun = null, runInspection = null) }
    }

    fun terminateRun(
        board: String,
        taskId: String,
        runId: Long,
    ) {
        if (_uiState.value.isTerminatingRun) return
        _uiState.update { it.copy(isTerminatingRun = true) }
        viewModelScope.launch {
            when (val result = repository.terminateRun(runId, board)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isTerminatingRun = false,
                            toastRes =
                                if (result.data.ok) {
                                    R.string.kanban_run_terminated
                                } else {
                                    R.string.kanban_run_not_terminated
                                },
                        )
                    }
                    if (result.data.ok && result.data.taskId == taskId &&
                        activeTaskId == taskId && activeBoard == board
                    ) {
                        val latestRun = repository.getRun(runId, board)
                        _uiState.update { it.copy(selectedRun = (latestRun as? NetworkResult.Success)?.data?.run) }
                        loadTaskSilently(board, taskId)
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isTerminatingRun = false,
                            toastMessage = result.error.message,
                            toastRes = 0,
                            toastArgs = emptyList(),
                        )
                    }
                }
            }
        }
    }

    fun specifyTask(
        board: String,
        taskId: String,
    ) {
        if (_uiState.value.isSpecifying) return
        _uiState.update { it.copy(isSpecifying = true) }
        viewModelScope.launch {
            when (val result = repository.specifyTask(taskId, board)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSpecifying = false,
                            toastRes =
                                when {
                                    result.data.ok -> R.string.kanban_task_specified
                                    result.data.reason != null -> 0
                                    else -> R.string.kanban_specification_failed
                                },
                            toastArgs = emptyList(),
                            toastMessage = if (!result.data.ok) result.data.reason else null,
                        )
                    }
                    if (result.data.ok && activeTaskId == taskId &&
                        activeBoard == board
                    ) {
                        loadTaskSilently(board, taskId)
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSpecifying = false,
                            toastMessage = result.error.message,
                            toastRes = 0,
                            toastArgs = emptyList(),
                        )
                    }
                }
            }
        }
    }

    fun createParentLink(
        board: String,
        childId: String,
        parentId: String,
    ) {
        if (parentId.isBlank() || _uiState.value.isLinking) return
        _uiState.update { it.copy(isLinking = true) }
        viewModelScope.launch {
            when (val result = repository.createTaskLink(board, parentId.trim(), childId)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLinking = false,
                            toastRes =
                                when {
                                    !result.data.ok -> R.string.kanban_parent_link_not_created
                                    result.data.gated -> R.string.kanban_linked_task_gated
                                    else -> R.string.kanban_parent_linked
                                },
                        )
                    }
                    if (result.data.ok) {
                        if (activeTaskId == childId && activeBoard == board) {
                            loadTaskSilently(board, childId)
                        } else if (activeTaskId == null) {
                            loadTask(board, childId)
                        }
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLinking = false,
                            toastMessage = result.error.message,
                            toastRes = 0,
                            toastArgs = emptyList(),
                        )
                    }
                }
            }
        }
    }

    fun setRunFilter(
        board: String,
        taskId: String,
        type: String?,
        name: String?,
    ) {
        if ((type == null) != (name == null) || type !in setOf(null, "status", "outcome")) return
        _uiState.update { it.copy(runStateType = type, runStateName = name) }
        if (activeBoard == board && activeTaskId == taskId) {
            viewModelScope.launch { loadTaskSilently(board, taskId) }
        }
    }

    public override fun onCleared() {
        stopLogPolling()
        detailPollJob?.cancel()
        reloadJob?.cancel()
        attachmentRefreshJob?.cancel()
        boardCursor = null
        boardCursorFetched = false
        eventsBoard = null
        eventsClient?.disconnect()
        super.onCleared()
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }

    private companion object {
        const val RELOAD_DEBOUNCE_MS = 250L
        const val POLL_INTERVAL_MS = 3000L
        const val DETAIL_POLL_INTERVAL_MS = 30_000L
    }
}
