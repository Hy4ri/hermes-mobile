package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.m57.hermescontrol.theme.CHAT_FONT_SCALE_PRESETS

/**
 * Accumulated pinch ratio, away from 1.0, needed before the text steps one
 * preset. 1.25 means the fingers must roughly quarter their separation again,
 * so a two-finger brush during a scroll changes nothing.
 *
 * Step-down is the reciprocal, so both directions need the same movement.
 */
const val CHAT_ZOOM_STEP_UP_RATIO = 1.25f

/** Reciprocal of [CHAT_ZOOM_STEP_UP_RATIO]. */
const val CHAT_ZOOM_STEP_DOWN_RATIO = 1f / CHAT_ZOOM_STEP_UP_RATIO

/** Result of folding a pinch ratio into a preset index. */
data class ChatZoomStep(
    /** Preset index to display. */
    val index: Int,
    /** Accumulated ratio carried into the next frame; reset after a step. */
    val ratio: Float,
)

/**
 * Pure hysteresis for pinch-to-zoom.
 *
 * Folds [accumulatedRatio] into [index], stepping at most one preset and
 * resetting the accumulator once a threshold is crossed — one deliberate
 * movement per step. At either end the ratio still resets, so reversing
 * direction steps immediately instead of having to undo the overshoot first.
 */
fun stepChatFontScale(
    index: Int,
    accumulatedRatio: Float,
): ChatZoomStep {
    if (!accumulatedRatio.isFinite()) return ChatZoomStep(index, 1f)
    return when {
        accumulatedRatio >= CHAT_ZOOM_STEP_UP_RATIO -> {
            ChatZoomStep((index + 1).coerceAtMost(CHAT_FONT_SCALE_PRESETS.lastIndex), 1f)
        }

        accumulatedRatio <= CHAT_ZOOM_STEP_DOWN_RATIO -> {
            ChatZoomStep((index - 1).coerceAtLeast(0), 1f)
        }

        else -> {
            ChatZoomStep(index, accumulatedRatio)
        }
    }
}

/**
 * Pinch-to-zoom for the chat transcript.
 *
 * Two-finger gestures report preset-index changes through [onIndexChange];
 * [currentIndex] is read once when a gesture starts, so a second pinch
 * continues from the size now in effect instead of a stale capture.
 *
 * Single-finger gestures are never consumed, so vertical scrolling, clicks and
 * long-presses inside the list keep working exactly as before.
 */
fun Modifier.pinchToChatFontScale(
    enabled: Boolean = true,
    currentIndex: () -> Int,
    onIndexChange: (Int) -> Unit,
): Modifier {
    if (!enabled) return this
    return pointerInput(enabled) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zooming = false
            var index = currentIndex()
            var accumulated = 1f
            while (true) {
                // Initial pass: run before the LazyColumn's scroll detector so
                // a two-finger pinch belongs to us, not the list beneath.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.count { it.pressed }
                if (pressed >= 2) {
                    zooming = true
                    val zoom = event.calculateZoom()
                    if (zoom.isFinite() && zoom > 0f) accumulated *= zoom
                    val step = stepChatFontScale(index, accumulated)
                    if (step.index != index) onIndexChange(step.index)
                    index = step.index
                    accumulated = step.ratio
                }
                if (zooming) {
                    // Own the gesture once a pinch has begun: keep consuming
                    // until every pointer lifts so a finger that outlives the
                    // other cannot scroll or fling the list away.
                    event.changes.forEach { it.consume() }
                }
                if (event.changes.none { it.pressed }) break
            }
        }
    }
}
