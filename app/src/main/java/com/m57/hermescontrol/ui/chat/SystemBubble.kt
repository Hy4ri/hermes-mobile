package com.m57.hermescontrol.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.ws.ApprovalKind
import com.m57.hermescontrol.ui.common.ExpressiveFilledTonalButton as FilledTonalButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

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
            "Self-Improvement Review • Skill Patched"
        } else {
            "Self-Improvement Review • Memory Updated"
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
    onRespondApproval: (action: String, requestId: String?, reason: String?, include: List<Int>?) -> Unit =
        { _, _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    if (message.pluginCard != null) {
        PluginCardBubble(message = message, modifier = modifier)
        return
    }
    if (message.content.contains("Self-improvement review:", ignoreCase = true)) {
        SelfImprovementReviewCard(content = message.content, modifier = modifier)
        return
    }

    val approvalInfo = message.approvalInfo
    val targetRequestId = approvalInfo?.requestId ?: approvalInfo?.serverRequestId ?: message.id
    var confirmAlways by remember(message.id) { mutableStateOf(false) }
    val scheduleJobs =
        approvalInfo
            ?.takeIf { it.kind == ApprovalKind.SCHEDULE && !it.jobs.isNullOrEmpty() }
            ?.jobs
            .orEmpty()
    var selectedJobIndices by remember(message.id) {
        mutableStateOf(scheduleJobs.map { it.index }.toSet())
    }
    val includeForAllow: List<Int>? =
        if (scheduleJobs.isEmpty()) {
            null
        } else {
            selectedJobIndices.sorted().takeIf { it.size < scheduleJobs.size }
        }
    val allowEnabled = scheduleJobs.isEmpty() || selectedJobIndices.isNotEmpty()
    val isScheduleKind =
        approvalInfo?.kind == ApprovalKind.SCHEDULE || approvalInfo?.kind == ApprovalKind.SCHEDULE_EDIT

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (approvalInfo != null && approvalInfo.kind.isSandbox) {
            SandboxApprovalCard(
                info = approvalInfo,
                onRespond = { action, reason -> onRespondApproval(action, targetRequestId, reason, null) },
            )
            return@Column
        }
        Text(
            text =
                if (message.content == GatewayNotice.CONTINUING) {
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

        // Approval metadata & action buttons — dynamic from backend `choices`
        // (desktop `approval.tsx` parity: once/session/always/deny,
        // smart-denied → once/deny only, allowPermanent=false hides Always).
        if (approvalInfo != null) {
            ApprovalMetadataLines(approvalInfo)
            if (scheduleJobs.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (job in scheduleJobs) {
                        val checked = job.index in selectedJobIndices
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedJobIndices =
                                            if (checked) {
                                                selectedJobIndices - job.index
                                            } else {
                                                selectedJobIndices + job.index
                                            }
                                    }.padding(vertical = 2.dp)
                                    .testTag("schedule_job_row_${job.index}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedJobIndices =
                                        if (isChecked) {
                                            selectedJobIndices + job.index
                                        } else {
                                            selectedJobIndices - job.index
                                        }
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = job.name.ifBlank { "#${job.index}" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (job.summary.isNotBlank()) {
                                    Text(
                                        text = job.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (approvalInfo.expired && approvalInfo.ruleProposal != null) {
                Text(
                    text = stringResource(R.string.approval_expired_save_rule_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("approval_expired_hint"),
                )
                Spacer(Modifier.height(6.dp))
                FilledTonalButton(
                    onClick = { onRespondApproval("save_rule", targetRequestId, null, null) },
                    modifier = Modifier.height(36.dp).testTag("save_rule_button"),
                    colors =
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        ),
                ) {
                    Text(stringResource(R.string.approval_save_rule))
                }
            } else {
                val rawChoices = approvalInfo.choices ?: listOf("once", "deny")
                val visibleChoices =
                    rawChoices.filter { choice ->
                        when {
                            approvalInfo.kind.isOnceOrDenyOnly -> choice in setOf("once", "approve", "deny")
                            choice == "always" -> approvalInfo.allowPermanent != false
                            else -> true
                        }
                    }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (choice in visibleChoices) {
                        when (choice) {
                            "deny" -> {
                                FilledTonalButton(
                                    onClick = { onRespondApproval("deny", targetRequestId, null, null) },
                                    modifier =
                                        Modifier
                                            .height(36.dp)
                                            .testTag("deny_button"),
                                    colors =
                                        ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                        ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.system_bubble_deny))
                                }
                            }

                            "session" -> {
                                FilledTonalButton(
                                    onClick = { onRespondApproval("session", targetRequestId, null, includeForAllow) },
                                    enabled = allowEnabled,
                                    modifier =
                                        Modifier
                                            .height(36.dp)
                                            .testTag("session_button"),
                                    colors =
                                        ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.system_bubble_allow_session))
                                }
                            }

                            "always" -> {
                                FilledTonalButton(
                                    onClick = { confirmAlways = true },
                                    enabled = allowEnabled,
                                    modifier =
                                        Modifier
                                            .height(36.dp)
                                            .testTag("always_button"),
                                    colors =
                                        ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.system_bubble_always_allow))
                                }
                            }

                            else -> {
                                // "once" (+ legacy "approve" → normalized to once in VM)
                                FilledTonalButton(
                                    onClick = { onRespondApproval(choice, targetRequestId, null, includeForAllow) },
                                    enabled = allowEnabled,
                                    modifier =
                                        Modifier
                                            .height(36.dp)
                                            .testTag("approve_button"),
                                    colors =
                                        ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        when {
                                            choice == "approve" -> "Approve"
                                            isScheduleKind || approvalInfo.kind == ApprovalKind.SPEND -> "Allow"
                                            else -> "Run"
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // "Always allow" persists the pattern permanently — confirm first
            // (desktop confirm-modal parity).
            if (confirmAlways) {
                AlertDialog(
                    onDismissRequest = { confirmAlways = false },
                    title = { Text(stringResource(R.string.system_bubble_always_confirm_title)) },
                    text = {
                        Text(stringResource(R.string.system_bubble_always_confirm_body))
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                confirmAlways = false
                                onRespondApproval("always", targetRequestId, null, includeForAllow)
                            },
                        ) {
                            Text(stringResource(R.string.system_bubble_always_allow))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmAlways = false }) {
                            Text(stringResource(R.string.common_cancel))
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ApprovalMetadataLines(info: ApprovalInfo) {
    info.why?.let { why ->
        Spacer(Modifier.height(4.dp))
        Text(
            text = why,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("approval_why"),
        )
    }
    info.runsOn?.let { runsOn ->
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.approval_runs_on, runsOn),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    info.boundary?.let { boundary ->
        Spacer(Modifier.height(2.dp))
        Text(
            text =
                stringResource(
                    R.string.approval_boundary_summary,
                    boundary.host,
                    boundary.mounts.scope,
                    boundary.network.policy,
                ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("approval_boundary"),
        )
    }
    info.effect?.let { effect ->
        Spacer(Modifier.height(2.dp))
        val parts =
            buildList {
                add(stringResource(R.string.approval_effect_summary, effect.action))
                effect.account?.let { add(stringResource(R.string.approval_effect_account, it)) }
                if (effect.recipients.isNotEmpty()) {
                    add(stringResource(R.string.approval_effect_recipients, effect.recipients.joinToString(", ")))
                }
                if (effect.reversible == false) {
                    add(stringResource(R.string.approval_effect_irreversible))
                }
            }
        Text(
            text = parts.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color =
                if (effect.reversible == false) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            modifier = Modifier.testTag("approval_effect"),
        )
    }
}
