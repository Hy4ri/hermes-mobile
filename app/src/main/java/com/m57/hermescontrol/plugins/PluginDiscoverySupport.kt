package com.m57.hermescontrol.plugins

import android.util.Log
import com.m57.hermescontrol.data.model.DesktopPluginsListEntry
import com.m57.hermescontrol.data.remote.ApiClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Stateless parsing and discovery helpers for desktop SDK plugins, legacy dashboard tabs,
 * contribution snapshots, and JSON conversions.
 */
internal object PluginDiscoverySupport {
    private const val TAG = "PluginDiscoverySupport"

    private val ENTRY_FILE_CANDIDATES = listOf("plugin.js", "plugin.mjs", "index.js")

    fun parseLegacyDashboardTabs(root: JsonElement?): List<LegacyDashboardTab> {
        val array = extractLegacyTabArray(root) ?: return emptyList()
        return array.mapNotNull { elem ->
            (elem as? JsonObject)?.let(::parseLegacyDashboardTab)
        }
    }

    private fun extractLegacyTabArray(root: JsonElement?): JsonArray? =
        when (root) {
            is JsonArray -> root
            is JsonObject -> (root["plugins"] as? JsonArray) ?: (root["tabs"] as? JsonArray)
            else -> null
        }

    private fun parseLegacyDashboardTab(obj: JsonObject): LegacyDashboardTab? {
        val name = obj.str("name")?.takeIf { it.isNotBlank() } ?: return null
        val manifest = obj["manifest"] as? JsonObject
        val slotsEl = (obj["slots"] ?: manifest?.get("slots")) as? JsonArray
        return LegacyDashboardTab(
            pluginName = name,
            label = obj.str("label") ?: manifest?.str("label") ?: name,
            description = obj.str("description") ?: manifest?.str("description") ?: "",
            entry = obj.str("entry") ?: manifest?.str("entry") ?: "index.js",
            css = obj.str("css") ?: manifest?.str("css"),
            path = obj.str("path") ?: manifest?.str("path"),
            position = obj.str("position") ?: manifest?.str("position"),
            hidden = obj.bool("hidden") ?: manifest?.bool("hidden") ?: false,
            slots = slotsEl?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            profile = obj.str("profile"),
        )
    }

    suspend fun discoverLegacyDashboardTabs(): List<LegacyDashboardTab> =
        runCatching {
            val resp = ApiClient.hermesApi.getDashboardPlugins()
            if (!resp.isSuccessful) return@runCatching emptyList()
            parseLegacyDashboardTabs(resp.body())
        }.getOrElse {
            Log.d(TAG, "Legacy dashboard plugins fetch skipped: ${it.message}")
            emptyList()
        }

    suspend fun discoverDesktopPlugins(onUnsupported: () -> Unit): Pair<Boolean, List<DiscoveredDesktopPlugin>> {
        val rootResp =
            runCatching { ApiClient.hermesApi.getDesktopPluginsRoot() }.getOrNull()
                ?: return true to emptyList()
        if (rootResp.code() in setOf(404, 405, 501)) {
            onUnsupported()
            Log.i(
                TAG,
                "Gateway does not expose /api/desktop-plugins/* (${rootResp.code()}); skipping desktop plugin host",
            )
            return false to emptyList()
        }
        val rootPath =
            rootResp
                .takeIf { it.isSuccessful }
                ?.body()
                ?.root
                ?.takeIf { it.isNotBlank() }
                ?: return true to emptyList()

        val entries =
            runCatching { ApiClient.hermesApi.listDesktopPlugins(rootPath) }
                .getOrNull()
                ?.takeIf { it.isSuccessful }
                ?.body()
                ?.entries
                .orEmpty()

        val discovered =
            entries
                .filter { it.isDir && !it.name.startsWith(".") }
                .mapNotNull { loadDesktopPluginFolder(rootPath, it) }
        return true to discovered
    }

    private suspend fun loadDesktopPluginFolder(
        rootPath: String,
        entry: DesktopPluginsListEntry,
    ): DiscoveredDesktopPlugin? {
        val folderPath = entry.path.ifBlank { "${rootPath.trimEnd('/')}/${entry.name}" }
        val entryNames =
            runCatching { ApiClient.hermesApi.listDesktopPlugins(folderPath) }
                .getOrNull()
                ?.takeIf { it.isSuccessful }
                ?.body()
                ?.entries
                ?.map { it.name }
                ?.toSet()
                .orEmpty()

        val jsFile = ENTRY_FILE_CANDIDATES.firstOrNull { it in entryNames } ?: return null
        val entryPath = "${folderPath.trimEnd('/')}/$jsFile"
        val source =
            runCatching { ApiClient.hermesApi.readDesktopPluginFile(entryPath) }
                .getOrNull()
                ?.takeIf { it.isSuccessful }
                ?.body()
                ?.content
                ?.takeIf { it.isNotBlank() }
                ?: return null

        return DiscoveredDesktopPlugin(
            id = entry.name,
            folderPath = folderPath,
            entryPath = entryPath,
            sourceCode = source,
            isUnifiedPackageHalf = ".hermes-package.json" in entryNames,
        )
    }

    fun applyContributionSnapshot(
        current: PluginHostSnapshot,
        payload: JsonObject,
    ): PluginHostSnapshot =
        current.copy(
            directives = parseDirectives(payload["directives"]),
            toolMedia = parseToolMedia(payload["toolMedia"]),
            routes = parseRoutes(payload["routes"]),
            sidebarNav = parseSidebarNav(payload["sidebarNav"]),
            panes = parsePanes(payload["panes"]),
            settingsPages = parseSettingsPages(payload["settingsPages"]),
            paletteCommands = parsePaletteCommands(payload["paletteCommands"]),
            hasComposerMiddleware = payload.bool("hasComposerMiddleware") == true,
            statusBarCount = payload["statusBarCount"]?.jsonPrimitive?.intOrNull ?: 0,
        )

    private fun parseDirectives(el: JsonElement?): List<PluginDirectiveContribution> =
        el.asObjects().mapNotNull { o ->
            val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PluginDirectiveContribution(
                id = o.str("id") ?: name,
                source = o.str("source").orEmpty(),
                name = name,
            )
        }

    private fun parseToolMedia(el: JsonElement?): List<PluginToolMediaContribution> =
        el.asObjects().mapNotNull { o ->
            val tools =
                (o["tools"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    .orEmpty()
            if (tools.isEmpty()) return@mapNotNull null
            PluginToolMediaContribution(
                id = o.str("id").orEmpty(),
                source = o.str("source").orEmpty(),
                tools = tools,
            )
        }

    private fun parseRoutes(el: JsonElement?): List<PluginRouteContribution> =
        el.asObjects().mapNotNull { o ->
            val id = o.str("id") ?: return@mapNotNull null
            PluginRouteContribution(
                id = id,
                source = o.str("source").orEmpty(),
                title = o.str("title") ?: id,
                path = o.str("path") ?: "/plugin/$id",
            )
        }

    private fun parseSidebarNav(el: JsonElement?): List<PluginSidebarNavContribution> =
        el
            .asObjects()
            .mapNotNull { o ->
                val id = o.str("id") ?: return@mapNotNull null
                PluginSidebarNavContribution(
                    id = id,
                    source = o.str("source").orEmpty(),
                    title = o.str("title") ?: id,
                    path = o.str("path") ?: "/plugin/$id",
                    icon = o.str("icon"),
                    order = o["order"]?.jsonPrimitive?.intOrNull ?: 100,
                )
            }.sortedBy { it.order }

    private fun parsePanes(el: JsonElement?): List<PluginPaneContribution> =
        el.asObjects().mapNotNull { o ->
            val id = o.str("id") ?: return@mapNotNull null
            PluginPaneContribution(
                id = id,
                source = o.str("source").orEmpty(),
                title = o.str("title") ?: id,
            )
        }

    private fun parseSettingsPages(el: JsonElement?): List<PluginSettingsPageContribution> =
        el.asObjects().mapNotNull { o ->
            val id = o.str("id") ?: return@mapNotNull null
            PluginSettingsPageContribution(
                id = id,
                source = o.str("source").orEmpty(),
                title = o.str("title") ?: id,
            )
        }

    private fun parsePaletteCommands(el: JsonElement?): List<PluginPaletteCommand> =
        el.asObjects().mapNotNull { o ->
            val id = o.str("id") ?: return@mapNotNull null
            PluginPaletteCommand(
                id = id,
                source = o.str("source").orEmpty(),
                title = o.str("title") ?: id,
                subtitle = o.str("subtitle").orEmpty(),
                category = o.str("category") ?: "Plugin",
            )
        }

    fun jsonObjectToAnyMap(obj: JsonObject): Map<String, Any> =
        buildMap {
            obj.forEach { (k, v) ->
                val converted = jsonElementToAny(v)
                if (converted != null) put(k, converted)
            }
        }

    private fun jsonElementToAny(el: JsonElement): Any? =
        when (el) {
            is JsonNull -> {
                null
            }

            is JsonPrimitive -> {
                if (el.isString) {
                    el.content
                } else {
                    el.booleanOrNull ?: el.content.toLongOrNull() ?: el.content.toDoubleOrNull() ?: el.content
                }
            }

            is JsonArray -> {
                el.map { jsonElementToAny(it) }
            }

            is JsonObject -> {
                jsonObjectToAnyMap(el)
            }
        }

    fun anyToJsonElement(value: Any?): JsonElement =
        when (value) {
            null -> {
                JsonNull
            }

            is JsonElement -> {
                value
            }

            is Boolean -> {
                JsonPrimitive(value)
            }

            is Number -> {
                JsonPrimitive(value)
            }

            is String -> {
                JsonPrimitive(value)
            }

            is Map<*, *> -> {
                buildJsonObject {
                    value.forEach { (k, v) ->
                        if (k != null) put(k.toString(), anyToJsonElement(v))
                    }
                }
            }

            is Iterable<*> -> {
                JsonArray(value.map { anyToJsonElement(it) })
            }

            is Array<*> -> {
                JsonArray(value.map { anyToJsonElement(it) })
            }

            else -> {
                JsonPrimitive(value.toString())
            }
        }

    private fun JsonElement?.asObjects(): List<JsonObject> =
        (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? = this[key]?.jsonPrimitive?.booleanOrNull
}
