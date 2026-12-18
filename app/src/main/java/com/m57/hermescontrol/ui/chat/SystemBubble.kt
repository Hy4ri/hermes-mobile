package com.m57.hermescontrol.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveFilledTonalButton as FilledTonalButton

@Composable
private fun SelfImprovementReviewCard(
    content: String,
    modifier: Modifier = Modifier,
) {
    val cleanText =
        content
            .removePrefix("💾")
            .replace(Regex("^\\s*Self-improvement review:\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
    val isSkill =
        cleanText.contains("skill", ignoreCase = true) ||
            cleanText.contains("SKILL.md", ignoreCase = true)
    val icon: ImageVector = if (isSkill) Icons.Filled.Build else Icons.Filled.Psychology
    val title =
        if (isSkill) {
            "Skill updated"
        } else {
            "Memory updated"
        }

    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag("self_improvement_review_card"),
        shape = RoundedCornerShape(10.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = cleanText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SystemBubble(
    message: ChatMessage,
    onRespondApproval: (action: String, requestId: String?, reason: String?) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    if (message.pluginCard != null) {
        PluginCardBubble(message = message, modifier = modifier)
        return
    }
    if (message.approvalInfo == null && message.approvalReceipt == null &&
        message.content.contains("Self-improvement review:", ignoreCase = true)
    ) {
        SelfImprovementReviewCard(content = message.content, modifier = modifier)
        return
    }

    val approvalInfo = message.approvalInfo
    val targetRequestId = approvalInfo?.requestId ?: approvalInfo?.serverRequestId ?: message.id

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        message.approvalReceipt?.let { receipt ->
            val info = receipt.info
            if (info.kind.isSandbox) {
                Text(info.path ?: info.host ?: info.description.orEmpty(), fontFamily = FontFamily.Monospace)
            } else {
                CommandApproval(info, receipt.status) {}
            }
            Text(
                when (receipt.status) {
                    ApprovalStatus.SUBMITTING -> {
                        "Submitting…"
                    }

                    ApprovalStatus.DENIED -> {
                        "Denied"
                    }

                    ApprovalStatus.EXPIRED -> {
                        "Expired"
                    }

                    ApprovalStatus.UNCONFIRMED -> {
                        "Decision unconfirmed"
                    }

                    ApprovalStatus.APPROVED -> {
                        when (receipt.choice) {
                            "session" -> "Approved for this session"
                            "always" -> "Always allowed"
                            else -> "Approved once"
                        }
                    }
                },
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
            )
            return@Column
        }
        if (approvalInfo != null && approvalInfo.kind.isSandbox) {
            SandboxApprovalCard(
                info = approvalInfo,
                onRespond = { action, reason -> onRespondApproval(action, targetRequestId, reason) },
            )
            return@Column
        }
        if (approvalInfo != null) {
            CommandApproval(approvalInfo) { onRespondApproval(it, targetRequestId, null) }
            return@Column
        }
        Text(
            text =
                if (message.content.startsWith("**Approval Required**\n")) {
                    stringResource(R.string.phone_decision_closed)
                } else if (message.content == GatewayNotice.CONTINUING) {
                    stringResource(R.string.chat_reply_continuing)
                } else {
                    message.content
                },
            style =
                MaterialTheme.typography.bodySmall.copy(
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommandApproval(
    info: ApprovalInfo,
    status: ApprovalStatus? = null,
    onRespond: (String) -> Unit,
) {
    val card = remember(info.description) { info.description?.let(::parseReplyCard) }
    val choices = info.choices ?: listOf("once", "deny")
    val once = choices.firstOrNull { it == "once" || it == "approve" }
    // Sentence card: one plain-language headline, the facts, then a black pill to commit.
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("phone_approval"),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(28.dp),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (info.smartDenied == true) {
                Text(stringResource(R.string.phone_override_warning), color = LocalHermesStatusColors.current.error)
            }
            info.risk?.takeIf { it.isNotBlank() }?.let { Text(it, color = LocalHermesStatusColors.current.warning) }
            if (card != null) {
                ReplyCardContent(card)
            } else {
                info.description?.takeIf { it.isNotBlank() && it != info.command }?.let { Text(it) }
            }
            // The generated summary must never obscure or replace what the gateway will execute.
            info.command?.takeIf { it.isNotBlank() }?.let {
                SelectionContainer {
                    Text(it, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                }
            }
            if (status != null && status != ApprovalStatus.SUBMITTING) return@Column
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if ("deny" in choices) {
                    FilledTonalButton(
                        enabled = status == null,
                        onClick = { onRespond("deny") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("deny_button"),
                        shape = CircleShape,
                        colors =
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                    ) { Text(stringResource(R.string.phone_deny)) }
                }
                if (once != null && !info.command.isNullOrBlank()) {
                    Button(
                        enabled = status == null,
                        onClick = { onRespond(once) },
                        modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("approve_button"),
                        shape = CircleShape,
                    ) { Text(stringResource(R.string.phone_once)) }
                }
            }
        }
    }
}
