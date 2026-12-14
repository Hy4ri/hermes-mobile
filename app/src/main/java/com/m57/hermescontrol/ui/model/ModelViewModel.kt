package com.m57.hermescontrol.ui.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.AuxiliaryTaskAssignment
import com.m57.hermescontrol.data.model.MoaConfigResponse
import com.m57.hermescontrol.data.model.ModelAssignmentRequest
import com.m57.hermescontrol.data.model.ModelInfoResponse
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.UpdateProfileModelRequest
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

data class AuxTaskInfo(
    val key: String,
    val label: String,
    val hint: String,
)

val AUX_TASKS =
    listOf(
        AuxTaskInfo("vision", "Vision", "image/video analysis"),
        AuxTaskInfo("session_search", "Session search", "past conversation search"),
        AuxTaskInfo("summarizer", "Compression", "context compression"),
        AuxTaskInfo("code_exec", "Code execution", "runtime for code blocks"),
        AuxTaskInfo("computer_use", "Computer use", "desktop/browser automation"),
        AuxTaskInfo("web_search", "Web search", "live search queries"),
    )

data class ModelUiState(
    val isLoading: Boolean = false,
    val catalogLoading: Boolean = false,
    val providers: List<ModelProvider> = emptyList(),
    val modelInfo: ModelInfoResponse? = null,
    val activeProfile: ProfileInfo? = null,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val pinnedModels: List<PinnedModel> = emptyList(),
    // Main model
    val mainModelProvider: String = "",
    val mainModelModel: String = "",
    // Auxiliary tasks
    val auxTasks: List<AuxiliaryTaskAssignment> = emptyList(),
    // MOA config
    val moaConfig: MoaConfigResponse? = null,
    // Dialog state
    val showAuxDialog: Boolean = false,
    val showMoaDialog: Boolean = false,
    val showMainModelPicker: Boolean = false,
    val showAuxModelPicker: Boolean = false,
    val auxPickerTask: String = "",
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
                    )
                }
            }
        }
    }

    fun loadAll(refresh: Boolean = false) {
        _uiState.update { it.copy(isLoading = true, catalogLoading = true, errorMessage = null) }
        loadModelCapabilities()
        viewModelScope.launch {
            // Phase 1: Launch fast lightweight calls first (profiles, aux, moa)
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

            // Render Phase 1 results right away so UI controls update without waiting for model options
            _uiState.update {
                it.copy(
                    isLoading = false,
                    activeProfile = activeProfile ?: it.activeProfile,
                    pinnedModels = AuthManager.getPinnedModels(),
                    mainModelProvider = mainModel.first,
                    mainModelModel = mainModel.second,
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

            val activeProfileResult = activeProfileDeferred.await()
            val profilesResult = profilesDeferred.await()
            val auxResult = auxDeferred.await()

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

            _uiState.update {
                it.copy(
                    activeProfile = activeProfile ?: it.activeProfile,
                    mainModelProvider = mainModel.first,
                    mainModelModel = mainModel.second,
                    auxTasks = auxTasks,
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
                                toastMessage = "Main model set to $provider / $model",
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
                            toastMessage = "Failed to set main model: ${result.error.message}",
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
                            toastMessage = "Main model set to $provider / $model",
                            showMainModelPicker = false,
                            modelPickerBusy = false,
                        )
                    }
                    loadQuick()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastMessage = "Failed to set main model: ${result.error.message}",
                            modelPickerBusy = false,
                        )
                    }
                }
            }
        }
    }

    fun dismissModelPickerConfirm() {
        _uiState.update {
            it.copy(
                modelPickerConfirmMessage = null,
                pendingModelPickerResolve = null,
            )
        }
        _uiState.value.pendingModelPickerResolve?.invoke(false)
    }

    fun confirmModelPickerExpensive() {
        _uiState.value.pendingModelPickerResolve?.invoke(true)
    }

    // -------------------- Auxiliary tasks --------------------

    fun openAuxDialog() {
        _uiState.update { it.copy(showAuxDialog = true) }
    }

    fun closeAuxDialog() {
        _uiState.update { it.copy(showAuxDialog = false) }
    }

    fun openAuxModelPicker(task: String) {
        _uiState.update { it.copy(showAuxModelPicker = true, auxPickerTask = task) }
    }

    fun closeAuxModelPicker() {
        _uiState.update { it.copy(showAuxModelPicker = false, auxPickerTask = "") }
    }

    /** Set an auxiliary task model override. */
    fun setAuxTask(
        task: String,
        provider: String,
        model: String,
    ) {
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall {
                        ApiClient.hermesApi.setModelAssignment(
                            ModelAssignmentRequest(
                                scope = "auxiliary",
                                task = task,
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
                            toastMessage = "Aux task '$task' set to $provider / $model",
                            showAuxModelPicker = false,
                            auxPickerTask = "",
                        )
                    }
                    loadQuick()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastMessage = "Failed to set aux task: ${result.error.message}",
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
                withContext(Dispatchers.IO) {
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
                        it.copy(toastMessage = "All auxiliary tasks reset to auto", modelPickerBusy = false)
                    }
                    loadQuick()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastMessage = "Failed to reset aux tasks: ${result.error.message}",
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
                            toastMessage = "MOA config saved",
                            showMoaDialog = false,
                            modelPickerBusy = false,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastMessage = "Failed to save MOA config: ${result.error.message}",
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
                                    toastMessage =
                                        "Failed to fetch active profile: ${activeProfileNameResResult.error.message}",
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
                    _uiState.update { it.copy(toastMessage = "Successfully set profile model to $modelName") }
                    loadQuick()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastMessage = "Failed to set profile model: ${updateResResult.error.message}",
                        )
                    }
                }
            }
        }
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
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
                it.copy(toastMessage = "Maximum of $MAX_PINNED_MODELS pinned models reached")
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
