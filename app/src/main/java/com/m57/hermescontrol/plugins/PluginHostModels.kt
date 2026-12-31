package com.m57.hermescontrol.plugins

import com.m57.hermescontrol.data.ws.AgentPluginRow

data class PluginDirectiveContribution(
    val id: String,
    val source: String,
    val name: String,
)

data class PluginToolMediaContribution(
    val id: String,
    val source: String,
    val tools: List<String>,
)

data class PluginRouteContribution(
    val id: String,
    val source: String,
    val title: String,
    val path: String,
)

data class PluginSidebarNavContribution(
    val id: String,
    val source: String,
    val title: String,
    val path: String,
    val icon: String? = null,
    val order: Int = 100,
)

data class PluginPaneContribution(
    val id: String,
    val source: String,
    val title: String,
)

data class PluginSettingsPageContribution(
    val id: String,
    val source: String,
    val title: String,
)

data class PluginPaletteCommand(
    val id: String,
    val source: String,
    val title: String,
    val subtitle: String = "",
    val category: String = "Plugin",
)

data class LegacyDashboardTab(
    val pluginName: String,
    val label: String,
    val description: String = "",
    val entry: String = "index.js",
    val css: String? = null,
    val path: String? = null,
    val position: String? = null,
    val hidden: Boolean = false,
    val slots: List<String> = emptyList(),
    val profile: String? = null,
)

data class DiscoveredDesktopPlugin(
    val id: String,
    val folderPath: String,
    val entryPath: String,
    val sourceCode: String,
    val isUnifiedPackageHalf: Boolean = false,
)

/**
 * Live aggregate snapshot of all plugin UI contributions (Desktop SDK + Legacy Dashboard)
 * for the currently connected server + profile scope.
 */
data class PluginHostSnapshot(
    val desktopPluginsSupported: Boolean = true,
    val safeMode: Boolean = false,
    val discoveredDesktopPlugins: List<DiscoveredDesktopPlugin> = emptyList(),
    val loadedDesktopPluginIds: Set<String> = emptySet(),
    val loadErrors: Map<String, String> = emptyMap(),
    val directives: List<PluginDirectiveContribution> = emptyList(),
    val toolMedia: List<PluginToolMediaContribution> = emptyList(),
    val routes: List<PluginRouteContribution> = emptyList(),
    val sidebarNav: List<PluginSidebarNavContribution> = emptyList(),
    val panes: List<PluginPaneContribution> = emptyList(),
    val settingsPages: List<PluginSettingsPageContribution> = emptyList(),
    val paletteCommands: List<PluginPaletteCommand> = emptyList(),
    val hasComposerMiddleware: Boolean = false,
    val statusBarCount: Int = 0,
    val legacyDashboardTabs: List<LegacyDashboardTab> = emptyList(),
    val installedAgentPlugins: List<AgentPluginRow> = emptyList(),
) {
    val claimedDirectiveNames: Set<String>
        get() = directives.mapTo(mutableSetOf()) { it.name }

    /**
     * Enforces the desktop-plugin-sdk provenance rule for `TOOL_MEDIA_RENDERER_AREA`:
     * a plugin may only claim a tool renderer for tools its own agent package registered
     * (`AgentPluginRow.tools`, supporting trailing `*` MCP prefix patterns).
     */
    fun findAuthorizedToolMediaRenderer(toolName: String): PluginToolMediaContribution? {
        if (toolName.isBlank()) return null
        val ownedByPluginId =
            installedAgentPlugins
                .associate { row ->
                    val slug = row.key?.takeIf { it.isNotBlank() } ?: row.name
                    slug to row.tools.toSet()
                }
        return toolMedia.firstOrNull { contrib ->
            val pluginId = contrib.source.removePrefix("plugin:")
            val declaredTools = ownedByPluginId[pluginId].orEmpty()
            val pluginOwnsTool = toolName in declaredTools
            val contribMatchesTool =
                contrib.tools.any { pat ->
                    pat == toolName || (pat.endsWith("*") && toolName.startsWith(pat.removeSuffix("*")))
                }
            pluginOwnsTool && contribMatchesTool
        }
    }
}

sealed class PluginComposerAction {
    data class Submit(
        val sessionId: String?,
        val text: String,
        val steer: Boolean = false,
        val hidden: Boolean = false,
    ) : PluginComposerAction()

    data class Insert(
        val text: String,
        val mode: String = "inline",
    ) : PluginComposerAction()

    data class SetDraft(
        val text: String,
    ) : PluginComposerAction()

    data object Focus : PluginComposerAction()
}

sealed class PluginNavigationRequest {
    data class OpenDesktopSurface(
        val contributionId: String,
        val title: String,
        val path: String? = null,
        val area: String? = null,
    ) : PluginNavigationRequest()

    data class OpenLegacyDashboardTab(
        val tab: LegacyDashboardTab,
        val slot: String? = null,
    ) : PluginNavigationRequest()

    data class OpenSession(
        val storedSessionId: String,
    ) : PluginNavigationRequest()

    data class RunAppAction(
        val actionId: String,
    ) : PluginNavigationRequest()
}
