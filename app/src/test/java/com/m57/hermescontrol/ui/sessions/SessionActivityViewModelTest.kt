package com.m57.hermescontrol.ui.sessions

import android.app.Application
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ActiveSessionItem
import com.m57.hermescontrol.data.model.LiveSessionSnapshot
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.data.session.SessionMeta
import com.m57.hermescontrol.data.session.SessionMetaCache
import com.m57.hermescontrol.data.session.sessionAttentionScopeKey
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.SessionLiveStatusSource
import com.m57.hermescontrol.data.ws.WsEvent
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionActivityViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val mockApp = mockk<Application>(relaxed = true)

    private val workScope =
        DataScope(
            connectionProfileId = "conn-1",
            baseUrl = "https://gw.example",
            activeProfileId = "work",
        )
    private val personalScope =
        DataScope(
            connectionProfileId = "conn-1",
            baseUrl = "https://gw.example",
            activeProfileId = "personal",
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        SessionMetaCache.resetForTesting()
    }

    @After
    fun tearDown() {
        SessionMetaCache.resetForTesting()
        Dispatchers.resetMain()
    }

    private class FakeLiveStatusSource(
        var snapshotProvider: suspend () -> LiveSessionSnapshot? = { LiveSessionSnapshot() },
        initialStatus: ConnectionStatus = ConnectionStatus.CONNECTED,
    ) : SessionLiveStatusSource {
        val eventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)
        val statusFlow = MutableStateFlow(initialStatus)
        var fetchCount = 0

        override val events: Flow<WsEvent> = eventsFlow
        override val connectionStatus: StateFlow<ConnectionStatus> = statusFlow

        override suspend fun fetchActiveSessionsSnapshot(): LiveSessionSnapshot? {
            fetchCount++
            return snapshotProvider()
        }
    }

    private fun createVm(
        liveSource: FakeLiveStatusSource = FakeLiveStatusSource(),
        scopeFlow: MutableStateFlow<DataScope?> = MutableStateFlow(workScope),
        marksFlow: MutableStateFlow<Map<String, Map<String, SessionLiveStatus>>> = MutableStateFlow(emptyMap()),
        cachedSessions: (DataScope) -> List<SessionInfo> = { emptyList() },
        onRemoteMarkRead: (String) -> Unit = {},
        metaFetcher: suspend (DataScope, String) -> SessionMeta? = { _, _ -> null },
    ): SessionActivityViewModel =
        SessionActivityViewModel(mockApp).apply {
            ioDispatcher = testDispatcher
            liveStatusSource = liveSource
            dataScopeFlow = scopeFlow
            attentionMarksFlow = marksFlow
            clearAttentionMark = { scopeKey, sessionId ->
                val current = marksFlow.value[scopeKey].orEmpty() - sessionId
                marksFlow.value =
                    if (current.isEmpty()) {
                        marksFlow.value - scopeKey
                    } else {
                        marksFlow.value + (scopeKey to current)
                    }
            }
            markSessionReadRemote = onRemoteMarkRead
            cachedSessionsProvider = cachedSessions
            sessionMetaFetcher = metaFetcher
        }

    private fun settle() {
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `profile switch clears stale items and drops in-flight refresh from previous scope`() {
        val workDeferred = CompletableDeferred<LiveSessionSnapshot?>()
        val scopeFlow = MutableStateFlow<DataScope?>(workScope)
        val workKey = requireNotNull(sessionAttentionScopeKey(workScope))
        val personalKey = requireNotNull(sessionAttentionScopeKey(personalScope))
        val marksFlow =
            MutableStateFlow(
                mapOf(
                    workKey to mapOf("work-done" to SessionLiveStatus.DONE),
                    personalKey to mapOf("personal-fail" to SessionLiveStatus.FAILED),
                ),
            )
        var calls = 0
        val liveSource =
            FakeLiveStatusSource(
                snapshotProvider = {
                    calls++
                    if (calls == 1) {
                        workDeferred.await()
                    } else {
                        LiveSessionSnapshot(
                            statusByStoredId = mapOf("personal-run" to SessionLiveStatus.WORKING),
                            storedIdByRuntimeId = mapOf("rt-p" to "personal-run"),
                            sessionsByStoredId =
                                mapOf(
                                    "personal-run" to
                                        ActiveSessionItem(
                                            id = "rt-p",
                                            sessionKey = "personal-run",
                                            status = "working",
                                            title = "Personal build",
                                        ),
                                ),
                        )
                    }
                },
            )

        val vm = createVm(liveSource = liveSource, scopeFlow = scopeFlow, marksFlow = marksFlow)
        vm.startObserving()
        testDispatcher.scheduler.runCurrent()

        scopeFlow.value = personalScope
        settle()

        workDeferred.complete(
            LiveSessionSnapshot(
                statusByStoredId = mapOf("work-run" to SessionLiveStatus.WORKING),
                storedIdByRuntimeId = mapOf("rt-w" to "work-run"),
                sessionsByStoredId =
                    mapOf(
                        "work-run" to
                            ActiveSessionItem(
                                id = "rt-w",
                                sessionKey = "work-run",
                                status = "working",
                                title = "Stale work run",
                            ),
                    ),
            ),
        )
        settle()

        assertEquals(
            listOf("personal-run" to SessionLiveStatus.WORKING, "personal-fail" to SessionLiveStatus.FAILED),
            vm.uiState.value.items
                .map { it.sessionId to it.status },
        )
        assertFalse(vm.uiState.value.isRefreshing)
    }

    @Test
    fun `disconnect clears live statuses while keeping unread marks and reconnect refetches`() {
        val workKey = requireNotNull(sessionAttentionScopeKey(workScope))
        val marksFlow = MutableStateFlow(mapOf(workKey to mapOf("sess-done" to SessionLiveStatus.DONE)))
        val liveSnapshot =
            LiveSessionSnapshot(
                statusByStoredId = mapOf("sess-run" to SessionLiveStatus.WORKING),
                storedIdByRuntimeId = mapOf("rt-1" to "sess-run"),
                sessionsByStoredId =
                    mapOf(
                        "sess-run" to
                            ActiveSessionItem(
                                id = "rt-1",
                                sessionKey = "sess-run",
                                status = "working",
                                title = "Running job",
                            ),
                    ),
            )
        val liveSource = FakeLiveStatusSource(snapshotProvider = { liveSnapshot })

        val vm =
            createVm(
                liveSource = liveSource,
                marksFlow = marksFlow,
                cachedSessions = { listOf(SessionInfo(id = "sess-done", title = "Cached done title")) },
            )
        vm.startObserving()
        settle()

        assertEquals(
            listOf("sess-run", "sess-done"),
            vm.uiState.value.items
                .map { it.sessionId },
        )
        assertEquals(
            "Cached done title",
            vm.uiState.value.items
                .last()
                .title,
        )

        liveSource.statusFlow.value = ConnectionStatus.DISCONNECTED
        settle()
        assertEquals(ConnectionStatus.DISCONNECTED, vm.uiState.value.connectionStatus)
        assertEquals(
            listOf("sess-done"),
            vm.uiState.value.items
                .map { it.sessionId },
        )

        val fetchesBeforeReconnect = liveSource.fetchCount
        liveSource.statusFlow.value = ConnectionStatus.CONNECTED
        settle()

        assertTrue(liveSource.fetchCount > fetchesBeforeReconnect)
        assertEquals(
            listOf("sess-run", "sess-done"),
            vm.uiState.value.items
                .map { it.sessionId },
        )
    }

    @Test
    fun `markRead and markAllRead clear only finished marks and sync remote read marker`() {
        val workKey = requireNotNull(sessionAttentionScopeKey(workScope))
        val marksFlow =
            MutableStateFlow(
                mapOf(
                    workKey to
                        mapOf(
                            "sess-done" to SessionLiveStatus.DONE,
                            "sess-fail" to SessionLiveStatus.FAILED,
                        ),
                ),
            )
        val liveSource =
            FakeLiveStatusSource(
                snapshotProvider = {
                    LiveSessionSnapshot(
                        statusByStoredId = mapOf("sess-run" to SessionLiveStatus.WORKING),
                        storedIdByRuntimeId = mapOf("rt-1" to "sess-run"),
                        sessionsByStoredId =
                            mapOf(
                                "sess-run" to
                                    ActiveSessionItem(
                                        id = "rt-1",
                                        sessionKey = "sess-run",
                                        status = "working",
                                        title = "Active task",
                                    ),
                            ),
                    )
                },
            )
        val remoteReads = mutableListOf<String>()
        val vm =
            createVm(
                liveSource = liveSource,
                marksFlow = marksFlow,
                onRemoteMarkRead = { remoteReads += it },
            )
        vm.startObserving()
        settle()

        assertEquals(2, vm.uiState.value.unreadFinishedCount)

        // Badge excludes the session currently open in Chat.
        assertEquals(
            listOf("sess-fail", "sess-done"),
            vm.uiState.value
                .badgeItemsExcluding("sess-run")
                .map { it.sessionId },
        )

        vm.markRead("sess-fail")
        settle()
        assertEquals(listOf("sess-fail"), remoteReads)
        assertEquals(
            listOf("sess-run", "sess-done"),
            vm.uiState.value.items
                .map { it.sessionId },
        )

        vm.markAllRead()
        settle()
        assertEquals(listOf("sess-fail", "sess-done"), remoteReads)
        assertEquals(
            listOf("sess-run"),
            vm.uiState.value.items
                .map { it.sessionId },
        )
        assertEquals(0, vm.uiState.value.unreadFinishedCount)
    }

    @Test
    fun `finished mark without live or cached title fetches its title from the session API`() {
        val workKey = requireNotNull(sessionAttentionScopeKey(workScope))
        val marksFlow = MutableStateFlow(mapOf(workKey to mapOf("sess-old" to SessionLiveStatus.DONE)))
        val lookups = mutableListOf<String>()
        val vm =
            createVm(
                liveSource = FakeLiveStatusSource(snapshotProvider = { LiveSessionSnapshot() }),
                marksFlow = marksFlow,
                metaFetcher = { _, id ->
                    lookups += id
                    SessionMeta(title = "Inbox opruimen", lastActive = 1_700_000_000.0)
                },
            )
        vm.startObserving()
        settle()

        val item =
            vm.uiState.value.items
                .single()
        assertEquals("Inbox opruimen", item.title)
        assertEquals(
            1_700_000_000.0,
            item.lastActive ?: 0.0,
            0.0,
        )
        assertEquals(listOf("sess-old"), lookups)
    }

    @Test
    fun `failed title lookup is not retried on non-refresh rebuilds, only after refresh`() {
        val workKey = requireNotNull(sessionAttentionScopeKey(workScope))
        val marksFlow = MutableStateFlow(mapOf(workKey to mapOf("sess-gone" to SessionLiveStatus.DONE)))
        val liveSource = FakeLiveStatusSource(snapshotProvider = { LiveSessionSnapshot() })
        val lookups = mutableListOf<String>()
        val vm =
            createVm(
                liveSource = liveSource,
                marksFlow = marksFlow,
                metaFetcher = { _, id ->
                    lookups += id
                    null
                },
            )
        vm.startObserving()
        settle()
        assertEquals(listOf("sess-gone"), lookups)

        // Non-refresh rebuilds (WS events or another attention mark) do not retry failed lookups.
        liveSource.eventsFlow.tryEmit(WsEvent.SessionTitle(storedSessionId = "other", title = "Other"))
        marksFlow.value =
            mapOf(
                workKey to
                    mapOf(
                        "sess-gone" to SessionLiveStatus.DONE,
                        "sess-other" to SessionLiveStatus.DONE,
                    ),
            )
        settle()
        assertEquals(listOf("sess-gone", "sess-other"), lookups)

        // Explicit refresh clears the negative cache and retries unresolved marks once.
        vm.refresh()
        settle()
        assertEquals(listOf("sess-gone", "sess-other", "sess-gone", "sess-other"), lookups)
    }

    @Test
    fun `does not call session API while disconnected and fetches once connected`() {
        val workKey = requireNotNull(sessionAttentionScopeKey(workScope))
        val marksFlow = MutableStateFlow(mapOf(workKey to mapOf("sess-old" to SessionLiveStatus.DONE)))
        val liveSource =
            FakeLiveStatusSource(
                snapshotProvider = { LiveSessionSnapshot() },
                initialStatus = ConnectionStatus.DISCONNECTED,
            )
        val lookups = mutableListOf<String>()
        val vm =
            createVm(
                liveSource = liveSource,
                marksFlow = marksFlow,
                metaFetcher = { _, id ->
                    lookups += id
                    SessionMeta(title = "Back online", lastActive = 1_700_000_050.0)
                },
            )
        vm.startObserving()
        settle()
        assertEquals(emptyList<String>(), lookups)

        liveSource.statusFlow.value = ConnectionStatus.CONNECTED
        settle()
        assertEquals(listOf("sess-old"), lookups)
        assertEquals(
            "Back online",
            vm.uiState.value.items
                .single()
                .title,
        )
    }

    @Test
    fun `live SessionTitle rename overrides cached resolved meta from session API`() {
        val workKey = requireNotNull(sessionAttentionScopeKey(workScope))
        val marksFlow = MutableStateFlow(mapOf(workKey to mapOf("sess-old" to SessionLiveStatus.DONE)))
        val liveSource = FakeLiveStatusSource(snapshotProvider = { LiveSessionSnapshot() })
        val vm =
            createVm(
                liveSource = liveSource,
                marksFlow = marksFlow,
                metaFetcher = { _, _ ->
                    SessionMeta(title = "Initial title", lastActive = 1_700_000_000.0)
                },
            )
        vm.startObserving()
        settle()
        assertEquals(
            "Initial title",
            vm.uiState.value.items
                .single()
                .title,
        )

        liveSource.eventsFlow.tryEmit(WsEvent.SessionTitle(storedSessionId = "sess-old", title = "Renamed live"))
        settle()
        assertEquals(
            "Renamed live",
            vm.uiState.value.items
                .single()
                .title,
        )
    }

    @Test
    fun `live websocket events upgrade working session to waiting approval`() {
        val liveSource =
            FakeLiveStatusSource(
                snapshotProvider = {
                    LiveSessionSnapshot(
                        statusByStoredId = mapOf("sess-1" to SessionLiveStatus.WORKING),
                        storedIdByRuntimeId = mapOf("rt-1" to "sess-1"),
                        sessionsByStoredId =
                            mapOf(
                                "sess-1" to
                                    ActiveSessionItem(
                                        id = "rt-1",
                                        sessionKey = "sess-1",
                                        status = "working",
                                        title = "Deploy",
                                    ),
                            ),
                    )
                },
            )
        val vm = createVm(liveSource = liveSource)
        vm.startObserving()
        settle()

        liveSource.eventsFlow.tryEmit(
            WsEvent.ApprovalRequest(
                command = "rm -rf",
                description = "Delete directory",
                patternKeys = emptyList(),
                sessionId = "rt-1",
            ),
        )
        settle()

        assertEquals(
            SessionLiveStatus.WAITING_APPROVAL,
            vm.uiState.value.items
                .single()
                .status,
        )
    }
}
