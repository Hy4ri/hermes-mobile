package com.m57.hermescontrol.ui.chat

import android.app.Application
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.model.ProjectFolder
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.ProjectMembershipEdit
import com.m57.hermescontrol.data.model.SessionDetailResponse
import com.m57.hermescontrol.data.model.SessionMutationSnapshot
import com.m57.hermescontrol.data.model.SessionRenameRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.ProjectsSource
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.ui.chat.fakes.FakeChatPersistenceRepository
import com.m57.hermescontrol.ui.chat.fakes.FakeSlashUsageStore
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

/** #1581: moving the open chat into a project via `session.workspace.move`. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelMoveProjectTest {
    private val testDispatcher = StandardTestDispatcher()
    private val testViewModels = ChatTestViewModels(testDispatcher)
    private val mockEventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 64)
    private val mockConnectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    private val mockDataScopeFlow = MutableStateFlow<DataScope?>(null)
    private val mockSwitchFlow = MutableSharedFlow<String>()

    private lateinit var app: Application
    private lateinit var fakeRepo: FakeChatPersistenceRepository
    private lateinit var fakeSlashUsageStore: FakeSlashUsageStore
    private lateinit var mockApi: HermesApiService

    private var reqCount = 0
    private var sessionCreateRequestId: String? = null

    // Track untyped / typed request calls
    private val sentRequests = mutableListOf<Triple<String, Any?, String>>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        reqCount = 0
        sessionCreateRequestId = null
        sentRequests.clear()

        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any(), any()) } returns 0
        every { android.util.Log.i(any(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.e(any(), any(), any()) } returns 0

        mockkObject(AuthManager)
        every { AuthManager.getPinnedModels() } returns emptyList()
        every { AuthManager.getToken() } returns "test-token"
        every { AuthManager.getBaseUrl() } returns "http://test.local/"
        every { AuthManager.getSelectedProfileId() } returns null
        every { AuthManager.activeProfileId } returns MutableStateFlow<String?>(null)
        every { AuthManager.currentDataScope() } returns null
        every { AuthManager.dataScopeFlow } returns mockDataScopeFlow
        every { AuthManager.isTypingEffectEnabled() } returns true
        every { AuthManager.isAutoScrollEnabled() } returns false
        every { AuthManager.isPromptSuggestionsEnabled() } returns true
        every { AuthManager.isPromptHistorySuggestionsEnabled() } returns true
        every { AuthManager.getBusySendMode() } returns com.m57.hermescontrol.data.model.BusySendMode.CORRECT
        every { AuthManager.getVoiceInputMode() } returns com.m57.hermescontrol.data.model.VoiceInputMode.GATEWAY
        every { AuthManager.getTtsMode() } returns com.m57.hermescontrol.data.model.TtsMode.GATEWAY
        every { AuthManager.isAutoSpeakRepliesEnabled() } returns false
        every { AuthManager.getTypingEffectDelayMs() } returns 30
        every { AuthManager.isMessageStatsEnabled() } returns false
        every { AuthManager.isUserMessageTokensEnabled() } returns true
        every { AuthManager.isAssistantMessageTokensEnabled() } returns true
        every { AuthManager.isTokensPerSecondEnabled() } returns true
        every { AuthManager.isModelProviderShown() } returns false
        every { AuthManager.isGroupConsecutiveTools() } returns false
        every { AuthManager.isWelcomeOrbEnabled() } returns false
        every { AuthManager.isActivityOrb() } returns false
        every { AuthManager.isAutoReconnect() } returns false
        every { AuthManager.isRestoreLastSession() } returns false
        every { AuthManager.getLastOpenedSessionId() } returns null
        every { AuthManager.setLastOpenedSessionId(any()) } returns Unit
        every { AuthManager.clearLastOpenedSessionId() } returns Unit

        mockkObject(ProfileSwitchCoordinator)
        every { ProfileSwitchCoordinator.switched } returns mockSwitchFlow
        every { ProfileSwitchCoordinator.connectionSwitched } returns MutableSharedFlow<String>()

        mockkObject(HermesWsClient)
        every { HermesWsClient.events } returns mockEventsFlow
        every { HermesWsClient.connectionStatus } returns mockConnectionStatus
        every { HermesWsClient.connect() } answers {
            mockConnectionStatus.value = ConnectionStatus.CONNECTING
        }
        every { HermesWsClient.disconnect() } returns Unit
        every { HermesWsClient.rejectAllPending() } returns Unit

        every { HermesWsClient.send(any(), any(), any()) } answers {
            reqCount++
            val id = "req-id-$reqCount"
            val method = arg<String>(0)
            val params = arg<Any?>(1)
            sentRequests.add(Triple(method, params, id))
            if (method == WsMethods.SESSION_CREATE) {
                sessionCreateRequestId = id
            }
            arg<((String) -> Unit)?>(2)?.invoke(id)
            id
        }

        every { HermesWsClient.sendMessage(any(), any(), any(), any()) } answers {
            reqCount++
            val id = "req-msg-$reqCount"
            arg<((String) -> Unit)?>(2)?.invoke(id)
            id
        }

        every { HermesWsClient.request(any(), any(), any(), any()) } answers {
            reqCount++
            val id = "req-req-$reqCount"
            val method = arg<String>(0)
            val params = arg<Any?>(1)
            sentRequests.add(Triple(method, params, id))
            CompletableDeferred<Any?>().apply { complete(null) }
        }

        mockkObject(ApiClient)
        mockApi = mockk(relaxed = true)
        every { ApiClient.hermesApi } returns mockApi
        mockkObject(HermesDatabase)

        app = mockk(relaxed = true)
        val cacheDir =
            java.nio.file.Files
                .createTempDirectory("chat-context-cache")
                .toFile()
        val filesDir =
            java.nio.file.Files
                .createTempDirectory("chat-context-files")
                .toFile()
        every { app.cacheDir } returns cacheDir
        every { app.filesDir } returns filesDir

        fakeRepo = FakeChatPersistenceRepository()
        fakeSlashUsageStore = FakeSlashUsageStore()
    }

    @After
    fun tearDown() {
        testViewModels.cancel()
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createViewModel(
        projectsSource: ProjectsSource =
            object : ProjectsSource {
                override suspend fun fetchProjects(): List<ProjectInfo>? = null
            },
    ): ChatViewModel =
        ChatViewModel(
            application = app,
            startCleanup = false,
            repo = fakeRepo,
            slashUsageStore = fakeSlashUsageStore,
            ioDispatcher = testDispatcher,
            sendStore = ChatSendStore(),
            projectsSource = projectsSource,
        ).also(testViewModels::track)

    private suspend fun TestScope.createViewModelWithActiveSession(
        runtimeId: String = "runtime-123",
        storageId: String = "stored-123",
        model: String = "hermes-3-llama-3.1-8b",
        provider: String = "nous",
    ): Pair<ChatViewModel, String> {
        val vm = createViewModel()
        advanceUntilIdle()

        mockConnectionStatus.value = ConnectionStatus.CONNECTED
        mockEventsFlow.emit(WsEvent.GatewayReady(null))
        advanceUntilIdle()
        // GatewayReady opens a draft; simulate the first action that creates the session.
        vm.mintDraftSession()
        advanceUntilIdle()

        val createId = requireNotNull(sessionCreateRequestId) { "session.create not sent" }
        mockEventsFlow.emit(
            WsEvent.RpcResult(
                createId,
                mapOf(
                    "session_id" to runtimeId,
                    "stored_session_id" to storageId,
                ),
            ),
        )
        advanceUntilIdle()

        // Set model info so currentSessionModel is known
        mockEventsFlow.emit(
            WsEvent.SessionInfo(
                mapOf(
                    "model" to model,
                    "provider" to provider,
                ),
            ),
        )
        advanceUntilIdle()

        // Setup traffic (session.info triggers model lookups) must not count toward per-test call assertions.
        clearMocks(mockApi, answers = false, recordedCalls = true, childMocks = false)
        clearMocks(HermesWsClient, answers = false, recordedCalls = true, childMocks = false)
        return Pair(vm, storageId)
    }

    private val project =
        ProjectInfo(id = "p1", name = "Alpha", folders = listOf(ProjectFolder(path = "/work/alpha")))

    private fun moveRequests() = sentRequests.filter { it.first == WsMethods.SESSION_WORKSPACE_MOVE }

    @Test
    fun move_sendsStoredIdAsSessionKeyAndFirstFolderAsCwd_thenUpdatesProject() =
        runTest {
            val (vm, storageId) = createViewModelWithActiveSession()
            coEvery { mockApi.getSessionMutationSnapshot(storageId) } returns
                Response.error(404, "{}".toResponseBody(null))
            val deferred = CompletableDeferred<Any?>()
            every { HermesWsClient.request(WsMethods.SESSION_WORKSPACE_MOVE, any(), any(), any()) } answers {
                sentRequests.add(Triple(arg(0), arg<Any?>(1), "move"))
                deferred
            }

            vm.moveSessionToProject(project)
            runCurrent()

            assertTrue(vm.uiState.value.isMovingProject)
            val params = moveRequests().single().second as Map<*, *>
            assertEquals(storageId, (params["session_key"] as kotlinx.serialization.json.JsonPrimitive).content)
            assertEquals("/work/alpha", (params["cwd"] as kotlinx.serialization.json.JsonPrimitive).content)

            deferred.complete(buildJsonObject { put("cwd", "/work/alpha") })
            advanceUntilIdle()

            assertFalse(vm.uiState.value.isMovingProject)
            assertEquals("p1", vm.uiState.value.sessionProjectId)
            assertNull(vm.uiState.value.errorMessage)
        }

    @Test
    fun move_backendError_keepsProjectAndSurfacesMessage() =
        runTest {
            val (vm, _) = createViewModelWithActiveSession()
            every { app.getString(any(), any()) } answers { "failed: ${arg<Array<Any?>>(1).first()}" }
            every { HermesWsClient.request(WsMethods.SESSION_WORKSPACE_MOVE, any(), any(), any()) } answers {
                CompletableDeferred<Any?>().apply {
                    completeExceptionally(
                        HermesWsClient.HermesRpcException("working directory does not exist: /work/alpha", 4017),
                    )
                }
            }

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            assertFalse(vm.uiState.value.isMovingProject)
            assertNull(vm.uiState.value.sessionProjectId)
            assertEquals("failed: working directory does not exist: /work/alpha", vm.uiState.value.errorMessage)
        }

    @Test
    fun move_whileTurnRunning_isRefusedWithoutRpc() =
        runTest {
            val (vm, _) = createViewModelWithActiveSession()
            every { app.getString(any()) } returns "busy"
            mockEventsFlow.emit(WsEvent.SessionInfo(mapOf("running" to true)))
            advanceUntilIdle()

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            assertTrue(moveRequests().isEmpty())
            assertEquals("busy", vm.uiState.value.errorMessage)
            assertFalse(vm.uiState.value.isMovingProject)
        }

    @Test
    fun move_toCurrentProject_isNoOp() =
        runTest {
            val (vm, _) = createViewModelWithActiveSession()
            mockEventsFlow.emit(
                WsEvent.SessionInfo(mapOf("cwd" to "/work/alpha", "project" to mapOf("id" to "p1"))),
            )
            advanceUntilIdle()
            assertEquals("p1", vm.uiState.value.sessionProjectId)

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            assertTrue(moveRequests().isEmpty())
        }

    private fun answerMove() {
        every { HermesWsClient.request(WsMethods.SESSION_WORKSPACE_MOVE, any(), any(), any()) } answers {
            sentRequests.add(Triple(arg(0), arg<Any?>(1), "move"))
            CompletableDeferred<Any?>(buildJsonObject { put("cwd", "/work/alpha") })
        }
    }

    private fun answerFence() {
        coEvery { mockApi.getSessionMutationSnapshot(any()) } returns
            Response.success(
                SessionMutationSnapshot(runtimeRevision = JsonPrimitive(7), runtimeGeneration = JsonPrimitive(2)),
            )
    }

    @Test
    fun move_assignsTheProjectAfterTheFolder() =
        runTest {
            val scope = DataScope("srv", "http://test.local/", "default")
            every { AuthManager.currentDataScope() } returns scope
            // Another project, "" for a chat removed from its project, null for one that only had a folder.
            for (stored in listOf("p_old", "", null)) {
                val (vm, storageId) = createViewModelWithActiveSession()
                vm.onSessionProjectChanged(scope, storageId, stored)
                sentRequests.clear()
                answerMove()
                answerFence()
                val body = slot<SessionRenameRequest>()
                coEvery { mockApi.setSessionProject(storageId, capture(body)) } answers {
                    assertEquals(1, moveRequests().size)
                    Response.success(Unit)
                }

                vm.moveSessionToProject(project)
                advanceUntilIdle()

                assertEquals(ProjectMembershipEdit.assigned("p1"), body.captured.projectMembership)
                assertEquals(7, body.captured.expectedRevision)
                assertEquals(2, body.captured.expectedGeneration)
                assertEquals("default", body.captured.profile)
                assertEquals("p1", vm.uiState.value.explicitProjectId)
                assertFalse(vm.uiState.value.isMovingProject)
            }
        }

    @Test
    fun move_finishedAfterAServerSwitch_doesNotTouchTheNewServer() =
        runTest {
            val scope = DataScope("srv", "http://test.local/", "default")
            every { AuthManager.currentDataScope() } returns scope
            val (vm, storageId) = createViewModelWithActiveSession()
            vm.onSessionProjectChanged(scope, storageId, "p_old")
            answerFence()
            val reply = CompletableDeferred<Any?>()
            every { HermesWsClient.request(WsMethods.SESSION_WORKSPACE_MOVE, any(), any(), any()) } returns reply

            vm.moveSessionToProject(project)
            runCurrent()
            every { AuthManager.currentDataScope() } returns DataScope("srv-2", "http://other.local/", "default")
            reply.complete(buildJsonObject { put("cwd", "/work/alpha") })
            advanceUntilIdle()

            coVerify(exactly = 0) { mockApi.setSessionProject(any(), any()) }
        }

    @Test
    fun move_profileSwitchedWhileReadingTheRevision_doesNotWrite() =
        runTest {
            val scope = DataScope("srv", "http://test.local/", "default")
            every { AuthManager.currentDataScope() } returns scope
            val (vm, storageId) = createViewModelWithActiveSession()
            vm.onSessionProjectChanged(scope, storageId, "p_old")
            answerMove()
            coEvery { mockApi.getSessionMutationSnapshot(any()) } answers {
                every { AuthManager.currentDataScope() } returns scope.copy(activeProfileId = "work")
                Response.success(SessionMutationSnapshot(runtimeRevision = JsonPrimitive(7)))
            }

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            coVerify(exactly = 1) { mockApi.getSessionMutationSnapshot(any()) }
            coVerify(exactly = 0) { mockApi.setSessionProject(any(), any()) }
            assertFalse(vm.uiState.value.isMovingProject)
        }

    @Test
    fun move_membershipFailureAfterOpeningAnotherChat_staysSilentThere() =
        runTest {
            val scope = DataScope("srv", "http://test.local/", "default")
            every { AuthManager.currentDataScope() } returns scope
            val (vm, _) = createViewModelWithActiveSession()
            every {
                app.getString(R.string.chat_project_move_membership_failed, any())
            } returns "folder only"
            answerMove()
            answerFence()
            val reply = CompletableDeferred<Response<Unit>>()
            coEvery { mockApi.setSessionProject(any(), any()) } coAnswers { reply.await() }

            vm.moveSessionToProject(project)
            runCurrent()
            vm.switchSession("stored-other")
            advanceUntilIdle()
            reply.complete(Response.error(409, "{}".toResponseBody(null)))
            advanceUntilIdle()

            coVerify(exactly = 1) { mockApi.setSessionProject(any(), any()) }
            assertEquals("stored-other", vm.uiState.value.currentSessionId)
            assertFalse(vm.uiState.value.errorMessage == "folder only")
        }

    @Test
    fun move_withoutFence_stillUpdatesAKnownStoredProject() =
        runTest {
            val scope = DataScope("srv", "http://test.local/", "default")
            every { AuthManager.currentDataScope() } returns scope
            val (vm, storageId) = createViewModelWithActiveSession()
            vm.onSessionProjectChanged(scope, storageId, "p_old")
            answerMove()
            coEvery { mockApi.getSessionMutationSnapshot(any()) } returns
                Response.error(404, "{}".toResponseBody(null))
            coEvery { mockApi.setSessionProject(any(), any()) } returns Response.success(Unit)

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            // Same as "Attach to project": without a revision to quote, the write goes unfenced.
            coVerify(exactly = 1) { mockApi.setSessionProject(storageId, match { it.expectedRevision == null }) }
            assertEquals("p1", vm.uiState.value.explicitProjectId)
        }

    @Test
    fun move_snapshotServerError_warnsAndAllowsRetry() =
        checkSnapshotRetry { Response.error(500, "{}".toResponseBody(null)) }

    @Test
    fun move_snapshotTimeout_warnsAndAllowsRetry() =
        checkSnapshotRetry { throw java.net.SocketTimeoutException("timeout") }

    private fun checkSnapshotRetry(firstAttempt: () -> Response<SessionMutationSnapshot>) =
        runTest {
            val (vm, storageId) = createViewModelWithActiveSession()
            answerMove()
            every { app.getString(R.string.chat_project_move_membership_failed, any()) } returns "folder only"
            coEvery { mockApi.getSessionMutationSnapshot(storageId) } answers { firstAttempt() }

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            assertEquals("p1", vm.uiState.value.sessionProjectId)
            assertNull(vm.uiState.value.explicitProjectId)
            assertFalse(vm.uiState.value.isMovingProject)
            assertEquals("folder only", vm.uiState.value.errorMessage)
            coVerify(exactly = 0) { mockApi.setSessionProject(any(), any()) }

            answerFence()
            coEvery { mockApi.setSessionProject(storageId, any()) } returns Response.success(Unit)
            vm.moveSessionToProject(project)
            advanceUntilIdle()

            coVerify(exactly = 1) { mockApi.setSessionProject(storageId, match { it.expectedRevision == 7 }) }
            assertEquals("p1", vm.uiState.value.explicitProjectId)
        }

    @Test
    fun move_onOlderGatewayWithoutFence_changesOnlyTheFolder() =
        runTest {
            val (vm, _) = createViewModelWithActiveSession()
            answerMove()
            coEvery { mockApi.getSessionMutationSnapshot(any()) } returns
                Response.error(404, "{}".toResponseBody(null))

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            assertEquals("p1", vm.uiState.value.sessionProjectId)
            assertNull(vm.uiState.value.errorMessage)
            coVerify(exactly = 0) { mockApi.setSessionProject(any(), any()) }
        }

    @Test
    fun move_refusedByGateway_leavesMembershipAlone() =
        runTest {
            val (vm, _) = createViewModelWithActiveSession()
            answerFence()
            every { HermesWsClient.request(WsMethods.SESSION_WORKSPACE_MOVE, any(), any(), any()) } answers {
                CompletableDeferred<Any?>().apply {
                    completeExceptionally(HermesWsClient.HermesRpcException("session_busy", 4009))
                }
            }

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            coVerify(exactly = 0) { mockApi.setSessionProject(any(), any()) }
        }

    @Test
    fun move_profileSwitchedDuringAssignment_ignoresSuccess() =
        runTest {
            val scope = DataScope("srv", "http://test.local/", "default")
            every { AuthManager.currentDataScope() } returns scope
            val (vm, storageId) = createViewModelWithActiveSession()
            vm.onSessionProjectChanged(scope, storageId, "p_old")
            answerMove()
            answerFence()
            coEvery { mockApi.setSessionProject(storageId, any()) } answers {
                every { AuthManager.currentDataScope() } returns scope.copy(activeProfileId = "work")
                Response.success(Unit)
            }

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            coVerify(exactly = 1) { mockApi.setSessionProject(storageId, any()) }
            assertEquals("p_old", vm.uiState.value.explicitProjectId)
            assertFalse(vm.uiState.value.isMovingProject)
        }

    @Test
    fun move_failedAssignmentWithoutStoredProject_canRetryUntilConfirmed() =
        runTest {
            val (vm, storageId) = createViewModelWithActiveSession()
            answerMove()
            answerFence()
            every { app.getString(R.string.chat_project_move_membership_failed, any()) } returns "folder only"
            coEvery { mockApi.setSessionProject(storageId, any()) } returns
                Response.error(409, "{}".toResponseBody(null)) andThen Response.success(Unit)

            vm.moveSessionToProject(project)
            advanceUntilIdle()
            assertEquals("p1", vm.uiState.value.sessionProjectId)
            assertEquals(null, vm.uiState.value.explicitProjectId)
            assertEquals("folder only", vm.uiState.value.errorMessage)

            vm.moveSessionToProject(project)
            advanceUntilIdle()
            assertEquals("p1", vm.uiState.value.explicitProjectId)

            vm.moveSessionToProject(project)
            advanceUntilIdle()
            coVerify(exactly = 2) { mockApi.setSessionProject(storageId, any()) }
        }

    @Test
    fun move_membershipFailure_keepsOldProjectAndCanBeRetried() =
        runTest {
            val scope = DataScope("srv", "http://test.local/", "default")
            every { AuthManager.currentDataScope() } returns scope
            val (vm, storageId) = createViewModelWithActiveSession()
            vm.onSessionProjectChanged(scope, storageId, "p_old")
            every {
                app.getString(R.string.chat_project_move_membership_failed, any())
            } returns "folder only"
            answerMove()
            answerFence()
            coEvery { mockApi.setSessionProject(any(), any()) } returns
                Response.error(409, "{}".toResponseBody(null)) andThen Response.success(Unit)

            vm.moveSessionToProject(project)
            advanceUntilIdle()

            assertEquals("p1", vm.uiState.value.sessionProjectId)
            assertEquals("p_old", vm.uiState.value.explicitProjectId)
            assertEquals("folder only", vm.uiState.value.errorMessage)
            assertFalse(vm.uiState.value.isMovingProject)

            // The folder already matches, but the chat is still filed under the old project.
            vm.moveSessionToProject(project)
            advanceUntilIdle()

            assertEquals("p1", vm.uiState.value.explicitProjectId)
        }

    @Test
    fun sessionInfoWithoutProject_clearsSessionProject() =
        runTest {
            val (vm, _) = createViewModelWithActiveSession()
            mockEventsFlow.emit(
                WsEvent.SessionInfo(mapOf("cwd" to "/work/alpha", "project" to mapOf("id" to "p1"))),
            )
            advanceUntilIdle()
            mockEventsFlow.emit(WsEvent.SessionInfo(mapOf("cwd" to "/home/user", "project" to null)))
            advanceUntilIdle()

            assertNull(vm.uiState.value.sessionProjectId)
        }

    @Test
    fun loadStartableProjects_splitsActiveAllProjectsAndFolderBackedStartable() =
        runTest {
            val folderless = ProjectInfo(id = "p2", name = "Notes")
            val archived = ProjectInfo(id = "p3", name = "Old", archived = true)
            val vm =
                createViewModel(
                    projectsSource =
                        object : ProjectsSource {
                            override suspend fun fetchProjects(): List<ProjectInfo> =
                                listOf(project, folderless, archived)
                        },
                )

            vm.loadStartableProjects()
            advanceUntilIdle()

            val allIds =
                vm.uiState.value.allProjects
                    .map { it.id }
            val startableIds =
                vm.uiState.value.startableProjects
                    .map { it.id }
            assertEquals(listOf("p1", "p2"), allIds)
            assertEquals(listOf("p1"), startableIds)
        }

    @Test
    fun onSessionProjectChanged_updatesExplicitProjectAndFencesStaleDetailFetch() =
        runTest {
            val scope = DataScope("srv", "http://test.local/", "default")
            every { AuthManager.currentDataScope() } returns scope
            val (vm, storageId) = createViewModelWithActiveSession()

            val detailGate = CompletableDeferred<Response<SessionDetailResponse>>()
            coEvery { mockApi.getSessionDetail(storageId, any()) } coAnswers { detailGate.await() }

            vm.refreshAccountUsage(force = true)
            runCurrent()

            // User detaches while getSessionDetail is still in flight with stale project_id="p1".
            vm.onSessionProjectChanged(scope, storageId, "")
            runCurrent()
            assertEquals("", vm.uiState.value.explicitProjectId)

            detailGate.complete(Response.success(SessionDetailResponse(project_id = "p1")))
            advanceUntilIdle()

            // Stale detail response must not clobber the newer explicit detach.
            assertEquals("", vm.uiState.value.explicitProjectId)

            // Wrong scope or wrong session id is ignored.
            val otherScope = DataScope("srv-2", "http://other.local/", "default")
            vm.onSessionProjectChanged(otherScope, storageId, "p1")
            vm.onSessionProjectChanged(scope, "other-session", "p1")
            runCurrent()
            assertEquals("", vm.uiState.value.explicitProjectId)
        }
}
