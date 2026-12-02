package com.m57.hermescontrol.ui.chat.artifacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Detection rules for Claude-artifact-style previews on fenced code blocks.
 * False negatives are acceptable; false positives are not — a wrong hit
 * would add a Preview button to ordinary code.
 */
class ArtifactDetectionTest {
    @Test
    fun htmlFence_withDoctype_detectsHtml() {
        val code = "<!DOCTYPE html>\n<html><body><h1>Hi</h1></body></html>"
        val artifact = detectArtifact("html", code)
        assertNotNull(artifact)
        assertEquals(ArtifactKind.HTML, artifact!!.kind)
        assertEquals("artifact.html", artifact.fileName)
    }

    @Test
    fun htmlFence_fragmentWithDivTag_detectsHtml() {
        val code = "<div class=\"card\">\n  <p>Hello</p>\n</div>"
        assertEquals(ArtifactKind.HTML, detectArtifact("html", code)!!.kind)
    }

    @Test
    fun untaggedFence_withHtmlContent_detectsHtml() {
        val code = "<section><h1>Report</h1><canvas id=\"c\"></canvas></section>"
        assertEquals(ArtifactKind.HTML, detectArtifact(null, code)!!.kind)
    }

    @Test
    fun svgFence_detectsSvg() {
        val code = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"100\"></svg>"
        val artifact = detectArtifact("svg", code)
        assertNotNull(artifact)
        assertEquals(ArtifactKind.SVG, artifact!!.kind)
    }

    @Test
    fun untaggedFence_startingWithSvgTag_detectsSvg() {
        val code = "<svg viewBox=\"0 0 10 10\"><circle cx=\"5\" cy=\"5\" r=\"4\"/></svg>"
        assertEquals(ArtifactKind.SVG, detectArtifact("", code)!!.kind)
    }

    @Test
    fun mermaidFence_detectsMermaid() {
        val code = "graph TD\n  A-->B"
        val artifact = detectArtifact("mermaid", code)
        assertNotNull(artifact)
        assertEquals(ArtifactKind.MERMAID, artifact!!.kind)
        assertEquals("diagram.mmd", artifact.fileName)
    }

    @Test
    fun mmdAlias_detectsMermaid() {
        assertEquals(ArtifactKind.MERMAID, detectArtifact("MMD", "graph TD\n  A-->B")!!.kind)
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
        // Untagged/generic fences have no language to trust — sniff content.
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
 * Verifies the preview documents wrap source correctly and the mermaid
 * page pins a versioned CDN bundle (offline shows the fallback message).
 */
class ArtifactDocumentTest {
    @Test
    fun htmlDocument_passthrough() {
        val doc = "<!DOCTYPE html><html><body><p>x</p></body></html>"
        val out = buildPreviewDocument(ArtifactModel(doc, ArtifactKind.HTML, "artifact.html"))
        assertTrue(out.contains("<p>x</p>"))
    }

    @Test
    fun htmlFragment_getsDocumentShell() {
        val out =
            buildPreviewDocument(
                ArtifactModel("<div><p>frag</p></div>", ArtifactKind.HTML, "artifact.html"),
            )
        assertTrue(out.contains("<html>"))
        assertTrue(out.contains("<p>frag</p>"))
    }

    @Test
    fun svgDocument_centersSvg() {
        val svg = "<svg viewBox=\"0 0 10 10\"></svg>"
        val out = buildPreviewDocument(ArtifactModel(svg, ArtifactKind.SVG, "graphic.svg"))
        assertTrue(out.contains(svg))
        assertTrue(out.contains("align-items:center"))
    }

    @Test
    fun mermaidDocument_escapesSourceAndPinsCdn() {
        val source = "graph TD\n  A[\"<b>x</b> & y\"]-->B"
        val out = buildPreviewDocument(ArtifactModel(source, ArtifactKind.MERMAID, "diagram.mmd"))
        // Raw angle brackets must not leak into the <pre> embed.
        assertTrue(out.contains("&lt;b&gt;x&lt;/b&gt; &amp; y"))
        assertTrue(out.contains("mermaid@11/dist/mermaid.min.js"))
        assertTrue(out.contains("securityLevel"))
    }

    @Test
    fun mimeTypes_matchShareExpectations() {
        assertEquals("text/html", ArtifactKind.HTML.mimeType)
        assertEquals("image/svg+xml", ArtifactKind.SVG.mimeType)
        assertEquals("text/plain", ArtifactKind.MERMAID.mimeType)
    }
}
