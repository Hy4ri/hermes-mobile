package com.m57.hermescontrol.theme

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.m57.hermescontrol.data.config.ServerStoreState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBubbleStyleTest {
    @Test
    fun savedStyleIsIndependentOfAccentAndLegacySettingsUseSolid() {
        val before = Json.decodeFromString<ServerStoreState>("""{"customAccentRgb":16759766,"themePreset":"NORD"}""")
        assertEquals(ChatBubbleStyle.SOLID, before.customTheme.bubbleStyle)

        val newStyle = before.copy(chatBubbleStyle = ChatBubbleStyle.SOFT)
        val restored = Json.decodeFromString<ServerStoreState>(Json.encodeToString(newStyle))
        assertEquals(before.copy(chatBubbleStyle = ChatBubbleStyle.SOFT), restored)
        assertEquals(CustomThemeOptions(before.customAccentRgb, ChatBubbleStyle.SOFT), restored.customTheme)

        val styleOnly = restored.copy(customAccentRgb = null)
        val reopened = Json.decodeFromString<ServerStoreState>(Json.encodeToString(styleOnly))
        assertEquals(CustomThemeOptions(null, ChatBubbleStyle.SOFT), reopened.customTheme)
    }

    @Test
    fun solidKeepsThePrimaryFillButNeverUsesAnUnreadableForeground() {
        val pink = accentColor(0xEE86AC)
        val scheme = lightColorScheme(primary = pink, onPrimary = Color.White)
        val colors = userBubbleColors(scheme, ChatBubbleStyle.SOLID)
        assertEquals(pink, colors.container)
        assertEquals(Color.Black, colors.content)
        assertReadable("pink", colors)
    }

    @Test
    fun allStylesAreReadableAcrossPresetModesAndSampledAccents() {
        for (preset in ThemePreset.entries) {
            for (dark in listOf(false, true)) {
                val schemes =
                    listOf(resolveColorScheme(preset, dark)) +
                        listOf(0x000000, 0xFFFFFF, 0xFFBBD6, 0x006A68, 0x9233DD).map {
                            resolveCustomAccent(preset, dark, it).scheme
                        }
                for (scheme in schemes) {
                    assertEquals(scheme.primary, userBubbleColors(scheme, ChatBubbleStyle.SOLID).container)
                    assertEquals(
                        scheme.surfaceContainerHighest,
                        userBubbleColors(scheme, ChatBubbleStyle.NEUTRAL).container,
                    )
                    for (style in ChatBubbleStyle.entries) {
                        assertReadable("$preset dark=$dark style=$style", userBubbleColors(scheme, style))
                    }
                }
            }
        }
    }

    @Test
    fun softKeepsTheAccentWhileNeutralIgnoresIt() {
        for (dark in listOf(false, true)) {
            val pink = resolveCustomAccent(ThemePreset.DEFAULT, dark, 0xFFBBD6).scheme
            val blue = resolveCustomAccent(ThemePreset.DEFAULT, dark, 0x2868BC).scheme
            val soft = userBubbleColors(pink, ChatBubbleStyle.SOFT)
            assertNotEquals(soft.container, pink.primary)
            assertNotEquals(soft.container, pink.surfaceContainerHighest)
            assertNotEquals(soft, userBubbleColors(blue, ChatBubbleStyle.SOFT))
            assertEquals(
                userBubbleColors(pink, ChatBubbleStyle.NEUTRAL),
                userBubbleColors(blue, ChatBubbleStyle.NEUTRAL),
            )
        }
    }

    private fun assertReadable(
        label: String,
        colors: UserBubbleColors,
    ) {
        val a = colors.content.luminance()
        val b = colors.container.luminance()
        val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
        assertTrue("$label contrast is $ratio:1", ratio >= 4.5f)
    }
}
