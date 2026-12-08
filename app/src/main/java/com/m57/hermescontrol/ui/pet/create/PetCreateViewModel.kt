package com.m57.hermescontrol.ui.pet.create

import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.pet.PetUiInfo
import com.m57.hermescontrol.data.pet.defaultDecodeImageBitmap
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.contract.EmptyParams
import com.m57.hermescontrol.data.ws.contract.HermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.PetCancelParams
import com.m57.hermescontrol.data.ws.contract.PetDraft
import com.m57.hermescontrol.data.ws.contract.PetGalleryEntry
import com.m57.hermescontrol.data.ws.contract.PetGalleryParams
import com.m57.hermescontrol.data.ws.contract.PetGenProvider
import com.m57.hermescontrol.data.ws.contract.PetGenerateParams
import com.m57.hermescontrol.data.ws.contract.PetHatchParams
import com.m57.hermescontrol.data.ws.contract.PetSlugParams
import com.m57.hermescontrol.data.ws.contract.PetSpritePayload
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import com.m57.hermescontrol.notification.BackgroundConnectionController
import com.m57.hermescontrol.notification.NoOpPetHatchNotificationSink
import com.m57.hermescontrol.notification.PetHatchNotificationSink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Base64
import java.util.UUID

interface PetHatchLease {
    fun acquire()

    fun release()
}

object BackgroundConnectionPetHatchLease : PetHatchLease {
    override fun acquire() {
        BackgroundConnectionController.default.acquirePetHatchLease()
    }

    override fun release() {
        BackgroundConnectionController.default.releasePetHatchLease()
    }
}

enum class PetGenerateAvailability {
    Loading,
    Available,
    Unavailable,
}

enum class PetHatchAction {
    Adopt,
    Discard,
}

sealed interface PetCreatePhase {
    data object Idle : PetCreatePhase

    data class Generating(
        val token: String?,
        val expectedCount: Int,
        val drafts: List<PetDraft>,
        val cancelling: Boolean = false,
    ) : PetCreatePhase

    data class DraftsReady(
        val token: String,
        val drafts: List<PetDraft>,
        val selectedIndex: Int?,
    ) : PetCreatePhase

    data class Hatching(
        val draftToken: String,
        val draftIndex: Int,
        val cancelToken: String,
        val petName: String,
        val drafts: List<PetDraft>,
        val rowState: String? = null,
        val done: Int = 0,
        val total: Int = 0,
        val detail: String? = null,
        val reconnecting: Boolean = false,
        val cancelling: Boolean = false,
    ) : PetCreatePhase {
        val progressLabel: String?
            get() =
                when {
                    !rowState.isNullOrBlank() && total > 0 -> "Drawing $rowState ($done/$total)"
                    !detail.isNullOrBlank() -> detail
                    else -> null
                }
    }

    data class Hatched(
        val slug: String,
        val displayName: String,
        val warnings: List<String> = emptyList(),
        val petInfo: PetUiInfo? = null,
        val actionInFlight: PetHatchAction? = null,
        val actionError: String? = null,
        val completedAction: PetHatchAction? = null,
    ) : PetCreatePhase

    data class Cancelled(
        val drafts: List<PetDraft> = emptyList(),
        val token: String? = null,
    ) : PetCreatePhase

    data class Failed(
        val message: String,
        val drafts: List<PetDraft> = emptyList(),
        val token: String? = null,
    ) : PetCreatePhase
}

data class PetCreateUiState(
    val availability: PetGenerateAvailability = PetGenerateAvailability.Loading,
    val providers: List<PetGenProvider> = emptyList(),
    val selectedProvider: String? = null,
    val prompt: String = "",
    val petName: String = "",
    val referenceImage: EncodedReferenceImage? = null,
    val isEncodingReference: Boolean = false,
    val referenceError: String? = null,
    val selectedStyle: String = DEFAULT_STYLE,
    val draftCount: Int = DEFAULT_DRAFT_COUNT,
    val phase: PetCreatePhase = PetCreatePhase.Idle,
) {
    val canGenerate: Boolean
        get() =
            availability == PetGenerateAvailability.Available &&
                !isEncodingReference &&
                (prompt.isNotBlank() || referenceImage != null) &&
                phase !is PetCreatePhase.Generating &&
                phase !is PetCreatePhase.Hatching

    val canHatch: Boolean
        get() {
            val ready = phase as? PetCreatePhase.DraftsReady ?: return false
            return ready.token.isNotBlank() &&
                ready.selectedIndex != null &&
                petName.isNotBlank()
        }

    val isKeepScreenAwakeActive: Boolean
        get() = phase is PetCreatePhase.Generating || phase is PetCreatePhase.Hatching

    companion object {
        const val DEFAULT_STYLE = "pixel"
        const val DEFAULT_DRAFT_COUNT = 4
        const val MIN_DRAFT_COUNT = 1
        const val MAX_DRAFT_COUNT = 4
        val STYLE_OPTIONS: List<String> = listOf("pixel", "cute", "chibi", "retro", "minimal")
    }
}

class PetCreateViewModel(
    private val rpcCaller: TypedRpcCaller = HermesRpcCaller,
    private val events: Flow<WsEvent> = HermesWsClient.events,
    private val connectionStatus: Flow<ConnectionStatus> = HermesWsClient.connectionStatus,
    private val hatchLease: PetHatchLease = BackgroundConnectionPetHatchLease,
    private val notifier: PetHatchNotificationSink = NoOpPetHatchNotificationSink,
    private val decodeBitmap: (ByteArray) -> ImageBitmap? = ::defaultDecodeImageBitmap,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val decodeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val cancelTokenFactory: () -> String = { UUID.randomUUID().toString() },
    private val nowMs: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val _uiState = MutableStateFlow(PetCreateUiState())
    val uiState: StateFlow<PetCreateUiState> = _uiState.asStateFlow()

    private var activeGenerateToken: String? = null
    private var generateCancelRequested: Boolean = false
    private var pendingGenerateCancel: Boolean = false
    private var generateJob: Job? = null

    private var hatchJob: Job? = null
    private var recoveryJob: Job? = null
    private var hatchCancelRequested: Boolean = false
    private var hatchLeaseHeld: Boolean = false
    private var hatchPreSnapshotSlugs: Set<String> = emptySet()
    private var hatchDeadlineMs: Long = 0L
    private var hatchResolvedByRecovery: Boolean = false
    private var latestConnectionStatus: ConnectionStatus = ConnectionStatus.CONNECTED

    private var eventJob: Job? = null
    private var connectionJob: Job? = null

    init {
        startEventCollection()
        startConnectionCollection()
        loadStatus()
    }

    private fun startEventCollection() {
        eventJob?.cancel()
        eventJob =
            viewModelScope.launch(dispatcher) {
                events.collect { event ->
                    when (event) {
                        is WsEvent.PetGenerateProgress -> handleGenerateProgress(event)
                        is WsEvent.PetHatchProgress -> handleHatchProgress(event)
                        else -> Unit
                    }
                }
            }
    }

    private fun startConnectionCollection() {
        connectionJob?.cancel()
        connectionJob =
            viewModelScope.launch(dispatcher) {
                connectionStatus.collect { status ->
                    latestConnectionStatus = status
                    val current = _uiState.value.phase as? PetCreatePhase.Hatching ?: return@collect
                    when (status) {
                        ConnectionStatus.CONNECTED -> {
                            if (current.reconnecting) {
                                startReconnectRecovery(current)
                            }
                        }

                        ConnectionStatus.DISCONNECTED,
                        ConnectionStatus.RECONNECTING,
                        ConnectionStatus.CONNECTING,
                        ConnectionStatus.NO_NETWORK,
                        ConnectionStatus.AUTH_EXPIRED,
                        -> {
                            if (!current.reconnecting && !hatchCancelRequested) {
                                _uiState.update { state ->
                                    val phase = state.phase as? PetCreatePhase.Hatching ?: return@update state
                                    state.copy(phase = phase.copy(reconnecting = true))
                                }
                                notifier.showProgress(
                                    petName = current.petName,
                                    statusText = "Reconnecting…",
                                    done = current.done.takeIf { current.total > 0 },
                                    total = current.total.takeIf { it > 0 },
                                )
                            }
                        }
                    }
                }
            }
    }

    fun loadStatus() {
        viewModelScope.launch(dispatcher) {
            _uiState.update { it.copy(availability = PetGenerateAvailability.Loading) }
            try {
                val status = rpcCaller.call(RpcMethods.PET_GENERATE_STATUS, EmptyParams)
                val providers = status.providers
                val defaultProvider =
                    providers.firstOrNull { it.default }?.name ?: providers.firstOrNull()?.name
                _uiState.update { current ->
                    current.copy(
                        availability =
                            if (status.available) {
                                PetGenerateAvailability.Available
                            } else {
                                PetGenerateAvailability.Unavailable
                            },
                        providers = providers,
                        selectedProvider = current.selectedProvider ?: defaultProvider,
                    )
                }
            } catch (_: HermesWsClient.HermesRpcException) {
                _uiState.update { it.copy(availability = PetGenerateAvailability.Unavailable) }
            } catch (_: Exception) {
                _uiState.update { it.copy(availability = PetGenerateAvailability.Unavailable) }
            }
        }
    }

    fun updatePrompt(value: String) {
        _uiState.update { it.copy(prompt = value) }
    }

    fun updatePetName(value: String) {
        _uiState.update { it.copy(petName = value) }
    }

    fun selectStyle(style: String) {
        _uiState.update { it.copy(selectedStyle = style) }
    }

    fun selectDraftCount(count: Int) {
        val clamped = count.coerceIn(PetCreateUiState.MIN_DRAFT_COUNT, PetCreateUiState.MAX_DRAFT_COUNT)
        _uiState.update { it.copy(draftCount = clamped) }
    }

    fun selectProvider(providerName: String) {
        _uiState.update { it.copy(selectedProvider = providerName) }
    }

    fun setEncodingReference(encoding: Boolean) {
        _uiState.update {
            it.copy(
                isEncodingReference = encoding,
                referenceError = if (encoding) null else it.referenceError,
            )
        }
    }

    fun setReferenceImage(image: EncodedReferenceImage) {
        _uiState.update {
            it.copy(
                referenceImage = image,
                isEncodingReference = false,
                referenceError = null,
            )
        }
    }

    fun setReferenceError(message: String) {
        _uiState.update {
            it.copy(
                isEncodingReference = false,
                referenceError = message,
            )
        }
    }

    fun clearReferenceImage() {
        _uiState.update {
            it.copy(
                referenceImage = null,
                isEncodingReference = false,
                referenceError = null,
            )
        }
    }

    fun selectDraft(index: Int) {
        _uiState.update { current ->
            val phase = current.phase
            if (phase is PetCreatePhase.DraftsReady) {
                current.copy(phase = phase.copy(selectedIndex = index))
            } else {
                current
            }
        }
    }

    fun generate() {
        val snapshot = _uiState.value
        if (!snapshot.canGenerate) return

        activeGenerateToken = null
        generateCancelRequested = false
        pendingGenerateCancel = false

        val expectedCount =
            snapshot.draftCount.coerceIn(PetCreateUiState.MIN_DRAFT_COUNT, PetCreateUiState.MAX_DRAFT_COUNT)
        _uiState.update {
            it.copy(
                phase =
                    PetCreatePhase.Generating(
                        token = null,
                        expectedCount = expectedCount,
                        drafts = emptyList(),
                        cancelling = false,
                    ),
            )
        }

        val params =
            PetGenerateParams(
                prompt = snapshot.prompt.trim().takeIf { it.isNotEmpty() },
                referenceImage = snapshot.referenceImage?.dataUri,
                count = expectedCount,
                style = snapshot.selectedStyle.takeIf { it.isNotBlank() },
                provider = snapshot.selectedProvider?.takeIf { it.isNotBlank() },
            )

        generateJob?.cancel()
        generateJob =
            viewModelScope.launch(dispatcher) {
                try {
                    val result =
                        rpcCaller.call(
                            method = RpcMethods.PET_GENERATE,
                            params = params,
                            timeoutMs = PET_CREATE_RPC_TIMEOUT_MS,
                        )
                    val streamedDrafts = (_uiState.value.phase as? PetCreatePhase.Generating)?.drafts.orEmpty()
                    val finalDrafts =
                        if (result.drafts.isNotEmpty()) {
                            result.drafts.sortedBy { it.index }
                        } else {
                            streamedDrafts
                        }
                    val finalToken = result.token.ifBlank { activeGenerateToken.orEmpty() }
                    activeGenerateToken = null
                    if (generateCancelRequested) {
                        _uiState.update {
                            it.copy(
                                phase =
                                    PetCreatePhase.Cancelled(
                                        drafts = finalDrafts,
                                        token = finalToken.takeIf { t -> t.isNotBlank() },
                                    ),
                            )
                        }
                    } else {
                        _uiState.update { current ->
                            val prefilledName =
                                current.petName.ifBlank { suggestPetName(current.prompt) }
                            current.copy(
                                petName = prefilledName,
                                phase =
                                    PetCreatePhase.DraftsReady(
                                        token = finalToken,
                                        drafts = finalDrafts,
                                        selectedIndex = finalDrafts.firstOrNull()?.index,
                                    ),
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val streamedDrafts = (_uiState.value.phase as? PetCreatePhase.Generating)?.drafts.orEmpty()
                    val currentToken = activeGenerateToken
                    activeGenerateToken = null
                    val message = e.message.orEmpty()
                    if (generateCancelRequested || isCancelledError(message)) {
                        _uiState.update {
                            it.copy(
                                phase =
                                    PetCreatePhase.Cancelled(
                                        drafts = streamedDrafts,
                                        token = currentToken,
                                    ),
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                phase =
                                    PetCreatePhase.Failed(
                                        message = message.ifBlank { "Generation failed" },
                                        drafts = streamedDrafts,
                                        token = currentToken,
                                    ),
                            )
                        }
                    }
                }
            }
    }

    fun cancelGenerate() {
        val currentPhase = _uiState.value.phase as? PetCreatePhase.Generating ?: return
        generateCancelRequested = true
        _uiState.update { current ->
            val phase = current.phase as? PetCreatePhase.Generating ?: return@update current
            current.copy(phase = phase.copy(cancelling = true))
        }
        val token = activeGenerateToken ?: currentPhase.token
        if (!token.isNullOrBlank()) {
            sendCancel(token)
        } else {
            pendingGenerateCancel = true
        }
    }

    fun hatch() {
        val snapshot = _uiState.value
        val ready = snapshot.phase as? PetCreatePhase.DraftsReady ?: return
        val selectedIndex = ready.selectedIndex ?: return
        val trimmedName = snapshot.petName.trim()
        if (ready.token.isBlank() || trimmedName.isEmpty()) return

        val cancelToken = cancelTokenFactory()
        hatchCancelRequested = false
        hatchResolvedByRecovery = false
        hatchDeadlineMs = nowMs() + PET_CREATE_RPC_TIMEOUT_MS
        recoveryJob?.cancel()
        recoveryJob = null

        acquireLeaseIfNeeded()

        _uiState.update {
            it.copy(
                phase =
                    PetCreatePhase.Hatching(
                        draftToken = ready.token,
                        draftIndex = selectedIndex,
                        cancelToken = cancelToken,
                        petName = trimmedName,
                        drafts = ready.drafts,
                    ),
            )
        }
        notifier.showProgress(
            petName = trimmedName,
            statusText = "Preparing spritesheet…",
            done = null,
            total = null,
        )

        val params =
            PetHatchParams(
                token = ready.token,
                name = trimmedName,
                cancelToken = cancelToken,
                index = selectedIndex,
                prompt = snapshot.prompt.trim().takeIf { it.isNotEmpty() },
                style = snapshot.selectedStyle.takeIf { it.isNotBlank() },
                provider = snapshot.selectedProvider?.takeIf { it.isNotBlank() },
            )

        hatchJob?.cancel()
        hatchJob =
            viewModelScope.launch(dispatcher) {
                hatchPreSnapshotSlugs =
                    runCatching {
                        rpcCaller
                            .call(RpcMethods.PET_GALLERY, PetGalleryParams(localOnly = true))
                            .pets
                            .mapTo(mutableSetOf()) { it.slug }
                    }.getOrDefault(emptySet())

                try {
                    val result =
                        rpcCaller.call(
                            method = RpcMethods.PET_HATCH,
                            params = params,
                            timeoutMs = PET_CREATE_RPC_TIMEOUT_MS,
                        )
                    if (hatchResolvedByRecovery) return@launch
                    recoveryJob?.cancel()
                    recoveryJob = null
                    releaseLeaseIfHeld()

                    if (hatchCancelRequested) {
                        notifier.cancelAll()
                        _uiState.update {
                            it.copy(
                                phase =
                                    PetCreatePhase.Cancelled(
                                        drafts = ready.drafts,
                                        token = ready.token,
                                    ),
                            )
                        }
                        return@launch
                    }

                    val resolvedName = result.displayName.ifBlank { trimmedName }
                    val decodedInfo = result.pet?.let { decodeSpritePayload(it, resolvedName) }
                    notifier.showComplete(resolvedName)
                    _uiState.update {
                        it.copy(
                            phase =
                                PetCreatePhase.Hatched(
                                    slug = result.slug,
                                    displayName = resolvedName,
                                    warnings = result.warnings,
                                    petInfo = decodedInfo,
                                ),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (hatchResolvedByRecovery) return@launch
                    val message = e.message.orEmpty()
                    if (hatchCancelRequested || isCancelledError(message)) {
                        recoveryJob?.cancel()
                        recoveryJob = null
                        releaseLeaseIfHeld()
                        notifier.cancelAll()
                        _uiState.update {
                            it.copy(
                                phase =
                                    PetCreatePhase.Cancelled(
                                        drafts = ready.drafts,
                                        token = ready.token,
                                    ),
                            )
                        }
                        return@launch
                    }

                    val currentPhase = _uiState.value.phase as? PetCreatePhase.Hatching
                    val droppedSocket =
                        currentPhase?.reconnecting == true ||
                            latestConnectionStatus != ConnectionStatus.CONNECTED ||
                            isConnectionDropError(e)

                    if (droppedSocket && currentPhase != null && nowMs() < hatchDeadlineMs) {
                        _uiState.update { state ->
                            val phase = state.phase as? PetCreatePhase.Hatching ?: return@update state
                            state.copy(phase = phase.copy(reconnecting = true))
                        }
                        if (latestConnectionStatus == ConnectionStatus.CONNECTED) {
                            startReconnectRecovery(currentPhase.copy(reconnecting = true))
                        }
                        return@launch
                    }

                    recoveryJob?.cancel()
                    recoveryJob = null
                    releaseLeaseIfHeld()
                    val errorMsg = message.ifBlank { "Hatch failed" }
                    notifier.showFailed(trimmedName, errorMsg)
                    _uiState.update {
                        it.copy(
                            phase =
                                PetCreatePhase.Failed(
                                    message = errorMsg,
                                    drafts = ready.drafts,
                                    token = ready.token,
                                ),
                        )
                    }
                }
            }
    }

    fun cancelHatch() {
        val currentPhase = _uiState.value.phase as? PetCreatePhase.Hatching ?: return
        hatchCancelRequested = true
        recoveryJob?.cancel()
        recoveryJob = null
        _uiState.update { current ->
            val phase = current.phase as? PetCreatePhase.Hatching ?: return@update current
            current.copy(phase = phase.copy(cancelling = true))
        }
        sendCancel(currentPhase.cancelToken)
        if (currentPhase.reconnecting) {
            hatchJob?.cancel()
            releaseLeaseIfHeld()
            notifier.cancelAll()
            _uiState.update {
                it.copy(
                    phase =
                        PetCreatePhase.Cancelled(
                            drafts = currentPhase.drafts,
                            token = currentPhase.draftToken,
                        ),
                )
            }
        }
    }

    fun adoptHatchedPet() {
        val hatched = _uiState.value.phase as? PetCreatePhase.Hatched ?: return
        if (hatched.actionInFlight != null) return
        _uiState.update { current ->
            val phase = current.phase as? PetCreatePhase.Hatched ?: return@update current
            current.copy(phase = phase.copy(actionInFlight = PetHatchAction.Adopt, actionError = null))
        }
        viewModelScope.launch(dispatcher) {
            try {
                rpcCaller.call(RpcMethods.PET_SELECT, PetSlugParams(slug = hatched.slug))
                _uiState.update { current ->
                    val phase = current.phase as? PetCreatePhase.Hatched ?: return@update current
                    current.copy(
                        phase =
                            phase.copy(
                                actionInFlight = null,
                                actionError = null,
                                completedAction = PetHatchAction.Adopt,
                            ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { current ->
                    val phase = current.phase as? PetCreatePhase.Hatched ?: return@update current
                    current.copy(
                        phase =
                            phase.copy(
                                actionInFlight = null,
                                actionError = e.message?.ifBlank { "Could not adopt pet" } ?: "Could not adopt pet",
                            ),
                    )
                }
            }
        }
    }

    fun discardHatchedPet() {
        val hatched = _uiState.value.phase as? PetCreatePhase.Hatched ?: return
        if (hatched.actionInFlight != null) return
        _uiState.update { current ->
            val phase = current.phase as? PetCreatePhase.Hatched ?: return@update current
            current.copy(phase = phase.copy(actionInFlight = PetHatchAction.Discard, actionError = null))
        }
        viewModelScope.launch(dispatcher) {
            try {
                rpcCaller.call(RpcMethods.PET_REMOVE, PetSlugParams(slug = hatched.slug))
                _uiState.update { current ->
                    val phase = current.phase as? PetCreatePhase.Hatched ?: return@update current
                    current.copy(
                        phase =
                            phase.copy(
                                actionInFlight = null,
                                actionError = null,
                                completedAction = PetHatchAction.Discard,
                            ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { current ->
                    val phase = current.phase as? PetCreatePhase.Hatched ?: return@update current
                    current.copy(
                        phase =
                            phase.copy(
                                actionInFlight = null,
                                actionError = e.message?.ifBlank { "Could not discard pet" } ?: "Could not discard pet",
                            ),
                    )
                }
            }
        }
    }

    fun returnToDrafts() {
        val phase = _uiState.value.phase
        val (drafts, token) =
            when (phase) {
                is PetCreatePhase.Failed -> phase.drafts to phase.token
                is PetCreatePhase.Cancelled -> phase.drafts to phase.token
                else -> return
            }
        if (drafts.isNotEmpty() && !token.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    phase =
                        PetCreatePhase.DraftsReady(
                            token = token,
                            drafts = drafts,
                            selectedIndex = drafts.firstOrNull()?.index,
                        ),
                )
            }
        } else {
            _uiState.update { it.copy(phase = PetCreatePhase.Idle) }
        }
    }

    private fun startReconnectRecovery(hatching: PetCreatePhase.Hatching) {
        if (recoveryJob?.isActive == true) return
        recoveryJob =
            viewModelScope.launch(dispatcher) {
                while (true) {
                    val current = _uiState.value.phase as? PetCreatePhase.Hatching ?: return@launch
                    val gallery =
                        runCatching {
                            rpcCaller.call(RpcMethods.PET_GALLERY, PetGalleryParams(localOnly = true))
                        }.getOrNull()

                    val match =
                        gallery?.pets?.firstOrNull { entry ->
                            entry.generated &&
                                entry.slug !in hatchPreSnapshotSlugs &&
                                matchesHatchedEntry(entry, current.petName)
                        }

                    if (match != null) {
                        hatchResolvedByRecovery = true
                        hatchJob?.cancel()
                        releaseLeaseIfHeld()
                        val resolvedName = match.displayName.ifBlank { current.petName }
                        notifier.showComplete(resolvedName)
                        _uiState.update {
                            it.copy(
                                phase =
                                    PetCreatePhase.Hatched(
                                        slug = match.slug,
                                        displayName = resolvedName,
                                        warnings = emptyList(),
                                        petInfo = null,
                                    ),
                            )
                        }
                        return@launch
                    }

                    val remainingMs = hatchDeadlineMs - nowMs()
                    if (remainingMs <= 0L) {
                        hatchJob?.cancel()
                        releaseLeaseIfHeld()
                        val timeoutMsg = "Hatch timed out after reconnecting"
                        notifier.showFailed(current.petName, timeoutMsg)
                        _uiState.update {
                            it.copy(
                                phase =
                                    PetCreatePhase.Failed(
                                        message = timeoutMsg,
                                        drafts = current.drafts,
                                        token = current.draftToken,
                                    ),
                            )
                        }
                        return@launch
                    }

                    delay(minOf(HATCH_RECOVERY_POLL_INTERVAL_MS, remainingMs))
                }
            }
    }

    private fun handleGenerateProgress(event: WsEvent.PetGenerateProgress) {
        val currentPhase = _uiState.value.phase as? PetCreatePhase.Generating ?: return
        val incomingToken = event.token.takeIf { it.isNotBlank() } ?: return

        val expectedToken = activeGenerateToken
        if (expectedToken == null) {
            activeGenerateToken = incomingToken
            if (pendingGenerateCancel) {
                pendingGenerateCancel = false
                sendCancel(incomingToken)
            }
        } else if (incomingToken != expectedToken) {
            return
        }

        val updatedDrafts =
            if (event.index != null && !event.dataUri.isNullOrBlank()) {
                val filtered = currentPhase.drafts.filterNot { it.index == event.index }
                (filtered + PetDraft(index = event.index, dataUri = event.dataUri)).sortedBy { it.index }
            } else {
                currentPhase.drafts
            }

        val updatedCount = if (event.count > 0) event.count else currentPhase.expectedCount
        _uiState.update { current ->
            val phase = current.phase as? PetCreatePhase.Generating ?: return@update current
            current.copy(
                phase =
                    phase.copy(
                        token = activeGenerateToken,
                        expectedCount = updatedCount,
                        drafts = updatedDrafts,
                    ),
            )
        }
    }

    private fun handleHatchProgress(event: WsEvent.PetHatchProgress) {
        val current = _uiState.value.phase as? PetCreatePhase.Hatching ?: return
        val updated =
            current.copy(
                rowState = event.state?.takeIf { it.isNotBlank() } ?: current.rowState,
                done = event.done ?: current.done,
                total = event.total ?: current.total,
                detail = event.detail?.takeIf { it.isNotBlank() } ?: current.detail,
                reconnecting = false,
            )
        _uiState.update { state ->
            if (state.phase is PetCreatePhase.Hatching) {
                state.copy(phase = updated)
            } else {
                state
            }
        }
        notifier.showProgress(
            petName = updated.petName,
            statusText = updated.progressLabel ?: "Hatching…",
            done = updated.done.takeIf { updated.total > 0 },
            total = updated.total.takeIf { it > 0 },
        )
    }

    private suspend fun decodeSpritePayload(
        payload: PetSpritePayload,
        fallbackName: String,
    ): PetUiInfo? {
        val b64 = payload.spritesheetBase64?.takeIf { it.isNotBlank() } ?: return null
        val bitmap =
            withContext(decodeDispatcher) {
                val bytes =
                    runCatching { Base64.getDecoder().decode(b64) }
                        .getOrNull()
                        ?.takeIf { it.isNotEmpty() }
                        ?: return@withContext null
                decodeBitmap(bytes)
            } ?: return null

        return PetUiInfo(
            enabled = true,
            slug = payload.slug,
            displayName = payload.displayName ?: fallbackName,
            spritesheetRevision = payload.spritesheetRevision,
            scale = payload.scale?.toFloat()?.let(PetUiInfo::clampScale) ?: PetUiInfo.DEFAULT_SCALE,
            frameW = payload.frameW?.takeIf { it > 0 } ?: PetUiInfo.DEFAULT_FRAME_W,
            frameH = payload.frameH?.takeIf { it > 0 } ?: PetUiInfo.DEFAULT_FRAME_H,
            framesPerState = payload.framesPerState?.takeIf { it > 0 } ?: PetUiInfo.DEFAULT_FRAMES_PER_STATE,
            framesByState = payload.framesByState.orEmpty(),
            framesByRow = payload.framesByRow.orEmpty(),
            loopMs = payload.loopMs?.takeIf { it > 0 } ?: PetUiInfo.DEFAULT_LOOP_MS,
            stateRows = payload.stateRows,
            bitmap = bitmap,
        )
    }

    private fun sendCancel(token: String) {
        viewModelScope.launch(dispatcher) {
            runCatching {
                rpcCaller.call(RpcMethods.PET_CANCEL, PetCancelParams(token = token))
            }
        }
    }

    private fun acquireLeaseIfNeeded() {
        if (!hatchLeaseHeld) {
            hatchLeaseHeld = true
            hatchLease.acquire()
        }
    }

    private fun releaseLeaseIfHeld() {
        if (hatchLeaseHeld) {
            hatchLeaseHeld = false
            hatchLease.release()
        }
    }

    override fun onCleared() {
        super.onCleared()
        recoveryJob?.cancel()
        hatchJob?.cancel()
        generateJob?.cancel()
        releaseLeaseIfHeld()
        notifier.cancelAll()
    }

    private fun isCancelledError(message: String): Boolean = message.contains("cancel", ignoreCase = true)

    private fun isConnectionDropError(error: Exception): Boolean {
        if (error is HermesWsClient.HermesRpcException) return false
        val msg = error.message.orEmpty()
        return msg.contains("disconnect", ignoreCase = true) ||
            msg.contains("closed", ignoreCase = true) ||
            msg.contains("socket", ignoreCase = true) ||
            msg.contains("connection", ignoreCase = true)
    }

    private fun matchesHatchedEntry(
        entry: PetGalleryEntry,
        requestedName: String,
    ): Boolean {
        val target = requestedName.trim()
        if (entry.displayName.equals(target, ignoreCase = true)) return true
        val normalizedTarget = target.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return normalizedTarget.isNotEmpty() && entry.slug.equals(normalizedTarget, ignoreCase = true)
    }

    companion object {
        const val PET_CREATE_RPC_TIMEOUT_MS: Long = 15L * 60_000L
        const val HATCH_RECOVERY_POLL_INTERVAL_MS: Long = 5_000L

        internal fun suggestPetName(prompt: String): String {
            val cleaned =
                prompt
                    .trim()
                    .replace(Regex("^(a|an|the)\\s+", RegexOption.IGNORE_CASE), "")
                    .split(Regex("\\s+"))
                    .filter { it.isNotBlank() }
                    .take(2)
                    .joinToString(" ") { word ->
                        word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                    }
            return cleaned.take(24)
        }
    }
}
