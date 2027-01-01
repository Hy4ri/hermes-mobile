package com.m57.hermescontrol.voice.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDrainTest {
    @Test
    fun playHeadDoesNotFinishAudioThatHasNotBeenWritten() {
        val drain = PlaybackDrain()
        drain.onEnqueued(1_000)
        assertFalse(drain.idle)
        assertFalse(drain.onPlayed(1_000))
        assertFalse(drain.idle)

        drain.onWritten(400)
        assertFalse(drain.onPlayed(400))
        assertFalse(drain.idle)

        drain.onWritten(600)
        assertFalse(drain.idle)
        assertTrue(drain.onPlayed(600))
        assertTrue(drain.idle)
        assertFalse(drain.onPlayed(50))
    }

    @Test
    fun flushDropsInFlightAudioAndASecondFlushDoesNot() {
        val drain = PlaybackDrain()
        assertFalse(drain.onFlush())
        drain.onEnqueued(10)
        drain.onWritten(4)
        assertTrue(drain.onFlush())
        assertTrue(drain.idle)
        assertFalse(drain.onFlush())
        assertFalse(drain.onPlayed(4))
    }

    @Test
    fun aLaterUtteranceStartsTheClockAgain() {
        val drain = PlaybackDrain()
        drain.onEnqueued(8)
        drain.onWritten(8)
        assertTrue(drain.onPlayed(8))
        drain.onEnqueued(3)
        assertFalse(drain.idle)
        drain.onWritten(3)
        assertFalse(drain.onPlayed(2))
        assertTrue(drain.onPlayed(1))
    }

    @Test
    fun aFailedWriteDropsFramesThatNeverReachedTheDevice() {
        val drain = PlaybackDrain()
        drain.onEnqueued(100)
        drain.onWritten(40)
        assertFalse(drain.onWriteFailed(60))
        assertFalse(drain.idle)
        assertTrue(drain.onPlayed(40))
        assertTrue(drain.idle)

        val untouched = PlaybackDrain()
        untouched.onEnqueued(10)
        assertFalse(untouched.onWriteFailed(0))
        assertTrue(untouched.onWriteFailed(10))
        assertTrue(untouched.idle)
        assertFalse(untouched.onPlayed(10))
    }
}
