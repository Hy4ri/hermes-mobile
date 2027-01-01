package com.m57.hermescontrol.voice.live

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** A tool can arrive before ASR. A turn can go to chat or be handled locally, but never both. */
internal class LiveInputDecision {
    private enum class Outcome {
        DELEGATE,
        DROP,
        UNCONFIRMED,
    }

    private val decision = CompletableDeferred<Outcome>()

    val isResolved: Boolean get() = decision.isCompleted

    @Volatile
    var isUnconfirmed: Boolean = false
        private set

    /** Only finalized input can authorize a delegation or a local command. */
    @Synchronized
    fun finish(checkCommand: () -> Boolean): Boolean {
        if (decision.isCompleted) return false
        return checkCommand().also { decision.complete(if (it) Outcome.DROP else Outcome.DELEGATE) }
    }

    @Synchronized
    fun abandon() {
        decision.complete(Outcome.DROP)
    }

    @Synchronized
    fun fail() {
        if (decision.isCompleted) return
        isUnconfirmed = true
        decision.complete(Outcome.UNCONFIRMED)
    }

    suspend fun allowsDelegation(onUnconfirmed: () -> Unit = {}): Boolean {
        val outcome =
            withTimeoutOrNull(FINAL_INPUT_TIMEOUT_MS) { decision.await() } ?: run {
                fail()
                decision.await()
            }
        if (outcome == Outcome.UNCONFIRMED) onUnconfirmed()
        return outcome == Outcome.DELEGATE
    }

    private companion object {
        const val FINAL_INPUT_TIMEOUT_MS = 12_000L
    }
}
