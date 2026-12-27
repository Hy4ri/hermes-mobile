package com.m57.hermescontrol.ui.chat.artifacts

import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.AttachmentSource
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.HostMediaExtractor
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.ToolStatus
import com.m57.hermescontrol.ui.chat.fullbleed.anyMessageIdToLazyIndex
import com.m57.hermescontrol.ui.chat.fullbleed.groupIntoTurns
import com.m57.hermescontrol.ui.chat.markdown.MarkdownMediaResolver
import com.m57.hermescontrol.ui.chat.markdown.MdBlock
import com.m57.hermescontrol.ui.chat.markdown.parseBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression and contract tests for #2162 (per-chat Artifacts & inline artifact image rendering).
 */
class SessionArtifactExtractorTest {
    private val fakeResolve: (String) -> String = { raw ->
        MarkdownMediaResolver.resolveImageUrl(
            uri = raw,
            baseUrl = "http://gateway.local:9119",
            token = "tok123",
            profile = null,
            isGatedMode = false,
        )
    }

    // ── MarkdownMediaResolver (#2162) ────────────────────────────────────

    @Test
    fun `resolveImageUrl does not double-wrap gateway api paths`() {
        val url =
            MarkdownMediaResolver.resolveImageUrl(
                uri = "/api/media/abc.png",
                baseUrl = "http://gateway.local:9119",
                token = "tok123",
                isGatedMode = false,
            )
        assertEquals("http://gateway.local:9119/api/media/abc.png?token=tok123", url)
    }

    @Test
    fun `resolveImageUrl unwraps file uris and media hash refs preserving literal plus`() {
        val fromFile =
            MarkdownMediaResolver.resolveImageUrl(
                uri = "file:///tmp/my%20chart.png",
                baseUrl = "http://gateway.local:9119",
                token = "tok123",
                isGatedMode = false,
            )
        assertEquals(
            "http://gateway.local:9119/api/files/download?path=%2Ftmp%2Fmy%20chart.png&token=tok123",
            fromFile,
        )

        val fromHash =
            MarkdownMediaResolver.resolveImageUrl(
                uri = "#media:%2Fhome%2Fm57%2Fa+b%20c.png",
                baseUrl = "http://gateway.local:9119",
                token = "tok123",
                isGatedMode = true,
            )
        assertEquals(
            "http://gateway.local:9119/api/files/download?path=%2Fhome%2Fm57%2Fa%2Bb%20c.png",
            fromHash,
        )
    }

    @Test
    fun `extractHostMediaPath handles windows file uri and ignores api routes`() {
        assertEquals(
            "C:/Users/out/shot.png",
            MarkdownMediaResolver.extractHostMediaPath("file:///C:/Users/out/shot.png"),
        )
        assertNull(MarkdownMediaResolver.extractHostMediaPath("/api/media/foo.png"))
    }

    // ── MarkdownParser & HostMediaExtractor (#2162) ──────────────────────

    @Test
    fun `parseBlocks handles title, angle-bracketed spaces, and inline paragraph images`() {
        val md =
            """
            Here is the chart: ![Q4](</tmp/q4 chart.png> "Quarterly") and notes.
            Ignore inline code: `![not-an-image](/tmp/skip.png)`
            """.trimIndent()
        val blocks = parseBlocks(md)
        val images = blocks.filterIsInstance<MdBlock.Image>()
        assertEquals(1, images.size)
        assertEquals("/tmp/q4 chart.png", images.single().uri)
        assertEquals("Q4", images.single().alt)
        val paragraphs = blocks.filterIsInstance<MdBlock.Paragraph>().map { it.text }
        assertTrue(paragraphs.any { it.contains("`![not-an-image](/tmp/skip.png)`") })
    }

    @Test
    fun `HostMediaExtractor matches lowercase media directive`() {
        val items = HostMediaExtractor.extract("Done: media:/tmp/render.png")
        assertEquals(1, items.size)
        assertEquals("/tmp/render.png", items.single().path)
        assertEquals("Done:", HostMediaExtractor.strip("Done: media:/tmp/render.png"))
    }

    // ── SessionArtifactExtractor (#2162) ─────────────────────────────────

    @Test
    fun `extract collects images files previews and links and deduplicates across tool and prose`() {
        val toolGen =
            ChatMessage(
                id = "t1",
                role = MessageRole.TOOL,
                toolName = "image_generate",
                toolStatus = ToolStatus.COMPLETED,
                content = """{"args":{"prompt":"cat"},"result":{"image":"/tmp/cat.png"}}""",
                timestamp = 1000L,
            )
        val toolScreenshot =
            ChatMessage(
                id = "t2",
                role = MessageRole.TOOL,
                toolName = "browser_screenshot",
                toolStatus = ToolStatus.COMPLETED,
                content = """{"result":{"screenshot_path":"/tmp/page.png"}}""",
                timestamp = 1500L,
            )
        val toolReadIgnored =
            ChatMessage(
                id = "t3",
                role = MessageRole.TOOL,
                toolName = "read_file",
                toolStatus = ToolStatus.COMPLETED,
                content = """{"args":{"path":"/tmp/secret.png"},"result":{"path":"/tmp/secret.png","content":"..."}}""",
                timestamp = 1600L,
            )
        val toolFailedIgnored =
            ChatMessage(
                id = "t4",
                role = MessageRole.TOOL,
                toolName = "image_generate",
                toolStatus = ToolStatus.FAILED,
                content = """{"result":{"image":"/tmp/failed.png"}}""",
                timestamp = 1700L,
            )
        val assistantMsg =
            ChatMessage(
                id = "a1",
                role = MessageRole.ASSISTANT,
                content =
                    """
                    Here is the cat and report: [Report](#media:%2Ftmp%2Freport.pdf)
                    See https://hermes-agent.nousresearch.com/docs for details.
                    ```html
                    <html><head><title>Metrics</title></head><body>Hi</body></html>
                    ```
                    """.trimIndent(),
                persistedContent =
                    """
                    MEDIA:/tmp/cat.png
                    Here is the cat and report: [Report](#media:%2Ftmp%2Freport.pdf)
                    See https://hermes-agent.nousresearch.com/docs for details.
                    ```html
                    <html><head><title>Metrics</title></head><body>Hi</body></html>
                    ```
                    """.trimIndent(),
                attachments =
                    listOf(
                        Attachment(
                            uri = "http://gateway.local:9119/api/files/download?path=%2Ftmp%2Fcat.png",
                            name = "cat.png",
                            mimeType = "image/png",
                            gatewayUrl = "http://gateway.local:9119/api/files/download?path=%2Ftmp%2Fcat.png",
                            source = AttachmentSource.GATEWAY,
                        ),
                    ),
                timestamp = 2000L,
            )
        val assistantMsg2 =
            ChatMessage(
                id = "a2",
                role = MessageRole.ASSISTANT,
                content =
                    """
                    ```html
                    <html><head><title>Metrics</title></head><body>Updated</body></html>
                    ```
                    """.trimIndent(),
                timestamp = 3000L,
            )

        val artifacts =
            SessionArtifactExtractor.extract(
                messages =
                    listOf(
                        toolGen,
                        toolScreenshot,
                        toolReadIgnored,
                        toolFailedIgnored,
                        assistantMsg,
                        assistantMsg2,
                    ),
                resolveMediaUrl = fakeResolve,
            )

        val images = artifacts.filterIsInstance<SessionArtifact.Image>()
        assertEquals(listOf("/tmp/cat.png", "/tmp/page.png"), images.map { it.rawLocation })
        assertTrue(images.first { it.rawLocation == "/tmp/cat.png" }.attachment != null)

        val files = artifacts.filterIsInstance<SessionArtifact.File>()
        assertEquals(listOf("/tmp/report.pdf"), files.map { it.rawLocation })

        val previews = artifacts.filterIsInstance<SessionArtifact.Preview>()
        assertEquals(1, previews.size)
        assertEquals(2, previews.single().versionCount)
        assertEquals("a2", previews.single().messageId)

        val links = artifacts.filterIsInstance<SessionArtifact.Link>()
        assertEquals(listOf("https://hermes-agent.nousresearch.com/docs"), links.map { it.url })
    }

    @Test
    fun `extractUnrenderedTurnToolImages suppresses images already shown in assistant prose`() {
        val t1 =
            ChatMessage(
                id = "t1",
                role = MessageRole.TOOL,
                toolName = "image_generate",
                toolStatus = ToolStatus.COMPLETED,
                content = """{"result":{"image":"/tmp/already.png"}}""",
            )
        val t2 =
            ChatMessage(
                id = "t2",
                role = MessageRole.TOOL,
                toolName = "browser_screenshot",
                toolStatus = ToolStatus.COMPLETED,
                content = """{"result":{"screenshot_path":"/tmp/unrendered.png"}}""",
            )
        val prose =
            ChatMessage(
                id = "a1",
                role = MessageRole.ASSISTANT,
                content = "Done ![already](/tmp/already.png)",
            )

        val unrendered = SessionArtifactExtractor.extractUnrenderedTurnToolImages(listOf(t1, t2), listOf(prose))
        assertEquals(1, unrendered.size)
        assertEquals("/tmp/unrendered.png", unrendered.single().rawLocation)
        assertEquals("t2", unrendered.single().sourceMessageId)
    }

    @Test
    fun `anyMessageIdToLazyIndex resolves collapsed tool group member to its group row`() {
        val messages =
            listOf(
                ChatMessage(id = "u1", role = MessageRole.USER, content = "make images"),
                ChatMessage(id = "t1", role = MessageRole.TOOL, toolName = "image_generate", content = "{}"),
                ChatMessage(id = "t2", role = MessageRole.TOOL, toolName = "browser_screenshot", content = "{}"),
                ChatMessage(id = "a1", role = MessageRole.ASSISTANT, content = "All done"),
            )
        val turns = groupIntoTurns(messages, groupConsecutiveTools = true)

        assertEquals(0, anyMessageIdToLazyIndex(turns, "u1"))
        assertEquals(1, anyMessageIdToLazyIndex(turns, "t1"))
        assertEquals(1, anyMessageIdToLazyIndex(turns, "t2"))
        assertEquals(2, anyMessageIdToLazyIndex(turns, "a1"))
    }
}
