package com.m57.hermescontrol.ui.chat.artifacts

/**
 * A renderable preview extracted from a fenced code block in chat,
 * Claude-artifact style.
 */
data class ArtifactModel(
    /** Raw source from the fence (HTML doc, SVG doc, or mermaid source). */
    val source: String,
    val kind: ArtifactKind,
    /** Suggested filename for share/save, e.g. "artifact.html". */
    val fileName: String,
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
 * Detection rules (deliberately conservative — false negatives are fine,
 * false positives would add noise to every code block):
 * - `html` fence, or any fence that looks like an HTML document or a
 *   block-level HTML fragment → [ArtifactKind.HTML]
 * - `svg` fence, or any fence whose trimmed content starts with `<svg` → [ArtifactKind.SVG]
 * - `mermaid` / `mmd` fence with non-blank content → [ArtifactKind.MERMAID]
 *
 * Returns null for anything else (kotlin, python, json, …).
 */
fun detectArtifact(language: String?, code: String): ArtifactModel? {
    if (code.isBlank()) return null
    val lang = language?.trim()?.lowercase().orEmpty()
    val trimmed = code.trim()
    // Trust an explicit non-web language declaration: a python/kotlin/json
    // fence that merely mentions a tag is code about HTML, not HTML itself.
    // Content-sniffing only applies when the fence is untagged or tagged with
    // a generic/unknown info string.
    val sniffable = lang.isEmpty() || lang in SNIFFABLE_LANGUAGES
    return when {
        lang == "mermaid" || lang == "mmd" -> {
            ArtifactModel(source = code, kind = ArtifactKind.MERMAID, fileName = "diagram.mmd")
        }
        lang == "svg" || (sniffable && trimmed.startsWith("<svg", ignoreCase = true)) -> {
            ArtifactModel(source = code, kind = ArtifactKind.SVG, fileName = "graphic.svg")
        }
        lang == "html" || lang == "htm" || (sniffable && looksLikeHtml(trimmed)) -> {
            ArtifactModel(source = code, kind = ArtifactKind.HTML, fileName = "artifact.html")
        }
        else -> null
    }
}

/**
 * Info strings with no declared language meaning — sniffing the content is
 * the only signal available. Anything else (python, kotlin, json, …) is
 * trusted as a real language declaration and never sniffed.
 */
private val SNIFFABLE_LANGUAGES = setOf("text", "txt", "plain", "plaintext", "code", "snippet")

/**
 * Matches fences that smell like a full or partial HTML document even when
 * the info string is missing or generic (e.g. no language tag). Requires an
 * explicit doctype / html tag OR at least one block-level element, to avoid
 * flagging inline `<code>` mentions in prose-adjacent fences.
 */
private fun looksLikeHtml(trimmed: String): Boolean {
    if (trimmed.startsWith("<!doctype html", ignoreCase = true)) return true
    if (trimmed.startsWith("<html", ignoreCase = true)) return true
    val blockTag =
        Regex(
            "<(div|section|article|main|header|footer|nav|table|form|canvas|iframe|video|style)[\\s>]",
            RegexOption.IGNORE_CASE,
        )
    return blockTag.containsMatchIn(trimmed)
}

/** Human label for the preview button / sheet title. */
val ArtifactKind.label: String
    get() =
        when (this) {
            ArtifactKind.HTML -> "Preview HTML"
            ArtifactKind.SVG -> "Preview SVG"
            ArtifactKind.MERMAID -> "Preview diagram"
        }

/** MIME type used for share/save. */
val ArtifactKind.mimeType: String
    get() =
        when (this) {
            ArtifactKind.HTML -> "text/html"
            ArtifactKind.SVG -> "image/svg+xml"
            ArtifactKind.MERMAID -> "text/plain"
        }
