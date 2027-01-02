package com.m57.hermescontrol.ui.kanban

import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.InMemoryKanbanPreferencesStore
import com.m57.hermescontrol.data.model.BulkTaskResult
import com.m57.hermescontrol.data.model.BulkTasksResponse
import com.m57.hermescontrol.data.model.KanbanBoard
import com.m57.hermescontrol.data.model.KanbanBoardResponse
import com.m57.hermescontrol.data.model.KanbanColumn
import com.m57.hermescontrol.data.model.KanbanTask
import com.m57.hermescontrol.data.model.UpdateTaskResponse
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.repository.KanbanRepository
import com.m57.hermescontrol.data.ws.KanbanEventsClient
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KanbanMutationTest {
    private val testDispatcher = StandardTestDispatcher()
    private val mockRepository = mockk<KanbanRepository>(relaxed = true)
    private val mockEventsClient = mockk<KanbanEventsClient>(relaxed = true)
    private val preferences = InMemoryKanbanPreferencesStore()

    private val createdViewModels = mutableListOf<KanbanViewModel>()

    private fun createViewModel(): KanbanViewModel =
        KanbanViewModel(
            repository = mockRepository,
            preferences = preferences,
            eventsClientProvider = { mockEventsClient },
            endpointProvider = { "http://127.0.0.1:9119" },
        ).also {
            // Keep all VM work on the test scheduler; real Dispatchers.IO races resetMain().
            it.ioDispatcher = testDispatcher
            createdViewModels += it
        }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        testDispatcher.scheduler.advanceUntilIdle()
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun testCreateTaskFailurePreservesStateAndShowsToast() =
        runTest(testDispatcher) {
            val board = KanbanBoard(id = "dev", name = "Dev")
            coEvery { mockRepository.getBoard("dev") } returns
                NetworkResult.Success(KanbanBoardResponse(columns = listOf(KanbanColumn("todo", emptyList()))))
            coEvery { mockRepository.createTask("dev", any()) } returns
                NetworkResult.Failure(NetworkError.Http(400, "Validation failed"))

            val vm = createViewModel()
            vm.selectBoard(board)
            testDispatcher.scheduler.advanceUntilIdle()

            vm.createTask("Bad task", null, "todo")
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(R.string.kanban_task_create_failed, vm.uiState.value.toastRes)
            assertTrue(
                vm.uiState.value.toastArgs
                    .contains("Validation failed"),
            )
            assertFalse(vm.uiState.value.isCreatingTask)
        }

    @Test
    fun testMoveTaskUpdatesBothTasksAndColumnsOptimistically() =
        runTest(testDispatcher) {
            val board = KanbanBoard(id = "dev", name = "Dev")
            val task = KanbanTask(id = "t_1", title = "Task 1", status = "todo")
            val colTodo = KanbanColumn("todo", listOf(task))
            val colReady = KanbanColumn("ready", emptyList())

            val deferred = CompletableDeferred<NetworkResult<UpdateTaskResponse>>()

            coEvery { mockRepository.getBoard("dev") } returns
                NetworkResult.Success(KanbanBoardResponse(columns = listOf(colTodo, colReady)))
            coEvery { mockRepository.updateTask("t_1", "dev", any()) } coAnswers { deferred.await() }

            val vm = createViewModel()
            vm.selectBoard(board)
            testDispatcher.scheduler.advanceUntilIdle()

            // Initiate move
            vm.moveTask(task, KanbanTaskAction.READY)

            // Optimistic check: both tasks AND columns must reflect "ready"!
            assertEquals(
                "ready",
                vm.uiState.value.tasks
                    .first { it.id == "t_1" }
                    .status,
            )
            assertTrue(
                vm.uiState.value.columns
                    .first { it.name == "todo" }
                    .tasks
                    .none { it.id == "t_1" },
            )
            assertTrue(
                vm.uiState.value.columns
                    .first { it.name == "ready" }
                    .tasks
                    .any { it.id == "t_1" },
            )
            assertTrue(
                vm.uiState.value.operatingTaskIds
                    .contains("t_1"),
            )

            // Complete network call
            deferred.complete(NetworkResult.Success(UpdateTaskResponse(task = task.copy(status = "ready"))))
            coEvery { mockRepository.getBoard("dev") } returns
                NetworkResult.Success(
                    KanbanBoardResponse(
                        columns =
                            listOf(
                                KanbanColumn("todo", emptyList()),
                                KanbanColumn("ready", listOf(task.copy(status = "ready"))),
                            ),
                    ),
                )
            testDispatcher.scheduler.advanceUntilIdle()

            assertFalse(
                vm.uiState.value.operatingTaskIds
                    .contains("t_1"),
            )
            assertEquals(
                "ready",
                vm.uiState.value.tasks
                    .first { it.id == "t_1" }
                    .status,
            )
        }

    @Test
    fun testMoveTaskFailureRevertsTasksAndColumns() =
        runTest(testDispatcher) {
            val board = KanbanBoard(id = "dev", name = "Dev")
            val task = KanbanTask(id = "t_1", title = "Task 1", status = "todo")
            val colTodo = KanbanColumn("todo", listOf(task))
            val colReady = KanbanColumn("ready", emptyList())

            coEvery { mockRepository.getBoard("dev") } returns
                NetworkResult.Success(KanbanBoardResponse(columns = listOf(colTodo, colReady)))
            coEvery { mockRepository.updateTask("t_1", "dev", any()) } returns
                NetworkResult.Failure(NetworkError.Http(409, "Parent blocked"))

            val vm = createViewModel()
            vm.selectBoard(board)
            testDispatcher.scheduler.advanceUntilIdle()

            vm.moveTask(task, KanbanTaskAction.READY)
            testDispatcher.scheduler.advanceUntilIdle()

            // Reverted back to "todo" in both tasks and columns!
            assertEquals(
                "todo",
                vm.uiState.value.tasks
                    .first { it.id == "t_1" }
                    .status,
            )
            assertTrue(
                vm.uiState.value.columns
                    .first { it.name == "todo" }
                    .tasks
                    .any { it.id == "t_1" },
            )
            assertTrue(
                vm.uiState.value.columns
                    .first { it.name == "ready" }
                    .tasks
                    .none { it.id == "t_1" },
            )
            assertEquals(R.string.kanban_move_failed, vm.uiState.value.toastRes)
            assertTrue(
                vm.uiState.value.toastArgs
                    .contains("Parent blocked"),
            )
            assertFalse(
                vm.uiState.value.operatingTaskIds
                    .contains("t_1"),
            )
        }

    @Test
    fun testDuplicateConcurrentMoveIgnored() =
        runTest(testDispatcher) {
            val board = KanbanBoard(id = "dev", name = "Dev")
            val task = KanbanTask(id = "t_1", title = "Task 1", status = "todo")
            val colTodo = KanbanColumn("todo", listOf(task))

            val deferred = CompletableDeferred<NetworkResult<UpdateTaskResponse>>()
            coEvery { mockRepository.getBoard("dev") } returns
                NetworkResult.Success(KanbanBoardResponse(columns = listOf(colTodo)))
            coEvery { mockRepository.updateTask("t_1", "dev", any()) } coAnswers { deferred.await() }

            val vm = createViewModel()
            vm.selectBoard(board)
            testDispatcher.scheduler.advanceUntilIdle()

            // First tap
            vm.moveTask(task, KanbanTaskAction.READY)
            // Second duplicate tap while in-flight
            vm.moveTask(task, KanbanTaskAction.ARCHIVE)

            testDispatcher.scheduler.runCurrent()

            // Only 1 updateTask call initiated
            coVerify(exactly = 1) { mockRepository.updateTask("t_1", "dev", any()) }
        }

    @Test
    fun testBulkAssignUsesReclaimAndRetainsOnlyFailures() =
        runTest(testDispatcher) {
            val board = KanbanBoard(id = "dev", name = "Dev")
            coEvery { mockRepository.getBoard("dev") } returns
                NetworkResult.Success(KanbanBoardResponse(columns = listOf(KanbanColumn("todo", emptyList()))))
            coEvery { mockRepository.bulkTasks("dev", any()) } returns
                NetworkResult.Success(
                    BulkTasksResponse(
                        results =
                            listOf(
                                BulkTaskResult("t_1", ok = true),
                                BulkTaskResult("t_2", ok = false, error = "locked"),
                            ),
                    ),
                )

            val vm = createViewModel()
            vm.selectBoard(board)
            testDispatcher.scheduler.advanceUntilIdle()

            var failedIds = emptySet<String>()
            vm.bulkAssign(listOf("t_1", "t_2"), assignee = null) { failedIds = it }
            testDispatcher.scheduler.advanceUntilIdle()

            coVerify {
                mockRepository.bulkTasks(
                    "dev",
                    match { it.ids == listOf("t_1", "t_2") && it.assignee == "" && it.reclaimFirst },
                )
            }
            assertEquals(setOf("t_2"), failedIds)
        }

    @Test
    fun testDeleteDefaultBoardRefused() =
        runTest(testDispatcher) {
            val vm = createViewModel()
            vm.deleteBoard("default")
            testDispatcher.scheduler.advanceUntilIdle()

            coVerify(exactly = 0) { mockRepository.deleteBoard(any(), any()) }
            assertEquals(R.string.kanban_default_board_protected, vm.uiState.value.toastRes)
        }

    @Test
    fun testBulkMovePartialFailureKeepsFailedIds() =
        runTest(testDispatcher) {
            val board = KanbanBoard(id = "dev", name = "Dev")
            coEvery { mockRepository.getBoard("dev", any(), any()) } returns
                NetworkResult.Success(KanbanBoardResponse(columns = listOf(KanbanColumn("done", emptyList()))))
            coEvery { mockRepository.bulkTasks("dev", any()) } returns
                NetworkResult.Success(
                    BulkTasksResponse(
                        listOf(
                            BulkTaskResult("t_1", true),
                            BulkTaskResult("t_2", false, "Conflict"),
                        ),
                    ),
                )

            val vm = createViewModel()
            vm.selectBoard(board)
            testDispatcher.scheduler.advanceUntilIdle()

            var reportedFailed: Set<String>? = null
            vm.bulkMove(listOf("t_1", "t_2"), "done", summary = "Finished selected tasks") { failed ->
                reportedFailed = failed
            }
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(setOf("t_2"), reportedFailed)
            assertEquals(R.string.kanban_bulk_move_partial, vm.uiState.value.toastRes)
        }

    @Test
    fun testBulkMoveToDoneRejectsEmptyCompletionEvidence() =
        runTest(testDispatcher) {
            val board = KanbanBoard(id = "dev", name = "Dev")
            coEvery { mockRepository.getBoard("dev") } returns
                NetworkResult.Success(KanbanBoardResponse(columns = listOf(KanbanColumn("done", emptyList()))))

            val vm = createViewModel()
            vm.selectBoard(board)
            testDispatcher.scheduler.advanceUntilIdle()

            var reportedFailed: Set<String>? = null
            vm.bulkMove(listOf("t_1", "t_2"), "done", summary = "   ") { failed ->
                reportedFailed = failed
            }
            testDispatcher.scheduler.advanceUntilIdle()

            coVerify(exactly = 0) { mockRepository.bulkTasks(any(), any()) }
            assertEquals(setOf("t_1", "t_2"), reportedFailed)
            assertEquals(R.string.kanban_completion_summary_required, vm.uiState.value.toastRes)
        }

    @Test
    fun `blocking a card drops a stale block kind and a failed block restores it`() =
        runTest(testDispatcher) {
            val board = KanbanBoard(id = "dev", name = "Dev")
            // Unblocked earlier: the gateway keeps the old needs_input kind on the ready card.
            val task = KanbanTask(id = "t_1", title = "Task 1", status = "ready", blockKind = "needs_input")
            val deferred = CompletableDeferred<NetworkResult<UpdateTaskResponse>>()
            coEvery { mockRepository.getBoard("dev") } returns
                NetworkResult.Success(
                    KanbanBoardResponse(
                        columns = listOf(KanbanColumn("ready", listOf(task)), KanbanColumn("blocked", emptyList())),
                    ),
                )
            coEvery { mockRepository.updateTask("t_1", "dev", any()) } coAnswers { deferred.await() }

            val vm = createViewModel()
            vm.selectBoard(board)
            testDispatcher.scheduler.advanceUntilIdle()

            vm.moveTask(task, KanbanTaskAction.BLOCK)
            // A manual block is untyped, so the card must not read "Needs input" while the PATCH is in flight.
            val blocked =
                vm.uiState.value.tasks
                    .first { it.id == "t_1" }
            assertEquals("blocked", blocked.status)
            assertEquals(null, blocked.blockKind)

            deferred.complete(NetworkResult.Failure(NetworkError.Http(409, "Conflict")))
            testDispatcher.scheduler.advanceUntilIdle()

            val reverted =
                vm.uiState.value.tasks
                    .first { it.id == "t_1" }
            assertEquals("ready", reverted.status)
            assertEquals("needs_input", reverted.blockKind)
        }
}
