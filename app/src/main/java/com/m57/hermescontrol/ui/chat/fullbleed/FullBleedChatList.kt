package com.m57.hermescontrol.ui.chat.fullbleed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.DelegationOutcome
import com.m57.hermescontrol.theme.LocalChatFontScale
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.ChatSearchState
import com.m57.hermescontrol.ui.chat.ImageViewerModel
import com.m57.hermescontrol.ui.chat.PendingSendState
import com.m57.hermescontrol.ui.chat.PluginCardBubble
import com.m57.hermescontrol.ui.chat.SearchTarget
import com.m57.hermescontrol.ui.chat.ToolCallDivider
import com.m57.hermescontrol.ui.chat.UserBubble
import com.m57.hermescontrol.ui.chat.artifacts.SessionArtifactExtractor
import com.m57.hermescontrol.ui.chat.artifacts.TurnToolImage
import com.m57.hermescontrol.ui.chat.components.ChatHistoryPrefetch
import com.m57.hermescontrol.ui.chat.components.ChatScrollController
import com.m57.hermescontrol.ui.chat.components.ClarifyBubble
import com.m57.hermescontrol.ui.chat.components.GifImageThumbnail
import com.m57.hermescontrol.ui.chat.components.MessageReactionChips
import com.m57.hermescontrol.ui.chat.components.ReasoningCard
import com.m57.hermescontrol.ui.chat.components.VaultCodeCard
import com.m57.hermescontrol.ui.chat.components.VaultSaveLoginCard
import com.m57.hermescontrol.ui.chat.components.VaultUnlockCard
import com.m57.hermescontrol.ui.chat.markdown.MarkdownMediaResolver
import com.m57.hermescontrol.ui.chat.orb.welcome.WelcomeOrb
import com.m57.hermescontrol.ui.chat.toolCallMilestones
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator

private object FullBleedContentType {
    const val USER: String = "user"
    const val REASONING: String = "reasoning"
    const val PROSE: String = "prose"
    const val TOOL: String = "tool"
    const val SYSTEM_EVENT: String = "system_event"
}

/** Only show the placeholder when there are no messages or renderable live tail items. */
internal fun shouldShowChatEmptyState(
    transcript: TranscriptUiState,
    hasReplyError: Boolean,
): Boolean =
    transcript.messages.none { !it.isHiddenSessionCreatedMarker() } &&
        transcript.streamingState.streamingMessage == null &&
        !transcript.isLoading &&
        !transcript.isAgentTyping &&
        !hasReplyError &&
        transcript.clarifyRequest == null &&
        transcript.vaultUnlockPrompt == null &&
        transcript.vaultSaveLoginPrompt == null &&
        transcript.vaultCodePrompt == null &&
        !transcript.isCompressing &&
        transcript.compressionStatus == null

/**
 * The chat message list for FULL-BLEED style (issue #866) — the single chat
 * surface since the bubble renderer was removed. User messages keep their
 * bubble (the universal anchor), agent turns render full-bleed, and tool rows
 * / system events render as distinct compact cards.
 * Spacing contract:
 * - intra-turn: entries separated by 6.dp (Column padding on agent turn items)
 * - inter-turn: 12.dp bottom padding after each turn's last item
 *
 * COMPOSE GOTCHA (verified): LazyColumn `item {}` content lambdas execute
 * LAZILY at item-composition time, not during this DSL-building loop. Loop
 * locals that are read inside item lambdas must be captured as immutable
 * vals FIRST (eagerly), or every item sees the loop's final value and
 * per-entry state can be rendered against the wrong message.
 */
@Composable
fun FullBleedChatList(
    transcript: TranscriptUiState,
    actions: TranscriptActions,
    searchState: ChatSearchState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    scrollController: ChatScrollController,
    replyErrorContent: (@Composable () -> Unit)? = null,
    /** Live chat text scale (pinch-to-zoom overrides the persisted value). */
    chatFontScale: Float = LocalChatFontScale.current,
    jumpToMessageRequest: JumpToMessageRequest? = null,
    onJumpToMessageHandled: () -> Unit = {},
) {
    val messages = transcript.messages
    val streamingState = transcript.streamingState
    val isAgentTyping = transcript.isAgentTyping
    val typingEffectEnabled = transcript.typingEffectEnabled
    val typingEffectDelayMs = transcript.typingEffectDelayMs
    val messageStatsEnabled = transcript.messageStatsEnabled
    val showUserMessageTokens = transcript.showUserMessageTokens
    val showAssistantMessageTokens = transcript.showAssistantMessageTokens
    val showTokensPerSecond = transcript.showTokensPerSecond
    val maxToolCallsPerTurn = transcript.maxToolCallsPerTurn
    val isLoading = transcript.isLoading
    val isLoadingOlder = transcript.isLoadingOlder
    val hasOlderMessages = transcript.hasOlderMessages
    val pagingSessionId = transcript.pagingSessionId
    val clarifyRequest = transcript.clarifyRequest
    val vaultUnlockPrompt = transcript.vaultUnlockPrompt
    val vaultSaveLoginPrompt = transcript.vaultSaveLoginPrompt
    val vaultCodePrompt = transcript.vaultCodePrompt
    val savingAttachmentPath = transcript.savingAttachmentPath
    val openingAttachmentPath = transcript.openingAttachmentPath
    val isCompressing = transcript.isCompressing
    val compressionStatus = transcript.compressionStatus
    val speakingMessageId = transcript.speakingMessageId
    val empty = shouldShowChatEmptyState(transcript, hasReplyError = replyErrorContent != null)
    if (transcript.welcomeOrbEnabled) {
        WelcomeOrb(transcript, empty, hasReplyError = replyErrorContent != null)
    }
    if (empty) {
        if (transcript.welcomeOrbEnabled) return
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            EmptyState(
                title = stringResource(R.string.chat_empty_title),
                subtitle = stringResource(R.string.chat_empty_subtitle),
            )
        }
    } else {
        // Keep only the incoming older prefix out of layout during a drag/fling.
        // The input remains authoritative: overlap updates, new messages and streaming
        // stay live, and a session change resets the boundary immediately.
        val previousFirstId = remember(listState, pagingSessionId) { mutableStateOf(messages.firstOrNull()?.id) }
        val firstRenderedId = previousFirstId.value
        val olderPrefixSize =
            remember(messages, firstRenderedId) {
                if (firstRenderedId != null && firstRenderedId != messages.firstOrNull()?.id) {
                    messages.indexOfFirst { it.id == firstRenderedId }.coerceAtLeast(0)
                } else {
                    0
                }
            }
        val hiddenPrefixSize = if (olderPrefixSize > 0 && listState.isScrollInProgress) olderPrefixSize else 0
        val renderedMessages =
            remember(messages, hiddenPrefixSize) {
                if (hiddenPrefixSize > 0) messages.subList(hiddenPrefixSize, messages.size) else messages
            }
        val toolMilestones = remember(renderedMessages) { toolCallMilestones(renderedMessages) }
        val groupConsecutiveTools = transcript.groupConsecutiveTools
        val settledTurns =
            remember(renderedMessages, groupConsecutiveTools) {
                groupIntoTurns(renderedMessages, groupConsecutiveTools)
            }
        val settledIds = remember(renderedMessages) { renderedMessages.mapTo(HashSet()) { it.id } }
        val turns =
            remember(settledTurns, streamingState.streamingMessage) {
                appendStreamingTurn(settledTurns, settledIds, streamingState.streamingMessage)
            }
        val expandedToolMembers = remember(listState, pagingSessionId) { mutableStateOf(emptySet<String>()) }
        val currentToolMemberIds = remember(turns) { toolMemberIds(turns) }
        val activeExpandedToolMembers = expandedToolMembers.value intersect currentToolMemberIds
        val searchExpandedToolMembers =
            if (searchState.isActive) {
                setOfNotNull(searchState.currentMatchId)
            } else {
                emptySet()
            }
        val expandedToolGroupIds =
            remember(turns, activeExpandedToolMembers, searchExpandedToolMembers) {
                expandedToolGroups(
                    turns,
                    activeExpandedToolMembers + searchExpandedToolMembers,
                )
            }
        val unrenderedToolImagesByMessageId =
            remember(turns) {
                buildMap<String, List<TurnToolImage>> {
                    turns.filterIsInstance<ChatTurn.Agent>().forEach { agentTurn ->
                        val turnTools =
                            agentTurn.entries.flatMap { entry ->
                                when (entry) {
                                    is AgentEntry.ToolRow -> listOf(entry.message)
                                    is AgentEntry.ToolGroup -> entry.entries.map { it.message }
                                    else -> emptyList()
                                }
                            }
                        if (turnTools.isEmpty()) return@forEach
                        val turnProses =
                            agentTurn.entries
                                .filterIsInstance<AgentEntry.Prose>()
                                .map { it.message }
                        val unrendered =
                            SessionArtifactExtractor.extractUnrenderedTurnToolImages(
                                toolMessages = turnTools,
                                proseMessages = turnProses,
                            )
                        unrendered.groupBy { it.sourceMessageId }.forEach { (msgId, imgs) ->
                            put(msgId, imgs)
                        }
                    }
                }
            }
        val previousGroupMembers = remember(listState, pagingSessionId) { mutableStateOf(emptyMap<String, String>()) }
        val agentStatus = deriveAgentStatus(isAgentTyping, streamingState, renderedMessages, transcript.activityOrb)
        // A single ordered definition supplies both emitted tail rows and anchor keys.
        val tailItems =
            buildMap<String, @Composable () -> Unit> {
                replyErrorContent?.let { put("reply_error", it) }
                if (isCompressing || compressionStatus != null) {
                    put("compression_status") {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = compressionStatus ?: stringResource(R.string.chat_compressing_context),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                agentStatus?.let { status ->
                    put("agent_status") {
                        AgentStatusIndicator(
                            status = status,
                            orbListState = if (transcript.activityOrb) listState else null,
                        )
                    }
                }

                // Clarify bubble — rendered at the very bottom
                if (clarifyRequest != null) {
                    put("clarify_bubble") {
                        ClarifyBubble(
                            clarifyRequest = clarifyRequest,
                            onRespondSingle = actions.onRespondClarify,
                            onRespondBatch = actions.onRespondClarifyBatch,
                            onDismiss = actions.onDismissClarify,
                            onShowMessage = actions.onShowMessage,
                            onUserActivity = actions.onClarifyActivity,
                        )
                    }
                }

                if (vaultUnlockPrompt != null) {
                    put("vault_unlock_card") {
                        VaultUnlockCard(
                            prompt = vaultUnlockPrompt,
                            onConfirm = actions.onRespondVaultUnlock,
                            onDismiss = actions.onDismissVaultUnlock,
                        )
                    }
                }

                if (vaultSaveLoginPrompt != null) {
                    put("vault_save_login_card") {
                        VaultSaveLoginCard(
                            prompt = vaultSaveLoginPrompt,
                            onConfirm = actions.onRespondVaultSaveLogin,
                            onDismiss = actions.onDismissVaultSaveLogin,
                        )
                    }
                }

                if (vaultCodePrompt != null) {
                    put("vault_code_card") {
                        VaultCodeCard(
                            prompt = vaultCodePrompt,
                            onConfirm = actions.onRespondVaultCode,
                            onDismiss = actions.onDismissVaultCode,
                        )
                    }
                }
            }
        // custom23 prepend regression: a 150-row page can move the anchor beyond
        // Compose's nearest-key lookup window. Capture the LIVE layout at insertion,
        // not when fetching starts, and request its new index before the next measure.
        // A staged prefix only reaches here at idle, so this cannot stop its drag/fling.
        SideEffect {
            val oldFirstId = previousFirstId.value
            val firstId = renderedMessages.firstOrNull()?.id
            if (oldFirstId != null && oldFirstId != firstId && renderedMessages.any { it.id == oldFirstId }) {
                val firstVisibleIndex = listState.firstVisibleItemIndex
                val anchor = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == firstVisibleIndex }
                if (anchor != null) {
                    val keys = fullBleedItemKeys(turns, expandedToolGroupIds) + tailItems.keys
                    val anchorMember =
                        previousGroupMembers.value[anchor.key] ?: anchor.key.toString().removePrefix("tool-")
                    val group = toolGroupForMessage(turns, anchorMember)
                    val anchorKey = if (anchor.key in keys) anchor.key else group?.key
                    val newIndex = keys.indexOf(anchorKey)
                    if (newIndex >= 0 && (newIndex != anchor.index || anchorKey != anchor.key)) {
                        listState.requestScrollToItem(newIndex, listState.firstVisibleItemScrollOffset)
                    }
                }
            }
            previousFirstId.value = firstId
            previousGroupMembers.value =
                turns
                    .filterIsInstance<ChatTurn.Agent>()
                    .flatMap { it.entries.filterIsInstance<AgentEntry.ToolGroup>() }
                    .associate { it.key to it.id }
        }
        val prefetch = remember(pagingSessionId) { ChatHistoryPrefetch() }
        val canLoad = rememberUpdatedState(hasOlderMessages && !isLoadingOlder && !isLoading)
        val loadOlder = rememberUpdatedState(actions.onLoadOlder)
        val prefetchConnection =
            remember(listState, prefetch, scrollController) {
                object : NestedScrollConnection {
                    override fun onPreScroll(
                        available: Offset,
                        source: NestedScrollSource,
                    ): Offset {
                        if (source == NestedScrollSource.UserInput && available.y > 0f) {
                            scrollController.onUserScrollUp()
                        }
                        if (prefetch.onScroll(
                                firstVisibleIndex = listState.firstVisibleItemIndex,
                                deltaY = available.y,
                                userInput = source == NestedScrollSource.UserInput,
                                canLoad = canLoad.value,
                            )
                        ) {
                            scrollController.pauseFollowing()
                            loadOlder.value()
                        }
                        return Offset.Zero
                    }
                }
            }
        LaunchedEffect(listState, prefetch) {
            snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
                if (!scrolling) prefetch.endGesture()
            }
        }

        ChatSearchScrollEffect(
            searchState = searchState,
            messages = messages,
            renderedFirstId = renderedMessages.firstOrNull()?.id,
            turns = turns,
            expandedToolGroupIds = expandedToolGroupIds,
            listState = listState,
            scrollController = scrollController,
        )

        LaunchedEffect(jumpToMessageRequest, turns, expandedToolGroupIds) {
            val req = jumpToMessageRequest ?: return@LaunchedEffect
            val lazyIndex = anyMessageIdToLazyIndex(turns, req.messageId, expandedToolGroupIds)
            if (lazyIndex != null) {
                scrollController.scrollToMessage(lazyIndex)
            }
            onJumpToMessageHandled()
        }

        val currentDensity = LocalDensity.current
        val chatDensity =
            remember(currentDensity, chatFontScale) {
                Density(
                    density = currentDensity.density,
                    fontScale = currentDensity.fontScale * chatFontScale,
                )
            }

        CompositionLocalProvider(LocalDensity provides chatDensity) {
            Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().nestedScroll(prefetchConnection),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    turns.forEach { turn ->
                        when (turn) {
                            is ChatTurn.User -> {
                                // Eager captures: item lambda reads these at
                                // composition time (lazy), so capture now.
                                val userMessage = turn.message
                                item(
                                    key = "user-${userMessage.id}",
                                    contentType = FullBleedContentType.USER,
                                ) {
                                    Column(modifier = Modifier.padding(bottom = 12.dp)) {
                                        renderUserBubble(
                                            message = userMessage,
                                            searchQuery = if (searchState.isActive) searchState.query else "",
                                            isCurrentMatch =
                                                searchState.currentMatchId != null &&
                                                    searchState.currentMatchId == userMessage.id,
                                            onOpenAttachment = actions.onOpenAttachment,
                                            onSaveAttachment = actions.onSaveAttachment,
                                            savingAttachmentPath = savingAttachmentPath,
                                            openingAttachmentPath = openingAttachmentPath,
                                            onImageClick = actions.onImageClick,
                                            messageStatsEnabled = messageStatsEnabled,
                                            showUserMessageTokens = showUserMessageTokens,
                                            pendingSendState = transcript.pendingSendStates[userMessage.id],
                                            onReply =
                                                actions.onReplyToMessage?.let { cb ->
                                                    { cb(userMessage) }
                                                },
                                        )
                                        if (userMessage.reactions.isNotEmpty()) {
                                            MessageReactionChips(
                                                reactions = userMessage.reactions,
                                                modifier =
                                                    Modifier
                                                        .align(Alignment.End)
                                                        .padding(horizontal = 12.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            is ChatTurn.Agent -> {
                                // Reasoning hoist: the turn's reasoning renders at the
                                // TOP of the turn — above tool rows — so thinking
                                // leads, then the tool work, then the answer. The
                                // matching prose entry renders without its own card.
                                val turnReasoning =
                                    turn.entries
                                        .filterIsInstance<AgentEntry.Prose>()
                                        .firstOrNull { it.message.reasoningText.isNotBlank() }
                                if (turnReasoning != null) {
                                    val reasoning = turnReasoning.message
                                    val isReasoningLive =
                                        reasoning.isStreaming &&
                                            (streamingState.isReasoning || reasoning.content.isBlank())
                                    item(
                                        key = "reasoning-${reasoning.id}",
                                        contentType = FullBleedContentType.REASONING,
                                    ) {
                                        // 16dp list margin: ReasoningCard adds the same 8dp
                                        // inset as ToolBubble, so both start at 24dp.
                                        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)) {
                                            ReasoningCard(
                                                reasoningText = reasoning.reasoningText,
                                                isStreaming = isReasoningLive,
                                                searchQuery =
                                                    if (reasoning.id in
                                                        searchState.matchedIds
                                                    ) {
                                                        searchState.query
                                                    } else {
                                                        ""
                                                    },
                                                isCurrentMatch =
                                                    searchState.currentMatchId == reasoning.id &&
                                                        searchState.matchTargets.getOrNull(searchState.currentIndex) ==
                                                        SearchTarget.REASONING,
                                                searchOffset =
                                                    searchState.matchOffsets.getOrElse(
                                                        searchState.currentIndex,
                                                    ) { 0 },
                                            )
                                        }
                                    }
                                }
                                turn.entries.forEach { entry ->
                                    when (entry) {
                                        is AgentEntry.Prose -> {
                                            val proseMessage = entry.message
                                            val hoistedReasoning =
                                                turnReasoning != null &&
                                                    proseMessage.id == turnReasoning.message.id
                                            val isProseReasoningLive =
                                                proseMessage.isStreaming &&
                                                    (streamingState.isReasoning || proseMessage.content.isBlank())
                                            if (!proseMessage.hasVisibleAgentContent() && !hoistedReasoning &&
                                                proseMessage.reasoningText.isNotBlank()
                                            ) {
                                                item(
                                                    key = "reasoning-${proseMessage.id}",
                                                    contentType = FullBleedContentType.REASONING,
                                                ) {
                                                    Column(
                                                        modifier =
                                                            Modifier.padding(
                                                                start = 16.dp,
                                                                end = 16.dp,
                                                                bottom = 6.dp,
                                                            ),
                                                    ) {
                                                        ReasoningCard(
                                                            reasoningText = proseMessage.reasoningText,
                                                            isStreaming = isProseReasoningLive,
                                                            searchQuery =
                                                                if (proseMessage.id in searchState.matchedIds) {
                                                                    searchState.query
                                                                } else {
                                                                    ""
                                                                },
                                                            isCurrentMatch =
                                                                searchState.currentMatchId == proseMessage.id &&
                                                                    searchState.matchTargets.getOrNull(
                                                                        searchState.currentIndex,
                                                                    ) ==
                                                                    SearchTarget.REASONING,
                                                            searchOffset =
                                                                searchState.matchOffsets.getOrElse(
                                                                    searchState.currentIndex,
                                                                ) { 0 },
                                                        )
                                                    }
                                                }
                                            }
                                            if (proseMessage.hasVisibleAgentContent()) {
                                                item(
                                                    key = "prose-${proseMessage.id}",
                                                    contentType = FullBleedContentType.PROSE,
                                                ) {
                                                    Column(modifier = Modifier.padding(bottom = 12.dp)) {
                                                        if (proseMessage.isStreaming && typingEffectEnabled) {
                                                            StreamingFullBleedWithTypingEffect(
                                                                streaming = proseMessage,
                                                                typingDelayMs = typingEffectDelayMs,
                                                                showReasoning = !hoistedReasoning,
                                                            )
                                                        } else {
                                                            val isSpeakingThis =
                                                                speakingMessageId != null &&
                                                                    speakingMessageId == proseMessage.id
                                                            val toggleSpeakAction =
                                                                { actions.onToggleSpeak(proseMessage) }
                                                            FullBleedAgentMessage(
                                                                message = proseMessage,
                                                                // Highlight only bubbles that actually contain a match —
                                                                // the rest skip the highlight scan entirely.
                                                                searchQuery =
                                                                    if (searchState.isActive &&
                                                                        proseMessage.id in searchState.matchedIds
                                                                    ) {
                                                                        searchState.query
                                                                    } else {
                                                                        ""
                                                                    },
                                                                isCurrentMatch =
                                                                    searchState.currentMatchId == proseMessage.id &&
                                                                        searchState.matchTargets.getOrNull(
                                                                            searchState.currentIndex,
                                                                        ) ==
                                                                        SearchTarget.CONTENT,
                                                                reasoningSearchQuery =
                                                                    if (searchState.isActive &&
                                                                        proseMessage.id in searchState.matchedIds
                                                                    ) {
                                                                        searchState.query
                                                                    } else {
                                                                        ""
                                                                    },
                                                                isCurrentReasoningMatch =
                                                                    searchState.currentMatchId == proseMessage.id &&
                                                                        searchState.matchTargets.getOrNull(
                                                                            searchState.currentIndex,
                                                                        ) ==
                                                                        SearchTarget.REASONING,
                                                                reasoningSearchOffset =
                                                                    searchState.matchOffsets.getOrElse(
                                                                        searchState.currentIndex,
                                                                    ) { 0 },
                                                                showReasoning = !hoistedReasoning,
                                                                onOpenAttachment = actions.onOpenAttachment,
                                                                onSaveAttachment = actions.onSaveAttachment,
                                                                savingAttachmentPath = savingAttachmentPath,
                                                                openingAttachmentPath = openingAttachmentPath,
                                                                canSaveAttachment = savingAttachmentPath == null,
                                                                onImageClick = actions.onImageClick,
                                                                onArtifactClick = actions.onArtifactClick,
                                                                isSpeaking = isSpeakingThis,
                                                                isPreparingSpeech =
                                                                    transcript.preparingSpeechId == proseMessage.id,
                                                                onToggleSpeak = toggleSpeakAction,
                                                                onReply =
                                                                    actions.onReplyToMessage?.let { cb ->
                                                                        { cb(proseMessage) }
                                                                    },
                                                                messageStatsEnabled = messageStatsEnabled,
                                                                showAssistantMessageTokens = showAssistantMessageTokens,
                                                                showTokensPerSecond = showTokensPerSecond,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        is AgentEntry.ToolRow -> {
                                            toolRow(
                                                entry.message,
                                                searchState,
                                                toolMilestones,
                                                maxToolCallsPerTurn,
                                                transcript.delegationOutcomes,
                                                unrenderedToolImagesByMessageId[entry.message.id].orEmpty(),
                                                actions.onImageClick,
                                            )
                                        }

                                        is AgentEntry.ToolGroup -> {
                                            if (entry.entries.size == 1) {
                                                val single = entry.entries.single().message
                                                toolRow(
                                                    single,
                                                    searchState,
                                                    toolMilestones,
                                                    maxToolCallsPerTurn,
                                                    transcript.delegationOutcomes,
                                                    unrenderedToolImagesByMessageId[single.id].orEmpty(),
                                                    actions.onImageClick,
                                                )
                                            } else {
                                                val expanded = entry.id in expandedToolGroupIds
                                                val groupImages =
                                                    entry.entries.flatMap { row ->
                                                        unrenderedToolImagesByMessageId[row.message.id].orEmpty()
                                                    }
                                                item(key = entry.key, contentType = "tool_group") {
                                                    Column {
                                                        FullBleedToolGroupHeader(
                                                            group = entry,
                                                            expanded = expanded,
                                                            onToggle = {
                                                                val ids = entry.entries.map { it.message.id }.toSet()
                                                                if (!expanded) {
                                                                    scrollController.skipNextLayoutItemCountFollow()
                                                                }
                                                                expandedToolMembers.value =
                                                                    if (expanded) {
                                                                        activeExpandedToolMembers - ids
                                                                    } else {
                                                                        activeExpandedToolMembers + ids
                                                                    }
                                                            },
                                                        )
                                                        if (!expanded && groupImages.isNotEmpty()) {
                                                            TurnToolArtifactImages(
                                                                images = groupImages,
                                                                onImageClick = actions.onImageClick,
                                                            )
                                                        }
                                                        if (!expanded) {
                                                            entry.entries.forEach { row ->
                                                                toolMilestones[row.message.id]?.let { count ->
                                                                    ToolCallDivider(count, maxToolCallsPerTurn)
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                if (expanded) {
                                                    entry.entries.forEach { row ->
                                                        toolRow(
                                                            row.message,
                                                            searchState,
                                                            toolMilestones,
                                                            maxToolCallsPerTurn,
                                                            transcript.delegationOutcomes,
                                                            unrenderedToolImagesByMessageId[row.message.id].orEmpty(),
                                                            actions.onImageClick,
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        is AgentEntry.SystemEvent -> {
                                            val sysMessage = entry.message
                                            item(
                                                key = "sys-${sysMessage.id}",
                                                contentType = FullBleedContentType.SYSTEM_EVENT,
                                            ) {
                                                Column(modifier = Modifier.padding(bottom = 6.dp)) {
                                                    if (sysMessage.pluginCard != null) {
                                                        // Not a timeline marker: unknown kinds render nothing.
                                                        PluginCardBubble(message = sysMessage)
                                                    } else if (sysMessage.displayKind != null) {
                                                        // Timeline marker (issue #904):
                                                        // model/personality switches and
                                                        // auto-continues render as a chip.
                                                        TimelineMarkerChip(message = sysMessage)
                                                    } else {
                                                        FullBleedSystemEvent(
                                                            message = sysMessage,
                                                            onRespondApproval = actions.onRespondApproval,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    tailItems.forEach { (key, content) ->
                        item(
                            key = key,
                            // Tail keys are fixed per kind, so the key doubles as the slot type.
                            contentType = key,
                        ) { content() }
                    }
                }
                // Loading history must never become the list's first visible anchor.
                if (isLoadingOlder) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.TopCenter).padding(12.dp).size(24.dp),
                    )
                }
            }
        }
    }
}

/** Each detail keeps its own lazy key so search can land on the exact tool row. */
private fun LazyListScope.toolRow(
    message: ChatMessage,
    searchState: ChatSearchState,
    milestones: Map<String, Int>,
    maxToolCallsPerTurn: Int?,
    delegationOutcomes: List<DelegationOutcome>,
    unrenderedImages: List<TurnToolImage>,
    onImageClick: (ImageViewerModel) -> Unit,
) {
    item(key = "tool-${message.id}", contentType = FullBleedContentType.TOOL) {
        Column(modifier = Modifier.padding(bottom = LocalSpacing.current.sm)) {
            FullBleedToolRow(
                message = message,
                searchQuery =
                    if (searchState.isActive &&
                        message.id in searchState.matchedIds
                    ) {
                        searchState.query
                    } else {
                        ""
                    },
                isCurrentMatch =
                    searchState.isActive && searchState.currentMatchId == message.id &&
                        searchState.matchTargets.getOrNull(searchState.currentIndex) == SearchTarget.TOOL,
                delegationOutcomes = delegationOutcomes,
                onImageClick = onImageClick,
            )
            if (unrenderedImages.isNotEmpty()) {
                TurnToolArtifactImages(
                    images = unrenderedImages,
                    onImageClick = onImageClick,
                )
            }
            milestones[message.id]?.let { ToolCallDivider(it, maxToolCallsPerTurn) }
        }
    }
}

@Composable
private fun TurnToolArtifactImages(
    images: List<TurnToolImage>,
    onImageClick: (ImageViewerModel) -> Unit,
) {
    val spacing = LocalSpacing.current
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.lg, vertical = spacing.xs),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        images.forEach { image ->
            val resolvedUri = remember(image.rawLocation) { MarkdownMediaResolver.resolveImageUrl(image.rawLocation) }
            val isGif = image.mimeType.equals("image/gif", ignoreCase = true)
            GifImageThumbnail(
                model = resolvedUri,
                contentDescription = image.name,
                isGif = isGif,
                frameKey = "tool-artifact:${image.sourceMessageId}:${image.canonicalKey}",
                onClick = {
                    onImageClick(
                        ImageViewerModel(
                            model = resolvedUri,
                            name = image.name,
                            mimeType = image.mimeType,
                        ),
                    )
                },
            )
        }
    }
}

@Composable
private fun renderUserBubble(
    message: ChatMessage,
    searchQuery: String,
    isCurrentMatch: Boolean,
    onOpenAttachment: (com.m57.hermescontrol.data.model.Attachment) -> Unit,
    onSaveAttachment: (com.m57.hermescontrol.data.model.Attachment) -> Unit,
    savingAttachmentPath: String?,
    openingAttachmentPath: String?,
    onImageClick: (ImageViewerModel) -> Unit,
    messageStatsEnabled: Boolean,
    showUserMessageTokens: Boolean,
    pendingSendState: PendingSendState?,
    onReply: (() -> Unit)? = null,
) {
    UserBubble(
        message = message,
        searchQuery = searchQuery,
        isCurrentMatch = isCurrentMatch,
        onOpenAttachment = onOpenAttachment,
        onSaveAttachment = onSaveAttachment,
        savingAttachmentPath = savingAttachmentPath,
        openingAttachmentPath = openingAttachmentPath,
        canSaveAttachment = savingAttachmentPath == null,
        onImageClick = onImageClick,
        messageStatsEnabled = messageStatsEnabled,
        showUserMessageTokens = showUserMessageTokens,
        onReply = onReply,
        pendingSendState = pendingSendState,
    )
}
