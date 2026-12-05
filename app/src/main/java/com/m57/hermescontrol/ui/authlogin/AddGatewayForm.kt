package com.m57.hermescontrol.ui.authlogin

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.common.CustomHeadersButton
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

internal fun AuthLoginUiState.canSubmitGatewayForm(): Boolean =
    baseUrl.isNotBlank() &&
        when (authMode) {
            DashboardAuthMode.TOKEN_ONLY -> token.isNotBlank()
            DashboardAuthMode.BASIC_AUTH, DashboardAuthMode.ALL -> username.isNotBlank() && password.isNotBlank()
            DashboardAuthMode.BROWSER, null -> true
        }

@Composable
internal fun AddGatewayActions(
    state: AuthLoginUiState,
    canSubmit: Boolean,
    onPrimaryAction: () -> Unit,
    onCancelBrowser: () -> Unit,
) {
    val usesBrowser = state.authMode == DashboardAuthMode.BROWSER
    val provider =
        state.providers.firstOrNull { it.name == state.selectedProvider }?.displayName
            ?: state.selectedProvider.orEmpty()
    val progress =
        when {
            state.probing -> R.string.auth_add_gateway_checking
            state.preparing || state.lanPermissionNeeded -> R.string.auth_add_gateway_preparing
            state.isLoading -> R.string.auth_add_gateway_signing_in
            else -> null
        }

    if (usesBrowser && state.browserSupported) {
        val browserText =
            stringResource(
                if (state.browserWaiting) {
                    R.string.auth_add_gateway_browser_waiting
                } else {
                    R.string.auth_add_gateway_browser_handoff
                },
            )
        Surface(
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.browserWaiting) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                Text(
                    text = browserText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    val error =
        state.errorMessage ?: if (usesBrowser && !state.browserSupported) {
            stringResource(R.string.auth_login_error_browser_unsupported)
        } else {
            null
        }
    if (error != null) {
        Surface(
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }

    if (state.browserWaiting) {
        OutlinedButton(
            onClick = onCancelBrowser,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.auth_add_gateway_cancel_sign_in))
        }
    } else if (!usesBrowser || state.browserSupported) {
        Button(
            onClick = onPrimaryAction,
            enabled = canSubmit,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors =
                if (progress == null) {
                    ButtonDefaults.buttonColors()
                } else {
                    ButtonDefaults.buttonColors(
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
        ) {
            when {
                progress != null -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(progress), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }

                usesBrowser -> {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.auth_login_action_browser, provider))
                }

                state.authMode == null -> {
                    Text(stringResource(R.string.auth_add_gateway_action_continue))
                }

                else -> {
                    Text(stringResource(R.string.auth_add_gateway_action_sign_in))
                }
            }
        }
    }
}

@Composable
internal fun GatewayConnectionOptions(
    expanded: Boolean,
    onToggle: () -> Unit,
    validUrl: Boolean,
    canEdit: Boolean,
    enabled: Boolean,
    baseUrl: String,
    onConnectionOptionsSaved: () -> Unit,
    sshTunnelButton: @Composable (Boolean) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        HorizontalDivider()
        val disclosureStatus =
            stringResource(
                if (expanded) {
                    R.string.auth_add_gateway_options_expanded
                } else {
                    R.string.auth_add_gateway_options_collapsed
                },
            )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics { stateDescription = disclosureStatus }
                    .clickable(role = Role.Button, onClick = onToggle)
                    .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.auth_add_gateway_connection_options),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = stringResource(R.string.auth_add_gateway_options_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    !canEdit -> {
                        GatewayOptionNote(R.string.add_gateway_transport_in_use)
                    }

                    !validUrl -> {
                        GatewayOptionNote(R.string.auth_add_gateway_options_url_required)
                    }

                    else -> {
                        CustomHeadersButton(
                            baseUrl = baseUrl,
                            enabled = enabled,
                            onSaved = onConnectionOptionsSaved,
                        )
                        sshTunnelButton(enabled)
                    }
                }
            }
        }
    }
}

@Composable
private fun GatewayOptionNote(
    @StringRes label: Int,
) {
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun GatewaySecretToggle(
    visible: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    @StringRes showLabel: Int,
    @StringRes hideLabel: Int,
) {
    IconButton(onClick = onToggle, enabled = enabled) {
        Icon(
            imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
            contentDescription = stringResource(if (visible) hideLabel else showLabel),
        )
    }
}
