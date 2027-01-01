package com.m57.hermescontrol.assistant

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The one picture of the app underneath that Android hands over with the assistant gesture.
 *
 * Android does not let an assistant take a picture on its own later, so this is the only one there is. It stays in this
 * process's memory: it is not written to storage, logged or sent, and it reaches the composer only after the user
 * taps Screen or Add this screen. It is dropped when the panel closes, when the phone locks, and after [KEEP_MS].
 */
internal object GestureScreen {
    class Picture internal constructor(
        val bytes: ByteArray,
        internal val heldAt: Long,
    )

    private var ticket = 0
    private val _preview = MutableStateFlow<Picture?>(null)
    val preview = _preview.asStateFlow()
    private var watch: Watch? = null

    /** Calls back when the screen goes off, the phone is unlocked again or [KEEP_MS] is over, whatever the panel does. */
    interface Watch {
        fun start(gone: () -> Unit)

        fun stop()
    }

    /** A new gesture. The earlier picture goes, and only the returned ticket can store a new one. */
    @Synchronized
    fun expect(watch: Watch? = null): Int {
        clear()
        this.watch = watch
        val current = ticket
        watch?.start { clear(current) }
        return current
    }

    /** Ignored when the panel closed or another gesture came while the picture was being prepared. */
    @Synchronized
    fun hold(
        ticket: Int,
        bytes: ByteArray?,
        now: Long,
    ) {
        if (ticket != this.ticket || bytes == null || bytes.isEmpty()) return
        _preview.value = Picture(bytes, now)
    }

    /** Claim only the picture the user tapped. A stale shortcut cannot claim the next gesture or start a capture. */
    @Synchronized
    fun takePicture(
        now: Long,
        expected: Picture? = null,
    ): ByteArray? {
        val picture = _preview.value ?: return null
        if (expected != null && picture !== expected) return null
        clear()
        return picture.bytes.takeIf { now - picture.heldAt in 0..KEEP_MS }
    }

    @Synchronized
    fun clear(ticket: Int) {
        if (ticket == this.ticket) clear()
    }

    @Synchronized
    fun clear() {
        ticket++
        _preview.value = null
        watch?.stop()
        watch = null
    }

    const val KEEP_MS = 10 * 60_000L
}
