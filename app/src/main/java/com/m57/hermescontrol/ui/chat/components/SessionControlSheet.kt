package com.m57.hermescontrol.ui.chat.components

import android.content.ClipData
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.ws.contract.GoalContractSnapshot
import com.m57.hermescontrol.data.ws.contract.GoalGateSnapshot
import com.m57.hermescontrol.data.ws.contract.GoalSnapshot
import com.m57.hermescontrol.data.ws.contract.HeartbeatSnapshot
import com.m57.hermescontrol.data.ws.contract.LoopSnapshot
import com.m57.hermescontrol.data.ws.contract.SessionControlAction
import com.m57.hermescontrol.data.ws.contract.SessionControlArgs
import com.m57.hermescontrol.data.ws.contract.SessionControlSnapshot
import com.m57.hermescontrol.data.ws.contract.WaitBarrierSnapshot
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.chat.SessionControlUiState
import com.m57.hermescontrol.ui.common.HermesTooltip
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveFilledTonalButton as FilledTonalButton
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Bottom sheet for inspecting and controlling active session goals, subgoals, loops, and
 * legacy heartbeats (#1247).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionControlSheet(
    state: SessionControlUiState,
    sessionBusy: Boolean,
    onRefresh: () -> Unit,
    onAction: (action: String, args: SessionControlArgs?) -> Unit,
    onDismissError: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        SessionControlSheetContent(
            state = state,
            sessionBusy = sessionBusy,
            onRefresh = onRefresh,
            onAction = onAction,
            onDismissError = onDismissError,
            onDismissNotice = onDismissNotice,
        )
    }
}

@Composable
internal fun SessionControlSheetContent(
    state: SessionControlUiState,
    sessionBusy: Boolean,
    onRefresh: () -> Unit,
    onAction: (action: String, args: SessionControlArgs?) -> Unit,
    onDismissError: () -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snapshot = state.snapshot
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("session_control_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.session_control_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (state.isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                val refreshLabel = stringResource(R.string.session_control_refresh)
                HermesTooltip(refreshLabel) {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = refreshLabel,
                        )
                    }
                }
            }
        }

        state.error?.let { errorText ->
            ControlFeedbackBanner(
                text = errorText,
                isError = true,
                onDismiss = onDismissError,
            )
        }

        state.notice?.let { noticeText ->
            ControlFeedbackBanner(
                text = noticeText,
                isError = false,
                onDismiss = onDismissNotice,
            )
        }

        if (snapshot == null || !snapshot.hasAny) {
            Text(
                text = stringResource(R.string.session_control_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        } else {
            val clearBlocked = sessionBusy || state.isLoading || state.error != null
            snapshot.goal?.let { goal ->
                GoalControlCard(
                    goal = goal,
                    pendingAction = state.pendingAction,
                    clearBlocked = clearBlocked,
                    onAction = onAction,
                )
            }
            snapshot.loop?.let { loop ->
                LoopControlCard(
                    loop = loop,
                    pendingAction = state.pendingAction,
                    onAction = onAction,
                )
            }
            snapshot.heartbeat?.let { heartbeat ->
                HeartbeatControlCard(
                    heartbeat = heartbeat,
                    pendingAction = state.pendingAction,
                    onAction = onAction,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ControlFeedbackBanner(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    val containerColor =
        if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        }
    val contentColor =
        if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isError) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = contentColor,
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )
            val dismissLabel = stringResource(R.string.session_control_dismiss)
            HermesTooltip(dismissLabel) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = dismissLabel,
                        modifier = Modifier.size(16.dp),
                        tint = contentColor,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalControlCard(
    goal: GoalSnapshot,
    pendingAction: String?,
    clearBlocked: Boolean,
    onAction: (action: String, args: SessionControlArgs?) -> Unit,
) {
    var confirmClear by remember(goal.title, goal.status) { mutableStateOf(false) }
    var isEditing by remember(goal.title) { mutableStateOf(false) }
    var editedTitle by remember(goal.title) { mutableStateOf(goal.title) }
    var newSubgoalText by remember { mutableStateOf("") }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val isPaused = goal.status.equals("paused", ignoreCase = true)
    val anyPending = pendingAction != null

    ControlSectionCard(
        icon = Icons.Outlined.Flag,
        kindLabel = stringResource(R.string.session_control_goal_label),
        status = goal.status,
    ) {
        if (isEditing) {
            OutlinedTextField(
                value = editedTitle,
                onValueChange = { editedTitle = it },
                label = { Text(stringResource(R.string.session_control_goal_edit_label)) },
                enabled = !anyPending,
                modifier = Modifier.fillMaxWidth().testTag("goal_edit_field"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(
                    onClick = {
                        editedTitle = goal.title
                        isEditing = false
                    },
                    enabled = !anyPending,
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                FilledTonalButton(
                    onClick = {
                        val trimmed = editedTitle.trim()
                        if (trimmed.isNotEmpty()) {
                            onAction(
                                SessionControlAction.GOAL_EDIT,
                                SessionControlArgs(text = trimmed, expectedTitle = goal.title),
                            )
                            isEditing = false
                        }
                    },
                    enabled = !anyPending && editedTitle.trim().isNotEmpty() && editedTitle.trim() != goal.title,
                    modifier = Modifier.testTag("goal_edit_save"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        } else {
            Text(
                text = goal.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        val turnsLabel =
            if (goal.maxTurns > 0) {
                stringResource(R.string.session_control_turns_ratio, goal.turnsUsed, goal.maxTurns)
            } else {
                stringResource(R.string.session_control_turns_count, goal.turnsUsed)
            }
        Text(
            text = turnsLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        goal.pausedReason?.takeIf(String::isNotBlank)?.let { reason ->
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = LocalHermesStatusColors.current.warning,
            )
        }

        val verdictSummary =
            listOfNotNull(
                goal.lastVerdict?.takeIf(String::isNotBlank),
                goal.lastReason?.takeIf(String::isNotBlank),
            ).joinToString(": ")
        if (verdictSummary.isNotEmpty()) {
            Text(
                text = verdictSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        goal.waitBarrier?.let { barrier ->
            WaitBarrierRow(
                barrier = barrier,
                pending = pendingAction == SessionControlAction.GOAL_UNWAIT,
                enabled = !anyPending,
                onUnwait = { onAction(SessionControlAction.GOAL_UNWAIT, null) },
            )
        }

        if (!goal.contract.isEmpty) {
            GoalContractBlock(contract = goal.contract)
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Subgoals list + inline add
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.session_control_subgoals_header, goal.subgoals.size),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (goal.subgoals.isNotEmpty()) {
                TextButton(
                    onClick = { onAction(SessionControlAction.SUBGOAL_CLEAR, null) },
                    enabled = !anyPending,
                ) {
                    Text(stringResource(R.string.session_control_subgoals_clear))
                }
            }
        }

        goal.subgoals.forEachIndexed { idx, criterion ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "${idx + 1}. $criterion",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                val removeLabel = stringResource(R.string.session_control_subgoal_remove)
                HermesTooltip(removeLabel) {
                    IconButton(
                        onClick = {
                            onAction(
                                SessionControlAction.SUBGOAL_REMOVE,
                                SessionControlArgs(index = idx + 1),
                            )
                        },
                        enabled = !anyPending,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = removeLabel,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        val submitSubgoal = {
            val trimmed = newSubgoalText.trim()
            if (trimmed.isNotEmpty() && !anyPending) {
                onAction(SessionControlAction.SUBGOAL_ADD, SessionControlArgs(text = trimmed))
                newSubgoalText = ""
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = newSubgoalText,
                onValueChange = { newSubgoalText = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.session_control_subgoal_placeholder),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                singleLine = true,
                enabled = !anyPending,
                textStyle = MaterialTheme.typography.bodySmall,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitSubgoal() }),
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(
                onClick = submitSubgoal,
                enabled = !anyPending && newSubgoalText.isNotBlank(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.session_control_subgoal_add))
            }
        }

        if (goal.gates.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = stringResource(R.string.session_control_gates_header, goal.gates.size),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            goal.gates.forEach { gate ->
                GoalGateRow(gate = gate)
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isPaused) {
                ControlActionButton(
                    label = stringResource(R.string.session_control_action_resume),
                    icon = Icons.Outlined.PlayArrow,
                    pending = pendingAction == SessionControlAction.GOAL_RESUME,
                    enabled = !anyPending,
                    primary = true,
                    onClick = { onAction(SessionControlAction.GOAL_RESUME, null) },
                )
            } else {
                ControlActionButton(
                    label = stringResource(R.string.session_control_action_pause),
                    icon = Icons.Outlined.Pause,
                    pending = pendingAction == SessionControlAction.GOAL_PAUSE,
                    enabled = !anyPending,
                    primary = true,
                    onClick = { onAction(SessionControlAction.GOAL_PAUSE, null) },
                )
            }

            if (confirmClear) {
                ControlActionButton(
                    label = stringResource(R.string.session_control_action_confirm_clear),
                    icon = Icons.Outlined.DeleteOutline,
                    pending = pendingAction == SessionControlAction.GOAL_CLEAR,
                    enabled = !anyPending && !clearBlocked,
                    primary = false,
                    onClick = {
                        confirmClear = false
                        onAction(SessionControlAction.GOAL_CLEAR, null)
                    },
                )
            } else {
                ControlActionButton(
                    label = stringResource(R.string.session_control_action_clear),
                    icon = Icons.Outlined.DeleteOutline,
                    pending = pendingAction == SessionControlAction.GOAL_CLEAR,
                    enabled = !anyPending && !clearBlocked,
                    primary = false,
                    onClick = { confirmClear = true },
                )
            }

            ControlActionButton(
                label = stringResource(R.string.session_control_action_edit),
                icon = Icons.Outlined.Edit,
                pending = pendingAction == SessionControlAction.GOAL_EDIT,
                enabled = !anyPending,
                primary = false,
                onClick = {
                    editedTitle = goal.title
                    isEditing = true
                },
            )

            ControlActionButton(
                label = stringResource(R.string.session_control_action_copy),
                icon = Icons.Outlined.ContentCopy,
                pending = false,
                enabled = goal.title.isNotBlank(),
                primary = false,
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, goal.title)))
                    }
                },
            )
        }

        if (clearBlocked) {
            Text(
                text = stringResource(R.string.session_control_busy_clear_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun WaitBarrierRow(
    barrier: WaitBarrierSnapshot,
    pending: Boolean,
    enabled: Boolean,
    onUnwait: () -> Unit,
) {
    val description =
        if (barrier.type == "until" && barrier.untilAt != null) {
            val formatted = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date((barrier.untilAt * 1000).toLong()))
            stringResource(R.string.session_control_wait_barrier_until, formatted)
        } else {
            stringResource(
                R.string.session_control_wait_barrier_target,
                barrier.type,
                barrier.targetLabel ?: "",
            ).trim()
        }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.HourglassTop,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = LocalHermesStatusColors.current.warning,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (barrier.reason.isNotBlank()) {
                    Text(
                        text = barrier.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(
                onClick = onUnwait,
                enabled = enabled,
            ) {
                if (pending) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.session_control_action_unwait))
                }
            }
        }
    }
}

@Composable
private fun GoalContractBlock(contract: GoalContractSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.session_control_contract_header),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ContractField(stringResource(R.string.session_control_contract_outcome), contract.outcome)
        ContractField(stringResource(R.string.session_control_contract_verification), contract.verification)
        ContractField(stringResource(R.string.session_control_contract_constraints), contract.constraints)
        ContractField(stringResource(R.string.session_control_contract_boundaries), contract.boundaries)
        ContractField(stringResource(R.string.session_control_contract_stop_when), contract.stopWhen)
    }
}

@Composable
private fun ContractField(
    label: String,
    value: String,
) {
    if (value.isBlank()) return
    Text(
        text = "$label: $value",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun GoalGateRow(gate: GoalGateSnapshot) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = gate.command,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val meta =
            buildString {
                if (gate.maxRetries > 0) {
                    append(stringResource(R.string.session_control_gate_attempts, gate.attempts, gate.maxRetries))
                }
                gate.lastExitCode?.let { code ->
                    if (isNotEmpty()) append(" · ")
                    append(stringResource(R.string.session_control_gate_exit, code))
                }
            }
        if (meta.isNotEmpty()) {
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color =
                    if (gate.lastExitCode == null || gate.lastExitCode == 0) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoopControlCard(
    loop: LoopSnapshot,
    pendingAction: String?,
    onAction: (action: String, args: SessionControlArgs?) -> Unit,
) {
    val isPaused = loop.status.equals("paused", ignoreCase = true)
    val anyPending = pendingAction != null

    ControlSectionCard(
        icon = Icons.Outlined.Repeat,
        kindLabel = stringResource(R.string.session_control_loop_label),
        status = loop.status,
    ) {
        if (loop.prompt.isNotBlank()) {
            Text(
                text = loop.prompt,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val ticksLabel =
            if (loop.maxTicks > 0) {
                stringResource(R.string.session_control_ticks_ratio, loop.ticksFired, loop.maxTicks)
            } else {
                stringResource(R.string.session_control_ticks_count, loop.ticksFired)
            }
        val intervalLabel = formatInterval(loop.intervalSeconds.roundToInt())
        val meta = listOfNotNull(loop.mode.takeIf(String::isNotBlank), intervalLabel, ticksLabel).joinToString(" · ")
        Text(
            text = meta,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (loop.deferredByGoal) {
            Text(
                text = stringResource(R.string.session_control_deferred_by_goal),
                style = MaterialTheme.typography.bodySmall,
                color = LocalHermesStatusColors.current.warning,
            )
        }

        if (loop.awaitingResponse) {
            Text(
                text = stringResource(R.string.session_control_awaiting_response),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        loop.pausedReason?.takeIf(String::isNotBlank)?.let { reason ->
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = LocalHermesStatusColors.current.warning,
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isPaused) {
                ControlActionButton(
                    label = stringResource(R.string.session_control_action_resume),
                    icon = Icons.Outlined.PlayArrow,
                    pending = pendingAction == SessionControlAction.LOOP_RESUME,
                    enabled = !anyPending,
                    primary = true,
                    onClick = { onAction(SessionControlAction.LOOP_RESUME, null) },
                )
            } else {
                ControlActionButton(
                    label = stringResource(R.string.session_control_action_pause),
                    icon = Icons.Outlined.Pause,
                    pending = pendingAction == SessionControlAction.LOOP_PAUSE,
                    enabled = !anyPending,
                    primary = true,
                    onClick = { onAction(SessionControlAction.LOOP_PAUSE, null) },
                )
            }
            ControlActionButton(
                label = stringResource(R.string.session_control_action_stop),
                icon = Icons.Outlined.Stop,
                pending = pendingAction == SessionControlAction.LOOP_STOP,
                enabled = !anyPending,
                primary = false,
                onClick = { onAction(SessionControlAction.LOOP_STOP, null) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeartbeatControlCard(
    heartbeat: HeartbeatSnapshot,
    pendingAction: String?,
    onAction: (action: String, args: SessionControlArgs?) -> Unit,
) {
    val isPaused = heartbeat.status.equals("paused", ignoreCase = true)
    val anyPending = pendingAction != null

    ControlSectionCard(
        icon = Icons.Outlined.FavoriteBorder,
        kindLabel = stringResource(R.string.session_control_heartbeat_label),
        status = heartbeat.status,
    ) {
        if (heartbeat.prompt.isNotBlank()) {
            Text(
                text = heartbeat.prompt,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val intervalLabel = formatInterval(heartbeat.intervalSeconds)
        val firesLabel = stringResource(R.string.session_control_fires_count, heartbeat.fireCount)
        val meta = listOfNotNull(intervalLabel, firesLabel).joinToString(" · ")
        Text(
            text = meta,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isPaused) {
                ControlActionButton(
                    label = stringResource(R.string.session_control_action_resume),
                    icon = Icons.Outlined.PlayArrow,
                    pending = pendingAction == SessionControlAction.HEARTBEAT_RESUME,
                    enabled = !anyPending,
                    primary = true,
                    onClick = { onAction(SessionControlAction.HEARTBEAT_RESUME, null) },
                )
            } else {
                ControlActionButton(
                    label = stringResource(R.string.session_control_action_pause),
                    icon = Icons.Outlined.Pause,
                    pending = pendingAction == SessionControlAction.HEARTBEAT_PAUSE,
                    enabled = !anyPending,
                    primary = true,
                    onClick = { onAction(SessionControlAction.HEARTBEAT_PAUSE, null) },
                )
            }
            ControlActionButton(
                label = stringResource(R.string.session_control_action_stop),
                icon = Icons.Outlined.Stop,
                pending = pendingAction == SessionControlAction.HEARTBEAT_CLEAR,
                enabled = !anyPending,
                primary = false,
                onClick = { onAction(SessionControlAction.HEARTBEAT_CLEAR, null) },
            )
        }
    }
}

@Composable
private fun ControlSectionCard(
    icon: ImageVector,
    kindLabel: String,
    status: String,
    content: @Composable () -> Unit,
) {
    val isPaused = status.equals("paused", ignoreCase = true)
    val badgeBg =
        if (isPaused) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        }
    val badgeFg =
        if (isPaused) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = kindLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (status.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = badgeBg,
                    ) {
                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            content()
        }
    }
}

@Composable
private fun ControlActionButton(
    label: String,
    icon: ImageVector,
    pending: Boolean,
    enabled: Boolean,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val content: @Composable () -> Unit = {
        if (pending) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = label, maxLines = 1)
    }

    if (primary) {
        FilledTonalButton(onClick = onClick, enabled = enabled) { content() }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled) { content() }
    }
}

@Composable
private fun formatInterval(seconds: Int): String? {
    if (seconds <= 0) return null
    return when {
        seconds % 3600 == 0 -> stringResource(R.string.session_control_interval_hours, seconds / 3600)
        seconds % 60 == 0 -> stringResource(R.string.session_control_interval_minutes, seconds / 60)
        else -> stringResource(R.string.session_control_interval_seconds, seconds)
    }
}

private fun sampleControlState(): SessionControlUiState =
    SessionControlUiState(
        snapshot =
            SessionControlSnapshot(
                goal =
                    GoalSnapshot(
                        title = "Ship session control parity for mobile",
                        status = "active",
                        turnsUsed = 4,
                        maxTurns = 20,
                        contract =
                            GoalContractSnapshot(
                                outcome = "Goal, loop, and heartbeat controls live in ChatScreen",
                                verification = "./gradlew ktlintCheck checkColorLiterals testDebugUnitTest",
                            ),
                        subgoals = listOf("Wire session.control RPCs", "Render compact strip & sheet"),
                        gates =
                            listOf(
                                GoalGateSnapshot(
                                    command = "./gradlew ktlintCheck",
                                    timeoutSeconds = 120,
                                    maxRetries = 3,
                                    attempts = 1,
                                    lastExitCode = 0,
                                ),
                            ),
                        waitBarrier =
                            WaitBarrierSnapshot(
                                type = "pid",
                                target = JsonPrimitive(4821),
                                reason = "Waiting for gradle build to exit",
                            ),
                    ),
                loop =
                    LoopSnapshot(
                        prompt = "Check CI status and report failures",
                        status = "paused",
                        mode = "interval",
                        intervalSeconds = 120.0,
                        ticksFired = 3,
                        maxTicks = 10,
                        deferredByGoal = true,
                    ),
                heartbeat =
                    HeartbeatSnapshot(
                        prompt = "Ping gateway health",
                        status = "active",
                        intervalSeconds = 300,
                        fireCount = 6,
                    ),
            ),
    )

@Preview(name = "Session Control Sheet Light", showBackground = true)
@Composable
private fun SessionControlSheetPreviewLight() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        SessionControlSheetContent(
            state = sampleControlState(),
            sessionBusy = false,
            onRefresh = {},
            onAction = { _, _ -> },
            onDismissError = {},
            onDismissNotice = {},
        )
    }
}

@Preview(name = "Session Control Sheet Dark", showBackground = true)
@Composable
private fun SessionControlSheetPreviewDark() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        SessionControlSheetContent(
            state = sampleControlState(),
            sessionBusy = true,
            onRefresh = {},
            onAction = { _, _ -> },
            onDismissError = {},
            onDismissNotice = {},
        )
    }
}

@Preview(name = "Session Control Sheet Compact 320dp", widthDp = 320, fontScale = 1.5f, showBackground = true)
@Composable
private fun SessionControlSheetPreviewCompact() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        SessionControlSheetContent(
            state = sampleControlState(),
            sessionBusy = false,
            onRefresh = {},
            onAction = { _, _ -> },
            onDismissError = {},
            onDismissNotice = {},
        )
    }
}
