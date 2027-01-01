package com.m57.hermescontrol.ui.chat

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The panel closes before the full app shows the chat, in whatever order Android runs the two activities. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatHandOverTest {
    private class Chat : ViewModel() {
        var inCall = true
        var cleared = false

        override fun onCleared() {
            inCall = false
            cleared = true
        }
    }

    private class Fixture(
        test: TestScope,
    ) {
        val owner = SharedViewModelOwner(Chat::class)
        val chat: Chat

        val handOver =
            ChatHandOver(
                scope = test.backgroundScope,
                acquire = owner::acquire,
                release = owner::release,
                endCall = { owner.current?.inCall = false },
            )

        init {
            // The panel's lease.
            owner.acquire()
            chat = owner.get(::Chat)
        }
    }

    private fun TestScope.waitFor(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun `the call survives a panel that is destroyed before the full app exists`() =
        runTest {
            val f = Fixture(this)
            f.handOver.begin()
            f.owner.release()
            waitFor(ChatHandOver.TIMEOUT_MS - 1)
            assertTrue(f.chat.inCall)

            f.owner.acquire()
            f.handOver.setReceiverReady(true)
            waitFor(ChatHandOver.TIMEOUT_MS * 2)

            assertTrue(f.chat.inCall)
            f.owner.release()
            assertTrue("The hand-over must not keep a lease of its own", f.chat.cleared)
        }

    @Test
    fun `the call and the lease end when the full app never arrives`() =
        runTest {
            val f = Fixture(this)
            f.handOver.begin()
            f.owner.release()

            waitFor(ChatHandOver.TIMEOUT_MS + 1)

            assertTrue(f.chat.cleared)
        }

    @Test
    fun `the call ends when the full app stays locked, but its chat stays`() =
        runTest {
            val f = Fixture(this)
            f.handOver.begin()
            f.owner.acquire()
            f.owner.release()

            waitFor(ChatHandOver.TIMEOUT_MS + 1)

            assertFalse(f.chat.inCall)
            assertFalse(f.chat.cleared)
        }

    @Test
    fun `a full app that is already unlocked in front takes over at once`() =
        runTest {
            val f = Fixture(this)
            f.owner.acquire()
            f.handOver.setReceiverReady(true)
            f.handOver.begin()
            f.owner.release()

            waitFor(ChatHandOver.TIMEOUT_MS * 2)

            assertTrue(f.chat.inCall)
        }

    @Test
    fun `a new panel that adopts the call stops the countdown`() =
        runTest {
            val f = Fixture(this)
            f.handOver.begin()
            f.handOver.begin()
            f.handOver.onReceived()
            waitFor(ChatHandOver.TIMEOUT_MS * 2)

            assertTrue(f.chat.inCall)
            f.owner.release()
            assertTrue(f.chat.cleared)
        }
}
