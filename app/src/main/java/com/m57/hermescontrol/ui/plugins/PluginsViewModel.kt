package com.m57.hermescontrol.ui.plugins

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.SwrCache
import com.m57.hermescontrol.data.model.AgentPluginInstallBody
import com.m57.hermescontrol.data.model.EnvVarUpdate
import com.m57.hermescontrol.data.model.PluginCapabilityDisclosure
import com.m57.hermescontrol.data.model.PluginCatalogEntry
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.PluginProvidersPutRequest
import com.m57.hermescontrol.data.model.PluginUpdateRequest
import com.m57.hermescontrol.data.model.PluginUpdateResult
import com.m57.hermescontrol.data.model.PluginsHubResponse
import com.m57.hermescontrol.data.model.ProviderOption
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.AgentPluginRow
import com.m57.hermescontrol.data.ws.PluginAutoUpdateState
import com.m57.hermescontrol.data.ws.PluginManageRepository
import com.m57.hermescontrol.data.ws.PluginRemovalRepository
import com.m57.hermescontrol.data.ws.PluginSettingField
import com.m57.hermescontrol.data.ws.PluginSettingFieldType
import com.m57.hermescontrol.data.ws.PluginUpdateAllResult
import com.m57.hermescontrol.data.ws.contract.PluginCapabilityConsent
import com.m57.hermescontrol.plugins.PluginHostRuntime
import com.m57.hermescontrol.plugins.PluginInstallDeepLink
import com.m57.hermescontrol.ui.common.ToastHost
import com.m57.hermescontrol.ui.common.safeLaunchAction
import com.m57.hermescontrol.ui.common.safeLaunchLoad
import com.m57.hermescontrol.ui.common.safeLaunchSwrLoad
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

enum class PluginsTab {
    INSTALLED,
    CATALOG,
}

data class PluginUpdateConsent(
    val name: String,
    val result: PluginUpdateResult,
    val scope: DataScope?,
)

data class PluginScanBlocked(
    val name: String,
    val result: PluginUpdateResult,
    val scope: DataScope?,
)

data class PluginInstallConsent(
    val displayName: String,
    val body: AgentPluginInstallBody,
    val sha: String,
    val disclosure: PluginCapabilityDisclosure,
    val warnings: List<String> = emptyList(),
    val isCatalog: Boolean = false,
    val catalogName: String? = null,
    val scope: DataScope?,
)

/** One unattended `update_all` sweep. */
data class PluginUpdateAllSummary(
    val result: PluginUpdateAllResult,
) {
    val updated: Int
        get() = result.results.count { it.status == "updated" }

    val needsReview: Int
        get() = result.results.count { it.isNeedsReview }

    val failed: Int
        get() = result.results.count { it.status == "failed" }

    val platformsRestarted: List<String>
        get() = result.platformsRestarted.orEmpty()
}

data class PluginsUiState(
    val selectedTab: PluginsTab = PluginsTab.INSTALLED,
    val isLoading: Boolean = false,
    val plugins: List<PluginInfo> = emptyList(),
    val orphanPlugins: List<PluginInfo> = emptyList(),
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    // Install state
    val installUrl: String = "",
    val installForce: Boolean = false,
    val installEnable: Boolean = true,
    val installBusy: Boolean = false,
    // Provider selection state
    val memoryProvider: String = "",
    val memoryOptions: List<ProviderOption> = emptyList(),
    val contextEngine: String = "compressor",
    val contextOptions: List<ProviderOption> = emptyList(),
    val providerBusy: Boolean = false,
    // Plugin row operation state
    val rowBusy: String? = null,
    // Confirm remove dialog
    val removeConfirmPlugin: String? = null,
    val updateConsent: PluginUpdateConsent? = null,
    val scanBlocked: PluginScanBlocked? = null,
    val installConsent: PluginInstallConsent? = null,
    // Update all sweep + the profile's auto-update switch
    val updateAllBusy: Boolean = false,
    val checkUpdatesBusy: Boolean = false,
    val reconcileDesktopBusy: Boolean = false,
    val updateAllSummary: PluginUpdateAllSummary? = null,
    val autoUpdate: PluginAutoUpdateState? = null,
    val autoUpdateBusy: Boolean = false,
    // Active plugin detail with settings & diagnostics
    val activeDetailPlugin: PluginInfo? = null,
    val isPluginDetailLoading: Boolean = false,
    val pluginDetailRow: AgentPluginRow? = null,
    val pluginDetailEdits: Map<String, String> = emptyMap(),
    val isPluginDetailSaving: Boolean = false,
    // Rescan
    val rescanBusy: Boolean = false,
    // Catalog state
    val catalogEntries: List<PluginCatalogEntry> = emptyList(),
    // Catalog names of preinstalled default plugins (`AgentPluginRow.catalogDefault == true`),
    // hidden from Market discovery/search while remaining manageable in Installed (#173033).
    val defaultCatalogPluginNames: Set<String> = emptySet(),
    val isCatalogLoading: Boolean = false,
    val catalogErrorMessage: String? = null,
    val catalogInstallingName: String? = null,
    val catalogQuery: String = "",
    val catalogTierFilter: String? = null,
) {
    /** Built-in memory provider sentinel — empty string means "use config defaults" */
    val isMemoryBuiltin: Boolean
        get() = memoryProvider.isEmpty()

    companion object {
        const val MEMORY_PROVIDER_BUILTIN = ""
    }
}

class PluginsViewModel(
    private val pluginRemoval: PluginRemovalRepository = PluginRemovalRepository(),
    private val pluginManage: PluginManageRepository = PluginManageRepository(),
) : ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(PluginsUiState())
    val uiState: StateFlow<PluginsUiState> = _uiState.asStateFlow()

    private val pluginsCache = SwrCache<String, PluginsHubResponse>()
    private var scopeGeneration = 0

    fun clearScopeOwnedState() {
        scopeGeneration++
        _uiState.update {
            it.copy(
                isLoading = false,
                plugins = emptyList(),
                orphanPlugins = emptyList(),
                errorMessage = null,
                memoryProvider = "",
                memoryOptions = emptyList(),
                contextEngine = "compressor",
                contextOptions = emptyList(),
                providerBusy = false,
                rowBusy = null,
                removeConfirmPlugin = null,
                updateConsent = null,
                installConsent = null,
                updateAllBusy = false,
                updateAllSummary = null,
                autoUpdate = null,
                autoUpdateBusy = false,
                activeDetailPlugin = null,
                pluginDetailRow = null,
                pluginDetailEdits = emptyMap(),
                rescanBusy = false,
            )
        }
    }

    fun loadPlugins(forceRefresh: Boolean = false) {
        safeLaunchSwrLoad(
            cache = pluginsCache,
            forceRefresh = forceRefresh,
            onCacheHit = { data ->
                val plugins = data.plugins.orEmpty()
                val providers = data.providers
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        plugins = plugins,
                        orphanPlugins =
                            data.orphanDashboardPlugins.orEmpty().map { orphan ->
                                PluginInfo(
                                    name = orphan.name ?: "unknown",
                                    description = orphan.description ?: orphan.label,
                                    version = null,
                                    source = null,
                                    runtimeStatus = null,
                                )
                            },
                        memoryProvider = providers?.memoryProvider ?: "",
                        memoryOptions = providers?.memoryOptions.orEmpty(),
                        contextEngine = providers?.contextEngine ?: "compressor",
                        contextOptions = providers?.contextOptions.orEmpty(),
                        errorMessage = null,
                    )
                }
            },
            apiCall = { safeApiRead { ApiClient.hermesApi.getPlugins() } },
            onStart = { _uiState.update { it.copy(isLoading = true, errorMessage = null) } },
            onSuccess = { data ->
                val plugins = data.plugins.orEmpty()
                val providers = data.providers
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        plugins = plugins,
                        orphanPlugins =
                            data.orphanDashboardPlugins.orEmpty().map { orphan ->
                                PluginInfo(
                                    name = orphan.name ?: "unknown",
                                    description = orphan.description ?: orphan.label,
                                    version = null,
                                    source = null,
                                    runtimeStatus = null,
                                )
                            },
                        memoryProvider = providers?.memoryProvider ?: "",
                        memoryOptions = providers?.memoryOptions.orEmpty(),
                        contextEngine = providers?.contextEngine ?: "compressor",
                        contextOptions = providers?.contextOptions.orEmpty(),
                    )
                }
            },
            onError = { errorMsg ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Failed to load plugins: $errorMsg",
                    )
                }
            },
        )
    }

    fun updateInstallUrl(url: String) {
        _uiState.update { it.copy(installUrl = url) }
    }

    fun updateInstallForce(force: Boolean) {
        _uiState.update { it.copy(installForce = force) }
    }

    fun updateInstallEnable(enable: Boolean) {
        _uiState.update { it.copy(installEnable = enable) }
    }

    fun installPluginFromUrl() {
        val url = _uiState.value.installUrl.trim()
        if (url.isEmpty()) {
            _uiState.update { it.copy(toastRes = R.string.plugins_identifier_required) }
            return
        }
        val body =
            AgentPluginInstallBody(
                identifier = url,
                force = _uiState.value.installForce,
                enable = _uiState.value.installEnable,
            )
        inspectAndInstall(
            displayName = url,
            body = body,
            isCatalog = false,
            catalogName = null,
        )
    }

    fun cancelPluginInstall() {
        _uiState.update { it.copy(installConsent = null) }
    }

    fun confirmPluginInstall() {
        val consent = _uiState.value.installConsent ?: return
        if (_uiState.value.installBusy || _uiState.value.catalogInstallingName != null) return
        cancelPluginInstall()
        if (consent.scope != runCatching { AuthManager.currentDataScope() }.getOrNull()) return
        val consentedBody =
            consent.body.copy(
                inspectedSha = consent.sha,
                capabilityConsent =
                    PluginCapabilityConsent(
                        sha = consent.sha,
                        hash = consent.disclosure.hash,
                    ),
            )
        performPluginInstall(
            displayName = consent.displayName,
            body = consentedBody,
            isCatalog = consent.isCatalog,
            catalogName = consent.catalogName,
        )
    }

    private fun inspectAndInstall(
        displayName: String,
        body: AgentPluginInstallBody,
        isCatalog: Boolean,
        catalogName: String?,
    ) {
        val generation = scopeGeneration
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val profile = runCatching { AuthManager.activeProfileId.value }.getOrNull()
        viewModelScope.launch {
            _uiState.update {
                if (isCatalog) {
                    it.copy(catalogInstallingName = catalogName)
                } else {
                    it.copy(installBusy = true)
                }
            }
            val inspect =
                try {
                    withContext(Dispatchers.IO) {
                        pluginManage.inspectPlugin(
                            identifier = body.identifier,
                            catalogName = body.catalogName,
                            ref = body.ref,
                            profile = profile,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            if (generation != scopeGeneration ||
                requestScope != runCatching { AuthManager.currentDataScope() }.getOrNull()
            ) {
                return@launch
            }
            val disclosure = inspect?.capabilities
            val sha = inspect?.sha?.takeIf { it.isNotBlank() }
            if (inspect?.ok == true && sha != null && disclosure != null && disclosure.declared.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        installBusy = false,
                        catalogInstallingName = null,
                        installConsent =
                            PluginInstallConsent(
                                displayName = inspect.agentName?.takeIf { n -> n.isNotBlank() } ?: displayName,
                                body = body,
                                sha = sha,
                                disclosure = disclosure,
                                warnings = inspect.warnings,
                                isCatalog = isCatalog,
                                catalogName = catalogName,
                                scope = requestScope,
                            ),
                    )
                }
                return@launch
            }
            performPluginInstall(
                displayName = displayName,
                body = if (sha != null) body.copy(inspectedSha = sha) else body,
                isCatalog = isCatalog,
                catalogName = catalogName,
            )
        }
    }

    private fun performPluginInstall(
        displayName: String,
        body: AgentPluginInstallBody,
        isCatalog: Boolean,
        catalogName: String?,
    ) {
        val generation = scopeGeneration
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        viewModelScope.launch {
            _uiState.update {
                if (isCatalog) {
                    it.copy(catalogInstallingName = catalogName)
                } else {
                    it.copy(installBusy = true)
                }
            }
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall { ApiClient.hermesApi.installPlugin(body) }
                }
            if (generation != scopeGeneration ||
                requestScope != runCatching { AuthManager.currentDataScope() }.getOrNull()
            ) {
                return@launch
            }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            installUrl = if (isCatalog) it.installUrl else "",
                            installBusy = false,
                            catalogInstallingName = null,
                            toastRes =
                                if (isCatalog) {
                                    R.string.plugins_install_success_named
                                } else {
                                    R.string.plugins_install_success
                                },
                            toastArgs = if (isCatalog) listOf(displayName) else emptyList(),
                        )
                    }
                    loadPlugins(forceRefresh = true)
                    if (isCatalog) {
                        loadCatalog(isRefresh = true)
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            installBusy = false,
                            catalogInstallingName = null,
                            toastRes =
                                if (isCatalog) {
                                    R.string.plugins_catalog_install_error
                                } else {
                                    R.string.plugins_install_failed
                                },
                            toastArgs =
                                if (isCatalog) {
                                    listOf(displayName, result.error.message)
                                } else {
                                    listOf(result.error.message)
                                },
                        )
                    }
                }
            }
        }
    }

    fun updateMemoryProvider(provider: String) {
        _uiState.update { it.copy(memoryProvider = provider) }
    }

    fun updateContextEngine(engine: String) {
        _uiState.update { it.copy(contextEngine = engine) }
    }

    fun savePluginProviders() {
        viewModelScope.launch {
            _uiState.update { it.copy(providerBusy = true) }
            val state = _uiState.value
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall {
                        ApiClient.hermesApi.savePluginProviders(
                            PluginProvidersPutRequest(
                                memoryProvider = if (state.isMemoryBuiltin) "" else state.memoryProvider,
                                contextEngine = state.contextEngine,
                            ),
                        )
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(providerBusy = false, toastRes = R.string.plugins_providers_saved) }
                    loadPlugins(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            providerBusy = false,
                            toastRes = R.string.plugins_providers_save_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun rescanPlugins() {
        viewModelScope.launch {
            _uiState.update { it.copy(rescanBusy = true) }
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall { ApiClient.hermesApi.rescanPlugins() }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(rescanBusy = false, toastRes = R.string.plugins_rescanned) }
                    loadPlugins(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            rescanBusy = false,
                            toastRes = R.string.plugins_rescan_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun togglePlugin(plugin: PluginInfo) {
        val originalEnabled = plugin.enabled
        val targetEnabled = !originalEnabled
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()

        // Optimistically update
        _uiState.update { state ->
            state.copy(
                plugins =
                    state.plugins.map {
                        if (it.name == plugin.name) {
                            it.copy(runtimeStatus = if (targetEnabled) "enabled" else "disabled")
                        } else {
                            it
                        }
                    },
            )
        }

        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    if (targetEnabled) {
                        safeApiCall { ApiClient.hermesApi.enablePlugin(plugin.name) }
                    } else {
                        safeApiCall { ApiClient.hermesApi.disablePlugin(plugin.name) }
                    }
                }
            val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
            if (requestScope != null && currentScope != requestScope) return@launch
            if (result is NetworkResult.Success) {
                val updated = _uiState.value.plugins
                if (requestScope != null) {
                    pluginsCache.put(requestScope.scopedKey("default"), PluginsHubResponse(plugins = updated))
                }
            } else if (result is NetworkResult.Failure) {
                revertPluginToggle(
                    plugin.name,
                    originalEnabled,
                    R.string.plugins_toggle_failed,
                    listOf(result.error.message),
                )
                val reverted = _uiState.value.plugins
                if (requestScope != null) {
                    pluginsCache.put(requestScope.scopedKey("default"), PluginsHubResponse(plugins = reverted))
                }
            }
        }
    }

    fun activatePlugin(plugin: PluginInfo) {
        if (_uiState.value.rowBusy != null) return
        safeLaunchAction(
            onStart = { setRowBusy(plugin.name) },
            apiCall = { safeApiCall { ApiClient.hermesApi.enablePlugin(plugin.name) } },
            onSuccess = {
                _uiState.update { it.copy(toastRes = R.string.plugins_enabled) }
                loadPlugins(forceRefresh = true)
            },
            onError = { error ->
                _uiState.update {
                    it.copy(
                        toastRes = R.string.plugins_enable_failed,
                        toastArgs = listOf(error),
                    )
                }
            },
            onComplete = { clearRowBusy(plugin.name) },
        )
    }

    /** Show confirmation dialog for removing a plugin */
    fun requestRemovePlugin(name: String) {
        if (_uiState.value.plugins.none { it.name == name && it.removable }) return
        _uiState.update { it.copy(removeConfirmPlugin = name) }
    }

    /** Cancel the remove confirmation dialog */
    fun cancelRemovePlugin() {
        _uiState.update { it.copy(removeConfirmPlugin = null) }
    }

    fun confirmRemovePlugin() {
        val name = _uiState.value.removeConfirmPlugin ?: return
        if (_uiState.value.plugins.none { it.name == name && it.removable } || _uiState.value.rowBusy != null) {
            cancelRemovePlugin()
            return
        }
        _uiState.update { it.copy(removeConfirmPlugin = null) }
        val generation = scopeGeneration
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        setRowBusy(name)
        viewModelScope.launch {
            try {
                val result = pluginRemoval.remove(name)
                if (generation != scopeGeneration ||
                    (requestScope != null && AuthManager.currentDataScope() != requestScope)
                ) {
                    return@launch
                }
                if (!result.ok) {
                    val removalError = result.error
                    _uiState.update {
                        it.copy(
                            toastRes =
                                if (removalError != null) {
                                    R.string.plugins_uninstall_failed
                                } else {
                                    R.string.plugins_uninstall_refused
                                },
                            toastArgs = if (removalError != null) listOf(removalError) else emptyList(),
                        )
                    }
                    return@launch
                }
                val refreshed = safeApiRead { ApiClient.hermesApi.getPlugins() }
                if (generation != scopeGeneration ||
                    (requestScope != null && AuthManager.currentDataScope() != requestScope)
                ) {
                    return@launch
                }
                when (refreshed) {
                    is NetworkResult.Success -> {
                        val data = refreshed.data
                        requestScope?.let { pluginsCache.put(it.scopedKey("default"), data) }
                        _uiState.update { state ->
                            val stillListed = data.plugins.any { it.name == name }
                            state.copy(
                                plugins = data.plugins,
                                orphanPlugins =
                                    data.orphanDashboardPlugins.map { orphan ->
                                        PluginInfo(
                                            name = orphan.name ?: "unknown",
                                            description =
                                                orphan.description ?: orphan.label,
                                        )
                                    },
                                memoryProvider = data.providers?.memoryProvider ?: "",
                                memoryOptions = data.providers?.memoryOptions.orEmpty(),
                                contextEngine = data.providers?.contextEngine ?: "compressor",
                                contextOptions = data.providers?.contextOptions.orEmpty(),
                                toastRes =
                                    if (stillListed) {
                                        R.string.plugins_uninstall_still_listed
                                    } else {
                                        R.string.plugins_uninstalled
                                    },
                                toastArgs = if (stillListed) listOf(name) else emptyList(),
                            )
                        }
                    }

                    is NetworkResult.Failure -> {
                        _uiState.update {
                            it.copy(
                                toastRes = R.string.plugins_removal_unverified,
                                toastArgs = listOf(refreshed.error.message),
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == scopeGeneration) {
                    val exceptionMessage = e.message
                    _uiState.update {
                        it.copy(
                            toastRes =
                                if (exceptionMessage != null) {
                                    R.string.plugins_uninstall_failed
                                } else {
                                    R.string.plugins_uninstall_unavailable
                                },
                            toastArgs = if (exceptionMessage != null) listOf(exceptionMessage) else emptyList(),
                        )
                    }
                }
            } finally {
                if (generation == scopeGeneration) clearRowBusy(name)
            }
        }
    }

    fun updatePlugin(name: String) {
        if (_uiState.value.updateConsent != null) return
        performPluginUpdate(name, acceptCapabilities = false)
    }

    /** Read the profile's real auto-update switch; an older backend leaves it unknown (hidden). */
    fun loadAutoUpdate() {
        val generation = scopeGeneration
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val profile = AuthManager.activeProfileId.value
        viewModelScope.launch {
            try {
                val state = pluginManage.autoUpdateState(profile)
                if (generation != scopeGeneration ||
                    requestScope != runCatching { AuthManager.currentDataScope() }.getOrNull()
                ) {
                    return@launch
                }
                _uiState.update { it.copy(autoUpdate = state) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No invented state: the switch stays hidden when the backend cannot answer.
                if (generation == scopeGeneration) {
                    _uiState.update { it.copy(autoUpdate = null) }
                }
            }
        }
    }

    /** Write `plugins.auto_apply` for the profile; the switch only shows what the backend returns. */
    fun setAutoUpdate(enabled: Boolean) {
        if (_uiState.value.autoUpdateBusy) return
        val generation = scopeGeneration
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val profile = AuthManager.activeProfileId.value
        _uiState.update {
            it.copy(
                autoUpdateBusy = true,
                toastMessage = null,
                toastRes = 0,
                toastArgs = emptyList(),
            )
        }
        viewModelScope.launch {
            try {
                val state = pluginManage.setAutoUpdate(enabled, profile)
                if (generation != scopeGeneration ||
                    requestScope != runCatching { AuthManager.currentDataScope() }.getOrNull()
                ) {
                    return@launch
                }
                _uiState.update { it.copy(autoUpdate = state) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == scopeGeneration) {
                    val exceptionMessage = e.message
                    _uiState.update {
                        it.copy(
                            toastRes =
                                if (exceptionMessage != null) {
                                    R.string.plugins_auto_update_save_failed
                                } else {
                                    R.string.plugins_auto_update_save_unavailable
                                },
                            toastArgs = if (exceptionMessage != null) listOf(exceptionMessage) else emptyList(),
                        )
                    }
                }
            } finally {
                if (generation == scopeGeneration) {
                    _uiState.update { it.copy(autoUpdateBusy = false) }
                }
            }
        }
    }

    /** One unattended sweep over every plugin the backend's update plan would move. */
    fun updateAllPlugins() {
        if (_uiState.value.updateAllBusy) return
        val generation = scopeGeneration
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val profile = AuthManager.activeProfileId.value
        _uiState.update {
            it.copy(
                updateAllBusy = true,
                updateAllSummary = null,
                toastMessage = null,
                toastRes = 0,
                toastArgs = emptyList(),
            )
        }
        viewModelScope.launch {
            try {
                val result = pluginManage.updateAll(profile)
                if (generation != scopeGeneration ||
                    requestScope != runCatching { AuthManager.currentDataScope() }.getOrNull()
                ) {
                    return@launch
                }
                if (result.results.isEmpty() && result.skipped.isEmpty()) {
                    _uiState.update { it.copy(toastRes = R.string.plugins_all_up_to_date) }
                    return@launch
                }
                _uiState.update {
                    it.copy(updateAllSummary = PluginUpdateAllSummary(result))
                }
                if (result.results.any { it.status == "updated" }) {
                    loadPlugins(forceRefresh = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == scopeGeneration) {
                    val exceptionMessage = e.message
                    _uiState.update {
                        it.copy(
                            toastRes =
                                if (exceptionMessage != null) {
                                    R.string.plugins_update_all_error
                                } else {
                                    R.string.plugins_update_all_unavailable
                                },
                            toastArgs = if (exceptionMessage != null) listOf(exceptionMessage) else emptyList(),
                        )
                    }
                }
            } finally {
                if (generation == scopeGeneration) {
                    _uiState.update { it.copy(updateAllBusy = false) }
                }
            }
        }
    }

    fun dismissUpdateAllSummary() {
        _uiState.update { it.copy(updateAllSummary = null) }
    }

    /** A `needs_review` row has nothing applied: walk the plugin's own consent/scan flow. */
    fun reviewPluginFromSummary(name: String) {
        _uiState.update { it.copy(updateAllSummary = null) }
        updatePlugin(name)
    }

    fun cancelPluginUpdate() {
        _uiState.update { it.copy(updateConsent = null) }
    }

    fun dismissScanBlocked() {
        _uiState.update { it.copy(scanBlocked = null) }
    }

    fun confirmForceScanUpdate() {
        val blocked = _uiState.value.scanBlocked ?: return
        if (!blocked.result.canForceCautionScan) return
        if (_uiState.value.rowBusy != null) return
        dismissScanBlocked()
        if (blocked.scope != runCatching { AuthManager.currentDataScope() }.getOrNull()) return
        performPluginUpdate(blocked.name, acceptCapabilities = true, force = true)
    }

    fun confirmPluginUpdate() {
        val consent = _uiState.value.updateConsent ?: return
        if (_uiState.value.rowBusy != null) return
        cancelPluginUpdate()
        if (consent.scope != runCatching { AuthManager.currentDataScope() }.getOrNull()) return
        performPluginUpdate(consent.name, acceptCapabilities = true, force = false)
    }

    fun checkUpdates() {
        if (_uiState.value.checkUpdatesBusy) return
        val generation = scopeGeneration
        val profile = AuthManager.activeProfileId.value
        _uiState.update { it.copy(checkUpdatesBusy = true, toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
        viewModelScope.launch {
            try {
                val rows = withContext(Dispatchers.IO) { pluginManage.checkUpdates(profile) }
                if (generation != scopeGeneration) return@launch
                val availableCount = rows.count { it.updateAvailable == true }
                _uiState.update {
                    it.copy(
                        toastRes =
                            if (availableCount > 0) {
                                R.string.plugins_updates_available
                            } else {
                                R.string.plugins_all_installed_up_to_date
                            },
                        toastArgs = if (availableCount > 0) listOf(availableCount) else emptyList(),
                    )
                }
                if (availableCount > 0) loadPlugins(forceRefresh = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == scopeGeneration) {
                    val exceptionMessage = e.message
                    _uiState.update {
                        it.copy(
                            toastRes =
                                if (exceptionMessage != null) {
                                    R.string.plugins_update_check_failed
                                } else {
                                    R.string.plugins_update_check_unavailable
                                },
                            toastArgs = if (exceptionMessage != null) listOf(exceptionMessage) else emptyList(),
                        )
                    }
                }
            } finally {
                if (generation == scopeGeneration) {
                    _uiState.update { it.copy(checkUpdatesBusy = false) }
                }
            }
        }
    }

    fun reconcileDesktopUis() {
        if (_uiState.value.reconcileDesktopBusy) return
        _uiState.update {
            it.copy(reconcileDesktopBusy = true, toastMessage = null, toastRes = 0, toastArgs = emptyList())
        }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { safeApiCall { ApiClient.hermesApi.reconcileDesktopPlugins() } }
            PluginHostRuntime.refreshForCurrentScope(force = true)
            _uiState.update {
                it.copy(
                    reconcileDesktopBusy = false,
                    toastRes =
                        when (res) {
                            is NetworkResult.Success -> R.string.plugins_desktop_ui_synced
                            is NetworkResult.Failure -> R.string.plugins_desktop_ui_sync_failed
                        },
                    toastArgs =
                        when (res) {
                            is NetworkResult.Failure -> listOf(res.error.message)
                            else -> emptyList()
                        },
                )
            }
        }
    }

    /**
     * Handles an incoming `hermes://plugin/install?...` deep link interactively:
     * inspects the target plugin and ALWAYS surfaces an explicit consent confirmation dialog
     * (never auto-installs without user approval).
     */
    fun handleInstallDeepLink(link: PluginInstallDeepLink) {
        val generation = scopeGeneration
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val profile = AuthManager.activeProfileId.value
        val displayLabel = link.catalogName ?: link.repo ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(installBusy = true, toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
            try {
                val resolvedBody =
                    if (link.catalogName != null) {
                        val lookup =
                            withContext(Dispatchers.IO) {
                                runCatching { pluginManage.lookupCatalogEntry(link.catalogName, profile) }.getOrNull()
                            }
                        if (lookup != null &&
                            (lookup.entry == null || lookup.status.equals("not_found", ignoreCase = true))
                        ) {
                            _uiState.update {
                                it.copy(
                                    installBusy = false,
                                    toastRes = R.string.plugins_catalog_not_found,
                                    toastArgs = listOf(link.catalogName),
                                )
                            }
                            return@launch
                        }
                        AgentPluginInstallBody(
                            catalogName = link.catalogName,
                            enable = link.enableAfterInstall,
                            force = link.force,
                        )
                    } else {
                        AgentPluginInstallBody(
                            identifier = link.repo.orEmpty(),
                            enable = link.enableAfterInstall,
                            force = link.force,
                        )
                    }
                val inspect =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            pluginManage.inspectPlugin(
                                identifier = resolvedBody.identifier,
                                catalogName = resolvedBody.catalogName,
                                ref = resolvedBody.ref,
                                profile = profile,
                            )
                        }.getOrNull()
                    }
                if (generation != scopeGeneration ||
                    requestScope != runCatching { AuthManager.currentDataScope() }.getOrNull()
                ) {
                    return@launch
                }
                val disclosure = inspect?.capabilities ?: PluginCapabilityDisclosure()
                val sha = inspect?.sha.orEmpty()
                val warnings =
                    buildList {
                        addAll(inspect?.warnings.orEmpty())
                        if (link.desktopOnly || inspect?.desktop == true) {
                            add("Includes desktop UI bundle (${inspect?.desktopName ?: displayLabel})")
                        }
                    }
                _uiState.update {
                    it.copy(
                        installBusy = false,
                        installConsent =
                            PluginInstallConsent(
                                displayName = inspect?.agentName?.takeIf { n -> n.isNotBlank() } ?: displayLabel,
                                body = resolvedBody,
                                sha = sha,
                                disclosure = disclosure,
                                warnings = warnings,
                                isCatalog = link.catalogName != null,
                                catalogName = link.catalogName,
                                scope = requestScope,
                            ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == scopeGeneration) {
                    val exceptionMessage = e.message
                    _uiState.update {
                        it.copy(
                            installBusy = false,
                            toastRes =
                                if (exceptionMessage != null) {
                                    R.string.plugins_link_inspect_failed
                                } else {
                                    R.string.plugins_link_inspect_unavailable
                                },
                            toastArgs = if (exceptionMessage != null) listOf(exceptionMessage) else emptyList(),
                        )
                    }
                }
            }
        }
    }

    private fun performPluginUpdate(
        name: String,
        acceptCapabilities: Boolean,
        force: Boolean = false,
    ) {
        if (_uiState.value.rowBusy != null) return
        val generation = scopeGeneration
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val api = ApiClient.hermesApi
        setRowBusy(name)
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
        viewModelScope.launch {
            try {
                val result = safeApiCall { api.updatePlugin(name, PluginUpdateRequest(acceptCapabilities, force)) }
                if (generation != scopeGeneration ||
                    requestScope != runCatching { AuthManager.currentDataScope() }.getOrNull()
                ) {
                    return@launch
                }
                when (result) {
                    is NetworkResult.Success -> {
                        val update = result.data
                        // #1282: HTTP success is not update success; consent & scan blocks must be explicit.
                        when {
                            update.consentRequired -> {
                                _uiState.update {
                                    it.copy(updateConsent = PluginUpdateConsent(name, update, requestScope))
                                }
                            }

                            update.scanBlocked ||
                                update.scanVerdict.equals("dangerous", ignoreCase = true) ||
                                update.scanVerdict.equals("caution", ignoreCase = true) -> {
                                _uiState.update {
                                    it.copy(scanBlocked = PluginScanBlocked(name, update, requestScope))
                                }
                            }

                            !update.ok -> {
                                val updateError = update.error
                                _uiState.update {
                                    it.copy(
                                        toastRes =
                                            if (updateError != null) {
                                                R.string.plugins_update_failed
                                            } else {
                                                R.string.plugins_update_refused
                                            },
                                        toastArgs = if (updateError != null) listOf(updateError) else emptyList(),
                                    )
                                }
                            }

                            else -> {
                                val platformsNote =
                                    update.platformsRestarted
                                        ?.takeIf { it.isNotEmpty() }
                                        ?.joinToString()
                                val dashboardNote =
                                    update.activation
                                        ?.dashboardApiFailed
                                        ?.takeIf { it.isNotEmpty() }
                                        ?.joinToString()
                                _uiState.update {
                                    it.copy(
                                        toastRes =
                                            pluginUpdateResultRes(
                                                update.unchanged,
                                                platformsNote,
                                                dashboardNote,
                                            ),
                                        toastArgs =
                                            buildList {
                                                platformsNote?.let { add(it) }
                                                dashboardNote?.let { add(it) }
                                            },
                                    )
                                }
                                loadPlugins(forceRefresh = true)
                                PluginHostRuntime.refreshForCurrentScope(force = true)
                            }
                        }
                    }

                    is NetworkResult.Failure -> {
                        _uiState.update {
                            it.copy(
                                toastRes = R.string.plugins_update_failed,
                                toastArgs = listOf(result.error.message),
                            )
                        }
                    }
                }
            } finally {
                if (generation == scopeGeneration) clearRowBusy(name)
            }
        }
    }

    fun togglePluginVisibility(plugin: PluginInfo) {
        viewModelScope.launch {
            setRowBusy(plugin.name)
            val targetHidden = !plugin.userHidden
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall {
                        ApiClient.hermesApi.setPluginVisibility(
                            plugin.name,
                            mapOf("hidden" to targetHidden),
                        )
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(toastRes = R.string.plugins_visibility_updated) }
                    clearRowBusy(plugin.name)
                    loadPlugins(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.plugins_visibility_update_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                    clearRowBusy(plugin.name)
                }
            }
        }
    }

    private fun revertPluginToggle(
        name: String,
        originalEnabled: Boolean,
        toastRes: Int,
        toastArgs: List<Any>,
    ) {
        _uiState.update { state ->
            state.copy(
                plugins =
                    state.plugins.map {
                        if (it.name == name) {
                            it.copy(runtimeStatus = if (originalEnabled) "enabled" else "disabled")
                        } else {
                            it
                        }
                    },
                toastRes = toastRes,
                toastArgs = toastArgs,
            )
        }
    }

    private fun setRowBusy(name: String) {
        _uiState.update { it.copy(rowBusy = name) }
    }

    private fun clearRowBusy(name: String) {
        _uiState.update { if (it.rowBusy == name) it.copy(rowBusy = null) else it }
    }

    fun setTab(tab: PluginsTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        if (tab == PluginsTab.CATALOG && _uiState.value.catalogEntries.isEmpty()) {
            loadCatalog()
        }
    }

    fun loadCatalog(isRefresh: Boolean = false) {
        safeLaunchLoad(
            apiCall = { safeApiRead { ApiClient.hermesApi.getPluginCatalog() } },
            onStart = {
                _uiState.update {
                    it.copy(
                        isCatalogLoading = true,
                        catalogErrorMessage = if (isRefresh) it.catalogErrorMessage else null,
                    )
                }
            },
            onSuccess = { response ->
                _uiState.update {
                    it.copy(
                        isCatalogLoading = false,
                        catalogEntries = response.entries,
                        catalogErrorMessage = null,
                    )
                }
                refreshDefaultCatalogPluginNames()
            },
            onError = { errorMsg ->
                _uiState.update {
                    it.copy(
                        isCatalogLoading = false,
                        catalogErrorMessage = "Failed to load catalog: $errorMsg",
                    )
                }
            },
        )
    }

    fun setCatalogQuery(query: String) {
        _uiState.update { it.copy(catalogQuery = query) }
    }

    fun setCatalogTierFilter(tier: String?) {
        _uiState.update { it.copy(catalogTierFilter = tier) }
    }

    private fun refreshDefaultCatalogPluginNames() {
        viewModelScope.launch {
            val defaults =
                try {
                    val profile = AuthManager.activeProfileId.value
                    pluginManage
                        .listPlugins(profile)
                        .filter { it.catalogDefault == true }
                        .flatMap { row ->
                            listOfNotNull(
                                row.catalogName
                                    ?.trim()
                                    ?.lowercase()
                                    ?.takeIf(String::isNotEmpty),
                                row.name
                                    .trim()
                                    .lowercase()
                                    .takeIf(String::isNotEmpty),
                            )
                        }.toSet()
                } catch (_: Exception) {
                    return@launch
                }
            _uiState.update { it.copy(defaultCatalogPluginNames = defaults) }
        }
    }

    fun installCatalogPlugin(
        entry: PluginCatalogEntry,
        force: Boolean = false,
    ) {
        val catalogName = entry.name
        inspectAndInstall(
            displayName = entry.displayName,
            body =
                AgentPluginInstallBody(
                    identifier = entry.repo ?: "",
                    catalogName = catalogName,
                    force = force,
                    enable = true,
                ),
            isCatalog = true,
            catalogName = catalogName,
        )
    }

    fun openPluginDetail(plugin: PluginInfo) {
        _uiState.update {
            it.copy(
                activeDetailPlugin = plugin,
                isPluginDetailLoading = true,
                pluginDetailRow = null,
                pluginDetailEdits = emptyMap(),
            )
        }
        viewModelScope.launch {
            try {
                val profile = AuthManager.activeProfileId.value
                val rows = pluginManage.listPlugins(profile)
                val matchingRow = rows.firstOrNull { it.key == plugin.name || it.name == plugin.name }
                val initialEdits = mutableMapOf<String, String>()
                matchingRow?.settingsSchema?.forEach { field ->
                    if (field.type != PluginSettingFieldType.SECRET) {
                        val strVal =
                            when (val v = field.value ?: field.default) {
                                null -> ""
                                is JsonPrimitive -> v.content
                                else -> v.toString()
                            }
                        initialEdits[field.key] = strVal
                    }
                }
                _uiState.update {
                    it.copy(
                        isPluginDetailLoading = false,
                        pluginDetailRow = matchingRow,
                        pluginDetailEdits = initialEdits,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isPluginDetailLoading = false,
                        pluginDetailRow = null,
                    )
                }
            }
        }
    }

    fun closePluginDetail() {
        _uiState.update {
            it.copy(
                activeDetailPlugin = null,
                pluginDetailRow = null,
                pluginDetailEdits = emptyMap(),
                isPluginDetailSaving = false,
            )
        }
    }

    fun setPluginDetailEdit(
        key: String,
        value: String,
    ) {
        _uiState.update {
            it.copy(pluginDetailEdits = it.pluginDetailEdits + (key to value))
        }
    }

    fun savePluginSettings() {
        val plugin = _uiState.value.pluginDetailRow ?: return
        val schema = plugin.settingsSchema ?: return
        val canonicalKey = plugin.key ?: plugin.name
        val currentEdits = _uiState.value.pluginDetailEdits

        _uiState.update { it.copy(isPluginDetailSaving = true) }
        viewModelScope.launch {
            try {
                val profile = AuthManager.activeProfileId.value
                val valuesToSave = mutableMapOf<String, JsonElement>()

                for (field in schema) {
                    val raw = currentEdits[field.key] ?: ""
                    when (field.type) {
                        PluginSettingFieldType.SECRET -> {
                            val envVar = field.env
                            if (raw.isNotBlank() && !envVar.isNullOrBlank()) {
                                val envResult =
                                    safeApiCall {
                                        ApiClient.hermesApi.updateEnvVar(EnvVarUpdate(key = envVar, value = raw))
                                    }
                                if (envResult is NetworkResult.Failure) {
                                    throw IllegalStateException(
                                        "Failed to update secret $envVar: ${envResult.error.message}",
                                    )
                                }
                            }
                        }

                        PluginSettingFieldType.STRING -> {
                            valuesToSave[field.key] = JsonPrimitive(raw)
                        }

                        PluginSettingFieldType.NUMBER -> {
                            val num =
                                raw.trim().toLongOrNull()
                                    ?: raw.trim().toDoubleOrNull()
                            if (num != null) {
                                valuesToSave[field.key] =
                                    if (num is Long) JsonPrimitive(num) else JsonPrimitive(num as Double)
                            } else if (raw.trim().isNotEmpty()) {
                                throw IllegalArgumentException("${field.label}: expected a number")
                            }
                        }

                        PluginSettingFieldType.BOOLEAN -> {
                            valuesToSave[field.key] = JsonPrimitive(raw.trim().equals("true", ignoreCase = true))
                        }

                        PluginSettingFieldType.ENUM -> {
                            if (!field.choices.isNullOrEmpty() && raw.trim() !in field.choices) {
                                throw IllegalArgumentException(
                                    "${field.label}: must be one of ${field.choices.joinToString()}",
                                )
                            }
                            valuesToSave[field.key] = JsonPrimitive(raw.trim())
                        }

                        PluginSettingFieldType.JSON -> {
                            val parsed =
                                if (raw.trim().isEmpty()) {
                                    JsonPrimitive("")
                                } else {
                                    Json.parseToJsonElement(raw.trim())
                                }
                            valuesToSave[field.key] = parsed
                        }
                    }
                }

                if (valuesToSave.isNotEmpty()) {
                    val result = pluginManage.saveSettings(canonicalKey, valuesToSave, profile)
                    if (!result.ok) {
                        throw IllegalStateException(result.error ?: "Failed to save settings")
                    }
                    if (result.plugin != null) {
                        val refreshed = result.plugin
                        val newEdits = mutableMapOf<String, String>()
                        refreshed.settingsSchema?.forEach { f ->
                            if (f.type != PluginSettingFieldType.SECRET) {
                                val strVal =
                                    when (val v = f.value ?: f.default) {
                                        null -> ""
                                        is JsonPrimitive -> v.content
                                        else -> v.toString()
                                    }
                                newEdits[f.key] = strVal
                            }
                        }
                        _uiState.update {
                            it.copy(
                                isPluginDetailSaving = false,
                                pluginDetailRow = refreshed,
                                pluginDetailEdits = newEdits,
                                toastRes = R.string.plugins_settings_saved,
                            )
                        }
                        return@launch
                    }
                }

                // If only secrets were saved or result plugin is null
                _uiState.update {
                    it.copy(
                        isPluginDetailSaving = false,
                        pluginDetailEdits =
                            it.pluginDetailEdits.filterKeys { k ->
                                schema.none { f -> f.key == k && f.type == PluginSettingFieldType.SECRET }
                            },
                        toastRes = R.string.plugins_settings_saved,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPluginDetailSaving = false,
                        toastRes = R.string.plugins_settings_save_failed,
                        toastArgs = listOf(e.message.orEmpty()),
                    )
                }
            }
        }
    }

    private fun pluginUpdateResultRes(
        unchanged: Boolean,
        platformsNote: String?,
        dashboardNote: String?,
    ): Int =
        when {
            platformsNote != null && dashboardNote != null -> {
                if (unchanged) R.string.plugins_update_unchanged_both else R.string.plugins_update_success_both
            }

            platformsNote != null -> {
                if (unchanged) {
                    R.string.plugins_update_unchanged_platforms
                } else {
                    R.string.plugins_update_success_platforms
                }
            }

            dashboardNote != null -> {
                if (unchanged) {
                    R.string.plugins_update_unchanged_dashboard
                } else {
                    R.string.plugins_update_success_dashboard
                }
            }

            unchanged -> {
                R.string.plugins_update_unchanged
            }

            else -> {
                R.string.plugins_update_success
            }
        }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }
}
