package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.PromptCacheMiss
import com.m57.hermescontrol.data.model.PromptCacheMissChildren
import com.m57.hermescontrol.data.model.PromptCacheMissReport
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.chat.ContextBreakdown
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.LoadingState
import kotlin.math.min

/**
 * Detail sheet shown when the context meter chip is tapped. Lists the session's
 * token breakdown (input / output / cache read / cache write / reasoning) and
 * the message count, plus a prominent used / full bar.
 *
 * @param breakdown Sourced per-category token counts from `GET /api/sessions/{id}`.
 * @param usedTokens Tokens currently in the active session prompt window (matches ContextUsageChip), or null.
 * @param fullTokens The active model's full context window (denominator).
 * @param promptCacheMiss Latest prompt-cache miss ledger from `session.usage`, or null.
 * @param promptCacheWarmUntil Epoch seconds until which the prompt cache stays warm, or null.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextDetailSheet(
    breakdown: ContextBreakdown?,
    usedTokens: Long?,
    fullTokens: Long?,
    onDismiss: () -> Unit,
    promptCacheMiss: PromptCacheMiss? = null,
    promptCacheWarmUntil: Double? = null,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
    sheetState: SheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        ContextDetailContent(
            breakdown = breakdown,
            usedTokens = usedTokens,
            fullTokens = fullTokens,
            promptCacheMiss = promptCacheMiss,
            promptCacheWarmUntil = promptCacheWarmUntil,
            isLoading = isLoading,
            errorMessage = errorMessage,
            onRetry = onRetry,
        )
    }
}

@Composable
internal fun ContextDetailContent(
    breakdown: ContextBreakdown?,
    usedTokens: Long?,
    fullTokens: Long?,
    promptCacheMiss: PromptCacheMiss? = null,
    promptCacheWarmUntil: Double? = null,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    val full = fullTokens?.takeIf { it > 0L }
    val fraction =
        if (full != null && usedTokens != null) {
            min(1f, usedTokens.toFloat() / full.toFloat())
        } else {
            null
        }
    val pct = fraction?.let { (it * 100).toInt() }
    val statusColors = LocalHermesStatusColors.current
    val barColor =
        when {
            pct == null -> MaterialTheme.colorScheme.primary
            pct >= 90 -> statusColors.error
            pct >= 70 -> statusColors.warning
            else -> MaterialTheme.colorScheme.primary
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.context_window),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )

        // Big used / full header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = if (usedTokens != null) formatTokens(usedTokens) else "—",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = barColor,
            )
            Text(
                text = stringResource(R.string.context_of_total, full?.let { formatTokens(it) } ?: "—"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Progress bar
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(4.dp),
                    ),
        ) {
            if (fraction != null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(fraction)
                            .height(8.dp)
                            .background(color = barColor, shape = RoundedCornerShape(4.dp)),
                )
            }
        }
        Text(
            text =
                if (pct != null) {
                    "$pct% of context window used"
                } else {
                    stringResource(R.string.context_window_usage_unavailable)
                },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (promptCacheWarmUntil != null || promptCacheMiss != null) {
            HorizontalDivider()
            PromptCacheSection(
                warmUntil = promptCacheWarmUntil,
                miss = promptCacheMiss,
            )
            HorizontalDivider()
        }

        when {
            isLoading -> {
                LoadingState(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                )
            }

            errorMessage != null -> {
                ErrorState(
                    message = errorMessage,
                    onRetry = onRetry,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                )
            }

            breakdown != null -> {
                // Breakdown rows
                ContextRow(label = stringResource(R.string.context_prompt_input), value = breakdown.inputTokens)
                ContextRow(
                    label = stringResource(R.string.context_completion_output),
                    value = breakdown.outputTokens,
                )
                ContextRow(label = stringResource(R.string.context_cache_read), value = breakdown.cacheReadTokens)
                ContextRow(label = stringResource(R.string.context_cache_write), value = breakdown.cacheWriteTokens)
                ContextRow(label = stringResource(R.string.context_reasoning), value = breakdown.reasoningTokens)
                ContextRow(
                    label = stringResource(R.string.context_messages),
                    value = breakdown.messageCount.toLong(),
                    isCount = true,
                )

                Text(
                    text = stringResource(R.string.context_tokens_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }

            else -> {
                EmptyState(
                    title = stringResource(R.string.context_window_usage_unavailable),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun ContextRow(
    label: String,
    value: Long,
    isCount: Boolean = false,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = if (isCount) value.toString() else formatTokens(value),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(name = "Light cache miss", widthDp = 360)
@Preview(name = "Dark cache miss", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow large font", widthDp = 320, fontScale = 1.5f)
@Preview(name = "RTL cache miss", widthDp = 360, locale = "ar")
@Composable
private fun ContextDetailCacheMissPreview() {
    val liveWarmUntil = remember { System.currentTimeMillis() / 1000.0 + 270.0 }
    HermesControlTheme {
        Surface {
            ContextDetailContent(
                breakdown =
                    ContextBreakdown(
                        inputTokens = 64_000L,
                        outputTokens = 12_400L,
                        cacheReadTokens = 48_000L,
                        cacheWriteTokens = 6_200L,
                        reasoningTokens = 3_100L,
                        messageCount = 18,
                    ),
                usedTokens = 64_000L,
                fullTokens = 128_000L,
                promptCacheWarmUntil = liveWarmUntil,
                promptCacheMiss =
                    PromptCacheMiss(
                        scope = "main",
                        observed = "miss",
                        requests = 12,
                        expected = 1,
                        surprises = 2,
                        recachedTokens = 4_200,
                        writtenTokens = 3_000,
                        last =
                            PromptCacheMissReport(
                                at = 1_734_999_000.0,
                                kind = "surprise",
                                cause = "tools_changed",
                                confidence = "likely",
                                readTokens = 2_000,
                                writeTokens = null,
                                promptTokens = 8_192,
                                divergedAt = "tools",
                            ),
                        children = PromptCacheMissChildren(expected = 1, surprises = 1, writtenTokens = 512),
                    ),
            )
        }
    }
}
