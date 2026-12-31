package com.m57.hermescontrol.ui.capabilities

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.plugins.PluginDeepLinkInbox
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.ExpressiveChoiceRow
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.ManageableItemCard
import com.m57.hermescontrol.ui.common.ManageableToggle
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.connectors.AccountConnectorsViewModel
import com.m57.hermescontrol.ui.connectors.ConnectorsBody
import com.m57.hermescontrol.ui.connectors.ConnectorsTab
import com.m57.hermescontrol.ui.mcp.McpServersActions
import com.m57.hermescontrol.ui.mcp.McpServersViewModel
import com.m57.hermescontrol.ui.mcp.McpTab
import com.m57.hermescontrol.ui.plugins.PluginsActions
import com.m57.hermescontrol.ui.plugins.PluginsBody
import com.m57.hermescontrol.ui.plugins.PluginsTab
import com.m57.hermescontrol.ui.plugins.PluginsViewModel
import com.m57.hermescontrol.ui.skills.SkillsActions
import com.m57.hermescontrol.ui.skills.SkillsBody
import com.m57.hermescontrol.ui.skills.SkillsViewMode
import com.m57.hermescontrol.ui.skills.SkillsViewModel
import com.m57.hermescontrol.ui.toolsets.ToolsetsBody
import com.m57.hermescontrol.ui.toolsets.ToolsetsViewModel

enum class CapabilitiesTab(
    @param:StringRes val labelRes: Int,
    val testTag: String,
) {
    SKILLS(R.string.screen_skills, "capabilities_tab_skills"),
    TOOLSETS(R.string.screen_toolsets, "capabilities_tab_toolsets"),
    PLUGINS(R.string.screen_plugins, "capabilities_tab_plugins"),
    CONNECTORS(R.string.screen_account_connectors, "capabilities_tab_connectors"),
}

/**
 * Unified Capabilities hub matching Hermes Webapp's `/capabilities` view:
 * Skills, Toolsets, Plugins, and Connectors (Hosted apps + MCP servers).
 */
@Composable
fun CapabilitiesScreen(
    onOpenDrawer: (() -> Unit)? = null,
    initialTab: CapabilitiesTab = CapabilitiesTab.SKILLS,
    skillsViewModel: SkillsViewModel = viewModel(),
    toolsetsViewModel: ToolsetsViewModel = viewModel { ToolsetsViewModel() },
    pluginsViewModel: PluginsViewModel = viewModel { PluginsViewModel() },
    accountsViewModel: AccountConnectorsViewModel = viewModel { AccountConnectorsViewModel() },
    mcpViewModel: McpServersViewModel = viewModel { McpServersViewModel() },
) {
    var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
    var connectorsTab by rememberSaveable { mutableStateOf(ConnectorsTab.HOSTED) }
    var showPluginInstallSheet by rememberSaveable { mutableStateOf(false) }
    val tabState = rememberSaveableStateHolder()

    val dataScope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()
    val pendingPluginDeepLink by PluginDeepLinkInbox.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pendingPluginDeepLink) {
        if (pendingPluginDeepLink != null) {
            selectedTab = CapabilitiesTab.PLUGINS
        }
    }
    val skillsState by skillsViewModel.uiState.collectAsStateWithLifecycle()
    val toolsetsState by toolsetsViewModel.uiState.collectAsStateWithLifecycle()
    val pluginsState by pluginsViewModel.uiState.collectAsStateWithLifecycle()
    val accountsState by accountsViewModel.state.collectAsStateWithLifecycle()
    val mcpState by mcpViewModel.uiState.collectAsStateWithLifecycle()

    var scopeInitialized by remember { mutableStateOf(false) }
    var activeScope by remember { mutableStateOf<DataScope?>(null) }
    val loadedTabs = remember { mutableSetOf<CapabilitiesTab>() }
    var mcpLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(dataScope, selectedTab, connectorsTab) {
        if (!scopeInitialized || activeScope != dataScope) {
            scopeInitialized = true
            activeScope = dataScope
            loadedTabs.clear()
            mcpLoaded = false
            skillsViewModel.clearScopeOwnedState()
            toolsetsViewModel.clearScopeOwnedState()
            pluginsViewModel.clearScopeOwnedState()
            mcpViewModel.clearScopeOwnedState()
        }
        when (selectedTab) {
            CapabilitiesTab.SKILLS -> {
                if (loadedTabs.add(CapabilitiesTab.SKILLS)) {
                    skillsViewModel.loadSkills()
                }
            }

            CapabilitiesTab.TOOLSETS -> {
                if (loadedTabs.add(CapabilitiesTab.TOOLSETS)) {
                    toolsetsViewModel.loadToolsets()
                }
            }

            CapabilitiesTab.PLUGINS -> {
                if (loadedTabs.add(CapabilitiesTab.PLUGINS)) {
                    pluginsViewModel.loadPlugins()
                    pluginsViewModel.loadAutoUpdate()
                }
            }

            CapabilitiesTab.CONNECTORS -> {
                if (connectorsTab == ConnectorsTab.MCP && !mcpLoaded) {
                    mcpLoaded = true
                    mcpViewModel.loadServers()
                }
            }
        }
    }

    val isRefreshing =
        when (selectedTab) {
            CapabilitiesTab.SKILLS -> {
                skillsState.isLoading
            }

            CapabilitiesTab.TOOLSETS -> {
                toolsetsState.isLoading
            }

            CapabilitiesTab.PLUGINS -> {
                if (pluginsState.selectedTab == PluginsTab.INSTALLED) {
                    pluginsState.isLoading
                } else {
                    pluginsState.isCatalogLoading
                }
            }

            CapabilitiesTab.CONNECTORS -> {
                when {
                    connectorsTab == ConnectorsTab.HOSTED -> accountsState.loading
                    mcpState.selectedTab == McpTab.INSTALLED -> mcpState.isLoading
                    else -> mcpState.catalogLoading
                }
            }
        }

    val onRefresh: () -> Unit = {
        when (selectedTab) {
            CapabilitiesTab.SKILLS -> {
                if (skillsState.viewMode == SkillsViewMode.INSTALLED) {
                    skillsViewModel.loadSkills(forceRefresh = true)
                } else {
                    skillsViewModel.loadHubSources()
                }
            }

            CapabilitiesTab.TOOLSETS -> {
                toolsetsViewModel.loadToolsets(forceRefresh = true)
            }

            CapabilitiesTab.PLUGINS -> {
                if (pluginsState.selectedTab == PluginsTab.INSTALLED) {
                    pluginsViewModel.loadPlugins(forceRefresh = true)
                } else {
                    pluginsViewModel.loadCatalog(isRefresh = true)
                }
            }

            CapabilitiesTab.CONNECTORS -> {
                when {
                    connectorsTab == ConnectorsTab.HOSTED -> accountsViewModel.refresh()
                    mcpState.selectedTab == McpTab.INSTALLED -> mcpViewModel.loadServers(forceRefresh = true)
                    else -> mcpViewModel.loadCatalog()
                }
            }
        }
    }

    CapabilitiesChrome(
        selectedTab = selectedTab,
        onSelectTab = { selectedTab = it },
        onOpenDrawer = onOpenDrawer,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        actions = {
            when (selectedTab) {
                CapabilitiesTab.SKILLS -> {
                    SkillsActions(skillsViewModel)
                }

                CapabilitiesTab.TOOLSETS -> {}

                CapabilitiesTab.PLUGINS -> {
                    PluginsActions(
                        viewModel = pluginsViewModel,
                        onOpenInstallSheet = { showPluginInstallSheet = true },
                    )
                }

                CapabilitiesTab.CONNECTORS -> {
                    if (connectorsTab == ConnectorsTab.MCP) {
                        McpServersActions(mcpViewModel)
                    }
                }
            }
        },
    ) {
        tabState.SaveableStateProvider(selectedTab.name) {
            when (selectedTab) {
                CapabilitiesTab.SKILLS -> {
                    SkillsBody(
                        viewModel = skillsViewModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                CapabilitiesTab.TOOLSETS -> {
                    ToolsetsBody(
                        viewModel = toolsetsViewModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                CapabilitiesTab.PLUGINS -> {
                    PluginsBody(
                        viewModel = pluginsViewModel,
                        showInstallSheet = showPluginInstallSheet,
                        onDismissInstallSheet = { showPluginInstallSheet = false },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                CapabilitiesTab.CONNECTORS -> {
                    ConnectorsBody(
                        tab = connectorsTab,
                        onSelectTab = { connectorsTab = it },
                        accountsViewModel = accountsViewModel,
                        mcpViewModel = mcpViewModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CapabilitiesChrome(
    selectedTab: CapabilitiesTab,
    onSelectTab: (CapabilitiesTab) -> Unit,
    onOpenDrawer: (() -> Unit)?,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    actions: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    HermesScaffold(
        modifier = modifier,
        title = { Text(stringResource(R.string.screen_capabilities)) },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        actions = actions,
    ) {
        Column(Modifier.fillMaxSize()) {
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTab.ordinal,
                edgePadding = 16.dp,
                modifier = Modifier.fillMaxWidth().testTag("capabilities_tabs"),
            ) {
                CapabilitiesTab.entries.forEach { tab ->
                    Tab(
                        selected = tab == selectedTab,
                        onClick = { onSelectTab(tab) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag(tab.testTag),
                        text = {
                            Text(
                                text = stringResource(tab.labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun CapabilitiesPreviewSample(
    themePreference: ThemePreference,
    selectedTab: CapabilitiesTab = CapabilitiesTab.SKILLS,
) {
    HermesControlTheme(themePreference = themePreference) {
        Surface {
            CapabilitiesChrome(
                selectedTab = selectedTab,
                onSelectTab = {},
                onOpenDrawer = {},
                isRefreshing = false,
                onRefresh = {},
                actions = {
                    if (selectedTab == CapabilitiesTab.SKILLS) {
                        HermesIconButton(
                            imageVector = Icons.Filled.CloudDownload,
                            label = stringResource(R.string.content_desc_update_skills_hub),
                            onClick = {},
                        )
                    }
                },
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ExpressiveChoiceRow(
                        options =
                            listOf(
                                stringResource(R.string.skills_mode_installed),
                                stringResource(R.string.skills_mode_hub),
                            ),
                        selectedIndex = 0,
                        onSelect = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ManageableItemCard(
                        title = "github-pr-review",
                        toggle = ManageableToggle(checked = true, onCheckedChange = {}),
                        onClick = {},
                        body = {
                            Text(
                                text = "Reviews pull requests with inline diffs and CI checks.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    ManageableItemCard(
                        title = "research-digest",
                        toggle = ManageableToggle(checked = false, onCheckedChange = {}),
                        onClick = {},
                        body = {
                            Text(
                                text = "Summarizes web articles and RSS feeds into structured briefs.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun CapabilitiesHubLightPreview() {
    CapabilitiesPreviewSample(ThemePreference.LIGHT)
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun CapabilitiesHubDarkPreview() {
    CapabilitiesPreviewSample(ThemePreference.DARK)
}

@Preview(widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Composable
private fun CapabilitiesHubCompactLargeFontPreview() {
    CapabilitiesPreviewSample(ThemePreference.DARK, selectedTab = CapabilitiesTab.CONNECTORS)
}

@Preview(widthDp = 360, heightDp = 640, locale = "ar")
@Composable
private fun CapabilitiesHubRtlPreview() {
    CapabilitiesPreviewSample(ThemePreference.DARK, selectedTab = CapabilitiesTab.PLUGINS)
}
