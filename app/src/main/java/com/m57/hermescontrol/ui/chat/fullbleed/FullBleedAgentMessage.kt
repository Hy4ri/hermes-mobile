package com.m57.hermescontrol.ui.chat.fullbleed

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.ImageViewerModel
import com.m57.hermescontrol.ui.chat.InlineAttachment
import com.m57.hermescontrol.ui.chat.MarkdownText
import com.m57.hermescontrol.ui.chat.MessageSegment
import com.m57.hermescontrol.ui.chat.ReplyCardContent
import com.m57.hermescontrol.ui.chat.ReplyPart
import com.m57.hermescontrol.ui.chat.artifacts.ArtifactModel
import com.m57.hermescontrol.ui.chat.components.MessageReactionChips
import com.m57.hermescontrol.ui.chat.components.ReasoningCard
import com.m57.hermescontrol.ui.chat.replyParts
import com.m57.hermescontrol.ui.chat.splitByMedia

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FullBleedAgentMessage(
    message: ChatMessage,
    landing: com.m57.hermescontrol.ui.chat.SearchLanding? = null,
    searchQuery: String = "",
    isCurrentMatch: Boolean = false,
    reasoningSearchQuery: String = "",
    isCurrentReasoningMatch: Boolean = false,
    reasoningSearchOffset: Int = 0,
    showReasoning: Boolean = true,
    onOpenAttachment: (Attachment) -> Unit = {},
    onSaveAttachment: (Attachment) -> Unit = {},
    savingAttachmentPath: String? = null,
    openingAttachmentPath: String? = null,
    canSaveAttachment: Boolean = true,
    onImageClick: (ImageViewerModel) -> Unit = {},
    onArtifactClick: ((ArtifactModel) -> Unit)? = null,
    isSpeaking: Boolean = false,
    isPreparingSpeech: Boolean = false,
    onToggleSpeak: (() -> Unit)? = null,
    messageStatsEnabled: Boolean = false,
    showAssistantMessageTokens: Boolean = true,
    showTokensPerSecond: Boolean = true,
    modifier: Modifier = Modifier,
    onDraft: ((String) -> Unit)? = null,
) {
    val textColor = MaterialTheme.colorScheme.onSurface
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .testTag("fullbleed_agent_message"),
    ) {
        if (showReasoning && message.reasoningText.isNotBlank()) {
            ReasoningCard(
                reasoningText = message.reasoningText,
                isStreaming = message.isStreaming && message.content.isBlank(),
                searchQuery = reasoningSearchQuery,
                isCurrentMatch = isCurrentReasoningMatch,
                searchOffset = reasoningSearchOffset,
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        // Defense-in-depth: never render an empty prose block (blank bubble +
        // lone Copy button). Blank rows are tool-call placeholders that slipped
        // through upstream mapping; the parent list renders the live status
        // indicator until the first visible delta lands.
        // Issue #1367: agent media renders where its `MEDIA:` directive sat in the
        // prose; attachments without a recorded position trail the text.
        val segments =
            remember(message.content, message.attachments) {
                splitByMedia(message.content, message.attachments)
            }
        segments.forEach { segment ->
            when (segment) {
                is MessageSegment.Text -> {
                    val parts =
                        remember(segment.text, message.isStreaming) {
                            replyParts(segment.text, message.isStreaming)
                        }
                    parts.forEachIndexed { index, part ->
                        if (index > 0) Spacer(Modifier.height(8.dp))
                        val panel = part as? ReplyPart.Panel
                        val width = if (panel == null) 0.8f else 1f
                        val inner =
                            if (panel == null) {
                                PaddingValues(horizontal = 14.dp, vertical = 9.dp)
                            } else {
                                PaddingValues(18.dp)
                            }
                        val showMatch =
                            panel != null && isCurrentMatch && searchQuery.isNotEmpty() &&
                                panel.card.readableText().contains(searchQuery, ignoreCase = true)
                        Surface(
                            modifier = Modifier.fillMaxWidth(width).wrapContentWidth(Alignment.Start),
                            // Replies are grey bubbles; cards Hermes builds get the rounder card surface.
                            shape = RoundedCornerShape(if (panel == null) 20.dp else 28.dp),
                            color =
                                when {
                                    showMatch -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    panel != null -> MaterialTheme.colorScheme.surfaceContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                                },
                        ) {
                            Box(Modifier.padding(inner)) {
                                when (part) {
                                    is ReplyPart.Panel -> {
                                        ReplyCardContent(
                                            card = part.card,
                                            onDraft = if (message.isStreaming) null else onDraft,
                                            query = searchQuery,
                                            landing = landing?.takeIf { it.part == index },
                                        )
                                    }

                                    is ReplyPart.Prose -> {
                                        SelectionContainer {
                                            MarkdownText(
                                                text = part.text,
                                                textColor = textColor,
                                                isStreaming = message.isStreaming,
                                                searchQuery = searchQuery,
                                                isCurrentMatch = isCurrentMatch,
                                                onImageClick = onImageClick,
                                                onArtifactClick = onArtifactClick,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                is MessageSegment.Media -> {
                    Spacer(modifier = Modifier.height(6.dp))
                    InlineAttachment(
                        attachment = segment.attachment,
                        textColor = textColor,
                        onOpen = onOpenAttachment,
                        onSave = onSaveAttachment,
                        savingPath = savingAttachmentPath,
                        openingPath = openingAttachmentPath,
                        canSave = canSaveAttachment,
                        onImageClick = onImageClick,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }

        if (!message.isStreaming) {
            MessageReactionChips(message.reactions, Modifier.padding(top = 2.dp))
        }
    }
}
