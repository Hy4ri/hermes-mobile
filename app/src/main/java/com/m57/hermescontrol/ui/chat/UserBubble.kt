package com.m57.hermescontrol.ui.chat

import android.content.ClipData
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.theme.LocalChatBubbleStyle
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.UserMessageBubbleShape
import com.m57.hermescontrol.theme.userBubbleColors
import com.m57.hermescontrol.ui.chat.components.rememberCopyFeedback
import com.m57.hermescontrol.ui.chat.tool.ToolJson
import com.m57.hermescontrol.util.BidiUtils
import kotlinx.coroutines.launch
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton

/**
 * The user-message bubble — the universal anchor in the full-bleed chat
 * renderer (issue #866). Agent prose renders full-bleed; user messages keep
 * this bubble so the conversation stays scannable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserBubble(
    message: ChatMessage,
    searchQuery: String = "",
    isCurrentMatch: Boolean = false,
    onOpenAttachment: (Attachment) -> Unit = {},
    onSaveAttachment: (Attachment) -> Unit = {},
    savingAttachmentPath: String? = null,
    openingAttachmentPath: String? = null,
    canSaveAttachment: Boolean = true,
    onImageClick: (ImageViewerModel) -> Unit = {},
    messageStatsEnabled: Boolean = false,
    showUserMessageTokens: Boolean = true,
    onReply: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    pendingSendState: PendingSendState? = null,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val maxBubbleWidth = screenWidth * 0.80f

    AnimatedVisibility(
        visible = true,
        enter =
            fadeIn() +
                expandVertically(
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                ),
    ) {
        val clipboard = LocalClipboard.current
        val scope = rememberCoroutineScope()
        // Copy feedback: briefly show ✓ then revert
        var copied by rememberCopyFeedback()

        val statusColors = LocalHermesStatusColors.current
        val deliveryState =
            when {
                pendingSendState == PendingSendState.SENDING -> DeliveryState.SENT

                pendingSendState == PendingSendState.ACCEPTED ||
                    message.canonicalRestId != null ||
                    message.serverRowId != null -> DeliveryState.DELIVERED

                else -> null
            }

        // #1432: also protect cached/legacy rows and unexpectedly large plain-string payloads.
        // Keep the original content for Copy; only the layout input is bounded.
        val displayContent =
            remember(message.content, message.attachments) {
                // #1432: the path is only hidden when its image renders as an attachment below.
                val visible =
                    if (message.attachments.isNullOrEmpty()) message.content else hideImageRefLines(message.content)
                ToolJson.clampForDisplay(visible)
            }
        val highlightedText =
            remember(displayContent, searchQuery, isCurrentMatch, statusColors) {
                if (searchQuery.isNotBlank()) {
                    buildHighlightedString(
                        displayContent,
                        searchQuery,
                        isCurrentMatch,
                        statusColors,
                    )
                } else {
                    AnnotatedString(displayContent)
                }
            }
        Box(
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            val bubbleColors = userBubbleColors(MaterialTheme.colorScheme, LocalChatBubbleStyle.current)
            val userBubbleTextColor = bubbleColors.content
            Box {
                Surface(
                    modifier = Modifier.widthIn(max = maxBubbleWidth).testTag("chat_bubble_user"),
                    shape = UserMessageBubbleShape,
                    color = bubbleColors.container,
                    tonalElevation = 0.dp,
                ) {
                    val isRtl = remember(displayContent) { BidiUtils.isRtlText(displayContent) }
                    val bubbleDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
                    CompositionLocalProvider(LocalLayoutDirection provides bubbleDirection) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            message.replyTo?.let { quoted ->
                                Row(
                                    modifier =
                                        Modifier
                                            .padding(bottom = 4.dp)
                                            .testTag("user_bubble_reply_quote"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Reply,
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                        tint = userBubbleTextColor.copy(alpha = 0.7f),
                                    )
                                    Text(
                                        text = quoted.excerpt.replace('\n', ' '),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = userBubbleTextColor.copy(alpha = 0.75f),
                                        maxLines = 2,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            SelectionContainer {
                                Text(
                                    text = highlightedText,
                                    color = userBubbleTextColor,
                                    style =
                                        MaterialTheme.typography.bodyMedium.copy(
                                            textDirection =
                                                if (isRtl) {
                                                    TextDirection.Rtl
                                                } else {
                                                    TextDirection.Ltr
                                                },
                                        ),
                                )
                            }
                            // Render inline attachments
                            InlineAttachmentList(
                                attachments = message.attachments,
                                diagnosticId = ChatImageDiagnostics.rowKey(message.id),
                                frameKeyPrefix = message.id,
                                textColor = userBubbleTextColor,
                                onOpen = onOpenAttachment,
                                onSave = onSaveAttachment,
                                savingPath = savingAttachmentPath,
                                openingPath = openingAttachmentPath,
                                canSave = canSaveAttachment,
                                onImageClick = onImageClick,
                            )
                            if (!message.isStreaming) {
                                FlowRow(
                                    modifier =
                                        Modifier
                                            .align(Alignment.End)
                                            .padding(top = 4.dp),
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                clipboard.setClipEntry(
                                                    ClipEntry(ClipData.newPlainText(null, message.content)),
                                                )
                                            }
                                            copied = true
                                        },
                                        modifier = Modifier.size(20.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                            contentDescription = stringResource(R.string.content_desc_copy),
                                            modifier = Modifier.size(12.dp),
                                            tint = userBubbleTextColor.copy(alpha = 0.7f),
                                        )
                                    }
                                    if (onReply != null && message.content.isNotBlank()) {
                                        IconButton(
                                            onClick = onReply,
                                            modifier = Modifier.size(20.dp).testTag("user_bubble_reply"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.Reply,
                                                contentDescription = stringResource(R.string.content_desc_reply),
                                                modifier = Modifier.size(12.dp),
                                                tint = userBubbleTextColor.copy(alpha = 0.7f),
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        text =
                                            formatTimestamp(
                                                message.timestamp,
                                                DateFormat.is24HourFormat(LocalContext.current),
                                            ),
                                        color = userBubbleTextColor.copy(alpha = 0.6f),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                    DeliveryChecks(
                                        state = deliveryState,
                                        tint = userBubbleTextColor,
                                        messageId = message.id,
                                    )
                                    if (messageStatsEnabled &&
                                        showUserMessageTokens &&
                                        message.tokenCount != null &&
                                        message.tokenCount > 0
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "•",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = userBubbleTextColor.copy(alpha = 0.4f),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text =
                                                    stringResource(
                                                        R.string.chat_msg_tokens,
                                                        TokenEstimator.formatTokenCount(message.tokenCount),
                                                    ),
                                                color = userBubbleTextColor.copy(alpha = 0.7f),
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.testTag("bubble_token_count"),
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
    }
}

/** WhatsApp-style delivery ticks: one dim check while sending, two once the server has the prompt. */
private enum class DeliveryState { SENT, DELIVERED }

@Composable
private fun DeliveryChecks(
    state: DeliveryState?,
    tint: Color,
    messageId: String,
) {
    if (state == null) return
    val delivered = state == DeliveryState.DELIVERED
    Spacer(modifier = Modifier.width(4.dp))
    Icon(
        imageVector = if (delivered) Icons.Filled.DoneAll else Icons.Filled.Done,
        contentDescription =
            stringResource(if (delivered) R.string.chat_send_accepted else R.string.chat_pending_sending),
        modifier = Modifier.size(14.dp).testTag("user_send_status_$messageId"),
        tint = tint.copy(alpha = if (delivered) 1f else 0.6f),
    )
}
