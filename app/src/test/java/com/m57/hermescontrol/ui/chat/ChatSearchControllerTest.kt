package com.m57.hermescontrol.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSearchControllerTest {
    @Test
    fun repeatedDetailHitTargetsTheSelectedBlockAfterProse() {
        val row =
            message(
                MessageRole.ASSISTANT,
                """
                First match
                ```hermes-ui
                {"title":"Report","blocks":[
                {"type":"details","label":"A","text":"match"},
                {"type":"details","label":"B","text":"last match"}]}
                ```
                """.trimIndent(),
            )
        val selected = hits(controller.findMatches(listOf(row), "match")).last()
        val target = requireNotNull(searchLanding(row, selected, "match"))
        assertEquals(1, target.part)
        assertEquals(1, target.block)
        assertEquals(7..11, target.range)
    }

    private val controller = ChatSearchController()

    private fun message(
        role: MessageRole,
        content: String,
        reasoningText: String = "",
    ): ChatMessage = ChatMessage(role = role, content = content, reasoningText = reasoningText)

    private fun hits(result: SearchResult) = result.matches

    @Test
    fun `finds visible tool name without indexing hidden raw payload`() {
        val messages =
            listOf(
                message(MessageRole.USER, "check the logs"),
                message(MessageRole.TOOL, "unrendered private payload").copy(toolName = "terminal"),
            )

        assertEquals(listOf(SearchMatch(1, 0, SearchTarget.TOOL)), hits(controller.findMatches(messages, "terminal")))
        assertEquals(emptyList<SearchMatch>(), hits(controller.findMatches(messages, "private payload")))
    }

    @Test
    fun `system marker carried as user does not yield an invisible hit`() {
        val marker =
            message(
                MessageRole.USER,
                "You've reached the maximum number of tool-calling iterations allowed.",
            )
        assertEquals(emptyList<SearchMatch>(), hits(controller.findMatches(listOf(marker), "maximum")))
    }

    @Test
    fun `finds reasoning text independently of assistant prose`() {
        val messages =
            listOf(
                message(
                    role = MessageRole.ASSISTANT,
                    content = "Here is the answer",
                    reasoningText = "thinking about the deployment steps",
                ),
            )

        assertEquals(
            listOf(SearchMatch(0, 19, SearchTarget.REASONING)),
            hits(controller.findMatches(messages, "deployment")),
        )
        assertEquals(listOf(SearchMatch(0, 12)), hits(controller.findMatches(messages, "answer")))
    }

    @Test
    fun `regex special characters in the query are treated literally`() {
        val messages = listOf(message(MessageRole.USER, "a+b c a+b"))

        assertEquals(
            listOf(SearchMatch(0, 0), SearchMatch(0, 6)),
            hits(controller.findMatches(messages, "a+b")),
        )
        assertEquals(emptyList<SearchMatch>(), hits(controller.findMatches(messages, "a.")))
    }

    @Test
    fun `caps matches at MAX_SEARCH_MATCHES but keeps the exact total`() {
        val content = "a ".repeat(2_000)
        val m = message(MessageRole.USER, content)

        val result = controller.findMatches(listOf(m), "a")
        assertEquals(ChatSearchController.MAX_SEARCH_MATCHES, result.matches.size)
        assertEquals(2_000, result.totalMatches)
        assertTrue(result.capped)
        // First and last stored entries are real hits with valid offsets.
        assertEquals(0, result.matches.first().contentOffset)
        assertTrue(result.matches.last().contentOffset >= 0)
    }

    @Test
    fun `caps across multiple messages counting the exact total`() {
        val messages =
            List(300) { message(MessageRole.USER, "x ") } + // 300 × 1 hit = 300
                List(300) { message(MessageRole.USER, "x x") } // 300 × 2 hits = 600

        val result = controller.findMatches(messages, "x")
        assertEquals(ChatSearchController.MAX_SEARCH_MATCHES, result.matches.size)
        assertEquals(900, result.totalMatches)
        assertTrue(result.capped)
    }

    @Test
    fun `navigate wraps forward and backward`() {
        assertEquals(1, controller.navigate(currentIndex = 0, matchCount = 3, direction = 1))
        assertEquals(0, controller.navigate(currentIndex = 2, matchCount = 3, direction = 1))
        assertEquals(2, controller.navigate(currentIndex = 0, matchCount = 3, direction = -1))
        assertEquals(1, controller.navigate(currentIndex = 2, matchCount = 3, direction = -1))
        assertEquals(-1, controller.navigate(currentIndex = -1, matchCount = 0, direction = 1))
    }
}
