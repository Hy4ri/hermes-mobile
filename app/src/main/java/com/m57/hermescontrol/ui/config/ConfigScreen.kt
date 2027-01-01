package com.m57.hermescontrol.ui.config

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.ConfigIssue
import com.m57.hermescontrol.data.model.ConfigSchemaResponse
import com.m57.hermescontrol.ui.common.ConfirmDialog
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SearchBar
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.rememberSyncedTextFieldState
import com.m57.hermescontrol.ui.common.resolvedToastMessage
import kotlinx.serialization.json.JsonElement
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    viewModel: ConfigViewModel = viewModel { ConfigViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    HermesScaffold(
        modifier = modifier,
        title = { Text(stringResource(R.string.config_screen_title)) },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
        isRefreshing = state.isLoading,
        onRefresh = { viewModel.loadAll(forceRefresh = true) },
        actions = {
            ConfigActions(viewModel = viewModel)
        },
    ) {
        ConfigBody(viewModel = viewModel)
    }
}

/**
 * Top-bar actions hook for [com.m57.hermescontrol.ui.system.SystemScreen].
 * Save lives exclusively in the single pinned bottom bar to avoid redundant Save buttons.
 */
@Composable
internal fun ConfigActions(viewModel: ConfigViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.yamlMode) {
        HermesIconButton(
            imageVector = Icons.Filled.Refresh,
            label = stringResource(R.string.config_action_reload),
            onClick = { viewModel.reloadYaml() },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConfigBody(
    modifier: Modifier = Modifier,
    viewModel: ConfigViewModel = viewModel { ConfigViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    ToastEffect(
        toastMessage = resolvedToastMessage(state.toastRes, state.toastArgs, state.toastMessage),
        onClearToast = viewModel::clearToast,
        isError = state.toastIsError,
    )

    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.isLoading && state.values == null -> {
                SkeletonListState()
            }

            state.errorMessage != null && state.values == null -> {
                ErrorState(
                    message = state.errorMessage ?: "",
                    onRetry = { viewModel.loadAll() },
                )
            }

            else -> {
                ConfigContent(
                    state = state,
                    onModeToggle = viewModel::toggleYamlMode,
                    onSearchQueryChange = viewModel::setSearchQuery,
                    onCategoryChange = viewModel::setActiveCategory,
                    onFieldChange = viewModel::updateField,
                    onResetField = viewModel::resetField,
                    onClearField = viewModel::clearField,
                    onSave = viewModel::saveConfig,
                    onDiscard = viewModel::discardChanges,
                    onYamlTextChange = viewModel::setYamlText,
                    onYamlSave = viewModel::saveYamlConfig,
                    onYamlDiscard = viewModel::discardYamlChanges,
                    onResetCategory = viewModel::resetCategoryToDefaults,
                )
            }
        }
    }
}

@Composable
internal fun ConfigContent(
    state: ConfigUiState,
    onModeToggle: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onCategoryChange: (String) -> Unit,
    onFieldChange: (String, JsonElement) -> Unit,
    onResetField: (String) -> Unit,
    onClearField: (String) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onYamlTextChange: (String) -> Unit,
    onYamlSave: () -> Unit,
    onYamlDiscard: () -> Unit,
    onResetCategory: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCategorySheet by rememberSaveable { mutableStateOf(false) }
    var showResetCategoryConfirm by rememberSaveable { mutableStateOf(false) }
    var showModeSwitchConfirm by rememberSaveable { mutableStateOf(false) }

    val categories =
        remember(state.schema, state.uncoveredPaths) {
            orderedCategories(state.schema, state.uncoveredPaths)
        }
    val activeCategoryObj =
        remember(categories, state.activeCategory) {
            categories.firstOrNull { it.id == state.activeCategory } ?: categories.firstOrNull()
        }
    val effectiveCategoryId = activeCategoryObj?.id ?: state.activeCategory
    val canResetCategory = canResetActiveCategory(state, effectiveCategoryId)
    val isBrowsingForm = !state.yamlMode && state.searchQuery.isBlank()
    val showCategoryBar = isBrowsingForm && state.schema != null && categories.isNotEmpty()

    val requestModeToggle = {
        val hasUnsaved = if (state.yamlMode) state.isYamlDirty else state.modifiedKeys.isNotEmpty()
        if (hasUnsaved) showModeSwitchConfirm = true else onModeToggle()
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Pinned top controls: search/path + mode toggle + fixed category filter row
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ConfigToolbarRow(
                yamlMode = state.yamlMode,
                path = state.path,
                isYamlDirty = state.isYamlDirty,
                searchQuery = state.searchQuery,
                onSearchQueryChange = onSearchQueryChange,
                onModeToggle = requestModeToggle,
            )

            if (showCategoryBar) {
                ConfigCategoryBar(
                    activeCategory = activeCategoryObj,
                    canResetCategory = canResetCategory,
                    isSaving = state.isSaving,
                    onOpenPicker = { showCategorySheet = true },
                    onRequestResetCategory = { showResetCategoryConfirm = true },
                )
            }
        }

        // Scrollable main content
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
        ) {
            if (state.yamlMode) {
                YAMLEditor(
                    yamlText = state.yamlText ?: "",
                    onYamlTextChange = onYamlTextChange,
                    isLoading = state.yamlIsLoading,
                )
            } else {
                FormEditor(
                    values = state.values,
                    schema = state.schema,
                    defaults = state.defaults,
                    uncoveredPaths = state.uncoveredPaths,
                    issues = state.issues,
                    isSchemaLoading = state.isSchemaLoading,
                    activeCategory = effectiveCategoryId,
                    searchQuery = state.searchQuery,
                    modifiedKeys = state.modifiedKeys,
                    onFieldChange = onFieldChange,
                    onResetField = onResetField,
                    onClearField = onClearField,
                    onSwitchToYaml = requestModeToggle,
                )
            }
        }

        ConfigBottomActionBar(
            state = state,
            onSave = onSave,
            onDiscard = onDiscard,
            onYamlSave = onYamlSave,
            onYamlDiscard = onYamlDiscard,
        )
    }

    ConfigDialogs(
        state = state,
        categories = categories,
        effectiveCategoryId = effectiveCategoryId,
        canResetCategory = canResetCategory,
        showCategorySheet = showCategorySheet,
        showResetCategoryConfirm = showResetCategoryConfirm,
        showModeSwitchConfirm = showModeSwitchConfirm,
        onDismissCategorySheet = { showCategorySheet = false },
        onSelectCategory = onCategoryChange,
        onDismissResetConfirm = { showResetCategoryConfirm = false },
        onConfirmResetCategory = {
            showResetCategoryConfirm = false
            onResetCategory(effectiveCategoryId)
        },
        onDismissModeSwitch = { showModeSwitchConfirm = false },
        onConfirmModeSwitch = {
            showModeSwitchConfirm = false
            onModeToggle()
        },
    )
}

private fun canResetActiveCategory(
    state: ConfigUiState,
    effectiveCategoryId: String,
): Boolean =
    !state.yamlMode &&
        state.searchQuery.isBlank() &&
        state.schema != null &&
        state.defaults != null &&
        effectiveCategoryId.isNotBlank() &&
        effectiveCategoryId != OTHER_CATEGORY

@Composable
private fun ConfigBottomActionBar(
    state: ConfigUiState,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onYamlSave: () -> Unit,
    onYamlDiscard: () -> Unit,
) {
    if (state.yamlMode) {
        YamlBottomBar(
            isDirty = state.isYamlDirty,
            isSaving = state.yamlIsSaving,
            onDiscard = onYamlDiscard,
            onSave = onYamlSave,
        )
    } else if (state.modifiedKeys.isNotEmpty()) {
        FormSaveBottomBar(
            modifiedCount = state.modifiedKeys.size,
            isSaving = state.isSaving,
            onDiscard = onDiscard,
            onSave = onSave,
        )
    }
}

@Composable
private fun ConfigDialogs(
    state: ConfigUiState,
    categories: List<ConfigCategory>,
    effectiveCategoryId: String,
    canResetCategory: Boolean,
    showCategorySheet: Boolean,
    showResetCategoryConfirm: Boolean,
    showModeSwitchConfirm: Boolean,
    onDismissCategorySheet: () -> Unit,
    onSelectCategory: (String) -> Unit,
    onDismissResetConfirm: () -> Unit,
    onConfirmResetCategory: () -> Unit,
    onDismissModeSwitch: () -> Unit,
    onConfirmModeSwitch: () -> Unit,
) {
    if (showCategorySheet) {
        val modifiedCountByCategory =
            remember(state.modifiedKeys, state.schema) {
                val fields = state.schema?.fields.orEmpty()
                state.modifiedKeys
                    .groupingBy { key -> fields[key]?.category ?: if (key in fields) "general" else OTHER_CATEGORY }
                    .eachCount()
            }
        ConfigCategoryPickerSheet(
            categories = categories,
            selectedCategory = effectiveCategoryId,
            modifiedCountByCategory = modifiedCountByCategory,
            onSelect = onSelectCategory,
            onDismiss = onDismissCategorySheet,
        )
    }

    if (showResetCategoryConfirm && canResetCategory) {
        val categoryLabel = formatCategoryName(effectiveCategoryId)
        ConfirmDialog(
            title = stringResource(R.string.config_reset_category_title, categoryLabel),
            message = stringResource(R.string.config_reset_category_message, categoryLabel),
            confirmText = stringResource(R.string.config_action_reset),
            isDestructive = true,
            onConfirm = onConfirmResetCategory,
            onDismiss = onDismissResetConfirm,
        )
    }

    if (showModeSwitchConfirm) {
        ConfirmDialog(
            title =
                stringResource(
                    if (state.yamlMode) R.string.config_switch_form_title else R.string.config_switch_yaml_title,
                ),
            message =
                stringResource(
                    if (state.yamlMode) R.string.config_switch_form_message else R.string.config_switch_yaml_message,
                ),
            confirmText =
                stringResource(
                    if (state.yamlMode) R.string.config_switch_form_confirm else R.string.config_switch_yaml_confirm,
                ),
            isDestructive = state.yamlMode,
            onConfirm = onConfirmModeSwitch,
            onDismiss = onDismissModeSwitch,
        )
    }
}

@Composable
private fun ConfigToolbarRow(
    yamlMode: Boolean,
    path: String?,
    isYamlDirty: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onModeToggle: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (yamlMode) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.config_yaml_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isYamlDirty) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.config_yaml_dirty_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (!path.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.config_path, path),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            SearchBar(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                placeholder = stringResource(R.string.config_search_placeholder),
                modifier = Modifier.weight(1f),
            )
        }

        OutlinedButton(
            onClick = onModeToggle,
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Icon(
                imageVector = if (yamlMode) Icons.Filled.Tune else Icons.Filled.Code,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(if (yamlMode) R.string.config_mode_form else R.string.config_mode_yaml),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ConfigCategoryBar(
    activeCategory: ConfigCategory?,
    canResetCategory: Boolean,
    isSaving: Boolean,
    onOpenPicker: () -> Unit,
    onRequestResetCategory: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val label =
            when {
                activeCategory == null -> stringResource(R.string.config_category_picker_title)
                activeCategory.isOther -> "${stringResource(R.string.config_category_other)} (${activeCategory.count})"
                else -> "${formatCategoryName(activeCategory.id)} (${activeCategory.count})"
            }

        FilterChip(
            selected = true,
            onClick = onOpenPicker,
            modifier =
                Modifier
                    .weight(1f, fill = false)
                    .heightIn(min = 48.dp),
            label = {
                Text(
                    text = label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = stringResource(R.string.config_category_selector_desc),
                )
            },
        )

        if (canResetCategory) {
            TextButton(
                onClick = onRequestResetCategory,
                enabled = !isSaving,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.config_action_reset_category),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun YAMLEditor(
    yamlText: String,
    onYamlTextChange: (String) -> Unit,
    isLoading: Boolean,
) {
    if (isLoading) {
        SkeletonListState()
        return
    }

    val textFieldState = rememberSyncedTextFieldState(yamlText, onYamlTextChange)

    OutlinedTextField(
        state = textFieldState,
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
    )
}

@Composable
private fun FormSaveBottomBar(
    modifiedCount: Int,
    isSaving: Boolean,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
) {
    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider()
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = pluralStringResource(R.plurals.config_pending_changes, modifiedCount, modifiedCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onDiscard,
                        enabled = !isSaving,
                        modifier =
                            Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.config_action_discard),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Button(
                        onClick = onSave,
                        enabled = !isSaving,
                        modifier =
                            Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Save,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.config_action_save),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YamlBottomBar(
    isDirty: Boolean,
    isSaving: Boolean,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
) {
    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider()
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDiscard,
                    enabled = isDirty && !isSaving,
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.config_action_discard), maxLines = 1)
                }
                Button(
                    onClick = onSave,
                    enabled = isDirty && !isSaving,
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Save,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.config_action_save_yaml), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun FormEditor(
    values: Map<String, JsonElement>?,
    schema: ConfigSchemaResponse?,
    defaults: Map<String, JsonElement>?,
    uncoveredPaths: List<String>,
    issues: List<ConfigIssue>,
    isSchemaLoading: Boolean,
    activeCategory: String,
    searchQuery: String,
    modifiedKeys: Set<String>,
    onFieldChange: (String, JsonElement) -> Unit,
    onResetField: (String) -> Unit,
    onClearField: (String) -> Unit,
    onSwitchToYaml: () -> Unit,
) {
    if (values == null) return

    val isSearching = searchQuery.isNotBlank()

    // Progressive-load fallback when /api/config succeeded but schema is still loading or failed
    if (schema == null) {
        SchemaFallbackList(
            values = values,
            issues = issues,
            isSchemaLoading = isSchemaLoading,
            searchQuery = searchQuery,
            onSwitchToYaml = onSwitchToYaml,
        )
        return
    }

    val rows: List<ConfigRow> =
        remember(values, schema, uncoveredPaths) {
            val covered =
                schema.fields.map { (key, field) ->
                    ConfigRow(key = key, field = field, value = values[key])
                }
            val uncovered =
                uncoveredPaths.map { dotPath ->
                    ConfigRow(key = dotPath, field = null, value = values[dotPath])
                }
            covered + uncovered
        }

    val visibleRows: List<ConfigRow> =
        remember(rows, activeCategory, searchQuery) {
            if (isSearching) {
                rows.filter { rowMatchesQuery(it, searchQuery) }
            } else {
                rows.filter { row ->
                    if (activeCategory == OTHER_CATEGORY) {
                        row.isUncovered
                    } else {
                        !row.isUncovered && row.category == activeCategory
                    }
                }
            }
        }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
    ) {
        if (issues.isNotEmpty()) {
            item(key = "issues") {
                ConfigIssuesBanner(issues = issues)
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        if (isSearching) {
            item(key = "search-meta") {
                Text(
                    text =
                        pluralStringResource(
                            R.plurals.config_search_results,
                            visibleRows.size,
                            visibleRows.size,
                        ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
        } else if (activeCategory == OTHER_CATEGORY) {
            item(key = "other-hint") {
                Text(
                    text = stringResource(R.string.config_other_readonly_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
        }

        items(visibleRows, key = { it.key }) { row ->
            ConfigFieldCard(
                row = row,
                defaultValue = defaults?.get(row.key),
                isModified = row.key in modifiedKeys,
                showCategoryChip = isSearching,
                onChange = { onFieldChange(row.key, it) },
                onReset = { onResetField(row.key) },
                onClear = { onClearField(row.key) },
            )
        }

        if (visibleRows.isEmpty()) {
            item(key = "empty") {
                Text(
                    text =
                        stringResource(
                            if (isSearching) R.string.config_empty_search else R.string.config_empty_category,
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun SchemaFallbackList(
    values: Map<String, JsonElement>,
    issues: List<ConfigIssue>,
    isSchemaLoading: Boolean,
    searchQuery: String,
    onSwitchToYaml: () -> Unit,
) {
    val entries =
        remember(values, searchQuery) {
            val q = searchQuery.trim().lowercase()
            values.entries
                .sortedBy { it.key }
                .map { (k, v) -> k to jsonText(v) }
                .filter { (k, v) ->
                    q.isEmpty() || k.lowercase().contains(q) || v.lowercase().contains(q)
                }
        }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
    ) {
        if (issues.isNotEmpty()) {
            item(key = "issues") {
                ConfigIssuesBanner(issues = issues)
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        item(key = "schema-status") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text =
                            stringResource(
                                if (isSchemaLoading) {
                                    R.string.config_schema_loading_banner
                                } else {
                                    R.string.config_schema_unavailable_banner
                                },
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (isSchemaLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        OutlinedButton(
                            onClick = onSwitchToYaml,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Code,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.config_mode_yaml))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        items(entries, key = { it.first }) { (key, valueText) ->
            ConfigReadOnlyCard(dotPath = key, valueText = valueText)
        }

        if (entries.isEmpty()) {
            item(key = "empty") {
                val emptyTextRes =
                    if (searchQuery.isNotBlank()) {
                        R.string.config_empty_search
                    } else {
                        R.string.config_empty_values
                    }
                Text(
                    text = stringResource(emptyTextRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
    }
}
