package com.m57.hermescontrol.voice.live

import java.text.Normalizer
import java.util.Locale

/**
 * What the user can tell the call itself to do. The voice engine often answers these on its own ("Ending it, goodbye")
 * without passing them on, and it cannot hang up, so the app listens for them in the user's words.
 */
internal enum class VoiceCallCommand {
    END,

    /** There is no spoken way back: a muted microphone hears nothing. */
    MUTE,
    ;

    companion object {
        private const val ASK =
            "(?:(?:ok|okay|alright|all right|right|so|um|uh|hey|hermes|yeah|yes|yep|cool|great|thanks|thank you|and|" +
                "now|please|just|(?:can|could|would|will) (?:you|we)|you can|let s|i want to|i d like to) )*"
        private const val TAIL = "(?: (?:now|please|for me|then|thanks|thank you|hermes|mate|for now|here))*"

        private val END_CALL =
            Regex(
                "$ASK(?:(?:end|finish|close|drop|stop|leave|disconnect) (?:the|this|our) (?:voice |phone )?call|" +
                    "end call|hang up(?: (?:the|this) (?:call|phone))?|hang up on me)$TAIL",
            )
        private val MUTE_MIC =
            Regex(
                "$ASK(?:mute(?: (?:me|(?:my|the) (?:mic|mike|microphone)|this call|the call))?|" +
                    "turn off (?:my|the) (?:mic|mike|microphone)|turn (?:my|the) (?:mic|mike|microphone) off)$TAIL",
            )

        /** Said after a command without taking it back. */
        private val COURTESY =
            Regex(
                "(?:(?:thanks|thank you|cheers|please|bye|goodbye|good bye|see you|talk later|okay|ok|hermes)(?: |$))+",
            )
        private val ADDRESS = Regex("^(?:hey )?hermes ")
        private val SENTENCE_END = Regex("(?<=[.!?])\\s*")
        private val QUOTATION = Regex("[\"\\p{Pi}\\p{Pf}「」『』„]|(?:^|\\s)'|'(?:$|[\\s.!?])")

        /**
         * Match a whole finalized utterance. A courtesy after a command is fine, a sentence before it is not.
         */
        fun of(said: String): VoiceCallCommand? = match(said, requireAddress = true)

        /** Filter tool restatements, including old unaddressed controls, without executing them. */
        fun resemblesControl(said: String): Boolean = match(said, requireAddress = false) != null

        private fun match(
            said: String,
            requireAddress: Boolean,
        ): VoiceCallCommand? {
            val normalized = Normalizer.normalize(said, Normalizer.Form.NFKC)
            if (QUOTATION.containsMatchIn(normalized)) return null
            val command =
                normalized
                    .split(SENTENCE_END)
                    .map(::plain)
                    .filter { it.isNotEmpty() }
                    .dropLastWhile(COURTESY::matches)
                    .singleOrNull() ?: return null
            val addressed = ADDRESS.find(command)
            if (requireAddress && addressed == null) return null
            val words = if (addressed == null) command else command.substring(addressed.range.last + 1)
            return when {
                END_CALL.matches(words) -> END
                MUTE_MIC.matches(words) -> MUTE
                else -> null
            }
        }

        private fun plain(text: String): String =
            text
                .lowercase(Locale.ROOT)
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()
    }
}
