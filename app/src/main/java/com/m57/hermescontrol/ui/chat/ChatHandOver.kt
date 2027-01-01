package com.m57.hermescontrol.ui.chat

import androidx.annotation.MainThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the shared chat and its call alive between the assistant panel closing and the full app showing them.
 *
 * It holds a lease of its own, so the order in which Android destroys one activity and creates the other does not
 * matter. When no receiver shows the chat in time, because the launch failed or nobody unlocked the app, the call
 * ends: a microphone must not stay open for a screen that never came. The agent's turn goes on either way.
 */
@MainThread
internal class ChatHandOver(
    private val scope: CoroutineScope,
    private val acquire: () -> Unit,
    private val release: () -> Unit,
    private val endCall: () -> Unit,
) {
    /** Set exactly while this holds its lease. */
    private var deadline: Job? = null
    private var isReceiverReady = false

    fun begin() {
        if (isReceiverReady) return
        val waiting = deadline
        if (waiting == null) acquire() else waiting.cancel()
        deadline =
            scope.launch {
                delay(TIMEOUT_MS)
                endCall()
                deadline = null
                release()
            }
    }

    /** The chat is on screen again: in the unlocked full app, or in a new panel that adopted the call. */
    fun onReceived() {
        val waiting = deadline ?: return
        waiting.cancel()
        deadline = null
        release()
    }

    /** Whether the full app has resumed Chat and its call controls are visible. */
    fun setReceiverReady(ready: Boolean) {
        isReceiverReady = ready
        if (ready) onReceived()
    }

    companion object {
        const val TIMEOUT_MS = 30_000L
    }
}
