package com.m57.hermescontrol.ui.config

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.SwrCache
import com.m57.hermescontrol.data.model.ConfigIssue
import com.m57.hermescontrol.data.model.ConfigSchemaResponse
import com.m57.hermescontrol.data.model.ConfigUpdateRequest
import com.m57.hermescontrol.data.model.UpdateRawConfigRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.ui.common.ToastHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class ConfigUiState(
    val isLoading: Boolean = false,
    val isSchemaLoading: Boolean = false,
    val isSaving: Boolean = false,
    /** Flattened dot-path -> value map (see [flattenConfig]). */
    val values: Map<String, JsonElement>? = null,
    val schema: ConfigSchemaResponse? = null,
    val defaults: Map<String, JsonElement>? = null,
    /** Config paths present but not covered by the schema (the "Other" tab). */
    val uncoveredPaths: List<String> = emptyList(),
    val issues: List<ConfigIssue> = emptyList(),
    val path: String? = null,
    val yamlText: String? = null,
    val yamlOriginalText: String? = null,
    val modifiedKeys: Set<String> = emptySet(),
    val activeCategory: String = "",
    val searchQuery: String = "",
    val yamlMode: Boolean = false,
    val yamlIsLoading: Boolean = false,
    val yamlIsSaving: Boolean = false,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    val toastIsError: Boolean = false,
) {
    val isYamlDirty: Boolean
        get() = yamlMode && yamlText != null && yamlOriginalText != null && yamlText != yamlOriginalText
}

private data class RequestIdentity(
    val scope: DataScope?,
    val profile: String?,
    val service: HermesApiService,
)

class ConfigViewModel(
    // Injectable so tests drive IO on the virtual clock; the default keeps `ConfigViewModel()` callers unchanged.
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(ConfigUiState())
    val uiState: StateFlow<ConfigUiState> = _uiState.asStateFlow()

    private val pendingChanges = mutableMapOf<String, JsonElement>()
    private var rawConfig: Map<String, JsonElement>? = null
    private var rawDefaults: Map<String, JsonElement>? = null
    private var originalValues: Map<String, JsonElement> = emptyMap()

    /** U1567: an explicit user category choice is never reset by late schema hydration. */
    private var userSelectedCategory = false
    private val schemaCache = SwrCache<String, ConfigSchemaResponse>(maxCapacity = 10)
    private val defaultsCache = SwrCache<String, Map<String, JsonElement>>(maxCapacity = 10)
    private var loadJob: Job? = null
    private var loadGeneration: Long = 0L

    init {
        // Scope transitions are driven by ProfileSwitchCoordinator (profile switch and
        // connection switch). An additional AuthManager.dataScopeFlow collector would
        // double-fire on the same transition and issue a duplicate loadAll().
        viewModelScope.launch {
            ProfileSwitchCoordinator.switched.collect {
                onDataScopeChanged()
            }
        }
        viewModelScope.launch {
            ProfileSwitchCoordinator.connectionSwitched.collect {
                onDataScopeChanged()
            }
        }
        loadAll()
    }

    private fun captureRequestIdentity(): RequestIdentity =
        RequestIdentity(
            scope = runCatching { AuthManager.currentDataScope() }.getOrNull(),
            profile = runCatching { AuthManager.activeProfileId.value }.getOrNull(),
            service = ApiClient.hermesApi,
        )

    private fun RequestIdentity.isStillActive(): Boolean {
        val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        if (scope != null && currentScope != scope) return false
        val currentProfile = runCatching { AuthManager.activeProfileId.value }.getOrNull()
        if (profile != currentProfile) return false
        return service === ApiClient.hermesApi
    }

    private fun objectFieldKeys(schema: ConfigSchemaResponse?): Set<String> =
        schema
            ?.fields
            ?.filterValues { it.type == "object" }
            ?.keys
            .orEmpty()

    private fun resolveActiveCategory(
        currentCategory: String,
        schema: ConfigSchemaResponse?,
        uncoveredPaths: List<String>,
    ): String {
        val categories = orderedCategories(schema, uncoveredPaths).map { it.id }
        return when {
            userSelectedCategory && currentCategory.isNotBlank() -> currentCategory
            currentCategory.isNotBlank() && (categories.isEmpty() || currentCategory in categories) -> currentCategory
            categories.isNotEmpty() -> categories.first()
            else -> currentCategory
        }
    }

    private fun onDataScopeChanged() {
        pendingChanges.clear()
        rawConfig = null
        rawDefaults = null
        originalValues = emptyMap()
        userSelectedCategory = false
        _uiState.update {
            it.copy(
                values = null,
                schema = null,
                defaults = null,
                uncoveredPaths = emptyList(),
                issues = emptyList(),
                path = null,
                yamlText = null,
                yamlOriginalText = null,
                modifiedKeys = emptySet(),
                isSchemaLoading = false,
                isSaving = false,
                yamlIsSaving = false,
                yamlIsLoading = false,
                errorMessage = null,
            )
        }
        // A scope switch must load the new context. The scoped caches mean this paints the
        // new scope's own entry instantly when one exists, then revalidates in the background.
        loadAll()
    }

    fun loadAll(forceRefresh: Boolean = false) {
        val identity = captureRequestIdentity()
        val scopeKey = identity.scope?.inMemoryKey("schema") ?: ""
        if (forceRefresh && scopeKey.isNotBlank()) {
            schemaCache.remove(scopeKey)
            defaultsCache.remove(scopeKey)
        }
        val cachedSchema = if (scopeKey.isNotBlank()) schemaCache.get(scopeKey) else null
        val cachedDefaults = if (scopeKey.isNotBlank()) defaultsCache.get(scopeKey) else null
        val hasCachedData = _uiState.value.values != null
        _uiState.update {
            it.copy(
                isLoading = !hasCachedData,
                isSchemaLoading = cachedSchema == null && it.schema == null,
                errorMessage = if (!hasCachedData) null else it.errorMessage,
            )
        }

        loadJob?.cancel()
        val currentGeneration = ++loadGeneration

        fun isCurrent(): Boolean = currentGeneration == loadGeneration && identity.isStillActive()

        loadJob =
            viewModelScope.launch {
                try {
                    runLoadPipeline(
                        identity = identity,
                        scopeKey = scopeKey,
                        cachedSchema = cachedSchema,
                        cachedDefaults = cachedDefaults,
                        hasCachedData = hasCachedData,
                        isCurrent = ::isCurrent,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isCurrent()) {
                        handleUnexpectedLoadError(hasCachedData, e)
                    }
                }
            }
    }

    private suspend fun runLoadPipeline(
        identity: RequestIdentity,
        scopeKey: String,
        cachedSchema: ConfigSchemaResponse?,
        cachedDefaults: Map<String, JsonElement>?,
        hasCachedData: Boolean,
        isCurrent: () -> Boolean,
    ) = coroutineScope {
        val configDeferred = async(ioDispatcher) { safeApiRead { identity.service.getConfig() } }
        val schemaDeferred =
            if (cachedSchema == null) {
                async(ioDispatcher) { safeApiRead { identity.service.getConfigSchema() } }
            } else {
                null
            }
        val defaultsDeferred =
            if (cachedDefaults == null) {
                async(ioDispatcher) { safeApiRead { identity.service.getConfigDefaults() } }
            } else {
                null
            }
        val issuesDeferred = async(ioDispatcher) { safeApiRead { identity.service.getConfigIssues() } }

        val configResult = configDeferred.await()
        if (!isCurrent()) return@coroutineScope

        if (configResult is NetworkResult.Success) {
            publishConfigValues(configResult.data, cachedSchema, cachedDefaults)
        } else {
            publishConfigError(configResult, hasCachedData)
            return@coroutineScope
        }

        val schemaResult = schemaDeferred?.await()
        val defaultsResult = defaultsDeferred?.await()
        val issuesResult = issuesDeferred.await()
        if (!isCurrent()) return@coroutineScope

        publishOptionalMetadata(
            scopeKey = scopeKey,
            cachedSchema = cachedSchema,
            cachedDefaults = cachedDefaults,
            schemaResult = schemaResult,
            defaultsResult = defaultsResult,
            issuesResult = issuesResult,
        )
    }

    private fun publishConfigValues(
        configData: Map<String, JsonElement>,
        cachedSchema: ConfigSchemaResponse?,
        cachedDefaults: Map<String, JsonElement>?,
    ) {
        rawConfig = configData
        _uiState.update { state ->
            val effectiveSchema = state.schema ?: cachedSchema
            val effectiveDefaults = state.defaults ?: cachedDefaults
            val flattened = flattenConfig(configData, objectFieldKeys(effectiveSchema))
            originalValues = flattened
            val mergedValues =
                if (pendingChanges.isNotEmpty()) {
                    flattened.toMutableMap().apply { putAll(pendingChanges) }
                } else {
                    flattened
                }
            val uncovered = collectUncoveredPaths(mergedValues, effectiveSchema?.fields?.keys.orEmpty())
            state.copy(
                isLoading = false,
                isSchemaLoading = effectiveSchema == null && state.isSchemaLoading,
                values = mergedValues,
                schema = effectiveSchema,
                defaults = effectiveDefaults,
                uncoveredPaths = uncovered,
                activeCategory = resolveActiveCategory(state.activeCategory, effectiveSchema, uncovered),
                errorMessage = null,
            )
        }
    }

    private fun publishConfigError(
        configResult: NetworkResult<Map<String, JsonElement>>,
        hasCachedData: Boolean,
    ) {
        val errorMsg = (configResult as? NetworkResult.Failure)?.error?.message ?: "Unknown error"
        if (!hasCachedData && _uiState.value.values == null) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isSchemaLoading = false,
                    errorMessage = "Failed to load config: $errorMsg",
                )
            }
        } else {
            // Keep the last good values visible, but never present the refresh as a success.
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isSchemaLoading = false,
                    errorMessage = "Failed to refresh config: $errorMsg",
                    toastIsError = true,
                    toastRes = R.string.config_refresh_failed,
                    toastArgs = listOf(errorMsg),
                )
            }
        }
    }

    private fun publishOptionalMetadata(
        scopeKey: String,
        cachedSchema: ConfigSchemaResponse?,
        cachedDefaults: Map<String, JsonElement>?,
        schemaResult: NetworkResult<ConfigSchemaResponse>?,
        defaultsResult: NetworkResult<Map<String, JsonElement>>?,
        issuesResult: NetworkResult<com.m57.hermescontrol.data.model.ConfigIssuesResponse>,
    ) {
        val newSchema = (schemaResult as? NetworkResult.Success)?.data
        if (newSchema != null && scopeKey.isNotBlank()) {
            schemaCache.put(scopeKey, newSchema)
        }
        val schema = newSchema ?: cachedSchema

        val fetchedRawDefaults = (defaultsResult as? NetworkResult.Success)?.data
        if (fetchedRawDefaults != null) {
            rawDefaults = fetchedRawDefaults
        }
        val effectiveObjKeys = objectFieldKeys(schema ?: _uiState.value.schema)
        val newDefaults =
            rawDefaults?.let { flattenConfig(it, effectiveObjKeys) }
        if (newDefaults != null && scopeKey.isNotBlank()) {
            defaultsCache.put(scopeKey, newDefaults)
        }
        val defaults = newDefaults ?: cachedDefaults
        val issues = (issuesResult as? NetworkResult.Success)?.data?.issues

        _uiState.update { state ->
            val effectiveSchema = schema ?: state.schema
            val effectiveDefaults = defaults ?: state.defaults
            val objKeys = objectFieldKeys(effectiveSchema)
            val snapshot = rawConfig
            val rehydratedValues =
                if (objKeys.isNotEmpty() && snapshot != null) {
                    val flattened = flattenConfig(snapshot, objKeys)
                    originalValues = flattened
                    if (pendingChanges.isNotEmpty()) {
                        flattened.toMutableMap().apply { putAll(pendingChanges) }
                    } else {
                        flattened
                    }
                } else {
                    state.values
                }
            val currentValues = rehydratedValues ?: emptyMap()
            val uncovered = collectUncoveredPaths(currentValues, effectiveSchema?.fields?.keys.orEmpty())
            state.copy(
                isSchemaLoading = false,
                values = rehydratedValues ?: state.values,
                schema = effectiveSchema,
                defaults = effectiveDefaults,
                uncoveredPaths = uncovered,
                issues = issues ?: state.issues,
                activeCategory = resolveActiveCategory(state.activeCategory, effectiveSchema, uncovered),
            )
        }
    }

    private fun handleUnexpectedLoadError(
        hasCachedData: Boolean,
        e: Exception,
    ) {
        if (!hasCachedData && _uiState.value.values == null) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isSchemaLoading = false,
                    errorMessage = "Failed to load config: ${e.message}",
                )
            }
        } else {
            _uiState.update { it.copy(isLoading = false, isSchemaLoading = false) }
        }
    }

    private fun applyPendingValue(
        key: String,
        value: JsonElement,
    ) {
        if (originalValues.containsKey(key) && originalValues[key] == value) {
            pendingChanges.remove(key)
        } else {
            pendingChanges[key] = value
        }
        _uiState.update {
            it.copy(
                values = it.values?.toMutableMap()?.apply { this[key] = value },
                modifiedKeys = pendingChanges.keys.toSet(),
            )
        }
    }

    fun updateField(
        key: String,
        value: JsonElement,
    ) {
        applyPendingValue(key, value)
    }

    /** Reset ONE field to its default value (pending until Save). */
    fun resetField(key: String) {
        val defaultVal = _uiState.value.defaults?.get(key) ?: return
        applyPendingValue(key, defaultVal)
    }

    /** Clear a clearable field to blank (e.g. timezone -> system default). */
    fun clearField(key: String) {
        applyPendingValue(key, JsonPrimitive(""))
    }

    /** Discard all unsaved form changes and restore the last loaded server snapshot. */
    fun discardChanges() {
        if (pendingChanges.isEmpty()) return
        pendingChanges.clear()
        _uiState.update { state ->
            val restored = originalValues.ifEmpty { state.values ?: emptyMap() }
            state.copy(
                values = restored,
                uncoveredPaths =
                    collectUncoveredPaths(
                        restored,
                        state.schema
                            ?.fields
                            ?.keys
                            .orEmpty(),
                    ),
                modifiedKeys = emptySet(),
            )
        }
    }

    fun setActiveCategory(category: String) {
        userSelectedCategory = true
        _uiState.update { it.copy(activeCategory = category) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleYamlMode() {
        val current = _uiState.value
        if (current.yamlMode) {
            _uiState.update {
                it.copy(
                    yamlMode = false,
                    yamlText = null,
                    yamlOriginalText = null,
                    yamlIsLoading = false,
                )
            }
        } else {
            _uiState.update { it.copy(yamlMode = true, yamlIsLoading = true) }
            fetchRawYaml()
        }
    }

    fun reloadYaml() {
        if (!_uiState.value.yamlMode) return
        _uiState.update { it.copy(yamlIsLoading = true) }
        fetchRawYaml()
    }

    fun discardYamlChanges() {
        _uiState.update { state ->
            state.copy(yamlText = state.yamlOriginalText ?: state.yamlText)
        }
    }

    private fun fetchRawYaml() {
        val identity = captureRequestIdentity()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { safeApiRead { identity.service.getRawConfig() } }
            if (!identity.isStillActive()) return@launch

            when (result) {
                is NetworkResult.Success -> {
                    val raw = result.data.yaml ?: ""
                    _uiState.update {
                        it.copy(
                            yamlIsLoading = false,
                            yamlText = raw,
                            yamlOriginalText = raw,
                            path = result.data.path ?: it.path,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            yamlIsLoading = false,
                            toastIsError = true,
                            toastRes = R.string.config_yaml_load_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun setYamlText(text: String) {
        _uiState.update { it.copy(yamlText = text) }
    }

    fun saveConfig() {
        if (pendingChanges.isEmpty()) return
        val identity = captureRequestIdentity()
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val changeset = buildChangeset(pendingChanges)
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { identity.service.updateConfig(ConfigUpdateRequest(config = changeset)) }
                }
            if (!identity.isStillActive()) return@launch

            when (result) {
                is NetworkResult.Success -> {
                    pendingChanges.clear()
                    refreshAfterSave(
                        identity = identity,
                        toastRes = R.string.config_saved,
                        isYamlSave = false,
                    )
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            toastIsError = true,
                            toastRes = R.string.config_save_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun saveYamlConfig() {
        val yamlText = _uiState.value.yamlText ?: return
        val identity = captureRequestIdentity()
        _uiState.update { it.copy(yamlIsSaving = true) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { identity.service.updateRawConfig(UpdateRawConfigRequest(yaml_text = yamlText)) }
                }
            if (!identity.isStillActive()) return@launch

            when (result) {
                is NetworkResult.Success -> {
                    pendingChanges.clear()
                    refreshAfterSave(
                        identity = identity,
                        toastRes = R.string.config_yaml_saved,
                        isYamlSave = true,
                        savedYamlText = yamlText,
                    )
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            yamlIsSaving = false,
                            toastIsError = true,
                            toastRes = R.string.config_yaml_save_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    private suspend fun refreshAfterSave(
        identity: RequestIdentity,
        toastRes: Int,
        isYamlSave: Boolean,
        savedYamlText: String? = null,
    ) = coroutineScope {
        val configDeferred = async(ioDispatcher) { safeApiRead { identity.service.getConfig() } }
        val issuesDeferred = async(ioDispatcher) { safeApiRead { identity.service.getConfigIssues() } }
        val configResult = configDeferred.await()
        val issuesResult = issuesDeferred.await()
        if (!identity.isStillActive()) return@coroutineScope

        val refreshedIssues = (issuesResult as? NetworkResult.Success)?.data?.issues
        _uiState.update { state ->
            val objKeys = objectFieldKeys(state.schema)
            val refreshedValues =
                (configResult as? NetworkResult.Success)?.data?.let { raw ->
                    rawConfig = raw
                    flattenConfig(raw, objKeys).also { originalValues = it }
                } ?: state.values
            val uncovered =
                collectUncoveredPaths(
                    refreshedValues.orEmpty(),
                    state.schema
                        ?.fields
                        ?.keys
                        .orEmpty(),
                )
            state.copy(
                isSaving = if (isYamlSave) state.isSaving else false,
                yamlIsSaving = if (isYamlSave) false else state.yamlIsSaving,
                yamlOriginalText = savedYamlText ?: state.yamlOriginalText,
                values = refreshedValues,
                uncoveredPaths = uncovered,
                issues = refreshedIssues ?: state.issues,
                modifiedKeys = emptySet(),
                toastRes = toastRes,
                toastArgs = emptyList(),
                toastMessage = null,
                toastIsError = false,
            )
        }
    }

    fun resetCategoryToDefaults(category: String) {
        val state = _uiState.value
        val schema = state.schema ?: return
        val defaults = state.defaults ?: return

        val categoryFields =
            schema.fields.filter { (_, field) ->
                (field.category ?: "general") == category
            }

        var count = 0
        val updatedValues = state.values?.toMutableMap()
        for ((key, _) in categoryFields) {
            val defaultVal = defaults[key] ?: continue
            val currentVal = updatedValues?.get(key)
            if (currentVal != defaultVal) {
                if (originalValues.containsKey(key) && originalValues[key] == defaultVal) {
                    pendingChanges.remove(key)
                } else {
                    pendingChanges[key] = defaultVal
                }
                updatedValues?.set(key, defaultVal)
                count++
            }
        }
        _uiState.update { state ->
            val withResetToast =
                if (count > 0) {
                    state.copy(
                        toastRes = R.string.config_reset_fields,
                        toastArgs = listOf(count),
                    )
                } else {
                    state
                }
            withResetToast.copy(
                values = updatedValues ?: state.values,
                modifiedKeys = pendingChanges.keys.toSet(),
            )
        }
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList(), toastIsError = false) }
    }

    /** Build a nested JSON changeset from dot-path pending changes. */
    private fun buildChangeset(changes: Map<String, JsonElement>): Map<String, JsonElement> {
        val root = mutableMapOf<String, Any>()
        for ((dotPath, value) in changes) {
            val parts = dotPath.split(".")
            var current = root
            for (i in 0 until parts.size - 1) {
                val key = parts[i]
                val existing = current[key]
                if (existing !is MutableMap<*, *>) {
                    val newMap = mutableMapOf<String, Any>()
                    current[key] = newMap
                    current = newMap
                } else {
                    @Suppress("UNCHECKED_CAST")
                    current = existing as MutableMap<String, Any>
                }
            }
            current[parts.last()] = value
        }

        fun toJsonObject(map: Map<String, Any>): Map<String, JsonElement> =
            map.mapValues { (_, v) ->
                if (v is Map<*, *>) {
                    @Suppress("UNCHECKED_CAST")
                    JsonObject(toJsonObject(v as Map<String, Any>))
                } else {
                    v as JsonElement
                }
            }

        return toJsonObject(root)
    }
}
