package com.m57.hermescontrol.ui.achievements

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.Achievement
import com.m57.hermescontrol.data.model.RecentUnlock
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SearchBar
import com.m57.hermescontrol.ui.common.SectionHeader
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.StatusBadge
import com.m57.hermescontrol.ui.common.StatusBadgeType
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.resolvedToastMessage
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
fun AchievementsScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    viewModel: AchievementsViewModel = viewModel { AchievementsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dataScope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()
    val locales = LocalConfiguration.current.locales
    val localeLang = if (locales.isEmpty) null else locales[0]?.language
    val loc = remember(localeLang) { AchievementLocale(localeLang == "ru") }
    var query by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    val filteredAchievements =
        remember(query, state.activeCategory, state.activeState, state.achievements, localeLang) {
            state.achievements.filter { a ->
                val matchesSearch =
                    query.isEmpty() ||
                        loc.name(a.id, a.name).contains(query, ignoreCase = true) ||
                        loc.description(a.id, a.description)?.contains(query, ignoreCase = true) == true ||
                        loc.category(a.category)?.contains(query, ignoreCase = true) == true
                val matchesCategory =
                    state.activeCategory == null || a.category == state.activeCategory
                val matchesState =
                    state.activeState == null || a.state == state.activeState
                matchesSearch && matchesCategory && matchesState
            }
        }

    LaunchedEffect(dataScope) {
        viewModel.clearScopeOwnedState()
        viewModel.loadAchievements()
        viewModel.loadRecentUnlocks()
    }

    ToastEffect(
        toastMessage = resolvedToastMessage(state.toastRes, state.toastArgs, state.toastMessage),
        onClearToast = viewModel::clearToast,
    )

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(stringResource(R.string.achievements_reset_title)) },
            text = { Text(stringResource(R.string.achievements_reset_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        viewModel.resetState()
                    },
                ) {
                    Text(
                        stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    HermesScaffold(
        title = { Text(stringResource(R.string.screen_achievements)) },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
        isRefreshing = state.isLoading,
        onRefresh = {
            viewModel.loadAchievements(forceRefresh = true)
            viewModel.loadRecentUnlocks()
        },
        modifier = modifier,
        actions = {
            Box {
                HermesIconButton(
                    imageVector = Icons.Default.MoreVert,
                    label = stringResource(R.string.achievements_menu_desc),
                    onClick = { showMenu = true },
                )
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.achievements_action_rescan)) },
                        onClick = {
                            showMenu = false
                            viewModel.rescan()
                        },
                        enabled = !state.isRescanning,
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.achievements_action_reset),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            showMenu = false
                            showResetDialog = true
                        },
                    )
                }
            }
        },
    ) { paddingValues ->
        when {
            state.isLoading && state.achievements.isEmpty() -> {
                SkeletonListState()
            }

            state.errorMessage != null && state.achievements.isEmpty() -> {
                ErrorState(
                    message = state.errorMessage ?: "",
                    onRetry = { viewModel.loadAchievements() },
                )
            }

            state.achievements.isEmpty() -> {
                EmptyState(
                    title = stringResource(R.string.achievements_empty_title),
                    subtitle = stringResource(R.string.achievements_empty_desc),
                    icon = Icons.Filled.Refresh,
                )
            }

            else -> {
                val contentInset = Modifier.padding(horizontal = 16.dp)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Search
                    item(key = "search") {
                        SearchBar(
                            modifier = contentInset,
                            query = query,
                            onQueryChange = { query = it },
                            placeholder = stringResource(R.string.achievements_search_hint),
                        )
                    }

                    // Header stats
                    item(key = "stats") {
                        StatsRow(
                            modifier = contentInset,
                            unlockedCount = state.unlockedCount,
                            discoveredCount = state.discoveredCount,
                            secretCount = state.secretCount,
                            totalCount = state.totalCount,
                        )
                    }

                    // Scan status
                    item(key = "scan_status") {
                        ScanStatusChip(
                            modifier = contentInset,
                            scanState = state.scanState,
                            isStale = state.isStale,
                            scanLastError = state.scanLastError,
                            scanRunCount = state.scanRunCount,
                            isRescanning = state.isRescanning,
                        )
                    }

                    // Category filters
                    if (state.categories.isNotEmpty()) {
                        item(key = "category_filters") {
                            CategoryFilterRow(
                                categories = state.categories,
                                activeCategory = state.activeCategory,
                                onCategorySelected = { selected ->
                                    viewModel.setActiveCategory(
                                        if (selected == state.activeCategory) null else selected,
                                    )
                                },
                                loc = loc,
                            )
                        }
                    }

                    // State filters
                    item(key = "state_filters") {
                        StateFilterRow(
                            activeState = state.activeState,
                            onStateSelected = { selected ->
                                viewModel.setActiveState(
                                    if (selected == state.activeState) null else selected,
                                )
                            },
                        )
                    }

                    // Recent unlocks
                    if (state.recentUnlocks.isNotEmpty()) {
                        item(key = "recent_header") {
                            SectionHeader(
                                modifier = contentInset,
                                title = stringResource(R.string.achievements_recent_title),
                            )
                        }
                        items(
                            items = state.recentUnlocks.take(3),
                            key = { "recent_${it.id}" },
                        ) { unlock ->
                            RecentUnlockCard(unlock = unlock, loc = loc, modifier = contentInset)
                        }
                    }

                    // Achievement count label
                    item(key = "count_label") {
                        Text(
                            text =
                                stringResource(
                                    R.string.achievements_count_label,
                                    filteredAchievements.size,
                                    state.totalCount,
                                ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = contentInset.padding(top = 4.dp),
                        )
                    }

                    // Achievement cards
                    items(filteredAchievements, key = { it.id }) { achievement ->
                        AchievementCard(
                            modifier = contentInset,
                            achievement = achievement,
                            loc = loc,
                        )
                    }
                }
            }
        }
    }
}

// ── Stats Row ──────────────────────────────────────────────────────────

@Composable
internal fun StatsRow(
    unlockedCount: Int,
    discoveredCount: Int,
    secretCount: Int,
    totalCount: Int,
    modifier: Modifier = Modifier,
) {
    val pills =
        listOf(
            Triple(
                stringResource(R.string.achievements_stat_unlocked),
                unlockedCount,
                MaterialTheme.colorScheme.primary,
            ),
            Triple(
                stringResource(R.string.achievements_stat_discovered),
                discoveredCount,
                MaterialTheme.colorScheme.tertiary,
            ),
            Triple(stringResource(R.string.achievements_stat_secret), secretCount, MaterialTheme.colorScheme.error),
            Triple(
                stringResource(R.string.achievements_stat_total),
                totalCount,
                MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    // Four tiles in one row only fit at normal text size. With large text a label like
    // "Discovered" is wider than a quarter of the screen, so use two rows of two instead.
    val rows = if (LocalDensity.current.fontScale > STATS_TWO_ROW_FONT_SCALE) pills.chunked(2) else listOf(pills)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, count, color) ->
                    StatPill(
                        label = label,
                        value = "$count",
                        color = color,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private const val STATS_TWO_ROW_FONT_SCALE = 1.15f

@Composable
private fun StatPill(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    androidx.compose.material3.Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.12f),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = color,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color.copy(alpha = 0.8f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ── Scan Status Chip ───────────────────────────────────────────────────

@Composable
internal fun ScanStatusChip(
    scanState: String,
    isStale: Boolean,
    scanLastError: String?,
    scanRunCount: Int,
    isRescanning: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (label, type) =
            when {
                isRescanning -> stringResource(R.string.achievements_scan_scanning) to StatusBadgeType.INFO
                scanState == "running" -> stringResource(R.string.achievements_scan_running) to StatusBadgeType.WARNING
                scanLastError != null -> stringResource(R.string.achievements_scan_error) to StatusBadgeType.ERROR
                else -> stringResource(R.string.achievements_scan_idle) to StatusBadgeType.SUCCESS
            }
        StatusBadge(text = label, status = type)

        if (isStale) {
            StatusBadge(
                text = stringResource(R.string.achievements_stale),
                status = StatusBadgeType.WARNING,
            )
        }

        if (scanRunCount > 0) {
            Text(
                text = stringResource(R.string.achievements_scan_count, scanRunCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ── Category Filter Row ────────────────────────────────────────────────

@Composable
internal fun CategoryFilterRow(
    categories: List<String>,
    activeCategory: String?,
    onCategorySelected: (String) -> Unit,
    loc: AchievementLocale = AchievementLocale(ru = false),
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all_cat") {
            FilterChip(
                selected = activeCategory == null,
                onClick = { onCategorySelected("") },
                label = { Text(stringResource(R.string.achievements_filter_all)) },
            )
        }
        items(categories, key = { it }) { category ->
            FilterChip(
                selected = category == activeCategory,
                onClick = { onCategorySelected(category) },
                label = { Text(loc.category(category) ?: category) },
            )
        }
    }
}

// ── State Filter Row ───────────────────────────────────────────────────

@Composable
internal fun StateFilterRow(
    activeState: String?,
    onStateSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val filters =
        listOf(
            stringResource(R.string.achievements_filter_all) to null,
            stringResource(R.string.achievements_state_unlocked) to "unlocked",
            stringResource(R.string.achievements_state_discovered) to "discovered",
            stringResource(R.string.achievements_state_secret) to "secret",
        )
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(filters, key = { it.second ?: "all" }) { (label, stateValue) ->
            FilterChip(
                selected = activeState == stateValue,
                onClick = { onStateSelected(stateValue ?: "") },
                label = { Text(label) },
                colors =
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor =
                            when (stateValue) {
                                "unlocked" -> MaterialTheme.colorScheme.primaryContainer
                                "discovered" -> MaterialTheme.colorScheme.tertiaryContainer
                                "secret" -> MaterialTheme.colorScheme.errorContainer
                                else -> MaterialTheme.colorScheme.secondaryContainer
                            },
                    ),
            )
        }
    }
}

// ── Recent Unlock Card ─────────────────────────────────────────────────

@Composable
private fun RecentUnlockCard(
    unlock: RecentUnlock,
    loc: AchievementLocale,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
            ),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = AchievementIcon.emoji(unlock.icon), style = MaterialTheme.typography.headlineSmall)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = loc.name(unlock.id, unlock.name),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                loc.tier(unlock.tier)?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            unlock.unlockedAt?.let {
                Text(
                    text = formatTimestamp(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ── Achievement Card ───────────────────────────────────────────────────

@Composable
private fun AchievementCard(
    achievement: Achievement,
    loc: AchievementLocale,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val pct = achievement.progressPct?.toFloat()?.div(100f) ?: 0f
    val isUnlocked = achievement.unlocked
    val isDiscovered = achievement.discovered && !isUnlocked

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    when {
                        isUnlocked -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        isDiscovered -> MaterialTheme.colorScheme.surfaceVariant
                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                    },
            ),
        border =
            if (isUnlocked) {
                androidx.compose.foundation.BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                )
            } else {
                null
            },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header row: icon + name + tier badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    // Icon emoji
                    Text(
                        text = AchievementIcon.emoji(achievement.icon),
                        style = MaterialTheme.typography.headlineMedium,
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = loc.name(achievement.id, achievement.name),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        loc.category(achievement.category)?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Tier / state badge
                val stateText =
                    when {
                        isUnlocked -> loc.tier(achievement.tier) ?: "\uD83C\uDFC6"
                        achievement.state == "secret" -> "\u2753"
                        isDiscovered -> "\uD83D\uDD13"
                        else -> "\u2753"
                    }
                val stateColor =
                    when {
                        isUnlocked -> MaterialTheme.colorScheme.primary
                        achievement.state == "secret" -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                Text(
                    text = stateText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = stateColor,
                )
            }

            // Description
            loc.description(achievement.id, achievement.description)?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Progress bar (discovered but not unlocked)
            if (isDiscovered) {
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text =
                            stringResource(
                                R.string.achievements_label_progress,
                                achievement.progress?.toInt() ?: 0,
                                achievement.nextThreshold?.toInt() ?: 0,
                            ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "${achievement.progressPct?.toInt() ?: 0}%",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                LinearProgressIndicator(
                    progress = { pct.coerceIn(0f, 1f) },
                    modifier =
                        Modifier
                            .fillMaxWidth(),
                    color = MaterialTheme.colorScheme.tertiary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }

            // Unlocked progress bar and unlocked_at
            if (isUnlocked) {
                achievement.unlockedAt?.let {
                    Text(
                        text = stringResource(R.string.achievements_unlocked_at, formatTimestamp(it)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // Expandable criteria
            loc.criteria(achievement.criteria)?.let { criteria ->
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { expanded = !expanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text =
                            if (expanded) {
                                stringResource(
                                    R.string.achievements_criteria_hide,
                                )
                            } else {
                                stringResource(R.string.achievements_criteria_show)
                            },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically(),
                    exit = shrinkVertically(),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = criteria,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Surface(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape,
    color: Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit,
) {
    androidx.compose.material3.Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        content = content,
    )
}

// ── Helpers ────────────────────────────────────────────────────────────

private fun formatTimestamp(epochSeconds: Long): String {
    val sdf = java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
    return sdf.format(java.util.Date(epochSeconds * 1000))
}
