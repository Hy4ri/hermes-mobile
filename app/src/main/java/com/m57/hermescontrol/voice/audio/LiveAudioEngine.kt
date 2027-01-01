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

    /**
     * Mute assistant playout immediately. The playback clock keeps running, so barge-in, heard-so-far
     * and the speaking phase stay on time. Does not touch the microphone, the phone volume, or audio focus.
     * A new engine starts audible; the flag is not stored anywhere else.
     */
    fun setVoiceSilenced(silenced: Boolean) {}

    /** True when nothing is queued and the device has played everything it was given. */
    fun isPlaybackIdle(): Boolean = playback.playedMs >= playback.queuedMs

    /**
     * Fired when playback has really run out, and when a flush drops audio that was still in flight.
     * May run on the playback thread. Silence does not stop it.
     */
    fun setPlaybackIdleListener(listener: (() -> Unit)?) {}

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
    private val drain = PlaybackDrain()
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

    @Volatile
    private var voiceSilenced = false

    @Volatile
    private var playbackIdleListener: (() -> Unit)? = null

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
                effects += effect
                effect.setEnabled(true)
            } else {
                effect?.release()
            }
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

        try {
            attach(AcousticEchoCanceler.create(sessionId), AcousticEchoCanceler.isAvailable())
            attach(NoiseSuppressor.create(sessionId), NoiseSuppressor.isAvailable())
            attach(AutomaticGainControl.create(sessionId), AutomaticGainControl.isAvailable())
            synchronized(recordLock) {
                // Teardown either wins here before recording, or sees a fully published recorder in stopCapture.
                check(!closed.get() && audioRecord == null) { "Cannot start live audio capture" }
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IOException("Audio capture did not start")
                }
                capturing = true
                worker.start()
                audioRecord = record
                captureEffects = effects
                captureThread = worker
            }
        } catch (e: Exception) {
            runCatching { record.stop() }
            effects.forEach { runCatching { it.release() } }
            runCatching { record.release() }
            throw e
        }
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
            drain.onEnqueued(pcmBytes.size / 2L)
            playbackQueue.addLast(chunk)
        }
    }

    override fun flushPlayback() {
        if (closed.get()) return
        val dropped =
            synchronized(playbackLock) {
                playbackQueue.clear()
                flushGeneration += 1
                playback.interruptAndReset()
                val droppedAudio = drain.onFlush()
                runCatching {
                    track.pause()
                    track.flush()
                    track.play()
                    applyPlaybackGain()
                }
                lastHeadPosition = currentHeadPosition()
                droppedAudio
            }
        if (dropped) notifyPlaybackIdle()
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
    }

    override fun setVoiceSilenced(silenced: Boolean) {
        voiceSilenced = silenced
        if (closed.get()) return
        // Flush pauses and restarts the track. Take the same lock so that restart cannot put the gain back.
        synchronized(playbackLock) {
            if (!closed.get()) applyPlaybackGain()
        }
    }

    override fun isPlaybackIdle(): Boolean = synchronized(playbackLock) { playbackQueue.isEmpty() && drain.idle }

    override fun setPlaybackIdleListener(listener: (() -> Unit)?) {
        playbackIdleListener = listener
    }

    override fun close() {
        synchronized(recordLock) {
            if (!closed.compareAndSet(false, true)) return
        }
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
        audioTrack.setVolume(if (voiceSilenced) 0f else 1f)
        return audioTrack
    }

    /** Track gain only. Never the stream volume, and never audio focus. */
    private fun applyPlaybackGain() {
        val gain = if (voiceSilenced) 0f else 1f
        runCatching { track.setVolume(gain) }
    }

    private fun notifyPlaybackIdle() {
        playbackIdleListener?.invoke()
    }

    private fun playbackLoop() {
        while (!closed.get()) {
            var drained = false
            val next =
                synchronized(playbackLock) {
                    drained = pollHeadLocked()
                    val chunk = playbackQueue.removeFirstOrNull()
                    chunk?.let { it to flushGeneration }
                }
            if (drained) notifyPlaybackIdle()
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
                var drainedNow = false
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
                                drain.onWritten(written / 2L)
                                drainedNow = pollHeadLocked()
                            }

                            written < 0 -> {
                                aborted = true
                                // The rest of this chunk will never be written. Drop it or speaking stays up,
                                // including after a mute, because mute only ends a turn that has nothing left.
                                drainedNow = drain.onWriteFailed((chunk.bytes.size - offset) / 2L)
                            }

                            else -> {
                                idle = true
                            }
                        }
                    }
                }
                if (drainedNow) notifyPlaybackIdle()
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

    /** @return true when the last queued frame has now been played. */
    private fun pollHeadLocked(): Boolean {
        val head = currentHeadPosition()
        val delta = head - lastHeadPosition
        if (delta > 0L) {
            playback.advancePlayedFrames(delta, playbackSampleRate)
            lastHeadPosition = head
            return drain.onPlayed(delta)
        } else if (delta < 0L) {
            lastHeadPosition = head
        }
        return false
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
