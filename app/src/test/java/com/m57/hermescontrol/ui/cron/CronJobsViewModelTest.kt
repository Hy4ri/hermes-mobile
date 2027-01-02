package com.m57.hermescontrol.ui.cron

import android.app.Application
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.CronBlueprint
import com.m57.hermescontrol.data.model.CronBlueprintField
import com.m57.hermescontrol.data.model.CronBlueprintListResponse
import com.m57.hermescontrol.data.model.CronCancelResult
import com.m57.hermescontrol.data.model.CronJob
import com.m57.hermescontrol.data.model.DeliveryTarget
import com.m57.hermescontrol.data.model.DeliveryTargetsResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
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

@OptIn(ExperimentalCoroutinesApi::class)
class CronJobsViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val mockApi = mockk<HermesApiService>(relaxed = true)
    private val mockApp = mockk<Application>(relaxed = true)

    private val morningBrief =
        CronBlueprint(
            key = "morning-brief",
            title = "Morning briefing",
            description = "A short daily briefing.",
            fields =
                listOf(
                    CronBlueprintField(
                        name = "time",
                        type = "time",
                        label = "What time?",
                        default = JsonPrimitive("08:00"),
                        help = "24h local time, e.g. 08:00",
                    ),
                    CronBlueprintField(
                        name = "deliver",
                        type = "enum",
                        label = "Where to deliver?",
                        default = JsonPrimitive("origin"),
                        options = listOf("origin", "local", "telegram"),
                        strict = false,
                    ),
                ),
        )

    private fun createViewModel(): CronJobsViewModel {
        val vm = CronJobsViewModel(mockApp)
        vm.ioDispatcher = testDispatcher
        testDispatcher.scheduler.advanceUntilIdle()
        return vm
    }

    private fun settle() {
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private fun stubEditorData() {
        coEvery { mockApi.getCronBlueprints() } returns
            Response.success(CronBlueprintListResponse(blueprints = listOf(morningBrief)))
        coEvery { mockApi.getCronDeliveryTargets() } returns
            Response.success(
                DeliveryTargetsResponse(
                    targets =
                        listOf(
                            DeliveryTarget(id = "local", name = "Local (save only)", home_target_set = true),
                            DeliveryTarget(id = "telegram", name = "Telegram", home_target_set = true),
                        ),
                ),
            )
        coEvery { mockApi.getCronJobs() } returns Response.success(emptyList())
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkObject(ApiClient)
        every { ApiClient.hermesApi } returns mockApi
        every { mockApp.getString(com.m57.hermescontrol.R.string.cron_stop_requested) } returns
            "Stop requested for running job"
        every { mockApp.getString(com.m57.hermescontrol.R.string.cron_stop_nothing_to_stop) } returns
            "No run of this job is in flight"
        every { mockApp.getString(eq(com.m57.hermescontrol.R.string.cron_stop_failed), any()) } answers {
            val err = secondArg<Array<out Any>>().firstOrNull() ?: ""
            "Failed to stop job: $err"
        }
        every { mockApp.getString(com.m57.hermescontrol.R.string.cron_edit_error_grace_minutes) } returns
            "Grace window must be a whole number between 0 and 1440 minutes"
        stubEditorData()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `new job editor loads templates and lets the user override or discard blueprint defaults`() {
        val vm = createViewModel()
        vm.openNewJobDialog()
        settle()

        val editor = vm.uiState.value.editorState
        assertTrue(editor.isOpen)
        assertTrue(editor.isNew)
        assertEquals(listOf("morning-brief"), editor.blueprints.map { it.key })
        assertEquals(listOf("local", "telegram"), editor.deliveryTargets.map { it.id })
        assertEquals(listOf("origin", "local", "telegram"), editor.deliveryOptions)

        vm.selectBlueprint("morning-brief")
        val selected = vm.uiState.value.editorState
        assertEquals("morning-brief", selected.selectedBlueprintKey)
        assertEquals(mapOf("time" to "08:00", "deliver" to "origin"), selected.blueprintValues)
        assertEquals("Morning briefing", selected.selectedBlueprint?.title)

        vm.updateBlueprintValue("time", "09:30")
        assertEquals(mapOf("time" to "09:30", "deliver" to "origin"), vm.uiState.value.editorState.blueprintValues)

        vm.selectBlueprint(null)
        assertNull(vm.uiState.value.editorState.selectedBlueprintKey)
        assertTrue(
            vm.uiState.value.editorState.blueprintValues
                .isEmpty(),
        )
    }

    @Test
    fun `saveEditor blueprint validation error surfaces backend detail`() {
        val vm = createViewModel()
        vm.openNewJobDialog()
        settle()
        vm.selectBlueprint("morning-brief")
        coEvery { mockApi.instantiateBlueprint(any()) } returns
            Response.error(422, """{"detail":"invalid time '25:00' - use HH:MM (24h)"}""".toResponseBody())

        vm.saveEditor()
        settle()

        assertEquals(R.string.cron_save_failed, vm.uiState.value.editorState.toastRes)
        assertTrue(
            vm.uiState.value.editorState.toastArgs
                .any { it.toString().contains("invalid time '25:00'") },
        )
        assertFalse(vm.uiState.value.editorState.isSaving)
    }

    @Test
    fun `cron job deletion requires a current confirmed target`() {
        val vm = createViewModel()
        val job = CronJob(id = "j-del", name = "Doomed")
        vm.confirmDeleteJob()
        settle()
        assertNull(vm.uiState.value.deleteTarget)

        vm.requestDeleteJob(job)
        assertEquals(job, vm.uiState.value.deleteTarget)
        coVerify(exactly = 0) { mockApi.deleteCronJob(any()) }

        vm.dismissDeleteDialog()
        vm.confirmDeleteJob()
        settle()
        assertNull(vm.uiState.value.deleteTarget)
        coVerify(exactly = 0) { mockApi.deleteCronJob(any()) }

        vm.requestDeleteJob(job)
        vm.confirmDeleteJob()
        settle()
        assertNull(vm.uiState.value.deleteTarget)
        coVerify(exactly = 1) { mockApi.deleteCronJob("j-del") }
    }

    @Test
    fun `monitor update failure rolls back the created job`() {
        val vm = createViewModel()
        vm.openNewJobDialog()
        settle()
        vm.updateEditorField("name", "Watch job")
        vm.updateEditorField("schedule", "every 10m")
        vm.updateEditorField("prompt", "Run it")
        vm.setMonitorMode("url")
        vm.updateEditorField("monitor_url", "https://example.com/status")
        val created = CronJob(id = "j5", name = "Watch job")
        coEvery { mockApi.createCronJob(any()) } returns Response.success(created)
        coEvery { mockApi.updateCronJob(eq("j5"), any()) } returns
            Response.error(
                400,
                """{"detail":"monitor_script and monitor_url are mutually exclusive"}""".toResponseBody(),
            )
        coEvery { mockApi.deleteCronJob(eq("j5")) } returns Response.success(Unit)

        vm.saveEditor()
        settle()

        coVerify { mockApi.deleteCronJob("j5") }
        assertTrue(vm.uiState.value.editorState.isOpen)
        assertEquals(R.string.cron_save_failed, vm.uiState.value.editorState.toastRes)
    }

    // ── Cron loading and mutations ──────────────────────────────────────

    @Test
    fun `pauseCronJob HTTP error reverts state and surfaces toast error`() {
        val job = CronJob("id1", "Job 1", null, "active", null, null)
        coEvery { mockApi.getCronJobs() } returns Response.success(listOf(job))
        coEvery { mockApi.pauseCronJob("id1") } returns Response.error<Unit>(500, "".toResponseBody(null))

        val vm = createViewModel()
        vm.loadCronJobs()
        settle()

        vm.pauseCronJob("id1")
        settle()

        assertEquals(
            "active",
            vm.uiState.value.jobs[0]
                .state,
        )
        assertEquals(R.string.cron_pause_failed, vm.uiState.value.toastRes)
        assertTrue(
            vm.uiState.value.toastArgs
                .any { it.toString().contains("HTTP 500") },
        )
    }

    @Test
    fun `deleteCronJob HTTP error reverts state and surfaces toast error`() {
        val job = CronJob("id1", "Job 1", null, null, null, null)
        coEvery { mockApi.getCronJobs() } returns Response.success(listOf(job))
        coEvery { mockApi.deleteCronJob("id1") } returns Response.error<Unit>(500, "".toResponseBody(null))

        val vm = createViewModel()
        vm.loadCronJobs()
        settle()

        vm.deleteCronJob("id1")
        settle()

        assertEquals(1, vm.uiState.value.jobs.size)
        assertEquals(R.string.cron_delete_failed, vm.uiState.value.toastRes)
        assertTrue(
            vm.uiState.value.toastArgs
                .any { it.toString().contains("HTTP 500") },
        )
    }

    @Test
    fun `stopCronJob guards against duplicate in-flight calls`() {
        val vm = createViewModel()
        coEvery { mockApi.cancelCronJob("job-dup") } returns
            Response.success(
                CronCancelResult(
                    cancelled = true,
                    execution_id = "e-1",
                    job_id = "job-dup",
                ),
            )
        coEvery { mockApi.getCronJobs() } returns Response.success(emptyList())

        vm.stopCronJob("job-dup")
        // Calling again while job-dup is in stoppingJobIds should be a no-op
        vm.stopCronJob("job-dup")
        settle()

        coVerify(exactly = 1) { mockApi.cancelCronJob("job-dup") }
    }

    @Test
    fun `stopCronJob surfaces gateway detail when not cancelled instead of generic fallback`() {
        val vm = createViewModel()
        coEvery { mockApi.cancelCronJob("job-detail") } returns
            Response.success(
                CronCancelResult(
                    cancelled = false,
                    job_id = "job-detail",
                    detail = "Job is not running",
                ),
            )
        coEvery { mockApi.cancelCronJob("job-empty") } returns
            Response.success(
                CronCancelResult(
                    cancelled = false,
                    job_id = "job-empty",
                    detail = null,
                ),
            )
        coEvery { mockApi.getCronJobs() } returns Response.success(emptyList())

        vm.stopCronJob("job-detail")
        settle()

        assertEquals(0, vm.uiState.value.toastRes)
        assertEquals(emptyList<Any>(), vm.uiState.value.toastArgs)
        assertEquals("Job is not running", vm.uiState.value.toastMessage)

        vm.stopCronJob("job-empty")
        settle()

        assertEquals(R.string.cron_stop_nothing_to_stop, vm.uiState.value.toastRes)
        assertEquals(null, vm.uiState.value.toastMessage)
    }

    @Test
    fun `invalid cron grace intervals keep the editor open and never submit`() {
        val vm = createViewModel()
        vm.openNewJobDialog()
        settle()
        vm.updateEditorField("name", "Test")
        vm.updateEditorField("schedule", "0 0 * * *")
        vm.updateEditorField("prompt", "Run it")

        for (value in listOf("abc", "1.5", "-5", "1441", "99999999999999999999")) {
            vm.updateEditorField("grace_minutes", value)
            vm.saveEditor()
            settle()

            coVerify(exactly = 0) { mockApi.createCronJob(any()) }
            coVerify(exactly = 0) { mockApi.updateCronJob(any(), any()) }
            assertTrue(value, vm.uiState.value.editorState.isOpen)
            assertEquals(
                value,
                R.string.cron_edit_error_grace_minutes,
                vm.uiState.value.editorState.toastRes,
            )
        }
    }
}
