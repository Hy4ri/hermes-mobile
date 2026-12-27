package com.m57.hermescontrol.notification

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
