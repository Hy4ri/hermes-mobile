package com.m57.hermescontrol.assistant

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GestureScreenTest {
    private val shot = byteArrayOf(1, 2, 3)

    @After
    fun tearDown() = GestureScreen.clear()

    @Test
    fun `explicitly using the gesture picture consumes it until a new gesture`() {
        val ticket = GestureScreen.expect()
        GestureScreen.hold(ticket, shot, now = 1_000)
        assertArrayEquals(shot, GestureScreen.takePicture(now = 2_000))
        assertNull("A second tap cannot attach the same held picture", GestureScreen.takePicture(now = 3_000))
        GestureScreen.hold(ticket, shot, now = 3_000)
        assertNull("Late delivery cannot restore a consumed picture", GestureScreen.takePicture(now = 3_000))
    }

    @Test
    fun `a picture that is ready only after the panel closed is dropped`() {
        val ticket = GestureScreen.expect()
        GestureScreen.clear()
        GestureScreen.hold(ticket, shot, now = 1_000)
        assertNull(GestureScreen.takePicture(now = 1_000))
    }

    @Test
    fun `a new gesture drops the earlier picture and a late one from before it`() {
        val first = GestureScreen.expect()
        GestureScreen.hold(first, shot, now = 1_000)
        GestureScreen.expect()
        assertNull(GestureScreen.takePicture(now = 1_000))
        GestureScreen.hold(first, shot, now = 1_000)
        assertNull(GestureScreen.takePicture(now = 1_000))
    }

    @Test
    fun `a stale shortcut cannot take a newer gesture picture`() {
        GestureScreen.hold(GestureScreen.expect(), shot, now = 1_000)
        val old = checkNotNull(GestureScreen.preview.value)
        val newer = byteArrayOf(4)
        GestureScreen.hold(GestureScreen.expect(), newer, now = 2_000)
        val current = checkNotNull(GestureScreen.preview.value)
        assertNull(GestureScreen.takePicture(now = 2_001, expected = old))
        assertArrayEquals(newer, GestureScreen.takePicture(now = 2_001, expected = current))
        assertNull(GestureScreen.preview.value)
    }

    @Test
    fun `an old picture is not offered`() {
        GestureScreen.hold(GestureScreen.expect(), shot, now = 1_000)
        assertNull(GestureScreen.takePicture(now = 1_001 + GestureScreen.KEEP_MS))
        assertNull(GestureScreen.takePicture(now = 1_000))
    }

    @Test
    fun `no picture from Android means none to offer`() {
        val ticket = GestureScreen.expect()
        GestureScreen.hold(ticket, null, now = 1_000)
        GestureScreen.hold(ticket, byteArrayOf(), now = 1_000)
        assertNull(GestureScreen.takePicture(now = 1_000))
    }

    private class FakeWatch : GestureScreen.Watch {
        var gone: (() -> Unit)? = null

        override fun start(gone: () -> Unit) {
            this.gone = gone
        }

        override fun stop() {
            gone = null
        }
    }

    @Test
    fun `the phone locking drops the picture without the panel, also one still being prepared`() {
        val held = FakeWatch()
        GestureScreen.hold(GestureScreen.expect(held), shot, now = 1_000)
        held.gone!!()
        assertNull(GestureScreen.takePicture(now = 1_000))
        assertNull("Nothing is left to watch", held.gone)

        val preparing = FakeWatch()
        val ticket = GestureScreen.expect(preparing)
        preparing.gone!!()
        GestureScreen.hold(ticket, shot, now = 1_000)
        assertNull(GestureScreen.takePicture(now = 1_000))
    }

    @Test
    fun `a new gesture stops watching for the old one`() {
        val first = FakeWatch()
        GestureScreen.expect(first)
        val second = FakeWatch()
        GestureScreen.hold(GestureScreen.expect(second), shot, now = 1_000)
        assertNull(first.gone)
        assertArrayEquals(shot, GestureScreen.takePicture(now = 1_000))
    }
}
