package com.m57.hermescontrol.voice.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-duplex PCM16 audio engine behind the live transports.
 *
 * Capture delivers resampled little-endian PCM16 chunks plus normalized mic levels; playback
 * accepts vendor PCM16 at 24 kHz, tracks barge-in progress and flushes within a frame.
 */
interface LiveAudioEngine {
    val playback: PlaybackBargeInTracker

    fun startCapture(
        targetSampleRate: Int,
        onChunk: (ByteArray) -> Unit,
        onMicLevel: (Float) -> Unit,
    )

    fun stopCapture()

    fun enqueuePlayback(
        pcmBytes: ByteArray,
        onLevel: (Float) -> Unit = {},
    )

    fun flushPlayback()

    fun setMuted(muted: Boolean)

    fun close()
}

/**
 * Android implementation using `VOICE_COMMUNICATION` capture with hardware AEC/NS/AGC and a 24 kHz
 * low-latency `AudioTrack`. Echo cancellation is attached to the `AudioRecord` session ID so
 * speakerphone barge-in does not loop the assistant's own voice back into the mic.
 */
class AndroidLiveAudioEngine(
    context: Context,
    private val captureSampleRate: Int = 48_000,
    private val playbackSampleRate: Int = LivePcmCodec.PLAYBACK_SAMPLE_RATE,
) : LiveAudioEngine {
    private val appContext: Context = context.applicationContext
    private val closed = AtomicBoolean(false)
    private val playbackLock = Any()
    private val playbackQueue = ArrayDeque<PlaybackChunk>()
    private var flushGeneration = 0
    private var lastHeadPosition = 0L

    private val recordLock = Any()
    private var audioRecord: AudioRecord? = null
    private var captureEffects: List<AudioEffect> = emptyList()
    private var captureThread: Thread? = null

    @Volatile
    private var capturing = false

    @Volatile
    private var muted = false

    override val playback: PlaybackBargeInTracker = PlaybackBargeInTracker()

    private val track: AudioTrack = buildTrack()
    private val playbackThread: Thread =
        Thread({ playbackLoop() }, "live-audio-playback").apply {
            isDaemon = true
            start()
        }

    override fun startCapture(
        targetSampleRate: Int,
        onChunk: (ByteArray) -> Unit,
        onMicLevel: (Float) -> Unit,
    ) {
        check(!closed.get()) { "Live audio engine is closed" }
        require(targetSampleRate > 0) { "Target sample rate must be positive: $targetSampleRate" }
        stopCapture()

        val minBuffer =
            AudioRecord.getMinBufferSize(
                captureSampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        if (minBuffer <= 0) throw IOException("Unsupported audio capture format")
        val recordBufferBytes = maxOf(minBuffer * 2, captureSampleRate / 10 * 2)
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("RECORD_AUDIO permission is required for Live Voice capture")
        }
        val record =
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                captureSampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                recordBufferBytes,
            )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IOException("Could not initialize live audio capture")
        }

        val sessionId = record.audioSessionId
        val effects = mutableListOf<AudioEffect>()

        fun attach(
            effect: AudioEffect?,
            available: Boolean,
        ) {
            if (effect != null && available) {
                effect.setEnabled(true)
                effects += effect
            } else {
                effect?.release()
            }
        }
        attach(AcousticEchoCanceler.create(sessionId), AcousticEchoCanceler.isAvailable())
        attach(NoiseSuppressor.create(sessionId), NoiseSuppressor.isAvailable())
        attach(AutomaticGainControl.create(sessionId), AutomaticGainControl.isAvailable())

        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IOException("Audio capture did not start")
            }
        } catch (e: Exception) {
            effects.forEach { runCatching { it.release() } }
            runCatching { record.release() }
            throw e
        }

        val chunkSamples = maxOf(captureSampleRate / 50, 256)
        val worker =
            Thread(
                {
                    val readBuffer = ShortArray(chunkSamples)
                    while (capturing && !closed.get()) {
                        val read =
                            record.read(
                                readBuffer,
                                0,
                                readBuffer.size,
                                AudioRecord.READ_NON_BLOCKING,
                            )
                        if (read < 0) break
                        if (read == 0) {
                            runCatching { Thread.sleep(5) }
                            continue
                        }
                        val samples = if (read == readBuffer.size) readBuffer else readBuffer.copyOf(read)
                        if (muted || closed.get()) {
                            onMicLevel(0f)
                            continue
                        }
                        val level = LivePcmCodec.rmsLevel(samples)
                        val resampled =
                            if (targetSampleRate == captureSampleRate) {
                                samples
                            } else {
                                LivePcmCodec.resamplePcm16(samples, captureSampleRate, targetSampleRate)
                            }
                        onChunk(LivePcmCodec.encodePcm16Le(resampled))
                        onMicLevel(level)
                    }
                },
                "live-audio-capture",
            ).apply { isDaemon = true }

        synchronized(recordLock) {
            audioRecord = record
            captureEffects = effects
            captureThread = worker
            capturing = true
        }
        worker.start()
    }

    override fun stopCapture() {
        val record: AudioRecord?
        val effects: List<AudioEffect>
        val worker: Thread?
        synchronized(recordLock) {
            record = audioRecord
            effects = captureEffects
            worker = captureThread
            audioRecord = null
            captureEffects = emptyList()
            captureThread = null
            capturing = false
        }
        if (record != null) runCatching { record.stop() }
        if (worker != null && worker != Thread.currentThread()) {
            runCatching { worker.join(500) }
        }
        effects.forEach { runCatching { it.release() } }
        if (record != null) runCatching { record.release() }
    }

    override fun enqueuePlayback(
        pcmBytes: ByteArray,
        onLevel: (Float) -> Unit,
    ) {
        if (closed.get() || pcmBytes.isEmpty()) return
        val chunk =
            PlaybackChunk(
                bytes = pcmBytes,
                level = LivePcmCodec.rmsLevelLe(pcmBytes),
                onLevel = onLevel,
            )
        val durationMs = LivePcmCodec.pcm16DurationMs(pcmBytes.size, playbackSampleRate)
        synchronized(playbackLock) {
            if (closed.get()) return
            playback.enqueueMs(durationMs)
            playbackQueue.addLast(chunk)
        }
    }

    override fun flushPlayback() {
        if (closed.get()) return
        synchronized(playbackLock) {
            playbackQueue.clear()
            flushGeneration += 1
            playback.interruptAndReset()
            runCatching {
                track.pause()
                track.flush()
                track.play()
            }
            lastHeadPosition = currentHeadPosition()
        }
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        stopCapture()
        synchronized(playbackLock) {
            playbackQueue.clear()
            flushGeneration += 1
        }
        runCatching { playbackThread.join(500) }
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.release() }
        playback.reset()
    }

    private fun buildTrack(): AudioTrack {
        val minBuffer =
            AudioTrack.getMinBufferSize(
                playbackSampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        if (minBuffer <= 0) throw IOException("Unsupported live audio output format")
        val attributes =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        val format =
            AudioFormat
                .Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(playbackSampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
        val audioTrack =
            AudioTrack
                .Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minBuffer, playbackSampleRate / 20 * 2))
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
        if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
            audioTrack.release()
            throw IOException("Could not initialize live audio playback")
        }
        audioTrack.play()
        return audioTrack
    }

    private fun playbackLoop() {
        while (!closed.get()) {
            val next =
                synchronized(playbackLock) {
                    pollHeadLocked()
                    val chunk = playbackQueue.removeFirstOrNull()
                    chunk?.let { it to flushGeneration }
                }
            if (next == null) {
                runCatching { Thread.sleep(10) }
                continue
            }
            val (chunk, generation) = next
            chunk.onLevel(chunk.level)
            var offset = 0
            var aborted = false
            while (offset < chunk.bytes.size && !aborted && !closed.get()) {
                var idle = false
                synchronized(playbackLock) {
                    if (closed.get() || flushGeneration != generation) {
                        aborted = true
                    } else {
                        val slice = minOf(MAX_WRITE_BYTES, chunk.bytes.size - offset)
                        val written =
                            track.write(
                                chunk.bytes,
                                offset,
                                slice,
                                AudioTrack.WRITE_NON_BLOCKING,
                            )
                        when {
                            written > 0 -> {
                                offset += written
                                pollHeadLocked()
                            }

                            written < 0 -> {
                                aborted = true
                            }

                            else -> {
                                idle = true
                            }
                        }
                    }
                }
                if (idle) runCatching { Thread.sleep(5) }
            }
            if (!aborted && !closed.get()) {
                synchronized(playbackLock) {
                    if (flushGeneration == generation && playbackQueue.isEmpty()) {
                        chunk.onLevel(0f)
                    }
                }
            }
        }
    }

    private fun pollHeadLocked() {
        val head = currentHeadPosition()
        val delta = head - lastHeadPosition
        if (delta > 0L) {
            playback.advancePlayedFrames(delta, playbackSampleRate)
            lastHeadPosition = head
        } else if (delta < 0L) {
            lastHeadPosition = head
        }
    }

    private fun currentHeadPosition(): Long = track.playbackHeadPosition.toLong() and 0xffffffffL

    private class PlaybackChunk(
        val bytes: ByteArray,
        val level: Float,
        val onLevel: (Float) -> Unit,
    )

    private companion object {
        /** 20 ms at 24 kHz mono PCM16: bounds the lock hold so flush stays under the barge-in budget. */
        const val MAX_WRITE_BYTES = 960
    }
}
