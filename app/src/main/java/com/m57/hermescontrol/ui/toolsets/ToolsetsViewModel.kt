package com.m57.hermescontrol.ui.toolsets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.SwrCache
import com.m57.hermescontrol.data.model.Toolset
import com.m57.hermescontrol.data.model.ToolsetToggleRequest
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

data class ToolsetsUiState(
    val isLoading: Boolean = false,
    val toolsets: List<Toolset> = emptyList(),
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
)

class ToolsetsViewModel :
    ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(ToolsetsUiState())
    val uiState: StateFlow<ToolsetsUiState> = _uiState.asStateFlow()

    private val toolsetsCache = SwrCache<String, List<Toolset>>()

    fun clearScopeOwnedState() {
        _uiState.update { it.copy(isLoading = false, toolsets = emptyList(), errorMessage = null) }
    }

    fun loadToolsets(forceRefresh: Boolean = false) {
        safeLaunchSwrLoad(
            cache = toolsetsCache,
            forceRefresh = forceRefresh,
            onCacheHit = { cached ->
                _uiState.update { it.copy(isLoading = false, toolsets = cached, errorMessage = null) }
            },
            apiCall = { safeApiRead { ApiClient.hermesApi.getToolsets() } },
            onStart = { _uiState.update { it.copy(isLoading = true, errorMessage = null) } },
            onSuccess = { data ->
                _uiState.update { it.copy(isLoading = false, toolsets = data.orEmpty()) }
            },
            onError = { errorMsg ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Failed to load toolsets: $errorMsg",
                    )
                }
            },
        )
    }

    fun toggleToolset(toolset: Toolset) {
        val originalEnabled = toolset.enabled
        val targetEnabled = !originalEnabled
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()

        // Optimistic UI update
        _uiState.update { state ->
            state.copy(
                toolsets =
                    state.toolsets.map {
                        if (it.name == toolset.name) it.copy(enabled = targetEnabled) else it
                    },
            )
        }

        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    safeApiCall { ApiClient.hermesApi.toggleToolset(toolset.name, ToolsetToggleRequest(targetEnabled)) }
                }
            val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
            if (requestScope != null && currentScope != requestScope) return@launch
            if (result is NetworkResult.Success) {
                val updated = _uiState.value.toolsets
                if (requestScope != null) {
                    toolsetsCache.put(requestScope.scopedKey("default"), updated)
                }
            } else if (result is NetworkResult.Failure) {
                revertToggle(
                    toolset.name,
                    originalEnabled,
                    R.string.toolsets_toggle_failed,
                    listOf(result.error.message),
                )
                val reverted = _uiState.value.toolsets
                if (requestScope != null) {
                    toolsetsCache.put(requestScope.scopedKey("default"), reverted)
                }
            }
        }
    }

    private fun revertToggle(
        name: String,
        originalEnabled: Boolean,
        toastRes: Int,
        toastArgs: List<Any>,
    ) {
        _uiState.update { state ->
            state.copy(
                toolsets =
                    state.toolsets.map {
                        if (it.name == name) it.copy(enabled = originalEnabled) else it
                    },
                toastRes = toastRes,
                toastArgs = toastArgs,
            )
        }
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }
}
