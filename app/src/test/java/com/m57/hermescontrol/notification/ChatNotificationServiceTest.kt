package com.m57.hermescontrol.notification

import android.content.Context
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.WsEvent
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatNotificationServiceTest {
    @Test
    fun `stop never tears down a service awaiting foreground promotion`() {
        val context = mockk<Context>(relaxed = true)

        NotificationHelper.stop(context)

        verify(exactly = 0) { context.stopService(any()) }
    }

    @Test
    fun `terminal reply error uses generic failure notification without success affordances`() {
        val rawDiagnostic = "Authorization: Bearer secret-token"
        val plan =
            messageCompleteNotificationPlan(
                event =
                    WsEvent.MessageComplete(
                        text = rawDiagnostic,
                        sessionId = "runtime-1",
                        storedSessionId = "stored-1",
                        completionId = "completion-1",
                        rawPayload =
                            mapOf(
                                "status" to "error",
                                "error" to rawDiagnostic,
                            ),
                    ),
                targetSessionId = "stored-1",
                newMessageText = "New message",
                failureText = "Hermes couldn't finish this reply",
            )

        assertEquals("Hermes couldn't finish this reply", plan.text)
        assertFalse(plan.text.contains(rawDiagnostic))
        assertEquals("stored-1", plan.sessionId)
        assertFalse(plan.isReplyMessage)
        assertFalse(plan.allowInlineReply)
        assertNull(plan.completionId)
        assertNull(plan.correlationText)
    }

    @Test
    fun `reply text is flattened and not cut at 100 characters`() {
        val sentence = "Every check on the list finished without a single warning today. "
        val plan =
            messageCompleteNotificationPlan(
                event = WsEvent.MessageComplete(text = "**Done.** " + sentence.repeat(10), sessionId = "runtime-1"),
                targetSessionId = "stored-1",
                newMessageText = "New message",
                failureText = "Hermes couldn't finish this reply",
            )

        assertEquals(("Done. " + sentence.repeat(10)).take(400), plan.text)
    }

    @Test
    fun `markdown becomes one plain paragraph`() {
        assertEquals(
            "Done • Build passed on main • Lint failed passed 1. Ship it See the log",
            notificationText(
                "## Done\n\n- **Build** passed on `main`\n* _Lint_ ~~failed~~ passed\n\n---\n1. Ship it\n\n" +
                    "> See [the log](https://example.org/a_b)",
            ),
        )
        assertEquals("Run this: make test then wait", notificationText("Run this:\n```sh\nmake test\n```\nthen wait"))
        // The gateway sends some previews already joined into one line.
        assertEquals(">5 seconds, quoted", notificationText(">5 seconds,\n> quoted"))
        assertEquals("json { \"ok\": true }", notificationText("```json { \"ok\": true } ```"))
    }

    @Test
    fun `a reply that is only syntax or starts with a long gap keeps its text`() {
        fun shown(text: String) =
            messageCompleteNotificationPlan(
                event = WsEvent.MessageComplete(text = text, sessionId = "runtime-1"),
                targetSessionId = "stored-1",
                newMessageText = "New message",
                failureText = "Hermes couldn't finish this reply",
            ).text

        assertEquals("![](photo.jpg)", shown("![](photo.jpg)"))
        assertEquals("![](a.jpg) ![](b.jpg)", shown("![](a.jpg)\n\n![](b.jpg)\n"))
        assertEquals("Done", shown(" \n".repeat(5_000) + "**Done**"))
        assertEquals("New message", shown(" \n"))
    }

    @Test
    fun `fence lines with more than a language name disappear`() {
        assertEquals("Run: val a = 1 done", notificationText("Run:\n```kotlin title=\"app.kt\"\nval a = 1\n```\ndone"))
        assertEquals("Run: make test done", notificationText("Run:\r\n~~~sh -c\r\nmake test\r\n~~~\r\ndone"))
        assertEquals("make test done", notificationText("```make test```\ndone"))
        // Already joined into one line, so the fence line cannot be told from the code.
        assertEquals("sh make test", notificationText("```sh make test"))
        assertEquals("~~~sh make test", notificationText("~~~sh make test"))
    }

    @Test
    fun `quotes lose every marker and what they hold is flattened`() {
        assertEquals("one two", notificationText("> one\n>\n> two"))
        assertEquals("Title • item inner deep", notificationText("> # Title\n> - item\n> > inner\n>> deep"))
        assertEquals("make test", notificationText("> ```sh\n> make test\n> ```"))
        assertEquals("a > b >5 >>5", notificationText("a > b\n>5\n>>5"))
    }

    @Test
    fun `double backticks leave no stray backticks`() {
        assertEquals("Use a b c now", notificationText("Use ``a `b` c`` now"))
        assertEquals("a and b", notificationText("``a`` and `b`"))
    }

    @Test
    fun `double underscores inside words stay`() {
        assertEquals("foo__bar__baz is bold", notificationText("foo__bar__baz is __bold__"))
        assertEquals("unbelievable", notificationText("un**believ**able"))
    }

    @Test
    fun `ordinary symbols survive flattening`() {
        listOf("snake_case_name and _config", "2 * 3 * 4", "a*b*c", "+$100, #42, 5 > 3", "*.kt").forEach {
            assertEquals(it, notificationText(it))
        }
    }

    @Test
    fun `successful completion keeps reply correlation and inline reply`() {
        val plan =
            messageCompleteNotificationPlan(
                event =
                    WsEvent.MessageComplete(
                        text = "Answer\ncontinued",
                        sessionId = "runtime-1",
                        completionId = "completion-1",
                        rawPayload = mapOf("status" to "ok"),
                    ),
                targetSessionId = "stored-1",
                newMessageText = "New message",
                failureText = "Hermes couldn't finish this reply",
            )

        assertEquals("Answer continued", plan.text)
        assertEquals("stored-1", plan.sessionId)
        assertTrue(plan.isReplyMessage)
        assertTrue(plan.allowInlineReply)
        assertEquals("completion-1", plan.completionId)
        assertEquals("Answer\ncontinued", plan.correlationText)
    }
}

class ChatNotificationServiceActiveListTest {
    @Test
    fun `parseActiveSessionLookup decodes the typed JSON result and maps ids plus title`() {
        val raw =
            """
            {"sessions":[
                {"id":"rt1","session_key":"stored-1","title":"Nightly report","status":"idle","last_active":1780000000.0},
                {"id":"rt2","session_key":"stored-2","status":"idle"}
            ]}
            """.trimIndent()

        val found = parseActiveSessionLookup(raw, "rt1")
        assertEquals("stored-1", found?.storedId)
        assertEquals("Nightly report", found?.title)

        // Row without a title: notification falls back to the app name.
        val untitled = parseActiveSessionLookup(raw, "rt2")
        assertEquals("stored-2", untitled?.storedId)
        assertNull(untitled?.title)
    }

    @Test
    fun `parseActiveSessionLookup accepts the JsonElement a typed RPC call returns`() {
        val raw = """{"sessions":[{"id":"rt9","session_key":"stored-9","title":"T"}]}"""
        val element =
            kotlinx.serialization.json.Json
                .parseToJsonElement(raw)

        val found = parseActiveSessionLookup(element, "rt9")
        assertEquals("stored-9", found?.storedId)
        assertEquals("T", found?.title)
    }

    @Test
    fun `parseActiveSessionLookup rejects unknown runtime ids and empty keys`() {
        val raw = """{"sessions":[{"id":"rt1","session_key":"","status":"idle"}]}"""

        assertNull(parseActiveSessionLookup(raw, "rt1"))
        assertNull(parseActiveSessionLookup(raw, "missing"))
        assertNull(parseActiveSessionLookup(null, "rt1"))
        assertNull(parseActiveSessionLookup(raw, ""))
        assertNull(parseActiveSessionLookup("not json", "rt1"))
    }

    @Test
    fun `parseActiveSessionLookup decodes session source and flags cron runs`() {
        val raw =
            """
            {"sessions":[
                {"id":"rt-cron","session_key":"stored-cron","title":"Sentinel","source":"cron","status":"idle"},
                {"id":"rt-cron-case","session_key":"stored-cron-2","source":" CRON ","status":"idle"},
                {"id":"rt-web","session_key":"stored-web","title":"Chat","source":"web","status":"idle"},
                {"id":"rt-legacy","session_key":"stored-legacy","status":"idle"}
            ]}
            """.trimIndent()

        val cron = parseActiveSessionLookup(raw, "rt-cron")
        assertEquals("cron", cron?.source)
        assertTrue(cron?.isCron == true)

        val cronCase = parseActiveSessionLookup(raw, "rt-cron-case")
        assertTrue(cronCase?.isCron == true)

        val web = parseActiveSessionLookup(raw, "rt-web")
        assertEquals("web", web?.source)
        assertFalse(web?.isCron == true)

        val legacy = parseActiveSessionLookup(raw, "rt-legacy")
        assertNull(legacy?.source)
        assertFalse(legacy?.isCron == true)
    }

    @Test
    fun `parseActiveSessionLookup flags subagent source separately from cron and regular sessions`() {
        val raw =
            """
            {"sessions":[
                {"id":"rt-sub","session_key":"stored-sub","title":"Delegate","source":"subagent","status":"idle"},
                {"id":"rt-sub-case","session_key":"stored-sub-2","source":" SUBAGENT ","status":"idle"},
                {"id":"rt-cron","session_key":"stored-cron","source":"cron","status":"idle"},
                {"id":"rt-web","session_key":"stored-web","source":"web","status":"idle"}
            ]}
            """.trimIndent()

        val sub = parseActiveSessionLookup(raw, "rt-sub")
        assertTrue(sub?.isSubagent == true)
        assertFalse(sub?.isCron == true)

        assertTrue(parseActiveSessionLookup(raw, "rt-sub-case")?.isSubagent == true)
        assertFalse(parseActiveSessionLookup(raw, "rt-cron")?.isSubagent == true)
        assertFalse(parseActiveSessionLookup(raw, "rt-web")?.isSubagent == true)
    }
}

class MessageCompleteRouteTest {
    @Test
    fun `completion routing preserves legacy replies and announces foreign sessions only when enabled`() {
        val cases =
            mapOf(
                Triple("rt1", true, "rt1") to MessageCompleteRoute.Reply,
                Triple("rt1", false, "other") to MessageCompleteRoute.Reply,
                Triple("rt1", true, "other") to MessageCompleteRoute.ForeignSession,
                // The holder can be cleared on reconnect before the completion arrives.
                Triple(null, true, "rt1") to MessageCompleteRoute.ForeignSession,
                Triple(null, false, "rt1") to MessageCompleteRoute.Reply,
            )
        for ((inputs, expected) in cases) {
            val (holder, enabled, event) = inputs
            assertEquals(inputs.toString(), expected, messageCompleteRoute(holder, enabled, event))
        }
    }

    @Test
    fun `legacy reply route retires the service when the wait is over`() {
        // Toggle off + holder cleared by a reconnect: the route is Reply, and the
        // Reply branch always ends in onReplyCompleted(generation).
        assertEquals(
            MessageCompleteRoute.Reply,
            messageCompleteRoute(holderSessionId = null, toggleOn = false, eventSessionId = "rt1"),
        )
        var completedGeneration: Long? = null
        val controller =
            BackgroundConnectionController(
                snapshotProvider = {
                    BackgroundConnectionSnapshot(
                        appInForeground = false,
                        isDeparting = false,
                        keepConnectedOptIn = false,
                        pendingReply = true,
                        isEligibleForConnection = true,
                        status = ConnectionStatus.CONNECTED,
                        isAutoReconnect = true,
                        hasActiveNetwork = true,
                    )
                },
                requestServiceComplete = { gen -> completedGeneration = gen },
            )
        controller.onReplyCompleted(7L)
        assertEquals(7L, completedGeneration)
    }
}
