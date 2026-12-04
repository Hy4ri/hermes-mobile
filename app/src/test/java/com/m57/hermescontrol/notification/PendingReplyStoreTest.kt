package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.NotificationCheckpointEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

class PendingReplyStoreTest {
    private val ownerA = DataScope("a", "https://a.test", AuthManager.DEFAULT_PROFILE_ID, 1)
    private val ownerB = DataScope("b", "https://b.test", AuthManager.DEFAULT_PROFILE_ID, 2)

    private class FakeNotificationDeliveryDao : NotificationDeliveryDao {
        private data class CheckpointKey(
            val scopeKey: String,
            val epoch: String,
            val streamKey: String,
        )

        private val checkpoints = ConcurrentHashMap<CheckpointKey, NotificationCheckpointEntity>()

        var settledThroughTransaction: List<NotificationDeliveryEntity> = emptyList()
            private set

        override suspend fun recordEventsAndCheckpoint(
            events: List<NotificationDeliveryEntity>,
            checkpoint: NotificationCheckpointEntity,
        ): List<Long> {
            settledThroughTransaction = events
            upsertCheckpoint(checkpoint)
            return events.map { 1L }
        }

        override suspend fun insertIgnore(event: NotificationDeliveryEntity): Long = 0L

        override suspend fun insertAllIgnore(events: List<NotificationDeliveryEntity>): List<Long> = emptyList()

        override suspend fun getDelivery(
            scopeKey: String,
            epoch: String,
            sourceKey: String,
        ): NotificationDeliveryEntity? = null

        override suspend fun getDeliveriesByState(
            scopeKey: String,
            epoch: String,
            state: String,
        ): List<NotificationDeliveryEntity> = emptyList()

        override suspend fun transitionState(
            scopeKey: String,
            epoch: String,
            sourceKey: String,
            expectedPreviousState: String,
            newState: String,
        ): Int = 0

        override suspend fun getCheckpoint(
            scopeKey: String,
            epoch: String,
            streamKey: String,
        ): NotificationCheckpointEntity? {
            delay(1)
            return checkpoints[CheckpointKey(scopeKey, epoch, streamKey)]
        }

        override suspend fun upsertCheckpoint(checkpoint: NotificationCheckpointEntity) {
            delay(1)
            checkpoints[CheckpointKey(checkpoint.scopeKey, checkpoint.epoch, checkpoint.streamKey)] = checkpoint
        }

        override suspend fun purgeDeliveriesForScope(scopeKey: String): Int = 0

        override suspend fun purgeCheckpointsForScope(scopeKey: String): Int = 0

        override suspend fun purgeDeliveriesForEpoch(
            scopeKey: String,
            epoch: String,
        ): Int = 0

        override suspend fun purgeCheckpointsForEpoch(
            scopeKey: String,
            epoch: String,
        ): Int = 0

        override suspend fun purgeDeliveriesForEnrollment(epoch: String): Int = 0

        override suspend fun purgeCheckpointsForEnrollment(epoch: String): Int = 0

        override suspend fun pruneAllTerminalDeliveriesBefore(
            terminalStates: List<String>,
            olderThanObservedAt: Long,
        ): Int = 0

        override suspend fun pruneTerminalDeliveriesBefore(
            scopeKey: String,
            epoch: String,
            terminalStates: List<String>,
            olderThanObservedAt: Long,
        ): Int = 0
    }

    @Test
    fun concurrentUpsertsDoNotLoseWrites() =
        runBlocking {
            val dao = FakeNotificationDeliveryDao()
            var now = 1_000L
            val store =
                PendingReplyStore(
                    dao = dao,
                    clock = { now },
                    epochProvider = { "epoch-1" },
                )

            val results =
                (1..8)
                    .map { idx ->
                        async {
                            store.upsert(
                                owner = ownerA,
                                epoch = "epoch-1",
                                sessionId = "session-$idx",
                                admissionId = "admission-$idx",
                            )
                        }
                    }.awaitAll()

            assertTrue(results.all { it })
            val loaded = store.load(ownerA, "epoch-1")
            assertEquals(8, loaded.size)
            assertEquals((1..8).map { "session-$it" }.toSet(), loaded.map { it.sessionId }.toSet())
        }

    @Test
    fun expiryAndRestartPruneExpiredEntriesAndPreserveUnexpired() =
        runBlocking {
            val dao = FakeNotificationDeliveryDao()
            var now = 10_000L
            val storeBeforeRestart =
                PendingReplyStore(
                    dao = dao,
                    clock = { now },
                    epochProvider = { "epoch-1" },
                )

            assertTrue(storeBeforeRestart.upsert(ownerA, "epoch-1", "s1", "a1", expiresAtMs = 15_000L))
            assertTrue(storeBeforeRestart.upsert(ownerA, "epoch-1", "s2", "a2", expiresAtMs = 25_000L))

            now = 20_000L
            val storeAfterRestart =
                PendingReplyStore(
                    dao = dao,
                    clock = { now },
                    epochProvider = { "epoch-1" },
                )

            val loaded = storeAfterRestart.load(ownerA, "epoch-1")
            assertEquals(listOf(PendingReplyEntry("s2", "a2", 25_000L)), loaded)
            assertTrue(storeAfterRestart.remove(ownerA, "epoch-1", "s2", "a2"))
            assertTrue(storeAfterRestart.load(ownerA, "epoch-1").isEmpty())
        }

    @Test
    fun terminalObservationAndAdmissionRemovalUseTheSameTransaction() =
        runBlocking {
            val dao = FakeNotificationDeliveryDao()
            val store = PendingReplyStore(dao, clock = { 1_000L }, epochProvider = { "epoch-1" })
            assertTrue(store.upsert(ownerA, "epoch-1", "chat", "turn"))
            assertTrue(store.remove(ownerA, "epoch-1", "chat", "turn", terminal = true))
            assertTrue(store.load(ownerA, "epoch-1").isEmpty())
            val row = dao.settledThroughTransaction.single()
            assertEquals(replyCompletionSourceKey("chat", "turn"), row.sourceKey)
            assertEquals(NotificationDeliveryState.SUPPRESSED, row.state)
            assertEquals("epoch-1", row.epoch)
        }

    @Test
    fun epochMismatchRejectsReadAndWrite() =
        runBlocking {
            val dao = FakeNotificationDeliveryDao()
            var currentEpoch: String? = "epoch-1"
            val store =
                PendingReplyStore(
                    dao = dao,
                    clock = { 1_000L },
                    epochProvider = { currentEpoch },
                )

            assertTrue(store.upsert(ownerA, "epoch-1", "s1", "a1"))
            assertEquals(1, store.load(ownerA, "epoch-1").size)

            currentEpoch = "epoch-2"
            assertTrue(store.load(ownerA, "epoch-1").isEmpty())
            assertFalse(store.upsert(ownerA, "epoch-1", "s2", "a2"))
            assertFalse(store.remove(ownerA, "epoch-1", "s1", "a1"))

            currentEpoch = "epoch-1"
            assertEquals(1, store.load(ownerA, "epoch-1").size)
        }

    @Test
    fun boundedPerScopeAndLoadAllAcrossOwners() =
        runBlocking {
            val dao = FakeNotificationDeliveryDao()
            val epochs = mapOf(ownerA to "epoch-a", ownerB to "epoch-b")
            val store =
                PendingReplyStore(
                    dao = dao,
                    clock = { 1_000L },
                    epochProvider = { epochs[it] },
                )

            for (i in 1..10) {
                assertTrue(store.upsert(ownerA, "epoch-a", "s-$i", "a-$i"))
            }
            assertTrue(store.upsert(ownerB, "epoch-b", "sb-1", "ab-1"))

            val all = store.loadAll(listOf(ownerA, ownerB))
            assertEquals(2, all.size)
            assertEquals(8, all[ownerA]?.size)
            assertEquals("s-3", all[ownerA]?.first()?.sessionId)
            assertEquals("s-10", all[ownerA]?.last()?.sessionId)
            assertEquals(listOf("sb-1"), all[ownerB]?.map { it.sessionId })
        }
}
