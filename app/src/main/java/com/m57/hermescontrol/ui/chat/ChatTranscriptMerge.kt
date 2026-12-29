package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.remote.OkHttpProvider
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val ATTACHED_CONTEXT_MARKER_RE =
    Regex("""(?:^|\n)--- Attached Context ---\s*\n""")

private val CONTEXT_REF_RE =
    Regex(
        """@(file|folder|url|image|tool|terminal):(?:"[^"\n]+"|'[^'\n]+'|`[^`\n]+`|\S+)""",
    )

private val OUT_OF_BAND_START_RE =
    Regex("""\[OUT-OF-BAND USER MESSAGE[^\n\]]*\]\s*""", RegexOption.IGNORE_CASE)
private val OUT_OF_BAND_END_RE =
    Regex("""\s*\[/OUT-OF-BAND USER MESSAGE\]""", RegexOption.IGNORE_CASE)

/**
 * Remove a gateway-generated `[OUT-OF-BAND USER MESSAGE ...]` wrapper from
 * mid-turn steering messages while preserving the user-authored prompt.
 */
internal fun stripGatewaySteerWrapper(content: String): String {
    val trimmed = content.trimStart()
    val startMatch = OUT_OF_BAND_START_RE.find(trimmed) ?: return content
    if (startMatch.range.first != 0) return content
    val afterStart = trimmed.substring(startMatch.range.last + 1)
    val endMatch = OUT_OF_BAND_END_RE.find(afterStart)
    val unwrapped =
        if (endMatch != null) {
            afterStart.substring(0, endMatch.range.first)
        } else {
            afterStart
        }
    return unwrapped.trim()
}

/**
 * Remove a gateway-generated `--- Attached Context ---` suffix while
 * preserving the user-authored portion of the message.
 *
 * The marker itself is plain text a user can legitimately type, so do not
 * treat it as a producer boundary unless the suffix also contains a context
 * reference of the shape emitted by the gateway.
 *
 * Unlike [stripAttachmentRefLines], this intentionally keeps `@file:` /
 * `@image:` references in the visible text. REST-only hydration has no local
 * optimistic bubble proving those references were injected by Mobile, and
 * users may have authored context references themselves.
 */
internal fun stripGatewayAttachedContext(content: String): String {
    val marker = ATTACHED_CONTEXT_MARKER_RE.find(content) ?: return content
    val attachedContext = content.substring(marker.range.last + 1)

    if (!CONTEXT_REF_RE.containsMatchIn(attachedContext)) {
        return content
    }

    return content.substring(0, marker.range.first).trimEnd()
}

/**
 * Canonical comparison key for a tool message's result payload.
 *
 * WS tool messages store the full tool.complete payload
 * (`{"tool_id":..., "name":..., "args":..., "result": {...}}`) while REST
 * transcript rows store just the result object (`{"output":..., "exit_code":...}`).
 * This key normalizes both sides — preferring the `result` field when present,
 * and treating int/float JSON numbers as equal — so the two representations of
 * the SAME tool call can be matched regardless of position or pagination.
 * Returns null for unparseable content (no match possible).
 */
internal fun canonicalToolResultKey(content: String): String? {
    val element =
        try {
            OkHttpProvider.json.parseToJsonElement(content)
        } catch (_: Exception) {
            return null
        }

    fun canon(e: JsonElement): String =
        when (e) {
            is JsonObject -> {
                e.entries.sortedBy { it.key }.joinToString("|") { "${it.key}=${canon(it.value)}" }
            }

            is JsonArray -> {
                e.joinToString(",") { canon(it) }
            }

            is JsonPrimitive -> {
                // Canonicalize ALL numbers through double, collapsing int/float
                // spellings of the same value (0 vs 0.0 → "i0", 0.5 → "d0.5").
                val s = e.content
                val d = s.toDoubleOrNull()
                if (d != null) {
                    if (d == d.toLong().toDouble()) "i${d.toLong()}" else "d$d"
                } else {
                    "s$s"
                }
            }
        }
    return when (element) {
        is JsonObject -> {
            element["result"]?.let { canon(it) } ?: canon(element)
        }

        else -> {
            canon(element)
        }
    }
}

/**
 * True when [a] and [b] are the same logical message (the WS-persisted and
 * REST-persisted copies of one row — they carry different ids, see #771).
 * Tool messages match on their normalized result payload; other roles on
 * exact content, IGNORING leading/trailing whitespace.
 *
 * Issue #842: the app seals the RAW streamed text (which can carry leading
 * blank lines the model emits before its narration), while the backend
 * persists a CLEANED copy (leading whitespace stripped). An exact-content
 * compare made the reload merge treat them as different messages and add
 * the REST copy on top — the commentary duplicated ~10s after the stream
 * ended. Trim closes the drift: the sealed live bubble is covered by the
 * REST row and the duplicate never renders.
 */
internal fun sameLogicalMessage(
    a: ChatMessage,
    b: ChatMessage,
): Boolean = TranscriptComparison().same(a, b)

/** One operation owns this cache; even invalid JSON is parsed at most once per content. */
internal class TranscriptComparison(
    private val canonicalize: (String) -> String? = ::canonicalToolResultKey,
) {
    private val toolKeys = HashMap<String, String?>()
    private val trimmed = HashMap<String, String>()
    private val captions = HashMap<String, String>()

    fun toolKey(content: String): String? {
        if (!toolKeys.containsKey(content)) toolKeys[content] = canonicalize(content)
        return toolKeys[content]
    }

    fun same(
        a: ChatMessage,
        b: ChatMessage,
    ): Boolean {
        if (a.role != b.role) return false
        // #1285: two proven row ids decide identity; a missing one is unproven, so fall through.
        if (a.serverRowId != null && b.serverRowId != null) return a.serverRowId == b.serverRowId
        // A live plugin card has no server row yet. Match the history echo by card identity,
        // not by the model-facing fallback text.
        if (a.pluginCard != null || b.pluginCard != null) {
            val left = a.pluginCard
            val right = b.pluginCard
            return left != null && right != null && left.pluginId == right.pluginId && left.cardId == right.cardId
        }
        val aRestId = a.canonicalRestId
        val bRestId = b.canonicalRestId
        if (aRestId != null && bRestId != null) return aRestId == bRestId
        // #129: completion-bearing replies need confirmed identity, not repeated prose.
        // Older pages deliberately do not acquire a live reply's completion in the mapper.
        if (a.role == MessageRole.ASSISTANT && (a.completionId != null || b.completionId != null)) {
            return a.completionId != null && a.completionId == b.completionId
        }
        if (a.role == MessageRole.ASSISTANT && a.content.isBlank() && b.content.isBlank() &&
            (a.reasoningText.isNotBlank() || b.reasoningText.isNotBlank())
        ) {
            return a.reasoningText.isNotBlank() && a.reasoningText == b.reasoningText
        }
        if (a.role == MessageRole.TOOL) {
            if (a.toolCallId.isNotBlank() && b.toolCallId.isNotBlank()) return a.toolCallId == b.toolCallId
            val key = toolKey(a.content)
            return key != null && key == toolKey(b.content)
        }
        // Rows generated only by Mobile never have a canonical REST counterpart.
        // Do not let coincidentally identical server text claim their identity.
        if (a.role == MessageRole.ASSISTANT &&
            (a.displayKind == DisplayKind.LOCAL_FEEDBACK || b.displayKind == DisplayKind.LOCAL_FEEDBACK)
        ) {
            return false
        }
        if (a.role == MessageRole.USER &&
            (a.displayKind == DisplayKind.CLARIFY_RESPONSE || b.displayKind == DisplayKind.CLARIFY_RESPONSE)
        ) {
            return false
        }
        val ta = trimmed.getOrPut(a.content) { a.content.trim() }
        val tb = trimmed.getOrPut(b.content) { b.content.trim() }
        if (a.role == MessageRole.USER && (ta.startsWith("/") || tb.startsWith("/"))) return false
        if (ta == tb) return true
        if (a.role == MessageRole.ASSISTANT &&
            (a.completionId != null || b.completionId != null) &&
            a.completionId == b.completionId &&
            ta.isNotBlank() && tb.isNotBlank() &&
            ChatVerifierFooter.matchesBase(ta, tb)
        ) {
            return true
        }
        if (a.role == MessageRole.USER &&
            captions.getOrPut(ta) { stripAttachmentRefLines(ta) } ==
            captions.getOrPut(tb) { stripAttachmentRefLines(tb) }
        ) {
            return true
        }
        // #842 / #1335: prefix drift only exists for sealed assistant narration; two REST
        // rows already returned above, so user rows must never collapse by prefix.
        if (a.role != MessageRole.ASSISTANT) return false
        return ta.length >= 40 && tb.length >= 40 && (tb.startsWith(ta) || ta.startsWith(tb))
    }
}

/** Consume each occurrence once, reserving exact IDs before considering content echoes. */
internal fun matchTranscriptMessages(
    incoming: List<ChatMessage>,
    existing: List<ChatMessage>,
    comparison: TranscriptComparison = TranscriptComparison(),
    allowAssistantContentMatches: Boolean = true,
    contentMatchExcludedIds: Set<String> = emptySet(),
    supersededRowIds: Set<Long> = emptySet(),
): List<ChatMessage?> {
    val byId = existing.withIndex().associate { it.value.id to it.index }
    val byRestId =
        existing.withIndex().mapNotNull { (index, message) -> message.canonicalRestId?.let { it to index } }.toMap()
    val byRowId =
        existing
            .withIndex()
            .mapNotNull { (index, message) ->
                message.serverRowId?.let { (message.role to it) to index }
            }.toMap()
    val byUserSubmissionId =
        existing
            .withIndex()
            .mapNotNull { (index, message) ->
                if (message.role == MessageRole.USER) message.submissionId?.let { it to index } else null
            }.toMap()
    val byUserId =
        existing
            .withIndex()
            .mapNotNull { (index, message) ->
                if (message.role == MessageRole.USER) message.id to index else null
            }.toMap()
    val used = BooleanArray(existing.size)
    val matches = arrayOfNulls<ChatMessage>(incoming.size)
    incoming.forEachIndexed { index, message ->
        val submissionMatch =
            if (message.role == MessageRole.USER) {
                message.submissionId?.let { byUserSubmissionId[it] ?: byUserId[it] }
                    ?: byUserSubmissionId[message.id]
            } else {
                null
            }
        (
            byId[message.id]
                ?: message.canonicalRestId?.let { byRestId[it] }
                ?: message.serverRowId?.let { byRowId[message.role to it] }
                ?: submissionMatch
        )?.let { match ->
            if (!used[match]) {
                used[match] = true
                matches[index] = existing[match]
            }
        }
    }
    val byRole = existing.indices.groupBy { existing[it].role }
    val byCall =
        existing.indices
            .filter { existing[it].toolCallId.isNotBlank() }
            .groupBy { existing[it].toolCallId }
    val byResult =
        existing.indices
            .filter { existing[it].role == MessageRole.TOOL }
            .groupBy { comparison.toolKey(existing[it].content) }
    val matchOrder =
        incoming.indices.filter { incoming[it].role != MessageRole.ASSISTANT } +
            incoming.indices.reversed().filter { incoming[it].role == MessageRole.ASSISTANT }
    matchOrder.forEach { index ->
        val message = incoming[index]
        if (matches[index] != null) return@forEach
        val candidates =
            if (message.role == MessageRole.TOOL) {
                val callMatches = byCall[message.toolCallId].orEmpty()
                callMatches + byResult[comparison.toolKey(message.content)].orEmpty()
            } else {
                // Prefix matching scans only candidates with the same role.
                byRole[message.role].orEmpty().let {
                    if (message.role == MessageRole.ASSISTANT) it.asReversed() else it
                }
            }
        val match =
            candidates.firstOrNull { candidate ->
                val other = existing[candidate]
                !used[candidate] &&
                    other.id !in contentMatchExcludedIds &&
                    message.id !in contentMatchExcludedIds &&
                    (
                        allowAssistantContentMatches || message.role != MessageRole.ASSISTANT ||
                            message.completionId != null || other.completionId != null
                    ) &&
                    // Distinct IDs within the same source are separate occurrences, not echoes.
                    ((message.canonicalRestId == null) != (other.canonicalRestId == null)) &&
                    (
                        comparison.same(message, other) ||
                            (
                                allowAssistantContentMatches &&
                                    message.role == MessageRole.ASSISTANT &&
                                    message.content.isNotBlank() && other.content.isNotBlank() &&
                                    message.completionId != null &&
                                    message.completionId == other.completionId &&
                                    ChatVerifierFooter.matchesBase(message.content, other.content)
                            )
                    )
            }
        if (match != null) {
            used[match] = true
            matches[index] = existing[match]
        }
    }
    matchRewrittenUserRows(incoming, existing, comparison, used, matches, supersededRowIds)
    matchReissuedRows(incoming, existing, comparison, used, matches, supersededRowIds)
    return matches.toList()
}

/**
 * #1520: gateway row ids of known rows that the newest server page proves were re-issued.
 * #1831: compaction re-issues assistant and tool rows too, not only USER rows.
 * The newest page holds every displayed row from its oldest timestamp onward, and compaction keeps
 * timestamps. A known row clearly newer than that boundary whose id the page lacks is no longer
 * displayed under that id. Only the newest page qualifies; an older page proves nothing.
 * A [pageIsComplete] page (short of the page limit) holds the whole transcript, so the timestamp
 * boundary is moot: it also covers the session's first sends, which sit at the boundary itself.
 */
internal fun reissuedRowIds(
    page: List<ChatMessage>,
    current: List<ChatMessage>,
    pageIsNewest: Boolean,
    pageIsComplete: Boolean = false,
): Set<Long> {
    if (!pageIsNewest) return emptySet()
    val pageRowIds = page.mapNotNullTo(mutableSetOf()) { it.serverRowId }
    val boundary = page.filter { it.serverRowId != null }.minOfOrNull { it.timestamp } ?: return emptySet()
    return current
        .asSequence()
        .filter { !it.isPermanentlyLocal() }
        .filter { pageIsComplete || it.timestamp - REWRITTEN_ROW_WINDOW_MS > boundary }
        .mapNotNull { it.knownRowId }
        .filterTo(mutableSetOf()) { it !in pageRowIds }
}

/** #1831: the gateway row id. The Room cache does not keep serverRowId, but a canonical REST id ends with it. */
private val ChatMessage.knownRowId: Long?
    get() = serverRowId ?: canonicalRestId?.substringAfterLast('-')?.toLongOrNull()

/** Content-only copy for re-issue matching: a re-issued row shares no id, REST id, or completion with its original. */
private fun ChatMessage.withoutIdentity() = copy(id = "", restId = null, serverRowId = null, completionId = null)

/** Clock skew between phone and gateway plus send latency; a rewritten row keeps its original timestamp. */
private const val REWRITTEN_ROW_WINDOW_MS = 120_000L

/**
 * #1491: compaction re-issues gateway row ids, so a restored local USER row can no longer match its
 * canonical copy by id. Fold the pair only when it is unambiguous: same text, timestamps inside
 * [REWRITTEN_ROW_WINDOW_MS], and exactly one candidate on each side. Repeated prompts stay separate.
 */
private fun matchRewrittenUserRows(
    incoming: List<ChatMessage>,
    existing: List<ChatMessage>,
    comparison: TranscriptComparison,
    used: BooleanArray,
    matches: Array<ChatMessage?>,
    supersededRowIds: Set<Long>,
) {
    fun sameText(
        a: ChatMessage,
        b: ChatMessage,
    ) = a.role == MessageRole.USER && b.role == MessageRole.USER &&
        a.displayKind != DisplayKind.CLARIFY_RESPONSE && b.displayKind != DisplayKind.CLARIFY_RESPONSE &&
        !a.isPermanentlyLocal() && !b.isPermanentlyLocal() && a.content.isNotBlank() &&
        comparison.same(a.withoutIdentity(), b.withoutIdentity()) &&
        kotlin.math.abs(a.timestamp - b.timestamp) <= REWRITTEN_ROW_WINDOW_MS

    // #1520: a delivered (receipt-backed) row is never "restored", but its proven-superseded id qualifies.
    val restored =
        existing.indices.filter {
            !used[it] && existing[it].role == MessageRole.USER &&
                (existing[it].isRestoredUnconfirmed || existing[it].knownRowId in supersededRowIds)
        }
    if (restored.isEmpty()) return
    val open =
        incoming.indices.filter {
            matches[it] == null && incoming[it].role == MessageRole.USER && incoming[it].canonicalRestId != null
        }
    for (candidate in restored) {
        val hits = open.filter { matches[it] == null && sameText(incoming[it], existing[candidate]) }
        val single = hits.singleOrNull() ?: continue
        val rivals = restored.count { !used[it] && sameText(incoming[single], existing[it]) }
        val incomingRivals = open.count { matches[it] == null && sameText(incoming[it], existing[candidate]) }
        if (rivals == 1 && incomingRivals == 1) {
            used[candidate] = true
            matches[single] = existing[candidate]
        }
    }
}

/**
 * #1831: compaction re-issues the ids of every kept row. Both copies carry a gateway id, so the content pass
 * treats them as separate occurrences and the stale assistant and tool rows render a second time. Once the
 * newest page proves a known row's id is gone, pair it with its re-issued copy: same role, same content with
 * identity removed, timestamps inside [REWRITTEN_ROW_WINDOW_MS]. Compaction keeps row order, so both sides are
 * walked in transcript order and repeated segments pair one to one.
 */
private fun matchReissuedRows(
    incoming: List<ChatMessage>,
    existing: List<ChatMessage>,
    comparison: TranscriptComparison,
    used: BooleanArray,
    matches: Array<ChatMessage?>,
    supersededRowIds: Set<Long>,
) {
    if (supersededRowIds.isEmpty()) return
    val stale =
        existing.indices.filter {
            !used[it] && existing[it].role != MessageRole.USER && existing[it].knownRowId in supersededRowIds
        }
    val open =
        incoming.indices.filter {
            matches[it] == null && incoming[it].role != MessageRole.USER && incoming[it].serverRowId != null
        }
    var next = 0
    for (candidate in stale) {
        val old = existing[candidate]
        val hit =
            (next until open.size).firstOrNull { position ->
                val copy = incoming[open[position]]
                copy.role == old.role &&
                    kotlin.math.abs(copy.timestamp - old.timestamp) <= REWRITTEN_ROW_WINDOW_MS &&
                    comparison.same(copy.withoutIdentity(), old.withoutIdentity())
            } ?: continue
        used[candidate] = true
        matches[open[hit]] = old
        next = hit + 1
    }
}

/**
 * #1831: once a sync has stored a re-issued copy, the cache holds both copies, and every further compaction
 * adds one more. The newest copy matches its page row by id, so the stale originals have no open row left to
 * pair with and render as duplicates, even after reopen. Drop a proven-superseded row when the page already
 * shows a copy of it: same role, same content with identity removed, timestamps inside [REWRITTEN_ROW_WINDOW_MS].
 * Several stale generations can share one copy, so this is not one to one. Returns stale id to the copy.
 */
private fun reissuedDuplicates(
    incoming: List<ChatMessage>,
    current: List<ChatMessage>,
    matches: List<ChatMessage?>,
    supersededRowIds: Set<Long>,
): Map<String, ChatMessage> {
    if (supersededRowIds.isEmpty()) return emptyMap()
    val matchedIds = matches.mapNotNullTo(mutableSetOf()) { it?.id }
    val stale =
        current.filter { it.id !in matchedIds && !it.isPermanentlyLocal() && it.knownRowId in supersededRowIds }
    if (stale.isEmpty()) return emptyMap()
    val comparison = TranscriptComparison()
    val shown = incoming.filterIndexed { index, _ -> matches[index] != null }.map { it to it.withoutIdentity() }
    return stale
        .mapNotNull { old ->
            val bare = old.withoutIdentity()
            shown
                .filter { (copy, copyBare) ->
                    copy.role == old.role &&
                        kotlin.math.abs(copy.timestamp - old.timestamp) <= REWRITTEN_ROW_WINDOW_MS &&
                        comparison.same(copyBare, bare)
                }.minByOrNull { (copy, _) -> kotlin.math.abs(copy.timestamp - old.timestamp) }
                ?.let { (copy, _) -> old.id to copy }
        }.toMap()
}

/**
 * Remove backend attachment-injection lines from a user message so the
 * optimistic bubble and the server-enriched REST copy compare equal.
 * Lines the gateway adds on top of the user's caption: `@image:<path>`,
 * `@file:<ref>`, and `[screenshot]` (multipart image placeholder written by
 * run_agent). Blank lines left behind are dropped too.
 */
internal fun stripAttachmentRefLines(content: String): String =
    stripGatewayAttachedContext(stripGatewaySteerWrapper(content))
        .let { parsePersistedImageSuffix(it)?.bodyWithoutSuffix ?: it }
        .lines()
        .map { it.trim() }
        .filterNot { line ->
            line.startsWith("@image:") ||
                line.startsWith("@file:") ||
                line == "[screenshot]"
        }.joinToString("\n")
        .trim()

/**
 * Room accumulates BOTH the WS-persisted copy (UUID id, rich tool payload,
 * tool name) and the REST-persisted copy (`rest-` id, result-only payload,
 * no tool name) of every message. Painting the cache verbatim renders the
 * same call twice. Drop the `rest-` copy whenever a WS copy of the same
 * logical message exists (issue #771).
 */
internal fun dedupeCachedMessages(
    messages: List<ChatMessage>,
    confirmedOnly: Boolean = false,
    contentMatchExcludedIds: Set<String> = emptySet(),
): List<ChatMessage> {
    val unique = messages.dedupeById()
    val rest = unique.filter { RestMessageId.isRest(it.id) }
    val live = unique.filterNot { RestMessageId.isRest(it.id) }
    if (rest.isEmpty() || live.isEmpty()) return unique
    val matches =
        matchTranscriptMessages(rest, live, contentMatchExcludedIds = contentMatchExcludedIds).mapIndexed {
            index,
            match,
            ->
            match?.takeIf {
                !confirmedOnly || rest[index].canonicalRestId == it.canonicalRestId ||
                    (rest[index].completionId != null && rest[index].completionId == it.completionId)
            }
        }
    val echoes =
        rest.indices
            .filter { matches[it] != null }
            .map { rest[it].id }
            .toSet()
    // #859: retain the REST identity when keeping a rich UUID row, including across cache pages.
    val aliases =
        rest.indices
            .mapNotNull { index ->
                matches[index]?.id?.let { it to rest[index] }
            }.toMap()
    return unique.filterNot { it.id in echoes }.map { message ->
        aliases[message.id]?.let { restRow ->
            mergeRestAliasIntoLive(message, restRow)
        } ?: message
    }
}

private fun mergeRestAliasIntoLive(
    message: ChatMessage,
    restRow: ChatMessage,
): ChatMessage {
    // #1459: the caption-only UUID alias must not outlive the REST twin that carries its image.
    val images =
        if (message.role == MessageRole.USER) {
            reconcileUserImages(message.attachments, message.content, restRow.attachments, restRow.content)
        } else {
            null
        }
    val restDisplayKind =
        restRow.displayKind.takeUnless { kind ->
            kind == DisplayKind.HIDDEN &&
                restRow.isHistoricalCache &&
                !message.isHistoricalCache &&
                message.canonicalRestId != null
        }
    return message.copy(
        attachments = images?.attachments ?: message.attachments,
        content = images?.content ?: message.content,
        restId = restRow.canonicalRestId,
        serverRowId = message.serverRowId ?: restRow.serverRowId,
        submissionId = message.submissionId ?: restRow.submissionId,
        reactions = restRow.reactions.ifEmpty { message.reactions },
        replyTo = message.replyTo ?: restRow.replyTo,
        runtimeFooter = restRow.runtimeFooter ?: message.runtimeFooter,
        completionId = message.completionId ?: restRow.completionId,
        // A released REST row lifts a stale "hidden" on its UUID twin; stale cache cannot re-hide it.
        displayKind = message.displayKind.takeUnless { kind -> kind == DisplayKind.HIDDEN } ?: restDisplayKind,
        isRestoredUnconfirmed = false,
    )
}

/** Cache pages enrich confirmed identities without changing keys already on screen (#859). */
internal fun mergeCachedTranscriptPage(
    page: List<ChatMessage>,
    current: List<ChatMessage>,
    contentMatchExcludedIds: Set<String> = emptySet(),
): List<ChatMessage> {
    val currentById = current.associateBy { it.id }
    // Legacy cached UUIDs may lack an alias. Restore a known alias before page-local matching
    // so an older identical REST row cannot claim that UUID again.
    val incoming =
        dedupeCachedMessages(
            page.map { message ->
                currentById[message.id]?.restId?.let { message.copy(restId = it) } ?: message
            },
            contentMatchExcludedIds = contentMatchExcludedIds,
        )
    val matches = matchTranscriptMessages(incoming, current, contentMatchExcludedIds = contentMatchExcludedIds)
    val replacements =
        incoming
            .mapIndexedNotNull { index, message ->
                val match = matches[index] ?: return@mapIndexedNotNull null
                val preservedContent =
                    if (match.role == MessageRole.ASSISTANT &&
                        ChatVerifierFooter.split(match.content) != null &&
                        ChatVerifierFooter.matchesBase(match.content, message.content)
                    ) {
                        match.content
                    } else if (message.role == MessageRole.ASSISTANT &&
                        ChatVerifierFooter.split(message.content) != null &&
                        ChatVerifierFooter.matchesBase(message.content, match.content)
                    ) {
                        message.content
                    } else {
                        null
                    }
                val rich =
                    when {
                        // A late historical snapshot may contribute safe metadata, but it must
                        // never replace a canonical server payload/status already on screen.
                        message.isHistoricalCache && match.canonicalRestId != null -> {
                            match.copy(
                                toolName = match.toolName ?: message.toolName,
                                toolCallId = match.toolCallId.ifBlank { message.toolCallId },
                                attachments = match.attachments ?: message.attachments,
                                finishTimestamp = match.finishTimestamp ?: message.finishTimestamp,
                                tokenCount = match.tokenCount ?: message.tokenCount,
                                tps = match.tps ?: message.tps,
                            )
                        }

                        RestMessageId.isRest(match.id) && !RestMessageId.isRest(message.id) -> {
                            message
                        }

                        else -> {
                            match
                        }
                    }
                // A scoped cache refresh may have resolved a predecessor outside this page.
                // Accept that progression once; an older unresolved snapshot cannot demote it again.
                val placement =
                    if (message.localAnchorOrder != null &&
                        (
                            match.localAnchorOrder == null ||
                                (match.localPredecessorId != null && message.localPredecessorId == null)
                        )
                    ) {
                        message
                    } else {
                        match
                    }
                val userImages =
                    if (rich.role == MessageRole.USER) {
                        reconcileUserImages(
                            rich.attachments,
                            preservedContent ?: rich.content,
                            message.attachments,
                            message.content,
                        )
                    } else {
                        null
                    }
                match.id to
                    rich.copy(
                        id = match.id,
                        attachments = userImages?.attachments ?: rich.attachments,
                        content = userImages?.content ?: preservedContent ?: rich.content,
                        restId = match.canonicalRestId ?: message.canonicalRestId,
                        serverRowId = match.serverRowId ?: message.serverRowId,
                        submissionId = match.submissionId ?: message.submissionId,
                        reactions = message.reactions.ifEmpty { match.reactions },
                        replyTo = message.replyTo ?: match.replyTo,
                        runtimeFooter = match.runtimeFooter ?: message.runtimeFooter,
                        completionId = match.completionId ?: message.completionId,
                        // A late cache snapshot must not re-hide a row the server has already released.
                        displayKind =
                            match.displayKind
                                ?: message.displayKind.takeUnless {
                                    it == DisplayKind.HIDDEN &&
                                        match.canonicalRestId != null &&
                                        !match.isHistoricalCache
                                },
                        localAnchorOrder = placement.localAnchorOrder,
                        localPredecessorId = placement.localPredecessorId,
                        isRestoredUnconfirmed =
                            match.isRestoredUnconfirmed && message.isRestoredUnconfirmed &&
                                match.canonicalRestId == null && message.canonicalRestId == null,
                    )
            }.toMap()
    val resolvedOrders =
        incoming.indices
            .mapNotNull { index ->
                matches[index]?.id?.let { id -> incoming[index].canonicalOrder?.let { id to it } }
            }.toMap()
    return (
        current.map { replacements[it.id] ?: it } +
            incoming.filterIndexed { index, _ -> matches[index] == null }
    ).dedupeById().inTranscriptOrder(incoming + current, resolvedOrders).reconcileReasoningRows()
}

/** Merge one page with the current snapshot without consuming repeated results more than once. */
internal fun mergeTranscriptWithLive(
    restMessages: List<ChatMessage>,
    currentMessages: List<ChatMessage>,
    chronological: Boolean = true,
    preserveLiveIds: Boolean = false,
    contentMatchExcludedIds: Set<String> = emptySet(),
    supersededRowIds: Set<Long> = emptySet(),
): List<ChatMessage> {
    val incoming = restMessages.dedupeById()
    val current = currentMessages.dedupeById()
    val matches =
        matchTranscriptMessages(
            incoming,
            current,
            allowAssistantContentMatches = chronological,
            contentMatchExcludedIds = contentMatchExcludedIds,
            supersededRowIds = supersededRowIds,
        )
    val reissuedDuplicates = reissuedDuplicates(incoming, current, matches, supersededRowIds)
    val consumed = matches.mapNotNull { it?.id }.toSet() + reissuedDuplicates.keys
    val merged =
        incoming.mapIndexed { index, message ->
            val match = matches[index]
            // Keep local user metadata and stable IDs already used by the renderer.
            when {
                match?.role == MessageRole.USER -> {
                    val baseContent =
                        if (match.isHistoricalCache && !message.attachments.isNullOrEmpty()) {
                            message.content
                        } else {
                            match.content
                        }
                    // #1432: cached rows lack attachment metadata, so hydrate from REST. #1459: a confirmed
                    // gateway image set replaces optimistic local file sources that can disappear.
                    val images =
                        reconcileUserImages(match.attachments, baseContent, message.attachments, message.content)
                    match.copy(
                        attachments = images.attachments,
                        content = images.content,
                        restId = (message.canonicalRestId ?: match.canonicalRestId).takeUnless { it == match.id },
                        serverRowId = message.serverRowId ?: match.serverRowId,
                        submissionId = message.submissionId ?: match.submissionId,
                        reactions = message.reactions.ifEmpty { match.reactions },
                        replyTo = message.replyTo ?: match.replyTo,
                        runtimeFooter = message.runtimeFooter ?: match.runtimeFooter,
                        displayKind = message.displayKind ?: match.displayKind,
                        isHistoricalCache = false,
                        isRestoredUnconfirmed = false,
                    )
                }

                preserveLiveIds && match != null && !RestMessageId.isRest(match.id) -> {
                    val mergedContent =
                        if (match.role == MessageRole.ASSISTANT &&
                            ChatVerifierFooter.split(match.content) != null &&
                            ChatVerifierFooter.matchesBase(match.content, message.content)
                        ) {
                            match.content
                        } else {
                            message.content
                        }
                    match.copy(
                        restId = message.canonicalRestId ?: match.canonicalRestId,
                        serverRowId = message.serverRowId ?: match.serverRowId,
                        reactions = message.reactions.ifEmpty { match.reactions },
                        replyTo = message.replyTo ?: match.replyTo,
                        runtimeFooter = message.runtimeFooter ?: match.runtimeFooter,
                        content = mergedContent,
                        timestamp = message.timestamp,
                        isStreaming = message.isStreaming,
                        reasoningText = message.reasoningText.ifBlank { match.reasoningText },
                        attachments = message.attachments ?: match.attachments,
                        toolName = message.toolName ?: match.toolName,
                        toolCallId = message.toolCallId.ifBlank { match.toolCallId },
                        toolStatus = message.toolStatus ?: match.toolStatus,
                        // The server lifts "hidden" once the turn settles; an old copy must not keep it.
                        displayKind =
                            message.displayKind ?: match.displayKind.takeUnless { it == DisplayKind.HIDDEN },
                        tokenCount = message.tokenCount ?: match.tokenCount,
                        completionId = message.completionId ?: match.completionId,
                        isHistoricalCache = false,
                        isRestoredUnconfirmed = false,
                    )
                }

                else -> {
                    val mergedContent =
                        if (message.role == MessageRole.ASSISTANT &&
                            match != null &&
                            ChatVerifierFooter.split(match.content) != null &&
                            ChatVerifierFooter.matchesBase(match.content, message.content)
                        ) {
                            match.content
                        } else {
                            message.content
                        }
                    message.copy(
                        content = mergedContent,
                        completionId = message.completionId ?: match?.completionId,
                        isHistoricalCache = false,
                        isRestoredUnconfirmed = false,
                    )
                }
            }
        }
    val transcript =
        if (chronological) {
            current.filterNot { it.id in consumed } + merged
        } else {
            merged + current.filterNot { it.id in consumed }
        }
    // #129: a mapped completion can confirm a cached REST row while its rich UUID
    // copy is also present. Fold that now-confirmed echo without changing the live key.
    // The page has already consumed its content matches; consuming another would
    // collapse a separate repeated occurrence. Only confirmed identities can fold here.
    // #1831: a dropped stale row hands its position to its copy, so local rows anchored after it stay put.
    val resolvedOrders =
        incoming.indices
            .mapNotNull { index ->
                matches[index]?.id?.let { id -> incoming[index].canonicalOrder?.let { id to it } }
            }.toMap() +
            reissuedDuplicates.mapNotNull { (id, copy) -> copy.canonicalOrder?.let { id to it } }
    return dedupeCachedMessages(
        transcript.inTranscriptOrder(
            previous = current,
            resolvedOrders = resolvedOrders,
            observedSuccessorAnchors = current,
        ),
        confirmedOnly = true,
        contentMatchExcludedIds = contentMatchExcludedIds,
    ).reconcileReasoningRows()
}

/** Keep server order; place local notices and commands after their last preceding confirmed message, not at the transcript tail. */
private fun List<ChatMessage>.inTranscriptOrder(
    previous: List<ChatMessage>,
    resolvedOrders: Map<String, Long>,
    observedSuccessorAnchors: List<ChatMessage>? = null,
): List<ChatMessage> {
    val latestCanonical = mapNotNull { it.canonicalOrder }.maxOrNull() ?: -1L
    // Session-start markers use -1 and must remain before unresolved cached history.
    val beforeCanonical = (mapNotNull { it.canonicalOrder }.filter { it >= 0L }.minOrNull() ?: 0L) - 1L
    val timedCanonical = mapNotNull { m -> m.canonicalOrder?.takeIf { it >= 0L }?.let { m.timestamp to it } }
    var precedingCanonical: Long? = null
    var hasPendingPredecessor = false
    var pendingLocalOrder: Long? = null
    val localAnchors = mutableMapOf<String, Long>()
    val pendingOrderByLocal = mutableMapOf<String, Long>()
    val byId = (previous + this).associateBy { it.id }
    // #1451: an observed live block must stay before its later confirmed USER successor,
    // even when its own REST echoes are absent. Successor anchors derive only from genuinely
    // observed current lists (never cache concatenations) and only from later USER prompts.
    val nextCanonicalOrder = mutableMapOf<String, Long>()
    val anchorSource = observedSuccessorAnchors ?: emptyList()
    var followingUserCanonical: Long? = null
    for (i in anchorSource.indices.reversed()) {
        val message = anchorSource[i]
        val order = resolvedOrders[message.id] ?: message.canonicalOrder
        if (order != null && message.role == MessageRole.USER) {
            followingUserCanonical = order
        } else if (followingUserCanonical != null) {
            nextCanonicalOrder[message.id] = followingUserCanonical
        }
    }
    previous.forEach { previousMessage ->
        val message = byId[previousMessage.id] ?: previousMessage
        val order = resolvedOrders[message.id] ?: message.canonicalOrder
        if (order != null) {
            precedingCanonical = order
            hasPendingPredecessor = false
            pendingLocalOrder = null
        } else if (message.localOrder != null && message.isPermanentlyLocal() &&
            message.localAnchorOrder == null && message.localPredecessorId == null
        ) {
            // Only migrated legacy rows lack durable placement. Room groups them after server rows;
            // seat those by time, never overriding an explicit anchor or pending predecessor.
            localAnchors[message.id] =
                timedCanonical.filter { it.first <= message.timestamp }.maxOfOrNull { it.second } ?: beforeCanonical
        } else if (message.isPermanentlyLocal()) {
            val predecessor = message.localPredecessorId?.let { byId[it] }
            val predecessorOrder = predecessor?.let { resolvedOrders[it.id] ?: it.canonicalOrder }
            localAnchors[message.id] =
                when {
                    predecessorOrder != null -> {
                        predecessorOrder
                    }

                    predecessor != null -> {
                        // An unresolved durable predecessor still bounds this local row when a
                        // later USER was actually observed after the block. Never infer that
                        // boundary from cache order alone.
                        (nextCanonicalOrder[message.id] ?: nextCanonicalOrder[predecessor.id])
                            ?.let { it - 1L } ?: Long.MAX_VALUE
                    }

                    message.localAnchorOrder != null -> {
                        message.localAnchorOrder
                    }

                    hasPendingPredecessor -> {
                        nextCanonicalOrder[message.id]?.let { it - 1L } ?: Long.MAX_VALUE
                    }

                    else -> {
                        precedingCanonical?.takeIf { it >= 0L }
                            ?: if (message.role == MessageRole.USER) {
                                precedingCanonical ?: latestCanonical
                            } else {
                                latestCanonical
                            }
                    }
                }
            if (predecessor != null && predecessorOrder == null) {
                pendingOrderByLocal[message.id] = predecessor.localOrder ?: Long.MAX_VALUE
            } else if (hasPendingPredecessor && message.localAnchorOrder == null && message.localOrder == null) {
                pendingOrderByLocal[message.id] = pendingLocalOrder ?: Long.MAX_VALUE
            }
        } else if (message.isHistoricalCache || message.isRestoredUnconfirmed) {
            // Room groups UUID-only rows after all confirmed rows; that predecessor is
            // not a chronological anchor. Restored legacy rows stay before the server
            // window too, without promoting their uncertain delivery to confirmed history.
            localAnchors[message.id] = beforeCanonical
        } else {
            hasPendingPredecessor = true
            pendingLocalOrder = message.localOrder
            nextCanonicalOrder[message.id]?.let { successor ->
                localAnchors[message.id] = successor - 1L
            }
        }
    }
    val previousIndices = previous.withIndex().associate { it.value.id to it.index }
    return withIndex()
        .sortedWith(
            compareBy<IndexedValue<ChatMessage>> {
                it.value.canonicalOrder ?: localAnchors[it.value.id] ?: Long.MAX_VALUE
            }.thenBy { if (localAnchors[it.value.id]?.let { anchor -> anchor != Long.MAX_VALUE } == true) 1 else 0 }
                .thenBy {
                    if (it.value.isSessionStartMarker() && it.value.localAnchorOrder != null) {
                        Long.MIN_VALUE
                    } else {
                        it.value.localOrder ?: pendingOrderByLocal[it.value.id] ?: Long.MAX_VALUE
                    }
                }.thenBy { previousIndices[it.value.id] ?: it.index },
        ).map { it.value }
}

internal fun ChatMessage.isPermanentlyLocal(): Boolean =
    role == MessageRole.SYSTEM ||
        (role == MessageRole.USER && (content.startsWith("/") || displayKind == DisplayKind.CLARIFY_RESPONSE)) ||
        (role == MessageRole.ASSISTANT && displayKind == DisplayKind.LOCAL_FEEDBACK)

/** Capture visible placement before persistence/RPC suspension, not from Room's grouped cache order. */
internal fun ChatMessage.withLocalTranscriptAnchor(previous: List<ChatMessage>): ChatMessage {
    if (!isPermanentlyLocal() || canonicalRestId != null || isSessionStartMarker()) return this
    val preceding = previous.lastOrNull { it.canonicalOrder != null }
    val pending =
        previous.drop((preceding?.let { previous.indexOf(it) } ?: -1) + 1).lastOrNull {
            !it.isPermanentlyLocal() && !it.isHistoricalCache && !it.isRestoredUnconfirmed
        }
    return copy(localAnchorOrder = preceding?.canonicalOrder ?: -1L, localPredecessorId = pending?.id)
}

internal fun ChatMessage.isSessionStartMarker(): Boolean =
    role == MessageRole.SYSTEM && (content == "Session created" || content == "Session branched")

private val ChatMessage.canonicalOrder: Long?
    get() =
        when {
            isSessionStartMarker() -> if (localAnchorOrder == null) -1L else null
            localOrder != null && restId == null -> null
            else -> canonicalRestId?.substringAfterLast('-')?.toLongOrNull()
        }

/** Retain the canonical trace once, without copying it across a user/system/tool boundary. */
private fun List<ChatMessage>.reconcileReasoningRows(): List<ChatMessage> =
    mapIndexed { index, message ->
        val previous = getOrNull(index - 1)
        if (previous?.role == MessageRole.ASSISTANT && previous.content.isBlank() &&
            previous.canonicalRestId != null && previous.reasoningText.isNotBlank() &&
            message.role == MessageRole.ASSISTANT && message.content.isNotBlank() &&
            message.canonicalRestId != null && message.reasoningText == previous.reasoningText
        ) {
            message.copy(reasoningText = "")
        } else {
            message
        }
    }

/** Merge a REST page without matching it against already-settled transcript rows. */
internal fun mergeIncrementalTranscriptPage(
    restMessages: List<ChatMessage>,
    currentMessages: List<ChatMessage>,
    sessionId: String,
    offset: Int,
): List<ChatMessage> {
    val settledEnd =
        currentMessages.indexOfLast { message ->
            serverMessageIndex(message.canonicalRestId ?: message.id, sessionId)?.let { it < offset } == true
        }
    return (
        currentMessages.take(settledEnd + 1) +
            mergeTranscriptWithLive(restMessages, currentMessages.drop(settledEnd + 1))
    ).dedupeById()
}

internal fun serverMessageIndex(
    id: String,
    sessionId: String,
): Int? = id.removePrefix(RestMessageId.sessionPrefix(sessionId)).takeIf { it != id }?.toIntOrNull()

internal fun List<ChatMessage>.dedupeById(): List<ChatMessage> = associateBy { it.id }.values.toList()
