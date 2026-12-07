package com.m57.hermescontrol.ui.chat.tool

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolViewBuilderTest {
    private fun parse(json: String): JsonObject? = Json.parseToJsonElement(json) as? JsonObject

    private fun build(
        tool: String,
        args: String,
        result: String,
        isError: Boolean = false,
        running: Boolean = false,
    ) = ToolViewBuilder.build(tool, parse(args), parse(result), isError, running)

    // ── status heuristics ────────────────────────────────────────────────

    @Test
    fun `terminal non-zero exit with output is not an error`() {
        val view = build("terminal", """{"command":"grep foo bar"}""", """{"exit_code":1,"output":"nothing"}""")

        assertEquals(ToolViewStatus.SUCCESS, view.status)
        assertNull(view.error)
        assertEquals("nothing", view.stdout)
    }

    // ── titles / subtitles ───────────────────────────────────────────────

    @Test
    fun `read_file missing content does not show a code viewer`() {
        val view = build("read_file", """{"path":"/repo/missing.kt"}""", """{"error":"not found"}""")

        assertNull(view.fileContent)
    }

    @Test
    fun `write_file shows written content when no diff is returned`() {
        val view =
            build(
                "write_file",
                """{"path":"/repo/new.kt","content":"fun main() = Unit"}""",
                """{"success":true,"verified":true}""",
            )

        assertEquals("fun main() = Unit", view.fileContent)
        assertEquals("/repo/new.kt", view.filePath)
        assertNull(view.inlineDiff)
    }

    @Test
    fun `write_file diff wins over content and failed writes show no written content`() {
        val args = """{"path":"/repo/a.kt","content":"new"}"""
        val diff = build("write_file", args, """{"inline_diff":"--- a/a.kt\n+++ b/a.kt\n-old\n+new"}""")
        val failed = build("write_file", args, """{"success":false,"error":"denied"}""", isError = true)

        assertNotNull(diff.inlineDiff)
        assertNull(diff.fileContent)
        assertNull(failed.fileContent)
    }

    // ── mobile-specific tools ────────────────────────────────────────────

    @Test
    fun `unknown tool error surfaces through the generic engine`() {
        val view =
            build(
                "weird_tool",
                """{}""",
                """{"success":false,"error":{"message":"Permission denied"}}""",
            )

        assertEquals(ToolViewStatus.ERROR, view.status)
        assertTrue(view.error?.contains("Permission denied") == true)
    }

    // ── name aliases ──────────────────────────────────────────────────────

    @Test
    fun `process output reports backend omitted character count for each action`() {
        listOf("poll", "wait", "log", "kill").forEach { action ->
            val outputKey = if (action == "poll") "output_preview" else "output"
            val view =
                build(
                    "process_manage",
                    """{"action":"$action","session_id":"proc-1"}""",
                    """{"status":"exited","$outputKey":"partial output","output_cut":42}""",
                )

            assertTrue(view.detail.contains("partial output"))
            assertEquals(42L, view.outputCut)
        }
    }

    @Test
    fun `process output without positive numeric omission has no notice`() {
        listOf("{}", """{"output_cut":0}""", """{"output_cut":"unknown"}""").forEach { metadata ->
            val fields = metadata.removePrefix("{").removeSuffix("}")
            val result = """{"output":"complete"${if (fields.isNotEmpty()) ",$fields" else ""}}"""
            val view = build("process", """{"action":"wait"}""", result)

            assertEquals("complete", view.detail)
            assertEquals(null, view.outputCut)
        }
    }

    // ── new renderers ─────────────────────────────────────────────────────

    @Test
    fun `search_files dense format parses matches_text and count`() {
        val view =
            build(
                "search_files",
                """{"pattern":"fun connect","path":"app/src"}""",
                """{"total_count":2,"matches_text":"app/src/A.kt:10: fun connect()\napp/src/B.kt:20: fun connect()"}""",
            )

        assertEquals("Searched “fun connect” · 2 matches", view.title)
        assertEquals("app/src", view.subtitle)
        assertTrue(view.detail.contains("app/src/A.kt:10: fun connect()"))
        assertEquals("Matches", view.detailLabel)
    }

    @Test
    fun `search_files sparse array format formats hits`() {
        val view =
            build(
                "search_files",
                """{"pattern":"test","path":"."}""",
                """{"total_count":1,"matches":[{"path":"foo.kt","line":42,"content":"val test = 1"}]}""",
            )

        assertEquals("Searched “test” · 1 match", view.title)
        assertTrue(view.detail.contains("foo.kt:42: val test = 1"))
    }

    @Test
    fun `output is clamped to maximum display chars`() {
        val longOutput = "a".repeat(25_000)
        val view = build("terminal", """{"command":"dump"}""", """{"output":"$longOutput"}""")

        val stdout = view.stdout
        assertNotNull(stdout)
        assertTrue(stdout!!.length < 25_000)
        assertTrue(stdout.contains("more characters truncated"))
    }
}
