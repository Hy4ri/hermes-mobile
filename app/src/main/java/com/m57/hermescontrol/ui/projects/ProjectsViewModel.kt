package com.m57.hermescontrol.ui.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.DiscoveredRepo
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.ProjectsRepository
import com.m57.hermescontrol.data.ws.ProjectsResult
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.ui.common.ToastHost
import com.m57.hermescontrol.ui.sessions.resolveSessionProject
import com.m57.hermescontrol.ui.sessions.sessionsForProject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val PROJECT_CHATS_PAGE = 50
private const val PROJECT_CHATS_CAP = 500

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
    // Chats per project id, from one paged sessions fetch; null until loaded.
    val chatCounts: Map<String, Int> = emptyMap(),
    val projectChats: Map<String, ProjectChatsState> = emptyMap(),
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
}

/** Chat list state for one expanded Projects card. */
data class ProjectChatsState(
    val isLoading: Boolean = false,
    val items: List<SessionInfo> = emptyList(),
    val hasMore: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)

class ProjectsViewModel(
    private val repository: ProjectsRepository = ProjectsRepository(),
    private val scopes: StateFlow<DataScope?> = AuthManager.dataScopeFlow,
    events: Flow<WsEvent> = HermesWsClient.events,
) : ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(ProjectsUiState())
    private var chatsJob: Job? = null
    private var chatCountsJob: Job? = null

    init {
        // Any session mutation (attach/detach from any surface) invalidates the
        // expanded projects' chat lists so they refetch instead of showing stale rows.
        viewModelScope.launch {
            events.collect { ev ->
                if (ev is WsEvent.SessionUpdated || ev is WsEvent.SessionInfo) {
                    val expanded = _uiState.value.expandedProjectIds
                    if (expanded.isEmpty()) return@collect
                    _uiState.update { st ->
                        st.copy(
                            projectChats =
                                st.projectChats.mapValues { (key, value) ->
                                    if (key in expanded) value.copy(loaded = false) else value
                                },
                        )
                    }
                    _uiState
                        .value
                        .projects
                        .filter { it.id in expanded }
                        .forEach { loadProjectChats(it, 0) }
                }
            }
        }
    }

    val uiState: StateFlow<ProjectsUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null
    private var refreshJob: Job? = null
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
                            loadProjectChatCounts()
                            // A session row moved (attach/detach from the chat screen):
                            // refetch any expanded project's chat list immediately.
                            _uiState.value.projects
                                .filter { it.id in _uiState.value.expandedProjectIds }
                                .forEach { loadProjectChats(it, 0) }
                        }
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
        _uiState.update {
            it.copy(
                isLoading = false,
                errorMessage = null,
                projects = projects,
                suggestions = repos.filter { repo -> repo.root !in owned },
                availableProfiles = profiles ?: it.availableProfiles,
            )
        }
        loadProjectChatCounts()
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

    /**
     * One paged sessions fetch counted per project, so cards can show a chat badge
     * without expanding. Capped at [PROJECT_CHATS_CAP]; the badge reads null until done.
     */
    fun loadProjectChatCounts() {
        chatCountsJob?.cancel()
        chatCountsJob =
            viewModelScope.launch {
                val result =
                    safeApiRead {
                        // The proxy path 422s above limit=50; History uses 50 too.
                        ApiClient.hermesApi.getSessions(
                            limit = 50,
                            offset = 0,
                            order = "recent",
                        )
                    }
                val page = (result as? NetworkResult.Success)?.data ?: return@launch
                val projects = _uiState.value.projects
                val counts = HashMap<String, Int>()
                projects.forEach { counts[it.id] = 0 }
                // Count only recorded attachments: the folder fallback double-counts
                // chats whose cwd sits under a project folder without being attached.
                page.sessions.forEach { session ->
                    val id = session.project_id
                    if (id != null) counts[id] = (counts[id] ?: 0) + 1
                }
                _uiState.update { it.copy(chatCounts = counts) }
            }
    }

    /** Expand/collapse a project's chat list on the Projects screen; loads on first expand. */
    fun toggleProjectChats(project: ProjectInfo) {
        val id = project.id
        val expanded = _uiState.value.expandedProjectIds
        if (id in expanded) {
            _uiState.update { it.copy(expandedProjectIds = expanded - id) }
            return
        }
        _uiState.update { it.copy(expandedProjectIds = expanded + id) }
        // Always refetch on expand: a chat attached from inside the chat screen must
        // show up without waiting for an app restart.
        if (_uiState.value.projectChats[id]?.isLoading != true) loadProjectChats(project, 0)
    }

    /** Append the next page of a project's chats. */
    fun loadMoreProjectChats(project: ProjectInfo) {
        val chats = _uiState.value.projectChats[project.id] ?: return
        if (chats.isLoading || !chats.hasMore) return
        loadProjectChats(project, chats.items.size)
    }

    /**
     * Pages [ApiClient.hermesApi.getSessions] from [offset] and keeps the sessions whose
     * resolved project is [project.id] — the same attribution History groups by. Archived
     * sessions are included so the list is complete. Capped at [PROJECT_CHATS_CAP].
     */
    private fun loadProjectChats(
        project: ProjectInfo,
        offset: Int,
    ) {
        val id = project.id
        _uiState.update {
            val current = it.projectChats[id] ?: ProjectChatsState()
            it.copy(projectChats = it.projectChats + (id to current.copy(isLoading = true, error = null)))
        }
        chatsJob?.cancel()
        chatsJob =
            viewModelScope.launch {
                val projects = _uiState.value.projects
                val collected = mutableListOf<SessionInfo>()
                var nextOffset = offset
                var error: String? = null
                var done = false
                while (!done && collected.size < PROJECT_CHATS_CAP) {
                    val result =
                        safeApiRead {
                            ApiClient.hermesApi.getSessions(
                                limit = PROJECT_CHATS_PAGE,
                                offset = nextOffset,
                                order = "recent",
                                archived = "include",
                            )
                        }
                    val page =
                        when (result) {
                            is NetworkResult.Success -> {
                                result.data
                            }

                            is NetworkResult.Failure -> {
                                error = result.error.toString()
                                null
                            }
                        }
                    if (page == null) break
                    val rows = page.sessions
                    collected += sessionsForProject(rows, projects, id)
                    val step = if (page.limit > 0) page.limit else PROJECT_CHATS_PAGE
                    nextOffset += step
                    done = rows.isEmpty() || (page.total > 0 && nextOffset >= page.total)
                }
                _uiState.update {
                    val existing = it.projectChats[id]
                    val merged =
                        if (offset == 0) collected else existing?.items.orEmpty() + collected
                    it.copy(
                        projectChats =
                            it.projectChats +
                                (
                                    id to
                                        ProjectChatsState(
                                            items = merged,
                                            hasMore = !done,
                                            loaded = true,
                                            error = error,
                                        )
                                ),
                    )
                }
            }
    }

    override fun clearToast() = _uiState.update { it.copy(toastMessage = null) }

    companion object {
        private const val BURST_DEBOUNCE_MS = 250L

        /** Sentinel the screen maps to a localized "name is required" message. */
        const val NAME_REQUIRED = "name_required"
    }
}
