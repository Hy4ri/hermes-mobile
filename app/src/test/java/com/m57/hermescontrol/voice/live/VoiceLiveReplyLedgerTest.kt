package com.m57.hermescontrol.voice.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reply ledger is what keeps the live voice from repeating itself while a streaming reply is
 * rewritten under it (a steer seals the partial answer and a redirected one follows).
 */
class VoiceLiveReplyLedgerTest {
    @Test
    fun `streams only complete sentences until the turn ends`() {
        val ledger = VoiceLiveReplyLedger()

        val actions =
            ledger.update(
                "Hello there. How are you today? Still typing",
                final = false,
                sealed = false,
            )

        assertEquals(
            listOf(
                VoiceLiveReplyAction.Speak("Hello there."),
                VoiceLiveReplyAction.Speak("How are you today?"),
            ),
            actions,
        )

        val tail = ledger.update("Hello there. How are you today? Still typing", final = true, sealed = true)
        assertEquals(listOf(VoiceLiveReplyAction.Speak("Still typing")), tail)
    }

    @Test
    fun `does not repeat a sentence across ticks`() {
        val ledger = VoiceLiveReplyLedger()

        assertEquals(
            listOf(
                VoiceLiveReplyAction.Speak("One."),
                VoiceLiveReplyAction.Speak("Two."),
            ),
            ledger.update("One. Two.", final = true, sealed = true),
        )
        assertTrue(ledger.update("One. Two.", final = true, sealed = true).isEmpty())
    }

    @Test
    fun `a steer rewrite speaks only the new sentences`() {
        val ledger = VoiceLiveReplyLedger()

        ledger.update("Book the table. Confirm it.", final = true, sealed = true)

        assertEquals(
            listOf(VoiceLiveReplyAction.Speak("Book the flight instead.")),
            ledger.update("Book the table. Confirm it. Book the flight instead.", final = true, sealed = true),
        )
    }

    @Test
    fun `strips markdown and inline code before speaking`() {
        val ledger = VoiceLiveReplyLedger()

        val actions =
            ledger.update(
                "**Bold** and `code` plus [docs](https://example.com).\n\nDone.",
                final = true,
                sealed = true,
            )

        assertEquals(
            listOf(
                VoiceLiveReplyAction.Speak("Bold and code plus docs."),
                VoiceLiveReplyAction.Speak("Done."),
            ),
            actions,
        )
    }

    @Test
    fun `cuts before a fenced code block and strips code from wrap up`() {
        val ledger = VoiceLiveReplyLedger()

        val actions =
            ledger.update(
                "Here is the snippet.\n\n```kotlin\nval hidden = 1\n```\n\nDone.",
                final = true,
                sealed = true,
            )

        assertEquals(
            listOf(
                VoiceLiveReplyAction.Speak("Here is the snippet."),
                VoiceLiveReplyAction.WrapUp(
                    fullAnswer = "Here is the snippet. Done.",
                    remainingItems = 0,
                ),
            ),
            actions,
        )
    }

    @Test
    fun `wraps up a long list after the first item`() {
        val ledger = VoiceLiveReplyLedger()
        val text =
            "Here are three options:\n" +
                "- Alpha, the first one\n" +
                "- Beta, the second one\n" +
                "- Gamma, the third one"

        val actions = ledger.update(text, final = false, sealed = false)
        val wrap = actions.filterIsInstance<VoiceLiveReplyAction.WrapUp>().single()

        assertEquals(2, wrap.remainingItems)
        assertTrue(wrap.fullAnswer.contains("Gamma"))
        assertTrue(actions.filterIsInstance<VoiceLiveReplyAction.Speak>().any { it.text.contains("Alpha") })
    }

    @Test
    fun `wraps up long prose at a sentence boundary`() {
        val ledger = VoiceLiveReplyLedger()
        val words = (1..100).map { index -> "sample" + ('a' + index % 26) + ('a' + (index / 26) % 26) }
        val text = words.joinToString(" ") { "$it." }

        val actions = ledger.update(text, final = false, sealed = false)
        val wrap = actions.filterIsInstance<VoiceLiveReplyAction.WrapUp>().single()
        val spoken = actions.filterIsInstance<VoiceLiveReplyAction.Speak>().joinToString(" ") { it.text }

        assertEquals(0, wrap.remainingItems)
        assertTrue(wrap.fullAnswer.contains("${words.last()}."))
        assertTrue(spoken.split(" ").count { it.isNotBlank() } >= 60)
        assertFalse(spoken.contains("${words[60]}."))
    }

    @Test
    fun `wrap-up happens only once per turn`() {
        val ledger = VoiceLiveReplyLedger()
        val words = (1..100).map { index -> "sample" + ('a' + index % 26) + ('a' + (index / 26) % 26) }
        val text = words.joinToString(" ") { "$it." }

        assertTrue(ledger.update(text, final = false, sealed = false).any { it is VoiceLiveReplyAction.WrapUp })
        assertTrue(ledger.update("$text And more.", final = true, sealed = true).isEmpty())
    }

    @Test
    fun `reset clears what was already said`() {
        val ledger = VoiceLiveReplyLedger()
        val text = "One. Two."

        ledger.update(text, final = true, sealed = true)
        ledger.reset()

        assertEquals(
            listOf(
                VoiceLiveReplyAction.Speak("One."),
                VoiceLiveReplyAction.Speak("Two."),
            ),
            ledger.update(text, final = true, sealed = true),
        )
    }
}
