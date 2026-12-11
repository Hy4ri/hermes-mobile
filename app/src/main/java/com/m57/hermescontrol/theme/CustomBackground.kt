package com.m57.hermescontrol.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

internal const val DEFAULT_CUSTOM_BACKGROUND_RGB = 0xC8DDF0

internal data class CustomBackgroundPalette(
    val scheme: ColorScheme,
    val adjusted: Boolean,
)

/** Keep text and controls readable without changing their colors or the preset's cards. */
internal fun resolveCustomBackground(
    scheme: ColorScheme,
    status: HermesStatusColors,
    rgb: Int,
): CustomBackgroundPalette {
    val seed = accentColor(rgb)
    val text =
        listOf(
            scheme.onBackground,
            scheme.onSurface,
            scheme.onSurfaceVariant,
            scheme.primary,
            scheme.secondary,
            scheme.tertiary,
            scheme.error,
            status.success,
            status.warning,
            status.error,
            status.info,
        )
    val constraints = text.map { it.luminance() to 4.5f } + (scheme.outline.luminance() to 3f)

    fun resolve(base: Color): Color {
        val baseLuminance = base.luminance()

        // Each pair constrains one side of a luminance interval. Preserve polarity as well
        // as contrast: a light background should not cross over to the other side of its ink.
        fun accepts(luminance: Float): Boolean =
            constraints.all { (ink, target) ->
                (luminance >= ink) == (baseLuminance >= ink) &&
                    luminanceContrast(luminance, ink) >= minOf(target, luminanceContrast(baseLuminance, ink))
            }

        if (accepts(seed.luminance())) return seed
        // Lighten or darken the seed without introducing the preset's hue. If a
        // neutral endpoint is not valid for this preset, retreat toward the original.
        val neutral = if (baseLuminance >= 0.5f) Color.White else Color.Black
        val endpoint = if (accepts(neutral.luminance())) neutral else base
        var low = 0f
        var high = 1f
        var result = endpoint
        repeat(14) {
            val weight = (low + high) / 2
            val candidate = seed.copy(alpha = weight).compositeOver(endpoint)
            if (accepts(candidate.luminance())) {
                low = weight
                result = candidate
            } else {
                high = weight
            }
        }
        return result
    }

    val background = resolve(scheme.background)
    val surface = if (scheme.surface == scheme.background) background else resolve(scheme.surface)
    return CustomBackgroundPalette(
        scheme.copy(background = background, surface = surface),
        adjusted = background != seed || surface != seed,
    )
}

internal data class CustomThemePalette(
    val scheme: ColorScheme,
    val accentAdjusted: Boolean,
    val backgroundAdjusted: Boolean,
)

internal fun resolveCustomThemePalette(
    preset: ThemePreset,
    darkTheme: Boolean,
    accentRgb: Int?,
    backgroundRgb: Int?,
): CustomThemePalette {
    val accent = accentRgb?.let { resolveCustomAccent(preset, darkTheme, it) }
    val scheme = accent?.scheme ?: resolveColorScheme(preset, darkTheme)
    val background =
        backgroundRgb?.let {
            resolveCustomBackground(scheme, resolveStatusColors(preset, darkTheme, customAccent = accent != null), it)
        }
    return CustomThemePalette(
        background?.scheme ?: scheme,
        accent?.primaryAdjusted == true,
        background?.adjusted == true,
    )
}
