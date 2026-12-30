package com.m57.hermescontrol.notification

import android.content.Context
import com.m57.hermescontrol.R
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionReplyCoalescerTest {
    @Test
    fun suppressesEqualOrLowerRichnessDuplicateWithinWindow() {
        var now = 1_000L
        val coalescer = SessionReplyCoalescer(nowMs = { now })

        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "Build succeeded!", ReplyAlertTransport.WS_REPLY),
        )
        now += 5_000L
        assertEquals(
            ReplyCoalesceDecision.SUPPRESS,
            coalescer.evaluate("scope-1", "sess-1", "Build   succeeded!", ReplyAlertTransport.PUSH),
        )
        assertEquals(
            ReplyCoalesceDecision.SUPPRESS,
            coalescer.evaluate("scope-1", "sess-1", "New message", ReplyAlertTransport.DETACHED),
        )
    }

    @Test
    fun localizedPlaceholderMatchesTheFullReplyInEitherOrder() {
        val context = mockk<Context> { every { getString(R.string.notif_new_message) } returns "Nova mensagem" }
        val generic = genericReplyTexts(context)
        val coalescer = SessionReplyCoalescer(nowMs = { 1_000L })

        coalescer.evaluate("scope-1", "live-first", "O teste passou.", ReplyAlertTransport.WS_REPLY, generic)
        assertEquals(
            ReplyCoalesceDecision.SUPPRESS,
            coalescer.evaluate("scope-1", "live-first", "Nova mensagem", ReplyAlertTransport.PUSH, generic),
        )
        coalescer.evaluate("scope-1", "push-first", "Nova mensagem", ReplyAlertTransport.PUSH, generic)
        assertEquals(
            ReplyCoalesceDecision.UPDATE_SILENT,
            coalescer.evaluate("scope-1", "push-first", "O teste passou.", ReplyAlertTransport.WS_REPLY, generic),
        )
    }

    @Test
    fun repliesThatDifferOnlyAfterTheFirst80CharactersBothAlert() {
        val coalescer = SessionReplyCoalescer(nowMs = { 1_000L })
        val opening = "I went through the whole list again and checked every single item you asked for. "

        coalescer.evaluate("scope-1", "sess-1", opening + "All fine.", ReplyAlertTransport.WS_REPLY)
        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", opening + "Two are missing.", ReplyAlertTransport.PUSH),
        )
    }

    @Test
    fun shortenedPreviewStillMatchesTheLongerCopy() {
        val coalescer = SessionReplyCoalescer(nowMs = { 1_000L })
        val reply = "The build passed on main. " + "Every check finished without warnings. ".repeat(5)
        val preview = reply.take(120).trimEnd() + "…"

        coalescer.evaluate("scope-1", "sess-1", reply, ReplyAlertTransport.WS_REPLY)
        assertEquals(
            ReplyCoalesceDecision.SUPPRESS,
            coalescer.evaluate("scope-1", "sess-1", preview, ReplyAlertTransport.PUSH),
        )
    }

    @Test
    fun markdownReplyMatchesItsPushedCopy() {
        val reply = "## Done\n\n- **Build** passed on `main`\n- _Lint_ passed\n\n1. Ship it\n2. Tell the others"
        val cleaned = "Done\n\n• Build passed on main\n• Lint passed\n\n1. Ship it\n2. Tell the others"

        listOf(reply, cleaned, cleaned.dropLast(6) + "…").forEach { pushed ->
            val coalescer = SessionReplyCoalescer(nowMs = { 1_000L })
            coalescer.evaluate("scope-1", "sess-1", notificationText(reply), ReplyAlertTransport.WS_REPLY)
            assertEquals(
                ReplyCoalesceDecision.SUPPRESS,
                coalescer.evaluate("scope-1", "sess-1", pushed, ReplyAlertTransport.PUSH),
            )
        }
    }

    @Test
    fun syntaxInsideCodeStillMatchesThePushedCopy() {
        listOf("`> 5`", "`# alert`", "`- **a**`", "``a `b` c``", "![](photo.jpg)").forEach { reply ->
            val coalescer = SessionReplyCoalescer(nowMs = { 1_000L })
            coalescer.evaluate("scope-1", "sess-1", notificationText(reply), ReplyAlertTransport.WS_REPLY)
            assertEquals(
                reply,
                ReplyCoalesceDecision.SUPPRESS,
                coalescer.evaluate("scope-1", "sess-1", reply, ReplyAlertTransport.PUSH),
            )
        }
    }

    @Test
    fun liveReplyMatchesTheTextThePushConnectorCleaned() {
        // What the connector makes of each reply: it takes one quote marker per line and "__" inside words.
        mapOf(
            "Set foo__bar__baz first" to "Set foobarbaz first",
            "Before the build, set foo__bar__baz" to "Before the build, set foo__bar…",
            "abcdefghij__klmnop" to "abcdefghij__klmn…",
            "x".repeat(399) + "__bar__baz" to "x".repeat(399) + "barbaz",
            "> # Title\n>\n> > inner\n>> deep" to "# Title\n\n> inner\n> deep",
            "Use ``a `b` c`` now" to "Use `a b c` now",
            "```kotlin title=\"app.kt\"\nval a = 1\n```" to "val a = 1",
        ).forEach { (reply, pushed) ->
            val coalescer = SessionReplyCoalescer(nowMs = { 1_000L })
            coalescer.evaluate("scope-1", "sess-1", notificationText(reply), ReplyAlertTransport.WS_REPLY)
            assertEquals(
                reply,
                ReplyCoalesceDecision.SUPPRESS,
                coalescer.evaluate("scope-1", "sess-1", pushed, ReplyAlertTransport.PUSH),
            )
        }
    }

    @Test
    fun shortRepliesThatDifferInOneFinalUnderscoreBothAlert() {
        val coalescer = SessionReplyCoalescer(nowMs = { 1_000L })
        coalescer.evaluate("scope-1", "sess-1", "Set ENV_", ReplyAlertTransport.WS_REPLY)
        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "Set ENV", ReplyAlertTransport.PUSH),
        )
    }

    @Test
    fun liveRepliesThatDifferOnlyInDoubleUnderscoresBothAlert() {
        val coalescer = SessionReplyCoalescer(nowMs = { 1_000L })
        coalescer.evaluate("scope-1", "sess-1", "Set foo__bar", ReplyAlertTransport.WS_REPLY)
        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "Set foobar", ReplyAlertTransport.WS_REPLY),
        )
    }

    @Test
    fun replyWithOnlyAnImageDoesNotMatchEveryBody() {
        val coalescer = SessionReplyCoalescer(nowMs = { 1_000L })
        coalescer.evaluate("scope-1", "sess-1", notificationText("![](photo.jpg)"), ReplyAlertTransport.WS_REPLY)
        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "Another reply", ReplyAlertTransport.PUSH),
        )
    }

    @Test
    fun silentlyUpgradesWhenRicherTransportArrivesForSameReply() {
        var now = 1_000L
        val coalescer = SessionReplyCoalescer(nowMs = { now })

        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "Build succeeded!", ReplyAlertTransport.PUSH),
        )
        now += 2_000L
        assertEquals(
            ReplyCoalesceDecision.UPDATE_SILENT,
            coalescer.evaluate(
                "scope-1",
                "sess-1",
                "Build succeeded! Full details here.",
                ReplyAlertTransport.WS_REPLY,
            ),
        )
    }

    @Test
    fun alertsNormallyForRapidDistinctTurnsOrAfterWindowExpiry() {
        var now = 1_000L
        val coalescer = SessionReplyCoalescer(nowMs = { now })

        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "First answer", ReplyAlertTransport.WS_REPLY),
        )
        now += 2_000L
        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "Second completely different answer", ReplyAlertTransport.WS_REPLY),
        )

        now += 31_000L
        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "Second completely different answer", ReplyAlertTransport.PUSH),
        )
    }

    @Test
    fun repeatOnTheSameTransportUpdatesQuietly() {
        var now = 1_000L
        val coalescer = SessionReplyCoalescer(nowMs = { now })

        fun live(body: String) = coalescer.evaluate("scope-1", "sess-1", body, ReplyAlertTransport.WS_FOREIGN)
        assertEquals(ReplyCoalesceDecision.ALERT, live("Build succeeded!"))
        assertEquals(ReplyCoalesceDecision.UPDATE_SILENT, live("Build succeeded!"))
        assertEquals(ReplyCoalesceDecision.ALERT, live("Tests passed."))
        now += 31_000L
        assertEquals(ReplyCoalesceDecision.ALERT, live("Tests passed."))

        // A generic text says nothing about which reply it announces.
        assertEquals(ReplyCoalesceDecision.ALERT, live("New message"))
        assertEquals(ReplyCoalesceDecision.ALERT, live("New message"))
    }

    @Test
    fun clearAllowsImmediateReAlert() {
        var now = 1_000L
        val coalescer = SessionReplyCoalescer(nowMs = { now })

        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "Hello", ReplyAlertTransport.PUSH),
        )
        coalescer.clear("scope-1", "sess-1")
        now += 1_000L
        assertEquals(
            ReplyCoalesceDecision.ALERT,
            coalescer.evaluate("scope-1", "sess-1", "Hello", ReplyAlertTransport.PUSH),
        )
    }
}
