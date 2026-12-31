package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.PluginCapabilityDisclosure
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
enum class PluginSettingFieldType {
    @SerialName("string")
    STRING,

    @SerialName("number")
    NUMBER,

    @SerialName("boolean")
    BOOLEAN,

    @SerialName("enum")
    ENUM,

    @SerialName("secret")
    SECRET,

    @SerialName("json")
    JSON,
}

@Serializable
data class PluginSettingField(
    val key: String,
    val type: PluginSettingFieldType,
    val label: String,
    val description: String = "",
    val required: Boolean = false,
    val value: JsonElement? = null,
    val default: JsonElement? = null,
    val choices: List<String>? = null,
    val env: String? = null,
    @SerialName("has_value") val hasValue: Boolean? = null,
)

@Serializable
enum class PluginServerState {
    @SerialName("connected")
    CONNECTED,

    @SerialName("app_not_running")
    APP_NOT_RUNNING,

    @SerialName("hermes_not_connected")
    HERMES_NOT_CONNECTED,

    @SerialName("endpoint_unavailable")
    ENDPOINT_UNAVAILABLE,

    @SerialName("no_interactive_session")
    NO_INTERACTIVE_SESSION,

    @SerialName("version_too_old")
    VERSION_TOO_OLD,

    @SerialName("missing_app")
    MISSING_APP,

    @SerialName("unsupported_gpu")
    UNSUPPORTED_GPU,

    @SerialName("unknown")
    UNKNOWN,
}

@Serializable
data class PluginServerRow(
    val name: String,
    val state: PluginServerState,
    val sentence: String = "",
)

@Serializable
data class AgentPluginRow(
    val name: String,
    val key: String? = null,
    val version: String = "",
    val description: String = "",
    val source: String = "",
    val status: String = "",
    val portable: Boolean = false,
    @SerialName("install_dir") val installDir: String = "",
    @SerialName("has_desktop_half") val hasDesktopHalf: Boolean = false,
    val servers: List<PluginServerRow> = emptyList(),
    @SerialName("settings_schema") val settingsSchema: List<PluginSettingField>? = null,
    @SerialName("catalog_name") val catalogName: String? = null,
    @SerialName("catalog_tier") val catalogTier: String? = null,
    @SerialName("catalog_default") val catalogDefault: Boolean? = null,
    @SerialName("installed_source") val installedSource: String? = null,
    @SerialName("installed_sha") val installedSha: String? = null,
    @SerialName("catalog_sha") val catalogSha: String? = null,
    @SerialName("catalog_version") val catalogVersion: String? = null,
    @SerialName("update_available") val updateAvailable: Boolean? = null,
    @SerialName("update_target") val updateTarget: String? = null,
    @SerialName("pinned_sha") val pinnedSha: String? = null,
    val tools: List<String> = emptyList(),
)

@Serializable
data class PluginsManageSettingsResult(
    val ok: Boolean = false,
    val name: String? = null,
    val written: List<String>? = null,
    val plugin: AgentPluginRow? = null,
    val error: String? = null,
)

/** One plugin touched by the unattended `update_all` sweep (`plugins.manage`). */
@Serializable
data class PluginUpdateAllRow(
    val name: String,
    val status: String,
    val detail: String = "",
) {
    val isNeedsReview: Boolean
        get() = status == "needs_review"
}

/** One installed plugin the sweep left alone, with the backend's reason. */
@Serializable
data class PluginUpdateAllSkip(
    val name: String,
    val reason: String = "",
)

/**
 * Result of `plugins.manage update_all`: nothing is accepted on the user's behalf, so a widened
 * pin or caution scan comes back as `needs_review` and the plugin's own update walks that review.
 */
@Serializable
data class PluginUpdateAllResult(
    val results: List<PluginUpdateAllRow> = emptyList(),
    val skipped: List<PluginUpdateAllSkip> = emptyList(),
    val current: Int = 0,
    /** Platform adapters hot-reloaded by the sweep (`plugins.manage` result). */
    @SerialName("platforms_restarted") val platformsRestarted: List<String>? = null,
)

@Serializable
data class PluginLiveServer(
    val name: String,
    val connected: Boolean = false,
    val tools: List<String> = emptyList(),
    val error: String? = null,
)

@Serializable
data class PluginLiveSkill(
    val name: String,
    val description: String = "",
)

/** Dashboard APIs, MCP servers, and skills made live by a hot reload (`live_now`). */
@Serializable
data class PluginLiveNow(
    @SerialName("mcp_servers") val mcpServers: List<PluginLiveServer> = emptyList(),
    val skills: List<PluginLiveSkill> = emptyList(),
    @SerialName("dashboard_apis") val dashboardApis: List<String> = emptyList(),
)

@Serializable
data class PluginActivation(
    val name: String = "",
    val key: String = "",
    @SerialName("activated_now") val activatedNow: Map<String, List<String>> = emptyMap(),
    @SerialName("live_now") val liveNow: PluginLiveNow? = null,
    val deferred: Map<String, List<String>> = emptyMap(),
    @SerialName("missing_dependencies") val missingDependencies: List<String> = emptyList(),
    @SerialName("missing_in") val missingIn: List<String> = emptyList(),
    @SerialName("load_error") val loadError: String? = null,
    @SerialName("dashboard_api_failed") val dashboardApiFailed: List<String> = emptyList(),
)

/** One security-scan finding on a plugin tree the scan blocked. */
@Serializable
data class PluginScanFinding(
    @SerialName("pattern_id") val patternId: String = "",
    val severity: String = "",
    val category: String = "",
    val file: String = "",
    val line: Int = 0,
    val description: String = "",
)

/** One row from `plugins.manage` `action="check"`. */
@Serializable
data class PluginCheckRow(
    val name: String,
    @SerialName("class") val klass: String = "",
    val current: String? = null,
    val latest: String? = null,
    @SerialName("update_available") val updateAvailable: Boolean? = null,
    @SerialName("needs_fixing") val needsFixing: String? = null,
    @SerialName("min_hermes") val minHermes: String? = null,
    val reason: String = "",
)

/** The active profile's auto-update switch (`plugins.auto_apply`) and check cadence. */
@Serializable
data class PluginAutoUpdateState(
    @SerialName("auto_apply") val autoApply: Boolean = true,
    @SerialName("check_hours") val checkHours: Double = 24.0,
)

/** Result of `plugins.manage` `action="inspect"`: commit SHA, halves, and declared capabilities. */
@Serializable
data class PluginInspectResult(
    val ok: Boolean = false,
    val sha: String? = null,
    val agent: Boolean = false,
    val desktop: Boolean = false,
    @SerialName("agent_name") val agentName: String? = null,
    @SerialName("desktop_name") val desktopName: String? = null,
    val insecure: Boolean = false,
    val warnings: List<String> = emptyList(),
    val capabilities: PluginCapabilityDisclosure? = null,
    val error: String? = null,
)

/** Result of `plugins.manage` `action="install_desktop"` or `remove_desktop`. */
@Serializable
data class PluginDesktopActionResult(
    val ok: Boolean = false,
    @SerialName("plugin_name") val pluginName: String? = null,
    val path: String? = null,
    val sha: String? = null,
    @SerialName("paired_with_agent") val pairedWithAgent: Boolean = false,
    @SerialName("unpaired_from") val unpairedFrom: String? = null,
    val error: String? = null,
)

@Serializable
data class PluginCatalogLookupEntry(
    val name: String,
    val repo: String,
    val sha: String,
    val subdir: String = "",
    val tier: String = "community",
)

@Serializable
data class PluginCatalogLookupResult(
    val status: String = "unknown",
    val entry: PluginCatalogLookupEntry? = null,
)

@Serializable
data class I18nLanguageOption(
    val id: String,
    val endonym: String = "",
    val rtl: Boolean = false,
)

@Serializable
data class I18nLanguagesResult(
    val languages: List<I18nLanguageOption> = emptyList(),
)

@Serializable
data class ContextCompletionItem(
    val text: String,
    val display: String = "",
    val description: String = "",
)
