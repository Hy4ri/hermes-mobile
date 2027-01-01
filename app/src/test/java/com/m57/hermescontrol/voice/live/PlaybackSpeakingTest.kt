package com.m57.hermescontrol.voice.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class PlaybackSpeakingTest {
    @Test
    fun staysSpeakingUntilTheQueueRunsOut() {
        val clock = Clock()
        clock.idle = false
        clock.speaking.onAudioQueued()
        clock.speaking.onUtteranceComplete()
        assertEquals(listOf(true), clock.changes)

        clock.idle = true
        clock.speaking.onPlaybackIdle()
        assertEquals(listOf(true, false), clock.changes)
    }

    @Test
    fun emptyReplyInterruptionDropAndCloseEndSpeaking() {
        val empty = Clock()
        empty.idle = true
        empty.speaking.onUtteranceComplete()
        assertTrue(empty.changes.isEmpty())

        val stuck = Clock()
        stuck.idle = false
        stuck.speaking.onAudioQueued()
        stuck.idle = true
        stuck.speaking.onUtteranceComplete()
        assertEquals(listOf(true, false), stuck.changes)

        val interrupted = Clock()
        interrupted.idle = false
        interrupted.speaking.onAudioQueued()
        interrupted.speaking.onInterrupted()
        assertEquals(listOf(true, false), interrupted.changes)

        val dropped = Clock()
        dropped.idle = false
        dropped.speaking.onAudioQueued()
        dropped.speaking.onDropped()
        assertEquals(listOf(true, false), dropped.changes)

        val closed = Clock()
        closed.idle = false
        closed.speaking.onAudioQueued()
        closed.speaking.onClosed()
        assertEquals(listOf(true, false), closed.changes)
    }

    @Test
    fun muteClearsAFinishedUtteranceButNotAudioStillPlaying() {
        val playing = Clock()
        playing.idle = false
        playing.speaking.onAudioQueued()
        playing.speaking.onMuted()
        assertEquals(listOf(true), playing.changes)

        val finished = Clock()
        finished.idle = false
        finished.speaking.onAudioQueued()
        finished.idle = true
        finished.speaking.onMuted()
        assertEquals(listOf(true, false), finished.changes)
    }

    @Test
    fun anIdleCallbackWhileMoreAudioIsQueuedDoesNotEndSpeaking() {
        val clock = Clock()
        clock.idle = false
        clock.speaking.onAudioQueued()
        clock.speaking.onPlaybackIdle()
        assertEquals(listOf(true), clock.changes)
    }

    @Test
    fun aChunkAlreadyDrainedBeforePublicationDoesNotLeaveSpeakingStuck() {
        val clock = Clock()
        clock.speaking.onPlaybackIdle()
        clock.speaking.onAudioQueued()
        assertTrue(clock.changes.isEmpty())
    }

    @Test
    fun anOverlappingChunkIsNotHiddenByAStaleIdleSignal() {
        var idle = false
        val changes = CopyOnWriteArrayList<Boolean>()
        val falseStarted = CountDownLatch(1)
        val chunkQueued = CountDownLatch(1)
        val speaking =
            PlaybackSpeaking(
                isPlaybackIdle = { idle },
                onSpeaking = { value ->
                    changes += value
                    if (!value) {
                        falseStarted.countDown()
                        assertTrue(chunkQueued.await(2, TimeUnit.SECONDS))
                    }
                },
            )
        speaking.onAudioQueued()
        idle = true
        val idleThread = Thread { speaking.onPlaybackIdle() }
        idleThread.start()
        assertTrue(falseStarted.await(2, TimeUnit.SECONDS))
        idle = false
        speaking.onAudioQueued()
        chunkQueued.countDown()
        idleThread.join(2_000)
        assertEquals(listOf(true, false, true), changes.toList())
    }

    private class Clock {
        var idle: Boolean = true
        val changes = mutableListOf<Boolean>()
        val speaking =
            PlaybackSpeaking(
                isPlaybackIdle = { idle },
                onSpeaking = { changes += it },
            )
    }
}
