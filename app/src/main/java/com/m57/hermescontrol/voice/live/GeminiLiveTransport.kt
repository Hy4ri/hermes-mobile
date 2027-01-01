package com.m57.hermescontrol.voice.live

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.VoiceLiveHistoryContent
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveSessionRequest
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.repository.VoiceLiveGrantCache
import com.m57.hermescontrol.data.repository.VoiceLiveRepository
import com.m57.hermescontrol.voice.audio.LiveAudioEngine
import com.m57.hermescontrol.voice.audio.LivePcmCodec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Gemini Live WebSocket voice transport (`gemini-live`).
 *
 * Exchanges 16 kHz PCM16 mic chunks (`realtimeInput.audio`) and 24 kHz PCM16 model audio
 * (`serverContent.modelTurn`), delegates real work through `ask_hermes` / `steer_hermes` /
 * `cancel_hermes` tool calls with `SILENT` receipts, queues status/result notices for quiet
 * moments, rotates cleanly on `goAway` using `sessionResumptionUpdate.newHandle`, and retries
 * pre-first-audio quota errors (`no_search`, then [FALLBACK_MODEL]).
 */
class GeminiLiveTransport(
    private val scope: DataScope,
    private val grantCache: VoiceLiveGrantCache?,
    private val mintSession: suspend (VoiceLiveSessionRequest) -> NetworkResult<VoiceLiveSessionResponse>,
    private val audioEngine: LiveAudioEngine,
    private val handlers: VoiceLiveHandlers,
    private val okHttpClient: OkHttpClient = defaultWebSocketClient(),
    private val coroutineScope: CoroutineScope,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val setupTimeoutMs: Long = SETUP_TIMEOUT_MS,
    private val goAwayFallbackMs: Long = GO_AWAY_FALLBACK_MS,
    private val noticeRetryMs: Long = NOTICE_RETRY_MS,
    private val userSpeakingIdleMs: Long = USER_SPEAKING_IDLE_MS,
) : VoiceLiveTransport {
    constructor(
        scope: DataScope,
        repository: VoiceLiveRepository,
        grantCache: VoiceLiveGrantCache?,
        audioEngine: LiveAudioEngine,
        handlers: VoiceLiveHandlers,
        coroutineScope: CoroutineScope,
        okHttpClient: OkHttpClient = defaultWebSocketClient(),
    ) : this(
        scope = scope,
        grantCache = grantCache,
        mintSession = { req ->
            repository.createSession(
                engine = VoiceLiveMode.GEMINI_LIVE,
                history = req.history.orEmpty(),
                model = req.model,
                voice = req.voice,
                resumeHandle = req.resumeHandle,
                noSearch = req.noSearch,
                scope = scope,
            )
        },
        audioEngine = audioEngine,
        handlers = handlers,
        okHttpClient = okHttpClient,
        coroutineScope = coroutineScope,
    )

    private enum class Phase {
        IDLE,
        CONNECTING,
        LIVE,
        RECONNECTING,
        CLOSED,
    }

    private data class PendingNotice(
        val text: String,
        val ignoreUserBusy: Boolean,
        val silent: Boolean,
        val relayed: Boolean,
    )

    private data class CloseClassification(
        val final: Boolean,
        val quota: Boolean,
        val message: String,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val stateLock = Any()
    private val finalized = AtomicBoolean(false)
    private val closing = AtomicBoolean(false)
    private val delegationCounter = AtomicInteger(0)
    private val wsGeneration = AtomicInteger(0)

    @Volatile
    private var phase: Phase = Phase.IDLE

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var handshakeSocket: WebSocket? = null

    @Volatile
    override var sessionId: String? = null

    @Volatile
    override var activeDelegationId: String? = null

    private var seedHistory: List<VoiceLiveHistoryMessage> = emptyList()
    private var startedAtMs: Long = 0L
    private var model: String = ""
    private var voice: String = ""
    private var resumeHandle: String = ""
    private var noSearch: Boolean = false
    private var quotaStep: Int = 0
    private var greeted: Boolean = false

    @Volatile
    private var muted: Boolean = false

    private val playbackSpeaking =
        PlaybackSpeaking(
            isPlaybackIdle = { audioEngine.isPlaybackIdle() },
            onSpeaking = { speaking -> setModelSpeaking(speaking) },
        )

    init {
        audioEngine.setPlaybackIdleListener { playbackSpeaking.onPlaybackIdle() }
    }

    @Volatile
    private var receivedModelAudio: Boolean = false

    @Volatile
    private var turnOpen: Boolean = false

    @Volatile
    private var modelSpeaking: Boolean = false

    @Volatile
    private var userSpeaking: Boolean = false

    @Volatile
    private var lastModelAudioAtMs: Long = 0L

    @Volatile
    private var lastUserVoiceAtMs: Long = 0L

    @Volatile
    private var noiseFloor: Float = 0.01f

    @Volatile
    private var relaying: Boolean = false

    @Volatile
    private var relayedAtMs: Long = 0L

    @Volatile
    private var noticeReplyPending: Boolean = false

    @Volatile
    private var goAwayPending: Boolean = false

    @Volatile
    private var reconnecting: Boolean = false

    private var goAwayJob: Job? = null
    private var noticeJob: Job? = null
    private var userSpeakingJob: Job? = null

    private val pendingNotices = ArrayDeque<PendingNotice>()
    private var noticesSinceMs: Long = 0L
    private val transcript = ArrayList<LiveTranscriptFragment>()
    private val cancelledCalls = mutableSetOf<String>()

    @Volatile
    private var inputDecision = LiveInputDecision()

    @Volatile
    private var unconfirmedInput: Pair<LiveInputDecision, Long>? = null
    private val inputWords = StringBuilder()
    private val inputFragments = ArrayList<LiveTranscriptFragment>()
    private var inputToolOffered = false
    private var inputFinished = false
    private var inputMayBeEcho = false
    private var inputTooLong = false
    private var lastFinalInputVoiceMs = 0L

    override val connected: Boolean
        get() = phase == Phase.LIVE && socket != null

    override fun contextWindow(): List<LiveTranscriptFragment> {
        val snapshot = synchronized(stateLock) { transcript.toList() }
        return LiveVoicePromptBuilder.contextWindow(snapshot)
    }

    override suspend fun start(history: List<VoiceLiveHistoryMessage>) {
        check(phase == Phase.IDLE) { "Gemini Live session already started" }
        seedHistory = history
        startedAtMs = nowMs()
        phase = Phase.CONNECTING

        try {
            connectWithInitialQuotaFallback(usePrewarm = true)
            if (isAbandoned()) {
                dropLateConnection()
                return
            }
            phase = Phase.LIVE
            startMicCapture()
            flushNoticesIfNeeded()
        } catch (e: Exception) {
            dropLateConnection()
            if (finalized.get()) return
            phase = Phase.IDLE
            throw e
        }
    }

    override fun think(
        delegationId: String?,
        content: String,
    ) {
        val text = content.replace(Regex("\\s+"), " ").trim().take(VoiceLiveInstructions.APPEND_CHAR_LIMIT)
        if (text.isNotEmpty()) {
            queueNotice("[Task status] $text", ignoreUserBusy = false, silent = true, relayed = false)
        }
    }

    override fun speak(
        delegationId: String?,
        content: String,
    ) {
        val chunks = VoiceLiveInstructions.chunkForCommentary(content)
        for (chunk in chunks) {
            queueNotice("[Task result] $chunk", ignoreUserBusy = false, silent = false, relayed = true)
        }
    }

    override fun progress(
        delegationId: String?,
        note: String?,
    ) {
        instruct(VoiceLiveInstructions.progressInstruction(note))
    }

    override fun wrapUp(
        delegationId: String?,
        fullAnswer: String,
        remainingItems: Int,
    ) {
        val text =
            VoiceLiveInstructions
                .wrapUpInstruction(fullAnswer, remainingItems)
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(VoiceLiveInstructions.APPEND_CHAR_LIMIT)
        queueNotice("[System] $text", ignoreUserBusy = true, silent = false, relayed = true)
    }

    override fun instruct(content: String) {
        val text = content.replace(Regex("\\s+"), " ").trim().take(VoiceLiveInstructions.APPEND_CHAR_LIMIT)
        if (text.isNotEmpty()) {
            queueNotice("[System] $text", ignoreUserBusy = true, silent = false, relayed = false)
        }
    }

    override fun dropQueuedSpeech() {
        var shouldInterrupt = false
        synchronized(stateLock) {
            val iter = pendingNotices.iterator()
            while (iter.hasNext()) {
                if (iter.next().relayed) iter.remove()
            }
            if (relaying && (turnOpen || noticeReplyPending)) {
                relaying = false
                noticeReplyPending = false
                shouldInterrupt = true
            }
        }
        if (shouldInterrupt) {
            audioEngine.flushPlayback()
            playbackSpeaking.onDropped()
            sendClientContext("[Task status] $STALE_RESULT_NOTE")
        }
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        audioEngine.setMuted(muted)
        if (muted) {
            playbackSpeaking.onMuted()
            sendJson(
                buildJsonObject {
                    put("realtimeInput", buildJsonObject { put("audioStreamEnd", true) })
                },
            )
        }
    }

    override fun setVoiceSilenced(silenced: Boolean) {
        audioEngine.setVoiceSilenced(silenced)
    }

    override fun close() {
        if (finalized.get()) return
        closing.set(true)
        finish("close_requested")
    }

    private fun isAbandoned(): Boolean = finalized.get() || closing.get()

    private suspend fun connectWithInitialQuotaFallback(usePrewarm: Boolean) {
        var allowPrewarm = usePrewarm
        while (true) {
            try {
                val targetModel =
                    if (quotaStep >= 2 && model != FALLBACK_MODEL) {
                        FALLBACK_MODEL
                    } else {
                        null
                    }
                connectSession(
                    history = seedHistory,
                    modelOverride = targetModel,
                    resumeHandleOverride = null,
                    usePrewarm = allowPrewarm,
                )
                return
            } catch (e: Exception) {
                allowPrewarm = false
                val msg = e.message.orEmpty()
                if (e is VoiceLiveHttpException || !QUOTA_REGEX.containsMatchIn(msg) || !advanceQuotaFallback()) {
                    throw e
                }
            }
        }
    }

    private fun advanceQuotaFallback(): Boolean {
        if (receivedModelAudio || quotaStep >= 2 || isAbandoned()) return false
        if (quotaStep == 0) {
            quotaStep = 1
            noSearch = true
            return true
        }
        if (quotaStep == 1 && model != FALLBACK_MODEL) {
            quotaStep = 2
            noSearch = true
            return true
        }
        return false
    }

    private suspend fun mintForConnect(
        history: List<VoiceLiveHistoryMessage>?,
        modelOverride: String?,
        resumeHandleOverride: String?,
        usePrewarm: Boolean,
    ): VoiceLiveSessionResponse {
        val plain = resumeHandleOverride.isNullOrBlank() && modelOverride == null && !noSearch
        val result =
            if (usePrewarm && plain && grantCache != null) {
                grantCache.take(scope, VoiceLiveMode.GEMINI_LIVE, history.orEmpty())
            } else {
                mintSession(
                    VoiceLiveSessionRequest(
                        engine = VoiceLiveMode.GEMINI_LIVE.wire,
                        history = if (resumeHandleOverride.isNullOrBlank()) history else null,
                        model = modelOverride ?: model.takeIf { it.isNotBlank() },
                        voice = voice.takeIf { it.isNotBlank() },
                        resumeHandle = resumeHandleOverride.orEmpty(),
                        noSearch = noSearch,
                    ),
                )
            }
        val response =
            when (result) {
                is NetworkResult.Success -> result.data
                is NetworkResult.Failure -> throw result.error.asVoiceLiveException()
            }
        if (!response.ok || response.token.isNullOrBlank() || response.wsUrl.isNullOrBlank() ||
            response.model.isNullOrBlank()
        ) {
            throw IOException("Gemini Live session creation failed")
        }
        response.authFallback?.let { handlers.onAuthFallback(it) }
        return response
    }

    private suspend fun connectSession(
        history: List<VoiceLiveHistoryMessage>?,
        modelOverride: String?,
        resumeHandleOverride: String?,
        usePrewarm: Boolean,
    ) {
        val minted = mintForConnect(history, modelOverride, resumeHandleOverride, usePrewarm)
        if (isAbandoned()) throw IOException("Gemini Live call closed while connecting.")
        model = minted.model.orEmpty()
        voice = minted.voice.orEmpty()
        if (sessionId == null || minted.resumed != true) {
            sessionId = "gemini_${nowMs()}"
        }

        openSocket(minted.wsUrl!!, minted.token!!, model)

        val greeting = minted.greeting?.trim().orEmpty()
        if (greeting.isNotEmpty() && !greeted) {
            greeted = true
            queueNotice(
                text = "[System] ${VoiceLiveInstructions.greetingInstruction(greeting)}",
                ignoreUserBusy = true,
                silent = false,
                relayed = false,
            )
        }
    }

    private suspend fun openSocket(
        wsUrl: String,
        token: String,
        targetModel: String,
    ) {
        val gen = wsGeneration.incrementAndGet()
        val separator = if (wsUrl.contains('?')) '&' else '?'
        val fullUrl = "$wsUrl${separator}access_token=${URLEncoder.encode(token, "UTF-8")}"
        val setupReady = CompletableDeferred<Unit>()
        val modelPath = if (targetModel.startsWith("models/")) targetModel else "models/$targetModel"
        var ready = false

        val request = Request.Builder().url(fullUrl).build()
        val ws =
            okHttpClient.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        val setupPayload =
                            buildJsonObject {
                                put("setup", buildJsonObject { put("model", modelPath) })
                            }.toString()
                        if (!webSocket.send(setupPayload)) {
                            setupReady.completeExceptionally(IOException("Failed to send Gemini Live setup frame."))
                        }
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        handleRawMessage(webSocket, text, gen, setupReady) { ready = true }
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        bytes: ByteString,
                    ) {
                        handleRawMessage(webSocket, bytes.utf8(), gen, setupReady) { ready = true }
                    }

                    override fun onClosing(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        webSocket.close(code, reason)
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        handleSocketClosed(webSocket, code, reason, ready, setupReady)
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        val message = t.message ?: "Could not connect to Gemini Live."
                        val code = response?.code
                        if (!ready) {
                            setupReady.completeExceptionally(
                                if (code != null) VoiceLiveHttpException(code, message, t) else IOException(message, t),
                            )
                        } else if (code.isVoiceLiveLimit() && !isAbandoned() && webSocket === socket) {
                            handlers.onLimitError(message)
                            finish("connection_lost")
                        } else {
                            handleSocketClosed(webSocket, 1006, t.message.orEmpty(), true, setupReady)
                        }
                    }
                },
            )
        handshakeSocket = ws

        try {
            withTimeout(setupTimeoutMs) {
                setupReady.await()
            }
        } catch (e: Exception) {
            if (handshakeSocket === ws) handshakeSocket = null
            runCatching { ws.close(1000, "setup_failed") }
            throw e
        }
    }

    private fun handleRawMessage(
        webSocket: WebSocket,
        text: String,
        gen: Int,
        setupReady: CompletableDeferred<Unit>,
        markReady: () -> Unit,
    ) {
        val frame =
            runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val error = frame["error"] as? JsonObject
        val status = (error?.get("code") as? JsonPrimitive)?.intOrNull
        if (status.isVoiceLiveLimit()) {
            val message = (error?.get("message") as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (!setupReady.isCompleted) {
                setupReady.completeExceptionally(VoiceLiveHttpException(checkNotNull(status), message))
            } else if (!isAbandoned() && webSocket === socket) {
                handlers.onLimitError(message)
                finish("connection_lost")
            }
            return
        }

        if (!setupReady.isCompleted && frame.containsKey("setupComplete")) {
            if (isAbandoned()) {
                runCatching { webSocket.close(1000, "closed") }
                setupReady.completeExceptionally(IOException("Gemini Live call closed while connecting."))
                return
            }
            markReady()
            if (handshakeSocket === webSocket) handshakeSocket = null
            val previous = socket
            socket = webSocket
            if (previous != null && previous !== webSocket) {
                runCatching { previous.close(1000, "replaced") }
            }
            setupReady.complete(Unit)
            return
        }

        if (!isAbandoned() && (gen == wsGeneration.get() || webSocket === socket)) {
            handleFrame(frame)
        }
    }

    private fun handleSocketClosed(
        webSocket: WebSocket,
        code: Int,
        reason: String,
        ready: Boolean,
        setupReady: CompletableDeferred<Unit>,
    ) {
        if (!ready) {
            val info = classifyClose(code, reason)
            setupReady.completeExceptionally(
                IOException(if (reason.isNotBlank()) info.message else "Gemini closed the call during setup."),
            )
            return
        }
        if (webSocket !== socket || isAbandoned()) return
        socket = null
        val info = classifyClose(code, reason)
        if (info.quota && advanceQuotaFallback()) {
            coroutineScope.launch { runQuotaReconnect() }
            return
        }
        if (info.final) {
            handlers.onError(info.message, true)
            finish(info.message)
            return
        }
        coroutineScope.launch { reconnect("socket_closed") }
    }

    private fun startMicCapture() {
        audioEngine.startCapture(
            targetSampleRate = INPUT_SAMPLE_RATE,
            onChunk = { pcmBytes ->
                if (!muted && phase == Phase.LIVE) {
                    val b64 = LivePcmCodec.pcm16ToBase64(pcmBytes)
                    sendJson(
                        buildJsonObject {
                            put(
                                "realtimeInput",
                                buildJsonObject {
                                    put(
                                        "audio",
                                        buildJsonObject {
                                            put("data", b64)
                                            put("mimeType", "audio/pcm;rate=$INPUT_SAMPLE_RATE")
                                        },
                                    )
                                },
                            )
                        },
                    )
                }
            },
            onMicLevel = { level ->
                noiseFloor =
                    if (level < noiseFloor) {
                        noiseFloor * 0.9f + level * 0.1f
                    } else {
                        noiseFloor * 0.998f + level * 0.002f
                    }
                if (level > maxOf(0.02f, noiseFloor * 3f)) {
                    lastUserVoiceAtMs = nowMs()
                }
                handlers.onMicLevel(level)
            },
        )
    }

    private fun handleFrame(frame: JsonObject) {
        frame["sessionResumptionUpdate"]?.jsonObject?.let { update ->
            val resumable = update["resumable"]?.jsonPrimitive?.booleanOrNull == true
            val handle = update["newHandle"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (resumable && handle.isNotBlank()) {
                resumeHandle = handle
            }
        }

        if (frame.containsKey("goAway")) {
            deferGoAway()
        }

        frame["toolCallCancellation"]?.jsonObject?.get("ids")?.jsonArray?.let { ids ->
            synchronized(stateLock) {
                for (el in ids) {
                    el.jsonPrimitive.contentOrNull?.let { cancelledCalls += it }
                }
            }
        }

        frame["serverContent"]?.jsonObject?.let { content ->
            handleServerContent(content)
        }
        frame["toolCall"]?.jsonObject?.get("functionCalls")?.jsonArray?.let { calls ->
            handleToolCalls(calls)
        }
    }

    private fun handleToolCalls(calls: List<JsonElement>) {
        for (element in calls) {
            val call = element as? JsonObject ?: continue
            handleToolCall(call)
        }
    }

    private fun handleToolCall(call: JsonObject) {
        val name = call["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val rawId = call["id"]?.jsonPrimitive?.contentOrNull
        val callId = rawId ?: "gemini_del_${delegationCounter.incrementAndGet()}"

        if (rawId != null) {
            val cancelled = synchronized(stateLock) { cancelledCalls.remove(rawId) }
            if (cancelled) return
        }

        val args = call["args"] as? JsonObject
        when (name) {
            "ask_hermes" -> {
                val request =
                    args.toolText("request")
                sendToolReceipt(callId, name, "working")
                val input = claimInputForTool() ?: return
                coroutineScope.launch {
                    if (!mayDelegate(input, callId)) return@launch
                    activeDelegationId = callId
                    handlers.onDelegation(
                        callId,
                        contextWindow(),
                        VoiceLiveDelegationOptions(
                            request = request,
                            action = VoiceLiveDelegationAction.ASK,
                        ),
                    )
                }
            }

            "steer_hermes" -> {
                val message =
                    args.toolText("message")
                        ?: args.toolText("request")
                val delegationId = activeDelegationId ?: callId
                sendToolReceipt(callId, name, "steered")
                val input = claimInputForTool() ?: return
                coroutineScope.launch {
                    if (!mayDelegate(input, callId)) return@launch
                    handlers.onDelegation(
                        delegationId,
                        contextWindow(),
                        VoiceLiveDelegationOptions(
                            request = message,
                            action = VoiceLiveDelegationAction.STEER,
                        ),
                    )
                }
            }

            "cancel_hermes" -> {
                val delegationId = activeDelegationId ?: callId
                activeDelegationId = null
                sendToolReceipt(callId, name, "cancelled")
                val snapshot = contextWindow()
                coroutineScope.launch {
                    handlers.onDelegation(
                        delegationId,
                        snapshot,
                        VoiceLiveDelegationOptions(action = VoiceLiveDelegationAction.CANCEL),
                    )
                }
            }

            else -> {
                sendJson(
                    buildJsonObject {
                        put(
                            "toolResponse",
                            buildJsonObject {
                                put(
                                    "functionResponses",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("id", callId)
                                                put("name", name)
                                                put(
                                                    "response",
                                                    buildJsonObject {
                                                        put("error", "Unknown tool: $name")
                                                    },
                                                )
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
            }
        }
    }

    private fun claimInputForTool(): LiveInputDecision? {
        // Gemini tools have no input item ID. New mic activity can require a new final, never substitute for it.
        restartUnconfirmedInput()
        if (inputFinished && lastUserVoiceAtMs > lastFinalInputVoiceMs) beginInput()
        if (inputToolOffered || isAbandoned()) return null
        inputToolOffered = true
        return inputDecision
    }

    private suspend fun mayDelegate(
        input: LiveInputDecision,
        callId: String,
    ): Boolean {
        val confirmed =
            input.allowsDelegation {
                if (input === inputDecision && !isAbandoned()) {
                    unconfirmedInput = input to nowMs()
                    handlers.onInputUnconfirmed()
                }
            }
        val cancelled = synchronized(stateLock) { cancelledCalls.remove(callId) }
        return confirmed && input === inputDecision && !isAbandoned() && !cancelled
    }

    private fun restartUnconfirmedInput() {
        val (input, whenUnconfirmed) = unconfirmedInput ?: return
        if (input === inputDecision && lastUserVoiceAtMs > whenUnconfirmed) beginInput()
    }

    private fun sendToolReceipt(
        callId: String,
        name: String,
        status: String,
    ) {
        sendJson(
            buildJsonObject {
                put(
                    "toolResponse",
                    buildJsonObject {
                        put(
                            "functionResponses",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("id", callId)
                                        put("name", name)
                                        put(
                                            "response",
                                            buildJsonObject {
                                                put("status", status)
                                                put("scheduling", "SILENT")
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )
    }

    private fun handleServerContent(content: JsonObject) {
        val interrupted = content["interrupted"]?.jsonPrimitive?.booleanOrNull == true
        val turnComplete = content["turnComplete"]?.jsonPrimitive?.booleanOrNull == true
        (content["inputTranscription"] as? JsonObject)?.let(::handleInputTranscript)

        if (interrupted) {
            audioEngine.flushPlayback()
            turnOpen = false
            relaying = false
            noticeReplyPending = false
            playbackSpeaking.onInterrupted()
            if (goAwayPending) {
                coroutineScope.launch { runDeferredGoAway() }
            }
        }

        val parts = content["modelTurn"]?.jsonObject?.get("parts")?.jsonArray
        if (interrupted || turnComplete || parts != null) {
            noticeReplyPending = false
        }

        if (parts != null) {
            turnOpen = true
            setUserSpeaking(false)
            for (partEl in parts) {
                val inlineData = (partEl as? JsonObject)?.get("inlineData") as? JsonObject ?: continue
                val mime = inlineData["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val data = inlineData["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (data.isNotEmpty() && mime.startsWith("audio/pcm")) {
                    val bytes = runCatching { LivePcmCodec.pcm16FromBase64(data) }.getOrNull() ?: continue
                    if (bytes.isEmpty()) continue
                    receivedModelAudio = true
                    lastModelAudioAtMs = nowMs()
                    // Playback can drain before Gemini sends a separate, textless finished frame.
                    if (inputWords.isNotEmpty()) inputMayBeEcho = true
                    audioEngine.enqueuePlayback(bytes) { level ->
                        handlers.onAssistantLevel(level)
                    }
                    playbackSpeaking.onAudioQueued()
                }
            }
        }

        content["outputTranscription"]
            ?.jsonObject
            ?.get("text")
            ?.jsonPrimitive
            ?.contentOrNull
            ?.takeIf { it.isNotEmpty() }
            ?.let { text ->
                pushTranscript(LiveSpeaker.ASSISTANT, text)
            }

        if (turnComplete) {
            turnOpen = false
            setUserSpeaking(false)
            playbackSpeaking.onUtteranceComplete()
            relaying = false
            if (goAwayPending) {
                coroutineScope.launch { runDeferredGoAway() }
            } else {
                scheduleNotices(0L)
            }
        }
    }

    private fun handleInputTranscript(transcription: JsonObject) {
        val text = transcription["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (text.isNotEmpty()) {
            restartUnconfirmedInput()
            if (inputFinished) beginInput()
            if (lastUserVoiceAtMs > relayedAtMs) relaying = false
            setUserSpeaking(true)
            pushTranscript(LiveSpeaker.USER, text)
            inputMayBeEcho =
                inputMayBeEcho || modelSpeaking ||
                (lastModelAudioAtMs > 0L && lastUserVoiceAtMs - lastModelAudioAtMs in -450L..450L)
            if (text.length <= VoiceLiveInstructions.APPEND_CHAR_LIMIT - inputWords.length) {
                inputWords.append(text)
            } else {
                inputTooLong = true
            }
        }
        // turnComplete is about the model, not proof that input transcription is final.
        if (transcription["finished"]?.jsonPrimitive?.booleanOrNull == true && !inputFinished) {
            val utterance = inputWords.toString()
            inputWords.setLength(0)
            inputFinished = true
            val voiceAt = lastUserVoiceAtMs
            val hasFreshAudio = voiceAt > lastFinalInputVoiceMs
            lastFinalInputVoiceMs = voiceAt
            if (utterance.isBlank() || inputTooLong) {
                inputDecision.fail()
            } else {
                inputDecision.finish {
                    val consumed =
                        handlers.onUserUtteranceFinished(
                            utterance,
                            mayBeEcho = inputMayBeEcho || muted || !hasFreshAudio,
                        )
                    if (!consumed) synchronized(stateLock) { rememberTranscript(inputFragments) }
                    consumed
                }
            }
            inputFragments.clear()
        }
    }

    private fun beginInput() {
        inputDecision.abandon()
        inputDecision = LiveInputDecision()
        unconfirmedInput = null
        inputWords.setLength(0)
        inputFragments.clear()
        inputToolOffered = false
        inputFinished = false
        inputMayBeEcho = false
        inputTooLong = false
    }

    private fun setModelSpeaking(speaking: Boolean) {
        if (modelSpeaking != speaking) {
            modelSpeaking = speaking
            handlers.onSpeakingChange(speaking)
        }
    }

    private fun setUserSpeaking(speaking: Boolean) {
        synchronized(stateLock) {
            userSpeakingJob?.cancel()
            userSpeakingJob = null
        }
        if (userSpeaking != speaking) {
            userSpeaking = speaking
            handlers.onUserSpeaking(speaking)
        }
        if (speaking) {
            val job =
                coroutineScope.launch {
                    delay(userSpeakingIdleMs)
                    userSpeaking = false
                    handlers.onUserSpeaking(false)
                    flushNoticesIfNeeded()
                }
            synchronized(stateLock) { userSpeakingJob = job }
        }
    }

    private fun pushTranscript(
        speaker: LiveSpeaker,
        text: String,
    ) {
        val now = nowMs()
        val fragment =
            LiveTranscriptFragment(
                speaker = speaker,
                text = text,
                startMs = now,
                endMs = now,
                relayed = speaker == LiveSpeaker.ASSISTANT && relaying,
            )
        if (speaker == LiveSpeaker.USER) {
            inputFragments += fragment
            if (inputFragments.size > 2_000) {
                inputFragments.subList(0, inputFragments.size - 1_500).clear()
            }
        } else {
            synchronized(stateLock) { rememberTranscript(listOf(fragment)) }
        }
        handlers.onTranscript(fragment)
    }

    /** Caller holds [stateLock]. */
    private fun rememberTranscript(fragments: List<LiveTranscriptFragment>) {
        transcript.addAll(fragments)
        if (transcript.size > 2_000) transcript.subList(0, transcript.size - 1_500).clear()
    }

    private fun queueNotice(
        text: String,
        ignoreUserBusy: Boolean,
        silent: Boolean,
        relayed: Boolean,
    ) {
        if (isAbandoned()) return
        synchronized(stateLock) {
            if (pendingNotices.isEmpty()) {
                noticesSinceMs = nowMs()
            }
            if (silent) {
                val iter = pendingNotices.iterator()
                while (iter.hasNext()) {
                    if (iter.next().silent) {
                        iter.remove()
                        break
                    }
                }
            }
            pendingNotices.addLast(PendingNotice(text, ignoreUserBusy, silent, relayed))
        }
        scheduleNotices(0L)
    }

    private fun scheduleNotices(delayMs: Long) {
        if (isAbandoned()) return
        synchronized(stateLock) {
            if (pendingNotices.isEmpty()) return
            noticeJob?.cancel()
            noticeJob =
                coroutineScope.launch {
                    if (delayMs > 0L) delay(delayMs)
                    flushNoticesIfNeeded()
                }
        }
    }

    private fun flushNoticesIfNeeded() {
        if (phase != Phase.LIVE || isAbandoned()) return
        val now = nowMs()
        val batch: List<PendingNotice>
        synchronized(stateLock) {
            if (pendingNotices.isEmpty()) return
            val replyStarting = noticeReplyPending && (now - relayedAtMs) < NOTICE_REPLY_START_MAX_MS
            val modelBusy = replyStarting || turnOpen
            val ignoreUserBusy = pendingNotices.any { it.ignoreUserBusy }
            val userBusy =
                !ignoreUserBusy &&
                    (now - noticesSinceMs) < NOTICE_USER_WAIT_MAX_MS &&
                    (userSpeaking || (now - lastUserVoiceAtMs) < 900L)
            if (modelBusy || userBusy) {
                noticeJob?.cancel()
                noticeJob =
                    coroutineScope.launch {
                        delay(noticeRetryMs)
                        flushNoticesIfNeeded()
                    }
                return
            }
            batch = pendingNotices.toList()
            pendingNotices.clear()
        }

        val silentNotes = batch.filter { it.silent }.map { it.text }
        val spokenNotes = batch.filterNot { it.silent }.map { it.text }.joinToString("\n\n")

        if (silentNotes.isNotEmpty()) {
            sendClientContext(silentNotes.joinToString("\n"))
        }
        if (spokenNotes.isNotEmpty()) {
            relaying = batch.any { it.relayed }
            relayedAtMs = now
            noticeReplyPending = true
            sendJson(
                buildJsonObject {
                    put("realtimeInput", buildJsonObject { put("text", spokenNotes) })
                },
            )
        }
    }

    private fun sendClientContext(text: String) {
        sendJson(
            buildJsonObject {
                put(
                    "clientContent",
                    buildJsonObject {
                        put("turnComplete", false)
                        put(
                            "turns",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("role", "user")
                                        put(
                                            "parts",
                                            buildJsonArray {
                                                add(buildJsonObject { put("text", text) })
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )
    }

    private fun deferGoAway() {
        if (isAbandoned() || reconnecting) return
        goAwayPending = true
        if (!turnOpen) {
            coroutineScope.launch { runDeferredGoAway() }
            return
        }
        synchronized(stateLock) {
            if (goAwayJob == null) {
                goAwayJob =
                    coroutineScope.launch {
                        delay(goAwayFallbackMs)
                        runDeferredGoAway()
                    }
            }
        }
    }

    private fun clearGoAway() {
        goAwayPending = false
        synchronized(stateLock) {
            goAwayJob?.cancel()
            goAwayJob = null
        }
    }

    private suspend fun runDeferredGoAway() {
        if (!goAwayPending || isAbandoned()) return
        clearGoAway()
        reconnect("goAway")
    }

    private suspend fun runQuotaReconnect() {
        if (reconnecting || isAbandoned()) return
        reconnecting = true
        phase = Phase.RECONNECTING
        turnOpen = false
        setUserSpeaking(false)
        clearGoAway()
        audioEngine.flushPlayback()
        playbackSpeaking.onInterrupted()
        try {
            connectWithInitialQuotaFallback(usePrewarm = false)
            phase = Phase.LIVE
            flushNoticesIfNeeded()
        } catch (e: Exception) {
            val message = e.message ?: "Gemini Live reconnect failed"
            if ((e as? VoiceLiveHttpException)?.code.isVoiceLiveLimit()) {
                handlers.onLimitError(message)
            } else {
                handlers.onError(message, true)
            }
            finish(message)
        } finally {
            reconnecting = false
        }
    }

    private suspend fun reconnect(
        @Suppress("UNUSED_PARAMETER") reason: String,
    ) {
        if (reconnecting || isAbandoned()) return
        reconnecting = true
        phase = Phase.RECONNECTING
        clearGoAway()
        turnOpen = false
        setUserSpeaking(false)
        audioEngine.flushPlayback()
        playbackSpeaking.onInterrupted()
        try {
            for (attempt in 1..RECONNECT_ATTEMPTS) {
                if (isAbandoned()) return
                val handle = resumeHandle
                try {
                    connectSession(
                        history = if (handle.isBlank()) carryOverHistory() else null,
                        modelOverride = null,
                        resumeHandleOverride = handle.ifBlank { null },
                        usePrewarm = false,
                    )
                    if (isAbandoned()) return
                    phase = Phase.LIVE
                    flushNoticesIfNeeded()
                    return
                } catch (e: Exception) {
                    if ((e as? VoiceLiveHttpException)?.code.isVoiceLiveLimit() && !isAbandoned()) {
                        handlers.onLimitError(e.message.orEmpty())
                        finish("connection_lost")
                        return
                    }
                    if (handle.isNotBlank()) {
                        resumeHandle = ""
                    }
                    if (attempt < RECONNECT_ATTEMPTS && !isAbandoned()) {
                        delay(600L * attempt)
                    }
                }
            }
            if (!isAbandoned()) {
                finish("connection_lost")
            }
        } finally {
            reconnecting = false
        }
    }

    private fun carryOverHistory(): List<VoiceLiveHistoryMessage> {
        val out = mutableListOf<VoiceLiveHistoryMessage>()
        for (fragment in contextWindow()) {
            val role = fragment.speaker.wire
            val last = out.lastOrNull()
            if (last != null && last.role == role) {
                val combined = (last.content.first().text + fragment.text).take(1_200)
                out[out.lastIndex] =
                    last.copy(content = listOf(last.content.first().copy(text = combined)))
            } else {
                val type = if (role == "assistant") "output_text" else "input_text"
                out +=
                    VoiceLiveHistoryMessage(
                        role = role,
                        content = listOf(VoiceLiveHistoryContent(type = type, text = fragment.text.take(1_200))),
                    )
            }
        }
        val cleaned =
            out
                .map { msg ->
                    val text =
                        msg.content
                            .first()
                            .text
                            .replace(Regex("\\s+"), " ")
                            .trim()
                    msg.copy(content = listOf(msg.content.first().copy(text = text)))
                }.filter {
                    it.content
                        .first()
                        .text
                        .isNotEmpty()
                }
        return if (cleaned.isNotEmpty()) cleaned.takeLast(24) else seedHistory
    }

    private fun sendJson(payload: JsonObject) {
        socket?.send(payload.toString())
    }

    private fun classifyClose(
        code: Int,
        rawReason: String,
    ): CloseClassification {
        val reason = rawReason.trim()
        val quota = QUOTA_REGEX.containsMatchIn(reason)
        var message = if (reason.isNotEmpty()) "Gemini closed the call: $reason" else "Gemini closed the call."
        if (quota) {
            message =
                "This Gemini key is out of quota for this model. Pick another Live model or check billing."
        }
        val final =
            quota ||
                code == 1007 ||
                code == 1008 ||
                AUTH_OR_MODEL_REGEX.containsMatchIn(reason)
        return CloseClassification(final = final, quota = quota, message = message)
    }

    private fun dropLateConnection() {
        cleanupTimersAndAudio()
        val ws = socket
        val hs = handshakeSocket
        socket = null
        handshakeSocket = null
        runCatching { ws?.close(1000, "closed") }
        runCatching { hs?.close(1000, "closed") }
    }

    private fun cleanupTimersAndAudio() {
        inputDecision.abandon()
        clearGoAway()
        synchronized(stateLock) {
            noticeJob?.cancel()
            noticeJob = null
            userSpeakingJob?.cancel()
            userSpeakingJob = null
            pendingNotices.clear()
        }
        userSpeaking = false
        turnOpen = false
        playbackSpeaking.onClosed()
        // A transport is used for one call. Without this, its output stream and playback thread outlive the call.
        audioEngine.close()
    }

    private fun finish(reason: String) {
        if (!finalized.compareAndSet(false, true)) return
        phase = Phase.CLOSED
        val usageSeconds = if (startedAtMs > 0L) (nowMs() - startedAtMs) / 1_000L else null
        val ws = socket
        val hs = handshakeSocket
        socket = null
        handshakeSocket = null
        cleanupTimersAndAudio()
        runCatching { ws?.close(1000, "closed") }
        runCatching { hs?.close(1000, "closed") }
        handlers.onClosed(reason, usageSeconds)
    }

    companion object {
        const val INPUT_SAMPLE_RATE = 16_000
        const val OUTPUT_SAMPLE_RATE = 24_000
        const val SETUP_TIMEOUT_MS = 15_000L
        const val RECONNECT_ATTEMPTS = 4
        const val GO_AWAY_FALLBACK_MS = 4_000L
        const val USER_SPEAKING_IDLE_MS = 2_500L
        const val NOTICE_USER_WAIT_MAX_MS = 8_000L
        const val NOTICE_REPLY_START_MAX_MS = 3_000L
        const val NOTICE_RETRY_MS = 500L
        const val FALLBACK_MODEL = "gemini-2.5-flash-native-audio-latest"

        private const val STALE_RESULT_NOTE =
            "Stop reading that result: it was produced before the user's latest change and does not include it. " +
                "Never say it was updated. The updated result follows when Hermes finishes."

        private val QUOTA_REGEX = Regex("quota|rate limit|resource.?exhausted|billing", RegexOption.IGNORE_CASE)
        private val AUTH_OR_MODEL_REGEX =
            Regex("api key|unauthenticated|permission|invalid|not found|not supported", RegexOption.IGNORE_CASE)

        fun defaultWebSocketClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(0, TimeUnit.MILLISECONDS)
                .build()
    }
}
