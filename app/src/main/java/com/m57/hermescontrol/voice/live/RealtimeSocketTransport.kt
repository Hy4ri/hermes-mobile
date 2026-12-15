package com.m57.hermescontrol.voice.live

import com.m57.hermescontrol.data.local.DataScope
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared OpenAI-Realtime-shaped WebSocket transport for Grok Voice (`grok-live`) and ElevenLabs
 * Realtime (`elevenlabs-live`).
 *
 * Mirrors `apps/desktop/src/lib/realtime-socket-live.ts`: subprotocol auth, verbatim server-built
 * `session_update`, serialized outbound response turns, completed tool-call delegation, idle
 * keep-alive, and barge-in truncation (`conversation.item.truncate` + `onTranscriptCut`).
 */
class RealtimeSocketTransport(
    private val engine: VoiceLiveMode,
    private val scope: DataScope,
    private val grantCache: VoiceLiveGrantCache?,
    private val mintSession: suspend (VoiceLiveSessionRequest) -> NetworkResult<VoiceLiveSessionResponse>,
    private val audioEngine: LiveAudioEngine,
    private val handlers: VoiceLiveHandlers,
    private val okHttpClient: OkHttpClient = defaultWebSocketClient(),
    private val coroutineScope: CoroutineScope,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val connectTimeoutMs: Long = CONNECT_TIMEOUT_MS,
    private val keepAliveOverrideMs: Long? = null,
) : VoiceLiveTransport {
    constructor(
        engine: VoiceLiveMode,
        scope: DataScope,
        repository: VoiceLiveRepository,
        grantCache: VoiceLiveGrantCache?,
        audioEngine: LiveAudioEngine,
        handlers: VoiceLiveHandlers,
        coroutineScope: CoroutineScope,
        okHttpClient: OkHttpClient = defaultWebSocketClient(),
    ) : this(
        engine = engine,
        scope = scope,
        grantCache = grantCache,
        mintSession = { req ->
            repository.createSession(
                engine = engine,
                history = req.history.orEmpty(),
                model = req.model,
                voice = req.voice,
                scope = scope,
            )
        },
        audioEngine = audioEngine,
        handlers = handlers,
        okHttpClient = okHttpClient,
        coroutineScope = coroutineScope,
    )

    private data class QueuedTurn(
        val relayed: Boolean,
        val run: () -> Unit,
    )

    private data class SpokenItem(
        var text: String = "",
        var audioMs: Long = 0L,
        var contentIndex: Int = 0,
    )

    private val vendor: RealtimeSocketVendor = RealtimeSocketVendors.forEngine(engine)
    private val json = Json { ignoreUnknownKeys = true }
    private val stateLock = Any()
    private val finalized = AtomicBoolean(false)

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var configured: Boolean = false

    @Volatile
    private var muted: Boolean = false

    @Volatile
    private var startedAtMs: Long = 0L

    @Volatile
    private var lastSentAtMs: Long = 0L

    @Volatile
    private var userWordsPending: Boolean = false

    @Volatile
    private var userSpeechAtMs: Long = 0L

    @Volatile
    private var greeting: String = ""

    @Volatile
    override var sessionId: String? = null

    @Volatile
    override var activeDelegationId: String? = null

    private var keepAliveJob: Job? = null
    private var responseInFlight: Boolean = false
    private var activeResponseRelayed: Boolean = false
    private var activeResponseWords: Int = 0
    private var activeSpokenItemId: String? = null
    private val turnQueue = ArrayDeque<QueuedTurn>()
    private val pendingFrames = ArrayDeque<String>()
    private val transcript = ArrayList<LiveTranscriptFragment>()
    private val spokenItems = LinkedHashMap<String, SpokenItem>()
    private val dispatchedToolCalls = HashSet<String>()

    override val connected: Boolean
        get() = configured && socket != null

    override fun contextWindow(): List<LiveTranscriptFragment> {
        val snapshot = synchronized(stateLock) { transcript.toList() }
        return LiveVoicePromptBuilder.contextWindow(snapshot)
    }

    override fun userWordsSettled(): Boolean = !userWordsPending

    override suspend fun start(history: List<VoiceLiveHistoryMessage>) {
        check(socket == null && startedAtMs == 0L) { "${vendor.label} session already started" }
        startedAtMs = nowMs()

        try {
            val minted = mintForConnect(history)
            if (finalized.get()) {
                teardown()
                return
            }

            val url = minted.url ?: minted.wsUrl
            val token = minted.token
            val sessionUpdate = minted.sessionUpdate as? JsonObject
            if (url.isNullOrBlank() || token.isNullOrBlank() || sessionUpdate == null) {
                throw IOException("${vendor.label} session creation failed")
            }

            greeting = minted.greeting?.trim().orEmpty()
            sessionId = "${engine.wire}_$startedAtMs"
            minted.authFallback?.let { handlers.onAuthFallback(it) }

            startMicCapture()
            openSocket(url, token, sessionUpdate)
        } catch (e: Exception) {
            teardown()
            if (finalized.get()) return
            throw e
        }
    }

    override fun think(
        delegationId: String?,
        content: String,
    ) {
        val text = content.replace(Regex("\\s+"), " ").trim()
        if (text.isNotEmpty()) {
            sendJson(vendor.noteItem("[Task status] $text"))
        }
    }

    override fun speak(
        delegationId: String?,
        content: String,
    ) {
        for (chunk in VoiceLiveInstructions.chunkForCommentary(content)) {
            enqueueTurn(relayed = true) {
                for (event in vendor.sayEvents(chunk)) {
                    sendJson(event)
                }
            }
        }
    }

    override fun progress(
        delegationId: String?,
        note: String?,
    ) {
        askSystem(VoiceLiveInstructions.progressInstruction(note))
    }

    override fun wrapUp(
        delegationId: String?,
        fullAnswer: String,
        remainingItems: Int,
    ) {
        askSystem(VoiceLiveInstructions.wrapUpInstruction(fullAnswer, remainingItems))
    }

    override fun instruct(content: String) {
        askSystem(content)
    }

    override fun dropQueuedSpeech() {
        synchronized(stateLock) {
            val iter = turnQueue.iterator()
            while (iter.hasNext()) {
                if (iter.next().relayed) iter.remove()
            }
        }
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        audioEngine.setMuted(muted)
    }

    override fun close() {
        finish("close_requested")
    }

    private fun askSystem(content: String) {
        val text = content.replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty()) return
        enqueueTurn(relayed = false) {
            sendJson(vendor.noteItem("[System] $text"))
            sendJson(buildJsonObject { put("type", "response.create") })
        }
    }

    private fun enqueueTurn(
        relayed: Boolean,
        run: () -> Unit,
    ) {
        if (finalized.get()) return
        val runNow: Boolean
        synchronized(stateLock) {
            if (!responseInFlight && turnQueue.isEmpty()) {
                responseInFlight = true
                activeResponseRelayed = relayed
                activeResponseWords = 0
                runNow = true
            } else {
                turnQueue.addLast(QueuedTurn(relayed = relayed, run = run))
                runNow = false
            }
        }
        if (runNow) run()
    }

    private fun drainNextTurn() {
        val next: QueuedTurn?
        synchronized(stateLock) {
            if (responseInFlight) return
            next = turnQueue.removeFirstOrNull()
            if (next != null) {
                responseInFlight = true
                activeResponseRelayed = next.relayed
                activeResponseWords = 0
            }
        }
        next?.run?.invoke()
    }

    private suspend fun mintForConnect(history: List<VoiceLiveHistoryMessage>): VoiceLiveSessionResponse {
        val result =
            if (grantCache != null) {
                grantCache.take(scope, engine, history)
            } else {
                mintSession(
                    VoiceLiveSessionRequest(
                        engine = engine.wire,
                        history = history.ifEmpty { null },
                    ),
                )
            }
        return when (result) {
            is NetworkResult.Success -> result.data
            is NetworkResult.Failure -> throw IOException(result.error.message)
        }
    }

    private suspend fun openSocket(
        url: String,
        token: String,
        sessionUpdate: JsonObject,
    ) {
        val opened = CompletableDeferred<Unit>()
        val protocols = vendor.protocols(token)
        val reqBuilder = Request.Builder().url(url)
        if (protocols.isNotEmpty()) {
            reqBuilder.header("Sec-WebSocket-Protocol", protocols.joinToString(", "))
        }

        val ws =
            okHttpClient.newWebSocket(
                reqBuilder.build(),
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        socket = webSocket
                        sendJson(sessionUpdate)
                        startKeepAlive()
                        flushPendingFrames()
                        opened.complete(Unit)
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        handleRaw(text)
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
                        if (!opened.isCompleted) {
                            opened.completeExceptionally(
                                IOException(reason.ifBlank { "${vendor.label} closed during connect ($code)" }),
                            )
                        } else if (!finalized.get()) {
                            val elapsed = if (startedAtMs > 0L) nowMs() - startedAtMs else 0L
                            finish(RealtimeSocketVendors.closeReason(code, elapsed, vendor.sessionLimitMs))
                        }
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        if (!opened.isCompleted) {
                            opened.completeExceptionally(
                                IOException(t.message ?: "Could not connect to ${vendor.label}.", t),
                            )
                        } else if (!finalized.get()) {
                            handlers.onError(t.message ?: "${vendor.label} connection failed", true)
                            finish("connection_lost")
                        }
                    }
                },
            )
        socket = ws

        try {
            withTimeout(connectTimeoutMs) { opened.await() }
        } catch (e: Exception) {
            runCatching { ws.close(1000, "connect_failed") }
            throw e
        }
    }

    private fun startMicCapture() {
        audioEngine.startCapture(
            targetSampleRate = vendor.inputSampleRate,
            onChunk = { pcmBytes ->
                if (!muted && !finalized.get()) {
                    val b64 = LivePcmCodec.pcm16ToBase64(pcmBytes)
                    val ws = socket
                    if (ws != null) {
                        sendJson(
                            buildJsonObject {
                                put("type", "input_audio_buffer.append")
                                put("audio", b64)
                            },
                        )
                    } else {
                        synchronized(stateLock) {
                            if (pendingFrames.size < PENDING_FRAME_LIMIT) {
                                pendingFrames.addLast(b64)
                            }
                        }
                    }
                }
            },
            onMicLevel = { level -> handlers.onMicLevel(level) },
        )
    }

    private fun flushPendingFrames() {
        val frames =
            synchronized(stateLock) {
                pendingFrames.toList().also { pendingFrames.clear() }
            }
        for (frame in frames) {
            sendJson(
                buildJsonObject {
                    put("type", "input_audio_buffer.append")
                    put("audio", frame)
                },
            )
        }
    }

    private fun startKeepAlive() {
        val intervalMs = vendor.keepAliveMs ?: return
        val checkIntervalMs = keepAliveOverrideMs ?: minOf(intervalMs / 2, 15_000L)
        keepAliveJob?.cancel()
        keepAliveJob =
            coroutineScope.launch {
                while (isActive && !finalized.get()) {
                    delay(checkIntervalMs)
                    if (finalized.get()) break
                    val idle = nowMs() - lastSentAtMs
                    if (idle >= intervalMs) {
                        sendJson(
                            buildJsonObject {
                                put("type", "input_audio_buffer.append")
                                put("audio", "")
                            },
                        )
                    }
                }
            }
    }

    private fun handleRaw(raw: String) {
        val event = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val type = event["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
        when (type) {
            "session.updated" -> {
                onConfigured()
            }

            "input_audio_transcription.updated" -> {
                event["transcript"]?.jsonPrimitive?.contentOrNull?.let { handlers.onUserHearing(it) }
            }

            "conversation.item.input_audio_transcription.completed",
            "input_audio_transcription.completed",
            -> {
                val status = event["status"]?.jsonPrimitive?.contentOrNull
                if (status != "in_progress") {
                    userWordsPending = false
                    val text = event["transcript"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val itemId = event["item_id"]?.jsonPrimitive?.contentOrNull
                    pushTranscript(
                        speaker = LiveSpeaker.USER,
                        text = text,
                        item = itemId,
                        startMs = if (userSpeechAtMs > 0L) userSpeechAtMs else nowMs(),
                    )
                }
            }

            "input_audio_buffer.speech_started" -> {
                onUserSpeechStarted()
            }

            "input_audio_buffer.speech_stopped" -> {
                handlers.onUserSpeaking(false)
            }

            "response.created" -> {
                synchronized(stateLock) {
                    responseInFlight = true
                    activeResponseWords = 0
                }
            }

            "response.audio.delta",
            "response.output_audio.delta",
            -> {
                onAudioDelta(event)
            }

            "response.audio_transcript.delta",
            "response.output_audio_transcript.delta",
            -> {
                onAssistantTranscriptDelta(event)
            }

            "response.function_call_arguments.done" -> {
                dispatchToolCall(
                    callId = event["call_id"]?.jsonPrimitive?.contentOrNull,
                    name = event["name"]?.jsonPrimitive?.contentOrNull,
                    arguments = event["arguments"]?.jsonPrimitive?.contentOrNull,
                )
            }

            "response.output_item.done" -> {
                val item = event["item"] as? JsonObject
                if (item?.get("type")?.jsonPrimitive?.contentOrNull == "function_call") {
                    dispatchToolCall(
                        callId = item["call_id"]?.jsonPrimitive?.contentOrNull,
                        name = item["name"]?.jsonPrimitive?.contentOrNull,
                        arguments = item["arguments"]?.jsonPrimitive?.contentOrNull,
                    )
                }
            }

            "response.done" -> {
                onResponseDone(event)
            }

            "error" -> {
                handlers.onError(extractErrorText(event), false)
            }
        }
    }

    private fun onConfigured() {
        if (configured) return
        configured = true
        val greet = greeting
        if (greet.isNotEmpty()) {
            enqueueTurn(relayed = false) {
                for (event in vendor.sayEvents(greet)) {
                    sendJson(event)
                }
            }
        }
    }

    private fun onUserSpeechStarted() {
        userWordsPending = true
        userSpeechAtMs = nowMs()

        val heardMs = audioEngine.playback.heardMs
        audioEngine.flushPlayback()
        handlers.onSpeakingChange(false)

        val itemId: String?
        val spoken: SpokenItem?
        synchronized(stateLock) {
            itemId = activeSpokenItemId
            spoken = itemId?.let { spokenItems[it]?.copy() }
            activeSpokenItemId = null
        }

        if (itemId != null && spoken != null && spoken.audioMs > 0L) {
            sendJson(
                buildJsonObject {
                    put("type", "conversation.item.truncate")
                    put("item_id", itemId)
                    put("content_index", spoken.contentIndex)
                    put("audio_end_ms", heardMs)
                },
            )
            handlers.onTranscriptCut(
                itemId,
                LiveVoicePromptBuilder.heardPrefix(spoken.text, heardMs, spoken.audioMs),
            )
        }
        handlers.onUserSpeaking(true)
    }

    private fun onAudioDelta(event: JsonObject) {
        val b64 =
            event["delta"]?.jsonPrimitive?.contentOrNull
                ?: event["audio"]?.jsonPrimitive?.contentOrNull
                ?: return
        if (b64.isEmpty()) return
        val bytes = runCatching { LivePcmCodec.pcm16FromBase64(b64) }.getOrNull() ?: return
        val itemId = event["item_id"]?.jsonPrimitive?.contentOrNull
        val contentIndex = event["content_index"]?.jsonPrimitive?.intOrNull ?: 0
        if (!itemId.isNullOrBlank()) {
            val durMs = LivePcmCodec.pcm16DurationMs(bytes.size)
            synchronized(stateLock) {
                val entry = getOrCreateSpokenItemLocked(itemId)
                entry.audioMs += durMs
                entry.contentIndex = contentIndex
                activeSpokenItemId = itemId
            }
        }
        handlers.onSpeakingChange(true)
        audioEngine.enqueuePlayback(bytes) { level ->
            handlers.onAssistantLevel(level)
        }
    }

    private fun onAssistantTranscriptDelta(event: JsonObject) {
        val delta = event["delta"]?.jsonPrimitive?.contentOrNull ?: return
        if (delta.isEmpty()) return
        val itemId = event["item_id"]?.jsonPrimitive?.contentOrNull
        val isRelayed: Boolean
        synchronized(stateLock) {
            activeResponseWords += delta.trim().split(Regex("\\s+")).count { it.isNotBlank() }
            isRelayed = activeResponseRelayed
            if (!itemId.isNullOrBlank()) {
                val entry = getOrCreateSpokenItemLocked(itemId)
                entry.text += delta
                activeSpokenItemId = itemId
            }
        }
        pushTranscript(
            speaker = LiveSpeaker.ASSISTANT,
            text = delta,
            item = itemId,
            relayed = isRelayed,
        )
    }

    private fun onResponseDone(event: JsonObject) {
        val response = event["response"] as? JsonObject
        val status =
            response
                ?.get("status")
                ?.jsonPrimitive
                ?.contentOrNull
                .orEmpty()
        if (status == "completed" || status.isEmpty()) {
            response?.get("output")?.jsonArray?.forEach { el ->
                val item = el as? JsonObject ?: return@forEach
                if (item["type"]?.jsonPrimitive?.contentOrNull == "function_call") {
                    dispatchToolCall(
                        callId = item["call_id"]?.jsonPrimitive?.contentOrNull,
                        name = item["name"]?.jsonPrimitive?.contentOrNull,
                        arguments = item["arguments"]?.jsonPrimitive?.contentOrNull,
                    )
                }
            }
        }
        synchronized(stateLock) {
            responseInFlight = false
            activeResponseRelayed = false
        }
        handlers.onSpeakingChange(false)
        drainNextTurn()
    }

    private fun dispatchToolCall(
        callId: String?,
        name: String?,
        arguments: String?,
    ) {
        if (callId.isNullOrBlank() || name.isNullOrBlank()) return
        val first = synchronized(stateLock) { dispatchedToolCalls.add(callId) }
        if (!first) return

        val args =
            arguments
                ?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
        val action: VoiceLiveDelegationAction
        val status: String
        val request: String?
        when (name) {
            "ask_hermes" -> {
                action = VoiceLiveDelegationAction.ASK
                status = "working"
                request =
                    args
                        ?.get("request")
                        ?.jsonPrimitive
                        ?.contentOrNull
                        ?.trim()
                        ?.ifEmpty { null }
            }

            "steer_hermes" -> {
                action = VoiceLiveDelegationAction.STEER
                status = "steered"
                request =
                    args
                        ?.get("message")
                        ?.jsonPrimitive
                        ?.contentOrNull
                        ?.trim()
                        ?.ifEmpty { null }
                        ?: args
                            ?.get("request")
                            ?.jsonPrimitive
                            ?.contentOrNull
                            ?.trim()
                            ?.ifEmpty { null }
            }

            "cancel_hermes" -> {
                action = VoiceLiveDelegationAction.CANCEL
                status = "cancelled"
                request = null
            }

            else -> {
                sendToolOutput(callId, buildJsonObject { put("error", "Unknown tool: $name") })
                return
            }
        }

        val delegationId = if (action == VoiceLiveDelegationAction.ASK) callId else (activeDelegationId ?: callId)
        sendToolOutput(callId, buildJsonObject { put("status", status) })
        if (action == VoiceLiveDelegationAction.ASK) {
            activeDelegationId = callId
        } else if (action == VoiceLiveDelegationAction.CANCEL) {
            activeDelegationId = null
        }

        val wordsSpoken = synchronized(stateLock) { activeResponseWords }
        if (wordsSpoken < SPOKEN_ACK_MIN_WORDS) {
            enqueueTurn(relayed = false) {
                sendJson(buildJsonObject { put("type", "response.create") })
            }
        }

        val snapshot = contextWindow()
        coroutineScope.launch {
            handlers.onDelegation(
                delegationId,
                snapshot,
                VoiceLiveDelegationOptions(request = request, action = action),
            )
        }
    }

    private fun sendToolOutput(
        callId: String,
        output: JsonObject,
    ) {
        sendJson(
            buildJsonObject {
                put("type", "conversation.item.create")
                put(
                    "item",
                    buildJsonObject {
                        put("type", "function_call_output")
                        put("call_id", callId)
                        put("output", output.toString())
                    },
                )
            },
        )
    }

    private fun getOrCreateSpokenItemLocked(itemId: String): SpokenItem {
        val existing = spokenItems[itemId]
        if (existing != null) return existing
        val created = SpokenItem()
        spokenItems[itemId] = created
        while (spokenItems.size > SPOKEN_ITEMS_KEPT) {
            val oldest = spokenItems.keys.firstOrNull() ?: break
            spokenItems.remove(oldest)
        }
        return created
    }

    private fun pushTranscript(
        speaker: LiveSpeaker,
        text: String,
        item: String? = null,
        relayed: Boolean = false,
        startMs: Long = nowMs(),
    ) {
        if (text.isEmpty()) return
        val now = nowMs()
        val fragment =
            LiveTranscriptFragment(
                speaker = speaker,
                text = if (speaker == LiveSpeaker.USER) "$text " else text,
                startMs = startMs,
                endMs = now,
                item = item,
                relayed = relayed,
            )
        synchronized(stateLock) {
            transcript += fragment
            if (transcript.size > 2_000) {
                transcript.subList(0, transcript.size - 1_500).clear()
            }
        }
        handlers.onTranscript(fragment)
    }

    private fun extractErrorText(event: JsonObject): String {
        val errorEl = event["error"]
        if (errorEl is JsonObject) {
            errorEl["message"]?.jsonPrimitive?.contentOrNull?.let { return it }
        }
        return errorEl?.jsonPrimitive?.contentOrNull
            ?: event["message"]?.jsonPrimitive?.contentOrNull
            ?: "${vendor.label} error"
    }

    private fun sendJson(payload: JsonObject) {
        val ws = socket ?: return
        if (ws.send(payload.toString())) {
            lastSentAtMs = nowMs()
        }
    }

    private fun teardown() {
        keepAliveJob?.cancel()
        keepAliveJob = null
        synchronized(stateLock) {
            turnQueue.clear()
            pendingFrames.clear()
            responseInFlight = false
            activeResponseRelayed = false
        }
        audioEngine.stopCapture()
        audioEngine.flushPlayback()
        val ws = socket
        socket = null
        runCatching { ws?.close(1000, "closed") }
    }

    private fun finish(reason: String) {
        if (!finalized.compareAndSet(false, true)) return
        teardown()
        val usageSeconds = if (startedAtMs > 0L) (nowMs() - startedAtMs) / 1_000L else null
        handlers.onClosed(reason, usageSeconds)
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 15_000L
        private const val SPOKEN_ACK_MIN_WORDS = 2
        private const val SPOKEN_ITEMS_KEPT = 8
        private const val PENDING_FRAME_LIMIT = 40

        fun defaultWebSocketClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(0, TimeUnit.MILLISECONDS)
                .build()
    }
}
