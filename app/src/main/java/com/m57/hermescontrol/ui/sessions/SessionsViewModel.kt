package com.m57.hermescontrol.ui.sessions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.ComposerDraftKey
import com.m57.hermescontrol.data.local.ComposerDraftStore
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.SessionListCacheStore
import com.m57.hermescontrol.data.local.SwrCache
import com.m57.hermescontrol.data.model.BulkDeleteRequest
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.LiveWorkRoster
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.ProjectMembershipEdit
import com.m57.hermescontrol.data.model.PruneRequest
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionListResponse
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.data.model.SessionRenameRequest
import com.m57.hermescontrol.data.model.SessionSearchResult
import com.m57.hermescontrol.data.model.forkParentId
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.session.DeletedSessionEvents
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.session.SessionMutationFence
import com.m57.hermescontrol.data.session.SessionReadMarker
import com.m57.hermescontrol.data.session.fenceSessionPatch
import com.m57.hermescontrol.data.session.fetchSessionMutationFence
import com.m57.hermescontrol.data.session.sessionAttentionScopeKey
import com.m57.hermescontrol.data.session.sharedStatusOf
import com.m57.hermescontrol.data.ws.BoardLiveWork
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesProjectsSource
import com.m57.hermescontrol.data.ws.HermesSessionLiveStatusSource
import com.m57.hermescontrol.data.ws.ProjectsSource
import com.m57.hermescontrol.data.ws.SessionLiveStatusSource
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.shortcuts.ShortcutRefreshEvents
import com.m57.hermescontrol.ui.common.ToastHost
import com.m57.hermescontrol.ui.common.refreshOnChange
import com.m57.hermescontrol.ui.common.safeLaunchLoad
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

data class SessionStats(
    val total: Int = 0,
    val messages: Int = 0,
)

enum class HistorySection {
    CONVERSATIONS,
    AUTOMATIONS,
}

internal val HistorySection.sourceParam: String?
    get() = if (this == HistorySection.AUTOMATIONS) "cron" else null

internal val HistorySection.excludeSourcesParam: String?
    get() = if (this == HistorySection.CONVERSATIONS) "cron" else null

internal fun sessionListCacheKey(
    section: HistorySection,
    showArchived: Boolean = false,
): String = "${section.name}:${section.sourceParam}:${section.excludeSourcesParam}:$showArchived"

/**
 * Compact count for stat cards: max 3 digits + unit letter.
 * 987 → "987", 100987 → "100k", 1234567 → "1.23m", 100000000 → "100m".
 */
internal fun formatCompactCount(value: Int): String {
    if (value < 1_000) return value.toString()
    val (divisor, suffix) =
        when {
            value < 1_000_000 -> 1_000 to "k"
            value < 1_000_000_000 -> 1_000_000 to "m"
            else -> 1_000_000_000 to "b"
        }
    val scaled = value.toDouble() / divisor
    val digits =
        when {
            scaled >= 100 -> scaled.toInt().toString()
            scaled >= 10 -> String.format(Locale.US, "%.1f", scaled).trimZeroes()
            else -> String.format(Locale.US, "%.2f", scaled).trimZeroes()
        }
    return "$digits$suffix"
}

private fun String.trimZeroes(): String = dropLastWhile { it == '0' }.trimEnd('.')

data class SessionsUiState(
    val section: HistorySection = HistorySection.CONVERSATIONS,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val sessions: List<SessionInfo> = emptyList(),
    val total: Int = 0,
    val hasMore: Boolean = false,
    val errorMessage: String? = null,
    val corruptStorageProfiles: Set<String> = emptySet(),
    val stats: SessionStats = SessionStats(),
    val isLoadingStats: Boolean = false,
    val statsError: String? = null,
    val isSelecting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val renamingSessionId: String? = null,
    val isRenaming: Boolean = false,
    val renameError: String? = null,
    val renameDraft: String = "",
    val deletingSessionIds: Set<String> = emptySet(),
    val showPruneDialog: Boolean = false,
    val isPruning: Boolean = false,
    // Days threshold typed into the prune dialog (lives here so the preview and
    // the delete call read the same value across configuration changes).
    val pruneDays: String = "7",
    // Archive is a visibility flag: an auto-archiving server hides almost every
    // chat, so a prune that skipped archived rows matched nothing.
    val pruneIncludeArchived: Boolean = true,
    // Sessions the same request would delete (dry run); null until known.
    val prunePreview: Int? = null,
    val isPrunePreviewLoading: Boolean = false,
    // Live-prune progress as done/total while sessions are deleted one by one.
    val pruneProgress: Pair<Int, Int>? = null,
    // Empty-session cleanup (issue #787): count of empty, ended, non-archived
    // sessions — button is disabled/grey when 0.
    val emptyCount: Int = 0,
    val showEmptyCleanupDialog: Boolean = false,
    val isCleaningEmpty: Boolean = false,
    val isDeletingBulk: Boolean = false,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    val historyFeedback: HistoryActionFeedback? = null,
    val isChangingHistory: Boolean = false,
    val sessionToDeleteConfirm: String? = null,
    val showBulkDeleteConfirm: Boolean = false,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<SessionSearchResult> = emptyList(),
    val searchError: String? = null,
    val isLoadingMoreSearch: Boolean = false,
    val searchHasMore: Boolean = false,
    val searchNextOffset: Int? = null,
    val searchLoadMoreError: String? = null,
    val showHidden: Boolean = false,
    // Archived view (issue #1496): lists only archived rows (backend archived=only).
    val showArchived: Boolean = false,
    val sourceFilter: String? = null,
    val pinnedExpanded: Boolean = true,
    // Project filter (issue #1526): a [sessionProjectKey], or null for all projects.
    val projectFilter: String? = null,
    val groupByProject: Boolean = false,
    val collapsedProjectGroups: Set<String> = emptySet(),
    val liveStatuses: Map<String, SessionLiveStatus> = emptyMap(),
    // Issue #387: live subagent/background counts per stored session from `subagent.roster`; empty when the
    // gateway lacks the method, the last read failed, or the socket is down (unknown never reads as work).
    val liveWork: Map<String, LiveWorkCounts> = emptyMap(),
    // Issue #1642: Done/Failed marks for sessions finished since the user last opened them.
    val attention: Map<String, SessionLiveStatus> = emptyMap(),
    // Reads made on this phone (session id → epoch seconds); hides a stale shared unread flag.
    val localReads: Map<String, Double> = emptyMap(),
    // Named projects used to label each row with the workspace it belongs to.
    val projects: List<ProjectInfo> = emptyList(),
) {
    val isSearchMode: Boolean get() = searchQuery.isNotBlank()

    /**
     * The badge for [sessionId]: live gateway state first, then this phone's Done/Failed mark, then the
     * shared-database fallback (turns from desktop, Signal, other gateways), else none.
     */
    fun statusFor(
        sessionId: String,
        nowSeconds: Double = System.currentTimeMillis() / 1000.0,
    ): SessionLiveStatus? =
        liveStatuses[sessionId] ?: attention[sessionId]
            ?: sessions.firstOrNull { it.id == sessionId }?.let {
                sharedStatusOf(
                    it,
                    localReads[sessionId],
                    nowSeconds,
                )
            }

    val archivedQuery: String? get() = if (showArchived) "only" else null

    val hasHiddenSessions: Boolean
        get() = sessions.any { it.hidden == true }

    // Source chips only exist for sources present in the rows currently loaded.
    val availableSources: List<String>
        get() {
            val rows = if (isSearchMode) searchResults.map { it.source } else visibleBySource.map { it.source }
            return rows
                .mapNotNull { it?.lowercase()?.takeIf(String::isNotBlank) }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .map { it.key }
        }

    val activeSourceFilter: String?
        get() = sourceFilter?.takeIf { it in availableSources }

    private val visibleBySource: List<SessionInfo>
        get() = if (showHidden) sessions else sessions.filter { it.hidden != true }

    private val sourceFiltered: List<SessionInfo>
        get() =
            activeSourceFilter?.let { f -> visibleBySource.filter { it.source?.lowercase() == f } }
                ?: visibleBySource

    // Project chips only exist for projects present in the rows currently shown (after the source filter).
    val availableProjects: List<ProjectChoice>
        get() {
            if (isSearchMode) return emptyList()
            val resolved = sourceFiltered.map { resolveSessionProject(it, projects) }
            return resolved
                .groupBy { it?.label ?: NO_PROJECT_KEY }
                .map { (key, rows) -> ProjectChoice(key, rows.firstNotNullOfOrNull { it?.color }, rows.size) }
                .sortedWith(
                    compareBy<ProjectChoice> { it.key == NO_PROJECT_KEY }
                        .thenByDescending { it.count }
                        .thenBy { it.key },
                )
        }

    val activeProjectFilter: String?
        get() = projectFilter?.takeIf { f -> availableProjects.any { it.key == f } }

    val displaySessions: List<SessionInfo>
        get() =
            activeProjectFilter?.let { f -> sourceFiltered.filter { sessionProjectKey(it, projects) == f } }
                ?: sourceFiltered

    val pinnedSessions: List<SessionInfo>
        get() = displaySessions.filter { it.pinned == true }
}

/** One project filter chip: its [key] (see [sessionProjectKey]), color and how many rows carry it. */
data class ProjectChoice(
    val key: String,
    val color: String?,
    val count: Int,
)

class SessionsViewModel(
    private val liveStatusSource: SessionLiveStatusSource = HermesSessionLiveStatusSource(),
    private val projectsSource: ProjectsSource = HermesProjectsSource(),
    private val currentActionScope: () -> DataScope? = { AuthManager.currentDataScope() },
    private val actionServiceFactory: (DataScope) -> HermesApiService = ::createHistoryActionService,
    private val actionsOnly: Boolean = false,
) : ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(SessionsUiState())
    val uiState: StateFlow<SessionsUiState> = _uiState.asStateFlow()

    private enum class HistoryFlag { PIN, ARCHIVE }

    private data class HistoryUndo(
        val id: Long,
        val owner: DataScope,
        val api: HermesApiService,
        val sessionId: String,
        val flag: HistoryFlag,
        val expected: Boolean,
        val expectedHidden: Boolean?,
        val inverse: SessionRenameRequest,
    )

    private var historySequence = 0L
    private var historyUndo: HistoryUndo? = null
    private var historyMutationJob: Job? = null

    private var loadJob: Job? = null
    private var pageJob: Job? = null
    private var statsJob: Job? = null
    private var trackingJob: Job? = null
    private var projectsJob: Job? = null
    private var prunePreviewJob: Job? = null
    private var trackingGeneration: Long = 0
    private var liveTrackingState = SessionLiveTrackingState()
    private var liveStatusRefreshInFlight = false
    private var liveStatusRefreshPending = false
    private var liveWorkInFlightGeneration: Long? = null

    // Issue #387: a gateway without `subagent.roster` answered -32601; stop asking until the connection changes.
    private var liveWorkUnsupported = false

    // Roster and board counts are kept apart and merged into `liveWork`, so neither read's failure hides the other.
    private var rosterWork: Map<String, LiveWorkCounts> = emptyMap()
    private var boardWork: Map<String, LiveWorkCounts> = emptyMap()
    private var generation: Long = 0
    private var rawPaginationOffset: Int = 0
    private val sessionsPageCache = SwrCache<String, SessionListResponse>()

    init {
        // Scope transitions are driven by ProfileSwitchCoordinator (profile switch and
        // connection switch). An additional AuthManager.dataScopeFlow collector would
        // double-fire on the same transition and reset/refetch History twice.
        viewModelScope.launch {
            ProfileSwitchCoordinator.switched.collect {
                onDataScopeChanged(AuthManager.currentDataScope())
            }
        }
        viewModelScope.launch {
            ProfileSwitchCoordinator.connectionSwitched.collect {
                onDataScopeChanged(AuthManager.currentDataScope())
            }
        }

        if (!actionsOnly) observeHistory()
    }

    private fun observeHistory() {
        viewModelScope.launch { SessionAttentionStore.marks.collect { refreshAttention() } }
        viewModelScope.launch {
            SessionReadMarker.shared.localReads.collect { reads ->
                _uiState.update { if (it.localReads == reads) it else it.copy(localReads = reads) }
            }
        }
        // Issue #784: gateway broadcasts sessions.changed — refresh the list
        // silently (no spinner, no selection reset) instead of blind polling.
        refreshOnChange(
            eventType = ChangeEvents.SESSIONS,
            apiCall = {
                val requestGeneration = generation
                val capturedSection = _uiState.value.section
                val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
                when (
                    val result =
                        safeApiRead {
                            ApiClient.hermesApi.getSessions(
                                limit = PAGE_SIZE,
                                offset = 0,
                                order = "recent",
                                source = capturedSection.source,
                                excludeSources = capturedSection.excludeSources,
                                archived = _uiState.value.archivedQuery,
                            )
                        }
                ) {
                    is NetworkResult.Success -> {
                        NetworkResult.Success(
                            Triple(requestGeneration, Pair(requestScope, capturedSection), result.data),
                        )
                    }

                    is NetworkResult.Failure -> {
                        result
                    }
                }
            },
            onSuccess = { (requestGeneration, scopeAndSection, data) ->
                val (requestScope, capturedSection) = scopeAndSection
                val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
                if (requestGeneration == generation && currentScope == requestScope) {
                    if (handleStorageHealth(data)) return@refreshOnChange
                    val localKey = listKey(capturedSection)
                    val inMemoryKey = requestScope?.inMemoryKey(localKey)
                    val persistentKey = requestScope?.persistentKey(localKey)
                    if (inMemoryKey != null) sessionsPageCache.put(inMemoryKey, data)
                    if (persistentKey != null) SessionListCacheStore.put(persistentKey, data)
                    rawPaginationOffset = data.nextOffset(0)
                    _uiState.update {
                        val newSessions = data.sessions.orEmpty()
                        val paging =
                            SessionsPaging.resolveInitialPaging(
                                receivedCount = minOf(data.sessions.size, PAGE_SIZE),
                                pageSize = PAGE_SIZE,
                                backendTotal = data.total,
                                accumulatedCount = newSessions.size,
                            )
                        it.copy(
                            sessions = newSessions,
                            total = paging.total,
                            hasMore = paging.hasMore,
                        )
                    }
                    stitchMissingParents(requestGeneration)
                }
            },
        )
    }

    private fun refreshAttention() {
        val marks =
            SessionAttentionStore.marksFor(
                sessionAttentionScopeKey(runCatching { currentActionScope() }.getOrNull()),
            )
        _uiState.update { if (it.attention == marks) it else it.copy(attention = marks) }
    }

    /** A session that is live again has a new turn in progress: its earlier Done/Failed mark is stale. */
    private fun clearMarksOfLiveSessions() {
        val key = sessionAttentionScopeKey(runCatching { currentActionScope() }.getOrNull()) ?: return
        val marked = SessionAttentionStore.marksFor(key)
        liveTrackingState.liveStatuses.keys
            .filter { it in marked }
            .forEach { SessionAttentionStore.clear(key, it) }
    }

    private fun onDataScopeChanged(newScope: DataScope? = AuthManager.currentDataScope()) {
        closeRenameDialog()
        cancelDeleteSession()
        clearHistoryFeedback()
        historyMutationJob?.cancel()
        historyMutationJob = null
        if (actionsOnly) {
            _uiState.value = SessionsUiState()
            return
        }
        refreshAttention()
        generation++
        searchGeneration++
        trackingGeneration++
        loadJob?.cancel()
        pageJob?.cancel()
        statsJob?.cancel()
        searchJob?.cancel()
        searchPageJob?.cancel()
        projectsJob?.cancel()
        rawPaginationOffset = 0
        resolvedParentCache.clear()
        _uiState.update {
            it.copy(
                sessions = emptyList(),
                isChangingHistory = false,
                total = 0,
                hasMore = false,
                selectedIds = emptySet(),
                isSelecting = false,
                errorMessage = null,
                corruptStorageProfiles = emptySet(),
                searchResults = emptyList(),
                searchError = null,
                searchLoadMoreError = null,
                searchHasMore = false,
                searchNextOffset = null,
                isSearching = false,
                isLoadingMoreSearch = false,
                stats = SessionStats(),
                emptyCount = 0,
                projects = emptyList(),
                liveWork = emptyMap(),
            )
        }
        // The roster is profile scoped and a connection switch can reach another gateway: ask again.
        liveWorkUnsupported = false
        rosterWork = emptyMap()
        boardWork = emptyMap()
        requestLiveWorkRoster(trackingGeneration)
        loadSessions()
    }

    /**
     * Page size sent to the server. Matches the desktop sidebar's
     * SIDEBAR_SESSIONS_PAGE_SIZE (50); the backend caps `limit` at 100.
     */
    private companion object {
        const val PAGE_SIZE = 50
        const val SEARCH_DEBOUNCE_MS = 300L
        const val PRUNE_PREVIEW_DEBOUNCE_MS = 350L
        const val MAX_STITCH_PER_PAGE = 8
        const val MAX_STITCH_ROUNDS = 3
        const val LIVE_STATUS_POLL_INTERVAL_MS = 30_000L
    }

    private val resolvedParentCache = mutableMapOf<String, SessionInfo>()

    fun togglePinnedExpanded() {
        _uiState.update { it.copy(pinnedExpanded = !it.pinnedExpanded) }
    }

    private fun stitchMissingParents(requestGeneration: Long) =
        viewModelScope.launch {
            repeat(MAX_STITCH_ROUNDS) {
                val loaded = _uiState.value.sessions
                val known =
                    buildSet {
                        loaded.forEach {
                            add(it.id)
                            it.lineageRootId?.let(::add)
                        }
                    }
                val missing =
                    loaded
                        .mapNotNull { it.forkParentId() }
                        .filter { it !in known }
                        .distinct()
                        .take(MAX_STITCH_PER_PAGE)
                if (missing.isEmpty()) return@launch

                val fetched =
                    missing.mapNotNull { pid ->
                        resolvedParentCache[pid] ?: when (
                            val r =
                                safeApiRead { ApiClient.hermesApi.getSessionInfo(pid) }
                        ) {
                            is NetworkResult.Success -> r.data.also { resolvedParentCache[pid] = it }
                            is NetworkResult.Failure -> null
                        }
                    }
                if (requestGeneration != generation || fetched.isEmpty()) return@launch

                _uiState.update { st ->
                    st.copy(sessions = (st.sessions + fetched).distinctBy { it.id })
                }
            }
        }

    private val HistorySection.source: String?
        get() = sourceParam

    private val HistorySection.excludeSources: String?
        get() = excludeSourcesParam

    private fun com.m57.hermescontrol.data.model.SessionListResponse.nextOffset(requestOffset: Int): Int =
        if (limit > 0) offset + limit else requestOffset + PAGE_SIZE

    fun selectSection(section: HistorySection) {
        if (_uiState.value.section == section) return
        generation++
        loadJob?.cancel()
        pageJob?.cancel()
        searchJob?.cancel()
        searchPageJob?.cancel()
        searchGeneration++
        rawPaginationOffset = 0
        val query = _uiState.value.searchQuery
        _uiState.update {
            it.copy(
                section = section,
                sourceFilter = null,
                projectFilter = null,
                isLoading = false,
                isLoadingMore = false,
                sessions = emptyList(),
                total = 0,
                hasMore = false,
                errorMessage = null,
                corruptStorageProfiles = emptySet(),
                isSelecting = false,
                selectedIds = emptySet(),
                isSearching = false,
                searchResults = emptyList(),
                searchError = null,
            )
        }
        if (query.isBlank()) loadSessions() else setSearchQuery(query)
    }

    // #1286: a partial/empty damaged-store page is not an authoritative replacement.
    private fun handleStorageHealth(data: SessionListResponse): Boolean {
        val corruptProfiles = data.storage.filterValues { it == "corrupt" }.keys
        _uiState.update { state ->
            if (corruptProfiles.isEmpty()) {
                state.copy(corruptStorageProfiles = emptySet())
            } else {
                state.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    errorMessage = null,
                    corruptStorageProfiles = corruptProfiles,
                    sessions = (state.sessions + data.sessions).distinctBy { it.id },
                    hasMore = false,
                )
            }
        }
        return corruptProfiles.isNotEmpty()
    }

    /** Load (or reload) sessions from page 0. Used by pull-to-refresh and initial load. */
    fun loadSessions(forceRefresh: Boolean = false) {
        val requestGeneration = generation
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val section = _uiState.value.section
        val localKey = listKey(section)
        val inMemoryKey = requestScope?.inMemoryKey(localKey)
        val persistentKey = requestScope?.persistentKey(localKey)
        // #1286: keep the last good cache until a healthy refresh replaces it.
        val cached =
            if (!forceRefresh && inMemoryKey != null && persistentKey != null) {
                sessionsPageCache.get(inMemoryKey)
                    ?: SessionListCacheStore.get(persistentKey)?.also { sessionsPageCache.put(inMemoryKey, it) }
            } else {
                null
            }
        if (cached != null) {
            val sessionsList = cached.sessions.orEmpty()
            val paging =
                SessionsPaging.resolveInitialPaging(
                    receivedCount = minOf(cached.sessions.size, PAGE_SIZE),
                    pageSize = PAGE_SIZE,
                    backendTotal = cached.total,
                    accumulatedCount = sessionsList.size,
                )
            _uiState.update {
                it.copy(
                    isLoading = false,
                    sessions = sessionsList,
                    total = paging.total,
                    hasMore = paging.hasMore,
                    errorMessage = null,
                )
            }
        }
        pageJob?.cancel()
        loadEmptyCount()
        if (trackingJob?.isActive == true) {
            refreshLiveStatuses()
            loadProjects()
        }
        loadJob =
            safeLaunchLoad(
                currentJob = loadJob,
                apiCall = {
                    safeApiRead {
                        ApiClient.hermesApi.getSessions(
                            limit = PAGE_SIZE,
                            offset = 0,
                            order = "recent",
                            source = section.source,
                            excludeSources = section.excludeSources,
                            archived = _uiState.value.archivedQuery,
                        )
                    }
                },
                onStart = {
                    if (cached == null) {
                        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                    }
                },
                onSuccess = { data ->
                    val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
                    if (requestGeneration != generation || currentScope != requestScope) return@safeLaunchLoad
                    if (handleStorageHealth(data)) return@safeLaunchLoad
                    if (inMemoryKey != null) sessionsPageCache.put(inMemoryKey, data)
                    if (persistentKey != null) SessionListCacheStore.put(persistentKey, data)
                    rawPaginationOffset = data.nextOffset(0)
                    val sessionsList = data.sessions.orEmpty()
                    val paging =
                        SessionsPaging.resolveInitialPaging(
                            receivedCount = minOf(data.sessions.size, PAGE_SIZE),
                            pageSize = PAGE_SIZE,
                            backendTotal = data.total,
                            accumulatedCount = sessionsList.size,
                        )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingMore = false,
                            sessions = sessionsList,
                            total = paging.total,
                            hasMore = paging.hasMore,
                            selectedIds = emptySet(),
                        )
                    }
                    stitchMissingParents(requestGeneration)
                },
                onError = { errorMsg ->
                    val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
                    if (requestGeneration != generation || currentScope != requestScope) return@safeLaunchLoad
                    if (cached == null || forceRefresh) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = "Failed to load sessions: $errorMsg",
                            )
                        }
                    }
                },
            )
    }

    /**
     * Refresh the project list; a failed fetch keeps the last good one so labels don't flicker.
     * Like live statuses, it only runs while the screen tracks the gateway (visible + connected).
     */
    private fun loadProjects() {
        projectsJob?.cancel()
        projectsJob =
            viewModelScope.launch {
                val projects = projectsSource.fetchProjects() ?: return@launch
                _uiState.update { it.copy(projects = projects) }
            }
    }

    /** Load the next page and append to the existing session list. */
    fun loadMore() {
        val state = _uiState.value
        if (state.isLoading || state.isLoadingMore || !state.hasMore || state.isSearchMode) return
        val requestGeneration = generation
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val offset = rawPaginationOffset

        _uiState.update { it.copy(isLoadingMore = true) }
        pageJob =
            viewModelScope.launch {
                val result =
                    safeApiRead {
                        ApiClient.hermesApi.getSessions(
                            limit = PAGE_SIZE,
                            offset = offset,
                            order = "recent",
                            source = state.section.source,
                            excludeSources = state.section.excludeSources,
                            archived = state.archivedQuery,
                        )
                    }
                val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
                if (requestGeneration != generation || currentScope != requestScope) return@launch
                when (result) {
                    is NetworkResult.Success -> {
                        val data = result.data
                        if (handleStorageHealth(data)) return@launch
                        rawPaginationOffset = data.nextOffset(offset)
                        _uiState.update {
                            val newSessions =
                                (it.sessions + data.sessions)
                                    .distinctBy { s -> s.id }
                            val addedNewItems = newSessions.size > it.sessions.size
                            val paging =
                                SessionsPaging.resolveLoadMorePaging(
                                    receivedCount = minOf(data.sessions.size, PAGE_SIZE),
                                    pageSize = PAGE_SIZE,
                                    addedNewItems = addedNewItems,
                                    backendTotal = data.total,
                                    accumulatedCount = newSessions.size,
                                )
                            it.copy(
                                isLoadingMore = false,
                                sessions = newSessions,
                                total = paging.total,
                                hasMore = paging.hasMore,
                            )
                        }
                        stitchMissingParents(requestGeneration)
                    }

                    is NetworkResult.Failure -> {
                        _uiState.update {
                            it.copy(
                                isLoadingMore = false,
                                errorMessage = "Failed to load more: ${result.error.message}",
                            )
                        }
                    }
                }
            }
    }

    // ── Search (server-backed FTS5) ──────────────────────────────────

    private var searchJob: Job? = null
    private var searchPageJob: Job? = null
    private var searchGeneration = 0L

    /**
     * Debounced server-side session search. A non-blank query schedules a search
     * call after [SEARCH_DEBOUNCE_MS]; a blank query returns to the normal
     * paginated list mode.
     */
    fun setSearchQuery(query: String) {
        val requestGeneration = ++searchGeneration
        val section = _uiState.value.section
        searchJob?.cancel()
        searchPageJob?.cancel()
        _uiState.update {
            it.copy(
                searchQuery = query,
                searchResults = emptyList(),
                isSearching = query.isNotBlank(),
                searchError = null,
                isLoadingMoreSearch = false,
                searchHasMore = false,
                searchNextOffset = null,
                searchLoadMoreError = null,
                isSelecting = false,
                selectedIds = emptySet(),
            )
        }
        if (query.isBlank()) {
            if (_uiState.value.sessions.isEmpty()) loadSessions()
            return
        }
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        searchJob =
            viewModelScope.launch {
                delay(SEARCH_DEBOUNCE_MS)
                requestSearchPage(query, section, requestGeneration, requestScope, 0)
            }
    }

    fun loadMoreSearch() {
        val state = _uiState.value
        val offset = state.searchNextOffset ?: return
        if (!state.isSearchMode || state.isSearching || state.isLoadingMoreSearch || !state.searchHasMore) return
        val requestGeneration = searchGeneration
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        _uiState.update { it.copy(isLoadingMoreSearch = true, searchLoadMoreError = null) }
        searchPageJob =
            viewModelScope.launch {
                requestSearchPage(state.searchQuery, state.section, requestGeneration, requestScope, offset)
            }
    }

    private suspend fun requestSearchPage(
        query: String,
        section: HistorySection,
        requestGeneration: Long,
        requestScope: DataScope?,
        offset: Int,
    ) {
        val result =
            safeApiRead {
                ApiClient.hermesApi.searchSessions(
                    q = query,
                    profile = null,
                    source = section.source,
                    excludeSources = section.excludeSources,
                    limit = 20,
                    offset = offset,
                )
            }
        val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        if (requestGeneration != searchGeneration || _uiState.value.section != section ||
            currentScope != requestScope
        ) {
            return
        }
        when (result) {
            is NetworkResult.Success -> {
                _uiState.update { state ->
                    val previous = if (offset == 0) emptyList() else state.searchResults
                    // Dedup by final surfaced session id: legacy backends can return
                    // the same continuation twice (distinct lineage roots), and
                    // LazyList keys session ids — duplicates crash the screen.
                    val results = (previous + result.data.results).distinctBy { it.session_id }
                    val next =
                        result.data.next_offset?.takeIf {
                            result.data.hasMore && it > offset && results.size > previous.size
                        }
                    state.copy(
                        isSearching = false,
                        isLoadingMoreSearch = false,
                        searchResults = results,
                        searchError = null,
                        searchLoadMoreError = null,
                        searchHasMore = next != null,
                        searchNextOffset = next,
                    )
                }
            }

            is NetworkResult.Failure -> {
                _uiState.update {
                    if (offset == 0) {
                        it.copy(isSearching = false, searchError = "Search failed: ${result.error.message}")
                    } else {
                        it.copy(isLoadingMoreSearch = false, searchLoadMoreError = "Failed to load more")
                    }
                }
            }
        }
    }

    // ── Stats ────────────────────────────────────────────────────────────

    fun loadStats() {
        statsJob =
            safeLaunchLoad(
                currentJob = statsJob,
                apiCall = {
                    safeApiRead { ApiClient.hermesApi.getSessionStats() }
                },
                onStart = { _uiState.update { it.copy(isLoadingStats = true, statsError = null) } },
                onSuccess = { data ->
                    _uiState.update {
                        it.copy(
                            isLoadingStats = false,
                            stats =
                                SessionStats(total = data.total, messages = data.messages),
                        )
                    }
                },
                onError = { errorMsg ->
                    _uiState.update {
                        it.copy(
                            isLoadingStats = false,
                            statsError = errorMsg,
                        )
                    }
                },
            )
    }

    // ── Bulk selection ───────────────────────────────────────────────────

    fun selectSourceFilter(source: String?) {
        _uiState.update { it.copy(sourceFilter = if (it.sourceFilter == source) null else source) }
    }

    fun selectProjectFilter(key: String?) {
        _uiState.update { it.copy(projectFilter = if (it.projectFilter == key) null else key) }
    }

    fun toggleGroupByProject() {
        _uiState.update { it.copy(groupByProject = !it.groupByProject) }
    }

    fun toggleProjectGroup(key: String) {
        _uiState.update {
            val collapsed = it.collapsedProjectGroups
            it.copy(collapsedProjectGroups = if (key in collapsed) collapsed - key else collapsed + key)
        }
    }

    fun toggleShowHidden() {
        _uiState.update { it.copy(showHidden = !it.showHidden) }
    }

    fun toggleSelecting() {
        _uiState.update {
            it.copy(
                isSelecting = !it.isSelecting,
                selectedIds = if (it.isSelecting) emptySet() else it.selectedIds,
            )
        }
    }

    fun toggleSessionSelection(id: String) {
        _uiState.update {
            val updated = it.selectedIds.toMutableSet()
            if (updated.contains(id)) updated.remove(id) else updated.add(id)
            it.copy(selectedIds = updated)
        }
    }

    fun selectAll(sessionIds: Set<String> = _uiState.value.sessions.mapTo(linkedSetOf()) { it.id }) {
        _uiState.update {
            it.copy(selectedIds = sessionIds.toSet())
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    private class RenameEdit(
        val sessionId: String,
        val title: String,
        val owner: DataScope,
        val api: HermesApiService,
        val baseline: Deferred<Result<SessionEditSnapshot?>>,
    )

    private var renameEdit: RenameEdit? = null
    private var renameJob: Job? = null

    internal suspend fun readActionTarget(
        sessionId: String,
        owner: DataScope,
    ): SessionInfo? {
        if (currentActionScope() != owner) return null
        val result = safeApiRead { actionServiceFactory(owner).getSessionInfo(sessionId, owner.activeProfileId) }
        return (result as? NetworkResult.Success)?.data?.takeIf {
            it.id == sessionId && currentActionScope() == owner
        }
    }

    // ── Rename ───────────────────────────────────────────────────────────

    fun openRenameDialog(
        sessionId: String,
        currentTitle: String,
        expectedOwner: DataScope? = null,
    ) {
        closeRenameDialog()
        val owner = runCatching { currentActionScope() }.getOrNull() ?: return
        if (expectedOwner != null && owner != expectedOwner) return
        val api =
            runCatching { actionServiceFactory(owner) }.getOrElse { error ->
                _uiState.update {
                    it.copy(
                        toastRes = R.string.sessions_rename_failed,
                        toastArgs = listOf<Any>(error.message.orEmpty()),
                    )
                }
                return
            }
        val storedTitle =
            _uiState.value.sessions
                .find { it.id == sessionId }
                ?.let { it.title.orEmpty() }
                ?: _uiState.value.searchResults
                    .find { it.session_id == sessionId }
                    ?.let { it.title.orEmpty() }
                ?: currentTitle
        val baseline =
            viewModelScope.async {
                try {
                    val snapshot = SessionEditSnapshot.read(api, sessionId)
                    if (snapshot?.exists == true) {
                        // Bind the token to the displayed title once. Save only needs the cheap snapshot.
                        checkRenameTitle(api, sessionId, owner, storedTitle)
                    }
                    Result.success(snapshot)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        renameEdit = RenameEdit(sessionId, storedTitle, owner, api, baseline)
        _uiState.update { it.copy(renamingSessionId = sessionId, renameDraft = currentTitle) }
    }

    fun updateRenameDraft(value: String) {
        _uiState.update { it.copy(renameDraft = value, renameError = null) }
    }

    fun closeRenameDialog() {
        renameJob?.cancel()
        renameJob = null
        renameEdit?.baseline?.cancel()
        renameEdit = null
        _uiState.update { it.copy(renamingSessionId = null, renameDraft = "", isRenaming = false, renameError = null) }
    }

    fun renameSession(
        sessionId: String,
        newTitle: String,
        onRenamed: () -> Unit = {},
    ) {
        if (renameJob?.isActive == true) return
        if (newTitle.isBlank()) {
            closeRenameDialog()
            _uiState.update {
                it.copy(
                    renamingSessionId = null,
                    renameDraft = "",
                    toastRes = R.string.sessions_title_empty,
                )
            }
            return
        }
        val edit = renameEdit
        _uiState.update { it.copy(isRenaming = true, renameError = null) }
        renameJob =
            viewModelScope.launch {
                val result =
                    safeApiCall {
                        val api = edit?.api ?: ApiClient.hermesApi
                        val profile =
                            (edit?.owner ?: currentActionScope())?.activeProfileId
                                ?: AuthManager.destructiveProfileId()
                        val body = SessionRenameRequest(title = newTitle, profile = profile)
                        val fencedBody =
                            if (edit != null) {
                                // Use the checked token, not a newer snapshot that could hide a concurrent edit.
                                val snapshot = checkRenameEdit(edit, sessionId)
                                if (snapshot == null) {
                                    body
                                } else {
                                    body.copy(
                                        requestId = UUID.randomUUID().toString(),
                                        expectedRevision = Math.toIntExact(snapshot.revision),
                                        expectedGeneration = snapshot.generation?.let { Math.toIntExact(it) },
                                    )
                                }
                            } else {
                                fenced(api, sessionId, body)
                            }
                        api.renameSession(
                            sessionId = sessionId,
                            body = fencedBody,
                        )
                    }
                if (edit != null && (renameEdit !== edit || currentActionScope() != edit.owner)) return@launch
                when (result) {
                    is NetworkResult.Success -> {
                        renameEdit = null
                        _uiState.update {
                            it.copy(
                                renamingSessionId = null,
                                renameDraft = "",
                                isRenaming = false,
                                sessions =
                                    it.sessions.map { s ->
                                        if (s.id == sessionId) s.copy(title = newTitle) else s
                                    },
                                searchResults =
                                    it.searchResults.map { s ->
                                        if (s.session_id == sessionId) s.copy(title = newTitle) else s
                                    },
                                toastRes = R.string.sessions_renamed,
                            )
                        }
                        edit?.let { invalidateHistoryCaches(it.owner) }
                        ShortcutRefreshEvents.refresh()
                        onRenamed()
                    }

                    is NetworkResult.Failure -> {
                        val (toastRes, toastArgs) =
                            if (edit == null) {
                                R.string.sessions_rename_failed to listOf<Any>(result.error.message)
                            } else {
                                0 to emptyList()
                            }
                        _uiState.update {
                            it.copy(
                                renamingSessionId = if (edit != null) it.renamingSessionId else null,
                                renameDraft = if (edit != null) it.renameDraft else "",
                                isRenaming = false,
                                renameError = result.error.message.takeIf { edit != null },
                                toastRes = toastRes,
                                toastArgs = toastArgs,
                            )
                        }
                    }
                }
            }
    }

    private suspend fun checkRenameEdit(
        edit: RenameEdit,
        sessionId: String,
    ): SessionEditSnapshot? {
        check(edit.sessionId == sessionId && renameEdit === edit && currentActionScope() == edit.owner) {
            "Session edit owner changed; reopen the rename dialog"
        }
        val baseline = edit.baseline.await().getOrThrow()
        val current = SessionEditSnapshot.read(edit.api, sessionId)
        if (baseline == null && current == null) {
            // Old backends have no token. Compare the title rather than silently skipping validation.
            checkRenameTitle(edit.api, sessionId, edit.owner, edit.title)
        } else {
            check(baseline != null && baseline.exists && baseline == current) {
                "Session changed; refresh history and reopen the rename dialog"
            }
        }
        check(renameEdit === edit && currentActionScope() == edit.owner) { "Session edit owner changed" }
        return current
    }

    private suspend fun checkRenameTitle(
        api: HermesApiService,
        sessionId: String,
        owner: DataScope,
        title: String,
    ) {
        val response = api.getSessionInfo(sessionId, owner.activeProfileId)
        val session = response.body()
        check(response.isSuccessful && session?.id == sessionId && session.title.orEmpty() == title) {
            "Session changed; refresh history and reopen the rename dialog"
        }
    }

    // Single-session pin/archive changes and their captured, one-use inverse (#1615).
    fun togglePin(sessionId: String) = changeHistoryFlag(sessionId, HistoryFlag.PIN)

    fun toggleArchive(sessionId: String) = changeHistoryFlag(sessionId, HistoryFlag.ARCHIVE)

    internal fun togglePin(
        session: SessionInfo,
        owner: DataScope,
    ) = changeHistoryFlag(session.id, HistoryFlag.PIN, session, owner)

    internal fun toggleArchive(
        session: SessionInfo,
        owner: DataScope,
        onArchived: () -> Unit,
    ) = changeHistoryFlag(session.id, HistoryFlag.ARCHIVE, session, owner, onArchived)

    fun setSessionProject(
        sessionId: String,
        project: ProjectInfo?,
    ) = updateSessionProject(sessionId, project)

    internal fun setSessionProject(
        sessionId: String,
        project: ProjectInfo?,
        owner: DataScope,
        onUpdated: (String) -> Unit,
    ) = updateSessionProject(sessionId, project, owner, onUpdated)

    private fun updateSessionProject(
        sessionId: String,
        project: ProjectInfo?,
        expectedOwner: DataScope? = null,
        onUpdated: (String) -> Unit = {},
    ) {
        if (historyMutationJob?.isActive == true) return
        val owner = runCatching { currentActionScope() }.getOrNull() ?: return
        if (expectedOwner != null && expectedOwner != owner) return
        clearHistoryFeedback()
        val id = historySequence
        val edit =
            if (project != null) {
                ProjectMembershipEdit.assigned(project.id)
            } else {
                ProjectMembershipEdit.detached()
            }
        val storedProjectId = project?.id ?: ""
        val projectLabel =
            project?.let {
                it.name
                    .trim()
                    .ifEmpty {
                        it.slug
                            ?.trim()
                            .orEmpty()
                            .ifEmpty { it.id }
                    }
            }
        launchHistoryMutation {
            val result =
                safeApiCall {
                    val api = actionServiceFactory(owner)
                    check(currentActionScope() == owner) { "History owner changed" }
                    val body =
                        fenced(
                            api,
                            sessionId,
                            SessionRenameRequest(projectMembership = edit),
                            owner.activeProfileId,
                        )
                    api.setSessionProject(sessionId, body)
                }
            when (result) {
                is NetworkResult.Success -> {
                    invalidateHistoryCaches(owner)
                    if (currentActionScope() != owner) return@launchHistoryMutation
                    if (!actionsOnly) {
                        _uiState.update { state ->
                            state.copy(
                                sessions =
                                    state.sessions.map { row ->
                                        if (row.id == sessionId) row.copy(project_id = storedProjectId) else row
                                    },
                            )
                        }
                    }
                    if (historySequence == id) {
                        val feedback =
                            if (projectLabel != null) {
                                HistoryActionFeedback(
                                    id = id,
                                    messageRes = R.string.sessions_feedback_project_assigned,
                                    messageArg = projectLabel,
                                )
                            } else {
                                HistoryActionFeedback(
                                    id = id,
                                    messageRes = R.string.sessions_feedback_project_removed,
                                )
                            }
                        _uiState.update { it.copy(historyFeedback = feedback) }
                    }
                    onUpdated(storedProjectId)
                }

                is NetworkResult.Failure -> {
                    if (currentActionScope() == owner && historySequence == id) {
                        _uiState.update {
                            it.copy(
                                toastRes = R.string.sessions_project_update_failed,
                                toastArgs = listOf(result.error.message),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun changeHistoryFlag(
        sessionId: String,
        flag: HistoryFlag,
        target: SessionInfo? = null,
        expectedOwner: DataScope? = null,
        onArchived: () -> Unit = {},
    ) {
        if (historyMutationJob?.isActive == true) return
        val observed = target ?: _uiState.value.sessions.find { it.id == sessionId } ?: return
        val owningList = listKey(_uiState.value.section)
        val owner = runCatching { currentActionScope() }.getOrNull() ?: return
        if (expectedOwner != null && expectedOwner != owner) return
        clearHistoryFeedback()
        val id = historySequence
        launchHistoryMutation {
            val result =
                safeApiCall {
                    val api = actionServiceFactory(owner)
                    check(currentActionScope() == owner) { "History owner changed" }
                    val previous = api.getSessionInfo(sessionId, owner.activeProfileId)
                    if (!previous.isSuccessful) {
                        return@safeApiCall retrofit2.Response.error<HistoryUndo>(
                            previous.code(),
                            requireNotNull(previous.errorBody()),
                        )
                    }
                    val session = requireNotNull(previous.body())
                    check(session.id == sessionId && currentActionScope() == owner) { "History owner changed" }
                    val oldValue = if (flag == HistoryFlag.PIN) session.pinned == true else session.archived == true
                    val observedValue =
                        if (flag ==
                            HistoryFlag.PIN
                        ) {
                            observed.pinned == true
                        } else {
                            observed.archived == true
                        }
                    check(oldValue == observedValue) { "Session changed; refresh history before trying again" }
                    val target = !oldValue
                    val body =
                        if (flag == HistoryFlag.PIN) {
                            SessionRenameRequest(pinned = target)
                        } else {
                            SessionRenameRequest(archived = target)
                        }
                    val response =
                        if (flag == HistoryFlag.PIN) {
                            api.setSessionPinned(sessionId, fenced(api, sessionId, body, owner.activeProfileId))
                        } else {
                            api.setSessionArchived(sessionId, fenced(api, sessionId, body, owner.activeProfileId))
                        }
                    if (!response.isSuccessful) {
                        return@safeApiCall retrofit2.Response.error<HistoryUndo>(
                            response.code(),
                            requireNotNull(response.errorBody()),
                        )
                    }
                    // Pinning unhides a row. Undo restores that previous hidden value without touching archived.
                    val inverse =
                        if (flag == HistoryFlag.PIN) {
                            SessionRenameRequest(
                                pinned = oldValue,
                                hidden = if (target) session.hidden == true else null,
                            )
                        } else {
                            SessionRenameRequest(archived = oldValue)
                        }
                    val expectedHidden = if (flag == HistoryFlag.PIN) !target && session.hidden == true else null
                    retrofit2.Response.success(
                        HistoryUndo(id, owner, api, sessionId, flag, target, expectedHidden, inverse),
                    )
                }
            when (result) {
                is NetworkResult.Success -> {
                    val undo = result.data
                    invalidateHistoryCaches(owner)
                    if (currentActionScope() != owner) return@launchHistoryMutation
                    ShortcutRefreshEvents.refresh()
                    if (!actionsOnly) {
                        val sameList = listKey(_uiState.value.section) == owningList
                        val reload = !sameList || _uiState.value.isLoading || _uiState.value.isLoadingMore
                        fenceHistoryReads()
                        loadEmptyCount()
                        if (sameList) {
                            _uiState.update { state ->
                                val leavesList = flag == HistoryFlag.ARCHIVE && state.showArchived != undo.expected
                                state.copy(
                                    sessions =
                                        if (leavesList) {
                                            state.sessions.filterNot { it.id == sessionId }
                                        } else {
                                            state.sessions.map { row ->
                                                if (row.id != sessionId) {
                                                    row
                                                } else if (flag == HistoryFlag.PIN) {
                                                    row.copy(
                                                        pinned = undo.expected,
                                                        hidden = if (undo.expected) false else row.hidden,
                                                    )
                                                } else {
                                                    row.copy(archived = undo.expected)
                                                }
                                            }
                                        },
                                    total = if (leavesList) (state.total - 1).coerceAtLeast(0) else state.total,
                                )
                            }
                        }
                        if (reload) loadSessions(forceRefresh = true)
                    }
                    if (historySequence == id) {
                        historyUndo = undo
                        val message =
                            if (flag == HistoryFlag.PIN) {
                                if (undo.expected) {
                                    R.string.sessions_feedback_pinned
                                } else {
                                    R.string.sessions_feedback_unpinned
                                }
                            } else {
                                if (undo.expected) {
                                    R.string.sessions_feedback_archived
                                } else {
                                    R.string.sessions_feedback_unarchived
                                }
                            }
                        _uiState.update {
                            it.copy(
                                historyFeedback = HistoryActionFeedback(id, message, canUndo = true),
                            )
                        }
                    }
                    if (flag == HistoryFlag.ARCHIVE && undo.expected) onArchived()
                }

                is NetworkResult.Failure -> {
                    if (currentActionScope() == owner && historySequence == id) {
                        val flagRes =
                            if (flag == HistoryFlag.PIN) {
                                R.string.sessions_pin_failed
                            } else {
                                R.string.sessions_archive_failed
                            }
                        _uiState.update { it.copy(toastRes = flagRes, toastArgs = listOf(result.error.message)) }
                        invalidateHistoryCaches(owner)
                        if (!actionsOnly) {
                            fenceHistoryReads()
                            loadSessions(forceRefresh = true)
                        }
                    }
                }
            }
        }
    }

    fun undoHistoryChange(id: Long) {
        val undo = historyUndo?.takeIf { it.id == id } ?: return
        if (historyMutationJob?.isActive == true) return
        clearHistoryFeedback() // Consume before any suspension: a repeated tap can never submit twice.
        if (currentActionScope() != undo.owner) return
        val resultId = historySequence
        launchHistoryMutation {
            if (currentActionScope() != undo.owner || historySequence != resultId) return@launchHistoryMutation
            val fresh = safeApiRead { undo.api.getSessionInfo(undo.sessionId, undo.owner.activeProfileId) }
            if (currentActionScope() != undo.owner || historySequence != resultId) return@launchHistoryMutation
            val session = (fresh as? NetworkResult.Success)?.data
            val value = if (undo.flag == HistoryFlag.PIN) session?.pinned == true else session?.archived == true
            val hiddenChanged = undo.expectedHidden != null && (session?.hidden == true) != undo.expectedHidden
            val unchanged = session?.id == undo.sessionId && value == undo.expected && !hiddenChanged
            val result =
                if (unchanged) {
                    safeApiCall {
                        // Fence at send time: the change being undone moved the revision on.
                        val inverse = fenced(undo.api, undo.sessionId, undo.inverse, undo.owner.activeProfileId)
                        if (undo.flag == HistoryFlag.PIN) {
                            undo.api.setSessionPinned(undo.sessionId, inverse)
                        } else {
                            undo.api.setSessionArchived(undo.sessionId, inverse)
                        }
                    }
                } else {
                    null
                }
            invalidateHistoryCaches(undo.owner)
            if (currentActionScope() != undo.owner) return@launchHistoryMutation
            val message =
                when {
                    fresh is NetworkResult.Failure -> R.string.sessions_undo_failed
                    !unchanged -> R.string.sessions_undo_changed
                    result is NetworkResult.Success -> R.string.sessions_undo_done
                    else -> R.string.sessions_undo_failed
                }
            if (historySequence == resultId) {
                _uiState.update { it.copy(historyFeedback = HistoryActionFeedback(resultId, message)) }
            }
            ShortcutRefreshEvents.refresh()
            // Reconcile list placement, totals, empty count, and caches from server truth, even after failure.
            if (!actionsOnly) {
                fenceHistoryReads()
                loadSessions(forceRefresh = true)
            }
        }
    }

    private fun launchHistoryMutation(block: suspend () -> Unit) {
        val job =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    block()
                } finally {
                    if (historyMutationJob === coroutineContext[Job]) {
                        _uiState.update { it.copy(isChangingHistory = false) }
                    }
                }
            }
        historyMutationJob = job
        _uiState.update { it.copy(isChangingHistory = true) }
        job.start()
    }

    private fun fenceHistoryReads() {
        generation++
        loadJob?.cancel()
        pageJob?.cancel()
        _uiState.update { it.copy(isLoading = false, isLoadingMore = false) }
    }

    fun dismissHistoryFeedback(id: Long) {
        if (_uiState.value.historyFeedback?.id == id) clearHistoryFeedback()
    }

    fun clearHistoryFeedback() {
        historySequence++
        historyUndo = null
        _uiState.update { it.copy(historyFeedback = null) }
    }

    private fun invalidateHistoryCaches(owner: DataScope) {
        for (section in HistorySection.entries) {
            for (archived in listOf(false, true)) {
                val key = sessionListCacheKey(section, archived)
                sessionsPageCache.remove(owner.inMemoryKey(key))
                SessionListCacheStore.remove(owner.persistentKey(key))
            }
        }
    }

    /** Switch between the active list and the archived-only list. */
    fun toggleShowArchived() {
        _uiState.update { it.copy(showArchived = !it.showArchived, sessions = emptyList(), selectedIds = emptySet()) }
        loadSessions()
    }

    private fun listKey(section: HistorySection) = sessionListCacheKey(section, _uiState.value.showArchived)

    private fun invalidateListCache() {
        val section = _uiState.value.section
        val localKey = listKey(section)
        val scope = runCatching { AuthManager.currentDataScope() }.getOrNull() ?: return
        sessionsPageCache.remove(scope.inMemoryKey(localKey))
        SessionListCacheStore.remove(scope.persistentKey(localKey))
    }

    // ── Delete (single) ──────────────────────────────────────────────────

    private var deleteOwner: DataScope? = null

    fun requestDeleteSession(
        sessionId: String,
        expectedOwner: DataScope? = null,
    ) {
        if (expectedOwner != null && expectedOwner != currentActionScope()) return
        deleteOwner = expectedOwner
        _uiState.update { it.copy(sessionToDeleteConfirm = sessionId) }
    }

    fun cancelDeleteSession() {
        deleteOwner = null
        _uiState.update { it.copy(sessionToDeleteConfirm = null) }
    }

    fun confirmDeleteSession() {
        val sessionId = _uiState.value.sessionToDeleteConfirm ?: return
        val owner = deleteOwner
        deleteOwner = null
        if (owner != null && currentActionScope() != owner) {
            cancelDeleteSession()
            return
        }
        val draftScope = owner ?: AuthManager.currentDataScope()
        _uiState.update {
            it.copy(
                sessionToDeleteConfirm = null,
                deletingSessionIds = it.deletingSessionIds + sessionId,
            )
        }
        viewModelScope.launch {
            val result =
                if (owner == null) {
                    deleteSessionFenced(sessionId)
                } else {
                    safeApiCall {
                        val api = actionServiceFactory(owner)
                        val fence = mutationFence(api, sessionId)
                        check(currentActionScope() == owner) { "Session action owner changed" }
                        api.deleteSession(
                            sessionId = sessionId,
                            requestId = fence?.let { UUID.randomUUID().toString() },
                            expectedRevision = fence?.revision,
                            expectedGeneration = fence?.generation,
                        )
                    }
                }
            if (result is NetworkResult.Success) draftScope?.let(::invalidateHistoryCaches)
            if (owner != null && currentActionScope() != owner) return@launch
            when (result) {
                is NetworkResult.Success -> {
                    draftScope?.let { ComposerDraftStore.initialized()?.remove(ComposerDraftKey(it, sessionId)) }
                    sessionAttentionScopeKey(draftScope)?.let { SessionAttentionStore.clear(it, sessionId) }
                    if (AuthManager.getLastOpenedSessionId() == sessionId) {
                        AuthManager.clearLastOpenedSessionId()
                    }
                    _uiState.update {
                        val updatedSessions = it.sessions.filter { s -> s.id != sessionId }
                        val newTotal = (it.total - 1).coerceAtLeast(0)
                        it.copy(
                            deletingSessionIds = it.deletingSessionIds - sessionId,
                            sessions = updatedSessions,
                            searchResults = it.searchResults.filter { it.session_id != sessionId },
                            total = newTotal,
                            hasMore = it.hasMore && newTotal > updatedSessions.size,
                            toastRes = R.string.sessions_deleted,
                        )
                    }
                    ShortcutRefreshEvents.refresh()
                    // The chat may have this session open. Tell it to leave the session.
                    DeletedSessionEvents.emit(setOf(sessionId))
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            deletingSessionIds = it.deletingSessionIds - sessionId,
                            toastRes = R.string.sessions_delete_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    // ── Bulk delete ──────────────────────────────────────────────────────

    fun requestBulkDelete() {
        _uiState.update { it.copy(showBulkDeleteConfirm = true) }
    }

    fun cancelBulkDelete() {
        _uiState.update { it.copy(showBulkDeleteConfirm = false) }
    }

    fun confirmBulkDelete() {
        val ids = _uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        val draftScope = AuthManager.currentDataScope()

        _uiState.update { it.copy(showBulkDeleteConfirm = false, isDeletingBulk = true) }
        viewModelScope.launch {
            val result =
                safeApiCall {
                    ApiClient.hermesApi.bulkDeleteSessions(
                        body =
                            BulkDeleteRequest(
                                ids = ids,
                                // Destructive POSTs scope by BODY profile; the
                                // ?profile= query rewrite never reaches them.
                                profile = AuthManager.destructiveProfileId(),
                            ),
                    )
                }
            when (result) {
                is NetworkResult.Success -> {
                    // Sessions guarded by an active write survive; only the rest are gone.
                    ShortcutRefreshEvents.refresh()
                    val skipped = result.data.skippedActive.toSet()
                    val removedIds = ids.filterNot { it in skipped }.toSet()
                    // The chat may have one of them open. Tell it to leave the session.
                    DeletedSessionEvents.emit(removedIds)
                    draftScope?.let { owner ->
                        val draftStore = ComposerDraftStore.initialized()
                        removedIds.forEach { draftStore?.remove(ComposerDraftKey(owner, it)) }
                    }
                    sessionAttentionScopeKey(draftScope)?.let { key ->
                        removedIds.forEach { SessionAttentionStore.clear(key, it) }
                    }
                    val lastOpened = AuthManager.getLastOpenedSessionId()
                    if (lastOpened != null && lastOpened in removedIds) {
                        AuthManager.clearLastOpenedSessionId()
                    }
                    val (toastRes, toastArgs) = bulkDeleteToast(result.data.deleted, skipped.size)
                    _uiState.update {
                        it.copy(
                            isDeletingBulk = false,
                            isSelecting = false,
                            selectedIds = emptySet(),
                            searchResults = it.searchResults.filter { hit -> hit.session_id !in removedIds },
                            toastRes = toastRes,
                            toastArgs = toastArgs,
                        )
                    }
                    loadSessions()
                    loadStats()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isDeletingBulk = false,
                            toastRes = R.string.sessions_delete_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    private fun bulkDeleteToast(
        deleted: Int,
        skipped: Int,
    ): Pair<Int, List<Any>> =
        when {
            deleted > 0 && skipped > 0 -> {
                R.string.sessions_bulk_deleted_skipped to listOf<Any>(deleted, skipped)
            }

            deleted > 0 -> {
                R.string.sessions_bulk_deleted to listOf<Any>(deleted)
            }

            skipped > 0 -> {
                R.string.sessions_bulk_none_skipped to listOf<Any>(skipped)
            }

            else -> {
                R.string.sessions_bulk_none to emptyList()
            }
        }

    // ── Prune ────────────────────────────────────────────────────────────

    fun showPruneDialog() {
        _uiState.update {
            it.copy(showPruneDialog = true, prunePreview = null, pruneProgress = null)
        }
        schedulePrunePreview()
    }

    fun hidePruneDialog() {
        if (_uiState.value.isPruning) return
        prunePreviewJob?.cancel()
        _uiState.update {
            it.copy(showPruneDialog = false, prunePreview = null, isPrunePreviewLoading = false)
        }
    }

    fun setPruneDays(value: String) {
        val digits = value.filter { it.isDigit() }.take(4)
        if (digits == _uiState.value.pruneDays) return
        _uiState.update { it.copy(pruneDays = digits, prunePreview = null) }
        schedulePrunePreview()
    }

    fun setPruneIncludeArchived(includeArchived: Boolean) {
        if (includeArchived == _uiState.value.pruneIncludeArchived) return
        _uiState.update { it.copy(pruneIncludeArchived = includeArchived, prunePreview = null) }
        schedulePrunePreview()
    }

    /** Dry run: how many sessions the current filters would delete. Deletes nothing. */
    private fun schedulePrunePreview() {
        prunePreviewJob?.cancel()
        val days = _uiState.value.pruneDays.toIntOrNull()
        if (days == null || days < 1) {
            _uiState.update { it.copy(prunePreview = null, isPrunePreviewLoading = false) }
            return
        }
        val includeArchived = _uiState.value.pruneIncludeArchived
        prunePreviewJob =
            viewModelScope.launch {
                delay(PRUNE_PREVIEW_DEBOUNCE_MS)
                _uiState.update { it.copy(isPrunePreviewLoading = true) }
                val result =
                    safeApiCall {
                        ApiClient.hermesApi.pruneSessions(
                            body =
                                PruneRequest(
                                    olderThanDays = days,
                                    includeArchived = includeArchived,
                                    dryRun = true,
                                    profile = AuthManager.destructiveProfileId(),
                                ),
                        )
                    }
                val matched = (result as? NetworkResult.Success)?.data?.matched
                _uiState.update { it.copy(isPrunePreviewLoading = false, prunePreview = matched) }
            }
    }

    fun pruneSessions(days: Int) {
        if (days < 1 || _uiState.value.isPruning) return
        val includeArchived = _uiState.value.pruneIncludeArchived
        val profile = AuthManager.destructiveProfileId()
        // Keep the dialog open: it turns into the progress surface while rows go.
        _uiState.update {
            it.copy(isPruning = true, prunePreview = null, pruneProgress = null)
        }
        viewModelScope.launch {
            val bulk =
                safeApiCall {
                    ApiClient.hermesApi.pruneSessions(
                        // The server model is `older_than_days`; the old `days`
                        // key was silently ignored and the backend pruned its
                        // own 90-day default. Destructive POSTs scope by BODY
                        // profile; the ?profile= query rewrite never reaches them.
                        body =
                            PruneRequest(
                                olderThanDays = days,
                                includeArchived = includeArchived,
                                profile = profile,
                            ),
                    )
                }
            if (bulk is NetworkResult.Success) {
                finishPrune(deleted = bulk.data.removed, skipped = bulk.data.skippedOpen)
                return@launch
            }
            val error = (bulk as NetworkResult.Failure).error
            // The offline bulk prune needs exclusive maintenance on the session
            // store, so it is refused with 409 for as long as a gateway owns the
            // profile — which is always on a live server. The live delete endpoint
            // stays available, so delete the same candidate set row by row.
            if (error !is NetworkError.Http || error.code != 409) {
                finishPrune(deleted = 0, skipped = 0, failure = error.message)
                return@launch
            }
            pruneLive(days = days, includeArchived = includeArchived, profile = profile)
        }
    }

    private suspend fun pruneLive(
        days: Int,
        includeArchived: Boolean,
        profile: String?,
    ) {
        // The dry run returns the exact rows a prune deletes (the server picks
        // whole lineages), so the per-row fallback cannot cut a live chat.
        val preview =
            safeApiCall {
                ApiClient.hermesApi.pruneSessions(
                    body =
                        PruneRequest(
                            olderThanDays = days,
                            includeArchived = includeArchived,
                            dryRun = true,
                            profile = profile,
                        ),
                )
            }
        val candidates: List<String>
        var skippedOpen = 0
        when (preview) {
            is NetworkResult.Success -> {
                candidates = preview.data.sessions.map { it.id }
                skippedOpen = preview.data.skippedOpen
            }

            is NetworkResult.Failure -> {
                finishPrune(deleted = 0, skipped = 0, failure = preview.error.message)
                return
            }
        }
        if (candidates.isEmpty()) {
            finishPrune(deleted = 0, skipped = skippedOpen)
            return
        }
        val deletedIds = mutableSetOf<String>()
        var failed = 0
        _uiState.update { it.copy(pruneProgress = 0 to candidates.size) }
        for ((index, id) in candidates.withIndex()) {
            if (deleteSessionFenced(id) is NetworkResult.Success) deletedIds += id else failed++
            _uiState.update { it.copy(pruneProgress = (index + 1) to candidates.size) }
        }
        // Tell the chat once, after the loop, so a long prune cannot overflow the event buffer.
        DeletedSessionEvents.emit(deletedIds)
        val deleted = deletedIds.size
        finishPrune(deleted = deleted, skipped = skippedOpen, failed = failed)
    }

    /**
     * Delete one session the way the backend requires it. A live gateway owns the
     * store, so bulk maintenance is refused (409); the owner still commits fenced
     * single-session writes. Current backends refuse an UNfenced destructive write
     * with 409 client_upgrade_required, so read the row's mutation snapshot and
     * quote request_id + expected_revision. Older backends have no snapshot
     * endpoint: there they take the plain DELETE.
     */
    private suspend fun deleteSessionFenced(sessionId: String): NetworkResult<Unit> {
        val fence =
            mutationFence(ApiClient.hermesApi, sessionId)
                ?: return safeApiCall { ApiClient.hermesApi.deleteSession(sessionId) }
        return safeApiCall {
            ApiClient.hermesApi.deleteSession(
                sessionId = sessionId,
                requestId = UUID.randomUUID().toString(),
                expectedRevision = fence.revision,
                expectedGeneration = fence.generation,
            )
        }
    }

    /** The same fence for a PATCH (rename, pin, archive); the body is unchanged on older backends. */
    private suspend fun fenced(
        api: HermesApiService,
        sessionId: String,
        body: SessionRenameRequest,
        profile: String? = body.profile,
    ): SessionRenameRequest =
        // The PATCH reads the profile off the BODY (not the ?profile= query rewrite);
        // without it a non-launch profile's session is "not found" (issue #1670).
        fenceSessionPatch(api, sessionId, body.copy(profile = profile))

    private suspend fun mutationFence(
        api: HermesApiService,
        sessionId: String,
    ): SessionMutationFence? = fetchSessionMutationFence(api, sessionId)

    private fun finishPrune(
        deleted: Int,
        skipped: Int,
        failed: Int = 0,
        failure: String? = null,
    ) {
        val toastRes: Int
        val toastArgs: List<Any>
        if (failure != null) {
            toastRes = R.string.sessions_prune_failed
            toastArgs = listOf(failure)
        } else {
            val (res, args) =
                when {
                    deleted > 0 && skipped > 0 && failed > 0 -> {
                        R.string.sessions_pruned_skipped_failed to listOf<Any>(deleted, skipped, failed)
                    }

                    deleted > 0 && skipped > 0 -> {
                        R.string.sessions_pruned_skipped to listOf<Any>(deleted, skipped)
                    }

                    deleted > 0 && failed > 0 -> {
                        R.string.sessions_pruned_failed to listOf<Any>(deleted, failed)
                    }

                    deleted > 0 -> {
                        R.string.sessions_pruned to listOf<Any>(deleted)
                    }

                    skipped > 0 && failed > 0 -> {
                        R.string.sessions_prune_none_skipped_failed to listOf<Any>(skipped, failed)
                    }

                    skipped > 0 -> {
                        R.string.sessions_prune_none_skipped to listOf<Any>(skipped)
                    }

                    failed > 0 -> {
                        R.string.sessions_prune_none_failed to listOf<Any>(failed)
                    }

                    else -> {
                        R.string.sessions_prune_none to emptyList()
                    }
                }
            toastRes = res
            toastArgs = args
        }
        _uiState.update {
            it.copy(
                isPruning = false,
                showPruneDialog = false,
                pruneProgress = null,
                prunePreview = null,
                toastRes = toastRes,
                toastArgs = toastArgs,
            )
        }
        if (deleted > 0) {
            ShortcutRefreshEvents.refresh()
            loadSessions()
            loadStats()
        }
    }

    // ── Empty-session cleanup (issue #787) ───────────────────────────────

    /** Refresh the empty-session count (REST; auxiliary — failures are silent). */
    fun loadEmptyCount() {
        val requestGeneration = generation
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        viewModelScope.launch {
            val result =
                runCatching {
                    safeApiRead { ApiClient.hermesApi.getEmptySessionCount() }
                }.getOrNull()
            val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
            if (requestGeneration != generation || currentScope != requestScope) return@launch
            val count = (result as? NetworkResult.Success)?.data?.count
            if (count != null) {
                _uiState.update { it.copy(emptyCount = count) }
            }
        }
    }

    fun requestEmptyCleanup() {
        _uiState.update { it.copy(showEmptyCleanupDialog = true) }
    }

    fun hideEmptyCleanupDialog() {
        _uiState.update { it.copy(showEmptyCleanupDialog = false) }
    }

    fun confirmEmptyCleanup() {
        _uiState.update { it.copy(isCleaningEmpty = true, showEmptyCleanupDialog = false) }
        viewModelScope.launch {
            val result =
                runCatching {
                    safeApiCall { ApiClient.hermesApi.deleteEmptySessions() }
                }.getOrNull()
            when (result) {
                is NetworkResult.Success -> {
                    ShortcutRefreshEvents.refresh()
                    val deleted = result.data.deleted
                    _uiState.update {
                        it.copy(
                            isCleaningEmpty = false,
                            emptyCount = 0,
                            toastRes =
                                if (deleted > 0) {
                                    R.string.sessions_empty_deleted
                                } else {
                                    R.string.sessions_empty_none
                                },
                            toastArgs = if (deleted > 0) listOf<Any>(deleted) else emptyList(),
                        )
                    }
                    loadSessions()
                }

                else -> {
                    val message = (result as? NetworkResult.Failure)?.error?.message ?: "Unknown error"
                    _uiState.update {
                        it.copy(
                            isCleaningEmpty = false,
                            toastRes = R.string.sessions_cleanup_failed,
                            toastArgs = listOf(message),
                        )
                    }
                }
            }
        }
    }

    // ── Toast ────────────────────────────────────────────────────────────

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }

    // ── Live Session Status Tracking (issue #1101) ───────────────────────

    fun startLiveStatusTracking() {
        if (trackingJob?.isActive == true) return
        trackingJob =
            viewModelScope.launch {
                // Connection status observer: non-connected clears immediately, CONNECTED rehydrates.
                launch {
                    liveStatusSource.connectionStatus.collect { status ->
                        if (status != ConnectionStatus.CONNECTED) {
                            trackingGeneration++
                            liveTrackingState = SessionLiveStatusReducer.clear()
                            liveWorkUnsupported = false
                            rosterWork = emptyMap()
                            boardWork = emptyMap()
                            _uiState.update { it.copy(liveStatuses = emptyMap(), liveWork = emptyMap()) }
                        } else {
                            requestLiveStatusSnapshot(++trackingGeneration)
                            requestLiveWorkRoster(trackingGeneration)
                            loadProjects()
                        }
                    }
                }

                // Live WebSocket events observer.
                launch {
                    liveStatusSource.events.collect { event ->
                        liveTrackingState = SessionLiveStatusReducer.applyWsEvent(liveTrackingState, event)
                        clearMarksOfLiveSessions()
                        _uiState.update { it.copy(liveStatuses = liveTrackingState.liveStatuses) }
                        if (event is WsEvent.SessionTitle) applySessionTitle(event)
                    }
                }

                // Change events observer: sessions.changed triggers a snapshot refresh.
                launch {
                    ChangeEventHub.events
                        .filter { it.type == ChangeEvents.SESSIONS }
                        .collect {
                            requestLiveStatusSnapshot(trackingGeneration)
                            requestLiveWorkRoster(trackingGeneration)
                        }
                }

                // Visible-only 30s poll backstop
                launch {
                    while (true) {
                        delay(LIVE_STATUS_POLL_INTERVAL_MS)
                        requestLiveStatusSnapshot(trackingGeneration)
                        requestLiveWorkRoster(trackingGeneration)
                    }
                }
            }
    }

    /**
     * Issue #1463: apply an auto-title push to the loaded rows in place (no spinner, selection or paging reset) and
     * drop only the current scope+section cache entries so a cache-first reopen can't resurrect the old title.
     */
    private fun applySessionTitle(event: WsEvent.SessionTitle) {
        _uiState.update { state ->
            if (state.sessions.none { it.id == event.storedSessionId }) {
                state
            } else {
                state.copy(
                    sessions =
                        state.sessions.map {
                            if (it.id == event.storedSessionId) it.copy(title = event.title) else it
                        },
                )
            }
        }
        val section = _uiState.value.section
        val localKey = listKey(section)
        val scope = runCatching { AuthManager.currentDataScope() }.getOrNull() ?: return
        sessionsPageCache.remove(scope.inMemoryKey(localKey))
        SessionListCacheStore.remove(scope.persistentKey(localKey))
    }

    fun stopLiveStatusTracking() {
        trackingGeneration++
        trackingJob?.cancel()
        trackingJob = null
        projectsJob?.cancel()
        projectsJob = null
        liveStatusRefreshInFlight = false
        liveStatusRefreshPending = false
        liveWorkInFlightGeneration = null
        liveWorkUnsupported = false
        rosterWork = emptyMap()
        boardWork = emptyMap()
        liveTrackingState = SessionLiveStatusReducer.clear()
        _uiState.update { it.copy(liveStatuses = emptyMap(), liveWork = emptyMap()) }
    }

    fun refreshLiveStatuses() {
        requestLiveStatusSnapshot(trackingGeneration)
        requestLiveWorkRoster(trackingGeneration)
    }

    /**
     * Issue #387: read `subagent.roster` for the session-list badges. Skipped on gateways that answered -32601
     * (no banner: the source suppresses the error event). A failed read clears the counts instead of keeping
     * stale ones, so a badge only shows work the gateway reported on its latest answer.
     *
     * Open Kanban cards (#2184) are read on every poll, also after -32601. A failed board read keeps the last
     * board counts until the scope or connection changes, the way the Inbox keeps its last good roster.
     */
    private fun requestLiveWorkRoster(gen: Long) {
        if (liveWorkInFlightGeneration == gen) return
        if (trackingJob?.isActive != true ||
            gen != trackingGeneration ||
            liveStatusSource.connectionStatus.value != ConnectionStatus.CONNECTED
        ) {
            return
        }
        liveWorkInFlightGeneration = gen
        val readRoster = !liveWorkUnsupported
        viewModelScope.launch {
            try {
                val rosterRead = async { if (readRoster) liveStatusSource.fetchLiveWorkRoster() else null }
                val boardRead = async { liveStatusSource.fetchBoardWork() }
                val roster = rosterRead.await()
                val board = boardRead.await()
                if (trackingJob?.isActive != true ||
                    gen != trackingGeneration ||
                    liveStatusSource.connectionStatus.value != ConnectionStatus.CONNECTED
                ) {
                    return@launch
                }
                when (roster) {
                    is LiveWorkRoster.Counts -> {
                        rosterWork = roster.bySessionId
                    }

                    LiveWorkRoster.Unsupported -> {
                        liveWorkUnsupported = true
                        rosterWork = emptyMap()
                    }

                    LiveWorkRoster.Unavailable -> {
                        rosterWork = emptyMap()
                    }

                    null -> {
                        Unit
                    }
                }
                board?.let { boardWork = it }
                val counts = BoardLiveWork.merge(rosterWork, boardWork)
                _uiState.update { if (it.liveWork == counts) it else it.copy(liveWork = counts) }
            } finally {
                if (liveWorkInFlightGeneration == gen) liveWorkInFlightGeneration = null
            }
        }
    }

    private fun requestLiveStatusSnapshot(gen: Long) {
        if (trackingJob?.isActive != true ||
            gen != trackingGeneration ||
            liveStatusSource.connectionStatus.value != ConnectionStatus.CONNECTED
        ) {
            return
        }
        if (liveStatusRefreshInFlight) {
            liveStatusRefreshPending = true
            return
        }
        liveStatusRefreshInFlight = true
        viewModelScope.launch {
            try {
                val snapshot = liveStatusSource.fetchActiveSessionsSnapshot()
                if (trackingJob?.isActive == true &&
                    gen == trackingGeneration &&
                    liveStatusSource.connectionStatus.value == ConnectionStatus.CONNECTED &&
                    snapshot != null
                ) {
                    val before = liveTrackingState
                    liveTrackingState = SessionLiveStatusReducer.applySnapshot(liveTrackingState, snapshot)
                    // Issue #1642: a session another client ran sends this phone no message.complete; the
                    // snapshot showing it stopped is the only signal. Never overwrite a mark from an event.
                    sessionAttentionScopeKey(currentActionScope())?.let { key ->
                        SessionLiveStatusReducer.finishedBetween(before, liveTrackingState).forEach { id ->
                            SessionAttentionStore.markFinished(key, id, failed = false, overwrite = false)
                        }
                    }
                    clearMarksOfLiveSessions()
                    _uiState.update { it.copy(liveStatuses = liveTrackingState.liveStatuses) }
                }
            } finally {
                liveStatusRefreshInFlight = false
                if (liveStatusRefreshPending &&
                    trackingJob?.isActive == true &&
                    gen == trackingGeneration &&
                    liveStatusSource.connectionStatus.value == ConnectionStatus.CONNECTED
                ) {
                    liveStatusRefreshPending = false
                    requestLiveStatusSnapshot(gen)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopLiveStatusTracking()
    }
}
