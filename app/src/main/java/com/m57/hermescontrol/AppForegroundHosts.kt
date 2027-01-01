package com.m57.hermescontrol

import androidx.annotation.MainThread

/**
 * Which of the app's activities are on screen. The full app and the assistant panel can be visible together, or
 * replace each other, and stopping one of them must not background a connection the other still uses.
 */
@MainThread
internal object AppForegroundHosts {
    private val visible = mutableSetOf<Any>()

    @Volatile
    private var resumedMain: Any? = null

    /** True while the full app is in front. Safe to read from any thread. */
    val isMainResumed: Boolean get() = resumedMain != null

    fun onResumed(
        host: Any,
        isMain: Boolean,
    ) {
        visible += host
        if (isMain) resumedMain = host
    }

    fun onPaused(host: Any) {
        if (resumedMain === host) resumedMain = null
    }

    /** Removes [host] and returns true when no host is left on screen. */
    fun onStopped(host: Any): Boolean {
        visible -= host
        return visible.isEmpty()
    }

    internal fun resetForTest() {
        visible.clear()
        resumedMain = null
    }
}
