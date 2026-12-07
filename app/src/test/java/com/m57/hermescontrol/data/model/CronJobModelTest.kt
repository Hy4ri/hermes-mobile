package com.m57.hermescontrol.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CronJobModelTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `isRunInFlight returns true when live_execution is present`() {
        val job =
            CronJob(
                id = "j1",
                name = "Test",
                live_execution = CronJobExecution(id = "exec-1", status = "running"),
            )
        assertTrue(job.isRunInFlight)
    }

    @Test
    fun `isRunInFlight returns true when latest_execution is running or claimed`() {
        val runningJob =
            CronJob(
                id = "j2",
                name = "Test",
                latest_execution = CronJobExecution(id = "exec-2", status = "running"),
            )
        assertTrue(runningJob.isRunInFlight)

        val claimedJob =
            CronJob(
                id = "j3",
                name = "Test",
                latest_execution = CronJobExecution(id = "exec-3", status = "claimed"),
            )
        assertTrue(claimedJob.isRunInFlight)
    }

    @Test
    fun `isRunInFlight returns false when idle`() {
        val completedJob =
            CronJob(
                id = "j4",
                name = "Test",
                latest_execution = CronJobExecution(id = "exec-4", status = "completed"),
            )
        assertFalse(completedJob.isRunInFlight)

        val noExecJob =
            CronJob(
                id = "j5",
                name = "Test",
            )
        assertFalse(noExecJob.isRunInFlight)
    }
}
