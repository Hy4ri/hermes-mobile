package com.m57.hermescontrol.voice.live

import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.voice.audio.CallAudioRoute

/** High-level lifecycle phase of a live voice call. */
enum class VoiceLivePhase {
    IDLE,
    CONNECTING,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR,
}

/** One caption row rendered in the live voice sheet or floating pill. */
data class VoiceLiveCaption(
    val id: String,
    val speaker: LiveSpeaker,
    val text: String,
    val itemId: String? = null,
    val isProvisional: Boolean = false,
)

/**
 * Immutable UI snapshot of the active Live Voice session, observed by `VoiceLiveSheet`,
 * `VoiceLiveFloatingPill`, and `ChatScreen`.
 */
data class VoiceLiveUiState(
    val phase: VoiceLivePhase = VoiceLivePhase.IDLE,
    val engine: VoiceLiveMode? = null,
    val model: String = "",
    val voice: String = "",
    val isMuted: Boolean = false,
    val isExpanded: Boolean = true,
    val audioRoute: CallAudioRoute = CallAudioRoute.EARPIECE,
    val availableRoutes: Set<CallAudioRoute> = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
    val elapsedSeconds: Long = 0L,
    val micLevel: Float = 0f,
    val assistantLevel: Float = 0f,
    val activeToolStatus: String? = null,
    val captions: List<VoiceLiveCaption> = emptyList(),
    val liveHearingText: String = "",
    val errorMessage: String? = null,
    val authFallbackNotice: String? = null,
) {
    val isActive: Boolean
        get() = phase != VoiceLivePhase.IDLE && phase != VoiceLivePhase.ERROR

    val engineDisplayName: String
        get() =
            when (engine) {
                VoiceLiveMode.GPT_LIVE -> "GPT Live"
                VoiceLiveMode.GEMINI_LIVE -> "Gemini Live"
                VoiceLiveMode.GROK_LIVE -> "Grok Voice"
                VoiceLiveMode.ELEVENLABS_LIVE -> "ElevenLabs"
                else -> "Live Voice"
            }
}
