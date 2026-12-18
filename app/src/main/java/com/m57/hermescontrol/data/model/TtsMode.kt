package com.m57.hermescontrol.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class TtsMode {
    /** Synthesize speech through the Hermes gateway (`/api/audio/speak-stream` / `/api/audio/speak`). */
    GATEWAY,

    /** Speak text locally via Android's system TextToSpeech engine (e.g. Marmalade TTS, SherpaTTS). */
    ON_DEVICE,
}
