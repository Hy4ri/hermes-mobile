package com.m57.hermescontrol.ui.model

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.SettingsConnection
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SearchBar
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.localmodels.LocalModelsBody
import com.m57.hermescontrol.ui.localmodels.LocalModelsViewModel
import com.m57.hermescontrol.ui.model.components.MoaConfigDialog
import com.m57.hermescontrol.ui.model.components.ModelCapabilitySummary
import com.m57.hermescontrol.ui.model.components.ModelPickerDialog
import com.m57.hermescontrol.ui.model.components.ProviderUsageChip
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveSwitch as Switch
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

enum class ModelTab(
    @param:StringRes val labelRes: Int,
    val testTag: String,
) {
    MODELS(R.string.screen_models, "model_tab_models"),
    LOCAL(R.string.screen_local_models, "model_tab_local"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    initialTab: ModelTab = ModelTab.MODELS,
    viewModel: ModelViewModel = viewModel { ModelViewModel() },
    localModelsViewModel: LocalModelsViewModel = viewModel { LocalModelsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val localState by localModelsViewModel.uiState.collectAsStateWithLifecycle()
    val dataScope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
    val tabState = rememberSaveableStateHolder()
    var expandedProviderSlug by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }

    var scopeInitialized by remember { mutableStateOf(false) }
    var activeScope by remember { mutableStateOf<DataScope?>(null) }
    var localLoaded by remember { mutableStateOf(false) }

    val filteredProviders =
        remember(query, state.providers) {
            state.providers.filter { provider ->
                provider.name.contains(query, ignoreCase = true) ||
                    provider.slug.contains(query, ignoreCase = true) ||
                    provider.models.orEmpty().any { model ->
                        model.contains(query, ignoreCase = true)
                    }
            }
        }

    LaunchedEffect(Unit) {
        viewModel.loadAll()
    }

    LaunchedEffect(dataScope, selectedTab) {
        if (!scopeInitialized || activeScope != dataScope) {
            scopeInitialized = true
            activeScope = dataScope
            localLoaded = false
            localModelsViewModel.clearScopeOwnedState()
        }
        if (selectedTab == ModelTab.LOCAL && !localLoaded) {
            localLoaded = true
            localModelsViewModel.load()
        }
    }

    ToastEffect(toastMessage = state.toastMessage, onClearToast = viewModel::clearToast)

    val isRefreshing =
        when (selectedTab) {
            ModelTab.MODELS -> state.isLoading || state.catalogLoading
            ModelTab.LOCAL -> localState.isLoading
        }

    val onRefresh: () -> Unit = {
        when (selectedTab) {
            ModelTab.MODELS -> viewModel.loadAll(refresh = true)
            ModelTab.LOCAL -> localModelsViewModel.load()
        }
    }

    ModelChrome(
        selectedTab = selectedTab,
        onSelectTab = { selectedTab = it },
        onOpenDrawer = onOpenDrawer,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
    ) {
        tabState.SaveableStateProvider(selectedTab.name) {
            when (selectedTab) {
                ModelTab.LOCAL -> {
                    LocalModelsBody(
                        viewModel = localModelsViewModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                ModelTab.MODELS -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        ShowUnconfiguredProvidersToggle(
                            checked = state.showUnconfiguredProviders,
                            onCheckedChange = viewModel::setShowUnconfiguredProviders,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        when {
                            state.isLoading && state.mainModelProvider.isEmpty() && state.providers.isEmpty() &&
                                state.pinnedModels.isEmpty() -> {
                                SkeletonListState()
                            }

                            state.errorMessage != null &&
                                state.providers.isEmpty() &&
                                state.mainModelProvider.isEmpty() &&
                                state.pinnedModels.isEmpty() -> {
                                ErrorState(
                                    message = state.errorMessage ?: "",
                                    onRetry = { viewModel.loadAll() },
                                )
                            }

                            !state.isLoading &&
                                !state.catalogLoading &&
                                state.providers.isEmpty() &&
                                state.mainModelProvider.isEmpty() &&
                                state.pinnedModels.isEmpty() -> {
                                EmptyState(
                                    title = stringResource(R.string.model_empty_title),
                                    subtitle = stringResource(R.string.model_empty_desc),
                                    actionLabel = stringResource(R.string.empty_action_configure_model),
                                    onAction = { NavigationController.navigateTo(SettingsConnection) },
                                )
                            }

                            else -> {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding =
                                        PaddingValues(
                                            start = 16.dp,
                                            end = 16.dp,
                                            top = 0.dp,
                                            bottom = 16.dp,
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    // ── Model Settings Card ──
                                    item {
                                        ModelSettingsSection(
                                            mainProvider = state.mainModelProvider,
                                            mainModel = state.mainModelModel,
                                            auxTasks = state.auxTasks,
                                            moaEnabled = state.moaConfig != null,
                                            moaSummary =
                                                state.moaConfig?.let { mc ->
                                                    val shortAgg = shortModelName(mc.aggregator.model)
                                                    "${mc.reference_models.size} ref · ${mc.aggregator.provider}/$shortAgg"
                                                } ?: "",
                                            onSetMainModel = { viewModel.openMainModelPicker() },
                                            onConfigureAux = { viewModel.openAuxDialog() },
                                            onConfigureMoa = { viewModel.openMoaDialog() },
                                        )
                                    }

                                    // ── Search Bar ──
                                    item {
                                        SearchBar(
                                            query = query,
                                            onQueryChange = { query = it },
                                            placeholder = stringResource(R.string.model_search_placeholder),
                                        )
                                    }

                                    // ── Pinned Models ──
                                    if (state.pinnedModels.isNotEmpty()) {
                                        item {
                                            var isPinnedSectionExpanded by rememberSaveable { mutableStateOf(true) }
                                            val filteredPinned =
                                                remember(query, state.pinnedModels) {
                                                    if (query.isBlank()) {
                                                        state.pinnedModels
                                                    } else {
                                                        state.pinnedModels.filter {
                                                            it.modelName.contains(query, ignoreCase = true) ||
                                                                it.providerSlug.contains(query, ignoreCase = true)
                                                        }
                                                    }
                                                }

                                            if (filteredPinned.isNotEmpty()) {
                                                PinnedSectionCard(
                                                    pinnedModels = filteredPinned,
                                                    isExpanded = isPinnedSectionExpanded,
                                                    activeProfile = state.activeProfile,
                                                    onToggleExpanded = {
                                                        isPinnedSectionExpanded =
                                                            !isPinnedSectionExpanded
                                                    },
                                                    onModelClick = {
                                                        slug,
                                                        model,
                                                        ->
                                                        viewModel.selectModel(slug, model)
                                                    },
                                                    onUnpin = { slug, model -> viewModel.unpinModel(slug, model) },
                                                )
                                            }
                                        }
                                    }

                                    // ── Provider List ──
                                    if (state.catalogLoading && state.providers.isEmpty()) {
                                        item {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 32.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                CircularProgressIndicator()
                                            }
                                        }
                                    } else {
                                        items(filteredProviders, key = { it.slug }) { provider ->
                                            val isExpanded = expandedProviderSlug == provider.slug
                                            val isCurrent = provider.is_current == true

                                            ProviderCard(
                                                provider = provider,
                                                isExpanded = isExpanded,
                                                isCurrent = isCurrent,
                                                query = query,
                                                activeProfile = state.activeProfile,
                                                pinnedModels = state.pinnedModels,
                                                onToggleExpand = {
                                                    expandedProviderSlug =
                                                        if (isExpanded) null else provider.slug
                                                },
                                                onModelClick = { slug, model ->
                                                    viewModel.selectModel(slug, model)
                                                },
                                                onPin = { slug, model ->
                                                    viewModel.pinModel(slug, model)
                                                },
                                                onUnpin = { slug, model ->
                                                    viewModel.unpinModel(slug, model)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Dialogs ──

    // Expensive model confirmation
    if (state.modelPickerConfirmMessage != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissModelPickerConfirm() },
            title = { Text(stringResource(R.string.model_expensive_title)) },
            text = { Text(state.modelPickerConfirmMessage!!) },
            confirmButton = {
                Button(onClick = { viewModel.confirmModelPickerExpensive() }) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissModelPickerConfirm() }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Main model picker dialog
    if (state.showMainModelPicker) {
        ModelPickerDialog(
            providers = state.providers,
            title = stringResource(R.string.model_set_main),
            isLoading = (state.isLoading || state.catalogLoading) && state.providers.isEmpty(),
            pinnedModels = state.pinnedModels,
            onPinToggle = { provider, model -> viewModel.togglePinModel(provider, model) },
            onSelect = { provider, model ->
                viewModel.setMainModel(provider, model)
            },
            onDismiss = { viewModel.closeMainModelPicker() },
        )
    }

    // Auxiliary tasks dialog
    if (state.showAuxDialog) {
        AuxTasksDialog(
            auxTasks = state.auxTasks,
            busy = state.modelPickerBusy,
            onSetTask = { task -> viewModel.openAuxModelPicker(task) },
            onResetAll = { viewModel.resetAllAuxTasks() },
            onDismiss = { viewModel.closeAuxDialog() },
        )
    }

    // Auxiliary model picker dialog
    if (state.showAuxModelPicker) {
        ModelPickerDialog(
            providers = state.providers,
            title = stringResource(R.string.model_set_aux, state.auxPickerTask),
            isLoading = (state.isLoading || state.catalogLoading) && state.providers.isEmpty(),
            pinnedModels = state.pinnedModels,
            onPinToggle = { provider, model -> viewModel.togglePinModel(provider, model) },
            onSelect = { provider, model ->
                viewModel.setAuxTask(state.auxPickerTask, provider, model)
            },
            onDismiss = { viewModel.closeAuxModelPicker() },
        )
    }

    // MOA config dialog
    if (state.showMoaDialog && state.moaConfig != null) {
        MoaConfigDialog(
            config = state.moaConfig!!,
            providers = state.providers,
            busy = state.modelPickerBusy,
            onSave = { viewModel.saveMoaConfig(it) },
            onDismiss = { viewModel.closeMoaDialog() },
        )
    }
}

// ────────────────────────────────────────────────────────────────────
// Model Settings Panel
// ────────────────────────────────────────────────────────────────────

@Composable
private fun ModelSettingsSection(
    mainProvider: String,
    mainModel: String,
    auxTasks: List<*>?,
    moaEnabled: Boolean,
    moaSummary: String,
    onSetMainModel: () -> Unit,
    onConfigureAux: () -> Unit,
    onConfigureMoa: () -> Unit,
) {
    val auxOverrideCount =
        auxTasks?.let { tasks ->
            tasks
                .filterIsInstance<com.m57.hermescontrol.data.model.AuxiliaryTaskAssignment>()
                .count { a -> a.provider.isNotBlank() && a.provider != "auto" }
        } ?: 0

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.model_settings),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.model_new_sessions),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Main model row
            SettingsRow(
                icon = {
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = stringResource(R.string.model_main_label),
                value = if (mainProvider.isNotBlank()) "$mainProvider · $mainModel" else "(unset)",
                actionLabel = "Change",
                onAction = onSetMainModel,
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Auxiliary tasks row
            SettingsRow(
                icon = {
                    Icon(
                        Icons.Filled.Build,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = stringResource(R.string.model_aux_tasks_label),
                value =
                    if (auxOverrideCount > 0) {
                        "$auxOverrideCount override · ${AUX_TASKS.size - auxOverrideCount} auto"
                    } else {
                        "${AUX_TASKS.size} tasks · all auto"
                    },
                actionLabel = "Configure",
                onAction = onConfigureAux,
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingsRow(
                icon = {
                    Icon(
                        Icons.Filled.Psychology,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = stringResource(R.string.model_moa_label),
                value = if (moaEnabled) moaSummary else "not loaded",
                actionLabel = "Configure",
                onAction = onConfigureMoa,
                actionEnabled = moaEnabled,
            )
        }
    }
}

@Composable
private fun SettingsRow(
    icon: @Composable () -> Unit,
    label: String,
    value: String,
    actionLabel: String,
    onAction: () -> Unit,
    actionEnabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            icon()
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        OutlinedButton(
            onClick = onAction,
            enabled = actionEnabled,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(actionLabel, style = MaterialTheme.typography.labelSmall)
        }
    }
}

// ────────────────────────────────────────────────────────────────────
// Auxiliary Tasks Dialog
// ────────────────────────────────────────────────────────────────────

@Composable
private fun AuxTasksDialog(
    auxTasks: List<com.m57.hermescontrol.data.model.AuxiliaryTaskAssignment>,
    busy: Boolean,
    onSetTask: (String) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.model_aux_tasks_title)) },
        text = {
            Column {
                Text(
                    text =
                        "Auxiliary tasks handle side-jobs like vision, session" +
                            " search, and compression. \"auto\" means use the main model.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))

                AUX_TASKS.forEach { info ->
                    val cur = auxTasks.find { it.task == info.key }
                    val isAuto = cur == null || cur.provider.isBlank() || cur.provider == "auto"

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = info.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = info.hint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text =
                                    if (isAuto) {
                                        "auto (use main model)"
                                    } else {
                                        "${cur.provider} · ${cur.model.ifBlank { "(provider default)" }}"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { onSetTask(info.key) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("Change", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onResetAll,
                    enabled = !busy,
                    colors =
                        ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.model_reset_all_auto))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

// ────────────────────────────────────────────────────────────────────
// MOA Config Dialog
// ────────────────────────────────────────────────────────────────────

// ────────────────────────────────────────────────────────────────────
// Model Picker Dialog
// ────────────────────────────────────────────────────────────────────

// ────────────────────────────────────────────────────────────────────
// Pinned Section Card — extracted from existing screen
// ────────────────────────────────────────────────────────────────────

@Composable
private fun PinnedSectionCard(
    pinnedModels: List<com.m57.hermescontrol.data.model.PinnedModel>,
    isExpanded: Boolean,
    activeProfile: com.m57.hermescontrol.data.model.ProfileInfo?,
    onToggleExpanded: () -> Unit,
    onModelClick: (String, String) -> Unit,
    onUnpin: (String, String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize().padding(bottom = 8.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            ),
        onClick = onToggleExpanded,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.model_section_pinned),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }

                HermesTooltip(stringResource(R.string.content_desc_pinned_section_toggle)) {
                    IconButton(onClick = onToggleExpanded) {
                        Icon(
                            imageVector =
                                if (isExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.content_desc_pinned_section_toggle),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    pinnedModels.forEach { pinned ->
                        val isActive =
                            activeProfile?.provider == pinned.providerSlug &&
                                activeProfile.model == pinned.modelName

                        Card(
                            onClick = { onModelClick(pinned.providerSlug, pinned.modelName) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            colors =
                                CardDefaults.cardColors(
                                    containerColor =
                                        if (isActive) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                ),
                            border =
                                BorderStroke(
                                    width = 1.dp,
                                    color =
                                        if (isActive) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                                        },
                                ),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pinned.modelName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                        color =
                                            if (isActive) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                    )
                                    Text(
                                        text = pinned.providerSlug,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (isActive) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = stringResource(R.string.content_desc_active_model),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    HermesTooltip(stringResource(R.string.content_desc_unpin_model)) {
                                        IconButton(
                                            onClick = { onUnpin(pinned.providerSlug, pinned.modelName) },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.PushPin,
                                                contentDescription = stringResource(R.string.content_desc_unpin_model),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ────────────────────────────────────────────────────────────────────
// Provider Card — extracted from existing screen
// ────────────────────────────────────────────────────────────────────

@Composable
private fun ProviderCard(
    provider: com.m57.hermescontrol.data.model.ModelProvider,
    isExpanded: Boolean,
    isCurrent: Boolean,
    query: String,
    activeProfile: com.m57.hermescontrol.data.model.ProfileInfo?,
    pinnedModels: List<com.m57.hermescontrol.data.model.PinnedModel>,
    onToggleExpand: () -> Unit,
    onModelClick: (String, String) -> Unit,
    onPin: (String, String) -> Unit,
    onUnpin: (String, String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onToggleExpand,
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (isCurrent) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = provider.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.model_label_slug, provider.slug),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ProviderUsageChip(provider, modifier = Modifier.padding(top = 4.dp))
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isCurrent) {
                        Text(
                            text = stringResource(R.string.model_status_current),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Icon(
                        imageVector =
                            if (isExpanded) {
                                Icons.Filled.KeyboardArrowUp
                            } else {
                                Icons.Filled.KeyboardArrowDown
                            },
                        contentDescription =
                            stringResource(
                                if (isExpanded) {
                                    R.string.content_desc_collapse_provider
                                } else {
                                    R.string.content_desc_expand_provider
                                },
                                provider.name,
                            ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            provider.warning?.let {
                if (it.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    Text(
                        text = stringResource(R.string.model_label_available),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )

                    val models = provider.models.orEmpty()
                    val filteredModels =
                        if (query.isBlank()) {
                            models
                        } else {
                            models.filter { it.contains(query, ignoreCase = true) }
                        }

                    if (filteredModels.isEmpty()) {
                        Text(
                            text = stringResource(R.string.model_no_models),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        filteredModels.forEach { model ->
                            val isActive =
                                activeProfile?.provider == provider.slug &&
                                    activeProfile.model == model
                            val caps = provider.capabilities?.get(model)
                            Card(
                                onClick = { onModelClick(provider.slug, model) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                colors =
                                    CardDefaults.cardColors(
                                        containerColor =
                                            if (isActive) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                                            } else {
                                                MaterialTheme.colorScheme.surface
                                            },
                                    ),
                                border =
                                    BorderStroke(
                                        width = 1.dp,
                                        color =
                                            if (isActive) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                                            },
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = model,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                            color =
                                                if (isActive) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            // Weight + wrap: a long model name grows
                                            // the row vertically instead of pushing
                                            // the check/pin buttons off-screen.
                                        )
                                        ModelCapabilitySummary(caps)
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (isActive) {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = stringResource(R.string.content_desc_active_model),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        val isPinned =
                                            pinnedModels.any {
                                                it.providerSlug == provider.slug && it.modelName == model
                                            }
                                        HermesTooltip(
                                            label =
                                                if (isPinned) {
                                                    stringResource(R.string.content_desc_unpin_model)
                                                } else {
                                                    "Pin model"
                                                },
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    if (isPinned) {
                                                        onUnpin(provider.slug, model)
                                                    } else {
                                                        onPin(provider.slug, model)
                                                    }
                                                },
                                                modifier = Modifier.size(24.dp),
                                            ) {
                                                Icon(
                                                    imageVector =
                                                        if (isPinned) {
                                                            Icons.Filled.PushPin
                                                        } else {
                                                            Icons.Outlined.PushPin
                                                        },
                                                    contentDescription =
                                                        if (isPinned) {
                                                            stringResource(R.string.content_desc_unpin_model)
                                                        } else {
                                                            "Pin model"
                                                        },
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Shorten a model name for display. */
private fun shortModelName(model: String): String {
    val parts = model.split("/")
    return parts.lastOrNull() ?: model
}

@Composable
private fun ShowUnconfiguredProvidersToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .toggleable(
                    value = checked,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                ).padding(vertical = 4.dp)
                .semantics(mergeDescendants = true) {},
    ) {
        Text(
            stringResource(R.string.model_show_unconfigured),
            style = MaterialTheme.typography.bodyMedium,
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelChrome(
    selectedTab: ModelTab,
    onSelectTab: (ModelTab) -> Unit,
    onOpenDrawer: (() -> Unit)?,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    HermesScaffold(
        modifier = modifier,
        title = { Text(stringResource(R.string.screen_models)) },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
    ) {
        Column(Modifier.fillMaxSize()) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab.ordinal,
                modifier = Modifier.fillMaxWidth().testTag("model_tabs"),
            ) {
                ModelTab.entries.forEach { tab ->
                    Tab(
                        selected = tab == selectedTab,
                        onClick = { onSelectTab(tab) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag(tab.testTag),
                        text = {
                            Text(
                                text = stringResource(tab.labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun ModelHubPreviewSample(
    themePreference: ThemePreference,
    selectedTab: ModelTab = ModelTab.MODELS,
) {
    HermesControlTheme(themePreference = themePreference) {
        Surface {
            ModelChrome(
                selectedTab = selectedTab,
                onSelectTab = {},
                onOpenDrawer = {},
                isRefreshing = false,
                onRefresh = {},
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text =
                                    if (selectedTab == ModelTab.MODELS) {
                                        "Default model"
                                    } else {
                                        "Local engine"
                                    },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text =
                                    if (selectedTab == ModelTab.MODELS) {
                                        "anthropic / claude-sonnet-4"
                                    } else {
                                        "Idle · No downloads active"
                                    },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun ModelHubLightPreview() {
    ModelHubPreviewSample(ThemePreference.LIGHT)
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun ModelHubDarkPreview() {
    ModelHubPreviewSample(ThemePreference.DARK, selectedTab = ModelTab.LOCAL)
}

@Preview(widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Composable
private fun ModelHubCompactLargeFontPreview() {
    ModelHubPreviewSample(ThemePreference.DARK, selectedTab = ModelTab.LOCAL)
}

@Preview(widthDp = 360, heightDp = 640, locale = "ar")
@Composable
private fun ModelHubRtlPreview() {
    ModelHubPreviewSample(ThemePreference.DARK, selectedTab = ModelTab.MODELS)
}

@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ShowUnconfiguredProvidersTogglePreview() {
    HermesControlTheme {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
            ) {
                ShowUnconfiguredProvidersToggle(checked = false, onCheckedChange = {})
                ShowUnconfiguredProvidersToggle(checked = true, onCheckedChange = {})
            }
        }
    }
}
