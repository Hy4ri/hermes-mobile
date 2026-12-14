package com.m57.hermescontrol.ui.pet

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.PetPreferencesStore
import com.m57.hermescontrol.data.local.SharedPreferencesPetPreferencesStore
import com.m57.hermescontrol.data.pet.PetRepository
import com.m57.hermescontrol.data.pet.PetSheetCache
import com.m57.hermescontrol.data.pet.PetUiInfo
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.contract.PetInfoMetaResult
import com.m57.hermescontrol.data.ws.contract.SilentHermesRpcCaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Coordinates live pet state synchronization via `pet.changed` change events,
 * WS (re)connect refreshes, lifecycle-aware backstop polling, profile/endpoint
 * generation fencing, and settings mutations (enable/disable, debounced scale).
 */
class PetViewModel(
    private val repository: PetRepository,
    val preferences: PetPreferencesStore,
    private val changeEvents: Flow<WsEvent.ChangeEvent> = ChangeEventHub.events,
    private val changeEventsAvailable: StateFlow<Boolean> = ChangeEventHub.changeEventsAvailable,
    val connectionStatus: StateFlow<ConnectionStatus> = HermesWsClient.connectionStatus,
    private val scopeProvider: () -> DataScope? = { runCatching { AuthManager.currentDataScope() }.getOrNull() },
    private val coroutineScopeOverride: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScopeOverride ?: viewModelScope

    val petInfo: StateFlow<PetUiInfo> = repository.petInfo

    private val _showOnDevice = MutableStateFlow(preferences.isShowOnDevice())
    val showOnDevice: StateFlow<Boolean> = _showOnDevice.asStateFlow()

    private val _showBubble = MutableStateFlow(preferences.isShowBubble())
    val showBubble: StateFlow<Boolean> = _showBubble.asStateFlow()

    private val _pendingScale = MutableStateFlow<Float?>(null)
    val pendingScale: StateFlow<Float?> = _pendingScale.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    private val _isMutating = MutableStateFlow(false)
    val isMutating: StateFlow<Boolean> = _isMutating.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    private val _openGalleryEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val openGalleryEvents: SharedFlow<Unit> = _openGalleryEvents.asSharedFlow()

    private val _roamEnabled = MutableStateFlow(preferences.isRoamEnabled())
    val roamEnabled: StateFlow<Boolean> = _roamEnabled.asStateFlow()

    private val isChatVisibleFlow = MutableStateFlow(false)

    private var activeScope: DataScope? = scopeProvider()
    private var scopeGeneration: Long = 0L
    private var refreshJob: Job? = null
    private var scaleDebounceJob: Job? = null
    private var hasLoadedOnce: Boolean = false

    init {
        // 1. Live push via pet.changed (meta-shaped payload).
        scope.launch {
            changeEvents
                .filter { it.type == ChangeEvents.PET }
                .collect { event ->
                    val targetScope = activeScope ?: scopeProvider() ?: return@collect
                    activeScope = targetScope
                    val meta = parsePetChangedMeta(event.data)
                    launchFenced(targetScope) {
                        repository.applyMeta(targetScope, meta)
                        hasLoadedOnce = true
                        _loadError.value = null
                    }
                }
        }

        // 2. Refresh on every WS connect / reconnect.
        scope.launch {
            connectionStatus.collect { status ->
                if (status == ConnectionStatus.CONNECTED) {
                    val targetScope = activeScope ?: scopeProvider() ?: return@collect
                    activeScope = targetScope
                    launchFenced(targetScope, trackInitialLoad = !hasLoadedOnce) {
                        repository.refresh(targetScope)
                        hasLoadedOnce = true
                        _loadError.value = null
                    }
                }
            }
        }

        // 3. Lifecycle-aware backstop poll while chat is visible and WS is connected.
        scope.launch {
            combine(isChatVisibleFlow, connectionStatus) { visible, status ->
                visible && status == ConnectionStatus.CONNECTED
            }.distinctUntilChanged()
                .collectLatest { shouldPoll ->
                    if (!shouldPoll) return@collectLatest
                    while (true) {
                        val intervalMs =
                            when {
                                changeEventsAvailable.value -> BACKSTOP_POLL_WITH_EVENTS_MS
                                petInfo.value.enabled -> ACTIVE_POLL_NO_EVENTS_MS
                                else -> INACTIVE_POLL_NO_EVENTS_MS
                            }
                        delay(intervalMs)
                        val targetScope = activeScope ?: scopeProvider() ?: continue
                        activeScope = targetScope
                        launchFenced(targetScope) {
                            repository.refresh(targetScope)
                        }.join()
                    }
                }
        }
    }

    fun setChatVisible(visible: Boolean) {
        isChatVisibleFlow.value = visible
    }

    fun toggleBubble() {
        setShowBubble(!_showBubble.value)
    }

    fun setShowBubble(show: Boolean) {
        _showBubble.value = show
        preferences.setShowBubble(show)
    }

    fun setShowOnDevice(show: Boolean) {
        _showOnDevice.value = show
        preferences.setShowOnDevice(show)
    }

    fun clearActionError() {
        _actionError.value = null
    }

    /** Hides the in-memory companion immediately after the active pet is removed in the gallery. */
    fun onActivePetRemoved() {
        scaleDebounceJob?.cancel()
        scaleDebounceJob = null
        _pendingScale.value = null
        repository.clearMemory()
    }

    /** Triggers a silent background refresh (e.g. after gallery adopt/rename). */
    fun refreshNow() {
        val targetScope = activeScope ?: scopeProvider() ?: return
        activeScope = targetScope
        launchFenced(targetScope, trackInitialLoad = false) {
            repository.refresh(targetScope)
            hasLoadedOnce = true
            _loadError.value = null
        }
    }

    fun retryRefresh() {
        val targetScope = activeScope ?: scopeProvider() ?: return
        activeScope = targetScope
        _loadError.value = null
        launchFenced(targetScope, trackInitialLoad = true) {
            repository.refresh(targetScope)
            hasLoadedOnce = true
            _loadError.value = null
        }
    }

    fun setPetEnabled(enabled: Boolean) {
        val targetScope = activeScope ?: scopeProvider()
        val expectedGen = scopeGeneration
        _actionError.value = null
        scope.launch {
            _isMutating.value = true
            try {
                if (!enabled) {
                    repository.disable()
                } else {
                    val gallery = repository.loadLocalGallery()
                    if (expectedGen != scopeGeneration) return@launch
                    val slug = gallery.active.trim()
                    if (slug.isEmpty()) {
                        _openGalleryEvents.tryEmit(Unit)
                    } else if (targetScope != null) {
                        repository.select(targetScope, slug)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (expectedGen == scopeGeneration) {
                    _actionError.value = e.message ?: "Failed to update pet state"
                }
            } finally {
                if (expectedGen == scopeGeneration) {
                    _isMutating.value = false
                }
            }
        }
    }

    fun onScalePreviewChanged(scale: Float) {
        val clamped = PetUiInfo.clampScale(scale)
        _pendingScale.value = clamped
        _actionError.value = null
        val expectedGen = scopeGeneration
        scaleDebounceJob?.cancel()
        scaleDebounceJob =
            scope.launch {
                delay(SCALE_DEBOUNCE_MS)
                if (expectedGen != scopeGeneration) return@launch
                try {
                    repository.setScale(clamped)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (expectedGen == scopeGeneration) {
                        _actionError.value = e.message ?: "Failed to update pet scale"
                    }
                } finally {
                    if (expectedGen == scopeGeneration) {
                        _pendingScale.value = null
                    }
                }
            }
    }

    fun setRoamEnabled(enabled: Boolean) {
        _roamEnabled.value = enabled
        preferences.setRoamEnabled(enabled)
    }

    /**
     * Fences profile/endpoint switches: cancels any in-flight refresh for the
     * previous scope, clears in-memory state, and reloads the new scope if connected.
     */
    fun onScopeChanged(newScope: DataScope?) {
        if (newScope == activeScope) return
        scopeGeneration++
        activeScope = newScope
        hasLoadedOnce = false
        refreshJob?.cancel()
        refreshJob = null
        scaleDebounceJob?.cancel()
        scaleDebounceJob = null
        _pendingScale.value = null
        _actionError.value = null
        _loadError.value = null
        repository.clearMemory()
        if (newScope != null && connectionStatus.value == ConnectionStatus.CONNECTED) {
            launchFenced(newScope, trackInitialLoad = true) {
                repository.refresh(newScope)
                hasLoadedOnce = true
                _loadError.value = null
            }
        }
    }

    private fun launchFenced(
        targetScope: DataScope,
        trackInitialLoad: Boolean = false,
        block: suspend () -> Unit,
    ): Job {
        val expectedGen = scopeGeneration
        refreshJob?.cancel()
        if (trackInitialLoad) {
            _isLoading.value = true
        }
        val job =
            scope.launch {
                if (expectedGen != scopeGeneration || targetScope != activeScope) return@launch
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (trackInitialLoad && expectedGen == scopeGeneration) {
                        _loadError.value = e.message ?: "Failed to load pet"
                    }
                } finally {
                    if (trackInitialLoad && expectedGen == scopeGeneration) {
                        _isLoading.value = false
                    }
                }
            }
        refreshJob = job
        return job
    }

    companion object {
        const val BACKSTOP_POLL_WITH_EVENTS_MS = 60_000L
        const val ACTIVE_POLL_NO_EVENTS_MS = 60_000L
        const val INACTIVE_POLL_NO_EVENTS_MS = 10_000L
        const val SCALE_DEBOUNCE_MS = 300L

        internal fun parsePetChangedMeta(data: Map<String, Any?>?): PetInfoMetaResult =
            PetInfoMetaResult(
                enabled = data?.get("enabled") as? Boolean ?: false,
                slug = data?.get("slug") as? String,
                displayName = data?.get("displayName") as? String,
                scale = (data?.get("scale") as? Number)?.toDouble(),
                spritesheetRevision = data?.get("spritesheetRevision") as? String,
            )

        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val repo =
                        PetRepository(
                            rpcCaller = SilentHermesRpcCaller,
                            cache = PetSheetCache(appContext.cacheDir),
                        )
                    val prefs = SharedPreferencesPetPreferencesStore(appContext)
                    return PetViewModel(repository = repo, preferences = prefs) as T
                }
            }
        }
    }
}
