package com.m57.hermescontrol.ui.common

import com.m57.hermescontrol.data.model.ActionResponse
import com.m57.hermescontrol.data.model.ActionStatusResponse
import com.m57.hermescontrol.data.model.CancelHermesUpdateRequest
import com.m57.hermescontrol.data.model.CancelUpdateResponse
import com.m57.hermescontrol.data.model.UpdateActiveWorkResponse
import com.m57.hermescontrol.data.model.UpdateActiveWorkUnit
import com.m57.hermescontrol.data.model.UpdateCheckResponse
import com.m57.hermescontrol.data.model.UpdateReceiptSummary
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

/**
 * NOTE: no mockkStatic(Dispatchers) here — a static Dispatchers mock bleeds
 * into later test classes in the same JVM. Real Dispatchers are fine: the
 * network layer is mocked, so the poll loop is driven by the test dispatcher
 * only (the controller calls the suspend API directly, no IO hops).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ActionProgressControllerTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private lateinit var mockApi: HermesApiService
    private var finishedExitCode: Int? = null

    @Before
    fun setup() {
        mockkObject(ApiClient)
        mockApi = mockk(relaxed = true)
        every { ApiClient.hermesApi } returns mockApi
        finishedExitCode = null
    }

    @After
    fun teardown() {
        unmockkAll()
    }

    private fun controller(onFinished: ((com.m57.hermescontrol.data.model.ActionStatusResponse?) -> Unit)? = null) =
        ActionProgressController(
            scope = scope,
            onFinished = onFinished ?: { finishedExitCode = it?.exit_code },
        )

    private fun tick() {
        scope.advanceTimeBy(1_500)
        scope.runCurrent()
    }

    @Test
    fun `open shows the dialog in starting phase`() {
        val controller = controller()

        controller.open()

        val state = controller.state.value
        assertTrue(state.visible)
        assertEquals(ActionProgressPhase.STARTING, state.phase)
        assertNull(state.actionName)
        assertTrue(state.lines.isEmpty())
    }

    @Test
    fun `markStarted polls the status log until exit and reports success`() {
        val controller = controller()
        coEvery { mockApi.getActionStatus("hermes-update") } returnsMany
            listOf(
                Response.success(
                    ActionStatusResponse(name = "hermes-update", running = true, lines = listOf("l1")),
                ),
                Response.success(
                    ActionStatusResponse(
                        name = "hermes-update",
                        running = true,
                        lines = listOf("l1", "l2"),
                    ),
                ),
                Response.success(
                    ActionStatusResponse(
                        name = "hermes-update",
                        running = false,
                        exit_code = 0,
                        lines = listOf("l1", "l2", "l3"),
                    ),
                ),
            )

        controller.open()
        controller.markStarted("hermes-update")

        assertEquals(ActionProgressPhase.RUNNING, controller.state.value.phase)
        assertEquals("hermes-update", controller.state.value.actionName)

        tick()
        assertEquals(ActionProgressPhase.RUNNING, controller.state.value.phase)
        assertEquals(listOf("l1"), controller.state.value.lines)

        tick()
        assertEquals(listOf("l1", "l2"), controller.state.value.lines)

        tick()
        val state = controller.state.value
        assertEquals(ActionProgressPhase.SUCCEEDED, state.phase)
        assertEquals(0, state.exitCode)
        assertTrue(state.visible)
        assertEquals(0, finishedExitCode)
    }

    @Test
    fun `non-zero exit reports failure with the exit code`() {
        val controller = controller()
        coEvery { mockApi.getActionStatus("hermes-update") } returns
            Response.success(
                ActionStatusResponse(name = "hermes-update", running = false, exit_code = 7),
            )

        controller.open()
        controller.markStarted("hermes-update")
        tick()

        val state = controller.state.value
        assertEquals(ActionProgressPhase.FAILED, state.phase)
        assertEquals(7, state.exitCode)
        assertEquals(7, finishedExitCode)
    }

    @Test
    fun `fail surfaces the trigger error in the dialog`() {
        val controller = controller()

        controller.open()
        controller.fail("Failed to start update: boom")

        val state = controller.state.value
        assertTrue(state.visible)
        assertEquals(ActionProgressPhase.FAILED, state.phase)
        assertEquals("Failed to start update: boom", state.error)
    }

    @Test
    fun `repeated poll failures settle on failed with the error message`() {
        val controller = controller()
        // 404 is not retried by safeApiCall, so each tick is exactly one poll
        // iteration; 5 consecutive failures end the loop.
        coEvery { mockApi.getActionStatus("backup") } returns
            Response.error(404, "not found".toResponseBody())

        controller.open()
        controller.markStarted("backup")
        repeat(5) { tick() }

        val state = controller.state.value
        assertEquals(ActionProgressPhase.FAILED, state.phase)
        assertTrue(state.error != null)
        assertNull(finishedExitCode)
    }

    @Test
    fun `dismiss stops polling and hides the dialog`() {
        val controller = controller()
        var calls = 0
        coEvery { mockApi.getActionStatus("hermes-update") } answers {
            calls++
            Response.success(ActionStatusResponse(name = "hermes-update", running = true))
        }

        controller.open()
        controller.markStarted("hermes-update")
        tick()
        val callsAfterFirstPoll = calls

        controller.dismiss()
        assertFalse(controller.state.value.visible)

        repeat(3) { tick() }
        assertEquals(callsAfterFirstPoll, calls)
    }

    @Test
    fun `an HTTP success with ok false shows remediation and never polls`() {
        val controller = controller()
        coEvery { mockApi.updateHermes() } returns
            Response.success(
                ActionResponse(
                    name = "hermes-update",
                    ok = false,
                    message = "Managed by Termux",
                    update_command = "pkg upgrade",
                ),
            )

        controller.startHermesUpdate()
        scope.runCurrent()
        tick()

        val state = controller.state.value
        assertEquals(ActionProgressPhase.FAILED, state.phase)
        assertEquals("Managed by Termux\npkg upgrade", state.error)
        coVerify(exactly = 0) { mockApi.getActionStatus(any(), any(), any()) }
    }

    @Test
    fun `a restart and unrelated completion cannot beat the tracked run receipt`() {
        val controller = controller()
        val otherReceipt =
            UpdateReceiptSummary(actionId = "other-run", finishedAt = "2026-12-07T11:00:01Z", outcome = "success")
        coEvery { mockApi.updateHermes() } returns
            Response.success(ActionResponse(name = "hermes-update", ok = true, action_id = "tracked-run"))
        coEvery { mockApi.getActionStatus("hermes-update", actionId = "tracked-run") } returnsMany
            listOf(
                Response.success(
                    ActionStatusResponse(action_id = "tracked-run", running = true, lines = listOf("updating")),
                ),
                Response.error(404, "dashboard restarting".toResponseBody()),
                Response.success(ActionStatusResponse(running = false, exit_code = null)),
                Response.success(
                    ActionStatusResponse(
                        action_id = "other-run",
                        running = false,
                        exit_code = 0,
                        receipt = otherReceipt,
                        lines = listOf("not from our run"),
                    ),
                ),
                Response.success(
                    ActionStatusResponse(
                        running = false,
                        receipt = otherReceipt.copy(actionId = "tracked-run", postVersion = "0.23.5"),
                    ),
                ),
            )

        controller.startHermesUpdate()
        scope.runCurrent()
        repeat(4) { tick() }
        assertEquals(ActionProgressPhase.RUNNING, controller.state.value.phase)
        assertEquals(listOf("updating"), controller.state.value.lines)
        assertTrue(
            controller.state.value.trailingLines
                .isEmpty(),
        )

        tick()
        assertEquals(ActionProgressPhase.SUCCEEDED, controller.state.value.phase)
        assertTrue("Version: → 0.23.5" in controller.state.value.trailingLines)
    }

    @Test
    fun `unverifiable update times out without claiming failure or success`() {
        val controller = controller()
        coEvery { mockApi.getActionStatus("hermes-update", actionId = "lost") } returns
            Response.success(
                ActionStatusResponse(
                    running = false,
                    receipt = UpdateReceiptSummary(actionId = "lost", outcome = "running"),
                ),
            )

        controller.open()
        controller.markStarted("hermes-update", "lost")
        repeat(19) { tick() }
        assertEquals(ActionProgressPhase.RUNNING, controller.state.value.phase)
        tick()
        assertEquals(ActionProgressPhase.UNKNOWN, controller.state.value.phase)
        assertNull(finishedExitCode)
    }

    @Test
    fun `confirmation blocks an inconclusive check and submits only a confirmed offer`() {
        val updates = HermesUpdateController(scope)
        coEvery { mockApi.checkHermesUpdate(force = true) } returnsMany
            listOf(
                Response.success(UpdateCheckResponse(can_apply = true, update_available = false)),
                Response.success(
                    UpdateCheckResponse(can_apply = true, update_available = true, rollback_to = "0.23.5"),
                ),
            )
        coEvery { mockApi.updateHermes() } returns
            Response.success(ActionResponse(ok = false, message = "Stopped by server"))

        updates.openConfirmation()
        assertEquals(HermesUpdateConfirmation.Checking, updates.confirmation.value)
        updates.applyConfirmedUpdate()
        scope.runCurrent()
        updates.applyConfirmedUpdate()
        coVerify(exactly = 0) { mockApi.updateHermes() }
        updates.closeConfirmation()

        updates.openConfirmation()
        scope.runCurrent()
        val checked = updates.confirmation.value as HermesUpdateConfirmation.Checked
        assertEquals("0.23.5", checked.info.rollback_to)
        updates.applyConfirmedUpdate()
        scope.runCurrent()
        coVerify(exactly = 1) { mockApi.updateHermes() }
        assertNull(updates.confirmation.value)
    }

    @Test
    fun `an offer checked on one connection cannot update a replacement connection`() {
        val updates = HermesUpdateController(scope)
        coEvery { mockApi.checkHermesUpdate(force = true) } returns
            Response.success(UpdateCheckResponse(update_available = true, can_apply = true))
        updates.openConfirmation()
        scope.runCurrent()

        val replacement = mockk<HermesApiService>(relaxed = true)
        every { ApiClient.hermesApi } returns replacement
        updates.applyConfirmedUpdate()
        scope.runCurrent()

        assertEquals(ActionProgressPhase.FAILED, updates.progress.state.value.phase)
        coVerify(exactly = 0) { mockApi.updateHermes() }
        coVerify(exactly = 0) { replacement.updateHermes() }
    }

    @Test
    fun `onFinished is not called when dismissed mid-run`() {
        val controller = controller()
        coEvery { mockApi.getActionStatus("hermes-update") } returns
            Response.success(ActionStatusResponse(name = "hermes-update", running = true))

        controller.open()
        controller.markStarted("hermes-update")
        tick()
        controller.dismiss()
        repeat(3) { tick() }

        assertNull(finishedExitCode)
    }

    @Test
    fun `waiting for idle surfaces active work and hides cancel past commit`() {
        val controller = controller()
        val blocker =
            UpdateActiveWorkUnit(
                kind = "chat",
                session_id = "sess-42",
                title = "Long refactor",
                waiting_for_user = true,
            )
        coEvery { mockApi.getActionStatus("hermes-update", actionId = "act-1") } returnsMany
            listOf(
                Response.success(
                    ActionStatusResponse(
                        name = "hermes-update",
                        action_id = "act-1",
                        running = true,
                        waiting_for_idle = true,
                        can_cancel = true,
                        wait_remaining_s = 24.2,
                        active_work = listOf(blocker),
                    ),
                ),
                Response.success(
                    ActionStatusResponse(
                        name = "hermes-update",
                        action_id = "act-1",
                        running = true,
                        waiting_for_idle = false,
                        can_cancel = false,
                    ),
                ),
                Response.success(
                    ActionStatusResponse(
                        name = "hermes-update",
                        action_id = "act-1",
                        running = false,
                        exit_code = 0,
                    ),
                ),
            )

        controller.open()
        controller.markStarted("hermes-update", actionId = "act-1")

        tick()
        val waiting = controller.state.value
        assertEquals(ActionProgressPhase.WAITING_FOR_IDLE, waiting.phase)
        assertTrue(waiting.canCancel)
        assertEquals(25, waiting.waitRemainingSeconds)
        assertEquals(listOf(blocker), waiting.activeWork)

        tick()
        val applying = controller.state.value
        assertEquals(ActionProgressPhase.RUNNING, applying.phase)
        assertFalse(applying.canCancel)
        assertNull(applying.waitRemainingSeconds)
        assertTrue(applying.activeWork.isEmpty())

        tick()
        assertEquals(ActionProgressPhase.SUCCEEDED, controller.state.value.phase)
        assertFalse(controller.state.value.canCancel)
    }

    @Test
    fun `safe pre-commit cancel transitions through cancelling to cancelled`() {
        val controller = controller()
        coEvery { mockApi.getActionStatus("hermes-update", actionId = "act-2") } returnsMany
            listOf(
                Response.success(
                    ActionStatusResponse(
                        name = "hermes-update",
                        action_id = "act-2",
                        running = true,
                        waiting_for_idle = true,
                        can_cancel = true,
                    ),
                ),
                Response.success(
                    ActionStatusResponse(
                        name = "hermes-update",
                        action_id = "act-2",
                        running = true,
                        cancelling = true,
                        can_cancel = false,
                    ),
                ),
                Response.success(
                    ActionStatusResponse(
                        name = "hermes-update",
                        action_id = "act-2",
                        running = false,
                        cancelled = true,
                        exit_code = 130,
                    ),
                ),
            )
        coEvery { mockApi.cancelHermesUpdate(CancelHermesUpdateRequest(action_id = "act-2")) } returns
            Response.success(CancelUpdateResponse(ok = true, cancelled = true, pending_exit = true))

        controller.open()
        controller.markStarted("hermes-update", actionId = "act-2")
        tick()
        assertEquals(ActionProgressPhase.WAITING_FOR_IDLE, controller.state.value.phase)

        controller.cancelUpdate()
        scope.runCurrent()
        assertEquals(ActionProgressPhase.CANCELLING, controller.state.value.phase)
        assertFalse(controller.state.value.canCancel)

        tick()
        assertEquals(ActionProgressPhase.CANCELLING, controller.state.value.phase)

        tick()
        assertEquals(ActionProgressPhase.CANCELLED, controller.state.value.phase)
        assertFalse(controller.state.value.canCancel)
    }

    @Test
    fun `cancel rejected past commit hides cancel and keeps polling`() {
        val controller = controller()
        coEvery { mockApi.getActionStatus("hermes-update", actionId = "act-3") } returns
            Response.success(
                ActionStatusResponse(
                    name = "hermes-update",
                    action_id = "act-3",
                    running = true,
                    waiting_for_idle = true,
                    can_cancel = true,
                ),
            )
        coEvery { mockApi.cancelHermesUpdate(CancelHermesUpdateRequest(action_id = "act-3")) } returns
            Response.success(CancelUpdateResponse(ok = true, cancelled = false))

        controller.open()
        controller.markStarted("hermes-update", actionId = "act-3")
        tick()

        controller.cancelUpdate()
        scope.runCurrent()
        assertFalse(controller.state.value.canCancel)
        assertTrue(
            controller.state.value.cancelError
                ?.contains("no longer be cancelled") == true,
        )
    }

    @Test
    fun `preflight loads active work and tolerates legacy 404`() {
        val updates = HermesUpdateController(scope)
        val unit = UpdateActiveWorkUnit(kind = "chat", session_id = "s-1", title = "Deploy check")
        coEvery { mockApi.checkHermesUpdate(force = true) } returns
            Response.success(UpdateCheckResponse(update_available = true, can_apply = true))
        coEvery { mockApi.getUpdateActiveWork() } returns
            Response.success(UpdateActiveWorkResponse(active_work = listOf(unit), count = 1))

        updates.openConfirmation()
        scope.runCurrent()
        val checked = updates.confirmation.value as HermesUpdateConfirmation.Checked
        assertEquals(listOf(unit), checked.activeWork)

        updates.closeConfirmation()
        coEvery { mockApi.getUpdateActiveWork() } returns
            Response.error(404, "not found".toResponseBody())
        updates.openConfirmation()
        scope.runCurrent()
        val legacyChecked = updates.confirmation.value as HermesUpdateConfirmation.Checked
        assertTrue(legacyChecked.activeWork.isEmpty())
    }
}
