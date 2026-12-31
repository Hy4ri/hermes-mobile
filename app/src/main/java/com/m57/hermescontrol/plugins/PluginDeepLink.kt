package com.m57.hermescontrol.plugins

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * Parsed `hermes://plugin/install?...` (and legacy `hermes://plugin-agent/...`,
 * `hermes://plugin-desktop/...`, `hermes-dev://...`) deep link request.
 *
 * Security contract: deep links NEVER auto-install. They only open the interactive inspect +
 * consent confirmation UI on [com.m57.hermescontrol.ui.plugins.PluginsScreen].
 */
data class PluginInstallDeepLink(
    val catalogName: String? = null,
    val repo: String? = null,
    val enableAfterInstall: Boolean = true,
    val force: Boolean = false,
    val desktopOnly: Boolean = false,
    val rawUri: String = "",
)

object PluginDeepLinkParser {
    private val ALLOWED_SCHEMES = setOf("hermes", "hermes-dev")
    private val ALLOWED_HOSTS = setOf("plugin", "plugin-agent", "plugin-desktop")

    fun parse(uri: Uri?): PluginInstallDeepLink? = parse(uri?.toString())

    fun parse(uriString: String?): PluginInstallDeepLink? {
        val raw = uriString?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme !in ALLOWED_SCHEMES) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host !in ALLOWED_HOSTS) return null

        val path =
            uri.path
                ?.trim('/')
                ?.lowercase(Locale.ROOT)
                .orEmpty()
        if (host == "plugin" && path.isNotEmpty() && path != "install") return null

        val queryParams = parseQueryParams(uri.rawQuery)
        val catalog = queryParams["catalog"]?.trim()?.takeIf { it.isNotEmpty() }
        val repo =
            queryParams["repo"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: queryParams["identifier"]?.trim()?.takeIf { it.isNotEmpty() }
        if (catalog == null && repo == null) return null

        val enableParam = queryParams["enable"]?.trim()?.lowercase(Locale.ROOT)
        val enable = enableParam == null || enableParam == "1" || enableParam == "true"
        val forceParam = queryParams["force"]?.trim()?.lowercase(Locale.ROOT)
        val force = forceParam == "1" || forceParam == "true"

        return PluginInstallDeepLink(
            catalogName = catalog,
            repo = if (catalog == null) repo else null,
            enableAfterInstall = enable,
            force = force,
            desktopOnly = host == "plugin-desktop",
            rawUri = raw,
        )
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return buildMap {
            rawQuery.split('&').forEach { pair ->
                if (pair.isBlank()) return@forEach
                val idx = pair.indexOf('=')
                val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
                val rawVal = if (idx >= 0) pair.substring(idx + 1) else ""
                val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey)
                val value = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
                if (key.isNotEmpty()) put(key, value)
            }
        }
    }
}

/**
 * Single-slot inbox handing an incoming `hermes://plugin/install` deep link from `MainActivity`
 * to `Navigation` / `PluginsScreen`.
 */
object PluginDeepLinkInbox {
    private val _pending = MutableStateFlow<PluginInstallDeepLink?>(null)
    val pending: StateFlow<PluginInstallDeepLink?> = _pending.asStateFlow()

    fun offer(uri: Uri?): Boolean {
        val parsed = PluginDeepLinkParser.parse(uri) ?: return false
        _pending.value = parsed
        return true
    }

    fun consume(): PluginInstallDeepLink? {
        val current = _pending.value
        _pending.value = null
        return current
    }
}
