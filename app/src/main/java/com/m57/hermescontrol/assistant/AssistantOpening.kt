package com.m57.hermescontrol.assistant

/**
 * Opens the app from the assistant gesture and makes sure the panel really came up.
 *
 * Android drops an activity started from the background without an error. The gesture only counts as visible once the
 * session's own window is on screen, which is after `onShow`. Before that it works only if the app happened to have been
 * open recently, so never right after a restart. This waits for the window and tries again if nothing opened.
 */
internal class AssistantOpening(
    private val later: (delayMs: Long, action: () -> Unit) -> Unit,
    private val launch: () -> Unit,
    /** False when the full app opens instead. It does not report back, so it gets one try. */
    private val opensPanel: () -> Boolean,
    private val done: () -> Unit,
) {
    private var tries = 0
    private var over = false

    fun start() = later(WINDOW_SHOWN_MS, ::attempt)

    /** The panel is up, or the session went away. */
    fun finish() {
        if (over) return
        over = true
        done()
    }

    private fun attempt() {
        if (over) return
        if (tries == MAX_TRIES) return finish()
        tries++
        // #2174: this runs on a bare main-thread handler, and launch() starts an activity, which a restricted
        // build can refuse with an exception. A throw here would take the app down mid-gesture with nothing in
        // the log, so it counts as a dropped attempt: try again, and end cleanly once the tries are used up.
        runCatching { launch() }
        if (opensPanel()) later(RETRY_MS, ::attempt) else finish()
    }

    internal companion object {
        const val WINDOW_SHOWN_MS = 120L
        const val RETRY_MS = 500L
        const val MAX_TRIES = 3
    }
}
