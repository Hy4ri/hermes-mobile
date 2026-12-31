package com.m57.hermescontrol.ui.inbox

import android.app.Application
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ActiveSessionItem
import com.m57.hermescontrol.data.model.LiveSessionSnapshot
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.LiveWorkRoster
import com.m57.hermescontrol.data.model.ProcessInfo
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.session.SessionMeta
import com.m57.hermescontrol.data.session.SessionMetaCache
import com.m57.hermescontrol.data.session.sessionAttentionScopeKey
import com.m57.hermescontrol.data.ws.AgentsSource
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.CronInboxBadgeStore
import com.m57.hermescontrol.data.ws.CronInboxSource
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.SessionLiveStatusSource
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.contract.InboxItem
import com.m57.hermescontrol.data.ws.contract.InboxListResult
import com.m57.hermescontrol.data.ws.contract.InboxReadResult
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InboxViewModelTest {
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

    private val finishedUnread =
        InboxItem(
            sessionId = "cron-1",
            jobId = "job-1",
            jobName = "Morning brief",
            deliveredAt = 1_760_000_000.0,
            preview = "All systems green.",
            unread = true,
            running = false,
        )

    private val runningUnread =
        InboxItem(
            sessionId = "cron-2",
            jobId = "job-2",
            jobName = "Nightly backup",
            deliveredAt = 1_760_000_120.0,
            preview = "",
            unread = true,
            running = true,
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        CronInboxBadgeStore.clear(null)
        SessionMetaCache.resetForTesting()
    }

    @After
    fun tearDown() {
        SessionMetaCache.resetForTesting()
        CronInboxBadgeStore.clear(null)
        Dispatchers.resetMain()
    }

    private class FakeLiveStatusSource(
        var snapshot: LiveSessionSnapshot? = LiveSessionSnapshot(),
        var roster: LiveWorkRoster = LiveWorkRoster.Counts(emptyMap()),
        var board: Map<String, LiveWorkCounts>? = emptyMap(),
    ) : SessionLiveStatusSource {
        override val events: Flow<WsEvent> = MutableSharedFlow()
        override val connectionStatus: StateFlow<ConnectionStatus> = MutableStateFlow(ConnectionStatus.CONNECTED)

        override suspend fun fetchActiveSessionsSnapshot(): LiveSessionSnapshot? = snapshot

        override suspend fun fetchLiveWorkRoster(): LiveWorkRoster = roster

        override suspend fun fetchBoardWork(): Map<String, LiveWorkCounts>? = board
    }

    private fun createVm(
        cronSource: CronInboxSource =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult = InboxListResult()

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = InboxReadResult(sessionId = sessionId, unread = !read)
            },
        agentsSource: AgentsSource =
            object : AgentsSource {
                override suspend fun listProcesses(sessionId: String): List<ProcessInfo> = emptyList()
            },
        liveSource: SessionLiveStatusSource = FakeLiveStatusSource(),
        attentionMarks: MutableMap<String, SessionLiveStatus> = mutableMapOf(),
        cachedSessions: List<SessionInfo> = emptyList(),
        scope: () -> DataScope? = { workScope },
    ): InboxViewModel =
        InboxViewModel(mockApp).apply {
            ioDispatcher = testDispatcher
            this.cachedSessionsProvider = { cachedSessions }
            this.cronInboxSource = cronSource
            this.agentsSource = agentsSource
            this.liveStatusSource = liveSource
            this.scopeProvider = scope
            this.attentionMarksProvider = { attentionMarks.toMap() }
            this.clearAttentionMark = { _, id -> attentionMarks.remove(id) }
        }

    private fun settle() {
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `unsupported inbox and agents methods degrade quietly without error banners`() {
        val cronSource =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult =
                    throw HermesWsClient.HermesRpcException("Method not found: inbox.list", code = -32601)

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = error("unused")
            }
        val agentsSource =
            object : AgentsSource {
                override suspend fun listProcesses(sessionId: String): List<ProcessInfo> =
                    throw HermesWsClient.HermesRpcException("Method not found: process.list", code = -32601)
            }
        val liveSource =
            FakeLiveStatusSource(
                roster =
                    LiveWorkRoster.Counts(
                        mapOf("sess-work" to LiveWorkCounts(subagents = 0, background = 1)),
                    ),
            )
        val vm = createVm(cronSource = cronSource, agentsSource = agentsSource, liveSource = liveSource)

        vm.refresh()
        settle()

        val state = vm.uiState.value
        assertFalse(state.cronInboxSupported)
        assertFalse(state.agentsSupported)
        assertEquals(null, state.errorMessage)
        assertEquals(null, state.agentsErrorMessage)
        assertEquals(0, CronInboxBadgeStore.state.value.unreadCountFor(workScope))
    }

    @Test
    fun `profile switch drops stale in-flight refresh and isolates badge`() {
        var activeScope: DataScope = workScope
        val workDeferred = CompletableDeferred<InboxListResult>()
        val requestedProfiles = mutableListOf<String?>()
        val cronSource =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult {
                    requestedProfiles += profile
                    return if (profile == "work") {
                        workDeferred.await()
                    } else {
                        InboxListResult(items = emptyList(), unreadCount = 0)
                    }
                }

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = error("unused")
            }
        val vm = createVm(cronSource = cronSource) { activeScope }

        vm.refresh()
        testDispatcher.scheduler.runCurrent()

        activeScope = personalScope
        vm.clearScopeOwnedState()
        vm.refresh()
        settle()

        workDeferred.complete(InboxListResult(items = listOf(finishedUnread), unreadCount = 1))
        settle()

        assertEquals(listOf("work", "personal"), requestedProfiles)
        assertTrue(
            vm.uiState.value.cronItems
                .isEmpty(),
        )
        assertEquals(0, vm.uiState.value.cronUnreadCount)
        assertEquals(0, CronInboxBadgeStore.state.value.unreadCountFor(personalScope))
        assertEquals(0, CronInboxBadgeStore.state.value.unreadCountFor(workScope))
    }

    @Test
    fun `markCronItemRead updates optimistically and rolls back on RPC error`() {
        val cronSource =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult = InboxListResult(items = listOf(finishedUnread, runningUnread), unreadCount = 2)

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = throw HermesWsClient.HermesRpcException("temporary failure", code = 5000)
            }
        val vm = createVm(cronSource = cronSource)
        vm.refresh()
        settle()
        assertEquals(2, vm.uiState.value.cronUnreadCount)

        vm.markCronItemRead(finishedUnread.sessionId, read = true)
        assertEquals(1, vm.uiState.value.cronUnreadCount)
        assertFalse(
            vm.uiState.value.cronItems
                .first { it.sessionId == finishedUnread.sessionId }
                .unread,
        )

        settle()

        assertEquals(2, vm.uiState.value.cronUnreadCount)
        assertTrue(
            vm.uiState.value.cronItems
                .first { it.sessionId == finishedUnread.sessionId }
                .unread,
        )
        assertNotNull(vm.uiState.value.feedbackMessage)
        assertEquals(2, CronInboxBadgeStore.state.value.unreadCountFor(workScope))
    }

    @Test
    fun `refresh combines waiting sessions, finished attention marks, cron inbox, and global agents`() {
        val attentionMarks =
            mutableMapOf(
                "sess-done" to SessionLiveStatus.DONE,
                "sess-fail" to SessionLiveStatus.FAILED,
                // Live waiting status must win over any stale finished mark for the same session.
                "sess-wait" to SessionLiveStatus.DONE,
            )
        val liveSource =
            FakeLiveStatusSource(
                snapshot =
                    LiveSessionSnapshot(
                        statusByStoredId =
                            mapOf(
                                "sess-wait" to SessionLiveStatus.WAITING,
                                "sess-work" to SessionLiveStatus.WORKING,
                            ),
                        storedIdByRuntimeId = mapOf("rt-1" to "sess-wait", "rt-2" to "sess-work"),
                        sessionsByStoredId =
                            mapOf(
                                "sess-wait" to
                                    ActiveSessionItem(
                                        id = "rt-1",
                                        sessionKey = "sess-wait",
                                        status = "waiting",
                                        title = "Deploy gateway",
                                    ),
                                "sess-work" to
                                    ActiveSessionItem(
                                        id = "rt-2",
                                        sessionKey = "sess-work",
                                        status = "working",
                                        title = "Audit repo",
                                    ),
                            ),
                    ),
                roster =
                    LiveWorkRoster.Counts(
                        mapOf(
                            "sess-work" to LiveWorkCounts(subagents = 2, background = 1),
                        ),
                    ),
            )
        val agentsSource =
            object : AgentsSource {
                override suspend fun listProcesses(sessionId: String): List<ProcessInfo> =
                    if (sessionId == "sess-work") {
                        listOf(
                            ProcessInfo(
                                sessionId = "proc-1",
                                command = "./gradlew test",
                                status = "running",
                                uptimeSeconds = 95,
                            ),
                        )
                    } else {
                        emptyList()
                    }
            }
        val cronSource =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult = InboxListResult(items = listOf(finishedUnread), unreadCount = 1)

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = InboxReadResult(sessionId = sessionId, unread = !read)
            }
        val vm =
            createVm(
                cronSource = cronSource,
                agentsSource = agentsSource,
                liveSource = liveSource,
                attentionMarks = attentionMarks,
            )

        vm.refresh()
        settle()

        val state = vm.uiState.value
        assertEquals(listOf("sess-wait", "sess-fail", "sess-done"), state.attentionItems.map { it.sessionId })
        assertEquals(1, state.actionItems.size)
        assertEquals(2, state.finishedItems.size)
        assertEquals(4, state.totalInboxBadgeCount)

        // Agents tab shows active sessions + background processes.
        assertEquals(listOf("sess-wait", "sess-work"), state.activeAgents.map { it.sessionId })
        assertEquals(2, state.activeAgents.first { it.sessionId == "sess-work" }.subagents)
        assertEquals(1, state.backgroundProcesses.size)
        assertEquals(3, state.agentsTotalCount)

        // Dismissing a finished attention mark removes it immediately.
        vm.dismissAttention("sess-done")
        assertEquals(
            listOf("sess-wait", "sess-fail"),
            vm.uiState.value.attentionItems
                .map { it.sessionId },
        )
    }

    @Test
    fun `board work lists known conversations as agents, surfaces waiting cards in inbox, and hides finished marks`() {
        val liveSource =
            FakeLiveStatusSource(
                board =
                    mapOf(
                        "chat-board" to LiveWorkCounts(boardCards = 3, boardNeedsInput = 1),
                        "chat-done" to LiveWorkCounts(boardCards = 1, boardWorking = 1),
                        "chat-idle" to LiveWorkCounts(boardCards = 2),
                        "other-profile" to LiveWorkCounts(boardCards = 2, boardNeedsInput = 1, boardWorking = 1),
                    ),
            )
        val vm =
            createVm(
                liveSource = liveSource,
                attentionMarks = mutableMapOf("chat-done" to SessionLiveStatus.DONE),
                cachedSessions =
                    listOf(
                        SessionInfo(id = "chat-board", title = "Finance plan"),
                        SessionInfo(id = "chat-done", title = "Research"),
                        SessionInfo(id = "chat-idle", title = "Backlog"),
                    ),
            )

        vm.refresh()
        settle()

        val state = vm.uiState.value
        // chat-board waits on the user (#2229); chat-done's finished mark stays hidden while cards run;
        // other-profile is unknown to this profile and must not leak into Needs action or the Inbox badge.
        val attention = state.attentionItems.single()
        assertEquals("chat-board", attention.sessionId)
        assertEquals("Finance plan", attention.title)
        assertEquals(SessionLiveStatus.WAITING, attention.status)
        assertEquals(1, attention.liveWork?.boardNeedsInput)
        assertEquals(1, state.actionItems.size)
        assertEquals(1, state.totalInboxBadgeCount)

        val agents = state.activeAgents.associateBy { it.sessionId }
        // chat-idle only has todo cards: nothing runs and nothing waits on the user, so it is not "Running".
        assertEquals(setOf("chat-board", "chat-done"), agents.keys)
        assertEquals("Finance plan", agents.getValue("chat-board").title)
        assertEquals(SessionLiveStatus.WAITING, agents.getValue("chat-board").status)
        assertEquals(3, agents.getValue("chat-board").boardCards)
        assertEquals(SessionLiveStatus.WORKING, agents.getValue("chat-done").status)
    }

    @Test
    fun `a card waiting on the user shows needs input even while the conversation itself runs`() {
        val liveSource =
            FakeLiveStatusSource(
                snapshot =
                    LiveSessionSnapshot(
                        statusByStoredId = mapOf("chat-live" to SessionLiveStatus.WORKING),
                        sessionsByStoredId =
                            mapOf(
                                "chat-live" to
                                    ActiveSessionItem(id = "rt-1", sessionKey = "chat-live", status = "working"),
                            ),
                    ),
                board = mapOf("chat-live" to LiveWorkCounts(boardCards = 2, boardNeedsInput = 1, boardWorking = 1)),
            )
        val vm = createVm(liveSource = liveSource)

        vm.refresh()
        settle()

        val agent =
            vm.uiState.value.activeAgents
                .single()
        assertEquals("chat-live", agent.sessionId)
        assertEquals(SessionLiveStatus.WAITING, agent.status)
        // The Inbox lists it too, as needing input, although its own status is still running.
        val item =
            vm.uiState.value.attentionItems
                .single()
        assertEquals("chat-live", item.sessionId)
        assertEquals(SessionLiveStatus.WAITING, item.status)
    }

    @Test
    fun `a finished conversation whose card then waits on the user stays in needs action after clearing the mark`() {
        val liveSource =
            FakeLiveStatusSource(board = mapOf("chat-done" to LiveWorkCounts(boardCards = 1, boardNeedsInput = 1)))
        val vm =
            createVm(
                liveSource = liveSource,
                attentionMarks = mutableMapOf("chat-done" to SessionLiveStatus.DONE),
                cachedSessions = listOf(SessionInfo(id = "chat-done", title = "Research")),
            )

        vm.refresh()
        settle()

        val beforeClear =
            vm.uiState.value.attentionItems
                .single()
        assertEquals("chat-done", beforeClear.sessionId)
        assertEquals("Research", beforeClear.title)
        assertEquals(SessionLiveStatus.WAITING, beforeClear.status)

        // Opening the conversation clears its unseen mark, but the blocked card still keeps it in Needs action.
        vm.dismissAttention("chat-done")
        val afterClear =
            vm.uiState.value.attentionItems
                .single()
        assertEquals("chat-done", afterClear.sessionId)
        assertEquals("Research", afterClear.title)
        assertEquals(SessionLiveStatus.WAITING, afterClear.status)
        assertEquals(1, vm.uiState.value.actionItems.size)
        assertEquals(1, vm.uiState.value.totalInboxBadgeCount)
    }

    @Test
    fun `board waiting items rank with other waiting sessions by urgency and recency without duplicates`() {
        val liveSource =
            FakeLiveStatusSource(
                snapshot =
                    LiveSessionSnapshot(
                        statusByStoredId =
                            mapOf(
                                "sess-approval" to SessionLiveStatus.WAITING_APPROVAL,
                                "sess-working" to SessionLiveStatus.WORKING,
                            ),
                        sessionsByStoredId =
                            mapOf(
                                "sess-approval" to
                                    ActiveSessionItem(
                                        id = "rt-1",
                                        sessionKey = "sess-approval",
                                        status = "waiting_approval",
                                        title = "Deploy prod",
                                        lastActive = 100.0,
                                    ),
                                "sess-working" to
                                    ActiveSessionItem(
                                        id = "rt-2",
                                        sessionKey = "sess-working",
                                        status = "working",
                                        title = "Live with card",
                                        lastActive = 200.0,
                                    ),
                            ),
                    ),
                board =
                    mapOf(
                        "sess-approval" to LiveWorkCounts(boardCards = 1, boardNeedsInput = 1),
                        "sess-working" to LiveWorkCounts(boardCards = 2, boardNeedsInput = 1, boardWorking = 1),
                        "chat-newer" to LiveWorkCounts(boardCards = 2, boardNeedsInput = 2),
                        "chat-older" to LiveWorkCounts(boardCards = 1, boardNeedsInput = 1),
                    ),
            )
        val vm =
            createVm(
                liveSource = liveSource,
                attentionMarks = mutableMapOf("sess-failed" to SessionLiveStatus.FAILED),
                cachedSessions =
                    listOf(
                        SessionInfo(id = "chat-newer", title = "Newer board chat", last_active = 300.0),
                        SessionInfo(id = "chat-older", title = "Older board chat", last_active = 150.0),
                        SessionInfo(id = "sess-failed", title = "Failed chat", last_active = 400.0),
                    ),
            )

        vm.refresh()
        settle()

        val state = vm.uiState.value
        assertEquals(
            listOf("sess-approval", "chat-newer", "sess-working", "chat-older", "sess-failed"),
            state.attentionItems.map { it.sessionId },
        )
        assertEquals(SessionLiveStatus.WAITING_APPROVAL, state.attentionItems[0].status)
        assertEquals(2, state.attentionItems[1].liveWork?.boardNeedsInput)
        assertEquals(4, state.actionItems.size)
        assertEquals(5, state.totalInboxBadgeCount)
    }

    @Test
    fun `open board cards keep the process fallback on a gateway without the roster`() {
        val liveSource =
            FakeLiveStatusSource(
                snapshot =
                    LiveSessionSnapshot(
                        statusByStoredId = mapOf("sess-work" to SessionLiveStatus.WORKING),
                        sessionsByStoredId =
                            mapOf(
                                "sess-work" to
                                    ActiveSessionItem(id = "rt-1", sessionKey = "sess-work", status = "working"),
                            ),
                    ),
                roster = LiveWorkRoster.Unsupported,
                board = mapOf("chat-board" to LiveWorkCounts(boardCards = 1, boardWorking = 1)),
            )
        val polled = mutableListOf<String>()
        val agentsSource =
            object : AgentsSource {
                override suspend fun listProcesses(sessionId: String): List<ProcessInfo> {
                    polled += sessionId
                    return listOf(ProcessInfo(sessionId = "proc-1", command = "make", status = "running"))
                }
            }
        val vm =
            createVm(
                agentsSource = agentsSource,
                liveSource = liveSource,
                cachedSessions = listOf(SessionInfo(id = "chat-board", title = "Finance plan")),
            )

        vm.refresh()
        settle()

        // Without the roster, processes are polled per live session, whatever the board holds.
        assertEquals(listOf("sess-work"), polled)
        assertEquals(1, vm.uiState.value.backgroundProcesses.size)
        assertEquals(
            1,
            vm.uiState.value.activeAgents
                .first { it.sessionId == "chat-board" }
                .boardCards,
        )
    }

    @Test
    fun `default attention reader and dismiss match sessionAttentionScopeKey (#2142)`() {
        SessionAttentionStore.resetForTesting()
        try {
            val scopeKey = requireNotNull(sessionAttentionScopeKey(workScope))
            SessionAttentionStore.markFinished(scopeKey, "sess-done", failed = false)
            SessionAttentionStore.markFinished(scopeKey, "sess-fail", failed = true)

            val vm =
                InboxViewModel(mockApp).apply {
                    ioDispatcher = testDispatcher
                    cronInboxSource =
                        object : CronInboxSource {
                            override suspend fun list(
                                profile: String?,
                                limit: Int,
                            ): InboxListResult = InboxListResult()

                            override suspend fun markRead(
                                profile: String?,
                                sessionId: String,
                                read: Boolean,
                            ): InboxReadResult = InboxReadResult(sessionId = sessionId, unread = !read)
                        }
                    agentsSource =
                        object : AgentsSource {
                            override suspend fun listProcesses(sessionId: String): List<ProcessInfo> = emptyList()
                        }
                    liveStatusSource = FakeLiveStatusSource()
                    scopeProvider = { workScope }
                }

            vm.refresh()
            settle()

            assertEquals(
                listOf("sess-fail", "sess-done"),
                vm.uiState.value.attentionItems
                    .map { it.sessionId },
            )

            vm.dismissAttention("sess-fail")
            assertEquals(
                listOf("sess-done"),
                vm.uiState.value.attentionItems
                    .map { it.sessionId },
            )
            assertEquals(mapOf("sess-done" to SessionLiveStatus.DONE), SessionAttentionStore.marksFor(scopeKey))
        } finally {
            SessionAttentionStore.resetForTesting()
        }
    }

    @Test
    fun `finished attention mark outside History cache uses SessionMetaCache title and lastActive`() {
        val scopeKey = requireNotNull(sessionAttentionScopeKey(workScope))
        SessionMetaCache.put(
            scopeKey,
            "sess-offpage",
            SessionMeta(title = "Inbox opruimen", lastActive = 1_700_000_200.0),
        )
        SessionMetaCache.put(
            scopeKey,
            "sess-in-history",
            SessionMeta(title = "Stale meta", lastActive = 1_700_000_100.0),
        )
        val vm =
            createVm(
                attentionMarks =
                    mutableMapOf(
                        "sess-offpage" to SessionLiveStatus.DONE,
                        "sess-in-history" to SessionLiveStatus.DONE,
                    ),
                cachedSessions =
                    listOf(
                        SessionInfo(id = "sess-in-history", title = "History title", last_active = 1_700_000_300.0),
                    ),
            )

        vm.refresh()
        settle()

        val items =
            vm.uiState.value.attentionItems
                .associateBy { it.sessionId }
        assertEquals("Inbox opruimen", items.getValue("sess-offpage").title)
        assertEquals(1_700_000_200.0, items.getValue("sess-offpage").lastActive ?: 0.0, 0.0)
        assertEquals("History title", items.getValue("sess-in-history").title)
        assertEquals(1_700_000_300.0, items.getValue("sess-in-history").lastActive ?: 0.0, 0.0)
    }
}
