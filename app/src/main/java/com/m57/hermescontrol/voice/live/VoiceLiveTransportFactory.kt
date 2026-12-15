package com.m57.hermescontrol.voice.live

import android.content.Context
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.repository.VoiceLiveGrantCache
import com.m57.hermescontrol.data.repository.VoiceLiveRepository
import com.m57.hermescontrol.voice.audio.AndroidLiveAudioEngine
import com.m57.hermescontrol.voice.audio.LiveAudioEngine
import kotlinx.coroutines.CoroutineScope

/** Factory that instantiates the concrete [VoiceLiveTransport] for any of the 4 live engines. */
fun interface VoiceLiveTransportFactory {
    fun create(
        engine: VoiceLiveMode,
        scope: DataScope,
        handlers: VoiceLiveHandlers,
        coroutineScope: CoroutineScope,
    ): VoiceLiveTransport
}

/** Production [VoiceLiveTransportFactory] wiring all 4 gateway live engines. */
class DefaultVoiceLiveTransportFactory(
    private val context: Context,
    private val repository: VoiceLiveRepository,
    private val grantCache: VoiceLiveGrantCache,
    private val audioEngineFactory: () -> LiveAudioEngine = { AndroidLiveAudioEngine(context) },
) : VoiceLiveTransportFactory {
    override fun create(
        engine: VoiceLiveMode,
        scope: DataScope,
        handlers: VoiceLiveHandlers,
        coroutineScope: CoroutineScope,
    ): VoiceLiveTransport =
        when (engine) {
            VoiceLiveMode.GPT_LIVE -> {
                GptLiveWebRtcTransport(
                    context = context,
                    scope = scope,
                    repository = repository,
                    handlers = handlers,
                    coroutineScope = coroutineScope,
                )
            }

            VoiceLiveMode.GEMINI_LIVE -> {
                GeminiLiveTransport(
                    scope = scope,
                    repository = repository,
                    grantCache = grantCache,
                    audioEngine = audioEngineFactory(),
                    handlers = handlers,
                    coroutineScope = coroutineScope,
                )
            }

            VoiceLiveMode.GROK_LIVE,
            VoiceLiveMode.ELEVENLABS_LIVE,
            -> {
                RealtimeSocketTransport(
                    engine = engine,
                    scope = scope,
                    repository = repository,
                    grantCache = grantCache,
                    audioEngine = audioEngineFactory(),
                    handlers = handlers,
                    coroutineScope = coroutineScope,
                )
            }

            VoiceLiveMode.AUTO,
            VoiceLiveMode.CHAINED,
            -> {
                throw IllegalArgumentException("Cannot instantiate live transport for non-engine mode: $engine")
            }
        }
}
