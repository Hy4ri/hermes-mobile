package com.m57.hermescontrol.ui.chat.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {
    @Test
    fun `fenced code block keeps code body and removes fences and language identifier`() {
        val input =
            """
            Here is some code:
            ```kotlin
            fun main() {
                println("Hello")
            }
            ```
            Done.
            """.trimIndent()
        val result = SpeechText.stripMarkdownForSpeech(input)
        assertFalse(result.contains("```"))
        assertFalse(result.contains("kotlin"))
        assertTrue(result.contains("fun main()"))
        assertTrue(result.contains("""println("Hello")"""))
        assertTrue(result.contains("Here is some code:"))
        assertTrue(result.contains("Done."))
    }

    @Test
    fun `fenced code block body retains underscores, generics, multiplication, and pipes`() {
        val input =
            """
            Here is complex code:
            ```typescript
            const a_b_c: List<T> = items.map(x => x * 2 | 0);
            ```
            Done...
            """.trimIndent()
        val result = SpeechText.stripMarkdownForSpeech(input)
        assertFalse(result.contains("```"))
        assertFalse(result.contains("typescript"))
        assertTrue(result.contains("a_b_c"))
        assertTrue(result.contains("<T>"))
        assertTrue(result.contains("* 2"))
        assertTrue(result.contains("| 0"))
        assertTrue(result.contains("Here is complex code:"))
        assertTrue(result.contains("Done..."))
    }

    @Test
    fun `markdown links keep label text and strip destination url`() {
        val input = "Check out [Hermes Documentation](https://hermes-agent.nousresearch.com/docs) for info"
        val result = SpeechText.stripMarkdownForSpeech(input)
        assertTrue(result.contains("Hermes Documentation"))
        assertFalse(result.contains("https://hermes-agent.nousresearch.com/docs"))
        assertFalse(result.contains("[") || result.contains("]"))
    }

    @Test
    fun `arabic text is preserved intact`() {
        val input = "مرحبا بك في تطبيق هيرمس! **أهلا وسهلا**"
        val result = SpeechText.stripMarkdownForSpeech(input)
        assertFalse(result.contains("*"))
        assertTrue(result.contains("مرحبا بك في تطبيق هيرمس!"))
        assertTrue(result.contains("أهلا وسهلا"))
    }

    @Test
    fun `punctuation and code punctuation edge cases are handled without double punctuation`() {
        val input = "Wait... is that it?! Yes, it is: done."
        val result = SpeechText.stripMarkdownForSpeech(input)
        assertTrue(result.contains("Wait..."))
        assertTrue(result.contains("done."))
        assertFalse(result.contains("..,"))
        assertFalse(result.contains(",,"))
    }

    @Test
    fun `chunkForSpeech splits on sentence boundaries, falls back to words, and hard-splits long tokens`() {
        assertEquals(emptyList<String>(), SpeechText.chunkForSpeech("   ", maxChunkLength = 20))
        assertEquals(listOf("Short reply."), SpeechText.chunkForSpeech("Short reply.", maxChunkLength = 20))

        val sentences = SpeechText.chunkForSpeech("First one. Second one! Third one?", maxChunkLength = 14)
        assertEquals(listOf("First one.", "Second one!", "Third one?"), sentences)

        val words = SpeechText.chunkForSpeech("alpha beta gamma delta", maxChunkLength = 10)
        assertEquals(listOf("alpha beta", "gamma", "delta"), words)
        assertTrue(words.all { it.length <= 10 })

        val unbroken = SpeechText.chunkForSpeech("abcdefghijkl", maxChunkLength = 5)
        assertEquals(listOf("abcde", "fghij", "kl"), unbroken)
    }
}
