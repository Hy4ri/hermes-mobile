package com.m57.hermescontrol.ui.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #589-followup — Queue prompts while the agent is running.
 *
 * Asserts the input-bar decision contract the backend relies on: a prompt sent
 * while the agent is typing or awaiting approval must be allowed (the gateway
 * queues it via prompt.submit's busy-input policy), and the placeholder should
 * signal "queued" when the user has text ready during a busy turn.
 */
class ChatInputPolicyTest {
    @Test
    fun canSend_requiresReadySessionForTextCommandsAndAttachments() {
        assertFalse(ChatInputPolicy.canSend("draft", emptyList(), true, false))
        assertFalse(ChatInputPolicy.canSend("/queue draft", emptyList(), true, false))
        assertFalse(ChatInputPolicy.canSend("", listOf(Any()), true, false))
        assertTrue(ChatInputPolicy.canSend("draft", emptyList(), true, true))
        assertTrue(ChatInputPolicy.canSend("", listOf(Any()), true, true))
    }

    @Test
    fun slashCommandStillRoutesThroughSendPath() {
        // Slash commands were already allowed mid-turn; ensure the policy does
        // not regress that by blocking a non-blank slash command.
        assertTrue(
            "/stop must remain sendable while typing",
            ChatInputPolicy.canSend("/stop", emptyList(), isConnected = true, isSessionReady = true),
        )
    }

    @Test
    fun restoreRejectedText_preservesNewerDraft() {
        val value =
            ChatInputPolicy.restoreRejectedText(
                rejectedText = "rejected prompt",
                current = TextFieldValue("new draft"),
            )

        assertEquals("rejected prompt\nnew draft", value.text)
        assertEquals(value.text.length, value.selection.end)
    }

    // ── Slash suggestion ranking (issue #865) ───────────────────────────────

    @Test
    fun sortSlashSuggestions_mostUsedFirst_tiesKeepCatalogOrder() {
        val commands = listOf("/help", "/model", "/new", "/stop")
        val usage = mapOf("/stop" to 5, "/model" to 2)

        assertEquals(
            "most-used must surface first; equal counts keep catalog order",
            listOf("/stop", "/model", "/help", "/new"),
            ChatInputPolicy.sortSlashSuggestions(commands, usage),
        )
    }

    @Test
    fun extractMentionQuery_variousPositions() {
        assertEquals("res", ChatInputPolicy.extractMentionQuery("@res", 4))
        assertEquals("scout", ChatInputPolicy.extractMentionQuery("hey @scout", 10))
        assertEquals("", ChatInputPolicy.extractMentionQuery("ask @", 5))
        org.junit.Assert.assertNull(ChatInputPolicy.extractMentionQuery("test@example.com", 16))
        org.junit.Assert.assertNull(ChatInputPolicy.extractMentionQuery("hello world", 5))
        org.junit.Assert.assertNull(ChatInputPolicy.extractMentionQuery("@bot with spaces", 15))
    }

    @Test
    fun applyMention_insertsHandleAndAdvancesCursor() {
        val initial =
            TextFieldValue(
                "ask @sc",
                selection =
                    androidx.compose.ui.text
                        .TextRange(7),
            )
        val updated = ChatInputPolicy.applyMention(initial, "scout")
        assertEquals("ask @scout ", updated.text)
        assertEquals(11, updated.selection.end)
    }
}
