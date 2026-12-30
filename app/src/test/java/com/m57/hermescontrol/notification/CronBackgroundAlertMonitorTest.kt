package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.model.CronJob
import com.m57.hermescontrol.data.ws.contract.InboxItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class CronBackgroundAlertMonitorTest {
    @Test
    fun `first snapshot is silent and only a newer completion alerts`() {
        val tracker = CronCompletionTracker()

        assertEquals(emptyList<CronRunAlert>(), tracker.observe(listOf(job("2026-11-22T22:00:00Z"))))
        val next = job("2026-11-23T01:01:00+03:00")
        assertEquals(
            listOf(CronRunAlert("report", "Triage", CronRunOutcome.Completed, Instant.parse("2026-11-22T22:01:00Z"))),
            tracker.observe(listOf(next)),
        )
        // An edit, an equivalent timestamp, and an older result are not new runs.
        assertEquals(emptyList<CronRunAlert>(), tracker.observe(listOf(next.copy(name = "Renamed"))))
        assertEquals(emptyList<CronRunAlert>(), tracker.observe(listOf(job("2026-11-22T22:01:00Z"))))
        assertEquals(emptyList<CronRunAlert>(), tracker.observe(listOf(job("2026-11-22T21:00:00Z"))))
    }

    @Test
    fun `new jobs and terminal outcomes are picked up but skipped work is silent`() {
        val tracker = CronCompletionTracker()
        tracker.observe(listOf(job(null)))

        val results =
            tracker.observe(
                listOf(
                    job("2026-11-22T22:00:00Z", "error"),
                    job("2026-11-22T22:01:00.123456Z", "delivery_failed").copy(id = "delivery"),
                    job("2026-11-22T22:02:00Z", "no_change").copy(id = "skipped"),
                    job("bad timestamp").copy(id = "invalid"),
                ),
            )

        assertEquals(
            listOf(
                CronRunAlert("report", "Triage", CronRunOutcome.Failed, Instant.parse("2026-11-22T22:00:00Z")),
                CronRunAlert(
                    "delivery",
                    "Triage",
                    CronRunOutcome.DeliveryFailed,
                    Instant.parse("2026-11-22T22:01:00.123456Z"),
                ),
            ),
            results,
        )
    }

    @Test
    fun `offline checks and failed reads do not replace the baseline`() =
        runTest {
            val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
            var connected = true
            var snapshot: List<CronJob>? = listOf(job("2026-11-22T22:00:00Z"))
            var reads = 0
            val alerts = mutableListOf<CronRunAlert>()
            backgroundScope.launch {
                watchCronCompletions(refreshes, { true }, { connected }, {
                    reads++
                    snapshot
                }, { alerts += it })
            }
            runCurrent()
            refreshes.tryEmit(Unit)
            runCurrent()

            connected = false
            refreshes.tryEmit(Unit)
            runCurrent()
            assertEquals(1, reads)

            connected = true
            snapshot = null
            refreshes.tryEmit(Unit)
            runCurrent()
            assertEquals(2, reads)

            snapshot = listOf(job("2026-11-22T22:01:00Z"))
            repeat(2) {
                refreshes.tryEmit(Unit)
                runCurrent()
            }
            assertEquals(
                listOf(
                    CronRunAlert("report", "Triage", CronRunOutcome.Completed, Instant.parse("2026-11-22T22:01:00Z")),
                ),
                alerts,
            )
        }

    @Test
    fun `an in flight read cannot alert after the owner or opt in changes`() =
        runTest {
            val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
            var enabled = true
            var reads = 0
            val inFlight = CompletableDeferred<List<CronJob>>()
            val alerts = mutableListOf<CronRunAlert>()
            backgroundScope.launch {
                watchCronCompletions(
                    refreshes,
                    canMonitor = { enabled },
                    isConnected = { true },
                    loadJobs = { if (++reads == 1) listOf(job("2026-11-22T22:00:00Z")) else inFlight.await() },
                    notify = { alerts += it },
                )
            }
            runCurrent()
            refreshes.tryEmit(Unit)
            runCurrent()
            refreshes.tryEmit(Unit)
            runCurrent()
            assertEquals(2, reads)

            enabled = false
            inFlight.complete(listOf(job("2026-11-22T22:01:00Z")))
            runCurrent()
            assertEquals(emptyList<CronRunAlert>(), alerts)

            // The unmuted monitor establishes a fresh baseline, not a delayed alert.
            enabled = true
            refreshes.tryEmit(Unit)
            runCurrent()
            assertEquals(emptyList<CronRunAlert>(), alerts)
        }

    @Test
    fun `a run found after a retry pause or hours offline still rings, yesterday's does not`() {
        val now = Instant.parse("2026-12-28T14:31:20Z")
        // Other gateways are retried after up to 15 minutes, plus a few seconds of jitter.
        listOf(16 * 60L, 5 * 3_600L).forEach { assertFalse(isCronAlertSilent(now.minusSeconds(it), now)) }
        assertTrue(isCronAlertSilent(now.minusSeconds(24 * 3_600L), now))
    }

    @Test
    fun `a finished run opens its own Inbox item, not an older one or another job's`() {
        val runAt = Instant.parse("2026-12-28T14:31:20Z")
        val alert = CronRunAlert("report", "Triage", CronRunOutcome.Completed, runAt)
        val at = runAt.epochSecond.toDouble()
        val items =
            listOf(
                item("previous-run", "report", at - 86_400),
                item("this-run", "report", at + 2),
                item("other-job", "digest", at + 1),
            )
        assertEquals("this-run", inboxSessionForRun(items, alert))
        // Still executing, or only an earlier run filed: the alert keeps opening the Cron list.
        assertNull(inboxSessionForRun(listOf(item("this-run", "report", at + 2, running = true)), alert))
        assertNull(inboxSessionForRun(listOf(item("previous-run", "report", at - 86_400)), alert))
    }

    @Test
    fun `an earlier run's item inside the window is never taken for this run`() {
        val runAt = Instant.parse("2026-12-28T14:31:20Z")
        val alert = CronRunAlert("every-5m", "Poller", CronRunOutcome.Completed, runAt)
        val at = runAt.epochSecond.toDouble()
        // This run is not filed yet; the run five minutes earlier is.
        assertNull(inboxSessionForRun(listOf(item("five-min-ago", "every-5m", at - 300)), alert))
        // The queue files the item after `last_run_at`, even minutes later when it is backed up.
        assertEquals("queued", inboxSessionForRun(listOf(item("queued", "every-5m", at + 120)), alert))
        // A second or two early (`last_run_at` is cut to whole seconds) is tolerated, a whole minute is not.
        assertEquals("rounded", inboxSessionForRun(listOf(item("rounded", "every-5m", at - 2)), alert))
        assertNull(inboxSessionForRun(listOf(item("minute-early", "every-5m", at - 60)), alert))
    }

    @Test
    fun `only jobs that deliver to the Inbox are looked up`() {
        assertTrue(CronJob(id = "a", name = "A", deliver = "inbox").deliversToInbox())
        assertTrue(CronJob(id = "b", name = "B", deliver = "slack:C1, Inbox").deliversToInbox())
        assertFalse(CronJob(id = "c", name = "C", deliver = "slack:C1").deliversToInbox())
        assertFalse(CronJob(id = "d", name = "D").deliversToInbox())
    }

    private fun item(
        sessionId: String,
        jobId: String,
        deliveredAt: Double,
        running: Boolean = false,
    ) = InboxItem(
        sessionId = sessionId,
        jobId = jobId,
        jobName = jobId,
        deliveredAt = deliveredAt,
        preview = "",
        unread = true,
        running = running,
    )

    private fun job(
        stamp: String?,
        status: String = "ok",
    ): CronJob = CronJob(id = "report", name = "Triage", last_run_at = stamp, last_status = status)
}
