package com.m57.hermescontrol.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.chat.tool.ToolJson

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
        val statusColors = LocalHermesStatusColors.current
        // #1432: also protect cached/legacy rows and unexpectedly large plain-string payloads.
        // Keep the original content for Copy; only the layout input is bounded.
        val displayContent =
            remember(message.content, message.attachments) {
                // #1432: the path is only hidden when its image renders as an attachment below.
                val visible =
                    if (message.attachments.isNullOrEmpty()) message.content else hideImageRefLines(message.content)
                ToolJson.clampForDisplay(visible)
            }
        val context = LocalContext.current
        val instructions =
            remember(displayContent) {
                displayContent.startsWith("For this conversation, my phone") &&
                    context.resources.openRawResource(R.raw.phone_ui).bufferedReader().use {
                        it.readText().trim() == displayContent.trim()
                    }
            }
        var expanded by rememberSaveable(message.id) { mutableStateOf(false) }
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
        val colors = MaterialTheme.colorScheme
        Column(
            modifier.fillMaxWidth().padding(horizontal = 14.dp).testTag("chat_bubble_user"),
            horizontalAlignment = Alignment.End,
        ) {
            if (displayContent.isNotBlank()) {
                Surface(
                    modifier = Modifier.widthIn(max = maxBubbleWidth),
                    shape = RoundedCornerShape(20.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    if (instructions && !expanded && searchQuery.isEmpty()) {
                        Text(
                            stringResource(R.string.phone_card_instructions),
                            Modifier.clickable { expanded = true }.padding(16.dp),
                        )
                    } else {
                        SelectionContainer {
                            Text(
                                text = highlightedText,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                            )
                        }
                    }
                }
            }
            if (!message.attachments.isNullOrEmpty()) {
                Column(Modifier.widthIn(max = maxBubbleWidth)) {
                    InlineAttachmentList(
                        attachments = message.attachments,
                        diagnosticId = ChatImageDiagnostics.rowKey(message.id),
                        frameKeyPrefix = message.id,
                        textColor = colors.onSurface,
                        onOpen = onOpenAttachment,
                        onSave = onSaveAttachment,
                        savingPath = savingAttachmentPath,
                        openingPath = openingAttachmentPath,
                        canSave = canSaveAttachment,
                        onImageClick = onImageClick,
                    )
                }
            }
            if (pendingSendState == PendingSendState.SENDING) {
                Icon(
                    imageVector = Icons.Filled.Done,
                    contentDescription = stringResource(R.string.chat_pending_sending),
                    modifier = Modifier.size(14.dp).testTag("user_send_status_${message.id}"),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}
