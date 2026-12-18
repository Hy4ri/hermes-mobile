package com.m57.hermescontrol.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneReplyTest {
    private val option = """{"type":"choice","label":"Seat","options":["Window","Aisle"]}"""

    private fun panel(block: String) = "```hermes-ui\n" + """{"title":"Preferences","blocks":[$block]}""" + "\n```"

    @Test
    fun streamKeepsEarlierProseAndDoesNotOfferIncompleteInputs() {
        val body = "Some options\n\n" + panel(option) + "\nMore\n" + panel(option).dropLast(4)
        val parts = replyParts(body, streaming = true)
        assertEquals(3, parts.size)
        assertEquals(ReplyPart.Prose("Some options"), parts.first())
        assertTrue(parts[1] is ReplyPart.Panel)
        assertEquals(ReplyPart.Prose("More"), parts.last())
        assertTrue((replyParts(body).last() as ReplyPart.Prose).text.endsWith("]}"))
    }

    @Test
    fun unknownActionsMalformedLayoutsAndOversizedContentStayPlain() {
        listOf(
            """{"type":"screen","url":"https://example.org"}""",
            """{"type":"button","action":"approve","request_id":"other"}""",
            """{"type":"text","text":"Fine","onClick":"send"}""",
            """{"type":"bars","points":[{"label":"A","value":-10}]}""",
            """{"type":"field","label":"\u202ecost"}""",
            """{"type":"choice","label":"Seat","options":["A","A"]}""",
            """{"type":"text","text":"${"x".repeat(4200)}"}""",
            List(17) { option }.joinToString(","),
            "{",
        ).forEach { block ->
            val source = panel(block)
            assertNull(parseReplyCard(source))
            assertEquals(listOf(ReplyPart.Prose(source)), replyParts(source))
        }
        val sample = "````markdown\n" + panel(option) + "\n````"
        assertEquals(listOf(ReplyPart.Prose(sample)), replyParts(sample))
    }

    @Test
    fun onlyAnswersContributeToDraftAndSearchUsesVisibleInformation() {
        val source =
            panel("""{"type":"event","time":"10:20","text":"Arrival"},$option,{"type":"field","label":"Note"}""")
        val card = requireNotNull(parseReplyCard(source))
        assertEquals("Seat: Window\nNote: Carry on", card.draft(mapOf(0 to "Ignored", 2 to "Carry on", 1 to "Window")))
        val text = searchableReplyText("Before\n$source\nAfter")
        assertEquals("Before\nPreferences\n10:20\nArrival\nSeat\nWindow\nAisle\nNote\n\nAfter", text)
    }

    @Test
    fun ordinaryToolEventsDoNotShiftSearchTargetsOrHideDecisionsAndWarnings() {
        val tool = ChatMessage(role = MessageRole.TOOL, content = "private")
        val risk = tool.copy(id = "risk", toolOutputRiskData = ToolOutputRiskData("high", emptyList(), true))
        val decision =
            ChatMessage(role = MessageRole.SYSTEM, content = "Review", approvalInfo = ApprovalInfo("ls", null, null))
        val reply = ChatMessage(role = MessageRole.ASSISTANT, content = "Answer", reasoningText = "private")
        val displayed = phoneMessages(listOf(tool, risk, decision, reply))
        assertEquals(listOf("risk", decision.id, reply.id), displayed.map { it.id })
        assertEquals(
            2,
            ChatSearchController()
                .findMatches(displayed, "Answer")
                .matches
                .single()
                .messageIndex,
        )
        assertEquals("", displayed.last().reasoningText)
        assertEquals("private", reply.reasoningText)
    }
}
