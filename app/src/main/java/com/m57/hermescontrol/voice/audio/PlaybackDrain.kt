package com.m57.hermescontrol.voice.audio

/**
 * When assistant audio has actually finished playing, in PCM frames.
 *
 * Frames stay outstanding from the moment they are queued until the device has played the bytes
 * that were written. Head movement while nothing is written does not retire them: a running
 * track's play head keeps walking during underrun. Callers that share this with an audio thread
 * must hold their own lock: this type does not.
 */
internal class PlaybackDrain {
    private var unwritten = 0L
    private var unplayed = 0L

    /** Nothing is waiting to be written, and nothing written is still unplayed. */
    val idle: Boolean
        get() = unwritten == 0L && unplayed == 0L

    fun onEnqueued(frames: Long) {
        if (frames <= 0L) return
        unwritten += frames
    }

    fun onWritten(frames: Long) {
        if (frames <= 0L || unwritten <= 0L) return
        val moved = minOf(frames, unwritten)
        unwritten -= moved
        unplayed += moved
    }

    /**
     * @return true only on the play that retires the last written frame, once nothing is left to write.
     */
    fun onPlayed(frames: Long): Boolean {
        if (frames <= 0L || unplayed <= 0L) return false
        unplayed = (unplayed - frames).coerceAtLeast(0L)
        return idle
    }

    /**
     * A write failed, so these frames will never reach the device. Already-written frames stay:
     * they may still be in the hardware buffer. @return true when nothing is left outstanding.
     */
    fun onWriteFailed(frames: Long): Boolean {
        if (frames <= 0L) return false
        unwritten = (unwritten - frames).coerceAtLeast(0L)
        return idle
    }

    /**
     * Drops whatever was still queued or sitting in the device. @return true when audio was in flight.
     */
    fun onFlush(): Boolean {
        val dropped = !idle
        unwritten = 0L
        unplayed = 0L
        return dropped
    }
}
