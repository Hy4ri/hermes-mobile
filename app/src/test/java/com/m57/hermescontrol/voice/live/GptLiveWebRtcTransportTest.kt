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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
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
            peer.emitServerEvent(
                """{"type":"input_transcript.added","start_ms":10,"end_ms":90,"item":{"text":"Check Berlin weather"}}""",
            )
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
            waitUntil { releases.size == 1 && handlers.closed.isNotEmpty() }
            assertEquals(1, releases.size)
            assertEquals(openingScope, releases.first().first)
            assertEquals("gpt-live", releases.first().second)
            assertEquals("rel-abc-123", releases.first().third)
            assertTrue(peer.sentMessages.any { it.contains("session.close") })
        }

    @Test
    fun `unexpected peer disconnect triggers once-only release and onClosed`() =
        runBlocking {
            val releaseCount = AtomicInteger(0)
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
                                session = VoiceLiveWebRtcSession(id = "sess-drop"),
                                transport = VoiceLiveTransportDescription(type = "answer", sdp = "v=0\r\n"),
                                protocol = "live",
                                releaseId = "rel-drop-1",
                            ),
                        )
                    },
                    releaseSession = { _, _, _ ->
                        releaseCount.incrementAndGet()
                        NetworkResult.Success(
                            VoiceLiveReleaseResponse(ok = true, outcome = VoiceLiveReleaseOutcome.CONFIRMED),
                        )
                    },
                    peerFactory = { peer },
                    handlers = handlers,
                    coroutineScope = scope,
                    iceGatherTimeoutMs = 50L,
                    closeTimeoutMs = 50L,
                )

            transport.start(emptyList())
            peer.openDataChannel()
            peer.emitDisconnected()
            peer.emitDisconnected()
            transport.close()

            waitUntil { releaseCount.get() == 1 && handlers.closed.isNotEmpty() }
            assertEquals(1, releaseCount.get())
            assertEquals("connection_lost", handlers.closed.first().first)
        }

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

        @Volatile
        var remoteAnswerSdp: String? = null

        @Volatile
        override var isDataChannelOpen: Boolean = false

        @Volatile
        var mutedState: Boolean = false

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

        override fun stopLocalMedia() {
            mutedState = true
        }

        override fun close() {
            isDataChannelOpen = false
        }

        fun openDataChannel() {
            isDataChannelOpen = true
            listener?.onDataChannelOpen()
        }

        fun emitServerEvent(raw: String) {
            listener?.onDataChannelMessage(raw)
        }

        fun emitDisconnected() {
            isDataChannelOpen = false
            listener?.onPeerDisconnected()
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
        val authFallbacks = CopyOnWriteArrayList<LiveAuthFallback>()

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

        override fun onAuthFallback(fallback: LiveAuthFallback) {
            authFallbacks += fallback
        }
    }
}
