package com.m57.hermescontrol.theme

import kotlin.math.abs

/**
 * Discrete chat text scales (issue #1004), shared by the Settings → Chat
 * slider and the pinch-to-zoom gesture.
 *
 * One list keeps both controls honest: every value either control writes is
 * exactly one of these, so Settings can never land in a gap between presets
 * and mis-report the active size as Default.
 */
val CHAT_FONT_SCALE_PRESETS: List<Float> = listOf(0.85f, 1.0f, 1.15f, 1.30f, 1.50f)

/** Index of the 1.0× preset, used as the fallback for unknown input. */
const val DEFAULT_CHAT_FONT_SCALE_INDEX: Int = 1

/** Index of the preset closest to [scale]; non-finite input resolves to the default. */
fun chatFontScaleIndex(scale: Float): Int {
    if (!scale.isFinite()) return DEFAULT_CHAT_FONT_SCALE_INDEX
    return CHAT_FONT_SCALE_PRESETS
        .indices
        .minByOrNull { abs(CHAT_FONT_SCALE_PRESETS[it] - scale) }
        ?: DEFAULT_CHAT_FONT_SCALE_INDEX
}

/** The preset at [index], clamped into range. */
fun chatFontScaleForIndex(index: Int): Float =
    CHAT_FONT_SCALE_PRESETS[index.coerceIn(0, CHAT_FONT_SCALE_PRESETS.lastIndex)]
