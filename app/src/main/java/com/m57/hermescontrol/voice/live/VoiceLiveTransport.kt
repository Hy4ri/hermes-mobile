package com.m57.hermescontrol.voice.live

import com.m57.hermescontrol.data.model.LiveAuthFallback
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage

/** Who said a live transcript fragment. */
enum class LiveSpeaker(
    val wire: String,
) {
    USER("user"),
    ASSISTANT("assistant"),
}

/**
 * One caption-sized piece of the live conversation, on the call's own clock so fragments of both
 * speakers order by when they were said rather than when their text arrived.
 */
data class LiveTranscriptFragment(
    val speaker: LiveSpeaker,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    /** A user fragment's utterance number, when the vendor names one (GPT-Live numbers them). */
    val utterance: Int? = null,
    /** The vendor's conversation item the words belong to, when it names one. */
    val item: String? = null,
    /** The voice is reading text Hermes handed it (a reply, a card question) rather than its own words. */
    val relayed: Boolean = false,
)

/** What a live model's hand-off asks Hermes to do with the user's words. */
enum class VoiceLiveDelegationAction(
    val wire: String,
) {
    ASIDE("aside"),
    ASK("ask"),
    CANCEL("cancel"),
    STEER("steer"),
}

/** The engine's own reading of a delegation, when it names one. */
data class VoiceLiveDelegationOptions(
    val request: String? = null,
    val action: VoiceLiveDelegationAction? = null,
    val utterance: Int? = null,
)

/**
 * Callbacks every live engine reports through. Everything but the three terminal signals is
 * optional, so a transport can raise only what its vendor actually provides.
 */
interface VoiceLiveHandlers {
    /** The live model asked Hermes for help; `context` is the recent transcript, oldest first. */
    suspend fun onDelegation(
        delegationId: String,
        context: List<LiveTranscriptFragment>,
        options: VoiceLiveDelegationOptions? = null,
    )

    /** Vendor-side error; `fatal` when the session is gone. */
    fun onError(
        message: String,
        fatal: Boolean,
    )

    /** The session closed, with the billed duration when the vendor reported one. */
    fun onClosed(
        reason: String,
        usageSeconds: Long? = null,
    )

    /** Transcript deltas, for captions and the live UI. */
    fun onTranscript(fragment: LiveTranscriptFragment) {}

    /** The vendor's cumulative live hypothesis of the user's words before their transcript lands. */
    fun onUserHearing(text: String) {}

    /** The user cut the voice off: only [heard] of [item]'s words were played. */
    fun onTranscriptCut(
        item: String,
        heard: String,
    ) {}

    /** Assistant audio output is speaking / stopped. */
    fun onSpeakingChange(speaking: Boolean) {}

    /** The engine's VAD heard the user start / stop talking. */
    fun onUserSpeaking(speaking: Boolean) {}

    /** Normalized 0..1 microphone level for the live orb. */
    fun onMicLevel(level: Float) {}

    /** Normalized 0..1 assistant playback level for the live orb. */
    fun onAssistantLevel(level: Float) {}

    /** The call moved from the subscription to the API key (plan refused or allowance spent). */
    fun onAuthFallback(fallback: LiveAuthFallback) {}
}

/**
 * One live voice session, whichever vendor is behind it.
 *
 * Engines own their socket / peer connection, their audio framing and their turn rules; the
 * orchestrator above only hands them Hermes text, delegations and the mute / hang-up controls.
 */
interface VoiceLiveTransport {
    val connected: Boolean

    val sessionId: String?

    val activeDelegationId: String?

    /** Connect and greet, seeded with the chat history the gateway baked into the session. */
    suspend fun start(history: List<VoiceLiveHistoryMessage>)

    /** Hermes is working: say a short status note once, from the latest progress line. */
    fun think(
        delegationId: String?,
        content: String,
    )

    /** Hermes answered: read this text out as the reply. */
    fun speak(
        delegationId: String?,
        content: String,
    )

    /** Say one short "still working" line now, from the latest status note (null: none yet). */
    fun progress(
        delegationId: String?,
        note: String?,
    )

    /** The start of a long answer was spoken: close it in a sentence or two and point to the chat. */
    fun wrapUp(
        delegationId: String?,
        fullAnswer: String,
        remainingItems: Int,
    )

    /** Append a system instruction to the model's context. */
    fun instruct(content: String)

    fun setMuted(muted: Boolean)

    /** The request was replaced: drop whatever of its reply is still waiting to be said. */
    fun dropQueuedSpeech() {}

    /** The recent transcript window, newest last. */
    fun contextWindow(): List<LiveTranscriptFragment>

    /** Every word the user said is already in [contextWindow] when a delegation arrives. */
    fun userWordsSettled(): Boolean = true

    fun close()
}
