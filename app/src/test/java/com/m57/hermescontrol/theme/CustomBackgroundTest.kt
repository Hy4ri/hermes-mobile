package com.m57.hermescontrol.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomBackgroundTest {
    @Test
    fun allowsExactReadableColorAndAdjustsItInTheOtherMode() {
        val preset = ThemePreset.DEFAULT
        val rgb = 0xE7F4FF
        val light = resolveCustomThemePalette(preset, false, null, rgb)
        val dark = resolveCustomThemePalette(preset, true, null, rgb)

        assertFalse(light.backgroundAdjusted)
        assertEquals(accentColor(rgb), light.scheme.background)
        assertEquals(accentColor(rgb), light.scheme.surface)
        assertNotEquals(resolveColorScheme(preset, false).background, light.scheme.background)
        assertTrue(dark.backgroundAdjusted)
        assertNotEquals(accentColor(rgb), dark.scheme.background)
        assertNotEquals(resolveColorScheme(preset, true).background, dark.scheme.background)
    }

    @Test
    fun backgroundDoesNotChangeAccentElevatedCardsOrErrorRoles() {
        val preset = ThemePreset.AMOLED
        val original = resolveCustomThemePalette(preset, true, 0xFFBBD6, null)
        val updated = resolveCustomThemePalette(preset, true, 0xFFBBD6, 0x38BDF8)

        assertEquals(original.accentAdjusted, updated.accentAdjusted)
        assertNotEquals(original.scheme.background, updated.scheme.background)
        assertEquals(original.scheme.primary, updated.scheme.primary)
        assertEquals(original.scheme.secondary, updated.scheme.secondary)
        assertEquals(original.scheme.surfaceContainer, updated.scheme.surfaceContainer)
        assertEquals(original.scheme.surfaceContainerHighest, updated.scheme.surfaceContainerHighest)
        assertEquals(original.scheme.error, updated.scheme.error)
        assertEquals(original.scheme.errorContainer, updated.scheme.errorContainer)
    }

    @Test
    fun doesNotReduceTextOrIndicatorContrastBelowTheTargetOrPresetFloor() {
        val seeds = listOf(0x000000, 0xFFFFFF, 0x888888, 0xFF0000, 0x00FF00, 0x0000FF, 0xE7F4FF, 0x201744)
        for (preset in ThemePreset.entries) {
            for (dark in listOf(false, true)) {
                for (accent in listOf(null, 0xFFBBD6, 0x34104D)) {
                    val base = resolveCustomThemePalette(preset, dark, accent, null).scheme
                    val status = resolveStatusColors(preset, dark, customAccent = accent != null)
                    for (rgb in seeds) {
                        val result = resolveCustomThemePalette(preset, dark, accent, rgb).scheme
                        checkPalette(base, result, status, "$preset dark=$dark accent=$accent background=$rgb")
                    }
                }
            }
        }
    }

    private fun checkPalette(
        base: ColorScheme,
        result: ColorScheme,
        status: HermesStatusColors,
        context: String,
    ) {
        val text =
            listOf(
                base.onBackground,
                base.onSurface,
                base.onSurfaceVariant,
                base.primary,
                base.secondary,
                base.tertiary,
                base.error,
                status.success,
                status.warning,
                status.error,
                status.info,
            )
        val surfaces = listOf(base.background to result.background, base.surface to result.surface)
        for ((before, after) in surfaces) {
            text.forEach { checkContrast(4.5f, it, before, after, context) }
            checkContrast(3f, base.outline, before, after, context)
        }
        for (style in ChatBubbleStyle.entries) {
            val bubble = userBubbleColors(result, style)
            assertTrue(context, luminanceContrast(bubble.content.luminance(), bubble.container.luminance()) >= 4.5f)
        }
    }

    private fun checkContrast(
        target: Float,
        ink: Color,
        before: Color,
        after: Color,
        context: String,
    ) {
        val expected = minOf(target, luminanceContrast(ink.luminance(), before.luminance()))
        val actual = luminanceContrast(ink.luminance(), after.luminance())
        assertTrue("$context: contrast $actual < $expected", actual >= expected)
    }
}
