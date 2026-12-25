package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.LiveAuthFallback
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveStatusResponse
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.repository.VoiceLiveGrantCache
import com.m57.hermescontrol.data.repository.VoiceLiveRepository
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.voice.audio.CallAudioRoute
import com.m57.hermescontrol.voice.audio.CallAudioRouter
import com.m57.hermescontrol.voice.live.LiveSpeaker
import com.m57.hermescontrol.voice.live.LiveTranscriptFragment
import com.m57.hermescontrol.voice.live.LiveVoicePromptBuilder
import com.m57.hermescontrol.voice.live.VoiceLiveCallController
import com.m57.hermescontrol.voice.live.VoiceLiveCallServiceController
import com.m57.hermescontrol.voice.live.VoiceLiveCaption
import com.m57.hermescontrol.voice.live.VoiceLiveDelegationAction
import com.m57.hermescontrol.voice.live.VoiceLiveDelegationOptions
import com.m57.hermescontrol.voice.live.VoiceLiveHandlers
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveReplyAction
import com.m57.hermescontrol.voice.live.VoiceLiveReplyLedger
import com.m57.hermescontrol.voice.live.VoiceLiveTransport
import com.m57.hermescontrol.voice.live.VoiceLiveTransportFactory
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Outcome of submitting a delegated voice prompt into the active chat session. */
data class VoiceLiveSubmitResult(
    val accepted: Boolean,
    val voiceStopped: Boolean = false,
)

/**
 * Orchestrates the Live Voice call lifecycle inside [ChatViewModel]:
 * - Refreshes `/api/audio/voice-live/status` and prewarms WebSocket grants (`gemini-live`,
 *   `grok-live`, `elevenlabs-live`), skipping `gpt-live` and `chained`.
 * - Bridges `VoiceLiveTransport` delegations into normal Hermes chat turns (`surface="voice-live"`,
 *   `voice_context`, `voice_turn=true`) with generation fencing so barge-in / steer never leaks
 *   stale tokens.
 * - Forwards active-session WS tool & reply events into `think()` / `speak()` / `wrapUp()`.
 * - Coordinates `CallAudioRouter` and `VoiceLiveCallService` without cancelling in-flight chat
 *   turns when the user hangs up.
 */
class ChatVoiceLiveDelegate(
    private val fetchStatus: suspend (DataScope) -> NetworkResult<VoiceLiveStatusResponse>,
    private val grantCache: VoiceLiveGrantCache,
    private val transportFactory: VoiceLiveTransportFactory,
    private val audioRouterFactory: (onFocusLostPermanent: () -> Unit) -> CallAudioRouter,
    private val serviceController: VoiceLiveCallServiceController,
    private val scopeProvider: () -> DataScope?,
    private val historyProvider: () -> List<VoiceLiveHistoryMessage>,
    private val submitDelegatedPrompt: suspend (
        prompt: String,
        voiceContext: String?,
        generation: Long,
    ) -> VoiceLiveSubmitResult,
    private val coroutineScope: CoroutineScope,
    private val enableElapsedTicker: Boolean = true,
) {
    constructor(
        repository: VoiceLiveRepository,
        grantCache: VoiceLiveGrantCache,
        transportFactory: VoiceLiveTransportFactory,
        audioRouterFactory: (onFocusLostPermanent: () -> Unit) -> CallAudioRouter,
        serviceController: VoiceLiveCallServiceController,
        scopeProvider: () -> DataScope?,
        historyProvider: () -> List<VoiceLiveHistoryMessage>,
        submitDelegatedPrompt: suspend (
            prompt: String,
            voiceContext: String?,
            generation: Long,
        ) -> VoiceLiveSubmitResult,
        coroutineScope: CoroutineScope,
    ) : this(
        fetchStatus = { scope -> repository.fetchStatus(scope) },
        grantCache = grantCache,
        transportFactory = transportFactory,
        audioRouterFactory = audioRouterFactory,
        serviceController = serviceController,
        scopeProvider = scopeProvider,
        historyProvider = historyProvider,
        submitDelegatedPrompt = submitDelegatedPrompt,
        coroutineScope = coroutineScope,
    )

    private val _status = MutableStateFlow<VoiceLiveStatusResponse?>(null)
    val status: StateFlow<VoiceLiveStatusResponse?> = _status.asStateFlow()

    private val _statusSettled = MutableStateFlow(false)

    /** True once [refreshStatus] has completed at least once for the current scope. */
    val statusSettled: StateFlow<Boolean> = _statusSettled.asStateFlow()

    private val _uiState = MutableStateFlow(VoiceLiveUiState())
    val uiState: StateFlow<VoiceLiveUiState> = _uiState.asStateFlow()

    private val delegationGen = AtomicLong(0L)
    private val captionCounter = AtomicInteger(0)
    private val replyLedger = VoiceLiveReplyLedger()
    private val streamBuffer = StringBuilder()

    @Volatile
    private var activeTransport: VoiceLiveTransport? = null

    @Volatile
    private var activeAudioRouter: CallAudioRouter? = null

    @Volatile
    private var activeCallScope: DataScope? = null

    @Volatile
    private var activeDelegationId: String? = null

    @Volatile
    private var delegatedThrough: LiveTranscriptFragment? = null

    private var startJob: Job? = null
    private var tickerJob: Job? = null
    private var audioRouteJob: Job? = null

    val currentDelegationGeneration: Long
        get() = delegationGen.get()

    /** Fetch live engine status for [scope] and prewarm if the resolved engine is prewarmable. */
    fun refreshStatus(scope: DataScope? = scopeProvider()) {
        val targetScope = scope ?: return
        coroutineScope.launch {
            when (val result = fetchStatus(targetScope)) {
                is NetworkResult.Success -> {
                    val normalized = result.data.normalized()
                    _status.value = normalized
                    _statusSettled.value = true
                    val resolved = normalized.resolvedMode
                    if (resolved in VoiceLiveMode.PREWARMABLE && normalized.statusOf(resolved)?.available == true) {
                        grantCache.prewarm(targetScope, resolved, historyProvider(), coroutineScope)
                    }
                }

                is NetworkResult.Failure -> {
                    // Older gateways without /api/audio/voice-live/status simply hide the live trigger.
                    _status.value = null
                    _statusSettled.value = true
                }
            }
        }
    }

    /** Called when the user switches gateway or agent profile. */
    fun onScopeChanged(newScope: DataScope?) {
        if (activeTransport != null && activeCallScope != newScope) {
            endCall("scope_changed")
        }
        grantCache.clear()
        _statusSettled.value = false
        refreshStatus(newScope)
    }

    /** Start a full-duplex Live Voice call with the resolved (or overridden) live engine. */
    fun startCall(engineOverride: VoiceLiveMode? = null) {
        if (_uiState.value.isActive) return
        val scope = scopeProvider() ?: return
        val statusSnapshot = _status.value
        val engine =
            engineOverride
                ?: statusSnapshot?.activeLiveEngine
                ?: return
        if (!engine.isLiveEngine) return

        val engineStatus = statusSnapshot?.statusOf(engine)
        val audioRouter =
            audioRouterFactory {
                endCall("audio_focus_lost")
            }
        if (!audioRouter.acquire()) {
            _uiState.value =
                VoiceLiveUiState(
                    phase = VoiceLivePhase.ERROR,
                    engine = engine,
                    errorMessage = "Could not acquire call audio focus.",
                )
            return
        }

        activeAudioRouter = audioRouter
        activeCallScope = scope
        delegatedThrough = null
        activeDelegationId = null
        replyLedger.reset()
        streamBuffer.setLength(0)

        val initialState =
            VoiceLiveUiState(
                phase = VoiceLivePhase.CONNECTING,
                engine = engine,
                model = engineStatus?.model.orEmpty(),
                voice = engineStatus?.voice.orEmpty(),
                isMuted = false,
                isExpanded = true,
                audioRoute = audioRouter.state.value.activeRoute,
                availableRoutes = audioRouter.state.value.availableRoutes,
            )
        _uiState.value = initialState

        VoiceLiveCallController.onToggleMute = { toggleMute() }
        VoiceLiveCallController.onHangUp = { endCall("notification_hangup") }
        serviceController.start(initialState.engineDisplayName, isMuted = false)

        audioRouteJob?.cancel()
        audioRouteJob =
            coroutineScope.launch {
                audioRouter.state.collect { routeState ->
                    _uiState.update {
                        it.copy(
                            audioRoute = routeState.activeRoute,
                            availableRoutes = routeState.availableRoutes,
                        )
                    }
                }
            }

        val handlers = buildHandlers()
        val transport = transportFactory.create(engine, scope, handlers, coroutineScope)
        activeTransport = transport

        startJob?.cancel()
        startJob =
            coroutineScope.launch {
                try {
                    transport.start(historyProvider())
                    if (activeTransport !== transport) return@launch
                    _uiState.update { it.copy(phase = VoiceLivePhase.LISTENING, errorMessage = null) }
                    if (enableElapsedTicker) startElapsedTicker()
                } catch (e: Exception) {
                    if (activeTransport !== transport) return@launch
                    val msg = e.message?.ifBlank { null } ?: "Could not connect to ${initialState.engineDisplayName}."
                    teardownResources(keepError = msg, engine = engine)
                }
            }
    }

    /** End the active call without cancelling any Hermes turn already running in chat. */
    fun endCall(
        @Suppress("UNUSED_PARAMETER") reason: String = "hangup",
    ) {
        if (activeTransport == null && activeAudioRouter == null && _uiState.value.phase == VoiceLivePhase.IDLE) {
            return
        }
        teardownResources(keepError = null, engine = null)
    }

    fun toggleMute() {
        val transport = activeTransport ?: return
        val nextMuted = !_uiState.value.isMuted
        transport.setMuted(nextMuted)
        _uiState.update { it.copy(isMuted = nextMuted) }
        serviceController.update(_uiState.value.engineDisplayName, nextMuted)
    }

    fun setExpanded(expanded: Boolean) {
        if (!_uiState.value.isActive) return
        _uiState.update { it.copy(isExpanded = expanded) }
    }

    fun selectAudioRoute(route: CallAudioRoute) {
        activeAudioRouter?.selectRoute(route)
    }

    fun dismissError() {
        if (_uiState.value.phase == VoiceLivePhase.ERROR) {
            _uiState.value = VoiceLiveUiState()
        }
    }

    /**
     * Observe active-session WS events from `ChatViewModel`. Ignores events when no voice
     * delegation is in flight or when [generation] does not match the latest delegation.
     */
    fun onWsEvent(
        event: WsEvent,
        generation: Long = delegationGen.get(),
    ) {
        val transport = activeTransport ?: return
        val delegationId = activeDelegationId ?: return
        if (generation != delegationGen.get()) return

        when (event) {
            is WsEvent.ToolStart -> {
                val label = event.name?.takeIf { it.isNotBlank() }?.let { "Running $it…" } ?: "Working…"
                _uiState.update { it.copy(activeToolStatus = label) }
                transport.think(delegationId, label)
            }

            is WsEvent.ToolProgress -> {
                val preview = event.preview?.trim()?.takeIf { it.isNotEmpty() }
                val label = preview ?: event.name?.let { "Running $it…" } ?: return
                _uiState.update { it.copy(activeToolStatus = label) }
                transport.think(delegationId, label)
            }

            is WsEvent.ToolComplete -> {
                _uiState.update { it.copy(activeToolStatus = null) }
            }

            is WsEvent.MessageToken -> {
                if (event.token.isEmpty()) return
                streamBuffer.append(event.token)
                val actions = replyLedger.update(streamBuffer.toString(), final = false, sealed = false)
                dispatchReplyActions(transport, delegationId, actions)
            }

            is WsEvent.MessageComplete -> {
                val finalText = event.text.ifBlank { streamBuffer.toString() }
                val actions = replyLedger.update(finalText, final = true, sealed = true)
                dispatchReplyActions(transport, delegationId, actions)
                activeDelegationId = null
                streamBuffer.setLength(0)
                replyLedger.reset()
                _uiState.update {
                    if (it.isActive) {
                        it.copy(phase = VoiceLivePhase.LISTENING, activeToolStatus = null)
                    } else {
                        it
                    }
                }
            }

            else -> {}
        }
    }

    private fun dispatchReplyActions(
        transport: VoiceLiveTransport,
        delegationId: String,
        actions: List<VoiceLiveReplyAction>,
    ) {
        if (actions.isEmpty()) return
        _uiState.update {
            if (it.isActive) it.copy(phase = VoiceLivePhase.SPEAKING) else it
        }
        for (action in actions) {
            when (action) {
                is VoiceLiveReplyAction.Speak -> {
                    transport.speak(delegationId, action.text)
                }

                is VoiceLiveReplyAction.WrapUp -> {
                    transport.wrapUp(delegationId, action.fullAnswer, action.remainingItems)
                }
            }
        }
    }

    private fun buildHandlers(): VoiceLiveHandlers =
        object : VoiceLiveHandlers {
            override suspend fun onDelegation(
                delegationId: String,
                context: List<LiveTranscriptFragment>,
                options: VoiceLiveDelegationOptions?,
            ) {
                val transport = activeTransport ?: return
                if (options?.action == VoiceLiveDelegationAction.CANCEL) {
                    delegationGen.incrementAndGet()
                    activeDelegationId = null
                    streamBuffer.setLength(0)
                    replyLedger.reset()
                    transport.dropQueuedSpeech()
                    _uiState.update {
                        if (it.isActive) it.copy(phase = VoiceLivePhase.LISTENING, activeToolStatus = null) else it
                    }
                    return
                }

                val heard = LiveVoicePromptBuilder.delegationPrompt(context, delegatedThrough)
                val words = LiveVoicePromptBuilder.delegationTurn(heard, options, transport.userWordsSettled())
                val prompt = words.prompt.trim()
                if (prompt.isEmpty()) return

                if (LiveVoicePromptBuilder.isStopPhrase(prompt)) {
                    endCall("stop_phrase")
                    return
                }

                // Supersede any previous delegation cleanly before submitting the new turn.
                val previousDelegation = activeDelegationId
                val generation = delegationGen.incrementAndGet()
                if (previousDelegation != null || options?.action == VoiceLiveDelegationAction.STEER) {
                    transport.dropQueuedSpeech()
                }
                activeDelegationId = delegationId
                delegatedThrough = heard.through
                streamBuffer.setLength(0)
                replyLedger.reset()
                _uiState.update {
                    if (it.isActive) it.copy(phase = VoiceLivePhase.THINKING, activeToolStatus = null) else it
                }

                val voiceContext = (heard.context + words.restatement).trim().ifEmpty { null }
                val submitResult = submitDelegatedPrompt(prompt, voiceContext, generation)
                if (generation != delegationGen.get()) return
                if (submitResult.voiceStopped) {
                    endCall("voice_stopped")
                } else if (!submitResult.accepted) {
                    activeDelegationId = null
                    _uiState.update {
                        if (it.isActive) it.copy(phase = VoiceLivePhase.LISTENING) else it
                    }
                }
            }

            override fun onError(
                message: String,
                fatal: Boolean,
            ) {
                if (fatal) {
                    teardownResources(keepError = message, engine = _uiState.value.engine)
                } else {
                    _uiState.update { it.copy(errorMessage = message) }
                }
            }

            override fun onClosed(
                reason: String,
                usageSeconds: Long?,
            ) {
                if (activeTransport != null) {
                    teardownResources(keepError = null, engine = null)
                }
            }

            override fun onTranscript(fragment: LiveTranscriptFragment) {
                val text = fragment.text.trim()
                if (text.isEmpty()) return
                _uiState.update { state ->
                    val updated = appendCaption(state.captions, fragment, text)
                    state.copy(
                        captions = updated,
                        liveHearingText = if (fragment.speaker == LiveSpeaker.USER) "" else state.liveHearingText,
                    )
                }
            }

            override fun onUserHearing(text: String) {
                _uiState.update { it.copy(liveHearingText = text.trim()) }
            }

            override fun onTranscriptCut(
                item: String,
                heard: String,
            ) {
                _uiState.update { state ->
                    val updated =
                        state.captions.mapNotNull { caption ->
                            if (caption.itemId == item) {
                                if (heard.isBlank()) null else caption.copy(text = heard)
                            } else {
                                caption
                            }
                        }
                    state.copy(captions = updated)
                }
            }

            override fun onSpeakingChange(speaking: Boolean) {
                _uiState.update { state ->
                    if (!state.isActive) {
                        state
                    } else if (speaking) {
                        state.copy(phase = VoiceLivePhase.SPEAKING)
                    } else if (activeDelegationId != null) {
                        state.copy(phase = VoiceLivePhase.THINKING)
                    } else {
                        state.copy(phase = VoiceLivePhase.LISTENING)
                    }
                }
            }

            override fun onUserSpeaking(speaking: Boolean) {
                if (speaking && _uiState.value.phase == VoiceLivePhase.SPEAKING) {
                    _uiState.update { it.copy(phase = VoiceLivePhase.LISTENING) }
                }
            }

            override fun onMicLevel(level: Float) {
                _uiState.update { it.copy(micLevel = level.coerceIn(0f, 1f)) }
            }

            override fun onAssistantLevel(level: Float) {
                _uiState.update { it.copy(assistantLevel = level.coerceIn(0f, 1f)) }
            }

            override fun onAuthFallback(fallback: LiveAuthFallback) {
                val notice =
                    fallback.detail?.takeIf { it.isNotBlank() }
                        ?: "Switched to API key (${fallback.reason ?: "fallback"})."
                _uiState.update { it.copy(authFallbackNotice = notice) }
            }
        }

    private fun appendCaption(
        existing: List<VoiceLiveCaption>,
        fragment: LiveTranscriptFragment,
        text: String,
    ): List<VoiceLiveCaption> {
        val last = existing.lastOrNull()
        val merged =
            if (last != null &&
                last.speaker == fragment.speaker &&
                !last.isProvisional &&
                (fragment.item == null || last.itemId == fragment.item)
            ) {
                val sep = if (last.text.endsWith(" ") || text.startsWith(" ")) "" else " "
                existing.dropLast(1) + last.copy(text = (last.text + sep + text).trim())
            } else {
                existing +
                    VoiceLiveCaption(
                        id = "cap_${captionCounter.incrementAndGet()}",
                        speaker = fragment.speaker,
                        text = text,
                        itemId = fragment.item,
                    )
            }
        return if (merged.size > MAX_CAPTIONS) merged.takeLast(MAX_CAPTIONS) else merged
    }

    private fun startElapsedTicker() {
        tickerJob?.cancel()
        tickerJob =
            coroutineScope.launch {
                while (isActive && _uiState.value.isActive) {
                    delay(1_000L)
                    _uiState.update { state ->
                        if (state.isActive) state.copy(elapsedSeconds = state.elapsedSeconds + 1L) else state
                    }
                }
            }
    }

    private fun teardownResources(
        keepError: String?,
        engine: VoiceLiveMode?,
    ) {
        startJob?.cancel()
        startJob = null
        tickerJob?.cancel()
        tickerJob = null
        audioRouteJob?.cancel()
        audioRouteJob = null

        val transport = activeTransport
        activeTransport = null
        activeCallScope = null
        activeDelegationId = null
        delegatedThrough = null
        delegationGen.incrementAndGet()
        streamBuffer.setLength(0)
        replyLedger.reset()

        VoiceLiveCallController.onToggleMute = null
        VoiceLiveCallController.onHangUp = null

        runCatching { transport?.close() }
        val router = activeAudioRouter
        activeAudioRouter = null
        runCatching { router?.release() }
        runCatching { serviceController.stop() }

        _uiState.value =
            if (keepError != null) {
                VoiceLiveUiState(
                    phase = VoiceLivePhase.ERROR,
                    engine = engine,
                    errorMessage = keepError,
                )
            } else {
                VoiceLiveUiState()
            }
    }

    private companion object {
        const val MAX_CAPTIONS = 60
    }
}
