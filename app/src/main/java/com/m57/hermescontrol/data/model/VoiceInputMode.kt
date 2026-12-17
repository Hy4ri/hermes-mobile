package com.m57.hermescontrol.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class VoiceInputMode {
    /** Record a voice note and transcribe it via the gateway (`POST /api/audio/transcribe`). */
    GATEWAY,

    /** Dictate via Android's on-device speech recognizer (`ACTION_RECOGNIZE_SPEECH`, e.g. Google or FUTO). */
    ON_DEVICE,
}
