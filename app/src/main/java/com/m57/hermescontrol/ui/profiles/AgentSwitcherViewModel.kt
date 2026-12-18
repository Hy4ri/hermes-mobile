package com.m57.hermescontrol.ui.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.CreateProfileRequest
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.ProfileAvatarAssets
import com.m57.hermescontrol.data.ws.contract.HermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.ProfilesGetAssetParams
import com.m57.hermescontrol.data.ws.contract.ProfilesListParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.decodeFromJsonElement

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

    /** Every profile name on the server, hidden ones included, so a new bot never takes one. */
    private var allProfileNames: List<String> = emptyList()

    private val _loadFailed = MutableStateFlow(false)
    val loadFailed = _loadFailed.asStateFlow()

    private val _creating = MutableStateFlow(false)
    val creating: StateFlow<Boolean> = _creating.asStateFlow()

    private val _openedProfile = MutableStateFlow<String?>(null)
    val openedProfile = _openedProfile.asStateFlow()

    fun consumeOpenedProfile() {
        _openedProfile.value = null
    }

    private val _switchError = MutableStateFlow<String?>(null)
    val switchError: StateFlow<String?> = _switchError.asStateFlow()

    /** Loads the Hermes profiles (agents) shown in the drawer switcher popup. */
    fun loadAgents() {
        if (_agentSwitchLoading.value || _creating.value) return
        _loadFailed.value = false
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        _agentSwitchLoading.value = true
        // The phone scopes this ViewModel to a gateway. Keep rows visible during refresh.
        viewModelScope.launch {
            try {
                // WS profiles.list first: REST /api/profiles carries no has_avatar (#2040),
                // so the REST-only load could never trigger the server-avatar enrichment
                // below. REST stays as the fallback when the socket is unavailable.
                val profiles =
                    withContext(ioDispatcher) {
                        var wsProfiles: List<ProfileInfo> = emptyList()
                        try {
                            val el = rpcCaller.call(RpcMethods.PROFILES_LIST, ProfilesListParams)
                            if (el !is JsonNull) {
                                wsProfiles =
                                    OkHttpProvider.json
                                        .decodeFromJsonElement<ProfilesResponse>(el)
                                        .profiles
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Fall back to REST below.
                        }
                        if (wsProfiles.isNotEmpty()) {
                            wsProfiles
                        } else {
                            val result = safeApiRead { ApiClient.hermesApi.getProfiles() }
                            (result as? NetworkResult.Success)?.data?.profiles
                        }
                    }
                // A connection switch raced this load; drop the stale list. The
                // drawer reloads on the next open (empty list triggers a load).
                if (runCatching { AuthManager.currentDataScope() }.getOrNull() != requestScope) return@launch
                if (profiles == null) {
                    _loadFailed.value = true
                } else {
                    allProfileNames = profiles.map { it.name }
                    // Match the profiles screen: user-hidden and bot-hidden profiles stay out.
                    val hidden = AuthManager.getHiddenProfiles().toSet()
                    val visible = profiles.filter { it.name !in hidden && !it.isHidden }
                    // #2040: attach gateway-stored avatars (profiles.get_asset) for the drawer header/menu.
                    val enriched =
                        withContext(ioDispatcher) {
                            ProfileAvatarAssets.enrich(visible) { name -> fetchServerAvatar(name) }
                        }
                    if (AuthManager.currentDataScope() == requestScope) _agentProfiles.value = enriched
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
                } else {
                    _openedProfile.value = name
                }
            } finally {
                _agentSwitchLoading.value = false
            }
        }
    }

    internal fun nextBotProfile(
        label: String,
        source: String,
    ): String = botProfileSlug(label, allProfileNames + source)

    /**
     * Creates a bot: a new server profile named after [displayName], then switches to it. The profile
     * copies the active profile's model and keys (not its memory or sessions), so the bot can answer at
     * once while keeping its own conversation. [displayName] becomes the device-local name.
     */
    fun createAgent(
        displayName: String,
        variant: Int = 0,
    ) {
        val label = displayName.trim().take(AgentDisplayName.MAX_LENGTH)
        if (label.isEmpty() || _creating.value || _agentSwitchLoading.value) return
        val scope = AuthManager.currentDataScope() ?: return
        val source = scope.activeProfileId
        val slug = nextBotProfile(label, source)
        if (!ProfileLock.allowsActiveProfile(slug)) return
        _switchError.value = null
        _creating.value = true
        viewModelScope.launch {
            try {
                val result =
                    withContext(ioDispatcher) {
                        val request = CreateProfileRequest(name = slug, clone_from = source)
                        safeApiCall { ApiClient.hermesApi.createProfile(request) }
                    }
                if (AuthManager.currentDataScope() != scope) return@launch
                if (result is NetworkResult.Failure) {
                    _switchError.value = "Couldn't create $label: ${result.error.message}"
                    return@launch
                }
                AgentDisplayName.set(scope.connectionProfileId, slug, label)
                AgentDisplayName.setMascot(scope.connectionProfileId, slug, variant)
                allProfileNames = allProfileNames + slug
                _agentProfiles.value = _agentProfiles.value + ProfileInfo(name = slug)
                onAgentSelected(slug)
            } finally {
                _creating.value = false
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

/**
 * The server profile name for a new bot: lowercase letters, digits and dashes from [displayName], so
 * "Work stuff" becomes `work-stuff`. Names that are taken (or empty, or `default`) get a number.
 */
internal fun botProfileSlug(
    displayName: String,
    taken: Collection<String>,
): String {
    val base =
        displayName
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(BOT_SLUG_MAX)
            .trimEnd('-')
            .ifEmpty { "bot" }
    val used = taken.map { it.lowercase() }.toSet() + AuthManager.DEFAULT_PROFILE_ID
    if (base !in used) return base
    return generateSequence(2) { it + 1 }.map { "$base-$it" }.first { it !in used }
}

private const val BOT_SLUG_MAX = 32
