package com.m57.hermescontrol.ui.profiles.components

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.model.AgentCatalogEntry
import com.m57.hermescontrol.data.model.CatalogModelKey
import com.m57.hermescontrol.data.model.CatalogPluginReport
import com.m57.hermescontrol.data.model.CatalogRequirement
import com.m57.hermescontrol.data.model.CatalogSetupResponse
import com.m57.hermescontrol.data.model.CatalogUpdateInfo
import com.m57.hermescontrol.data.model.InstalledCatalogAgent
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
fun AgentCatalogInstallDialog(
    entry: AgentCatalogEntry,
    modelKey: CatalogModelKey?,
    isInstalling: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (profileName: String, displayName: String?, copyModelKey: Boolean) -> Unit,
) {
    var profileName by remember(entry.name) { mutableStateOf(entry.name) }
    var displayName by remember(entry.name) { mutableStateOf(entry.effectiveTitle) }
    var copyModelKey by remember(entry.name) { mutableStateOf(false) }

    val trimmed = profileName.trim()
    val nameError =
        when {
            trimmed.isEmpty() -> {
                null
            }

            trimmed.equals("default", ignoreCase = true) -> {
                stringResource(R.string.agents_catalog_install_default_forbidden)
            }

            else -> {
                validateProfileName(trimmed)
            }
        }
    val canSubmit = !isInstalling && trimmed.isNotEmpty() && nameError == null

    AlertDialog(
        onDismissRequest = { if (!isInstalling) onDismiss() },
        title = { Text(stringResource(R.string.agents_catalog_install_title, entry.effectiveTitle)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (entry.description.isNotBlank()) {
                    Text(
                        text = entry.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    label = { Text(stringResource(R.string.agents_catalog_install_name_label)) },
                    singleLine = true,
                    enabled = !isInstalling,
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { if (it.length <= 64) displayName = it },
                    label = { Text(stringResource(R.string.agents_catalog_install_display_name_label)) },
                    singleLine = true,
                    enabled = !isInstalling,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (modelKey != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = copyModelKey,
                            onCheckedChange = { copyModelKey = it },
                            enabled = !isInstalling,
                        )
                        Text(
                            text =
                                modelKey.name?.takeIf { it.isNotBlank() }?.let { keyName ->
                                    stringResource(R.string.agents_catalog_install_copy_key_named, keyName)
                                } ?: stringResource(R.string.agents_catalog_install_copy_key),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(trimmed, displayName.trim().takeIf { it.isNotEmpty() }, copyModelKey) },
                enabled = canSubmit,
            ) {
                if (isInstalling) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.agents_catalog_install_confirm))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isInstalling) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
fun AgentCatalogDetailDialog(
    entry: AgentCatalogEntry?,
    installedAgent: InstalledCatalogAgent?,
    setup: CatalogSetupResponse?,
    isLoadingSetup: Boolean,
    setupError: String?,
    busyPluginName: String?,
    isUpdating: Boolean,
    onDismiss: () -> Unit,
    onRetrySetup: () -> Unit,
    onInstall: (() -> Unit)?,
    onApprovePlugin: (CatalogPluginReport, expectedToken: String?) -> Unit,
    onCheckPlugin: (CatalogPluginReport, phase: String, expectedToken: String?) -> Unit,
    onApplyUpdate: (expectedToken: String, keepRunning: List<String>, acceptSource: Boolean) -> Unit,
) {
    val title = entry?.effectiveTitle ?: installedAgent?.effectiveTitle.orEmpty()
    val tier = entry?.tier ?: installedAgent?.tier ?: "community"
    val installedName = installedAgent?.name

    AlertDialog(
        onDismissRequest = { if (!isUpdating && busyPluginName == null) onDismiss() },
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                )
                AgentTierBadge(tier = tier)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AgentDetailOverview(entry = entry, installedAgent = installedAgent, setup = setup)

                AgentDetailSetupContent(
                    installedName = installedName,
                    setup = setup,
                    isLoadingSetup = isLoadingSetup,
                    setupError = setupError,
                    busyPluginName = busyPluginName,
                    isUpdating = isUpdating,
                    onRetrySetup = onRetrySetup,
                    onApprovePlugin = onApprovePlugin,
                    onCheckPlugin = onCheckPlugin,
                    onApplyUpdate = onApplyUpdate,
                )
            }
        },
        confirmButton = {
            if (onInstall != null && entry != null && !entry.needsNewerHermes) {
                Button(onClick = onInstall) {
                    Text(
                        stringResource(
                            if (installedName == null) {
                                R.string.agents_catalog_action_install
                            } else {
                                R.string.agents_catalog_action_install_copy
                            },
                        ),
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isUpdating && busyPluginName == null) {
                Text(stringResource(R.string.agents_catalog_close))
            }
        },
    )
}

@Composable
private fun AgentDetailSetupContent(
    installedName: String?,
    setup: CatalogSetupResponse?,
    isLoadingSetup: Boolean,
    setupError: String?,
    busyPluginName: String?,
    isUpdating: Boolean,
    onRetrySetup: () -> Unit,
    onApprovePlugin: (CatalogPluginReport, expectedToken: String?) -> Unit,
    onCheckPlugin: (CatalogPluginReport, phase: String, expectedToken: String?) -> Unit,
    onApplyUpdate: (expectedToken: String, keepRunning: List<String>, acceptSource: Boolean) -> Unit,
) {
    if (isLoadingSetup && setup == null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
                text = stringResource(R.string.agents_catalog_setup_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    if (setupError != null && setup == null) {
        Text(
            text = setupError,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        OutlinedButton(onClick = onRetrySetup) {
            Text(stringResource(R.string.agents_catalog_setup_retry))
        }
        return
    }
    if (setup == null) return

    setup.updateError?.takeIf { it.isNotBlank() }?.let { updateErr ->
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = updateErr,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    if (installedName != null && setup.update != null) {
        AgentUpdateSection(
            update = setup.update,
            busyPluginName = busyPluginName,
            isUpdating = isUpdating,
            onApprovePlugin = { plugin -> onApprovePlugin(plugin, setup.update.token) },
            onCheckPlugin = { plugin, phase -> onCheckPlugin(plugin, phase, setup.update.token) },
            onApplyUpdate = onApplyUpdate,
        )
    }

    if (setup.plugins.isNotEmpty()) {
        HorizontalDivider()
        Text(
            text = stringResource(R.string.agents_catalog_detail_plugins),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        setup.plugins.forEach { plugin ->
            AgentPluginRow(
                plugin = plugin,
                isInstalledCopy = installedName != null,
                isBusy = busyPluginName == plugin.name,
                onApprove = { onApprovePlugin(plugin, null) },
                onCheck = { phase -> onCheckPlugin(plugin, phase, null) },
            )
        }
    }

    if (setup.requirements.isNotEmpty()) {
        HorizontalDivider()
        Text(
            text = stringResource(R.string.agents_catalog_detail_requirements),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        setup.requirements.forEach { req ->
            AgentRequirementRow(requirement = req)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentDetailOverview(
    entry: AgentCatalogEntry?,
    installedAgent: InstalledCatalogAgent?,
    setup: CatalogSetupResponse?,
) {
    val description = entry?.description?.takeIf { it.isNotBlank() } ?: installedAgent?.description.orEmpty()
    if (description.isNotBlank()) {
        Text(text = description, style = MaterialTheme.typography.bodyMedium)
    }

    installedAgent?.recalled?.takeIf { it.isNotBlank() }?.let { reason ->
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    entry?.job?.takeIf { it.isNotBlank() }?.let { job ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.agents_catalog_detail_job),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(text = job, style = MaterialTheme.typography.bodySmall)
        }
    }

    entry?.notMyJob?.takeIf { it.isNotBlank() }?.let { outOfScope ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.agents_catalog_detail_not_my_job),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = outOfScope,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    val toolsets = setup?.toolsets ?: entry?.toolsets.orEmpty()
    if (toolsets.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.agents_catalog_detail_toolsets),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                toolsets.forEach { toolset ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = toolset,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }

    if (entry != null && entry.routines.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.agents_catalog_detail_routines),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            entry.routines.forEach { routine ->
                Text(
                    text = "• ${routine.name} (${routine.schedule})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AgentUpdateSection(
    update: CatalogUpdateInfo,
    busyPluginName: String?,
    isUpdating: Boolean,
    onApprovePlugin: (CatalogPluginReport) -> Unit,
    onCheckPlugin: (CatalogPluginReport, phase: String) -> Unit,
    onApplyUpdate: (expectedToken: String, keepRunning: List<String>, acceptSource: Boolean) -> Unit,
) {
    var acceptSource by remember(update.token) { mutableStateOf(false) }
    val keepRunningMap = remember(update.token) { mutableStateMapOf<String, Boolean>() }

    HorizontalDivider()
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text =
                    stringResource(
                        R.string.agents_catalog_detail_update_heading,
                        update.installedVersion,
                        update.version,
                    ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            UpdateBulletList(
                heading = stringResource(R.string.agents_catalog_detail_update_changes),
                items = update.changes,
            )
            UpdateBulletList(
                heading = stringResource(R.string.agents_catalog_detail_update_conflicts),
                items = update.conflicts,
                isError = true,
            )
            UpdateBulletList(
                heading = stringResource(R.string.agents_catalog_detail_update_preserved),
                items = update.preserved,
            )

            update.sourceChange?.let { src ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = acceptSource,
                        onCheckedChange = { acceptSource = it },
                        enabled = !isUpdating,
                    )
                    Text(
                        text =
                            stringResource(
                                R.string.agents_catalog_detail_update_accept_source,
                                src.old,
                                src.new,
                            ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            update.routines.filter { it.canKeep }.forEach { routine ->
                val checked = keepRunningMap[routine.id] == true
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { keepRunningMap[routine.id] = it },
                        enabled = !isUpdating,
                    )
                    Text(
                        text = stringResource(R.string.agents_catalog_detail_update_keep_routine, routine.name),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (update.plugins.isNotEmpty()) {
                update.plugins.forEach { plugin ->
                    AgentPluginRow(
                        plugin = plugin,
                        isInstalledCopy = true,
                        isBusy = busyPluginName == plugin.name,
                        onApprove = { onApprovePlugin(plugin) },
                        onCheck = { phase -> onCheckPlugin(plugin, phase) },
                    )
                }
            }

            val canApply =
                update.canApply &&
                    !isUpdating &&
                    busyPluginName == null &&
                    (update.sourceChange == null || acceptSource)
            Button(
                onClick = {
                    val kept = keepRunningMap.filterValues { it }.keys.toList()
                    onApplyUpdate(update.token, kept, acceptSource)
                },
                enabled = canApply,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isUpdating) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.agents_catalog_detail_update_apply))
                }
            }
        }
    }
}

@Composable
private fun UpdateBulletList(
    heading: String,
    items: List<String>,
    isError: Boolean = false,
) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = heading,
            style = MaterialTheme.typography.labelMedium,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
        items.forEach { item ->
            Text(
                text = "• $item",
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentPluginRow(
    plugin: CatalogPluginReport,
    isInstalledCopy: Boolean,
    isBusy: Boolean,
    onApprove: () -> Unit,
    onCheck: (phase: String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = plugin.effectiveTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                RequirementStatusBadge(
                    status = if (plugin.ready) "ready" else "needs_setup",
                    labelOverride = plugin.status.takeIf { it.isNotBlank() && !plugin.ready },
                )
            }

            if (plugin.missingEnv.isNotEmpty()) {
                Text(
                    text = "Missing env: ${plugin.missingEnv.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (plugin.pendingCapabilities.isNotEmpty()) {
                plugin.pendingCapabilities.forEach { cap ->
                    val desc = plugin.pendingCapabilityDescriptions[cap]
                    Text(
                        text = if (desc.isNullOrBlank()) "• $cap" else "• $cap: $desc",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isInstalledCopy && !plugin.ready) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (plugin.pendingCapabilities.isNotEmpty()) {
                        Button(onClick = onApprove, enabled = !isBusy) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Text(stringResource(R.string.agents_catalog_detail_plugin_approve))
                            }
                        }
                    } else {
                        OutlinedButton(onClick = { onCheck("prepare") }, enabled = !isBusy) {
                            Text(stringResource(R.string.agents_catalog_detail_plugin_prepare))
                        }
                        OutlinedButton(onClick = { onCheck("verify") }, enabled = !isBusy) {
                            Text(stringResource(R.string.agents_catalog_detail_plugin_verify))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentRequirementRow(requirement: CatalogRequirement) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${requirement.effectiveTitle} (${requirement.kind})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                RequirementStatusBadge(status = requirement.status)
            }
            if (requirement.description.isNotBlank()) {
                Text(
                    text = requirement.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val endpoint =
                requirement.url?.takeIf { it.isNotBlank() }
                    ?: requirement.command?.takeIf { it.isNotBlank() }?.let { cmd ->
                        (listOf(cmd) + requirement.args).joinToString(" ")
                    }
            if (!endpoint.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = endpoint,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RequirementStatusBadge(
    status: String,
    labelOverride: String? = null,
) {
    val containerColor =
        when (status) {
            "ready" -> MaterialTheme.colorScheme.secondaryContainer
            "needs_setup" -> MaterialTheme.colorScheme.errorContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val contentColor =
        when (status) {
            "ready" -> MaterialTheme.colorScheme.onSecondaryContainer
            "needs_setup" -> MaterialTheme.colorScheme.onErrorContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    val label =
        labelOverride ?: when (status) {
            "ready" -> stringResource(R.string.agents_catalog_status_ready)
            "needs_setup" -> stringResource(R.string.agents_catalog_status_needs_setup)
            else -> stringResource(R.string.agents_catalog_status_unknown)
        }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
