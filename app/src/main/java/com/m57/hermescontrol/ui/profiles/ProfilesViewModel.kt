package com.m57.hermescontrol.ui.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.SwrCache
import com.m57.hermescontrol.data.model.AgentCatalogEntry
import com.m57.hermescontrol.data.model.CatalogModelKey
import com.m57.hermescontrol.data.model.CatalogSetupResponse
import com.m57.hermescontrol.data.model.CreateProfileRequest
import com.m57.hermescontrol.data.model.HubSkill
import com.m57.hermescontrol.data.model.InstalledCatalogAgent
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.data.model.UpdateProfileModelRequest
import com.m57.hermescontrol.data.model.UpdateProfileSoulRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.session.fetchActiveProfile
import com.m57.hermescontrol.ui.common.ToastHost
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ProfilesTab {
    PROFILES,
    MARKETPLACE,
}

data class ProfilesUiState(
    val selectedTab: ProfilesTab = ProfilesTab.PROFILES,
    val isLoading: Boolean = false,
    val profiles: List<ProfileInfo> = emptyList(),
    val activeProfileName: String? = null,
    val sharedGatewayProfiles: List<String> = emptyList(),
    val selectedSoulContent: String? = null,
    val isLoadingSoul: Boolean = false,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    val showHidden: Boolean = false,
    val hiddenProfiles: Set<String> = emptySet(),
    // Rename / delete / auto-describe / setup-command states
    val isAutoDescribing: Boolean = false,
    val setupCommand: String? = null,
    val isLoadingSetupCommand: Boolean = false,
    // Model picker (issue #781 — Set Model uses the shared ModelPickerDialog)
    val modelPickerPinned: List<PinnedModel> = emptyList(),
    // Profile Builder states
    val modelProviders: List<ModelProvider> = emptyList(),
    val isLoadingBuilderData: Boolean = false,
    val availableSkills: List<Skill> = emptyList(),
    val hubSearchResults: List<HubSkill> = emptyList(),
    val isSearchingHub: Boolean = false,
    // Agents Marketplace (/api/profiles/catalog, #1417)
    val isCatalogLoading: Boolean = false,
    val catalogLoaded: Boolean = false,
    val catalogUnsupported: Boolean = false,
    val catalogErrorMessage: String? = null,
    val catalogEntries: List<AgentCatalogEntry> = emptyList(),
    val installedCatalogAgents: List<InstalledCatalogAgent> = emptyList(),
    val catalogModelKey: CatalogModelKey? = null,
    val catalogQuery: String = "",
    val catalogTierFilter: String? = null,
    val isInstallingCatalogAgent: Boolean = false,
    val catalogSetup: CatalogSetupResponse? = null,
    val isLoadingCatalogSetup: Boolean = false,
    val catalogSetupError: String? = null,
    val busyCatalogPluginName: String? = null,
    val isUpdatingCatalogAgent: Boolean = false,
) {
    val hasHiddenProfiles: Boolean
        get() = profiles.any { it.name in hiddenProfiles || it.botMeta()?.hidden == true }

    val displayProfiles: List<ProfileInfo>
        get() =
            profiles.filter { profile ->
                if (showHidden) {
                    true
                } else {
                    !(profile.name in hiddenProfiles || profile.botMeta()?.hidden == true)
                }
            }

    val installedByCatalogId: Map<String, List<InstalledCatalogAgent>>
        get() = installedCatalogAgents.groupBy { it.id }

    val recalledCatalogAgents: List<InstalledCatalogAgent>
        get() = installedCatalogAgents.filter { !it.recalled.isNullOrBlank() }

    val filteredCatalogEntries: List<AgentCatalogEntry>
        get() = filterAgentCatalogEntries(catalogEntries, catalogQuery, catalogTierFilter)
}

internal fun filterAgentCatalogEntries(
    entries: List<AgentCatalogEntry>,
    query: String,
    tierFilter: String?,
): List<AgentCatalogEntry> {
    val needle = query.trim()
    return entries
        .filter { entry ->
            val matchesTier =
                tierFilter == null || entry.tier.equals(tierFilter, ignoreCase = true)
            val matchesQuery =
                needle.isEmpty() ||
                    entry.effectiveTitle.contains(needle, ignoreCase = true) ||
                    entry.name.contains(needle, ignoreCase = true) ||
                    entry.description.contains(needle, ignoreCase = true) ||
                    entry.category.contains(needle, ignoreCase = true) ||
                    entry.maintainer.contains(needle, ignoreCase = true) ||
                    entry.tags.any { it.contains(needle, ignoreCase = true) }
            matchesTier && matchesQuery
        }.sortedWith(
            compareBy<AgentCatalogEntry> { it.featured ?: Int.MAX_VALUE }
                .thenBy { it.effectiveTitle.lowercase() },
        )
}

private fun normalizeSharedGatewayProfiles(names: List<String>?): List<String> =
    names
        .orEmpty()
        .asSequence()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinct()
        .toList()

class ProfilesViewModel(
    internal val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(ProfilesUiState())

    // Mutable state handle for the lifecycle extensions in ProfilesLifecycle.kt.
    internal val lifecycleState: MutableStateFlow<ProfilesUiState> = _uiState

    val uiState: StateFlow<ProfilesUiState> = _uiState.asStateFlow()

    init {
        _uiState.update { it.copy(hiddenProfiles = AuthManager.getHiddenProfiles().toSet()) }
    }

    fun toggleShowHidden() {
        _uiState.update { it.copy(showHidden = !it.showHidden) }
    }

    fun hideProfile(name: String) {
        AuthManager.hideProfile(name)
        _uiState.update {
            it.copy(
                hiddenProfiles = AuthManager.getHiddenProfiles().toSet(),
                toastRes = R.string.profiles_toast_hidden,
                toastArgs = listOf(name),
            )
        }
    }

    fun unhideProfile(name: String) {
        AuthManager.unhideProfile(name)
        _uiState.update {
            it.copy(
                hiddenProfiles = AuthManager.getHiddenProfiles().toSet(),
                toastRes = R.string.profiles_toast_unhidden,
                toastArgs = listOf(name),
            )
        }
    }

    private val profilesCache = SwrCache<String, ProfilesResponse>()
    internal val catalog =
        ProfilesCatalogDelegate(viewModelScope, ioDispatcher, _uiState) { loadProfiles(forceRefresh = true) }

    /**
     * Reset state owned by the previous server/profile context (PR #1192 cache scoping).
     * Profiles, their soul content, setup commands, and builder data all belong to the
     * server that served them and must not be shown for a new context.
     */
    fun clearScopeOwnedState() {
        catalog.clearScopeOwnedState()
        _uiState.update {
            it.copy(
                isLoading = false,
                profiles = emptyList(),
                activeProfileName = null,
                sharedGatewayProfiles = emptyList(),
                selectedSoulContent = null,
                isLoadingSoul = false,
                errorMessage = null,
                isAutoDescribing = false,
                setupCommand = null,
                isLoadingSetupCommand = false,
                modelPickerPinned = emptyList(),
                modelProviders = emptyList(),
                isLoadingBuilderData = false,
                availableSkills = emptyList(),
                hubSearchResults = emptyList(),
                isSearchingHub = false,
            )
        }
    }

    fun loadProfiles(forceRefresh: Boolean = false) {
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val scopedKey = requestScope?.inMemoryKey("default")
        if (forceRefresh && scopedKey != null) profilesCache.remove(scopedKey)
        val cached = if (!forceRefresh && scopedKey != null) profilesCache.get(scopedKey) else null
        if (cached != null) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    profiles = cached.profiles.orEmpty(),
                    hiddenProfiles = AuthManager.getHiddenProfiles().toSet(),
                    errorMessage = null,
                )
            }
        } else {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        }
        viewModelScope.launch {
            try {
                coroutineScope {
                    val profilesDeferred = async(ioDispatcher) { safeApiRead { ApiClient.hermesApi.getProfiles() } }
                    val activeDeferred =
                        async(ioDispatcher) { fetchActiveProfile() }
                    val statusDeferred = async(ioDispatcher) { safeApiRead { ApiClient.hermesApi.getStatus() } }

                    val profilesResult = profilesDeferred.await()
                    val activeResult = activeDeferred.await()

                    val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
                    if (currentScope != requestScope) return@coroutineScope

                    if (profilesResult is NetworkResult.Success && activeResult is NetworkResult.Success) {
                        if (scopedKey != null) profilesCache.put(scopedKey, profilesResult.data)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                profiles = profilesResult.data.profiles.orEmpty(),
                                activeProfileName = activeResult.data.active,
                                sharedGatewayProfiles = emptyList(),
                                hiddenProfiles = AuthManager.getHiddenProfiles().toSet(),
                                errorMessage = null,
                            )
                        }

                        val statusResult = statusDeferred.await()
                        if (statusResult is NetworkResult.Success) {
                            _uiState.update {
                                it.copy(
                                    sharedGatewayProfiles =
                                        normalizeSharedGatewayProfiles(statusResult.data.gatewaySharedWith),
                                )
                            }
                        }
                    } else if (cached == null || forceRefresh) {
                        val profilesError = (profilesResult as? NetworkResult.Failure)?.error?.message ?: "Success"
                        val activeError = (activeResult as? NetworkResult.Failure)?.error?.message ?: "Success"
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage =
                                    "Failed to load profiles/active: " +
                                        "Profiles: $profilesError, Active: $activeError",
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
                if (currentScope == requestScope && (cached == null || forceRefresh)) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = "Failed to load profiles: ${e.message}")
                    }
                }
            }
        }
    }

    fun selectActiveProfile(name: String) {
        val originalActive = _uiState.value.activeProfileName
        // Optimistically update active profile name
        _uiState.update { it.copy(activeProfileName = name) }

        viewModelScope.launch {
            // The coordinator performs the whole re-home atomically: server
            // flip → local selection persist → switch broadcast → socket
            // re-dial (desktop's requestFreshSession + socket swap).
            when (val result = ProfileSwitchCoordinator.switchProfile(name)) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.profiles_toast_switched,
                            toastArgs = listOf(name),
                        )
                    }
                    loadProfiles(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            activeProfileName = originalActive,
                            toastRes = R.string.profiles_toast_switch_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun loadSoul(profileName: String) {
        _uiState.update { it.copy(isLoadingSoul = true, selectedSoulContent = null) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getProfileSoul(profileName) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoadingSoul = false,
                            selectedSoulContent = result.data.content,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoadingSoul = false,
                            toastRes = R.string.profiles_toast_soul_load_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun saveSoul(
        profileName: String,
        content: String,
    ) {
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall {
                        ApiClient.hermesApi.updateProfileSoul(
                            profileName,
                            UpdateProfileSoulRequest(content),
                        )
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            selectedSoulContent = null,
                            toastRes = R.string.profiles_toast_soul_saved,
                        )
                    }
                    loadProfiles(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.profiles_toast_soul_save_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun updateModel(
        profileName: String,
        provider: String,
        model: String,
    ) {
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall {
                        ApiClient.hermesApi.updateProfileModel(
                            profileName,
                            UpdateProfileModelRequest(provider, model),
                        )
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(toastRes = R.string.profiles_toast_model_updated) }
                    loadProfiles(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.profiles_toast_model_update_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }

    fun closeSoulDialog() {
        _uiState.update { it.copy(selectedSoulContent = null) }
    }

    fun fetchSetupCommand(name: String) {
        _uiState.update { it.copy(isLoadingSetupCommand = true, setupCommand = null) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getProfileSetupCommand(name) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoadingSetupCommand = false,
                            setupCommand = result.data.command,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoadingSetupCommand = false,
                            toastRes = R.string.profiles_toast_setup_command_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun loadModelOptions() {
        _uiState.update { it.copy(isLoadingBuilderData = true, errorMessage = null) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getModelOptions() }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoadingBuilderData = false,
                            modelProviders = result.data.providers,
                            modelPickerPinned = AuthManager.getPinnedModels(),
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    // Toast, not errorMessage — a picker-load failure must NOT
                    // blank the profiles list with the ErrorState branch.
                    _uiState.update {
                        it.copy(
                            isLoadingBuilderData = false,
                            toastRes = R.string.profiles_toast_models_load_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun togglePinModel(
        providerSlug: String,
        modelName: String,
    ) {
        val target = PinnedModel(providerSlug, modelName)
        val current = AuthManager.getPinnedModels().toMutableList()
        if (target in current) {
            current.remove(target)
        } else {
            current.add(target)
        }
        AuthManager.savePinnedModels(current)
        _uiState.update { it.copy(modelPickerPinned = current) }
    }

    fun loadBuilderData() {
        _uiState.update { it.copy(isLoadingBuilderData = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                coroutineScope {
                    val modelsDeferred = async(ioDispatcher) { safeApiRead { ApiClient.hermesApi.getModelOptions() } }
                    val skillsDeferred = async(ioDispatcher) { safeApiRead { ApiClient.hermesApi.getSkills() } }

                    val modelsResult = modelsDeferred.await()
                    val skillsResult = skillsDeferred.await()

                    if (modelsResult is NetworkResult.Success && skillsResult is NetworkResult.Success) {
                        _uiState.update {
                            it.copy(
                                isLoadingBuilderData = false,
                                modelProviders = modelsResult.data.providers,
                                availableSkills = skillsResult.data,
                            )
                        }
                    } else {
                        val modelsError = (modelsResult as? NetworkResult.Failure)?.error?.message ?: "Success"
                        val skillsError = (skillsResult as? NetworkResult.Failure)?.error?.message ?: "Success"
                        _uiState.update {
                            it.copy(
                                isLoadingBuilderData = false,
                                errorMessage =
                                    "Failed to load builder data: " +
                                        "Models: $modelsError, Skills: $skillsError",
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingBuilderData = false,
                        errorMessage = "Failed to load builder data: ${e.message}",
                    )
                }
            }
        }
    }

    fun searchHub(query: String) {
        if (query.isBlank()) return
        _uiState.update { it.copy(isSearchingHub = true) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.searchSkillsHub(query) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSearchingHub = false,
                            hubSearchResults = result.data.results.orEmpty(),
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSearchingHub = false,
                            toastRes = R.string.profiles_toast_skills_search_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun createProfile(
        request: CreateProfileRequest,
        onSuccess: () -> Unit,
    ) {
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.createProfile(request) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.profiles_toast_created,
                            toastArgs = listOf(request.name),
                        )
                    }
                    loadProfiles(forceRefresh = true)
                    onSuccess()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            toastRes = R.string.profiles_toast_create_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }
}
