package com.m57.hermescontrol.voice.live

/**
 * Speaking phase for the socket engines, driven by playback rather than by the server turn flag.
 *
 * The model stays "speaking" until the playback queue has really run out. Interruption, a dropped
 * reply, and closing the call end it immediately. An empty reply, and muting the mic once nothing
 * is still playing, end it too, so a turn that never produces audio cannot leave it stuck.
 *
 * The idle check and the speaking flag share one lock with [onAudioQueued], so a chunk that arrives
 * as the playback thread notices an empty queue cannot be published and then overwritten by that
 * stale idle. Listeners run outside the lock; a newer value caught up during a listener is sent
 * after it, so the last callback matches the flag.
 */
internal class PlaybackSpeaking(
    private val isPlaybackIdle: () -> Boolean,
    private val onSpeaking: (Boolean) -> Unit,
) {
    private val lock = Any()
    private var speaking = false
    private var delivered = false
    private var delivering = false

    fun onAudioQueued() {
        // The worker can have drained or flushed a short chunk before the socket thread gets here.
        if (synchronized(lock) { markLocked(!isPlaybackIdle()) }) drain()
    }

    /** The server finished this turn. Stay speaking while queued audio is still playing. */
    fun onUtteranceComplete() {
        endIfIdle()
    }

    /** The device finished the audio it was given, or a flush already dropped it. */
    fun onPlaybackIdle() {
        endIfIdle()
    }

    fun onInterrupted() {
        if (mark(false)) drain()
    }

    fun onDropped() {
        if (mark(false)) drain()
    }

    fun onClosed() {
        if (mark(false)) drain()
    }

    /**
     * Mic mute does not cut off audio that is still playing. It does clear a speaking flag that
     * has nothing left to play, which is how an empty or abandoned turn gets unstuck.
     */
    fun onMuted() {
        endIfIdle()
    }

    private fun endIfIdle() {
        val start =
            synchronized(lock) {
                if (!isPlaybackIdle()) return
                markLocked(false)
            }
        if (start) drain()
    }

    /** @return true when this caller must deliver. The idle check is not repeated. */
    private fun mark(value: Boolean): Boolean = synchronized(lock) { markLocked(value) }

    /** Caller holds [lock]. */
    private fun markLocked(value: Boolean): Boolean {
        speaking = value
        if (delivering || speaking == delivered) return false
        delivering = true
        return true
    }

    private fun drain() {
        while (true) {
            val next =
                synchronized(lock) {
                    if (speaking == delivered) {
                        delivering = false
                        return
                    }
                    delivered = speaking
                    delivered
                }
            onSpeaking(next)
        }
    }
}
