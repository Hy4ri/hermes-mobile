package com.m57.hermescontrol.data.model
import com.m57.hermescontrol.data.ws.contract.PluginCapabilityConsent
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PluginInfo(
    val name: String,
    val description: String? = null,
    val version: String? = null,
    val source: String? = null,
    @SerialName("runtime_status") val runtimeStatus: String? = null,
    @SerialName("has_dashboard_manifest") val hasDashboardManifest: Boolean = false,
    @SerialName("dashboard_manifest") val dashboardManifest: PluginManifestData? = null,
    @SerialName("can_remove") val canRemove: Boolean = false,
    @SerialName("can_update_git") val canUpdateGit: Boolean = false,
    @SerialName("auth_required") val authRequired: Boolean = false,
    @SerialName("auth_command") val authCommand: String? = null,
    @SerialName("user_hidden") val userHidden: Boolean = false,
) {
    val enabled: Boolean
        get() = runtimeStatus.equals("enabled", ignoreCase = true)

    val installed: Boolean
        get() =
            runtimeStatus.equals("enabled", ignoreCase = true) ||
                runtimeStatus.equals("disabled", ignoreCase = true)

    val removable: Boolean
        get() = canRemove && (source == "user" || source == "git")
}

@Serializable
data class PluginManifestData(
    val name: String? = null,
    val label: String? = null,
    val description: String? = null,
    val icon: String? = null,
    val version: String? = null,
    val tab: PluginTabInfo? = null,
    val slots: List<String>? = null,
    val entry: String? = null,
    val css: String? = null,
    @SerialName("has_api") val hasApi: Boolean = false,
    val source: String? = null,
)

@Serializable
data class PluginTabInfo(
    val path: String? = null,
    val position: String? = null,
    val override: String? = null,
    val hidden: Boolean = false,
)

@Serializable
data class DashboardPluginMeta(
    val name: String? = null,
    val label: String? = null,
    val description: String? = null,
    val tab: PluginTabInfo? = null,
)

@Serializable
data class PluginsHubProviders(
    @SerialName("memory_provider") val memoryProvider: String? = null,
    @SerialName("memory_options") val memoryOptions: List<ProviderOption> = emptyList(),
    @SerialName("context_engine") val contextEngine: String? = null,
    @SerialName("context_options") val contextOptions: List<ProviderOption> = emptyList(),
)

@Serializable
data class ProviderOption(
    val name: String,
    val description: String? = null,
)

@Serializable
data class PluginsHubResponse(
    val plugins: List<PluginInfo>,
    @SerialName("orphan_dashboard_plugins") val orphanDashboardPlugins: List<DashboardPluginMeta> = emptyList(),
    val providers: PluginsHubProviders? = null,
)

@Serializable
data class PluginUpdateRequest(
    @SerialName("accept_capabilities") val acceptCapabilities: Boolean = false,
    val force: Boolean = false,
)

@Serializable
data class PluginUpdateResult(
    val ok: Boolean = false,
    val unchanged: Boolean = false,
    @SerialName("consent_required") val consentRequired: Boolean = false,
    val delta: Map<String, List<String>>? = null,
    @SerialName("delta_lines") val deltaLines: List<String>? = null,
    @SerialName("scan_blocked") val scanBlocked: Boolean = false,
    @SerialName("scan_verdict") val scanVerdict: String? = null,
    @SerialName("scan_findings") val scanFindings: List<com.m57.hermescontrol.data.ws.PluginScanFinding> = emptyList(),
    val error: String? = null,
    /** Platform adapters hot-reloaded by this update. */
    @SerialName("platforms_restarted") val platformsRestarted: List<String>? = null,
    /** Live-activation split: what went live now vs deferred, incl. failed dashboard APIs. */
    val activation: com.m57.hermescontrol.data.ws.PluginActivation? = null,
) {
    val capabilityDelta: List<String>
        get() =
            deltaLines?.takeIf { it.isNotEmpty() }
                ?: delta.orEmpty().map { (surface, added) -> "$surface: ${added.joinToString() }" }

    val canForceCautionScan: Boolean
        get() = scanBlocked && scanVerdict.equals("caution", ignoreCase = true)
}

@Serializable
data class PluginCapabilityDisclosure(
    val declared: List<String> = emptyList(),
    val hash: String = "",
    val descriptions: Map<String, String> = emptyMap(),
)

@Serializable
data class AgentPluginInstallBody(
    val identifier: String = "",
    val force: Boolean = false,
    val enable: Boolean = true,
    @SerialName("catalog_name") val catalogName: String? = null,
    val ref: String? = null,
    @SerialName("inspected_sha") val inspectedSha: String? = null,
    @SerialName("capability_consent") val capabilityConsent: PluginCapabilityConsent? = null,
)

@Serializable
data class PluginCatalogCapabilities(
    @SerialName("provides_tools") val providesTools: List<String> = emptyList(),
    @SerialName("provides_hooks") val providesHooks: List<String> = emptyList(),
    @SerialName("provides_middleware") val providesMiddleware: List<String> = emptyList(),
    @SerialName("requires_env") val requiresEnv: List<String> = emptyList(),
)

@Serializable
data class PluginCatalogRemovedEntry(
    val name: String? = null,
    val repo: String? = null,
    val reason: String? = null,
    val date: String? = null,
)

@Serializable
data class PluginCatalogEntry(
    val name: String,
    @SerialName("catalog_name") val catalogName: String? = null,
    val repo: String? = null,
    val sha: String? = null,
    @SerialName("sha_short") val shaShort: String? = null,
    val description: String? = null,
    val maintainer: String? = null,
    val tier: String? = null,
    val category: String? = null,
    @SerialName("requires_hermes") val requiresHermes: String? = null,
    val subdir: String? = null,
    @SerialName("docs_url") val docsUrl: String? = null,
    val platforms: List<String> = emptyList(),
    val capabilities: PluginCatalogCapabilities? = null,
    @SerialName("capability_summary") val capabilitySummary: String? = null,
    @SerialName("known_issues") val knownIssues: List<String> = emptyList(),
    val screenshots: List<String> = emptyList(),
    val image: String? = null,
    val installed: Boolean = false,
    @SerialName("installed_sha") val installedSha: String? = null,
    @SerialName("update_available") val updateAvailable: Boolean = false,
    @SerialName("runtime_status") val runtimeStatus: String? = null,
) {
    val displayName: String
        get() = catalogName?.takeIf { it.isNotBlank() } ?: name

    val isOfficial: Boolean
        get() = tier?.equals("official", ignoreCase = true) == true
}

@Serializable
data class PluginCatalogResponse(
    val entries: List<PluginCatalogEntry> = emptyList(),
    val removed: List<PluginCatalogRemovedEntry> = emptyList(),
    @SerialName("generated_at") val generatedAt: String? = null,
)

@Serializable
data class PluginProvidersPutRequest(
    @SerialName("memory_provider") val memoryProvider: String? = null,
    @SerialName("context_engine") val contextEngine: String? = null,
)

@Serializable
data class DesktopPluginsRootResponse(
    val root: String = "",
)

@Serializable
data class DesktopPluginsListEntry(
    val name: String,
    val path: String,
    @SerialName("is_dir") val isDir: Boolean = false,
    val isDirectory: Boolean = false,
) {
    val directory: Boolean get() = isDir || isDirectory
}

@Serializable
data class DesktopPluginsListResponse(
    val entries: List<DesktopPluginsListEntry> = emptyList(),
)

@Serializable
data class DesktopPluginsReadResponse(
    val path: String = "",
    val content: String = "",
    val truncated: Boolean = false,
)

@Serializable
data class DesktopPluginsRefused(
    val name: String = "",
    val reason: String = "",
)

@Serializable
data class DesktopPluginsReconcileResponse(
    val touched: List<String> = emptyList(),
    val refused: List<DesktopPluginsRefused> = emptyList(),
)

@Serializable
data class DesktopPluginsAdoptRequest(
    val name: String,
    val profile: String,
)

@Serializable
data class DesktopPluginsAdoptResponse(
    val published: List<String> = emptyList(),
)

@Serializable
data class PluginSocketTicketResponse(
    val ticket: String = "",
    val plugin: String? = null,
    @SerialName("connection_id") val connectionId: String? = null,
)

@Serializable
data class DashboardThemePalette(
    val background: String? = null,
    val surface: String? = null,
    val card: String? = null,
    val primary: String? = null,
    val accent: String? = null,
    val foreground: String? = null,
    val text: String? = null,
    val muted: String? = null,
    val border: String? = null,
    val error: String? = null,
)

@Serializable
data class DashboardThemeEntry(
    val name: String,
    val label: String? = null,
    val description: String? = null,
    val mode: String? = null,
    val dark: Boolean? = null,
    val palette: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap(),
    val colors: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap(),
)

@Serializable
data class DashboardThemesResponse(
    val active: String? = null,
    val themes: List<DashboardThemeEntry> = emptyList(),
)
