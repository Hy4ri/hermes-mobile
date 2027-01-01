package com.m57.hermescontrol.voice.live

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.voice.audio.LiveAudioEngine
import com.m57.hermescontrol.voice.audio.LivePcmCodec
import com.m57.hermescontrol.voice.audio.PlaybackBargeInTracker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class RealtimeSocketTransportTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private lateinit var scope: CoroutineScope
    private val json = Json { ignoreUnknownKeys = true }
    private val dataScope =
        DataScope(
            connectionProfileId = "default",
            baseUrl = "https://hermes.example.test",
            activeProfileId = "default",
        )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        server.shutdown()
    }

    @Test
    fun `grok connects with xai subprotocol, streams 16k audio, force_message speak, and system think`() =
        runBlocking {
            val serverFrames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(serverFrames, serverSocket, subprotocol = "xai-client-secret.grok-tok"))

            val wsUrl = server.url("/grok/realtime").toString().replace("http://", "ws://")
            val sessionUpdate =
                buildJsonObject {
                    put("type", "session.update")
                    put("session", buildJsonObject { put("voice", "Ara") })
                }
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val transport =
                RealtimeSocketTransport(
                    engine = VoiceLiveMode.GROK_LIVE,
                    scope = dataScope,
                    grantCache = null,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "grok-live",
                                token = "grok-tok",
                                url = wsUrl,
                                sessionUpdate = sessionUpdate,
                                greeting = "Hey from Grok",
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                )

            transport.start(emptyList())
            val req = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("xai-client-secret.grok-tok", req.getHeader("Sec-WebSocket-Protocol"))

            val firstFrame = json.parseToJsonElement(requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))).jsonObject
            assertEquals("session.update", firstFrame["type"]!!.jsonPrimitive.content)
            assertEquals(16_000, audio.captureRate)

            // Confirm session.updated -> greeting is spoken via force_message.
            val sock = withTimeout(5_000) { serverSocket.await() }
            sock.send("""{"type":"session.updated"}""")
            val greetFrame = json.parseToJsonElement(requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))).jsonObject
            assertEquals("conversation.item.create", greetFrame["type"]!!.jsonPrimitive.content)
            val greetItem = greetFrame["item"]!!.jsonObject
            assertEquals("force_message", greetItem["type"]!!.jsonPrimitive.content)
            assertTrue(greetItem["interruptible"]!!.jsonPrimitive.boolean)
            assertEquals(
                "Hey from Grok",
                greetItem["content"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content,
            )

            // Finish greeting turn so next speak() can run.
            sock.send("""{"type":"response.created","response":{"id":"r0"}}""")
            sock.send("""{"type":"response.done","response":{"id":"r0","status":"completed","output":[]}}""")

            // Mic audio streams as input_audio_buffer.append.
            val micPcm = LivePcmCodec.encodePcm16Le(shortArrayOf(1200, -1200))
            audio.emitMic(micPcm, 0.3f)
            val audioFrame = json.parseToJsonElement(requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))).jsonObject
            assertEquals("input_audio_buffer.append", audioFrame["type"]!!.jsonPrimitive.content)
            assertEquals(LivePcmCodec.pcm16ToBase64(micPcm), audioFrame["audio"]!!.jsonPrimitive.content)

            // Interim hypothesis -> onUserHearing.
            sock.send("""{"type":"input_audio_transcription.updated","transcript":"check weather"}""")
            waitUntil { handlers.userHearings.contains("check weather") }

            // think() -> role = "system" conversation.item.create.
            transport.think("d1", "fetching forecast")
            val thinkFrame = json.parseToJsonElement(requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))).jsonObject
            assertEquals("system", thinkFrame["item"]!!.jsonObject["role"]!!.jsonPrimitive.content)
            assertTrue(
                thinkFrame["item"]!!
                    .jsonObject["content"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content
                    .contains("[Task status] fetching forecast"),
            )

            // speak() -> force_message.
            transport.speak("d1", "Sunny and warm.")
            val speakFrame = json.parseToJsonElement(requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))).jsonObject
            assertEquals("force_message", speakFrame["item"]!!.jsonObject["type"]!!.jsonPrimitive.content)

            assertEquals("The output must stay open during the call", 0, audio.closeCount.get())
            transport.close()
            assertEquals("Ending the call must release the output", 1, audio.closeCount.get())
        }

    @Test
    fun `elevenlabs uses dual subprotocol, 24k audio, system-tagged turns, keep-alive, and session_limit`() =
        runBlocking {
            val serverFrames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(serverFrames, serverSocket, subprotocol = "realtime"))

            val wsUrl = server.url("/eleven/realtime").toString().replace("http://", "ws://")
            val clock = AtomicLong(1_000L)
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val transport =
                RealtimeSocketTransport(
                    engine = VoiceLiveMode.ELEVENLABS_LIVE,
                    scope = dataScope,
                    grantCache = null,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "elevenlabs-live",
                                token = "el-tok",
                                url = wsUrl,
                                sessionUpdate = buildJsonObject { put("type", "session.update") },
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                    nowMs = { clock.get() },
                    keepAliveOverrideMs = 40L,
                )

            transport.start(emptyList())
            val req = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals(
                "realtime, openai-insecure-api-key.el-tok",
                req.getHeader("Sec-WebSocket-Protocol"),
            )
            assertEquals(24_000, audio.captureRate)

            // Drain session.update
            requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))
            val sock = withTimeout(5_000) { serverSocket.await() }
            sock.send("""{"type":"session.updated"}""")
            waitUntil { transport.connected }

            // think() -> <system>-tagged role=user item.
            transport.think("d1", "running search")
            val thinkFrame = json.parseToJsonElement(requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))).jsonObject
            val thinkItem = thinkFrame["item"]!!.jsonObject
            assertEquals("user", thinkItem["role"]!!.jsonPrimitive.content)
            val thinkText =
                thinkItem["content"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content
            assertTrue(thinkText.startsWith("<system>") && thinkText.endsWith("</system>"))

            // speak() -> <system>-tagged user item + response.create.
            transport.speak("d1", "Done searching.")
            val sayItemFrame =
                json
                    .parseToJsonElement(
                        requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS)),
                    ).jsonObject
            val sayTriggerFrame =
                json
                    .parseToJsonElement(
                        requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS)),
                    ).jsonObject
            assertEquals("conversation.item.create", sayItemFrame["type"]!!.jsonPrimitive.content)
            assertEquals("user", sayItemFrame["item"]!!.jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("response.create", sayTriggerFrame["type"]!!.jsonPrimitive.content)

            // Idle keep-alive sends empty input_audio_buffer.append.
            clock.addAndGet(50_000L)
            var keepAliveSeen = false
            val deadline = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < deadline && !keepAliveSeen) {
                val frameText = serverFrames.poll(100, TimeUnit.MILLISECONDS) ?: continue
                val obj = json.parseToJsonElement(frameText).jsonObject
                if (obj["type"]?.jsonPrimitive?.content == "input_audio_buffer.append" &&
                    obj["audio"]?.jsonPrimitive?.content == ""
                ) {
                    keepAliveSeen = true
                }
            }
            assertTrue("Expected empty keep-alive append", keepAliveSeen)

            // Close near 600s cap -> reason = "session_limit".
            clock.set(1_000L + 598_000L)
            sock.close(1000, "max_duration_seconds")
            waitUntil { handlers.closed.isNotEmpty() }
            assertEquals("session_limit", handlers.closed.first().first)
        }

    @Test
    fun `serializes turns, drops queued speech, delegates completed tool calls, and truncates on barge-in`() =
        runBlocking {
            val serverFrames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(serverFrames, serverSocket, subprotocol = "xai-client-secret.tok"))

            val wsUrl = server.url("/grok/realtime").toString().replace("http://", "ws://")
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val transport =
                RealtimeSocketTransport(
                    engine = VoiceLiveMode.GROK_LIVE,
                    scope = dataScope,
                    grantCache = null,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "grok-live",
                                token = "tok",
                                url = wsUrl,
                                sessionUpdate = buildJsonObject { put("type", "session.update") },
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                )

            transport.start(emptyList())
            requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS)) // session.update
            val sock = withTimeout(5_000) { serverSocket.await() }
            sock.send("""{"type":"session.updated"}""")
            waitUntil { transport.connected }

            // Queue two speak() calls: only the first goes out before response.done; dropQueuedSpeech drops the second.
            transport.speak("d1", "First sentence.")
            transport.speak("d1", "Second sentence.")
            val firstSay = requireNotNull(serverFrames.poll(3, TimeUnit.SECONDS))
            assertTrue(firstSay.contains("First sentence."))
            assertEquals(null, serverFrames.poll(60, TimeUnit.MILLISECONDS))

            transport.dropQueuedSpeech()
            sock.send("""{"type":"response.created","response":{"id":"resp-1"}}""")
            sock.send("""{"type":"response.done","response":{"id":"resp-1","status":"completed","output":[]}}""")
            assertEquals(null, serverFrames.poll(60, TimeUnit.MILLISECONDS))

            // Completed function call -> onDelegation + function_call_output.
            sock.send(
                buildJsonObject {
                    put("type", "response.function_call_arguments.done")
                    put("response_id", "resp-2")
                    put("call_id", "fc-1")
                    put("name", "ask_hermes")
                    put("arguments", """{"request":"check train times"}""")
                }.toString(),
            )
            val toolOut = json.parseToJsonElement(requireNotNull(serverFrames.poll(3, TimeUnit.SECONDS))).jsonObject
            assertEquals("function_call_output", toolOut["item"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("fc-1", toolOut["item"]!!.jsonObject["call_id"]!!.jsonPrimitive.content)
            assertTrue(handlers.delegations.isEmpty())
            sock.send(
                """{"type":"input_audio_transcription.completed","item_id":"u1","transcript":"check train times"}""",
            )
            waitUntil { handlers.delegations.size == 1 }
            assertEquals("fc-1", handlers.delegations[0].id)
            assertEquals(VoiceLiveDelegationAction.ASK, handlers.delegations[0].options?.action)
            assertEquals("check train times", handlers.delegations[0].options?.request)

            // Assistant plays 1000ms audio + transcript, user heard 500ms, then speech_started -> flush + onTranscriptCut.
            val oneSecondPcm = ByteArray(48_000) // 1000ms at 24 kHz mono PCM16
            val b64 = LivePcmCodec.pcm16ToBase64(oneSecondPcm)
            sock.send("""{"type":"response.audio.delta","item_id":"item-a","content_index":0,"delta":"$b64"}""")
            sock.send("""{"type":"response.audio_transcript.delta","item_id":"item-a","delta":"one two three four"}""")
            waitUntil { audio.enqueuedChunks.isNotEmpty() }
            audio.playback.advancePlayedMs(500L)

            sock.send("""{"type":"input_audio_buffer.speech_started"}""")
            waitUntil { handlers.transcriptCuts.isNotEmpty() }
            assertTrue(audio.flushCount.get() >= 1)
            assertEquals("item-a" to "one two", handlers.transcriptCuts.first())

            // Verify conversation.item.truncate was sent.
            var sawTruncate = false
            val deadline = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < deadline && !sawTruncate) {
                val frame = serverFrames.poll(100, TimeUnit.MILLISECONDS) ?: continue
                if (frame.contains("conversation.item.truncate") && frame.contains("item-a")) {
                    sawTruncate = true
                }
            }
            assertTrue("Expected conversation.item.truncate", sawTruncate)

            transport.close()
        }

    @Test
    fun `stays speaking until playback runs out, and silence does not mute the mic`() =
        runBlocking {
            val serverFrames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(serverFrames, serverSocket, subprotocol = "xai-client-secret.tok"))
            val wsUrl = server.url("/grok/realtime").toString().replace("http://", "ws://")
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val transport =
                RealtimeSocketTransport(
                    engine = VoiceLiveMode.GROK_LIVE,
                    scope = dataScope,
                    grantCache = null,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "grok-live",
                                token = "tok",
                                url = wsUrl,
                                sessionUpdate = buildJsonObject { put("type", "session.update") },
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                )

            assertFalse(audio.voiceSilenced)
            transport.setVoiceSilenced(true)
            transport.start(emptyList())
            requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))
            val sock = withTimeout(5_000) { serverSocket.await() }
            assertTrue(audio.voiceSilenced)
            assertFalse(audio.micMuted)

            sock.send("""{"type":"response.done","response":{"id":"empty","status":"completed","output":[]}}""")
            Thread.sleep(40)
            assertTrue(handlers.speakingChanges.isEmpty())

            val micPcm = LivePcmCodec.encodePcm16Le(shortArrayOf(1200, -1200))
            audio.emitMic(micPcm, 0.3f)
            val micFrame = requireNotNull(serverFrames.poll(3, TimeUnit.SECONDS))
            assertTrue(micFrame.contains("input_audio_buffer.append"))
            assertFalse(audio.micMuted)

            val pcm = ByteArray(200 * 48)
            val b64 = LivePcmCodec.pcm16ToBase64(pcm)
            sock.send("""{"type":"response.audio.delta","item_id":"item-a","content_index":0,"delta":"$b64"}""")
            waitUntil { audio.enqueuedChunks.isNotEmpty() }
            assertEquals(pcm.toList(), audio.enqueuedChunks.first().toList())
            waitUntil { handlers.speakingChanges.lastOrNull() == true }

            sock.send("""{"type":"response.done","response":{"id":"r1","status":"completed","output":[]}}""")
            Thread.sleep(40)
            assertEquals(true, handlers.speakingChanges.last())
            audio.playPartialMs(80)
            assertEquals(80L, audio.playback.heardMs)
            assertEquals(true, handlers.speakingChanges.last())
            assertTrue(audio.voiceSilenced)

            audio.playOutAll()
            waitUntil { handlers.speakingChanges.lastOrNull() == false }

            sock.send("""{"type":"response.audio.delta","item_id":"item-b","content_index":0,"delta":"$b64"}""")
            waitUntil { handlers.speakingChanges.lastOrNull() == true }
            transport.setMuted(true)
            assertTrue(audio.micMuted)
            assertTrue(audio.voiceSilenced)
            assertEquals(true, handlers.speakingChanges.last())

            sock.send("""{"type":"input_audio_buffer.speech_started"}""")
            waitUntil { handlers.speakingChanges.lastOrNull() == false }
            assertTrue(audio.flushCount.get() >= 1)

            sock.send("""{"type":"response.done","response":{"id":"r2","status":"completed","output":[]}}""")
            Thread.sleep(40)
            assertEquals(false, handlers.speakingChanges.last())

            sock.send("""{"type":"response.audio.delta","item_id":"item-c","content_index":0,"delta":"$b64"}""")
            waitUntil { handlers.speakingChanges.lastOrNull() == true }
            transport.close()
            waitUntil { handlers.speakingChanges.lastOrNull() == false }

            val fresh = FakeLiveAudioEngine()
            assertFalse(fresh.voiceSilenced)
        }

    @Test
    fun `playback starting during input is flagged after speech stops and audio drains`() =
        runBlocking {
            val serverFrames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(serverFrames, serverSocket, subprotocol = "xai-client-secret.tok"))
            val clock = AtomicLong(1_000L)
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val wsUrl = server.url("/grok/realtime").toString().replace("http://", "ws://")
            val transport =
                RealtimeSocketTransport(
                    engine = VoiceLiveMode.GROK_LIVE,
                    scope = dataScope,
                    grantCache = null,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "grok-live",
                                token = "tok",
                                url = wsUrl,
                                sessionUpdate = buildJsonObject { put("type", "session.update") },
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                    nowMs = { clock.get() },
                )

            transport.start(emptyList())
            try {
                requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))
                val sock = withTimeout(5_000) { serverSocket.await() }
                sock.send("""{"type":"session.updated"}""")
                waitUntil { transport.connected }
                assertTrue(audio.isPlaybackIdle())
                sock.send("""{"type":"input_audio_buffer.speech_started","item_id":"echo"}""")
                waitUntil { handlers.userSpeakingChanges.toList() == listOf(true) }

                val b64 = LivePcmCodec.pcm16ToBase64(ByteArray(200 * 48))
                sock.send("""{"type":"response.audio.delta","delta":"$b64"}""")
                waitUntil { handlers.speakingChanges.toList() == listOf(true) }
                sock.send("""{"type":"input_audio_buffer.speech_stopped","item_id":"echo"}""")
                waitUntil { handlers.userSpeakingChanges.toList() == listOf(true, false) }
                audio.playOutAll()
                waitUntil { handlers.speakingChanges.toList() == listOf(true, false) }
                clock.addAndGet(1_000L)
                sock.completeInput("echo", "Hang up.")
                waitUntil { handlers.finishedInput.isNotEmpty() }
                assertEquals(listOf("Hang up." to true), handlers.finishedInput.toList())

                sock.send("""{"type":"input_audio_buffer.speech_started","item_id":"retry"}""")
                sock.completeInput("retry", "Hang up.")
                waitUntil { handlers.finishedInput.size == 2 }
                assertEquals(listOf("Hang up." to true, "Hang up." to false), handlers.finishedInput.toList())
            } finally {
                transport.close()
            }
        }

    @Test
    fun `ID-less speech start does not accept a completed or abandoned input replay`() =
        runBlocking {
            val frames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(frames, serverSocket, subprotocol = "xai-client-secret.tok"))
            val handlers = RecordingHandlers()
            val transport =
                RealtimeSocketTransport(
                    engine = VoiceLiveMode.GROK_LIVE,
                    scope = dataScope,
                    grantCache = null,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "grok-live",
                                token = "tok",
                                url = server.url("/grok/realtime").toString().replace("http://", "ws://"),
                                sessionUpdate = buildJsonObject { put("type", "session.update") },
                            ),
                        )
                    },
                    audioEngine = FakeLiveAudioEngine(),
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                )
            try {
                transport.start(emptyList())
                requireNotNull(frames.poll(5, TimeUnit.SECONDS))
                val socket = withTimeout(5_000) { serverSocket.await() }
                socket.send("""{"type":"input_audio_buffer.speech_started","item_id":"completed"}""")
                socket.completeInput("completed", "Hermes, mute me.")
                waitUntil { handlers.finishedInput.size == 1 }

                socket.send("""{"type":"input_audio_buffer.speech_started","item_id":"abandoned"}""")
                socket.send("""{"type":"input_audio_buffer.speech_started"}""")
                socket.completeInput("completed", "Hermes, mute me.")
                socket.completeInput("abandoned", "Hermes, hang up.")
                socket.completeInput("fresh", "Check the time.")
                waitUntil { handlers.finishedInput.any { it.first == "Check the time." } }
                assertEquals(
                    listOf("Hermes, mute me." to false, "Check the time." to false),
                    handlers.finishedInput.toList(),
                )
            } finally {
                transport.close()
            }
        }

    private fun WebSocket.completeInput(
        itemId: String,
        text: String,
    ) = send(
        buildJsonObject {
            put("type", "input_audio_transcription.completed")
            put("item_id", itemId)
            put("transcript", text)
        }.toString(),
    )

    private fun wsUpgrade(
        received: LinkedBlockingQueue<String>,
        socketOut: CompletableDeferred<WebSocket>,
        subprotocol: String,
    ): MockResponse =
        MockResponse()
            .setHeader("Sec-WebSocket-Protocol", subprotocol)
            .withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        socketOut.complete(webSocket)
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        received.offer(text)
                    }

                    override fun onClosing(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        webSocket.close(code, reason)
                    }
                },
            )

    private fun waitUntil(
        timeoutMs: Long = 3_000L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(15)
        }
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }

    private class FakeLiveAudioEngine : LiveAudioEngine {
        override val playback = PlaybackBargeInTracker()
        val enqueuedChunks = CopyOnWriteArrayList<ByteArray>()
        val flushCount = AtomicInteger(0)
        val closeCount = AtomicInteger(0)

        @Volatile
        var captureRate: Int = 0

        @Volatile
        var micMuted: Boolean = false

        @Volatile
        private var silenced: Boolean = false

        val voiceSilenced: Boolean get() = silenced

        @Volatile
        private var pendingBytes: Int = 0

        @Volatile
        private var onChunkCallback: ((ByteArray) -> Unit)? = null

        @Volatile
        private var onMicLevelCallback: ((Float) -> Unit)? = null

        @Volatile
        private var idleListener: (() -> Unit)? = null

        override fun startCapture(
            targetSampleRate: Int,
            onChunk: (ByteArray) -> Unit,
            onMicLevel: (Float) -> Unit,
        ) {
            captureRate = targetSampleRate
            onChunkCallback = onChunk
            onMicLevelCallback = onMicLevel
        }

        fun emitMic(
            pcmBytes: ByteArray,
            level: Float,
        ) {
            onChunkCallback?.invoke(pcmBytes)
            onMicLevelCallback?.invoke(level)
        }

        override fun stopCapture() {
            onChunkCallback = null
            onMicLevelCallback = null
        }

        override fun enqueuePlayback(
            pcmBytes: ByteArray,
            onLevel: (Float) -> Unit,
        ) {
            enqueuedChunks += pcmBytes
            if (pcmBytes.isNotEmpty()) pendingBytes += pcmBytes.size
            playback.enqueueMs(LivePcmCodec.pcm16DurationMs(pcmBytes.size))
            onLevel(LivePcmCodec.rmsLevelLe(pcmBytes))
        }

        /** Plays part of the queue without letting it run out. */
        fun playPartialMs(ms: Long) {
            val queued = playback.queuedMs
            check(ms > 0L && ms < queued)
            playback.advancePlayedMs(ms)
            val consume = (pendingBytes.toLong() * ms / queued).toInt().coerceIn(1, pendingBytes - 1)
            pendingBytes -= consume
        }

        fun playOutAll() {
            if (pendingBytes == 0) return
            val remaining = (playback.queuedMs - playback.playedMs).coerceAtLeast(0L)
            if (remaining > 0L) playback.advancePlayedMs(remaining)
            pendingBytes = 0
            idleListener?.invoke()
        }

        override fun flushPlayback() {
            flushCount.incrementAndGet()
            val dropped = pendingBytes > 0
            pendingBytes = 0
            playback.interruptAndReset()
            if (dropped) idleListener?.invoke()
        }

        override fun setMuted(muted: Boolean) {
            this.micMuted = muted
        }

        override fun setVoiceSilenced(silenced: Boolean) {
            this.silenced = silenced
        }

        override fun isPlaybackIdle(): Boolean = pendingBytes == 0

        override fun setPlaybackIdleListener(listener: (() -> Unit)?) {
            idleListener = listener
        }

        override fun close() {
            closeCount.incrementAndGet()
            stopCapture()
        }
    }

    private data class RecordedDelegation(
        val id: String,
        val context: List<LiveTranscriptFragment>,
        val options: VoiceLiveDelegationOptions?,
    )

    private class RecordingHandlers : VoiceLiveHandlers {
        val delegations = CopyOnWriteArrayList<RecordedDelegation>()
        val errors = CopyOnWriteArrayList<Pair<String, Boolean>>()
        val closed = CopyOnWriteArrayList<Pair<String, Long?>>()
        val transcripts = CopyOnWriteArrayList<LiveTranscriptFragment>()
        val userHearings = CopyOnWriteArrayList<String>()
        val transcriptCuts = CopyOnWriteArrayList<Pair<String, String>>()
        val speakingChanges = CopyOnWriteArrayList<Boolean>()
        val userSpeakingChanges = CopyOnWriteArrayList<Boolean>()
        val finishedInput = CopyOnWriteArrayList<Pair<String, Boolean>>()

        override suspend fun onDelegation(
            delegationId: String,
            context: List<LiveTranscriptFragment>,
            options: VoiceLiveDelegationOptions?,
        ) {
            delegations += RecordedDelegation(delegationId, context, options)
        }

        override fun onError(
            message: String,
            fatal: Boolean,
        ) {
            errors += message to fatal
        }

        override fun onClosed(
            reason: String,
            usageSeconds: Long?,
        ) {
            closed += reason to usageSeconds
        }

        override fun onTranscript(fragment: LiveTranscriptFragment) {
            transcripts += fragment
        }

        override fun onUserHearing(text: String) {
            userHearings += text
        }

        override fun onUserUtteranceFinished(
            text: String,
            mayBeEcho: Boolean,
        ): Boolean {
            finishedInput += text to mayBeEcho
            return false
        }

        override fun onUserSpeaking(speaking: Boolean) {
            userSpeakingChanges += speaking
        }

        override fun onTranscriptCut(
            item: String,
            heard: String,
        ) {
            transcriptCuts += item to heard
        }

        override fun onSpeakingChange(speaking: Boolean) {
            speakingChanges += speaking
        }
    }
}
