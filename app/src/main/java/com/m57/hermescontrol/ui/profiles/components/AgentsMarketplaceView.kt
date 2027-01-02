package com.m57.hermescontrol.ui.profiles.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.AgentCatalogEntry
import com.m57.hermescontrol.data.model.AgentRoutineDecl
import com.m57.hermescontrol.data.model.InstalledCatalogAgent
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.FilterChipRow
import com.m57.hermescontrol.ui.common.SearchBar
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.listContentPadding
import com.m57.hermescontrol.ui.common.listItemSpacing
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

@Composable
fun AgentsMarketplaceView(
    entries: List<AgentCatalogEntry>,
    installedByCatalogId: Map<String, List<InstalledCatalogAgent>>,
    recalledAgents: List<InstalledCatalogAgent>,
    query: String,
    tierFilter: String?,
    isLoading: Boolean,
    isUnsupported: Boolean,
    errorMessage: String?,
    onQueryChange: (String) -> Unit,
    onTierFilterChange: (String?) -> Unit,
    onInstall: (AgentCatalogEntry) -> Unit,
    onOpenDetail: (AgentCatalogEntry, String?) -> Unit,
    onOpenRecalled: (InstalledCatalogAgent) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        SearchBar(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = stringResource(R.string.agents_catalog_search_placeholder),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        FilterChipRow(
            chips = listOf(null, "official", "verified", "community"),
            selectedChip = tierFilter,
            onChipSelected = onTierFilterChange,
            modifier = Modifier.padding(vertical = 2.dp),
            chipLabel = { tier ->
                Text(
                    text =
                        when (tier) {
                            null -> stringResource(R.string.agents_catalog_filter_all)
                            "official" -> stringResource(R.string.agents_catalog_filter_official)
                            "verified" -> stringResource(R.string.agents_catalog_filter_verified)
                            "community" -> stringResource(R.string.agents_catalog_filter_community)
                            else -> tier
                        },
                )
            },
        )

        when {
            isLoading && entries.isEmpty() && recalledAgents.isEmpty() -> {
                SkeletonListState()
            }

            isUnsupported -> {
                EmptyState(
                    title = stringResource(R.string.agents_catalog_unsupported_title),
                    subtitle = stringResource(R.string.agents_catalog_unsupported_desc),
                    onAction = onRetry,
                    actionLabel = stringResource(R.string.content_desc_refresh),
                )
            }

            errorMessage != null && entries.isEmpty() -> {
                ErrorState(
                    message = errorMessage,
                    onRetry = onRetry,
                )
            }

            entries.isEmpty() && recalledAgents.isEmpty() -> {
                EmptyState(
                    title = stringResource(R.string.agents_catalog_empty_title),
                    subtitle = stringResource(R.string.agents_catalog_empty_desc),
                    onAction = onRetry,
                    actionLabel = stringResource(R.string.content_desc_refresh),
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = listContentPadding,
                    verticalArrangement = listItemSpacing,
                ) {
                    if (recalledAgents.isNotEmpty()) {
                        item(key = "recalled_header") {
                            Text(
                                text = stringResource(R.string.agents_catalog_recalled_heading),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        items(recalledAgents, key = { "recalled_${it.name}" }) { recalled ->
                            RecalledAgentCard(
                                agent = recalled,
                                onClick = { onOpenRecalled(recalled) },
                            )
                        }
                    }

                    items(entries, key = { it.name }) { entry ->
                        val copies = installedByCatalogId[entry.name].orEmpty()
                        AgentCatalogCard(
                            entry = entry,
                            installedCopies = copies,
                            onInstall = { onInstall(entry) },
                            onOpenDetail = { installedName -> onOpenDetail(entry, installedName) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecalledAgentCard(
    agent: InstalledCatalogAgent,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = agent.effectiveTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                fontWeight = FontWeight.SemiBold,
            )
            agent.recalled?.takeIf { it.isNotBlank() }?.let { reason ->
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            if (agent.recalledPaused == true) {
                Text(
                    text = stringResource(R.string.agents_catalog_recalled_paused),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentCatalogCard(
    entry: AgentCatalogEntry,
    installedCopies: List<InstalledCatalogAgent>,
    onInstall: () -> Unit,
    onOpenDetail: (installedName: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable { onOpenDetail(installedCopies.firstOrNull()?.name) },
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.effectiveTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitleParts =
                        buildList {
                            if (entry.maintainer.isNotBlank()) {
                                add(stringResource(R.string.agents_catalog_maintainer, entry.maintainer))
                            }
                            if (entry.category.isNotBlank()) add(entry.category)
                            entry.version?.takeIf { it.isNotBlank() }?.let { add("v$it") }
                            if (entry.bundled) add(stringResource(R.string.agents_catalog_bundled))
                        }
                    if (subtitleParts.isNotEmpty()) {
                        Text(
                            text = subtitleParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                AgentTierBadge(tier = entry.tier)
            }

            if (entry.description.isNotBlank()) {
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val metaTags =
                buildList {
                    if (entry.toolsets.isNotEmpty()) add("${entry.toolsets.size} toolsets")
                    if (entry.routines.isNotEmpty()) add("${entry.routines.size} routines")
                    if (entry.mcpServers.isNotEmpty()) add("${entry.mcpServers.size} MCP")
                    if (entry.plugins.isNotEmpty()) add("${entry.plugins.size} plugins")
                }
            if (metaTags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    metaTags.forEach { tag ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            if (installedCopies.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    installedCopies.forEach { copy ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.clickable { onOpenDetail(copy.name) },
                        ) {
                            Text(
                                text = stringResource(R.string.agents_catalog_installed_as, copy.name),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (installedCopies.isNotEmpty()) {
                    OutlinedButton(onClick = { onOpenDetail(installedCopies.first().name) }) {
                        Text(stringResource(R.string.agents_catalog_action_setup))
                    }
                } else {
                    OutlinedButton(onClick = { onOpenDetail(null) }) {
                        Text(stringResource(R.string.agents_catalog_action_details))
                    }
                }

                if (entry.needsNewerHermes) {
                    val label =
                        entry.requiresHermes?.takeIf { it.isNotBlank() }?.let {
                            stringResource(R.string.agents_catalog_needs_newer_hermes, it)
                        } ?: stringResource(R.string.agents_catalog_needs_newer_hermes_generic)
                    Button(onClick = {}, enabled = false) {
                        Text(label)
                    }
                } else {
                    Button(onClick = onInstall) {
                        Text(
                            stringResource(
                                if (installedCopies.isEmpty()) {
                                    R.string.agents_catalog_action_install
                                } else {
                                    R.string.agents_catalog_action_install_copy
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AgentTierBadge(
    tier: String,
    modifier: Modifier = Modifier,
) {
    val containerColor =
        when (tier.lowercase()) {
            "official" -> MaterialTheme.colorScheme.primaryContainer
            "verified" -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val contentColor =
        when (tier.lowercase()) {
            "official" -> MaterialTheme.colorScheme.onPrimaryContainer
            "verified" -> MaterialTheme.colorScheme.onTertiaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    val label =
        when (tier.lowercase()) {
            "official" -> stringResource(R.string.agents_catalog_tier_official)
            "verified" -> stringResource(R.string.agents_catalog_tier_verified)
            else -> stringResource(R.string.agents_catalog_tier_community)
        }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

private val previewSampleEntries =
    listOf(
        AgentCatalogEntry(
            name = "research-brief",
            title = "Research Brief",
            description = "Tracks topics, compares sources, and prepares concise daily digests with citations.",
            tier = "official",
            category = "Research",
            maintainer = "NousResearch",
            bundled = true,
            version = "1.2.0",
            toolsets = listOf("web", "files", "memory"),
            routines = listOf(AgentRoutineDecl(id = "daily", name = "Morning Brief", schedule = "0 8 * * *")),
        ),
        AgentCatalogEntry(
            name = "study-coach",
            title = "Study Coach",
            description = "Builds spaced-repetition flashcards and quizzes you on active projects.",
            tier = "community",
            category = "Learning",
            maintainer = "Dgardenhire",
            version = "0.9.1",
            toolsets = listOf("memory", "files"),
        ),
    )

private val previewSampleInstalled =
    mapOf(
        "research-brief" to
            listOf(
                InstalledCatalogAgent(
                    id = "research-brief",
                    name = "research-brief",
                    displayName = "Research Brief",
                    version = "1.1.0",
                ),
            ),
    )

@Preview(name = "AgentsMarketplaceDark", widthDp = 360, heightDp = 640)
@Composable
private fun AgentsMarketplaceDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            AgentsMarketplaceView(
                entries = previewSampleEntries,
                installedByCatalogId = previewSampleInstalled,
                recalledAgents = emptyList(),
                query = "",
                tierFilter = null,
                isLoading = false,
                isUnsupported = false,
                errorMessage = null,
                onQueryChange = {},
                onTierFilterChange = {},
                onInstall = {},
                onOpenDetail = { _, _ -> },
                onOpenRecalled = {},
                onRetry = {},
            )
        }
    }
}

@Preview(name = "AgentsMarketplaceLight", widthDp = 360, heightDp = 640)
@Composable
private fun AgentsMarketplaceLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            AgentsMarketplaceView(
                entries = previewSampleEntries,
                installedByCatalogId = previewSampleInstalled,
                recalledAgents = emptyList(),
                query = "",
                tierFilter = null,
                isLoading = false,
                isUnsupported = false,
                errorMessage = null,
                onQueryChange = {},
                onTierFilterChange = {},
                onInstall = {},
                onOpenDetail = { _, _ -> },
                onOpenRecalled = {},
                onRetry = {},
            )
        }
    }
}

@Preview(name = "AgentsMarketplaceNarrowLargeFont", widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Composable
private fun AgentsMarketplaceNarrowLargeFontPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            AgentsMarketplaceView(
                entries = previewSampleEntries,
                installedByCatalogId = previewSampleInstalled,
                recalledAgents = emptyList(),
                query = "",
                tierFilter = null,
                isLoading = false,
                isUnsupported = false,
                errorMessage = null,
                onQueryChange = {},
                onTierFilterChange = {},
                onInstall = {},
                onOpenDetail = { _, _ -> },
                onOpenRecalled = {},
                onRetry = {},
            )
        }
    }
}

@Preview(name = "AgentsMarketplaceRtl", widthDp = 360, heightDp = 640, locale = "ar")
@Composable
private fun AgentsMarketplaceRtlPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            AgentsMarketplaceView(
                entries = previewSampleEntries,
                installedByCatalogId = previewSampleInstalled,
                recalledAgents = emptyList(),
                query = "",
                tierFilter = null,
                isLoading = false,
                isUnsupported = false,
                errorMessage = null,
                onQueryChange = {},
                onTierFilterChange = {},
                onInstall = {},
                onOpenDetail = { _, _ -> },
                onOpenRecalled = {},
                onRetry = {},
            )
        }
    }
}
