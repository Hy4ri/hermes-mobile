package com.m57.hermescontrol.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.model.HermesUpdateOffer
import com.m57.hermescontrol.data.model.UpdateActiveWorkUnit
import com.m57.hermescontrol.data.model.UpdateCheckResponse
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
fun HermesUpdateConfirmationDialog(
    confirmation: HermesUpdateConfirmation,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onOpenChat: ((String) -> Unit)? = null,
) {
    val checked = confirmation as? HermesUpdateConfirmation.Checked
    val update = checked?.info
    val activeWork = checked?.activeWork.orEmpty()
    val rollbackTarget = update?.rollback_to.takeIf { update?.offer == HermesUpdateOffer.ROLLBACK }
    val canApply = update?.canApply == true
    val spacing = LocalSpacing.current
    val statusColors = LocalHermesStatusColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (rollbackTarget != null) {
                        R.string.system_rollback_confirm_title
                    } else {
                        R.string.system_update_confirm_title
                    },
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                val message =
                    when {
                        confirmation == HermesUpdateConfirmation.Checking -> {
                            stringResource(R.string.system_update_checking)
                        }

                        rollbackTarget != null && canApply -> {
                            stringResource(R.string.system_rollback_confirm_desc, rollbackTarget)
                        }

                        canApply -> {
                            stringResource(R.string.system_update_confirm_desc)
                        }

                        !update?.message.isNullOrBlank() -> {
                            update.message
                        }

                        update?.offer == HermesUpdateOffer.CURRENT -> {
                            stringResource(R.string.system_update_already_current)
                        }

                        else -> {
                            stringResource(R.string.system_update_check_unavailable)
                        }
                    }
                Text(message)
                update?.externalCommand?.takeUnless { message.contains(it) }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
                if (canApply && activeWork.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.system_update_active_work_notice),
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColors.warning,
                        fontWeight = FontWeight.SemiBold,
                    )
                    UpdateActiveWorkList(
                        activeWork = activeWork,
                        onOpenChat =
                            onOpenChat?.let { open ->
                                { sessionId ->
                                    onDismiss()
                                    open(sessionId)
                                }
                            },
                    )
                }
            }
        },
        confirmButton = {
            if (canApply) {
                TextButton(onClick = onConfirm) {
                    Text(
                        stringResource(
                            when {
                                rollbackTarget != null -> R.string.system_action_rollback
                                activeWork.isNotEmpty() -> R.string.system_confirm_update_when_idle
                                else -> R.string.system_confirm_update_now
                            },
                        ),
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.system_confirm_cancel))
            }
        },
    )
}

@Composable
internal fun UpdateActiveWorkList(
    activeWork: List<UpdateActiveWorkUnit>,
    onOpenChat: ((String) -> Unit)? = null,
) {
    val spacing = LocalSpacing.current
    val statusColors = LocalHermesStatusColors.current
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        activeWork.take(5).forEach { unit ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = unit.displayTitle,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle =
                        buildList {
                            if (unit.waiting_for_user) {
                                add(stringResource(R.string.action_progress_needs_answer))
                            }
                            unit.current_tool?.takeIf { it.isNotBlank() && it != unit.displayTitle }?.let { add(it) }
                        }.joinToString(" · ")
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color =
                                if (unit.waiting_for_user) {
                                    statusColors.warning
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val sessionId = unit.chatSessionId
                if (sessionId != null && onOpenChat != null) {
                    TextButton(onClick = { onOpenChat(sessionId) }) {
                        Text(stringResource(R.string.action_progress_open_chat))
                    }
                }
            }
        }
    }
}

@Preview(name = "Rollback", widthDp = 360, heightDp = 640)
@Preview(name = "Rollback narrow, large text", widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Composable
private fun HermesRollbackConfirmationPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        HermesUpdateConfirmationDialog(
            confirmation =
                HermesUpdateConfirmation.Checked(
                    UpdateCheckResponse(behind = -1, update_available = true, can_apply = true, rollback_to = "0.23.5"),
                ),
            onDismiss = {},
            onConfirm = {},
        )
    }
}
