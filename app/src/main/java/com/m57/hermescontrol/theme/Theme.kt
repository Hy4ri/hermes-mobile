package com.m57.hermescontrol.theme

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.m57.hermescontrol.theme.presets.DefaultTheme
import kotlinx.serialization.Serializable

@Serializable
enum class ThemePreference { SYSTEM, LIGHT, DARK }

@Serializable
enum class ThemePreset { DEFAULT, MONOCHROME, GRUVBOX, CATPPUCCIN, AMOLED, NORD, GARNET, CUSTOM }

data class CustomThemeOptions(
    val accentRgb: Int? = null,
    val bubbleStyle: ChatBubbleStyle = ChatBubbleStyle.SOLID,
    val backgroundRgb: Int? = null,
)

val LocalThemePreference = compositionLocalOf { ThemePreference.SYSTEM }
val LocalThemePreset = compositionLocalOf { ThemePreset.DEFAULT }
val LocalChatFontScale = compositionLocalOf { 1.0f }

/**
 * Resolve the Material 3 [ColorScheme] for a preset + dark flag.
 *
 * A preset that doesn't ship the requested mode (DARK_ONLY / LIGHT_ONLY —
 * e.g. AMOLED has no light palette) falls back to the default theme's
 * palette for that mode.
 */
internal fun resolveColorScheme(
    preset: ThemePreset,
    darkTheme: Boolean,
): ColorScheme {
    val theme = preset.palette()
    // DefaultTheme is FULL — its scheme is never null for either mode.
    return theme.schemeFor(darkTheme) ?: requireNotNull(DefaultTheme.schemeFor(darkTheme))
}

/**
 * Resolve the semantic status colors for a preset + dark flag.
 * Custom accents always use the default green/red semantic palette for this mode.
 */
internal fun resolveStatusColors(
    preset: ThemePreset,
    darkTheme: Boolean,
    customAccent: Boolean = false,
): HermesStatusColors {
    val theme = if (customAccent) DefaultTheme else preset.palette()
    // DefaultTheme is FULL — its status colors are never null for either mode.
    return theme.statusFor(darkTheme) ?: requireNotNull(DefaultTheme.statusFor(darkTheme))
}

@RequiresApi(Build.VERSION_CODES.S)
internal fun resolveDynamicColorScheme(
    context: Context,
    darkTheme: Boolean,
): ColorScheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HermesControlTheme(
    themePreference: ThemePreference = LocalThemePreference.current,
    useDynamicColors: Boolean = false,
    themePreset: ThemePreset = ThemePreset.DEFAULT,
    chatFontScale: Float = LocalChatFontScale.current,
    customTheme: CustomThemeOptions = CustomThemeOptions(),
    content: @Composable () -> Unit,
) {
    val darkTheme =
        when (themePreference) {
            ThemePreference.SYSTEM -> isSystemInDarkTheme()
            ThemePreference.LIGHT -> false
            ThemePreference.DARK -> true
        }

    val context = LocalContext.current
    val dynamicAvailable =
        useDynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val isCustomPreset = themePreset == ThemePreset.CUSTOM
    val accent =
        if (isCustomPreset) {
            activeCustomColor(customTheme.accentRgb, dynamicAvailable)
        } else {
            null
        }
    val background =
        if (isCustomPreset) {
            activeCustomColor(customTheme.backgroundRgb, dynamicAvailable)
        } else {
            null
        }
    val statusColors = resolveStatusColors(themePreset, darkTheme, customAccent = accent != null)
    val colorScheme =
        if (dynamicAvailable) {
            resolveDynamicColorScheme(context, darkTheme)
        } else {
            remember(themePreset, darkTheme, accent, background) {
                resolveCustomThemePalette(themePreset, darkTheme, accent, background).scheme
            }
        }

    CompositionLocalProvider(
        LocalThemePreference provides themePreference,
        LocalThemePreset provides themePreset,
        LocalChatFontScale provides chatFontScale,
        LocalChatBubbleStyle provides customTheme.bubbleStyle,
        LocalHermesStatusColors provides statusColors,
        LocalSpacing provides SpacingDefaults,
        LocalMotion provides MotionDefaults,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            typography = Typography,
            shapes = HermesShapes,
            content = content,
        )
    }
}
