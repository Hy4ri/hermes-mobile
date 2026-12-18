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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CronInboxTest {
    private val testDispatcher = StandardTestDispatcher()
    private val mockApp = mockk<Application>(relaxed = true)

    private val workScope =
        DataScope(
            connectionProfileId = "conn-1",
            baseUrl = "https://gw.example",
            activeProfileId = "work",
        )

    private val finishedUnread =
        InboxItem(
            sessionId = "sess-1",
            jobId = "job-1",
            jobName = "Morning brief",
            deliveredAt = 1_760_000_000.0,
            preview = "All systems green.",
            unread = true,
            running = false,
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

    private fun createVm(
        source: CronInboxSource,
        scope: () -> DataScope? = { workScope },
    ): CronJobsViewModel =
        CronJobsViewModel(mockApp).apply {
            ioDispatcher = testDispatcher
            inboxSource = source
            scopeProvider = scope
        }

    private fun settle() {
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `unsupported inbox probe disables inbox delivery target`() {
        val source =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult =
                    throw HermesWsClient.HermesRpcException("Method not found: inbox.list", code = -32601)

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = error("unused")
            }
        val vm = createVm(source)

        vm.probeInboxSupport()
        settle()

        assertFalse(vm.uiState.value.inboxSupported)
        assertEquals(0, CronInboxBadgeStore.state.value.unreadCountFor(workScope))

        vm.openNewJobDialog()
        assertFalse("inbox" in vm.uiState.value.editorState.deliveryOptions)
    }

    @Test
    fun `editor offers inbox delivery when supported and resets when no_agent is toggled`() {
        val source =
            object : CronInboxSource {
                override suspend fun list(
                    profile: String?,
                    limit: Int,
                ): InboxListResult = InboxListResult(items = listOf(finishedUnread), unreadCount = 1)

                override suspend fun markRead(
                    profile: String?,
                    sessionId: String,
                    read: Boolean,
                ): InboxReadResult = error("unused")
            }
        val vm = createVm(source)

        vm.probeInboxSupport()
        settle()

        assertTrue(vm.uiState.value.inboxSupported)
        assertEquals(1, CronInboxBadgeStore.state.value.unreadCountFor(workScope))

        vm.openNewJobDialog()
        assertTrue("inbox" in vm.uiState.value.editorState.deliveryOptions)

        vm.updateEditorField("deliver", "inbox")
        assertEquals("inbox", vm.uiState.value.editorState.deliver)

        vm.toggleNoAgent()
        assertEquals("local", vm.uiState.value.editorState.deliver)
        assertFalse("inbox" in vm.uiState.value.editorState.deliveryOptions)
    }
}
