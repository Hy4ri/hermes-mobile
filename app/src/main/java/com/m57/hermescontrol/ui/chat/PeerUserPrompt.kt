package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.AttachmentSource
import com.m57.hermescontrol.data.remote.GatewayFileClient
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.ui.chat.fullbleed.isTimelineMarker

/**
 * Pure projection helpers for peer human prompts and automation notices carried on `message.start`,
 * plus `message.complete` `persisted_turn` user-row binding (desktop parity).
 */
internal object PeerUserPrompt {
    private val MEDIA_LINE_RE = Regex("""^MEDIA:\s*(\S(?:.*\S)?)$""")
    private val FILE_REF_LINE_RE = Regex("""^@file:(\S.*)$""", RegexOption.IGNORE_CASE)
    private val IMAGE_REF_LINE_RE = Regex("""^@image:(\S.*)$""", RegexOption.IGNORE_CASE)
    private val ABSOLUTE_MEDIA_PATH_RE = Regex("""^(?:/|~/|[A-Za-z]:[/\\]|\\\\|file:)""")
    private val FENCE_OPEN_RE = Regex("""^ {0,3}(`{3,}|~{3,}).*$""")
    private val LINE_RANGE_SUFFIX_RE = Regex(""":\d+(?:-\d+)?$""")

    internal data class ExtractedPeerContent(
        val text: String,
        val attachmentPaths: List<String>,
        val imagePaths: List<String>,
    )

    internal data class BoundUserRowResult(
        val messages: List<ChatMessage>,
        val updatedMessage: ChatMessage?,
    )

    /**
     * Returns true when [messages] already holds the user prompt for the turn starting with
     * [submissionId], so `message.start` does not paint a duplicate bubble.
     */
    fun hasExistingTurnPrompt(
        messages: List<ChatMessage>,
        submissionId: String?,
        awaitingLocalStart: Boolean,
        activeTurn: Boolean = false,
    ): Boolean {
        val normalizedSub = submissionId?.trim()?.takeIf(String::isNotEmpty)
        if (normalizedSub != null) {
            val expectedPeerId = "user-$normalizedSub"
            for (i in messages.indices.reversed()) {
                val msg = messages[i]
                if (msg.role == MessageRole.USER &&
                    (msg.id == normalizedSub || msg.id == expectedPeerId || msg.submissionId == normalizedSub)
                ) {
                    return true
                }
            }
        }

        for (i in messages.indices.reversed()) {
            val msg = messages[i]
            if (msg.role == MessageRole.USER && !msg.isTimelineMarker()) {
                val bubbleSubmissionId =
                    msg.submissionId ?: msg.id.takeIf { msg.messageProvenance == MessageProvenance.LOCAL_PENDING }
                if (normalizedSub != null &&
                    msg.serverRowId == null &&
                    bubbleSubmissionId != null &&
                    bubbleSubmissionId != normalizedSub
                ) {
                    return false
                }
                if (activeTurn || awaitingLocalStart) return true
                return msg.serverRowId == null && msg.canonicalRestId == null && normalizedSub == null
            }
            if (awaitingLocalStart &&
                (msg.role == MessageRole.SYSTEM || msg.displayKind == DisplayKind.LOCAL_FEEDBACK)
            ) {
                continue
            }
            return false
        }

        return false
    }

    /**
     * Builds a visible USER [ChatMessage] for a peer client's prompt carried on `message.start`.
     * Returns null when the event is an automation/marker turn, deferred, or has neither text nor refs.
     */
    fun buildPeerUserMessage(
        event: WsEvent.MessageStart,
        mediaUrl: (path: String) -> String?,
        nowMs: Long = System.currentTimeMillis(),
    ): ChatMessage? {
        if (event.displayKind != null || event.userPromptDeferred) return null

        val rawText = event.userText.orEmpty()
        val wireRefs = event.userAttachmentRefs.map { it.trim() }.filter { it.isNotEmpty() }
        if (rawText.isBlank() && wireRefs.isEmpty()) return null

        val extracted = extractContent(rawText, wireRefs)
        val attachments =
            extracted.attachmentPaths.mapNotNull { path ->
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
        val submissionId = event.userSubmissionId?.trim()?.takeIf(String::isNotEmpty)
        // A real queue drain can have a `queued-*` submission id; never place it in the
        // `user-queued-*` namespace reserved for projected placeholders.
        val id =
            if (submissionId != null && !submissionId.startsWith("queued-")) {
                "user-$submissionId"
            } else {
                "user-peer-${event.turnId ?: event.admissionId ?: nowMs}"
            }
        val persistedContent =
            if (extracted.imagePaths.isNotEmpty()) {
                val imageRefLines = extracted.imagePaths.joinToString("\n") { "@image:$it" }
                if (extracted.text.isBlank()) {
                    imageRefLines
                } else {
                    "${extracted.text.trimEnd()}\n$imageRefLines"
                }
            } else {
                null
            }

        return ChatMessage(
            id = id,
            role = MessageRole.USER,
            content = extracted.text,
            attachments = attachments.takeIf { it.isNotEmpty() },
            timestamp = nowMs,
            tokenCount = TokenEstimator.estimate(extracted.text).takeIf { it > 0 },
            persistedContent = persistedContent,
            submissionId = submissionId,
        )
    }

    /**
     * Builds a synthetic timeline-marker notice for `process_complete` or
     * `async_delegation_complete` `message.start` payloads, keyed by `turn_id` so replays
     * never append a duplicate card.
     */
    fun buildAutomationNotice(
        event: WsEvent.MessageStart,
        nowMs: Long = System.currentTimeMillis(),
    ): ChatMessage? {
        val kind = event.displayKind ?: return null
        if (kind != DisplayKind.PROCESS_COMPLETE && kind != DisplayKind.ASYNC_DELEGATION_COMPLETE) {
            return null
        }
        val id =
            event.turnId?.let { "synthetic-system-turn-$it" }
                ?: "synthetic-system-${event.admissionId ?: nowMs}"
        val content = event.text?.takeIf { it.isNotBlank() } ?: event.displayText.orEmpty()
        return ChatMessage(
            id = id,
            role = MessageRole.USER,
            content = content,
            timestamp = nowMs,
            displayKind = kind,
        )
    }

    /**
     * Binds `persisted_turn.user_row_id` onto the exact matching USER bubble on `message.complete`.
     * Never binds onto a deferred compiled batch (whose single stored row merges multiple sends)
     * and never guesses onto an unrelated user bubble.
     */
    fun bindPersistedUserRowId(
        messages: List<ChatMessage>,
        persistedTurn: PersistedTurn?,
        deferredBatchPrompt: Boolean,
    ): BoundUserRowResult {
        if (deferredBatchPrompt || persistedTurn == null) {
            return BoundUserRowResult(messages, null)
        }
        val userRowId = persistedTurn.userRowId ?: return BoundUserRowResult(messages, null)
        val submissionId = persistedTurn.submissionId ?: return BoundUserRowResult(messages, null)
        val expectedPeerId = "user-$submissionId"
        val index =
            messages.indexOfLast { msg ->
                msg.role == MessageRole.USER &&
                    (msg.submissionId == submissionId || msg.id == submissionId || msg.id == expectedPeerId)
            }
        if (index < 0) return BoundUserRowResult(messages, null)
        val target = messages[index]
        if (target.serverRowId == userRowId) return BoundUserRowResult(messages, null)
        val updated = target.copy(serverRowId = userRowId)
        val next = messages.toMutableList().apply { this[index] = updated }
        return BoundUserRowResult(next, updated)
    }

    /**
     * True when `persisted_turn.user_row_ids` names a server user row not yet present on screen
     * (e.g. a peer mid-turn steer or a legacy gateway peer prompt that omitted `user_text`).
     */
    fun hasMissingPersistedUserRow(
        messages: List<ChatMessage>,
        persistedTurn: PersistedTurn?,
    ): Boolean {
        val rowIds = persistedTurn?.userRowIds.orEmpty()
        if (rowIds.isEmpty()) return false
        val knownRowIds =
            messages
                .asSequence()
                .filter { it.role == MessageRole.USER }
                .mapNotNull { it.serverRowId }
                .toSet()
        return rowIds.any { it !in knownRowIds }
    }

    internal fun extractContent(
        rawText: String,
        wireRefs: List<String>,
    ): ExtractedPeerContent {
        val seenPaths = LinkedHashSet<String>()
        val imagePaths = LinkedHashSet<String>()

        fun addPath(
            rawPath: String,
            explicitImage: Boolean,
        ) {
            val normalized = GatewayFileClient.normalizePath(rawPath) ?: return
            seenPaths.add(normalized)
            if (explicitImage || mediaKindForPath(normalized) == MediaKind.IMAGE) {
                imagePaths.add(normalized)
            }
        }

        val suffix = parsePersistedImageSuffix(rawText)
        val bodyBeforeSuffix = suffix?.bodyWithoutSuffix ?: rawText

        val lines = bodyBeforeSuffix.lines()
        val inFence = computeFencedLineMask(lines)

        // Pass 1: find whole-line absolute MEDIA: directives outside code fences.
        val liftedMediaLines = mutableSetOf<Int>()
        val liftedMediaNormalizedPaths = mutableListOf<String>()
        lines.forEachIndexed { idx, line ->
            if (inFence[idx]) return@forEachIndexed
            val value = MEDIA_LINE_RE.matchEntire(line.trim())?.groupValues?.get(1) ?: return@forEachIndexed
            val unquoted = unquoteReferenceValue(value)
            if (unquoted.isNotEmpty() && ABSOLUTE_MEDIA_PATH_RE.containsMatchIn(unquoted)) {
                liftedMediaLines.add(idx)
                val normalized = GatewayFileClient.normalizePath(unquoted)
                if (normalized != null) {
                    liftedMediaNormalizedPaths.add(normalized.replace('\\', '/'))
                    addPath(normalized, explicitImage = false)
                }
            }
        }

        // Pass 2: strip lifted MEDIA: lines, duplicate relative @file: lines, and whole-line @image:/@file: refs.
        val keptLines = mutableListOf<String>()
        lines.forEachIndexed { idx, line ->
            if (idx in liftedMediaLines) return@forEachIndexed
            if (inFence[idx]) {
                keptLines.add(line)
                return@forEachIndexed
            }
            val trimmed = line.trim()
            val imageMatch = IMAGE_REF_LINE_RE.matchEntire(trimmed)
            if (imageMatch != null) {
                val rawPath = unwrapReferenceValue(imageMatch.groupValues[1])
                val normalized = GatewayFileClient.normalizePath(rawPath)
                if (normalized != null) {
                    addPath(normalized, explicitImage = true)
                    return@forEachIndexed
                }
            }
            val fileMatch = FILE_REF_LINE_RE.matchEntire(trimmed)
            if (fileMatch != null) {
                val rawPath = unwrapReferenceValue(fileMatch.groupValues[1])
                val rel = rawPath.replace('\\', '/').removePrefix("./")
                val namesLifted =
                    rel.isNotEmpty() &&
                        !ABSOLUTE_MEDIA_PATH_RE.containsMatchIn(rel) &&
                        liftedMediaNormalizedPaths.any { it.endsWith("/$rel") }
                if (namesLifted) return@forEachIndexed
                val normalized = GatewayFileClient.normalizePath(rawPath)
                if (normalized != null) {
                    addPath(normalized, explicitImage = false)
                    return@forEachIndexed
                }
            }
            keptLines.add(line)
        }

        suffix?.paths?.forEach { path -> addPath(path, explicitImage = true) }

        for (ref in wireRefs) {
            parseWireAttachmentRef(ref)?.let { (path, isImage) ->
                addPath(path, explicitImage = isImage)
            }
        }

        return ExtractedPeerContent(
            text = keptLines.joinToString("\n").trim(),
            attachmentPaths = seenPaths.toList(),
            imagePaths = imagePaths.toList(),
        )
    }

    private fun parseWireAttachmentRef(ref: String): Pair<String, Boolean>? {
        val trimmed = ref.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        return when {
            lower.startsWith("@image:") -> {
                val path = unwrapReferenceValue(trimmed.substring(7))
                path.takeIf { it.isNotEmpty() }?.let { it to true }
            }

            lower.startsWith("@file:") -> {
                val path = unwrapReferenceValue(trimmed.substring(6))
                path.takeIf { it.isNotEmpty() }?.let { it to false }
            }

            else -> {
                val path = unquoteReferenceValue(trimmed)
                path.takeIf { it.isNotEmpty() }?.let { it to false }
            }
        }
    }

    private fun unquoteReferenceValue(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length >= 2) {
            val first = trimmed.first()
            val last = trimmed.last()
            if ((first == '"' && last == '"') ||
                (first == '\'' && last == '\'') ||
                (first == '`' && last == '`')
            ) {
                return trimmed.substring(1, trimmed.length - 1).trim()
            }
        }
        return trimmed
    }

    private fun unwrapReferenceValue(raw: String): String {
        val trimmed = raw.trim()
        // Strip optional `:start[-end]` range suffix outside quotes (e.g. `@file:"/a b.kt":10-20`).
        val withoutRange = LINE_RANGE_SUFFIX_RE.replace(trimmed, "")
        return unquoteReferenceValue(withoutRange)
    }

    private fun computeFencedLineMask(lines: List<String>): BooleanArray {
        val mask = BooleanArray(lines.size)
        var fenceChar: Char? = null
        var fenceLen = 0
        for (i in lines.indices) {
            val line = lines[i]
            if (fenceChar == null) {
                val open = FENCE_OPEN_RE.matchEntire(line)
                if (open != null) {
                    val run = open.groupValues[1]
                    fenceChar = run[0]
                    fenceLen = run.length
                    mask[i] = true
                }
            } else {
                mask[i] = true
                val trimmedStart = line.dropWhile { it == ' ' }
                val leadingSpaces = line.length - trimmedStart.length
                if (leadingSpaces <= 3 &&
                    trimmedStart.length >= fenceLen &&
                    trimmedStart.takeWhile { it == fenceChar }.length >= fenceLen &&
                    trimmedStart.dropWhile { it == fenceChar }.isBlank()
                ) {
                    fenceChar = null
                    fenceLen = 0
                }
            }
        }
        return mask
    }
}
