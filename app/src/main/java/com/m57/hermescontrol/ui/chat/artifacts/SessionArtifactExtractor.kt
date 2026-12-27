package com.m57.hermescontrol.ui.chat.artifacts

import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.AttachmentSource
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.HostMediaExtractor
import com.m57.hermescontrol.ui.chat.MediaKind
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.ToolStatus
import com.m57.hermescontrol.ui.chat.gatewayPathFromUrl
import com.m57.hermescontrol.ui.chat.markdown.MarkdownMediaResolver
import com.m57.hermescontrol.ui.chat.markdown.MdBlock
import com.m57.hermescontrol.ui.chat.markdown.parseBlocks
import com.m57.hermescontrol.ui.chat.mediaKindForPath
import com.m57.hermescontrol.ui.chat.mediaMimeForPath
import com.m57.hermescontrol.ui.chat.mediaNameFromPath
import com.m57.hermescontrol.ui.chat.tool.ToolJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI

enum class SessionArtifactCategory {
    ALL,
    IMAGES,
    FILES,
    PREVIEWS,
    LINKS,
}

/**
 * A single artifact discovered in the active chat session's messages.
 *
 * Mirrors Hermes Desktop's client-side artifact extraction (`artifact-utils.ts`
 * and `use-chat-items.ts`), plus interactive code-block previews ([ArtifactModel]).
 */
sealed interface SessionArtifact {
    val id: String
    val title: String
    val subtitle: String
    val messageId: String
    val timestamp: Long
    val category: SessionArtifactCategory

    data class Image(
        override val id: String,
        override val title: String,
        override val subtitle: String,
        override val messageId: String,
        override val timestamp: Long,
        val rawLocation: String,
        val displayUri: String,
        val mimeType: String,
        val attachment: Attachment? = null,
    ) : SessionArtifact {
        override val category: SessionArtifactCategory = SessionArtifactCategory.IMAGES
    }

    data class File(
        override val id: String,
        override val title: String,
        override val subtitle: String,
        override val messageId: String,
        override val timestamp: Long,
        val rawLocation: String,
        val mimeType: String,
        val attachment: Attachment,
    ) : SessionArtifact {
        override val category: SessionArtifactCategory = SessionArtifactCategory.FILES
    }

    data class Preview(
        override val id: String,
        override val title: String,
        override val subtitle: String,
        override val messageId: String,
        override val timestamp: Long,
        val artifact: ArtifactModel,
        val versionCount: Int = 1,
    ) : SessionArtifact {
        override val category: SessionArtifactCategory = SessionArtifactCategory.PREVIEWS
    }

    data class Link(
        override val id: String,
        override val title: String,
        override val subtitle: String,
        override val messageId: String,
        override val timestamp: Long,
        val url: String,
    ) : SessionArtifact {
        override val category: SessionArtifactCategory = SessionArtifactCategory.LINKS
    }
}

/** Image produced by a tool call that can be rendered inline in its chat turn. */
data class TurnToolImage(
    val canonicalKey: String,
    val rawLocation: String,
    val name: String,
    val mimeType: String,
    val sourceMessageId: String,
)

/**
 * Pure, deterministic extractor for per-chat artifacts and tool-produced images.
 *
 * Shared by:
 * - [com.m57.hermescontrol.ui.chat.tool.ToolViewBuilder] (tool-card image preview)
 * - [com.m57.hermescontrol.ui.chat.fullbleed.FullBleedChatList] (inline turn image strip)
 * - [ChatArtifactsSheet] (per-chat Artifacts sheet)
 */
object SessionArtifactExtractor {
    private val PRODUCER_TOOL_RE =
        Regex(
            """(?:^|_)(?:creat(?:e|ion)|download|export|generat(?:e|ion)|render|save|speech|tts|write|screenshot|capture|plot|chart|image)(?:_|$)""",
            RegexOption.IGNORE_CASE,
        )

    private val TERMINAL_TOOL_RE =
        Regex("""(?:^|_)(?:terminal|shell|bash|exec|execute_code|python|run)(?:_|$)""", RegexOption.IGNORE_CASE)

    private val STRONG_ARTIFACT_KEY_RE =
        Regex(
            """^(?:artifact_(?:file|image|path|url)|files?_(?:created|modified|written)|generated_(?:file|image|path|url)|media_tag|output_(?:file|path|url)|result_(?:file|path|url)|saved_to|screenshot_path)$""",
            RegexOption.IGNORE_CASE,
        )

    private val IMAGE_ARTIFACT_KEY_RE =
        Regex(
            """^(?:image|images|image_path|image_url|screenshot_path|artifact_image|generated_image)$""",
            RegexOption.IGNORE_CASE,
        )

    private val PRODUCER_ARTIFACT_KEY_RE =
        Regex(
            """^(?:artifact(?:s|_(?:file|image|path|url))?|attachment(?:s|_(?:file|image|path|url))?|download(?:s|_(?:file|path|url))?|(?:audio|image|video)(?:_(?:file|path|url))?|file_path|local_path|media(?:_(?:file|path|url))?|path)$""",
            RegexOption.IGNORE_CASE,
        )

    private val SHELL_OUTPUT_KEY_RE = Regex("""^(?:stdout|output|stderr|result|text)$""", RegexOption.IGNORE_CASE)

    private val SCREENSHOT_PATH_RE = Regex("""Screenshot path:\s*([^\r\n<>]+)""", RegexOption.IGNORE_CASE)

    private val MD_LINK_RE = Regex("""(!?)\[([^\]]*)\]\(\s*(?:<([^>\n]+)>|([^\s)]+))(?:\s+(?:"[^"]*"|'[^']*'))?\s*\)""")

    private val BARE_URL_RE = Regex("""https?://[^\s<>'")`\]]+""", RegexOption.IGNORE_CASE)

    private val REMOTE_IMAGE_URL_RE =
        Regex("""^https?://.+\.(?:png|jpe?g|gif|webp|bmp|svg)(?:\?|#|$)""", RegexOption.IGNORE_CASE)

    private val KNOWN_FILE_EXT_RE =
        Regex(
            """\.(?:png|jpe?g|gif|webp|svg|bmp|pdf|txt|json|md|csv|xlsx?|docx?|pptx?|html?|xml|yaml|yml|zip|tar|gz|tgz|7z|rar|avi|flac|m4a|mkv|mp3|ogg|opus|wav|webm|mp4|mov|log|py|kt|ts|js|sh|sql)(?:\?.*)?$""",
            RegexOption.IGNORE_CASE,
        )

    private val UNTRUSTED_OPEN_RE = Regex("""^<untrusted_tool_result\b[^>]*>\s*""")
    private const val UNTRUSTED_CLOSE = "</untrusted_tool_result>"
    private const val MAX_JSON_WALK_DEPTH = 6

    /**
     * Extracts every artifact in [messages], deduplicated and ordered newest-first.
     *
     * [resolveMediaUrl] turns a gateway host path or relative URI into a loadable
     * URL (passing a custom resolver keeps unit tests completely AuthManager-free).
     */
    fun extract(
        messages: List<ChatMessage>,
        resolveMediaUrl: (String) -> String = MarkdownMediaResolver::resolveImageUrl,
    ): List<SessionArtifact> {
        val byKey = LinkedHashMap<String, SessionArtifact>()
        val previewsBySlug = LinkedHashMap<String, SessionArtifact.Preview>()

        fun putArtifact(
            key: String,
            item: SessionArtifact,
        ) {
            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = item
                return
            }
            // Upgrade when the newer occurrence carries richer metadata (e.g., an
            // Attachment from assistant prose upgrading a raw tool result path).
            val upgraded =
                when {
                    existing is SessionArtifact.Image && item is SessionArtifact.Image -> {
                        val mergedAttachment = item.attachment ?: existing.attachment
                        val mergedTitle =
                            if (item.title.isNotBlank() && item.title != item.rawLocation) {
                                item.title
                            } else {
                                existing.title
                            }
                        item.copy(title = mergedTitle, attachment = mergedAttachment)
                    }

                    else -> {
                        item
                    }
                }
            byKey.remove(key)
            byKey[key] = upgraded
        }

        for (message in messages) {
            when (message.role) {
                MessageRole.ASSISTANT, MessageRole.USER -> {
                    extractFromAttachments(message, resolveMediaUrl, ::putArtifact)
                    extractFromProse(message, resolveMediaUrl, ::putArtifact, previewsBySlug)
                }

                MessageRole.TOOL -> {
                    if (message.toolStatus != ToolStatus.FAILED) {
                        extractFromToolMessage(message, resolveMediaUrl, ::putArtifact)
                    }
                }

                MessageRole.SYSTEM -> {}
            }
        }

        val combined = ArrayList<SessionArtifact>(byKey.size + previewsBySlug.size)
        combined.addAll(byKey.values)
        combined.addAll(previewsBySlug.values)
        return combined
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<SessionArtifact>> { it.value.timestamp }
                    .thenByDescending { it.index },
            ).map { it.value }
    }

    /**
     * Returns image locations produced by a single tool call ([args] / [result] / optional [rawContent]).
     * Used by both [com.m57.hermescontrol.ui.chat.tool.ToolViewBuilder] and the inline turn image strip.
     */
    fun extractToolImageLocations(
        toolName: String?,
        args: JsonObject?,
        result: JsonObject?,
        rawContent: String? = null,
    ): List<String> {
        val found = LinkedHashMap<String, String>()

        fun addIfImage(raw: String) {
            val normalized = normalizeCandidate(raw) ?: return
            if (!isImageLocation(normalized)) return
            val hostPath = MarkdownMediaResolver.extractHostMediaPath(normalized)
            val stored = hostPath ?: normalized
            val key = canonicalKey(stored)
            found.putIfAbsent(key, stored)
        }

        val isProducer = !toolName.isNullOrBlank() && PRODUCER_TOOL_RE.containsMatchIn(toolName)
        val isTerminal = !toolName.isNullOrBlank() && TERMINAL_TOOL_RE.containsMatchIn(toolName)

        if (result != null) {
            walkToolJson(result, depth = 0) { keyName, value ->
                if (IMAGE_ARTIFACT_KEY_RE.matches(keyName) ||
                    STRONG_ARTIFACT_KEY_RE.matches(keyName) ||
                    (isProducer && PRODUCER_ARTIFACT_KEY_RE.matches(keyName))
                ) {
                    addIfImage(value)
                } else if (isTerminal && SHELL_OUTPUT_KEY_RE.matches(keyName)) {
                    scanExplicitMediaTags(value).forEach(::addIfImage)
                }
            }
        }

        // Fall back to explicit image URLs passed in args (e.g., vision_analyze image_url),
        // never promoting generic `path` args like read_file.
        if (found.isEmpty() && args != null) {
            val argImg = ToolJson.firstString(args, listOf("image_url", "image_path"))
            if (argImg.isNotEmpty()) addIfImage(argImg)
        }

        if (!rawContent.isNullOrBlank()) {
            scanExplicitMediaTags(rawContent).forEach(::addIfImage)
        }

        return found.values.toList()
    }

    /**
     * Collects tool-produced images from [toolMessages] that are NOT already
     * displayed in [proseMessages] (via attachments, `MEDIA:` tags, or markdown
     * `![alt](uri)` blocks). Prevents duplicates while guaranteeing generated
     * images appear inline even when tool rows are collapsed.
     */
    fun extractUnrenderedTurnToolImages(
        toolMessages: List<ChatMessage>,
        proseMessages: List<ChatMessage>,
    ): List<TurnToolImage> {
        if (toolMessages.isEmpty()) return emptyList()

        val renderedKeys = HashSet<String>()
        for (prose in proseMessages) {
            prose.attachments.orEmpty().filter { it.isImage }.forEach { att ->
                val loc = gatewayPathFromUrl(att.gatewayUrl ?: att.uri) ?: att.uri
                renderedKeys.add(canonicalKey(loc))
            }
            val raw = prose.persistedContent ?: prose.content
            HostMediaExtractor.extract(raw).forEach { item ->
                if (mediaKindForPath(item.path) == MediaKind.IMAGE) {
                    renderedKeys.add(canonicalKey(item.path))
                }
            }
            if (raw.contains("![")) {
                parseBlocks(raw).filterIsInstance<MdBlock.Image>().forEach { img ->
                    val loc = MarkdownMediaResolver.extractHostMediaPath(img.uri) ?: img.uri.trim()
                    renderedKeys.add(canonicalKey(loc))
                }
            }
        }

        val out = LinkedHashMap<String, TurnToolImage>()
        for (tool in toolMessages) {
            if (tool.toolStatus == ToolStatus.FAILED) continue
            val parsed = parseToolEnvelope(tool.content)
            val locations =
                extractToolImageLocations(
                    toolName = tool.toolName,
                    args = parsed?.args,
                    result = parsed?.result,
                    rawContent = tool.content,
                )
            for (loc in locations) {
                val key = canonicalKey(loc)
                if (key in renderedKeys || key in out) continue
                out[key] =
                    TurnToolImage(
                        canonicalKey = key,
                        rawLocation = loc,
                        name = mediaNameFromPath(loc).ifBlank { "image" },
                        mimeType = imageMimeFor(loc),
                        sourceMessageId = tool.id,
                    )
            }
        }
        return out.values.toList()
    }

    /** Canonical deduplication key for a host path, gateway URL, HTTP URL, or data URI. */
    internal fun canonicalKey(rawLocation: String): String {
        val trimmed = rawLocation.trim()
        gatewayPathFromUrl(trimmed)?.let { return "path:$it" }
        MarkdownMediaResolver.extractHostMediaPath(trimmed)?.let { return "path:$it" }
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            return "data:${trimmed.length}:${trimmed.hashCode()}"
        }
        return "uri:${trimmed.trimEnd('/')}"
    }

    internal fun isImageLocation(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("data:image/", ignoreCase = true)) return true
        if (REMOTE_IMAGE_URL_RE.matches(trimmed)) return true
        if (trimmed.startsWith("/api/", ignoreCase = true) || trimmed.startsWith("api/", ignoreCase = true)) {
            val pathPart = trimmed.substringBefore('?').substringBefore('#')
            return mediaKindForPath(pathPart) == MediaKind.IMAGE
        }
        val hostPath = MarkdownMediaResolver.extractHostMediaPath(trimmed) ?: return false
        return mediaKindForPath(hostPath) == MediaKind.IMAGE
    }

    private fun extractFromAttachments(
        message: ChatMessage,
        resolveMediaUrl: (String) -> String,
        put: (String, SessionArtifact) -> Unit,
    ) {
        for (att in message.attachments.orEmpty()) {
            val rawTarget = att.gatewayUrl ?: att.uri
            if (rawTarget.isBlank()) continue
            val rawLocation = gatewayPathFromUrl(rawTarget) ?: rawTarget
            val key = canonicalKey(rawLocation)
            val title = att.name.ifBlank { mediaNameFromPath(rawLocation) }
            if (att.isImage) {
                val displayUri =
                    if (att.uri.startsWith("http://", ignoreCase = true) ||
                        att.uri.startsWith("https://", ignoreCase = true) ||
                        att.uri.startsWith("content://", ignoreCase = true) ||
                        att.uri.startsWith("file://", ignoreCase = true) ||
                        att.uri.startsWith("data:image/", ignoreCase = true)
                    ) {
                        att.uri
                    } else {
                        resolveMediaUrl(rawLocation)
                    }
                put(
                    key,
                    SessionArtifact.Image(
                        id = "img:$key",
                        title = title,
                        subtitle = formatLocationSubtitle(rawLocation),
                        messageId = message.id,
                        timestamp = message.timestamp,
                        rawLocation = rawLocation,
                        displayUri = displayUri,
                        mimeType = att.mimeType.ifBlank { imageMimeFor(rawLocation) },
                        attachment = att,
                    ),
                )
            } else {
                put(
                    key,
                    SessionArtifact.File(
                        id = "file:$key",
                        title = title,
                        subtitle = formatLocationSubtitle(rawLocation),
                        messageId = message.id,
                        timestamp = message.timestamp,
                        rawLocation = rawLocation,
                        mimeType = att.mimeType.ifBlank { mediaMimeForPath(rawLocation) },
                        attachment = att,
                    ),
                )
            }
        }
    }

    private fun extractFromProse(
        message: ChatMessage,
        resolveMediaUrl: (String) -> String,
        put: (String, SessionArtifact) -> Unit,
        previewsBySlug: LinkedHashMap<String, SessionArtifact.Preview>,
    ) {
        val raw = message.persistedContent ?: message.content
        if (raw.isBlank()) return

        // 1. Explicit MEDIA:<path> directives.
        for (item in HostMediaExtractor.extract(raw)) {
            emitLocation(
                rawLocation = item.path,
                label = null,
                message = message,
                resolveMediaUrl = resolveMediaUrl,
                explicit = true,
                put = put,
            )
        }

        // 2. Code-block previews (HTML / SVG / Mermaid) and parsed markdown images.
        val blocks = parseBlocks(raw)
        for (block in blocks) {
            when (block) {
                is MdBlock.Code -> {
                    val artifact = detectArtifact(block.language, block.code) ?: continue
                    val slug = "${artifact.kind.name.lowercase()}:${artifact.fileName.lowercase()}"
                    val existing = previewsBySlug[slug]
                    val nextCount =
                        if (existing != null && existing.artifact.source != artifact.source) {
                            existing.versionCount + 1
                        } else {
                            existing?.versionCount ?: 1
                        }
                    previewsBySlug.remove(slug)
                    previewsBySlug[slug] =
                        SessionArtifact.Preview(
                            id = "preview:$slug",
                            title = artifact.title?.takeIf { it.isNotBlank() } ?: artifact.fileName,
                            subtitle = artifact.kind.name,
                            messageId = message.id,
                            timestamp = message.timestamp,
                            artifact = artifact,
                            versionCount = nextCount,
                        )
                }

                is MdBlock.Image -> {
                    emitLocation(
                        rawLocation = block.uri,
                        label = block.alt.takeIf { it.isNotBlank() },
                        message = message,
                        resolveMediaUrl = resolveMediaUrl,
                        explicit = true,
                        put = put,
                    )
                }

                is MdBlock.Video -> {
                    emitLocation(
                        rawLocation = block.uri,
                        label = block.alt.takeIf { it.isNotBlank() },
                        message = message,
                        resolveMediaUrl = resolveMediaUrl,
                        explicit = true,
                        put = put,
                    )
                }

                else -> {}
            }
        }

        // 3. Markdown links & bare URLs outside fenced code blocks / inline code spans.
        val proseWithoutCode = stripCodeRegions(raw)
        val matchedUrlRanges = mutableListOf<IntRange>()
        for (m in MD_LINK_RE.findAll(proseWithoutCode)) {
            matchedUrlRanges.add(m.range)
            val isImageSyntax = m.groupValues[1] == "!"
            val label = m.groupValues[2].trim().takeIf { it.isNotBlank() }
            val dest = m.groupValues[3].ifEmpty { m.groupValues[4] }.trim()
            if (dest.isEmpty()) continue
            emitLocation(
                rawLocation = dest,
                label = label,
                message = message,
                resolveMediaUrl = resolveMediaUrl,
                explicit =
                    isImageSyntax || dest.startsWith("#media:", ignoreCase = true) ||
                        dest.startsWith("file://", ignoreCase = true),
                put = put,
            )
        }
        for (m in BARE_URL_RE.findAll(proseWithoutCode)) {
            if (matchedUrlRanges.any { m.range.first >= it.first && m.range.last <= it.last }) continue
            val cleanedUrl = m.value.trimEnd('.', ',', ';', ')', ']', '!')
            if (cleanedUrl.isBlank()) continue
            emitLocation(
                rawLocation = cleanedUrl,
                label = null,
                message = message,
                resolveMediaUrl = resolveMediaUrl,
                explicit = false,
                put = put,
            )
        }
    }

    private fun extractFromToolMessage(
        message: ChatMessage,
        resolveMediaUrl: (String) -> String,
        put: (String, SessionArtifact) -> Unit,
    ) {
        val parsed = parseToolEnvelope(message.content)
        val isProducer = !message.toolName.isNullOrBlank() && PRODUCER_TOOL_RE.containsMatchIn(message.toolName)
        val isTerminal = !message.toolName.isNullOrBlank() && TERMINAL_TOOL_RE.containsMatchIn(message.toolName)

        parsed?.result?.let { resultObj ->
            walkToolJson(resultObj, depth = 0) { keyName, value ->
                when {
                    IMAGE_ARTIFACT_KEY_RE.matches(keyName) -> {
                        val norm = normalizeCandidate(value) ?: return@walkToolJson
                        if (isImageLocation(norm)) {
                            emitLocation(norm, null, message, resolveMediaUrl, explicit = true, put = put)
                        }
                    }

                    STRONG_ARTIFACT_KEY_RE.matches(keyName) -> {
                        val norm = normalizeCandidate(value) ?: return@walkToolJson
                        emitLocation(norm, null, message, resolveMediaUrl, explicit = true, put = put)
                    }

                    isProducer && PRODUCER_ARTIFACT_KEY_RE.matches(keyName) -> {
                        val norm = normalizeCandidate(value) ?: return@walkToolJson
                        emitLocation(norm, null, message, resolveMediaUrl, explicit = true, put = put)
                    }

                    isTerminal && SHELL_OUTPUT_KEY_RE.matches(keyName) -> {
                        scanExplicitMediaTags(value).forEach { tagPath ->
                            emitLocation(tagPath, null, message, resolveMediaUrl, explicit = true, put = put)
                        }
                    }
                }
            }
        }

        // Also catch explicit MEDIA: or Screenshot path lines in plain-text tool outputs.
        scanExplicitMediaTags(message.content).forEach { tagPath ->
            emitLocation(tagPath, null, message, resolveMediaUrl, explicit = true, put = put)
        }
    }

    private fun emitLocation(
        rawLocation: String,
        label: String?,
        message: ChatMessage,
        resolveMediaUrl: (String) -> String,
        explicit: Boolean,
        put: (String, SessionArtifact) -> Unit,
    ) {
        val cleaned = normalizeCandidate(rawLocation) ?: return
        val hostPath = MarkdownMediaResolver.extractHostMediaPath(cleaned)

        if (isImageLocation(cleaned)) {
            val stored = hostPath ?: cleaned
            val key = canonicalKey(stored)
            val displayUri = resolveMediaUrl(stored)
            val name = label ?: mediaNameFromPath(stored).ifBlank { "Image" }
            val mime = imageMimeFor(stored)
            val attachment =
                if (hostPath != null) {
                    Attachment(
                        uri = displayUri,
                        name = mediaNameFromPath(hostPath),
                        mimeType = mime,
                        gatewayUrl = displayUri,
                        source = AttachmentSource.GATEWAY,
                    )
                } else {
                    null
                }
            put(
                key,
                SessionArtifact.Image(
                    id = "img:$key",
                    title = name,
                    subtitle = formatLocationSubtitle(stored),
                    messageId = message.id,
                    timestamp = message.timestamp,
                    rawLocation = stored,
                    displayUri = displayUri,
                    mimeType = mime,
                    attachment = attachment,
                ),
            )
            return
        }

        if (hostPath != null) {
            if (!explicit && !KNOWN_FILE_EXT_RE.containsMatchIn(hostPath)) return
            val key = canonicalKey(hostPath)
            val resolvedUrl = resolveMediaUrl(hostPath)
            val name = label ?: mediaNameFromPath(hostPath).ifBlank { hostPath }
            val mime = mediaMimeForPath(hostPath)
            val attachment =
                Attachment(
                    uri = resolvedUrl,
                    name = mediaNameFromPath(hostPath),
                    mimeType = mime,
                    gatewayUrl = resolvedUrl,
                    source = AttachmentSource.GATEWAY,
                )
            put(
                key,
                SessionArtifact.File(
                    id = "file:$key",
                    title = name,
                    subtitle = formatLocationSubtitle(hostPath),
                    messageId = message.id,
                    timestamp = message.timestamp,
                    rawLocation = hostPath,
                    mimeType = mime,
                    attachment = attachment,
                ),
            )
            return
        }

        if (cleaned.startsWith("http://", ignoreCase = true) || cleaned.startsWith("https://", ignoreCase = true)) {
            val key = canonicalKey(cleaned)
            val title = label ?: hostDisplayFromUrl(cleaned)
            put(
                key,
                SessionArtifact.Link(
                    id = "link:$key",
                    title = title,
                    subtitle = hostDisplayFromUrl(cleaned),
                    messageId = message.id,
                    timestamp = message.timestamp,
                    url = cleaned,
                ),
            )
        }
    }

    private data class ParsedToolEnvelope(
        val args: JsonObject?,
        val result: JsonObject?,
    )

    private fun parseToolEnvelope(raw: String): ParsedToolEnvelope? {
        val candidate = unwrapUntrustedToolResult(raw)
        val root = ToolJson.parseMaybeObject(JsonPrimitive(candidate)) ?: return null
        val args = ToolJson.parseMaybeObject(root["args"])
        val resultObj =
            ToolJson.parseMaybeObject(root["result"])
                ?: run {
                    // Preserve top-level fields (like `image_path` from tool.complete)
                    // even when `result` is absent or a non-object string.
                    root
                }
        val mergedResult =
            if (resultObj !== root && root.containsKey("image_path") && !resultObj.containsKey("image_path")) {
                JsonObject(resultObj + ("image_path" to root["image_path"]!!))
            } else {
                resultObj
            }
        return ParsedToolEnvelope(args = args, result = mergedResult)
    }

    private fun unwrapUntrustedToolResult(raw: String): String {
        val trimmed = raw.trim()
        val open = UNTRUSTED_OPEN_RE.find(trimmed) ?: return trimmed
        val closeIndex = trimmed.lastIndexOf(UNTRUSTED_CLOSE)
        if (closeIndex <= open.range.last) return trimmed
        val inner = trimmed.substring(open.range.last + 1, closeIndex).trim()
        val blankLine = inner.indexOf("\n\n")
        return if (blankLine == -1) inner else inner.substring(blankLine + 2).trim()
    }

    private fun walkToolJson(
        element: JsonElement,
        depth: Int,
        keyName: String = "",
        onString: (keyName: String, value: String) -> Unit,
    ) {
        if (depth > MAX_JSON_WALK_DEPTH) return
        when (element) {
            is JsonPrimitive -> {
                if (element.isString && keyName.isNotEmpty() && element.content.isNotBlank()) {
                    onString(keyName, element.content)
                }
            }

            is JsonArray -> {
                for (item in element) {
                    walkToolJson(item, depth + 1, keyName, onString)
                }
            }

            is JsonObject -> {
                for ((k, v) in element) {
                    walkToolJson(v, depth + 1, k, onString)
                }
            }
        }
    }

    private fun scanExplicitMediaTags(text: String): List<String> {
        val out = mutableListOf<String>()
        HostMediaExtractor.extract(text).forEach { out.add(it.path) }
        SCREENSHOT_PATH_RE.findAll(text).forEach { match ->
            val raw = match.groupValues[1].trim()
            normalizeCandidate(raw)?.let { out.add(it) }
        }
        return out
    }

    private fun normalizeCandidate(raw: String): String? {
        var value = raw.trim()
        if (value.isEmpty()) return null
        repeat(2) {
            if (value.length >= 2 &&
                (
                    (value.startsWith("\"") && value.endsWith("\"")) ||
                        (value.startsWith("'") && value.endsWith("'")) ||
                        (value.startsWith("`") && value.endsWith("`")) ||
                        (value.startsWith("<") && value.endsWith(">"))
                )
            ) {
                value = value.substring(1, value.length - 1).trim()
            }
        }
        value = value.trimEnd('`', '*')
        if (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) {
            value = value.trimEnd('.', ',', ';', ')')
        }
        return value.takeIf { it.isNotBlank() }
    }

    /** Removes fenced code blocks and inline code spans so link/URL scanning skips code examples. */
    private fun stripCodeRegions(raw: String): String {
        val out = StringBuilder(raw.length)
        val lines = raw.lines()
        var inFence = false
        var fenceChar = ' '
        var fenceLen = 0
        for (line in lines) {
            val trimmed = line.trimStart()
            if (!inFence) {
                if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                    fenceChar = trimmed[0]
                    fenceLen = trimmed.takeWhile { it == fenceChar }.length
                    inFence = true
                    continue
                }
                // Strip inline backtick spans on non-fenced lines.
                var i = 0
                while (i < line.length) {
                    if (line[i] == '`') {
                        val end = line.indexOf('`', i + 1)
                        if (end != -1) {
                            out.append(' ')
                            i = end + 1
                            continue
                        }
                    }
                    out.append(line[i])
                    i++
                }
                out.append('\n')
            } else {
                val closeCount = trimmed.takeWhile { it == fenceChar }.length
                if (closeCount >= fenceLen && trimmed.drop(closeCount).isBlank()) {
                    inFence = false
                }
            }
        }
        return out.toString()
    }

    private fun imageMimeFor(location: String): String {
        if (location.startsWith("data:image/", ignoreCase = true)) {
            val header = location.substringAfter("data:").substringBefore(';').substringBefore(',')
            if (header.isNotBlank()) return header
        }
        val mime = mediaMimeForPath(location)
        return if (mime.startsWith("image/")) mime else "image/*"
    }

    private fun formatLocationSubtitle(location: String): String {
        if (location.startsWith("data:image/", ignoreCase = true)) return "Inline image"
        if (location.startsWith("http://", ignoreCase = true) || location.startsWith("https://", ignoreCase = true)) {
            return hostDisplayFromUrl(location)
        }
        return location
    }

    private fun hostDisplayFromUrl(url: String): String =
        runCatching {
            val parsed = URI(url)
            val host = parsed.host?.removePrefix("www.").orEmpty()
            val path = parsed.path?.takeIf { it.isNotBlank() && it != "/" }.orEmpty()
            if (host.isNotBlank()) "$host$path" else url
        }.getOrDefault(url)
}
