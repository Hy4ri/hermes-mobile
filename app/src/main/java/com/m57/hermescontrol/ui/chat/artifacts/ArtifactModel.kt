package com.m57.hermescontrol.ui.chat.artifacts

/**
 * A renderable preview extracted from a fenced code block in chat,
 * Claude-artifact style.
 */
data class ArtifactModel(
    /** Raw source from the fence (HTML doc, SVG doc, or mermaid source). */
    val source: String,
    val kind: ArtifactKind,
    /** Suggested filename for share/save, e.g. "sales-dashboard.html". */
    val fileName: String,
    /** Optional human-friendly title extracted from the artifact source. */
    val title: String? = null,
)

/** Previewable artifact kinds, in priority order for detection. */
enum class ArtifactKind {
    HTML,
    SVG,
    MERMAID,
}

/**
 * Detects whether a fenced code block is a previewable artifact.
 *
 * Detection rules (deliberately conservative: false negatives are fine,
 * false positives would add noise to every code block):
 * - `mermaid` / `mmd` fence with non-blank content -> [ArtifactKind.MERMAID]
 * - `svg` fence, or any untagged/generic fence whose trimmed content starts with `<svg` -> [ArtifactKind.SVG]
 * - `html` / `htm` fence, or any untagged/generic fence that looks like an HTML document or
 *   block-level HTML fragment -> [ArtifactKind.HTML]
 *
 * Returns null for anything else (kotlin, python, json, ...).
 */
fun detectArtifact(
    language: String?,
    code: String,
): ArtifactModel? {
    if (code.isBlank()) return null
    val lang = language?.trim()?.lowercase().orEmpty()
    val trimmed = code.trim()
    // Trust an explicit non-web language declaration: a python/kotlin/json
    // fence that merely mentions a tag is code about HTML, not HTML itself.
    // Content-sniffing only applies when the fence is untagged or tagged with
    // a generic/unknown info string.
    val sniffable = lang.isEmpty() || lang in SNIFFABLE_LANGUAGES
    val kind =
        when {
            lang == "mermaid" || lang == "mmd" -> ArtifactKind.MERMAID
            lang == "svg" || (sniffable && trimmed.startsWith("<svg", ignoreCase = true)) -> ArtifactKind.SVG
            lang == "html" || lang == "htm" || (sniffable && looksLikeHtml(trimmed)) -> ArtifactKind.HTML
            else -> return null
        }
    val title = extractArtifactTitle(kind, code)
    return ArtifactModel(
        source = code,
        kind = kind,
        fileName = buildArtifactFileName(kind, title),
        title = title,
    )
}

/**
 * Info strings with no declared language meaning: sniffing the content is
 * the only signal available. Anything else (python, kotlin, json, ...) is
 * trusted as a real language declaration and never sniffed.
 */
private val SNIFFABLE_LANGUAGES = setOf("text", "txt", "plain", "plaintext", "code", "snippet")

private val HTML_BLOCK_TAG_REGEX =
    Regex(
        "<(div|section|article|main|header|footer|nav|table|form|canvas|iframe|video|style)[\\s>]",
        RegexOption.IGNORE_CASE,
    )

private val TITLE_TAG_REGEX =
    Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

private val H1_TAG_REGEX =
    Regex("<h1[^>]*>(.*?)</h1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

private val STRIP_TAGS_REGEX = Regex("<[^>]+>")

private val WHITESPACE_REGEX = Regex("\\s+")

private val MERMAID_FRONTMATTER_REGEX =
    Regex("\\A---\\s*\\n(.*?)\\n---", setOf(RegexOption.DOT_MATCHES_ALL))

private val MERMAID_TITLE_LINE_REGEX =
    Regex("^\\s*title\\s*:\\s*(.+?)\\s*$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

/**
 * Matches fences that smell like a full or partial HTML document even when
 * the info string is missing or generic (e.g. no language tag). Requires an
 * explicit doctype / html tag OR at least one block-level element, to avoid
 * flagging inline `<code>` mentions in prose-adjacent fences.
 */
private fun looksLikeHtml(trimmed: String): Boolean {
    if (trimmed.startsWith("<!doctype html", ignoreCase = true)) return true
    if (trimmed.startsWith("<html", ignoreCase = true)) return true
    return HTML_BLOCK_TAG_REGEX.containsMatchIn(trimmed)
}

/**
 * Extracts a short, human-readable title from the artifact source when available:
 * - HTML: `<title>` or first `<h1>`
 * - SVG: `<title>`
 * - Mermaid: YAML frontmatter `title:` or a human label for the diagram type
 */
internal fun extractArtifactTitle(
    kind: ArtifactKind,
    source: String,
): String? =
    when (kind) {
        ArtifactKind.HTML -> {
            extractTagText(TITLE_TAG_REGEX, source)
                ?: extractTagText(H1_TAG_REGEX, source)
        }

        ArtifactKind.SVG -> {
            extractTagText(TITLE_TAG_REGEX, source)
        }

        ArtifactKind.MERMAID -> {
            extractMermaidTitle(source)
        }
    }?.take(80)

private fun extractTagText(
    regex: Regex,
    source: String,
): String? {
    val raw = regex.find(source)?.groupValues?.getOrNull(1) ?: return null
    val cleaned =
        decodeBasicHtmlEntities(STRIP_TAGS_REGEX.replace(raw, " "))
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    return cleaned.takeIf { it.isNotEmpty() }
}

private fun decodeBasicHtmlEntities(text: String): String =
    text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")

private fun extractMermaidTitle(source: String): String? {
    val trimmed = source.trim()
    val frontmatter = MERMAID_FRONTMATTER_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
    if (frontmatter != null) {
        val declared =
            MERMAID_TITLE_LINE_REGEX
                .find(frontmatter)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.trim('"', '\'')
                ?.takeIf { it.isNotEmpty() }
        if (declared != null) return declared
    }
    val body =
        if (frontmatter != null) {
            MERMAID_FRONTMATTER_REGEX.replaceFirst(trimmed, "").trimStart()
        } else {
            trimmed
        }
    val firstLine =
        body
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("%%") }
            ?.lowercase()
            ?: return null
    return when {
        firstLine.startsWith("flowchart") || firstLine.startsWith("graph") -> "Flowchart"
        firstLine.startsWith("sequencediagram") -> "Sequence diagram"
        firstLine.startsWith("statediagram") -> "State diagram"
        firstLine.startsWith("classdiagram") -> "Class diagram"
        firstLine.startsWith("erdiagram") -> "ER diagram"
        firstLine.startsWith("gantt") -> "Gantt chart"
        firstLine.startsWith("pie") -> "Pie chart"
        firstLine.startsWith("mindmap") -> "Mindmap"
        firstLine.startsWith("timeline") -> "Timeline"
        firstLine.startsWith("gitgraph") -> "Git graph"
        else -> null
    }
}

internal fun buildArtifactFileName(
    kind: ArtifactKind,
    title: String?,
): String {
    val (defaultBase, ext) =
        when (kind) {
            ArtifactKind.HTML -> "artifact" to "html"
            ArtifactKind.SVG -> "graphic" to "svg"
            ArtifactKind.MERMAID -> "diagram" to "mmd"
        }
    val slug =
        title
            ?.lowercase()
            ?.replace(Regex("[^a-z0-9]+"), "-")
            ?.trim('-')
            ?.take(48)
            ?.trimEnd('-')
            ?.takeIf { it.isNotEmpty() }
            ?: defaultBase
    return "$slug.$ext"
}

/** MIME type used for share/save. */
val ArtifactKind.mimeType: String
    get() =
        when (this) {
            ArtifactKind.HTML -> "text/html"
            ArtifactKind.SVG -> "image/svg+xml"
            ArtifactKind.MERMAID -> "text/plain"
        }
