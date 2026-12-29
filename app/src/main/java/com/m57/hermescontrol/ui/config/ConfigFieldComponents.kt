package com.m57.hermescontrol.ui.config

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.applock.PrivateExposedDropdownMenu
import com.m57.hermescontrol.data.model.ConfigIssue
import com.m57.hermescontrol.ui.common.ExposedDropdownField
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.SearchBar
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import com.m57.hermescontrol.ui.common.ExpressiveSwitch as Switch

private const val MAX_SEARCHABLE_MENU_ITEMS = 50

@Composable
internal fun ConfigIssuesBanner(
    issues: List<ConfigIssue>,
    modifier: Modifier = Modifier,
) {
    if (issues.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val hasError = issues.any { it.severity.equals("error", ignoreCase = true) }
    val containerColor =
        if (hasError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        }
    val contentColor =
        if (hasError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = containerColor,
                contentColor = contentColor,
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = pluralStringResource(R.plurals.config_issues_banner_title, issues.size, issues.size),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription =
                        stringResource(
                            if (expanded) R.string.config_collapse_issues else R.string.config_expand_issues,
                        ),
                )
            }

            if (expanded) {
                HorizontalDivider(color = contentColor.copy(alpha = 0.2f))
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    issues.forEach { issue ->
                        Column {
                            Text(
                                text = issue.message,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                            )
                            if (!issue.hint.isNullOrBlank()) {
                                Text(
                                    text = issue.hint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = contentColor.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConfigCategoryPickerSheet(
    categories: List<ConfigCategory>,
    selectedCategory: String,
    modifiedCountByCategory: Map<String, Int>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    var filter by rememberSaveable { mutableStateOf("") }
    val filtered =
        remember(categories, filter) {
            if (filter.isBlank()) {
                categories
            } else {
                val q = filter.trim().lowercase()
                categories.filter {
                    it.id.lowercase().contains(q) || formatCategoryName(it.id).lowercase().contains(q)
                }
            }
        }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.config_category_picker_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(10.dp))
            SearchBar(
                query = filter,
                onQueryChange = { filter = it },
                placeholder = stringResource(R.string.config_category_search_placeholder),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(filtered, key = { it.id }) { category ->
                    val isSelected = category.id == selectedCategory
                    val modifiedCount = modifiedCountByCategory[category.id] ?: 0
                    val displayName =
                        if (category.isOther) {
                            stringResource(R.string.config_category_other)
                        } else {
                            formatCategoryName(category.id)
                        }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color =
                            if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        onSelect(category.id)
                                        onDismiss()
                                    }.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (modifiedCount > 0) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text =
                                            pluralStringResource(
                                                R.plurals.config_category_modified_count,
                                                modifiedCount,
                                                modifiedCount,
                                            ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                text = category.count.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ConfigReadOnlyCard(
    dotPath: String,
    valueText: String,
    showCategoryChip: Boolean = false,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (showCategoryChip) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = stringResource(R.string.config_category_other),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(
                text = dotPath,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.Medium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ConfigFieldCard(
    row: ConfigRow,
    defaultValue: JsonElement?,
    isModified: Boolean,
    showCategoryChip: Boolean,
    onChange: (JsonElement) -> Unit,
    onReset: () -> Unit,
    onClear: () -> Unit,
) {
    val field = row.field
    if (field == null) {
        ConfigReadOnlyCard(
            dotPath = row.key,
            valueText = row.valueText,
            showCategoryChip = showCategoryChip,
        )
        return
    }

    val rawDescription = field.description?.takeIf { it.isNotBlank() }
    val supportingDescription =
        rawDescription?.takeIf { !it.equals(row.label, ignoreCase = true) }

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (isModified) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
            ),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            ConfigFieldHeader(
                row = row,
                isModified = isModified,
                showCategoryChip = showCategoryChip,
                canReset = defaultValue != null && defaultValue != row.value,
                canClear = field.clearable && row.valueText.isNotEmpty(),
                onReset = onReset,
                onClear = onClear,
            )

            Spacer(modifier = Modifier.height(6.dp))

            when (field.type) {
                "boolean" -> {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = rawDescription ?: row.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = (row.value as? JsonPrimitive)?.booleanOrNull ?: false,
                            onCheckedChange = { onChange(JsonPrimitive(it)) },
                        )
                    }
                }

                "select" -> {
                    if (field.searchable) {
                        SearchableSelectField(
                            key = row.key,
                            label = row.label,
                            supportingDescription = supportingDescription,
                            options = field.options ?: emptyList(),
                            selectedValue = (row.value as? JsonPrimitive)?.content ?: "",
                            onOptionSelected = { onChange(JsonPrimitive(it)) },
                        )
                    } else {
                        ExposedDropdownField(
                            label = row.label,
                            options = field.options ?: emptyList(),
                            selectedValue = (row.value as? JsonPrimitive)?.content ?: "",
                            onOptionSelected = { onChange(JsonPrimitive(it)) },
                            fallbackToFirst = false,
                        )
                        if (supportingDescription != null) {
                            Text(
                                text = supportingDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }

                "number" -> {
                    NumberField(
                        key = row.key,
                        value = row.value,
                        label = row.label,
                        supportingDescription = supportingDescription,
                        onChange = onChange,
                    )
                }

                "object", "list" -> {
                    JsonField(
                        key = row.key,
                        value = row.value,
                        label = row.label,
                        supportingDescription = supportingDescription,
                        onChange = onChange,
                    )
                }

                else -> {
                    OutlinedTextField(
                        value = (row.value as? JsonPrimitive)?.content ?: "",
                        onValueChange = { onChange(JsonPrimitive(it)) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(row.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingText = supportingDescription?.let { desc -> { Text(desc) } },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfigFieldHeader(
    row: ConfigRow,
    isModified: Boolean,
    showCategoryChip: Boolean,
    canReset: Boolean,
    canClear: Boolean,
    onReset: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (showCategoryChip) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = formatCategoryName(row.category),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                Text(
                    text = row.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isModified) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )

                if (isModified) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.config_modified_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Text(
                text = row.key,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (canReset) {
            HermesIconButton(
                imageVector = Icons.Filled.Refresh,
                label = stringResource(R.string.config_reset_default),
                onClick = onReset,
            )
        }

        if (canClear) {
            HermesIconButton(
                imageVector = Icons.Filled.Clear,
                label = stringResource(R.string.config_clear_value),
                onClick = onClear,
            )
        }
    }
}

/**
 * Searchable dropdown (schema `searchable: true`, e.g. timezone's ~590 options).
 * Typing filters the menu; only a picked option (or exact match on blur) commits.
 * Renders at most [MAX_SEARCHABLE_MENU_ITEMS] matches at once so large lists stay smooth.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchableSelectField(
    key: String,
    label: String,
    supportingDescription: String?,
    options: List<String>,
    selectedValue: String,
    onOptionSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember(key) { mutableStateOf(selectedValue) }
    var hasFocus by remember { mutableStateOf(false) }
    var untouched by remember(key) { mutableStateOf(true) }

    LaunchedEffect(selectedValue) {
        if (!hasFocus) {
            query = selectedValue
            untouched = true
        }
    }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { newText ->
                if (untouched && query == selectedValue && newText.startsWith(selectedValue)) {
                    query = newText.removePrefix(selectedValue)
                } else {
                    query = newText
                }
                untouched = false
                expanded = true
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                    .onFocusChanged {
                        hasFocus = it.isFocused
                        if (!it.isFocused) {
                            untouched = true
                            if (query in options && query != selectedValue) {
                                onOptionSelected(query)
                            } else {
                                query = selectedValue
                            }
                        }
                    },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingText = supportingDescription?.let { desc -> { Text(desc) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
        )

        PrivateExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            val filtered =
                remember(options, query) {
                    if (query.isBlank()) {
                        options
                    } else {
                        options.filter { it.contains(query, ignoreCase = true) }
                    }
                }
            if (filtered.isEmpty()) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.config_no_matches),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onClick = {},
                )
            } else {
                val visible = filtered.take(MAX_SEARCHABLE_MENU_ITEMS)
                visible.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            query = option
                            onOptionSelected(option)
                            expanded = false
                        },
                    )
                }
                if (filtered.size > visible.size) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text =
                                    stringResource(
                                        R.string.config_searchable_truncated,
                                        visible.size,
                                        filtered.size,
                                    ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        enabled = false,
                        onClick = {},
                    )
                }
            }
        }
    }
}

/**
 * Number editor with local text state. Commits only valid numeric input, and preserves
 * invalid drafts on blur with a visible error message instead of silently reverting them.
 */
@Composable
private fun NumberField(
    key: String,
    value: JsonElement?,
    label: String,
    supportingDescription: String?,
    onChange: (JsonElement) -> Unit,
) {
    val externalText = (value as? JsonPrimitive)?.content ?: ""
    var text by remember(key) { mutableStateOf(externalText) }
    var lastExternalText by remember(key) { mutableStateOf(externalText) }
    var hasFocus by remember { mutableStateOf(false) }

    LaunchedEffect(externalText) {
        if (externalText != lastExternalText) {
            lastExternalText = externalText
            if (!hasFocus) {
                text = externalText
            }
        }
    }

    val isInvalid = text.isNotEmpty() && text.toDoubleOrNull() == null

    OutlinedTextField(
        value = text,
        onValueChange = { newText ->
            text = newText
            newText.toDoubleOrNull()?.let { doubleVal ->
                val primitive =
                    if (doubleVal == doubleVal.toLong().toDouble()) {
                        JsonPrimitive(doubleVal.toLong())
                    } else {
                        JsonPrimitive(doubleVal)
                    }
                lastExternalText = primitive.content
                onChange(primitive)
            }
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .onFocusChanged { hasFocus = it.isFocused },
        isError = isInvalid,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingText =
            when {
                isInvalid -> {
                    { Text(stringResource(R.string.config_invalid_number)) }
                }

                supportingDescription != null -> {
                    { Text(supportingDescription) }
                }

                else -> {
                    null
                }
            },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        shape = RoundedCornerShape(8.dp),
    )
}

/**
 * Object/list JSON editor with local text state. Commits only valid JSON;
 * keeps invalid input and its error indicator visible until corrected or externally reset.
 */
@Composable
private fun JsonField(
    key: String,
    value: JsonElement?,
    label: String,
    supportingDescription: String?,
    onChange: (JsonElement) -> Unit,
) {
    val canonical = value?.let(::jsonText) ?: ""
    val textFieldState = remember(key) { TextFieldState(canonical) }
    var lastExternalCanonical by remember(key) { mutableStateOf(canonical) }
    var hasFocus by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }

    LaunchedEffect(canonical) {
        if (canonical != lastExternalCanonical) {
            lastExternalCanonical = canonical
            if (!hasFocus && textFieldState.text.toString() != canonical) {
                textFieldState.edit { replace(0, length, canonical) }
                invalid = false
            }
        }
    }

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }
            .collect { newText ->
                val parsed = runCatching { Json.parseToJsonElement(newText) }.getOrNull()
                invalid = newText.isNotBlank() && parsed == null
                if (parsed != null && newText.isNotBlank() && parsed != value) {
                    lastExternalCanonical = jsonText(parsed)
                    onChange(parsed)
                }
            }
    }

    OutlinedTextField(
        state = textFieldState,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp)
                .onFocusChanged { hasFocus = it.isFocused },
        isError = invalid,
        supportingText =
            when {
                invalid -> {
                    { Text(stringResource(R.string.config_invalid_json)) }
                }

                supportingDescription != null -> {
                    { Text(supportingDescription) }
                }

                else -> {
                    null
                }
            },
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3),
    )
}
