package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.McpServer
import com.m57.hermescontrol.data.model.McpServerToggleRequest
import com.m57.hermescontrol.data.model.Toolset
import com.m57.hermescontrol.data.model.ToolsetToggleRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Quick-toggle state for toolsets and MCP servers, opened from the chat
 * overflow menu. Toolsets and MCP `enabled` flags are profile-wide, not
 * per-session, so toggling here changes the active profile's tool surface
 * for the conversation.
 *
 * Visibility is owned by [ChatScreen] through its `showMcpToggle` state; this
 * delegate only owns the data plus the load/toggle operations.
 */
data class McpQuickToggleUiState(
    val isLoading: Boolean = false,
    val toolsets: List<Toolset> = emptyList(),
    val mcpServers: List<McpServer> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * Owns loading and optimistic toggling of toolsets and MCP servers for the
 * chat quick-toggle sheet. Mirrors [com.m57.hermescontrol.ui.toolsets.ToolsetsViewModel]
 * and [com.m57.hermescontrol.ui.mcp.McpServersViewModel]: optimistic update,
 * rollback on failure, scope fencing so a reconnect cannot publish stale rows.
 */
class ChatMcpDelegate(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
) {
    private val _state = MutableStateFlow(McpQuickToggleUiState())
    val state: StateFlow<McpQuickToggleUiState> = _state.asStateFlow()

    fun open() {
        _state.update { it.copy(errorMessage = null) }
        load()
    }

    fun toggleToolset(toolset: Toolset) {
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val originalEnabled = toolset.enabled
        val targetEnabled = !originalEnabled
        setToolsetEnabled(toolset.name, targetEnabled)
        scope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall {
                        ApiClient.hermesApi.toggleToolset(toolset.name, ToolsetToggleRequest(targetEnabled))
                    }
                }
            if (requestScope != null && runCatching { AuthManager.currentDataScope() }.getOrNull() != requestScope) {
                clearScopeOwnedState()
                return@launch
            }
            if (result is NetworkResult.Failure) {
                setToolsetEnabled(toolset.name, originalEnabled)
                _state.update { it.copy(errorMessage = "Failed to toggle toolset: ${result.error.message}") }
            }
        }
    }

    fun toggleMcpServer(server: McpServer) {
        // Re-check ownership against the current list (not the row's snapshot) so a
        // stale callback cannot toggle a server that became plugin-owned meanwhile.
        val current = _state.value.mcpServers.firstOrNull { it.name == server.name }
        if (current == null || current.isPluginOwned) return
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val originalEnabled = current.enabled
        val targetEnabled = !originalEnabled
        setMcpServerEnabled(current.name, targetEnabled)
        scope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall {
                        ApiClient.hermesApi.toggleMcpServer(current.name, McpServerToggleRequest(targetEnabled))
                    }
                }
            if (requestScope != null && runCatching { AuthManager.currentDataScope() }.getOrNull() != requestScope) {
                clearScopeOwnedState()
                return@launch
            }
            if (result is NetworkResult.Failure) {
                setMcpServerEnabled(current.name, originalEnabled)
                _state.update { it.copy(errorMessage = "Failed to toggle server: ${result.error.message}") }
            }
        }
    }

    private fun load() {
        if (_state.value.isLoading) return
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        _state.update { it.copy(isLoading = true) }
        scope.launch {
            val toolsetsDeferred = async(ioDispatcher) { safeApiRead { ApiClient.hermesApi.getToolsets() } }
            val serversDeferred = async(ioDispatcher) { safeApiRead { ApiClient.hermesApi.getMcpServers() } }
            val toolsetsResult = toolsetsDeferred.await()
            val serversResult = serversDeferred.await()
            if (requestScope != null && runCatching { AuthManager.currentDataScope() }.getOrNull() != requestScope) {
                clearScopeOwnedState()
                return@launch
            }
            val toolsets =
                when (toolsetsResult) {
                    is NetworkResult.Success -> toolsetsResult.data.orEmpty()
                    is NetworkResult.Failure -> emptyList()
                }
            val servers =
                when (serversResult) {
                    is NetworkResult.Success -> serversResult.data.servers.orEmpty()
                    is NetworkResult.Failure -> emptyList()
                }
            val error =
                when {
                    toolsetsResult is NetworkResult.Failure -> {
                        "Failed to load toolsets: ${toolsetsResult.error.message}"
                    }

                    serversResult is NetworkResult.Failure -> {
                        "Failed to load MCP servers: ${serversResult.error.message}"
                    }

                    else -> {
                        null
                    }
                }
            _state.update {
                it.copy(isLoading = false, toolsets = toolsets, mcpServers = servers, errorMessage = error)
            }
        }
    }

    /** Drops all data owned by the previous connection/profile scope. */
    private fun clearScopeOwnedState() {
        _state.update {
            it.copy(isLoading = false, toolsets = emptyList(), mcpServers = emptyList(), errorMessage = null)
        }
    }

    private fun setToolsetEnabled(
        name: String,
        enabled: Boolean,
    ) {
        _state.update { s ->
            s.copy(toolsets = s.toolsets.map { if (it.name == name) it.copy(enabled = enabled) else it })
        }
    }

    private fun setMcpServerEnabled(
        name: String,
        enabled: Boolean,
    ) {
        _state.update { s ->
            s.copy(mcpServers = s.mcpServers.map { if (it.name == name) it.copy(enabled = enabled) else it })
        }
    }
}
