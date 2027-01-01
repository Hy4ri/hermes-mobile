package com.m57.hermescontrol.voice.live

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveSessionRequest
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.repository.VoiceLiveGrantCache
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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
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

class GeminiLiveTransportTest {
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
    fun `consumes prewarmed grant, sends setup, greets, streams mic audio, and plays model audio`() =
        runBlocking {
            val serverFrames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(serverFrames, serverSocket))

            val wsUrl = server.url("/gemini/ws").toString().replace("http://", "ws://")
            var mintCalls = 0
            val grantCache =
                VoiceLiveGrantCache(
                    mint = { _, _, _ ->
                        mintCalls += 1
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "gemini-live",
                                token = "ephemeral-tok-123",
                                wsUrl = wsUrl,
                                model = "gemini-3.1-flash-live-preview",
                                voice = "Kore",
                                greeting = "Hey there!",
                            ),
                        )
                    },
                )
            grantCache.prewarm(dataScope, VoiceLiveMode.GEMINI_LIVE, emptyList(), this)?.await()
            assertEquals(1, mintCalls)

            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val transport =
                GeminiLiveTransport(
                    scope = dataScope,
                    grantCache = grantCache,
                    mintSession = { error("prewarmed grant should have been consumed") },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                    noticeRetryMs = 20L,
                )

            val startJob =
                CompletableDeferred<Unit>().also { done ->
                    Thread {
                        runCatching { runBlocking { transport.start(emptyList()) } }
                            .onSuccess { done.complete(Unit) }
                            .onFailure { done.completeExceptionally(it) }
                    }.start()
                }

            val setupFrame = requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))
            val setupObj = json.parseToJsonElement(setupFrame).jsonObject
            assertEquals(
                "models/gemini-3.1-flash-live-preview",
                setupObj["setup"]!!.jsonObject["model"]!!.jsonPrimitive.content,
            )

            val recordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertTrue(recordedRequest.path!!.contains("access_token=ephemeral-tok-123"))

            val sock = withTimeout(5_000) { serverSocket.await() }
            sock.send("""{"setupComplete":{}}""")
            withTimeout(5_000) { startJob.await() }

            assertTrue(transport.connected)
            assertEquals(16_000, audio.captureRate)

            // Greeting notice is sent automatically after setupComplete.
            val greetingFrame = requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))
            assertTrue(greetingFrame.contains("Hey there!"))

            // Stream a 16 kHz mic chunk -> realtimeInput.audio frame.
            val micPcm = LivePcmCodec.encodePcm16Le(shortArrayOf(1000, -1000, 500, -500))
            audio.emitMic(micPcm, 0.25f)
            val audioFrame = requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))
            val audioJson =
                json
                    .parseToJsonElement(
                        audioFrame,
                    ).jsonObject["realtimeInput"]!!
                    .jsonObject["audio"]!!
                    .jsonObject
            assertEquals("audio/pcm;rate=16000", audioJson["mimeType"]!!.jsonPrimitive.content)
            assertEquals(LivePcmCodec.pcm16ToBase64(micPcm), audioJson["data"]!!.jsonPrimitive.content)
            assertTrue(handlers.micLevels.contains(0.25f))

            // Receive 24 kHz model PCM audio -> enqueued on audio engine.
            val outPcm = LivePcmCodec.encodePcm16Le(shortArrayOf(2000, 3000))
            val outB64 = LivePcmCodec.pcm16ToBase64(outPcm)
            sock.send(
                """{"serverContent":{"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"$outB64"}}]}}}""",
            )
            waitUntil { audio.enqueuedChunks.isNotEmpty() && handlers.speakingChanges.contains(true) }
            assertEquals(outPcm.toList(), audio.enqueuedChunks.first().toList())
            assertTrue(handlers.speakingChanges.contains(true))

            assertEquals("The output must stay open during the call", 0, audio.closeCount.get())
            transport.close()
            assertEquals("Ending the call must release the output", 1, audio.closeCount.get())
        }

    @Test
    fun `delegates tool calls with silent receipts and flushes on barge-in`() =
        runBlocking {
            val serverFrames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(serverFrames, serverSocket))

            val wsUrl = server.url("/gemini/ws").toString().replace("http://", "ws://")
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val transport =
                GeminiLiveTransport(
                    scope = dataScope,
                    grantCache = null,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "gemini-live",
                                token = "tok",
                                wsUrl = wsUrl,
                                model = "gemini-3.1-flash-live-preview",
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                    noticeRetryMs = 20L,
                )

            val sock = connectAndCompleteSetup(transport, serverFrames, serverSocket)

            // User transcription marks user speaking, so a queued speak() waits until turn/user settles.
            sock.send("""{"serverContent":{"inputTranscription":{"text":"Check Lisbon weather"}}}""")
            waitUntil { handlers.transcripts.any { it.speaker == LiveSpeaker.USER } }

            transport.think("del-1", "checking forecast")
            transport.speak("del-1", "It is sunny in Lisbon.")
            // Still speaking: no notice flushed yet.
            assertEquals(null, serverFrames.poll(60, TimeUnit.MILLISECONDS))

            // Model starts a turn -> user speaking clears; then turn completes -> notices flush!
            sock.send("""{"serverContent":{"turnComplete":true}}""")
            val contextFrame = requireNotNull(serverFrames.poll(3, TimeUnit.SECONDS))
            val speakFrame = requireNotNull(serverFrames.poll(3, TimeUnit.SECONDS))
            assertTrue(contextFrame.contains("clientContent"))
            assertTrue(contextFrame.contains("[Task status] checking forecast"))
            assertTrue(speakFrame.contains("realtimeInput"))
            assertTrue(speakFrame.contains("[Task result] It is sunny in Lisbon."))

            // Tool calls: ask_hermes, steer_hermes, cancel_hermes.
            sock.send(
                """{"toolCall":{"functionCalls":[{"id":"c1","name":"ask_hermes","args":{"request":"check Rome"}}]}}""",
            )
            val askReceipt = json.parseToJsonElement(requireNotNull(serverFrames.poll(3, TimeUnit.SECONDS))).jsonObject
            val askResp = askReceipt["toolResponse"]!!.jsonObject["functionResponses"]!!.jsonArray[0].jsonObject
            assertEquals("c1", askResp["id"]!!.jsonPrimitive.content)
            assertEquals("SILENT", askResp["response"]!!.jsonObject["scheduling"]!!.jsonPrimitive.content)
            assertTrue(handlers.delegations.isEmpty())
            sock.send("""{"serverContent":{"inputTranscription":{"finished":true}}}""")
            waitUntil { handlers.delegations.size == 1 }
            assertEquals(VoiceLiveDelegationAction.ASK, handlers.delegations[0].options?.action)
            assertEquals("check Rome", handlers.delegations[0].options?.request)

            sock.send("""{"serverContent":{"inputTranscription":{"text":"Make it Naples","finished":true}}}""")
            sock.send(
                """{"toolCall":{"functionCalls":[{"id":"c2","name":"steer_hermes","args":{"message":"make it Naples"}}]}}""",
            )
            requireNotNull(serverFrames.poll(3, TimeUnit.SECONDS))
            waitUntil { handlers.delegations.size == 2 }
            assertEquals("c1", handlers.delegations[1].id)
            assertEquals(VoiceLiveDelegationAction.STEER, handlers.delegations[1].options?.action)
            assertEquals("make it Naples", handlers.delegations[1].options?.request)

            sock.send(
                """{"toolCall":{"functionCalls":[{"id":"c3","name":"cancel_hermes","args":{}}]}}""",
            )
            requireNotNull(serverFrames.poll(3, TimeUnit.SECONDS))
            waitUntil { handlers.delegations.size == 3 }
            assertEquals("c1", handlers.delegations[2].id)
            assertEquals(VoiceLiveDelegationAction.CANCEL, handlers.delegations[2].options?.action)

            // Barge-in interrupted -> flushes playback immediately.
            sock.send("""{"serverContent":{"interrupted":true}}""")
            waitUntil { audio.flushCount.get() >= 1 }
            assertTrue(audio.flushCount.get() >= 1)

            transport.close()
        }

    @Test
    fun `final input consumes an early delegation without trusting a partial transcript or a model turn end`() =
        runBlocking {
            val frames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(frames, serverSocket))
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val clock = AtomicInteger(1_000)
            val transport =
                GeminiLiveTransport(
                    scope = dataScope,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "gemini-live",
                                token = "tok",
                                wsUrl = server.url("/gemini/ws").toString().replace("http://", "ws://"),
                                model = "gemini-3.1-flash-live-preview",
                            ),
                        )
                    },
                    grantCache = null,
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                    nowMs = { clock.get().toLong() },
                )
            try {
                val socket = connectAndCompleteSetup(transport, frames, serverSocket)
                audio.emitMic(byteArrayOf(1, 1), 0.25f)
                requireNotNull(frames.poll(3, TimeUnit.SECONDS))
                socket.send(
                    """{"toolCall":{"functionCalls":[{"id":"early","name":"ask_hermes","args":{}}]}}""",
                )
                assertTrue(requireNotNull(frames.poll(3, TimeUnit.SECONDS)).contains("early"))
                socket.send(
                    """{"serverContent":{"inputTranscription":{"text":"Hermes, mute "},"turnComplete":true}}""",
                )
                waitUntil { handlers.transcripts.isNotEmpty() }
                assertTrue(handlers.finalInput.isEmpty())
                assertTrue(handlers.delegations.isEmpty())

                socket.send("""{"serverContent":{"inputTranscription":{"text":"me.","finished":true}}}""")
                waitUntil { handlers.finalInput.isNotEmpty() }
                assertEquals(listOf("Hermes, mute me." to false), handlers.finalInput.toList())

                clock.addAndGet(2_000)
                audio.emitMic(byteArrayOf(1, 1), 0.25f)
                requireNotNull(frames.poll(3, TimeUnit.SECONDS))
                socket.send("""{"toolCall":{"functionCalls":[{"id":"real","name":"ask_hermes","args":{}}]}}""")
                assertTrue(requireNotNull(frames.poll(3, TimeUnit.SECONDS)).contains("real"))
                assertTrue(handlers.delegations.isEmpty())
                socket.send("""{"serverContent":{"inputTranscription":{"text":"The time?","finished":true}}}""")
                waitUntil { handlers.delegations.isNotEmpty() }
                assertEquals(listOf("real"), handlers.delegations.map { it.id })
                assertEquals(
                    listOf("The time?"),
                    handlers.delegations
                        .single()
                        .context
                        .map { it.text },
                )
            } finally {
                transport.close()
            }
        }

    @Test
    fun `playback after last input fragment is flagged at empty final even after draining`() =
        runBlocking {
            val frames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(frames, serverSocket))
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val clock = AtomicInteger(1_000)
            val transport =
                GeminiLiveTransport(
                    scope = dataScope,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "gemini-live",
                                token = "tok",
                                wsUrl = server.url("/gemini/ws").toString().replace("http://", "ws://"),
                                model = "gemini-3.1-flash-live-preview",
                            ),
                        )
                    },
                    grantCache = null,
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                    nowMs = { clock.get().toLong() },
                )
            try {
                val socket = connectAndCompleteSetup(transport, frames, serverSocket)
                audio.emitMic(byteArrayOf(1, 1), 0.25f)
                requireNotNull(frames.poll(3, TimeUnit.SECONDS))
                socket.send("""{"serverContent":{"inputTranscription":{"text":"Hermes, mute me."}}}""")
                waitUntil { handlers.transcripts.isNotEmpty() }
                assertTrue(handlers.finalInput.isEmpty())

                val b64 = LivePcmCodec.pcm16ToBase64(ByteArray(200 * 48))
                socket.send(
                    """
                    {"serverContent":{"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm","data":"$b64"}}]}}}
                    """.trimIndent(),
                )
                waitUntil { handlers.speakingChanges.toList() == listOf(true) }
                audio.playOutAll()
                waitUntil { handlers.speakingChanges.toList() == listOf(true, false) }
                clock.addAndGet(1_000)
                socket.send("""{"serverContent":{"inputTranscription":{"finished":true}}}""")
                waitUntil { handlers.finalInput.size == 1 }
                assertEquals(listOf("Hermes, mute me." to true), handlers.finalInput.toList())

                audio.emitMic(byteArrayOf(1, 1), 0.25f)
                requireNotNull(frames.poll(3, TimeUnit.SECONDS))
                socket.send("""{"serverContent":{"inputTranscription":{"text":"Hermes, mute me.","finished":true}}}""")
                waitUntil { handlers.finalInput.size == 2 }
                assertEquals(
                    listOf("Hermes, mute me." to true, "Hermes, mute me." to false),
                    handlers.finalInput.toList(),
                )
            } finally {
                transport.close()
            }
        }

    @Test
    fun `rotates on goAway with resume handle`() =
        runBlocking {
            val frames1 = LinkedBlockingQueue<String>()
            val sock1Deferred = CompletableDeferred<WebSocket>()
            val frames2 = LinkedBlockingQueue<String>()
            val sock2Deferred = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(frames1, sock1Deferred))
            server.enqueue(wsUpgrade(frames2, sock2Deferred))

            val wsUrl = server.url("/gemini/ws").toString().replace("http://", "ws://")
            val requests = CopyOnWriteArrayList<VoiceLiveSessionRequest>()
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val transport =
                GeminiLiveTransport(
                    scope = dataScope,
                    grantCache = null,
                    mintSession = { req ->
                        requests += req
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "gemini-live",
                                token = "tok-${requests.size}",
                                wsUrl = wsUrl,
                                model = "gemini-3.1-flash-live-preview",
                                resumed = req.resumeHandle.isNotBlank(),
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                    goAwayFallbackMs = 50L,
                )

            val sock1 = connectAndCompleteSetup(transport, frames1, sock1Deferred)
            sock1.send("""{"sessionResumptionUpdate":{"resumable":true,"newHandle":"resume-handle-xyz"}}""")
            sock1.send("""{"goAway":{"timeLeft":"5s"}}""")

            // Second socket connects with setup frame.
            requireNotNull(frames2.poll(5, TimeUnit.SECONDS))
            val sock2 = withTimeout(5_000) { sock2Deferred.await() }
            sock2.send("""{"setupComplete":{}}""")

            waitUntil { requests.size == 2 }
            assertEquals("resume-handle-xyz", requests[1].resumeHandle)
            waitUntil { transport.connected }

            transport.close()
        }

    @Test
    fun `retries with no_search then fallback model on pre-first-audio quota close`() =
        runBlocking {
            val wsUrl = server.url("/gemini/ws").toString().replace("http://", "ws://")
            val requests = CopyOnWriteArrayList<VoiceLiveSessionRequest>()

            // Attempt 1 & 2: close during setup with quota reason.
            server.enqueue(wsCloseOnMessage(1008, "RESOURCE_EXHAUSTED: quota exceeded"))
            server.enqueue(wsCloseOnMessage(1008, "RESOURCE_EXHAUSTED: quota exceeded"))
            // Attempt 3 (fallback model): succeeds.
            val frames3 = LinkedBlockingQueue<String>()
            val sock3Deferred = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(frames3, sock3Deferred))

            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val transport =
                GeminiLiveTransport(
                    scope = dataScope,
                    grantCache = null,
                    mintSession = { req ->
                        requests += req
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "gemini-live",
                                token = "tok-${requests.size}",
                                wsUrl = wsUrl,
                                model = req.model ?: "gemini-3.1-flash-live-preview",
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                )

            val startJob =
                CompletableDeferred<Unit>().also { done ->
                    Thread {
                        runCatching { runBlocking { transport.start(emptyList()) } }
                            .onSuccess { done.complete(Unit) }
                            .onFailure { done.completeExceptionally(it) }
                    }.start()
                }

            val setup3 = requireNotNull(frames3.poll(5, TimeUnit.SECONDS))
            assertTrue(setup3.contains(GeminiLiveTransport.FALLBACK_MODEL))
            withTimeout(5_000) { sock3Deferred.await() }.send("""{"setupComplete":{}}""")
            withTimeout(5_000) { startJob.await() }

            assertEquals(3, requests.size)
            assertFalse(requests[0].noSearch)
            assertTrue(requests[1].noSearch)
            assertTrue(requests[2].noSearch)
            assertEquals(GeminiLiveTransport.FALLBACK_MODEL, requests[2].model)
            assertTrue(transport.connected)

            transport.close()
        }

    @Test
    fun `stays speaking until playback runs out, and silence keeps that clock`() =
        runBlocking {
            val serverFrames = LinkedBlockingQueue<String>()
            val serverSocket = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(serverFrames, serverSocket))
            val wsUrl = server.url("/gemini/ws").toString().replace("http://", "ws://")
            val audio = FakeLiveAudioEngine()
            val handlers = RecordingHandlers()
            val transport =
                GeminiLiveTransport(
                    scope = dataScope,
                    grantCache = null,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "gemini-live",
                                token = "tok",
                                wsUrl = wsUrl,
                                model = "gemini-3.1-flash-live-preview",
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = handlers,
                    okHttpClient = client,
                    coroutineScope = scope,
                    noticeRetryMs = 20L,
                )
            val sock = connectAndCompleteSetup(transport, serverFrames, serverSocket)
            val pcm = quietPcm(ms = 200)

            sock.send("""{"serverContent":{"turnComplete":true}}""")
            Thread.sleep(40)
            assertTrue(handlers.speakingChanges.isEmpty())

            assertFalse(audio.voiceSilenced)
            transport.setVoiceSilenced(true)
            assertTrue(audio.voiceSilenced)
            assertFalse(audio.micMuted)

            sock.send(geminiAudioFrame(pcm))
            waitUntil { audio.enqueuedChunks.isNotEmpty() }
            assertEquals(pcm.toList(), audio.enqueuedChunks.first().toList())
            waitUntil { handlers.speakingChanges.lastOrNull() == true }
            assertFalse(audio.isPlaybackIdle())

            sock.send("""{"serverContent":{"turnComplete":true}}""")
            Thread.sleep(40)
            assertEquals(true, handlers.speakingChanges.last())

            audio.playPartialMs(80)
            assertEquals(80L, audio.playback.heardMs)
            assertEquals(true, handlers.speakingChanges.last())
            assertTrue(audio.voiceSilenced)
            assertFalse(audio.micMuted)

            val micPcm = LivePcmCodec.encodePcm16Le(shortArrayOf(1000, -1000))
            audio.emitMic(micPcm, 0.2f)
            val micFrame = requireNotNull(serverFrames.poll(3, TimeUnit.SECONDS))
            assertTrue(micFrame.contains("realtimeInput"))
            assertFalse(audio.micMuted)

            audio.playOutAll()
            waitUntil { handlers.speakingChanges.lastOrNull() == false }

            sock.send(geminiAudioFrame(pcm))
            waitUntil { handlers.speakingChanges.lastOrNull() == true }
            transport.setMuted(true)
            assertTrue(audio.micMuted)
            assertTrue(audio.voiceSilenced)
            assertEquals(true, handlers.speakingChanges.last())
            assertFalse(audio.isPlaybackIdle())

            sock.send("""{"serverContent":{"interrupted":true}}""")
            waitUntil { handlers.speakingChanges.lastOrNull() == false }
            assertTrue(audio.flushCount.get() >= 1)
            assertTrue(audio.isPlaybackIdle())

            sock.send("""{"serverContent":{"turnComplete":true}}""")
            Thread.sleep(40)
            assertEquals(false, handlers.speakingChanges.last())

            sock.send(geminiAudioFrame(pcm))
            waitUntil { handlers.speakingChanges.lastOrNull() == true }
            transport.close()
            waitUntil { handlers.speakingChanges.lastOrNull() == false }
        }

    @Test
    fun `voice silence survives reconnect and a new engine starts audible`() =
        runBlocking {
            val frames1 = LinkedBlockingQueue<String>()
            val sock1Deferred = CompletableDeferred<WebSocket>()
            val frames2 = LinkedBlockingQueue<String>()
            val sock2Deferred = CompletableDeferred<WebSocket>()
            server.enqueue(wsUpgrade(frames1, sock1Deferred))
            server.enqueue(wsUpgrade(frames2, sock2Deferred))
            val wsUrl = server.url("/gemini/ws").toString().replace("http://", "ws://")
            val audio = FakeLiveAudioEngine()
            val transport =
                GeminiLiveTransport(
                    scope = dataScope,
                    grantCache = null,
                    mintSession = {
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "gemini-live",
                                token = "tok",
                                wsUrl = wsUrl,
                                model = "gemini-3.1-flash-live-preview",
                            ),
                        )
                    },
                    audioEngine = audio,
                    handlers = RecordingHandlers(),
                    okHttpClient = client,
                    coroutineScope = scope,
                    goAwayFallbackMs = 50L,
                )

            transport.setVoiceSilenced(true)
            val sock1 = connectAndCompleteSetup(transport, frames1, sock1Deferred)
            assertTrue(audio.voiceSilenced)
            sock1.send("""{"sessionResumptionUpdate":{"resumable":true,"newHandle":"resume-1"}}""")
            sock1.send("""{"goAway":{"timeLeft":"5s"}}""")
            requireNotNull(frames2.poll(5, TimeUnit.SECONDS))
            val sock2 = withTimeout(5_000) { sock2Deferred.await() }
            sock2.send("""{"setupComplete":{}}""")
            waitUntil { transport.connected }
            assertTrue(audio.voiceSilenced)
            assertFalse(audio.micMuted)

            val pcm = quietPcm(ms = 200)
            sock2.send(geminiAudioFrame(pcm))
            waitUntil { audio.enqueuedChunks.isNotEmpty() }
            assertEquals(pcm.toList(), audio.enqueuedChunks.first().toList())
            assertTrue(audio.voiceSilenced)

            val fresh = FakeLiveAudioEngine()
            GeminiLiveTransport(
                scope = dataScope,
                grantCache = null,
                mintSession = { error("not started") },
                audioEngine = fresh,
                handlers = RecordingHandlers(),
                okHttpClient = client,
                coroutineScope = scope,
            )
            assertFalse(fresh.voiceSilenced)
            transport.close()
        }
}

private fun quietPcm(ms: Int): ByteArray = ByteArray(ms * 48)

private fun geminiAudioFrame(pcm: ByteArray): String {
    val b64 = LivePcmCodec.pcm16ToBase64(pcm)
    return """{"serverContent":{"modelTurn":{"parts":[{"inlineData":""" +
        """{"mimeType":"audio/pcm;rate=24000","data":"$b64"}}]}}}"""
}

private suspend fun connectAndCompleteSetup(
    transport: GeminiLiveTransport,
    serverFrames: LinkedBlockingQueue<String>,
    serverSocket: CompletableDeferred<WebSocket>,
): WebSocket {
    val startJob =
        CompletableDeferred<Unit>().also { done ->
            Thread {
                runCatching { runBlocking { transport.start(emptyList()) } }
                    .onSuccess { done.complete(Unit) }
                    .onFailure { done.completeExceptionally(it) }
            }.start()
        }
    requireNotNull(serverFrames.poll(5, TimeUnit.SECONDS))
    val sock = withTimeout(5_000) { serverSocket.await() }
    sock.send("""{"setupComplete":{}}""")
    withTimeout(5_000) { startJob.await() }
    return sock
}

private fun wsUpgrade(
    received: LinkedBlockingQueue<String>,
    socketOut: CompletableDeferred<WebSocket>,
): MockResponse =
    MockResponse().withWebSocketUpgrade(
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

            override fun onMessage(
                webSocket: WebSocket,
                bytes: ByteString,
            ) {
                received.offer(bytes.utf8())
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

private fun wsCloseOnMessage(
    code: Int,
    reason: String,
): MockResponse =
    MockResponse().withWebSocketUpgrade(
        object : WebSocketListener() {
            override fun onMessage(
                webSocket: WebSocket,
                text: String,
            ) {
                webSocket.close(code, reason)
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
    val finalInput = CopyOnWriteArrayList<Pair<String, Boolean>>()
    val speakingChanges = CopyOnWriteArrayList<Boolean>()
    val micLevels = CopyOnWriteArrayList<Float>()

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

    override fun onUserUtteranceFinished(
        text: String,
        mayBeEcho: Boolean,
    ): Boolean {
        finalInput += text to mayBeEcho
        return !mayBeEcho && VoiceCallCommand.of(text) != null
    }

    override fun onSpeakingChange(speaking: Boolean) {
        speakingChanges += speaking
    }

    override fun onMicLevel(level: Float) {
        micLevels += level
    }
}
