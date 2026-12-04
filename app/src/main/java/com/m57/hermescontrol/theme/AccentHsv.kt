package com.m57.hermescontrol.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

internal data class AccentHsv(
    val hue: Float,
    val saturation: Float,
    val value: Float,
) {
    fun toRgb(): Int = Color.hsv(hue, saturation, value).toArgb() and 0xFFFFFF
}

/** Unpacks a seed without quantizing the slider positions to integer degrees or percentages. */
internal fun accentHsv(rgb: Int): AccentHsv {
    val red = (rgb shr 16 and 0xFF) / 255f
    val green = (rgb shr 8 and 0xFF) / 255f
    val blue = (rgb and 0xFF) / 255f
    val value = maxOf(red, green, blue)
    val chroma = value - minOf(red, green, blue)
    val sector =
        when {
            chroma == 0f -> 0f
            value == red -> (green - blue) / chroma
            value == green -> 2f + (blue - red) / chroma
            else -> 4f + (red - green) / chroma
        }
    val hue = if (sector < 0f) (sector + 6f) * 60f else sector * 60f
    return AccentHsv(hue, if (value == 0f) 0f else chroma / value, value)
}
