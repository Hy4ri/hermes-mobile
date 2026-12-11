package com.m57.hermescontrol.theme.presets

import androidx.compose.ui.graphics.Color
import com.m57.hermescontrol.theme.PaletteColors
import com.m57.hermescontrol.theme.buildThemeDarkOnly

// ---------------------------------------------------------------------
// AMOLED — true-black variant of MonochromeTheme. Dark only:
// background is pure #000000 so OLED panels switch those pixels off,
// which MonochromeTheme's #121212 baseline doesn't give you.
// ---------------------------------------------------------------------

private val AmoledFloor = Color(0xFF000000) // background/surface/lowest — nothing darker exists
private val AmoledContainer = Color(0xFF0D0D0D) // surfaceContainer
private val AmoledContainerHigh = Color(0xFF1A1A1A) // surfaceContainerHigh, surfaceVariant
private val AmoledContainerHighest = Color(0xFF262626) // surfaceContainerHighest, primaryContainer
private val AmoledOutline = Color(0xFF808080)
private val AmoledOutlineVariant = Color(0xFF404040)
private val AmoledTextDim = Color(0xFFB3B3B3) // onSurfaceVariant
private val AmoledTextBright = Color(0xFFFFFFFF) // pure white for primary and text
private val AmoledSecondary = Color(0xFFCCCCCC) // secondary accent
private val AmoledTertiary = Color(0xFF999999) // tertiary accent
private val AmoledInversePrimary = Color(0xFF121212) // dark tone on the (light, fallback) inverseSurface

/**
 * AMOLED theme — dark-only variant of MonochromeTheme for
 * true-black displays. Background is pure #000000 rather than the
 * #121212 baseline the standard Monochrome preset uses, so surfaceContainerLowest
 * and surfaceContainerLow collapse to the same value — there's nothing
 * darker than black to separate them into. Light mode isn't shipped
 * (a light AMOLED theme is a contradiction); the dispatcher falls back
 * to the default theme.
 *
 * Surfaces and accents stay grayscale, but semantic indicators retain Default's
 * green/red/yellow/blue so connectivity states are recognizable on black.
 */
val AmoledTheme =
    buildThemeDarkOnly(
        dark =
            PaletteColors(
                primary = AmoledTextBright,
                onPrimary = AmoledFloor,
                primaryContainer = AmoledContainerHighest,
                onPrimaryContainer = AmoledTextBright,
                secondary = AmoledSecondary,
                onSecondary = AmoledFloor,
                secondaryContainer = AmoledContainerHigh,
                onSecondaryContainer = AmoledSecondary,
                tertiary = AmoledTertiary,
                onTertiary = AmoledFloor,
                tertiaryContainer = AmoledContainerHigh,
                onTertiaryContainer = AmoledTertiary,
                background = AmoledFloor,
                onBackground = AmoledTextBright,
                surface = AmoledFloor,
                onSurface = AmoledTextBright,
                surfaceVariant = AmoledContainerHigh,
                onSurfaceVariant = AmoledTextDim,
                surfaceDim = AmoledFloor,
                surfaceBright = AmoledContainerHighest,
                primaryFixed = AmoledTextBright,
                primaryFixedDim = AmoledTextBright,
                onPrimaryFixed = AmoledFloor,
                onPrimaryFixedVariant = AmoledFloor,
                secondaryFixed = AmoledSecondary,
                secondaryFixedDim = AmoledSecondary,
                onSecondaryFixed = AmoledFloor,
                onSecondaryFixedVariant = AmoledFloor,
                tertiaryFixed = AmoledTertiary,
                tertiaryFixedDim = AmoledTertiary,
                onTertiaryFixed = AmoledFloor,
                onTertiaryFixedVariant = AmoledFloor,
                surfaceContainerLowest = AmoledFloor,
                surfaceContainerLow = AmoledFloor,
                surfaceContainer = AmoledContainer,
                surfaceContainerHigh = AmoledContainerHigh,
                surfaceContainerHighest = AmoledContainerHighest,
                inverseSurface = AmoledTextBright,
                inverseOnSurface = AmoledFloor,
                inversePrimary = AmoledInversePrimary,
                outline = AmoledOutline,
                outlineVariant = AmoledOutlineVariant,
                scrim = Color.Black,
                status = requireNotNull(DefaultTheme.darkStatus),
            ),
    )
