package com.m57.hermescontrol.ui.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.AnalyticsResponse
import com.m57.hermescontrol.data.model.ModelsAnalyticsResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal val analyticsWindows = listOf(7, 30, 90)

internal data class AnalyticsSection<T>(
    val data: T? = null,
    val loading: Boolean = true,
    val error: String? = null,
) {
    fun completed(result: NetworkResult<T>): AnalyticsSection<T> =
        when (result) {
            is NetworkResult.Success -> AnalyticsSection(data = result.data, loading = false)
            is NetworkResult.Failure -> copy(loading = false, error = result.error.message)
        }
}

internal data class AnalyticsUiState(
    val days: Int = 30,
    val usage: AnalyticsSection<AnalyticsResponse> = AnalyticsSection(),
    val models: AnalyticsSection<ModelsAnalyticsResponse> = AnalyticsSection(),
) {
    val loading: Boolean get() = usage.loading || models.loading
    val hasData: Boolean get() = usage.data != null || models.data != null
}

internal class AnalyticsViewModel(
    scopes: StateFlow<DataScope?>,
    private val currentScope: () -> DataScope?,
    private val getUsage: suspend (DataScope, Int) -> NetworkResult<AnalyticsResponse>,
    private val getModels: suspend (DataScope, Int) -> NetworkResult<ModelsAnalyticsResponse>,
) : ViewModel() {
    constructor() : this(
        scopes = AuthManager.dataScopeFlow,
        currentScope = AuthManager::currentDataScope,
        getUsage = { scope, days ->
            safeApiRead { ApiClient.hermesApi.getAnalytics(days, scope.activeProfileId, scope) }
        },
        getModels = { scope, days ->
            safeApiRead { ApiClient.hermesApi.getModelsAnalytics(days, scope.activeProfileId, scope) }
        },
    )

    private val _uiState = MutableStateFlow(AnalyticsUiState())
    val uiState: StateFlow<AnalyticsUiState> = _uiState.asStateFlow()

    // A cache belongs to exactly one observed owner. Reset it on every scope change,
    // including auth generation changes; store only successful sections.
    private var owner: DataScope? = null
    private val windows = mutableMapOf<Int, AnalyticsUiState>()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            scopes.collect { scope ->
                owner = scope
                windows.clear()
                load(_uiState.value.days)
            }
        }
    }

    fun refresh() = load(_uiState.value.days)

    fun setDays(days: Int) {
        if (days in analyticsWindows && days != _uiState.value.days) load(days)
    }

    private fun load(days: Int) {
        loadJob?.cancel()
        val scope = owner
        if (scope == null || scope != currentScope()) {
            _uiState.value = AnalyticsUiState(days = days)
            return
        }

        _uiState.value = windows[days] ?: AnalyticsUiState(days = days)
        loadJob =
            viewModelScope.launch {
                coroutineScope {
                    launch usage@{
                        val result = getUsage(scope, days)
                        ensureActive()
                        if (owner != scope || currentScope() != scope) return@usage
                        _uiState.update { it.copy(usage = it.usage.completed(result)) }
                        if (result is NetworkResult.Success) {
                            remember(
                                days,
                            ) { it.copy(usage = AnalyticsSection(data = result.data)) }
                        }
                    }
                    launch models@{
                        val result = getModels(scope, days)
                        ensureActive()
                        if (owner != scope || currentScope() != scope) return@models
                        _uiState.update { it.copy(models = it.models.completed(result)) }
                        if (result is NetworkResult.Success) {
                            remember(
                                days,
                            ) { it.copy(models = AnalyticsSection(data = result.data)) }
                        }
                    }
                }
            }
    }

    private inline fun remember(
        days: Int,
        update: (AnalyticsUiState) -> AnalyticsUiState,
    ) {
        windows[days] = update(windows[days] ?: AnalyticsUiState(days = days))
    }
}
