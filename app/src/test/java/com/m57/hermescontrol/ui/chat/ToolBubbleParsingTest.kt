package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.ui.chat.tool.ToolViewStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Adapter-contract tests for [parseToolOutput] — the thin wrapper over the
 * desktop-ported engine. Shape normalization lives here; per-tool content
 * behavior is covered by ToolViewBuilderTest in ui.chat.tool.
 */
class ToolBubbleParsingTest {
    @Test
    fun `parses new-format payload with args and result`() {
        val view =
            parseToolOutput(
                """{"args":{"command":"ls"},"result":{"output":"wiring.tsx","exit_code":0}}""",
                "terminal",
                false,
            )

        assertNotNull(view)
        assertEquals("wiring.tsx", view!!.stdout)
        assertEquals(0, view.exitCode)
        assertEquals(ToolViewStatus.SUCCESS, view.status)
        assertEquals("Ran ls", view.title)
    }

    @Test
    fun `old-format payload without result sub-object parses`() {
        val view = parseToolOutput("""{"name":"terminal","output":"hi","exit_code":0}""", null, false)

        assertNotNull(view)
        assertEquals("hi", view!!.stdout)
        assertEquals(0, view.exitCode)
    }

    @Test
    fun `non-json content returns null`() {
        assertNull(parseToolOutput("just plain text", "terminal", false))
    }

    // ── #459: top-level image_path from tool.complete ────────────────────

    @Test
    fun `top-level image path survives the result sub-object`() {
        val view =
            parseToolOutput(
                """{"args":{"image_path":"/tmp/photo.png"},"result":{"description":"A cat"},"image_path":"/tmp/photo.png"}""",
                "vision_analyze",
                false,
            )

        assertNotNull(view)
        assertEquals("A cat", view!!.detail)
        assertEquals("/tmp/photo.png", view.imageUrl)
    }

    @Test
    fun `non-image image path is ignored`() {
        val view =
            parseToolOutput(
                """{"result":{"description":"report"},"image_path":"/tmp/notes.txt"}""",
                "vision_analyze",
                false,
            )

        assertNotNull(view)
        assertNull(view!!.imageUrl)
    }

    @Test
    fun `image_generate host path and screenshot_path resolve as tool image previews`() {
        val genView =
            parseToolOutput(
                """{"args":{"prompt":"nebula"},"result":{"image":"/tmp/nebula.png"}}""",
                "image_generate",
                false,
            )
        assertEquals("/tmp/nebula.png", genView?.imageUrl)

        val shotView =
            parseToolOutput(
                """{"result":{"screenshot_path":"/tmp/screen.png"}}""",
                "browser_screenshot",
                false,
            )
        assertEquals("/tmp/screen.png", shotView?.imageUrl)

        // Generic read_file path must NOT promote to an image preview.
        val readView =
            parseToolOutput(
                """{"args":{"path":"/tmp/photo.png"},"result":{"path":"/tmp/photo.png","content":"bytes"}}""",
                "read_file",
                false,
            )
        assertNull(readView?.imageUrl)
    }
}
