package com.m57.hermescontrol.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Shared popup for tracking a long-running backend action (e.g. `hermes update`,
 * `hermes-migrate`). Observes [controller] and shows live status, blocking work
 * when waiting for idle, safe pre-commit cancel, a scrollable monospace log tail,
 * and final outcome.
 *
 * Always dismissible — closing the popup only stops polling; the backend action
 * continues uninterrupted.
 */
@Composable
fun ActionProgressDialog(
    controller: ActionProgressController,
    title: String,
    onDismiss: (() -> Unit)? = null,
    onOpenChat: ((String) -> Unit)? = null,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    if (!state.visible) return

    val spacing = LocalSpacing.current
    val statusColors = LocalHermesStatusColors.current
    val dismiss: () -> Unit = onDismiss ?: controller::dismiss
    val isHermesUpdate = state.actionName == ActionProgressController.HERMES_UPDATE

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                // Status header row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    when (state.phase) {
                        ActionProgressPhase.STARTING,
                        ActionProgressPhase.WAITING_FOR_IDLE,
                        ActionProgressPhase.CANCELLING,
                        ActionProgressPhase.RUNNING,
                        -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        }

                        ActionProgressPhase.CANCELLED -> {
                            Icon(
                                Icons.Filled.Cancel,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        ActionProgressPhase.SUCCEEDED -> {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = statusColors.success,
                            )
                        }

                        ActionProgressPhase.UNKNOWN -> {
                            Icon(
                                Icons.Filled.Warning,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = statusColors.warning,
                            )
                        }

                        ActionProgressPhase.FAILED -> {
                            Icon(
                                Icons.Filled.Error,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = statusColors.error,
                            )
                        }
                    }
                    // Delegated property — capture locally so the smart cast works.
                    val exitCode = state.exitCode
                    val waitRemaining = state.waitRemainingSeconds
                    Text(
                        text =
                            when (state.phase) {
                                ActionProgressPhase.STARTING -> {
                                    stringResource(R.string.action_progress_starting)
                                }

                                ActionProgressPhase.WAITING_FOR_IDLE -> {
                                    if (waitRemaining != null) {
                                        stringResource(R.string.action_progress_waiting_for_idle_eta, waitRemaining)
                                    } else {
                                        stringResource(R.string.action_progress_waiting_for_idle)
                                    }
                                }

                                ActionProgressPhase.CANCELLING -> {
                                    stringResource(R.string.action_progress_cancelling)
                                }

                                ActionProgressPhase.CANCELLED -> {
                                    stringResource(R.string.action_progress_cancelled)
                                }

                                ActionProgressPhase.RUNNING -> {
                                    if (isHermesUpdate) {
                                        stringResource(R.string.action_progress_applying_update)
                                    } else {
                                        stringResource(R.string.action_progress_running)
                                    }
                                }

                                ActionProgressPhase.SUCCEEDED -> {
                                    stringResource(R.string.action_progress_succeeded)
                                }

                                ActionProgressPhase.UNKNOWN -> {
                                    stringResource(R.string.action_progress_unknown)
                                }

                                ActionProgressPhase.FAILED -> {
                                    if (exitCode != null) {
                                        stringResource(R.string.action_progress_failed_exit, exitCode)
                                    } else {
                                        stringResource(R.string.action_progress_failed)
                                    }
                                }
                            },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // Active work holding the drain pause
                if (state.phase == ActionProgressPhase.WAITING_FOR_IDLE && state.activeWork.isNotEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(spacing.xs),
                        ) {
                            Text(
                                text = stringResource(R.string.action_progress_blocking_work_title),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                            )
                            UpdateActiveWorkList(
                                activeWork = state.activeWork,
                                onOpenChat =
                                    onOpenChat?.let { open ->
                                        { sessionId ->
                                            dismiss()
                                            open(sessionId)
                                        }
                                    },
                            )
                        }
                    }
                }

                // Live log tail (newest lines; backend returns the last `lines=N`)
                if (state.lines.isNotEmpty()) {
                    val scrollState = rememberScrollState()
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                    ) {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(scrollState)
                                    .padding(spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            state.lines.takeLast(15).forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    // Keep the newest lines in view as the tail grows.
                    LaunchedEffect(state.lines.size) {
                        scrollState.scrollTo(scrollState.maxValue)
                    }
                }

                state.cancelError?.let { cancelError: String ->
                    Text(
                        text = cancelError,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColors.warning,
                    )
                }

                state.error?.let { error: String ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColors.error,
                    )
                }

                // Correlated update receipt summary,
                // shown after the log tail once the action has finished.
                if (state.trailingLines.isNotEmpty()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = spacing.sm),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        state.trailingLines.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = dismiss) {
                Text(stringResource(R.string.action_done))
            }
        },
        dismissButton =
            if (
                state.canCancel &&
                (state.phase == ActionProgressPhase.WAITING_FOR_IDLE || state.phase == ActionProgressPhase.RUNNING)
            ) {
                {
                    TextButton(
                        onClick = controller::cancelUpdate,
                        enabled = !state.cancelInFlight,
                    ) {
                        Text(stringResource(R.string.action_progress_cancel_update))
                    }
                }
            } else {
                null
            },
    )
}
