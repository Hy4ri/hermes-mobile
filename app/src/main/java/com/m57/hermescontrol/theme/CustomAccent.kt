package com.m57.hermescontrol.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import java.util.Locale

internal const val DEFAULT_CUSTOM_ACCENT_RGB = 0x7851C8
private val accentHexPattern = Regex("[0-9a-fA-F]{6}")

internal fun parseAccentHex(input: String): Int? =
    input
        .trim()
        .removePrefix("#")
        .takeIf(accentHexPattern::matches)
        ?.toInt(16)

internal fun accentHex(rgb: Int): String = String.format(Locale.ROOT, "#%06X", rgb)

internal fun isAccentRgb(rgb: Int): Boolean = rgb in 0..0xFFFFFF

internal fun activeCustomAccent(
    rgb: Int?,
    entitled: Boolean,
    usesDynamicColors: Boolean,
): Int? = if (entitled && !usesDynamicColors) rgb?.takeIf(::isAccentRgb) else null

internal fun accentColor(rgb: Int): Color = Color(0xFF000000.toInt() or rgb)

internal fun accentOnColor(fill: Color): Color {
    val luminance = fill.luminance()
    return if (luminanceContrast(luminance, 0f) >= luminanceContrast(luminance, 1f)) Color.Black else Color.White
}

internal data class CustomAccentPalette(
    val scheme: ColorScheme,
    val primaryAdjusted: Boolean,
)

/** The preset owns surfaces and secondary accents. Status colors follow Default, not the seed. */
internal fun resolveCustomAccent(
    preset: ThemePreset,
    darkTheme: Boolean,
    rgb: Int,
): CustomAccentPalette {
    val base = resolveColorScheme(preset, darkTheme)
    val seed = accentColor(rgb)
    val primaryLimit = if (darkTheme) Color.White else Color.Black
    val surfaces =
        listOf(
            base.background,
            base.surface,
            base.surfaceVariant,
            base.surfaceBright,
            base.surfaceDim,
            base.surfaceContainerLowest,
            base.surfaceContainerLow,
            base.surfaceContainer,
            base.surfaceContainerHigh,
            base.surfaceContainerHighest,
        ).map(Color::luminance)
    val sliderTrack = base.secondaryContainer.luminance()
    val primary =
        adjustToward(seed, primaryLimit) { luminance ->
            surfaces.all { luminanceContrast(luminance, it) >= 4.5f } && luminanceContrast(luminance, sliderTrack) >= 3f
        }
    val container = seed.copy(alpha = 0.22f).compositeOver(base.surface)
    val surfaceText = base.onSurface.luminance()
    val readableContainer = adjustToward(container, base.surface) { luminanceContrast(it, surfaceText) >= 4.5f }
    val inverseSurface = base.inverseSurface.luminance()
    val status = resolveStatusColors(preset, darkTheme, customAccent = true)
    return CustomAccentPalette(
        scheme =
            base.copy(
                primary = primary,
                onPrimary = accentOnColor(primary),
                primaryContainer = readableContainer,
                onPrimaryContainer = base.onSurface,
                surfaceTint = primary,
                inversePrimary =
                    adjustToward(seed, if (darkTheme) Color.Black else Color.White) {
                        luminanceContrast(it, inverseSurface) >= 4.5f
                    },
                primaryFixed = seed.copy(alpha = 0.30f).compositeOver(Color.White),
                primaryFixedDim = seed.copy(alpha = 0.45f).compositeOver(Color.White),
                onPrimaryFixed = Color.Black,
                onPrimaryFixedVariant = Color.Black,
                error = status.error,
                onError = status.onError,
                errorContainer = status.errorContainer,
                onErrorContainer = status.onErrorContainer,
            ),
        primaryAdjusted = primary != seed,
    )
}

/** Find a small shade adjustment toward an accessible endpoint on the current surface ladder. */
private inline fun adjustToward(
    color: Color,
    endpoint: Color,
    accepts: (Float) -> Boolean,
): Color {
    if (accepts(color.luminance())) return color
    var low = 0f
    var high = 1f
    var best = endpoint
    repeat(12) {
        val amount = (low + high) / 2f
        val candidate = endpoint.copy(alpha = amount).compositeOver(color)
        if (accepts(candidate.luminance())) {
            best = candidate
            high = amount
        } else {
            low = amount
        }
    }
    return best
}

internal fun luminanceContrast(
    a: Float,
    b: Float,
): Float = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
