package com.m57.hermescontrol.ui.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.AuxiliaryTaskAssignment
import com.m57.hermescontrol.data.model.ConfigUpdateRequest
import com.m57.hermescontrol.data.model.FallbackProvidersConfig
import com.m57.hermescontrol.data.model.MoaConfigResponse
import com.m57.hermescontrol.data.model.ModelAssignmentRequest
import com.m57.hermescontrol.data.model.ModelInfoResponse
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ReasoningEffortUpdate
import com.m57.hermescontrol.data.model.UpdateProfileModelRequest
import com.m57.hermescontrol.data.model.parseFallbackProvidersConfig
import com.m57.hermescontrol.data.model.withModelInfoCapabilities
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.session.fetchActiveProfile
import com.m57.hermescontrol.data.ws.ModelCatalogStore
import com.m57.hermescontrol.data.ws.ModelOptionsRepository
import com.m57.hermescontrol.ui.common.ToastHost
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ModelUiState(
    val isLoading: Boolean = false,
    val catalogLoading: Boolean = false,
    val providers: List<ModelProvider> = emptyList(),
    val modelInfo: ModelInfoResponse? = null,
    val activeProfile: ProfileInfo? = null,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    val pinnedModels: List<PinnedModel> = emptyList(),
    // Main model
    val mainModelProvider: String = "",
    val mainModelModel: String = "",
    // Fallback providers config
    val fallbackConfigLoaded: Boolean = false,
    val fallbackConfig: FallbackProvidersConfig = FallbackProvidersConfig(),
    // Auxiliary tasks
    val auxLoaded: Boolean = false,
    val auxTasks: List<AuxiliaryTaskAssignment> = emptyList(),
    // MOA config
    val moaConfig: MoaConfigResponse? = null,
    // Dialog state
    val showFallbackDialog: Boolean = false,
    val showAuxDialog: Boolean = false,
    val showMoaDialog: Boolean = false,
    val showMainModelPicker: Boolean = false,
    val editingAuxTaskKey: String? = null,
    // Model picker busy (for expensive model confirmation)
    val modelPickerBusy: Boolean = false,
    val modelPickerConfirmMessage: String? = null,
    // Pending resolve
    val pendingModelPickerResolve: ((Boolean) -> Unit)? = null,
    // Include providers without configured credentials in the catalog (model.options).
    val showUnconfiguredProviders: Boolean = false,
)

class ModelViewModel(
    private val catalogStore: ModelCatalogStore = ModelCatalogStore.shared,
    private val getCurrentScope: () -> DataScope? = { AuthManager.currentDataScope() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val getModelInfoCall: suspend (String?) -> NetworkResult<ModelInfoResponse> = { profile ->
        safeApiRead { ApiClient.hermesApi.getModelInfo(profile) }
    },
) : ViewModel(),
    ToastHost {
    constructor(repository: ModelOptionsRepository) : this(ModelCatalogStore(repository = repository))

    private val _uiState = MutableStateFlow(ModelUiState())
    val uiState: StateFlow<ModelUiState> = _uiState.asStateFlow()
    private var modelInfoJob: Job? = null
    private var modelInfoScope: DataScope? = null

    init {
        _uiState.update {
            it.copy(
                pinnedModels = AuthManager.getPinnedModels(),
                showUnconfiguredProviders = AuthManager.getShowUnconfiguredProviders(),
            )
        }
        viewModelScope.launch {
            catalogStore.state.collect { catalogState ->
                // Empty state is meaningful: it is how ModelCatalogStore
                // invalidates the previous DataScope. Never ignore it.
                val observedScope = catalogState.scope ?: getCurrentScope()
                val scopeChanged = modelInfoScope != observedScope
                if (scopeChanged) {
                    modelInfoJob?.cancel()
                    modelInfoJob = null
                    modelInfoScope = observedScope
                }
                _uiState.update {
                    val modelInfo = if (scopeChanged) null else it.modelInfo
                    it.copy(
                        providers = catalogState.providers.withModelInfoCapabilities(modelInfo),
                        modelInfo = modelInfo,
                        catalogLoading = catalogState.isRefreshing,
                        fallbackConfigLoaded = if (scopeChanged) false else it.fallbackConfigLoaded,
                        fallbackConfig = if (scopeChanged) FallbackProvidersConfig() else it.fallbackConfig,
                        showFallbackDialog = if (scopeChanged) false else it.showFallbackDialog,
                    )
                }
            }
        }
    }

    fun loadAll(refresh: Boolean = false) {
        val requestScope = getCurrentScope()
        _uiState.update { it.copy(isLoading = true, catalogLoading = true, errorMessage = null) }
        loadModelCapabilities()
        viewModelScope.launch {
            // Phase 1: Launch fast lightweight calls first (profiles, aux, moa, config)
            val activeProfileDeferred =
                async(ioDispatcher) {
                    fetchActiveProfile()
                }
            val profilesDeferred =
                async(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getProfiles() }
                }
            val auxDeferred =
                async(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getAuxiliaryModels() }
                }
            val moaDeferred =
                async(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getMoaModels() }
                }
            val configDeferred =
                async(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getConfig() }
                }

            // Phase 2: Launch model options concurrently via shared catalog store
            val optionsDeferred =
                async {
                    catalogStore.ensureLoaded(forceRefresh = refresh).also { result ->
                        // On-demand providers report usage only through the separate
                        // picker_usage read; merge it in without blocking the catalog.
                        if (result is NetworkResult.Success) {
                            viewModelScope.launch { catalogStore.refreshPickerUsage() }
                        }
                    }
                }

            // Await Phase 1 calls (~40-190ms total) and update UI immediately with available state
            val activeProfileResult = activeProfileDeferred.await()
            val profilesResult = profilesDeferred.await()
            val auxResult = auxDeferred.await()
            val moaResult = moaDeferred.await()
            val configResult = configDeferred.await()

            val scopeStillMatches = requestScope == null || getCurrentScope() == requestScope
            val activeName =
                if (activeProfileResult is NetworkResult.Success) {
                    activeProfileResult.data.active
                } else {
                    null
                }
            val activeProfile =
                if (profilesResult is NetworkResult.Success && activeName != null) {
                    profilesResult.data.profiles.find { it.name == activeName }
                } else {
                    null
                }
            val mainModel =
                if (auxResult is NetworkResult.Success) {
                    Pair(auxResult.data.main.provider, auxResult.data.main.model)
                } else {
                    Pair("", "")
                }
            val auxTasks =
                if (auxResult is NetworkResult.Success) {
                    auxResult.data.tasks
                } else {
                    emptyList()
                }
            val moaConfig =
                if (moaResult is NetworkResult.Success) {
                    moaResult.data
                } else {
                    null
                }
            val parsedFallback =
                if (scopeStillMatches && configResult is NetworkResult.Success) {
                    parseFallbackProvidersConfig(configResult.data)
                } else {
                    null
                }

            // Render Phase 1 results right away so UI controls update without waiting for model options
            _uiState.update {
                it.copy(
                    isLoading = false,
                    activeProfile = activeProfile ?: it.activeProfile,
                    pinnedModels = AuthManager.getPinnedModels(),
                    mainModelProvider = mainModel.first,
                    mainModelModel = mainModel.second,
                    auxLoaded = auxResult is NetworkResult.Success,
                    fallbackConfigLoaded = if (parsedFallback != null) true else it.fallbackConfigLoaded,
                    fallbackConfig = parsedFallback ?: it.fallbackConfig,
                    auxTasks = auxTasks,
                    moaConfig = moaConfig ?: it.moaConfig,
                )
            }

            // Await Phase 2 (model catalog option provider tree)
            val optionsResult = optionsDeferred.await()
            when (optionsResult) {
                is NetworkResult.Success -> {
                    // ModelCatalogStore.state is the single source of truth.
                    // Do not independently republish a result here because a
                    // DataScope switch may have invalidated it meanwhile.
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            catalogLoading = false,
                            errorMessage =
                                if (it.providers.isEmpty() && it.mainModelProvider.isEmpty()) {
                                    "Failed to load model options: ${optionsResult.error.message}"
                                } else {
                                    null
                                },
                        )
                    }
                }
            }
        }
    }

    /** Fast refresh after model assignments/updates without re-fetching full provider catalog. */
    fun loadQuick() {
        val requestScope = getCurrentScope()
        loadModelCapabilities(clearExisting = true)
        viewModelScope.launch {
            val activeProfileDeferred =
                async(ioDispatcher) {
                    fetchActiveProfile()
                }
            val profilesDeferred =
                async(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getProfiles() }
                }
            val auxDeferred =
                async(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getAuxiliaryModels() }
                }
            val configDeferred =
                async(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getConfig() }
                }

            val activeProfileResult = activeProfileDeferred.await()
            val profilesResult = profilesDeferred.await()
            val auxResult = auxDeferred.await()
            val configResult = configDeferred.await()

            val scopeStillMatches = requestScope == null || getCurrentScope() == requestScope
            val activeName =
                if (activeProfileResult is NetworkResult.Success) {
                    activeProfileResult.data.active
                } else {
                    null
                }
            val activeProfile =
                if (profilesResult is NetworkResult.Success && activeName != null) {
                    profilesResult.data.profiles.find { it.name == activeName }
                } else {
                    null
                }
            val mainModel =
                if (auxResult is NetworkResult.Success) {
                    Pair(auxResult.data.main.provider, auxResult.data.main.model)
                } else {
                    Pair("", "")
                }
            val auxTasks =
                if (auxResult is NetworkResult.Success) {
                    auxResult.data.tasks
                } else {
                    emptyList()
                }
            val parsedFallback =
                if (scopeStillMatches && configResult is NetworkResult.Success) {
                    parseFallbackProvidersConfig(configResult.data)
                } else {
                    null
                }

            _uiState.update {
                it.copy(
                    activeProfile = activeProfile ?: it.activeProfile,
                    mainModelProvider =
                        if (auxResult is NetworkResult.Success) mainModel.first else it.mainModelProvider,
                    mainModelModel =
                        if (auxResult is NetworkResult.Success) mainModel.second else it.mainModelModel,
                    auxLoaded = if (auxResult is NetworkResult.Success) true else it.auxLoaded,
                    auxTasks = if (auxResult is NetworkResult.Success) auxTasks else it.auxTasks,
                    fallbackConfigLoaded = if (parsedFallback != null) true else it.fallbackConfigLoaded,
                    fallbackConfig = parsedFallback ?: it.fallbackConfig,
                    modelPickerBusy = false,
                )
            }
        }
    }

    /** Toggle whether the catalog includes providers without configured credentials. */
    fun setShowUnconfiguredProviders(enabled: Boolean) {
        if (_uiState.value.showUnconfiguredProviders == enabled) return
        _uiState.update { it.copy(showUnconfiguredProviders = enabled) }
        AuthManager.saveShowUnconfiguredProviders(enabled)
        viewModelScope.launch {
            catalogStore.ensureLoaded(forceRefresh = true, includeUnconfigured = enabled)
        }
    }

    fun loadModelCapabilities(clearExisting: Boolean = false) {
        val requestScope = getCurrentScope()
        if (modelInfoScope != requestScope) {
            modelInfoJob?.cancel()
            modelInfoScope = requestScope
            _uiState.update {
                it.copy(
                    providers = catalogStore.state.value.providers,
                    modelInfo = null,
                )
            }
        } else if (clearExisting) {
            _uiState.update {
                it.copy(
                    providers = catalogStore.state.value.providers,
                    modelInfo = null,
                )
            }
        }

        modelInfoJob?.cancel()
        if (requestScope == null) return
        modelInfoJob =
            viewModelScope.launch(ioDispatcher) {
                val result = getModelInfoCall(requestScope.activeProfileId)
                if (getCurrentScope() != requestScope) return@launch
                if (result is NetworkResult.Success) {
                    _uiState.update {
                        it.copy(
                            providers =
                                catalogStore.state.value.providers
                                    .withModelInfoCapabilities(result.data),
                            modelInfo = result.data,
                        )
                    }
                }
            }
    }

    /** Open the main model picker dialog. */
    fun openMainModelPicker() {
        _uiState.update { it.copy(showMainModelPicker = true) }
    }

    fun closeMainModelPicker() {
        _uiState.update { it.copy(showMainModelPicker = false) }
    }

    /** Set the main model via /api/model/set. */
    fun setMainModel(
        provider: String,
        model: String,
    ) {
        _uiState.update { it.copy(modelPickerBusy = true) }
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall {
                        ApiClient.hermesApi.setModelAssignment(
                            ModelAssignmentRequest(
                                scope = "main",
                                provider = provider,
                                model = model,
                            ),
                        )
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    val data = result.data
                    if (data.confirm_required == true) {
                        _uiState.update {
                            it.copy(
                                modelPickerConfirmMessage =
                                    data.confirm_message ?: "This model is expensive. Continue?",
                                pendingModelPickerResolve = { confirmed ->
                                    if (confirmed) {
                                        setMainModelWithConfirm(provider, model)
                                    }
                                    _uiState.update {
                                        it.copy(
                                            modelPickerConfirmMessage = null,
                                            pendingModelPickerResolve = null,
                                        )
                                    }
                                },
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                toastRes = R.string.model_main_set,
                                toastArgs = listOf(provider, model),
                                showMainModelPicker = false,
                                modelPickerBusy = false,
                            )
                        }
                        loadQuick()
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_main_set_failed,
                            toastArgs = listOf(result.error.message),
                            modelPickerBusy = false,
                        )
                    }
                }
            }
        }
    }

    private fun setMainModelWithConfirm(
        provider: String,
        model: String,
    ) {
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall {
                        ApiClient.hermesApi.setModelAssignment(
                            ModelAssignmentRequest(
                                confirm_expensive_model = true,
                                scope = "main",
                                provider = provider,
                                model = model,
                            ),
                        )
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_main_set,
                            toastArgs = listOf(provider, model),
                            showMainModelPicker = false,
                            modelPickerBusy = false,
                        )
                    }
                    loadQuick()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_main_set_failed,
                            toastArgs = listOf(result.error.message),
                            modelPickerBusy = false,
                        )
                    }
                }
            }
        }
    }

    fun dismissModelPickerConfirm() {
        val resolve = _uiState.value.pendingModelPickerResolve
        _uiState.update {
            it.copy(
                modelPickerConfirmMessage = null,
                pendingModelPickerResolve = null,
                modelPickerBusy = false,
            )
        }
        resolve?.invoke(false)
    }

    fun confirmModelPickerExpensive() {
        val resolve = _uiState.value.pendingModelPickerResolve
        _uiState.update {
            it.copy(
                modelPickerConfirmMessage = null,
                pendingModelPickerResolve = null,
            )
        }
        resolve?.invoke(true)
    }

    // -------------------- Auxiliary tasks --------------------

    fun openAuxDialog() {
        _uiState.update { it.copy(showAuxDialog = true) }
    }

    fun closeAuxDialog() {
        _uiState.update { it.copy(showAuxDialog = false, editingAuxTaskKey = null) }
    }

    fun openAuxTaskEditor(task: String) {
        _uiState.update { it.copy(editingAuxTaskKey = task) }
    }

    fun closeAuxTaskEditor() {
        _uiState.update { it.copy(editingAuxTaskKey = null) }
    }

    /** Set an auxiliary task model override and/or reasoning effort. */
    fun setAuxTask(
        task: String,
        provider: String,
        model: String,
        reasoningEffort: ReasoningEffortUpdate = ReasoningEffortUpdate.Unchanged,
        confirmExpensiveModel: Boolean = false,
    ) {
        _uiState.update { it.copy(modelPickerBusy = true) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall {
                        ApiClient.hermesApi.setModelAssignment(
                            ModelAssignmentRequest(
                                confirm_expensive_model = confirmExpensiveModel,
                                scope = "auxiliary",
                                task = task,
                                provider = provider,
                                model = model,
                                reasoning_effort = reasoningEffort,
                            ),
                        )
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    val data = result.data
                    if (data.confirm_required == true) {
                        _uiState.update {
                            it.copy(
                                modelPickerConfirmMessage =
                                    data.confirm_message ?: "This model is expensive. Continue?",
                                pendingModelPickerResolve = { confirmed ->
                                    if (confirmed) {
                                        setAuxTask(
                                            task = task,
                                            provider = provider,
                                            model = model,
                                            reasoningEffort = reasoningEffort,
                                            confirmExpensiveModel = true,
                                        )
                                    } else {
                                        _uiState.update { s -> s.copy(modelPickerBusy = false) }
                                    }
                                },
                            )
                        }
                    } else {
                        val label = resolveAuxTaskLabel(_uiState.value.auxTasks, task)
                        val routeDesc =
                            if (provider.equals("auto", ignoreCase = true) || provider.isBlank()) {
                                "auto"
                            } else if (model.isBlank()) {
                                provider
                            } else {
                                "$provider / $model"
                            }
                        val (auxRes, auxArgs) =
                            when (reasoningEffort) {
                                ReasoningEffortUpdate.Unchanged -> {
                                    R.string.model_aux_updated to listOf<Any>(label, routeDesc)
                                }

                                ReasoningEffortUpdate.Inherit -> {
                                    R.string.model_aux_updated_effort_inherit to listOf<Any>(label, routeDesc)
                                }

                                is ReasoningEffortUpdate.Level -> {
                                    R.string.model_aux_updated_effort to
                                        listOf<Any>(label, routeDesc, reasoningEffort.value)
                                }
                            }
                        _uiState.update {
                            it.copy(
                                toastRes = auxRes,
                                toastArgs = auxArgs,
                                editingAuxTaskKey = null,
                                modelPickerBusy = false,
                            )
                        }
                        loadQuick()
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_aux_set_failed,
                            toastArgs = listOf(result.error.message),
                            modelPickerBusy = false,
                        )
                    }
                }
            }
        }
    }

    /** Reset all auxiliary tasks to auto. */
    fun resetAllAuxTasks() {
        viewModelScope.launch {
            _uiState.update { it.copy(modelPickerBusy = true) }
            val result =
                withContext(ioDispatcher) {
                    safeApiCall {
                        ApiClient.hermesApi.setModelAssignment(
                            ModelAssignmentRequest(
                                scope = "auxiliary",
                                task = "__reset__",
                                provider = "",
                                model = "",
                            ),
                        )
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_aux_reset,
                            editingAuxTaskKey = null,
                            modelPickerBusy = false,
                        )
                    }
                    loadQuick()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_aux_reset_failed,
                            toastArgs = listOf(result.error.message),
                            modelPickerBusy = false,
                        )
                    }
                }
            }
        }
    }

    // -------------------- Fallback providers config --------------------

    fun openFallbackDialog() {
        if (!_uiState.value.fallbackConfigLoaded) return
        _uiState.update { it.copy(showFallbackDialog = true) }
    }

    fun closeFallbackDialog() {
        _uiState.update { it.copy(showFallbackDialog = false) }
    }

    fun saveFallbackConfig(updated: FallbackProvidersConfig) {
        val current = _uiState.value
        if (!current.fallbackConfigLoaded || current.modelPickerBusy) return
        val requestScope = getCurrentScope()
        val patch = updated.toConfigPatch(current.fallbackConfig.minSwitchResetSeconds)
        viewModelScope.launch {
            _uiState.update { it.copy(modelPickerBusy = true) }
            val result =
                withContext(ioDispatcher) {
                    safeApiCall {
                        ApiClient.hermesApi.updateConfig(
                            ConfigUpdateRequest(config = patch),
                        )
                    }
                }
            if (requestScope != null && getCurrentScope() != requestScope) {
                _uiState.update { it.copy(modelPickerBusy = false) }
                return@launch
            }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            fallbackConfig = updated,
                            toastRes = R.string.model_fallback_saved,
                            showFallbackDialog = false,
                            modelPickerBusy = false,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_fallback_save_failed,
                            toastArgs = listOf(result.error.message),
                            modelPickerBusy = false,
                        )
                    }
                }
            }
        }
    }

    // -------------------- MOA config --------------------

    fun openMoaDialog() {
        _uiState.update { it.copy(showMoaDialog = true) }
    }

    fun closeMoaDialog() {
        _uiState.update { it.copy(showMoaDialog = false) }
    }

    fun saveMoaConfig(config: MoaConfigResponse) {
        viewModelScope.launch {
            _uiState.update { it.copy(modelPickerBusy = true) }
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall {
                        ApiClient.hermesApi.saveMoaModels(config)
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            moaConfig = result.data,
                            toastRes = R.string.model_moa_saved,
                            showMoaDialog = false,
                            modelPickerBusy = false,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_moa_save_failed,
                            toastArgs = listOf(result.error.message),
                            modelPickerBusy = false,
                        )
                    }
                }
            }
        }
    }

    // -------------------- Profile model selection (existing) --------------------

    fun selectModel(
        providerSlug: String,
        modelName: String,
    ) {
        viewModelScope.launch {
            val cachedActiveProfileName = _uiState.value.activeProfile?.name
            val activeProfileName =
                if (!cachedActiveProfileName.isNullOrBlank()) {
                    cachedActiveProfileName
                } else {
                    val activeProfileNameResResult =
                        withContext(Dispatchers.IO) {
                            fetchActiveProfile()
                        }
                    when (activeProfileNameResResult) {
                        is NetworkResult.Failure -> {
                            _uiState.update {
                                it.copy(
                                    toastRes = R.string.model_profile_fetch_failed,
                                    toastArgs = listOf(activeProfileNameResResult.error.message),
                                )
                            }
                            return@launch
                        }

                        is NetworkResult.Success -> {
                            activeProfileNameResResult.data.active
                        }
                    }
                }

            val updateResResult =
                withContext(Dispatchers.IO) {
                    safeApiCall {
                        ApiClient.hermesApi.updateProfileModel(
                            activeProfileName,
                            UpdateProfileModelRequest(providerSlug, modelName),
                        )
                    }
                }
            when (updateResResult) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_profile_model_set,
                            toastArgs = listOf(modelName),
                        )
                    }
                    loadQuick()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.model_profile_model_set_failed,
                            toastArgs = listOf(updateResResult.error.message),
                        )
                    }
                }
            }
        }
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }

    companion object {
        private const val MAX_PINNED_MODELS = 15
    }

    fun pinModel(
        providerSlug: String,
        modelName: String,
    ) {
        val currentPinned = _uiState.value.pinnedModels.toMutableList()
        val newPin = PinnedModel(providerSlug, modelName)
        if (currentPinned.contains(newPin)) return
        if (currentPinned.size >= MAX_PINNED_MODELS) {
            _uiState.update {
                it.copy(
                    toastRes = R.string.model_pin_limit,
                    toastArgs = listOf(MAX_PINNED_MODELS),
                )
            }
            return
        }
        currentPinned.add(newPin)
        AuthManager.savePinnedModels(currentPinned)
        _uiState.update { it.copy(pinnedModels = currentPinned) }
    }

    fun unpinModel(
        providerSlug: String,
        modelName: String,
    ) {
        val currentPinned = _uiState.value.pinnedModels.toMutableList()
        val pinToRemove = PinnedModel(providerSlug, modelName)
        if (currentPinned.remove(pinToRemove)) {
            AuthManager.savePinnedModels(currentPinned)
            _uiState.update { it.copy(pinnedModels = currentPinned) }
        }
    }

    fun togglePinModel(
        providerSlug: String,
        modelName: String,
    ) {
        val target = PinnedModel(providerSlug, modelName)
        if (_uiState.value.pinnedModels.contains(target)) {
            unpinModel(providerSlug, modelName)
        } else {
            pinModel(providerSlug, modelName)
        }
    }
}
