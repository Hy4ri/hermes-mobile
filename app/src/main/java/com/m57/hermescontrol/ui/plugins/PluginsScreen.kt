package com.m57.hermescontrol.ui.plugins

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.InstallDesktop
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.m57.hermescontrol.MemoryProviderDetailKey
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.PluginSurfaceKey
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.PluginCatalogEntry
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.ws.PluginAutoUpdateState
import com.m57.hermescontrol.plugins.PluginDeepLinkInbox
import com.m57.hermescontrol.plugins.PluginHostRuntime
import com.m57.hermescontrol.plugins.PluginUiPreferences
import com.m57.hermescontrol.ui.common.DetailDialog
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.ExposedDropdownField
import com.m57.hermescontrol.ui.common.ExpressiveChoiceRow
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.ManageableFilterRow
import com.m57.hermescontrol.ui.common.ManageableItemCard
import com.m57.hermescontrol.ui.common.ManageableToggle
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.StatusBadge
import com.m57.hermescontrol.ui.common.StatusBadgeType
import com.m57.hermescontrol.ui.common.StatusFilter
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.listContentPadding
import com.m57.hermescontrol.ui.common.listItemSpacing
import com.m57.hermescontrol.ui.common.toDetailRows
import com.m57.hermescontrol.ui.plugins.components.CatalogPluginsView
import com.m57.hermescontrol.ui.plugins.components.PluginDetailDialog
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveSwitch as Switch
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
fun PluginsActions(
    viewModel: PluginsViewModel,
    onOpenInstallSheet: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.selectedTab == PluginsTab.INSTALLED) {
        HermesIconButton(
            imageVector = Icons.Default.InstallDesktop,
            label = stringResource(R.string.plugins_install_heading),
            onClick = onOpenInstallSheet,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsBody(
    viewModel: PluginsViewModel,
    showInstallSheet: Boolean,
    onDismissInstallSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var query by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf(StatusFilter.ALL) }
    var showDetail by remember { mutableStateOf<PluginInfo?>(null) }
    var showCatalogDetail by remember { mutableStateOf<PluginCatalogEntry?>(null) }

    val filteredPlugins =
        remember(query, statusFilter, state.plugins) {
            state.plugins.filter { plugin ->
                statusFilter.matches(plugin.enabled) &&
                    (
                        plugin.name.contains(query, ignoreCase = true) ||
                            plugin.description?.contains(query, ignoreCase = true) == true
                    )
            }
        }

    val filteredCatalogEntries =
        remember(
            state.catalogEntries,
            state.defaultCatalogPluginNames,
            state.catalogQuery,
            state.catalogTierFilter,
        ) {
            state.catalogEntries.filter { entry ->
                val isPreinstalledDefault =
                    entry.name.trim().lowercase() in state.defaultCatalogPluginNames
                val matchesQuery =
                    state.catalogQuery.isBlank() ||
                        entry.displayName.contains(state.catalogQuery, ignoreCase = true) ||
                        entry.description?.contains(state.catalogQuery, ignoreCase = true) == true ||
                        entry.maintainer?.contains(state.catalogQuery, ignoreCase = true) == true ||
                        entry.capabilities?.providesTools?.any {
                            it.contains(
                                state.catalogQuery,
                                ignoreCase = true,
                            )
                        } == true

                val matchesTier =
                    state.catalogTierFilter == null ||
                        entry.tier?.equals(state.catalogTierFilter, ignoreCase = true) == true

                !isPreinstalledDefault && matchesQuery && matchesTier
            }
        }

    ToastEffect(
        toastMessage =
            state.toastRes.takeIf { it != 0 }?.let { stringResource(it, *state.toastArgs.toTypedArray()) }
                ?: state.toastMessage,
        onClearToast = viewModel::clearToast,
    )

    val pendingDeepLink by PluginDeepLinkInbox.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pendingDeepLink) {
        if (pendingDeepLink != null) {
            PluginDeepLinkInbox.consume()?.let { viewModel.handleInstallDeepLink(it) }
        }
    }

    state.scanBlocked?.let { blocked ->
        AlertDialog(
            onDismissRequest = viewModel::dismissScanBlocked,
            title = { Text(stringResource(R.string.plugins_scan_blocked_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text =
                            if (blocked.result.canForceCautionScan) {
                                stringResource(R.string.plugins_scan_caution_text, blocked.name)
                            } else {
                                stringResource(R.string.plugins_scan_dangerous_text, blocked.name)
                            },
                    )
                    blocked.result.scanFindings.forEach { finding ->
                        val title =
                            finding.patternId.ifBlank {
                                finding.severity.ifBlank { "Finding" }
                            }
                        val location =
                            finding.file.takeIf { it.isNotBlank() }?.let {
                                if (finding.line > 0) "$it:${finding.line}" else it
                            }
                        val detail =
                            listOfNotNull(
                                location,
                                finding.description.takeIf { it.isNotBlank() },
                            ).joinToString(" - ")
                        Text(
                            text =
                                if (detail.isNotBlank()) {
                                    stringResource(R.string.plugins_finding_brief_detail, title, detail)
                                } else {
                                    stringResource(R.string.plugins_finding_brief, title)
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    val fallbackError =
                        blocked.result.error?.takeIf {
                            it.isNotBlank() && blocked.result.scanFindings.isEmpty()
                        }
                    fallbackError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                if (blocked.result.canForceCautionScan) {
                    Button(onClick = viewModel::confirmForceScanUpdate) {
                        Text(stringResource(R.string.plugins_scan_force_continue))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissScanBlocked) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    state.installConsent?.let { consent ->
        AlertDialog(
            onDismissRequest = viewModel::cancelPluginInstall,
            title = { Text(stringResource(R.string.plugins_install_consent_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.plugins_install_consent_text, consent.displayName))
                    consent.disclosure.declared.forEach { capability ->
                        val description = consent.disclosure.descriptions[capability]
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = capability,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!description.isNullOrBlank()) {
                                Text(
                                    text = description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    consent.warnings.forEach { warning ->
                        Text(
                            text = warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmPluginInstall,
                    enabled = !state.installBusy && state.catalogInstallingName == null,
                ) {
                    Text(stringResource(R.string.plugins_install_consent_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelPluginInstall) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    state.updateConsent?.let { consent ->
        AlertDialog(
            onDismissRequest = viewModel::cancelPluginUpdate,
            title = { Text(stringResource(R.string.plugins_update_consent_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.plugins_update_consent_text, consent.name))
                    val lines = consent.result.capabilityDelta
                    if (lines.isEmpty()) {
                        Text(consent.result.error ?: stringResource(R.string.plugins_update_consent_missing))
                    } else {
                        lines.forEach { Text(it) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmPluginUpdate, enabled = state.rowBusy == null) {
                    Text(stringResource(R.string.plugins_update_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelPluginUpdate) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    // Remove confirmation dialog
    if (state.removeConfirmPlugin != null) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelRemovePlugin() },
            title = { Text(stringResource(R.string.plugins_remove_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.plugins_remove_confirm_text,
                        state.removeConfirmPlugin ?: "",
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmRemovePlugin() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.plugins_action_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelRemovePlugin() }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        ExpressiveChoiceRow(
            options =
                listOf(
                    stringResource(R.string.plugins_tab_installed),
                    stringResource(R.string.plugins_tab_catalog),
                ),
            selectedIndex = if (state.selectedTab == PluginsTab.INSTALLED) 0 else 1,
            onSelect = { index ->
                viewModel.setTab(if (index == 0) PluginsTab.INSTALLED else PluginsTab.CATALOG)
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        )

        when (state.selectedTab) {
            PluginsTab.INSTALLED -> {
                when {
                    state.isLoading && state.plugins.isEmpty() -> {
                        SkeletonListState()
                    }

                    state.errorMessage != null && state.plugins.isEmpty() -> {
                        ErrorState(
                            message = state.errorMessage ?: "",
                            onRetry = { viewModel.loadPlugins() },
                        )
                    }

                    state.plugins.isEmpty() && state.orphanPlugins.isEmpty() -> {
                        EmptyState(
                            title = stringResource(R.string.plugins_empty_title),
                            subtitle = stringResource(R.string.plugins_empty_desc),
                            onAction = { viewModel.loadPlugins() },
                            actionLabel = stringResource(R.string.content_desc_refresh),
                        )
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = listContentPadding,
                            verticalArrangement = listItemSpacing,
                        ) {
                            // Update all + the profile's auto-update switch
                            item(key = "updates") {
                                PluginUpdatesSection(state, viewModel)
                            }

                            // Desktop SDK + Legacy Dashboard UI host status, Safe Mode, and pages
                            item(key = "plugin-ui-host") {
                                PluginUiHostSection(state = state, viewModel = viewModel)
                            }

                            // Provider selection section
                            if (state.memoryOptions.isNotEmpty() || state.contextOptions.isNotEmpty()) {
                                item(key = "providers") {
                                    ProviderSelectionSection(state, viewModel)
                                }
                            }

                            item(key = "search") {
                                ManageableFilterRow(
                                    query = query,
                                    onQueryChange = { query = it },
                                    placeholder = stringResource(R.string.plugins_search_placeholder),
                                    status = statusFilter,
                                    onStatusChange = { statusFilter = it },
                                )
                            }

                            // Plugin list
                            items(filteredPlugins, key = { it.name }) { plugin ->
                                PluginCard(
                                    plugin = plugin,
                                    state = state,
                                    viewModel = viewModel,
                                    onClick = { viewModel.openPluginDetail(plugin) },
                                )
                            }

                            // Orphan dashboard plugins section
                            if (state.orphanPlugins.isNotEmpty()) {
                                item(key = "orphan-header") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = stringResource(R.string.plugins_orphan_heading),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 8.dp),
                                    )
                                }
                                items(state.orphanPlugins, key = { "orphan-${it.name}" }) { plugin ->
                                    OrphanPluginCard(
                                        plugin = plugin,
                                        onClick = { viewModel.openPluginDetail(plugin) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            PluginsTab.CATALOG -> {
                CatalogPluginsView(
                    state = state,
                    filteredEntries = filteredCatalogEntries,
                    onQueryChange = viewModel::setCatalogQuery,
                    onTierFilterChange = viewModel::setCatalogTierFilter,
                    onInstall = { viewModel.installCatalogPlugin(it) },
                    onUpdate = { viewModel.installCatalogPlugin(it, force = true) },
                    onShowDetail = { showCatalogDetail = it },
                    onRetry = { viewModel.loadCatalog(isRefresh = true) },
                )
            }
        }
    }

    if (showInstallSheet) {
        ModalBottomSheet(
            onDismissRequest = onDismissInstallSheet,
        ) {
            InstallSection(
                state = state,
                viewModel = viewModel,
            )
        }
    }

    state.updateAllSummary?.let { summary ->
        UpdateAllSummarySheet(
            summary = summary,
            onDismiss = viewModel::dismissUpdateAllSummary,
            onReview = viewModel::reviewPluginFromSummary,
        )
    }

    state.activeDetailPlugin?.let { plugin ->
        PluginDetailDialog(
            plugin = plugin,
            agentPluginRow = state.pluginDetailRow,
            isLoading = state.isPluginDetailLoading,
            isSaving = state.isPluginDetailSaving,
            edits = state.pluginDetailEdits,
            onFieldChange = { key, value -> viewModel.setPluginDetailEdit(key, value) },
            onSaveSettings = { viewModel.savePluginSettings() },
            onDismiss = {
                showDetail = null
                viewModel.closePluginDetail()
            },
        )
    }

    showCatalogDetail?.let { entry ->
        DetailDialog(
            title = entry.displayName,
            rows = entry.toDetailRows(),
            onDismiss = { showCatalogDetail = null },
        )
    }
}

@Composable
private fun PluginUpdatesSection(
    state: PluginsUiState,
    viewModel: PluginsViewModel,
) {
    val auto = state.autoUpdate

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.plugins_updates_heading),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.plugins_update_all_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { viewModel.updateAllPlugins() },
                    enabled = !state.updateAllBusy,
                ) {
                    if (state.updateAllBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        stringResource(
                            if (state.updateAllBusy) R.string.plugins_updating_all else R.string.plugins_update_all,
                        ),
                    )
                }

                OutlinedButton(
                    onClick = { viewModel.checkUpdates() },
                    enabled = !state.checkUpdatesBusy,
                ) {
                    if (state.checkUpdatesBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.plugins_check_updates))
                }
            }

            // Hidden until the backend reports the real state; never show a guessed switch.
            if (auto != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.plugins_auto_update),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = autoUpdateHint(auto),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = auto.autoApply,
                        onCheckedChange = { viewModel.setAutoUpdate(it) },
                        enabled = !state.autoUpdateBusy,
                    )
                }
            }
        }
    }
}

@Composable
private fun autoUpdateHint(auto: PluginAutoUpdateState): String =
    when {
        auto.checkHours <= 0.0 -> stringResource(R.string.plugins_auto_update_hint_disabled)
        auto.autoApply -> stringResource(R.string.plugins_auto_update_hint_on, auto.checkHours.toInt().coerceAtLeast(1))
        else -> stringResource(R.string.plugins_auto_update_hint_off)
    }

@Composable
private fun PluginUiHostSection(
    state: PluginsUiState,
    viewModel: PluginsViewModel,
) {
    val hostSnapshot by PluginHostRuntime.snapshot.collectAsStateWithLifecycle()
    val safeMode by PluginUiPreferences.safeModeEnabled.collectAsStateWithLifecycle()
    val uiOverrides by PluginUiPreferences.pluginUiOverrides.collectAsStateWithLifecycle()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.plugins_ui_section_heading),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.plugins_ui_section_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hostSnapshot.desktopPluginsSupported) {
                    OutlinedButton(
                        onClick = { viewModel.reconcileDesktopUis() },
                        enabled = !state.reconcileDesktopBusy,
                    ) {
                        if (state.reconcileDesktopBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(stringResource(R.string.plugins_desktop_reconcile))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.plugins_safe_mode_label),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = stringResource(R.string.plugins_safe_mode_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = safeMode,
                    onCheckedChange = { PluginUiPreferences.setSafeMode(it) },
                )
            }

            if (hostSnapshot.discoveredDesktopPlugins.isNotEmpty()) {
                hostSnapshot.discoveredDesktopPlugins.forEach { desktopPlugin ->
                    val enabled =
                        uiOverrides[desktopPlugin.id]
                            ?: !desktopPlugin.isUnifiedPackageHalf
                    val loadError = hostSnapshot.loadErrors[desktopPlugin.id]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = desktopPlugin.id,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                StatusBadge(
                                    text = stringResource(R.string.plugins_desktop_half_badge),
                                    status =
                                        if (loadError != null) {
                                            StatusBadgeType.ERROR
                                        } else if (desktopPlugin.id in hostSnapshot.loadedDesktopPluginIds) {
                                            StatusBadgeType.SUCCESS
                                        } else {
                                            StatusBadgeType.NEUTRAL
                                        },
                                )
                            }
                            if (loadError != null) {
                                Text(
                                    text = loadError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        Switch(
                            checked = enabled && !safeMode,
                            enabled = !safeMode,
                            onCheckedChange = { PluginUiPreferences.setPluginUiEnabled(desktopPlugin.id, it) },
                        )
                    }
                }
            }

            val openableSurfaces =
                buildList {
                    hostSnapshot.routes.forEach { route ->
                        add(Triple("desktop", route.id, route.title))
                    }
                    hostSnapshot.panes.forEach { pane ->
                        add(Triple("desktop", pane.id, pane.title))
                    }
                    hostSnapshot.settingsPages.forEach { page ->
                        add(Triple("desktop", page.id, page.title))
                    }
                    hostSnapshot.legacyDashboardTabs.forEach { tab ->
                        add(Triple("legacy", tab.pluginName, tab.label))
                    }
                }
            if (!safeMode && openableSurfaces.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.plugins_surfaces_heading),
                    style = MaterialTheme.typography.labelLarge,
                )
                openableSurfaces.forEach { (kind, id, title) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (kind == "legacy") {
                                StatusBadge(
                                    text = stringResource(R.string.plugins_dashboard_ui_badge),
                                    status = StatusBadgeType.NEUTRAL,
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                NavigationController.navigateTo(
                                    PluginSurfaceKey(
                                        surfaceKind = kind,
                                        surfaceId = id,
                                        title = title,
                                    ),
                                )
                            },
                        ) {
                            Text(stringResource(R.string.plugins_open_ui))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateAllSummarySheet(
    summary: PluginUpdateAllSummary,
    onDismiss: () -> Unit,
    onReview: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.plugins_update_all_summary_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text =
                    stringResource(
                        R.string.plugins_update_all_summary_counts,
                        summary.updated,
                        summary.needsReview,
                        summary.failed,
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (summary.platformsRestarted.isNotEmpty()) {
                Text(
                    text =
                        stringResource(
                            R.string.plugins_platforms_restarted,
                            summary.platformsRestarted.joinToString(),
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (summary.needsReview > 0) {
                Text(
                    text = stringResource(R.string.plugins_update_all_review_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            summary.result.results.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(
                        text = updateStatusLabel(row.status),
                        status = updateStatusBadge(row.status),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = row.name, style = MaterialTheme.typography.titleSmall)
                        if (row.detail.isNotBlank()) {
                            Text(
                                text = row.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (row.isNeedsReview) {
                        TextButton(onClick = { onReview(row.name) }) {
                            Text(stringResource(R.string.plugins_action_update))
                        }
                    }
                }
            }

            if (summary.result.skipped.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.plugins_update_all_skipped),
                    style = MaterialTheme.typography.titleSmall,
                )
                summary.result.skipped.forEach { skip ->
                    Column {
                        Text(text = skip.name, style = MaterialTheme.typography.bodyMedium)
                        if (skip.reason.isNotBlank()) {
                            Text(
                                text = skip.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.common_close))
            }
        }
    }
}

@Composable
private fun updateStatusLabel(status: String): String =
    when (status) {
        "updated" -> stringResource(R.string.plugins_update_all_updated)
        "current" -> stringResource(R.string.plugins_update_all_current)
        "failed" -> stringResource(R.string.plugins_update_all_failed)
        "needs_review" -> stringResource(R.string.plugins_update_all_needs_review)
        else -> status
    }

private fun updateStatusBadge(status: String): StatusBadgeType =
    when (status) {
        "updated" -> StatusBadgeType.SUCCESS
        "failed" -> StatusBadgeType.ERROR
        "needs_review" -> StatusBadgeType.WARNING
        else -> StatusBadgeType.NEUTRAL
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderSelectionSection(
    state: PluginsUiState,
    viewModel: PluginsViewModel,
) {
    val providerDefaultsLabel = stringResource(R.string.plugins_provider_defaults)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.plugins_providers_heading),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.plugins_providers_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))

            // Memory provider dropdown
            Text(
                text = stringResource(R.string.plugins_memory_provider_label),
                style = MaterialTheme.typography.labelMedium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            ExposedDropdownField(
                label = stringResource(R.string.plugins_memory_provider_label),
                options =
                    listOf(
                        providerDefaultsLabel,
                    ) + state.memoryOptions.map { it.name },
                selectedValue =
                    if (state.isMemoryBuiltin) {
                        providerDefaultsLabel
                    } else {
                        state.memoryProvider
                    },
                onOptionSelected = { selected ->
                    if (selected == providerDefaultsLabel) {
                        viewModel.updateMemoryProvider(PluginsUiState.MEMORY_PROVIDER_BUILTIN)
                    } else {
                        viewModel.updateMemoryProvider(selected)
                    }
                },
            )

            // Manage the selected provider's config/setup (issue #783).
            if (!state.isMemoryBuiltin && state.memoryProvider.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = {
                        NavigationController.navigateTo(
                            MemoryProviderDetailKey(
                                name = state.memoryProvider,
                                label = state.memoryProvider,
                            ),
                        )
                    },
                ) {
                    Text(stringResource(R.string.plugins_memory_manage))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Context engine dropdown
            Text(
                text = stringResource(R.string.plugins_context_engine_label),
                style = MaterialTheme.typography.labelMedium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            ExposedDropdownField(
                label = stringResource(R.string.plugins_context_engine_label),
                options = listOf("compressor") + state.contextOptions.map { it.name },
                selectedValue = state.contextEngine,
                onOptionSelected = { viewModel.updateContextEngine(it) },
            )

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { viewModel.savePluginProviders() },
                enabled = !state.providerBusy,
            ) {
                if (state.providerBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(stringResource(R.string.common_save))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstallSection(
    state: PluginsUiState,
    viewModel: PluginsViewModel,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.plugins_install_heading),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.plugins_install_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = state.installUrl,
                onValueChange = { viewModel.updateInstallUrl(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.plugins_repo_placeholder)) },
                singleLine = true,
                enabled = !state.installBusy,
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = state.installForce,
                        onCheckedChange = { viewModel.updateInstallForce(it) },
                        enabled = !state.installBusy,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.plugins_force_reinstall),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = state.installEnable,
                        onCheckedChange = { viewModel.updateInstallEnable(it) },
                        enabled = !state.installBusy,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.plugins_enable_after_install),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { viewModel.installPluginFromUrl() },
                enabled = !state.installBusy && state.installUrl.isNotBlank(),
            ) {
                if (state.installBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Icon(
                        Icons.Default.InstallDesktop,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(stringResource(R.string.plugins_action_install))
            }
        }
    }
}

@Composable
internal fun PluginCard(
    plugin: PluginInfo,
    state: PluginsUiState,
    viewModel: PluginsViewModel,
    onClick: () -> Unit,
) {
    val busy = state.rowBusy == plugin.name

    val subtitleParts =
        buildList {
            plugin.version?.let { add("v$it") }
            plugin.source?.let { add(it) }
        }
    val subtitleText = subtitleParts.takeIf { it.isNotEmpty() }?.joinToString(" • ")

    ManageableItemCard(
        title = plugin.name,
        subtitle = subtitleText,
        badges = {
            StatusBadge(
                text = plugin.runtimeStatus ?: "inactive",
                status =
                    if (plugin.enabled) {
                        StatusBadgeType.SUCCESS
                    } else {
                        StatusBadgeType.WARNING
                    },
            )
            if (plugin.authRequired) {
                StatusBadge(
                    text = stringResource(R.string.plugins_auth_required),
                    status = StatusBadgeType.ERROR,
                )
            }
        },
        toggle =
            if (plugin.installed) {
                ManageableToggle(
                    checked = plugin.enabled,
                    busy = false,
                    enabled = state.rowBusy != plugin.name,
                    onCheckedChange = { viewModel.togglePlugin(plugin) },
                )
            } else {
                null
            },
        onClick = onClick,
        body = {
            Text(
                text = plugin.description ?: stringResource(R.string.plugins_no_desc),
                style = MaterialTheme.typography.bodyMedium,
            )

            // Dashboard slots
            plugin.dashboardManifest?.slots?.let { slots ->
                if (slots.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.plugins_dashboard_slots, slots.joinToString(", ")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Auth command hint
            if (plugin.authRequired && plugin.authCommand != null) {
                Text(
                    text = stringResource(R.string.plugins_auth_command_hint, plugin.authCommand),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        actions = {
            // Visibility toggle (only for active plugins with dashboard manifests)
            if (plugin.installed && plugin.hasDashboardManifest) {
                HermesTooltip(
                    label =
                        if (plugin.userHidden) {
                            stringResource(R.string.plugins_show_in_sidebar)
                        } else {
                            stringResource(R.string.plugins_hide_from_sidebar)
                        },
                ) {
                    IconButton(
                        onClick = { viewModel.togglePluginVisibility(plugin) },
                        enabled = !busy,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            if (plugin.userHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription =
                                if (plugin.userHidden) {
                                    stringResource(R.string.plugins_show_in_sidebar)
                                } else {
                                    stringResource(R.string.plugins_hide_from_sidebar)
                                },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Existing update affordance for active Git installs.
            if (plugin.installed && plugin.canUpdateGit) {
                OutlinedButton(
                    onClick = { viewModel.updatePlugin(plugin.name) },
                    enabled = !busy,
                ) {
                    Text(stringResource(R.string.plugins_action_update))
                }
            }

            // Backend-provided removability, independent of runtime enabled state.
            if (plugin.removable) {
                OutlinedButton(
                    onClick = { viewModel.requestRemovePlugin(plugin.name) },
                    enabled = !busy,
                    colors =
                        ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.plugins_action_uninstall))
                }
            }

            if (!plugin.installed) {
                Button(
                    onClick = { viewModel.activatePlugin(plugin) },
                    enabled = !busy,
                ) {
                    Text(stringResource(R.string.plugins_action_enable))
                }
            }
        },
    )
}

@Composable
private fun OrphanPluginCard(
    plugin: PluginInfo,
    onClick: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = plugin.name,
                    style = MaterialTheme.typography.titleSmall,
                )
                plugin.description?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
