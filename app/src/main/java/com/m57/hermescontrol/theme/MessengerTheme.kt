package com.m57.hermescontrol.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.m57.hermescontrol.R

/**
 * The personal messenger's design system: black and white, with green reserved for "done".
 *
 * Your messages and every commit action share one ink colour. Hermes replies sit in grey bubbles,
 * and the cards Hermes makes use the same neutral surfaces. Tokens mirror design/src/data.js
 * ("Sentence + Ink"), except secondary text, which is darkened to meet 4.5:1 contrast.
 */
@Composable
fun MessengerTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    HermesControlTheme(themePreference = if (dark) ThemePreference.DARK else ThemePreference.LIGHT) {
        val base = MaterialTheme.colorScheme
        val colors =
            remember(dark, base) {
                val paper = if (dark) Color(0xFF0B0B0C) else Color(0xFFFFFFFF)
                val ink = if (dark) Color(0xFFF4F4F5) else Color(0xFF111113)
                val quiet = if (dark) Color(0xFF9C9CA2) else Color(0xFF6B6B70)
                val bubble = if (dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F3)
                val card = if (dark) Color(0xFF161618) else Color(0xFFF5F5F6)
                val raised = if (dark) Color(0xFF2A2A2D) else Color(0xFFE6E6E9)
                val hairline = if (dark) Color(0xFF2C2C2F) else Color(0xFFE5E5E8)
                base.copy(
                    background = paper,
                    onBackground = ink,
                    surface = paper,
                    onSurface = ink,
                    surfaceContainerLowest = paper,
                    surfaceContainerLow = bubble,
                    surfaceContainer = card,
                    surfaceContainerHigh = raised,
                    surfaceContainerHighest = raised,
                    surfaceVariant = bubble,
                    onSurfaceVariant = quiet,
                    outlineVariant = hairline,
                    outline = quiet,
                    inverseSurface = ink,
                    inverseOnSurface = paper,
                    surfaceTint = paper,
                    primary = ink,
                    onPrimary = paper,
                    // Your own bubbles: the same ink as the commit buttons.
                    primaryContainer = ink,
                    onPrimaryContainer = paper,
                    secondary = ink,
                    onSecondary = paper,
                    secondaryContainer = raised,
                    onSecondaryContainer = ink,
                    tertiary = quiet,
                    onTertiary = paper,
                    tertiaryContainer = bubble,
                    onTertiaryContainer = ink,
                )
            }
        val type = remember { messengerTypography() }
        MaterialTheme(colorScheme = colors, typography = type, content = content)
    }
}

private fun dmSans(weight: Int) =
    Font(
        R.font.dm_sans,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
    )

/** DM Sans, the face used in the design study, at the four weights the app uses. */
val DmSans = FontFamily(dmSans(400), dmSans(500), dmSans(600), dmSans(700))

private fun TextStyle.dm(
    size: Int? = null,
    line: Int? = null,
    weight: FontWeight? = null,
): TextStyle =
    copy(
        fontFamily = DmSans,
        fontSize = size?.sp ?: fontSize,
        lineHeight = line?.sp ?: lineHeight,
        fontWeight = weight ?: fontWeight,
        // DM Sans is wide; a slight negative track matches the mockups.
        letterSpacing = (-0.006).em,
    )

internal fun messengerTypography(): androidx.compose.material3.Typography =
    with(Typography) {
        copy(
            displayLarge = displayLarge.dm(),
            displayMedium = displayMedium.dm(),
            displaySmall = displaySmall.dm(),
            headlineLarge = headlineLarge.dm(size = 34, line = 38, weight = FontWeight.Medium),
            headlineMedium = headlineMedium.dm(size = 28, line = 32, weight = FontWeight.SemiBold),
            headlineSmall = headlineSmall.dm(size = 22, line = 28, weight = FontWeight.Normal),
            titleLarge = titleLarge.dm(weight = FontWeight.SemiBold),
            titleMedium = titleMedium.dm(weight = FontWeight.SemiBold),
            titleSmall = titleSmall.dm(weight = FontWeight.SemiBold),
            bodyLarge = bodyLarge.dm(size = 16, line = 22, weight = FontWeight.Normal),
            bodyMedium = bodyMedium.dm(size = 14, line = 20),
            bodySmall = bodySmall.dm(size = 12, line = 16),
            labelLarge = labelLarge.dm(size = 15, weight = FontWeight.SemiBold),
            labelMedium = labelMedium.dm(),
            labelSmall = labelSmall.dm(),
        )
    }
