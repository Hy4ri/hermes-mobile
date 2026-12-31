package com.m57.hermescontrol.plugins

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed class PluginSurfaceMountSpec {
    data class Directive(
        val directiveName: String,
        val attrs: Map<String, String>,
        val sessionId: String? = null,
        val streaming: Boolean = false,
        val pluginId: String? = null,
    ) : PluginSurfaceMountSpec()

    data class ToolMedia(
        val toolName: String,
        val resultJson: JsonObject,
        val sessionId: String? = null,
        val pluginId: String? = null,
    ) : PluginSurfaceMountSpec()

    data class ContributionSurface(
        val contributionId: String? = null,
        val area: String? = null,
        val path: String? = null,
        val sessionId: String? = null,
        val pluginId: String? = null,
    ) : PluginSurfaceMountSpec()

    data class LegacyDashboard(
        val tab: LegacyDashboardTab,
        val slot: String? = null,
    ) : PluginSurfaceMountSpec()
}

/**
 * Sandboxed WebView surface hosting either a `@hermes/plugin-sdk` React UI contribution
 * (inline directive, tool media renderer, route, pane, or settings page) or a legacy
 * `window.__HERMES_SDK__` dashboard plugin tab.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PluginSurfaceWebView(
    spec: PluginSurfaceMountSpec,
    modifier: Modifier = Modifier,
    autoHeight: Boolean = false,
    minHeight: Dp = 72.dp,
    maxAutoHeight: Dp = 640.dp,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by PluginHostRuntime.snapshot.collectAsState()
    val colorScheme = MaterialTheme.colorScheme
    val isDark = isSystemInDarkTheme()
    val cssTokens = remember(colorScheme, isDark) { PluginThemeRegistry.toCssTokens(colorScheme, isDark) }

    var contentHeightDp by remember(spec) { mutableIntStateOf(minHeight.value.toInt()) }
    var crashed by remember(spec) { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    if (snapshot.safeMode) {
        PluginSafeModeBanner(modifier = modifier)
        return
    }

    if (crashed) {
        PluginCrashedBanner(
            onRetry = {
                crashed = false
                reloadNonce += 1
            },
            modifier = modifier,
        )
        return
    }

    val pluginsToLoad = remember(spec, snapshot.discoveredDesktopPlugins) { resolvePluginsToLoad(spec, snapshot) }
    val hostUrl = remember(spec, reloadNonce) { buildSurfaceHostUrl(spec) }
    val allowedPluginId = resolveAllowedPluginId(spec)

    var activeWebView by remember(reloadNonce) { mutableStateOf<WebView?>(null) }
    var activeWsBridge by remember(reloadNonce) { mutableStateOf<PluginWebSocketBridge?>(null) }

    DisposableEffect(reloadNonce) {
        onDispose {
            activeWsBridge?.closeAll()
            activeWsBridge = null
            activeWebView?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                    wv.destroy()
                }
            }
            activeWebView = null
        }
    }

    val heightModifier =
        if (autoHeight) {
            val clamped = contentHeightDp.coerceIn(minHeight.value.toInt(), maxAutoHeight.value.toInt())
            Modifier.fillMaxWidth().height(clamped.dp)
        } else {
            Modifier.fillMaxSize()
        }

    Box(modifier = modifier.then(heightModifier), contentAlignment = Alignment.TopStart) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewCtx ->
                WebView(viewCtx).also { wv ->
                    PluginHostRuntime.configureHardenedWebView(wv)
                    wv.setBackgroundColor(Color.TRANSPARENT)

                    val wsBridge =
                        PluginWebSocketBridge(
                            scope = scope,
                            onMessageToJs = { socketId, data ->
                                PluginHostRuntime.sendToWebView(
                                    wv,
                                    "plugin.ws.message",
                                    buildJsonObject {
                                        put("socketId", socketId)
                                        put("data", data)
                                    },
                                )
                            },
                            onCloseToJs = { socketId, code, reason ->
                                PluginHostRuntime.sendToWebView(
                                    wv,
                                    "plugin.ws.close",
                                    buildJsonObject {
                                        put("socketId", socketId)
                                        put("code", code)
                                        put("reason", reason)
                                    },
                                )
                            },
                        )
                    activeWsBridge = wsBridge
                    activeWebView = wv

                    wv.addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun postMessage(raw: String) {
                                PluginHostRuntime.handleBridgeMessage(
                                    raw = raw,
                                    targetWebView = wv,
                                    wsBridge = wsBridge,
                                    isCoordinator = false,
                                    onHeightChanged = { h ->
                                        if (h > 0) contentHeightDp = h + 8
                                    },
                                    onHostReady = {
                                        mountDesktopSurfaceIntoWebView(
                                            webView = wv,
                                            spec = spec,
                                            plugins = pluginsToLoad,
                                            cssTokens = cssTokens,
                                            isDark = isDark,
                                        )
                                    },
                                )
                            }
                        },
                        "HermesMobileBridge",
                    )

                    wv.webViewClient =
                        object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                if (request == null) return null
                                return PluginNetworkProxy.shouldInterceptRequest(
                                    context = context,
                                    request = request,
                                    allowedPluginId = allowedPluginId,
                                )
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val url = request?.url?.toString().orEmpty()
                                if (url.startsWith(PluginNetworkProxy.HOST_ORIGIN)) return false
                                PluginExportBridge.openExternalUrl(context, url)
                                return true
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?,
                            ): Boolean {
                                crashed = true
                                return true
                            }
                        }

                    wv.loadUrl(hostUrl)
                }
            },
            update = { wv ->
                if (spec !is PluginSurfaceMountSpec.LegacyDashboard) {
                    PluginHostRuntime.sendToWebView(
                        wv,
                        "host.state.patch",
                        buildJsonObject {
                            put("themeMode", if (isDark) "dark" else "light")
                            put(
                                "cssTokens",
                                buildJsonObject {
                                    cssTokens.forEach { (k, v) -> put(k, v) }
                                },
                            )
                        },
                    )
                }
            },
        )
    }
}

private fun mountDesktopSurfaceIntoWebView(
    webView: WebView,
    spec: PluginSurfaceMountSpec,
    plugins: List<DiscoveredDesktopPlugin>,
    cssTokens: Map<String, String>,
    isDark: Boolean,
) {
    if (spec is PluginSurfaceMountSpec.LegacyDashboard) return

    PluginHostRuntime.sendToWebView(
        webView,
        "host.state.patch",
        buildJsonObject {
            put("themeMode", if (isDark) "dark" else "light")
            put(
                "cssTokens",
                buildJsonObject {
                    cssTokens.forEach { (k, v) -> put(k, v) }
                },
            )
        },
    )

    plugins.forEach { plugin ->
        PluginHostRuntime.sendToWebView(
            webView,
            "plugin.load",
            buildJsonObject {
                put("id", plugin.id)
                put("source", plugin.sourceCode)
            },
        )
    }

    when (spec) {
        is PluginSurfaceMountSpec.Directive -> {
            PluginHostRuntime.sendToWebView(
                webView,
                "surface.mount",
                buildJsonObject {
                    put("mode", "directive")
                    put(
                        "params",
                        buildJsonObject {
                            put("name", spec.directiveName)
                            put(
                                "attrs",
                                buildJsonObject {
                                    spec.attrs.forEach { (k, v) -> put(k, v) }
                                },
                            )
                            if (spec.sessionId != null) put("sessionId", spec.sessionId)
                            put("streaming", spec.streaming)
                        },
                    )
                },
            )
        }

        is PluginSurfaceMountSpec.ToolMedia -> {
            PluginHostRuntime.sendToWebView(
                webView,
                "surface.mount",
                buildJsonObject {
                    put("mode", "tool-media")
                    put(
                        "params",
                        buildJsonObject {
                            put("toolName", spec.toolName)
                            put("result", spec.resultJson)
                            if (spec.sessionId != null) put("sessionId", spec.sessionId)
                        },
                    )
                },
            )
        }

        is PluginSurfaceMountSpec.ContributionSurface -> {
            PluginHostRuntime.sendToWebView(
                webView,
                "surface.mount",
                buildJsonObject {
                    put("mode", "surface")
                    put(
                        "params",
                        buildJsonObject {
                            if (spec.contributionId != null) put("id", spec.contributionId)
                            if (spec.area != null) put("area", spec.area)
                            if (spec.path != null) put("path", spec.path)
                            if (spec.sessionId != null) put("sessionId", spec.sessionId)
                        },
                    )
                },
            )
        }

        is PluginSurfaceMountSpec.LegacyDashboard -> {}
    }
}

@Composable
private fun PluginSafeModeBanner(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(R.string.plugins_safe_mode_surface_blocked),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
private fun PluginCrashedBanner(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.plugins_surface_crashed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            ExpressiveOutlinedButton(onClick = onRetry) {
                Text(stringResource(R.string.plugins_surface_retry))
            }
        }
    }
}

private fun resolvePluginsToLoad(
    spec: PluginSurfaceMountSpec,
    snapshot: PluginHostSnapshot,
): List<DiscoveredDesktopPlugin> {
    val enabled =
        snapshot.discoveredDesktopPlugins.filter {
            PluginUiPreferences.isPluginUiEnabled(it.id, it.isUnifiedPackageHalf)
        }
    val targetId =
        when (spec) {
            is PluginSurfaceMountSpec.Directive -> spec.pluginId
            is PluginSurfaceMountSpec.ToolMedia -> spec.pluginId
            is PluginSurfaceMountSpec.ContributionSurface -> spec.pluginId
            is PluginSurfaceMountSpec.LegacyDashboard -> null
        }
    return if (targetId != null) enabled.filter { it.id == targetId }.ifEmpty { enabled } else enabled
}

private fun buildSurfaceHostUrl(spec: PluginSurfaceMountSpec): String =
    when (spec) {
        is PluginSurfaceMountSpec.LegacyDashboard -> {
            val params =
                buildMap {
                    put("plugin", spec.tab.pluginName)
                    put("entry", spec.tab.entry)
                    if (!spec.tab.css.isNullOrBlank()) put("css", spec.tab.css)
                    if (!spec.tab.profile.isNullOrBlank()) put("profile", spec.tab.profile)
                    if (!spec.slot.isNullOrBlank()) put("slot", spec.slot)
                }
            PluginNetworkProxy.buildHostUrl("dashboard_host.html", params)
        }

        is PluginSurfaceMountSpec.Directive -> {
            PluginNetworkProxy.buildHostUrl("plugin_host.html", mapOf("mode" to "directive"))
        }

        is PluginSurfaceMountSpec.ToolMedia -> {
            PluginNetworkProxy.buildHostUrl("plugin_host.html", mapOf("mode" to "tool-media"))
        }

        is PluginSurfaceMountSpec.ContributionSurface -> {
            PluginNetworkProxy.buildHostUrl("plugin_host.html", mapOf("mode" to "surface"))
        }
    }

private fun resolveAllowedPluginId(spec: PluginSurfaceMountSpec): String? =
    when (spec) {
        is PluginSurfaceMountSpec.LegacyDashboard -> spec.tab.pluginName
        is PluginSurfaceMountSpec.Directive -> spec.pluginId
        is PluginSurfaceMountSpec.ToolMedia -> spec.pluginId
        is PluginSurfaceMountSpec.ContributionSurface -> spec.pluginId
    }
