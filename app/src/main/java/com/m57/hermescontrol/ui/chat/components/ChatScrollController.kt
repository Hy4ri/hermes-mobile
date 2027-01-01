package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

private const val LAYOUT_SETTLE_TIMEOUT_MS = 500L

/**
 * Owns all chat scroll behavior (issue #682):
 *
 * 1. **Bottom-follow intent** ([isFollowingBottom]) is tracked continuously from
 *    [LazyListState] via [snapshotFlow], not decided only when new data arrives.
 * 2. **Precise bottom detection** ([isAtBottom]) checks the last item's bottom
 *    edge against the viewport bottom within a small pixel tolerance, instead of
 *    an item-count threshold.
 * 3. **Streaming follow** — [onTailChanged] keeps following streamed output only
 *    while the reader is pinned at the bottom. An upward scroll pauses follow
 *    immediately (via [isFollowingBottom]) and never forces the reader back down.
 * 4. **Tail updates** — callers funnel every tail change (messages, streaming,
 *    thinking, subagent cards, clarify prompts) through [onTailChanged] with a
 *    stable tail key, so follow + unread tracking react to real content changes.
 * 5. **Unread indicator** — when follow is paused, [pendingCount] accumulates the
 *    number of tail updates; shows on the FAB. Tapping the FAB resumes following
 *    and clears the count.
 * 6. **Paging anchors** — the full-bleed renderer preserves the live lazy row
 *    key and offset when older history is inserted; this controller owns no
 *    fetch-time anchor or animated compensation.
 * 7. **Serialized scroll commands** — every scroll (send, FAB, session switch,
 *    search navigation, auto-follow) is launched from [scope] so animations
 *    don't compete.
 *
 * Construct with [rememberChatScrollController].
 */
class ChatScrollController(
    private val listState: LazyListState,
    internal val scope: CoroutineScope,
) {
    /** True while the reader is pinned at (or within tolerance of) the bottom. */
    var isFollowingBottom by mutableStateOf(true)
        private set

    /**
     * Number of new messages that arrived while follow was paused. Shown on the
     * scroll-to-bottom FAB; cleared when the reader resumes following.
     */
    var pendingCount by mutableStateOf(0)
        private set

    /**
     * When false, streamed and newly arrived content never drags the reader down.
     * Explicit jumps ([jumpToBottom]: session open, send, FAB) still land at the
     * bottom once; the unread count and FAB take over when content outgrows the view.
     */
    var autoFollowEnabled: Boolean = true

    /** One-shot: the next content-bearing tail change scrolls even with [autoFollowEnabled] off. */
    private var forceNextContentScroll: Boolean = false

    private var lastTailKey: Any? = null
    private var lastMessageCount: Int = 0

    /** The sole active scroll command. Replaced by newer tail, search or explicit jumps. */
    private var scrollJob: Job? = null

    private var observeJob: Job? = null

    /** Set when a layout/viewport displacement lands while a scroll job is already active. */
    private var pendingLayoutRepin: Boolean = false

    /** One-shot guard for local expansions (e.g. ToolGroup) that add items without moving the tail. */
    private var skipNextItemCountFollow: Boolean = false

    /**
     * Pixel tolerance for "at bottom" detection. Covers the LazyColumn's
     * bottom contentPadding (8dp ≈ 24px on hdpi) plus a small margin so
     * that soft-keyboard transitions and fractional rendering don't falsely
     * break follow mode.
     */
    var bottomPixelTolerance by mutableStateOf(48)

    /** Replace the previous scroll command; user gestures can cancel the same job. */
    private fun launchScroll(block: suspend CoroutineScope.() -> Unit) {
        scrollJob?.cancel()
        scrollJob = scope.launch(block = block)
    }

    /**
     * Observe arrival at the bottom and non-user layout/viewport displacements
     * while follow is active (#2187): initial transcript layout landing after
     * [onTailChanged] or bottom chrome (such as `ContextUsageChip`) shrinking
     * the viewport must keep the bottom item visible. Departures stay owned by
     * actual user input.
     */
    fun observeUserScrollPosition() {
        observeJob?.cancel()
        observeJob =
            scope.launch {
                var previous = listState.bottomLayoutSnapshot(bottomPixelTolerance)
                snapshotFlow { listState.bottomLayoutSnapshot(bottomPixelTolerance) }
                    .distinctUntilChanged()
                    .collect { snapshot ->
                        if (snapshot.atBottom && !previous.atBottom) {
                            isFollowingBottom = true
                            pendingCount = 0
                            skipNextItemCountFollow = false
                        } else if (shouldPauseAfterContentGrew(previous, snapshot)) {
                            isFollowingBottom = false
                        } else if (shouldRepinAfterLayoutChange(previous, snapshot)) {
                            if (scrollJob?.isActive == true) {
                                pendingLayoutRepin = true
                            } else {
                                launchScroll { scrollToBottomAwaitingLayout(animated = false) }
                            }
                        }
                        previous = snapshot
                    }
            }
    }

    /** Auto-follow off: content grew under a reader who was at the bottom, so stop pinning and surface the FAB. */
    private fun shouldPauseAfterContentGrew(
        previous: BottomLayoutSnapshot,
        snapshot: BottomLayoutSnapshot,
    ): Boolean =
        !autoFollowEnabled &&
            !forceNextContentScroll &&
            isFollowingBottom &&
            previous.atBottom &&
            !snapshot.atBottom &&
            snapshot.viewportHeight >= previous.viewportHeight &&
            snapshot.viewportBottom >= previous.viewportBottom &&
            scrollJob?.isActive != true &&
            !listState.isScrollInProgress

    private fun shouldRepinAfterLayoutChange(
        previous: BottomLayoutSnapshot,
        snapshot: BottomLayoutSnapshot,
    ): Boolean {
        val itemsGrew = snapshot.totalItemsCount > previous.totalItemsCount
        val skipItemsFollow =
            if (itemsGrew) {
                skipNextItemCountFollow.also { skipNextItemCountFollow = false }
            } else {
                false
            }
        val externalScrollInProgress = listState.isScrollInProgress && scrollJob?.isActive != true
        if (!isFollowingBottom || snapshot.atBottom || externalScrollInProgress) return false
        if (snapshot.totalItemsCount <= 0 || snapshot.viewportHeight <= 0) return false
        val viewportShrank =
            previous.viewportHeight <= 0 ||
                snapshot.viewportHeight < previous.viewportHeight ||
                snapshot.viewportBottom < previous.viewportBottom
        val followGrowth = autoFollowEnabled || forceNextContentScroll
        return viewportShrank || (itemsGrew && !skipItemsFollow && followGrowth)
    }

    /** An upward user gesture takes ownership from auto-follow immediately. */
    fun onUserScrollUp() = pauseFollowing()

    /** Suppress auto-repin on the next local item-count growth (e.g. expanding a collapsed tool group). */
    fun skipNextLayoutItemCountFollow() {
        skipNextItemCountFollow = true
    }

    /**
     * Call on every tail-content change (new message, streaming token, thinking
     * toggle, subagent card, clarify prompt). [tailKey] must be a stable value
     * that changes only when the tail content actually changes — pass
     * [tailContentKey] for a ready-made key. [messageCount] is the current total
     * message count, used to derive the unseen-message badge while paused.
     *
     * Follows the tail only when [isFollowingBottom] was true before this
     * change. While paused, increments [pendingCount] by the number of new
     * messages instead.
     */
    fun onTailChanged(
        tailKey: Any?,
        messageCount: Int = 0,
    ) {
        if (tailKey == lastTailKey) {
            lastMessageCount = messageCount
            return
        }
        val newMessages = (messageCount - lastMessageCount).coerceAtLeast(0)
        lastMessageCount = messageCount
        lastTailKey = tailKey
        val forced = forceNextContentScroll && messageCount > 0
        if (forced) forceNextContentScroll = false
        if (isFollowingBottom && (autoFollowEnabled || forced)) {
            skipNextItemCountFollow = false
            // Pin instantly so rapid streamed tokens don't queue competing
            // animations; the reader stays glued to the growing tail.
            // Use layout-aware scrolling to survive the Compose layout race.
            launchScroll { scrollToBottomAwaitingLayout(expectContent = messageCount > 0) }
        } else if (!isFollowingBottom || !listState.isAtBottom(bottomPixelTolerance)) {
            pendingCount += newMessages
        }
    }

    /**
     * Scroll to the true bottom of the list, waiting for Compose to lay out
     * any newly added items first.
     *
     * The race (#2187): `state.messages` changes → `LaunchedEffect` fires
     * `onTailChanged` → `yield()` runs on the main dispatcher before Compose's
     * frame lays out the new rows → `totalItemsCount` is still 0 (or stale) →
     * the new bottom row stays below the viewport.
     */
    private suspend fun scrollToBottomAwaitingLayout(
        animated: Boolean = false,
        expectContent: Boolean = false,
    ) {
        pendingLayoutRepin = false
        // Yield twice: first for recomposition, second for layout.
        yield()
        yield()
        if (expectContent && !listState.layoutInfo.hasMeasuredItems()) {
            withTimeoutOrNull(LAYOUT_SETTLE_TIMEOUT_MS) {
                snapshotFlow { listState.layoutInfo.hasMeasuredItems() }
                    .first { it }
            }
        }
        listState.scrollToBottom(animated = animated)
        // Yield once more if layout changed during the first pass, then align
        // the current last row; newer tails replace this job instead of racing it.
        if (pendingLayoutRepin || !listState.isAtBottom(bottomPixelTolerance)) {
            pendingLayoutRepin = false
            yield()
            listState.scrollToBottom(animated = animated)
        }
    }

    /** Force-follow to the bottom (session switch / explicit send). Clears unread. */
    fun jumpToBottom(animated: Boolean = false) {
        pendingCount = 0
        isFollowingBottom = true
        forceNextContentScroll = !autoFollowEnabled
        skipNextItemCountFollow = false
        launchScroll { scrollToBottomAwaitingLayout(animated = animated) }
    }

    /** An explicit history gesture must not be undone by a short list's bottom-follow. */
    fun pauseFollowing() {
        isFollowingBottom = false
        forceNextContentScroll = false
        pendingLayoutRepin = false
        skipNextItemCountFollow = false
        scrollJob?.cancel()
    }

    /** Historical timeline navigation shares the scroll command with follow and search. */
    fun jumpToHistoryStart() {
        pauseFollowing()
        launchScroll { listState.scrollToItem(0) }
    }

    /** FAB tap: resume following + clear unread. */
    fun resumeFollowing() = jumpToBottom(animated = true)

    /** Jump smoothly to a specific lazy-list item index (e.g. from Artifacts sheet). */
    fun scrollToMessage(index: Int) {
        pauseFollowing()
        launchScroll { listState.animateScrollToItem(index) }
    }

    /** True when the FAB should be visible (not following bottom + content exists). */
    fun showFab(contentPresent: Boolean): Boolean = !isFollowingBottom && contentPresent

    /**
     * Navigate to a search match (serialized through [scope]).
     *
     * [index] is the LAZY-COLUMN item index (see [messageIdToLazyIndex] —
     * message indices ≠ lazy indices once reasoning/tool items exist).
     * Top-aligns the item, then repositions it so the matched WORD lands
     * comfortably in view (~1/3 down the viewport): the word's position is
     * estimated as textOffset / contentLength × measured item height. Mirrors
     * the verified scrollToBottom pattern (top-align → measure → adjust).
     *
     * @param contentOffset character offset of the word in the message text.
     * @param contentLength total length of the message text.
     */
    fun scrollToSearchMatch(
        index: Int,
        contentOffset: Int,
        contentLength: Int,
    ) {
        pauseFollowing()
        launchScroll {
            listState.animateScrollToItem(index)
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return@launchScroll
            val viewportHeight = info.viewportEndOffset - info.viewportStartOffset
            val fraction = if (contentLength > 0) contentOffset.toFloat() / contentLength else 0f
            val targetTop = (viewportHeight / 3) - (item.size * fraction).toInt()
            val delta = item.offset - targetTop
            if (delta != 0) {
                listState.animateScrollBy(delta.toFloat())
            }
        }
    }
}

/**
 * Stable tail-key covering messages, streaming state, typing, subagent cards,
 * and clarification prompts — anything that can change the list tail.
 */
fun tailContentKey(
    messages: List<*>,
    streamingMessage: Any?,
    isThinking: Boolean,
    subagentIndicators: List<*>,
    clarifyRequest: Any?,
): Any =
    listOf(
        messages.lastOrNull(),
        streamingMessage?.hashCode() ?: 0,
        isThinking,
        subagentIndicators.size,
        clarifyRequest?.hashCode() ?: 0,
    )

private data class BottomLayoutSnapshot(
    val totalItemsCount: Int,
    val viewportHeight: Int,
    val viewportBottom: Int,
    val atBottom: Boolean,
)

private fun LazyListLayoutInfo.viewportHeight(): Int = viewportEndOffset - viewportStartOffset

private fun LazyListLayoutInfo.hasMeasuredItems(): Boolean = totalItemsCount > 0 && viewportHeight() > 0

private fun LazyListLayoutInfo.isAtBottom(tolerance: Int): Boolean {
    val visibleItems = visibleItemsInfo
    if (visibleItems.isEmpty()) return totalItemsCount == 0
    val lastItem = visibleItems.last()
    if (lastItem.index < totalItemsCount - 1) return false
    val lastBottom = lastItem.offset + lastItem.size
    val viewportBottom = viewportEndOffset - afterContentPadding
    return lastBottom <= viewportBottom + tolerance
}

private fun LazyListState.bottomLayoutSnapshot(tolerance: Int): BottomLayoutSnapshot {
    val info = layoutInfo
    return BottomLayoutSnapshot(
        totalItemsCount = info.totalItemsCount,
        viewportHeight = info.viewportHeight(),
        viewportBottom = info.viewportEndOffset - info.afterContentPadding,
        atBottom = info.isAtBottom(tolerance),
    )
}

/**
 * Continuous bottom-follow tracker derived from [LazyListState]: true when the
 * last item's bottom edge is at (or within [tolerance] px of) the viewport
 * bottom. Replaces the old item-count `isAtBottom(threshold)` heuristic.
 */
fun LazyListState.isAtBottom(tolerance: Int = 8): Boolean = layoutInfo.isAtBottom(tolerance)

/**
 * Scroll so the bottom edge of the last item is aligned to the viewport bottom.
 * Top-aligns first (instant or animated), then scrolls the exact remaining gap
 * so a taller-than-viewport last item's bottom stays visible. Uses the remaining
 * delta (not `Int.MAX_VALUE`) to avoid integer-overflow wrap in the internal
 * scroll-position clamp.
 */
suspend fun LazyListState.scrollToBottom(animated: Boolean) {
    val layoutInfo = this.layoutInfo
    if (layoutInfo.totalItemsCount == 0) return
    val lastIndex = layoutInfo.totalItemsCount - 1
    if (animated) {
        animateScrollToItem(lastIndex)
    } else {
        scrollToItem(lastIndex)
    }
    val info = this.layoutInfo
    val lastItem = info.visibleItemsInfo.lastOrNull { it.index == lastIndex } ?: return
    val remaining =
        (lastItem.offset + lastItem.size + info.afterContentPadding) - info.viewportEndOffset
    if (remaining > 0) {
        if (animated) {
            animateScrollBy(remaining.toFloat())
        } else {
            scroll { scrollBy(remaining.toFloat()) }
        }
    }
}

@Composable
fun rememberChatScrollController(
    listState: LazyListState,
    scope: CoroutineScope,
): ChatScrollController = remember(listState, scope) { ChatScrollController(listState, scope) }
