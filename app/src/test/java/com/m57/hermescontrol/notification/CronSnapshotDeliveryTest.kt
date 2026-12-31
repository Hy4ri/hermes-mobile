package com.m57.hermescontrol.notification

import android.content.Context
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.NotificationCheckpointEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryState
import com.m57.hermescontrol.data.model.CronJob
import com.m57.hermescontrol.data.ws.contract.InboxItem
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CronSnapshotDeliveryTest {
    @Test
    fun bothReadersShareTheCheckpointAcrossRestartAndReenable() =
        runBlocking {
            val context = mockk<Context>()
            val dao = mockk<NotificationDeliveryDao>()
            val owner = DataScope("gateway", "https://agent.example", "default", 1)
            val checkpoints = mutableMapOf<List<String>, NotificationCheckpointEntity>()
            val ledger = mutableMapOf<String, NotificationDeliveryEntity>()
            val posts = mutableListOf<CronRunOutcome>()
            var revision = "first"
            var eligible = true

            coEvery { dao.getCheckpoint(any(), any(), any()) } answers {
                checkpoints[listOf(firstArg(), secondArg(), thirdArg())]
            }
            coEvery { dao.recordEventsAndCheckpoint(any(), any()) } answers {
                val checkpoint = secondArg<NotificationCheckpointEntity>()
                checkpoints[listOf(checkpoint.scopeKey, checkpoint.epoch, checkpoint.streamKey)] = checkpoint
                firstArg<List<NotificationDeliveryEntity>>().map {
                    if (ledger.putIfAbsent(it.sourceKey, it) == null) 1L else -1L
                }
            }
            coEvery { dao.getDeliveriesByState(any(), any(), NotificationDeliveryState.PENDING) } answers {
                ledger.values.filter {
                    it.scopeKey == firstArg<String>() &&
                        it.state == NotificationDeliveryState.PENDING
                }
            }
            coEvery { dao.insertIgnore(any()) } returns -1L
            coEvery { dao.transitionState(any(), any(), any(), any(), any()) } answers {
                val row = ledger[arg<String>(2)]
                if (row != null && row.state == arg<String>(3)) {
                    ledger[row.sourceKey] = row.copy(state = arg(4))
                    1
                } else {
                    0
                }
            }

            fun reader() =
                CronSnapshotDelivery(
                    { dao },
                    { "enrollment" },
                    { revision },
                    NotificationDeliveryCoordinator({ dao }, { "enrollment" }),
                )

            fun snapshot(
                minute: String,
                status: String,
            ) = listOf(CronJob("daily", "Daily", last_run_at = "2026-12-04T20:$minute:00Z", last_run_status = status))

            suspend fun refresh(
                reader: CronSnapshotDelivery,
                scope: DataScope = owner,
                load: suspend () -> List<CronJob>?,
            ) = reader.refreshAndDeliver(context, scope, { eligible }, load) {
                posts += it.outcome
                true
            }

            val selected = reader()
            assertTrue(refresh(selected) { snapshot("00", "ok") })
            assertFalse(refresh(selected) { null })
            assertFalse(
                refresh(selected) {
                    eligible = false
                    snapshot("03", "ok")
                },
            )
            eligible = true
            val detached = reader()
            assertTrue(refresh(detached, owner.copy(inMemoryAuthGeneration = 2)) { snapshot("02", "delivery_failed") })
            assertTrue(refresh(selected) { snapshot("02", "ok") })
            assertEquals(listOf(CronRunOutcome.DeliveryFailed), posts)
            revision = "enabled-again"
            assertTrue(refresh(reader()) { snapshot("03", "ok") })
            assertEquals(listOf(CronRunOutcome.DeliveryFailed), posts)
            assertEquals(1, checkpoints.size)
        }

    @Test
    fun completedRunCarriesItsInboxItemAndFailedRunDoesNotAsk() =
        runBlocking {
            val dao = mockk<NotificationDeliveryDao>()
            val checkpoints = mutableMapOf<String, NotificationCheckpointEntity>()
            val ledger = mutableMapOf<String, NotificationDeliveryEntity>()
            coEvery { dao.getCheckpoint(any(), any(), any()) } answers { checkpoints[thirdArg()] }
            coEvery { dao.recordEventsAndCheckpoint(any(), any()) } answers {
                secondArg<NotificationCheckpointEntity>().let { checkpoints[it.streamKey] = it }
                firstArg<List<NotificationDeliveryEntity>>().map {
                    if (ledger.putIfAbsent(it.sourceKey, it) ==
                        null
                    ) {
                        1L
                    } else {
                        -1L
                    }
                }
            }
            coEvery { dao.getDeliveriesByState(any(), any(), NotificationDeliveryState.PENDING) } answers {
                ledger.values.filter { it.state == NotificationDeliveryState.PENDING }
            }
            coEvery { dao.insertIgnore(any()) } returns -1L
            coEvery { dao.transitionState(any(), any(), any(), any(), any()) } answers {
                val row = ledger[arg<String>(2)]
                if (row != null && row.state == arg<String>(3)) {
                    ledger[row.sourceKey] = row.copy(state = arg(4))
                    1
                } else {
                    0
                }
            }
            val reader =
                CronSnapshotDelivery(
                    { dao },
                    { "enrollment" },
                    { "rev" },
                    NotificationDeliveryCoordinator({ dao }, { "enrollment" }),
                )
            val owner = DataScope("gateway", "https://agent.example", "default", 1)
            val posted = mutableListOf<CronRunAlert>()
            val asked = mutableListOf<String>()

            suspend fun refresh(vararg jobs: CronJob) =
                reader.refreshAndDeliver(
                    context = mockk(),
                    owner = owner,
                    isEligible = { true },
                    loadJobs = { jobs.toList() },
                    inboxItemFor = { alert ->
                        asked += alert.jobId
                        val id = alert.jobId
                        InboxItem("item-for-$id", id, "", 0.0, "said by $id", unread = true, running = false)
                    },
                ) {
                    posted += it
                    true
                }

            fun run(
                id: String,
                time: String,
                status: String,
            ) = CronJob(id, id, last_run_at = "2026-12-28T$time:00Z", last_run_status = status)

            refresh(run("ok-job", "14:00", "ok"))
            assertEquals(emptyList<CronRunAlert>(), posted)
            // Several runs in one refresh, seen again by the next one, and a failure after a success.
            repeat(2) {
                refresh(run("ok-job", "14:31", "ok"), run("ok-2", "14:31", "ok"), run("bad-job", "14:31", "error"))
            }
            refresh(run("ok-job", "14:36", "error"))

            assertEquals(
                listOf(
                    Triple("ok-job", "item-for-ok-job", "said by ok-job"),
                    Triple("ok-2", "item-for-ok-2", "said by ok-2"),
                    Triple("bad-job", null, null),
                    Triple("ok-job", null, null),
                ),
                posted.map { Triple(it.jobId, it.inboxSessionId, it.preview) },
            )
            assertEquals(listOf("ok-job", "ok-2"), asked)
        }
}
