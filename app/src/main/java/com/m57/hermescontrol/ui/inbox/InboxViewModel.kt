package com.m57.hermescontrol.ui.inbox

import android.app.Application
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ActiveSessionItem
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.LiveWorkRoster
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.session.SessionMetaCache
import com.m57.hermescontrol.data.session.sessionAttentionScopeKey
import com.m57.hermescontrol.data.ws.AgentsSource
import com.m57.hermescontrol.data.ws.BoardLiveWork
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.CronInboxBadgeStore
import com.m57.hermescontrol.data.ws.CronInboxSource
import com.m57.hermescontrol.data.ws.HermesSessionLiveStatusSource
import com.m57.hermescontrol.data.ws.SessionLiveStatusSource
import com.m57.hermescontrol.data.ws.WsAgentsSource
import com.m57.hermescontrol.data.ws.WsCronInboxSource
import com.m57.hermescontrol.data.ws.contract.InboxItem
import com.m57.hermescontrol.data.ws.isAgentsListUnsupported
import com.m57.hermescontrol.data.ws.isInboxMethodUnsupported
import com.m57.hermescontrol.ui.sessions.SessionActivityRanker
import com.m57.hermescontrol.ui.sessions.SessionLiveStatusReducer
import com.m57.hermescontrol.ui.sessions.SessionLiveTrackingState
import com.m57.hermescontrol.ui.sessions.activityEpochSeconds
import com.m57.hermescontrol.ui.sessions.bestTitle
import com.m57.hermescontrol.ui.sessions.loadCachedSessions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TriageTab {
    INBOX,
    AGENTS,
}

enum class InboxFilter {
    ALL,
    ACTION,
    CRON,
    FINISHED,
}

/** A session surfaced in the Unified Inbox because it is blocked on the user or recently finished. */
data class AttentionSessionItem(
    val sessionId: String,
    val title: String,
    val status: SessionLiveStatus,
    val source: String? = null,
    val lastActive: Double? = null,
    val liveWork: LiveWorkCounts? = null,
)

/** A live agent session shown in the Global Agents monitor (`/agents`). */
data class ActiveAgentItem(
    val sessionId: String,
    val title: String,
    val status: SessionLiveStatus,
    val source: String? = null,
    val subagents: Int = 0,
    val backgroundProcesses: Int = 0,
    val boardCards: Int = 0,
)

/** A background process owned by a profile session, surfaced in the Agents monitor. */
data class AgentProcessEntry(
    val ownerSessionId: String,
    val ownerTitle: String,
    val processId: String,
    val command: String,
    val status: String,
    val uptimeSeconds: Long,
)

data class InboxUiState(
    val activeTab: TriageTab = TriageTab.INBOX,
    val activeFilter: InboxFilter = InboxFilter.ALL,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val cronInboxSupported: Boolean = true,
    val cronItems: List<InboxItem> = emptyList(),
    val cronUnreadCount: Int = 0,
    val pendingReadIds: Set<String> = emptySet(),
    val attentionItems: List<AttentionSessionItem> = emptyList(),
    val agentsSupported: Boolean = true,
    val agentsLoading: Boolean = false,
    val agentsErrorMessage: String? = null,
    val backgroundProcesses: List<AgentProcessEntry> = emptyList(),
    val activeAgents: List<ActiveAgentItem> = emptyList(),
    val feedbackMessage: String? = null,
) {
    val actionItems: List<AttentionSessionItem>
        get() = attentionItems.filter { it.status.isWaiting }

    val finishedItems: List<AttentionSessionItem>
        get() = attentionItems.filter { it.status == SessionLiveStatus.DONE || it.status == SessionLiveStatus.FAILED }

    val totalInboxBadgeCount: Int
        get() = cronUnreadCount.coerceAtLeast(0) + attentionItems.size

    val agentsTotalCount: Int
        get() = activeAgents.size + backgroundProcesses.size
}

class InboxViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(InboxUiState())
    val uiState: StateFlow<InboxUiState> = _uiState.asStateFlow()

    @VisibleForTesting
    internal var cronInboxSource: CronInboxSource = WsCronInboxSource

    @VisibleForTesting
    internal var agentsSource: AgentsSource = WsAgentsSource

    @VisibleForTesting
    internal var liveStatusSource: SessionLiveStatusSource = HermesSessionLiveStatusSource()

    @VisibleForTesting
    internal var scopeProvider: () -> DataScope? = { AuthManager.currentDataScope() }

    @VisibleForTesting
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    /** Titles for conversations the live snapshot does not carry (one waiting on its board cards is not live). */
    @VisibleForTesting
    internal var cachedSessionsProvider: (DataScope) -> List<SessionInfo> = ::loadCachedSessions

    @VisibleForTesting
    internal var attentionMarksProvider: (String?) -> Map<String, SessionLiveStatus> = {
        SessionAttentionStore.marksFor(it)
    }

    @VisibleForTesting
    internal var clearAttentionMark: (String, String) -> Unit = { scopeKey, sessionId ->
        SessionAttentionStore.clear(scopeKey, sessionId)
    }

    private var refreshJob: Job? = null
    private var loadGeneration: Long = 0L
    private var liveTracking = SessionLiveTrackingState()
    private var sessionMetaByStoredId: Map<String, ActiveSessionItem> = emptyMap()
    private var rosterWorkByStoredId: Map<String, LiveWorkCounts> = emptyMap()

    /** Open Kanban cards per stored id (#2184), kept apart from the roster so its fallbacks still see the raw roster. */
    private var boardWorkByStoredId: Map<String, LiveWorkCounts> = emptyMap()

    /** History titles and timestamps by stored id, read on [ioDispatcher] at refresh. */
    private var cachedTitlesByStoredId: Map<String, String> = emptyMap()
    private var cachedLastActiveByStoredId: Map<String, Double> = emptyMap()
    private var liveObserversStarted = false

    fun startObserving() {
        if (liveObserversStarted) return
        liveObserversStarted = true

        viewModelScope.launch {
            ChangeEventHub.events
                .filter { it.type == ChangeEvents.CRON || it.type == ChangeEvents.SESSIONS }
                .collect {
                    if (scopeProvider() != null) {
                        refresh(silent = true)
                    }
                }
        }

        viewModelScope.launch {
            SessionAttentionStore.marks.collect {
                rebuildDerivedLists()
            }
        }

        viewModelScope.launch {
            SessionMetaCache.entries.collect {
                rebuildDerivedLists()
            }
        }

        viewModelScope.launch {
            liveStatusSource.events.collect { event ->
                val updated = SessionLiveStatusReducer.applyWsEvent(liveTracking, event)
                if (updated != liveTracking) {
                    liveTracking = updated
                    rebuildDerivedLists()
                }
            }
        }

        viewModelScope.launch {
            liveStatusSource.connectionStatus.collect { status ->
                if (status == ConnectionStatus.CONNECTED && scopeProvider() != null) {
                    refresh(silent = true)
                }
            }
        }
    }

    fun selectTab(tab: TriageTab) {
        if (_uiState.value.activeTab == tab) return
        _uiState.update { it.copy(activeTab = tab) }
        refresh(silent = true)
    }

    fun selectFilter(filter: InboxFilter) {
        _uiState.update { it.copy(activeFilter = filter) }
    }

    fun clearScopeOwnedState() {
        loadGeneration++
        refreshJob?.cancel()
        liveTracking = SessionLiveTrackingState()
        sessionMetaByStoredId = emptyMap()
        rosterWorkByStoredId = emptyMap()
        boardWorkByStoredId = emptyMap()
        cachedTitlesByStoredId = emptyMap()
        cachedLastActiveByStoredId = emptyMap()
        _uiState.update {
            InboxUiState(
                activeTab = it.activeTab,
                activeFilter = it.activeFilter,
            )
        }
    }

    fun refresh(silent: Boolean = false) {
        val requestScope = scopeProvider()
        if (requestScope == null) {
            clearScopeOwnedState()
            return
        }
        val generation = ++loadGeneration
        refreshJob?.cancel()
        val hasExisting =
            _uiState.value.cronItems.isNotEmpty() ||
                _uiState.value.attentionItems.isNotEmpty() ||
                _uiState.value.activeAgents.isNotEmpty() ||
                _uiState.value.backgroundProcesses.isNotEmpty()
        if (!silent) {
            _uiState.update {
                it.copy(
                    isLoading = !hasExisting,
                    isRefreshing = hasExisting,
                    agentsLoading = !hasExisting,
                    errorMessage = null,
                    agentsErrorMessage = null,
                )
            }
        }

        val profile = requestScope.activeProfileId.takeIf { it.isNotBlank() }

        refreshJob =
            viewModelScope.launch {
                try {
                    val outcome =
                        withContext(ioDispatcher) {
                            coroutineScope {
                                val cronDeferred =
                                    async {
                                        runCatching { cronInboxSource.list(profile = profile) }
                                    }
                                val activeDeferred =
                                    async {
                                        runCatching { liveStatusSource.fetchActiveSessionsSnapshot() }
                                    }
                                val rosterDeferred =
                                    async {
                                        runCatching { liveStatusSource.fetchLiveWorkRoster() }
                                    }
                                val boardDeferred =
                                    async {
                                        runCatching { liveStatusSource.fetchBoardWork() }
                                    }
                                val snapshot = activeDeferred.await().getOrNull()
                                val roster = rosterDeferred.await().getOrDefault(LiveWorkRoster.Unavailable)
                                val processTargets =
                                    when (roster) {
                                        is LiveWorkRoster.Counts -> {
                                            roster.bySessionId
                                                .filterValues { it.background > 0 }
                                                .keys
                                                .toList()
                                        }

                                        LiveWorkRoster.Unsupported, LiveWorkRoster.Unavailable -> {
                                            snapshot
                                                ?.statusByStoredId
                                                ?.keys
                                                ?.take(MAX_PROCESS_POLL_SESSIONS)
                                                .orEmpty()
                                        }
                                    }
                                val processResults =
                                    processTargets
                                        .map { sid ->
                                            sid to async { runCatching { agentsSource.listProcesses(sid) } }
                                        }.map { (sid, deferred) -> sid to deferred.await() }
                                val cachedSessions = cachedSessionsProvider(requestScope)
                                RefreshOutcome(
                                    cron = cronDeferred.await(),
                                    processResults = processResults,
                                    snapshot = snapshot,
                                    roster = roster,
                                    board = boardDeferred.await().getOrNull(),
                                    cachedTitles =
                                        cachedSessions
                                            .mapNotNull { session -> session.bestTitle()?.let { session.id to it } }
                                            .toMap(),
                                    cachedLastActive =
                                        cachedSessions
                                            .mapNotNull { session ->
                                                session.activityEpochSeconds()?.let { session.id to it }
                                            }.toMap(),
                                )
                            }
                        }

                    if (generation != loadGeneration || scopeProvider() != requestScope) return@launch

                    outcome.snapshot?.let { snapshot ->
                        liveTracking = SessionLiveStatusReducer.applySnapshot(liveTracking, snapshot)
                        sessionMetaByStoredId = snapshot.sessionsByStoredId
                    }
                    when (val roster = outcome.roster) {
                        is LiveWorkRoster.Counts -> rosterWorkByStoredId = roster.bySessionId
                        LiveWorkRoster.Unsupported -> rosterWorkByStoredId = emptyMap()
                        LiveWorkRoster.Unavailable -> Unit
                    }
                    outcome.board?.let { boardWorkByStoredId = it }
                    cachedTitlesByStoredId = outcome.cachedTitles
                    cachedLastActiveByStoredId = outcome.cachedLastActive

                    val cronResult = outcome.cron
                    val cronSupported: Boolean
                    val cronItems: List<InboxItem>
                    val cronUnread: Int
                    val cronError: String?
                    if (cronResult.isSuccess) {
                        val res = cronResult.getOrThrow()
                        cronSupported = true
                        cronItems = res.items
                        cronUnread = res.unreadCount.coerceAtLeast(0)
                        cronError = null
                        CronInboxBadgeStore.publish(requestScope, supported = true, unreadCount = cronUnread)
                    } else {
                        val err = cronResult.exceptionOrNull()!!
                        if (err is CancellationException) throw err
                        if (isInboxMethodUnsupported(err)) {
                            cronSupported = false
                            cronItems = emptyList()
                            cronUnread = 0
                            cronError = null
                            CronInboxBadgeStore.publish(requestScope, supported = false, unreadCount = 0)
                        } else {
                            cronSupported = _uiState.value.cronInboxSupported
                            cronItems = _uiState.value.cronItems
                            cronUnread = _uiState.value.cronUnreadCount
                            cronError =
                                err.message ?: getApplication<Application>().getString(R.string.inbox_load_failed)
                        }
                    }

                    val processErrors =
                        outcome.processResults.mapNotNull { (_, result) -> result.exceptionOrNull() }
                    processErrors.firstOrNull { it is CancellationException }?.let { throw it }
                    val allUnsupported =
                        outcome.processResults.isNotEmpty() &&
                            processErrors.size == outcome.processResults.size &&
                            processErrors.all(::isAgentsListUnsupported)
                    val allFailed =
                        outcome.processResults.isNotEmpty() &&
                            processErrors.size == outcome.processResults.size &&
                            !allUnsupported

                    val agentsSupported =
                        when {
                            allUnsupported -> false
                            outcome.processResults.any { (_, r) -> r.isSuccess } -> true
                            else -> _uiState.value.agentsSupported
                        }
                    val processes: List<AgentProcessEntry> =
                        if (allFailed) {
                            _uiState.value.backgroundProcesses
                        } else {
                            outcome.processResults
                                .flatMap { (ownerSid, result) ->
                                    val ownerTitle =
                                        sessionMetaByStoredId[ownerSid]
                                            ?.title
                                            ?.takeIf { it.isNotBlank() }
                                            ?: ownerSid
                                    result.getOrDefault(emptyList()).map { proc ->
                                        AgentProcessEntry(
                                            ownerSessionId = ownerSid,
                                            ownerTitle = ownerTitle,
                                            processId = proc.sessionId,
                                            command = proc.command?.takeIf { it.isNotBlank() } ?: proc.title,
                                            status = proc.status?.takeIf { it.isNotBlank() } ?: "running",
                                            uptimeSeconds = (proc.uptimeSeconds ?: 0).toLong(),
                                        )
                                    }
                                }.sortedWith(
                                    compareBy<AgentProcessEntry> { it.status.lowercase() != "running" }
                                        .thenByDescending { it.uptimeSeconds }
                                        .thenBy { it.processId },
                                )
                        }
                    val agentsError: String? =
                        if (allFailed) {
                            processErrors.firstOrNull()?.message
                                ?: getApplication<Application>().getString(R.string.inbox_agents_load_failed)
                        } else {
                            null
                        }

                    val derived = computeDerivedLists(requestScope)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = cronError,
                            cronInboxSupported = cronSupported,
                            cronItems = cronItems,
                            cronUnreadCount = cronUnread,
                            attentionItems = derived.attentionItems,
                            agentsSupported = agentsSupported,
                            agentsLoading = false,
                            agentsErrorMessage = agentsError,
                            backgroundProcesses = processes,
                            activeAgents = derived.activeAgents,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                }
            }
    }

    fun markCronItemRead(
        sessionId: String,
        read: Boolean = true,
    ) {
        val requestScope = scopeProvider() ?: return
        val current = _uiState.value
        val existing = current.cronItems.firstOrNull { it.sessionId == sessionId } ?: return
        if (existing.running) return
        val targetUnread = !read
        if (existing.unread == targetUnread) return
        if (sessionId in current.pendingReadIds) return

        val previousItems = current.cronItems
        val previousUnread = current.cronUnreadCount
        val optimisticItems =
            previousItems.map { item ->
                if (item.sessionId == sessionId) item.copy(unread = targetUnread) else item
            }
        val optimisticUnread = optimisticItems.count { it.unread }
        _uiState.update {
            it.copy(
                cronItems = optimisticItems,
                cronUnreadCount = optimisticUnread,
                pendingReadIds = it.pendingReadIds + sessionId,
            )
        }
        CronInboxBadgeStore.publish(requestScope, supported = true, unreadCount = optimisticUnread)

        val profile = requestScope.activeProfileId.takeIf { it.isNotBlank() }
        val generation = loadGeneration
        viewModelScope.launch {
            try {
                val result =
                    withContext(ioDispatcher) {
                        cronInboxSource.markRead(
                            profile = profile,
                            sessionId = sessionId,
                            read = read,
                        )
                    }
                if (generation != loadGeneration || scopeProvider() != requestScope) return@launch
                val authoritativeUnread = result.unread
                var adjustedCount = 0
                _uiState.update { state ->
                    val reconciled =
                        state.cronItems.map { item ->
                            if (item.sessionId == sessionId) item.copy(unread = authoritativeUnread) else item
                        }
                    adjustedCount = reconciled.count { it.unread }
                    state.copy(
                        cronItems = reconciled,
                        cronUnreadCount = adjustedCount,
                        pendingReadIds = state.pendingReadIds - sessionId,
                    )
                }
                CronInboxBadgeStore.publish(requestScope, supported = true, unreadCount = adjustedCount)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != loadGeneration || scopeProvider() != requestScope) return@launch
                _uiState.update { state ->
                    state.copy(
                        cronItems = previousItems,
                        cronUnreadCount = previousUnread,
                        pendingReadIds = state.pendingReadIds - sessionId,
                        feedbackMessage =
                            getApplication<Application>().getString(
                                R.string.cron_inbox_read_update_failed,
                                e.message ?: "",
                            ),
                    )
                }
                CronInboxBadgeStore.publish(requestScope, supported = true, unreadCount = previousUnread)
            }
        }
    }

    fun dismissAttention(sessionId: String) {
        val scopeKey = sessionAttentionScopeKey(scopeProvider()) ?: return
        clearAttentionMark(scopeKey, sessionId)
        rebuildDerivedLists()
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    private fun rebuildDerivedLists() {
        val scope = scopeProvider() ?: return
        val derived = computeDerivedLists(scope)
        _uiState.update {
            it.copy(
                attentionItems = derived.attentionItems,
                activeAgents = derived.activeAgents,
            )
        }
    }

    private fun computeDerivedLists(scope: DataScope): DerivedLists {
        val liveStatuses = liveTracking.liveStatuses
        val liveWorkByStoredId = BoardLiveWork.merge(rosterWorkByStoredId, boardWorkByStoredId)
        val scopeKey = sessionAttentionScopeKey(scope)
        val attentionMarks = attentionMarksProvider(scopeKey)
        val resolvedMeta = scopeKey?.let { SessionMetaCache.forScope(it) }.orEmpty()
        val cachedTitles = resolvedMeta.mapValues { it.value.title } + cachedTitlesByStoredId
        val cachedLastActive =
            resolvedMeta
                .mapNotNull { (id, meta) -> meta.lastActive?.takeIf { it > 0.0 }?.let { id to it } }
                .toMap() + cachedLastActiveByStoredId
        return DerivedLists(
            attentionItems =
                buildAttentionItems(
                    liveStatuses = liveStatuses,
                    attentionMarks = attentionMarks,
                    liveWorkByStoredId = liveWorkByStoredId,
                    cachedTitles = cachedTitles,
                    cachedLastActive = cachedLastActive,
                ),
            activeAgents =
                buildActiveAgents(
                    liveStatuses = liveStatuses,
                    liveWorkByStoredId = liveWorkByStoredId,
                    cachedTitles = cachedTitles,
                ),
        )
    }

    private fun buildAttentionItems(
        liveStatuses: Map<String, SessionLiveStatus>,
        attentionMarks: Map<String, SessionLiveStatus>,
        liveWorkByStoredId: Map<String, LiveWorkCounts>,
        cachedTitles: Map<String, String>,
        cachedLastActive: Map<String, Double>,
    ): List<AttentionSessionItem> {
        val ranked =
            SessionActivityRanker.rank(
                liveStatuses = liveStatuses,
                attentionMarks = attentionMarks,
                meta = sessionMetaByStoredId,
                cachedTitles = cachedTitles,
                cachedLastActive = cachedLastActive,
            )

        // Live waiting sessions first, then unseen finished/failed marks (live status always wins).
        val rankedAttention =
            ranked
                // Same rule as the History row: a card waiting on the user reads "Needs input" even while the
                // conversation runs, and a conversation with open board cards has not finished yet.
                .mapNotNull { item ->
                    val shown =
                        BoardLiveWork
                            .statusShownWith(item.status, liveWorkByStoredId[item.sessionId])
                            ?.takeIf { it != SessionLiveStatus.WORKING }
                            ?: return@mapNotNull null
                    AttentionSessionItem(
                        sessionId = item.sessionId,
                        title = item.title ?: item.sessionId,
                        status = shown,
                        source = item.source,
                        lastActive = item.lastActive,
                        liveWork = liveWorkByStoredId[item.sessionId],
                    )
                }

        // Idle conversations whose Kanban card waits on the user (#2229): neither live nor marked finished,
        // so SessionActivityRanker does not include them. Apply the same profile guard as Agents.
        val listedAttentionIds = rankedAttention.mapTo(HashSet()) { it.sessionId }
        val boardWaitingAttention =
            liveWorkByStoredId.entries.mapNotNull { (storedId, work) ->
                if (work.boardNeedsInput <= 0 || storedId in listedAttentionIds) return@mapNotNull null
                val meta = sessionMetaByStoredId[storedId]
                val title = meta?.title?.trim()?.takeIf { it.isNotEmpty() } ?: cachedTitles[storedId]
                if (meta == null && title == null && work.boardOnly) return@mapNotNull null
                AttentionSessionItem(
                    sessionId = storedId,
                    title = title ?: storedId,
                    status = SessionLiveStatus.WAITING,
                    source = meta?.source,
                    lastActive = meta?.lastActive?.takeIf { it > 0.0 } ?: cachedLastActive[storedId],
                    liveWork = work,
                )
            }

        return (rankedAttention + boardWaitingAttention).sortedWith(
            compareBy<AttentionSessionItem> { SessionActivityRanker.statusPriority(it.status) }
                .thenByDescending { it.lastActive ?: 0.0 }
                .thenBy { it.sessionId },
        )
    }

    private fun buildActiveAgents(
        liveStatuses: Map<String, SessionLiveStatus>,
        liveWorkByStoredId: Map<String, LiveWorkCounts>,
        cachedTitles: Map<String, String>,
    ): List<ActiveAgentItem> {
        // 3. Global active agents: every live WORKING/WAITING session + any session with something running or
        // waiting on the user. Open cards that only wait their turn (triage, todo, scheduled, ready) are not live work.
        val activeSessionIds = (liveStatuses.keys + liveWorkByStoredId.keys).distinct()
        return activeSessionIds
            .mapNotNull { storedId ->
                val status = liveStatuses[storedId]
                val work = liveWorkByStoredId[storedId]
                val hasWork = work?.isLive == true
                if (status == null && !hasWork) return@mapNotNull null
                val meta = sessionMetaByStoredId[storedId]
                val title = meta?.title?.takeIf { it.isNotBlank() } ?: cachedTitles[storedId]
                // The board is gateway-wide: list a board-only conversation only when this profile knows it.
                if (status == null && title == null && work?.boardOnly == true) return@mapNotNull null
                ActiveAgentItem(
                    sessionId = storedId,
                    title = title ?: storedId,
                    status = BoardLiveWork.withBoardNeedsInput(status, work) ?: SessionLiveStatus.WORKING,
                    source = meta?.source,
                    subagents = work?.subagents ?: 0,
                    backgroundProcesses = work?.background ?: 0,
                    boardCards = work?.boardCards ?: 0,
                )
            }.sortedWith(
                compareBy<ActiveAgentItem> {
                    when {
                        it.status.isWaiting -> 0
                        it.status == SessionLiveStatus.WORKING -> 1
                        else -> 2
                    }
                }.thenByDescending { it.subagents + it.backgroundProcesses + it.boardCards }
                    .thenBy { it.title },
            )
    }

    private data class DerivedLists(
        val attentionItems: List<AttentionSessionItem>,
        val activeAgents: List<ActiveAgentItem>,
    )

    private data class RefreshOutcome(
        val cron: Result<com.m57.hermescontrol.data.ws.contract.InboxListResult>,
        val processResults: List<Pair<String, Result<List<com.m57.hermescontrol.data.model.ProcessInfo>>>>,
        val snapshot: com.m57.hermescontrol.data.model.LiveSessionSnapshot?,
        val roster: LiveWorkRoster,
        /** Null when the board read failed: the last board counts stay, as the last roster does on Unavailable. */
        val board: Map<String, LiveWorkCounts>?,
        val cachedTitles: Map<String, String>,
        val cachedLastActive: Map<String, Double>,
    )

    private companion object {
        const val MAX_PROCESS_POLL_SESSIONS = 10
    }
}
