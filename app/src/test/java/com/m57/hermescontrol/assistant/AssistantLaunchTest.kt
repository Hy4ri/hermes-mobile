package com.m57.hermescontrol.assistant

import android.os.SystemClock
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AssistantLaunchTest {
    private var now = 0L

    @Before
    fun setUp() {
        now = 0L
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } answers { now }
        AssistantLaunch.clear()
    }

    @After
    fun tearDown() {
        AssistantLaunch.clear()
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
