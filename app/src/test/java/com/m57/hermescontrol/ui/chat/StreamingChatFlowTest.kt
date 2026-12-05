package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.ui.chat.components.countReasoningSteps
import com.m57.hermescontrol.ui.chat.markdown.coalesceBulletRuns
import com.m57.hermescontrol.ui.chat.markdown.parseBlocks
import com.m57.hermescontrol.ui.chat.markdown.splitStreamingMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingChatFlowTest {
    private fun combinedBlocks(src: String) =
        splitStreamingMarkdown(src).let { split ->
            val settled =
                if (split.settled.isNotEmpty()) {
                    coalesceBulletRuns(parseBlocks(split.settled))
                } else {
                    emptyList()
                }
            val tail =
                if (split.tail.isNotEmpty()) {
                    coalesceBulletRuns(parseBlocks(split.tail))
                } else {
                    emptyList()
                }
            settled + tail
        }

    @Test
    fun `splitStreamingMarkdown keeps settled prefix stable while tail grows`() {
        val base = "First paragraph.\n\n```kotlin\nfun hi() = 1\n```\n\nSecond "
        val split1 = splitStreamingMarkdown(base)
        val split2 = splitStreamingMarkdown(base + "paragraph keeps streaming")

        assertEquals("First paragraph.\n\n```kotlin\nfun hi() = 1\n```", split1.settled)
        assertEquals(split1.settled, split2.settled)
        assertEquals("Second ", split1.tail)
        assertEquals("Second paragraph keeps streaming", split2.tail)
        assertEquals(
            coalesceBulletRuns(parseBlocks(base + "paragraph keeps streaming")),
            combinedBlocks(base + "paragraph keeps streaming"),
        )
    }

    @Test
    fun `splitStreamingMarkdown does not split inside an unclosed code fence`() {
        val src = "Intro\n\n```kotlin\nval a = 1\n\nval b = 2"
        val split = splitStreamingMarkdown(src)

        assertEquals("Intro", split.settled)
        assertEquals("```kotlin\nval a = 1\n\nval b = 2", split.tail)
        assertEquals(coalesceBulletRuns(parseBlocks(src)), combinedBlocks(src))
    }

    @Test
    fun `splitStreamingMarkdown does not split inside display math`() {
        val src = "Intro\n\n$$\na + b\n\nc + d\n$$"
        val split = splitStreamingMarkdown(src)

        assertEquals("Intro", split.settled)
        assertEquals("$$\na + b\n\nc + d\n$$", split.tail)
        assertEquals(coalesceBulletRuns(parseBlocks(src)), combinedBlocks(src))
    }

    @Test
    fun `splitStreamingMarkdown does not split loose bullet lists`() {
        val src = "- one\n\n- two\n\n- three"
        val split = splitStreamingMarkdown(src)

        assertEquals("", split.settled)
        assertEquals(src, split.tail)
        assertEquals(coalesceBulletRuns(parseBlocks(src)), combinedBlocks(src))
    }

    @Test
    fun `splitStreamingMarkdown keeps document unsplit when footnotes exist`() {
        val src = "Body[^1]\n\n[^1]: Note text\n\nTrailing paragraph"
        val split = splitStreamingMarkdown(src)

        assertEquals("", split.settled)
        assertEquals(src, split.tail)
        assertEquals(coalesceBulletRuns(parseBlocks(src)), combinedBlocks(src))
    }

    @Test
    fun `splitStreamingMarkdown preserves exact block parity across mixed markdown`() {
        val src =
            """
            # Heading

            Paragraph with **bold** and `code`.

            - Bullet A
            - Bullet B

            > A quote block

            ```python
            print("hello")
            ```

            Final streaming tail
            """.trimIndent()
        val split = splitStreamingMarkdown(src)

        assertTrue(split.settled.isNotEmpty())
        assertEquals("Final streaming tail", split.tail)
        assertEquals(coalesceBulletRuns(parseBlocks(src)), combinedBlocks(src))
    }

    @Test
    fun `countReasoningSteps counts logical paragraphs over wrapped lines`() {
        val multiParagraph =
            """
            First thought line one
            wrapped onto line two
            and line three.

            Second thought paragraph.

            Third thought paragraph.
            """.trimIndent()

        assertEquals(3, countReasoningSteps(multiParagraph))
        assertEquals(3, countReasoningSteps("Step 1\nStep 2\nStep 3"))
        assertEquals(1, countReasoningSteps("Single thought"))
        assertEquals(1, countReasoningSteps("   "))
    }
}
