package com.m57.hermescontrol.voice.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LivePcmCodecTest {
    @Test
    fun resample_48kTo16k_decimatesExactFactor() {
        val input = ShortArray(48) { (it * 100).toShort() }

        val output = LivePcmCodec.resamplePcm16(input, fromRate = 48_000, toRate = 16_000)

        assertEquals(16, output.size)
        val expected = ShortArray(16) { input[it * 3] }
        assertArrayEquals(expected, output)
    }

    @Test
    fun resample_48kTo24k_halvesSamples() {
        val input = ShortArray(20) { (it * 500 - 5_000).toShort() }

        val output = LivePcmCodec.resamplePcm16(input, fromRate = 48_000, toRate = 24_000)

        assertEquals(10, output.size)
        val expected = ShortArray(10) { input[it * 2] }
        assertArrayEquals(expected, output)
    }

    @Test
    fun resample_44100To16k_interpolatesLinearlyAtFractionalPositions() {
        val input = ShortArray(441) { (it * 50).toShort() }

        val output = LivePcmCodec.resamplePcm16(input, fromRate = 44_100, toRate = 16_000)

        assertEquals(160, output.size)
        // Output index 1 sits at source position 2.75625, between 100 and 150.
        val expected = 100f + (150f - 100f) * (44_100f / 16_000f - 2f)
        assertTrue("expected ~$expected, got ${output[1]}", abs(output[1] - expected) <= 1f)
        assertTrue(output.minOrNull()!! >= 0)
        assertTrue(output.maxOrNull()!! <= 22000)
    }

    @Test
    fun resample_equalRatesPassesThroughAndEmptyInputStaysEmpty() {
        val input = shortArrayOf(-32768, -1, 0, 1, 32767)

        assertArrayEquals(input, LivePcmCodec.resamplePcm16(input, 24_000, 24_000))
        assertEquals(0, LivePcmCodec.resamplePcm16(ShortArray(0), 48_000, 16_000).size)
        assertEquals(0, LivePcmCodec.resamplePcm16(ShortArray(0), 16_000, 24_000).size)
    }

    @Test
    fun resample_extremeSamplesClampWithoutShortOverflow() {
        val input = ShortArray(30) { if (it % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE }

        val output = LivePcmCodec.resamplePcm16(input, fromRate = 48_000, toRate = 16_000)

        assertEquals(10, output.size)
        val expected = ShortArray(10) { input[it * 3] }
        assertArrayEquals(expected, output)
        assertTrue(output.all { it >= Short.MIN_VALUE && it <= Short.MAX_VALUE })
    }

    @Test
    fun pcm16LittleEndianEncodingRoundTripsAndIgnoresTrailingOddByte() {
        val samples = shortArrayOf(0, 1, -1, 0x1234, Short.MIN_VALUE, Short.MAX_VALUE)

        val bytes = LivePcmCodec.encodePcm16Le(samples)

        assertEquals(samples.size * 2, bytes.size)
        assertEquals(0x01.toByte(), bytes[2])
        assertEquals(0x00.toByte(), bytes[3])
        assertEquals((-1).toByte(), bytes[4])
        assertEquals((-1).toByte(), bytes[5])
        assertArrayEquals(samples, LivePcmCodec.decodePcm16Le(bytes))
        assertArrayEquals(samples, LivePcmCodec.decodePcm16Le(bytes + byteArrayOf(0x7F)))
    }

    @Test
    fun base64Pcm16RoundTripsChunk() {
        val bytes = ByteArray(64) { (it * 7 - 100).toByte() }

        val encoded = LivePcmCodec.pcm16ToBase64(bytes)
        val decoded = LivePcmCodec.pcm16FromBase64(encoded)

        assertArrayEquals(bytes, decoded)
        assertTrue(encoded.isNotEmpty())
    }

    @Test
    fun pcm16DurationMsUses48BytesPerMsAt24k() {
        assertEquals(0L, LivePcmCodec.pcm16DurationMs(0, 24_000))
        assertEquals(1L, LivePcmCodec.pcm16DurationMs(48, 24_000))
        assertEquals(20L, LivePcmCodec.pcm16DurationMs(960, 24_000))
        assertEquals(1_000L, LivePcmCodec.pcm16DurationMs(48_000, 24_000))
        assertEquals(1L, LivePcmCodec.pcm16DurationMs(32, 16_000))
    }

    @Test
    fun rmsLevelNormalizesBothShortArrayAndLittleEndianBytes() {
        assertEquals(0f, LivePcmCodec.rmsLevel(ShortArray(0)), 0f)
        assertEquals(0f, LivePcmCodec.rmsLevel(ShortArray(16)), 0f)
        assertEquals(1f, LivePcmCodec.rmsLevel(ShortArray(64) { Short.MAX_VALUE }), 0.001f)
        assertEquals(
            0.5f,
            LivePcmCodec.rmsLevel(ShortArray(64) { if (it % 2 == 0) 16_384 else -16_384 }),
            0.001f,
        )

        val samples = shortArrayOf(10_000, -10_000, 20_000, -20_000)
        assertEquals(
            LivePcmCodec.rmsLevel(samples),
            LivePcmCodec.rmsLevelLe(LivePcmCodec.encodePcm16Le(samples)),
            0.0001f,
        )
        assertEquals(0f, LivePcmCodec.rmsLevelLe(ByteArray(0)), 0f)
    }

    @Test
    fun playbackBargeInTrackerReportsHeardMsMidChunkAndResets() {
        val tracker = PlaybackBargeInTracker()
        assertEquals(0L, tracker.queuedMs)
        assertEquals(0L, tracker.playedMs)
        assertEquals(0L, tracker.heardMs)

        tracker.enqueueMs(40)
        // Half a 20 ms chunk (240 frames at 24 kHz = 10 ms) actually left the speaker.
        tracker.advancePlayedFrames(240, 24_000)
        assertEquals(40L, tracker.queuedMs)
        assertEquals(10L, tracker.playedMs)
        assertEquals(10L, tracker.heardMs)

        val heard = tracker.interruptAndReset()
        assertEquals(10L, heard)
        assertEquals(0L, tracker.queuedMs)
        assertEquals(0L, tracker.playedMs)
        assertEquals(0L, tracker.heardMs)

        tracker.enqueueMs(-5)
        tracker.advancePlayedMs(-5)
        assertEquals(0L, tracker.queuedMs)
        assertEquals(0L, tracker.playedMs)

        tracker.enqueueMs(20)
        tracker.advancePlayedFrames(48_000, 24_000)
        assertEquals(20L, tracker.playedMs)
        assertEquals(20L, tracker.heardMs)
    }
}
