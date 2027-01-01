package com.m57.hermescontrol.assistant.panel

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.m57.hermescontrol.theme.ThemeRegistry
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class PanelOrbTest {
    private val loud = PanelOrbLevels(mic = 0.4f, assistant = 0.7f)

    @Test
    fun `every phase of a call looks different`() {
        val looks =
            listOf(
                VoiceLivePhase.IDLE,
                VoiceLivePhase.CONNECTING,
                VoiceLivePhase.LISTENING,
                VoiceLivePhase.THINKING,
                VoiceLivePhase.SPEAKING,
            ).map { panelOrbLook(it, isMuted = false) } + panelOrbLook(VoiceLivePhase.LISTENING, isMuted = true)

        assertEquals("Each has its own water level", looks.size, looks.map { it.fill }.toSet().size)
        val turns = looks.subList(2, 5)
        assertEquals("Whose turn it is shows in the colour", turns.size, turns.map { it.tone }.toSet().size)
        assertEquals("And without colour", turns.size, turns.map { it.halo }.toSet().size)
        looks.forEach { look ->
            assertTrue("The tide leaves the disc: $look", look.fill - look.ripple - look.voice >= 0f)
            assertTrue("The tide leaves the disc: $look", look.fill + look.ripple + look.voice <= 1f)
        }
    }

    @Test
    fun `muted is grey and still only when nothing else is happening`() {
        val listening = panelOrbLook(VoiceLivePhase.LISTENING, isMuted = false)
        listOf(VoiceLivePhase.IDLE, VoiceLivePhase.LISTENING, VoiceLivePhase.ERROR).forEach { phase ->
            val look = panelOrbLook(phase, isMuted = true)
            assertEquals(PanelOrbTone.QUIET, look.tone)
            assertEquals(0f, look.turnsPerSecond)
            assertEquals(0f, look.ripple)
            assertEquals(0f, look.waves)
            assertTrue(look.mutedMark)
            assertTrue(look.fill < listening.fill)
            assertEquals(0f, panelOrbLevel(phase, isMuted = true, loud))
        }
        listOf(VoiceLivePhase.THINKING, VoiceLivePhase.SPEAKING, VoiceLivePhase.CONNECTING).forEach { phase ->
            val open = panelOrbLook(phase, isMuted = false)
            assertEquals(open.copy(mutedMark = true), panelOrbLook(phase, isMuted = true))
        }
        assertEquals(0f, panelOrbLevel(VoiceLivePhase.THINKING, isMuted = true, loud))
        assertEquals(0f, panelOrbLevel(VoiceLivePhase.CONNECTING, isMuted = true, loud))
        assertEquals(
            "A muted reply follows the agent's voice, on the same scale as an open one",
            panelOrbLoudness(loud.assistant),
            panelOrbLevel(VoiceLivePhase.SPEAKING, isMuted = true, loud),
        )
        VoiceLivePhase.entries.forEach { assertFalse(panelOrbLook(it, isMuted = false).mutedMark) }
    }

    @Test
    fun `listening thinking and replying differ without colour`() {
        val listening = panelOrbLook(VoiceLivePhase.LISTENING, isMuted = false)
        val thinking = panelOrbLook(VoiceLivePhase.THINKING, isMuted = false)
        val speaking = panelOrbLook(VoiceLivePhase.SPEAKING, isMuted = false)

        assertTrue(speaking.fill > thinking.fill && thinking.fill > listening.fill)
        assertTrue(thinking.waves > listening.waves && listening.waves > speaking.waves)
        assertTrue(thinking.turnsPerSecond > speaking.turnsPerSecond)
        assertTrue(speaking.turnsPerSecond > listening.turnsPerSecond)
        assertNotEquals(listening.tone, thinking.tone)
        assertNotEquals(thinking.tone, speaking.tone)
    }

    @Test
    fun `the voice that lifts the tide is the one that has the floor`() {
        val levels = PanelOrbLevels(mic = 0.02f, assistant = 0.1f)
        assertEquals(panelOrbLoudness(0.02f), panelOrbLevel(VoiceLivePhase.LISTENING, isMuted = false, levels))
        assertEquals(panelOrbLoudness(0.1f), panelOrbLevel(VoiceLivePhase.SPEAKING, isMuted = false, levels))
        for (phase in listOf(VoiceLivePhase.IDLE, VoiceLivePhase.CONNECTING, VoiceLivePhase.THINKING)) {
            assertEquals(0f, panelOrbLevel(phase, isMuted = false, loud))
        }
    }

    @Test
    fun `ordinary speech moves the orb and a quiet room does not`() {
        assertEquals("A quiet room", 0f, panelOrbLoudness(0.002f))
        assertTrue("Soft speech", panelOrbLoudness(0.02f) > 0.35f)
        assertTrue("Normal speech", panelOrbLoudness(0.08f) > 0.7f)
        assertTrue("Louder is more", panelOrbLoudness(0.15f) > panelOrbLoudness(0.08f))
    }

    @Test
    fun `the orb answers a syllable at once and lets it fade`() {
        val listening = panelOrbLook(VoiceLivePhase.LISTENING, isMuted = false)
        var motion = PanelOrbMotion()
        repeat(5) { motion = motion.step(listening, level = 1f, seconds = FRAME) }
        assertTrue("Too slow to follow speech", motion.voice > 0.8f)
        repeat(5) { motion = motion.step(listening, level = 0f, seconds = FRAME) }
        assertTrue("Flickers between syllables", motion.voice > 0.4f)
    }

    @Test
    fun `broken levels never reach the drawing`() {
        fun level(mic: Float) =
            panelOrbLevel(VoiceLivePhase.LISTENING, isMuted = false, PanelOrbLevels(mic = mic, assistant = Float.NaN))

        assertEquals(0f, level(Float.NaN))
        assertEquals(0f, level(-3f))
        assertEquals(1f, level(8f))
        assertEquals(1f, level(Float.POSITIVE_INFINITY))
        assertEquals(
            0f,
            panelOrbLevel(
                VoiceLivePhase.SPEAKING,
                isMuted = true,
                PanelOrbLevels(mic = 0.4f, assistant = Float.NaN),
            ),
        )
    }

    @Test
    fun `the surface glides into a new phase and comes to rest when nothing is happening`() {
        val speaking = panelOrbLook(VoiceLivePhase.SPEAKING, isMuted = false)
        val muted = panelOrbLook(VoiceLivePhase.LISTENING, isMuted = true)
        var motion = PanelOrbMotion()
        repeat(120) { motion = motion.step(speaking, level = 1f, seconds = FRAME) }
        assertFalse(motion.isAtRest(speaking))
        assertNotEquals(0f, motion.voice)

        val first = motion.step(muted, level = 0f, seconds = FRAME)
        assertTrue("The voice drops at once", first.voice > motion.voice / 2f)
        assertTrue("The surface stops at once", first.speed > motion.speed / 2f)

        var frames = 0
        while (!motion.isAtRest(muted)) {
            motion = motion.step(muted, level = 0f, seconds = FRAME)
            assertTrue("The frame loop never ends", ++frames < 240)
        }
        assertEquals(motion, motion.step(muted, level = 0f, seconds = FRAME))
    }

    @Test
    fun `a muted reply keeps moving with the agent's voice`() {
        val speaking = panelOrbLook(VoiceLivePhase.SPEAKING, isMuted = true)
        val thinking = panelOrbLook(VoiceLivePhase.THINKING, isMuted = true)
        assertFalse(PanelOrbMotion().isAtRest(thinking))

        var motion = PanelOrbMotion()
        repeat(90) { motion = motion.step(speaking, level = 1f, seconds = FRAME) }
        assertFalse(motion.isAtRest(speaking))
        assertTrue(motion.speed > speaking.turnsPerSecond / 2f)
        assertTrue(motion.voice > speaking.voice / 2f)
    }

    @Test
    fun `a long pause between frames does not make the surface leap`() {
        val thinking = panelOrbLook(VoiceLivePhase.THINKING, isMuted = false)
        val before = PanelOrbMotion(turn = 0.2f, speed = thinking.turnsPerSecond)

        val after = before.step(thinking, level = 0f, seconds = 600f)
        assertTrue(after.turn - before.turn < 0.05f)
        assertEquals(before.turn, before.step(thinking, level = 0f, seconds = -1f).turn)
    }

    @Test
    fun `listening thinking and replying stay teal violet and peach on every theme`() {
        val tones =
            listOf(
                PanelOrbTone.LISTENING to { color: Color -> isTeal(color) },
                PanelOrbTone.THINKING to { color: Color -> isViolet(color) },
                PanelOrbTone.SPEAKING to { color: Color -> isPeach(color) },
            )
        assertNull(panelOrbPhaseColor(PanelOrbTone.QUIET, onDark = false))
        assertNull(panelOrbPhaseColor(PanelOrbTone.CONNECTING, onDark = true))
        ThemeRegistry.forEach { definition ->
            listOfNotNull(definition.palette.lightScheme, definition.palette.darkScheme).forEach { scheme ->
                val onDark = scheme.background.luminance() < 0.5f
                val colors =
                    tones.map { (tone, hue) ->
                        val color = checkNotNull(panelOrbPhaseColor(tone, onDark))
                        assertTrue(hue(color))
                        color
                    }
                assertEquals(tones.size, colors.toSet().size)
                colors.forEach { color ->
                    val disc = lerp(scheme.surfaceContainerHighest, color, PANEL_ORB_DISC_TINT)
                    val ratio = contrast(color, disc)
                    assertTrue("${definition.preset} contrast $ratio for $color", ratio >= 3f)
                }
            }
        }
    }

    @Test
    fun `muted stays on screen under everything but an error`() {
        val working = PanelStatus("working")
        val listening = PanelStatus("listening", isCallPhase = true)
        val failed = PanelStatus("failed", isError = true)
        val muted = PanelStatus("muted")

        assertEquals(listOf(listening), panelStatusLines(listening, muted = null))
        assertEquals(listOf(muted), panelStatusLines(listening, muted))
        assertEquals(listOf(muted, working), panelStatusLines(working, muted))
        assertEquals(listOf(failed, muted), panelStatusLines(failed, muted))
    }

    @Test
    fun `voice levels and the call timer do not change what the panel composes`() {
        val call = VoiceLiveUiState(phase = VoiceLivePhase.LISTENING)
        val louder = call.copy(micLevel = 0.5f, assistantLevel = 0.2f, elapsedSeconds = 9)

        assertEquals(call.withoutTicks(), louder.withoutTicks())
        assertNotEquals(call.withoutTicks(), louder.copy(isMuted = true).withoutTicks())
    }

    @Test
    fun `the message box stacks above the buttons only when they still fit`() {
        val button = 52
        val gap = 8
        val stack = button * 3 + gap * 2
        val infinite = Int.MAX_VALUE

        assertFalse(panelControlsStack(false, maxHeight = 400, buttonsStack = stack, gap = gap, minField = button))
        assertTrue(panelControlsStack(true, infinite, stack, gap, button))
        assertTrue(panelControlsStack(true, stack + gap + button, stack, gap, button))
        assertFalse(panelControlsStack(true, stack + gap + button - 1, stack, gap, button))
        assertFalse(panelControlsStack(true, maxHeight = 160, buttonsStack = stack, gap = gap, minField = button))
    }

    @Test
    fun `the frame clock has nothing to draw once the orb leaves the window`() {
        val window = Rect(0f, 0f, 400f, 800f)

        assertTrue(panelOrbIntersectsWindow(Rect(160f, 200f, 240f, 280f), window))
        assertTrue(panelOrbIntersectsWindow(Rect(0f, 760f, 80f, 840f), window))
        assertFalse(panelOrbIntersectsWindow(Rect(0f, 800f, 80f, 900f), window))
        assertFalse(panelOrbIntersectsWindow(Rect(0f, -100f, 80f, 0f), window))
        assertFalse(panelOrbIntersectsWindow(Rect(0f, 100f, 0f, 180f), window))
        assertFalse(panelOrbIntersectsWindow(Rect(10f, 10f, 20f, 20f), Rect(0f, 0f, 0f, 800f)))
    }

    @Test
    fun `the mute mark stays readable on the keyboard disc and inside it`() {
        val restDisc = 46f
        assertEquals(restDisc * 0.28f, panelOrbMuteBadgeRadius(restDisc, minBadgePx = 12f))

        val keyboardDisc = 18f
        val keyboard = panelOrbMuteBadgeRadius(keyboardDisc, minBadgePx = 12f)
        assertEquals(12f, keyboard)
        assertTrue(keyboard > keyboardDisc * 0.28f)
        val reach = panelOrbMuteBadgeReach(keyboardDisc, keyboard)
        assertTrue(hypot(reach, reach) + keyboard <= keyboardDisc + 0.05f)

        assertEquals(10f * 0.7f, panelOrbMuteBadgeRadius(discRadiusPx = 10f, minBadgePx = 100f))
        assertEquals(0f, panelOrbMuteBadgeRadius(0f, 12f))
    }

    private companion object {
        const val FRAME = 1f / 60f

        fun isTeal(color: Color): Boolean = color.green >= color.blue && color.green - color.red > 0.2f

        fun isViolet(color: Color): Boolean =
            color.blue > color.red && color.red > color.green && color.blue - color.green > 0.12f

        fun isPeach(color: Color): Boolean =
            color.red > color.green && color.green > color.blue && color.red - color.blue > 0.2f

        fun contrast(
            a: Color,
            b: Color,
        ): Float {
            val lighter = maxOf(a.luminance(), b.luminance())
            val darker = minOf(a.luminance(), b.luminance())
            return (lighter + 0.05f) / (darker + 0.05f)
        }
    }
}
