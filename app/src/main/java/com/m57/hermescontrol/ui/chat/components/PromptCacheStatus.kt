package com.m57.hermescontrol.ui.chat.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlin.math.floor
import kotlin.math.max

internal data class PromptCacheStatus(
    val live: Boolean? = null,
    val timeLeft: String? = null,
)

/**
 * Whether the prompt cache is live at [nowMs]: true before [warmUntil], false at or after
 * it (0 included: the next message rewrites the prefix), null while the window is unknown.
 */
internal fun promptCacheLive(
    warmUntil: Double?,
    nowMs: Long,
): Boolean? {
    val deadline = warmUntil?.takeIf { it.isFinite() } ?: return null
    return nowMs < deadline * 1000.0
}

/** Whole-minute countdown, matching desktop: `<1m`, `4m`, `1h 5m`. */
internal fun promptCacheTimeLeft(
    warmUntil: Double,
    nowMs: Long,
): String {
    val remaining = floor(warmUntil - nowMs / 1000.0).toLong()
    if (remaining < 60L) return "<1m"
    val minutes = (remaining / 60L) % 60L
    val hours = remaining / 3600L
    return if (hours > 0L) {
        if (minutes > 0L) "${hours}h ${minutes}m" else "${hours}h"
    } else {
        "${minutes}m"
    }
}

/** Epoch ms when the countdown label next changes: the next whole-minute boundary or deadline. */
internal fun promptCacheNextChangeMs(
    warmUntil: Double,
    nowMs: Long,
): Long {
    val remaining = max(0.0, warmUntil - nowMs / 1000.0)
    val nextBoundarySeconds = warmUntil - 60.0 * floor(remaining / 60.0)
    return (nextBoundarySeconds * 1000.0).toLong()
}

/** Re-emits a clock at each countdown boundary so a live pill flips to cold on time. */
@Composable
internal fun rememberPromptCacheStatus(warmUntil: Double?): PromptCacheStatus {
    val deadline = warmUntil?.takeIf { it.isFinite() }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(deadline) {
        nowMs = System.currentTimeMillis()
        if (deadline == null) return@LaunchedEffect
        while (true) {
            val current = System.currentTimeMillis()
            if (current >= deadline * 1000.0) break
            val nextChange = promptCacheNextChangeMs(deadline, current)
            delay(max(50L, nextChange - current))
            nowMs = System.currentTimeMillis()
        }
    }
    val live = promptCacheLive(deadline, nowMs)
    return PromptCacheStatus(
        live = live,
        timeLeft = if (live == true && deadline != null) promptCacheTimeLeft(deadline, nowMs) else null,
    )
}

/**
 * Tracks only whether a known prompt-cache window has gone cold, waking once at [warmUntil]
 * instead of ticking every minute while the cache is still live.
 */
@Composable
internal fun rememberPromptCacheIsCold(warmUntil: Double?): Boolean {
    val deadline = warmUntil?.takeIf { it.isFinite() }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(deadline) {
        nowMs = System.currentTimeMillis()
        if (deadline == null) return@LaunchedEffect
        val waitMs = (deadline * 1000.0).toLong() - nowMs
        if (waitMs > 0L) {
            delay(waitMs + 50L)
            nowMs = System.currentTimeMillis()
        }
    }
    return promptCacheLive(deadline, nowMs) == false
}
