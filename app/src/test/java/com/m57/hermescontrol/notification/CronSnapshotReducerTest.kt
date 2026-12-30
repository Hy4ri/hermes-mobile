package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.model.CronJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CronSnapshotReducerTest {
    @Test
    fun `first snapshot baselines silently and never re-alerts baselined pending runs`() {
        val initial =
            CronSnapshotReducer.reduce(
                priorState = null,
                jobs =
                    listOf(
                        job(id = "a", lastRunAt = "2026-11-22T22:00:00Z", status = "ok"),
                        job(id = "b", lastRunAt = "2026-11-22T22:05:00Z", status = "running"),
                    ),
            )
        assertEquals(emptyList<CronRunAlert>(), initial.alerts)
        assertEquals(2, initial.state.jobs.size)

        // Same timestamp becoming terminal for a first-enable baselined job must not alert.
        val after =
            CronSnapshotReducer.reduce(
                priorState = initial.state,
                jobs =
                    listOf(
                        job(id = "a", lastRunAt = "2026-11-22T22:00:00Z", status = "ok"),
                        job(id = "b", lastRunAt = "2026-11-22T22:05:00Z", status = "ok"),
                    ),
            )
        assertEquals(emptyList<CronRunAlert>(), after.alerts)
    }

    @Test
    fun `newly observed runs alert once and ignore duplicates or out-of-order timestamps`() {
        val base =
            CronSnapshotReducer.reduce(
                priorState = null,
                jobs = listOf(job(id = "report", lastRunAt = "2026-11-22T22:00:00Z", status = "ok")),
            )

        val newer =
            CronSnapshotReducer.reduce(
                priorState = base.state,
                jobs = listOf(job(id = "report", lastRunAt = "2026-11-23T01:01:00+03:00", status = "error")),
            )
        assertEquals(
            listOf(CronRunAlert("report", "Triage", CronRunOutcome.Failed, Instant.parse("2026-11-22T22:01:00Z"))),
            newer.alerts,
        )

        // Equivalent UTC instant, older instant, and name edit must not re-alert or regress.
        val dupAndOlder =
            CronSnapshotReducer.reduce(
                priorState = newer.state,
                jobs =
                    listOf(
                        job(id = "report", name = "Renamed", lastRunAt = "2026-11-22T22:01:00Z", status = "error"),
                    ),
            )
        assertEquals(emptyList<CronRunAlert>(), dupAndOlder.alerts)

        val older =
            CronSnapshotReducer.reduce(
                priorState = dupAndOlder.state,
                jobs = listOf(job(id = "report", lastRunAt = "2026-11-22T21:00:00Z", status = "ok")),
            )
        assertEquals(emptyList<CronRunAlert>(), older.alerts)
        assertEquals(
            Instant.parse("2026-11-22T22:01:00Z"),
            older.state.jobs["report"]?.lastRunAt,
        )
    }

    @Test
    fun `pending outcome on newly observed run alerts once when it becomes terminal`() {
        val base =
            CronSnapshotReducer.reduce(
                priorState = null,
                jobs = listOf(job(id = "a", lastRunAt = "2026-11-22T22:00:00Z", status = "ok")),
            )

        val pending =
            CronSnapshotReducer.reduce(
                priorState = base.state,
                jobs = listOf(job(id = "a", lastRunAt = "2026-11-22T22:10:00Z", status = "pending")),
            )
        assertEquals(emptyList<CronRunAlert>(), pending.alerts)

        val resolved =
            CronSnapshotReducer.reduce(
                priorState = pending.state,
                jobs = listOf(job(id = "a", lastRunAt = "2026-11-22T22:10:00Z", status = "delivery_failed")),
            )
        assertEquals(
            listOf(CronRunAlert("a", "Triage", CronRunOutcome.DeliveryFailed, Instant.parse("2026-11-22T22:10:00Z"))),
            resolved.alerts,
        )

        // Never ring twice for the same timestamp.
        val repeated =
            CronSnapshotReducer.reduce(
                priorState = resolved.state,
                jobs = listOf(job(id = "a", lastRunAt = "2026-11-22T22:10:00Z", status = "delivery_failed")),
            )
        assertEquals(emptyList<CronRunAlert>(), repeated.alerts)
    }

    @Test
    fun `absent jobs are not inferred and invalid or skipped jobs are silent`() {
        val base =
            CronSnapshotReducer.reduce(
                priorState = null,
                jobs = listOf(job(id = "a", lastRunAt = "2026-11-22T22:00:00Z", status = "ok")),
            )

        val next =
            CronSnapshotReducer.reduce(
                priorState = base.state,
                jobs =
                    listOf(
                        job(id = " ", lastRunAt = "2026-11-22T22:05:00Z", status = "ok"),
                        job(id = "unknown", lastRunAt = "2026-11-22T22:05:00Z", status = "ok"),
                        job(id = "bad_ts", lastRunAt = "not-a-timestamp", status = "ok"),
                        job(id = "skipped", lastRunAt = "2026-11-22T22:05:00Z", status = "no_change"),
                    ),
            )
        assertEquals(emptyList<CronRunAlert>(), next.alerts)
        assertTrue("a" in next.state.jobs)
        assertTrue("unknown" !in next.state.jobs)
        assertTrue("bad_ts" !in next.state.jobs)
    }

    @Test
    fun `bounded tracking evicts oldest timestamps deterministically`() {
        val base =
            CronSnapshotReducer.reduce(
                priorState = null,
                jobs =
                    listOf(
                        job(id = "old", lastRunAt = "2026-11-22T20:00:00Z", status = "ok"),
                        job(id = "mid", lastRunAt = "2026-11-22T21:00:00Z", status = "ok"),
                    ),
                maxTrackedJobs = 2,
            )

        val next =
            CronSnapshotReducer.reduce(
                priorState = base.state,
                jobs =
                    listOf(
                        job(id = "new", lastRunAt = "2026-11-22T22:00:00Z", status = "ok"),
                    ),
                maxTrackedJobs = 2,
            )
        assertEquals(setOf("mid", "new"), next.state.jobs.keys)
        assertEquals(
            listOf(CronRunAlert("new", "Triage", CronRunOutcome.Completed, Instant.parse("2026-11-22T22:00:00Z"))),
            next.alerts,
        )

        // Evicted job reappearing with its old timestamp must not replay an alert.
        val replayed =
            CronSnapshotReducer.reduce(
                priorState = next.state,
                jobs =
                    listOf(
                        job(id = "old", lastRunAt = "2026-11-22T20:00:00Z", status = "ok"),
                        job(id = "mid", lastRunAt = "2026-11-22T21:00:00Z", status = "ok"),
                        job(id = "new", lastRunAt = "2026-11-22T22:00:00Z", status = "ok"),
                    ),
                maxTrackedJobs = 2,
            )
        assertEquals(emptyList<CronRunAlert>(), replayed.alerts)
    }

    @Test
    fun `codec round-trips state and rejects corrupt or unsupported payloads`() {
        val state =
            CronSnapshotReducer
                .reduce(
                    priorState = null,
                    jobs =
                        listOf(
                            job(id = "a", lastRunAt = "2026-11-22T22:00:00Z", status = "ok"),
                            job(id = "b", lastRunAt = "2026-11-22T22:01:00Z", status = "error"),
                        ),
                ).state

        val encoded = CronSnapshotStateCodec.encode(state)
        val decoded = CronSnapshotStateCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(state, decoded)

        assertNull(CronSnapshotStateCodec.decode(null))
        assertNull(CronSnapshotStateCodec.decode("   "))
        assertNull(CronSnapshotStateCodec.decode("{not json"))
        assertNull(CronSnapshotStateCodec.decode("""{"v":999,"jobs":{}}"""))
        // Version 1 may lack runs that older Android versions skipped, so it must be baselined again.
        assertNull(CronSnapshotStateCodec.decode("""{"v":1,"jobs":{}}"""))
    }

    private fun job(
        id: String,
        name: String = "Triage",
        lastRunAt: String? = null,
        status: String? = null,
    ): CronJob =
        CronJob(
            id = id,
            name = name,
            last_run_at = lastRunAt,
            last_run_status = status,
        )
}
