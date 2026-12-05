package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.AttachmentSource

private val PERSISTED_IMAGE_SUFFIX_REGEX =
    Regex("""(?:^|\r?\n\r?\n)((?:\[Image attached(?: at)?: [^\r\n]+\]\r?\n)+)((?:\[screenshot\](?:\r?\n|$))+)$""")
private val IMAGE_ATTACHED_LINE_REGEX = Regex("""^\[Image attached(?: at)?: (.+)\]$""")

internal data class PersistedImageSuffix(
    val bodyWithoutSuffix: String,
    val paths: List<String>,
)

/**
 * Parses the trailing native-ingress image suffix persisted by session-authority gateways:
 * one or more `[Image attached at: <path>]` lines followed by the exact same count of
 * `[screenshot]` placeholders. Returns null if absent or if counts disagree so literal
 * prose mentions inside a user's caption are never stripped.
 */
internal fun parsePersistedImageSuffix(content: String): PersistedImageSuffix? {
    if (!content.contains("[Image attached") || !content.contains("[screenshot]")) return null
    val match = PERSISTED_IMAGE_SUFFIX_REGEX.find(content) ?: return null
    val hintLines =
        match.groupValues[1]
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    val screenshotCount = match.groupValues[2].lines().count { it.trim() == "[screenshot]" }
    if (hintLines.isEmpty() || hintLines.size != screenshotCount) return null
    val paths =
        hintLines.mapNotNull { line ->
            IMAGE_ATTACHED_LINE_REGEX
                .matchEntire(line)
                ?.groupValues
                ?.get(1)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
    if (paths.size != hintLines.size) return null
    return PersistedImageSuffix(
        bodyWithoutSuffix = content.substring(0, match.range.first),
        paths = paths,
    )
}

/**
 * Extracts unique absolute gateway image paths from both `@image:/abs/path` lines and
 * trailing persisted `[Image attached at: /abs/path]` + `[screenshot]` suffixes.
 */
internal fun extractUserImagePaths(content: String): List<String> {
    val suffix = parsePersistedImageSuffix(content)
    val body = suffix?.bodyWithoutSuffix ?: content
    val seenPaths = mutableSetOf<String>()
    val paths = mutableListOf<String>()
    if (body.contains("@image:")) {
        for (rawLine in body.lines()) {
            val line = rawLine.trim()
            if (!line.startsWith("@image:")) continue
            val path = line.removePrefix("@image:").trim()
            if (!path.startsWith("/")) continue
            if (seenPaths.add(path)) paths.add(path)
        }
    }
    suffix?.paths?.forEach { path ->
        if (path.startsWith("/") && seenPaths.add(path)) {
            paths.add(path)
        }
    }
    return paths
}

/**
 * Parses user-authored or server-persisted `@image:` directives and session-authority
 * `[Image attached at: <path>]` + `[screenshot]` suffixes from message content into
 * gateway-backed [Attachment]s.
 *
 * Requirements:
 * - Recognizes whole trimmed lines `@image:/absolute/path` (spaces in path allowed) and
 *   strict trailing `[Image attached at: /absolute/path]` + `[screenshot]` suffixes.
 * - Ignores inline prose refs (e.g. "look at @image:/path in the middle of a sentence").
 * - Ignores empty or relative paths (must start with '/').
 * - Preserves unique paths across lines (deduplicates repeated references to the same path).
 * - Resolves each path via [mediaUrl]; drops attachments where [mediaUrl] returns null.
 * - Constructs [Attachment]s with source = [AttachmentSource.GATEWAY], resolved uri/gatewayUrl,
 *   size = 0, name = [mediaNameFromPath], mimeType = [mediaMimeForPath].
 */
internal fun userImageAttachments(
    content: String,
    mediaUrl: (String) -> String?,
): List<Attachment> =
    extractUserImagePaths(content).mapNotNull { path ->
        val url = mediaUrl(path) ?: return@mapNotNull null
        Attachment(
            uri = url,
            name = mediaNameFromPath(path),
            mimeType = mediaMimeForPath(path),
            size = 0,
            gatewayUrl = url,
            source = AttachmentSource.GATEWAY,
        )
    }

/** Hides whole-line `@image:/abs/path` refs and persisted `[Image attached at: ...]` suffixes once rendered. */
internal fun hideImageRefLines(content: String): String {
    val body = parsePersistedImageSuffix(content)?.bodyWithoutSuffix ?: content
    if (!body.contains("@image:")) return body.trim()
    return body
        .lines()
        .filterNot { line ->
            line.trim().let {
                it.startsWith("@image:") &&
                    it.removePrefix("@image:").trim().startsWith("/")
            }
        }.joinToString("\n")
        .trim()
}
