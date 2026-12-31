package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.ConnectionOperationSnapshot
import com.m57.hermescontrol.data.model.ConnectionOperationTarget
import com.m57.hermescontrol.data.model.ConnectionTargetAction
import com.m57.hermescontrol.data.model.ConnectionTargetKind
import com.m57.hermescontrol.data.model.ConnectionTargetState
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.ChatConnectionOperationDelegate
import com.m57.hermescontrol.ui.chat.ConnectionOperationUiState
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionSetupSheet(
    state: ConnectionOperationUiState,
    onRespond: (String, Map<String, String>, Boolean) -> Unit,
    onContinue: () -> Unit,
    onOpenBrowser: (operationId: String, url: String) -> Unit,
    onDismiss: () -> Unit,
    locked: Boolean = false,
    onSignIn: ((targetName: String, fallbackUrl: String?) -> Unit)? = null,
) {
    if (state.operation == null) return
    ModalBottomSheet(
        onDismissRequest = {
            if (state.pendingAction == null) onDismiss()
        },
        modifier = Modifier.testTag("connection_setup_sheet"),
    ) {
        ConnectionSetupContent(
            state = state,
            onRespond = onRespond,
            onContinue = onContinue,
            onOpenBrowser = onOpenBrowser,
            locked = locked,
            onSignIn = onSignIn,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun ConnectionSetupContent(
    state: ConnectionOperationUiState,
    onRespond: (String, Map<String, String>, Boolean) -> Unit,
    onContinue: () -> Unit,
    onOpenBrowser: (operationId: String, url: String) -> Unit,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    onSignIn: ((targetName: String, fallbackUrl: String?) -> Unit)? = null,
) {
    val operation = state.operation ?: return
    val target =
        operation.targets.firstOrNull { !isTerminalTarget(it) }
            ?: operation.targets.firstOrNull { !it.discoveryError.isNullOrBlank() }
            ?: operation.targets.lastOrNull()
            ?: return
    val targetIndex = operation.targets.indexOf(target)
    val values =
        remember(operation.opId, target.name) {
            mutableStateMapOf<String, String>().apply {
                target.requiredEnv.forEach { field ->
                    this[field.name] = if (field.secret) "" else field.defaultValue.orEmpty()
                }
            }
        }
    LaunchedEffect(target.requiredEnv) {
        val currentNames = target.requiredEnv.mapTo(HashSet()) { it.name }
        values.keys
            .toList()
            .filterNot(currentNames::contains)
            .forEach(values::remove)
        target.requiredEnv.forEach { field ->
            values.putIfAbsent(field.name, if (field.secret) "" else field.defaultValue.orEmpty())
        }
    }
    val missingRequired = target.requiredEnv.firstOrNull { it.required && values[it.name].orEmpty().isBlank() }
    val pending = state.pendingAction != null
    val safeUrl = target.safeConnectUrl

    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val catalog = target.catalog
        Text(
            text =
                when {
                    target.action == ConnectionTargetAction.DISABLE -> {
                        stringResource(R.string.connection_setup_disable_title, target.name)
                    }

                    target.action == ConnectionTargetAction.REMOVE -> {
                        stringResource(R.string.connection_setup_remove_title, target.name)
                    }

                    catalog != null -> {
                        stringResource(R.string.connection_catalog_title, catalog.display)
                    }

                    else -> {
                        stringResource(R.string.connection_setup_target_title, target.name)
                    }
                },
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.testTag("connection_setup_title"),
        )
        Text(
            text =
                stringResource(
                    R.string.connection_setup_progress,
                    targetIndex + 1,
                    operation.targets.size,
                ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        target.instructions?.takeIf { it.isNotBlank() }?.let { instructions ->
            Text(instructions, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        catalog?.let { ConnectionCatalogDetails(kind = target.kind, catalog = it) }

        when {
            // #1643: credentials need the owner while a profile lock is on; Skip/Continue stay.
            locked && !isTerminalTarget(target) -> {
                Text(
                    text = stringResource(R.string.profile_lock_connection_blocked),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("connection_setup_locked"),
                )
            }

            target.state == ConnectionTargetState.CONNECTED && !target.discoveryError.isNullOrBlank() -> {
                Text(
                    text = stringResource(R.string.connection_setup_authorized_no_tools),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(target.discoveryError, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            isTerminalTarget(target) -> {
                Text(
                    text =
                        stringResource(
                            when {
                                target.removed == true -> R.string.connection_setup_target_removed
                                target.disabled == true -> R.string.connection_setup_target_disabled
                                else -> R.string.connection_setup_target_resolved
                            },
                        ),
                    style = MaterialTheme.typography.titleMedium,
                )
                val availableToolsCount = target.toolCount ?: target.tools.size
                if (availableToolsCount > 0) {
                    Text(
                        text = stringResource(R.string.connection_setup_tools_available, availableToolsCount),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                catalog?.skill?.let { skill ->
                    Text(
                        text = stringResource(R.string.connection_catalog_skill_ready, skill),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                target.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            target.state == ConnectionTargetState.INITIATED &&
                (
                    safeUrl != null ||
                        (
                            target.kind == ConnectionTargetKind.MCP &&
                                onSignIn != null &&
                                !target.connectUrl.isNullOrBlank()
                        )
                ) -> {
                target.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (safeUrl != null) {
                    Text(
                        text = safeUrl,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("connection_setup_browser_url"),
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (target.kind == ConnectionTargetKind.MCP && onSignIn != null) {
                            onSignIn(target.name, safeUrl)
                        } else if (safeUrl != null) {
                            onOpenBrowser(operation.opId, safeUrl)
                        }
                    },
                    enabled = !pending,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("connection_setup_open_browser"),
                ) {
                    Text(stringResource(R.string.connection_setup_open_browser))
                }
            }

            catalog != null && target.state == ConnectionTargetState.INITIATED -> {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("connection_catalog_installing"),
                ) {
                    CircularProgressIndicator()
                    Text(
                        text =
                            target.detail?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.connection_catalog_installing),
                    )
                }
            }

            target.state == ConnectionTargetState.UNKNOWN ||
                (target.state == ConnectionTargetState.INITIATED && target.connectUrl != null) -> {
                Text(
                    text = stringResource(R.string.connection_setup_unsupported),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> {
                target.requiredEnv.forEach { field ->
                    // Masked/value-based TextField compatibility boundary; keep VisualTransformation.
                    @Suppress("DEPRECATION")
                    OutlinedTextField(
                        value = values[field.name].orEmpty(),
                        onValueChange = { values[field.name] = it },
                        enabled = !pending,
                        label = { Text(field.prompt ?: field.name) },
                        visualTransformation =
                            if (field.secret) PasswordVisualTransformation() else VisualTransformation.None,
                        singleLine = true,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("connection_env_${field.name}"),
                    )
                }
                target.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    Text(
                        text = detail,
                        color =
                            if (target.state == ConnectionTargetState.FAILED) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                    )
                }
                missingRequired?.let { field ->
                    Text(
                        text = stringResource(R.string.connection_setup_required, field.prompt ?: field.name),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("connection_setup_validation"),
                    )
                }
                Button(
                    onClick = {
                        val env = target.requiredEnv.associate { field -> field.name to values[field.name].orEmpty() }
                        onRespond(target.name, env, true)
                    },
                    enabled = !pending && missingRequired == null && target.state != ConnectionTargetState.UNKNOWN,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("connection_setup_connect"),
                ) {
                    Text(
                        stringResource(
                            when {
                                target.action == ConnectionTargetAction.DISABLE -> R.string.connection_setup_disable
                                target.action == ConnectionTargetAction.REMOVE -> R.string.connection_setup_remove
                                catalog == null -> R.string.connection_setup_connect
                                target.state == ConnectionTargetState.FAILED -> R.string.connection_catalog_retry
                                else -> R.string.connection_catalog_install
                            },
                        ),
                    )
                }
            }
        }

        state.error?.let { error ->
            Text(
                text =
                    stringResource(
                        when (error.message) {
                            ChatConnectionOperationDelegate.NOT_OWNER -> {
                                R.string.session_integrations_err_not_owner
                            }

                            ChatConnectionOperationDelegate.UNSUPPORTED_RUNTIME -> {
                                R.string.session_integrations_err_unsupported_runtime
                            }

                            ChatConnectionOperationDelegate.NO_PUBLIC_ADDRESS -> {
                                R.string.connection_setup_err_no_public_address
                            }

                            else -> {
                                R.string.connection_setup_request_failed
                            }
                        },
                    ),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("connection_setup_error"),
            )
        }
        if (pending) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag("connection_setup_pending"),
            ) {
                CircularProgressIndicator()
                Text(stringResource(R.string.connection_setup_pending))
            }
        }
        ConnectionSetupActions(
            target = target,
            pending = pending,
            onSkip = { onRespond(target.name, emptyMap(), false) },
            onContinue = onContinue,
        )
    }
}

@Composable
private fun ConnectionSetupActions(
    target: ConnectionOperationTarget,
    pending: Boolean,
    onSkip: () -> Unit,
    onContinue: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!isTerminalTarget(target)) {
            OutlinedButton(
                onClick = onSkip,
                enabled = !pending,
                modifier =
                    Modifier
                        .weight(1f)
                        .testTag("connection_setup_skip"),
            ) {
                Text(stringResource(R.string.connection_setup_skip))
            }
        }
        OutlinedButton(
            onClick = onContinue,
            enabled = !pending,
            modifier =
                Modifier
                    .weight(1f)
                    .testTag("connection_setup_continue"),
        ) {
            Text(stringResource(R.string.connection_setup_continue))
        }
    }
}

private fun isTerminalTarget(target: ConnectionOperationTarget): Boolean =
    target.state == ConnectionTargetState.CONNECTED ||
        target.state == ConnectionTargetState.SKIPPED ||
        target.state == ConnectionTargetState.EXPIRED ||
        target.state == ConnectionTargetState.UNAVAILABLE

@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ConnectionSetupDisablePreview() {
    HermesControlTheme {
        Surface {
            ConnectionSetupContent(
                state =
                    ConnectionOperationUiState(
                        operation =
                            ConnectionOperationSnapshot(
                                sessionId = "s-1",
                                opId = "op-1",
                                seq = 1L,
                                deadlineAt = 1_700_000_000.0,
                                timeoutSeconds = 120.0,
                                toolCallId = null,
                                settled = false,
                                settledBy = null,
                                targets =
                                    listOf(
                                        ConnectionOperationTarget(
                                            name = "filesystem",
                                            kind = ConnectionTargetKind.MCP,
                                            action = ConnectionTargetAction.DISABLE,
                                            state = ConnectionTargetState.PENDING,
                                            detail = "Disabling stops this MCP server for this profile.",
                                            instructions = "Confirm disabling filesystem MCP server.",
                                            discoveryError = null,
                                            connectUrl = null,
                                            connectionId = null,
                                            attempt = null,
                                            requiredEnv = emptyList(),
                                            tools = emptyList(),
                                            hint = null,
                                            toolCount = 4,
                                        ),
                                    ),
                            ),
                    ),
                onRespond = { _, _, _ -> },
                onContinue = {},
                onOpenBrowser = { _, _ -> },
            )
        }
    }
}
