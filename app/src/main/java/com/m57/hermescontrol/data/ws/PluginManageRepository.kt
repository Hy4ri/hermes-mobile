package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.ws.contract.CompletePathParams
import com.m57.hermescontrol.data.ws.contract.HermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.I18nCatalogParams
import com.m57.hermescontrol.data.ws.contract.I18nLanguagesParams
import com.m57.hermescontrol.data.ws.contract.PluginCatalogLookupParams
import com.m57.hermescontrol.data.ws.contract.PluginsManageParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * Manages plugin settings and inspection through the gateway's canonical `plugins.manage` RPC.
 */
class PluginManageRepository(
    private val caller: TypedRpcCaller = HermesRpcCaller,
) {
    suspend fun listPlugins(profile: String? = null): List<AgentPluginRow> {
        val element =
            caller.call(
                RpcMethods.PLUGINS_MANAGE,
                PluginsManageParams(action = "list", profile = profile.orNullIfBlank()),
            )
        val pluginsElement = (element as? JsonObject)?.get("plugins") ?: return emptyList()
        return OkHttpProvider.json.decodeFromJsonElement<List<AgentPluginRow>>(pluginsElement)
    }

    suspend fun saveSettings(
        key: String,
        values: Map<String, JsonElement>,
        profile: String? = null,
    ): PluginsManageSettingsResult {
        val params =
            PluginsManageParams(
                action = "settings",
                key = key,
                values = JsonObject(values),
                profile = profile.orNullIfBlank(),
            )
        val result = caller.call(RpcMethods.PLUGINS_MANAGE, params)
        return OkHttpProvider.json.decodeFromJsonElement<PluginsManageSettingsResult>(result)
    }

    /** Unattended update of every plugin the backend's own update plan would move. */
    suspend fun updateAll(profile: String? = null): PluginUpdateAllResult {
        val result =
            caller.call(
                RpcMethods.PLUGINS_MANAGE,
                PluginsManageParams(action = "update_all", profile = profile.orNullIfBlank()),
            )
        return OkHttpProvider.json.decodeFromJsonElement<PluginUpdateAllResult>(result)
    }

    /** Read the profile's `plugins.auto_apply` switch and check cadence. */
    suspend fun autoUpdateState(profile: String? = null): PluginAutoUpdateState {
        val result =
            caller.call(
                RpcMethods.PLUGINS_MANAGE,
                PluginsManageParams(action = "auto_update", profile = profile.orNullIfBlank()),
            )
        return OkHttpProvider.json.decodeFromJsonElement<PluginAutoUpdateState>(result)
    }

    /** Inspect a plugin source before install to read its commit SHA and declared capabilities. */
    suspend fun inspectPlugin(
        identifier: String,
        catalogName: String? = null,
        ref: String? = null,
        profile: String? = null,
    ): PluginInspectResult {
        val result =
            caller.call(
                RpcMethods.PLUGINS_MANAGE,
                PluginsManageParams(
                    action = "inspect",
                    identifier = identifier.orNullIfBlank(),
                    catalogName = catalogName.orNullIfBlank(),
                    ref = ref.orNullIfBlank(),
                    profile = profile.orNullIfBlank(),
                ),
            )
        return OkHttpProvider.json.decodeFromJsonElement<PluginInspectResult>(result)
    }

    /** Write `plugins.auto_apply` for the profile and return the state the backend reports. */
    suspend fun setAutoUpdate(
        enabled: Boolean,
        profile: String? = null,
    ): PluginAutoUpdateState {
        val result =
            caller.call(
                RpcMethods.PLUGINS_MANAGE,
                PluginsManageParams(action = "auto_update", enable = enabled, profile = profile.orNullIfBlank()),
            )
        return OkHttpProvider.json.decodeFromJsonElement<PluginAutoUpdateState>(result)
    }

    /** Dry-run check of installed plugins for available updates (`plugins.manage check`). */
    suspend fun checkUpdates(profile: String? = null): List<PluginCheckRow> {
        val result =
            caller.call(
                RpcMethods.PLUGINS_MANAGE,
                PluginsManageParams(action = "check", profile = profile.orNullIfBlank()),
            )
        val rows = (result as? JsonObject)?.get("check_results") ?: return emptyList()
        return OkHttpProvider.json.decodeFromJsonElement<List<PluginCheckRow>>(rows)
    }

    /** Install the desktop UI half of a plugin onto the connected host (`install_desktop`). */
    suspend fun installDesktop(
        identifier: String? = null,
        catalogName: String? = null,
        ref: String,
        force: Boolean = false,
        profile: String? = null,
    ): PluginDesktopActionResult {
        val result =
            caller.call(
                RpcMethods.PLUGINS_MANAGE,
                PluginsManageParams(
                    action = "install_desktop",
                    identifier = identifier.orNullIfBlank(),
                    catalogName = catalogName.orNullIfBlank(),
                    ref = ref,
                    force = force.takeIf { it },
                    profile = profile.orNullIfBlank(),
                ),
            )
        return OkHttpProvider.json.decodeFromJsonElement<PluginDesktopActionResult>(result)
    }

    /** Remove a desktop UI plugin half from the connected host (`remove_desktop`). */
    suspend fun removeDesktop(
        name: String,
        force: Boolean = false,
        profile: String? = null,
    ): PluginDesktopActionResult {
        val result =
            caller.call(
                RpcMethods.PLUGINS_MANAGE,
                PluginsManageParams(
                    action = "remove_desktop",
                    name = name,
                    force = force.takeIf { it },
                    profile = profile.orNullIfBlank(),
                ),
            )
        return OkHttpProvider.json.decodeFromJsonElement<PluginDesktopActionResult>(result)
    }

    /** Look up one curated catalog entry by name (`plugins.catalog.lookup`), backing deep links. */
    suspend fun lookupCatalogEntry(
        name: String,
        profile: String? = null,
    ): PluginCatalogLookupResult {
        val result =
            caller.call(
                RpcMethods.PLUGINS_CATALOG_LOOKUP,
                PluginCatalogLookupParams(name = name, profile = profile.orNullIfBlank()),
            )
        return OkHttpProvider.json.decodeFromJsonElement<PluginCatalogLookupResult>(result)
    }

    /** List available language packs from core + user overlays + plugins (`i18n.languages`). */
    suspend fun listI18nLanguages(profile: String? = null): List<I18nLanguageOption> {
        val result =
            caller.call(
                RpcMethods.I18N_LANGUAGES,
                I18nLanguagesParams(profile = profile.orNullIfBlank()),
            )
        return runCatching {
            OkHttpProvider.json.decodeFromJsonElement<I18nLanguagesResult>(result).languages
        }.getOrDefault(emptyList())
    }

    /** Fetch merged plugin + overlay message catalog for one language and surface (`i18n.catalog`). */
    suspend fun getI18nCatalog(
        lang: String,
        surface: String = "desktop",
        profile: String? = null,
    ): Map<String, String> {
        val result =
            caller.call(
                RpcMethods.I18N_CATALOG,
                I18nCatalogParams(lang = lang, surface = surface, profile = profile.orNullIfBlank()),
            )
        val obj = result as? JsonObject ?: return emptyMap()
        val messages = (obj["messages"] as? JsonObject) ?: (obj["catalog"] as? JsonObject) ?: obj
        return buildMap {
            flattenStringMap("", messages, this)
        }
    }

    /** Complete `@prefix:` context references registered by core or plugins (`complete.path`). */
    suspend fun completeContextPath(
        word: String,
        sessionId: String? = null,
        cwd: String? = null,
        draft: Boolean? = null,
        profile: String? = null,
    ): List<ContextCompletionItem> {
        val result =
            caller.call(
                RpcMethods.COMPLETE_PATH,
                CompletePathParams(
                    word = word,
                    sessionId = sessionId.orNullIfBlank(),
                    cwd = cwd.orNullIfBlank(),
                    draft = draft,
                    profile = profile.orNullIfBlank(),
                ),
            )
        val obj = result as? JsonObject ?: return emptyList()
        val items = (obj["items"] as? JsonArray) ?: (obj["completions"] as? JsonArray) ?: return emptyList()
        return items.mapNotNull { elem ->
            when (elem) {
                is JsonPrimitive -> {
                    ContextCompletionItem(text = elem.content, display = elem.content)
                }

                is JsonObject -> {
                    val text =
                        (elem["text"] as? JsonPrimitive)?.content
                            ?: (elem["value"] as? JsonPrimitive)?.content
                            ?: return@mapNotNull null
                    val display = (elem["display"] as? JsonPrimitive)?.content ?: text
                    val desc = (elem["description"] as? JsonPrimitive)?.content.orEmpty()
                    ContextCompletionItem(text = text, display = display, description = desc)
                }

                else -> {
                    null
                }
            }
        }
    }

    private fun flattenStringMap(
        prefix: String,
        obj: JsonObject,
        out: MutableMap<String, String>,
    ) {
        obj.forEach { (key, value) ->
            val fullKey = if (prefix.isEmpty()) key else "$prefix.$key"
            when (value) {
                is JsonPrimitive -> if (value.isString) out[fullKey] = value.content
                is JsonObject -> flattenStringMap(fullKey, value, out)
                else -> Unit
            }
        }
    }

    private fun String?.orNullIfBlank(): String? = this?.takeIf { it.isNotBlank() }
}
