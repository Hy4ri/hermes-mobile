package com.m57.hermescontrol.ui.model.components

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.model.AuxiliaryTaskAssignment
import com.m57.hermescontrol.data.model.EffectiveAuxiliaryRoute
import com.m57.hermescontrol.data.model.ModelCapabilities
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.ReasoningEffortUpdate
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.model.computeReasoningEffortUpdate
import com.m57.hermescontrol.ui.model.normalizeAuxReasoningEffort
import com.m57.hermescontrol.ui.model.resolveAuxTaskInfo
import com.m57.hermescontrol.ui.model.resolveAuxTaskLabel
import com.m57.hermescontrol.ui.model.supportedAuxReasoningEfforts
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
internal fun AuxTasksDialog(
    auxTasks: List<AuxiliaryTaskAssignment>,
    busy: Boolean,
    onEditTask: (String) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.model_aux_tasks_title)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.model_aux_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (auxTasks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.model_aux_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp),
                    ) {
                        itemsIndexed(
                            items = auxTasks,
                            key = { _, item -> item.task },
                        ) { index, task ->
                            AuxTaskRow(
                                task = task,
                                allTasks = auxTasks,
                                enabled = !busy,
                                onEdit = { onEditTask(task.task) },
                            )
                            if (index < auxTasks.lastIndex) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onResetAll,
                        enabled = !busy,
                        colors =
                            ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.model_reset_all_auto))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun AuxTaskRow(
    task: AuxiliaryTaskAssignment,
    allTasks: List<AuxiliaryTaskAssignment>,
    enabled: Boolean,
    onEdit: () -> Unit,
) {
    val info = remember(task) { resolveAuxTaskInfo(task) }
    val routeLine = auxTaskRouteLine(task = task, allTasks = allTasks)
    val effortValue = normalizeAuxReasoningEffort(task.reasoning_effort)
    val effortLabel = effortValue.takeIf { it.isNotEmpty() }?.let { auxEffortDisplayLabel(it) }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onEdit)
                .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = info.label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            if (info.hint.isNotEmpty()) {
                Text(
                    text = info.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = routeLine,
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (task.isAuto) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
            )
            if (effortLabel != null) {
                Text(
                    text = stringResource(R.string.model_aux_reasoning_label, effortLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        OutlinedButton(
            onClick = onEdit,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                text = stringResource(R.string.model_aux_edit_action),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
internal fun AuxTaskEditDialog(
    task: AuxiliaryTaskAssignment,
    allTasks: List<AuxiliaryTaskAssignment>,
    providers: List<ModelProvider>,
    providersLoading: Boolean,
    pinnedModels: List<PinnedModel>,
    busy: Boolean,
    onPinToggle: (provider: String, model: String) -> Unit,
    onSave: (provider: String, model: String, reasoningEffort: ReasoningEffortUpdate) -> Unit,
    onDismiss: () -> Unit,
) {
    val info = remember(task) { resolveAuxTaskInfo(task) }
    val initialProvider = if (task.isAuto) "auto" else task.provider.trim()
    val initialModel = if (task.isAuto) "" else task.model.trim()
    val initialEffort = normalizeAuxReasoningEffort(task.reasoning_effort)

    var draftProvider by remember(task) { mutableStateOf(initialProvider) }
    var draftModel by remember(task) { mutableStateOf(initialModel) }
    var draftEffort by remember(task) { mutableStateOf(initialEffort) }
    var showModelPicker by remember { mutableStateOf(false) }

    val draftIsAuto = draftProvider.isBlank() || draftProvider.equals("auto", ignoreCase = true)
    val inheritBaseLabel =
        task.inherit_from?.takeIf { it.isNotBlank() }?.let { resolveAuxTaskLabel(allTasks, it) }

    val effortOptions =
        remember(draftEffort, draftProvider, draftModel, providers) {
            supportedAuxReasoningEfforts(
                currentEffort = draftEffort,
                provider = draftProvider,
                model = draftModel,
                providers = providers,
            )
        }

    val effortUpdate = computeReasoningEffortUpdate(initialEffort, draftEffort)
    val modelChanged =
        !draftProvider.equals(initialProvider, ignoreCase = true) ||
            draftModel != initialModel
    val hasChanges = modelChanged || effortUpdate != ReasoningEffortUpdate.Unchanged

    val draftRouteLabel =
        if (draftIsAuto) {
            if (inheritBaseLabel != null) {
                stringResource(R.string.model_aux_inherits_from, inheritBaseLabel)
            } else {
                stringResource(R.string.model_aux_auto_use_main)
            }
        } else {
            val modelDisplay = draftModel.ifBlank { stringResource(R.string.model_aux_provider_default) }
            "$draftProvider · $modelDisplay"
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(text = info.label)
                if (info.hint.isNotEmpty()) {
                    Text(
                        text = info.hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(R.string.model_aux_model_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))

                OutlinedCard(
                    onClick = { if (!busy) showModelPicker = true },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint =
                                if (draftIsAuto) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                        )
                        Text(
                            text = draftRouteLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color =
                                if (draftIsAuto) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!draftIsAuto && !busy) {
                            HermesTooltip(stringResource(R.string.model_aux_clear_model)) {
                                IconButton(
                                    onClick = {
                                        draftProvider = "auto"
                                        draftModel = ""
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.model_aux_clear_model),
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                if (inheritBaseLabel != null && (!draftIsAuto || draftEffort.isNotEmpty())) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = {
                            draftProvider = "auto"
                            draftModel = ""
                            draftEffort = ""
                        },
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.model_aux_follow_base, inheritBaseLabel),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.model_aux_reasoning_effort),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                ) {
                    effortOptions.forEach { effortVal ->
                        FilterChip(
                            selected = draftEffort.equals(effortVal, ignoreCase = true),
                            onClick = {
                                if (!busy) {
                                    draftEffort = effortVal
                                }
                            },
                            label = { Text(auxEffortDisplayLabel(effortVal)) },
                            enabled = !busy,
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val targetProvider = if (draftIsAuto) "auto" else draftProvider
                    val targetModel = if (draftIsAuto) "" else draftModel
                    onSave(targetProvider, targetModel, effortUpdate)
                },
                enabled = hasChanges && !busy,
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
    )

    if (showModelPicker) {
        ModelPickerDialog(
            providers = providers,
            title = stringResource(R.string.model_set_aux, info.label),
            isLoading = providersLoading && providers.isEmpty(),
            pinnedModels = pinnedModels,
            onPinToggle = onPinToggle,
            showUseDefaultOption = true,
            useDefaultEnabled = !draftIsAuto,
            onUseDefault = {
                draftProvider = "auto"
                draftModel = ""
                showModelPicker = false
            },
            onSelect = { provider, model ->
                draftProvider = provider
                draftModel = model
                val nextSupported =
                    supportedAuxReasoningEfforts(
                        currentEffort = "",
                        provider = provider,
                        model = model,
                        providers = providers,
                    )
                if (draftEffort.isNotEmpty() && nextSupported.none { it.equals(draftEffort, ignoreCase = true) }) {
                    draftEffort = ""
                }
                showModelPicker = false
            },
            onDismiss = { showModelPicker = false },
        )
    }
}

@Composable
private fun auxTaskRouteLine(
    task: AuxiliaryTaskAssignment,
    allTasks: List<AuxiliaryTaskAssignment>,
): String {
    val providerDefault = stringResource(R.string.model_aux_provider_default)
    val autoUseMain = stringResource(R.string.model_aux_auto_use_main)
    if (!task.isAuto) {
        val base = "${task.provider} · ${task.model.ifBlank { providerDefault }}"
        val url = task.base_url?.trim().orEmpty()
        return if (url.isNotEmpty()) "$base · $url" else base
    }
    val inheritKey = task.inherit_from?.trim().orEmpty()
    if (inheritKey.isNotEmpty()) {
        val baseLabel = resolveAuxTaskLabel(allTasks, inheritKey)
        val eff = task.effective
        val effectiveRoute =
            if (eff != null && eff.provider.isNotBlank() && !eff.provider.equals("auto", ignoreCase = true)) {
                "${eff.provider} · ${eff.model.ifBlank { providerDefault }}"
            } else {
                autoUseMain
            }
        return "${stringResource(R.string.model_aux_inherits_from, baseLabel)} · $effectiveRoute"
    }
    return autoUseMain
}

@Composable
private fun auxEffortDisplayLabel(effort: String): String =
    when (effort.trim().lowercase()) {
        "" -> stringResource(R.string.kanban_effort_inherit)
        "none" -> stringResource(R.string.model_aux_reasoning_off)
        "minimal" -> stringResource(R.string.kanban_effort_minimal)
        "low" -> stringResource(R.string.kanban_effort_low)
        "medium" -> stringResource(R.string.kanban_effort_medium)
        "high" -> stringResource(R.string.kanban_effort_high)
        "xhigh" -> stringResource(R.string.kanban_effort_xhigh)
        "max" -> stringResource(R.string.kanban_effort_max)
        "ultra" -> stringResource(R.string.kanban_effort_ultra)
        else -> effort.replaceFirstChar { it.uppercaseChar() }
    }

private val previewAuxTasks =
    listOf(
        AuxiliaryTaskAssignment(
            task = "vision",
            provider = "custom:cliproxy",
            model = "gemini-3.5-flash-light",
            reasoning_effort = "medium",
        ),
        AuxiliaryTaskAssignment(
            task = "compression",
            provider = "openrouter",
            model = "google/gemini-2.5-flash",
            reasoning_effort = "low",
        ),
        AuxiliaryTaskAssignment(
            task = "approval",
            provider = "auto",
            model = "",
            reasoning_effort = "medium",
        ),
        AuxiliaryTaskAssignment(
            task = "mcp",
            provider = "auto",
            model = "",
            reasoning_effort = "medium",
        ),
        AuxiliaryTaskAssignment(
            task = "title_generation",
            provider = "openrouter",
            model = "openai/gpt-4.1-mini",
            reasoning_effort = "none",
        ),
        AuxiliaryTaskAssignment(
            task = "review",
            provider = "openai-codex",
            model = "gpt-5.6-sol-900k",
            reasoning_effort = null,
        ),
        AuxiliaryTaskAssignment(
            task = "voice_chat",
            provider = "auto",
            model = "",
            reasoning_effort = "none",
        ),
        AuxiliaryTaskAssignment(
            task = "triage_specifier",
            provider = "auto",
            model = "",
            reasoning_effort = "medium",
        ),
        AuxiliaryTaskAssignment(
            task = "kanban_decomposer",
            provider = "auto",
            model = "",
            reasoning_effort = "medium",
        ),
        AuxiliaryTaskAssignment(
            task = "profile_describer",
            provider = "auto",
            model = "",
            reasoning_effort = "medium",
        ),
        AuxiliaryTaskAssignment(
            task = "curator",
            provider = "auto",
            model = "",
            reasoning_effort = "medium",
        ),
        AuxiliaryTaskAssignment(
            task = "plugin_summarizer",
            provider = "auto",
            model = "",
            label = "Digest Builder",
            hint = "Daily thread digest plugin",
            inherit_from = "compression",
            effective =
                EffectiveAuxiliaryRoute(
                    provider = "openrouter",
                    model = "google/gemini-2.5-flash",
                ),
        ),
    )

@Preview(name = "AuxTasks Light", widthDp = 360, heightDp = 640)
@Composable
private fun AuxTasksDialogLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            AuxTasksDialog(
                auxTasks = previewAuxTasks,
                busy = false,
                onEditTask = {},
                onResetAll = {},
                onDismiss = {},
            )
        }
    }
}

@Preview(name = "AuxTasks Dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AuxTasksDialogDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            AuxTasksDialog(
                auxTasks = previewAuxTasks,
                busy = false,
                onEditTask = {},
                onResetAll = {},
                onDismiss = {},
            )
        }
    }
}

@Preview(name = "AuxTasks Compact Large Font", widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Composable
private fun AuxTasksDialogCompactLargeFontPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            AuxTasksDialog(
                auxTasks = previewAuxTasks,
                busy = false,
                onEditTask = {},
                onResetAll = {},
                onDismiss = {},
            )
        }
    }
}

@Preview(name = "AuxTasks RTL", widthDp = 360, heightDp = 640, locale = "ar")
@Composable
private fun AuxTasksDialogRtlPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            AuxTasksDialog(
                auxTasks = previewAuxTasks,
                busy = false,
                onEditTask = {},
                onResetAll = {},
                onDismiss = {},
            )
        }
    }
}

@Preview(name = "AuxTaskEdit Dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AuxTaskEditDialogDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            AuxTaskEditDialog(
                task = previewAuxTasks.first(),
                allTasks = previewAuxTasks,
                providers =
                    listOf(
                        ModelProvider(
                            slug = "custom:cliproxy",
                            name = "CLIProxy",
                            models = listOf("gemini-3.5-flash-light"),
                            capabilities =
                                mapOf(
                                    "gemini-3.5-flash-light" to
                                        ModelCapabilities(
                                            reasoning = true,
                                            can_disable_reasoning = true,
                                        ),
                                ),
                        ),
                    ),
                providersLoading = false,
                pinnedModels = emptyList(),
                busy = false,
                onPinToggle = { _, _ -> },
                onSave = { _, _, _ -> },
                onDismiss = {},
            )
        }
    }
}
