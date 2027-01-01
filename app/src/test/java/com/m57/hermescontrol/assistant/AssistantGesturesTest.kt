package com.m57.hermescontrol.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantGesturesTest {
    @Test
    fun `abandoning a posted launch invalidates both the intent and an in-flight picture`() {
        val ticket = GestureScreen.expect()
        val gesture = AssistantGestures.begin(now = 0) { GestureScreen.clear(ticket) }
        val bytes = byteArrayOf(1)
        GestureScreen.hold(ticket, bytes, now = 120)

        AssistantGestures.cancelPending() // Close, while the second gesture's intent is in flight.
        assertFalse(AssistantGestures.accept(gesture, now = 121))
        GestureScreen.hold(ticket, bytes, now = 122)
        assertNull(GestureScreen.takePicture(now = 122))
    }

    @Test
    fun `destroying an accepted session does not drop the panel's picture`() {
        val ticket = GestureScreen.expect()
        val gesture = AssistantGestures.begin(now = 0) { GestureScreen.clear(ticket) }
        try {
            assertTrue(AssistantGestures.accept(gesture, now = 120))
            AssistantGestures.cancel(gesture)
            val bytes = byteArrayOf(1)
            GestureScreen.hold(ticket, bytes, now = 122)
            assertSame(bytes, GestureScreen.takePicture(now = 122))
        } finally {
            GestureScreen.clear(ticket)
        }
    }

    @Test
    fun `a gesture opens the panel once, however often it was tried`() {
        val gesture = AssistantGestures.begin(now = 0)
        assertTrue(AssistantGestures.accept(gesture, now = 200))
        assertFalse(
            "A second attempt arriving after the panel was closed",
            AssistantGestures.accept(gesture, now = 700),
        )
    }

    @Test
    fun `an attempt that arrives after the user left opens nothing`() {
        val gesture = AssistantGestures.begin(now = 0)
        AssistantGestures.cancel(gesture)
        assertFalse(AssistantGestures.accept(gesture, now = 100))
    }

    @Test
    fun `leaving an old gesture does not cancel the new one`() {
        val first = AssistantGestures.begin(now = 0)
        val second = AssistantGestures.begin(now = 100)
        AssistantGestures.cancel(first)
        assertFalse(AssistantGestures.accept(first, now = 200))
        assertTrue(AssistantGestures.accept(second, now = 200))
    }

    @Test
    fun `an old attempt or a launch without a gesture opens nothing`() {
        val gesture = AssistantGestures.begin(now = 0)
        assertFalse(AssistantGestures.accept(0L, now = 10))
        assertFalse(AssistantGestures.accept(gesture, now = AssistantGestures.VALID_MS + 1))
    }
}
