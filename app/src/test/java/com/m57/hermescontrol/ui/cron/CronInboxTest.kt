package com.m57.hermescontrol.ui.cron

import android.app.Application
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.ws.CronInboxBadgeStore
import com.m57.hermescontrol.data.ws.CronInboxSource
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.InboxItem
import com.m57.hermescontrol.data.ws.contract.InboxListResult
import com.m57.hermescontrol.data.ws.contract.InboxReadResult
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CronInboxTest {
    private val testDispatcher = StandardTestDispatcher()
    private val mockApp = mockk<Application>(relaxed = true)

    private val workScope =
        DataScope(
            connectionProfileId = "gw-1",
            baseUrl = "https://gw.example",
            activeProfileId = "work",
        )
    private val personalScope =
        DataScope(
            connectionProfileId = "gw-1",
            baseUrl = "https://gw.example",
            activeProfileId = "personal",
        )

    private val finishedUnread =
        InboxItem(
            sessionId = "cron_stretch_20261208_100000",
            jobId = "stretch",
            jobName = "Stretch reminder",
            deliveredAt = 1796763000.0,
            preview = "Time to stretch",
            unread = true,
            running = false,
        )
    private val runningUnread =
        InboxItem(
            sessionId = "cron_digest_20261208_100500",
            jobId = "digest",
            jobName = "Daily Digest",
            deliveredAt = 1796763300.0,
            preview = "Still running...",
            unread = true,
            running = true,
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        CronInboxBadgeStore.clear(null)
    }

    @After
    fun tearDown() {
        CronInboxBadgeStore.clear(null)
        Dispatchers.resetMain()
    }

    private fun settle() {
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private fun createVm(
        source: CronInboxSource,
        scopeRef: () -> DataScope?,
    ): CronJobsViewModel {
        val vm = CronJobsViewModel(mockApp)
        vm.ioDispatcher = testDispatcher
        vm.inboxSource = source
        vm.scopeProvider = scopeRef
        settle()
        return vm
    }

    @Test
    fun `old gateway -32601 hides inbox tab and clears badge`() {
        val source =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult = throw HermesWsClient.HermesRpcException("Method not found", code = -32601)

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = error("unused")
            }
        val vm = createVm(source) { workScope }

        vm.loadInbox(silent = true)
        settle()

        val state = vm.uiState.value
        assertFalse(state.inboxSupported)
        assertEquals(CronSection.JOBS, state.activeSection)
        assertEquals(0, CronInboxBadgeStore.state.value.unreadCountFor(workScope))

        // Selecting INBOX while unsupported is a no-op.
        vm.selectSection(CronSection.INBOX)
        assertEquals(CronSection.JOBS, vm.uiState.value.activeSection)
    }

    @Test
    fun `profile switch drops stale in-flight inbox response and isolates badge`() {
        var activeScope: DataScope = workScope
        val workDeferred = CompletableDeferred<InboxListResult>()
        val requestedProfiles = mutableListOf<String?>()
        val source =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult {
                    requestedProfiles += profile
                    return if (profile == "work") {
                        workDeferred.await()
                    } else {
                        InboxListResult(items = emptyList(), unreadCount = 0)
                    }
                }

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = error("unused")
            }
        val vm = createVm(source) { activeScope }

        vm.loadInbox()
        testDispatcher.scheduler.runCurrent()

        // Switch profile before work's response arrives.
        activeScope = personalScope
        vm.clearScopeOwnedState()
        vm.loadInbox()
        settle()

        // Now complete the stale work response.
        workDeferred.complete(InboxListResult(items = listOf(finishedUnread), unreadCount = 1))
        settle()

        assertEquals(listOf("work", "personal"), requestedProfiles)
        assertTrue(
            vm.uiState.value.inboxItems
                .isEmpty(),
        )
        assertEquals(0, vm.uiState.value.inboxUnreadCount)
        assertEquals(0, CronInboxBadgeStore.state.value.unreadCountFor(personalScope))
        assertEquals(0, CronInboxBadgeStore.state.value.unreadCountFor(workScope))
    }

    @Test
    fun `markInboxItemRead updates optimistically and rolls back on RPC error`() {
        val markCalls = mutableListOf<Triple<String?, String, Boolean>>()
        val source =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult = InboxListResult(items = listOf(finishedUnread, runningUnread), unreadCount = 2)

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult {
                    markCalls += Triple(profile, sessionId, read)
                    throw HermesWsClient.HermesRpcException("temporary failure", code = 5000)
                }
            }
        val vm = createVm(source) { workScope }
        vm.loadInbox()
        settle()
        assertEquals(2, vm.uiState.value.inboxUnreadCount)

        vm.markInboxItemRead(finishedUnread.sessionId, read = true)
        // Optimistic update before coroutine settles.
        assertEquals(1, vm.uiState.value.inboxUnreadCount)
        assertFalse(
            vm.uiState.value.inboxItems
                .first()
                .unread,
        )
        assertEquals(1, CronInboxBadgeStore.state.value.unreadCountFor(workScope))

        // After RPC error: rolled back + toast set.
        settle()
        assertEquals(listOf(Triple("work", finishedUnread.sessionId, true)), markCalls)
        assertEquals(2, vm.uiState.value.inboxUnreadCount)
        assertTrue(
            vm.uiState.value.inboxItems
                .first()
                .unread,
        )
        assertEquals(2, CronInboxBadgeStore.state.value.unreadCountFor(workScope))
        assertNotNull(vm.uiState.value.toastMessage)
    }

    @Test
    fun `openInboxItem opens running item read-only and finished item resumable`() {
        val markedRead = mutableListOf<String>()
        val source =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult = InboxListResult(items = listOf(finishedUnread, runningUnread), unreadCount = 2)

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult {
                    markedRead += sessionId
                    return InboxReadResult(sessionId = sessionId, unread = !read)
                }
            }
        val vm = createVm(source) { workScope }
        vm.loadInbox()
        settle()

        val opened = mutableListOf<Pair<String, Boolean>>()
        vm.openInboxItem(runningUnread) { sid, ro -> opened += sid to ro }
        vm.openInboxItem(finishedUnread) { sid, ro -> opened += sid to ro }
        settle()

        assertEquals(
            listOf(runningUnread.sessionId to true, finishedUnread.sessionId to false),
            opened,
        )
        assertEquals(listOf(runningUnread.sessionId, finishedUnread.sessionId), markedRead)
        assertEquals(0, vm.uiState.value.inboxUnreadCount)
        assertEquals(0, CronInboxBadgeStore.state.value.unreadCountFor(workScope))
    }

    @Test
    fun `enabling no_agent clears deliver=inbox and removes inbox from delivery options`() {
        val source =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult = InboxListResult(items = emptyList(), unreadCount = 0)

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = error("unused")
            }
        val vm = createVm(source) { workScope }
        vm.loadInbox()
        settle()

        vm.openNewJobDialog()
        assertTrue("inbox" in vm.uiState.value.editorState.deliveryOptions)

        vm.updateEditorField("deliver", "inbox")
        assertEquals("inbox", vm.uiState.value.editorState.deliver)

        vm.toggleNoAgent()
        assertEquals("local", vm.uiState.value.editorState.deliver)
        assertFalse("inbox" in vm.uiState.value.editorState.deliveryOptions)
    }
}
