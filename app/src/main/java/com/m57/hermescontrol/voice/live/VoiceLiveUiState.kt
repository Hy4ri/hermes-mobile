package com.m57.hermescontrol.voice.live

import androidx.annotation.StringRes
import com.m57.hermescontrol.R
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
    /** The agent's voice is off. Its replies still show as text. */
    val isVoiceSilenced: Boolean = false,
    val isExpanded: Boolean = true,
    val audioRoute: CallAudioRoute = CallAudioRoute.EARPIECE,
    val availableRoutes: Set<CallAudioRoute> = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
    val elapsedSeconds: Long = 0L,
    val micLevel: Float = 0f,
    val assistantLevel: Float = 0f,
    /** Raw tool-status text (e.g. a server-supplied progress preview); loses to [activeToolStatusRes]. */
    val activeToolStatus: String? = null,
    /** Localized template for the tool status; the pill/sheet resolve it in the active in-app locale. */
    @StringRes val activeToolStatusRes: Int? = null,
    val activeToolStatusArgs: List<Any> = emptyList(),
    val captions: List<VoiceLiveCaption> = emptyList(),
    val liveHearingText: String = "",
    val errorMessage: String? = null,
    val authFallbackNotice: String? = null,
    val transcriptRevision: Int = 0,
    val isLimitError: Boolean = false,
    /** A spoken command was consumed locally but not executed. This is not a call failure. */
    @StringRes val commandRejection: Int? = null,
    val inputRetryRequired: Boolean = false,
) {
    @get:StringRes
    val inputNotice: Int?
        get() = if (inputRetryRequired) R.string.voice_live_input_retry else commandRejection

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
