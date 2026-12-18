package com.m57.hermescontrol.ui.chat.components

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

private const val DEFAULT_INIT_TIMEOUT_MS = 10_000L
private const val FALLBACK_MAX_SPEECH_LENGTH = 4_000

internal class DeviceTtsUnavailableException(
    message: String,
) : IllegalStateException(message)

internal data class DeviceTextSpeechAudio(
    val chunks: List<String>,
) : SpeechAudio {
    override fun dispose() = Unit
}

internal interface PlatformTextToSpeech {
    val maxSpeechInputLength: Int

    fun setOnUtteranceProgressListener(
        onDone: (utteranceId: String) -> Unit,
        onError: (utteranceId: String) -> Unit,
    )

    fun speak(
        text: String,
        queueAdd: Boolean,
        utteranceId: String,
    ): Boolean

    fun stop()

    fun shutdown()
}

private class AndroidPlatformTextToSpeech(
    context: Context,
    onInit: (Boolean) -> Unit,
) : PlatformTextToSpeech {
    private val tts: TextToSpeech

    init {
        val appContext = context.applicationContext
        val initLock = Any()
        var initializedTts: TextToSpeech? = null
        var syncStatus: Int? = null
        val instance =
            TextToSpeech(appContext) { status ->
                val target =
                    synchronized(initLock) {
                        if (initializedTts == null) {
                            syncStatus = status
                            null
                        } else {
                            initializedTts
                        }
                    }
                if (target != null) {
                    handleInitStatus(target, status, onInit)
                }
            }
        tts = instance
        val immediateStatus =
            synchronized(initLock) {
                initializedTts = instance
                syncStatus
            }
        immediateStatus?.let { status -> handleInitStatus(instance, status, onInit) }
    }

    override val maxSpeechInputLength: Int
        get() =
            runCatching { TextToSpeech.getMaxSpeechInputLength() }
                .getOrDefault(FALLBACK_MAX_SPEECH_LENGTH)
                .coerceAtLeast(1)

    override fun setOnUtteranceProgressListener(
        onDone: (utteranceId: String) -> Unit,
        onError: (utteranceId: String) -> Unit,
    ) {
        tts.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    if (utteranceId != null) {
                        onDone(utteranceId)
                    }
                }

                @Deprecated("Deprecated in Android API 21")
                override fun onError(utteranceId: String?) {
                    if (utteranceId != null) {
                        onError(utteranceId)
                    }
                }

                override fun onError(
                    utteranceId: String?,
                    errorCode: Int,
                ) {
                    if (utteranceId != null) {
                        onError(utteranceId)
                    }
                }
            },
        )
    }

    override fun speak(
        text: String,
        queueAdd: Boolean,
        utteranceId: String,
    ): Boolean {
        val queueMode = if (queueAdd) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH
        return runCatching {
            tts.speak(text, queueMode, null, utteranceId) == TextToSpeech.SUCCESS
        }.getOrDefault(false)
    }

    override fun stop() {
        runCatching { tts.stop() }
    }

    override fun shutdown() {
        runCatching { tts.shutdown() }
    }

    companion object {
        private fun handleInitStatus(
            tts: TextToSpeech,
            status: Int,
            onInit: (Boolean) -> Unit,
        ) {
            if (status == TextToSpeech.SUCCESS) {
                runCatching {
                    tts.setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                }
                onInit(true)
            } else {
                onInit(false)
            }
        }
    }
}

/**
 * On-device read-aloud backend backed by Android's system [TextToSpeech] engine
 * (e.g. Marmalade TTS, SherpaTTS, RHVoice, or Google TTS).
 *
 * Lazily initializes on first speak and tears down via [shutdown] (called on `ON_STOP`
 * and composable disposal) so switching Android's preferred system TTS engine takes
 * effect immediately without restarting the app.
 */
internal class DeviceSpeechEngine(
    private val ttsFactory: (onInit: (Boolean) -> Unit) -> PlatformTextToSpeech,
    private val initTimeoutMs: Long = DEFAULT_INIT_TIMEOUT_MS,
    private val postToMain: (() -> Unit) -> Unit = { block ->
        val mainLooper = Looper.getMainLooper()
        if (Looper.myLooper() == mainLooper) {
            block()
        } else {
            Handler(mainLooper).post(block)
        }
    },
) : SpeechSynthesizer,
    SpeechPlayer {
    constructor(context: Context) : this(
        ttsFactory = { onInit -> AndroidPlatformTextToSpeech(context, onInit) },
    )

    private val lock = Any()
    private var engine: PlatformTextToSpeech? = null
    private var pendingInit: CompletableDeferred<PlatformTextToSpeech>? = null
    private var pendingPlatform: PlatformTextToSpeech? = null

    private var playGeneration: Long = 0L
    private var activeUtterancePrefix: String? = null
    private var finalUtteranceId: String? = null
    private var activeOnEnded: (() -> Unit)? = null
    private var activeOnError: (() -> Unit)? = null

    override suspend fun synthesize(request: SpeechRequest): SpeechAudio {
        val tts = ensureInitialized()
        val chunks = SpeechText.chunkForSpeech(request.text, tts.maxSpeechInputLength)
        if (chunks.isEmpty()) {
            throw DeviceTtsUnavailableException("Nothing to speak")
        }
        return DeviceTextSpeechAudio(chunks)
    }

    override fun play(
        audio: SpeechAudio,
        onEnded: () -> Unit,
        onError: () -> Unit,
    ) {
        if (audio !is DeviceTextSpeechAudio || audio.chunks.isEmpty()) {
            onError()
            return
        }
        val tts = synchronized(lock) { engine }
        if (tts == null) {
            onError()
            return
        }

        playGeneration++
        val prefix = "hermes-tts-$playGeneration-"
        activeUtterancePrefix = prefix
        finalUtteranceId = "$prefix${audio.chunks.lastIndex}"
        activeOnEnded = onEnded
        activeOnError = onError

        for ((index, chunk) in audio.chunks.withIndex()) {
            val ok = tts.speak(chunk, queueAdd = index > 0, utteranceId = "$prefix$index")
            if (!ok) {
                stop()
                onError()
                return
            }
        }
    }

    override fun stop() {
        playGeneration++
        activeUtterancePrefix = null
        finalUtteranceId = null
        activeOnEnded = null
        activeOnError = null
        synchronized(lock) { engine }?.stop()
    }

    fun shutdown() {
        stop()
        val toShutdown = mutableListOf<PlatformTextToSpeech>()
        val cancelledInit: CompletableDeferred<PlatformTextToSpeech>?
        synchronized(lock) {
            engine?.let(toShutdown::add)
            pendingPlatform?.let { pending ->
                if (toShutdown.none { it === pending }) {
                    toShutdown.add(pending)
                }
            }
            cancelledInit = pendingInit
            engine = null
            pendingPlatform = null
            pendingInit = null
        }
        cancelledInit?.cancel()
        toShutdown.forEach { runCatching { it.shutdown() } }
    }

    private suspend fun ensureInitialized(): PlatformTextToSpeech {
        val deferred: CompletableDeferred<PlatformTextToSpeech>
        var shouldStartInit = false

        synchronized(lock) {
            engine?.let { return it }
            val existing = pendingInit
            if (existing != null) {
                deferred = existing
            } else {
                deferred = CompletableDeferred()
                pendingInit = deferred
                shouldStartInit = true
            }
        }

        if (shouldStartInit) {
            startInit(deferred)
        }

        val resolved = withTimeoutOrNull(initTimeoutMs) { deferred.await() }
        if (resolved != null) {
            return resolved
        }

        var timedOutPlatform: PlatformTextToSpeech? = null
        synchronized(lock) {
            if (pendingInit === deferred) {
                timedOutPlatform = pendingPlatform
                pendingInit = null
                pendingPlatform = null
            }
        }
        deferred.cancel()
        timedOutPlatform?.let { runCatching { it.shutdown() } }
        throw DeviceTtsUnavailableException("Timed out initializing on-device TextToSpeech")
    }

    private fun startInit(deferred: CompletableDeferred<PlatformTextToSpeech>) {
        var created: PlatformTextToSpeech? = null
        var syncResult: Boolean? = null
        val instance =
            try {
                ttsFactory { success ->
                    val target =
                        synchronized(lock) {
                            if (created == null) {
                                syncResult = success
                                null
                            } else {
                                created
                            }
                        }
                    if (target != null) {
                        finishInit(deferred, target, success)
                    }
                }
            } catch (e: Exception) {
                synchronized(lock) {
                    if (pendingInit === deferred) {
                        pendingInit = null
                        pendingPlatform = null
                    }
                }
                deferred.completeExceptionally(
                    DeviceTtsUnavailableException("Failed to create Android TextToSpeech: ${e.message}"),
                )
                return
            }

        val immediateResult =
            synchronized(lock) {
                created = instance
                if (pendingInit === deferred) {
                    pendingPlatform = instance
                }
                syncResult
            }

        if (immediateResult != null) {
            finishInit(deferred, instance, immediateResult)
        } else {
            val orphaned = synchronized(lock) { pendingInit !== deferred }
            if (orphaned) {
                runCatching { instance.shutdown() }
            }
        }
    }

    private fun finishInit(
        deferred: CompletableDeferred<PlatformTextToSpeech>,
        instance: PlatformTextToSpeech,
        success: Boolean,
    ) {
        var shouldShutdown = false
        var accepted = false

        if (success) {
            instance.setOnUtteranceProgressListener(
                onDone = { utteranceId -> postToMain { handleUtteranceDone(utteranceId) } },
                onError = { utteranceId -> postToMain { handleUtteranceError(utteranceId) } },
            )
        }

        synchronized(lock) {
            if (pendingInit !== deferred) {
                shouldShutdown = true
            } else if (success) {
                engine = instance
                pendingInit = null
                pendingPlatform = null
                accepted = true
            } else {
                pendingInit = null
                pendingPlatform = null
                shouldShutdown = true
            }
        }

        if (shouldShutdown) {
            runCatching { instance.shutdown() }
            if (!deferred.isCompleted) {
                deferred.completeExceptionally(
                    DeviceTtsUnavailableException("Android TextToSpeech initialization failed"),
                )
            }
            return
        }

        if (accepted) {
            deferred.complete(instance)
        }
    }

    private fun handleUtteranceDone(utteranceId: String) {
        if (utteranceId != finalUtteranceId) return
        val callback = activeOnEnded
        activeUtterancePrefix = null
        finalUtteranceId = null
        activeOnEnded = null
        activeOnError = null
        callback?.invoke()
    }

    private fun handleUtteranceError(utteranceId: String) {
        val prefix = activeUtterancePrefix ?: return
        if (!utteranceId.startsWith(prefix)) return
        val callback = activeOnError
        stop()
        callback?.invoke()
    }
}
