package com.m57.hermescontrol.ui.projects

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.DiscoveredRepo
import com.m57.hermescontrol.data.model.ProjectFolder
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionListResponse
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.ProjectsRepository
import com.m57.hermescontrol.data.ws.ProjectsResult
import com.m57.hermescontrol.data.ws.WsEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProjectsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repo = mockk<ProjectsRepository>()

    private val app =
        ProjectInfo(id = "p_1", name = "App", folders = listOf(ProjectFolder("/code/app", isPrimary = true)))
    private val old = ProjectInfo(id = "p_2", name = "Old", archived = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { repo.list() } returns ProjectsResult.Ok(listOf(app, old))
        coEvery { repo.discoveredRepos() } returns emptyList()
        coEvery { repo.availableProfiles() } returns emptyList()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val emptySessionsFetcher: suspend (Int, Int) -> NetworkResult<SessionListResponse> = { _, _ ->
        NetworkResult.Success(SessionListResponse(sessions = emptyList(), total = 0, limit = 50, offset = 0))
    }

    private fun viewModel(
        scopes: MutableStateFlow<DataScope?> = MutableStateFlow(null),
        events: MutableSharedFlow<WsEvent>? = null,
        sessionsFetcher: suspend (Int, Int) -> NetworkResult<SessionListResponse> = emptySessionsFetcher,
    ) = ProjectsViewModel(
        repository = repo,
        scopes = scopes,
        events = events ?: emptyFlow(),
        sessionsFetcher = sessionsFetcher,
    )

    @Test
    fun deleteRunsOnlyAfterConfirm() =
        runTest(dispatcher) {
            coEvery { repo.delete("p_1") } returns ProjectsResult.Ok(Unit)
            val vm = viewModel()
            advanceUntilIdle()
            vm.requestDelete(app)
            coVerify(exactly = 0) { repo.delete(any()) }
            vm.confirmDelete()
            advanceUntilIdle()
            coVerify(exactly = 1) { repo.delete("p_1") }
            assertNull(vm.uiState.value.deleteTarget)
        }

    @Test
    fun projectChangeEvents_coalesceAndRefreshProjectsListSilently() =
        runTest(dispatcher) {
            val eventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)
            val updatedApp = app.copy(name = "App Refreshed")
            val vm =
                viewModel(events = eventsFlow)
            advanceUntilIdle()
            assertEquals(
                "App",
                vm.uiState.value.projects
                    .first()
                    .name,
            )
            coVerify(exactly = 1) { repo.list() }

            // Stub new list return
            coEvery { repo.list() } returns ProjectsResult.Ok(listOf(updatedApp, old))

            // Multiple rapid project change events within the 250ms coalescing window
            eventsFlow.emit(WsEvent.ChangeEvent(type = ChangeEvents.PROJECTS, data = null))
            eventsFlow.emit(WsEvent.ChangeEvent(type = "projects.changed", data = mapOf("id" to "p_1")))
            advanceTimeBy(100L)
            // Should not have reloaded yet (250ms debounce)
            coVerify(exactly = 1) { repo.list() }

            eventsFlow.emit(WsEvent.ChangeEvent(type = ChangeEvents.PROJECTS, data = null))
            advanceTimeBy(260L)
            advanceUntilIdle()

            // Coalesced into exactly one refresh reload
            coVerify(exactly = 2) { repo.list() }
            assertEquals(
                "App Refreshed",
                vm.uiState.value.projects
                    .first()
                    .name,
            )
        }

    @Test
    fun nonMatchingChangeEvents_areIgnoredByProjectsViewModel() =
        runTest(dispatcher) {
            val eventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)
            val vm = viewModel(events = eventsFlow)
            advanceUntilIdle()
            coVerify(exactly = 1) { repo.list() }

            eventsFlow.emit(WsEvent.ChangeEvent(type = ChangeEvents.SESSIONS, data = null))
            eventsFlow.emit(WsEvent.ChangeEvent(type = "cron.changed", data = null))
            advanceTimeBy(500L)
            advanceUntilIdle()

            // No extra reload
            coVerify(exactly = 1) { repo.list() }
        }

    @Test
    fun projectChangeEvents_preserveOpenEditorAndDoNotBlankState() =
        runTest(dispatcher) {
            val eventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)
            val vm = viewModel(events = eventsFlow)
            advanceUntilIdle()
            // Open the editor with an in-progress draft (save() would submit and close it).
            vm.startCreate(DiscoveredRepo(root = "/code/app", label = "Draft Name"))
            advanceUntilIdle()
            assertNotNull(vm.uiState.value.editor)

            // Trigger change event while editor is open
            eventsFlow.emit(WsEvent.ChangeEvent(type = ChangeEvents.PROJECTS, data = null))
            advanceTimeBy(300L)
            advanceUntilIdle()

            // Editor remains open and visible projects not wiped to blank
            assertNotNull(vm.uiState.value.editor)
            assertEquals(
                "Draft Name",
                vm.uiState.value.editor
                    ?.name,
            )
            assertEquals(false, vm.uiState.value.isLoading)
            assertEquals(1, vm.uiState.value.visibleProjects.size)
        }

    @Test
    fun projectChangeEvents_scopedToCurrentDataScope_fenceStaleResults() =
        runTest(dispatcher) {
            val scope1 = DataScope("c1", "http://server1", "p1", 0L)
            val scope2 = DataScope("c2", "http://server2", "p2", 0L)
            val scopesFlow = MutableStateFlow<DataScope?>(scope1)
            val eventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)

            val vm = viewModel(scopes = scopesFlow, events = eventsFlow)
            advanceUntilIdle()
            coVerify(exactly = 1) { repo.list() }

            // Switch scope while an event refresh or pending call would be under scope1
            scopesFlow.value = scope2
            advanceUntilIdle()
            // Scope change itself triggers load
            coVerify(atLeast = 2) { repo.list() }
        }

    @Test
    fun scopeChangeWhileDiscoveredReposPendingFencesOldResultsAfterRepositoryListSucceeds() =
        runTest(dispatcher) {
            val scope1 = DataScope("c1", "http://server1", "p1", 0L)
            val scope2 = DataScope("c2", "http://server2", "p2", 0L)
            val scopesFlow = MutableStateFlow<DataScope?>(scope1)

            val oldProjects = listOf(ProjectInfo(id = "p_old", name = "Old Project"))
            val oldDiscoveredRepos = listOf(DiscoveredRepo("/repo/old", "old", 1))
            val pendingOldDiscovered = CompletableDeferred<List<DiscoveredRepo>>()

            // Scope 1: repo.list() succeeds immediately, but discoveredRepos() stays pending
            coEvery { repo.list() } returns ProjectsResult.Ok(oldProjects)
            coEvery { repo.discoveredRepos() } coAnswers { pendingOldDiscovered.await() }

            val vm = viewModel(scopes = scopesFlow)

            // Let repo.list() complete while discoveredRepos() is still suspended
            dispatcher.scheduler.runCurrent()

            // Change scope before discoveredRepos() finishes
            val newProjects = listOf(ProjectInfo(id = "p_new", name = "New Project"))
            coEvery { repo.list() } returns ProjectsResult.Ok(newProjects)
            coEvery { repo.discoveredRepos() } returns emptyList()

            scopesFlow.value = scope2

            // Now release the old discoveredRepos call
            pendingOldDiscovered.complete(oldDiscoveredRepos)
            advanceUntilIdle()

            // None of old projects or suggestions from old scope should be published in new scope
            val state = vm.uiState.value
            assertEquals(listOf("p_new"), state.projects.map { it.id })
            assertEquals(listOf("p_new"), state.visibleProjects.map { it.id })
            assertTrue(state.suggestions.none { it.root == "/repo/old" })
            assertTrue(state.suggestions.isEmpty())
        }

    @Test
    fun standardLoadStaleResultIgnoredAfterScopeChange() =
        runTest(dispatcher) {
            val scope1 = DataScope("c1", "http://server1", "p1", 0L)
            val scope2 = DataScope("c2", "http://server2", "p2", 0L)
            val scopesFlow = MutableStateFlow<DataScope?>(scope1)

            val staleProjects = listOf(ProjectInfo(id = "p_stale", name = "Stale Project"))
            val pendingStaleList = CompletableDeferred<ProjectsResult<List<ProjectInfo>>>()

            coEvery { repo.list() } coAnswers { pendingStaleList.await() }
            coEvery { repo.discoveredRepos() } returns emptyList()

            val vm = viewModel(scopes = scopesFlow)

            // Let load start and suspend at repo.list()
            dispatcher.scheduler.runCurrent()

            // Change scope before stale load finishes
            val activeProjects = listOf(ProjectInfo(id = "p_active", name = "Active Project"))
            coEvery { repo.list() } returns ProjectsResult.Ok(activeProjects)
            scopesFlow.value = scope2

            // Complete the stale deferred response from scope1
            pendingStaleList.complete(ProjectsResult.Ok(staleProjects))
            advanceUntilIdle()

            // Stale load result from scope1 must be ignored, active projects must be present
            val state = vm.uiState.value
            assertEquals(listOf("p_active"), state.projects.map { it.id })
            assertEquals(listOf("p_active"), state.visibleProjects.map { it.id })
            assertTrue(state.projects.none { it.id == "p_stale" })
        }

    @Test
    fun rapidChangeEventsBurstCountsOnceAndPreservesOpenEditor() =
        runTest(dispatcher) {
            val eventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)
            val updatedApp = app.copy(name = "App Updated")
            val vm = viewModel(events = eventsFlow)
            advanceUntilIdle()
            coVerify(exactly = 1) { repo.list() }

            // Open editor with an in-progress draft
            // Open the editor with an in-progress draft (save() would submit and close it).
            vm.startCreate(DiscoveredRepo(root = "/code/app", label = "InProgress Draft"))
            advanceUntilIdle()
            assertNotNull(vm.uiState.value.editor)
            assertEquals(
                "InProgress Draft",
                vm.uiState.value.editor
                    ?.name,
            )

            coEvery { repo.list() } returns ProjectsResult.Ok(listOf(updatedApp, old))

            // Fire rapid burst of change events within 250ms window
            eventsFlow.emit(WsEvent.ChangeEvent(type = ChangeEvents.PROJECTS, data = null))
            advanceTimeBy(50L)
            eventsFlow.emit(WsEvent.ChangeEvent(type = "projects.changed", data = mapOf("id" to "p_1")))
            advanceTimeBy(80L)
            eventsFlow.emit(WsEvent.ChangeEvent(type = ChangeEvents.PROJECTS, data = null))
            advanceTimeBy(100L)
            eventsFlow.emit(WsEvent.ChangeEvent(type = "projects.changed", data = null))

            // Still within debounce window, list should not have been called again yet
            coVerify(exactly = 1) { repo.list() }

            // Advance past the 250ms debounce window from the last event
            advanceTimeBy(260L)
            advanceUntilIdle()

            // The rapid burst should have triggered repo.list exactly once more (2 calls total)
            coVerify(exactly = 2) { repo.list() }

            val state = vm.uiState.value
            // Editor must be preserved across the silent refresh
            assertNotNull(state.editor)
            assertEquals("InProgress Draft", state.editor?.name)
            // Projects list must be updated silently without blanking state
            assertEquals(false, state.isLoading)
            assertEquals("App Updated", state.projects.first().name)
        }

    @Test
    fun chatCountsAndExpandedListsShareUnifiedAttribution() =
        runTest(dispatcher) {
            val coding = ProjectInfo(id = "p_coding", name = "Coding", folders = emptyList())
            coEvery { repo.list() } returns ProjectsResult.Ok(listOf(app, coding, old))
            val vm =
                viewModel(
                    sessionsFetcher = { _, _ ->
                        NetworkResult.Success(
                            SessionListResponse(
                                sessions =
                                    listOf(
                                        SessionInfo(id = "s_explicit", project_id = coding.id, cwd = "/code/app"),
                                        SessionInfo(id = "s_folder", project_id = null, cwd = "/code/app/sub"),
                                        SessionInfo(id = "s_detached", project_id = "", cwd = "/code/app/sub"),
                                        SessionInfo(id = "s_archived", project_id = old.id, archived = true),
                                    ),
                                total = 4,
                                limit = 50,
                                offset = 0,
                            ),
                        )
                    },
                )
            advanceUntilIdle()

            val state = vm.uiState.value
            assertEquals(1, state.chatCounts[app.id])
            assertEquals(1, state.chatCounts[coding.id])
            assertEquals(1, state.chatCounts[old.id])
            assertEquals(listOf("s_folder"), state.chatsByProjectId[app.id]?.map { it.id })
            assertEquals(listOf("s_explicit"), state.chatsByProjectId[coding.id]?.map { it.id })
            assertEquals(listOf("s_archived"), state.chatsByProjectId[old.id]?.map { it.id })

            // Expanding multiple cards works simultaneously without cancelling each other.
            vm.toggleProjectChats(app)
            vm.toggleProjectChats(coding)
            assertEquals(setOf(app.id, coding.id), vm.uiState.value.expandedProjectIds)
            assertFalse(vm.uiState.value.sessionsSnapshot.isLoading)
            vm.toggleProjectChats(app)
            assertEquals(setOf(coding.id), vm.uiState.value.expandedProjectIds)
        }

    @Test
    fun paginationAdvancesGlobalOffsetAndDeduplicatesOnLoadMore() =
        runTest(dispatcher) {
            val requestedOffsets = mutableListOf<Int>()
            val totalRows = 550
            val vm =
                viewModel(
                    sessionsFetcher = { limit, offset ->
                        requestedOffsets += offset
                        val rows =
                            when (offset) {
                                0 -> {
                                    listOf(SessionInfo(id = "s_shared", project_id = app.id))
                                }

                                500 -> {
                                    listOf(
                                        SessionInfo(id = "s_shared", project_id = app.id),
                                        SessionInfo(id = "s_tail", project_id = app.id),
                                    )
                                }

                                else -> {
                                    listOf(SessionInfo(id = "s_other_$offset", project_id = null))
                                }
                            }
                        NetworkResult.Success(
                            SessionListResponse(
                                sessions = rows,
                                total = totalRows,
                                limit = limit,
                                offset = offset,
                            ),
                        )
                    },
                )
            advanceUntilIdle()

            // First batch caps at 10 pages (offsets 0..450), exposing hasMore = true at offset 500.
            assertEquals((0 until 500 step 50).toList(), requestedOffsets)
            assertTrue(vm.uiState.value.sessionsSnapshot.hasMore)
            assertEquals(500, vm.uiState.value.sessionsSnapshot.nextOffset)
            assertEquals(1, vm.uiState.value.chatCounts[app.id])

            vm.loadMoreProjectChats()
            advanceUntilIdle()

            val finalState = vm.uiState.value
            assertEquals(500, requestedOffsets.last())
            assertFalse(finalState.sessionsSnapshot.hasMore)
            assertEquals(listOf("s_shared", "s_tail"), finalState.chatsByProjectId[app.id].orEmpty().map { it.id })
            assertEquals(2, finalState.chatCounts[app.id])
        }

    @Test
    fun sessionsErrorUsesCleanMessageAndRetryRecovers() =
        runTest(dispatcher) {
            var fail = true
            val vm =
                viewModel(
                    sessionsFetcher = { _, _ ->
                        if (fail) {
                            NetworkResult.Failure(NetworkError.Http(503, "Gateway temporarily unavailable"))
                        } else {
                            NetworkResult.Success(
                                SessionListResponse(
                                    sessions = listOf(SessionInfo(id = "s1", project_id = app.id)),
                                    total = 1,
                                    limit = 50,
                                    offset = 0,
                                ),
                            )
                        }
                    },
                )
            advanceUntilIdle()

            val failedState = vm.uiState.value
            assertEquals("Gateway temporarily unavailable", failedState.sessionsSnapshot.error)
            assertTrue(failedState.chatCounts.isEmpty())

            fail = false
            vm.retryProjectChats()
            advanceUntilIdle()

            val recoveredState = vm.uiState.value
            assertNull(recoveredState.sessionsSnapshot.error)
            assertEquals(1, recoveredState.chatCounts[app.id])
        }

    @Test
    fun sessionEventsDebounceIntoSingleSilentRefresh() =
        runTest(dispatcher) {
            val eventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)
            var fetchCalls = 0
            var sessions = listOf(SessionInfo(id = "s1", project_id = app.id))
            val vm =
                viewModel(
                    events = eventsFlow,
                    sessionsFetcher = { _, _ ->
                        fetchCalls++
                        NetworkResult.Success(
                            SessionListResponse(sessions = sessions, total = sessions.size, limit = 50, offset = 0),
                        )
                    },
                )
            advanceUntilIdle()
            assertEquals(1, fetchCalls)

            sessions =
                listOf(
                    SessionInfo(id = "s1", project_id = app.id),
                    SessionInfo(id = "s2", project_id = app.id),
                )
            eventsFlow.emit(WsEvent.ChangeEvent(type = ChangeEvents.SESSIONS, data = null))
            advanceTimeBy(80L)
            eventsFlow.emit(WsEvent.SessionUpdated(data = emptyMap()))
            advanceTimeBy(80L)
            eventsFlow.emit(WsEvent.ChangeEvent(type = ChangeEvents.SESSIONS, data = null))
            assertEquals(1, fetchCalls)

            advanceTimeBy(260L)
            advanceUntilIdle()
            assertEquals(2, fetchCalls)
            assertEquals(2, vm.uiState.value.chatCounts[app.id])
        }

    @Test
    fun scopeSwitchDropsStaleSessionsFetch() =
        runTest(dispatcher) {
            val scopeA = DataScope("c1", "http://server1", "p1", 0L)
            val scopeB = DataScope("c2", "http://server2", "p2", 0L)
            val scopesFlow = MutableStateFlow<DataScope?>(scopeA)
            val gateA = CompletableDeferred<NetworkResult<SessionListResponse>>()
            var currentScope = scopeA
            val vm =
                viewModel(
                    scopes = scopesFlow,
                    sessionsFetcher = { _, _ ->
                        if (currentScope == scopeA) {
                            gateA.await()
                        } else {
                            NetworkResult.Success(
                                SessionListResponse(
                                    sessions = listOf(SessionInfo(id = "s_b", project_id = app.id)),
                                    total = 1,
                                    limit = 50,
                                    offset = 0,
                                ),
                            )
                        }
                    },
                )
            advanceUntilIdle()

            currentScope = scopeB
            scopesFlow.value = scopeB
            advanceUntilIdle()

            // Late completion from scope A must not overwrite scope B's state.
            gateA.complete(
                NetworkResult.Success(
                    SessionListResponse(
                        sessions = listOf(SessionInfo(id = "s_a_stale", project_id = app.id)),
                        total = 1,
                        limit = 50,
                        offset = 0,
                    ),
                ),
            )
            advanceUntilIdle()

            val state = vm.uiState.value
            val chatIds = state.chatsByProjectId[app.id].orEmpty().map { it.id }
            assertEquals(listOf("s_b"), chatIds)
        }
}
