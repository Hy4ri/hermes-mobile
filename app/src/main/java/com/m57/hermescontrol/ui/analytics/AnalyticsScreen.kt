package com.m57.hermescontrol.ui.analytics

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.AnalyticsDailyEntry
import com.m57.hermescontrol.data.model.AnalyticsResponse
import com.m57.hermescontrol.data.model.AnalyticsSkillsSummary
import com.m57.hermescontrol.data.model.AnalyticsTotals
import com.m57.hermescontrol.data.model.ModelsAnalyticsModelEntry
import com.m57.hermescontrol.data.model.ModelsAnalyticsResponse
import com.m57.hermescontrol.data.model.calendarSeries
import com.m57.hermescontrol.data.model.recordedEstimate
import com.m57.hermescontrol.data.model.summary
import com.m57.hermescontrol.data.wrapped.Wrapped2026Notice
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.billing.BillingBody
import com.m57.hermescontrol.ui.billing.BillingViewModel
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.listContentPadding
import com.m57.hermescontrol.ui.common.listItemSpacing
import com.m57.hermescontrol.ui.wrapped.Wrapped2026Banner
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
fun AnalyticsScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
) {
    val viewModel: AnalyticsViewModel = viewModel { AnalyticsViewModel() }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val showBilling = !BuildConfig.PLAY_DISTRIBUTION
    val billingViewModel: BillingViewModel? =
        if (showBilling) {
            viewModel { BillingViewModel() }
        } else {
            null
        }
    val billingState = billingViewModel?.uiState?.collectAsStateWithLifecycle()?.value
    val visibleTabs =
        remember(showBilling) {
            if (showBilling) {
                AnalyticsTab.entries
            } else {
                AnalyticsTab.entries.filter { it != AnalyticsTab.BILLING }
            }
        }
    var selectedTab by rememberSaveable { mutableStateOf(AnalyticsTab.OVERVIEW) }
    val activeTab = if (selectedTab in visibleTabs) selectedTab else AnalyticsTab.OVERVIEW

    HermesScaffold(
        title = { Text(stringResource(R.string.screen_analytics)) },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
        isRefreshing =
            if (activeTab == AnalyticsTab.BILLING) {
                billingState?.isLoading == true
            } else {
                state.loading && state.hasData
            },
        onRefresh = {
            if (activeTab == AnalyticsTab.BILLING) {
                billingViewModel?.load()
            } else {
                viewModel.refresh()
            }
        },
        modifier = modifier,
    ) {
        AnalyticsContent(
            state = state,
            onDaysSelected = viewModel::setDays,
            onScopeModeSelected = viewModel::setScopeMode,
            onRetry = viewModel::refresh,
            visibleTabs = visibleTabs,
            selectedTab = activeTab,
            onSelectTab = { selectedTab = it },
            billingViewModel = billingViewModel,
        )
    }
}

private enum class AnalyticsTab(
    val label: Int,
) {
    OVERVIEW(R.string.analytics_tab_overview),
    MODELS(R.string.analytics_tab_models),
    SKILLS(R.string.analytics_tab_skills),
    TOOLS(R.string.analytics_tab_tools),
    BILLING(R.string.analytics_tab_usage_billing),
}

@Composable
private fun AnalyticsContent(
    state: AnalyticsUiState,
    onDaysSelected: (Int) -> Unit,
    onScopeModeSelected: (AnalyticsScopeMode) -> Unit = {},
    onRetry: () -> Unit,
    initialTab: AnalyticsTab = AnalyticsTab.OVERVIEW,
    visibleTabs: List<AnalyticsTab> = AnalyticsTab.entries.filter { it != AnalyticsTab.BILLING },
    selectedTab: AnalyticsTab? = null,
    onSelectTab: ((AnalyticsTab) -> Unit)? = null,
    billingViewModel: BillingViewModel? = null,
) {
    var localSelected by rememberSaveable { mutableStateOf(initialTab) }
    val selected = (selectedTab ?: localSelected).let { if (it in visibleTabs) it else visibleTabs.first() }
    val selectedIndex = visibleTabs.indexOf(selected).coerceAtLeast(0)
    val tabState = rememberSaveableStateHolder()

    Column(modifier = Modifier.fillMaxSize()) {
        if (selected != AnalyticsTab.BILLING) {
            if (state.canShowAllProfiles) {
                ProfileScopeSelector(
                    state = state,
                    onSelect = onScopeModeSelected,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            DayRangeSelector(
                selected = state.days,
                onSelect = onDaysSelected,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        SecondaryScrollableTabRow(
            selectedTabIndex = selectedIndex,
            edgePadding = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            visibleTabs.forEach { tab ->
                Tab(
                    selected = tab == selected,
                    onClick = {
                        if (onSelectTab != null) {
                            onSelectTab(tab)
                        } else {
                            localSelected = tab
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    BreakdownTabLabel(stringResource(tab.label))
                }
            }
        }
        tabState.SaveableStateProvider(selected.name) {
            if (selected == AnalyticsTab.BILLING && billingViewModel != null) {
                BillingBody(
                    viewModel = billingViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                AnalyticsResults(state, selected, onRetry)
            }
        }
    }
}

@Composable
private fun AnalyticsResults(
    state: AnalyticsUiState,
    tab: AnalyticsTab,
    onRetry: () -> Unit,
) {
    val usage = state.usage.data
    var showDaily by rememberSaveable { mutableStateOf(false) }
    var showAuxiliary by rememberSaveable { mutableStateOf(false) }
    val models = state.models.data
    val usesModelEndpoint = tab == AnalyticsTab.MODELS
    val loading =
        if (usesModelEndpoint) {
            state.models.loading || (models == null && state.usage.loading)
        } else {
            state.usage.loading
        }
    val hasData = if (usesModelEndpoint) models != null || !usage?.by_model.isNullOrEmpty() else usage != null
    val activePartial = if (usesModelEndpoint) state.models.partial else state.usage.partial
    val activeSectionLoading = if (usesModelEndpoint) state.models.loading else state.usage.loading
    val activeError = if (usesModelEndpoint) state.models.error else state.usage.error
    val activeHasData = if (usesModelEndpoint) models != null else usage != null
    val showPartialLoading =
        state.scopeMode == AnalyticsScopeMode.AllProfiles &&
            activeSectionLoading &&
            activePartial != null &&
            activePartial.loadedProfiles > 0
    val partialFailure =
        state.scopeMode == AnalyticsScopeMode.AllProfiles &&
            !activeSectionLoading &&
            activeError != null &&
            activeHasData &&
            activePartial != null &&
            activePartial.loadedProfiles < activePartial.totalProfiles

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = listContentPadding,
        verticalArrangement = listItemSpacing,
    ) {
        if (!hasData && loading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }
        if (showPartialLoading) {
            item(key = "partial-loading") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    activePartial.let {
                        Text(
                            text =
                                stringResource(
                                    R.string.analytics_partial_profiles_loading,
                                    it.loadedProfiles,
                                    it.totalProfiles,
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (partialFailure) {
            item(key = "partial-failure") {
                activePartial.let {
                    RefreshNotice(
                        message =
                            stringResource(
                                R.string.analytics_partial_profiles_loaded,
                                it.loadedProfiles,
                                it.totalProfiles,
                            ),
                        onRetry = onRetry,
                    )
                }
            }
        }
        if (!usesModelEndpoint && state.usage.error != null && !partialFailure) {
            item {
                RefreshNotice(
                    message =
                        stringResource(
                            if (usage == null) R.string.analytics_usage_unavailable else R.string.analytics_usage_stale,
                        ),
                    onRetry = onRetry,
                )
            }
        }
        when (tab) {
            AnalyticsTab.BILLING -> {}

            AnalyticsTab.OVERVIEW -> {
                if (Wrapped2026Notice.isInWindow()) {
                    item(key = "wrapped-2026-banner") {
                        Wrapped2026Banner(onClick = { Wrapped2026Notice.openManually() })
                    }
                }
                if (usage != null) {
                    val empty =
                        usage.totals.total_sessions == 0 &&
                            (usage.totals.total_api_calls ?: 0) == 0 &&
                            usage.summary().tokens == 0L &&
                            usage.daily.isEmpty() &&
                            usage.by_task.isEmpty()
                    if (empty) {
                        item {
                            EmptyState(
                                title = stringResource(R.string.analytics_empty_title),
                                subtitle = stringResource(R.string.analytics_empty_desc),
                                icon = Icons.Filled.BarChart,
                            )
                        }
                    } else {
                        item { TotalsCard(usage) }
                        item { UsageTrend(usage, showCost = false) }
                        item { UsageTrend(usage, showCost = true) }
                        val daily = usage.daily.sortedByDescending { it.day }
                        if (daily.isNotEmpty()) {
                            item(key = "daily-disclosure") {
                                AnalyticsDisclosure(
                                    title = stringResource(R.string.analytics_daily_details),
                                    subtitle = stringResource(R.string.analytics_recorded_dates, daily.size),
                                    expanded = showDaily,
                                    onToggle = { showDaily = !showDaily },
                                )
                            }
                            if (showDaily) {
                                itemsIndexed(daily, key = { index, day -> "daily_" + day.day + "_$index" }) { _, day ->
                                    DailyUsageCard(day)
                                }
                            }
                        }
                        val auxiliaryModels = usage.by_model.filter { it.aux_tasks.isNotEmpty() }
                        if (usage.by_task.isNotEmpty() || auxiliaryModels.isNotEmpty()) {
                            item(key = "auxiliary-disclosure") {
                                AnalyticsDisclosure(
                                    title = stringResource(R.string.analytics_auxiliary_usage),
                                    subtitle = stringResource(R.string.analytics_auxiliary_note),
                                    expanded = showAuxiliary,
                                    onToggle = { showAuxiliary = !showAuxiliary },
                                )
                            }
                            if (showAuxiliary) {
                                itemsIndexed(usage.by_task, key = {
                                    index,
                                    task,
                                    ->
                                    "aux_" + task.task + "_$index"
                                }) { _, task ->
                                    AuxiliaryTaskCard(task)
                                }
                                if (auxiliaryModels.isNotEmpty()) {
                                    item { BreakdownHeading(stringResource(R.string.analytics_aux_by_model)) }
                                    itemsIndexed(auxiliaryModels, key = {
                                        index,
                                        _,
                                        ->
                                        "aux_model_$index"
                                    }) { _, model ->
                                        ModelAuxiliaryCard(model.model, model.aux_tasks)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnalyticsTab.MODELS -> {
                if (state.models.error != null && !partialFailure) {
                    item {
                        RefreshNotice(
                            message =
                                stringResource(
                                    if (models ==
                                        null
                                    ) {
                                        R.string.analytics_models_unavailable
                                    } else {
                                        R.string.analytics_models_stale
                                    },
                                ),
                            onRetry = onRetry,
                        )
                    }
                }
                val detailed = models?.models.orEmpty()
                val fallback = usage?.by_model.orEmpty()
                when {
                    detailed.isNotEmpty() -> {
                        item {
                            BreakdownHeading(
                                stringResource(
                                    R.string.analytics_models_count,
                                    detailed.map { it.model }.distinct().size,
                                ),
                            )
                        }
                        itemsIndexed(detailed, key = { index, it -> "model_${it.model}_$index" }) { _, model ->
                            ModelRow(model)
                        }
                    }

                    fallback.isNotEmpty() -> {
                        item {
                            BreakdownHeading(
                                stringResource(
                                    R.string.analytics_models_count,
                                    fallback.map { it.model }.distinct().size,
                                ),
                            )
                        }
                        itemsIndexed(fallback, key = { index, it -> "fallback_${it.model}_$index" }) { _, entry ->
                            ModelEntryRow(entry)
                        }
                    }

                    !loading && state.models.error == null -> {
                        item { BreakdownHeading(stringResource(R.string.analytics_no_model_data)) }
                    }
                }
            }

            AnalyticsTab.SKILLS -> {
                if (usage != null) {
                    val skills = usage.skills.top_skills
                    if (skills.isEmpty()) {
                        item { BreakdownHeading(stringResource(R.string.analytics_no_skill_data)) }
                    } else {
                        item { SkillTotals(usage.skills.summary) }
                        itemsIndexed(skills, key = { index, it -> "skill_${it.skill}_$index" }) { _, skill ->
                            SkillRow(skill)
                        }
                    }
                }
            }

            AnalyticsTab.TOOLS -> {
                if (usage != null) {
                    val tools = usage.tools
                    if (tools.isEmpty()) {
                        item { BreakdownHeading(stringResource(R.string.analytics_no_tool_data)) }
                    } else {
                        item {
                            BreakdownHeading(
                                stringResource(
                                    R.string.analytics_tools_count,
                                    tools.size,
                                    tools.sumOf { it.count.toLong() },
                                ),
                            )
                        }
                        itemsIndexed(tools, key = { index, it -> "tool_${it.tool}_$index" }) { _, tool ->
                            ToolRow(tool)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BreakdownHeading(text: String) {
    Text(text, modifier = Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun ProfileScopeSelector(
    state: AnalyticsUiState,
    onSelect: (AnalyticsScopeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeLabel =
        state.activeProfileLabel.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.analytics_scope_active_profile)
    val activeDescription = stringResource(R.string.analytics_scope_active_profile_desc, activeLabel)
    val allDescription =
        stringResource(R.string.analytics_scope_all_profiles_desc, state.availableProfiles.size)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            modifier = Modifier.weight(1f).semantics { contentDescription = activeDescription },
            selected = state.scopeMode == AnalyticsScopeMode.ActiveProfile,
            onClick = { onSelect(AnalyticsScopeMode.ActiveProfile) },
            label = {
                Text(
                    text = activeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            },
        )
        FilterChip(
            modifier = Modifier.weight(1.3f).semantics { contentDescription = allDescription },
            selected = state.scopeMode == AnalyticsScopeMode.AllProfiles,
            onClick = { onSelect(AnalyticsScopeMode.AllProfiles) },
            label = {
                Text(
                    text = stringResource(R.string.analytics_scope_all_profiles, state.availableProfiles.size),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            },
        )
    }
}

@Composable
private fun DayRangeSelector(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        analyticsWindows.forEach { days ->
            val rangeDescription = stringResource(R.string.analytics_days, days)
            FilterChip(
                modifier = Modifier.weight(1f).semantics { contentDescription = rangeDescription },
                selected = days == selected,
                onClick = { onSelect(days) },
                label = {
                    Text(
                        text = stringResource(R.string.analytics_days_short, days),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                },
            )
        }
    }
}

@Composable
private fun BreakdownTabLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RefreshNotice(
    message: String,
    onRetry: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
        }
    }
}

@Composable
private fun TotalsCard(usage: AnalyticsResponse) {
    val totals = usage.totals
    val summary = usage.summary()
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OverviewMetric(
                    value = formatTokens(summary.tokens),
                    label = stringResource(R.string.analytics_recorded_tokens),
                    modifier = Modifier.weight(1f),
                    headline = true,
                )
                val activeDaysDescription = stringResource(R.string.analytics_active_days, summary.activeDays)
                OverviewMetric(
                    value = summary.activeDays.toString(),
                    label = stringResource(R.string.analytics_active_days_label),
                    modifier = Modifier.weight(1f).clearAndSetSemantics { contentDescription = activeDaysDescription },
                    headline = true,
                )
            }
            HorizontalDivider()
            MetricPair(
                firstLabel = stringResource(R.string.analytics_sessions),
                first = totals.total_sessions.toString(),
                secondLabel = stringResource(R.string.analytics_api_calls),
                second = (totals.total_api_calls ?: 0).toString(),
            )
            MetricPair(
                firstLabel = stringResource(R.string.analytics_input_tokens),
                first = formatTokens(summary.inputTokens),
                secondLabel = stringResource(R.string.analytics_output_tokens),
                second = formatTokens(summary.outputTokens),
            )
            val unavailable = stringResource(R.string.analytics_metric_unavailable)
            MetricPair(
                firstLabel = stringResource(R.string.analytics_cache_read),
                first = totals.total_cache_read?.let(::formatTokens) ?: unavailable,
                secondLabel = stringResource(R.string.analytics_reasoning),
                second = totals.total_reasoning?.let(::formatTokens) ?: unavailable,
            )
            HorizontalDivider()
            UsageCostLines(totals.total_estimated_cost, totals.total_actual_cost, showMissingEstimate = true)
            Text(
                text = stringResource(R.string.analytics_local_estimate_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OverviewMetric(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    headline: Boolean = false,
) {
    Column(modifier) {
        Text(
            value,
            style = if (headline) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
            color = if (headline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun MetricPair(
    firstLabel: String,
    first: String,
    secondLabel: String,
    second: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OverviewMetric(first, firstLabel, Modifier.weight(1f))
        OverviewMetric(second, secondLabel, Modifier.weight(1f))
    }
}

@Composable
private fun UsageTrend(
    usage: AnalyticsResponse,
    showCost: Boolean,
) {
    val daily = remember(usage) { usage.calendarSeries() }
    val hasValues =
        if (showCost) {
            daily.any { recordedEstimate(it.estimated_cost) != null }
        } else {
            daily.any {
                dailyTokens(it) >
                    0.0
            }
        }
    if (!hasValues) return

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(if (showCost) R.string.analytics_daily_cost else R.string.analytics_daily_tokens),
                style = MaterialTheme.typography.titleMedium,
            )
            if (showCost) {
                DailyChart(daily, ::formatCost) { recordedEstimate(it.estimated_cost) ?: 0.0 }
            } else {
                DailyChart(daily, { formatTokens(it.toLong()) }, ::dailyTokens)
            }
        }
    }
}

private fun dailyTokens(entry: AnalyticsDailyEntry): Double =
    (entry.input_tokens ?: 0).toDouble() + (entry.output_tokens ?: 0)

@Composable
private fun DailyChart(
    entries: List<AnalyticsDailyEntry>,
    format: (Double) -> String,
    value: (AnalyticsDailyEntry) -> Double,
) {
    val peak = entries.maxByOrNull(value) ?: return
    val maxValue = value(peak)
    if (maxValue <= 0.0) return
    val primary = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) { DateTimeFormatter.ofPattern("MMM d", locale) }

    fun formatDay(date: String) = dateFormat.format(LocalDate.parse(date))

    Canvas(modifier = Modifier.fillMaxWidth().height(84.dp)) {
        for (fraction in listOf(0f, 0.5f, 1f)) {
            val y = 0.5.dp.toPx() + (size.height - 1.dp.toPx()) * fraction
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
        val slot = size.width / entries.size
        val bar = minOf(slot * 0.72f, 16.dp.toPx())
        entries.forEachIndexed { index, entry ->
            val height = size.height * (value(entry) / maxValue).toFloat().coerceIn(0f, 1f)
            if (height > 0f) {
                drawRoundRect(
                    color = primary,
                    topLeft = Offset(slot * index + (slot - bar) / 2, size.height - height),
                    size = Size(bar, height),
                    cornerRadius = CornerRadius(minOf(2.dp.toPx(), bar / 2, height / 2)),
                )
            }
        }
    }
    // Keep chart labels chronological, including on right-to-left devices.
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Ltr,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatDay(entries.first().day), style = MaterialTheme.typography.labelSmall)
            if (entries.size > 1) Text(formatDay(entries.last().day), style = MaterialTheme.typography.labelSmall)
        }
    }
    Text(
        text = stringResource(R.string.analytics_daily_peak, format(maxValue), formatDay(peak.day)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ModelRow(model: ModelsAnalyticsModelEntry) {
    ModelCard(
        name = model.model,
        provider = model.provider,
        input = model.input_tokens,
        output = model.output_tokens,
        sessions = model.sessions,
        apiCalls = model.api_calls,
        estimate = model.estimated_cost,
        actual = model.actual_cost,
    ) {
        if (model.cache_read_tokens != null || model.reasoning_tokens != null) {
            Text(
                text =
                    listOfNotNull(
                        model.cache_read_tokens?.let {
                            stringResource(
                                R.string.analytics_model_cache,
                                formatTokens(it),
                            )
                        },
                        model.reasoning_tokens?.let {
                            stringResource(
                                R.string.analytics_model_reasoning,
                                formatTokens(it),
                            )
                        },
                    ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        model.tool_calls?.let {
            ModelDetailLine(stringResource(R.string.analytics_model_tool_calls, it))
        }
        model.avg_tokens_per_session?.takeIf { it.isFinite() && it >= 0 }?.let {
            ModelDetailLine(stringResource(R.string.analytics_model_avg_tokens, "%.1f".format(it)))
        }
        formatLastUsed(model.last_used_at)?.let {
            ModelDetailLine(stringResource(R.string.analytics_last_used, it))
        }
        model.capabilities?.let { ModelCapabilityDetails(it) }
    }
}

@Composable
private fun ModelEntryRow(entry: com.m57.hermescontrol.data.model.AnalyticsModelEntry) {
    ModelCard(
        entry.model,
        "",
        entry.input_tokens,
        entry.output_tokens,
        entry.sessions,
        entry.api_calls,
        entry.estimated_cost,
    )
}

@Composable
private fun ModelCard(
    name: String,
    provider: String,
    input: Long?,
    output: Long?,
    sessions: Int,
    apiCalls: Int,
    estimate: Double?,
    actual: Double? = null,
    details: @Composable () -> Unit = {},
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            val total =
                if (input != null && output != null) {
                    stringResource(R.string.analytics_local_tokens_total, formatTokens(input + output))
                } else {
                    null
                }
            val subtitle = listOfNotNull(provider.takeIf { it.isNotBlank() }, total).joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (input != null || output != null) {
                MetricPair(
                    stringResource(R.string.analytics_input_tokens),
                    input?.let(::formatTokens) ?: stringResource(R.string.analytics_metric_unavailable),
                    stringResource(R.string.analytics_output_tokens),
                    output?.let(::formatTokens) ?: stringResource(R.string.analytics_metric_unavailable),
                )
            }
            Text(
                text = stringResource(R.string.analytics_usage_counts, sessions, apiCalls),
                style = MaterialTheme.typography.bodySmall,
            )
            UsageCostLines(estimate, actual)
            details()
        }
    }
}

@Composable
private fun ModelDetailLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SkillTotals(summary: AnalyticsSkillsSummary) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.analytics_skill_totals), style = MaterialTheme.typography.titleSmall)
            MetricPair(
                stringResource(R.string.analytics_skills_used),
                summary.distinct_skills_used.toString(),
                stringResource(R.string.analytics_skill_actions),
                summary.total_skill_actions.toString(),
            )
            Text(
                stringResource(
                    R.string.analytics_skill_views_edits,
                    summary.total_skill_loads,
                    summary.total_skill_edits,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SkillRow(skill: com.m57.hermescontrol.data.model.AnalyticsSkillEntry) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = skill.skill,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text =
                        stringResource(
                            R.string.analytics_skill_uses,
                            skill.total_count,
                            skill.percentage.toInt(),
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.analytics_skill_views_edits, skill.view_count, skill.manage_count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                formatLastUsed(skill.last_used_at)?.let {
                    ModelDetailLine(stringResource(R.string.analytics_last_used, it))
                }
            }
        }
    }
}

@Composable
private fun ToolRow(tool: com.m57.hermescontrol.data.model.AnalyticsToolUsage) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tool.tool,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text =
                        stringResource(
                            R.string.analytics_tool_uses,
                            tool.count,
                            tool.percentage.toInt(),
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatCost(value: Double): String =
    when {
        value < 0.01 -> "<$0.01"
        value >= 100.0 -> "$${"%,.0f".format(value)}"
        else -> "$${"%.2f".format(value)}"
    }

private fun formatTokens(value: Long): String =
    when {
        value >= 1_000_000_000_000L -> "%.1fT".format(value / 1_000_000_000_000.0)
        value >= 1_000_000_000L -> "%.1fB".format(value / 1_000_000_000.0)
        value >= 1_000_000L -> "%.1fM".format(value / 1_000_000.0)
        value >= 1_000L -> "%.1fK".format(value / 1_000.0)
        else -> value.toString()
    }

@Preview(name = "Analytics sample", widthDp = 360, heightDp = 920)
@Preview(name = "Analytics narrow large text", widthDp = 320, heightDp = 960, fontScale = 1.5f)
@Preview(name = "Analytics RTL large text", widthDp = 320, heightDp = 960, fontScale = 1.5f, locale = "ar")
@Composable
private fun AnalyticsContentPreview() = AnalyticsSample(AnalyticsTab.OVERVIEW)

@Preview(name = "Analytics models", widthDp = 360, heightDp = 440)
@Composable
private fun AnalyticsModelsPreview() = AnalyticsSample(AnalyticsTab.MODELS)

@Preview(name = "Analytics all profiles", widthDp = 320, heightDp = 960, fontScale = 1.5f)
@Preview(
    name = "Analytics all profiles dark",
    widthDp = 320,
    heightDp = 960,
    fontScale = 1.5f,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AnalyticsAllProfilesPreview() =
    AnalyticsSample(
        AnalyticsTab.OVERVIEW,
        scopeMode = AnalyticsScopeMode.AllProfiles,
        availableProfiles =
            listOf(
                AnalyticsProfileOption("default", "Default"),
                AnalyticsProfileOption("other", "Other"),
                AnalyticsProfileOption("third", "Third"),
            ),
        activeProfileLabel = "Default",
        usagePartial = AnalyticsPartialStatus(loadedProfiles = 3, totalProfiles = 3),
    )

@Preview(name = "Analytics partial profiles", widthDp = 320, heightDp = 960, fontScale = 1.5f)
@Composable
private fun AnalyticsPartialProfilesPreview() =
    AnalyticsSample(
        AnalyticsTab.OVERVIEW,
        scopeMode = AnalyticsScopeMode.AllProfiles,
        availableProfiles =
            listOf(
                AnalyticsProfileOption("default", "Default"),
                AnalyticsProfileOption("other", "Other"),
                AnalyticsProfileOption("third", "Third"),
            ),
        activeProfileLabel = "Default",
        usagePartial = AnalyticsPartialStatus(loadedProfiles = 2, totalProfiles = 3),
        usageError = "Unavailable",
    )

@Composable
private fun AnalyticsSample(
    tab: AnalyticsTab,
    scopeMode: AnalyticsScopeMode = AnalyticsScopeMode.ActiveProfile,
    availableProfiles: List<AnalyticsProfileOption> = emptyList(),
    activeProfileLabel: String = "",
    usagePartial: AnalyticsPartialStatus? = null,
    usageError: String? = null,
) {
    val usage =
        AnalyticsResponse(
            daily =
                listOf(
                    AnalyticsDailyEntry(
                        day = "2026-12-01",
                        input_tokens = 800,
                        output_tokens = 200,
                        estimated_cost = 0.02,
                        api_calls = 3,
                    ),
                    AnalyticsDailyEntry(
                        day = "2026-12-02",
                        input_tokens = 2000,
                        output_tokens = 400,
                        estimated_cost = 0.04,
                        api_calls = 6,
                    ),
                    AnalyticsDailyEntry(
                        day = "2026-12-04",
                        input_tokens = 1300,
                        output_tokens = 300,
                        estimated_cost = 0.03,
                        api_calls = 4,
                    ),
                ),
            totals =
                AnalyticsTotals(
                    total_input = 4100,
                    total_output = 900,
                    total_cache_read = 700,
                    total_reasoning = 200,
                    total_estimated_cost = 0.09,
                    total_sessions = 4,
                    total_api_calls = 13,
                ),
        )
    HermesControlTheme {
        Surface {
            AnalyticsContent(
                state =
                    AnalyticsUiState(
                        days = 7,
                        scopeMode = scopeMode,
                        activeProfileLabel = activeProfileLabel,
                        availableProfiles = availableProfiles,
                        usage =
                            AnalyticsSection(
                                data = usage,
                                loading = false,
                                error = usageError,
                                partial = usagePartial,
                            ),
                        models =
                            AnalyticsSection(
                                data =
                                    ModelsAnalyticsResponse(
                                        models =
                                            listOf(
                                                ModelsAnalyticsModelEntry(
                                                    model = "Example model",
                                                    provider = "Example provider",
                                                    input_tokens = 4100,
                                                    output_tokens = 900,
                                                    sessions = 4,
                                                    api_calls = 13,
                                                ),
                                            ),
                                    ),
                                loading = false,
                            ),
                    ),
                onDaysSelected = {},
                onRetry = {},
                initialTab = tab,
            )
        }
    }
}
