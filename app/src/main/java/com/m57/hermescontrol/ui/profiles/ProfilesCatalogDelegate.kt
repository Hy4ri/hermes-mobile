package com.m57.hermescontrol.ui.profiles

import com.m57.hermescontrol.data.model.AgentCatalogEntry
import com.m57.hermescontrol.data.model.CatalogPluginReport
import com.m57.hermescontrol.data.model.ProfileCatalogInstallRequest
import com.m57.hermescontrol.data.model.ProfileCatalogSetupRequest
import com.m57.hermescontrol.data.model.ProfileCatalogUpdateRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns Agents Marketplace (`/api/profiles/catalog*`) state transitions and scope-fenced requests
 * for [ProfilesViewModel] (#1417).
 */
internal class ProfilesCatalogDelegate(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val uiState: MutableStateFlow<ProfilesUiState>,
    private val onReloadProfiles: () -> Unit,
) {
    private var scopeGeneration = 0L
    private var loadJob: Job? = null
    private var setupJob: Job? = null

    fun clearScopeOwnedState() {
        scopeGeneration += 1L
        loadJob?.cancel()
        loadJob = null
        setupJob?.cancel()
        setupJob = null
        uiState.update {
            it.copy(
                isCatalogLoading = false,
                catalogLoaded = false,
                catalogUnsupported = false,
                catalogErrorMessage = null,
                catalogEntries = emptyList(),
                installedCatalogAgents = emptyList(),
                catalogModelKey = null,
                isInstallingCatalogAgent = false,
                catalogSetup = null,
                isLoadingCatalogSetup = false,
                catalogSetupError = null,
                busyCatalogPluginName = null,
                isUpdatingCatalogAgent = false,
            )
        }
    }

    fun setTab(tab: ProfilesTab) {
        uiState.update { it.copy(selectedTab = tab) }
        val state = uiState.value
        if (tab == ProfilesTab.MARKETPLACE && !state.catalogLoaded && !state.isCatalogLoading) {
            loadCatalog()
        }
    }

    fun setQuery(query: String) {
        uiState.update { it.copy(catalogQuery = query) }
    }

    fun setTierFilter(tier: String?) {
        uiState.update { it.copy(catalogTierFilter = tier) }
    }

    fun loadCatalog(forceRefresh: Boolean = false) {
        if (!forceRefresh && uiState.value.isCatalogLoading) return
        val expectedGen = scopeGeneration
        loadJob?.cancel()
        uiState.update {
            it.copy(
                isCatalogLoading = true,
                catalogErrorMessage = null,
                catalogUnsupported = false,
            )
        }
        loadJob =
            scope.launch {
                val result =
                    withContext(ioDispatcher) {
                        safeApiRead { ApiClient.hermesApi.getProfileCatalog() }
                    }
                if (expectedGen != scopeGeneration) return@launch
                when (result) {
                    is NetworkResult.Success -> {
                        uiState.update {
                            it.copy(
                                isCatalogLoading = false,
                                catalogLoaded = true,
                                catalogUnsupported = false,
                                catalogErrorMessage = null,
                                catalogEntries = result.data.entries,
                                installedCatalogAgents = result.data.installed,
                                catalogModelKey = result.data.modelKey,
                            )
                        }
                    }

                    is NetworkResult.Failure -> {
                        val isUnsupported =
                            result.error is NetworkError.Http &&
                                result.error.code in setOf(404, 405)
                        uiState.update {
                            it.copy(
                                isCatalogLoading = false,
                                catalogLoaded = isUnsupported || it.catalogLoaded,
                                catalogUnsupported = isUnsupported,
                                catalogErrorMessage = if (isUnsupported) null else result.error.message,
                            )
                        }
                    }
                }
            }
    }

    fun installAgent(
        entry: AgentCatalogEntry,
        profileName: String,
        displayName: String? = null,
        copyModelKey: Boolean = false,
        onSuccess: (installedName: String) -> Unit = {},
    ) {
        val trimmedName = profileName.trim()
        if (trimmedName.isEmpty() || trimmedName.equals("default", ignoreCase = true)) {
            uiState.update { it.copy(toastMessage = "Choose a profile name other than default") }
            return
        }
        val expectedGen = scopeGeneration
        val request =
            ProfileCatalogInstallRequest(
                id = entry.name,
                name = trimmedName,
                displayName = displayName?.trim()?.takeIf { it.isNotEmpty() },
                expectedVersion = entry.version?.takeIf { it.isNotBlank() },
                expectedSha = entry.sha?.takeIf { it.matches(SHA_40_REGEX) },
                useModelKey = if (copyModelKey) true else null,
            )
        uiState.update { it.copy(isInstallingCatalogAgent = true) }
        scope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.installCatalogProfile(request) }
                }
            if (expectedGen != scopeGeneration) return@launch
            when (result) {
                is NetworkResult.Success -> {
                    val installedName = result.data.name.ifBlank { trimmedName }
                    val warningSuffix =
                        if (result.data.warnings.isNotEmpty()) {
                            " (${result.data.warnings.size} warning(s))"
                        } else {
                            ""
                        }
                    uiState.update {
                        it.copy(
                            isInstallingCatalogAgent = false,
                            toastMessage = "Installed '$installedName'$warningSuffix",
                        )
                    }
                    onReloadProfiles()
                    loadCatalog(forceRefresh = true)
                    onSuccess(installedName)
                }

                is NetworkResult.Failure -> {
                    uiState.update {
                        it.copy(
                            isInstallingCatalogAgent = false,
                            toastMessage = "Failed to install agent: ${result.error.message}",
                        )
                    }
                }
            }
        }
    }

    fun loadSetup(
        id: String,
        installedName: String? = null,
    ) {
        val expectedGen = scopeGeneration
        setupJob?.cancel()
        uiState.update {
            it.copy(
                isLoadingCatalogSetup = true,
                catalogSetupError = null,
                catalogSetup =
                    if (it.catalogSetup?.id == id && it.catalogSetup.name == installedName) {
                        it.catalogSetup
                    } else {
                        null
                    },
            )
        }
        setupJob =
            scope.launch {
                val result =
                    withContext(ioDispatcher) {
                        safeApiRead { ApiClient.hermesApi.getProfileCatalogSetup(id = id, name = installedName) }
                    }
                if (expectedGen != scopeGeneration) return@launch
                when (result) {
                    is NetworkResult.Success -> {
                        uiState.update {
                            it.copy(
                                isLoadingCatalogSetup = false,
                                catalogSetup = result.data,
                                catalogSetupError = null,
                            )
                        }
                    }

                    is NetworkResult.Failure -> {
                        uiState.update {
                            it.copy(
                                isLoadingCatalogSetup = false,
                                catalogSetupError = result.error.message,
                            )
                        }
                    }
                }
            }
    }

    fun clearSetup() {
        setupJob?.cancel()
        setupJob = null
        uiState.update {
            it.copy(
                catalogSetup = null,
                isLoadingCatalogSetup = false,
                catalogSetupError = null,
                busyCatalogPluginName = null,
            )
        }
    }

    fun approvePlugin(
        id: String,
        profileName: String,
        plugin: CatalogPluginReport,
        expectedToken: String? = null,
    ) {
        val installedRef =
            plugin.installedRef?.takeIf { it.matches(SHA_40_REGEX) }
                ?: plugin.ref.takeIf { it.matches(SHA_40_REGEX) }
        if (installedRef == null || !plugin.ref.matches(SHA_40_REGEX)) {
            uiState.update { it.copy(toastMessage = "Plugin revision metadata is incomplete; retry setup.") }
            return
        }
        runPluginAction(
            ProfileCatalogSetupRequest(
                id = id,
                name = profileName,
                plugin = plugin.name,
                ref = plugin.ref,
                phase = "approve",
                expectedToken = expectedToken?.takeIf { it.isNotBlank() },
                capabilities = plugin.pendingCapabilities,
                installedRef = installedRef,
            ),
        )
    }

    fun checkPlugin(
        id: String,
        profileName: String,
        plugin: CatalogPluginReport,
        phase: String,
        outcome: String? = null,
        expectedToken: String? = null,
    ) {
        if (!plugin.ref.matches(SHA_40_REGEX)) {
            uiState.update { it.copy(toastMessage = "Plugin revision metadata is incomplete; retry setup.") }
            return
        }
        runPluginAction(
            ProfileCatalogSetupRequest(
                id = id,
                name = profileName,
                plugin = plugin.name,
                ref = plugin.ref,
                phase = phase,
                outcome = if (phase == "verify") outcome ?: "done" else null,
                expectedToken = expectedToken?.takeIf { it.isNotBlank() },
            ),
        )
    }

    private fun runPluginAction(request: ProfileCatalogSetupRequest) {
        val expectedGen = scopeGeneration
        uiState.update { it.copy(busyCatalogPluginName = request.plugin) }
        scope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.checkProfileCatalogSetup(request) }
                }
            if (expectedGen != scopeGeneration) return@launch
            when (result) {
                is NetworkResult.Success -> {
                    val updated = result.data.plugin
                    uiState.update { state ->
                        val setup = state.catalogSetup
                        val nextSetup =
                            if (setup != null && setup.id == request.id && setup.name == request.name) {
                                setup.copy(
                                    plugins = setup.plugins.map { if (it.name == updated.name) updated else it },
                                    update =
                                        setup.update?.let { upd ->
                                            upd.copy(
                                                plugins =
                                                    upd.plugins.map { if (it.name == updated.name) updated else it },
                                            )
                                        },
                                )
                            } else {
                                setup
                            }
                        state.copy(
                            busyCatalogPluginName = null,
                            catalogSetup = nextSetup,
                            toastMessage = "Updated plugin '${updated.effectiveTitle}'",
                        )
                    }
                    loadSetup(request.id, request.name)
                }

                is NetworkResult.Failure -> {
                    uiState.update {
                        it.copy(
                            busyCatalogPluginName = null,
                            toastMessage = "Plugin setup failed: ${result.error.message}",
                        )
                    }
                }
            }
        }
    }

    fun applyUpdate(
        id: String,
        profileName: String,
        expectedToken: String,
        keepRunning: List<String> = emptyList(),
        acceptSource: Boolean = false,
    ) {
        val expectedGen = scopeGeneration
        val request =
            ProfileCatalogUpdateRequest(
                id = id,
                name = profileName,
                expectedToken = expectedToken,
                keepRunning = keepRunning.takeIf { it.isNotEmpty() },
                acceptSource = if (acceptSource) true else null,
            )
        uiState.update { it.copy(isUpdatingCatalogAgent = true) }
        scope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.updateCatalogProfile(request) }
                }
            if (expectedGen != scopeGeneration) return@launch
            when (result) {
                is NetworkResult.Success -> {
                    val version = result.data.version
                    val warningSuffix =
                        if (result.data.warnings.isNotEmpty()) {
                            " (${result.data.warnings.size} warning(s))"
                        } else {
                            ""
                        }
                    uiState.update {
                        it.copy(
                            isUpdatingCatalogAgent = false,
                            toastMessage = "Updated '$profileName' to v$version$warningSuffix",
                        )
                    }
                    loadSetup(id, profileName)
                    loadCatalog(forceRefresh = true)
                    onReloadProfiles()
                }

                is NetworkResult.Failure -> {
                    uiState.update {
                        it.copy(
                            isUpdatingCatalogAgent = false,
                            toastMessage = "Update failed: ${result.error.message}",
                        )
                    }
                }
            }
        }
    }

    private companion object {
        val SHA_40_REGEX = Regex("^[0-9a-f]{40}$")
    }
}
