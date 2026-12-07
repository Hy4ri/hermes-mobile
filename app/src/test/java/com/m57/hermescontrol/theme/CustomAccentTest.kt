package com.m57.hermescontrol.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.m57.hermescontrol.data.config.ServerStoreState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomAccentTest {
    @Test
    fun seedRoundTripsWithoutReplacingPresetOrMaterialYou() {
        val old = Json.decodeFromString<ServerStoreState>("""{"themePreset":"NORD","useDynamicColors":true}""")
        assertNull(old.customAccentRgb)
        val applied = old.copy(customAccentRgb = 0x8050E0)
        val restored = Json.decodeFromString<ServerStoreState>(Json.encodeToString(applied))
        assertEquals(applied, restored)
        assertEquals(old, restored.copy(customAccentRgb = null))
    }

    @Test
    fun accentRequiresEntitlementAndDoesNotOverrideMaterialYou() {
        val seed = 0x8050E0
        assertEquals(seed, activeCustomAccent(seed, entitled = true, usesDynamicColors = false))
        assertNull(activeCustomAccent(seed, entitled = false, usesDynamicColors = false))
        assertNull(activeCustomAccent(seed, entitled = true, usesDynamicColors = true))
        assertNull(activeCustomAccent(null, entitled = true, usesDynamicColors = false))
        assertNull(activeCustomAccent(-1, entitled = true, usesDynamicColors = false))
        assertNull(activeCustomAccent(0x1000000, entitled = true, usesDynamicColors = false))
    }

    @Test
    fun hexInputAcceptsOnlyAnOpaqueSixDigitRgbSeed() {
        assertEquals(0x00A0FF, parseAccentHex(" #00a0fF "))
        assertEquals(0x000000, parseAccentHex("000000"))
        assertEquals("#00000F", accentHex(15))
        listOf("", "abc", "1234567", "ff123456", "+12345", "１２３４５６", "#badhex").forEach {
            assertNull("$it should be rejected", parseAccentHex(it))
        }
    }

    @Test
    fun pickerRoundTripsRgbAndPreservesHueWhileSaturationOrBrightnessChanges() {
        val channels = listOf(0, 1, 63, 127, 191, 254, 255)
        for (r in channels) {
            for (g in channels) {
                for (b in channels) {
                    val seed = (r shl 16) or (g shl 8) or b
                    assertEquals(accentHex(seed), seed, accentHsv(seed).toRgb())
                }
            }
        }
        assertEquals(0xFF0000, AccentHsv(360f, 1f, 1f).toRgb())
        val blue = AccentHsv(240f, 1f, 1f)
        assertEquals(0xFFFFFF, blue.copy(saturation = 0f).toRgb())
        assertEquals(0x000000, blue.copy(value = 0f).toRgb())
        assertEquals(0x0000FF, blue.copy(value = 0f).copy(value = 1f).toRgb())
    }

    @Test
    fun lowContrastSeedsAreAdjustedInTheAffectedModeOnly() {
        val pink = 0xFFBBD6
        val light = resolveCustomAccent(ThemePreset.DEFAULT, false, pink)
        val dark = resolveCustomAccent(ThemePreset.DEFAULT, true, pink)
        assertTrue(light.primaryAdjusted)
        assertFalse(dark.primaryAdjusted)
        assertEquals(accentColor(pink), dark.scheme.primary)
        checkContrast("pink against light background", light.scheme.primary, light.scheme.background, 4.5f)
        checkContrast("on pink", dark.scheme.onPrimary, dark.scheme.primary, 4.5f)

        val white = 0xFFFFFF
        assertTrue(resolveCustomAccent(ThemePreset.DEFAULT, false, white).primaryAdjusted)
        assertFalse(resolveCustomAccent(ThemePreset.DEFAULT, true, white).primaryAdjusted)

        val black = 0x000000
        assertFalse(resolveCustomAccent(ThemePreset.AMOLED, false, black).primaryAdjusted)
        assertTrue(resolveCustomAccent(ThemePreset.AMOLED, true, black).primaryAdjusted)
    }

    @Test
    fun customAccentKeepsDefaultStatusColorsReadableAcrossPresets() {
        for (dark in listOf(false, true)) {
            val defaultStatus = resolveStatusColors(ThemePreset.DEFAULT, dark)
            for (preset in ThemePreset.entries) {
                val status = resolveStatusColors(preset, dark, customAccent = true)
                val scheme = resolveCustomAccent(preset, dark, 0xFF0011).scheme
                assertEquals(defaultStatus, status)
                assertEquals(defaultStatus.error, scheme.error)
                assertEquals(defaultStatus.onError, scheme.onError)
                assertEquals(defaultStatus.errorContainer, scheme.errorContainer)
                assertEquals(defaultStatus.onErrorContainer, scheme.onErrorContainer)
                listOf(status.success, status.error, status.warning, status.info).forEach {
                    checkContrast("$preset dark=$dark status on custom surface", it, scheme.surface, 4.5f)
                }
                checkContrast("$preset dark=$dark error", scheme.onErrorContainer, scheme.errorContainer, 4.5f)
            }
        }
    }

    @Test
    fun generatedAccentRolesHaveContrastAcrossPresetsAndSeedExtremes() {
        val channelSamples = listOf(0, 1, 63, 127, 191, 254, 255)
        for (r in channelSamples) {
            for (g in channelSamples) {
                for (b in channelSamples) {
                    val seed = (r shl 16) or (g shl 8) or b
                    for (preset in ThemePreset.entries) {
                        val light = resolveCustomAccent(preset, false, seed).scheme
                        val dark = resolveCustomAccent(preset, true, seed).scheme
                        assertEquals(light.primaryFixed, dark.primaryFixed)
                        assertEquals(light.primaryFixedDim, dark.primaryFixedDim)
                        for ((darkMode, c) in listOf(false to light, true to dark)) {
                            val base = resolveColorScheme(preset, darkMode)
                            val label = "${accentHex(seed)} $preset dark=$darkMode"
                            assertEquals(base.surface, c.surface)
                            assertEquals(resolveStatusColors(ThemePreset.DEFAULT, darkMode).error, c.error)
                            assertEquals(base.secondary, c.secondary)
                            val surfaces =
                                listOf(
                                    c.background,
                                    c.surfaceVariant,
                                    c.surfaceBright,
                                    c.surfaceDim,
                                    c.surfaceContainerLowest,
                                    c.surfaceContainerLow,
                                    c.surfaceContainer,
                                    c.surfaceContainerHigh,
                                    c.surfaceContainerHighest,
                                )
                            surfaces.forEach { checkContrast(label, c.primary, it, 4.5f) }
                            checkContrast(label, c.primary, c.secondaryContainer, 3f)
                            checkContrast(label, c.onPrimary, c.primary, 4.5f)
                            checkContrast(label, c.onPrimaryContainer, c.primaryContainer, 4.5f)
                            checkContrast(label, c.onSurface, c.primaryContainer, 4.5f)
                            checkContrast(label, c.inversePrimary, c.inverseSurface, 4.5f)
                            checkContrast(label, c.onPrimaryFixed, c.primaryFixed, 4.5f)
                            checkContrast(label, c.onPrimaryFixedVariant, c.primaryFixedDim, 4.5f)
                        }
                    }
                }
            }
        }
    }

    private fun checkContrast(
        label: String,
        a: Color,
        b: Color,
        minimum: Float,
    ) {
        val lighter = maxOf(a.luminance(), b.luminance())
        val darker = minOf(a.luminance(), b.luminance())
        val ratio = (lighter + 0.05f) / (darker + 0.05f)
        assertTrue("$label: $a against $b has $ratio contrast; minimum $minimum", ratio >= minimum)
    }
}
