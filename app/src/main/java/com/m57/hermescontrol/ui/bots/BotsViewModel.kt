package com.m57.hermescontrol.ui.bots

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.BotAvatarMeta
import com.m57.hermescontrol.data.model.BotRosterMeta
import com.m57.hermescontrol.data.model.CreateProfileRequest
import com.m57.hermescontrol.data.model.GroupChatRoomMeta
import com.m57.hermescontrol.data.model.GroupChatSyncSnapshot
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.session.fetchActiveProfile
import com.m57.hermescontrol.data.ws.HermesHostedRoomsSource
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedCapabilities
import com.m57.hermescontrol.data.ws.HostedRoom
import com.m57.hermescontrol.data.ws.HostedRoomsSource
import com.m57.hermescontrol.data.ws.ProfileAvatarAssets
import com.m57.hermescontrol.data.ws.contract.HermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.PetGalleryEntry
import com.m57.hermescontrol.data.ws.contract.PetGalleryParams
import com.m57.hermescontrol.data.ws.contract.PetThumbParams
import com.m57.hermescontrol.data.ws.contract.ProfilesConfigureParams
import com.m57.hermescontrol.data.ws.contract.ProfilesGetAssetParams
import com.m57.hermescontrol.data.ws.contract.ProfilesListParams
import com.m57.hermescontrol.data.ws.contract.ProfilesSetAssetParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import com.m57.hermescontrol.data.ws.toJsonElement
import com.m57.hermescontrol.ui.bots.group.canonicalLocalHostedMember
import com.m57.hermescontrol.ui.common.ToastHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import java.util.UUID

enum class BotsTab {
    BOTS,
    GROUPS,
}

data class GroupInfo(
    val name: String,
    val members: List<ProfileInfo>,
    val lastActivity: Long = 0L,
)

data class PetAvatarPickerState(
    val isLoading: Boolean = false,
    val pets: List<PetGalleryEntry> = emptyList(),
    val thumbs: Map<String, String> = emptyMap(),
    val pickingSlug: String? = null,
    val error: String? = null,
)

data class BotsUiState(
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val profiles: List<ProfileInfo> = emptyList(),
    val activeProfileName: String? = null,
    val searchQuery: String = "",
    val showHidden: Boolean = false,
    val hiddenProfiles: Set<String> = emptySet(),
    val selectedTab: BotsTab = BotsTab.BOTS,
    val hostedCapabilities: HostedCapabilities? = null,
    val hostedRooms: List<HostedRoom> = emptyList(),
    val hostedRoomsLoading: Boolean = false,
    val hostedRoomsError: String? = null,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
) {
    val hasHiddenBots: Boolean
        get() = profiles.any { it.isHidden || it.name in hiddenProfiles }

    val activeHostedRooms: List<HostedRoom>
        get() = hostedRooms.filter { it.disbandedAt == null }

    val displayHostedRooms: List<HostedRoom>
        get() {
            val query = searchQuery.trim().lowercase()
            return activeHostedRooms.filter { room ->
                if (query.isBlank()) return@filter true
                room.name.lowercase().contains(query) ||
                    room.members.any { member ->
                        member.displayName?.lowercase()?.contains(query) == true ||
                            member.profile?.lowercase()?.contains(query) == true ||
                            member.handle?.lowercase()?.contains(query) == true
                    }
            }
        }

    val totalGroupsCount: Int
        get() = activeHostedRooms.size + allGroups.size

    val canCreateHostedRooms: Boolean
        get() = hostedCapabilities?.supported == true && hostedCapabilities.createSupported

    val canDisbandHostedRooms: Boolean
        get() = hostedCapabilities?.supported == true && hostedCapabilities.disbandSupported

    val allGroups: List<GroupInfo>
        get() {
            val defaultProfile =
                profiles.find { it.is_default == true || it.name == "default" }
                    ?: profiles.firstOrNull()
            val syncSnapshot = defaultProfile?.groupChatSyncSnapshot()
            val deletedKeys =
                syncSnapshot
                    ?.deleted
                    ?.keys
                    .orEmpty()
                    .map { it.lowercase() }

            val groupNameMap = linkedMapOf<String, String>()

            // 1. Collect from bot metadata (both `groups` array and `group` scalar)
            for (profile in profiles) {
                for (g in profile.botMeta()?.allGroups.orEmpty()) {
                    val trimmed = g.trim()
                    if (trimmed.isNotBlank()) {
                        val lower = trimmed.lowercase()
                        if (!groupNameMap.containsKey(lower)) {
                            groupNameMap[lower] = trimmed
                        }
                    }
                }
            }

            // 2. Collect from cross-device snapshot rooms (Desktop parity)
            val snapshotRooms = syncSnapshot?.rooms.orEmpty()
            for ((key, room) in snapshotRooms) {
                if (room.tombstone == true) continue
                val roomKeyLower = key.lowercase()
                if (deletedKeys.contains(roomKeyLower) ||
                    deletedKeys.contains("name:${room.name?.lowercase()}") ||
                    deletedKeys.contains("id:${room.roomId?.lowercase()}")
                ) {
                    continue
                }
                val roomName =
                    room.name?.trim()?.takeIf { it.isNotBlank() }
                        ?: key.removePrefix("name:").removePrefix("id:").trim()
                if (roomName.isNotBlank()) {
                    val lower = roomName.lowercase()
                    if (!groupNameMap.containsKey(lower)) {
                        groupNameMap[lower] = roomName
                    }
                }
            }

            return groupNameMap.values
                .map { gName ->
                    val lower = gName.lowercase()
                    val matchingRoom =
                        snapshotRooms[gName]
                            ?: snapshotRooms["name:$gName"]
                            ?: snapshotRooms["id:$gName"]
                            ?: snapshotRooms.values.find { it.name.equals(gName, ignoreCase = true) }

                    val roomMemberNames = matchingRoom?.memberNames.orEmpty().map { it.lowercase() }

                    val matchedProfiles =
                        profiles
                            .filter { profile ->
                                val botGroups = profile.botMeta()?.allGroups.orEmpty()
                                botGroups.any { it.equals(gName, ignoreCase = true) } ||
                                    roomMemberNames.contains(profile.name.lowercase()) ||
                                    roomMemberNames.contains(profile.effectiveTitle.lowercase())
                            }.toMutableList()

                    // If room listed members (e.g. remote bots or bots not in local profiles), ensure they are seated
                    if (matchingRoom != null && roomMemberNames.isNotEmpty()) {
                        for (mName in matchingRoom.memberNames) {
                            val exists =
                                matchedProfiles.any {
                                    it.name.equals(mName, ignoreCase = true) ||
                                        it.effectiveTitle.equals(mName, ignoreCase = true)
                                }
                            if (!exists) {
                                val local = profiles.find { it.name.equals(mName, ignoreCase = true) }
                                matchedProfiles.add(local ?: ProfileInfo(name = mName))
                            }
                        }
                    }

                    var groupMembers: List<ProfileInfo> = matchedProfiles

                    // Fallback: If group name was composed from bot names (e.g. "default, scoutbot")
                    if (groupMembers.isEmpty() && gName.contains(",")) {
                        val targetNames = gName.split(",").map { it.trim().lowercase() }
                        groupMembers = profiles.filter { targetNames.contains(it.name.lowercase()) }
                    }

                    val lastAt =
                        matchingRoom?.log?.lastOrNull()?.at
                            ?: matchingRoom?.updatedAt
                            ?: 0L

                    GroupInfo(
                        name = gName,
                        members = groupMembers,
                        lastActivity = lastAt,
                    )
                }.sortedWith(
                    compareByDescending<GroupInfo> { it.lastActivity }
                        .thenBy { it.name },
                )
        }

    val displayGroups: List<GroupInfo>
        get() {
            val query = searchQuery.trim().lowercase()
            return allGroups.filter { group ->
                if (query.isBlank()) return@filter true
                group.name.lowercase().contains(query) ||
                    group.members.any {
                        it.name.lowercase().contains(query) ||
                            it.effectiveTitle.lowercase().contains(query)
                    }
            }
        }

    val activeNowBots: List<ProfileInfo>
        get() {
            val nowSeconds = System.currentTimeMillis() / 1000.0
            return profiles.filter { profile ->
                profile.worker_session != null ||
                    profile.name == activeProfileName ||
                    ((profile.canonical_session?.last_active ?: 0.0) > nowSeconds - 90) ||
                    ((profile.last_session?.last_active ?: 0.0) > nowSeconds - 90)
            }
        }

    val displayProfiles: List<ProfileInfo>
        get() {
            val query = searchQuery.trim().lowercase()
            return profiles
                .filter { profile ->
                    val isHidden = profile.isHidden || profile.name in hiddenProfiles
                    if (!showHidden && isHidden) return@filter false
                    if (query.isBlank()) return@filter true
                    profile.name.lowercase().contains(query) ||
                        profile.effectiveTitle.lowercase().contains(query) ||
                        profile.effectiveDescription.lowercase().contains(query)
                }.sortedWith(
                    compareByDescending<ProfileInfo> { it.name == activeProfileName }
                        .thenByDescending {
                            it.canonical_session?.last_active
                                ?: it.last_session?.last_active
                                ?: 0.0
                        }.thenBy { it.name },
                )
        }
}

class BotsViewModel(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    autoLoad: Boolean = true,
    private val rpcCaller: TypedRpcCaller = HermesRpcCaller,
    private val hostedRoomsSource: HostedRoomsSource = HermesHostedRoomsSource(),
    private val hostedRoomIdFactory: () -> String = { UUID.randomUUID().toString() },
) : ViewModel(),
    ToastHost {
    private val _uiState = MutableStateFlow(BotsUiState())
    val uiState: StateFlow<BotsUiState> = _uiState.asStateFlow()

    private val _petPickerState = MutableStateFlow(PetAvatarPickerState())
    val petPickerState: StateFlow<PetAvatarPickerState> = _petPickerState.asStateFlow()

    private val inflightThumbs = mutableSetOf<String>()

    init {
        _uiState.update { it.copy(hiddenProfiles = AuthManager.getHiddenProfiles().toSet()) }
        if (autoLoad) {
            loadBots()
        }
    }

    fun loadBots(isRefresh: Boolean = false) {
        _uiState.update {
            if (isRefresh) {
                it.copy(isRefreshing = true, errorMessage = null)
            } else {
                it.copy(isLoading = true, errorMessage = null)
            }
        }
        viewModelScope.launch(ioDispatcher) {
            coroutineScope {
                val activeDeferred = async(ioDispatcher) { fetchActiveProfile() }
                val hostedDeferred = async(ioDispatcher) { fetchHostedRoomsState() }

                // First try fetching profiles via WebSocket RPC (profiles.list) which includes ui_meta (groups, custom avatars).
                var profilesWithMeta: List<ProfileInfo>? = null
                try {
                    val jsonElement = HermesWsClient.call(RpcMethods.PROFILES_LIST, ProfilesListParams)
                    if (jsonElement !is JsonNull) {
                        val resp = OkHttpProvider.json.decodeFromJsonElement<ProfilesResponse>(jsonElement)
                        if (!resp.profiles.isNullOrEmpty()) {
                            profilesWithMeta = resp.profiles
                        }
                    }
                } catch (_: Exception) {
                    // Fallback to REST API below
                }

                // #2040: attach gateway-stored avatars (profiles.get_asset) where ui_meta has no image.
                // Cached per profile; only an explicit pull-to-refresh (isRefresh) refetches.
                if (profilesWithMeta != null) {
                    profilesWithMeta =
                        ProfileAvatarAssets.enrich(
                            profilesWithMeta.orEmpty(),
                            forceRefresh = isRefresh,
                        ) { name -> fetchServerAvatar(name) }
                }

                val profilesResult =
                    if (profilesWithMeta != null) {
                        null
                    } else {
                        safeApiRead { ApiClient.hermesApi.getProfiles() }
                    }

                val restProfiles =
                    if (profilesWithMeta != null) {
                        emptyList()
                    } else {
                        ProfileAvatarAssets.enrich(
                            (profilesResult as? NetworkResult.Success)?.data?.profiles.orEmpty(),
                            forceRefresh = isRefresh,
                        ) { name -> fetchServerAvatar(name) }
                    }
                val activeResult = activeDeferred.await()
                val hostedResult = hostedDeferred.await()

                if (profilesWithMeta != null) {
                    val activeName = (activeResult as? NetworkResult.Success)?.data?.active
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            profiles = profilesWithMeta,
                            activeProfileName = activeName ?: it.activeProfileName,
                            hiddenProfiles = AuthManager.getHiddenProfiles().toSet(),
                            hostedCapabilities = hostedResult.capabilities ?: it.hostedCapabilities,
                            hostedRooms = hostedResult.rooms ?: it.hostedRooms,
                            hostedRoomsLoading = false,
                            hostedRoomsError = hostedResult.error,
                            errorMessage = null,
                        )
                    }
                } else if (profilesResult is NetworkResult.Success) {
                    val activeName = (activeResult as? NetworkResult.Success)?.data?.active
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            profiles = restProfiles,
                            activeProfileName = activeName ?: it.activeProfileName,
                            hiddenProfiles = AuthManager.getHiddenProfiles().toSet(),
                            hostedCapabilities = hostedResult.capabilities ?: it.hostedCapabilities,
                            hostedRooms = hostedResult.rooms ?: it.hostedRooms,
                            hostedRoomsLoading = false,
                            hostedRoomsError = hostedResult.error,
                            errorMessage = null,
                        )
                    }
                } else {
                    val err =
                        (profilesResult as? NetworkResult.Failure)?.error?.message
                            ?: "Failed to load bots"
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            hostedCapabilities = hostedResult.capabilities ?: it.hostedCapabilities,
                            hostedRooms = hostedResult.rooms ?: it.hostedRooms,
                            hostedRoomsLoading = false,
                            hostedRoomsError = hostedResult.error,
                            errorMessage = err,
                        )
                    }
                }
            }
        }
    }

    private data class HostedRoomsFetchResult(
        val capabilities: HostedCapabilities? = null,
        val rooms: List<HostedRoom>? = null,
        val error: String? = null,
    )

    private fun currentHostedProfile(): String =
        AuthManager.currentDataScope()?.activeProfileId
            ?: _uiState.value.activeProfileName
            ?: "default"

    private suspend fun fetchHostedRoomsState(): HostedRoomsFetchResult =
        try {
            val profile = currentHostedProfile()
            val caps = hostedRoomsSource.capabilities(profile)
            if (!caps.supported) {
                HostedRoomsFetchResult(capabilities = caps, rooms = emptyList(), error = null)
            } else {
                val collected = mutableListOf<HostedRoom>()
                var offset = 0
                var pages = 0
                while (pages < 20) {
                    val page =
                        if (caps.listAllSupported) {
                            hostedRoomsSource.listAll(profile = profile, offset = offset)
                        } else {
                            hostedRoomsSource.list(profile = profile, offset = offset)
                        }
                    collected += page.rooms
                    val next = page.nextOffset
                    if (next == null || next <= offset) break
                    offset = next
                    pages++
                }
                HostedRoomsFetchResult(
                    capabilities = caps,
                    rooms = collected.distinctBy(HostedRoom::roomId).filter { it.disbandedAt == null },
                    error = null,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HostedRoomsFetchResult(error = e.message)
        }

    fun refreshHostedRooms() {
        _uiState.update { it.copy(hostedRoomsLoading = true, hostedRoomsError = null) }
        viewModelScope.launch(ioDispatcher) {
            val hostedResult = fetchHostedRoomsState()
            _uiState.update {
                it.copy(
                    hostedCapabilities = hostedResult.capabilities ?: it.hostedCapabilities,
                    hostedRooms = hostedResult.rooms ?: it.hostedRooms,
                    hostedRoomsLoading = false,
                    hostedRoomsError = hostedResult.error,
                )
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setSelectedTab(tab: BotsTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun toggleShowHidden() {
        _uiState.update { it.copy(showHidden = !it.showHidden) }
    }

    suspend fun selectBot(bot: ProfileInfo): Boolean {
        val result = ProfileSwitchCoordinator.switchProfile(bot.name)
        return result is NetworkResult.Success
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun loadPetAvatarOptions() {
        if (_petPickerState.value.isLoading) return
        _petPickerState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch(ioDispatcher) {
            try {
                val res =
                    try {
                        rpcCaller.call(RpcMethods.PET_GALLERY, PetGalleryParams(localOnly = false))
                    } catch (_: Exception) {
                        rpcCaller.call(RpcMethods.PET_GALLERY, PetGalleryParams(localOnly = true))
                    }
                val ranked =
                    res.pets.sortedWith(
                        compareBy<PetGalleryEntry> {
                            when {
                                it.installed -> 0
                                it.curated == true -> 1
                                else -> 2
                            }
                        }.thenBy { it.displayName.lowercase() },
                    )
                _petPickerState.update { it.copy(isLoading = false, pets = ranked, error = null) }
            } catch (e: Exception) {
                _petPickerState.update {
                    it.copy(
                        isLoading = false,
                        error = e.message?.takeIf { msg -> msg.isNotBlank() } ?: PET_LOAD_FAILED_MESSAGE,
                    )
                }
            }
        }
    }

    fun loadPetAvatarThumb(
        slug: String,
        url: String?,
    ) {
        if (slug.isBlank()) return
        if (_petPickerState.value.thumbs.containsKey(slug)) return
        synchronized(inflightThumbs) {
            if (!inflightThumbs.add(slug)) return
        }
        viewModelScope.launch(ioDispatcher) {
            try {
                val res =
                    rpcCaller.call(
                        RpcMethods.PET_THUMB,
                        PetThumbParams(slug = slug, url = url?.takeIf { it.isNotBlank() }),
                    )
                val uri = res.dataUri?.takeIf { res.ok && it.isNotBlank() }
                if (uri != null) {
                    _petPickerState.update { state ->
                        state.copy(thumbs = state.thumbs + (slug to uri))
                    }
                }
            } catch (_: Exception) {
                // Never cache a failure so scrolling back or tapping retries.
            } finally {
                synchronized(inflightThumbs) {
                    inflightThumbs.remove(slug)
                }
            }
        }
    }

    fun pickPetAvatar(
        slug: String,
        url: String?,
        onPicked: (String) -> Unit,
    ) {
        val cached = _petPickerState.value.thumbs[slug]
        if (!cached.isNullOrBlank()) {
            onPicked(cached)
            return
        }
        _petPickerState.update { it.copy(pickingSlug = slug, error = null) }
        viewModelScope.launch(ioDispatcher) {
            try {
                val res =
                    rpcCaller.call(
                        RpcMethods.PET_THUMB,
                        PetThumbParams(slug = slug, url = url?.takeIf { it.isNotBlank() }),
                    )
                val uri = res.dataUri?.takeIf { res.ok && it.isNotBlank() }
                if (uri != null) {
                    _petPickerState.update { state ->
                        state.copy(
                            pickingSlug = null,
                            thumbs = state.thumbs + (slug to uri),
                            error = null,
                        )
                    }
                    onPicked(uri)
                } else {
                    _petPickerState.update { it.copy(pickingSlug = null, error = PET_LOAD_FAILED_MESSAGE) }
                    _uiState.update { it.copy(toastMessage = PET_LOAD_FAILED_MESSAGE) }
                }
            } catch (_: Exception) {
                _petPickerState.update { it.copy(pickingSlug = null, error = PET_LOAD_FAILED_MESSAGE) }
                _uiState.update { it.copy(toastMessage = PET_LOAD_FAILED_MESSAGE) }
            }
        }
    }

    fun createBot(
        name: String,
        title: String,
        description: String,
        shape: String,
        color: String,
        imageUrl: String? = null,
        onSuccess: () -> Unit,
    ) {
        viewModelScope.launch(ioDispatcher) {
            val req =
                CreateProfileRequest(
                    name = name,
                    description = description.ifBlank { null },
                    clone_from_default = false,
                )
            val result = safeApiCall { ApiClient.hermesApi.createProfile(req) }
            if (result is NetworkResult.Success) {
                val cleanImage = imageUrl?.takeIf { it.isNotBlank() }
                // Configure UI metadata (avatar, custom title) and bot SOUL via RPC
                val botMeta =
                    BotRosterMeta(
                        title = title.ifBlank { null },
                        description = description.ifBlank { null },
                        avatar =
                            BotAvatarMeta(
                                shape = shape,
                                color = color,
                                image_url = cleanImage,
                            ),
                    )
                val botSoul = composeBotSoul(name, title, description)
                // Fire-and-forget as before: the metadata write never gated the reload or onSuccess.
                launch {
                    try {
                        wsClientConfigureBot(name, botMeta, soul = botSoul)
                        syncAvatarAsset(name = name, imageUrl = cleanImage, hadPreviousImage = false)
                    } catch (_: Exception) {
                    }
                }
                loadBots()
                onSuccess()
            } else {
                val err =
                    (result as? NetworkResult.Failure)?.error?.message
                        ?: "Failed to create bot"
                _uiState.update { it.copy(errorMessage = err) }
            }
        }
    }

    fun updateBotMeta(
        name: String,
        title: String,
        description: String,
        shape: String,
        color: String,
        imageUrl: String? = null,
        onSuccess: () -> Unit,
    ) {
        viewModelScope.launch(ioDispatcher) {
            val bot = _uiState.value.profiles.find { it.name == name }
            val existingMeta = bot?.botMeta() ?: BotRosterMeta()
            val hadPreviousImage = !existingMeta.avatar?.image_url.isNullOrBlank()
            val cleanImage = imageUrl?.takeIf { it.isNotBlank() }
            val updatedMeta =
                existingMeta.copy(
                    title = title.ifBlank { null },
                    description = description.ifBlank { null },
                    avatar =
                        BotAvatarMeta(
                            shape = shape,
                            color = color,
                            image_url = cleanImage,
                        ),
                )
            try {
                wsClientConfigureBot(name, updatedMeta)
                syncAvatarAsset(name = name, imageUrl = cleanImage, hadPreviousImage = hadPreviousImage)
            } catch (_: Exception) {
            }
            loadBots()
            onSuccess()
        }
    }

    fun deleteBot(
        name: String,
        onSuccess: () -> Unit,
    ) {
        viewModelScope.launch(ioDispatcher) {
            val result = safeApiCall { ApiClient.hermesApi.deleteProfile(name) }
            if (result is NetworkResult.Success) {
                loadBots()
                onSuccess()
            } else {
                val err =
                    (result as? NetworkResult.Failure)?.error?.message
                        ?: "Failed to delete bot"
                _uiState.update { it.copy(errorMessage = err) }
            }
        }
    }

    fun createGroupChat(
        groupName: String,
        botNames: List<String>,
        onSuccess: (createdHostedRoomId: String?) -> Unit,
    ) {
        viewModelScope.launch(ioDispatcher) {
            val trimmedName = groupName.trim()
            if (trimmedName.isBlank()) return@launch
            val currentProfiles = _uiState.value.profiles
            val profile = currentHostedProfile()
            val caps =
                _uiState.value.hostedCapabilities
                    ?: try {
                        hostedRoomsSource.capabilities(profile).also { probed ->
                            _uiState.update { it.copy(hostedCapabilities = probed) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }

            if (caps?.supported == true && caps.createSupported) {
                try {
                    val members =
                        botNames.map { botName ->
                            val bot = currentProfiles.find { it.name == botName }
                            canonicalLocalHostedMember(
                                profileName = bot?.name ?: botName,
                                displayName = bot?.effectiveTitle,
                            ).toInput()
                        }
                    val receipt =
                        hostedRoomsSource.create(
                            profile = profile,
                            roomId = hostedRoomIdFactory(),
                            name = trimmedName,
                            members = members,
                        )
                    val created = receipt.room
                    _uiState.update { state ->
                        val updated =
                            listOf(created) + state.hostedRooms.filterNot { it.roomId == created.roomId }
                        state.copy(hostedRooms = updated, hostedRoomsError = null)
                    }
                    refreshHostedRooms()
                    withContext(Dispatchers.Main) {
                        onSuccess(created.roomId)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: "Failed to create hosted room"
                    _uiState.update { it.copy(errorMessage = msg, toastMessage = msg) }
                }
                return@launch
            }

            // Legacy fallback for pre-1.0 gateways without groups.create
            // 1. Update bot metadata on each member bot
            for (name in botNames) {
                val bot = currentProfiles.find { it.name == name } ?: continue
                val existingGroups = bot.botMeta()?.allGroups.orEmpty()
                if (!existingGroups.any { it.equals(trimmedName, ignoreCase = true) }) {
                    val updatedMeta =
                        (bot.botMeta() ?: BotRosterMeta()).copy(
                            groups = existingGroups + trimmedName,
                            group = existingGroups.firstOrNull() ?: trimmedName,
                        )
                    try {
                        wsClientConfigureBot(name, updatedMeta)
                    } catch (_: Exception) {
                    }
                }
            }

            // 2. Also register room in hermes-bots-groups sync snapshot on default profile
            try {
                val defaultProfile =
                    currentProfiles.find { it.is_default == true || it.name == "default" }
                        ?: currentProfiles.firstOrNull()
                if (defaultProfile != null) {
                    val existingSnapshot =
                        defaultProfile.groupChatSyncSnapshot()
                            ?: GroupChatSyncSnapshot(version = 3, rooms = emptyMap())
                    val roomKey = "name:$trimmedName"
                    val newRoom =
                        GroupChatRoomMeta(
                            name = trimmedName,
                            members = botNames.map { JsonPrimitive(it) },
                            updatedAt = System.currentTimeMillis(),
                            createdAt = System.currentTimeMillis(),
                        )
                    val updatedRooms = existingSnapshot.rooms.orEmpty() + (roomKey to newRoom)
                    val updatedDeleted =
                        existingSnapshot.deleted.orEmpty().filterKeys {
                            !it.equals(roomKey, ignoreCase = true) && !it.equals(trimmedName, ignoreCase = true)
                        }
                    val newSnapshot =
                        existingSnapshot.copy(
                            version = 3,
                            updatedAt = System.currentTimeMillis(),
                            rooms = updatedRooms,
                            deleted = updatedDeleted,
                        )
                    HermesWsClient.call(
                        RpcMethods.PROFILES_CONFIGURE,
                        ProfilesConfigureParams(
                            name = defaultProfile.name,
                            uiMeta = mapOf("hermes-bots-groups" to newSnapshot.toMap()).toJsonObject(),
                        ),
                    )
                }
            } catch (_: Exception) {
            }

            loadBots()
            withContext(Dispatchers.Main) {
                onSuccess(null)
            }
        }
    }

    fun disbandHostedRoom(
        roomId: String,
        onSuccess: () -> Unit,
    ) {
        viewModelScope.launch(ioDispatcher) {
            try {
                val targetProfile =
                    _uiState.value.hostedRooms
                        .firstOrNull { it.roomId == roomId }
                        ?.profile
                        ?.takeIf { it.isNotBlank() }
                        ?: currentHostedProfile()
                hostedRoomsSource.disband(
                    profile = targetProfile,
                    roomId = roomId,
                    cancelId = hostedRoomIdFactory(),
                )
                _uiState.update { state ->
                    state.copy(
                        hostedRooms = state.hostedRooms.filterNot { it.roomId == roomId },
                        hostedRoomsError = null,
                    )
                }
                refreshHostedRooms()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Failed to disband hosted room"
                _uiState.update { it.copy(errorMessage = msg, toastMessage = msg) }
            }
        }
    }

    fun disbandGroupChat(
        groupName: String,
        onSuccess: () -> Unit,
    ) {
        viewModelScope.launch(ioDispatcher) {
            val currentProfiles = _uiState.value.profiles
            // 1. Remove from all member bots' metadata
            for (bot in currentProfiles) {
                val existingGroups = bot.botMeta()?.allGroups.orEmpty()
                if (existingGroups.any { it.equals(groupName, ignoreCase = true) }) {
                    val filtered = existingGroups.filterNot { it.equals(groupName, ignoreCase = true) }
                    val updatedMeta =
                        (bot.botMeta() ?: BotRosterMeta()).copy(
                            groups = filtered,
                            group = filtered.firstOrNull(),
                        )
                    try {
                        wsClientConfigureBot(bot.name, updatedMeta)
                    } catch (_: Exception) {
                    }
                }
            }

            // 2. Remove room from hermes-bots-groups snapshot and register tombstone in deleted map
            try {
                val defaultProfile =
                    currentProfiles.find { it.is_default == true || it.name == "default" }
                        ?: currentProfiles.firstOrNull()
                if (defaultProfile != null) {
                    val existingSnapshot = defaultProfile.groupChatSyncSnapshot()
                    if (existingSnapshot != null) {
                        val updatedRooms =
                            existingSnapshot.rooms.orEmpty().filterKeys { key ->
                                val room = existingSnapshot.rooms?.get(key)
                                !key.equals(groupName, ignoreCase = true) &&
                                    !key.equals("name:$groupName", ignoreCase = true) &&
                                    !key.equals("id:$groupName", ignoreCase = true) &&
                                    !(room?.name.equals(groupName, ignoreCase = true))
                            }
                        val deletedMap =
                            existingSnapshot.deleted.orEmpty() + ("name:$groupName" to System.currentTimeMillis())
                        val newSnapshot =
                            existingSnapshot.copy(
                                version = 3,
                                updatedAt = System.currentTimeMillis(),
                                rooms = updatedRooms,
                                deleted = deletedMap,
                            )
                        HermesWsClient.call(
                            RpcMethods.PROFILES_CONFIGURE,
                            ProfilesConfigureParams(
                                name = defaultProfile.name,
                                uiMeta = mapOf("hermes-bots-groups" to newSnapshot.toMap()).toJsonObject(),
                            ),
                        )
                    }
                }
            } catch (_: Exception) {
            }

            loadBots()
            onSuccess()
        }
    }

    private fun composeBotSoul(
        name: String,
        title: String,
        description: String,
    ): String {
        val displayName = title.ifBlank { name }
        val lines = mutableListOf<String>()
        lines.add("# $displayName")
        lines.add("")
        if (title.isNotBlank()) lines.add("**Role:** $title")
        if (description.isNotBlank()) lines.add("**Mission:** $description")
        lines.add("")
        lines.add("You are $displayName, a persistent named agent (profile `$name`) on this machine.")
        lines.add("You keep your own memory, skills, and conversation history across sessions.")
        return lines.joinToString("\n")
    }

    private suspend fun wsClientConfigureBot(
        name: String,
        meta: BotRosterMeta,
        soul: String? = null,
    ) {
        val metaMap =
            buildMap<String, Any> {
                meta.title?.let { put("title", it) }
                meta.description?.let { put("description", it) }
                meta.avatar?.let { av ->
                    val hasImage = !av.image_url.isNullOrBlank()
                    put(
                        "avatar",
                        buildMap<String, Any> {
                            av.shape?.let { put("shape", it) }
                            av.color?.let { put("color", it) }
                            av.icon?.let { put("icon", it) }
                            av.image_url?.takeIf { it.isNotBlank() }?.let { put("image_url", it) }
                        },
                    )
                    put("imageKind", if (hasImage) "photo" else "shape")
                }
                if (!meta.groups.isNullOrEmpty()) {
                    put("groups", meta.groups)
                }
            }

        rpcCaller.call(
            RpcMethods.PROFILES_CONFIGURE,
            ProfilesConfigureParams(
                name = name,
                uiMeta = mapOf("hermes-bots" to metaMap).toJsonObject(),
                soul = soul,
            ),
        )
    }

    /** Fetches one bot's gateway-stored avatar (#2040); null when absent, oversized, or the call fails. */
    private suspend fun fetchServerAvatar(name: String): String? {
        val result =
            rpcCaller.call(
                RpcMethods.PROFILES_GET_ASSET,
                ProfilesGetAssetParams(name = name, asset = "avatar"),
            )
        return ProfileAvatarAssets.dataUrlOrNull(result.found, result.mime, result.size, result.data)
    }

    private suspend fun syncAvatarAsset(
        name: String,
        imageUrl: String?,
        hadPreviousImage: Boolean,
    ) {
        when {
            imageUrl != null && imageUrl.startsWith("data:") -> {
                rpcCaller.call(
                    RpcMethods.PROFILES_SET_ASSET,
                    ProfilesSetAssetParams(name = name, asset = "avatar", data = imageUrl),
                )
                ProfileAvatarAssets.cachePut(name, imageUrl)
            }

            imageUrl == null && hadPreviousImage -> {
                rpcCaller.call(
                    RpcMethods.PROFILES_SET_ASSET,
                    ProfilesSetAssetParams(name = name, asset = "avatar", clear = true),
                )
                ProfileAvatarAssets.cacheRemove(name)
            }
        }
    }

    private fun Map<String, Any?>.toJsonObject(): JsonObject = toJsonElement() as JsonObject

    companion object {
        const val PET_LOAD_FAILED_MESSAGE = "Could not load pet"
    }
}
