package com.m57.hermescontrol.ui.kanban

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.InMemoryKanbanPreferencesStore
import com.m57.hermescontrol.data.local.KanbanPreferencesStore
import com.m57.hermescontrol.data.model.BoardExportResult
import com.m57.hermescontrol.data.model.BoardImportResult
import com.m57.hermescontrol.data.model.BulkTasksBody
import com.m57.hermescontrol.data.model.CreateBoardBody
import com.m57.hermescontrol.data.model.CreateTaskBody
import com.m57.hermescontrol.data.model.ExportBoardBody
import com.m57.hermescontrol.data.model.ImportBoardBody
import com.m57.hermescontrol.data.model.KanbanActiveWorker
import com.m57.hermescontrol.data.model.KanbanBoard
import com.m57.hermescontrol.data.model.KanbanBoardResponse
import com.m57.hermescontrol.data.model.KanbanColumn
import com.m57.hermescontrol.data.model.KanbanProfile
import com.m57.hermescontrol.data.model.KanbanProject
import com.m57.hermescontrol.data.model.KanbanStatus
import com.m57.hermescontrol.data.model.KanbanTask
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.OrchestrationSettings
import com.m57.hermescontrol.data.model.OrchestrationSettingsUpdate
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.RenameBoardBody
import com.m57.hermescontrol.data.model.TaskEstimate
import com.m57.hermescontrol.data.model.UpdateTaskBody
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.repository.KanbanRepository
import com.m57.hermescontrol.data.repository.KanbanRepositoryImpl
import com.m57.hermescontrol.data.ws.KanbanEventsClient
import com.m57.hermescontrol.data.ws.KanbanLiveStatus
import com.m57.hermescontrol.ui.common.ToastHost
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class KanbanUiState(
    val isLoading: Boolean = false,
    val isCreatingTask: Boolean = false,
    val operatingTaskIds: Set<String> = emptySet(),
    val boards: List<KanbanBoard> = emptyList(),
    val selectedBoard: KanbanBoard? = null,
    val columns: List<KanbanColumn> = emptyList(),
    val tasks: List<KanbanTask> = emptyList(),
    val profiles: List<KanbanProfile> = emptyList(),
    val projects: List<KanbanProject> = emptyList(),
    val orchestration: OrchestrationSettings? = null,
    val modelProviders: List<ModelProvider> = emptyList(),
    val pinnedModels: List<PinnedModel> = emptyList(),
    val isLive: Boolean = false,
    val streamState: KanbanStreamState = KanbanStreamState.CONNECTING,
    val includeArchived: Boolean = false,
    val groupRunning: Boolean = false,
    val columnCollapseOverrides: Map<String, Boolean> = emptyMap(),
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    val selectedWorkflowTemplateId: String? = null,
    val selectedCurrentStepKey: String? = null,
    val activeWorkers: List<KanbanActiveWorker> = emptyList(),
    val isLoadingWorkers: Boolean = false,
)

fun filterKanbanTasks(
    tasks: List<KanbanTask>,
    workflowTemplateId: String?,
    currentStepKey: String?,
): List<KanbanTask> =
    tasks.filter { task ->
        (workflowTemplateId == null || task.workflowTemplateId.equals(workflowTemplateId, ignoreCase = true)) &&
            (currentStepKey == null || task.currentStepKey.equals(currentStepKey, ignoreCase = true))
    }

/**
 * Task actions mirroring the desktop kanban's transition-gated buttons.
 * Only moves the backend PATCH route accepts are offered: never `running`
 * (dispatcher-only, backend rejects with 400) and never `review` (not in
 * the dashboard whitelist).
 */
enum class KanbanTaskAction(
    val targetStatus: String,
    val needsConfirm: Boolean = false,
    val needsSummary: Boolean = false,
) {
    TRIAGE(targetStatus = KanbanStatus.TRIAGE),
    READY(targetStatus = KanbanStatus.READY),
    UNBLOCK(targetStatus = KanbanStatus.READY),
    BLOCK(targetStatus = KanbanStatus.BLOCKED, needsConfirm = true),
    COMPLETE(targetStatus = KanbanStatus.DONE, needsConfirm = true, needsSummary = true),
    ARCHIVE(targetStatus = KanbanStatus.ARCHIVED, needsConfirm = true),
}

/** Desktop parity: which actions are valid from a given status. */
fun kanbanActionsForStatus(status: String): List<KanbanTaskAction> =
    when (status) {
        KanbanStatus.TRIAGE -> {
            listOf(KanbanTaskAction.READY, KanbanTaskAction.ARCHIVE)
        }

        KanbanStatus.TODO -> {
            listOf(KanbanTaskAction.TRIAGE, KanbanTaskAction.READY, KanbanTaskAction.ARCHIVE)
        }

        KanbanStatus.SCHEDULED -> {
            listOf(KanbanTaskAction.TRIAGE, KanbanTaskAction.READY, KanbanTaskAction.ARCHIVE)
        }

        KanbanStatus.READY -> {
            listOf(
                KanbanTaskAction.TRIAGE,
                KanbanTaskAction.BLOCK,
                KanbanTaskAction.COMPLETE,
                KanbanTaskAction.ARCHIVE,
            )
        }

        KanbanStatus.RUNNING -> {
            listOf(
                KanbanTaskAction.TRIAGE,
                KanbanTaskAction.READY,
                KanbanTaskAction.BLOCK,
                KanbanTaskAction.COMPLETE,
                KanbanTaskAction.ARCHIVE,
            )
        }

        KanbanStatus.BLOCKED -> {
            listOf(
                KanbanTaskAction.TRIAGE,
                KanbanTaskAction.UNBLOCK,
                KanbanTaskAction.COMPLETE,
                KanbanTaskAction.ARCHIVE,
            )
        }

        KanbanStatus.REVIEW -> {
            listOf(KanbanTaskAction.TRIAGE, KanbanTaskAction.READY, KanbanTaskAction.ARCHIVE)
        }

        KanbanStatus.DONE -> {
            listOf(KanbanTaskAction.TRIAGE, KanbanTaskAction.READY, KanbanTaskAction.ARCHIVE)
        }

        KanbanStatus.ARCHIVED -> {
            listOf(KanbanTaskAction.TRIAGE, KanbanTaskAction.READY)
        }

        else -> {
            emptyList()
        }
    }

class KanbanViewModel(
    private val repository: KanbanRepository = KanbanRepositoryImpl(),
    private val preferences: KanbanPreferencesStore = InMemoryKanbanPreferencesStore(),
    private val eventsClientProvider: () -> KanbanEventsClient = { KanbanEventsClient() },
    private val endpointProvider: () -> String = {
        runCatching { AuthManager.endpointForBuild().baseUrl.toString() }.getOrDefault("default")
    },
) : ViewModel(),
    ToastHost {
    private val _uiState =
        MutableStateFlow(
            KanbanUiState(
                includeArchived = preferences.getIncludeArchived(),
                groupRunning = preferences.getGroupRunning(),
            ),
        )
    val uiState: StateFlow<KanbanUiState> = _uiState.asStateFlow()

    private var eventsClient: KanbanEventsClient? = null
    private var eventsBoard: String? = null
    private var eventsEndpoint: String? = null
    private var eventsLoadGen: Int = 0
    private var latestBoardCursor: Long? = null
    private var reloadJob: Job? = null
    private var currentLoadGen: Int = 0
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    private data class BoardLoadOwner(
        val endpoint: String,
        val scope: DataScope?,
        val loadGen: Int,
    )

    private fun currentDataScope(): DataScope? = runCatching { AuthManager.currentDataScope() }.getOrNull()

    private fun isCurrentOwner(owner: BoardLoadOwner): Boolean =
        owner.loadGen == currentLoadGen &&
            owner.endpoint == endpointProvider() &&
            owner.scope == currentDataScope()

    private fun captureCurrentOwner(): BoardLoadOwner =
        BoardLoadOwner(
            endpoint = endpointProvider(),
            scope = currentDataScope(),
            loadGen = currentLoadGen,
        )

    fun loadBoards(isRefresh: Boolean = false) {
        val endpoint = endpointProvider()
        val scope = currentDataScope()
        val gen = ++currentLoadGen
        val owner = BoardLoadOwner(endpoint = endpoint, scope = scope, loadGen = gen)
        val savedSlug = preferences.getSelectedBoard(endpoint)
        val previouslySelectedId = _uiState.value.selectedBoard?.id ?: savedSlug

        val hasExistingContent = _uiState.value.columns.isNotEmpty() || _uiState.value.tasks.isNotEmpty()
        // Background reloads keep existing content quiet; an explicit refresh shows the indicator.
        if (!hasExistingContent || isRefresh) {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        }
        loadProfiles()
        loadProjects()
        loadOrchestration()
        loadModelOptions()
        viewModelScope.launch {
            coroutineScope {
                val prefetchedBoardDeferred =
                    if (previouslySelectedId != null) {
                        async(ioDispatcher) {
                            repository.getBoard(
                                board = previouslySelectedId,
                                includeArchived = _uiState.value.includeArchived,
                            )
                        }
                    } else {
                        null
                    }

                when (val result = repository.getBoards(includeArchived = false)) {
                    is NetworkResult.Success -> {
                        if (!isCurrentOwner(owner)) return@coroutineScope
                        val boards = result.data.boards
                        val targetBoard =
                            boards.find { it.id == previouslySelectedId }
                                ?: boards.find { it.id == result.data.current }
                                ?: boards.find { it.id.equals("default", ignoreCase = true) }
                                ?: boards.firstOrNull()

                        _uiState.update { it.copy(boards = boards) }

                        if (targetBoard != null) {
                            if (prefetchedBoardDeferred != null && targetBoard.id == previouslySelectedId) {
                                preferences.setSelectedBoard(endpoint, targetBoard.id)
                                _uiState.update { it.copy(selectedBoard = targetBoard) }
                                val prefetchedResult = prefetchedBoardDeferred.await()
                                if (!isCurrentOwner(owner)) return@coroutineScope
                                applyBoardResult(targetBoard, prefetchedResult, owner)
                                connectEvents(targetBoard, owner)
                            } else {
                                selectBoard(targetBoard)
                            }
                        } else {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    selectedBoard = null,
                                    columns = emptyList(),
                                    tasks = emptyList(),
                                )
                            }
                        }
                    }

                    is NetworkResult.Failure -> {
                        if (!isCurrentOwner(owner)) return@coroutineScope
                        if (!hasExistingContent || isRefresh) {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = "Failed to load Kanban boards: ${result.error.message}",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun selectBoard(board: KanbanBoard) {
        val endpoint = endpointProvider()
        val scope = currentDataScope()
        preferences.setSelectedBoard(endpoint, board.id)

        val gen = ++currentLoadGen
        val owner = BoardLoadOwner(endpoint = endpoint, scope = scope, loadGen = gen)
        _uiState.update {
            it.copy(
                selectedBoard = board,
                isLoading = true,
                errorMessage = null,
                activeWorkers = emptyList(),
                isLoadingWorkers = false,
            )
        }
        viewModelScope.launch {
            loadBoardIntoState(board, owner)
            connectEvents(board, owner)
        }
    }

    fun setIncludeArchived(include: Boolean) {
        preferences.setIncludeArchived(include)
        _uiState.update { it.copy(includeArchived = include) }
        val board = _uiState.value.selectedBoard ?: return
        val gen = ++currentLoadGen
        val owner = BoardLoadOwner(endpoint = endpointProvider(), scope = currentDataScope(), loadGen = gen)
        viewModelScope.launch {
            loadBoardIntoState(board, owner)
        }
    }

    fun setGroupRunning(group: Boolean) {
        preferences.setGroupRunning(group)
        _uiState.update { it.copy(groupRunning = group) }
    }

    fun setWorkflowFilters(
        workflowTemplateId: String?,
        currentStepKey: String?,
    ) {
        _uiState.update {
            it.copy(
                selectedWorkflowTemplateId = workflowTemplateId,
                selectedCurrentStepKey = currentStepKey,
            )
        }
        _uiState.value.selectedBoard?.let { board ->
            val gen = ++currentLoadGen
            val owner = BoardLoadOwner(endpoint = endpointProvider(), scope = currentDataScope(), loadGen = gen)
            viewModelScope.launch { loadBoardIntoState(board, owner) }
        }
    }

    fun loadActiveWorkers() {
        val board = _uiState.value.selectedBoard ?: return
        _uiState.update { it.copy(isLoadingWorkers = true) }
        viewModelScope.launch {
            when (val result = repository.getActiveWorkers(board.id)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        if (it.selectedBoard?.id == board.id) {
                            it.copy(activeWorkers = result.data.workers, isLoadingWorkers = false)
                        } else {
                            it
                        }
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        if (it.selectedBoard?.id == board.id) {
                            it.copy(
                                isLoadingWorkers = false,
                                activeWorkers = emptyList(),
                                toastRes = R.string.kanban_workers_load_failed,
                                toastArgs = listOf(result.error.message),
                            )
                        } else {
                            it
                        }
                    }
                }
            }
        }
    }

    fun toggleColumnCollapse(
        columnName: String,
        boardHasWork: Boolean,
        currentCount: Int,
    ) {
        _uiState.update { state ->
            val currentlyCollapsed =
                KanbanColumnCollapseHelper.isColumnCollapsed(
                    columnName = columnName,
                    columnTaskCount = currentCount,
                    boardHasWork = boardHasWork,
                    overrides = state.columnCollapseOverrides,
                )
            state.copy(
                columnCollapseOverrides = state.columnCollapseOverrides + (columnName to !currentlyCollapsed),
            )
        }
    }

    fun loadProfiles() {
        viewModelScope.launch {
            when (val result = repository.getProfiles()) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(profiles = result.data.profiles) }
                }

                is NetworkResult.Failure -> {
                    // Do not block UI if profiles fetch fails
                }
            }
        }
    }

    fun loadProjects() {
        viewModelScope.launch {
            when (val result = repository.getProjects()) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(projects = result.data.projects) }
                }

                is NetworkResult.Failure -> {
                    // Do not block UI if projects fetch fails
                }
            }
        }
    }

    fun loadOrchestration() {
        viewModelScope.launch {
            when (val result = repository.getOrchestration()) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(orchestration = result.data) }
                }

                is NetworkResult.Failure -> {
                    // Do not block UI if orchestration fetch fails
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
                    // Do not block UI if model options fetch fails
                }
            }
        }
    }

    fun updateOrchestration(body: OrchestrationSettingsUpdate) {
        viewModelScope.launch {
            when (val res = repository.updateOrchestration(body)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            orchestration = res.data,
                            toastRes = R.string.kanban_orchestration_saved,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.kanban_orchestration_save_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                }
            }
        }
    }

    fun updateProfileDescription(
        name: String,
        description: String,
    ) {
        viewModelScope.launch {
            when (val res = repository.updateProfileDescription(name, description)) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(toastRes = R.string.kanban_profile_description_saved) }
                    loadProfiles()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.kanban_profile_description_save_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                }
            }
        }
    }

    fun autoDescribeProfile(
        name: String,
        onComplete: ((String?) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            when (val res = repository.autoDescribeProfile(name)) {
                is NetworkResult.Success -> {
                    if (res.data.ok) {
                        _uiState.update { it.copy(toastRes = R.string.kanban_profile_auto_described) }
                        loadProfiles()
                        onComplete?.invoke(res.data.description)
                    } else {
                        _uiState.update {
                            it.copy(
                                toastRes = if (res.data.reason == null) R.string.kanban_auto_describe_failed else 0,
                                toastArgs = emptyList(),
                                toastMessage = res.data.reason,
                            )
                        }
                        onComplete?.invoke(null)
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.kanban_auto_describe_error,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                    onComplete?.invoke(null)
                }
            }
        }
    }

    fun createTask(
        body: CreateTaskBody,
        targetStatus: String = KanbanStatus.TODO,
    ) {
        val board = _uiState.value.selectedBoard ?: return
        if (_uiState.value.isCreatingTask) return
        _uiState.update { it.copy(isCreatingTask = true) }
        viewModelScope.launch {
            val result =
                repository.createTask(
                    board = board.id,
                    body = body,
                )
            when (result) {
                is NetworkResult.Success -> {
                    val createdTask = result.data.task
                    if (createdTask != null &&
                        targetStatus.isNotBlank() &&
                        !createdTask.status.equals(targetStatus, ignoreCase = true)
                    ) {
                        repository.updateTask(
                            taskId = createdTask.id,
                            board = board.id,
                            body = UpdateTaskBody(status = targetStatus),
                        )
                    }
                    val warning = result.data.warning
                    val hasWarning = !warning.isNullOrBlank()
                    _uiState.update {
                        it.copy(
                            isCreatingTask = false,
                            toastRes =
                                if (hasWarning) {
                                    R.string.kanban_task_created_warning
                                } else {
                                    R.string.kanban_task_created
                                },
                            toastArgs = if (hasWarning) listOf(warning.orEmpty()) else emptyList(),
                        )
                    }
                    reloadBoardSilently()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isCreatingTask = false,
                            toastRes = R.string.kanban_task_create_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun createTask(
        title: String,
        description: String?,
        status: String = KanbanStatus.TODO,
    ) {
        val defaultAssignee =
            _uiState.value.orchestration
                ?.resolvedDefaultAssignee
                ?.ifBlank { null } ?: "default"
        createTask(
            body =
                CreateTaskBody(
                    title = title,
                    body = description,
                    assignee = defaultAssignee,
                ),
            targetStatus = status,
        )
    }

    suspend fun estimateNewTask(
        title: String,
        body: String?,
    ): TaskEstimate? =
        when (val result = repository.estimateNew(title, body)) {
            is NetworkResult.Success -> result.data
            is NetworkResult.Failure -> null
        }

    fun createBoard(
        slug: String,
        name: String? = null,
        description: String? = null,
        projectId: String? = null,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val body =
                CreateBoardBody(
                    slug = slug,
                    name = name,
                    description = description,
                    projectId = projectId?.ifBlank { null },
                )
            when (val res = repository.createBoard(body)) {
                is NetworkResult.Success -> {
                    val boardName = res.data.board?.name ?: slug
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.kanban_board_created,
                            toastArgs = listOf(boardName),
                        )
                    }
                    loadBoards()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            toastRes = R.string.kanban_board_create_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                }
            }
        }
    }

    fun updateBoard(
        slug: String,
        body: RenameBoardBody,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = repository.updateBoard(slug, body)) {
                is NetworkResult.Success -> {
                    val boardName = res.data.board?.displayName ?: slug
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.kanban_board_updated,
                            toastArgs = listOf(boardName),
                        )
                    }
                    loadBoards()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            toastRes = R.string.kanban_board_update_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                }
            }
        }
    }

    fun renameBoard(
        slug: String,
        newName: String,
    ) {
        updateBoard(slug, RenameBoardBody(name = newName))
    }

    fun deleteBoard(slug: String) {
        if (slug.equals("default", ignoreCase = true)) {
            _uiState.update { it.copy(toastRes = R.string.kanban_default_board_protected) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = repository.deleteBoard(slug, delete = false)) {
                is NetworkResult.Success -> {
                    val endpoint = endpointProvider()
                    preferences.clearSelectedBoard(endpoint)
                    _uiState.update { it.copy(selectedBoard = null, toastRes = R.string.kanban_board_archived) }
                    loadBoards()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            toastRes = R.string.kanban_board_archive_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                }
            }
        }
    }

    fun deleteTask(taskId: String) {
        val board = _uiState.value.selectedBoard ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = repository.deleteTask(taskId = taskId, board = board.id)) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(toastRes = R.string.kanban_task_deleted) }
                    reloadBoardSilently()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            toastRes = R.string.kanban_task_delete_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                }
            }
        }
    }

    fun bulkMove(
        taskIds: List<String>,
        targetStatus: String,
        summary: String? = null,
        onComplete: ((failedIds: Set<String>) -> Unit)? = null,
    ) {
        val board = _uiState.value.selectedBoard ?: return
        val completionSummary = summary?.trim()?.takeIf { it.isNotEmpty() }
        if (targetStatus.equals(KanbanStatus.DONE, ignoreCase = true) && completionSummary == null) {
            _uiState.update { it.copy(toastRes = R.string.kanban_completion_summary_required) }
            onComplete?.invoke(taskIds.toSet())
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val body =
                BulkTasksBody(
                    ids = taskIds,
                    status = targetStatus,
                    summary = completionSummary,
                    result = completionSummary,
                )
            when (val res = repository.bulkTasks(board.id, body)) {
                is NetworkResult.Success -> {
                    val results = res.data.results
                    val succeeded = results.filter { it.ok }.map { it.id }.toSet()
                    val failed = results.filter { !it.ok }.map { it.id }.toSet()
                    val firstError = results.firstOrNull { !it.ok }?.error
                    val toastRes: Int
                    val toastArgs: List<Any>
                    when {
                        failed.isEmpty() -> {
                            toastRes = R.string.kanban_bulk_move_moved
                            toastArgs = listOf(succeeded.size, targetStatus)
                        }

                        succeeded.isEmpty() -> {
                            toastRes = R.string.kanban_bulk_move_all_failed
                            toastArgs = listOf(firstError.orEmpty())
                        }

                        else -> {
                            toastRes = R.string.kanban_bulk_move_partial
                            toastArgs = listOf(succeeded.size, failed.size, firstError.orEmpty())
                        }
                    }
                    _uiState.update { it.copy(toastRes = toastRes, toastArgs = toastArgs) }
                    reloadBoardSilently()
                    onComplete?.invoke(failed)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            toastRes = R.string.kanban_bulk_move_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                    onComplete?.invoke(taskIds.toSet())
                }
            }
        }
    }

    fun bulkArchive(
        taskIds: List<String>,
        onComplete: ((failedIds: Set<String>) -> Unit)? = null,
    ) {
        val board = _uiState.value.selectedBoard ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = repository.bulkTasks(board.id, BulkTasksBody(ids = taskIds, archive = true))) {
                is NetworkResult.Success -> {
                    val results = res.data.results
                    val succeeded = results.filter { it.ok }.map { it.id }.toSet()
                    val failed = results.filter { !it.ok }.map { it.id }.toSet()
                    val firstError = results.firstOrNull { !it.ok }?.error
                    val toastRes: Int
                    val toastArgs: List<Any>
                    when {
                        failed.isEmpty() -> {
                            toastRes = R.string.kanban_bulk_archive_archived
                            toastArgs = listOf(succeeded.size)
                        }

                        succeeded.isEmpty() -> {
                            toastRes = R.string.kanban_bulk_archive_all_failed
                            toastArgs = listOf(firstError.orEmpty())
                        }

                        else -> {
                            toastRes = R.string.kanban_bulk_archive_partial
                            toastArgs = listOf(succeeded.size, failed.size, firstError.orEmpty())
                        }
                    }
                    _uiState.update { it.copy(toastRes = toastRes, toastArgs = toastArgs) }
                    reloadBoardSilently()
                    onComplete?.invoke(failed)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            toastRes = R.string.kanban_bulk_archive_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                    onComplete?.invoke(taskIds.toSet())
                }
            }
        }
    }

    fun bulkAssign(
        taskIds: List<String>,
        assignee: String?,
        onComplete: ((failedIds: Set<String>) -> Unit)? = null,
    ) {
        val board = _uiState.value.selectedBoard ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val body =
                BulkTasksBody(
                    ids = taskIds,
                    assignee = assignee ?: "",
                    reclaimFirst = true,
                )
            when (val res = repository.bulkTasks(board.id, body)) {
                is NetworkResult.Success -> {
                    val results = res.data.results
                    val succeeded = results.filter { it.ok }.map { it.id }.toSet()
                    val failed = results.filter { !it.ok }.map { it.id }.toSet()
                    val firstError = results.firstOrNull { !it.ok }?.error
                    val assigned = !assignee.isNullOrBlank()
                    val toastRes: Int
                    val toastArgs: List<Any>
                    when {
                        failed.isEmpty() -> {
                            toastRes =
                                if (assigned) {
                                    R.string.kanban_bulk_assigned_all
                                } else {
                                    R.string.kanban_bulk_unassigned_all
                                }
                            toastArgs = listOf(succeeded.size)
                        }

                        succeeded.isEmpty() -> {
                            toastRes = R.string.kanban_bulk_assign_all_failed
                            toastArgs = listOf(firstError.orEmpty())
                        }

                        else -> {
                            toastRes =
                                if (assigned) {
                                    R.string.kanban_bulk_assigned_partial
                                } else {
                                    R.string.kanban_bulk_unassigned_partial
                                }
                            toastArgs = listOf(succeeded.size, failed.size, firstError.orEmpty())
                        }
                    }
                    _uiState.update { it.copy(toastRes = toastRes, toastArgs = toastArgs) }
                    reloadBoardSilently()
                    onComplete?.invoke(failed)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            toastRes = R.string.kanban_bulk_assign_failed,
                            toastArgs = listOf(res.error.message),
                        )
                    }
                    onComplete?.invoke(taskIds.toSet())
                }
            }
        }
    }

    fun bulkDelete(
        taskIds: List<String>,
        onComplete: ((failedIds: Set<String>) -> Unit)? = null,
    ) {
        val board = _uiState.value.selectedBoard ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val succeeded = mutableSetOf<String>()
            val failed = mutableSetOf<String>()
            var firstError: String? = null

            taskIds.forEach { taskId ->
                when (val res = repository.deleteTask(taskId = taskId, board = board.id)) {
                    is NetworkResult.Success -> {
                        succeeded.add(taskId)
                    }

                    is NetworkResult.Failure -> {
                        failed.add(taskId)
                        if (firstError == null) firstError = res.error.message
                    }
                }
            }

            val toastRes: Int
            val toastArgs: List<Any>
            when {
                failed.isEmpty() -> {
                    toastRes = R.string.kanban_bulk_delete_deleted_all
                    toastArgs = listOf(succeeded.size)
                }

                succeeded.isEmpty() -> {
                    toastRes = R.string.kanban_bulk_delete_all_failed
                    toastArgs = listOf(firstError.orEmpty())
                }

                else -> {
                    toastRes = R.string.kanban_bulk_delete_partial
                    toastArgs = listOf(succeeded.size, failed.size, firstError.orEmpty())
                }
            }
            _uiState.update { it.copy(toastRes = toastRes, toastArgs = toastArgs) }
            reloadBoardSilently()
            onComplete?.invoke(failed)
        }
    }

    suspend fun exportBoard(slug: String): NetworkResult<BoardExportResult> =
        repository.exportBoard(slug, ExportBoardBody(output = ""))

    suspend fun importBoard(serverArchive: String): NetworkResult<BoardImportResult> =
        repository.importBoard(ImportBoardBody(archive = serverArchive))

    fun moveTask(
        task: KanbanTask,
        action: KanbanTaskAction,
        summary: String? = null,
    ) {
        val board = _uiState.value.selectedBoard ?: return
        if (task.id in _uiState.value.operatingTaskIds) return
        val originalStatus = task.status
        val originalBlockKind = task.blockKind

        // Optimistically update both tasks and columns, desktop-style. A manual block is untyped on the gateway,
        // so drop the kind a previous block left behind instead of showing its reason until the PATCH returns.
        _uiState.update { state ->
            val updatedTasks =
                state.tasks.map {
                    if (it.id != task.id) {
                        it
                    } else if (action.targetStatus == KanbanStatus.BLOCKED) {
                        it.copy(status = action.targetStatus, blockKind = null)
                    } else {
                        it.copy(status = action.targetStatus)
                    }
                }
            val updatedColumns =
                state.columns.map { col ->
                    val filtered = col.tasks.filter { it.id != task.id }
                    val newTasks =
                        if (col.name.equals(action.targetStatus, ignoreCase = true)) {
                            val moved = updatedTasks.find { it.id == task.id }
                            if (moved != null) filtered + moved else filtered
                        } else {
                            filtered
                        }
                    col.copy(tasks = newTasks)
                }
            state.copy(
                tasks = updatedTasks,
                columns = updatedColumns,
                operatingTaskIds = state.operatingTaskIds + task.id,
            )
        }

        viewModelScope.launch {
            val body =
                UpdateTaskBody(
                    status = action.targetStatus,
                    summary = if (action.needsSummary && !summary.isNullOrBlank()) summary else null,
                    result = if (action.needsSummary && !summary.isNullOrBlank()) summary else null,
                )
            val result = repository.updateTask(task.id, board = board.id, body = body)
            when (result) {
                is NetworkResult.Success -> {
                    val returnedTask = result.data.task
                    _uiState.update { state ->
                        val finalStatus = returnedTask?.status ?: action.targetStatus
                        val updatedTasks =
                            state.tasks.map {
                                if (it.id == task.id) (returnedTask ?: it.copy(status = finalStatus)) else it
                            }
                        val updatedColumns =
                            state.columns.map { col ->
                                val filtered = col.tasks.filter { it.id != task.id }
                                val newTasks =
                                    if (col.name.equals(finalStatus, ignoreCase = true)) {
                                        val moved = updatedTasks.find { it.id == task.id }
                                        if (moved != null) filtered + moved else filtered
                                    } else {
                                        filtered
                                    }
                                col.copy(tasks = newTasks)
                            }
                        state.copy(
                            tasks = updatedTasks,
                            columns = updatedColumns,
                            operatingTaskIds = state.operatingTaskIds - task.id,
                        )
                    }
                    reloadBoardSilently()
                }

                is NetworkResult.Failure -> {
                    val refusal =
                        (result.error as? NetworkError.Http)
                            ?.takeIf { it.code == 409 }
                            ?.let { kanbanTransitionRefusal(it.message) }
                    val toastRes: Int
                    val toastArgs: List<Any>
                    if (refusal != null) {
                        toastRes = R.string.kanban_move_blocked_by_parents
                        toastArgs =
                            listOf(
                                refusal.blockingParentIds.joinToString(),
                                refusal.blockingParentStatuses.joinToString(),
                                result.error.message,
                            )
                    } else {
                        toastRes = R.string.kanban_move_failed
                        toastArgs = listOf(result.error.message)
                    }
                    revertTaskMove(task.id, originalStatus, originalBlockKind, toastRes, toastArgs)
                }
            }
        }
    }

    private fun revertTaskMove(
        taskId: String,
        originalStatus: String,
        originalBlockKind: String?,
        toastRes: Int,
        toastArgs: List<Any>,
    ) {
        _uiState.update { state ->
            val updatedTasks =
                state.tasks.map {
                    if (it.id == taskId) it.copy(status = originalStatus, blockKind = originalBlockKind) else it
                }
            val updatedColumns =
                state.columns.map { col ->
                    val filtered = col.tasks.filter { it.id != taskId }
                    val newTasks =
                        if (col.name.equals(originalStatus, ignoreCase = true)) {
                            val moved = updatedTasks.find { it.id == taskId }
                            if (moved != null) filtered + moved else filtered
                        } else {
                            filtered
                        }
                    col.copy(tasks = newTasks)
                }
            state.copy(
                tasks = updatedTasks,
                columns = updatedColumns,
                operatingTaskIds = state.operatingTaskIds - taskId,
                toastRes = toastRes,
                toastArgs = toastArgs,
            )
        }
    }

    override fun onCleared() {
        eventsBoard = null
        eventsEndpoint = null
        eventsLoadGen = 0
        latestBoardCursor = null
        eventsClient?.disconnect()
        super.onCleared()
    }

    // ── Live events (issue #775) ─────────────────────────────────────────

    /**
     * Tail the kanban events WebSocket for [board]. The backend pins the board
     * at the WS handshake, so a board switch opens a fresh stream; re-selecting
     * the already-live board is a no-op (the REST load already refreshed it).
     */
    private fun connectEvents(
        board: KanbanBoard,
        owner: BoardLoadOwner = captureCurrentOwner(),
    ) {
        val endpoint = owner.endpoint
        if (eventsBoard == board.id &&
            eventsEndpoint == endpoint &&
            eventsLoadGen == owner.loadGen &&
            _uiState.value.isLive
        ) {
            return
        }
        if (!isCurrentOwner(owner)) {
            return
        }
        val cursor = latestBoardCursor
        if (cursor == null || eventsBoard != board.id || eventsEndpoint != endpoint || eventsLoadGen != owner.loadGen) {
            // No usable board snapshot (the REST load failed), so no stream can open. Say so instead of
            // leaving the pill on "Connecting"; the next Refresh retries.
            _uiState.update { it.copy(isLive = false, streamState = KanbanStreamState.UNAVAILABLE) }
            return
        }
        // A retry (Refresh, board switch) starts from "connecting", not from the last failure.
        _uiState.update { it.copy(isLive = false, streamState = KanbanStreamState.CONNECTING) }
        val client = eventsClient ?: eventsClientProvider().also { eventsClient = it }
        client.connect(
            scope = viewModelScope,
            board = board.id,
            since = cursor,
            onEvents = { scheduleBoardReload() },
            onStatus = { status ->
                _uiState.update {
                    it.copy(isLive = status == KanbanLiveStatus.CONNECTED, streamState = status.toStreamState())
                }
                if (status == KanbanLiveStatus.BOARD_UNAVAILABLE) reconcileUnavailableBoard(board)
            },
        )
    }

    /**
     * The events socket closed because [board] is no longer live (archived or deleted elsewhere). Re-read the
     * board list: if the board is gone, move to an available one; if it is still listed, leave it alone rather
     * than reconnecting into the same close.
     */
    private fun reconcileUnavailableBoard(board: KanbanBoard) {
        val endpoint = endpointProvider()
        viewModelScope.launch {
            val result = repository.getBoards(includeArchived = false)
            // Fence: ignore a late answer once the selection or server has moved on.
            if (_uiState.value.selectedBoard?.id != board.id || endpoint != endpointProvider()) return@launch
            if (result !is NetworkResult.Success) return@launch
            val boards = result.data.boards
            _uiState.update { it.copy(boards = boards) }
            if (boards.any { it.id == board.id }) return@launch

            eventsBoard = null
            eventsEndpoint = null
            eventsLoadGen = 0
            latestBoardCursor = null
            val fallback =
                boards.find { it.id == result.data.current }
                    ?: boards.find { it.id.equals("default", ignoreCase = true) }
                    ?: boards.firstOrNull()
            _uiState.update {
                it.copy(
                    toastRes = R.string.kanban_board_unavailable,
                    toastArgs = listOf(board.name ?: board.id),
                )
            }
            if (fallback != null) {
                selectBoard(fallback)
            } else {
                _uiState.update { it.copy(selectedBoard = null, columns = emptyList(), tasks = emptyList()) }
            }
        }
    }

    /** Debounced REST refresh after an events batch — mirrors the desktop pattern. */
    private fun scheduleBoardReload() {
        reloadJob?.cancel()
        reloadJob =
            viewModelScope.launch {
                delay(RELOAD_DEBOUNCE_MS)
                reloadBoardSilently()
            }
    }

    /** Re-fetch the current board without touching the loading spinner. */
    private fun reloadBoardSilently() {
        val board = _uiState.value.selectedBoard ?: return
        val owner = captureCurrentOwner()
        viewModelScope.launch {
            val result =
                repository.getBoard(
                    board = board.id,
                    includeArchived = _uiState.value.includeArchived,
                    workflowTemplateId = _uiState.value.selectedWorkflowTemplateId,
                    currentStepKey = _uiState.value.selectedCurrentStepKey,
                )
            if (!isCurrentOwner(owner)) return@launch
            if (result is NetworkResult.Success) {
                val body = result.data
                eventsBoard = board.id
                eventsEndpoint = owner.endpoint
                eventsLoadGen = owner.loadGen
                latestBoardCursor = body.latestEventId
                _uiState.update {
                    if (it.selectedBoard?.id != board.id) {
                        it
                    } else {
                        it.copy(
                            columns = body.columns,
                            tasks = body.columns.flatMap { col -> col.tasks },
                        )
                    }
                }
            }
        }
    }

    private fun applyBoardResult(
        board: KanbanBoard,
        result: NetworkResult<KanbanBoardResponse>,
        owner: BoardLoadOwner = captureCurrentOwner(),
    ) {
        if (!isCurrentOwner(owner)) return
        when (result) {
            is NetworkResult.Success -> {
                val body = result.data
                val allTasks = body.columns.flatMap { it.tasks }
                eventsBoard = board.id
                eventsEndpoint = owner.endpoint
                eventsLoadGen = owner.loadGen
                latestBoardCursor = body.latestEventId
                _uiState.update {
                    if (it.selectedBoard?.id != board.id) {
                        it
                    } else {
                        it.copy(
                            isLoading = false,
                            columns = body.columns,
                            tasks = allTasks,
                            errorMessage = null,
                        )
                    }
                }
            }

            is NetworkResult.Failure -> {
                _uiState.update {
                    if (it.selectedBoard?.id != board.id) {
                        it
                    } else {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Failed to load Kanban tasks: ${result.error.message}",
                        )
                    }
                }
            }
        }
    }

    private suspend fun loadBoardIntoState(
        board: KanbanBoard,
        owner: BoardLoadOwner = captureCurrentOwner(),
    ) {
        val result =
            repository.getBoard(
                board = board.id,
                includeArchived = _uiState.value.includeArchived,
                workflowTemplateId = _uiState.value.selectedWorkflowTemplateId,
                currentStepKey = _uiState.value.selectedCurrentStepKey,
            )
        if (!isCurrentOwner(owner)) return
        applyBoardResult(board, result, owner)
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message, toastRes = 0, toastArgs = emptyList()) }
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }

    private companion object {
        const val RELOAD_DEBOUNCE_MS = 250L
    }
}

/** What the live-events stream is doing, as shown by the board pill. REST loads work in every state. */
enum class KanbanStreamState { CONNECTING, LIVE, RECONNECTING, UNAVAILABLE }

internal fun KanbanLiveStatus.toStreamState(): KanbanStreamState =
    when (this) {
        KanbanLiveStatus.CONNECTED -> KanbanStreamState.LIVE
        KanbanLiveStatus.DISCONNECTED -> KanbanStreamState.RECONNECTING
        KanbanLiveStatus.AUTH_FAILED, KanbanLiveStatus.BOARD_UNAVAILABLE -> KanbanStreamState.UNAVAILABLE
    }
