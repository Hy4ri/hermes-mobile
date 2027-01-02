package com.m57.hermescontrol.ui.keys

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.SwrCache
import com.m57.hermescontrol.data.model.EnvVarConfig
import com.m57.hermescontrol.data.model.EnvVarDeleteRequest
import com.m57.hermescontrol.data.model.EnvVarRevealRequest
import com.m57.hermescontrol.data.model.EnvVarUpdate
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.ui.common.ToastHost
import com.m57.hermescontrol.ui.common.safeLaunchLoad
import com.m57.hermescontrol.ui.common.safeLaunchSwrLoad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CategorySection(
    val name: String,
    val vars: Map<String, EnvVarConfig>,
    val expanded: Boolean,
)

data class KeysUiState(
    val isLoading: Boolean = false,
    val categories: List<CategorySection> = emptyList(),
    val revealedValues: Map<String, String> = emptyMap(),
    val newKeyName: String = "",
    val newKeyValue: String = "",
    val isAddingKey: Boolean = false,
    val showAddDialog: Boolean = false,
    val deleteTargetKey: String? = null,
    val deletingKeys: Set<String> = emptySet(),
    val keysChanged: Boolean = false,
    val isRestartingGateway: Boolean = false,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
)

private val CATEGORY_ORDER =
    listOf(
        "LLM Providers",
        "Tool API Keys",
        "Messaging Platforms",
        "Agent Settings",
    )

class KeysViewModel :
    ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(KeysUiState())
    val uiState: StateFlow<KeysUiState> = _uiState.asStateFlow()

    private val keysCache = SwrCache<String, Map<String, EnvVarConfig>>()

    fun clearScopeOwnedState() {
        _uiState.update {
            it.copy(
                isLoading = false,
                categories = emptyList(),
                revealedValues = emptyMap(),
                errorMessage = null,
            )
        }
    }

    private fun buildCategoryList(
        envVars: Map<String, EnvVarConfig>,
        expandedCategories: Set<String> =
            _uiState.value.categories
                .map { it.name }
                .toSet(),
    ): List<CategorySection> {
        // Group by category, uncategorized go to "Other"
        val grouped = mutableMapOf<String, MutableMap<String, EnvVarConfig>>()
        envVars.forEach { (key, config) ->
            val category = config.category?.ifBlank { null } ?: "Other"
            grouped.getOrPut(category) { mutableMapOf() }[key] = config
        }

        // Sort categories: known order first, then alphabetically
        val knownCategories = CATEGORY_ORDER.filter { it in grouped }
        val otherCategories = (grouped.keys - CATEGORY_ORDER.toSet()).sorted()

        return (knownCategories + otherCategories).map { name ->
            val currentExpanded =
                if (expandedCategories.isEmpty()) {
                    // First load — expand all by default
                    true
                } else {
                    name in expandedCategories
                }
            CategorySection(
                name = name,
                vars = grouped[name] ?: emptyMap(),
                expanded = currentExpanded,
            )
        }
    }

    fun loadKeys(forceRefresh: Boolean = false) {
        safeLaunchSwrLoad(
            cache = keysCache,
            forceRefresh = forceRefresh,
            onCacheHit = { envVars ->
                val currentCategories = _uiState.value.categories
                val expandedCategories = currentCategories.map { it.name to it.expanded }.toMap()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        categories = buildCategoryList(envVars, expandedCategories.keys),
                        errorMessage = null,
                    )
                }
            },
            apiCall = { safeApiRead { ApiClient.hermesApi.getEnvVars() } },
            onStart = { _uiState.update { it.copy(isLoading = true, errorMessage = null) } },
            onSuccess = { data ->
                val envVars = data.orEmpty()
                val currentCategories = _uiState.value.categories
                val expandedCategories = currentCategories.map { it.name to it.expanded }.toMap()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        categories = buildCategoryList(envVars, expandedCategories.keys),
                    )
                }
            },
            onError = { errorMsg ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Failed to load keys: $errorMsg",
                    )
                }
            },
        )
    }

    fun toggleCategory(category: String) {
        _uiState.update { state ->
            state.copy(
                categories =
                    state.categories.map { section ->
                        if (section.name == category) {
                            section.copy(expanded = !section.expanded)
                        } else {
                            section
                        }
                    },
            )
        }
    }

    fun openAddDialog() {
        _uiState.update { it.copy(showAddDialog = true) }
    }

    fun dismissAddDialog() {
        _uiState.update {
            it.copy(
                showAddDialog = false,
                newKeyName = "",
                newKeyValue = "",
            )
        }
    }

    fun setNewKeyName(name: String) {
        _uiState.update { it.copy(newKeyName = name) }
    }

    fun setNewKeyValue(value: String) {
        _uiState.update { it.copy(newKeyValue = value) }
    }

    fun addKey() {
        val key = _uiState.value.newKeyName.trim()
        val value = _uiState.value.newKeyValue.trim()
        if (key.isBlank() || value.isBlank()) {
            _uiState.update { it.copy(toastRes = R.string.keys_key_value_required) }
            return
        }

        _uiState.update { it.copy(isAddingKey = true) }
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall { ApiClient.hermesApi.updateEnvVar(EnvVarUpdate(key, value)) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isAddingKey = false,
                            showAddDialog = false,
                            newKeyName = "",
                            newKeyValue = "",
                            keysChanged = true,
                            toastRes = R.string.keys_added,
                        )
                    }
                    loadKeys(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isAddingKey = false,
                            toastRes = R.string.keys_add_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun requestDeleteKey(key: String) {
        _uiState.update { it.copy(deleteTargetKey = key) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(deleteTargetKey = null) }
    }

    fun confirmDeleteKey() {
        val key = _uiState.value.deleteTargetKey ?: return
        _uiState.update { it.copy(deleteTargetKey = null) }
        deleteKey(key)
    }

    private fun deleteKey(key: String) {
        _uiState.update { it.copy(deletingKeys = it.deletingKeys + key) }
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall { ApiClient.hermesApi.deleteEnvVar(EnvVarDeleteRequest(key)) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            deletingKeys = it.deletingKeys - key,
                            keysChanged = true,
                            toastRes = R.string.keys_deleted,
                        )
                    }
                    loadKeys(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            deletingKeys = it.deletingKeys - key,
                            toastRes = R.string.keys_delete_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun revealKey(key: String) {
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall { ApiClient.hermesApi.revealEnvVar(EnvVarRevealRequest(key)) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    val body = result.data
                    _uiState.update { state ->
                        state.copy(
                            revealedValues = state.revealedValues + (body.key to body.value),
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.keys_reveal_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun hideKey(key: String) {
        _uiState.update { state ->
            state.copy(
                revealedValues = state.revealedValues.toMutableMap().apply { remove(key) },
            )
        }
    }

    fun updateKey(
        key: String,
        value: String,
    ) {
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall { ApiClient.hermesApi.updateEnvVar(EnvVarUpdate(key, value)) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(keysChanged = true, toastRes = R.string.keys_updated) }
                    loadKeys(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.keys_update_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message, toastRes = 0, toastArgs = emptyList()) }
    }

    fun restartGateway() {
        _uiState.update { it.copy(isRestartingGateway = true) }
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall { ApiClient.hermesApi.restartGateway() }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isRestartingGateway = false,
                            keysChanged = false,
                            toastRes = R.string.keys_gateway_restart_initiated,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isRestartingGateway = false,
                            toastRes = R.string.keys_gateway_restart_failed,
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
}
