package com.m57.hermescontrol.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.model.HermesUpdateOffer
import com.m57.hermescontrol.data.model.UpdateCheckResponse
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
fun HermesUpdateConfirmationDialog(
    confirmation: HermesUpdateConfirmation,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val update = (confirmation as? HermesUpdateConfirmation.Checked)?.info
    val rollbackTarget = update?.rollback_to.takeIf { update?.offer == HermesUpdateOffer.ROLLBACK }
    val canApply = update?.canApply == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (rollbackTarget !=
                        null
                    ) {
                        R.string.system_rollback_confirm_title
                    } else {
                        R.string.system_update_confirm_title
                    },
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(LocalSpacing.current.sm)) {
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
            }
        },
        confirmButton = {
            if (canApply) {
                TextButton(onClick = onConfirm) {
                    Text(
                        stringResource(
                            if (rollbackTarget !=
                                null
                            ) {
                                R.string.system_action_rollback
                            } else {
                                R.string.system_confirm_update_now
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
