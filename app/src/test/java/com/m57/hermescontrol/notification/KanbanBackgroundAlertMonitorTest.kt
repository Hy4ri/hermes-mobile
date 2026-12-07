package com.m57.hermescontrol.notification

import android.content.Context
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.NotificationCheckpointEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryState
import com.m57.hermescontrol.data.model.KanbanBoard
import com.m57.hermescontrol.data.model.KanbanBoardResponse
import com.m57.hermescontrol.data.model.KanbanBoardsResponse
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.repository.KanbanRepository
import com.m57.hermescontrol.data.ws.KanbanEvent
import com.m57.hermescontrol.data.ws.KanbanEventsClient
import com.m57.hermescontrol.data.ws.KanbanEventsEnvelope
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KanbanBackgroundAlertMonitorTest {
    @Test
    fun `completion maps to completed`() {
        assertEquals(KanbanAlertKind.COMPLETED, kanbanEventAlertKind("completed"))
    }

    @Test
    fun `human-action events map to needs attention`() {
        listOf("blocked", "needs_input", "review_requested", "failed").forEach {
            assertEquals(KanbanAlertKind.NEEDS_ATTENTION, kanbanEventAlertKind(it))
        }
    }

    @Test
    fun `ordinary lifecycle events never notify`() {
        listOf("created", "claimed", "spawned", "heartbeat", "commented", "unblocked", "promoted", "archived")
            .forEach { assertNull(kanbanEventAlertKind(it)) }
    }

    @Test
    fun `kanban notifications setting gates only terminal and attention events`() {
        assertTrue(shouldNotifyKanbanEvent(true, "completed"))
        assertTrue(shouldNotifyKanbanEvent(true, "blocked"))
        assertFalse(shouldNotifyKanbanEvent(false, "completed"))
        assertFalse(shouldNotifyKanbanEvent(false, "failed"))
        assertFalse(shouldNotifyKanbanEvent(true, "heartbeat"))
    }

    @Test
    fun `selectKanbanAlertBoards filters invalid slugs, deduplicates, and caps at 12`() {
        val ids = (1..15).map { "board_$it" } + listOf("board_1", "bad/slug", "../escape")
        val selected = selectKanbanAlertBoards(ids)
        assertEquals(12, selected.size)
        assertFalse(selected.contains("bad/slug"))
        assertFalse(selected.contains("../escape"))
    }

    @Test
    fun `muted startup keeps Room checkpoint current and enabling resumes without restarting`() =
        runBlocking {
            val context = mockk<Context>()
            val repository = mockk<KanbanRepository>()
            val dao = mockk<NotificationDeliveryDao>(relaxed = true)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val connections = Channel<Pair<Long?, (KanbanEventsEnvelope) -> Unit>>(Channel.UNLIMITED)
            val acknowledged = Channel<Long>(Channel.UNLIMITED)
            val owner = DataScope("profile-1", "https://example.com/", "profile-1")
            val enrollment = "epoch-1"
            val scopeKey = owner.persistentKey("notifications")
            var checkpoint = NotificationCheckpointEntity(scopeKey, enrollment, kanbanStreamKey("default"), "42", 100L)
            var enabled = false

            coEvery { dao.getDeliveriesByState(scopeKey, enrollment, NotificationDeliveryState.PENDING) } returns
                emptyList()
            coEvery { dao.getCheckpoint(scopeKey, enrollment, kanbanStreamKey("default")) } answers { checkpoint }
            coEvery { dao.upsertCheckpoint(any()) } answers {
                checkpoint = firstArg()
            }
            coEvery { dao.recordEventAndCheckpoint(any(), any()) } answers {
                checkpoint = secondArg()
                1L
            }
            coEvery { dao.insertIgnore(any()) } returns 1L
            coEvery {
                dao.transitionState(
                    scopeKey,
                    enrollment,
                    any(),
                    NotificationDeliveryState.PENDING,
                    NotificationDeliveryState.CLAIMED,
                )
            } returns 1
            coEvery {
                dao.transitionState(
                    scopeKey,
                    enrollment,
                    any(),
                    NotificationDeliveryState.CLAIMED,
                    NotificationDeliveryState.POSTED,
                )
            } returns 1

            coEvery { repository.getBoards(includeArchived = false) } returns
                NetworkResult.Success(KanbanBoardsResponse(boards = listOf(KanbanBoard(id = "default"))))

            mockkObject(AuthManager)
            mockkConstructor(KanbanEventsClient::class)
            every { AuthManager.currentDataScope() } returns owner
            every { AuthManager.dataScopeFlow } returns MutableStateFlow(owner)
            every { AuthManager.notificationEnrollment(owner) } returns enrollment
            every { AuthManager.isNotifyKanbanAlerts() } answers { enabled }
            every { anyConstructed<KanbanEventsClient>().connect(any(), any(), any(), any(), any(), any()) } answers {
                connections.trySend(thirdArg<Long?>() to arg<(KanbanEventsEnvelope) -> Unit>(3))
            }
            every { anyConstructed<KanbanEventsClient>().acknowledgeCursor(any()) } answers {
                acknowledged.trySend(firstArg<Long>())
            }
            every { anyConstructed<KanbanEventsClient>().disconnect() } just Runs

            val coordinator = NotificationDeliveryCoordinator({ dao }, AuthManager::notificationEnrollment)
            val monitor =
                spyk(KanbanBackgroundAlertMonitor(context, repository, { dao }, coordinator), recordPrivateCalls = true)
            every {
                monitor["notifyTask"](
                    any<DataScope>(),
                    any<String>(),
                    any<String>(),
                    any<String>(),
                    any<Long>(),
                    any<KanbanAlertKind>(),
                )
            } returns true

            try {
                monitor.start(scope)
                val (since, onEvents) = withTimeout(5_000) { connections.receive() }
                assertEquals(42L, since)

                val mutedEvent = KanbanEvent(43, "t_1234abcd", kind = "completed")
                onEvents(KanbanEventsEnvelope(events = listOf(mutedEvent)))
                assertEquals(43L, withTimeout(5_000) { acknowledged.receive() })
                assertEquals("43", checkpoint.cursor)
                verify(exactly = 0) {
                    monitor["notifyTask"](
                        any<DataScope>(),
                        any<String>(),
                        any<String>(),
                        any<String>(),
                        any<Long>(),
                        any<KanbanAlertKind>(),
                    )
                }

                enabled = true
                val liveEvent = KanbanEvent(44, "t_1234abcd", kind = "blocked")
                onEvents(KanbanEventsEnvelope(events = listOf(mutedEvent, liveEvent)))
                // The checkpoint is written before delivery; the cursor is acknowledged after both.
                assertEquals(44L, withTimeout(5_000) { acknowledged.receive() })
                assertEquals("44", checkpoint.cursor)
                verify(exactly = 1) {
                    monitor["notifyTask"](
                        owner,
                        scopeKey,
                        "default",
                        "t_1234abcd",
                        44L,
                        KanbanAlertKind.NEEDS_ATTENTION,
                    )
                }
            } finally {
                monitor.stop()
                scope.cancel()
                unmockkConstructor(KanbanEventsClient::class)
                unmockkObject(AuthManager)
            }
        }

    @Test
    fun `first connection baselines at authorized head and never defaults to 0 when absent`() =
        runBlocking {
            val context = mockk<Context>()
            val repository = mockk<KanbanRepository>()
            val dao = mockk<NotificationDeliveryDao>(relaxed = true)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val connections = Channel<Pair<String, Long?>>(Channel.UNLIMITED)
            val owner = DataScope("profile-1", "https://example.com/", "profile-1")
            val enrollment = "epoch-1"
            val scopeKey = owner.persistentKey("notifications")

            coEvery { dao.getDeliveriesByState(scopeKey, enrollment, NotificationDeliveryState.PENDING) } returns
                emptyList()
            coEvery { dao.getCheckpoint(scopeKey, enrollment, any()) } returns null
            coEvery { repository.getBoards(includeArchived = false) } returns
                NetworkResult.Success(
                    KanbanBoardsResponse(boards = listOf(KanbanBoard(id = "with_head"), KanbanBoard(id = "no_head"))),
                )
            coEvery { repository.getBoard("with_head") } returns
                NetworkResult.Success(KanbanBoardResponse(authorizedLatestEventId = 99L))
            coEvery { repository.getBoard("no_head") } returns
                NetworkResult.Failure(NetworkError.Unknown("unavailable", RuntimeException("unavailable")))

            mockkObject(AuthManager)
            mockkConstructor(KanbanEventsClient::class)
            every { AuthManager.currentDataScope() } returns owner
            every { AuthManager.dataScopeFlow } returns MutableStateFlow(owner)
            every { AuthManager.notificationEnrollment(owner) } returns enrollment
            every { AuthManager.isNotifyKanbanAlerts() } returns true
            every { anyConstructed<KanbanEventsClient>().connect(any(), any(), any(), any(), any(), any()) } answers {
                connections.trySend(secondArg<String>() to thirdArg<Long?>())
            }
            every { anyConstructed<KanbanEventsClient>().disconnect() } just Runs

            val coordinator = NotificationDeliveryCoordinator({ dao }, AuthManager::notificationEnrollment)
            val monitor = KanbanBackgroundAlertMonitor(context, repository, { dao }, coordinator)

            try {
                monitor.start(scope)
                val first = withTimeout(5_000) { connections.receive() }
                assertEquals("with_head" to 99L, first)
                assertTrue(connections.tryReceive().isFailure)
                coVerify(exactly = 1) {
                    dao.upsertCheckpoint(match { it.streamKey == kanbanStreamKey("with_head") && it.cursor == "99" })
                }
            } finally {
                monitor.stop()
                scope.cancel()
                unmockkConstructor(KanbanEventsClient::class)
                unmockkObject(AuthManager)
            }
        }

    @Test
    fun `reattach emits durable pending events and does not repeat after protected crash`() =
        runBlocking {
            val context = mockk<Context>()
            val repository = mockk<KanbanRepository>()
            val dao = mockk<NotificationDeliveryDao>(relaxed = true)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val owner = DataScope("profile-1", "https://example.com/", "profile-1")
            val enrollment = "epoch-1"
            val scopeKey = owner.persistentKey("notifications")
            val pendingEntity =
                NotificationDeliveryEntity(
                    scopeKey = scopeKey,
                    epoch = enrollment,
                    sourceKey = kanbanSourceKey("default", 10L),
                    kind = "kanban",
                    destinationKey = "default/t_1234abcd/COMPLETED/10",
                    observedAt = System.currentTimeMillis(),
                    state = NotificationDeliveryState.PENDING,
                )

            coEvery { dao.getDeliveriesByState(scopeKey, enrollment, NotificationDeliveryState.PENDING) } returns
                listOf(pendingEntity)
            coEvery { dao.insertIgnore(any()) } returns -1L
            coEvery {
                dao.transitionState(
                    scopeKey,
                    enrollment,
                    pendingEntity.sourceKey,
                    NotificationDeliveryState.PENDING,
                    NotificationDeliveryState.CLAIMED,
                )
            } returnsMany listOf(1, 0)
            coEvery {
                dao.transitionState(
                    scopeKey,
                    enrollment,
                    pendingEntity.sourceKey,
                    NotificationDeliveryState.CLAIMED,
                    NotificationDeliveryState.POSTED,
                )
            } returns 1
            coEvery { repository.getBoards(includeArchived = false) } returns
                NetworkResult.Success(KanbanBoardsResponse(boards = emptyList()))

            mockkObject(AuthManager)
            every { AuthManager.currentDataScope() } returns owner
            every { AuthManager.dataScopeFlow } returns MutableStateFlow(owner)
            every { AuthManager.notificationEnrollment(owner) } returns enrollment
            every { AuthManager.isNotifyKanbanAlerts() } returns true

            val coordinator = NotificationDeliveryCoordinator({ dao }, AuthManager::notificationEnrollment)
            val monitor =
                spyk(KanbanBackgroundAlertMonitor(context, repository, { dao }, coordinator), recordPrivateCalls = true)
            every {
                monitor["notifyTask"](
                    any<DataScope>(),
                    any<String>(),
                    any<String>(),
                    any<String>(),
                    any<Long>(),
                    any<KanbanAlertKind>(),
                )
            } returns true

            try {
                monitor.start(scope)
                withTimeout(5_000) {
                    while (true) {
                        try {
                            verify(exactly = 1) {
                                monitor["notifyTask"](
                                    owner,
                                    scopeKey,
                                    "default",
                                    "t_1234abcd",
                                    10L,
                                    KanbanAlertKind.COMPLETED,
                                )
                            }
                            break
                        } catch (_: AssertionError) {
                            kotlinx.coroutines.delay(10)
                        }
                    }
                }
                // Second start (simulating reattach after crash where PENDING->CLAIMED returns 0) must not repeat.
                monitor.start(scope)
                kotlinx.coroutines.delay(100)
                verify(exactly = 1) {
                    monitor["notifyTask"](owner, scopeKey, "default", "t_1234abcd", 10L, KanbanAlertKind.COMPLETED)
                }
            } finally {
                monitor.stop()
                scope.cancel()
                unmockkObject(AuthManager)
            }
        }
}
