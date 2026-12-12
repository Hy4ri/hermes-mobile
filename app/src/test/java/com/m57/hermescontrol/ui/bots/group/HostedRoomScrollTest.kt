package com.m57.hermescontrol.ui.bots.group

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import com.m57.hermescontrol.data.ws.HostedEvent
import com.m57.hermescontrol.data.ws.HostedTask
import com.m57.hermescontrol.ui.chat.components.ChatScrollController
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HostedRoomScrollTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun event(seq: Long): HostedEvent =
        HostedEvent(
            roomId = "room-1",
            seq = seq,
            eventId = "evt-$seq",
            kind = "message",
            payload = JsonObject(emptyMap()),
            actor = JsonObject(emptyMap()),
        )

    private fun mockListState(totalItems: () -> Int): LazyListState {
        val listState = mockk<LazyListState>(relaxed = true)
        val layoutInfo = mockk<LazyListLayoutInfo>(relaxed = true)
        val lastItem = mockk<LazyListItemInfo>(relaxed = true)

        every { layoutInfo.totalItemsCount } answers { totalItems() }
        every { layoutInfo.viewportEndOffset } returns 1000
        every { layoutInfo.afterContentPadding } returns 0
        every { lastItem.index } answers { (totalItems() - 1).coerceAtLeast(0) }
        every { lastItem.offset } returns 850
        every { lastItem.size } returns 100
        every { layoutInfo.visibleItemsInfo } answers {
            if (totalItems() == 0) emptyList() else listOf(lastItem)
        }
        every { listState.layoutInfo } returns layoutInfo

        return listState
    }

    @Test
    fun `initial multi-page log load follows tail to the final item (#2045)`() =
        runTest(testDispatcher) {
            var totalItems = 2 // HostedMemberProgress + empty placeholder
            val listState = mockListState { totalItems }
            val controller = ChatScrollController(listState, this)

            controller.onTailChanged(hostedRoomTailKey(emptyList(), emptyList()), messageCount = 0)
            advanceUntilIdle()

            val page1 = (1L..100L).map(::event)
            totalItems = 1 + page1.size // HostedMemberProgress + 100 events
            controller.onTailChanged(hostedRoomTailKey(page1, emptyList()), messageCount = page1.size)
            advanceUntilIdle()

            val page2 = page1 + (101L..135L).map(::event)
            totalItems = 1 + page2.size // HostedMemberProgress + 135 events
            controller.onTailChanged(hostedRoomTailKey(page2, emptyList()), messageCount = page2.size)
            advanceUntilIdle()

            assertTrue(controller.isFollowingBottom)
            assertEquals(0, controller.pendingCount)
            coVerify { listState.scrollToItem(100, any()) }
            coVerify { listState.scrollToItem(135, any()) }
        }

    @Test
    fun `user scroll up pauses follow, counts incoming events, and fab resumes (#2045)`() =
        runTest(testDispatcher) {
            val initial = (1L..20L).map(::event)
            var totalItems = 1 + initial.size
            val listState = mockListState { totalItems }
            val controller = ChatScrollController(listState, this)

            controller.onTailChanged(hostedRoomTailKey(initial, emptyList()), messageCount = initial.size)
            advanceUntilIdle()

            controller.onUserScrollUp()
            assertFalse(controller.isFollowingBottom)
            assertTrue(controller.showFab(contentPresent = true))

            val updated = initial + listOf(event(21L), event(22L))
            totalItems = 1 + updated.size
            controller.onTailChanged(hostedRoomTailKey(updated, emptyList()), messageCount = updated.size)
            advanceUntilIdle()

            assertFalse(controller.isFollowingBottom)
            assertEquals(2, controller.pendingCount)
            coVerify(exactly = 0) { listState.scrollToItem(22, any()) }

            controller.resumeFollowing()
            advanceUntilIdle()

            assertTrue(controller.isFollowingBottom)
            assertEquals(0, controller.pendingCount)
            coVerify(exactly = 1) { listState.animateScrollToItem(22, any()) }
        }

    @Test
    fun `pending action appended at tail triggers scroll while following (#2045)`() =
        runTest(testDispatcher) {
            val events = (1L..5L).map(::event)
            var totalItems = 1 + events.size
            val listState = mockListState { totalItems }
            val controller = ChatScrollController(listState, this)

            controller.onTailChanged(hostedRoomTailKey(events, emptyList()), messageCount = events.size)
            advanceUntilIdle()

            val action = HostedTask(kind = "approval", memberId = "bot-a", taskId = "t-1", requestId = "req-1")
            totalItems = 1 + events.size + 1
            controller.onTailChanged(hostedRoomTailKey(events, listOf(action)), messageCount = events.size)
            advanceUntilIdle()

            assertTrue(controller.isFollowingBottom)
            coVerify { listState.scrollToItem(6, any()) }
        }
}
