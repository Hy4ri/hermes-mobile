package com.m57.hermescontrol.voice.live

import com.m57.hermescontrol.data.model.LiveAuthFallback
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.remote.NetworkError
import java.io.IOException

internal class VoiceLiveHttpException(
    val code: Int,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

internal fun NetworkError.asVoiceLiveException(): IOException =
    if (this is NetworkError.Http) VoiceLiveHttpException(code, message) else IOException(message)

internal fun Int?.isVoiceLiveLimit(): Boolean = this == 402 || this == 429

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

    fun onLimitError(message: String) = onError(message, fatal = true)

    /** The session closed, with the billed duration when the vendor reported one. */
    fun onClosed(
        reason: String,
        usageSeconds: Long? = null,
    )

    /** Transcript deltas, for captions and the live UI. */
    fun onTranscript(fragment: LiveTranscriptFragment) {}

    /** A tool's user input never reached a usable final transcript. The user can repeat it in the same call. */
    fun onInputUnconfirmed() {}

    /** A provider-confirmed final user utterance, never a caption delta or model tool argument. */
    fun onUserUtteranceFinished(
        text: String,
        mayBeEcho: Boolean,
    ): Boolean = false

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

    /** Stops the agent's voice from being heard. The microphone, the reply's text and the call go on. */
    fun setVoiceSilenced(silenced: Boolean) {}

    /** The request was replaced: drop whatever of its reply is still waiting to be said. */
    fun dropQueuedSpeech() {}

    /** The recent transcript window, newest last. */
    fun contextWindow(): List<LiveTranscriptFragment>

    /** Every word the user said is already in [contextWindow] when a delegation arrives. */
    fun userWordsSettled(): Boolean = true

    fun close()
}

/** Shared prompt/chunk helpers mirrored from `apps/desktop/src/lib/voice-live.ts`. */
object VoiceLiveInstructions {
    const val APPEND_CHAR_LIMIT = 1_400

    fun greetingInstruction(greeting: String): String =
        "The call just connected. Greet the user now with one short line in your own words, like \"$greeting\", then listen."

    fun progressInstruction(note: String?): String =
        "The user's task is still running; it is not finished. Latest status: ${note ?: "none yet"} " +
            "Tell the user in one short first-person sentence what you are doing now, from that status only " +
            "(such as \"Still on it, checking prices on the last two now.\"). Never say any part is done, added " +
            "or ready, do not guess the result and do not call a tool."

    fun wrapUpLine(remainingItems: Int): String {
        val more =
            if (remainingItems > 0) {
                if (remainingItems == 1) "There is one more item" else "There are $remainingItems more items"
            } else {
                "There's more"
            }
        return "$more; the full answer is in the chat."
    }

    fun wrapUpInstruction(
        fullAnswer: String,
        remainingItems: Int,
    ): String {
        val extra = if (remainingItems > 0) " ($remainingItems more items)" else ""
        return "You have just said the start of Hermes' answer; the whole answer is shown in the chat. In at most " +
            "two short sentences, without repeating what was said, tell the user what else it covers$extra " +
            "and that the full answer is in the chat. Keep every number exact. Do not call a tool. " +
            "Full answer: ${fullAnswer.take(APPEND_CHAR_LIMIT)}"
    }

    fun chunkForCommentary(
        text: String,
        limit: Int = APPEND_CHAR_LIMIT,
    ): List<String> {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= limit) return listOf(clean)

        val sentences = clean.split(Regex("(?<=[.!?])\\s+"))
        val chunks = mutableListOf<String>()
        var current = ""
        for (sentence in sentences) {
            if (sentence.length > limit) {
                if (current.isNotEmpty()) {
                    chunks += current
                    current = ""
                }
                var offset = 0
                while (offset < sentence.length) {
                    val end = minOf(sentence.length, offset + limit)
                    chunks += sentence.substring(offset, end)
                    offset = end
                }
                continue
            }
            val candidate = if (current.isEmpty()) sentence else "$current $sentence"
            if (candidate.length > limit) {
                chunks += current
                current = sentence
            } else {
                current = candidate
            }
        }
        if (current.isNotEmpty()) chunks += current
        return chunks
    }
}
