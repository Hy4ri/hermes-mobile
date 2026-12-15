package com.m57.hermescontrol.voice.audio

import java.util.Base64
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure PCM16 helpers shared by the live transports and unit tests.
 *
 * Every live engine exchanges mono signed 16-bit little-endian PCM: capture runs at the device's
 * native rate and resamples to the vendor's input rate, playback is always 24 kHz PCM16.
 */
object LivePcmCodec {
    const val PLAYBACK_SAMPLE_RATE = 24_000

    /** Resample mono PCM16 with linear interpolation, clamping safely inside the Short range. */
    fun resamplePcm16(
        input: ShortArray,
        fromRate: Int,
        toRate: Int,
    ): ShortArray {
        require(fromRate > 0 && toRate > 0) { "Sample rates must be positive: $fromRate -> $toRate" }
        if (input.isEmpty()) return ShortArray(0)
        if (fromRate == toRate) return input.copyOf()
        val outSize =
            maxOf(
                1,
                ((input.size.toLong() * toRate + fromRate / 2) / fromRate).toInt(),
            )
        val output = ShortArray(outSize)
        val step = fromRate.toDouble() / toRate.toDouble()
        val lastIndex = input.size - 1
        for (i in 0 until outSize) {
            val sourcePosition = i * step
            val base = sourcePosition.toInt()
            if (base >= lastIndex) {
                output[i] = input[lastIndex]
            } else {
                val fraction = sourcePosition - base
                val left = input[base].toInt()
                val right = input[base + 1].toInt()
                val value = left + (right - left) * fraction
                output[i] =
                    value
                        .roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
            }
        }
        return output
    }

    /** Encode mono PCM16 samples as little-endian bytes. */
    fun encodePcm16Le(samples: ShortArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val value = samples[i].toInt()
            out[i * 2] = (value and 0xff).toByte()
            out[i * 2 + 1] = ((value shr 8) and 0xff).toByte()
        }
        return out
    }

    /** Decode little-endian PCM16 bytes; a trailing odd byte is ignored. */
    fun decodePcm16Le(bytes: ByteArray): ShortArray {
        val count = bytes.size / 2
        val out = ShortArray(count)
        for (i in 0 until count) {
            val low = bytes[i * 2].toInt() and 0xff
            val high = bytes[i * 2 + 1].toInt() and 0xff
            out[i] = (low or (high shl 8)).toShort()
        }
        return out
    }

    fun pcm16ToBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun pcm16FromBase64(text: String): ByteArray = Base64.getDecoder().decode(text)

    /** Duration of mono PCM16 [byteCount] bytes at [sampleRate] (48 bytes per ms at 24 kHz). */
    fun pcm16DurationMs(
        byteCount: Int,
        sampleRate: Int = PLAYBACK_SAMPLE_RATE,
    ): Long {
        require(sampleRate > 0) { "Sample rate must be positive: $sampleRate" }
        if (byteCount <= 0) return 0L
        return (byteCount.toLong() * 1000L) / (sampleRate.toLong() * 2L)
    }

    /** Normalized 0..1 RMS level of PCM16 [samples]. */
    fun rmsLevel(samples: ShortArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        for (sample in samples) {
            val value = sample.toDouble()
            sum += value * value
        }
        return ((sqrt(sum / samples.size) / 32768.0).coerceIn(0.0, 1.0)).toFloat()
    }

    /** Normalized 0..1 RMS level of little-endian PCM16 [bytes]. */
    fun rmsLevelLe(bytes: ByteArray): Float {
        val count = bytes.size / 2
        if (count == 0) return 0f
        var sum = 0.0
        for (i in 0 until count) {
            val low = bytes[i * 2].toInt() and 0xff
            val high = bytes[i * 2 + 1].toInt() and 0xff
            val value = (low or (high shl 8)).toShort().toDouble()
            sum += value * value
        }
        return ((sqrt(sum / count) / 32768.0).coerceIn(0.0, 1.0)).toFloat()
    }
}

/**
 * Tracks how many milliseconds of assistant audio were queued versus actually played back.
 *
 * On barge-in the transport snapshots [queuedMs] (the full utterance duration) and [heardMs] (what
 * left the speaker) before calling `flushPlayback()`, then truncates the reply caption at the last
 * whole word inside [heardMs].
 */
class PlaybackBargeInTracker {
    private val lock = Any()
    private var queued = 0L
    private var played = 0L

    val queuedMs: Long
        get() = synchronized(lock) { queued }

    val playedMs: Long
        get() = synchronized(lock) { played }

    val heardMs: Long
        get() = synchronized(lock) { minOf(played, queued) }

    fun enqueueMs(durationMs: Long) {
        if (durationMs <= 0L) return
        synchronized(lock) { queued += durationMs }
    }

    fun advancePlayedMs(deltaMs: Long) {
        if (deltaMs <= 0L) return
        synchronized(lock) { played = minOf(queued, played + deltaMs) }
    }

    fun advancePlayedFrames(
        frames: Long,
        sampleRate: Int,
    ) {
        if (frames <= 0L || sampleRate <= 0) return
        advancePlayedMs(frames * 1000L / sampleRate)
    }

    fun reset() {
        synchronized(lock) {
            queued = 0L
            played = 0L
        }
    }

    /** Returns the audio actually heard before the interrupt, then resets for the next utterance. */
    fun interruptAndReset(): Long =
        synchronized(lock) {
            val heard = minOf(played, queued)
            queued = 0L
            played = 0L
            heard
        }
}
