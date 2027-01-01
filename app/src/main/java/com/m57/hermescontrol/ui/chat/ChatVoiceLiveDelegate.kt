package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.LiveAuthFallback
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveStatusResponse
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.repository.VoiceLiveGrantCache
import com.m57.hermescontrol.data.repository.VoiceLiveRepository
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.voice.audio.CallAudioRoute
import com.m57.hermescontrol.voice.audio.CallAudioRouter
import com.m57.hermescontrol.voice.live.LiveSpeaker
import com.m57.hermescontrol.voice.live.LiveTranscriptFragment
import com.m57.hermescontrol.voice.live.LiveVoicePromptBuilder
import com.m57.hermescontrol.voice.live.VoiceCallCommand
import com.m57.hermescontrol.voice.live.VoiceLiveCallController
import com.m57.hermescontrol.voice.live.VoiceLiveCallServiceController
import com.m57.hermescontrol.voice.live.VoiceLiveCaption
import com.m57.hermescontrol.voice.live.VoiceLiveDelegationAction
import com.m57.hermescontrol.voice.live.VoiceLiveDelegationOptions
import com.m57.hermescontrol.voice.live.VoiceLiveHandlers
import com.m57.hermescontrol.voice.live.VoiceLiveHttpException
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveReplyAction
import com.m57.hermescontrol.voice.live.VoiceLiveReplyLedger
import com.m57.hermescontrol.voice.live.VoiceLiveTransport
import com.m57.hermescontrol.voice.live.VoiceLiveTransportFactory
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import com.m57.hermescontrol.voice.live.isVoiceLiveLimit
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
    /** History the next call will start with; it differs from the open chat when calls get their own chat. */
    private val prewarmHistoryProvider: () -> List<VoiceLiveHistoryMessage> = historyProvider,
    /** Runs the transports. It outlives the chat so a hang-up can still release the session it closed. */
    private val transportScope: CoroutineScope = coroutineScope,
    /** Keeps the chat's socket for as long as the call runs, so spoken requests get out behind a locked screen. */
    private val holdConnection: (DataScope) -> Unit = {},
    private val releaseConnection: () -> Unit = {},
    /** True when the user is heard speaking, false when a new call starts. */
    private val onUserWords: (heard: Boolean) -> Unit = {},
    private val spokenCallConsent: () -> Any? = { null },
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
        prewarmHistoryProvider: () -> List<VoiceLiveHistoryMessage> = historyProvider,
        transportScope: CoroutineScope = coroutineScope,
        holdConnection: (DataScope) -> Unit = {},
        releaseConnection: () -> Unit = {},
        onUserWords: (heard: Boolean) -> Unit = {},
        spokenCallConsent: () -> Any? = { null },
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
        prewarmHistoryProvider = prewarmHistoryProvider,
        transportScope = transportScope,
        holdConnection = holdConnection,
        releaseConnection = releaseConnection,
        onUserWords = onUserWords,
        spokenCallConsent = spokenCallConsent,
    )

    private val _status = MutableStateFlow<VoiceLiveStatusResponse?>(null)
    val status: StateFlow<VoiceLiveStatusResponse?> = _status.asStateFlow()

    private val _statusSettled = MutableStateFlow(false)

    /** True once [refreshStatus] has completed at least once for the current scope. */
    val statusSettled: StateFlow<Boolean> = _statusSettled.asStateFlow()

    @Volatile
    var statusWasLimited: Boolean = false
        private set

    private val _uiState = MutableStateFlow(VoiceLiveUiState())
    val uiState: StateFlow<VoiceLiveUiState> = _uiState.asStateFlow()

    private val delegationGen = AtomicLong(0L)

    /** Identifies one call. A transport that is still closing must not act on the call that replaced it. */
    private val callGen = AtomicLong(0L)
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
    private var delegationWaiting = false

    /**
     * The transport has assistant audio that has not finished playing. Text completion and a user
     * transcript must not show Listening over that: later chunks do not repeat speaking=true.
     */
    @Volatile
    private var assistantPlaying: Boolean = false

    @Volatile
    private var delegatedThrough: LiveTranscriptFragment? = null

    private var startJob: Job? = null
    private var tickerJob: Job? = null
    private var audioRouteJob: Job? = null
    private val muteLock = Any()
    private val transcriptLock = Any()

    val currentDelegationGeneration: Long
        get() = delegationGen.get()

    /** Fetch live engine status for [scope] and prewarm if the resolved engine is prewarmable. */
    fun refreshStatus(scope: DataScope? = scopeProvider()): Job? {
        val targetScope = scope ?: return null
        return coroutineScope.launch {
            val result = fetchStatus(targetScope)
            // A reply that lost a race with an agent switch must not pick the new agent's engine, and must
            // not prewarm the old gateway with the new agent's history.
            if (scopeProvider() != targetScope) return@launch
            when (result) {
                is NetworkResult.Success -> {
                    val normalized = result.data.normalized()
                    _status.value = normalized
                    statusWasLimited = false
                    _statusSettled.value = true
                    val resolved = normalized.resolvedMode
                    if (resolved in VoiceLiveMode.PREWARMABLE && normalized.statusOf(resolved)?.available == true) {
                        grantCache.prewarm(targetScope, resolved, prewarmHistoryProvider(), coroutineScope)
                    }
                }

                is NetworkResult.Failure -> {
                    // Older gateways without /api/audio/voice-live/status simply hide the live trigger.
                    _status.value = null
                    statusWasLimited = (result.error as? NetworkError.Http)?.code.isVoiceLiveLimit()
                    _statusSettled.value = true
                }
            }
        }
    }

    /** Called when the user switches gateway or agent profile. */
    fun onScopeChanged(newScope: DataScope?) {
        if (activeCallScope != null && activeCallScope != newScope) {
            endCall("scope_changed")
        }
        grantCache.clear()
        statusWasLimited = false
        _statusSettled.value = false
        refreshStatus(newScope)
    }

    private fun observeAudioRoute(audioRouter: CallAudioRouter) {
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
    }

    /**
     * Start a full-duplex Live Voice call with the resolved (or overridden) live engine.
     *
     * [prepareSession] runs while the call shows as connecting and returns an error message, or null once
     * the chat session is ready. No transport exists until then, so hanging up or a failure starts no call.
     */
    fun startCall(
        engineOverride: VoiceLiveMode? = null,
        prepareSession: (suspend () -> String?)? = null,
    ) {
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
        holdConnection(scope)
        delegatedThrough = null
        activeDelegationId = null
        delegationWaiting = false
        assistantPlaying = false
        replyLedger.reset()
        streamBuffer.setLength(0)

        val initialState =
            VoiceLiveUiState(
                phase = VoiceLivePhase.CONNECTING,
                engine = engine,
                model = engineStatus?.model.orEmpty(),
                voice = engineStatus?.voice.orEmpty(),
                isMuted = false,
                isVoiceSilenced = false,
                isExpanded = true,
                audioRoute = audioRouter.state.value.activeRoute,
                availableRoutes = audioRouter.state.value.availableRoutes,
            )
        _uiState.value = initialState

        VoiceLiveCallController.onToggleMute = { toggleMute() }
        VoiceLiveCallController.onHangUp = { endCall("notification_hangup") }
        serviceController.start(initialState.engineDisplayName, isMuted = false)

        observeAudioRoute(audioRouter)

        onUserWords(false)
        connectCall(engine, scope, initialState, prepareSession)
    }

    private fun connectCall(
        engine: VoiceLiveMode,
        scope: DataScope,
        initialState: VoiceLiveUiState,
        prepareSession: (suspend () -> String?)?,
    ) {
        val call = callGen.incrementAndGet()
        val handlers = buildHandlers(call)
        val createTransport = {
            val created = transportFactory.create(engine, scope, handlers, transportScope)
            // Publish only after the mute chosen while this was still connecting, so a tap in between is not lost.
            synchronized(muteLock) {
                activeTransport = created
                created.setMuted(_uiState.value.isMuted)
                created.setVoiceSilenced(_uiState.value.isVoiceSilenced)
            }
            created
        }
        val immediateTransport =
            try {
                if (prepareSession == null) createTransport() else null
            } catch (e: Exception) {
                teardownResources(keepError = e.message ?: "Could not start the call.", engine = engine)
                return
            }

        startJob?.cancel()
        startJob =
            coroutineScope.launch {
                try {
                    if (prepareSession != null) {
                        val error = prepareSession()
                        if (callGen.get() != call || !isActive) return@launch
                        if (error != null) {
                            teardownResources(keepError = error, engine = engine)
                            return@launch
                        }
                        if (scopeProvider() != scope) {
                            endCall("scope_changed")
                            return@launch
                        }
                    }
                    val transport = immediateTransport ?: createTransport()
                    transport.start(historyProvider())
                    if (callGen.get() != call) return@launch
                    _uiState.update {
                        if (it.phase == VoiceLivePhase.CONNECTING) {
                            it.copy(phase = callPhase(it.isVoiceSilenced))
                        } else {
                            it
                        }
                    }
                    if (enableElapsedTicker) startElapsedTicker()
                } catch (e: Exception) {
                    if (callGen.get() != call) return@launch
                    val msg = e.message?.ifBlank { null } ?: "Could not connect to ${initialState.engineDisplayName}."
                    teardownResources(
                        keepError = msg,
                        engine = engine,
                        isLimitError = (e as? VoiceLiveHttpException)?.code.isVoiceLiveLimit(),
                    )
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
        // Connecting has no transport yet. The choice is kept, shown on the notification, and applied when it opens.
        if (!_uiState.value.isActive) return
        val nextMuted: Boolean
        val label: String
        synchronized(muteLock) {
            nextMuted = !_uiState.value.isMuted
            _uiState.update { it.copy(isMuted = nextMuted, commandRejection = null) }
            activeTransport?.setMuted(nextMuted)
            label = _uiState.value.engineDisplayName
        }
        serviceController.update(label, nextMuted)
    }

    fun toggleVoiceSilenced() {
        if (!_uiState.value.isActive) return
        synchronized(muteLock) {
            val silenced = !_uiState.value.isVoiceSilenced
            activeTransport?.setVoiceSilenced(silenced)
            _uiState.update { state ->
                if (!state.isActive) return@update state
                val phase = if (state.phase == VoiceLivePhase.CONNECTING) state.phase else callPhase(silenced)
                state.copy(isVoiceSilenced = silenced, phase = phase)
            }
        }
    }

    private fun carryOut(command: VoiceCallCommand) {
        when (command) {
            VoiceCallCommand.END -> endCall("voice_command")
            VoiceCallCommand.MUTE -> if (!_uiState.value.isMuted) toggleMute()
        }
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
                val toolName = event.name?.takeIf { it.isNotBlank() }
                // think() gets the plain label for the voice model; the state keeps the resource
                // ids so the pill/sheet resolve the visible status in the active in-app locale.
                _uiState.update {
                    it.copy(
                        activeToolStatus = null,
                        activeToolStatusRes =
                            if (toolName != null) R.string.chat_voice_tool_running else R.string.chat_voice_working,
                        activeToolStatusArgs = if (toolName != null) listOf<Any>(toolName) else emptyList(),
                    )
                }
                transport.think(delegationId, toolName?.let { "Running $it…" } ?: "Working…")
            }

            is WsEvent.ToolProgress -> {
                val preview = event.preview?.trim()?.takeIf { it.isNotEmpty() }
                val toolName = event.name
                if (preview != null) {
                    _uiState.update {
                        it.copy(
                            activeToolStatus = preview,
                            activeToolStatusRes = null,
                            activeToolStatusArgs = emptyList(),
                        )
                    }
                    transport.think(delegationId, preview)
                } else if (toolName != null) {
                    _uiState.update {
                        it.copy(
                            activeToolStatus = null,
                            activeToolStatusRes = R.string.chat_voice_tool_running,
                            activeToolStatusArgs = listOf<Any>(toolName),
                        )
                    }
                    transport.think(delegationId, "Running $toolName…")
                }
            }

            is WsEvent.ToolComplete -> {
                _uiState.update {
                    it.copy(
                        activeToolStatus = null,
                        activeToolStatusRes = null,
                        activeToolStatusArgs = emptyList(),
                    )
                }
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
                finishDelegation()
            }

            is WsEvent.MessageDone, is WsEvent.GatewayError -> {
                clearDelegationPhase()
            }

            else -> {}
        }
    }

    private fun finishDelegation() {
        activeDelegationId = null
        streamBuffer.setLength(0)
        replyLedger.reset()
        clearDelegationPhase()
    }

    private fun clearDelegationPhase() {
        delegationWaiting = false
        _uiState.update {
            if (it.isActive) {
                it.copy(
                    phase = callPhase(it.isVoiceSilenced),
                    activeToolStatus = null,
                    activeToolStatusRes = null,
                    activeToolStatusArgs = emptyList(),
                )
            } else {
                it
            }
        }
    }

    private fun dispatchReplyActions(
        transport: VoiceLiveTransport,
        delegationId: String,
        actions: List<VoiceLiveReplyAction>,
    ) {
        if (actions.isEmpty()) return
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

    private fun buildHandlers(call: Long): VoiceLiveHandlers =
        object : VoiceLiveHandlers {
            private val isCurrentCall: Boolean get() = callGen.get() == call

            override suspend fun onDelegation(
                delegationId: String,
                context: List<LiveTranscriptFragment>,
                options: VoiceLiveDelegationOptions?,
            ) {
                if (!isCurrentCall) return
                val transport = activeTransport ?: return
                if (options?.action == VoiceLiveDelegationAction.CANCEL) {
                    delegationGen.incrementAndGet()
                    transport.dropQueuedSpeech()
                    finishDelegation()
                    return
                }

                val heard = LiveVoicePromptBuilder.delegationPrompt(context, delegatedThrough)
                val words = LiveVoicePromptBuilder.delegationTurn(heard, options, transport.userWordsSettled())
                val prompt = words.prompt.trim()
                if (prompt.isEmpty()) return

                // A tool can precede the transcript or invent a call control. It cannot execute one or send it.
                if (VoiceCallCommand.resemblesControl(prompt) || LiveVoicePromptBuilder.isStopPhrase(prompt)) {
                    return
                }
                // Supersede any previous delegation cleanly before submitting the new turn.
                val previousDelegation = activeDelegationId
                val generation = delegationGen.incrementAndGet()
                if (previousDelegation != null || options?.action == VoiceLiveDelegationAction.STEER) {
                    transport.dropQueuedSpeech()
                }
                activeDelegationId = delegationId
                delegationWaiting = true
                delegatedThrough = heard.through
                streamBuffer.setLength(0)
                replyLedger.reset()
                _uiState.update {
                    if (it.isActive) {
                        it.copy(
                            phase = callPhase(it.isVoiceSilenced),
                            activeToolStatus = null,
                            activeToolStatusRes = null,
                            activeToolStatusArgs = emptyList(),
                            inputRetryRequired = false,
                        )
                    } else {
                        it
                    }
                }

                val voiceContext = (heard.context + words.restatement).trim().ifEmpty { null }
                val submitResult = submitDelegatedPrompt(prompt, voiceContext, generation)
                if (generation != delegationGen.get()) return
                if (submitResult.voiceStopped) {
                    endCall("voice_stopped")
                } else if (!submitResult.accepted) {
                    finishDelegation()
                }
            }

            override fun onError(
                message: String,
                fatal: Boolean,
            ) {
                if (!isCurrentCall) return
                if (fatal) {
                    teardownResources(keepError = message, engine = _uiState.value.engine)
                } else {
                    _uiState.update { it.copy(errorMessage = message) }
                }
            }

            override fun onLimitError(message: String) {
                if (isCurrentCall) {
                    teardownResources(keepError = message, engine = _uiState.value.engine, isLimitError = true)
                }
            }

            override fun onClosed(
                reason: String,
                usageSeconds: Long?,
            ) {
                if (isCurrentCall && activeTransport != null) {
                    val failed = reason == "connection_lost" || _uiState.value.phase == VoiceLivePhase.CONNECTING
                    teardownResources(keepError = reason.takeIf { failed }, engine = _uiState.value.engine)
                }
            }

            override fun onInputUnconfirmed() {
                _uiState.update { state ->
                    if (isCurrentCall && state.isActive) {
                        state.copy(inputRetryRequired = true, liveHearingText = "", commandRejection = null)
                    } else {
                        state
                    }
                }
            }

            override fun onUserUtteranceFinished(
                text: String,
                mayBeEcho: Boolean,
            ): Boolean {
                if (text.isNotBlank()) {
                    _uiState.update { state ->
                        if (isCurrentCall && state.isActive && state.inputRetryRequired) {
                            state.copy(inputRetryRequired = false)
                        } else {
                            state
                        }
                    }
                }
                val command = VoiceCallCommand.of(text) ?: return false
                if (!isCurrentCall) return true
                val consent = spokenCallConsent() ?: return true
                // Don't let queued work reclassify a rejected utterance after playback drains or the mic is unmuted.
                val rejectedAtFinal = mayBeEcho || assistantPlaying || _uiState.value.isMuted
                coroutineScope.launch {
                    if (!isCurrentCall || !_uiState.value.isActive || spokenCallConsent() !== consent) return@launch
                    if (rejectedAtFinal || assistantPlaying || _uiState.value.isMuted) {
                        val message =
                            when (command) {
                                VoiceCallCommand.END -> R.string.voice_live_hangup_rejected
                                VoiceCallCommand.MUTE -> R.string.voice_live_mute_rejected
                            }
                        _uiState.update { state ->
                            if (state.isActive && isCurrentCall) state.copy(commandRejection = message) else state
                        }
                        if (isCurrentCall) activeAudioRouter?.playCommandRejected()
                    } else {
                        carryOut(command)
                    }
                }
                return true
            }

            override fun onTranscript(fragment: LiveTranscriptFragment) {
                val text = fragment.text.trim()
                if (text.isEmpty()) return
                synchronized(transcriptLock) {
                    if (!isCurrentCall) return
                    if (fragment.speaker == LiveSpeaker.USER) onUserWords(true)
                    _uiState.update { state ->
                        val updated = appendCaption(state.captions, fragment, text)
                        state.copy(
                            captions = updated,
                            transcriptRevision = state.transcriptRevision + 1,
                            liveHearingText = if (fragment.speaker == LiveSpeaker.USER) "" else state.liveHearingText,
                        )
                    }
                }
            }

            override fun onUserHearing(text: String) {
                if (!isCurrentCall) return
                _uiState.update { it.copy(liveHearingText = text.trim()) }
            }

            override fun onTranscriptCut(
                item: String,
                heard: String,
            ) {
                if (!isCurrentCall) return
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
                synchronized(transcriptLock) {
                    if (!isCurrentCall) return
                    assistantPlaying = speaking
                    _uiState.update { state ->
                        if (!state.isActive) {
                            state
                        } else {
                            state.copy(
                                phase = callPhase(state.isVoiceSilenced),
                                errorMessage = if (speaking && !state.isVoiceSilenced) null else state.errorMessage,
                            )
                        }
                    }
                }
            }

            override fun onMicLevel(level: Float) {
                if (!isCurrentCall) return
                _uiState.update { it.copy(micLevel = level.coerceIn(0f, 1f)) }
            }

            override fun onAssistantLevel(level: Float) {
                if (!isCurrentCall) return
                _uiState.update { it.copy(assistantLevel = level.coerceIn(0f, 1f)) }
            }

            override fun onAuthFallback(fallback: LiveAuthFallback) {
                if (!isCurrentCall) return
                val notice =
                    fallback.detail?.takeIf { it.isNotBlank() }
                        ?: "Switched to API key (${fallback.reason ?: "fallback"})."
                _uiState.update { it.copy(authFallbackNotice = notice) }
            }
        }

    // Providers keep measuring playout at zero gain. The phase describes what the user can hear.
    private fun callPhase(voiceSilenced: Boolean): VoiceLivePhase =
        when {
            assistantPlaying && !voiceSilenced -> VoiceLivePhase.SPEAKING
            delegationWaiting -> VoiceLivePhase.THINKING
            else -> VoiceLivePhase.LISTENING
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
        isLimitError: Boolean = false,
    ) {
        synchronized(transcriptLock) {
            callGen.incrementAndGet()
        }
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
        delegationWaiting = false
        assistantPlaying = false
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
        releaseConnection()

        _uiState.value =
            if (keepError != null) {
                VoiceLiveUiState(
                    phase = VoiceLivePhase.ERROR,
                    engine = engine,
                    errorMessage = keepError,
                    isLimitError = isLimitError,
                )
            } else {
                VoiceLiveUiState()
            }
    }

    private companion object {
        const val MAX_CAPTIONS = 60
    }
}
