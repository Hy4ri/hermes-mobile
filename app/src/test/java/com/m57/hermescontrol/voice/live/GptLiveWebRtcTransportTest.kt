package com.m57.hermescontrol.voice.live

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.LiveAuthFallback
import com.m57.hermescontrol.data.model.VoiceLiveReleaseOutcome
import com.m57.hermescontrol.data.model.VoiceLiveReleaseResponse
import com.m57.hermescontrol.data.model.VoiceLiveSessionRequest
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.model.VoiceLiveTransportDescription
import com.m57.hermescontrol.data.model.VoiceLiveWebRtcSession
import com.m57.hermescontrol.data.remote.NetworkResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpSender
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class GptLiveWebRtcTransportTest {
    private lateinit var scope: CoroutineScope
    private val json = Json { ignoreUnknownKeys = true }
    private val openingScope =
        DataScope(
            connectionProfileId = "conn-1",
            baseUrl = "https://gateway-a.example.test",
            activeProfileId = "work",
        )

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `preserves CRLF SDP, honors ICE gather timeout, handles frameless_bidi, and releases once`() =
        runBlocking {
            val rawOfferSdp = "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\n"
            val rawAnswerSdp = "v=0\r\no=- 456 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\n"
            val sentRequests = CopyOnWriteArrayList<Pair<DataScope, VoiceLiveSessionRequest>>()
            val releases = CopyOnWriteArrayList<Triple<DataScope, String, String>>()
            val peer = FakeWebRtcPeerBridge(offerSdp = rawOfferSdp, completeIceImmediately = false)
            val handlers = RecordingHandlers()
            val transport =
                GptLiveWebRtcTransport(
                    scope = openingScope,
                    createSession = { reqScope, req ->
                        sentRequests += reqScope to req
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = "gpt-live",
                                greeting = "Ready when you are.",
                                session = VoiceLiveWebRtcSession(id = "sess-99"),
                                transport = VoiceLiveTransportDescription(type = "answer", sdp = rawAnswerSdp),
                                protocol = "frameless_bidi",
                                releaseId = "rel-abc-123",
                                authFallback =
                                    LiveAuthFallback(
                                        reason = "quota",
                                        from = "subscription",
                                        to = "api_key",
                                    ),
                            ),
                        )
                    },
                    releaseSession = { relScope, engine, releaseId ->
                        releases += Triple(relScope, engine, releaseId)
                        NetworkResult.Success(
                            VoiceLiveReleaseResponse(ok = true, outcome = VoiceLiveReleaseOutcome.CONFIRMED),
                        )
                    },
                    peerFactory = { peer },
                    handlers = handlers,
                    coroutineScope = scope,
                    iceGatherTimeoutMs = 50L,
                    closeTimeoutMs = 80L,
                )

            transport.start(emptyList())

            assertEquals(1, sentRequests.size)
            // Byte-exact CRLF preservation including trailing \r\n!
            assertEquals(rawOfferSdp, sentRequests[0].second.sdp)
            assertEquals(rawAnswerSdp, peer.remoteAnswerSdp)
            assertEquals("sess-99", transport.sessionId)
            assertEquals(1, handlers.authFallbacks.size)
            assertEquals("api_key", handlers.authFallbacks.first().to)

            // Simulate data channel open + session.started -> greeting goes out in frameless_bidi dialect.
            peer.openDataChannel()
            peer.emitServerEvent("""{"type":"session.started","session":{"id":"sess-99"}}""")
            assertTrue(transport.connected)
            assertTrue(
                peer.sentMessages.any {
                    it.contains("session.context.append") &&
                        it.contains("Ready when you are.")
                },
            )

            // Frameless transcript + delegation.created -> decoded and passed to handlers.
            peer.emitFramelessInput("weather", "Check Berlin weather", "completed")
            peer.emitServerEvent(
                """{"type":"delegation.created","item":{"id":"del-1","type":"delegation","target":"client"}}""",
            )
            waitUntil { handlers.delegations.size == 1 }
            assertEquals("del-1", handlers.delegations.first().id)
            assertTrue(handlers.transcripts.any { it.speaker == LiveSpeaker.USER && it.text.contains("Berlin") })

            // speak() translates to delegation.context.append on speakable channel.
            transport.speak("del-1", "It is 18 degrees in Berlin.")
            val speakPayload = peer.sentMessages.last { it.contains("18 degrees") }
            val speakJson = json.parseToJsonElement(speakPayload).jsonObject
            assertEquals("delegation.context.append", speakJson["type"]!!.jsonPrimitive.content)
            assertEquals("speakable", speakJson["channel"]!!.jsonPrimitive.content)
            assertEquals("del-1", speakJson["delegation_item_id"]!!.jsonPrimitive.content)

            // Explicit close sends session.close and releases exactly once against openingScope.
            transport.close()
            transport.close()
            assertTrue(peer.remoteSilenced)
            assertTrue(peer.localMediaStopped)
            waitUntil { releases.size == 1 && handlers.closed.isNotEmpty() }
            assertEquals(1, releases.size)
            assertEquals(openingScope, releases.first().first)
            assertEquals("gpt-live", releases.first().second)
            assertEquals("rel-abc-123", releases.first().third)
            assertTrue(peer.sentMessages.any { it.contains("session.close") })
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `hangup stops native recording before sending close and keeps the channel until ack`() =
        runTest {
            // Run the production Android bridge, mocking only the Java wrappers at the JNI boundary.
            val factory = mockk<PeerConnectionFactory>(relaxUnitFun = true)
            val pc = mockk<PeerConnection>(relaxUnitFun = true)
            val channel = mockk<DataChannel>(relaxUnitFun = true)
            val source = mockk<AudioSource>(relaxUnitFun = true)
            val track = mockk<AudioTrack>(relaxed = true)
            val observer = slot<DataChannel.Observer>()
            val offer = SessionDescription(SessionDescription.Type.OFFER, "v=0\r\n")
            every {
                factory.createPeerConnection(any<PeerConnection.RTCConfiguration>(), any<PeerConnection.Observer>())
            } returns pc
            every { factory.createAudioSource(any()) } returns source
            every { factory.createAudioTrack(any(), source) } returns track
            every { pc.addTrack(track, any()) } returns mockk<RtpSender>()
            every { pc.createDataChannel(any(), any()) } returns channel
            every { pc.createOffer(any(), any()) } answers { firstArg<SdpObserver>().onCreateSuccess(offer) }
            every { pc.setLocalDescription(any(), offer) } answers { firstArg<SdpObserver>().onSetSuccess() }
            every { pc.localDescription } returns offer
            every { pc.setRemoteDescription(any(), any()) } answers { firstArg<SdpObserver>().onSetSuccess() }
            every { channel.registerObserver(capture(observer)) } returns Unit
            every { channel.state() } returns DataChannel.State.OPEN
            every { channel.send(any()) } returns true
            val handlers = RecordingHandlers()
            val bridge = AndroidWebRtcPeerBridge(backgroundScope) { factory }
            val transport =
                newTransport(
                    bridge,
                    handlers,
                    this,
                    cleanupDispatcher = StandardTestDispatcher(testScheduler),
                )
            transport.start(emptyList())

            transport.close()
            transport.close()

            verifyOrder {
                track.setEnabled(false)
                pc.setAudioRecording(false)
                channel.send(
                    match {
                        val payload = Charsets.UTF_8.decode(it.data.duplicate())
                        payload.contains("session.close")
                    },
                )
            }
            verify(exactly = 1) { pc.setAudioRecording(false) }
            verify(exactly = 0) { channel.close() }
            verify(exactly = 0) { pc.dispose() }
            assertTrue(handlers.closed.isEmpty())

            val ack = """{"type":"session.closed","reason":"closed","usage":{"seconds":5}}"""
            observer.captured.onMessage(DataChannel.Buffer(ByteBuffer.wrap(ack.toByteArray()), false))
            runCurrent()
            verifyOrder {
                channel.dispose()
                pc.dispose()
                track.dispose()
                source.dispose()
                factory.dispose()
            }
            assertEquals(listOf("closed" to 5L), handlers.closed.toList())
        }

    @Test
    fun `a recording stop failure still sends close and disposes without waiting for ack`() =
        runTest {
            val peer = FakeWebRtcPeerBridge(offerSdp = "v=0\r\n", completeIceImmediately = true)
            val handlers = RecordingHandlers()
            val failingPeer =
                object : WebRtcPeerBridge by peer {
                    override fun stopRecording() = error("Recorder stop failed")
                }
            val transport = newTransport(failingPeer, handlers, this)
            transport.start(emptyList())
            peer.openDataChannel()

            transport.close()

            assertTrue(peer.sentMessages.any { it.contains("session.close") })
            assertEquals(1, peer.closeCount.get())
            assertEquals(listOf("close_requested" to null), handlers.closed.toList())
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `disconnect stops media before Close and disposes once despite owner cancellation`() =
        runTest {
            val disconnects = listOf(FakeWebRtcPeerBridge::emitDisconnected, FakeWebRtcPeerBridge::emitChannelClosed)
            for (disconnect in disconnects) {
                val dispatcher = StandardTestDispatcher(testScheduler)
                val owner = CoroutineScope(SupervisorJob() + dispatcher)
                val releases = mutableListOf<Triple<DataScope, String, String>>()
                val peer = FakeWebRtcPeerBridge(offerSdp = "v=0\r\n", completeIceImmediately = true)
                val handlers = RecordingHandlers()
                val transport =
                    GptLiveWebRtcTransport(
                        scope = openingScope,
                        createSession = { _, _ ->
                            NetworkResult.Success(
                                VoiceLiveSessionResponse(
                                    ok = true,
                                    engine = "gpt-live",
                                    transport = VoiceLiveTransportDescription(type = "answer", sdp = "v=0\r\n"),
                                    protocol = "live",
                                    releaseId = "rel-drop-1",
                                ),
                            )
                        },
                        releaseSession = { dataScope, engine, releaseId ->
                            releases += Triple(dataScope, engine, releaseId)
                            NetworkResult.Success(
                                VoiceLiveReleaseResponse(ok = true, outcome = VoiceLiveReleaseOutcome.CONFIRMED),
                            )
                        },
                        peerFactory = { peer },
                        handlers = handlers,
                        coroutineScope = owner,
                        cleanupDispatcher = dispatcher,
                    )

                transport.start(emptyList())
                peer.openDataChannel()
                assertFalse(peer.localMediaStopped)

                disconnect(peer)
                assertTrue(peer.localMediaStopped)
                assertTrue(peer.mutedState)
                assertTrue(peer.remoteSilenced)
                assertEquals(0, peer.closeCount.get())
                assertTrue(handlers.closed.isEmpty())
                transport.close()
                peer.emitDisconnected()
                owner.cancel()
                assertEquals(0, peer.closeCount.get())
                assertTrue(releases.isEmpty())

                runCurrent()
                assertEquals(1, peer.closeCount.get())
                assertEquals(listOf(Triple(openingScope, "gpt-live", "rel-drop-1")), releases)
                assertEquals(listOf("connection_lost" to null), handlers.closed.toList())
            }
        }

    @Test
    fun `silences the remote track without muting the mic and a new call starts audible`() =
        runBlocking {
            val peer = FakeWebRtcPeerBridge(offerSdp = "v=0\r\n", completeIceImmediately = true)
            val transport = newTransport(peer)
            transport.setVoiceSilenced(true)
            transport.start(emptyList())
            assertTrue(peer.remoteSilenced)
            assertFalse(peer.mutedState)

            transport.setMuted(true)
            assertTrue(peer.remoteSilenced)
            assertTrue(peer.mutedState)

            transport.setVoiceSilenced(false)
            assertFalse(peer.remoteSilenced)
            assertTrue(peer.mutedState)
            transport.close()

            val freshPeer = FakeWebRtcPeerBridge(offerSdp = "v=0\r\n", completeIceImmediately = true)
            val fresh = newTransport(freshPeer)
            fresh.start(emptyList())
            assertFalse(freshPeer.remoteSilenced)
            assertFalse(freshPeer.mutedState)
            fresh.close()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `GPT tools wait for final input and never forward a consumed command`() =
        runTest {
            val peer = FakeWebRtcPeerBridge(offerSdp = "v=0\r\n", completeIceImmediately = true)
            val handlers = RecordingHandlers()
            val transport = newTransport(peer = peer, handlers = handlers, transportScope = this)
            transport.start(emptyList())
            peer.openDataChannel()

            peer.emitServerEvent("""{"type":"session.delegation.created","delegation":{"id":"early"}}""")
            peer.emitServerEvent("""{"type":"input_audio_buffer.speech_started","item_id":"u1"}""")
            peer.emitServerEvent("""{"type":"session.input_transcript.delta","item_id":"u1","delta":"Mute me"}""")
            advanceTimeBy(10_000)
            assertTrue(handlers.finishedInput.isEmpty())
            assertTrue(handlers.delegations.isEmpty())

            peer.completeInput("u1", "Hermes, mute me.")
            peer.completeInput("u1", "Hermes, mute me.") // Duplicate final delivery is not a second command.
            runCurrent()
            assertEquals(listOf("Hermes, mute me." to false), handlers.finishedInput.toList())
            assertTrue(handlers.delegations.isEmpty())

            peer.emitServerEvent("""{"type":"input_audio_buffer.speech_started","item_id":"u2"}""")
            peer.emitServerEvent("""{"type":"session.delegation.created","delegation":{"id":"ordinary"}}""")
            advanceTimeBy(10_000)
            assertTrue(handlers.delegations.isEmpty())
            peer.completeInput("u2", "Check the train times")
            runCurrent()
            val request = handlers.delegations.single()
            assertEquals("ordinary", request.id)
            assertEquals(listOf("Check the train times"), request.context.map { it.text })
            transport.close()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `final GPT input overlapping remote playout is flagged even after the audio drains`() =
        runTest {
            val peer = FakeWebRtcPeerBridge(offerSdp = "v=0\r\n", completeIceImmediately = true)
            val handlers = RecordingHandlers()
            val transport = newTransport(peer = peer, handlers = handlers, transportScope = this)
            transport.start(emptyList())
            peer.openDataChannel()
            peer.emitServerEvent("""{"type":"input_audio_buffer.speech_started","item_id":"echo"}""")
            peer.emitSpeaking(true)
            peer.emitSpeaking(false)
            peer.completeInput("echo", "Hang up.")
            assertEquals(listOf("Hang up." to true), handlers.finishedInput.toList())
            transport.close()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `frameless partial items do not execute commands or release a tool`() =
        runTest {
            val peer = FakeWebRtcPeerBridge(offerSdp = "v=0\r\n", completeIceImmediately = true)
            val handlers = RecordingHandlers()
            val transport = newTransport(peer, handlers, this, protocol = "frameless_bidi")
            transport.start(emptyList())
            peer.openDataChannel()

            peer.emitServerEvent(
                """{"type":"delegation.created","item":{"id":"early","type":"delegation","target":"client"}}""",
            )
            peer.emitFramelessInput("u1", "Mute me", "in_progress")
            advanceTimeBy(10_000)
            assertTrue(handlers.finishedInput.isEmpty())
            assertTrue(handlers.delegations.isEmpty())

            peer.emitFramelessInput("u1", "Hermes, mute me.", "completed")
            runCurrent()
            assertEquals(listOf("Hermes, mute me." to false), handlers.finishedInput.toList())
            assertEquals(listOf("Hermes, mute me."), handlers.transcripts.map { it.text })
            assertTrue(handlers.delegations.isEmpty())
            transport.close()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `unconfirmed GPT input cannot forward and a fresh confirmed turn can retry`() =
        runTest {
            val peer = FakeWebRtcPeerBridge(offerSdp = "v=0\r\n", completeIceImmediately = true)
            val handlers = RecordingHandlers()
            val transport = newTransport(peer, handlers, this, protocol = "frameless_bidi")
            transport.start(emptyList())
            peer.openDataChannel()

            peer.emitServerEvent(
                """{"type":"delegation.created","item":{"id":"lost","type":"delegation","target":"client"}}""",
            )
            peer.emitServerEvent(
                """{"type":"input_transcript.added","item":{"id":"lost-input","text":"Check Berlin weather"}}""",
            )
            advanceTimeBy(15_000)
            runCurrent()
            assertTrue(handlers.delegations.isEmpty())
            assertEquals(1, handlers.unconfirmedCount)
            peer.emitFramelessInput("lost-input", "Check Berlin weather", "completed")
            runCurrent()
            assertTrue(handlers.delegations.isEmpty())

            peer.emitFramelessInput("retry-input", "Check Auckland weather", "completed")
            peer.emitServerEvent(
                """{"type":"delegation.created","item":{"id":"retry","type":"delegation","target":"client"}}""",
            )
            runCurrent()
            val retry = handlers.delegations.single()
            assertEquals("retry", retry.id)
            assertEquals(listOf("Check Auckland weather"), retry.context.map { it.text })
            transport.close()
        }

    private fun newTransport(
        peer: WebRtcPeerBridge,
        handlers: RecordingHandlers = RecordingHandlers(),
        transportScope: CoroutineScope = scope,
        protocol: String = "live",
        cleanupDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): GptLiveWebRtcTransport =
        GptLiveWebRtcTransport(
            scope = openingScope,
            createSession = { _, _ ->
                NetworkResult.Success(
                    VoiceLiveSessionResponse(
                        ok = true,
                        engine = "gpt-live",
                        session = VoiceLiveWebRtcSession(id = "sess-silence"),
                        transport = VoiceLiveTransportDescription(type = "answer", sdp = "v=0\r\n"),
                        protocol = protocol,
                    ),
                )
            },
            releaseSession = { _, _, _ ->
                NetworkResult.Success(
                    VoiceLiveReleaseResponse(ok = true, outcome = VoiceLiveReleaseOutcome.CONFIRMED),
                )
            },
            peerFactory = { peer },
            handlers = handlers,
            coroutineScope = transportScope,
            iceGatherTimeoutMs = 50L,
            closeTimeoutMs = 50L,
            cleanupDispatcher = cleanupDispatcher,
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

    private class FakeWebRtcPeerBridge(
        private val offerSdp: String,
        private val completeIceImmediately: Boolean,
    ) : WebRtcPeerBridge {
        private var listener: WebRtcPeerListener? = null
        val sentMessages = CopyOnWriteArrayList<String>()
        val closeCount = AtomicInteger(0)

        @Volatile
        var remoteAnswerSdp: String? = null

        @Volatile
        override var isDataChannelOpen: Boolean = false

        @Volatile
        var mutedState: Boolean = false

        @Volatile
        var remoteSilenced: Boolean = false

        @Volatile
        var localMediaStopped: Boolean = false

        override fun attach(listener: WebRtcPeerListener) {
            this.listener = listener
        }

        override suspend fun createOfferAndSetLocal(iceGatherTimeoutMs: Long): String {
            if (!completeIceImmediately) {
                Thread.sleep(minOf(iceGatherTimeoutMs, 60L))
            }
            return offerSdp
        }

        override suspend fun setRemoteAnswer(sdp: String) {
            remoteAnswerSdp = sdp
        }

        override fun sendDataChannel(message: String): Boolean {
            if (!isDataChannelOpen) return false
            sentMessages += message
            return true
        }

        override fun setMicMuted(muted: Boolean) {
            mutedState = muted
        }

        override fun setRemoteAudioSilenced(silenced: Boolean) {
            remoteSilenced = silenced
        }

        override fun stopLocalMedia() {
            localMediaStopped = true
            mutedState = true
        }

        override fun stopRecording() = Unit

        override fun close() {
            closeCount.incrementAndGet()
            isDataChannelOpen = false
        }

        fun openDataChannel() {
            isDataChannelOpen = true
            listener?.onDataChannelOpen()
        }

        fun emitServerEvent(raw: String) {
            listener?.onDataChannelMessage(raw)
        }

        fun completeInput(
            itemId: String,
            text: String,
        ) = emitServerEvent(
            buildJsonObject {
                put("type", "conversation.item.input_audio_transcription.completed")
                put("item_id", itemId)
                put("transcript", text)
            }.toString(),
        )

        fun emitFramelessInput(
            itemId: String,
            text: String,
            status: String,
        ) = emitServerEvent(
            buildJsonObject {
                put("type", "input_transcript.added")
                put(
                    "item",
                    buildJsonObject {
                        put("id", itemId)
                        put("text", text)
                        put("status", status)
                    },
                )
            }.toString(),
        )

        fun emitSpeaking(speaking: Boolean) {
            listener?.onRemoteSpeaking(speaking)
        }

        fun emitDisconnected() {
            isDataChannelOpen = false
            listener?.onPeerDisconnected()
        }

        fun emitChannelClosed() {
            isDataChannelOpen = false
            listener?.onDataChannelClosed()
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
        val finishedInput = CopyOnWriteArrayList<Pair<String, Boolean>>()
        val authFallbacks = CopyOnWriteArrayList<LiveAuthFallback>()
        var unconfirmedCount = 0

        override fun onInputUnconfirmed() {
            unconfirmedCount++
        }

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
            finishedInput += text to mayBeEcho
            return VoiceCallCommand.of(text) != null
        }

        override fun onAuthFallback(fallback: LiveAuthFallback) {
            authFallbacks += fallback
        }
    }
}
