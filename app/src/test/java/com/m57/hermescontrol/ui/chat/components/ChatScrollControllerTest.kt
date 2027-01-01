package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatScrollControllerTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun mockLazyListStateAtBottom(): LazyListState {
        val listState = mockk<LazyListState>(relaxed = true)
        val layoutInfo = mockk<LazyListLayoutInfo>(relaxed = true)
        val itemInfo = mockk<LazyListItemInfo>(relaxed = true)

        every { layoutInfo.totalItemsCount } returns 5
        every { layoutInfo.viewportEndOffset } returns 1000
        every { layoutInfo.afterContentPadding } returns 0
        every { itemInfo.index } returns 4
        every { itemInfo.offset } returns 800
        every { itemInfo.size } returns 100
        every { layoutInfo.visibleItemsInfo } returns listOf(itemInfo)
        every { listState.layoutInfo } returns layoutInfo

        return listState
    }

    @Test
    fun `layout growth does not pause follow but returning to bottom after user gesture resumes`() =
        runTest(testDispatcher) {
            var atBottom by mutableStateOf(true)
            val listState = mockLazyListStateAtBottom()
            val layoutInfo = listState.layoutInfo
            val itemInfo = layoutInfo.visibleItemsInfo.single()
            every { itemInfo.index } answers { if (atBottom) 4 else 3 }
            val controller = ChatScrollController(listState, backgroundScope)

            controller.observeUserScrollPosition()
            runCurrent()
            atBottom = false // A new row laid out below the viewport, not a user scroll.
            Snapshot.sendApplyNotifications()
            runCurrent()
            assertTrue(controller.isFollowingBottom)

            controller.onUserScrollUp()
            assertFalse(controller.isFollowingBottom)
            atBottom = true
            Snapshot.sendApplyNotifications()
            runCurrent()
            assertTrue(controller.isFollowingBottom)
        }

    @Test
    fun `user upward gesture cancels in-flight follow and counts new messages`() =
        runTest(testDispatcher) {
            val listState = mockLazyListStateAtBottom()
            coEvery { listState.scrollToItem(4, any()) } coAnswers { delay(1_000) }
            val controller = ChatScrollController(listState, this)

            controller.onTailChanged(tailKey = "first", messageCount = 1)
            runCurrent()
            controller.onUserScrollUp()
            controller.onTailChanged(tailKey = "second", messageCount = 2)
            advanceUntilIdle()

            assertFalse(controller.isFollowingBottom)
            assertEquals(1, controller.pendingCount)
            coVerify(exactly = 1) { listState.scrollToItem(4, any()) }
        }

    @Test
    fun `historical jump replaces an in-flight follow and leaves follow paused`() =
        runTest(testDispatcher) {
            val listState = mockLazyListStateAtBottom()
            coEvery { listState.scrollToItem(4, any()) } coAnswers { delay(1_000) }
            val controller = ChatScrollController(listState, this)

            controller.onTailChanged(tailKey = "tail", messageCount = 1)
            runCurrent()
            controller.jumpToHistoryStart()
            advanceUntilIdle()

            assertFalse(controller.isFollowingBottom)
            coVerify(exactly = 1) { listState.scrollToItem(0, any()) }
        }

    @Test
    fun `rapid tails replace older jobs rather than queueing scrolls`() =
        runTest(testDispatcher) {
            val listState = mockLazyListStateAtBottom()
            val controller = ChatScrollController(listState, this)

            controller.onTailChanged(tailKey = "one", messageCount = 1)
            controller.onTailChanged(tailKey = "two", messageCount = 2)
            advanceUntilIdle()

            assertTrue(controller.isFollowingBottom)
            coVerify(exactly = 1) { listState.scrollToItem(4, any()) }
        }

    @Test
    fun `onTailChanged awaits initial layout when totalItemsCount starts at zero (#2187)`() =
        runTest(testDispatcher) {
            var totalItems by mutableIntStateOf(0)
            val listState = mockk<LazyListState>(relaxed = true)
            val layoutInfo = mockk<LazyListLayoutInfo>(relaxed = true)
            val visibleItem = mockk<LazyListItemInfo>(relaxed = true)
            every { layoutInfo.totalItemsCount } answers { totalItems }
            every { layoutInfo.viewportEndOffset } returns 1000
            every { layoutInfo.afterContentPadding } returns 0
            every { visibleItem.index } returns 1
            every { visibleItem.offset } returns 800
            every { visibleItem.size } returns 150
            every { layoutInfo.visibleItemsInfo } answers {
                if (totalItems == 0) emptyList() else listOf(visibleItem)
            }
            every { listState.layoutInfo } returns layoutInfo
            val controller = ChatScrollController(listState, this)

            controller.onTailChanged(tailKey = "cron-2-rows", messageCount = 2)
            runCurrent()
            coVerify(exactly = 0) { listState.scrollToItem(any(), any()) }

            totalItems = 3
            Snapshot.sendApplyNotifications()
            runCurrent()

            assertTrue(controller.isFollowingBottom)
            coVerify(atLeast = 1) { listState.scrollToItem(2, any()) }
        }

    @Test
    fun `viewport shrink while following re-pins to bottom (#2187)`() =
        runTest(testDispatcher) {
            var viewportEnd by mutableIntStateOf(1000)
            var lastVisibleIndex by mutableIntStateOf(2)
            val listState = mockk<LazyListState>(relaxed = true)
            val layoutInfo = mockk<LazyListLayoutInfo>(relaxed = true)
            val lastVisible = mockk<LazyListItemInfo>(relaxed = true)
            every { layoutInfo.totalItemsCount } returns 3
            every { layoutInfo.viewportEndOffset } answers { viewportEnd }
            every { layoutInfo.afterContentPadding } returns 0
            every { lastVisible.index } answers { lastVisibleIndex }
            every { lastVisible.offset } returns 880
            every { lastVisible.size } returns 90
            every { layoutInfo.visibleItemsInfo } returns listOf(lastVisible)
            every { listState.layoutInfo } returns layoutInfo
            val controller = ChatScrollController(listState, backgroundScope)

            controller.observeUserScrollPosition()
            runCurrent()
            coVerify(exactly = 0) { listState.scrollToItem(any(), any()) }

            // ContextUsageChip + warm cache row appear below the list, pushing prose off-screen.
            viewportEnd = 820
            lastVisibleIndex = 1
            Snapshot.sendApplyNotifications()
            runCurrent()

            assertTrue(controller.isFollowingBottom)
            coVerify(atLeast = 1) { listState.scrollToItem(2, any()) }
        }

    @Test
    fun `viewport shrink after user scrolls up does not yank back to bottom (#2187)`() =
        runTest(testDispatcher) {
            var viewportEnd by mutableIntStateOf(1000)
            var lastVisibleIndex by mutableIntStateOf(2)
            val listState = mockk<LazyListState>(relaxed = true)
            val layoutInfo = mockk<LazyListLayoutInfo>(relaxed = true)
            val lastVisible = mockk<LazyListItemInfo>(relaxed = true)
            every { layoutInfo.totalItemsCount } returns 3
            every { layoutInfo.viewportEndOffset } answers { viewportEnd }
            every { layoutInfo.afterContentPadding } returns 0
            every { lastVisible.index } answers { lastVisibleIndex }
            every { lastVisible.offset } returns 880
            every { lastVisible.size } returns 90
            every { layoutInfo.visibleItemsInfo } returns listOf(lastVisible)
            every { listState.layoutInfo } returns layoutInfo
            val controller = ChatScrollController(listState, backgroundScope)

            controller.observeUserScrollPosition()
            runCurrent()
            controller.onUserScrollUp()

            viewportEnd = 820
            lastVisibleIndex = 1
            Snapshot.sendApplyNotifications()
            runCurrent()

            assertFalse(controller.isFollowingBottom)
            coVerify(exactly = 0) { listState.scrollToItem(any(), any()) }
        }

    @Test
    fun `item count growth re-pins unless suppressed for local tool group expansion (#2187)`() =
        runTest(testDispatcher) {
            var totalItems by mutableIntStateOf(1)
            var lastVisibleIndex by mutableIntStateOf(0)
            val listState = mockk<LazyListState>(relaxed = true)
            val layoutInfo = mockk<LazyListLayoutInfo>(relaxed = true)
            val lastVisible = mockk<LazyListItemInfo>(relaxed = true)
            every { layoutInfo.totalItemsCount } answers { totalItems }
            every { layoutInfo.viewportEndOffset } returns 1000
            every { layoutInfo.afterContentPadding } returns 0
            every { lastVisible.index } answers { lastVisibleIndex }
            every { lastVisible.offset } returns 800
            every { lastVisible.size } returns 100
            every { layoutInfo.visibleItemsInfo } returns listOf(lastVisible)
            every { listState.layoutInfo } returns layoutInfo
            val controller = ChatScrollController(listState, backgroundScope)

            controller.observeUserScrollPosition()
            runCurrent()

            totalItems = 3
            lastVisibleIndex = 1
            Snapshot.sendApplyNotifications()
            runCurrent()
            coVerify(atLeast = 1) { listState.scrollToItem(2, any()) }

            controller.skipNextLayoutItemCountFollow()
            totalItems = 8
            lastVisibleIndex = 1
            Snapshot.sendApplyNotifications()
            runCurrent()
            coVerify(exactly = 0) { listState.scrollToItem(7, any()) }
        }

    @Test
    fun `isAtBottom is false when items exist but none are visible yet (#2187)`() {
        val listState = mockk<LazyListState>(relaxed = true)
        val layoutInfo = mockk<LazyListLayoutInfo>(relaxed = true)
        every { layoutInfo.visibleItemsInfo } returns emptyList()
        every { listState.layoutInfo } returns layoutInfo

        every { layoutInfo.totalItemsCount } returns 3
        assertFalse(listState.isAtBottom())

        every { layoutInfo.totalItemsCount } returns 0
        assertTrue(listState.isAtBottom())
    }

    @Test
    fun `viewport shrink during in-flight follow scroll queues follow-up repin (#2187)`() =
        runTest(testDispatcher) {
            var viewportEnd by mutableIntStateOf(1000)
            var lastVisibleIndex by mutableIntStateOf(2)
            var scrolling by mutableStateOf(false)
            val listState = mockk<LazyListState>(relaxed = true)
            val layoutInfo = mockk<LazyListLayoutInfo>(relaxed = true)
            val lastVisible = mockk<LazyListItemInfo>(relaxed = true)
            every { layoutInfo.totalItemsCount } returns 3
            every { layoutInfo.viewportEndOffset } answers { viewportEnd }
            every { layoutInfo.afterContentPadding } returns 0
            every { lastVisible.index } answers { lastVisibleIndex }
            every { lastVisible.offset } returns 880
            every { lastVisible.size } returns 90
            every { layoutInfo.visibleItemsInfo } returns listOf(lastVisible)
            every { listState.layoutInfo } returns layoutInfo
            every { listState.isScrollInProgress } answers { scrolling }
            var scrollCalls = 0
            coEvery { listState.scrollToItem(2, any()) } coAnswers {
                scrollCalls += 1
                scrolling = true
                if (scrollCalls == 1) {
                    delay(100)
                }
                scrolling = false
            }
            val controller = ChatScrollController(listState, backgroundScope)

            controller.observeUserScrollPosition()
            runCurrent()

            controller.onTailChanged(tailKey = "cron-turn", messageCount = 2)
            runCurrent()

            // Viewport shrinks while the controller's own scrollToItem is in flight.
            viewportEnd = 820
            lastVisibleIndex = 1
            Snapshot.sendApplyNotifications()
            runCurrent()
            advanceTimeBy(150)
            runCurrent()

            assertTrue(controller.isFollowingBottom)
            coVerify(exactly = 2) { listState.scrollToItem(2, any()) }
        }

    @Test
    fun `auto-follow off leaves streamed tail alone and counts unseen messages`() =
        runTest(testDispatcher) {
            val listState = mockLazyListStateAtBottom()
            val controller = ChatScrollController(listState, this).apply { autoFollowEnabled = false }

            controller.onTailChanged(tailKey = "a", messageCount = 1)
            controller.onTailChanged(tailKey = "b", messageCount = 2)
            advanceUntilIdle()

            coVerify(exactly = 0) { listState.scrollToItem(any(), any()) }
            assertEquals(0, controller.pendingCount)
        }

    @Test
    fun `auto-follow off still lands once after an explicit jump then stops following`() =
        runTest(testDispatcher) {
            val listState = mockLazyListStateAtBottom()
            val controller = ChatScrollController(listState, this).apply { autoFollowEnabled = false }

            controller.jumpToBottom()
            advanceUntilIdle()
            controller.onTailChanged(tailKey = "hydrated", messageCount = 3)
            advanceUntilIdle()
            controller.onTailChanged(tailKey = "streamed", messageCount = 3)
            advanceUntilIdle()

            coVerify(exactly = 2) { listState.scrollToItem(4, any()) }
        }

    @Test
    fun `auto-follow off pauses follow when content grows under a reader at the bottom`() =
        runTest(testDispatcher) {
            var atBottom by mutableStateOf(true)
            val listState = mockLazyListStateAtBottom()
            val itemInfo = listState.layoutInfo.visibleItemsInfo.single()
            every { itemInfo.index } answers { if (atBottom) 4 else 3 }
            val controller = ChatScrollController(listState, backgroundScope).apply { autoFollowEnabled = false }

            controller.observeUserScrollPosition()
            runCurrent()
            atBottom = false
            Snapshot.sendApplyNotifications()
            runCurrent()

            assertFalse(controller.isFollowingBottom)
            assertTrue(controller.showFab(contentPresent = true))
        }
}
