package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.notification.push.ConnectorAvailability
import com.m57.hermescontrol.notification.push.ConnectorPushUiStatus
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConnectorPushSection(
    profileName: String,
    status: ConnectorPushUiStatus,
    relayUrlInput: String,
    onRelayUrlInputChange: (String) -> Unit,
    onPair: () -> Unit,
    onUnpair: () -> Unit,
    onRefresh: () -> Unit,
    onSelectDistributor: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    SettingsSegmentedCard(
        index = 0,
        count = 1,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_connector_push_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            val summaryText =
                when (status.availability) {
                    ConnectorAvailability.UNKNOWN -> {
                        stringResource(R.string.settings_connector_push_checking)
                    }

                    ConnectorAvailability.NOT_INSTALLED -> {
                        stringResource(R.string.settings_connector_push_not_installed)
                    }

                    ConnectorAvailability.ERROR -> {
                        stringResource(
                            R.string.settings_connector_push_error,
                            status.errorMessage ?: "unknown",
                        )
                    }

                    ConnectorAvailability.AVAILABLE -> {
                        when {
                            status.localPaired && status.endpointRegistered -> {
                                stringResource(R.string.settings_connector_push_ready, profileName)
                            }

                            status.localPaired -> {
                                stringResource(R.string.settings_connector_push_paired_no_endpoint, profileName)
                            }

                            !status.pluginVersion.isNullOrBlank() -> {
                                stringResource(
                                    R.string.settings_connector_push_available,
                                    status.pluginVersion,
                                    profileName,
                                )
                            }

                            else -> {
                                stringResource(R.string.settings_connector_push_available_no_ver, profileName)
                            }
                        }
                    }
                }

            val summaryColor =
                when {
                    status.availability == ConnectorAvailability.ERROR -> MaterialTheme.colorScheme.error
                    status.localPaired && status.endpointRegistered -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }

            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodyMedium,
                color = summaryColor,
            )

            if (status.availability == ConnectorAvailability.AVAILABLE) {
                val distributorText =
                    if (status.distributorInstalled && !status.distributorName.isNullOrBlank()) {
                        stringResource(R.string.settings_connector_push_distributor_ok, status.distributorName)
                    } else {
                        stringResource(R.string.settings_connector_push_distributor_missing)
                    }
                Text(
                    text = distributorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (status.availableDistributors.size > 1) {
                    Text(
                        text = stringResource(R.string.settings_connector_push_distributor_picker),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        status.availableDistributors.forEach { pkg ->
                            FilterChip(
                                selected = pkg == status.distributorName,
                                onClick = { onSelectDistributor(pkg) },
                                enabled = !status.isBusy,
                                label = { Text(pkg) },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = relayUrlInput,
                    onValueChange = onRelayUrlInputChange,
                    label = { Text(stringResource(R.string.settings_connector_push_relay_label)) },
                    placeholder = { Text(stringResource(R.string.settings_connector_push_relay_placeholder)) },
                    singleLine = true,
                    enabled = !status.isBusy,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!status.errorMessage.isNullOrBlank()) {
                    Text(
                        text = status.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onPair,
                        enabled = !status.isBusy && relayUrlInput.isNotBlank(),
                    ) {
                        if (status.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(
                                text =
                                    stringResource(
                                        if (status.localPaired) {
                                            R.string.settings_connector_push_repair
                                        } else {
                                            R.string.settings_connector_push_pair
                                        },
                                    ),
                            )
                        }
                    }

                    if (status.localPaired || status.serverPaired) {
                        OutlinedButton(
                            onClick = onUnpair,
                            enabled = !status.isBusy,
                        ) {
                            Text(stringResource(R.string.settings_connector_push_unpair))
                        }
                    }

                    TextButton(
                        onClick = onRefresh,
                        enabled = !status.isBusy,
                    ) {
                        Text(stringResource(R.string.settings_connector_push_refresh))
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.settings_connector_push_footnote),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (status.availability == ConnectorAvailability.ERROR ||
                status.availability == ConnectorAvailability.NOT_INSTALLED
            ) {
                TextButton(
                    onClick = onRefresh,
                    enabled = !status.isBusy,
                ) {
                    Text(stringResource(R.string.settings_connector_push_refresh))
                }
            }
        }
    }
}
