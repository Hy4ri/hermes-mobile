package com.m57.hermescontrol.ui.wrapped

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.Dialog
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.wrapped.WRAPPED_WINDOW_DAYS
import com.m57.hermescontrol.data.wrapped.Wrapped2026Notice
import com.m57.hermescontrol.data.wrapped.Wrapped2026Summary
import com.m57.hermescontrol.data.wrapped.WrappedBreakdown
import com.m57.hermescontrol.data.wrapped.WrappedDayCell
import com.m57.hermescontrol.data.wrapped.WrappedHourBucket
import com.m57.hermescontrol.data.wrapped.WrappedMonthBucket
import com.m57.hermescontrol.data.wrapped.WrappedPersona
import com.m57.hermescontrol.data.wrapped.WrappedWeekdayBucket
import com.m57.hermescontrol.data.wrapped.formatWrappedCount
import com.m57.hermescontrol.data.wrapped.formatWrappedMonthYear
import com.m57.hermescontrol.data.wrapped.formatWrappedShortDate
import com.m57.hermescontrol.data.wrapped.formatWrappedTokens
import com.m57.hermescontrol.data.wrapped.heatmapStartSunday
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.settings.components.KO_FI_URL
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.min
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Root host for the 2026 Wrapped full-screen story experience. Uses [Dialog] from `applock`
 * so the window is automatically suppressed whenever AppLock is active.
 */
@Composable
fun Wrapped2026SheetHost() {
    if (!Wrapped2026Notice.isOpen) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hideNames by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var shareError by remember { mutableStateOf(false) }

    val summary = Wrapped2026Notice.summary
    val palette = rememberWrappedSharePalette()
    val shareStrings = summary?.let { rememberWrappedShareStrings(it) }

    Dialog(
        onDismissRequest = { Wrapped2026Notice.dismiss(markSeen = true) },
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Wrapped2026StoryView(
            summary = summary,
            loading = Wrapped2026Notice.loading,
            isOfflineFallback = Wrapped2026Notice.isOfflineFallback,
            hideNames = hideNames,
            exporting = exporting,
            shareError = shareError,
            onDismiss = { Wrapped2026Notice.dismiss(markSeen = true) },
            onHideNamesChange = { hideNames = it },
            onSharePng = {
                if (summary != null && shareStrings != null && !exporting) {
                    exporting = true
                    shareError = false
                    scope.launch {
                        val ok =
                            Wrapped2026ShareRenderer.sharePng(
                                context = context,
                                summary = summary,
                                palette = palette,
                                strings = shareStrings,
                                hideNames = hideNames,
                            )
                        exporting = false
                        shareError = !ok
                    }
                }
            },
            onTipClick = {
                Wrapped2026Notice.dismiss(markSeen = true)
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KO_FI_URL)))
                }
            },
        )
    }
}

@Composable
internal fun Wrapped2026SheetContent(
    summary: Wrapped2026Summary?,
    loading: Boolean,
    isOfflineFallback: Boolean,
    showSharePreview: Boolean,
    hideNames: Boolean,
    exporting: Boolean,
    shareError: Boolean,
    onDismiss: () -> Unit,
    onOpenSharePreview: () -> Unit,
    onBackFromShare: () -> Unit,
    onHideNamesChange: (Boolean) -> Unit,
    onSharePng: () -> Unit,
    onTipClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canShare = summary != null && summary.hasEnoughHistory && !isOfflineFallback
    val inShareMode = showSharePreview && canShare

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (inShareMode) {
            SharePreviewHeader(onBack = onBackFromShare, onDismiss = onDismiss)
            WrappedShareCardPreview(
                summary = summary,
                hideNames = hideNames,
                modifier = Modifier.fillMaxWidth(),
            )
            PrivacyToggleRow(
                checked = hideNames,
                onCheckedChange = onHideNamesChange,
            )
            Text(
                text = stringResource(R.string.wrapped_2026_privacy_caption),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (shareError) {
                Text(
                    text = stringResource(R.string.wrapped_2026_share_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = onSharePng,
                enabled = !exporting,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.wrapped_2026_share_png))
            }
        } else {
            RecapHeader(summary = summary, onDismiss = onDismiss)
            if (loading && summary == null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (canShare) {
                HeroTokensCard(summary = summary)
                HeatmapCard(summary = summary)
                StatsRow(summary = summary)
                AuxiliaryNoteText(summary = summary)
                TopBreakdownsCard(summary = summary, hideNames = false)
            } else if (!loading) {
                FallbackReleaseCard()
            }
            SupportTipCard(onTipClick = onTipClick)
            if (canShare) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.wrapped_2026_maybe_later))
                    }
                    OutlinedButton(
                        onClick = onOpenSharePreview,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.wrapped_2026_share_card))
                    }
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.wrapped_2026_done))
                }
            }
        }
    }
}

@Composable
private fun RecapHeader(
    summary: Wrapped2026Summary?,
    onDismiss: () -> Unit,
) {
    val rangeText = wrappedRangeLabel(summary)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_monochrome),
                contentDescription = null,
                colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimaryContainer),
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.wrapped_2026_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = rangeText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HermesTooltip(stringResource(R.string.action_dismiss)) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_dismiss),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SharePreviewHeader(
    onBack: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        HermesTooltip(stringResource(R.string.wrapped_2026_back_to_recap)) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.wrapped_2026_back_to_recap),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Text(
            text = stringResource(R.string.wrapped_2026_share_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        HermesTooltip(stringResource(R.string.action_dismiss)) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_dismiss),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HeroTokensCard(summary: Wrapped2026Summary) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.wrapped_2026_recorded_tokens),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = formatWrappedTokens(summary.recordedTokens),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    stringResource(
                        R.string.wrapped_2026_tokens_sub,
                        formatWrappedTokens(summary.avgTokensPerSession),
                        formatWrappedCount(summary.apiCalls.toLong()),
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HeatmapCard(
    summary: Wrapped2026Summary,
    compact: Boolean = false,
) {
    val heatmapCd =
        stringResource(
            R.string.wrapped_2026_heatmap_cd,
            summary.activeDays,
            summary.bestStreakDays,
        )
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 12.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.wrapped_2026_heatmap_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                summary.peakDay?.let { peak ->
                    Text(
                        text =
                            if (compact) {
                                formatWrappedShortDate(peak)
                            } else {
                                stringResource(
                                    R.string.wrapped_2026_peak_day_value,
                                    formatWrappedShortDate(peak),
                                    formatWrappedTokens(summary.peakDayTokens),
                                )
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            YearActivityHeatmap(
                summary = summary,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(if (compact) 54.dp else 64.dp)
                        .semantics { contentDescription = heatmapCd },
            )
            if (!compact) {
                HeatmapLegend()
            }
        }
    }
}

@Composable
private fun YearActivityHeatmap(
    summary: Wrapped2026Summary,
    modifier: Modifier = Modifier,
) {
    val emptyColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val primary = MaterialTheme.colorScheme.primary
    val ringColor = MaterialTheme.colorScheme.onSurface
    val level1 = remember(primary, emptyColor) { primary.copy(alpha = 0.28f).compositeOver(emptyColor) }
    val level2 = remember(primary, emptyColor) { primary.copy(alpha = 0.50f).compositeOver(emptyColor) }
    val level3 = remember(primary, emptyColor) { primary.copy(alpha = 0.74f).compositeOver(emptyColor) }
    val level4 = primary
    val byDate = remember(summary.days) { summary.days.associateBy { it.date } }
    val gridStart = remember(summary.periodStart) { heatmapStartSunday(summary.periodStart) }
    val totalDays =
        remember(gridStart, summary.periodEnd) {
            ChronoUnit.DAYS.between(gridStart, summary.periodEnd).toInt() +
                1
        }
    val weeks = ((totalDays + 6) / 7).coerceAtLeast(1)

    Canvas(modifier = modifier) {
        val gap = 2.dp.toPx()
        val cellByW = (size.width - gap * (weeks - 1)) / weeks
        val cellByH = (size.height - gap * 6) / 7f
        val cellSize = min(cellByW, cellByH).coerceAtLeast(1f)
        val gridWidth = weeks * cellSize + (weeks - 1) * gap
        val gridHeight = 7 * cellSize + 6 * gap
        val originX = (size.width - gridWidth) / 2f
        val originY = (size.height - gridHeight) / 2f
        val corner = CornerRadius((cellSize * 0.24f).coerceAtLeast(1f))

        for (week in 0 until weeks) {
            for (row in 0 until 7) {
                val date = gridStart.plusDays((week * 7 + row).toLong())
                if (date.isBefore(summary.periodStart) || date.isAfter(summary.periodEnd)) continue
                val level = byDate[date]?.level ?: 0
                val color =
                    when (level) {
                        1 -> level1
                        2 -> level2
                        3 -> level3
                        4 -> level4
                        else -> emptyColor
                    }
                val x = originX + week * (cellSize + gap)
                val y = originY + row * (cellSize + gap)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, y),
                    size = Size(cellSize, cellSize),
                    cornerRadius = corner,
                )
                if (summary.peakDay != null && date == summary.peakDay) {
                    drawRoundRect(
                        color = ringColor,
                        topLeft = Offset(x - 1f, y - 1f),
                        size = Size(cellSize + 2f, cellSize + 2f),
                        cornerRadius = corner,
                        style = Stroke(width = 1.4.dp.toPx()),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeatmapLegend() {
    val emptyColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.wrapped_2026_legend_less),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(6.dp))
        listOf(
            emptyColor,
            primary.copy(alpha = 0.28f).compositeOver(emptyColor),
            primary.copy(alpha = 0.50f).compositeOver(emptyColor),
            primary.copy(alpha = 0.74f).compositeOver(emptyColor),
            primary,
        ).forEach { swatch ->
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(swatch),
            )
            Spacer(modifier = Modifier.width(3.dp))
        }
        Spacer(modifier = Modifier.width(3.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_legend_more),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatsRow(summary: Wrapped2026Summary) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatTile(
            value = stringResource(R.string.wrapped_2026_active_days_value, summary.activeDays),
            label = stringResource(R.string.wrapped_2026_active_days_label),
            modifier = Modifier.weight(1f),
        )
        StatTile(
            value = stringResource(R.string.wrapped_2026_best_streak_value, summary.bestStreakDays),
            label = stringResource(R.string.wrapped_2026_best_streak_label),
            modifier = Modifier.weight(1f),
        )
        StatTile(
            value = formatWrappedCount(summary.sessions.toLong()),
            label = stringResource(R.string.wrapped_2026_sessions_label),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun StatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AuxiliaryNoteText(summary: Wrapped2026Summary) {
    if (summary.cacheReadTokens <= 0L && summary.reasoningTokens <= 0L) return
    Text(
        text =
            stringResource(
                R.string.wrapped_2026_auxiliary_note,
                formatWrappedTokens(summary.cacheReadTokens),
                formatWrappedTokens(summary.reasoningTokens),
            ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TopBreakdownsCard(
    summary: Wrapped2026Summary,
    hideNames: Boolean,
    compact: Boolean = false,
) {
    val rows =
        listOfNotNull(
            summary.topModel?.let { Triple(stringResource(R.string.wrapped_2026_top_model), it, true) },
            summary.topTool?.let { Triple(stringResource(R.string.wrapped_2026_top_tool), it, false) },
            summary.topSkill?.let { Triple(stringResource(R.string.wrapped_2026_top_skill), it, false) },
        )
    if (rows.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)) {
        rows.forEach { (category, item, isTokens) ->
            val label = if (hideNames) category else item.name
            val valueText =
                if (isTokens) {
                    stringResource(
                        R.string.wrapped_2026_metric_tokens_pct,
                        formatWrappedTokens(item.value),
                        item.percent,
                    )
                } else {
                    stringResource(
                        R.string.wrapped_2026_metric_calls_pct,
                        formatWrappedCount(item.value),
                        item.percent,
                    )
                }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style =
                            if (compact) {
                                MaterialTheme.typography.bodySmall
                            } else {
                                MaterialTheme.typography.bodyMedium
                            },
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Text(
                        text = valueText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth(item.percent.coerceIn(4, 100) / 100f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}

@Composable
internal fun WrappedShareCardPreview(
    summary: Wrapped2026Summary,
    hideNames: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.aspectRatio(0.8f),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier =
                        Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_monochrome),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimaryContainer),
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = stringResource(R.string.wrapped_2026_card_eyebrow),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = wrappedRangeLabel(summary),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column {
                Text(
                    text = stringResource(R.string.wrapped_2026_recorded_tokens),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatWrappedTokens(summary.recordedTokens),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            HeatmapCard(summary = summary, compact = true)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatTile(
                    value = stringResource(R.string.wrapped_2026_active_days_value, summary.activeDays),
                    label = stringResource(R.string.wrapped_2026_active_days_label),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    value = stringResource(R.string.wrapped_2026_best_streak_value, summary.bestStreakDays),
                    label = stringResource(R.string.wrapped_2026_best_streak_label),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    value = formatWrappedCount(summary.sessions.toLong()),
                    label = stringResource(R.string.wrapped_2026_sessions_label),
                    modifier = Modifier.weight(1f),
                )
            }

            TopBreakdownsCard(summary = summary, hideNames = hideNames, compact = true)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.wrapped_2026_share_footer),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text =
                        if (summary.isPartialYear && summary.firstObservedDate != null) {
                            formatWrappedMonthYear(summary.firstObservedDate)
                        } else {
                            formatWrappedMonthYear(summary.periodEnd)
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PrivacyToggleRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(
                    role = Role.Checkbox,
                    onClick = { onCheckedChange(!checked) },
                ).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_hide_names),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun FallbackReleaseCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.wrapped_2026_fallback_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatTile(
                    value = stringResource(R.string.wrapped_2026_fallback_updates_value),
                    label = stringResource(R.string.wrapped_2026_fallback_updates_label),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    value = stringResource(R.string.wrapped_2026_fallback_langs_value),
                    label = stringResource(R.string.wrapped_2026_fallback_langs_label),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    value = stringResource(R.string.wrapped_2026_fallback_ads_value),
                    label = stringResource(R.string.wrapped_2026_fallback_ads_label),
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = stringResource(R.string.wrapped_2026_fallback_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SupportTipCard(onTipClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.wrapped_2026_support_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onTipClick,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.wrapped_2026_tip_action))
            }
            Text(
                text = stringResource(R.string.wrapped_2026_tip_caption),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun wrappedRangeLabel(summary: Wrapped2026Summary?): String {
    if (summary == null) return stringResource(R.string.wrapped_2026_range_full)
    val first = summary.firstObservedDate
    return if (summary.isPartialYear && first != null) {
        stringResource(R.string.wrapped_2026_range_since, formatWrappedMonthYear(first))
    } else {
        stringResource(
            R.string.wrapped_2026_range_dates,
            formatWrappedShortDate(summary.periodStart),
            formatWrappedShortDate(summary.periodEnd),
        )
    }
}

@Composable
private fun rememberWrappedSharePalette(): WrappedSharePalette {
    val scheme = MaterialTheme.colorScheme
    val heatEmpty = scheme.surfaceContainerHighest
    val primary = scheme.primary
    return remember(scheme) {
        WrappedSharePalette(
            background = scheme.background.toArgb(),
            surface = scheme.surfaceContainerLow.toArgb(),
            surfaceHigh = scheme.surfaceContainerHigh.toArgb(),
            outline = scheme.outlineVariant.toArgb(),
            onBackground = scheme.onSurface.toArgb(),
            onSurfaceVariant = scheme.onSurfaceVariant.toArgb(),
            primary = primary.toArgb(),
            heatEmpty = heatEmpty.toArgb(),
            heatLevel1 = primary.copy(alpha = 0.28f).compositeOver(heatEmpty).toArgb(),
            heatLevel2 = primary.copy(alpha = 0.50f).compositeOver(heatEmpty).toArgb(),
            heatLevel3 = primary.copy(alpha = 0.74f).compositeOver(heatEmpty).toArgb(),
            heatLevel4 = primary.toArgb(),
        )
    }
}

@Composable
private fun rememberWrappedShareStrings(summary: Wrapped2026Summary): WrappedShareStrings =
    WrappedShareStrings(
        eyebrow = stringResource(R.string.wrapped_2026_card_eyebrow),
        rangeLabel = wrappedRangeLabel(summary),
        recordedTokensLabel = stringResource(R.string.wrapped_2026_recorded_tokens),
        tokensSubLine =
            stringResource(
                R.string.wrapped_2026_tokens_sub,
                formatWrappedTokens(summary.avgTokensPerSession),
                formatWrappedCount(summary.apiCalls.toLong()),
            ),
        heatmapTitle = stringResource(R.string.wrapped_2026_heatmap_title),
        activeDaysLabel = stringResource(R.string.wrapped_2026_active_days_label),
        activeDaysValue = stringResource(R.string.wrapped_2026_active_days_value, summary.activeDays),
        bestStreakLabel = stringResource(R.string.wrapped_2026_best_streak_label),
        bestStreakValue = stringResource(R.string.wrapped_2026_best_streak_value, summary.bestStreakDays),
        sessionsLabel = stringResource(R.string.wrapped_2026_sessions_label),
        peakDayLabel = stringResource(R.string.wrapped_2026_peak_day_label),
        auxiliaryNote =
            stringResource(
                R.string.wrapped_2026_auxiliary_note,
                formatWrappedTokens(summary.cacheReadTokens),
                formatWrappedTokens(summary.reasoningTokens),
            ),
        topModelLabel = stringResource(R.string.wrapped_2026_top_model),
        topToolLabel = stringResource(R.string.wrapped_2026_top_tool),
        topSkillLabel = stringResource(R.string.wrapped_2026_top_skill),
        footer = stringResource(R.string.wrapped_2026_share_footer),
        chooserTitle = stringResource(R.string.wrapped_2026_share_chooser),
    )

private fun previewWrappedSample(): Wrapped2026Summary {
    val end = LocalDate.of(2026, 12, 20)
    val start = end.minusDays((WRAPPED_WINDOW_DAYS - 1).toLong())
    val days =
        List(WRAPPED_WINDOW_DAYS) { idx ->
            val date = start.plusDays(idx.toLong())
            val wave = ((idx * 17 + (idx % 7) * 13) % 11)
            val level =
                when {
                    idx in 315..339 -> if (idx == 332) 4 else 3
                    wave < 3 -> 0
                    wave < 5 -> 1
                    wave < 8 -> 2
                    wave < 10 -> 3
                    else -> 4
                }
            WrappedDayCell(
                date = date,
                tokens = if (idx == 332) 214_000L else level * 18_500L,
                apiCalls = if (level == 0) 0 else level * 12,
                level = level,
            )
        }
    val monthly =
        days
            .groupBy { YearMonth.from(it.date) }
            .entries
            .sortedBy { it.key }
            .map { (month, list) ->
                WrappedMonthBucket(
                    month = month,
                    tokens = list.sumOf { it.tokens },
                    apiCalls = list.sumOf { it.apiCalls },
                    activeDays = list.count { it.apiCalls > 0 || it.tokens > 0L },
                )
            }
    val peakMonth = monthly.maxByOrNull { it.tokens }
    val models =
        listOf(
            WrappedBreakdown("claude-sonnet-4-5", 5_400_000L, 55, true),
            WrappedBreakdown("gpt-5", 2_600_000L, 26, true),
            WrappedBreakdown("gemini-2.5-pro", 1_200_000L, 12, true),
            WrappedBreakdown("deepseek-r1", 450_000L, 5, true),
            WrappedBreakdown("qwen-3-coder", 150_000L, 2, true),
        )
    val tools =
        listOf(
            WrappedBreakdown("terminal", 2_480L, 34, false),
            WrappedBreakdown("read_file", 1_620L, 22, false),
            WrappedBreakdown("edit_file", 1_190L, 16, false),
            WrappedBreakdown("grep_search", 740L, 10, false),
            WrappedBreakdown("web_search", 410L, 6, false),
        )
    val skills =
        listOf(
            WrappedBreakdown("android-development", 164L, 28, false),
            WrappedBreakdown("git-workflows", 112L, 19, false),
            WrappedBreakdown("hermes-mobile", 94L, 16, false),
            WrappedBreakdown("design", 58L, 10, false),
        )
    val tasks =
        listOf(
            WrappedBreakdown("title_gen", 320_000L, 48, true),
            WrappedBreakdown("memory_extract", 210_000L, 31, true),
            WrappedBreakdown("summarize", 140_000L, 21, true),
        )
    val weekdays =
        DayOfWeek.entries.map { dow ->
            val bonus = if (dow == DayOfWeek.WEDNESDAY) 1_900_000L else 1_100_000L + (dow.value * 90_000L)
            WrappedWeekdayBucket(
                dayOfWeek = dow,
                value = bonus,
                activeDays = 36 + dow.value,
            )
        }
    return Wrapped2026Summary(
        periodStart = start,
        periodEnd = end,
        firstObservedDate = start,
        recordedTokens = 9_800_000L,
        cacheReadTokens = 4_600_000L,
        reasoningTokens = 1_300_000L,
        sessions = 1_420,
        apiCalls = 11_840,
        activeDays = days.count { it.apiCalls > 0 },
        bestStreakDays = 25,
        peakDay = start.plusDays(332),
        peakDayTokens = 214_000L,
        peakDayCalls = 196,
        avgTokensPerSession = 6_901L,
        days = days,
        topModel = models.first(),
        topTool = tools.first(),
        topSkill = skills.first(),
        topModels = models,
        topTools = tools,
        topSkills = skills,
        monthlyActivity = monthly,
        busiestMonth = peakMonth?.month,
        busiestMonthTokens = peakMonth?.tokens ?: 0L,
        busiestMonthCalls = peakMonth?.apiCalls ?: 0,
        favoriteWeekday = DayOfWeek.WEDNESDAY,
        inputTokens = 7_000_000L,
        outputTokens = 2_800_000L,
        cacheHitPercent = 40,
        avgTokensPerActiveDay = 36_842L,
        avgCallsPerSession = 8,
        distinctModels = models.size,
        distinctTools = 18,
        distinctSkills = 12,
        totalToolCalls = 6_440L,
        totalSkillLoads = 312,
        totalSkillEdits = 48,
        topTasks = tasks,
        weekdayActivity = weekdays,
        longestBreakDays = 9,
        totalMessages = 24_860,
        totalStoredSessions = 1_420,
        avgMessagesPerSession = 17,
        topProviders =
            listOf(
                WrappedBreakdown("anthropic", 5_400_000L, 55, true),
                WrappedBreakdown("openai", 2_600_000L, 26, true),
                WrappedBreakdown("google", 1_200_000L, 12, true),
            ),
        topSources =
            listOf(
                WrappedBreakdown("android", 58L, 58, false),
                WrappedBreakdown("desktop", 29L, 29, false),
                WrappedBreakdown("telegram", 13L, 13, false),
            ),
        hourlyActivity =
            (0..23).map { hour ->
                val count =
                    when (hour) {
                        23 -> 19
                        22, 0 -> 14
                        1 -> 9
                        in 14..21 -> 5 + (hour % 4)
                        else -> hour % 3
                    }
                WrappedHourBucket(hour = hour, count = count)
            },
        peakHour = 23,
        persona = WrappedPersona.NIGHT_OWL,
    )
}

@Preview(name = "Wrapped Story Insights Dark", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WrappedStoryInsightsDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Wrapped2026StoryView(
            summary = previewWrappedSample(),
            loading = false,
            isOfflineFallback = false,
            hideNames = false,
            exporting = false,
            shareError = false,
            onDismiss = {},
            onHideNamesChange = {},
            onSharePng = {},
            onTipClick = {},
            initialPage = 6,
        )
    }
}

@Preview(name = "Wrapped Story Intro Dark", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WrappedStoryIntroDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Wrapped2026StoryView(
            summary = previewWrappedSample(),
            loading = false,
            isOfflineFallback = false,
            hideNames = false,
            exporting = false,
            shareError = false,
            onDismiss = {},
            onHideNamesChange = {},
            onSharePng = {},
            onTipClick = {},
            initialPage = 0,
        )
    }
}

@Preview(name = "Wrapped Story Volume Dark", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WrappedStoryVolumeDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Wrapped2026StoryView(
            summary = previewWrappedSample(),
            loading = false,
            isOfflineFallback = false,
            hideNames = false,
            exporting = false,
            shareError = false,
            onDismiss = {},
            onHideNamesChange = {},
            onSharePng = {},
            onTipClick = {},
            initialPage = 1,
        )
    }
}

@Preview(name = "Wrapped Story Models Light", widthDp = 390, heightDp = 844)
@Composable
private fun WrappedStoryModelsLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Wrapped2026StoryView(
            summary = previewWrappedSample(),
            loading = false,
            isOfflineFallback = false,
            hideNames = false,
            exporting = false,
            shareError = false,
            onDismiss = {},
            onHideNamesChange = {},
            onSharePng = {},
            onTipClick = {},
            initialPage = 4,
        )
    }
}

@Preview(name = "Wrapped Story Peak Dark", widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WrappedStoryPeakDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Wrapped2026StoryView(
            summary = previewWrappedSample(),
            loading = false,
            isOfflineFallback = false,
            hideNames = false,
            exporting = false,
            shareError = false,
            onDismiss = {},
            onHideNamesChange = {},
            onSharePng = {},
            onTipClick = {},
            initialPage = 3,
        )
    }
}

@Preview(name = "Wrapped recap dark", widthDp = 360, heightDp = 860, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WrappedRecapDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            Wrapped2026SheetContent(
                summary = previewWrappedSample(),
                loading = false,
                isOfflineFallback = false,
                showSharePreview = false,
                hideNames = false,
                exporting = false,
                shareError = false,
                onDismiss = {},
                onOpenSharePreview = {},
                onBackFromShare = {},
                onHideNamesChange = {},
                onSharePng = {},
                onTipClick = {},
            )
        }
    }
}

@Preview(name = "Wrapped recap light", widthDp = 360, heightDp = 860)
@Composable
private fun WrappedRecapLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            Wrapped2026SheetContent(
                summary = previewWrappedSample(),
                loading = false,
                isOfflineFallback = false,
                showSharePreview = false,
                hideNames = false,
                exporting = false,
                shareError = false,
                onDismiss = {},
                onOpenSharePreview = {},
                onBackFromShare = {},
                onHideNamesChange = {},
                onSharePng = {},
                onTipClick = {},
            )
        }
    }
}

@Preview(name = "Wrapped share dark", widthDp = 360, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WrappedShareDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            Wrapped2026SheetContent(
                summary = previewWrappedSample(),
                loading = false,
                isOfflineFallback = false,
                showSharePreview = true,
                hideNames = false,
                exporting = false,
                shareError = false,
                onDismiss = {},
                onOpenSharePreview = {},
                onBackFromShare = {},
                onHideNamesChange = {},
                onSharePng = {},
                onTipClick = {},
            )
        }
    }
}

@Preview(name = "Wrapped share redacted", widthDp = 360, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WrappedShareRedactedPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            Wrapped2026SheetContent(
                summary = previewWrappedSample(),
                loading = false,
                isOfflineFallback = false,
                showSharePreview = true,
                hideNames = true,
                exporting = false,
                shareError = false,
                onDismiss = {},
                onOpenSharePreview = {},
                onBackFromShare = {},
                onHideNamesChange = {},
                onSharePng = {},
                onTipClick = {},
            )
        }
    }
}

@Preview(name = "Wrapped offline fallback", widthDp = 360, heightDp = 580, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WrappedFallbackDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            Wrapped2026SheetContent(
                summary = null,
                loading = false,
                isOfflineFallback = true,
                showSharePreview = false,
                hideNames = false,
                exporting = false,
                shareError = false,
                onDismiss = {},
                onOpenSharePreview = {},
                onBackFromShare = {},
                onHideNamesChange = {},
                onSharePng = {},
                onTipClick = {},
            )
        }
    }
}

@Preview(name = "Wrapped narrow RTL large text", widthDp = 320, heightDp = 960, fontScale = 1.5f, locale = "ar")
@Composable
private fun WrappedNarrowRtlPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            Wrapped2026SheetContent(
                summary = previewWrappedSample(),
                loading = false,
                isOfflineFallback = false,
                showSharePreview = false,
                hideNames = false,
                exporting = false,
                shareError = false,
                onDismiss = {},
                onOpenSharePreview = {},
                onBackFromShare = {},
                onHideNamesChange = {},
                onSharePng = {},
                onTipClick = {},
            )
        }
    }
}
