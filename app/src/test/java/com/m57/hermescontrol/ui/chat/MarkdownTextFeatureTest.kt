package com.m57.hermescontrol.ui.chat

import androidx.compose.ui.graphics.Color
import com.m57.hermescontrol.theme.HermesStatusColors
import com.m57.hermescontrol.theme.StatusBlue
import com.m57.hermescontrol.theme.StatusBlueContainer
import com.m57.hermescontrol.theme.StatusGreen
import com.m57.hermescontrol.theme.StatusGreenContainer
import com.m57.hermescontrol.theme.StatusRed
import com.m57.hermescontrol.theme.StatusRedContainer
import com.m57.hermescontrol.theme.StatusYellow
import com.m57.hermescontrol.theme.StatusYellowContainer
import com.m57.hermescontrol.theme.searchHighlightColors
import com.m57.hermescontrol.ui.chat.markdown.MdBlock
import com.m57.hermescontrol.ui.chat.markdown.parseBlocks
import com.m57.hermescontrol.util.BidiUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val DEFAULT_HIGHLIGHTS =
    searchHighlightColors(
        HermesStatusColors(
            success = StatusGreen,
            successContainer = StatusGreenContainer,
            onSuccess = Color.White,
            warning = StatusYellow,
            warningContainer = StatusYellowContainer,
            onWarning = Color.White,
            error = StatusRed,
            errorContainer = StatusRedContainer,
            onError = Color.White,
            info = StatusBlue,
            infoContainer = StatusBlueContainer,
            onInfo = Color.White,
        ),
    )

/**
 * Verifies the hand-rolled Markdown parser covers the feature set requested for issue #572.
 * Each test asserts the block/inline structure actually parses —
 * not just that it compiles. Inline assertions avoid referencing Compose text types (FontWeight,
 * BaselineShift, etc.) that aren't on the unit-test classpath; we inspect SpanStyle fields
 * structurally instead.
 */
class MarkdownTextFeatureTest {
    // 1. TABLES
    // 2. MATH
    // 3. STRIKETHROUGH
    // 4. BOLD + ITALIC in same word (***bolditalic***)
    // 5. TASK LIST / CHECKBOX
    // 6. HORIZONTAL RULE (---)
    // 7. FOOTNOTES
    // 8. DEFINITION LIST
    // 9. HIGHLIGHT
    // 10. SUPERSCRIPT / SUBSCRIPT
    // 11. KEYBOARD KEYS <kbd>
    // --- regression: issue ref "#572" must NOT become a heading ---
    // --- regression: streaming gate handled in composable, parser must not split inline code ---
    // 12. STANDALONE MARKDOWN IMAGE -> MdBlock.Image (agent-media rendering)
    // 12b. data: URL (base64 inline media) also accepted as an image uri
    // 12c. inline image inside a paragraph is left as text (scope guard)
    // 13. Attachment isGif check (issue #721)
    // 14. Standalone video parsing (issue #722)
    // 15. Attachment isVideo check (issue #722)
    // 16. ORDERED LIST — loose lists must preserve numbering (issue #959)
    @Test
    fun testOrderedList_looseListPreservesNumbers() {
        val md =
            """
            1. First

            2. Second

            3. Third
            """.trimIndent()
        val blocks = parseBlocks(md).filterIsInstance<MdBlock.Ordered>()
        assertEquals(3, blocks.size)
        assertEquals(1, blocks[0].index)
        assertEquals(2, blocks[1].index)
        assertEquals(3, blocks[2].index)
        assertEquals("First", blocks[0].text)
        assertEquals("Third", blocks[2].text)
    }

    // 16b. ORDERED LIST — custom starting number is preserved (issue #959)
    @Test
    fun testOrderedList_customStartNumberPreserved() {
        val md =
            """
            2. Two
            3. Three
            """.trimIndent()
        val blocks = parseBlocks(md).filterIsInstance<MdBlock.Ordered>()
        assertEquals(2, blocks.size)
        assertEquals(2, blocks[0].index)
        assertEquals(3, blocks[1].index)
    }

    // 16c. ORDERED LIST — tight list still numbers sequentially
    // 17. NESTED LISTS (issue #965)
    @Test
    fun testNestedLists_mixedBulletsAndOrdered() {
        val md =
            """
            - top bullet A
              - sub bullet A1
                1. deep number 1
                2. deep number 2
                   - deeper bullet x
                3. deep number 3
              - sub bullet A2
            - top bullet B
              1. number under B
                 - bullet under that number
                   1. numbered deep
              2. second number under B

            1. one
               - a bullet
                 - nested bullet
               - b bullet
            2. two
            """.trimIndent()

        val blocks = parseBlocks(md)
        assertTrue("Blocks should not be empty", blocks.isNotEmpty())

        // Top bullet A
        val b0 = blocks[0] as MdBlock.Bullet
        assertEquals("top bullet A", b0.text)
        assertEquals(0, b0.level)

        // Sub bullet A1
        val b1 = blocks[1] as MdBlock.Bullet
        assertEquals("sub bullet A1", b1.text)
        assertEquals(1, b1.level)

        // Deep number 1 & 2
        val o2 = blocks[2] as MdBlock.Ordered
        assertEquals("deep number 1", o2.text)
        assertEquals(1, o2.index)
        assertEquals(2, o2.level)

        val o3 = blocks[3] as MdBlock.Ordered
        assertEquals("deep number 2", o3.text)
        assertEquals(2, o3.index)
        assertEquals(2, o3.level)

        // Deeper bullet x
        val b4 = blocks[4] as MdBlock.Bullet
        assertEquals("deeper bullet x", b4.text)
        assertEquals(3, b4.level)

        // Deep number 3
        val o5 = blocks[5] as MdBlock.Ordered
        assertEquals("deep number 3", o5.text)
        assertEquals(3, o5.index)
        assertEquals(2, o5.level)

        // Sub bullet A2
        val b6 = blocks[6] as MdBlock.Bullet
        assertEquals("sub bullet A2", b6.text)
        assertEquals(1, b6.level)

        // Top bullet B
        val b7 = blocks[7] as MdBlock.Bullet
        assertEquals("top bullet B", b7.text)
        assertEquals(0, b7.level)

        // Number under B
        val o8 = blocks[8] as MdBlock.Ordered
        assertEquals("number under B", o8.text)
        assertEquals(1, o8.index)
        assertEquals(1, o8.level)

        // Bullet under that number
        val b9 = blocks[9] as MdBlock.Bullet
        assertEquals("bullet under that number", b9.text)
        assertEquals(2, b9.level)

        // Numbered deep
        val o10 = blocks[10] as MdBlock.Ordered
        assertEquals("numbered deep", o10.text)
        assertEquals(1, o10.index)
        assertEquals(3, o10.level)

        // Second number under B
        val o11 = blocks[11] as MdBlock.Ordered
        assertEquals("second number under B", o11.text)
        assertEquals(2, o11.index)
        assertEquals(1, o11.level)

        // List 2: starting with 1. one
        val o12 = blocks[12] as MdBlock.Ordered
        assertEquals("one", o12.text)
        assertEquals(1, o12.index)
        assertEquals(0, o12.level)

        val b13 = blocks[13] as MdBlock.Bullet
        assertEquals("a bullet", b13.text)
        assertEquals(1, b13.level)

        val b14 = blocks[14] as MdBlock.Bullet
        assertEquals("nested bullet", b14.text)
        assertEquals(2, b14.level)

        val b15 = blocks[15] as MdBlock.Bullet
        assertEquals("b bullet", b15.text)
        assertEquals(1, b15.level)

        val o16 = blocks[16] as MdBlock.Ordered
        assertEquals("two", o16.text)
        assertEquals(2, o16.index)
        assertEquals(0, o16.level)
    }

    @Test
    fun quotedBlocksRetainNestedHeadingsListsAndFences() {
        val source = "> # Heading\n> - item\n>   ```kotlin\n>   val x = 1\n>   ```"
        val quote = parseBlocks(source).single() as MdBlock.Quote
        val nested = parseBlocks(quote.text)
        assertTrue(nested.any { it is MdBlock.Heading && it.text == "Heading" })
        val bullet = nested.filterIsInstance<MdBlock.Bullet>().single()
        assertEquals("item", bullet.text)
        assertEquals("val x = 1", (parseBlocks(bullet.nestedSource).single() as MdBlock.Code).code)
    }

    @Test
    fun listItemsRetainFencedCodeAndHeadingsAsNestedBlocks() {
        val source = "- intro\n  ```kotlin\n  val x = 1\n  ```\n  # Inside\n- next"
        val bullets = parseBlocks(source).filterIsInstance<MdBlock.Bullet>()
        assertEquals(listOf("intro", "next"), bullets.map { it.text })
        val nested = parseBlocks(bullets.first().nestedSource)
        assertTrue(nested.any { it is MdBlock.Code && it.code == "val x = 1" })
        assertTrue(nested.any { it is MdBlock.Heading && it.text == "Inside" })
        assertEquals("", bullets.last().nestedSource)
    }

    // 19. NESTED CODEBLOCKS & EXTENDED CODE FENCES
    @Test
    fun testNestedCodeBlock_fourBackticksWrappingThreeBackticks() {
        val md =
            """
            ````markdown
            Here is a nested block:
            ```python
            def foo():
                print("hello")
            ```
            End of inner block.
            ````
            """.trimIndent()

        val blocks = parseBlocks(md)
        assertEquals("Should parse as single code block", 1, blocks.size)
        val codeBlock = blocks.single() as MdBlock.Code
        assertEquals("markdown", codeBlock.language)
        val expectedInner =
            """
            Here is a nested block:
            ```python
            def foo():
                print("hello")
            ```
            End of inner block.
            """.trimIndent()
        assertEquals(expectedInner, codeBlock.code)
    }

    @Test
    fun testNestedCodeBlock_fiveBackticksWrappingFourAndThree() {
        val md =
            """
            `````
            ````markdown
            ```python
            print("deep")
            ```
            ````
            `````
            """.trimIndent()

        val blocks = parseBlocks(md)
        assertEquals(1, blocks.size)
        val codeBlock = blocks.single() as MdBlock.Code
        assertNull("Language should be null when omitted", codeBlock.language)
        assertTrue(codeBlock.code.contains("````markdown"))
        assertTrue(codeBlock.code.contains("```python"))
    }

    @Test
    fun testTildeCodeBlock_wrappingBackticks() {
        val md =
            """
            ~~~~
            ```python
            def foo(): pass
            ```
            ~~~~
            """.trimIndent()

        val blocks = parseBlocks(md)
        assertEquals(1, blocks.size)
        val codeBlock = blocks.single() as MdBlock.Code
        assertTrue(codeBlock.code.contains("```python"))
    }

    // 25. ARABIC BIDI MIXED TEXT (issue #1044)
    @Test
    fun testArabicMixedWithInlineCode_wrapsWithLtrIsolate() {
        val input = "تم اختبار كود `val x = 1` بنجاح"
        val parsed = parseInline(input, Color.Black, "", false, Color.Blue, DEFAULT_HIGHLIGHTS)
        val expected = "تم اختبار كود ${BidiUtils.LRI}val x = 1${BidiUtils.PDI} بنجاح"
        assertEquals(expected, parsed.toString())
    }

    @Test
    fun testArabicMixedWithBoldEnglish_wrapsWithLtrIsolate() {
        val input = "هذا النص يحتوي على **Android** داخل فقرة"
        val parsed = parseInline(input, Color.Black, "", false, Color.Blue, DEFAULT_HIGHLIGHTS)
        val expected = "هذا النص يحتوي على ${BidiUtils.LRI}Android${BidiUtils.PDI} داخل فقرة"
        assertEquals(expected, parsed.toString())
    }

    @Test
    fun testEnglishWithInlineCode_doesNotWrapWithIsolate() {
        val input = "Run `val x = 1` here"
        val parsed = parseInline(input, Color.Black, "", false, Color.Blue, DEFAULT_HIGHLIGHTS)
        assertEquals("Run val x = 1 here", parsed.toString())
    }

    @Test
    fun testNestedInlineStyles_preserveCodeAndEmphasisFormatting() {
        val parsed = parseInline("**bold `code` and *italic***", Color.Black, "", false, Color.Blue, DEFAULT_HIGHLIGHTS)

        assertEquals("bold code and italic", parsed.toString())
        assertTrue(parsed.spanStyles.any { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.Bold })
        assertTrue(parsed.spanStyles.any { it.item.fontFamily == androidx.compose.ui.text.font.FontFamily.Monospace })
        assertTrue(parsed.spanStyles.any { it.item.fontStyle == androidx.compose.ui.text.font.FontStyle.Italic })
        val codeStart = parsed.indexOf("code")
        assertTrue(
            parsed.spanStyles.any {
                it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.Bold &&
                    it.start <= codeStart &&
                    it.end >= codeStart + 4
            },
        )
        assertTrue(
            parsed.spanStyles.any {
                it.item.fontFamily == androidx.compose.ui.text.font.FontFamily.Monospace &&
                    it.start <= codeStart &&
                    it.end >= codeStart + 4
            },
        )
    }

    @Test
    fun testLinkLabel_nestedEmphasisAndCode() {
        val parsed =
            parseInline(
                "[**bold `code`**](https://example.com)",
                Color.Black,
                "",
                false,
                Color.Blue,
                DEFAULT_HIGHLIGHTS,
            )

        assertEquals("bold code", parsed.toString())
        assertTrue(parsed.getLinkAnnotations(0, parsed.length).isNotEmpty())
        assertTrue(parsed.spanStyles.any { it.item.fontFamily == androidx.compose.ui.text.font.FontFamily.Monospace })
    }

    @Test
    fun testCodeSpan_doesNotParseInnerEmphasis() {
        val parsed = parseInline("`**literal**`", Color.Black, "", false, Color.Blue, DEFAULT_HIGHLIGHTS)

        assertEquals("**literal**", parsed.toString())
        assertFalse(parsed.spanStyles.any { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.Bold })
    }

    @Test
    fun testInlineCode_matchesSameLengthBacktickRunAndPreservesUnmatchedRun() {
        val parsed = parseInline("``a ` tick`` and `unfinished", Color.Black, "", false, Color.Blue, DEFAULT_HIGHLIGHTS)

        assertEquals("a ` tick and `unfinished", parsed.toString())
        assertTrue(parsed.spanStyles.any { it.item.fontFamily == androidx.compose.ui.text.font.FontFamily.Monospace })
    }

    @Test
    fun testArabicStartingWithEnglishWord_wrapsEnglishInLtrIsolate() {
        val input = "Okay سكرت كلشي وصار كامل عربي متل ما بدك يا بوبو"
        val parsed = parseInline(input, Color.Black, "", false, Color.Blue, DEFAULT_HIGHLIGHTS)
        val expected = "${BidiUtils.LRI}Okay${BidiUtils.PDI} سكرت كلشي وصار كامل عربي متل ما بدك يا بوبو"
        assertEquals(expected, parsed.toString())
    }
}
