package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.PromptCacheMiss
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import java.text.DateFormat
import java.util.Date

internal data class PromptCacheLabel(
    val text: String,
    val color: Color,
)

/**
 * Compact prompt-cache state label: `Live · 4m` before the warm deadline,
 * `Cold` after it, or neutral `Cache` when the route has no known window but a
 * miss ledger exists. Returns null when the backend sent neither field.
 */
@Composable
internal fun rememberPromptCacheLabel(
    warmUntil: Double?,
    miss: PromptCacheMiss?,
): PromptCacheLabel? {
    if (warmUntil == null && miss == null) return null
    val status = rememberPromptCacheStatus(warmUntil)
    val statusColors = LocalHermesStatusColors.current
    val text =
        when (status.live) {
            true -> stringResource(R.string.prompt_cache_live_time, status.timeLeft.orEmpty())
            false -> stringResource(R.string.prompt_cache_cold)
            null -> stringResource(R.string.prompt_cache_unknown)
        }
    val color =
        when (status.live) {
            true -> statusColors.success
            false -> statusColors.warning
            null -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    return PromptCacheLabel(text = text, color = color)
}

/**
 * Clean, scannable prompt-cache block for the context detail sheet:
 * status pill + 3-up metric strip + tabular last-miss rows.
 */
@Composable
internal fun PromptCacheSection(
    warmUntil: Double?,
    miss: PromptCacheMiss?,
    modifier: Modifier = Modifier,
) {
    if (warmUntil == null && miss == null) return
    val label = rememberPromptCacheLabel(warmUntil, miss) ?: return
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("context_prompt_cache_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.prompt_cache_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (miss?.scope == "child") {
                    Text(
                        text = stringResource(R.string.prompt_cache_scope_child_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("context_prompt_cache_scope"),
                    )
                }
            }
            PromptCacheStatusPill(
                label = label,
                modifier = Modifier.testTag("context_prompt_cache_status"),
            )
        }
        if (miss != null) {
            PromptCacheMissDetails(miss)
        }
    }
}

@Composable
private fun PromptCacheStatusPill(
    label: PromptCacheLabel,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(6.dp)
                        .background(color = label.color, shape = CircleShape),
            )
            Text(
                text = label.text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = label.color,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PromptCacheMissDetails(miss: PromptCacheMiss) {
    val last = miss.last
    val unreported = miss.observed == "unreported"
    val counted = miss.expected + miss.surprises > 0L
    val statusColors = LocalHermesStatusColors.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (counted) {
            val (thirdLabel, thirdValue) =
                when {
                    miss.writtenTokens > 0L -> {
                        stringResource(R.string.prompt_cache_stat_written) to formatTokens(miss.writtenTokens)
                    }

                    miss.recachedTokens > 0L -> {
                        stringResource(R.string.prompt_cache_stat_recached) to "~${formatTokens(miss.recachedTokens)}"
                    }

                    else -> {
                        stringResource(R.string.prompt_cache_stat_requests) to miss.requests.toString()
                    }
                }
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PromptCacheStatCell(
                        value = miss.surprises.toString(),
                        label = stringResource(R.string.prompt_cache_stat_unexpected),
                        valueColor =
                            if (miss.surprises > 0L) {
                                statusColors.warning
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        modifier = Modifier.weight(1f),
                    )
                    PromptCacheStatCell(
                        value = miss.expected.toString(),
                        label = stringResource(R.string.prompt_cache_stat_expected),
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    PromptCacheStatCell(
                        value = thirdValue,
                        label = thirdLabel,
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (last != null) {
            val time =
                remember(last.at) {
                    runCatching {
                        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date((last.at * 1000.0).toLong()))
                    }.getOrDefault("")
                }
            val cause = promptCacheCauseLabel(last.cause)
            val confidence = promptCacheConfidenceLabel(last.confidence)
            val meta = listOf(confidence, time).filter { it.isNotEmpty() }.joinToString(" · ")
            val readWrite = "${formatTokens(last.readTokens)} / ${last.writeTokens?.let(::formatTokens) ?: "—"}"

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                PromptCacheDetailRow(
                    label = stringResource(R.string.prompt_cache_last_miss_label),
                    value = cause,
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    valueWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("context_prompt_cache_last"),
                )
                if (meta.isNotEmpty()) {
                    PromptCacheDetailRow(
                        label = stringResource(R.string.prompt_cache_confidence_label),
                        value = meta,
                    )
                }
                PromptCacheDetailRow(
                    label = stringResource(R.string.prompt_cache_read_write_label),
                    value = readWrite,
                )
                if (miss.writtenTokens > 0L && miss.recachedTokens > 0L) {
                    PromptCacheDetailRow(
                        label = stringResource(R.string.prompt_cache_recached_label),
                        value = "~${formatTokens(miss.recachedTokens)}",
                    )
                }
                miss.children?.let { children ->
                    PromptCacheDetailRow(
                        label = stringResource(R.string.prompt_cache_subagents_label),
                        value =
                            stringResource(
                                R.string.prompt_cache_subagents_value,
                                children.expected,
                                children.surprises,
                            ),
                        modifier = Modifier.testTag("context_prompt_cache_children"),
                    )
                }
            }
        } else if (!unreported) {
            Text(
                text = stringResource(R.string.prompt_cache_miss_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            miss.children?.let { children ->
                PromptCacheDetailRow(
                    label = stringResource(R.string.prompt_cache_subagents_label),
                    value =
                        stringResource(
                            R.string.prompt_cache_subagents_value,
                            children.expected,
                            children.surprises,
                        ),
                    modifier = Modifier.testTag("context_prompt_cache_children"),
                )
            }
        }

        if (unreported) {
            Text(
                text =
                    stringResource(
                        if (counted || last != null) {
                            R.string.prompt_cache_miss_reply_unreported
                        } else {
                            R.string.prompt_cache_miss_unreported
                        },
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PromptCacheStatCell(
    value: String,
    label: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PromptCacheDetailRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    valueWeight: FontWeight = FontWeight.Normal,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = valueWeight,
            color = valueColor,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun promptCacheCauseLabel(cause: String): String =
    when (cause) {
        "compaction" -> stringResource(R.string.prompt_cache_cause_compaction)
        "route_change" -> stringResource(R.string.prompt_cache_cause_route_change)
        "new_session" -> stringResource(R.string.prompt_cache_cause_new_session)
        "tools_changed" -> stringResource(R.string.prompt_cache_cause_tools_changed)
        "system_changed" -> stringResource(R.string.prompt_cache_cause_system_changed)
        "history_changed" -> stringResource(R.string.prompt_cache_cause_history_changed)
        "effort_changed" -> stringResource(R.string.prompt_cache_cause_effort_changed)
        "thinking_changed" -> stringResource(R.string.prompt_cache_cause_thinking_changed)
        "expired" -> stringResource(R.string.prompt_cache_cause_expired)
        "upstream_changed" -> stringResource(R.string.prompt_cache_cause_upstream_changed)
        "scope_changed" -> stringResource(R.string.prompt_cache_cause_scope_changed)
        "unexplained" -> stringResource(R.string.prompt_cache_cause_unexplained)
        else -> cause
    }

@Composable
private fun promptCacheConfidenceLabel(confidence: String): String =
    when (confidence) {
        "expected" -> stringResource(R.string.prompt_cache_confidence_expected)
        "likely" -> stringResource(R.string.prompt_cache_confidence_likely)
        "possible" -> stringResource(R.string.prompt_cache_confidence_possible)
        "unknown" -> stringResource(R.string.prompt_cache_confidence_unknown)
        else -> confidence
    }
