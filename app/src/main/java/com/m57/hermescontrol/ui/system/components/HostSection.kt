package com.m57.hermescontrol.ui.system.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.HermesUpdateOffer
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.Spacing
import com.m57.hermescontrol.ui.common.InfoRow
import com.m57.hermescontrol.ui.common.SectionHeader
import com.m57.hermescontrol.ui.common.StatCard
import com.m57.hermescontrol.ui.common.StatusBadge
import com.m57.hermescontrol.ui.common.StatusBadgeType
import com.m57.hermescontrol.ui.system.SystemUiState
import com.m57.hermescontrol.ui.system.SystemViewModel
import com.m57.hermescontrol.util.formatBytes
import com.m57.hermescontrol.util.formatDuration
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.hostSection(
    state: SystemUiState,
    spacing: Spacing,
    viewModel: SystemViewModel,
) {
    state.stats?.let { stats ->
        item {
            SectionHeader(title = stringResource(R.string.system_sec_host))
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            ) {
                Column(modifier = Modifier.padding(spacing.md)) {
                    // OS, Arch, Hostname
                    stats.os?.let { InfoRow(stringResource(R.string.system_label_os), it) }
                    stats.arch?.let { InfoRow(stringResource(R.string.system_label_arch), it) }
                    stats.hostname?.let { InfoRow(stringResource(R.string.system_label_hostname), it) }
                    stats.python_version?.let { python ->
                        val impl = stats.python_impl?.let { " ($it)" } ?: ""
                        InfoRow(stringResource(R.string.system_label_python), "$python$impl")
                    }

                    // Hermes version + update badge
                    stats.hermes_version?.let { ver ->
                        val updateBadge =
                            state.updateInfo
                                ?.let { info ->
                                    when (info.offer) {
                                        HermesUpdateOffer.ROLLBACK -> {
                                            stringResource(R.string.system_version_rollback_available)
                                        }

                                        HermesUpdateOffer.CURRENT -> {
                                            stringResource(R.string.system_version_latest)
                                        }

                                        HermesUpdateOffer.HELD -> {
                                            stringResource(R.string.system_version_update_held)
                                        }

                                        HermesUpdateOffer.UPDATE -> {
                                            val label = stringResource(R.string.system_version_update_available)
                                            if (info.behind != null && info.behind > 0) {
                                                "$label: ${stringResource(R.string.system_version_behind, info.behind)}"
                                            } else {
                                                label
                                            }
                                        }

                                        HermesUpdateOffer.UNKNOWN -> {
                                            null
                                        }
                                    }
                                }?.let { " ($it)" }
                                .orEmpty()
                        InfoRow(stringResource(R.string.system_label_hermes_version), "$ver$updateBadge")
                    }

                    state.updateInfo?.let { info ->
                        val guidance =
                            info.message?.takeIf {
                                it.isNotBlank() && info.offer != HermesUpdateOffer.CURRENT
                            }
                        guidance?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        info.externalCommand?.takeUnless { guidance?.contains(it) == true }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                        if (info.canSelectChannel) {
                            Spacer(modifier = Modifier.height(spacing.xs))
                            UpdateChannelPicker(
                                selectedChannel = info.channel,
                                enabled = !state.changingUpdateChannel && !state.checkingUpdate,
                                spacing = spacing,
                                onSelectChannel = viewModel::setUpdateChannel,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::checkForUpdate,
                            enabled = !state.checkingUpdate,
                            modifier = Modifier.weight(1f),
                            contentPadding = ActionButtonPadding,
                        ) {
                            if (state.checkingUpdate) {
                                ActionButtonContent(
                                    icon = null,
                                    text = stringResource(R.string.system_action_check_updates),
                                    loading = true,
                                )
                            } else {
                                ActionButtonContent(
                                    icon = Icons.Filled.Update,
                                    text = stringResource(R.string.system_action_check_updates),
                                )
                            }
                        }
                        state.updateInfo?.let { info ->
                            if (!state.checkingUpdate && info.canApply) {
                                Button(
                                    onClick = viewModel.serverUpdate::openConfirmation,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = ActionButtonPadding,
                                ) {
                                    ActionButtonContent(
                                        icon = Icons.Filled.PlayArrow,
                                        text =
                                            stringResource(
                                                if (info.offer ==
                                                    HermesUpdateOffer.ROLLBACK
                                                ) {
                                                    R.string.system_action_rollback
                                                } else {
                                                    R.string.system_action_update_now
                                                },
                                            ),
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = spacing.sm))

                    // CPU / Memory / Disk stat cards
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        stats.cpu_percent?.let { cpu ->
                            StatCard(
                                label = stringResource(R.string.system_label_cpu),
                                value = "${cpu.toInt()}%",
                                icon = Icons.Filled.Speed,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        stats.memory?.percent?.let { mem ->
                            StatCard(
                                label = stringResource(R.string.system_label_memory),
                                value = "${mem.toInt()}%",
                                icon = Icons.Filled.Memory,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        stats.disk?.percent?.let { disk ->
                            StatCard(
                                label = stringResource(R.string.system_label_disk),
                                value = "${disk.toInt()}%",
                                icon = Icons.Filled.Storage,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // Memory details
                    stats.memory?.let { mem ->
                        InfoRow(
                            label = stringResource(R.string.system_label_memory),
                            value =
                                stringResource(
                                    R.string.system_label_used_total_percent,
                                    formatBytes(mem.used ?: 0L),
                                    formatBytes(mem.total ?: 0L),
                                    "${(mem.percent ?: 0.0).toInt()}",
                                ),
                        )
                    }

                    // Disk details
                    stats.disk?.let { disk ->
                        InfoRow(
                            label = stringResource(R.string.system_label_disk),
                            value =
                                stringResource(
                                    R.string.system_label_used_total_percent,
                                    formatBytes(disk.used ?: 0L),
                                    formatBytes(disk.total ?: 0L),
                                    "${(disk.percent ?: 0.0).toInt()}",
                                ),
                        )
                    }

                    // Uptime
                    stats.uptime_seconds?.let { secs ->
                        InfoRow(
                            label = stringResource(R.string.system_label_uptime),
                            value = formatDuration(secs),
                        )
                    }

                    // Load avg
                    stats.load_avg?.let { loads ->
                        if (loads.isNotEmpty()) {
                            val coresText =
                                stats.cpu_count?.let {
                                    " ($it ${stringResource(
                                        R.string.system_label_cores,
                                    )})"
                                } ?: ""
                            InfoRow(
                                label = stringResource(R.string.system_label_load_avg),
                                value = loads.joinToString(", ") { "%.2f".format(it) } + coresText,
                            )
                        }
                    } ?: stats.cpu_count?.let { cores ->
                        InfoRow(
                            label = stringResource(R.string.system_label_cpu),
                            value = "$cores ${stringResource(R.string.system_label_cores)}",
                        )
                    }

                    // psutil warning
                    if (stats.psutil == false) {
                        Spacer(modifier = Modifier.height(spacing.sm))
                        StatusBadge(
                            text = stringResource(R.string.system_psutil_warning),
                            status = StatusBadgeType.WARNING,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateChannelPicker(
    selectedChannel: String?,
    enabled: Boolean,
    spacing: Spacing,
    onSelectChannel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.system_label_update_channel),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            val channels =
                listOf(
                    "stable" to R.string.system_update_channel_stable,
                    "canary" to R.string.system_update_channel_canary,
                    "main" to R.string.system_update_channel_main,
                )
            channels.forEach { (id, labelRes) ->
                val selected = selectedChannel.equals(id, ignoreCase = true)
                FilterChip(
                    selected = selected,
                    onClick = { onSelectChannel(id) },
                    enabled = enabled,
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }
    }
}

@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun UpdateChannelPickerPreview() {
    HermesControlTheme {
        Surface {
            UpdateChannelPicker(
                selectedChannel = "stable",
                enabled = true,
                spacing = Spacing,
                onSelectChannel = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
