package com.m57.hermescontrol.ui.model.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.model.ModelCapabilities
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.PickerFallbackRoute
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.LoadingState
import com.m57.hermescontrol.ui.common.SearchBar
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveSwitch as Switch

/**
 * Reusable model picker used by both the global model screen and the
 * in-session `/model` hot-swap (issue #589). Selecting a provider/model pair
 * invokes [onSelect]; the consumer decides what to do with it (global
 * `config.yaml` assignment vs. a session-scoped `/model` slash command).
 *
 * [pinnedModels] renders a pinned section at the top (mirrors the global model
 * screen's pin section) so frequently-used models are one tap away.
 * [onPinToggle] allows pinning and unpinning models directly inside the dialog.
 * Per-model reasoning capabilities (issue #946) are surfaced as a small hint
 * when `can_disable_reasoning == false` ("reasoning always on") or
 * `reasoning == false` ("no reasoning").
 */
@Composable
fun ModelPickerDialog(
    providers: List<ModelProvider>,
    title: String,
    isLoading: Boolean = false,
    pinnedModels: List<PinnedModel> = emptyList(),
    onPinToggle: ((provider: String, model: String) -> Unit)? = null,
    showUseDefaultOption: Boolean = false,
    useDefaultEnabled: Boolean = true,
    onUseDefault: (() -> Unit)? = null,
    servingFallback: PickerFallbackRoute? = null,
    // Daybreak (issue #420): profile-wide switch, shown only on rows whose
    // `capabilities.daybreak` is true and only when the host wires the toggle.
    daybreakEnabled: Boolean = false,
    daybreakPending: Boolean = false,
    onDaybreakToggle: ((Boolean) -> Unit)? = null,
    onSelect: (provider: String, model: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pickerQuery by remember { mutableStateOf("") }
    var expandedProviderSlug by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                HermesTooltip(stringResource(R.string.action_close)) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        },
        text = {
            Column {
                val fallbackRouteLabel =
                    servingFallback?.let { fallback ->
                        val provider = fallback.provider.trim()
                        val model = fallback.model.trim()
                        when {
                            provider.isNotEmpty() && model.isNotEmpty() -> "$provider/$model"
                            model.isNotEmpty() -> model
                            provider.isNotEmpty() -> provider
                            else -> null
                        }
                    }
                if (fallbackRouteLabel != null) {
                    ServingFallbackBanner(routeLabel = fallbackRouteLabel)
                    Spacer(modifier = Modifier.height(10.dp))
                }
                if (isLoading && providers.isEmpty() && pinnedModels.isEmpty()) {
                    LoadingState(
                        subtitle = stringResource(R.string.model_picker_loading),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (providers.isEmpty() && pinnedModels.isEmpty()) {
                    Text(
                        text = stringResource(R.string.model_picker_no_models),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val providerBySlug =
                        remember(providers) {
                            providers.associateBy { it.slug }
                        }

                    // #1697: pinned rows have no provider header to lean on, so
                    // search also matches the provider label shown on the row.
                    val filteredPinned =
                        remember(pickerQuery, pinnedModels, providerBySlug) {
                            if (pickerQuery.isBlank()) {
                                pinnedModels
                            } else {
                                pinnedModels.filter {
                                    it.modelName.contains(pickerQuery, ignoreCase = true) ||
                                        it.providerSlug.contains(pickerQuery, ignoreCase = true) ||
                                        pinnedProviderLabel(it, providerBySlug)
                                            .contains(pickerQuery, ignoreCase = true)
                                }
                            }
                        }

                    val pinnedSet =
                        remember(pinnedModels) {
                            pinnedModels.map { "${it.providerSlug}:${it.modelName}" }.toSet()
                        }

                    val filteredProvidersWithModels =
                        remember(pickerQuery, providers) {
                            providers.mapNotNull { provider ->
                                val matchingModels =
                                    provider.models.orEmpty().filter { model ->
                                        pickerQuery.isBlank() ||
                                            provider.name.contains(pickerQuery, ignoreCase = true) ||
                                            provider.slug.contains(pickerQuery, ignoreCase = true) ||
                                            model.contains(pickerQuery, ignoreCase = true)
                                    }
                                if (matchingModels.isNotEmpty()) {
                                    provider to matchingModels
                                } else {
                                    null
                                }
                            }
                        }

                    LaunchedEffect(filteredProvidersWithModels) {
                        if (
                            expandedProviderSlug != null &&
                            filteredProvidersWithModels.none { (provider, _) ->
                                provider.slug == expandedProviderSlug
                            }
                        ) {
                            expandedProviderSlug = null
                        }
                    }

                    SearchBar(
                        query = pickerQuery,
                        onQueryChange = { pickerQuery = it },
                        placeholder = stringResource(R.string.model_picker_search),
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    LazyColumn(
                        modifier = Modifier.heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (showUseDefaultOption && onUseDefault != null && pickerQuery.isBlank()) {
                            item(key = "use-default-model-row") {
                                UseDefaultModelRow(enabled = useDefaultEnabled, onClick = onUseDefault)
                            }
                        }

                        // ── Pinned section ──
                        if (filteredPinned.isNotEmpty()) {
                            item(key = "pinned-header") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PushPin,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.model_pinned),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            items(
                                filteredPinned,
                                key = { "pinned:${it.providerSlug}:${it.modelName}" },
                            ) { pinned ->
                                val caps = providerBySlug[pinned.providerSlug]?.capabilities?.get(pinned.modelName)
                                ModelItemCard(
                                    modelName = pinned.modelName,
                                    isPinned = true,
                                    onPinToggle =
                                        if (onPinToggle != null) {
                                            { onPinToggle(pinned.providerSlug, pinned.modelName) }
                                        } else {
                                            null
                                        },
                                    onClick = { onSelect(pinned.providerSlug, pinned.modelName) },
                                    capabilities = caps,
                                    providerLabel = pinnedProviderLabel(pinned, providerBySlug),
                                    daybreakEnabled = daybreakEnabled,
                                    daybreakPending = daybreakPending,
                                    onDaybreakToggle = onDaybreakToggle,
                                )
                            }
                        }

                        // ── All providers / models (lazy item per model) ──
                        filteredProvidersWithModels.forEach { (provider, models) ->
                            val isExpanded = expandedProviderSlug == provider.slug
                            item(key = "header:${provider.slug}") {
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                expandedProviderSlug =
                                                    if (isExpanded) {
                                                        null
                                                    } else {
                                                        provider.slug
                                                    }
                                            }.padding(top = 12.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = provider.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        ProviderUsageChip(provider)
                                    }
                                    Text(
                                        text =
                                            pluralStringResource(
                                                R.plurals.model_provider_count,
                                                models.size,
                                                models.size,
                                            ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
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

                            if (isExpanded) {
                                items(
                                    items = models,
                                    key = { model -> "${provider.slug}:$model" },
                                ) { model ->
                                    val isPinned = "${provider.slug}:$model" in pinnedSet
                                    val caps = provider.capabilities?.get(model)
                                    ModelItemCard(
                                        modelName = model,
                                        isPinned = isPinned,
                                        onPinToggle =
                                            if (onPinToggle != null) {
                                                { onPinToggle(provider.slug, model) }
                                            } else {
                                                null
                                            },
                                        onClick = { onSelect(provider.slug, model) },
                                        capabilities = caps,
                                        daybreakEnabled = daybreakEnabled,
                                        daybreakPending = daybreakPending,
                                        onDaybreakToggle = onDaybreakToggle,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun ModelItemCard(
    modelName: String,
    isPinned: Boolean,
    onPinToggle: (() -> Unit)?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    capabilities: ModelCapabilities? = null,
    // Only set where no provider header gives context (pinned rows, #1697).
    providerLabel: String? = null,
    daybreakEnabled: Boolean = false,
    daybreakPending: Boolean = false,
    onDaybreakToggle: ((Boolean) -> Unit)? = null,
) {
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border =
            BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
            ),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = modelName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    // No maxLines/ellipsis: a long model name wraps so the full
                    // name stays readable while the pin button keeps its spot.
                )
                if (providerLabel != null) {
                    Text(
                        text = providerLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ModelCapabilitySummary(capabilities)
                if (capabilities?.daybreak == true && onDaybreakToggle != null) {
                    DaybreakToggleRow(
                        enabled = daybreakEnabled,
                        pending = daybreakPending,
                        onToggle = onDaybreakToggle,
                    )
                }
            }
            if (onPinToggle != null) {
                HermesTooltip(
                    label =
                        stringResource(
                            if (isPinned) {
                                R.string.content_desc_unpin_model
                            } else {
                                R.string.content_desc_pin_model
                            },
                        ),
                ) {
                    IconButton(
                        onClick = onPinToggle,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription =
                                stringResource(
                                    if (isPinned) {
                                        R.string.content_desc_unpin_model
                                    } else {
                                        R.string.content_desc_pin_model
                                    },
                                ),
                            tint =
                                if (isPinned) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                },
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * #1697: pinned rows have no provider header to lean on, so they carry the
 * provider themselves. Prefers the catalog's display name and falls back to
 * the slug while the catalog is still loading or after the provider is gone.
 */
internal fun pinnedProviderLabel(
    pinned: PinnedModel,
    providerBySlug: Map<String, ModelProvider>,
): String = providerBySlug[pinned.providerSlug]?.name?.takeIf { it.isNotBlank() } ?: pinned.providerSlug

/**
 * Daybreak switch (issue #420): profile-wide `agent.daybreak`, not per model or session.
 * The backend applies it only on models this account's catalog lists for Daybreak.
 */
@Composable
private fun DaybreakToggleRow(
    enabled: Boolean,
    pending: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.model_daybreak_label),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.model_daybreak_profile_wide),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val daybreakLabel = stringResource(R.string.model_daybreak_label)
        val daybreakState =
            stringResource(
                if (enabled) {
                    R.string.model_daybreak_on
                } else {
                    R.string.model_daybreak_off
                },
            )
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            enabled = !pending,
            modifier =
                Modifier.semantics {
                    contentDescription = daybreakLabel
                    stateDescription = daybreakState
                },
        )
    }
}

@Composable
private fun UseDefaultModelRow(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(vertical = 2.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border =
            BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
            ),
    ) {
        Row(
            modifier =
                Modifier.padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = 8.dp,
                    bottom = 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.RestartAlt,
                contentDescription = null,
                tint =
                    if (enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                            .copy(
                                alpha = 0.38f,
                            )
                    },
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.model_picker_use_default),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color =
                    if (enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                            .copy(
                                alpha = 0.38f,
                            )
                    },
            )
        }
    }
}

@Composable
private fun ServingFallbackBanner(routeLabel: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.model_picker_serving_fallback, routeLabel),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(widthDp = 320, showBackground = true)
@Composable
private fun UseDefaultModelRowPreview() {
    com.m57.hermescontrol.theme.HermesControlTheme {
        Surface {
            Column(modifier = Modifier.padding(12.dp)) {
                UseDefaultModelRow(enabled = true, onClick = {})
                UseDefaultModelRow(enabled = false, onClick = {})
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "ServingFallbackDark", widthDp = 360, showBackground = true)
@Composable
private fun ServingFallbackBannerDarkPreview() {
    com.m57.hermescontrol.theme.HermesControlTheme(
        themePreference = com.m57.hermescontrol.theme.ThemePreference.DARK,
    ) {
        Surface {
            Column(modifier = Modifier.padding(16.dp)) {
                ServingFallbackBanner(routeLabel = "openrouter/anthropic/claude-sonnet-4.5")
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "ServingFallbackLight", widthDp = 360, showBackground = true)
@Composable
private fun ServingFallbackBannerLightPreview() {
    com.m57.hermescontrol.theme.HermesControlTheme(
        themePreference = com.m57.hermescontrol.theme.ThemePreference.LIGHT,
    ) {
        Surface {
            Column(modifier = Modifier.padding(16.dp)) {
                ServingFallbackBanner(routeLabel = "openrouter/anthropic/claude-sonnet-4.5")
            }
        }
    }
}
