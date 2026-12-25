package com.m57.hermescontrol.ui.sessions

import android.app.Application
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.SessionListCacheStore
import com.m57.hermescontrol.data.model.ActiveSessionItem
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.session.SessionReadMarker
import com.m57.hermescontrol.data.session.sessionAttentionScopeKey
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesSessionLiveStatusSource
import com.m57.hermescontrol.data.ws.SessionLiveStatusSource
import com.m57.hermescontrol.data.ws.WsEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SessionActivityUiState(
    val items: List<SessionActivityItem> = emptyList(),
    val isRefreshing: Boolean = false,
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
) {
    val unreadFinishedCount: Int
        get() = items.count { it.status == SessionLiveStatus.DONE || it.status == SessionLiveStatus.FAILED }

    /**
     * Items that should drive the Chat top-bar bell badge: excludes the session already open in
     * Chat so watching your own streaming turn does not create badge noise.
     */
    fun badgeItemsExcluding(currentSessionId: String?): List<SessionActivityItem> =
        if (currentSessionId.isNullOrBlank()) {
            items
        } else {
            items.filter { it.sessionId != currentSessionId }
        }
}

/**
 * Owns live and unseen-finished session activity for the Chat top-bar activity bell and sheet
 * (issue #2142).
 *
 * No periodic polling: fetches `session.active_list` once on connect, profile switch, or manual
 * sheet open/refresh, and stays current via WebSocket events and [SessionAttentionStore].
 */
class SessionActivityViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(SessionActivityUiState())
    val uiState: StateFlow<SessionActivityUiState> = _uiState.asStateFlow()

    @VisibleForTesting
    internal var liveStatusSource: SessionLiveStatusSource = HermesSessionLiveStatusSource()

    @VisibleForTesting
    internal var dataScopeFlow: StateFlow<DataScope?> = AuthManager.dataScopeFlow

    @VisibleForTesting
    internal var attentionMarksFlow: StateFlow<Map<String, Map<String, SessionLiveStatus>>> =
        SessionAttentionStore.marks

    @VisibleForTesting
    internal var attentionMarksProvider: (String?) -> Map<String, SessionLiveStatus> = { scopeKey ->
        scopeKey?.let { attentionMarksFlow.value[it] }.orEmpty()
    }

    @VisibleForTesting
    internal var clearAttentionMark: (String, String) -> Unit = { scopeKey, sessionId ->
        SessionAttentionStore.clear(scopeKey, sessionId)
    }

    @VisibleForTesting
    internal var markSessionReadRemote: (String) -> Unit = { sessionId ->
        SessionReadMarker.shared.markRead(sessionId)
    }

    @VisibleForTesting
    internal var cachedSessionsProvider: (DataScope) -> List<SessionInfo> = ::loadCachedSessions

    @VisibleForTesting
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    private var observingStarted = false
    private var refreshJob: Job? = null
    private var loadGeneration: Long = 0L
    private var observedScope: DataScope? = null
    private var hasObservedScope = false
    private var liveTracking = SessionLiveTrackingState()
    private var sessionMetaByStoredId: Map<String, ActiveSessionItem> = emptyMap()
    private var pushedTitlesByStoredId: Map<String, String> = emptyMap()

    fun startObserving() {
        if (observingStarted) return
        observingStarted = true
        _uiState.update { it.copy(connectionStatus = liveStatusSource.connectionStatus.value) }

        viewModelScope.launch {
            dataScopeFlow.collect { scope ->
                val changed = !hasObservedScope || scope != observedScope
                hasObservedScope = true
                observedScope = scope
                if (changed) {
                    resetScopeOwnedLiveState()
                    rebuildItems(scope)
                    if (scope != null && liveStatusSource.connectionStatus.value == ConnectionStatus.CONNECTED) {
                        refresh()
                    }
                }
            }
        }

        viewModelScope.launch {
            attentionMarksFlow.collect {
                rebuildItems(dataScopeFlow.value)
            }
        }

        viewModelScope.launch {
            liveStatusSource.events.collect { event ->
                var changed = false
                if (event is WsEvent.SessionTitle) {
                    val trimmed = event.title.trim()
                    if (trimmed.isNotEmpty()) {
                        pushedTitlesByStoredId = pushedTitlesByStoredId + (event.storedSessionId to trimmed)
                        sessionMetaByStoredId[event.storedSessionId]?.let { existing ->
                            sessionMetaByStoredId =
                                sessionMetaByStoredId + (event.storedSessionId to existing.copy(title = trimmed))
                        }
                        changed = true
                    }
                }
                val updated = SessionLiveStatusReducer.applyWsEvent(liveTracking, event)
                if (updated != liveTracking) {
                    liveTracking = updated
                    changed = true
                }
                if (changed) {
                    rebuildItems(dataScopeFlow.value)
                }
            }
        }

        viewModelScope.launch {
            liveStatusSource.connectionStatus.collect { status ->
                _uiState.update { it.copy(connectionStatus = status) }
                if (status != ConnectionStatus.CONNECTED) {
                    resetScopeOwnedLiveState()
                    rebuildItems(dataScopeFlow.value)
                } else if (dataScopeFlow.value != null) {
                    refresh()
                }
            }
        }
    }

    fun refresh() {
        val requestScope = dataScopeFlow.value ?: return
        if (liveStatusSource.connectionStatus.value != ConnectionStatus.CONNECTED) {
            rebuildItems(requestScope)
            return
        }
        val generation = ++loadGeneration
        refreshJob?.cancel()
        _uiState.update { it.copy(isRefreshing = true) }
        refreshJob =
            viewModelScope.launch {
                val snapshot =
                    try {
                        withContext(ioDispatcher) {
                            liveStatusSource.fetchActiveSessionsSnapshot()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                if (generation != loadGeneration || dataScopeFlow.value != requestScope) return@launch
                if (snapshot != null) {
                    liveTracking = SessionLiveStatusReducer.applySnapshot(liveTracking, snapshot)
                    sessionMetaByStoredId =
                        snapshot.sessionsByStoredId.mapValues { (id, item) ->
                            val pushed = pushedTitlesByStoredId[id]
                            if (item.title.isNullOrBlank() && pushed != null) item.copy(title = pushed) else item
                        }
                    rebuildItems(requestScope)
                }
                _uiState.update { it.copy(isRefreshing = false) }
            }
    }

    /** Clears an unread Done/Failed mark locally and syncs the shared read watermark. */
    fun markRead(sessionId: String) {
        val scope = dataScopeFlow.value ?: return
        val scopeKey = sessionAttentionScopeKey(scope) ?: return
        clearAttentionMark(scopeKey, sessionId)
        markSessionReadRemote(sessionId)
        rebuildItems(scope)
    }

    /** Marks every unread Done/Failed session in the current scope as read. Live sessions stay untouched. */
    fun markAllRead() {
        val scope = dataScopeFlow.value ?: return
        val scopeKey = sessionAttentionScopeKey(scope) ?: return
        val unreadIds =
            _uiState.value.items
                .filter { it.status == SessionLiveStatus.DONE || it.status == SessionLiveStatus.FAILED }
                .map { it.sessionId }
        if (unreadIds.isEmpty()) return
        unreadIds.forEach { sessionId ->
            clearAttentionMark(scopeKey, sessionId)
            markSessionReadRemote(sessionId)
        }
        rebuildItems(scope)
    }

    private fun resetScopeOwnedLiveState() {
        refreshJob?.cancel()
        refreshJob = null
        loadGeneration++
        liveTracking = SessionLiveStatusReducer.clear()
        sessionMetaByStoredId = emptyMap()
        pushedTitlesByStoredId = emptyMap()
        _uiState.update { it.copy(isRefreshing = false) }
    }

    private fun rebuildItems(scope: DataScope?) {
        if (scope == null) {
            _uiState.update { it.copy(items = emptyList()) }
            return
        }
        val liveStatuses = liveTracking.liveStatuses
        val attentionMarks = attentionMarksProvider(sessionAttentionScopeKey(scope))
        val allIds = liveStatuses.keys + attentionMarks.keys
        if (allIds.isEmpty()) {
            _uiState.update { it.copy(items = emptyList()) }
            return
        }

        val needsCacheLookup =
            allIds.any { id ->
                val meta = sessionMetaByStoredId[id]
                (meta?.title.isNullOrBlank() && pushedTitlesByStoredId[id].isNullOrBlank()) ||
                    (meta?.lastActive ?: 0.0) <= 0.0
            }

        val cachedTitles = mutableMapOf<String, String>()
        val cachedLastActive = mutableMapOf<String, Double>()
        if (needsCacheLookup) {
            for (session in cachedSessionsProvider(scope)) {
                val bestTitle =
                    session.title?.trim()?.takeIf { it.isNotEmpty() }
                        ?: session.display_name?.trim()?.takeIf { it.isNotEmpty() }
                        ?: session.preview
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.take(80)
                if (bestTitle != null && session.id !in cachedTitles) {
                    cachedTitles[session.id] = bestTitle
                }
                val ts = session.activityEpochSeconds()
                if (ts != null && session.id !in cachedLastActive) {
                    cachedLastActive[session.id] = ts
                }
            }
        }
        for ((id, title) in pushedTitlesByStoredId) {
            cachedTitles[id] = title
        }

        val ranked =
            SessionActivityRanker.rank(
                liveStatuses = liveStatuses,
                attentionMarks = attentionMarks,
                meta = sessionMetaByStoredId,
                cachedTitles = cachedTitles,
                cachedLastActive = cachedLastActive,
            )
        _uiState.update { it.copy(items = ranked) }
    }

    private fun loadCachedSessions(scope: DataScope): List<SessionInfo> =
        HistorySection.entries.flatMap { section ->
            SessionListCacheStore
                .get(scope.persistentKey(sessionListCacheKey(section, showArchived = false)))
                ?.sessions
                .orEmpty()
        }
}
