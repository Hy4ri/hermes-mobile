package com.m57.hermescontrol.ui.chat.components

import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidPcmOutputTest {
    @Test
    fun `pcm16MonoBufferSizeBytes stays frame aligned at 22050 Hz`() {
        val size = pcm16MonoBufferSizeBytes(minBufferBytes = 4096, sampleRate = 22_050)
        assertEquals(11_024, size)
        assertEquals(0, size % 2)
    }

    @Test
    fun `pcm16MonoBufferSizeBytes honors larger platform minimum`() {
        assertEquals(16_384, pcm16MonoBufferSizeBytes(minBufferBytes = 16_384, sampleRate = 22_050))
    }
}
