package com.m57.hermescontrol.ui.model.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.model.FallbackProviderEntry
import com.m57.hermescontrol.data.model.FallbackProvidersConfig
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.formatFallbackResetSeconds
import com.m57.hermescontrol.data.model.parseFallbackResetSeconds
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
internal fun FallbackModelsDialog(
    config: FallbackProvidersConfig,
    providers: List<ModelProvider>,
    pinnedModels: List<PinnedModel>,
    catalogLoading: Boolean,
    busy: Boolean,
    onPinToggle: (provider: String, model: String) -> Unit,
    onSave: (FallbackProvidersConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var entries by remember(config) { mutableStateOf(config.entries) }
    var resetSecondsText by remember(config) {
        mutableStateOf(
            if (config.minSwitchResetSeconds == 0.0) {
                ""
            } else {
                formatFallbackResetSeconds(config.minSwitchResetSeconds)
            },
        )
    }
    var showAddPicker by remember { mutableStateOf(false) }
    var replaceIndex by remember { mutableStateOf<Int?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var duplicateNotice by remember { mutableStateOf(false) }

    val parsedResetSeconds = remember(resetSecondsText) { parseFallbackResetSeconds(resetSecondsText) }
    val hasChanges =
        entries != config.entries ||
            (parsedResetSeconds != null && parsedResetSeconds != config.minSwitchResetSeconds)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.model_fallback_title)) },
        text = {
            FallbackModelsDialogBody(
                entries = entries,
                legacyEntries = config.legacyEntries,
                resetSecondsText = resetSecondsText,
                isResetSecondsError = parsedResetSeconds == null,
                duplicateNotice = duplicateNotice,
                busy = busy,
                onMoveUp = { index ->
                    if (index in 1..entries.lastIndex) {
                        val updated = entries.toMutableList()
                        val item = updated.removeAt(index)
                        updated.add(index - 1, item)
                        entries = updated
                        duplicateNotice = false
                    }
                },
                onMoveDown = { index ->
                    if (index in 0 until entries.lastIndex) {
                        val updated = entries.toMutableList()
                        val item = updated.removeAt(index)
                        updated.add(index + 1, item)
                        entries = updated
                        duplicateNotice = false
                    }
                },
                onReplace = { index ->
                    duplicateNotice = false
                    replaceIndex = index
                },
                onRemove = { index ->
                    if (index in entries.indices) {
                        entries = entries.toMutableList().apply { removeAt(index) }
                        duplicateNotice = false
                    }
                },
                onAdd = {
                    duplicateNotice = false
                    showAddPicker = true
                },
                onRequestClearAll = { showClearConfirm = true },
                onResetSecondsChange = { resetSecondsText = it },
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val resetSeconds = parsedResetSeconds ?: return@Button
                    onSave(
                        config.copy(
                            entries = entries,
                            minSwitchResetSeconds = resetSeconds,
                        ),
                    )
                },
                enabled = !busy && parsedResetSeconds != null && hasChanges,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !busy,
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.model_fallback_clear_confirm_title)) },
            text = {
                Text(
                    pluralStringResource(
                        R.plurals.model_fallback_clear_confirm_desc,
                        entries.size,
                        entries.size,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        entries = emptyList()
                        duplicateNotice = false
                        showClearConfirm = false
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                ) {
                    Text(stringResource(R.string.action_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    val activeReplaceIndex = replaceIndex
    if (showAddPicker || activeReplaceIndex != null) {
        val pickerTitle =
            if (activeReplaceIndex != null) {
                stringResource(R.string.model_fallback_picker_replace_title, activeReplaceIndex + 1)
            } else {
                stringResource(R.string.model_fallback_picker_add_title)
            }
        ModelPickerDialog(
            providers = providers,
            title = pickerTitle,
            isLoading = catalogLoading && providers.isEmpty(),
            pinnedModels = pinnedModels,
            onPinToggle = onPinToggle,
            onSelect = { provider, model ->
                val existing = activeReplaceIndex?.let { entries.getOrNull(it) }
                val candidate =
                    if (
                        existing != null &&
                        existing.provider.trim().equals(provider.trim(), ignoreCase = true) &&
                        existing.model.trim().equals(model.trim(), ignoreCase = true)
                    ) {
                        existing
                    } else {
                        FallbackProviderEntry(provider = provider, model = model)
                    }
                val duplicate =
                    entries.indices.any { idx ->
                        idx != activeReplaceIndex && entries[idx].routeKey() == candidate.routeKey()
                    }
                if (duplicate) {
                    duplicateNotice = true
                } else {
                    duplicateNotice = false
                    entries =
                        if (activeReplaceIndex != null && activeReplaceIndex in entries.indices) {
                            entries.toMutableList().apply { set(activeReplaceIndex, candidate) }
                        } else {
                            entries + candidate
                        }
                }
                showAddPicker = false
                replaceIndex = null
            },
            onDismiss = {
                showAddPicker = false
                replaceIndex = null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FallbackModelsDialogBody(
    entries: List<FallbackProviderEntry>,
    legacyEntries: List<FallbackProviderEntry>,
    resetSecondsText: String,
    isResetSecondsError: Boolean,
    duplicateNotice: Boolean,
    busy: Boolean,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onReplace: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onAdd: () -> Unit,
    onRequestClearAll: () -> Unit,
    onResetSecondsChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.model_fallback_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (legacyEntries.isNotEmpty()) {
            val legacySummary =
                legacyEntries.joinToString(", ") { entry ->
                    "${entry.provider}/${entry.model}"
                }
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        modifier = Modifier.padding(top = 2.dp).size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.model_fallback_legacy_notice, legacySummary),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        if (duplicateNotice) {
            Text(
                text = stringResource(R.string.model_fallback_duplicate_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (entries.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.model_fallback_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        } else {
            entries.forEachIndexed { index, entry ->
                FallbackEntryCard(
                    index = index,
                    total = entries.size,
                    entry = entry,
                    busy = busy,
                    onMoveUp = { onMoveUp(index) },
                    onMoveDown = { onMoveDown(index) },
                    onReplace = { onReplace(index) },
                    onRemove = { onRemove(index) },
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onAdd,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.model_fallback_action_add))
            }

            if (entries.isNotEmpty()) {
                TextButton(
                    onClick = onRequestClearAll,
                    enabled = !busy,
                    colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                ) {
                    Text(stringResource(R.string.model_fallback_action_clear_all))
                }
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        OutlinedTextField(
            value = resetSecondsText,
            onValueChange = onResetSecondsChange,
            enabled = !busy,
            singleLine = true,
            isError = isResetSecondsError,
            label = { Text(stringResource(R.string.model_fallback_min_reset_label)) },
            placeholder = { Text(stringResource(R.string.model_fallback_min_reset_placeholder)) },
            supportingText = {
                Text(
                    text =
                        stringResource(
                            if (isResetSecondsError) {
                                R.string.model_fallback_min_reset_error
                            } else {
                                R.string.model_fallback_min_reset_help
                            },
                        ),
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun FallbackEntryCard(
    index: Int,
    total: Int,
    entry: FallbackProviderEntry,
    busy: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onReplace: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.padding(top = 2.dp).size(24.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.model,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text =
                            if (entry.baseUrl != null) {
                                "${entry.provider} · ${entry.baseUrl}"
                            } else {
                                entry.provider
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HermesTooltip(stringResource(R.string.model_fallback_action_move_up)) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = !busy && index > 0,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.model_fallback_action_move_up),
                        )
                    }
                }
                HermesTooltip(stringResource(R.string.model_fallback_action_move_down)) {
                    IconButton(
                        onClick = onMoveDown,
                        enabled = !busy && index < total - 1,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.model_fallback_action_move_down),
                        )
                    }
                }
                HermesTooltip(stringResource(R.string.model_fallback_action_replace)) {
                    IconButton(
                        onClick = onReplace,
                        enabled = !busy,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.model_fallback_action_replace),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                HermesTooltip(stringResource(R.string.action_remove)) {
                    IconButton(
                        onClick = onRemove,
                        enabled = !busy,
                        colors =
                            IconButtonDefaults.iconButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.action_remove),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private val PREVIEW_FALLBACK_ENTRIES =
    listOf(
        FallbackProviderEntry(provider = "openrouter", model = "anthropic/claude-sonnet-4"),
        FallbackProviderEntry(
            provider = "openai-codex",
            model = "gpt-5.2-codex",
            baseUrl = "https://api.example.com/v1",
        ),
    )

@Composable
private fun FallbackModelsPreviewShell(
    themePreference: ThemePreference,
    entries: List<FallbackProviderEntry>,
    legacyEntries: List<FallbackProviderEntry> = emptyList(),
    resetSecondsText: String = "120",
) {
    HermesControlTheme(themePreference = themePreference) {
        Surface {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.model_fallback_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                FallbackModelsDialogBody(
                    entries = entries,
                    legacyEntries = legacyEntries,
                    resetSecondsText = resetSecondsText,
                    isResetSecondsError = false,
                    duplicateNotice = false,
                    busy = false,
                    onMoveUp = {},
                    onMoveDown = {},
                    onReplace = {},
                    onRemove = {},
                    onAdd = {},
                    onRequestClearAll = {},
                    onResetSecondsChange = {},
                )
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun FallbackModelsLightPreview() {
    FallbackModelsPreviewShell(
        themePreference = ThemePreference.LIGHT,
        entries = PREVIEW_FALLBACK_ENTRIES,
        legacyEntries = listOf(FallbackProviderEntry("anthropic", "claude-3-7-sonnet")),
    )
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun FallbackModelsDarkPreview() {
    FallbackModelsPreviewShell(
        themePreference = ThemePreference.DARK,
        entries = PREVIEW_FALLBACK_ENTRIES,
    )
}

@Preview(widthDp = 360, heightDp = 520)
@Composable
private fun FallbackModelsEmptyDarkPreview() {
    FallbackModelsPreviewShell(
        themePreference = ThemePreference.DARK,
        entries = emptyList(),
        resetSecondsText = "",
    )
}

@Preview(widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Composable
private fun FallbackModelsCompactLargeFontPreview() {
    FallbackModelsPreviewShell(
        themePreference = ThemePreference.DARK,
        entries = PREVIEW_FALLBACK_ENTRIES,
    )
}

@Preview(widthDp = 360, heightDp = 640, locale = "ar")
@Composable
private fun FallbackModelsRtlPreview() {
    FallbackModelsPreviewShell(
        themePreference = ThemePreference.DARK,
        entries = PREVIEW_FALLBACK_ENTRIES,
    )
}
