package com.m57.hermescontrol.assistant

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.m57.hermescontrol.data.local.AuthManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AssistantLaunchTest {
    private var now = 0L

    @Test
    fun `panel setting off keeps the full-app launch and a cold start decides later`() {
        mockkObject(AuthManager)
        // Every Intent method throws in a plain JVM test; the launcher only builds one.
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().addFlags(any()) } returns mockk()
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } returns mockk()
        try {
            val initState = MutableStateFlow(AuthManager.InitializationState.Ready)
            every { AuthManager.initializationState } returns initState
            every { AuthManager.getAssistantLaunchMode() } returns AssistantLaunchMode.LIVE_VOICE
            every { AuthManager.isAssistantPanelEnabled() } returns true
            assertTrue(AssistantLauncher.opensPanel())

            every { AuthManager.isAssistantPanelEnabled() } returns false
            assertFalse(AssistantLauncher.opensPanel())
            val context = mockk<Context>(relaxed = true)
            AssistantLauncher.launch(context)
            assertTrue("The full app consumes the parked request", AssistantLaunch.take())
            verify(exactly = 1) { context.startActivity(any()) }

            // Settings are unreadable on a cold start, so the panel opens and checks them itself.
            initState.value = AuthManager.InitializationState.Loading
            assertTrue(AssistantLauncher.opensPanel())
            every { AuthManager.isAssistantPanelEnabled() } returns true
            initState.value = AuthManager.InitializationState.Ready
            for (mode in listOf(AssistantLaunchMode.OPEN_CHAT, AssistantLaunchMode.NEW_CHAT)) {
                every { AuthManager.getAssistantLaunchMode() } returns mode
                assertFalse("A cold $mode must never auto-dial", AssistantLauncher.panelEnabled())
                AssistantLauncher.launch(context)
                assertTrue("A warm $mode must reach the full app", AssistantLaunch.take())
                assertEquals(mode, AssistantLauncher.resolveMode())
            }
        } finally {
            unmockkConstructor(Intent::class)
            unmockkObject(AuthManager)
        }
    }

    @Test
    fun `a gesture during a screen capture opens nothing`() {
        mockkObject(AuthManager)
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().addFlags(any()) } returns mockk()
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } returns mockk()
        try {
            every { AuthManager.initializationState } returns MutableStateFlow(AuthManager.InitializationState.Ready)
            every { AuthManager.getAssistantLaunchMode() } returns AssistantLaunchMode.LIVE_VOICE
            every { AuthManager.isAssistantPanelEnabled() } returns true
            ScreenCaptures.arm(onBytes = {}, onDone = {})
            val context = mockk<Context>(relaxed = true)

            AssistantLauncher.launch(context)

            verify(exactly = 0) { context.startActivity(any()) }
            assertFalse(AssistantLaunch.pending)

            ScreenCaptures.abandon(bringBack = false)
            AssistantLauncher.launch(context)
            verify(exactly = 1) { context.startActivity(any()) }
        } finally {
            ScreenCaptures.resetForTest()
            unmockkConstructor(Intent::class)
            unmockkObject(AuthManager)
        }
    }

    @Before
    fun setUp() {
        now = 0L
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } answers { now }
        AssistantLaunch.clear()
        ScreenCaptures.resetForTest()
    }

    @After
    fun tearDown() {
        AssistantLaunch.clear()
        ScreenCaptures.resetForTest()
        unmockkStatic(SystemClock::class)
    }

    @Test
    fun `offer parks a request that take consumes exactly once`() {
        assertFalse(AssistantLaunch.pending)
        AssistantLaunch.offer()
        assertTrue(AssistantLaunch.pending)
        assertTrue(AssistantLaunch.take())
        assertFalse(AssistantLaunch.pending)
        assertFalse(AssistantLaunch.take())
    }

    @Test
    fun `take honours a request within the TTL`() {
        AssistantLaunch.offer()
        now = AssistantLaunch.TTL_MS
        assertTrue(AssistantLaunch.take())
    }

    @Test
    fun `take drops a request older than the TTL`() {
        AssistantLaunch.offer()
        now = AssistantLaunch.TTL_MS + 1
        assertFalse(AssistantLaunch.take())
        assertFalse(AssistantLaunch.pending)
    }

    @Test
    fun `last gesture wins and refreshes the TTL`() {
        AssistantLaunch.offer()
        now = 20_000
        AssistantLaunch.offer()
        now = 40_000
        assertTrue(AssistantLaunch.take())
    }

    @Test
    fun `resolveMode falls back to LIVE_VOICE when AuthManager is not initialized`() {
        assertEquals(AssistantLaunchMode.LIVE_VOICE, AssistantLauncher.resolveMode())
    }
}
