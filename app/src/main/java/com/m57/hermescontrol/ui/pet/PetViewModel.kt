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
import com.m57.hermescontrol.data.ws.contract.HermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.PetInfoMetaResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Coordinates live pet state synchronization via `pet.changed` change events,
 * WS (re)connect refreshes, lifecycle-aware backstop polling, and profile/endpoint
 * generation fencing.
 */
class PetViewModel(
    private val repository: PetRepository,
    val preferences: PetPreferencesStore,
    private val changeEvents: Flow<WsEvent.ChangeEvent> = ChangeEventHub.events,
    private val changeEventsAvailable: StateFlow<Boolean> = ChangeEventHub.changeEventsAvailable,
    private val connectionStatus: StateFlow<ConnectionStatus> = HermesWsClient.connectionStatus,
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

    private val isChatVisibleFlow = MutableStateFlow(false)

    private var activeScope: DataScope? = scopeProvider()
    private var scopeGeneration: Long = 0L
    private var refreshJob: Job? = null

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
                    }
                }
        }

        // 2. Refresh on every WS connect / reconnect.
        scope.launch {
            connectionStatus.collect { status ->
                if (status == ConnectionStatus.CONNECTED) {
                    val targetScope = activeScope ?: scopeProvider() ?: return@collect
                    activeScope = targetScope
                    launchFenced(targetScope) {
                        repository.refresh(targetScope)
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
        val next = !_showBubble.value
        _showBubble.value = next
        preferences.setShowBubble(next)
    }

    fun setShowOnDevice(show: Boolean) {
        _showOnDevice.value = show
        preferences.setShowOnDevice(show)
    }

    /**
     * Fences profile/endpoint switches: cancels any in-flight refresh for the
     * previous scope, clears in-memory state, and reloads the new scope if connected.
     */
    fun onScopeChanged(newScope: DataScope?) {
        if (newScope == activeScope) return
        scopeGeneration++
        activeScope = newScope
        refreshJob?.cancel()
        refreshJob = null
        repository.clearMemory()
        if (newScope != null && connectionStatus.value == ConnectionStatus.CONNECTED) {
            launchFenced(newScope) {
                repository.refresh(newScope)
            }
        }
    }

    private fun launchFenced(
        targetScope: DataScope,
        block: suspend () -> Unit,
    ): Job {
        val expectedGen = scopeGeneration
        refreshJob?.cancel()
        val job =
            scope.launch {
                if (expectedGen != scopeGeneration || targetScope != activeScope) return@launch
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Network / RPC failure during background refresh is non-fatal;
                    // next pet.changed, reconnect, or backstop poll retries.
                }
            }
        refreshJob = job
        return job
    }

    companion object {
        const val BACKSTOP_POLL_WITH_EVENTS_MS = 60_000L
        const val ACTIVE_POLL_NO_EVENTS_MS = 60_000L
        const val INACTIVE_POLL_NO_EVENTS_MS = 10_000L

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
                            rpcCaller = HermesRpcCaller,
                            cache = PetSheetCache(appContext.cacheDir),
                        )
                    val prefs = SharedPreferencesPetPreferencesStore(appContext)
                    return PetViewModel(repository = repo, preferences = prefs) as T
                }
            }
        }
    }
}
