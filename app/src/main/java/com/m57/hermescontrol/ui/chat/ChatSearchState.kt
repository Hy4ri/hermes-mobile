package com.m57.hermescontrol.ui.chat

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Snapshot-backed holder for in-chat search state, owned by
 * [ChatSearchDelegate] and read directly by composables.
 *
 * Being a STABLE instance with mutable [androidx.compose.runtime.State]
 * fields — the LazyListState pattern — means search updates never change
 * the instance itself, so composables that take it as a parameter (the
 * full-bleed chat list) are SKIPPED on search changes; only the scopes
 * that actually read a field (visible item lambdas, the scroll effect)
 * recompose. That was the last big cost: search state used to live inside
 * [ChatUiState], so every debounced scan re-executed the entire list body
 * (turns loop + item registrations) on the main thread.
 */
@Stable
class ChatSearchState {
    internal var landing by mutableStateOf<SearchLanding?>(null)
    var isActive by mutableStateOf(false)
        internal set

    var query by mutableStateOf("")
        internal set

    /** Stored matches (capped at [ChatSearchController.MAX_SEARCH_MATCHES]). */
    var matchIndices by mutableStateOf(emptyList<Int>())
        internal set

    /** Parallel to [matchIndices]: character offset of each occurrence. */
    var matchOffsets by mutableStateOf(emptyList<Int>())
        internal set

    /** Parallel to [matchIndices]: rendered surface for each occurrence. */
    var matchTargets by mutableStateOf(emptyList<SearchTarget>())
        internal set

    var currentIndex by mutableStateOf(-1)
        internal set

    /** Exact total before the cap; [matchCapped] renders the counter as `N+`. */
    var matchTotal by mutableStateOf(0)
        internal set

    var matchCapped by mutableStateOf(false)
        internal set

    /**
     * Ids of messages containing at least one match. Bubbles outside this
     * set skip their highlight scan entirely.
     */
    var matchedIds by mutableStateOf(emptySet<String>())
        internal set

    /** Id of the message holding the CURRENT match (O(1) highlight lookup). */
    var currentMatchId by mutableStateOf<String?>(null)
        internal set
}

internal class SearchLanding(
    val messageId: String,
    val part: Int,
    val block: Int,
    val range: IntRange,
) {
    var positioned = false
}

internal fun searchLanding(
    message: ChatMessage,
    match: SearchMatch,
    query: String,
): SearchLanding? {
    if (match.target != SearchTarget.CONTENT || message.role != MessageRole.ASSISTANT) return null
    var start = 0
    replyParts(message.content).forEachIndexed { partIndex, part ->
        when (part) {
            is ReplyPart.Prose -> {
                start += part.text.length + 1
            }

            is ReplyPart.Panel -> {
                start += part.card.title.length + 1
                part.card.blocks.forEachIndexed { index, block ->
                    val end = start + block.words().joinToString("\n").length
                    if (match.contentOffset in start until end) {
                        val offset = match.contentOffset - start
                        return SearchLanding(message.id, partIndex, index, offset until offset + query.length)
                    }
                    start = end + 1
                }
            }
        }
    }
    return null
}
