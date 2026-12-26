package com.m57.hermescontrol.ui.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.DiscoveredRepo
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionListResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.ProjectsRepository
import com.m57.hermescontrol.data.ws.ProjectsResult
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.ui.common.ToastHost
import com.m57.hermescontrol.ui.sessions.resolvedProjectId
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Which projects the list shows; archived projects stay out of pickers but remain manageable here. */
enum class ProjectsFilter { ACTIVE, ARCHIVED }

/** Values the create/edit sheet submits. [id] is null when creating. */
data class ProjectDraft(
    val id: String? = null,
    val name: String = "",
    val description: String = "",
    val color: String? = null,
    // Create only: the project's first folder. Edit manages folders on the project itself.
    val folder: String = "",
    val agents: List<String> = emptyList(),
    val originalAgents: List<String> = emptyList(),
)

/** Shared paged sessions snapshot used for both project chat badges and inline expanded lists. */
data class ProjectSessionsSnapshot(
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val loaded: Boolean = false,
    val sessions: List<SessionInfo> = emptyList(),
    val nextOffset: Int = 0,
    val hasMore: Boolean = false,
    val error: String? = null,
)

data class ProjectsUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val projects: List<ProjectInfo> = emptyList(),
    // Git roots from past sessions that are not a project yet: one-tap "Create project" suggestions.
    val suggestions: List<DiscoveredRepo> = emptyList(),
    val availableProfiles: List<String> = emptyList(),
    val filter: ProjectsFilter = ProjectsFilter.ACTIVE,
    val query: String = "",
    // Id of the project an RPC is running for; its actions are disabled until it settles.
    val busyId: String? = null,
    val isSaving: Boolean = false,
    val editor: ProjectDraft? = null,
    val editorError: String? = null,
    val deleteTarget: ProjectInfo? = null,
    val toastMessage: String? = null,
    val expandedProjectIds: Set<String> = emptySet(),
    val sessionsSnapshot: ProjectSessionsSnapshot = ProjectSessionsSnapshot(),
) {
    val visibleProjects: List<ProjectInfo>
        get() {
            val needle = query.trim()
            return projects
                .filter { it.isArchived == (filter == ProjectsFilter.ARCHIVED) }
                .filter { project ->
                    needle.isEmpty() ||
                        project.name.contains(needle, ignoreCase = true) ||
                        project.folders.any { it.path.contains(needle, ignoreCase = true) }
                }
        }

    val archivedCount: Int get() = projects.count { it.isArchived }

    /**
     * Per-project chat lists derived from [sessionsSnapshot] using [resolvedProjectId], so card
     * badges and expanded chat lists always agree.
     */
    val chatsByProjectId: Map<String, List<SessionInfo>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (!sessionsSnapshot.loaded && sessionsSnapshot.sessions.isEmpty()) {
            emptyMap()
        } else {
            val grouped = HashMap<String, MutableList<SessionInfo>>(projects.size)
            projects.forEach { grouped[it.id] = mutableListOf() }
            sessionsSnapshot.sessions.forEach { session ->
                val projectId = resolvedProjectId(session, projects) ?: return@forEach
                grouped.getOrPut(projectId) { mutableListOf() }.add(session)
            }
            grouped
        }
    }

    /** Chat counts per project id; empty until the initial sessions snapshot has loaded. */
    val chatCounts: Map<String, Int>
        get() =
            if (!sessionsSnapshot.loaded) {
                emptyMap()
            } else {
                chatsByProjectId.mapValues { it.value.size }
            }
}

class ProjectsViewModel(
    private val repository: ProjectsRepository = ProjectsRepository(),
    private val scopes: StateFlow<DataScope?> = AuthManager.dataScopeFlow,
    events: Flow<WsEvent> = HermesWsClient.events,
    private val sessionsFetcher: suspend (limit: Int, offset: Int) -> NetworkResult<SessionListResponse> =
        defaultSessionsFetcher,
) : ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(ProjectsUiState())
    val uiState: StateFlow<ProjectsUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null
    private var refreshJob: Job? = null
    private var sessionsJob: Job? = null
    private var sessionsDebounceJob: Job? = null
    private var scopeGeneration: Long = 0L

    init {
        viewModelScope.launch {
            // Projects are per profile: a profile/server switch starts from a clean list.
            scopes.collect {
                scopeGeneration++
                refreshJob?.cancel()
                refreshJob = null
                loadJob?.cancel()
                loadJob = null
                sessionsDebounceJob?.cancel()
                sessionsDebounceJob = null
                sessionsJob?.cancel()
                sessionsJob = null
                _uiState.value = ProjectsUiState()
                load()
            }
        }
        viewModelScope.launch {
            events.collect { event ->
                when (event) {
                    is WsEvent.GatewayReady -> {
                        load()
                    }

                    is WsEvent.ChangeEvent -> {
                        if (event.type == ChangeEvents.PROJECTS) {
                            coalescedSilentRefresh(scopes.value)
                        }
                        if (event.type == ChangeEvents.SESSIONS) {
                            coalescedSessionsRefresh(scopes.value)
                        }
                    }

                    is WsEvent.SessionUpdated -> {
                        coalescedSessionsRefresh(scopes.value)
                    }

                    else -> {}
                }
            }
        }
    }

    private fun coalescedSilentRefresh(expectedScope: DataScope?) {
        val currentGeneration = scopeGeneration
        refreshJob?.cancel()
        refreshJob =
            viewModelScope.launch {
                delay(BURST_DEBOUNCE_MS)
                val reposDeferred = async { repository.discoveredRepos() }
                val result = repository.list()
                val repos = reposDeferred.await()
                if (currentGeneration == scopeGeneration && scopes.value == expectedScope) {
                    when (result) {
                        is ProjectsResult.Ok -> {
                            applyProjects(result.value, repos)
                        }

                        is ProjectsResult.Failed -> {
                            // Silent refresh: retain existing data, do not surface error
                        }
                    }
                }
            }
    }

    fun load() {
        val currentGeneration = scopeGeneration
        val currentScope = scopes.value
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        loadJob =
            viewModelScope.launch {
                val reposDeferred = async { repository.discoveredRepos() }
                val profilesDeferred = async { repository.availableProfiles() }
                val result = repository.list()
                val repos = reposDeferred.await()
                val profiles = profilesDeferred.await()
                if (currentGeneration == scopeGeneration && scopes.value == currentScope) {
                    when (result) {
                        is ProjectsResult.Ok -> {
                            applyProjects(result.value, repos, profiles)
                        }

                        is ProjectsResult.Failed -> {
                            _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                        }
                    }
                }
            }
    }

    private fun applyProjects(
        projects: List<ProjectInfo>,
        repos: List<DiscoveredRepo>,
        profiles: List<String>? = null,
    ) {
        val owned = projects.flatMap { project -> project.folders.map { it.path } }.toSet()
        val liveIds = projects.mapTo(HashSet(projects.size)) { it.id }
        _uiState.update {
            it.copy(
                isLoading = false,
                errorMessage = null,
                projects = projects,
                suggestions = repos.filter { repo -> repo.root !in owned },
                availableProfiles = profiles ?: it.availableProfiles,
                expandedProjectIds = it.expandedProjectIds.filterTo(HashSet()) { id -> id in liveIds },
            )
        }
        if (projects.isEmpty()) {
            sessionsDebounceJob?.cancel()
            sessionsDebounceJob = null
            sessionsJob?.cancel()
            sessionsJob = null
            _uiState.update { it.copy(sessionsSnapshot = ProjectSessionsSnapshot()) }
        } else {
            loadSessions(reset = true, silent = _uiState.value.sessionsSnapshot.loaded)
        }
    }

    fun setFilter(filter: ProjectsFilter) = _uiState.update { it.copy(filter = filter) }

    fun setQuery(query: String) = _uiState.update { it.copy(query = query) }

    fun startCreate(repo: DiscoveredRepo? = null) =
        _uiState.update {
            val active = AuthManager.activeProfileId.value?.takeIf(String::isNotBlank)
            val initialAgents =
                when {
                    active != null && active in it.availableProfiles -> listOf(active)
                    it.availableProfiles.isNotEmpty() -> listOf(it.availableProfiles.first())
                    else -> emptyList()
                }
            it.copy(
                editor =
                    ProjectDraft(
                        name = repo?.label.orEmpty(),
                        folder = repo?.root.orEmpty(),
                        agents = initialAgents,
                        originalAgents = initialAgents,
                    ),
                editorError = null,
            )
        }

    fun startEdit(project: ProjectInfo) =
        _uiState.update {
            val currentAgents = project.agents.orEmpty().distinct()
            it.copy(
                editor =
                    ProjectDraft(
                        id = project.id,
                        name = project.name,
                        description = project.description.orEmpty(),
                        color = project.color,
                        agents = currentAgents,
                        originalAgents = currentAgents,
                    ),
                editorError = null,
            )
        }

    fun dismissEditor() = _uiState.update { it.copy(editor = null, editorError = null) }

    fun save(draft: ProjectDraft) {
        val name = draft.name.trim()
        if (name.isEmpty()) {
            _uiState.update { it.copy(editorError = NAME_REQUIRED) }
            return
        }
        _uiState.update { it.copy(isSaving = true, editorError = null) }
        viewModelScope.launch {
            val selectedAgents = draft.agents.distinct()
            val result =
                if (draft.id == null) {
                    repository.create(
                        name = name,
                        folder = draft.folder.trim().ifEmpty { null },
                        color = draft.color,
                        agents = selectedAgents.takeIf { it.isNotEmpty() },
                    )
                } else {
                    val updated = repository.update(draft.id, name, draft.description.trim(), draft.color)
                    if (
                        updated is ProjectsResult.Ok &&
                        selectedAgents.isNotEmpty() &&
                        selectedAgents.toSet() != draft.originalAgents.toSet()
                    ) {
                        repository.setAgents(draft.id, selectedAgents)
                    } else {
                        updated
                    }
                }
            when (result) {
                is ProjectsResult.Ok -> {
                    _uiState.update { it.copy(isSaving = false, editor = null) }
                    load()
                }

                // Keep the sheet open with the gateway's reason (duplicate folder, bad name, …).
                is ProjectsResult.Failed -> {
                    _uiState.update { it.copy(isSaving = false, editorError = result.message) }
                }
            }
        }
    }

    fun setArchived(
        project: ProjectInfo,
        archived: Boolean,
    ) = mutate(project.id) { repository.setArchived(project.id, archived) }

    fun requestDelete(project: ProjectInfo) = _uiState.update { it.copy(deleteTarget = project) }

    fun dismissDelete() = _uiState.update { it.copy(deleteTarget = null) }

    fun confirmDelete() {
        val target = _uiState.value.deleteTarget ?: return
        _uiState.update { it.copy(deleteTarget = null) }
        mutate(target.id) { repository.delete(target.id) }
    }

    fun addFolder(
        project: ProjectInfo,
        path: String,
    ) {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return
        mutate(project.id) { repository.addFolder(project.id, trimmed) }
    }

    fun removeFolder(
        project: ProjectInfo,
        path: String,
    ) = mutate(project.id) { repository.removeFolder(project.id, path) }

    fun setPrimaryFolder(
        project: ProjectInfo,
        path: String,
    ) = mutate(project.id) { repository.setPrimaryFolder(project.id, path) }

    /** Runs one project RPC, then reloads so the list shows what the gateway actually stored. */
    private fun mutate(
        id: String,
        call: suspend () -> ProjectsResult<Unit>,
    ) {
        if (_uiState.value.busyId != null) return
        _uiState.update { it.copy(busyId = id) }
        viewModelScope.launch {
            val result = call()
            _uiState.update {
                it.copy(
                    busyId = null,
                    toastMessage = (result as? ProjectsResult.Failed)?.message,
                )
            }
            load()
        }
    }

    /** Toggle inline chat expansion on a project card; fetches sessions if not yet loaded. */
    fun toggleProjectChats(project: ProjectInfo) {
        val id = project.id
        val expanded = _uiState.value.expandedProjectIds
        if (id in expanded) {
            _uiState.update { it.copy(expandedProjectIds = expanded - id) }
            return
        }
        _uiState.update { it.copy(expandedProjectIds = expanded + id) }
        val snapshot = _uiState.value.sessionsSnapshot
        if (!snapshot.loaded && !snapshot.isLoading) {
            loadSessions(reset = true, silent = false)
        }
    }

    /** Retry loading project chats after a failure. */
    fun retryProjectChats() {
        val snapshot = _uiState.value.sessionsSnapshot
        if (snapshot.isLoading || snapshot.isLoadingMore) return
        loadSessions(reset = !snapshot.loaded, silent = false)
    }

    /** Load the next batch of global session pages when more exist beyond the current window. */
    fun loadMoreProjectChats() {
        val snapshot = _uiState.value.sessionsSnapshot
        if (snapshot.isLoading || snapshot.isLoadingMore || !snapshot.hasMore) return
        loadSessions(reset = false, silent = false)
    }

    private fun coalescedSessionsRefresh(expectedScope: DataScope?) {
        val currentGeneration = scopeGeneration
        sessionsDebounceJob?.cancel()
        sessionsDebounceJob =
            viewModelScope.launch {
                delay(BURST_DEBOUNCE_MS)
                if (
                    currentGeneration == scopeGeneration &&
                    scopes.value == expectedScope &&
                    _uiState.value.projects.isNotEmpty()
                ) {
                    loadSessions(reset = true, silent = _uiState.value.sessionsSnapshot.loaded)
                }
            }
    }

    private fun loadSessions(
        reset: Boolean,
        silent: Boolean,
    ) {
        val currentGeneration = scopeGeneration
        val expectedScope = scopes.value
        sessionsDebounceJob?.cancel()
        sessionsDebounceJob = null
        sessionsJob?.cancel()
        val startOffset = if (reset) 0 else _uiState.value.sessionsSnapshot.nextOffset
        _uiState.update { state ->
            val current = state.sessionsSnapshot
            state.copy(
                sessionsSnapshot =
                    current.copy(
                        isLoading = if (reset) !silent else current.isLoading,
                        isLoadingMore = !reset,
                        error = if (silent) current.error else null,
                    ),
            )
        }
        sessionsJob =
            viewModelScope.launch {
                val fetched = mutableListOf<SessionInfo>()
                var nextOffset = startOffset
                var error: String? = null
                var done = false
                var pagesFetched = 0
                while (!done && pagesFetched < PROJECT_CHATS_BATCH_PAGES) {
                    val result = sessionsFetcher(PROJECT_CHATS_PAGE, nextOffset)
                    if (currentGeneration != scopeGeneration || scopes.value != expectedScope) return@launch
                    when (result) {
                        is NetworkResult.Success -> {
                            val page = result.data
                            val rows = page.sessions
                            fetched += rows
                            pagesFetched++
                            val step = if (page.limit > 0) page.limit else PROJECT_CHATS_PAGE
                            nextOffset = if (page.limit > 0) page.offset + page.limit else nextOffset + step
                            done =
                                rows.isEmpty() ||
                                (page.total > 0 && nextOffset >= page.total) ||
                                (page.total <= 0 && rows.size < step)
                        }

                        is NetworkResult.Failure -> {
                            error = result.error.message
                            break
                        }
                    }
                }
                if (currentGeneration != scopeGeneration || scopes.value != expectedScope) return@launch
                _uiState.update { state ->
                    val current = state.sessionsSnapshot
                    val updated =
                        if (error != null) {
                            if (reset && silent && current.loaded) {
                                current.copy(isLoading = false, isLoadingMore = false)
                            } else if (reset && fetched.isEmpty()) {
                                current.copy(
                                    isLoading = false,
                                    isLoadingMore = false,
                                    hasMore = false,
                                    error = error,
                                )
                            } else {
                                val merged =
                                    (if (reset) fetched else current.sessions + fetched).distinctBy { it.id }
                                ProjectSessionsSnapshot(
                                    isLoading = false,
                                    isLoadingMore = false,
                                    loaded = current.loaded || fetched.isNotEmpty(),
                                    sessions = merged,
                                    nextOffset = nextOffset,
                                    hasMore = !done,
                                    error = error,
                                )
                            }
                        } else {
                            val merged = (if (reset) fetched else current.sessions + fetched).distinctBy { it.id }
                            ProjectSessionsSnapshot(
                                isLoading = false,
                                isLoadingMore = false,
                                loaded = true,
                                sessions = merged,
                                nextOffset = nextOffset,
                                hasMore = !done,
                                error = null,
                            )
                        }
                    state.copy(sessionsSnapshot = updated)
                }
            }
    }

    override fun clearToast() = _uiState.update { it.copy(toastMessage = null) }

    companion object {
        private const val BURST_DEBOUNCE_MS = 250L
        internal const val PROJECT_CHATS_PAGE = 50
        internal const val PROJECT_CHATS_BATCH_PAGES = 10

        private val defaultSessionsFetcher: suspend (Int, Int) -> NetworkResult<SessionListResponse> =
            { limit, offset ->
                safeApiRead {
                    ApiClient.hermesApi.getSessions(
                        limit = limit,
                        offset = offset,
                        order = "recent",
                        archived = "include",
                    )
                }
            }

        /** Sentinel the screen maps to a localized "name is required" message. */
        const val NAME_REQUIRED = "name_required"
    }
}
