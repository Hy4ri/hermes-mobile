package com.m57.hermescontrol.voice.live

import android.content.Context
import android.media.MediaRecorder
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveReleaseResponse
import com.m57.hermescontrol.data.model.VoiceLiveSessionRequest
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.repository.VoiceLiveRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

/** Events raised by the underlying WebRTC peer connection and `oai-events` DataChannel. */
interface WebRtcPeerListener {
    fun onDataChannelOpen()

    fun onDataChannelMessage(raw: String)

    fun onDataChannelClosed()

    fun onPeerDisconnected()

    fun onRemoteSpeaking(speaking: Boolean) {}

    fun onRemoteAudioLevel(level: Float) {}
}

/**
 * Thin seam over `org.webrtc.PeerConnection` + `DataChannel` so GPT-Live handshake, wire codec,
 * and once-only `/release` semantics stay JVM unit-testable without loading native `libjingle`.
 */
interface WebRtcPeerBridge {
    val isDataChannelOpen: Boolean

    fun attach(listener: WebRtcPeerListener)

    /** Create SDP offer, set local description, wait up to [iceGatherTimeoutMs] for ICE, return raw SDP. */
    suspend fun createOfferAndSetLocal(iceGatherTimeoutMs: Long): String

    suspend fun setRemoteAnswer(sdp: String)

    fun sendDataChannel(message: String): Boolean

    fun setMicMuted(muted: Boolean)

    /**
     * Mute the remote assistant track immediately. Does not disable the track, so it keeps
     * receiving, and does not touch the local microphone.
     */
    fun setRemoteAudioSilenced(silenced: Boolean)

    fun stopLocalMedia()

    /** Stop native microphone capture. Call from outside WebRTC callbacks. */
    fun stopRecording()

    fun close()
}

/**
 * GPT-Live WebRTC voice transport (`gpt-live`).
 *
 * Exchanges byte-exact CRLF SDP with `POST /api/audio/voice-live/session`, translates outbound and
 * inbound `oai-events` frames through [VoiceLiveWireCodec] (`live` and `frameless_bidi`), and
 * releases `release_id` at most once against the opening [DataScope] on both explicit `close()`
 * and unexpected peer disconnects.
 */
class GptLiveWebRtcTransport(
    private val scope: DataScope,
    private val createSession: suspend (DataScope, VoiceLiveSessionRequest) -> NetworkResult<VoiceLiveSessionResponse>,
    private val releaseSession: suspend (DataScope, String, String) -> NetworkResult<VoiceLiveReleaseResponse>,
    private val peerFactory: () -> WebRtcPeerBridge,
    private val handlers: VoiceLiveHandlers,
    private val coroutineScope: CoroutineScope,
    private val iceGatherTimeoutMs: Long = ICE_GATHER_TIMEOUT_MS,
    private val closeTimeoutMs: Long = CLOSE_TIMEOUT_MS,
    cleanupDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : VoiceLiveTransport {
    constructor(
        context: Context,
        scope: DataScope,
        repository: VoiceLiveRepository,
        handlers: VoiceLiveHandlers,
        coroutineScope: CoroutineScope,
    ) : this(
        scope = scope,
        createSession = { reqScope, req ->
            repository.createSession(
                engine = VoiceLiveMode.GPT_LIVE,
                sdp = req.sdp,
                history = req.history.orEmpty(),
                model = req.model,
                voice = req.voice,
                scope = reqScope,
            )
        },
        releaseSession = { relScope, engine, releaseId ->
            repository.releaseSession(
                engine = VoiceLiveMode.fromWire(engine) ?: VoiceLiveMode.GPT_LIVE,
                releaseId = releaseId,
                scope = relScope,
            )
        },
        peerFactory = { AndroidWebRtcPeerBridge(context, coroutineScope) },
        handlers = handlers,
        coroutineScope = coroutineScope,
        // Non-immediate: native peer disposal must not run inline on a WebRTC callback.
        cleanupDispatcher = Dispatchers.Main,
    )

    // A call's owner can be cancelled before its peer and billed session are released.
    private val cleanupScope = CoroutineScope(SupervisorJob() + cleanupDispatcher)
    private val json = Json { ignoreUnknownKeys = true }
    private val stateLock = Any()
    private val finalized = AtomicBoolean(false)
    private val hangingUp = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val eventCounter = AtomicInteger(0)

    @Volatile
    private var voiceSilenced = false

    @Volatile
    private var peer: WebRtcPeerBridge? = null

    @Volatile
    private var started: Boolean = false

    @Volatile
    private var wireProtocol: LiveWireProtocol = LiveWireProtocol.LIVE

    @Volatile
    private var greeting: String = ""

    @Volatile
    private var releaseId: String? = null

    @Volatile
    private var relaying: Boolean = false

    @Volatile
    override var sessionId: String? = null

    @Volatile
    override var activeDelegationId: String? = null

    private var heldNote: Pair<String?, String>? = null
    private var closeTimerJob: Job? = null
    private val transcript = ArrayList<LiveTranscriptFragment>()
    private var inputTurn = InputTurn()
    private val settledInputItems = LinkedHashSet<String>()
    private var remotePlaying = false
    private var playbackSequence = 0L
    private var remoteStoppedAtNs: Long? = null
    private val callClockOriginNs = System.nanoTime()

    private class InputTurn {
        val decision = LiveInputDecision()
        var itemId: String? = null
        var playbackAtStart: Long? = null
        var mayBeEcho = true
        var context: List<LiveTranscriptFragment> = emptyList()
        var delegationOffered = false
    }

    override val connected: Boolean
        get() = started && peer?.isDataChannelOpen == true

    override fun contextWindow(): List<LiveTranscriptFragment> {
        val snapshot = synchronized(stateLock) { transcript.toList() }
        return LiveVoicePromptBuilder.contextWindow(snapshot)
    }

    override suspend fun start(history: List<VoiceLiveHistoryMessage>) {
        check(peer == null) { "GPT-Live session already started" }
        val bridge = peerFactory()
        peer = bridge
        bridge.setRemoteAudioSilenced(voiceSilenced)
        bridge.attach(
            object : WebRtcPeerListener {
                override fun onDataChannelOpen() {
                    // Wait for `session.started` to mark `started = true` and speak greeting.
                }

                override fun onDataChannelMessage(raw: String) {
                    handleServerEvent(raw)
                }

                override fun onDataChannelClosed() {
                    finish("connection_lost", null, deferCleanup = true)
                }

                override fun onPeerDisconnected() {
                    finish("connection_lost", null, deferCleanup = true)
                }

                override fun onRemoteSpeaking(speaking: Boolean) {
                    if (finalized.get() || hangingUp.get()) return
                    synchronized(stateLock) {
                        if (speaking && !remotePlaying) playbackSequence++
                        if (!speaking && remotePlaying) remoteStoppedAtNs = System.nanoTime()
                        remotePlaying = speaking
                    }
                    handlers.onSpeakingChange(speaking)
                }

                override fun onRemoteAudioLevel(level: Float) {
                    handlers.onAssistantLevel(level)
                }
            },
        )

        try {
            // Preserve SDP offer byte-for-byte including trailing CRLF.
            val offerSdp = bridge.createOfferAndSetLocal(iceGatherTimeoutMs)
            // Mute can be tapped while Connecting, before this track exists.
            if (micMuted) bridge.setMicMuted(true)
            if (finalized.get() || hangingUp.get()) {
                bridge.close()
                return
            }

            val result =
                createSession(
                    scope,
                    VoiceLiveSessionRequest(
                        engine = VoiceLiveMode.GPT_LIVE.wire,
                        sdp = offerSdp,
                        history = history.ifEmpty { null },
                    ),
                )
            val response =
                when (result) {
                    is NetworkResult.Success -> result.data
                    is NetworkResult.Failure -> throw result.error.asVoiceLiveException()
                }

            // Capture release_id immediately so even a hangup mid-connect releases billed capacity.
            releaseId = response.releaseId?.takeIf { it.isNotBlank() }

            if (finalized.get() || hangingUp.get()) {
                triggerReleaseOnce()
                bridge.close()
                return
            }

            val answerSdp = response.transport?.sdp
            if (!response.ok || answerSdp.isNullOrBlank()) {
                throw IOException("GPT-Live session creation failed")
            }

            sessionId = response.session?.id
            wireProtocol = VoiceLiveWireCodec.parseProtocol(response.protocol)
            greeting = response.greeting?.trim().orEmpty()
            response.authFallback?.let { handlers.onAuthFallback(it) }

            bridge.setRemoteAnswer(answerSdp)
        } catch (e: Exception) {
            triggerReleaseOnce()
            bridge.close()
            if (peer === bridge) peer = null
            if (finalized.get()) return
            throw e
        }
    }

    override fun think(
        delegationId: String?,
        content: String,
    ) {
        val text = content.replace(Regex("\\s+"), " ").trim().take(VoiceLiveInstructions.APPEND_CHAR_LIMIT)
        if (text.isNotEmpty()) {
            synchronized(stateLock) { heldNote = delegationId to text }
        }
    }

    override fun speak(
        delegationId: String?,
        content: String,
    ) {
        relaying = true
        appendCommentary(delegationId, content)
    }

    override fun progress(
        delegationId: String?,
        note: String?,
    ) {
        relaying = false
        val text =
            VoiceLiveInstructions
                .progressInstruction(note)
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(VoiceLiveInstructions.APPEND_CHAR_LIMIT)
        appendThinking(delegationId, text)
    }

    override fun wrapUp(
        delegationId: String?,
        fullAnswer: String,
        remainingItems: Int,
    ) {
        speak(delegationId, VoiceLiveInstructions.wrapUpLine(remainingItems))
    }

    override fun instruct(content: String) {
        val text = content.trim().take(VoiceLiveInstructions.APPEND_CHAR_LIMIT)
        if (text.isNotEmpty()) {
            sendEvent(
                buildJsonObject {
                    put("type", "session.instructions.append")
                    put("event_id", nextEventId("instr"))
                    put("content", text)
                },
            )
        }
    }

    override fun dropQueuedSpeech() {
        synchronized(stateLock) { heldNote = null }
        relaying = false
    }

    @Volatile
    private var micMuted: Boolean = false

    override fun setMuted(muted: Boolean) {
        if (finalized.get() || hangingUp.get()) return
        micMuted = muted
        peer?.setMicMuted(muted)
        sendEvent(
            buildJsonObject {
                put("type", if (muted) "session.input_audio.mute" else "session.input_audio.unmute")
                put("event_id", nextEventId(if (muted) "mute" else "unmute"))
            },
        )
    }

    override fun setVoiceSilenced(silenced: Boolean) {
        if (finalized.get() || hangingUp.get()) return
        voiceSilenced = silenced
        peer?.setRemoteAudioSilenced(silenced)
    }

    override fun close() {
        if (finalized.get() || !hangingUp.compareAndSet(false, true)) return
        stopPeerMedia()
        val recordingStopped = runCatching { peer?.stopRecording() }.isSuccess
        synchronized(stateLock) { inputTurn.decision.abandon() }
        triggerReleaseOnce()
        val sent =
            runCatching {
                sendEvent(
                    buildJsonObject {
                        put("type", "session.close")
                        put("event_id", nextEventId("close"))
                    },
                )
            }.getOrDefault(false)
        // If the recorder stop failed, close the entire peer rather than waiting for an ack.
        if (!sent || !recordingStopped) {
            finish("close_requested", null)
            return
        }
        closeTimerJob?.cancel()
        closeTimerJob =
            cleanupScope.launch {
                delay(closeTimeoutMs)
                finish("close_requested", null)
            }
    }

    private fun handleServerEvent(raw: String) {
        val rawObj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val event = VoiceLiveWireCodec.decodeServerEvent(rawObj)
        val type = event["type"]?.jsonPrimitive?.contentOrNull.orEmpty()

        if (finalized.get() || (hangingUp.get() && type != "session.closed")) return

        when (type) {
            "session.started" -> {
                val id =
                    event["session"]
                        ?.jsonObject
                        ?.get("id")
                        ?.jsonPrimitive
                        ?.contentOrNull
                if (!started && greeting.isNotEmpty()) {
                    appendCommentary(null, greeting)
                }
                started = true
                if (!id.isNullOrBlank()) sessionId = id
            }

            "session.input_transcript.delta",
            "session.output_transcript.delta",
            -> {
                handleTranscript(
                    type,
                    event,
                    fromFramelessItem = rawObj["type"] == JsonPrimitive("input_transcript.added"),
                )
            }

            "input_audio_buffer.speech_started" -> {
                onInputStarted(event)
            }

            "conversation.item.input_audio_transcription.completed" -> {
                val itemId = event.inputItemId() ?: return
                completeUserInput(
                    text = (event["transcript"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    itemId = itemId,
                )
            }

            "conversation.item.input_audio_transcription.failed" -> {
                onInputFailed(event)
            }

            "session.delegation.created" -> {
                val id =
                    event["delegation"]
                        ?.jsonObject
                        ?.get("id")
                        ?.jsonPrimitive
                        ?.contentOrNull
                if (!id.isNullOrBlank()) {
                    delegateUserInput(id)
                }
            }

            "error" -> {
                onServerError(event)
            }

            "session.closed" -> {
                val reason = event["reason"]?.jsonPrimitive?.contentOrNull ?: "closed"
                val usage =
                    event["usage"]
                        ?.jsonObject
                        ?.get("seconds")
                        ?.jsonPrimitive
                        ?.longOrNull
                finish(reason, usage, deferCleanup = true)
            }
        }
    }

    private fun onInputFailed(event: JsonObject) {
        synchronized(stateLock) {
            val itemId = event.inputItemId()
            rememberSettledInput(itemId)
            if (itemId == null || inputTurn.itemId == null || inputTurn.itemId == itemId) {
                inputTurn.decision.fail()
            }
        }
    }

    private fun onInputStarted(event: JsonObject) {
        synchronized(stateLock) {
            val turn = selectUserInput(event.inputItemId(), newInput = true) ?: return
            if (turn.playbackAtStart == null) {
                turn.playbackAtStart = playbackSequence
                turn.mayBeEcho =
                    remotePlaying ||
                    remoteStoppedAtNs?.let { System.nanoTime() - it in 0..ECHO_WINDOW_NS } == true
            }
        }
    }

    private fun onServerError(event: JsonObject) {
        val errorObj = event["error"] as? JsonObject
        val code =
            errorObj
                ?.get("code")
                ?.jsonPrimitive
                ?.contentOrNull
                .orEmpty()
        if (code == "context_injection_incomplete") return
        val message = errorObj?.get("message")?.jsonPrimitive?.contentOrNull ?: "GPT-Live error"
        val status = errorObj?.get("status")?.jsonPrimitive?.intOrNull ?: code.toIntOrNull()
        if (status.isVoiceLiveLimit()) {
            coroutineScope.launch {
                if (!finalized.get() && !hangingUp.get()) {
                    handlers.onLimitError(message)
                    finish("connection_lost", null)
                }
            }
        } else {
            handlers.onError(message, false)
        }
    }

    private fun handleTranscript(
        type: String,
        event: JsonObject,
        fromFramelessItem: Boolean,
    ) {
        val isUser = type == "session.input_transcript.delta"
        val delta = event["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val endMs = event["end_ms"]?.jsonPrimitive?.longOrNull ?: callElapsedMs()
        val startMs = event["start_ms"]?.jsonPrimitive?.longOrNull ?: endMs
        if (isUser) {
            if (delta.isBlank()) return
            if (fromFramelessItem) {
                val itemId = event.inputItemId()
                val status = (event["status"] as? JsonPrimitive)?.contentOrNull
                if (itemId != null && status == "completed") {
                    completeUserInput(delta, itemId, startMs, endMs)
                    return
                }
            }
            synchronized(stateLock) { selectUserInput(event.inputItemId(), newInput = false) ?: return }
            relaying = false
            deliverHeldNote()
            handlers.onUserHearing(delta)
            return
        }
        val fragment =
            LiveTranscriptFragment(
                speaker = LiveSpeaker.ASSISTANT,
                text = delta,
                startMs = startMs,
                endMs = endMs,
                item = event.inputItemId(),
                relayed = relaying,
            )
        synchronized(stateLock) { addTranscript(fragment) }
        handlers.onTranscript(fragment)
    }

    private fun JsonObject.inputItemId(): String? =
        (get("item_id") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** Caller holds [stateLock]. Don't let a late final for an older item settle an open item. */
    private fun selectUserInput(
        itemId: String?,
        newInput: Boolean,
    ): InputTurn? {
        if (itemId != null && itemId in settledInputItems) return null
        val previousId = inputTurn.itemId
        val changedItem = itemId != null && previousId != null && itemId != previousId
        if (changedItem && !newInput && !inputTurn.decision.isResolved) return null
        // Without a new boundary or item ID, this could be a delayed final of an expired turn.
        if (inputTurn.decision.isResolved && !changedItem && !newInput) {
            rememberSettledInput(itemId)
            return null
        }
        if (changedItem || inputTurn.decision.isResolved) {
            rememberSettledInput(previousId)
            inputTurn.decision.abandon()
            inputTurn = InputTurn()
        }
        if (itemId != null) inputTurn.itemId = itemId
        return inputTurn
    }

    private fun completeUserInput(
        text: String,
        itemId: String,
        startMs: Long = callElapsedMs(),
        endMs: Long = startMs,
    ) {
        val fragment = LiveTranscriptFragment(LiveSpeaker.USER, text, startMs, endMs, item = itemId)
        synchronized(stateLock) {
            val turn = selectUserInput(itemId, newInput = false) ?: return
            rememberSettledInput(itemId)
            if (text.isBlank()) {
                turn.decision.fail()
                return
            }
            turn.decision.finish {
                val overlappedPlayback =
                    turn.playbackAtStart?.let { turn.mayBeEcho || it != playbackSequence }
                        ?: (playbackSequence != 0L || greeting.isNotEmpty() || relaying)
                val mayBeEcho = overlappedPlayback || remotePlaying || micMuted
                val consumed = handlers.onUserUtteranceFinished(text, mayBeEcho)
                if (!consumed) {
                    addTranscript(fragment)
                    turn.context = LiveVoicePromptBuilder.contextWindow(transcript)
                }
                consumed
            }
        }
        relaying = false
        deliverHeldNote()
        handlers.onTranscript(fragment)
    }

    /** Caller holds [stateLock]. */
    private fun rememberSettledInput(itemId: String?) {
        if (itemId == null) return
        settledInputItems += itemId
        if (settledInputItems.size > SETTLED_ITEMS_KEPT) settledInputItems.remove(settledInputItems.first())
    }

    private fun addTranscript(fragment: LiveTranscriptFragment) {
        transcript += fragment
        if (transcript.size > 2_000) transcript.subList(0, transcript.size - 1_500).clear()
    }

    private fun callElapsedMs(): Long = (System.nanoTime() - callClockOriginNs) / 1_000_000L

    private fun delegateUserInput(id: String) {
        val turn =
            synchronized(stateLock) {
                if (inputTurn.delegationOffered) return
                inputTurn.also { it.delegationOffered = true }
            }
        coroutineScope.launch {
            val confirmed =
                turn.decision.allowsDelegation {
                    if (!finalized.get() && !hangingUp.get() && synchronized(stateLock) { turn === inputTurn }) {
                        handlers.onInputUnconfirmed()
                    }
                }
            if (!confirmed || finalized.get() || hangingUp.get()) return@launch
            val context =
                synchronized(stateLock) {
                    if (turn !== inputTurn) return@launch
                    activeDelegationId = id
                    turn.context
                }
            handlers.onDelegation(id, context, null)
        }
    }

    private fun deliverHeldNote() {
        val note =
            synchronized(stateLock) {
                heldNote.also { heldNote = null }
            }
        if (note != null) {
            appendThinking(note.first, note.second)
        }
    }

    private fun appendThinking(
        delegationId: String?,
        text: String,
    ) {
        sendEvent(
            buildJsonObject {
                put("type", "session.thinking.append")
                put("event_id", nextEventId("think"))
                if (delegationId != null) put("delegation_id", delegationId)
                put("content", text)
            },
        )
    }

    private fun appendCommentary(
        delegationId: String?,
        content: String,
    ) {
        for (chunk in VoiceLiveInstructions.chunkForCommentary(content)) {
            sendEvent(
                buildJsonObject {
                    put("type", "session.commentary.append")
                    put("event_id", nextEventId("say"))
                    if (delegationId != null) put("delegation_id", delegationId)
                    put("content", chunk)
                },
            )
        }
    }

    private fun sendEvent(event: JsonObject): Boolean {
        val bridge = peer ?: return false
        if (!bridge.isDataChannelOpen) return false
        var sentAny = false
        for (frame in VoiceLiveWireCodec.encodeClientEvent(wireProtocol, event)) {
            if (bridge.sendDataChannel(frame.toString())) {
                sentAny = true
            }
        }
        return sentAny
    }

    private fun triggerReleaseOnce() {
        val id = releaseId ?: return
        if (!released.compareAndSet(false, true)) return
        cleanupScope.launch {
            runCatching { releaseSession(scope, VoiceLiveMode.GPT_LIVE.wire, id) }
        }
    }

    private fun stopPeerMedia() {
        val bridge = peer ?: return
        runCatching { bridge.stopLocalMedia() }
        runCatching { bridge.setRemoteAudioSilenced(true) }
    }

    private fun finish(
        reason: String,
        usageSeconds: Long?,
        deferCleanup: Boolean = false,
    ) {
        if (!finalized.compareAndSet(false, true)) return
        stopPeerMedia()
        synchronized(stateLock) { inputTurn.decision.abandon() }
        // Stop media before dispatching, but don't dispose a native peer on its own callback thread.
        if (deferCleanup) {
            cleanupScope.launch { completeClose(reason, usageSeconds) }
        } else {
            completeClose(reason, usageSeconds)
        }
    }

    private fun completeClose(
        reason: String,
        usageSeconds: Long?,
    ) {
        closeTimerJob?.cancel()
        closeTimerJob = null
        triggerReleaseOnce()
        val bridge = peer
        peer = null
        runCatching { bridge?.close() }
        handlers.onClosed(reason, usageSeconds)
    }

    private fun nextEventId(prefix: String): String = "${prefix}_${eventCounter.incrementAndGet()}"

    companion object {
        private const val ECHO_WINDOW_NS = 450_000_000L
        private const val SETTLED_ITEMS_KEPT = 64
        const val ICE_GATHER_TIMEOUT_MS = 400L
        const val CLOSE_TIMEOUT_MS = 15_000L
    }
}

/**
 * Android `org.webrtc` implementation of [WebRtcPeerBridge] with hardware AEC/NS and
 * `VOICE_COMMUNICATION` audio source.
 */
internal class AndroidWebRtcPeerBridge(
    private val scope: CoroutineScope,
    private val createFactory: () -> PeerConnectionFactory,
) : WebRtcPeerBridge {
    constructor(
        context: Context,
        scope: CoroutineScope,
    ) : this(scope, { createNativeFactory(context.applicationContext) })

    private var factory: PeerConnectionFactory? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    private var listener: WebRtcPeerListener? = null
    private val iceComplete = CompletableDeferred<Unit>()
    private val closed = AtomicBoolean(false)
    private val remoteAudioTracks = ArrayList<AudioTrack>()
    private val playoutRequestLock = Any()
    private var playoutMonitor: Job? = null

    @Volatile
    private var remoteSilenced = false

    override val isDataChannelOpen: Boolean
        get() = dataChannel?.state() == DataChannel.State.OPEN

    override fun attach(listener: WebRtcPeerListener) {
        this.listener = listener
    }

    override suspend fun createOfferAndSetLocal(iceGatherTimeoutMs: Long): String {
        val pcFactory = createFactory()
        factory = pcFactory

        val rtcConfig =
            PeerConnection.RTCConfiguration(emptyList()).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            }
        val pc =
            pcFactory.createPeerConnection(
                rtcConfig,
                object : PeerConnection.Observer {
                    override fun onSignalingChange(state: PeerConnection.SignalingState?) {}

                    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                        if (state == PeerConnection.IceConnectionState.FAILED ||
                            state == PeerConnection.IceConnectionState.DISCONNECTED
                        ) {
                            listener?.onPeerDisconnected()
                        }
                    }

                    override fun onIceConnectionReceivingChange(receiving: Boolean) {}

                    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                        if (state == PeerConnection.IceGatheringState.COMPLETE) {
                            iceComplete.complete(Unit)
                        }
                    }

                    override fun onIceCandidate(candidate: IceCandidate?) {}

                    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}

                    override fun onAddStream(stream: MediaStream?) {}

                    override fun onRemoveStream(stream: MediaStream?) {}

                    override fun onDataChannel(channel: DataChannel?) {}

                    override fun onRenegotiationNeeded() {}

                    override fun onAddTrack(
                        receiver: RtpReceiver?,
                        mediaStreams: Array<out MediaStream>?,
                    ) {
                        val remote = receiver?.track()
                        if (remote is AudioTrack && remote !== audioTrack) {
                            synchronized(remoteAudioTracks) {
                                remoteAudioTracks.add(remote)
                                applyRemoteGain(remote)
                            }
                        }
                    }
                },
            ) ?: throw IOException("Could not create WebRTC PeerConnection")
        peerConnection = pc

        val constraints =
            MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            }
        val source = pcFactory.createAudioSource(constraints)
        val track = pcFactory.createAudioTrack("hermes_live_mic", source)
        track.setEnabled(true)
        audioSource = source
        audioTrack = track
        pc.addTrack(track, listOf("hermes_live_stream"))

        val channel = pc.createDataChannel("oai-events", DataChannel.Init())
        dataChannel = channel
        channel.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}

                override fun onStateChange() {
                    when (channel.state()) {
                        DataChannel.State.OPEN -> listener?.onDataChannelOpen()
                        DataChannel.State.CLOSED -> listener?.onDataChannelClosed()
                        else -> Unit
                    }
                }

                override fun onMessage(buffer: DataChannel.Buffer) {
                    val data = buffer.data
                    val bytes = ByteArray(data.remaining())
                    data.get(bytes)
                    listener?.onDataChannelMessage(String(bytes, Charsets.UTF_8))
                }
            },
        )

        val offer = createOfferAsync(pc)
        setLocalDescriptionAsync(pc, offer)
        withTimeoutOrNull(iceGatherTimeoutMs) { iceComplete.await() }
        return pc.localDescription?.description ?: offer.description
    }

    override suspend fun setRemoteAnswer(sdp: String) {
        val pc = peerConnection ?: throw IOException("PeerConnection not initialized")
        setRemoteDescriptionAsync(pc, SessionDescription(SessionDescription.Type.ANSWER, sdp))
        synchronized(playoutRequestLock) {
            if (closed.get()) return
            playoutMonitor = scope.launch { monitorPlayout(pc) }
        }
    }

    private suspend fun monitorPlayout(pc: PeerConnection) {
        var previous = emptyMap<String, RemoteAudioSample>()
        var quietPolls = 0
        var speaking = false
        while (scope.isActive && !closed.get()) {
            val stats = CompletableDeferred<RTCStatsReport>()
            val requested =
                synchronized(playoutRequestLock) {
                    if (closed.get()) return
                    runCatching { pc.getStats { stats.complete(it) } }.isSuccess
                }
            val samples =
                if (requested) {
                    withTimeoutOrNull(STATS_TIMEOUT_MS) { stats.await().remoteAudioSamples() }.orEmpty()
                } else {
                    emptyMap()
                }
            val level =
                samples.maxOfOrNull { (id, sample) ->
                    val before = previous[id] ?: return@maxOfOrNull 0f
                    // Receiving packets or captions is not enough: the jitter buffer must be emitting audio.
                    val time = sample.duration - before.duration
                    val energy = sample.energy - before.energy
                    if (sample.emitted > before.emitted && time > 0.0 && energy > 0.0) {
                        sqrt(energy / time).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                } ?: 0f
            previous = samples
            quietPolls = if (level > SPEECH_FLOOR) 0 else (quietPolls + 1).coerceAtMost(QUIET_POLLS)
            val next = if (speaking) quietPolls < QUIET_POLLS else level > SPEECH_FLOOR
            if (closed.get()) return
            if (speaking != next) {
                speaking = next
                listener?.onRemoteSpeaking(speaking)
            }
            listener?.onRemoteAudioLevel(level)
            delay(STATS_INTERVAL_MS)
        }
    }

    private fun RTCStatsReport.remoteAudioSamples(): Map<String, RemoteAudioSample> =
        buildMap {
            statsMap.forEach { (id, stat) ->
                if (stat.type != "inbound-rtp") return@forEach
                val fields = stat.members
                if ((fields["kind"] ?: fields["mediaType"]) != "audio") return@forEach
                val emitted = (fields["jitterBufferEmittedCount"] as? Number)?.toLong() ?: return@forEach
                val energy = (fields["totalAudioEnergy"] as? Number)?.toDouble() ?: return@forEach
                val duration = (fields["totalSamplesDuration"] as? Number)?.toDouble() ?: return@forEach
                put(id, RemoteAudioSample(emitted, energy, duration))
            }
        }

    private data class RemoteAudioSample(
        val emitted: Long,
        val energy: Double,
        val duration: Double,
    )

    override fun sendDataChannel(message: String): Boolean {
        val channel = dataChannel ?: return false
        if (channel.state() != DataChannel.State.OPEN) return false
        val bytes = message.toByteArray(Charsets.UTF_8)
        return channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
    }

    override fun setMicMuted(muted: Boolean) {
        audioTrack?.setEnabled(!muted)
    }

    override fun setRemoteAudioSilenced(silenced: Boolean) {
        val tracks =
            synchronized(remoteAudioTracks) {
                remoteSilenced = silenced
                remoteAudioTracks.toList()
            }
        tracks.forEach { applyRemoteGain(it) }
    }

    /** Remote-track gain only. The mic track, the phone volume and audio focus are left alone. */
    private fun applyRemoteGain(track: AudioTrack) {
        runCatching { track.setVolume(if (remoteSilenced) 0.0 else 1.0) }
    }

    override fun stopLocalMedia() {
        synchronized(playoutRequestLock) { playoutMonitor?.cancel() }
        audioTrack?.setEnabled(false)
    }

    override fun stopRecording() {
        // This stops AudioDeviceModule recording (releasing AudioRecord), not just the RTP track.
        peerConnection?.setAudioRecording(false)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        synchronized(playoutRequestLock) { playoutMonitor?.cancel() }
        runCatching { dataChannel?.unregisterObserver() }
        runCatching { dataChannel?.close() }
        runCatching { dataChannel?.dispose() }
        dataChannel = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        runCatching { audioTrack?.dispose() }
        audioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        runCatching { factory?.dispose() }
        factory = null
    }

    private suspend fun createOfferAsync(pc: PeerConnection): SessionDescription {
        val deferred = CompletableDeferred<SessionDescription>()
        val constraints =
            MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
            }
        pc.createOffer(
            object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription) {
                    deferred.complete(sdp)
                }

                override fun onSetSuccess() {}

                override fun onCreateFailure(error: String?) {
                    deferred.completeExceptionally(IOException(error ?: "createOffer failed"))
                }

                override fun onSetFailure(error: String?) {}
            },
            constraints,
        )
        return deferred.await()
    }

    private suspend fun setLocalDescriptionAsync(
        pc: PeerConnection,
        sdp: SessionDescription,
    ) {
        val deferred = CompletableDeferred<Unit>()
        pc.setLocalDescription(
            object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription?) {}

                override fun onSetSuccess() {
                    deferred.complete(Unit)
                }

                override fun onCreateFailure(error: String?) {}

                override fun onSetFailure(error: String?) {
                    deferred.completeExceptionally(IOException(error ?: "setLocalDescription failed"))
                }
            },
            sdp,
        )
        deferred.await()
    }

    private suspend fun setRemoteDescriptionAsync(
        pc: PeerConnection,
        sdp: SessionDescription,
    ) {
        val deferred = CompletableDeferred<Unit>()
        pc.setRemoteDescription(
            object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription?) {}

                override fun onSetSuccess() {
                    deferred.complete(Unit)
                }

                override fun onCreateFailure(error: String?) {}

                override fun onSetFailure(error: String?) {
                    deferred.completeExceptionally(IOException(error ?: "setRemoteDescription failed"))
                }
            },
            sdp,
        )
        deferred.await()
    }

    private companion object {
        const val STATS_INTERVAL_MS = 60L
        const val STATS_TIMEOUT_MS = 250L
        const val QUIET_POLLS = 3
        const val SPEECH_FLOOR = 0.002f
        private val webrtcInitialized = AtomicBoolean(false)

        fun createNativeFactory(context: Context): PeerConnectionFactory {
            ensureWebRtcInitialized(context)
            val audioDeviceModule =
                JavaAudioDeviceModule
                    .builder(context)
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                    .setUseHardwareAcousticEchoCanceler(true)
                    .setUseHardwareNoiseSuppressor(true)
                    .createAudioDeviceModule()
            return try {
                PeerConnectionFactory
                    .builder()
                    .setAudioDeviceModule(audioDeviceModule)
                    .createPeerConnectionFactory()
            } finally {
                audioDeviceModule.release()
            }
        }

        private fun ensureWebRtcInitialized(context: Context) {
            if (webrtcInitialized.compareAndSet(false, true)) {
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions
                        .builder(context)
                        .createInitializationOptions(),
                )
            }
        }
    }
}
