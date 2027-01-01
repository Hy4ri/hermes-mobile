package com.m57.hermescontrol.assistant

/**
 * One assistant gesture opens the panel once.
 *
 * The launch is repeated until the panel is up, and Android can deliver an attempt late. Without this, an attempt that
 * arrives after the user closed the panel or left the assistant would open it again and start a call.
 */
internal object AssistantGestures {
    private var latest = System.nanoTime()
    private var open: Long? = null
    private var openedAt = 0L
    private var onAbandoned: (() -> Unit)? = null

    /** A new gesture. Any earlier one can no longer open the panel. */
    @Synchronized
    fun begin(
        now: Long = clock(),
        abandon: (() -> Unit)? = null,
    ): Long {
        cancelPending()
        openedAt = now
        onAbandoned = abandon
        return (++latest).also { open = it }
    }

    /** The user left before the panel was up. */
    @Synchronized
    fun cancel(gesture: Long) {
        if (open == gesture) cancelPending()
    }

    @Synchronized
    fun isPending(gesture: Long): Boolean = open == gesture

    @Synchronized
    fun cancelPending() {
        open = null
        val abandon = onAbandoned
        onAbandoned = null
        abandon?.invoke()
    }

    /** True once per gesture, while it is recent and not cancelled. */
    @Synchronized
    fun accept(
        gesture: Long,
        now: Long = clock(),
    ): Boolean {
        if (gesture != open) return false
        if (now - openedAt !in 0..VALID_MS) {
            cancelPending()
            return false
        }
        open = null
        onAbandoned = null // The panel now owns the picture, even if compression is still running.
        return true
    }

    private fun clock(): Long = System.nanoTime() / 1_000_000

    const val VALID_MS = 5_000L
}
