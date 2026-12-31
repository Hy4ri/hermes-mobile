package com.m57.hermescontrol.plugins

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.ws.AgentPluginRow
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.PluginManageRepository
import com.m57.hermescontrol.data.ws.WsEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class PluginToastNotification(
    val message: String,
    val kind: String = "info",
    val title: String? = null,
)

/**
 * Central Android runtime coordinating desktop SDK plugin discovery, legacy dashboard tabs,
 * YAML dashboard themes, headless coordinator WebView lifecycle, and native bridge signals.
 */
object PluginHostRuntime {
    private const val TAG = "PluginHostRuntime"
    private const val STORAGE_PREFS_NAME = "hermes_plugin_kv_storage"
    private const val MIDDLEWARE_WATCHDOG_MS = 250L
    private const val BADGES_EVAL_TIMEOUT_MS = 350L
    private const val PLUGIN_REQUEST_TIMEOUT_MS = 30_000L
    private const val MAX_RENDER_RECOVERY_ATTEMPTS = 3

    private val json = Json { ignoreUnknownKeys = true }
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val started = AtomicBoolean(false)
    private val seq = AtomicLong(1L)
    private val renderRecoveryCount = AtomicInteger(0)

    @Volatile
    private var appContext: Context? = null
    private var kvPrefs: SharedPreferences? = null

    @Volatile
    private var activeScopeKey: String? = null

    @Volatile
    private var desktopUnsupportedScopeKey: String? = null

    @Volatile
    private var headlessWebView: WebView? = null

    @Volatile
    private var headlessReady: Boolean = false

    @Volatile
    private var headlessWsBridge: PluginWebSocketBridge? = null

    private val registeredRequestHandlers = ConcurrentHashMap.newKeySet<String>()
    private val pendingPluginRequests = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()
    private val pendingMiddleware = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val pendingBadges = ConcurrentHashMap<String, CompletableDeferred<List<String>>>()

    private val _snapshot = MutableStateFlow(PluginHostSnapshot())
    val snapshot: StateFlow<PluginHostSnapshot> = _snapshot.asStateFlow()

    private val _composerActions =
        MutableSharedFlow<PluginComposerAction>(
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val composerActions: SharedFlow<PluginComposerAction> = _composerActions.asSharedFlow()

    private val _navigationRequests =
        MutableSharedFlow<PluginNavigationRequest>(
            extraBufferCapacity = 16,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val navigationRequests: SharedFlow<PluginNavigationRequest> = _navigationRequests.asSharedFlow()

    private val _notifications =
        MutableSharedFlow<PluginToastNotification>(
            extraBufferCapacity = 16,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val notifications: SharedFlow<PluginToastNotification> = _notifications.asSharedFlow()

    private val _pluginEvents =
        MutableSharedFlow<WsEvent.PluginEvent>(
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val pluginEvents: SharedFlow<WsEvent.PluginEvent> = _pluginEvents.asSharedFlow()

    fun initialize(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        PluginUiPreferences.initialize(ctx)
        if (kvPrefs == null) {
            kvPrefs = ctx.getSharedPreferences(STORAGE_PREFS_NAME, Context.MODE_PRIVATE)
        }
        if (!started.compareAndSet(false, true)) return

        observeGatewayLifecycle()
        observeUiPreferences()
    }

    internal fun currentAppContext(): Context? = appContext

    private fun postToMain(block: () -> Unit) {
        if (appContext == null) return
        mainHandler.post(block)
    }

    private fun observeGatewayLifecycle() {
        scope.launch {
            HermesWsClient.connectionStatus.collect { status ->
                if (status == ConnectionStatus.CONNECTED) {
                    refreshForCurrentScope(force = false)
                }
            }
        }
        scope.launch {
            HermesWsClient.events.collect { event ->
                when (event) {
                    is WsEvent.PluginEvent -> {
                        _pluginEvents.tryEmit(event)
                        forwardGatewayEventToHeadless(event.eventType, event.payloadJson)
                    }

                    is WsEvent.ServerRequest -> {
                        if (event.method == "plugin.request") {
                            handleServerPluginRequest(event)
                        }
                    }

                    else -> {}
                }
            }
        }
    }

    private fun observeUiPreferences() {
        scope.launch {
            PluginUiPreferences.safeModeEnabled.collect { safe ->
                _snapshot.value = _snapshot.value.copy(safeMode = safe)
                if (safe) {
                    teardownHeadlessWebView()
                    clearLoadedDesktopState()
                } else if (HermesWsClient.connectionStatus.value == ConnectionStatus.CONNECTED) {
                    refreshForCurrentScope(force = true)
                }
            }
        }
        scope.launch {
            PluginUiPreferences.pluginUiOverrides.collect {
                if (!PluginUiPreferences.safeModeEnabled.value &&
                    HermesWsClient.connectionStatus.value == ConnectionStatus.CONNECTED &&
                    _snapshot.value.discoveredDesktopPlugins.isNotEmpty()
                ) {
                    syncHeadlessLoadedPlugins()
                }
            }
        }
    }

    /**
     * Re-discovers desktop plugins, legacy dashboard tabs, agent plugin tool provenance,
     * and dashboard YAML themes for the current [DataScope].
     */
    fun refreshForCurrentScope(force: Boolean = true) {
        if (appContext == null) return
        scope.launch {
            val currentScope = AuthManager.currentDataScope() ?: DataScope.EMPTY
            val scopeKey = currentScope.inMemoryKey("plugins")
            val scopeChanged = activeScopeKey != scopeKey
            if (scopeChanged) {
                activeScopeKey = scopeKey
                desktopUnsupportedScopeKey = null
                renderRecoveryCount.set(0)
                teardownHeadlessWebView()
                _snapshot.value = PluginHostSnapshot(safeMode = PluginUiPreferences.safeModeEnabled.value)
            } else if (!force && _snapshot.value.discoveredDesktopPlugins.isNotEmpty()) {
                return@launch
            }

            syncDashboardThemes()
            val agentRows =
                runCatching { PluginManageRepository().listPlugins() }
                    .getOrElse { emptyList() }
            val legacyTabs = PluginDiscoverySupport.discoverLegacyDashboardTabs()
            val (desktopSupported, discoveredDesktop) =
                if (desktopUnsupportedScopeKey == scopeKey) {
                    false to emptyList()
                } else {
                    PluginDiscoverySupport.discoverDesktopPlugins { desktopUnsupportedScopeKey = scopeKey }
                }

            val safeMode = PluginUiPreferences.safeModeEnabled.value
            _snapshot.value =
                _snapshot.value.copy(
                    desktopPluginsSupported = desktopSupported,
                    safeMode = safeMode,
                    discoveredDesktopPlugins = discoveredDesktop,
                    legacyDashboardTabs = legacyTabs,
                    installedAgentPlugins = agentRows,
                )

            if (!safeMode && discoveredDesktop.isNotEmpty()) {
                syncHeadlessLoadedPlugins()
            } else if (discoveredDesktop.isEmpty()) {
                teardownHeadlessWebView()
                clearLoadedDesktopState()
            }
        }
    }

    fun updateInstalledAgentPlugins(rows: List<AgentPluginRow>) {
        _snapshot.value = _snapshot.value.copy(installedAgentPlugins = rows)
    }

    private fun isHeadlessActive(): Boolean = !_snapshot.value.safeMode && headlessReady && headlessWebView != null

    /**
     * Runs desktop plugin composer middleware with a strict 250ms watchdog so a stuck plugin
     * can never block message submission.
     */
    suspend fun runComposerMiddleware(
        text: String,
        sessionId: String?,
    ): String {
        if (!isHeadlessActive() || !_snapshot.value.hasComposerMiddleware) {
            return text
        }
        val reqId = "mw_${seq.incrementAndGet()}"
        val deferred = CompletableDeferred<String>()
        pendingMiddleware[reqId] = deferred
        sendToHeadless(
            "composer.middleware",
            buildJsonObject {
                put("requestId", reqId)
                put("text", text)
                if (sessionId != null) put("sessionId", sessionId)
            },
        )
        return try {
            withTimeoutOrNull(MIDDLEWARE_WATCHDOG_MS) { deferred.await() } ?: text
        } finally {
            pendingMiddleware.remove(reqId)
        }
    }

    /** Evaluates plugin Kanban/session badges for an item with a bounded timeout. */
    suspend fun evaluateBadges(
        area: String,
        item: JsonObject,
    ): List<String> {
        if (!isHeadlessActive()) return emptyList()
        val reqId = "bg_${seq.incrementAndGet()}"
        val deferred = CompletableDeferred<List<String>>()
        pendingBadges[reqId] = deferred
        sendToHeadless(
            "badges.eval",
            buildJsonObject {
                put("requestId", reqId)
                put("area", area)
                put("item", item)
            },
        )
        return try {
            withTimeoutOrNull(BADGES_EVAL_TIMEOUT_MS) { deferred.await() } ?: emptyList()
        } finally {
            pendingBadges.remove(reqId)
        }
    }

    fun invokePaletteCommand(commandId: String) {
        if (!isHeadlessActive()) return
        sendToHeadless("palette.invoke", buildJsonObject { put("id", commandId) })
    }

    fun dispatchComposerAction(action: PluginComposerAction) {
        _composerActions.tryEmit(action)
    }

    internal fun emitNavigation(req: PluginNavigationRequest) {
        _navigationRequests.tryEmit(req)
    }

    internal fun emitNotification(notice: PluginToastNotification) {
        _notifications.tryEmit(notice)
    }

    internal fun putPluginStorage(
        pluginId: String,
        key: String,
        value: String,
    ) {
        kvPrefs?.edit()?.putString("${activeScopeKey.orEmpty()}:$pluginId:$key", value)?.apply()
    }

    internal fun removePluginStorage(
        pluginId: String,
        key: String,
    ) {
        kvPrefs?.edit()?.remove("${activeScopeKey.orEmpty()}:$pluginId:$key")?.apply()
    }

    internal fun registerRequestHandler(
        pluginId: String,
        name: String?,
    ) {
        val key = if (!name.isNullOrBlank()) "$pluginId:$name" else pluginId
        registeredRequestHandlers.add(key)
    }

    internal fun unregisterRequestHandler(
        pluginId: String,
        name: String?,
    ) {
        val key = if (!name.isNullOrBlank()) "$pluginId:$name" else pluginId
        registeredRequestHandlers.remove(key)
    }

    internal fun completePluginRequest(
        requestId: String,
        response: JsonObject,
    ) {
        pendingPluginRequests.remove(requestId)?.complete(response)
    }

    internal fun completeMiddleware(
        requestId: String,
        text: String,
    ) {
        pendingMiddleware.remove(requestId)?.complete(text)
    }

    internal fun completeBadges(
        requestId: String,
        badges: List<String>,
    ) {
        pendingBadges.remove(requestId)?.complete(badges)
    }

    internal fun onCoordinatorReady() {
        headlessReady = true
        val enabled = enabledDesktopPlugins()
        postToMain { pushEnabledPluginsToHeadless(enabled) }
    }

    internal fun onPluginLoaded(
        id: String,
        ok: Boolean,
        error: String?,
    ) {
        val cur = _snapshot.value
        _snapshot.value =
            if (ok) {
                cur.copy(
                    loadedDesktopPluginIds = cur.loadedDesktopPluginIds + id,
                    loadErrors = cur.loadErrors - id,
                )
            } else {
                cur.copy(loadErrors = cur.loadErrors + (id to (error ?: "Load failed")))
            }
    }

    internal fun onContributionSnapshot(payload: JsonObject) {
        _snapshot.value = PluginDiscoverySupport.applyContributionSnapshot(_snapshot.value, payload)
    }

    fun patchHostState(
        sessionId: String? = null,
        sessionKey: String? = null,
        model: String? = null,
        themeMode: String? = null,
        cssTokens: Map<String, String>? = null,
    ) {
        val payload =
            buildJsonObject {
                if (sessionId != null) put("sessionId", sessionId)
                if (sessionKey != null) put("sessionKey", sessionKey)
                if (model != null) put("model", model)
                put("profile", AuthManager.activeProfileId.value ?: "default")
                if (themeMode != null) put("themeMode", themeMode)
                if (cssTokens != null) {
                    put("cssTokens", buildJsonObject { cssTokens.forEach { (k, v) -> put(k, v) } })
                }
            }
        sendToHeadless("host.state.patch", payload)
    }

    internal fun parseLegacyDashboardTabs(root: JsonElement?): List<LegacyDashboardTab> =
        PluginDiscoverySupport.parseLegacyDashboardTabs(root)

    private suspend fun syncDashboardThemes() {
        runCatching {
            val resp = ApiClient.hermesApi.getDashboardThemes()
            if (resp.isSuccessful) {
                resp.body()?.let { PluginThemeRegistry.setDashboardThemes(it.themes) }
            }
        }.onFailure {
            Log.d(TAG, "Dashboard themes sync skipped: ${it.message}")
        }
    }

    private fun enabledDesktopPlugins(): List<DiscoveredDesktopPlugin> =
        _snapshot.value.discoveredDesktopPlugins.filter {
            PluginUiPreferences.isPluginUiEnabled(it.id, it.isUnifiedPackageHalf)
        }

    private fun clearLoadedDesktopState() {
        registeredRequestHandlers.clear()
        _snapshot.value =
            _snapshot.value.copy(
                loadedDesktopPluginIds = emptySet(),
                directives = emptyList(),
                toolMedia = emptyList(),
                routes = emptyList(),
                sidebarNav = emptyList(),
                panes = emptyList(),
                settingsPages = emptyList(),
                paletteCommands = emptyList(),
                hasComposerMiddleware = false,
                statusBarCount = 0,
            )
    }

    private fun syncHeadlessLoadedPlugins() {
        val ctx = appContext ?: return
        if (PluginUiPreferences.safeModeEnabled.value) return
        val enabledPlugins = enabledDesktopPlugins()
        if (enabledPlugins.isEmpty()) {
            teardownHeadlessWebView()
            clearLoadedDesktopState()
            return
        }
        postToMain {
            ensureHeadlessWebView(ctx)
            if (headlessReady) pushEnabledPluginsToHeadless(enabledPlugins)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureHeadlessWebView(context: Context) {
        if (headlessWebView != null) return
        val webView = WebView(context)
        configureHardenedWebView(webView)

        val wsBridge =
            PluginWebSocketBridge(
                scope = scope,
                onMessageToJs = { socketId, data ->
                    sendToWebView(
                        webView,
                        "plugin.ws.message",
                        buildJsonObject {
                            put("socketId", socketId)
                            put("data", data)
                        },
                    )
                },
                onCloseToJs = { socketId, code, reason ->
                    sendToWebView(
                        webView,
                        "plugin.ws.close",
                        buildJsonObject {
                            put("socketId", socketId)
                            put("code", code)
                            put("reason", reason)
                        },
                    )
                },
            )
        headlessWsBridge = wsBridge

        webView.addJavascriptInterface(
            object {
                @JavascriptInterface
                fun postMessage(raw: String) {
                    handleBridgeMessage(
                        raw = raw,
                        targetWebView = webView,
                        wsBridge = wsBridge,
                        isCoordinator = true,
                        onHeightChanged = null,
                    )
                }
            },
            "HermesMobileBridge",
        )

        webView.webViewClient =
            object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse? = request?.let { PluginNetworkProxy.shouldInterceptRequest(context, it) }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean =
                    !request
                        ?.url
                        ?.toString()
                        .orEmpty()
                        .startsWith(PluginNetworkProxy.HOST_ORIGIN)

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    Log.w(TAG, "Headless plugin WebView render process gone (didCrash=${detail?.didCrash()})")
                    teardownHeadlessWebView()
                    if (renderRecoveryCount.incrementAndGet() <= MAX_RENDER_RECOVERY_ATTEMPTS &&
                        !PluginUiPreferences.safeModeEnabled.value &&
                        appContext != null
                    ) {
                        mainHandler.postDelayed({ syncHeadlessLoadedPlugins() }, 1_000L)
                    }
                    return true
                }
            }

        headlessWebView = webView
        headlessReady = false
        webView.loadUrl(PluginNetworkProxy.buildHostUrl("plugin_host.html", mapOf("mode" to "headless")))
    }

    private fun pushEnabledPluginsToHeadless(enabledPlugins: List<DiscoveredDesktopPlugin>) {
        val webView = headlessWebView ?: return
        sendToWebView(webView, "plugin.unloadAll", buildJsonObject {})
        enabledPlugins.forEach { plugin ->
            sendToWebView(
                webView,
                "plugin.load",
                buildJsonObject {
                    put("id", plugin.id)
                    put("source", plugin.sourceCode)
                },
            )
        }
    }

    private fun teardownHeadlessWebView() {
        headlessReady = false
        headlessWsBridge?.closeAll()
        headlessWsBridge = null
        if (headlessWebView == null) return
        postToMain {
            headlessWebView?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                    wv.destroy()
                }
            }
            headlessWebView = null
        }
    }

    private fun forwardGatewayEventToHeadless(
        eventName: String,
        payloadJson: String,
    ) {
        if (!isHeadlessActive()) return
        val payloadEl =
            runCatching { json.parseToJsonElement(payloadJson) }
                .getOrElse { JsonPrimitive(payloadJson) }
        sendToHeadless(
            "gateway.event",
            buildJsonObject {
                put("event", eventName)
                put("type", eventName)
                put("payload", payloadEl)
            },
        )
    }

    private fun handleServerPluginRequest(event: WsEvent.ServerRequest) {
        val pluginId =
            event.params["plugin_id"]?.toString()?.takeIf { it.isNotBlank() }
                ?: event.params["plugin"]?.toString()?.takeIf { it.isNotBlank() }
                ?: ""
        val reqName = event.params["name"]?.toString()?.takeIf { it.isNotBlank() } ?: ""
        val sessionId = event.params["session_id"]?.toString()
        val payloadEl = PluginDiscoverySupport.anyToJsonElement(event.params["payload"])

        val hasHandler =
            isHeadlessActive() &&
                (
                    registeredRequestHandlers.contains("$pluginId:$reqName") ||
                        registeredRequestHandlers.contains(pluginId)
                )

        if (!hasHandler) {
            HermesWsClient.respondToServerRequest(
                event.id,
                buildJsonObject {
                    put("ok", false)
                    put("reason", "unanswered")
                },
            )
            return
        }

        scope.launch {
            val deferred = CompletableDeferred<JsonObject>()
            pendingPluginRequests[event.id] = deferred
            sendToHeadless(
                "plugin.request",
                buildJsonObject {
                    put("requestId", event.id)
                    put("pluginId", pluginId)
                    put("name", reqName)
                    if (sessionId != null) put("sessionId", sessionId)
                    put("payload", payloadEl)
                },
            )
            val result =
                try {
                    withTimeoutOrNull(PLUGIN_REQUEST_TIMEOUT_MS) { deferred.await() }
                        ?: buildJsonObject {
                            put("ok", false)
                            put("reason", "timeout")
                        }
                } finally {
                    pendingPluginRequests.remove(event.id)
                }
            HermesWsClient.respondToServerRequest(event.id, result)
        }
    }

    internal fun handleBridgeMessage(
        raw: String,
        targetWebView: WebView,
        wsBridge: PluginWebSocketBridge?,
        isCoordinator: Boolean,
        onHeightChanged: ((Int) -> Unit)?,
        onHostReady: (() -> Unit)? = null,
    ) {
        PluginBridgeDispatcher.dispatch(
            raw = raw,
            targetWebView = targetWebView,
            wsBridge = wsBridge,
            isCoordinator = isCoordinator,
            onHeightChanged = onHeightChanged,
            onHostReady = onHostReady,
            scope = scope,
        )
    }

    private fun sendToHeadless(
        type: String,
        payload: JsonObject,
    ) {
        val wv = headlessWebView ?: return
        sendToWebView(wv, type, payload)
    }

    internal fun sendToWebView(
        webView: WebView,
        type: String,
        payload: JsonObject,
    ) {
        val raw =
            buildJsonObject {
                put("type", type)
                put("payload", payload)
            }.toString()
        val jsArg = JsonPrimitive(raw).toString()
        postToMain {
            runCatching {
                webView.evaluateJavascript(
                    "window.__HERMES_HOST__ && window.__HERMES_HOST__.receive($jsArg);",
                    null,
                )
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    internal fun configureHardenedWebView(webView: WebView) {
        CookieManager.getInstance().apply {
            setAcceptCookie(false)
            setAcceptThirdPartyCookies(webView, false)
        }
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
        }
    }
}
