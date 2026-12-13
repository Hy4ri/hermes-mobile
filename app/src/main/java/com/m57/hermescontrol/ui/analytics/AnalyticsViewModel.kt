package com.m57.hermescontrol.ui.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.AnalyticsResponse
import com.m57.hermescontrol.data.model.ModelsAnalyticsResponse
import com.m57.hermescontrol.data.model.mergeAnalyticsResponses
import com.m57.hermescontrol.data.model.mergeModelsAnalyticsResponses
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

internal val analyticsWindows = listOf(7, 30, 90)

internal enum class AnalyticsScopeMode {
    ActiveProfile,
    AllProfiles,
}

internal data class AnalyticsProfileOption(
    val name: String,
    val label: String,
)

internal data class AnalyticsPartialStatus(
    val loadedProfiles: Int,
    val totalProfiles: Int,
)

internal data class AnalyticsSection<T>(
    val data: T? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val partial: AnalyticsPartialStatus? = null,
) {
    fun completed(result: NetworkResult<T>): AnalyticsSection<T> =
        when (result) {
            is NetworkResult.Success -> AnalyticsSection(data = result.data, loading = false)
            is NetworkResult.Failure -> copy(loading = false, error = result.error.message, partial = null)
        }
}

internal data class AnalyticsUiState(
    val days: Int = 30,
    val usage: AnalyticsSection<AnalyticsResponse> = AnalyticsSection(),
    val models: AnalyticsSection<ModelsAnalyticsResponse> = AnalyticsSection(),
    val scopeMode: AnalyticsScopeMode = AnalyticsScopeMode.ActiveProfile,
    val activeProfileLabel: String = "",
    val availableProfiles: List<AnalyticsProfileOption> = emptyList(),
) {
    val loading: Boolean get() = usage.loading || models.loading
    val hasData: Boolean get() = usage.data != null || models.data != null
    val canShowAllProfiles: Boolean get() = availableProfiles.size > 1
}

internal class AnalyticsViewModel(
    scopes: StateFlow<DataScope?>,
    private val currentScope: () -> DataScope?,
    private val getUsage: suspend (DataScope, String, Int) -> NetworkResult<AnalyticsResponse>,
    private val getModels: suspend (DataScope, String, Int) -> NetworkResult<ModelsAnalyticsResponse>,
    private val getProfiles: suspend (DataScope) -> NetworkResult<List<AnalyticsProfileOption>>,
) : ViewModel() {
    constructor() : this(
        scopes = AuthManager.dataScopeFlow,
        currentScope = AuthManager::currentDataScope,
        getUsage = { scope, profile, days ->
            safeApiRead { ApiClient.hermesApi.getAnalytics(days, profile, scope) }
        },
        getModels = { scope, profile, days ->
            safeApiRead { ApiClient.hermesApi.getModelsAnalytics(days, profile, scope) }
        },
        getProfiles = {
            when (val result = safeApiRead { ApiClient.hermesApi.getProfiles() }) {
                is NetworkResult.Success -> {
                    NetworkResult.Success(
                        result.data.profiles
                            .distinctBy { it.name }
                            .map { AnalyticsProfileOption(name = it.name, label = it.effectiveTitle) },
                    )
                }

                is NetworkResult.Failure -> {
                    result
                }
            }
        },
    )

    private val _uiState = MutableStateFlow(AnalyticsUiState())
    val uiState: StateFlow<AnalyticsUiState> = _uiState.asStateFlow()

    // A cache belongs to exactly one observed owner. Reset it on every scope change,
    // including auth generation changes; store only successful sections.
    private var owner: DataScope? = null
    private val windows = mutableMapOf<AnalyticsCacheKey, AnalyticsUiState>()
    private var loadJob: Job? = null
    private var profilesJob: Job? = null
    private var availableProfiles: List<AnalyticsProfileOption> = emptyList()
    private var profilesScope: DataScope? = null

    private data class AnalyticsCacheKey(
        val mode: AnalyticsScopeMode,
        val days: Int,
    )

    init {
        viewModelScope.launch {
            scopes.collect { scope ->
                owner = scope
                windows.clear()
                availableProfiles = emptyList()
                profilesScope = null
                profilesJob?.cancel()
                load(_uiState.value.days, mode = AnalyticsScopeMode.ActiveProfile)
            }
        }
    }

    fun refresh() = load(_uiState.value.days, forceProfiles = true)

    fun setDays(days: Int) {
        if (days in analyticsWindows && days != _uiState.value.days) load(days)
    }

    fun setScopeMode(mode: AnalyticsScopeMode) {
        if (mode == _uiState.value.scopeMode) return
        if (mode == AnalyticsScopeMode.AllProfiles && availableProfiles.size <= 1) return
        load(_uiState.value.days, mode = mode)
    }

    private fun labelFor(scope: DataScope): String =
        availableProfiles.firstOrNull { it.name == scope.activeProfileId }?.label
            ?: scope.activeProfileId

    private fun load(
        days: Int,
        mode: AnalyticsScopeMode = _uiState.value.scopeMode,
        forceProfiles: Boolean = false,
    ) {
        loadJob?.cancel()
        val scope = owner
        if (scope == null || scope != currentScope()) {
            _uiState.value = AnalyticsUiState(days = days, scopeMode = mode)
            return
        }

        val key = AnalyticsCacheKey(mode, days)
        val base = windows[key] ?: AnalyticsUiState(days = days, scopeMode = mode)
        _uiState.value =
            base.copy(
                days = days,
                scopeMode = mode,
                availableProfiles = availableProfiles,
                activeProfileLabel = labelFor(scope),
            )

        maybeFetchProfiles(scope, forceProfiles)

        // The All-profiles toggle is only rendered once the profile list is known
        // (size > 1), so an empty target list here means the list has not arrived
        // yet; load the active profile for now and reload when it arrives.
        val effectiveMode =
            if (mode == AnalyticsScopeMode.AllProfiles && availableProfiles.isEmpty()) {
                AnalyticsScopeMode.ActiveProfile
            } else {
                mode
            }

        loadJob =
            viewModelScope.launch {
                coroutineScope {
                    launch usage@{
                        if (effectiveMode == AnalyticsScopeMode.AllProfiles) {
                            loadAllProfilesUsage(scope, days, key)
                        } else {
                            val result = getUsage(scope, scope.activeProfileId, days)
                            ensureActive()
                            if (owner != scope || currentScope() != scope) return@usage
                            _uiState.update { it.copy(usage = it.usage.completed(result)) }
                            if (result is NetworkResult.Success) {
                                remember(key) { it.copy(usage = AnalyticsSection(data = result.data, loading = false)) }
                            }
                        }
                    }
                    launch models@{
                        if (effectiveMode == AnalyticsScopeMode.AllProfiles) {
                            loadAllProfilesModels(scope, days, key)
                        } else {
                            val result = getModels(scope, scope.activeProfileId, days)
                            ensureActive()
                            if (owner != scope || currentScope() != scope) return@models
                            _uiState.update { it.copy(models = it.models.completed(result)) }
                            if (result is NetworkResult.Success) {
                                remember(
                                    key,
                                ) { it.copy(models = AnalyticsSection(data = result.data, loading = false)) }
                            }
                        }
                    }
                }
            }
    }

    private fun maybeFetchProfiles(
        scope: DataScope,
        force: Boolean,
    ) {
        if (!force && profilesScope == scope) return
        profilesJob?.cancel()
        profilesJob =
            viewModelScope.launch {
                val result = getProfiles(scope)
                ensureActive()
                if (owner != scope || currentScope() != scope) return@launch
                profilesScope = scope
                if (result is NetworkResult.Success) {
                    val previousProfiles = availableProfiles
                    availableProfiles = result.data.distinctBy { it.name }
                    _uiState.update {
                        it.copy(
                            availableProfiles = availableProfiles,
                            activeProfileLabel = labelFor(scope),
                        )
                    }
                    if (
                        _uiState.value.scopeMode == AnalyticsScopeMode.AllProfiles &&
                        previousProfiles != availableProfiles
                    ) {
                        load(_uiState.value.days, mode = AnalyticsScopeMode.AllProfiles)
                    }
                } else {
                    _uiState.update { it.copy(activeProfileLabel = labelFor(scope)) }
                }
            }
    }

    private suspend fun loadAllProfilesUsage(
        scope: DataScope,
        days: Int,
        key: AnalyticsCacheKey,
    ) {
        val targets = availableProfiles.map { it.name }
        val outcome =
            fanOutProfiles(
                scope = scope,
                targets = targets,
                fetch = { profile -> getUsage(scope, profile, days) },
                merge = { successes -> mergeAnalyticsResponses(successes, periodDays = days) },
                onProgress = { section ->
                    _uiState.update { it.copy(usage = section) }
                },
            )
        if (owner != scope || currentScope() != scope) return
        if (outcome.successes.size == targets.size && targets.isNotEmpty()) {
            val merged = mergeAnalyticsResponses(outcome.successes, periodDays = days)
            remember(key) {
                it.copy(
                    usage =
                        AnalyticsSection(
                            data = merged,
                            loading = false,
                            partial = AnalyticsPartialStatus(targets.size, targets.size),
                        ),
                )
            }
        }
    }

    private suspend fun loadAllProfilesModels(
        scope: DataScope,
        days: Int,
        key: AnalyticsCacheKey,
    ) {
        val targets = availableProfiles.map { it.name }
        val outcome =
            fanOutProfiles(
                scope = scope,
                targets = targets,
                fetch = { profile -> getModels(scope, profile, days) },
                merge = { successes -> mergeModelsAnalyticsResponses(successes, periodDays = days) },
                onProgress = { section ->
                    _uiState.update { it.copy(models = section) }
                },
            )
        if (owner != scope || currentScope() != scope) return
        if (outcome.successes.size == targets.size && targets.isNotEmpty()) {
            val merged = mergeModelsAnalyticsResponses(outcome.successes, periodDays = days)
            remember(key) {
                it.copy(
                    models =
                        AnalyticsSection(
                            data = merged,
                            loading = false,
                            partial = AnalyticsPartialStatus(targets.size, targets.size),
                        ),
                )
            }
        }
    }

    private class FanOutOutcome<T>(
        val successes: List<T>,
    )

    private suspend fun <T> fanOutProfiles(
        scope: DataScope,
        targets: List<String>,
        fetch: suspend (String) -> NetworkResult<T>,
        merge: (List<T>) -> T,
        onProgress: (AnalyticsSection<T>) -> Unit,
    ): FanOutOutcome<T> {
        val semaphore = Semaphore(4)
        val mutex = Mutex()
        val successes = mutableListOf<T>()
        var firstError: String? = null
        var settled = 0

        coroutineScope {
            targets
                .map { profile ->
                    async {
                        semaphore.withPermit {
                            val result = fetch(profile)
                            ensureActive()
                            mutex.withLock {
                                settled++
                                when (result) {
                                    is NetworkResult.Success -> {
                                        successes += result.data
                                    }

                                    is NetworkResult.Failure -> {
                                        if (firstError == null) firstError = result.error.message
                                    }
                                }
                                if (owner != scope || currentScope() != scope) return@withLock
                                val done = settled == targets.size
                                onProgress(
                                    AnalyticsSection(
                                        data = if (successes.isEmpty()) null else merge(successes.toList()),
                                        loading = !done,
                                        error =
                                            if (done && successes.size < targets.size) {
                                                firstError
                                            } else {
                                                null
                                            },
                                        partial = AnalyticsPartialStatus(successes.size, targets.size),
                                    ),
                                )
                            }
                        }
                    }
                }.awaitAll()
        }
        return FanOutOutcome(successes.toList())
    }

    private inline fun remember(
        key: AnalyticsCacheKey,
        update: (AnalyticsUiState) -> AnalyticsUiState,
    ) {
        windows[key] = update(windows[key] ?: AnalyticsUiState(days = key.days, scopeMode = key.mode))
    }
}
