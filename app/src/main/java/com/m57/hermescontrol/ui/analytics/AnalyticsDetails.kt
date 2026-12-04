package com.m57.hermescontrol.ui.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.AnalyticsAuxiliaryTask
import com.m57.hermescontrol.data.model.AnalyticsDailyEntry
import com.m57.hermescontrol.data.model.AnalyticsModelCapabilities
import com.m57.hermescontrol.data.model.recordedActualCost
import com.m57.hermescontrol.data.model.recordedEstimate
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun AnalyticsDisclosure(
    title: String,
    subtitle: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val expandedLabel =
        stringResource(if (expanded) R.string.analytics_details_expanded else R.string.analytics_details_collapsed)
    OutlinedCard(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = expandedLabel },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                subtitle?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
    }
}

@Composable
internal fun DailyUsageCard(entry: AnalyticsDailyEntry) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(entry.day, style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.analytics_usage_counts, entry.sessions, entry.api_calls),
                style = MaterialTheme.typography.bodySmall,
            )
            DetailTokenTotals(entry.input_tokens, entry.output_tokens)
            if (entry.cache_read_tokens != null || entry.reasoning_tokens != null) {
                MetricPair(
                    stringResource(R.string.analytics_cache_read),
                    countOrUnavailable(entry.cache_read_tokens),
                    stringResource(R.string.analytics_reasoning),
                    countOrUnavailable(entry.reasoning_tokens),
                )
            }
            UsageCostLines(entry.estimated_cost, entry.actual_cost, showMissingEstimate = true)
        }
    }
}

@Composable
internal fun AuxiliaryTaskCard(task: AnalyticsAuxiliaryTask) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(auxiliaryTaskName(task.task), style = MaterialTheme.typography.titleSmall)
            if (task.models.isNotEmpty()) {
                Text(
                    stringResource(R.string.analytics_aux_models, task.models.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AuxiliaryTaskMetrics(task)
        }
    }
}

@Composable
internal fun ModelAuxiliaryCard(
    model: String,
    tasks: List<AnalyticsAuxiliaryTask>,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(model, style = MaterialTheme.typography.titleSmall)
            tasks.forEach { task ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(auxiliaryTaskName(task.task), style = MaterialTheme.typography.labelLarge)
                    AuxiliaryTaskMetrics(task)
                }
            }
        }
    }
}

@Composable
private fun AuxiliaryTaskMetrics(task: AnalyticsAuxiliaryTask) {
    DetailTokenTotals(task.input_tokens, task.output_tokens)
    Text(stringResource(R.string.analytics_calls_count, task.api_calls), style = MaterialTheme.typography.bodySmall)
    UsageCostLines(task.estimated_cost, actual = null, showMissingEstimate = true)
}

@Composable
private fun auxiliaryTaskName(task: String): String =
    if (task.isBlank()) stringResource(R.string.analytics_aux_unknown) else task.replace('_', ' ')

@Composable
private fun DetailTokenTotals(
    input: Long?,
    output: Long?,
) {
    MetricPair(
        stringResource(R.string.analytics_input_tokens),
        countOrUnavailable(input),
        stringResource(R.string.analytics_output_tokens),
        countOrUnavailable(output),
    )
}

@Composable
private fun countOrUnavailable(value: Long?): String =
    value?.let { NumberFormat.getIntegerInstance().format(it) } ?: stringResource(R.string.analytics_metric_unavailable)

@Composable
internal fun UsageCostLines(
    estimate: Double?,
    actual: Double?,
    showMissingEstimate: Boolean = false,
) {
    val estimated = recordedEstimate(estimate)
    if (estimated != null || showMissingEstimate) {
        Text(
            estimated?.let { stringResource(R.string.analytics_recorded_cost, formatExactCost(it)) }
                ?: stringResource(R.string.analytics_cost_unavailable),
            style = MaterialTheme.typography.labelMedium,
        )
    }
    recordedActualCost(actual)?.let {
        Text(
            stringResource(R.string.analytics_recorded_actual_cost, formatExactCost(it)),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
internal fun ModelCapabilityDetails(capabilities: AnalyticsModelCapabilities) {
    if (!capabilities.hasMetadata) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    AnalyticsDisclosure(
        title = stringResource(R.string.analytics_model_capabilities),
        subtitle = null,
        expanded = expanded,
        onToggle = { expanded = !expanded },
    )
    if (expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            capabilities.model_family?.takeIf { it.isNotBlank() }?.let {
                Text(stringResource(R.string.analytics_model_family, it), style = MaterialTheme.typography.bodySmall)
            }
            if (capabilities.context_window != null || capabilities.max_output_tokens != null) {
                MetricPair(
                    stringResource(R.string.analytics_context_window),
                    countOrUnavailable(capabilities.context_window),
                    stringResource(R.string.analytics_max_output),
                    countOrUnavailable(capabilities.max_output_tokens),
                )
            }
            CapabilityStatus(R.string.analytics_tab_tools, capabilities.supports_tools)
            CapabilityStatus(R.string.analytics_model_vision, capabilities.supports_vision)
            CapabilityStatus(R.string.analytics_reasoning, capabilities.supports_reasoning)
        }
    }
}

@Composable
private fun CapabilityStatus(
    label: Int,
    supported: Boolean?,
) {
    if (supported == null) return
    Text(
        stringResource(
            if (supported) R.string.analytics_capability_supported else R.string.analytics_capability_unsupported,
            stringResource(label),
        ),
        style = MaterialTheme.typography.bodySmall,
    )
}

internal fun formatLastUsed(seconds: Double?): String? =
    seconds
        ?.takeIf { it.isFinite() && it > 0 && it < 253402300800.0 }
        ?.let {
            DateTimeFormatter
                .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochSecond(it.toLong()))
        }

internal fun formatExactCost(value: Double): String {
    val number =
        NumberFormat.getNumberInstance().apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 6
        }
    return if (value < 0.000001) "<$0.000001" else "$" + number.format(value)
}
