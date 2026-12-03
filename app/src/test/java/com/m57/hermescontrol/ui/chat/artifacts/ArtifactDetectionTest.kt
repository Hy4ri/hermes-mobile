package com.m57.hermescontrol.ui.chat.artifacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for Claude-style artifact detection, title/filename inference,
 * and preview document building (HTML / SVG / Mermaid).
 */
class ArtifactDetectionTest {
    @Test
    fun htmlFence_withDoctype_detectsHtmlAndTitle() {
        val code = "<!DOCTYPE html><html><head><title>Sales &amp; Growth</title></head><body><h1>Hi</h1></body></html>"
        val artifact = detectArtifact("html", code)
        assertNotNull(artifact)
        assertEquals(ArtifactKind.HTML, artifact!!.kind)
        assertEquals("Sales & Growth", artifact.title)
        assertEquals("sales-growth.html", artifact.fileName)
    }

    @Test
    fun htmlFence_withoutTitle_usesH1Fallback() {
        val code = "<div class=\"card\">\n  <h1>Weekly <em>Report</em></h1>\n  <p>Hello</p>\n</div>"
        val artifact = detectArtifact("html", code)
        assertNotNull(artifact)
        assertEquals(ArtifactKind.HTML, artifact!!.kind)
        assertEquals("Weekly Report", artifact.title)
        assertEquals("weekly-report.html", artifact.fileName)
    }

    @Test
    fun htmlFence_fragmentWithoutHeading_usesDefaultFileName() {
        val code = "<div class=\"card\">\n  <p>Hello</p>\n</div>"
        val artifact = detectArtifact("html", code)!!
        assertEquals(ArtifactKind.HTML, artifact.kind)
        assertNull(artifact.title)
        assertEquals("artifact.html", artifact.fileName)
    }

    @Test
    fun untaggedFence_withHtmlContent_detectsHtml() {
        val code = "<section><h1>Report</h1><canvas id=\"c\"></canvas></section>"
        val artifact = detectArtifact(null, code)!!
        assertEquals(ArtifactKind.HTML, artifact.kind)
        assertEquals("Report", artifact.title)
        assertEquals("report.html", artifact.fileName)
    }

    @Test
    fun svgFence_detectsSvgAndTitle() {
        val code =
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"100\">" +
                "<title>Architecture Badge</title></svg>"
        val artifact = detectArtifact("svg", code)
        assertNotNull(artifact)
        assertEquals(ArtifactKind.SVG, artifact!!.kind)
        assertEquals("Architecture Badge", artifact.title)
        assertEquals("architecture-badge.svg", artifact.fileName)
    }

    @Test
    fun untaggedFence_startingWithSvgTag_detectsSvg() {
        val code = "<svg viewBox=\"0 0 10 10\"><circle cx=\"5\" cy=\"5\" r=\"4\"/></svg>"
        val artifact = detectArtifact("", code)!!
        assertEquals(ArtifactKind.SVG, artifact.kind)
        assertNull(artifact.title)
        assertEquals("graphic.svg", artifact.fileName)
    }

    @Test
    fun mermaidFence_detectsMermaidAndDiagramTypeTitle() {
        val code = "graph TD\n  A-->B"
        val artifact = detectArtifact("mermaid", code)
        assertNotNull(artifact)
        assertEquals(ArtifactKind.MERMAID, artifact!!.kind)
        assertEquals("Flowchart", artifact.title)
        assertEquals("flowchart.mmd", artifact.fileName)
    }

    @Test
    fun mermaidFence_frontmatterTitle_takesPrecedence() {
        val code = "---\ntitle: \"Auth Flow\"\n---\nsequenceDiagram\n  A->>B: login"
        val artifact = detectArtifact("mermaid", code)!!
        assertEquals(ArtifactKind.MERMAID, artifact.kind)
        assertEquals("Auth Flow", artifact.title)
        assertEquals("auth-flow.mmd", artifact.fileName)
    }

    @Test
    fun mmdAlias_detectsMermaid() {
        val artifact = detectArtifact("MMD", "sequenceDiagram\n  A->>B: ping")!!
        assertEquals(ArtifactKind.MERMAID, artifact.kind)
        assertEquals("Sequence diagram", artifact.title)
    }

    @Test
    fun kotlinFence_returnsNull() {
        assertNull(detectArtifact("kotlin", "fun main() {\n  println(\"hi\")\n}"))
    }

    @Test
    fun jsonFence_returnsNull() {
        assertNull(detectArtifact("json", "{\"a\": 1}"))
    }

    @Test
    fun pythonFence_returnsNull() {
        assertNull(detectArtifact("python", "print('<div>not html</div>')"))
    }

    @Test
    fun genericTextFence_withHtmlContent_detectsHtml() {
        // Untagged/generic fences have no language to trust: sniff content.
        assertEquals(
            ArtifactKind.HTML,
            detectArtifact("text", "<div><p>x</p></div>")!!.kind,
        )
    }

    @Test
    fun inlineCodeMention_doesNotDetect() {
        // A fence about HTML is not HTML renderable content.
        assertNull(detectArtifact(null, "use the <code> tag for inline code"))
    }

    @Test
    fun blankFence_returnsNull() {
        assertNull(detectArtifact("html", "   "))
        assertNull(detectArtifact("mermaid", ""))
    }

    @Test
    fun languageMatching_isCaseInsensitive() {
        assertEquals(
            ArtifactKind.HTML,
            detectArtifact("HTML", "<div><p>x</p></div>")!!.kind,
        )
    }
}

/**
 * Verifies the preview documents wrap source correctly, respect dark/light themes,
 * and pin a versioned Mermaid CDN bundle.
 */
class ArtifactDocumentTest {
    @Test
    fun htmlDocument_passthrough() {
        val doc = "<!DOCTYPE html><html><body><p>x</p></body></html>"
        val out = buildPreviewDocument(ArtifactModel(doc, ArtifactKind.HTML, "artifact.html"))
        assertEquals(doc, out)
    }

    @Test
    fun htmlFragment_getsThemeAwareDocumentShell() {
        val artifact = ArtifactModel("<div><p>frag</p></div>", ArtifactKind.HTML, "artifact.html")
        val lightOut = buildPreviewDocument(artifact, isDarkTheme = false)
        val darkOut = buildPreviewDocument(artifact, isDarkTheme = true)
        assertTrue(lightOut.contains("<html>"))
        assertTrue(lightOut.contains("<p>frag</p>"))
        assertTrue(lightOut.contains("content=\"light\""))
        assertTrue(darkOut.contains("content=\"dark\""))
        assertTrue(darkOut.contains("background:#16161a"))
    }

    @Test
    fun svgDocument_centersSvgAndAdaptsCanvasToTheme() {
        val svg = "<svg viewBox=\"0 0 10 10\"></svg>"
        val artifact = ArtifactModel(svg, ArtifactKind.SVG, "graphic.svg")
        val lightOut = buildPreviewDocument(artifact, isDarkTheme = false)
        val darkOut = buildPreviewDocument(artifact, isDarkTheme = true)
        assertTrue(lightOut.contains(svg))
        assertTrue(lightOut.contains("align-items:center"))
        assertFalse(lightOut.contains("border-radius:12px"))
        assertTrue(darkOut.contains("background:#16161a"))
        assertTrue(darkOut.contains("border-radius:12px"))
    }

    @Test
    fun mermaidDocument_escapesSourcePinsCdnAndRespectsTheme() {
        val source = "graph TD\n  A[\"<b>x</b> & y\"]-->B"
        val artifact = ArtifactModel(source, ArtifactKind.MERMAID, "diagram.mmd")
        val lightOut = buildPreviewDocument(artifact, isDarkTheme = false)
        val darkOut = buildPreviewDocument(artifact, isDarkTheme = true)
        // Raw angle brackets must not leak into the <pre> embed.
        assertTrue(lightOut.contains("&lt;b&gt;x&lt;/b&gt; &amp; y"))
        assertTrue(lightOut.contains("mermaid@11/dist/mermaid.min.js"))
        assertTrue(lightOut.contains("securityLevel"))
        assertTrue(lightOut.contains("theme: 'default'"))
        assertTrue(darkOut.contains("theme: 'dark'"))
    }

    @Test
    fun mimeTypes_matchShareExpectations() {
        assertEquals("text/html", ArtifactKind.HTML.mimeType)
        assertEquals("image/svg+xml", ArtifactKind.SVG.mimeType)
        assertEquals("text/plain", ArtifactKind.MERMAID.mimeType)
    }
}
