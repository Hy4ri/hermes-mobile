package com.m57.hermescontrol.ui.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.ProfileAvatarAssets
import com.m57.hermescontrol.data.ws.contract.HermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.ProfilesGetAssetParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Agent (server-side profile) list and switching for the navigation drawer
 * header popup. Owns the same load/switch flow the chat top bar used before
 * the switcher moved into the drawer, including the profile-lock guard:
 * while the device is locked to one profile, no other agent may become active.
 */
class AgentSwitcherViewModel(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val rpcCaller: TypedRpcCaller = HermesRpcCaller,
) : ViewModel() {
    private val _agentProfiles = MutableStateFlow<List<ProfileInfo>>(emptyList())
    val agentProfiles: StateFlow<List<ProfileInfo>> = _agentProfiles.asStateFlow()

    private val _agentSwitchLoading = MutableStateFlow(false)
    val agentSwitchLoading: StateFlow<Boolean> = _agentSwitchLoading.asStateFlow()

    private val _switchError = MutableStateFlow<String?>(null)
    val switchError: StateFlow<String?> = _switchError.asStateFlow()

    /** Loads the Hermes profiles (agents) shown in the drawer switcher popup. */
    fun loadAgents() {
        if (_agentSwitchLoading.value) return
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        _agentSwitchLoading.value = true
        // Clear first so a connection switch never shows the previous server's agents.
        _agentProfiles.value = emptyList()
        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) { safeApiRead { ApiClient.hermesApi.getProfiles() } }
                // A connection switch raced this load; drop the stale list. The
                // drawer reloads on the next open (empty list triggers a load).
                if (runCatching { AuthManager.currentDataScope() }.getOrNull() != requestScope) return@launch
                if (result is NetworkResult.Success) {
                    // Match the profiles screen: user-hidden and bot-hidden profiles stay out.
                    val hidden = AuthManager.getHiddenProfiles().toSet()
                    val visible = result.data.profiles.filter { it.name !in hidden && !it.isHidden }
                    // #2040: attach gateway-stored avatars (profiles.get_asset) for the drawer header/menu.
                    _agentProfiles.value =
                        withContext(ioDispatcher) {
                            ProfileAvatarAssets.enrich(visible) { name -> fetchServerAvatar(name) }
                        }
                }
            } finally {
                _agentSwitchLoading.value = false
            }
        }
    }

    /**
     * Switches the active Hermes agent to [name] via
     * [ProfileSwitchCoordinator.switchProfile], which re-scopes the connection
     * and opens a fresh session. Failures surface on [switchError].
     */
    fun onAgentSelected(name: String) {
        val active =
            AuthManager.activeProfileId.value?.takeIf { it.isNotBlank() }
                ?: AuthManager.DEFAULT_PROFILE_ID
        // Re-selecting the active agent must not wipe the conversation via a redundant switch.
        if (name.isBlank() || _agentSwitchLoading.value || name == active) return
        if (!ProfileLock.allowsActiveProfile(name)) return
        _agentSwitchLoading.value = true
        viewModelScope.launch {
            try {
                // switchProfile self-dispatches its blocking reconnect to ioDispatcher.
                val result = ProfileSwitchCoordinator.switchProfile(name)
                if (result is NetworkResult.Failure) {
                    _switchError.value = "Failed to switch agent: ${result.error.message}"
                }
            } finally {
                _agentSwitchLoading.value = false
            }
        }
    }

    private suspend fun fetchServerAvatar(name: String): String? {
        val result =
            rpcCaller.call(
                RpcMethods.PROFILES_GET_ASSET,
                ProfilesGetAssetParams(name = name, asset = "avatar"),
            )
        return ProfileAvatarAssets.dataUrlOrNull(result.found, result.mime, result.size, result.data)
    }

    fun clearSwitchError() {
        _switchError.value = null
    }
}
