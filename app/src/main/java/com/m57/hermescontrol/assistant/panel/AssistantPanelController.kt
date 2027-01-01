package com.m57.hermescontrol.assistant.panel

import com.m57.hermescontrol.assistant.isScreenCapturePath
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.ui.chat.ChatAttachmentTarget
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The app's shared chat, as far as the panel uses it. */
internal interface PanelChat {
    val uiState: StateFlow<ChatUiState>
    val streaming: StateFlow<StreamingState>
    val call: StateFlow<VoiceLiveUiState>

    fun openSession(sessionId: String)

    fun openNewChat()

    /** Refreshes the live engine status when it is unknown and reports whether an engine can take a call. */
    suspend fun hasLiveEngine(): Boolean

    val liveEngineWasLimited: Boolean get() = false

    /** Starts a call in the open chat, ignoring the "new chat" setting. */
    fun startCall()

    /** Ends the call. A running agent turn goes on. */
    fun endCall()

    /**
     * Waits until a spoken upload has sent its prompt or detached what it queued. A switch that runs first leaves
     * that picture on the session being left.
     */
    suspend fun finishSpokenAttachments()

    fun toggleMute()

    /** Turns the live call's agent voice off or on. The microphone is left as it is. */
    fun toggleVoice()

    /** False when the chat cannot take the message, so the caller keeps the text. Staged attachments go with it. */
    fun send(text: String): Boolean

    /** The exact chat that is open now, or null while it cannot take attachments. */
    fun attachmentTarget(): ChatAttachmentTarget?

    /** False, and nothing attached, when the open chat is not [target] any more. */
    fun attach(
        target: ChatAttachmentTarget,
        attachments: List<Attachment>,
    ): Boolean

    fun removeAttachment(index: Int)

    /** Whether spoken requests take the staged attachments along. */
    fun setVoiceCarriesAttachments(carries: Boolean)

    fun clearErrors()
}

/** Everything the panel needs from the device, the settings and the gateways. */
internal interface PanelBackend {
    /**
     * What the whole app is on now: gateway endpoint, agent and login. Everything the panel opened is bound to one
     * of these, because the same agent after a new login or on a new server address is not the same conversation.
     */
    fun scope(): DataScope?

    /** Emits when [scope] may have changed. */
    val scopeChanges: Flow<Any?>

    /** The agent the whole app is on now. */
    fun selected(): PanelAgentRef? = scope()?.agentRef()

    /** True when the app is on [agent] and its open chat and socket belong to the current login and endpoint. */
    fun isHome(agent: PanelAgentRef): Boolean

    /** The agent to open first: the locked one, else the last panel pick, else the selected one. */
    fun initial(): PanelAgentRef?

    fun remember(agent: PanelAgentRef)

    fun describe(agent: PanelAgentRef): PanelAgent

    fun canSwitchAgent(): Boolean

    /** Cheap checks that need no network: profile lock, saved gateway, signed in. */
    fun refusal(agent: PanelAgentRef): PanelProblem?

    /** Checks that must pass before anything dials the gateway. */
    suspend fun admissionProblem(agent: PanelAgentRef): PanelProblem?

    /**
     * Moves the app to [agent], or re-homes it when it is there already, and reports whether it got there. The switch
     * finishes once it began, but it dials only if [mayDial] still allows it by then.
     */
    suspend fun switchTo(
        agent: PanelAgentRef,
        mayDial: () -> Boolean,
    ): Boolean

    /** The shared chat. Creates it when nothing did so before, and dials if [mayDial] allows it. */
    suspend fun connectedChat(mayDial: () -> Boolean): PanelChat

    /** The chat of a call that is already running, for example one started in the full app. */
    fun chatInCall(): PanelChat?

    /** The selected gateway's agents. Throws when they cannot be loaded. */
    suspend fun roster(): List<ProfileInfo>

    fun rows(roster: List<ProfileInfo>): List<PanelAgent>

    suspend fun otherGatewayAgents(): List<PanelAgent>

    /** The selected agent's skills. Throws when they cannot be loaded. */
    suspend fun skills(): List<Skill>

    /**
     * Plugins installed on the selected agent of the connected gateway. Throws when they cannot be loaded.
     * Callers only offer the ones that are turned on, and never change one.
     */
    suspend fun plugins(): List<PluginInfo>

    fun hasMicPermission(): Boolean

    /** True while the full app is in front, so a running call is shown there. */
    fun isFullAppInFront(): Boolean

    /** True while the phone is locked or its screen is off. */
    fun isPhoneLocked(): Boolean

    /** Deletes one private screen-capture file. Other files are left alone. */
    fun discardScreenCapture(uri: String) = Unit

    /**
     * The screen-capture attempt is over. [bringBack] is false when the panel is already closing, so the session
     * must not start it again.
     */
    fun finishScreenCapture(bringBack: Boolean) = Unit
}

/**
 * Drives the assistant panel: open an agent's Bot Chat, call it, switch agents.
 *
 * Only the newest request may act. A new one cancels the previous one at its next suspension point. Closing the panel
 * does the same for good, and locking it does so until unlock, when the request starts over. Only the switch itself
 * runs to its end, so that the app is never left half on one agent, but it does not dial for a request that is over.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class AssistantPanelController(
    private val scope: CoroutineScope,
    private val backend: PanelBackend,
) {
    private val _state = MutableStateFlow(AssistantPanelState())
    val state: StateFlow<AssistantPanelState> = _state.asStateFlow()

    private val _textOnly = MutableStateFlow(false)

    /** The user chose to type. Until they start a call themselves, nothing else may start one in this panel. */
    val textOnly: StateFlow<Boolean> = _textOnly.asStateFlow()

    private val _chat = MutableStateFlow<PanelChat?>(null)

    /** The open chat. Null until the panel is unlocked and signed in. */
    val chat: StateFlow<PanelChat?> = _chat.asStateFlow()

    /** Open while the panel is on screen and neither the app nor the phone is locked. */
    private val gate = MutableStateFlow(false)
    private val switchMutex = Mutex()
    private var openJob: Job? = null
    private var callJob: Job? = null
    private var scopeJob: Job? = null
    private var awayJob: Job? = null

    private val _exit = MutableStateFlow<PanelStopAction?>(null)

    /** Set once the panel stayed away too long, or the full app took its place. The activity then closes itself. */
    val exit: StateFlow<PanelStopAction?> = _exit.asStateFlow()

    /** The endpoint, agent and login the open chat belongs to. */
    private var openScope: DataScope? = null

    // Read off the main thread as well, right before a dial.
    @Volatile
    private var isClosed = false

    /** Counts requests, so work that outlives its request can tell that it is over. */
    @Volatile
    private var request = 0

    /** Whether the request in progress ends in a call. */
    private var wantsCall = false

    /** True once the user picked an agent here, so the default is never stored as a pick. */
    private var pickedByUser = false

    /** True once the latest request for a call got past the lock, so that a later lock drops it. */
    private var passedGate = false

    /** True while a running call is this panel's. False from when it left the screen without one until it is back. */
    private var showsCall = false
        set(value) {
            field = value
            _chat.value?.setVoiceCarriesAttachments(value)
        }

    private val picks =
        PanelAttachmentPicker(
            scope,
            backend,
            _state,
            gate,
            _chat,
            openScope = { openScope },
            onScopeLost = ::onScopeLost,
            onAway = ::onAway,
        )
    val isPicking: Boolean get() = picks.isPicking
    val isCapturing: Boolean get() = picks.isCapturing

    fun setGate(open: Boolean) {
        val opens = open && !isClosed
        val wasOpen = gate.value
        gate.value = opens
        if (!opens) {
            picks.onGateClosed()
            return
        }
        // Back on screen only counts once the chat is actually reachable. An app-lock card can start the
        // activity while the gate is still shut, and the call must not outlive that.
        awayJob?.cancel()
        passedGate = true
        showsCall = true
        // An idle connection is closed in the background, and nothing else dials for a chat that is open already.
        if (!wasOpen) _chat.value?.let(::reconnect)
    }

    private fun reconnect(chat: PanelChat) {
        scope.launch { backend.connectedChat { !isClosed && gate.value && _chat.value === chat } }
    }

    /** Opens the panel's agent. After process death there is no gesture, so [startCall] is false then. */
    fun start(startCall: Boolean) {
        if (_state.value.stage != PanelStage.WAITING || openJob?.isActive == true) return
        open(pick = null, startCall = startCall)
    }

    /** The assistant gesture fired while the panel is already open. */
    fun onGesture() {
        passedGate = gate.value
        when (_state.value.stage) {
            PanelStage.WAITING, PanelStage.OPENING -> wantsCall = !_textOnly.value
            PanelStage.READY -> dial()
            PanelStage.BLOCKED -> retry()
        }
    }

    fun select(agent: PanelAgent) {
        val current = _state.value
        if (agent.ref == current.agent?.ref && current.stage != PanelStage.BLOCKED) return
        // Checked before the running call is touched: a refused pick changes nothing.
        val refusal = backend.refusal(agent.ref)
        if (refusal != null) {
            val refused = agent to refusal
            _state.update { it.copy(refused = refused) }
            // The running call's own status comes back by itself.
            scope.launch {
                delay(REFUSAL_VISIBLE_MS)
                _state.update { if (it.refused == refused) it.copy(refused = null) else it }
            }
            return
        }
        val leaving = _chat.value
        leaving?.endCall()
        pickedByUser = true
        open(pick = agent.ref, startCall = true, release = leaving)
    }

    fun retry() {
        val current = _state.value
        if (current.stage == PanelStage.BLOCKED) {
            open(pick = current.agent?.ref, startCall = true)
        } else if (current.stage == PanelStage.READY) {
            dial()
        }
    }

    /** The user asked for a call, which also ends text mode. */
    fun startCall() {
        _textOnly.value = false
        AssistantPanelPresence.setTextMode(this, enabled = false)
        dial()
    }

    /** Ends the call and keeps the panel for typing, also after another agent, a retry or a second gesture. */
    fun chooseText() {
        _textOnly.value = true
        AssistantPanelPresence.setTextMode(this, enabled = true)
        _state.update { it.copy(callProblem = null, requestMic = false) }
        endCall()
    }

    private fun dial() {
        if (_textOnly.value) return
        val chat = _chat.value ?: return
        if (_state.value.stage != PanelStage.READY || callJob?.isActive == true) return
        wantsCall = true
        callJob = scope.launch { call(chat) }
    }

    fun onMicResult(granted: Boolean) {
        _state.update {
            it.copy(requestMic = false, callProblem = if (granted || !wantsCall) null else PanelCallProblem.MIC_DENIED)
        }
        // A text switch while the permission dialog was up has already dropped the request.
        if (granted && wantsCall) dial()
    }

    fun toggleMute() {
        _chat.value?.toggleMute()
    }

    /** Ends the call, including one that has not connected yet. The chat, draft and attachments stay. */
    fun endCall() {
        dropCallRequest()
        _chat.value?.endCall()
    }

    /** Turns live playout off or on without changing the full app's read-aloud setting. */
    fun toggleSpeaker() {
        val chat = _chat.value ?: return
        if (chat.call.value.isActive) chat.toggleVoice()
    }

    /** Sends typed text to the open Bot Chat. False keeps the text in the field. */
    fun send(text: String): Boolean {
        val chat = _chat.value ?: return false
        val isEmpty =
            text.isBlank() &&
                chat.uiState.value.pendingAttachments
                    .isEmpty()
        if (isEmpty || _state.value.stage != PanelStage.READY || !gate.value) return false
        // Commands such as /new or /resume would move the panel off the Bot Chat, and others open full-app screens.
        if (text.trimStart().startsWith("/")) {
            _state.update { it.copy(commandRefused = true, refused = null) }
            return false
        }
        if (backend.scope() != openScope) {
            onScopeLost()
            return false
        }
        chat.clearErrors()
        if (!chat.send(text)) return false
        _state.update {
            it.copy(
                captionsWhenTyped = chat.call.value.transcriptRevision,
                commandRefused = false,
                refused = null,
            )
        }
        return true
    }

    fun beginPick(): Boolean = picks.beginPick()

    fun beginCapture(heldPicture: Boolean = false): Boolean = picks.beginCapture(heldPicture)

    fun onCaptureResult(read: (suspend () -> PanelPicked)?) = picks.onCaptureResult(read)

    fun failScreenCapture() = picks.failScreenCapture()

    fun onPickResult(read: (suspend () -> PanelPicked)?) = picks.onPickResult(read)

    fun onPickFailed() = picks.onPickFailed()

    fun removeAttachment(index: Int) = picks.removeAttachment(index)

    private val catalog = PanelCatalog(scope, backend, _state, { openScope }, ::checkpoint)

    fun loadSkills() = catalog.loadSkills()

    fun loadPlugins() = catalog.loadPlugins()

    fun loadAgents() {
        if (!isClosed) catalog.loadAgents()
    }

    /**
     * The screen turned off, with the panel in front or already stopped. A running or connecting call goes on. One
     * that did not start yet never will: after unlock only a tap or a new gesture opens the microphone.
     */
    fun onScreenOff(callControlsVisible: Boolean = true) {
        dropCallRequest()
        // The camera or a picker is already covering the panel, so locking does not reach onStop again.
        if (!callControlsVisible) endShownCall()
    }

    /**
     * The panel left the screen for [reason] and waits to come back, with its call. A call asked for on the lock
     * screen itself is kept too: it still waits for its unlock. Nothing here outlasts the reason's limit.
     */
    fun onAway(reason: PanelAway) {
        if (isClosed) return
        // The user comes back from a picker or a screen picture by themselves, so a call that is being set up waits.
        if (passedGate && reason != PanelAway.PICKING && reason != PanelAway.RETURNING) dropCallRequest()
        // A capture can still be connecting. That call is this panel's, so the return limit has to be able to end it.
        if (reason != PanelAway.RETURNING && _chat.value
                ?.call
                ?.value
                ?.isActive != true
        ) {
            showsCall = false
        }
        awayJob?.cancel()
        awayJob = scope.launch { watchAway(reason) }
    }

    /** The activity is starting again. The away limit stops only once [setGate] finds the gate open. */
    fun onBack() {
        if (gate.value) awayJob?.cancel()
    }

    /** Counts only the time in which the user could have come back, so never while the phone is locked. */
    private suspend fun watchAway(reason: PanelAway) {
        var away = 0L
        while (away < reason.limitMs) {
            delay(AWAY_CHECK_MS)
            if (backend.isPhoneLocked()) {
                if (reason == PanelAway.LOCKED) away = 0L
            } else if (backend.isFullAppInFront()) {
                _exit.value = PanelStopAction.HAND_OVER
                return
            } else {
                away += AWAY_CHECK_MS
            }
        }
        // Not left to the activity alone, which may be gone.
        endShownCall()
        _exit.value = PanelStopAction.CLOSE
    }

    /** The system dropped this panel. A call that the full app shows is not this panel's to end. */
    fun onCleared() = close(handOver = backend.isFullAppInFront())

    private fun dropCallRequest() {
        wantsCall = false
        callJob?.cancel()
    }

    private fun endShownCall() {
        if (showsCall) _chat.value?.endCall()
        showsCall = false
    }

    /** Ends the panel's work. With [handOver] the full app shows the same chat, so the call goes on there. */
    fun close(handOver: Boolean) {
        val unsentCaptures =
            if (handOver) {
                emptyList()
            } else {
                _chat.value
                    ?.uiState
                    ?.value
                    ?.pendingAttachments
                    .orEmpty()
                    .filter { isScreenCapturePath(it.uri) }
            }
        picks.close()
        unsentCaptures.forEach { backend.discardScreenCapture(it.uri) }
        if (!handOver) {
            val openChat = _chat.value
            val pending =
                openChat
                    ?.uiState
                    ?.value
                    ?.pendingAttachments
                    .orEmpty()
            pending.indices.reversed().forEach { index ->
                if (isScreenCapturePath(pending[index].uri)) openChat?.removeAttachment(index)
            }
        }
        isClosed = true
        gate.value = false
        cancelRequest()
        catalog.close()
        awayJob?.cancel()
        val chat = _chat.value
        chat?.setVoiceCarriesAttachments(false)
        // Dropped here because this instance can be cleared after a new panel already started the next call.
        _chat.value = null
        // A call that began while this panel was hidden belongs to the full app.
        if (!handOver && showsCall) chat?.endCall()
    }

    private fun open(
        pick: PanelAgentRef?,
        startCall: Boolean,
        release: PanelChat? = null,
    ) {
        if (isClosed) return
        cancelRequest()
        wantsCall = startCall && !_textOnly.value
        // Nothing of the previous agent stays on screen while the next one opens.
        _chat.value = null
        if (pick != null) {
            _state.update {
                AssistantPanelState(
                    stage = PanelStage.OPENING,
                    agent = backend.describe(pick),
                    agents = it.agents,
                    canSwitchAgent = backend.canSwitchAgent(),
                )
            }
        }
        val current = request
        openJob =
            scope.launch {
                // Detach on the session being left before switchTo moves the socket.
                release?.finishSpokenAttachments()
                // Closing the gate cancels the attempt wherever it waits; opening it again starts a new one.
                gate.transformLatest { if (it) emit(openNow(pick, current)) }.first()
                if (wantsCall) dial()
            }
    }

    private fun cancelRequest() {
        request++
        openJob?.cancel()
        callJob?.cancel()
        scopeJob?.cancel()
        catalog.cancelAgentLists()
        openScope = null
        _state.update { it.copy(skills = PanelSkills(), plugins = PanelPlugins()) }
    }

    /** Suspends while the panel is locked and ends a request that is over. Call it after every wait. */
    private suspend fun checkpoint() {
        currentCoroutineContext().ensureActive()
        gate.first { it }
    }

    private suspend fun openNow(
        pick: PanelAgentRef?,
        current: Int,
    ) {
        if (pick == null && adoptRunningCall()) return
        val target = pick ?: backend.initial()
        if (target == null) {
            block(PanelProblem.SIGNED_OUT)
            return
        }
        _state.update {
            it.copy(
                stage = PanelStage.OPENING,
                agent = backend.describe(target),
                canSwitchAgent = backend.canSwitchAgent(),
                problem = null,
            )
        }
        val problem = backend.refusal(target) ?: backend.admissionProblem(target)
        checkpoint()
        if (problem != null) {
            block(problem)
            return
        }
        val mayDial = { !isClosed && gate.value && current == request }
        val switched =
            switchMutex.withLock {
                checkpoint()
                withContext(NonCancellable) { backend.isHome(target) || backend.switchTo(target, mayDial) }
            }
        checkpoint()
        val opened = backend.scope()
        if (!switched || opened?.agentRef() != target) {
            block(PanelProblem.SWITCH_FAILED)
            return
        }
        val chat = connect(mayDial)
        val openProblem = openBotChat(chat, target, opened)
        checkpoint()
        if (openProblem != null) {
            block(openProblem)
            return
        }
        show(chat, opened)
        _state.update { it.copy(stage = PanelStage.READY, problem = null) }
        if (pickedByUser) backend.remember(target)
    }

    /**
     * A lock that comes and goes while this waits can skip the dial, so it is asked for again. Returning the open
     * chat without sampling permission is not a refusal: retrying that never suspends, so it would not end.
     * Permission is a separate object so this loop does not capture mutable locals. That capture makes the JVM
     * backend run out of memory while fixing the stack.
     */
    private suspend fun connect(mayDial: () -> Boolean): PanelChat {
        while (true) {
            val permission = DialPermission()
            val chat =
                backend.connectedChat {
                    permission.sampled = true
                    permission.allowed = mayDial()
                    permission.allowed
                }
            checkpoint()
            if (permission.allowed || (!permission.sampled && mayDial())) return chat
        }
    }

    private class DialPermission {
        var sampled = false
        var allowed = false
    }

    private fun show(
        chat: PanelChat,
        opened: DataScope,
    ) {
        openScope = opened
        _chat.value = chat
        chat.setVoiceCarriesAttachments(showsCall)
        scopeJob?.cancel()
        scopeJob =
            scope.launch {
                backend.scopeChanges.collect { if (backend.scope() != opened) onScopeLost() }
            }
    }

    /**
     * The app signed in again, moved to another server address or left the agent. The open chat and its call belong
     * to what was before, so they end here. The same agent opens again under the new login, but only a gesture or a
     * tap may start a call.
     */
    private fun onScopeLost() {
        val chat = _chat.value ?: return
        val agent = _state.value.agent?.ref
        chat.endCall()
        if (agent != null && backend.selected() == agent) {
            open(pick = agent, startCall = false, release = chat)
        } else {
            block(PanelProblem.SWITCH_FAILED)
        }
    }

    private fun adoptRunningCall(): Boolean {
        val chat = backend.chatInCall() ?: return false
        val opened = backend.scope() ?: return false
        show(chat, opened)
        _state.update {
            it.copy(
                stage = PanelStage.READY,
                agent = backend.describe(opened.agentRef()),
                canSwitchAgent = backend.canSwitchAgent(),
            )
        }
        scope.launch {
            val roster = runCatchingRoster()
            if (openScope == opened && backend.scope() == opened) roster?.let(::showRoster)
        }
        reconnect(chat)
        return true
    }

    /** Binds [chat] to the agent's Bot Chat. Returns the problem that prevented it. */
    private suspend fun openBotChat(
        chat: PanelChat,
        target: PanelAgentRef,
        opened: DataScope,
    ): PanelProblem? {
        val settled =
            withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                chat.uiState.first {
                    it.isSettledOn(opened) || it.connectionStatus == ConnectionStatus.AUTH_EXPIRED
                }
            } ?: return PanelProblem.OFFLINE
        checkpoint()
        if (settled.connectionStatus == ConnectionStatus.AUTH_EXPIRED) return PanelProblem.SIGNED_OUT

        val roster = runCatchingRoster()
        checkpoint()
        if (backend.scope() != opened) return PanelProblem.SWITCH_FAILED
        // Without the roster the Bot Chat is unknown. Guessing would start a second conversation.
        if (roster == null) return PanelProblem.BOT_CHAT_FAILED
        showRoster(roster)

        return when (val botChat = roster.botChatOf(target.profileName)) {
            PanelBotChat.AgentMissing -> {
                PanelProblem.AGENT_MISSING
            }

            PanelBotChat.None -> {
                chat.openNewChat()
                _state.update { it.copy(isNewChat = true) }
                null
            }

            is PanelBotChat.Found -> {
                chat.openSession(botChat.sessionId)
                val session =
                    withTimeoutOrNull(SESSION_TIMEOUT_MS) {
                        chat.uiState.first {
                            it.currentSessionId == botChat.sessionId && (it.isSessionReady || it.resumeError != null)
                        }
                    }
                when {
                    backend.scope() != opened -> PanelProblem.SWITCH_FAILED
                    session?.isSessionReady == true -> null
                    else -> PanelProblem.BOT_CHAT_FAILED
                }
            }
        }
    }

    private suspend fun runCatchingRoster(): List<ProfileInfo>? =
        try {
            withTimeoutOrNull(ROSTER_TIMEOUT_MS) { backend.roster() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private fun showRoster(roster: List<ProfileInfo>) {
        val rows = backend.rows(roster)
        val gateway = rows.firstOrNull()?.ref?.connectionProfileId
        _state.update { state ->
            state.copy(
                agents = rows + state.agents.filter { it.ref.connectionProfileId != gateway },
                agent = rows.firstOrNull { it.ref == state.agent?.ref } ?: state.agent,
            )
        }
    }

    private suspend fun call(chat: PanelChat) {
        checkpoint()
        if (chat.call.value.isActive) return
        _state.update { it.copy(callProblem = null, refused = null) }
        if (!backend.hasMicPermission()) {
            _state.update { it.copy(requestMic = true) }
            return
        }
        val hasEngine = chat.hasLiveEngine()
        checkpoint()
        if (backend.scope() != openScope) {
            onScopeLost()
        } else if (hasEngine) {
            _state.update { it.copy(captionsWhenTyped = null) }
            chat.startCall()
        } else {
            val problem = if (chat.liveEngineWasLimited) PanelCallProblem.LIMIT else PanelCallProblem.NO_ENGINE
            _state.update { it.copy(callProblem = problem) }
        }
    }

    private fun block(problem: PanelProblem) {
        _chat.value?.endCall()
        _chat.value = null
        openScope = null
        scopeJob?.cancel()
        _state.update { it.copy(stage = PanelStage.BLOCKED, problem = problem, requestMic = false) }
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 20_000L
        const val ROSTER_TIMEOUT_MS = 15_000L
        const val SESSION_TIMEOUT_MS = 30_000L
        const val REFUSAL_VISIBLE_MS = 8_000L
        const val AWAY_CHECK_MS = 1_000L
        const val CAPTURE_TIMEOUT_MS = 3_000L
    }
}

/** Loads the agent list and the open agent’s optional pickers, discarding results after a switch. */
private class PanelCatalog(
    private val scope: CoroutineScope,
    private val backend: PanelBackend,
    private val _state: MutableStateFlow<AssistantPanelState>,
    private val openScope: () -> DataScope?,
    private val checkpoint: suspend () -> Unit,
) {
    private var agentsJob: Job? = null
    private var skillsJob: Job? = null
    private var pluginsJob: Job? = null

    fun cancelAgentLists() {
        skillsJob?.cancel()
        pluginsJob?.cancel()
    }

    fun close() {
        agentsJob?.cancel()
    }

    /** Loads the open agent's skills afresh. A list that comes in after a switch or login is dropped. */
    fun loadSkills() {
        loadForOpenAgent(
            job = skillsJob,
            onJob = { skillsJob = it },
            reset = { it.copy(skills = PanelSkills()) },
            fetch = { backend.skills() },
            publish = { state, items, failed -> state.copy(skills = PanelSkills(items, hasFailed = failed)) },
        )
    }

    /** Loads the open agent's plugins afresh. A list that comes in after a switch or login is dropped. */
    fun loadPlugins() {
        loadForOpenAgent(
            job = pluginsJob,
            onJob = { pluginsJob = it },
            reset = { it.copy(plugins = PanelPlugins()) },
            fetch = { backend.plugins() },
            publish = { state, items, failed -> state.copy(plugins = PanelPlugins(items, hasFailed = failed)) },
        )
    }

    /**
     * Reads a list for the agent that is open now. [fetch] throwing means the list failed; a result that arrives
     * after the agent, gateway or login changed is dropped.
     */
    private fun <T> loadForOpenAgent(
        job: Job?,
        onJob: (Job) -> Unit,
        reset: (AssistantPanelState) -> AssistantPanelState,
        fetch: suspend () -> List<T>,
        publish: (AssistantPanelState, List<T>?, Boolean) -> AssistantPanelState,
    ) {
        val opened = openScope() ?: return
        if (_state.value.stage != PanelStage.READY) return
        job?.cancel()
        _state.update(reset)
        onJob(
            scope.launch {
                checkpoint()
                val items =
                    try {
                        fetch()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                if (openScope() != opened || backend.scope() != opened) return@launch
                _state.update { publish(it, items, items == null) }
            },
        )
    }

    fun loadAgents() {
        if (agentsJob?.isActive == true) return
        _state.update { it.copy(agentsLoading = true) }
        agentsJob =
            scope.launch {
                try {
                    val others = backend.otherGatewayAgents()
                    _state.update { state ->
                        // Agents of the gateway that is open come from its own roster, not from this read.
                        val gateway = backend.selected()?.connectionProfileId
                        val own = state.agents.filter { it.ref.connectionProfileId == gateway }
                        state.copy(agents = own + others.filter { it.ref.connectionProfileId != gateway })
                    }
                } finally {
                    _state.update { it.copy(agentsLoading = false) }
                }
            }
    }
}

/** Owns in-flight picks, including the scope and chat that must still be active when Android returns. */
private class PanelAttachmentPicker(
    private val scope: CoroutineScope,
    private val backend: PanelBackend,
    private val _state: MutableStateFlow<AssistantPanelState>,
    private val gate: StateFlow<Boolean>,
    private val _chat: StateFlow<PanelChat?>,
    private val openScope: () -> DataScope?,
    private val onScopeLost: () -> Unit,
    private val onAway: (PanelAway) -> Unit,
) {
    private var captureJob: Job? = null
    private var isClosed = false

    /** The chat that a camera or picker was opened for. */
    private class PendingPick(
        val chat: PanelChat,
        val scope: DataScope,
        val target: ChatAttachmentTarget,
    )

    private var pick: PendingPick? = null
    private var capture: PendingPick? = null
    private var heldCapture = false
    private var captureGeneration = 0

    val isPicking: Boolean get() = pick != null

    val isCapturing: Boolean get() = capture != null

    fun onGateClosed() {
        if (!heldCapture) return
        captureGeneration++
        capture = null
        captureJob?.cancel()
        heldCapture = false
    }

    fun close() {
        isClosed = true
        pick = null
        val wasCapturing = capture != null
        captureGeneration++
        capture = null
        captureJob?.cancel()
        if (wasCapturing) backend.finishScreenCapture(bringBack = false)
    }

    /** Notes the open chat as the only one that may get the result. False when no camera or picker may open now. */
    fun beginPick(): Boolean {
        if (isPicking || isCapturing) return false
        if (_state.value.stage != PanelStage.READY || !gate.value) return false
        val chat = _chat.value ?: return false
        val opened = openScope() ?: return false
        if (backend.scope() != opened) {
            onScopeLost()
            return false
        }
        val target = chat.attachmentTarget()
        if (target == null) {
            showPickProblem(PanelPickProblem.NOT_READY)
            return false
        }
        pick = PendingPick(chat, opened, target)
        return true
    }

    /**
     * The open chat is the only one that may receive the screen picture. Nothing is captured while locked, while a
     * picker is open, or before the chat can take a file. The picture has [AssistantPanelController.CAPTURE_TIMEOUT_MS] to arrive; the call
     * is not ended when it does not.
     */
    fun beginCapture(heldPicture: Boolean = false): Boolean {
        if (capture != null || captureJob?.isActive == true || pick != null) return false
        if (_state.value.stage != PanelStage.READY || !gate.value || backend.isPhoneLocked()) return false
        val chat = _chat.value ?: return false
        val opened = openScope() ?: return false
        if (backend.scope() != opened) {
            onScopeLost()
            return false
        }
        val target = chat.attachmentTarget()
        if (target == null) {
            showPickProblem(PanelPickProblem.NOT_READY)
            return false
        }
        capture = PendingPick(chat, opened, target)
        heldCapture = heldPicture
        val generation = ++captureGeneration
        scope.launch {
            delay(AssistantPanelController.CAPTURE_TIMEOUT_MS)
            if (generation != captureGeneration || capture == null) return@launch
            onCaptureResult(null)
            backend.finishScreenCapture(bringBack = true)
        }
        return true
    }

    /**
     * The screen picture came back, or did not. [read] loads it; null means it was empty or too late. A result with
     * no capture still in this process is dropped, and its file is deleted.
     */
    fun onCaptureResult(read: (suspend () -> PanelPicked)?) {
        val answered = capture
        if (answered == null && read == null) return
        captureGeneration++
        capture = null
        if (isClosed || answered == null) {
            if (read != null) scope.launch { discardCaptures(readOrEmpty(read).attachments) }
            return
        }
        if (read == null) {
            showPickProblem(PanelPickProblem.SCREEN)
            keepCallUntilThePanelReturns()
            return
        }
        keepCallUntilThePanelReturns()
        captureJob =
            scope.launch {
                var picked = PanelPicked(emptyList())
                var kept = false
                try {
                    picked = readOrEmpty(read)
                    when {
                        picked.attachments.isEmpty() -> showPickProblem(PanelPickProblem.SCREEN)
                        attach(answered, picked.attachments) -> kept = true
                        !isClosed -> showPickProblem(PanelPickProblem.DROPPED)
                    }
                } finally {
                    // Closing cancels this wait. The file is not in the chat yet, so close() cannot see it.
                    if (!kept) discardCaptures(picked.attachments)
                }
            }
    }

    /** The screen could not be captured, including when the attempt never started. */
    fun failScreenCapture() {
        captureGeneration++
        capture = null
        if (!isClosed) showPickProblem(PanelPickProblem.SCREEN)
    }

    /** A hidden panel has a short time to come back. A call that is still connecting is left alone. */
    private fun keepCallUntilThePanelReturns() {
        if (!isClosed && !gate.value) onAway(PanelAway.RETURNING)
    }

    private suspend fun readOrEmpty(read: suspend () -> PanelPicked): PanelPicked =
        try {
            read()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PanelPicked(emptyList())
        }

    private fun discardCaptures(attachments: List<Attachment>) {
        attachments.forEach { attachment ->
            if (isScreenCapturePath(attachment.uri)) backend.discardScreenCapture(attachment.uri)
        }
    }

    /**
     * The camera or picker is done. [read] fetches what was chosen; null means the user cancelled. Without a pick of
     * this process the result is of a panel that is gone, and it is dropped.
     */
    fun onPickResult(read: (suspend () -> PanelPicked)?) {
        val answered = pick
        pick = null
        if (read == null || isClosed) return
        if (answered == null) {
            showPickProblem(PanelPickProblem.DROPPED)
            return
        }
        scope.launch {
            val picked = readOrEmpty(read)
            when {
                picked.attachments.isEmpty() -> showPickProblem(PanelPickProblem.FAILED)
                !attach(answered, picked.attachments) -> showPickProblem(PanelPickProblem.DROPPED)
                !picked.isComplete -> showPickProblem(PanelPickProblem.FAILED)
            }
        }
    }

    fun onPickFailed() {
        pick = null
        showPickProblem(PanelPickProblem.FAILED)
    }

    private suspend fun attach(
        pick: PendingPick,
        attachments: List<Attachment>,
    ): Boolean {
        // The connection can still be coming back, which does not make this another chat.
        gate.first { it }
        withTimeoutOrNull(AssistantPanelController.CONNECT_TIMEOUT_MS) {
            pick.chat.uiState.first { it.isConnected && (it.isSessionReady || it.isDraftSession) }
        }
        return !isClosed && _chat.value === pick.chat && openScope() == pick.scope && backend.scope() == pick.scope &&
            pick.chat.attach(pick.target, attachments)
    }

    private fun showPickProblem(problem: PanelPickProblem) {
        _state.update { it.copy(pickProblem = problem) }
        scope.launch {
            delay(AssistantPanelController.REFUSAL_VISIBLE_MS)
            _state.update { if (it.pickProblem == problem) it.copy(pickProblem = null) else it }
        }
    }

    fun removeAttachment(index: Int) {
        val chat = _chat.value ?: return
        val uri =
            chat.uiState.value.pendingAttachments
                .getOrNull(index)
                ?.uri
        chat.removeAttachment(index)
        if (uri != null && isScreenCapturePath(uri)) backend.discardScreenCapture(uri)
        // The reason an upload failed goes with the file it was about.
        chat.clearErrors()
    }
}
