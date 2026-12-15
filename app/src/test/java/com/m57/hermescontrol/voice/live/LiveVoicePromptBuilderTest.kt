package com.m57.hermescontrol.voice.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveVoicePromptBuilderTest {
    @Test
    fun `context window keeps the newest tail under the character cap`() {
        val fragments = (1..20).map { index -> user("x".repeat(500) + index, index * 1_000L) }

        val window = LiveVoicePromptBuilder.contextWindow(fragments)

        assertEquals(11, window.size)
        assertEquals(fragments.last(), window.last())
        assertTrue(window.sumOf { it.text.length } <= LiveVoicePromptBuilder.CONTEXT_MAX_CHARS)
    }

    @Test
    fun `context window drops fragments older than five minutes`() {
        val fragments = (1..20).map { index -> user("line $index", index * 60_000L) }

        val window = LiveVoicePromptBuilder.contextWindow(fragments)

        assertEquals(6, window.size)
        assertEquals(fragments.last(), window.last())
    }

    @Test
    fun `delegation prompt keeps the unhandled user words`() {
        val context =
            listOf(
                user("Book a table for two", 0L),
                assistant("Sure, checking that now.", 1_000L),
                user("Actually make it four", 2_000L),
            )

        val turn = LiveVoicePromptBuilder.delegationPrompt(context)

        assertEquals("Book a table for two Actually make it four", turn.prompt)
        assertEquals(turn.prompt, turn.said)
        assertEquals(context.last(), turn.through)
        assertTrue(turn.context.contains("Voice assistant: Sure, checking that now."))
    }

    @Test
    fun `delegation prompt skips words someone already handled`() {
        val context =
            listOf(
                user("Book a table for two", 0L),
                assistant("Sure, checking that now.", 1_000L),
                user("Actually make it four", 2_000L),
            )

        val turn = LiveVoicePromptBuilder.delegationPrompt(context, delegatedThrough = context.last())

        assertEquals("", turn.prompt)
    }

    @Test
    fun `delegation prompt never files an assistant monologue as the user turn`() {
        val context =
            listOf(
                assistant("Let me look that up for you.", 0L),
                assistant("Still working on it.", 1_000L),
            )

        assertEquals("", LiveVoicePromptBuilder.delegationPrompt(context).prompt)
    }

    @Test
    fun `delegation prompt stops at a question the voice answered`() {
        val context =
            listOf(
                user("What is 17 times 23?", 0L),
                assistant("17 times 23 is 391.", 1_000L),
                user("Thanks", 2_000L),
            )

        val turn = LiveVoicePromptBuilder.delegationPrompt(context)

        assertEquals("Thanks", turn.prompt)
    }

    @Test
    fun `delegation turn files the settled user words and restates the request for the model`() {
        val heard =
            VoiceLiveDelegationTurn(
                prompt = "check prices",
                said = "check prices",
                context = "",
                through = null,
            )

        val words =
            LiveVoicePromptBuilder.delegationTurn(
                heard,
                request = "check the prices on Amazon",
                settled = true,
            )

        assertEquals("check prices", words.prompt)
        assertTrue(words.restatement.contains("check the prices on Amazon"))
    }

    @Test
    fun `delegation turn uses the explicit request before the words settle`() {
        val heard =
            VoiceLiveDelegationTurn(
                prompt = "check prices",
                said = "check prices",
                context = "",
                through = null,
            )

        val words = LiveVoicePromptBuilder.delegationTurn(heard, request = "check Rome prices", settled = false)

        assertEquals("check Rome prices", words.prompt)
        assertEquals("", words.restatement)
    }

    @Test
    fun `explicit delegation options override the extracted prompt`() {
        val heard =
            VoiceLiveDelegationTurn(
                prompt = "what is the status",
                said = "what is the status",
                context = "",
                through = null,
            )
        val options =
            VoiceLiveDelegationOptions(
                request = "check the last two prices",
                action = VoiceLiveDelegationAction.STEER,
            )

        val words = LiveVoicePromptBuilder.delegationTurn(heard, options, settled = false)

        assertEquals("check the last two prices", words.prompt)
    }

    @Test
    fun `cancel options carry no turn of their own`() {
        val heard =
            VoiceLiveDelegationTurn(
                prompt = "cancel",
                said = "cancel",
                context = "",
                through = null,
            )
        val options = VoiceLiveDelegationOptions(action = VoiceLiveDelegationAction.CANCEL)

        val words = LiveVoicePromptBuilder.delegationTurn(heard, options, settled = false)

        assertEquals("", words.prompt)
    }

    @Test
    fun `stop phrases end the call only when the whole utterance is one`() {
        assertTrue(LiveVoicePromptBuilder.isStopPhrase("stop"))
        assertTrue(LiveVoicePromptBuilder.isStopPhrase("Hey Hermes, stop!"))
        assertTrue(LiveVoicePromptBuilder.isStopPhrase("end the conversation"))
        assertTrue(LiveVoicePromptBuilder.isStopPhrase("hang up"))
        assertTrue(LiveVoicePromptBuilder.isStopPhrase("end call"))
        assertTrue(LiveVoicePromptBuilder.isStopPhrase("never mind"))
        assertFalse(LiveVoicePromptBuilder.isStopPhrase("stop the docker container"))
        assertFalse(LiveVoicePromptBuilder.isStopPhrase("how do I stop a running process"))
    }

    @Test
    fun `task cancel and status questions are recognised while a task runs`() {
        assertTrue(LiveVoicePromptBuilder.isTaskCancel("cancel that"))
        assertTrue(LiveVoicePromptBuilder.isTaskCancel("okay stop"))
        assertTrue(LiveVoicePromptBuilder.isStatusQuestion("how's it going?"))
        assertTrue(LiveVoicePromptBuilder.isStatusQuestion("any update?"))
        assertFalse(LiveVoicePromptBuilder.isStatusQuestion("check the prices"))
    }

    @Test
    fun `request words exclude reactions`() {
        assertFalse(LiveVoicePromptBuilder.isRequestWords("thanks"))
        assertFalse(LiveVoicePromptBuilder.isRequestWords("stop"))
        assertFalse(LiveVoicePromptBuilder.isRequestWords("how far along are you"))
        assertTrue(LiveVoicePromptBuilder.isRequestWords("book a table for two"))

        assertEquals(
            "Actually swap Paris for Rome.",
            LiveVoicePromptBuilder.withoutStatusQuestions("Actually swap Paris for Rome. How's it going?"),
        )
    }

    @Test
    fun `heard prefix truncates back to the last whole word`() {
        assertEquals("one two", LiveVoicePromptBuilder.heardPrefix("one two three four", 500, 1_000))
        assertEquals("", LiveVoicePromptBuilder.heardPrefix("one two three four", 0, 1_000))
        assertEquals(
            "one two three four",
            LiveVoicePromptBuilder.heardPrefix("one two three four", 1_000, 1_000),
        )
        assertEquals("こんに", LiveVoicePromptBuilder.heardPrefix("こんにちは世界", 500, 1_000))
    }

    @Test
    fun `request key normalizes case and punctuation`() {
        assertEquals("book a table", LiveVoicePromptBuilder.requestKey("Book a table!"))
        assertEquals("cafe", LiveVoicePromptBuilder.requestKey("  Cafe  "))
        assertNull(LiveVoicePromptBuilder.requestKey(""))
        assertNull(LiveVoicePromptBuilder.requestKey(null))
    }

    private fun user(
        text: String,
        startMs: Long,
    ) = LiveTranscriptFragment(
        speaker = LiveSpeaker.USER,
        text = text,
        startMs = startMs,
        endMs = startMs + 900L,
    )

    private fun assistant(
        text: String,
        startMs: Long,
    ) = LiveTranscriptFragment(
        speaker = LiveSpeaker.ASSISTANT,
        text = text,
        startMs = startMs,
        endMs = startMs + 900L,
    )
}
