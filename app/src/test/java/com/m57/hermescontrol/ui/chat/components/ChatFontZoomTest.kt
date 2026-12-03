package com.m57.hermescontrol.ui.chat.components

import com.m57.hermescontrol.theme.CHAT_FONT_SCALE_PRESETS
import com.m57.hermescontrol.theme.DEFAULT_CHAT_FONT_SCALE_INDEX
import com.m57.hermescontrol.theme.chatFontScaleForIndex
import com.m57.hermescontrol.theme.chatFontScaleIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatFontZoomTest {
    @Test
    fun `every preset resolves back to its own index`() {
        CHAT_FONT_SCALE_PRESETS.forEachIndexed { index, scale ->
            assertEquals(index, chatFontScaleIndex(scale))
            assertEquals(scale, chatFontScaleForIndex(index))
        }
    }

    @Test
    fun `values in the gaps resolve to the nearest preset`() {
        assertEquals(0, chatFontScaleIndex(0.9f))
        assertEquals(1, chatFontScaleIndex(0.95f))
        assertEquals(1, chatFontScaleIndex(1.06f))
        assertEquals(2, chatFontScaleIndex(1.10f))
        assertEquals(2, chatFontScaleIndex(1.22f))
        assertEquals(3, chatFontScaleIndex(1.25f))
        assertEquals(4, chatFontScaleIndex(9f))
        assertEquals(0, chatFontScaleIndex(0.2f))
    }

    @Test
    fun `non-finite scale resolves to the default preset`() {
        assertEquals(DEFAULT_CHAT_FONT_SCALE_INDEX, chatFontScaleIndex(Float.NaN))
        assertEquals(DEFAULT_CHAT_FONT_SCALE_INDEX, chatFontScaleIndex(Float.POSITIVE_INFINITY))
        assertEquals(DEFAULT_CHAT_FONT_SCALE_INDEX, chatFontScaleIndex(Float.NEGATIVE_INFINITY))
    }

    @Test
    fun `index outside the list clamps to the nearest end`() {
        assertEquals(CHAT_FONT_SCALE_PRESETS.first(), chatFontScaleForIndex(-2))
        assertEquals(CHAT_FONT_SCALE_PRESETS.last(), chatFontScaleForIndex(99))
    }

    @Test
    fun `ratio below both thresholds never steps`() {
        val step = stepChatFontScale(index = 2, accumulatedRatio = 1.1f)
        assertEquals(2, step.index)
        assertEquals(1.1f, step.ratio)
    }

    @Test
    fun `pinching out steps one preset up and resets the accumulator`() {
        val step = stepChatFontScale(index = 1, accumulatedRatio = CHAT_ZOOM_STEP_UP_RATIO)
        assertEquals(2, step.index)
        assertEquals(1f, step.ratio)
    }

    @Test
    fun `pinching in steps one preset down and resets the accumulator`() {
        val step = stepChatFontScale(index = 3, accumulatedRatio = CHAT_ZOOM_STEP_DOWN_RATIO)
        assertEquals(2, step.index)
        assertEquals(1f, step.ratio)
    }

    @Test
    fun `a large pinch still moves exactly one step`() {
        assertEquals(2, stepChatFontScale(index = 1, accumulatedRatio = 4f).index)
    }

    @Test
    fun `stepping clamps at both ends and still resets`() {
        val top = stepChatFontScale(index = CHAT_FONT_SCALE_PRESETS.lastIndex, accumulatedRatio = 3f)
        assertEquals(CHAT_FONT_SCALE_PRESETS.lastIndex, top.index)
        assertEquals(1f, top.ratio)

        val bottom = stepChatFontScale(index = 0, accumulatedRatio = 0.1f)
        assertEquals(0, bottom.index)
        assertEquals(1f, bottom.ratio)
    }

    @Test
    fun `reversing direction after reaching an end steps immediately`() {
        val atTop = stepChatFontScale(index = CHAT_FONT_SCALE_PRESETS.lastIndex, accumulatedRatio = 3f)
        val back = stepChatFontScale(index = atTop.index, accumulatedRatio = CHAT_ZOOM_STEP_DOWN_RATIO)
        assertEquals(CHAT_FONT_SCALE_PRESETS.lastIndex - 1, back.index)
    }

    @Test
    fun `non-finite ratio is ignored`() {
        val step = stepChatFontScale(index = 2, accumulatedRatio = Float.NaN)
        assertEquals(2, step.index)
        assertEquals(1f, step.ratio)
    }

    @Test
    fun `repeated small zooms accumulate into one step`() {
        var index = 1
        var ratio = 1f
        repeat(10) {
            ratio *= 1.03f
            val step = stepChatFontScale(index, ratio)
            index = step.index
            ratio = step.ratio
        }
        // Ten 3% movements cross 1.25 exactly once; the rest is carried over.
        assertEquals(2, index)
        assertEquals(1.0609f, ratio, 0.0001f)
    }
}
