package com.m57.hermescontrol.ui.channels.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.channels.ChannelsUiState
import com.m57.hermescontrol.ui.channels.OnboardingPhase
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
internal fun TelegramOnboardingDialog(
    state: ChannelsUiState,
    onDismiss: () -> Unit,
    onAddAllowedId: () -> Unit,
    onRemoveAllowedId: (String) -> Unit,
    onNewAllowedIdChange: (String) -> Unit,
    onApply: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text =
                    when (state.onboardingPhase) {
                        OnboardingPhase.STARTING -> "Starting…"
                        OnboardingPhase.WAITING -> "Scan QR code"
                        OnboardingPhase.READY -> "Telegram connected"
                        OnboardingPhase.APPLYING -> "Saving…"
                        OnboardingPhase.IDLE -> "Telegram Setup"
                    },
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.onboardingError?.let { error ->
                    Surface(
                        color = LocalHermesStatusColors.current.errorContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                when (state.onboardingPhase) {
                    OnboardingPhase.STARTING -> {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    OnboardingPhase.WAITING -> {
                        Text(
                            text = stringResource(R.string.tg_onboarding_scan_hint),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (state.onboardingExpiresIn.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.tg_onboarding_qr_expires, state.onboardingExpiresIn),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    OnboardingPhase.READY -> {
                        state.onboardingBotUsername?.let { username ->
                            Text(
                                text = stringResource(R.string.tg_onboarding_connected_as, username),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.tg_onboarding_allowed_users),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        state.onboardingDetectedOwnerId?.let { ownerId ->
                            if (state.onboardingAllowedIds.contains(ownerId)) {
                                Text(
                                    text = stringResource(R.string.tg_onboarding_owner_detected, ownerId),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        state.onboardingAllowedIds.forEach { id ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = id,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                HermesTooltip(stringResource(R.string.action_remove)) {
                                    IconButton(onClick = { onRemoveAllowedId(id) }) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = stringResource(R.string.action_remove),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = state.onboardingNewAllowedId,
                                onValueChange = onNewAllowedIdChange,
                                placeholder = { Text(stringResource(R.string.tg_onboarding_user_id_placeholder)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            HermesTooltip(stringResource(R.string.tg_onboarding_add_user_id)) {
                                IconButton(onClick = onAddAllowedId) {
                                    Icon(
                                        Icons.Filled.Add,
                                        contentDescription = stringResource(R.string.tg_onboarding_add_user_id),
                                    )
                                }
                            }
                        }
                    }

                    OnboardingPhase.APPLYING -> {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.tg_onboarding_saving),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }

                    OnboardingPhase.IDLE -> { }
                }
            }
        },
        confirmButton = {
            when (state.onboardingPhase) {
                OnboardingPhase.READY -> {
                    Button(
                        onClick = onApply,
                        enabled = state.onboardingAllowedIds.isNotEmpty(),
                    ) {
                        Text(stringResource(R.string.tg_onboarding_save_restart))
                    }
                }

                else -> {}
            }
        },
        dismissButton = {
            when (state.onboardingPhase) {
                OnboardingPhase.READY -> {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                }

                OnboardingPhase.WAITING -> {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                }

                OnboardingPhase.IDLE, OnboardingPhase.STARTING, OnboardingPhase.APPLYING -> {}
            }
        },
    )
}
