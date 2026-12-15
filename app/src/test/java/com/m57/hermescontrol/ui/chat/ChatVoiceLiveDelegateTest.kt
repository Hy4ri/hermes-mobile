package com.m57.hermescontrol.ui.chat

import android.media.AudioManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.LiveEngineStatus
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.model.VoiceLiveStatusResponse
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.repository.VoiceLiveGrantCache
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.voice.audio.CallAudioPlatform
import com.m57.hermescontrol.voice.audio.CallAudioRoute
import com.m57.hermescontrol.voice.audio.CallAudioRouter
import com.m57.hermescontrol.voice.live.LiveSpeaker
import com.m57.hermescontrol.voice.live.LiveTranscriptFragment
import com.m57.hermescontrol.voice.live.VoiceLiveCallServiceController
import com.m57.hermescontrol.voice.live.VoiceLiveDelegationAction
import com.m57.hermescontrol.voice.live.VoiceLiveDelegationOptions
import com.m57.hermescontrol.voice.live.VoiceLiveHandlers
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveTransport
import com.m57.hermescontrol.voice.live.VoiceLiveTransportFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatVoiceLiveDelegateTest {
    private val scopeA =
        DataScope(
            connectionProfileId = "conn-a",
            baseUrl = "https://gateway-a.example.test",
            activeProfileId = "work",
        )
    private val scopeB =
        DataScope(
            connectionProfileId = "conn-b",
            baseUrl = "https://gateway-b.example.test",
            activeProfileId = "personal",
        )

    @Test
    fun `status refresh populates voiceLiveStatus and prewarms only websocket engines`() =
        runTest {
            val prewarmed = mutableListOf<VoiceLiveMode>()
            val grantCache =
                VoiceLiveGrantCache(
                    mint = { engine, _, _ ->
                        prewarmed += engine
                        NetworkResult.Success(VoiceLiveSessionResponse(ok = true, engine = engine.wire, token = "tok"))
                    },
                )
            var currentStatus =
                VoiceLiveStatusResponse(
                    ok = true,
                    mode = "gemini-live",
                    selected = "gemini-live",
                    available = true,
                    engines =
                        mapOf(
                            "gemini-live" to LiveEngineStatus(available = true, model = "gemini-3.1", voice = "Kore"),
                            "gpt-live" to LiveEngineStatus(available = true, model = "gpt-live-1.1", voice = "alloy"),
                        ),
                )
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(currentStatus) },
                    grantCache = grantCache,
                )

            delegate.refreshStatus(scopeA)
            advanceUntilIdle()

            assertEquals(VoiceLiveMode.GEMINI_LIVE, delegate.status.value?.resolvedMode)
            assertEquals(listOf(VoiceLiveMode.GEMINI_LIVE), prewarmed)

            // Switching to gpt-live must NOT prewarm.
            prewarmed.clear()
            currentStatus =
                currentStatus.copy(
                    mode = "gpt-live",
                    selected = "gpt-live",
                )
            delegate.refreshStatus(scopeA)
            advanceUntilIdle()

            assertEquals(VoiceLiveMode.GPT_LIVE, delegate.status.value?.resolvedMode)
            assertTrue(prewarmed.isEmpty())
        }

    @Test
    fun `startCall transitions Idle to Listening, seeds history, and starts foreground service`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val service = FakeServiceController()
            val history =
                listOf(
                    VoiceLiveHistoryMessage(
                        role = "user",
                        content = emptyList(),
                    ),
                )
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    serviceController = service,
                    history = history,
                )

            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            delegate.startCall()
            advanceUntilIdle()

            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
            assertEquals(VoiceLiveMode.GEMINI_LIVE, delegate.uiState.value.engine)
            assertEquals(history, transport.startedHistory)
            assertEquals(1, service.startCalls)
            assertTrue(service.running)
            delegate.endCall()
        }

    @Test
    fun `delegation submits voice-live prompt, forwards tool notes and reply sentences, and returns to Listening`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val submitted = mutableListOf<Triple<String, String?, Long>>()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    submitPrompt = { prompt, ctx, gen ->
                        submitted += Triple(prompt, ctx, gen)
                        VoiceLiveSubmitResult(accepted = true, voiceStopped = false)
                    },
                )

            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            delegate.startCall()
            advanceUntilIdle()

            val context =
                listOf(
                    LiveTranscriptFragment(LiveSpeaker.USER, "Check Lisbon weather", 100L, 500L),
                )
            transport.handlers!!.onDelegation(
                delegationId = "del-1",
                context = context,
                options =
                    VoiceLiveDelegationOptions(
                        request = "Check Lisbon weather",
                        action = VoiceLiveDelegationAction.ASK,
                    ),
            )
            advanceUntilIdle()

            assertEquals(VoiceLivePhase.THINKING, delegate.uiState.value.phase)
            assertEquals(1, submitted.size)
            assertEquals("Check Lisbon weather", submitted[0].first)
            assertTrue(submitted[0].second!!.contains("User: Check Lisbon weather"))

            // Tool start & progress -> think() + activeToolStatus.
            delegate.onWsEvent(WsEvent.ToolStart(name = "web_search", data = null, sessionId = "s1"))
            assertEquals("Running web_search…", delegate.uiState.value.activeToolStatus)
            assertTrue(transport.thoughtNotes.any { it.second.contains("web_search") })

            delegate.onWsEvent(WsEvent.ToolProgress(name = "web_search", preview = "Fetching Lisbon", sessionId = "s1"))
            assertTrue(transport.thoughtNotes.any { it.second.contains("Fetching Lisbon") })

            // Streaming reply tokens -> sentence ledger emits completed sentence once next begins -> speak().
            delegate.onWsEvent(WsEvent.MessageToken(token = "It is sunny in Lisbon. Expect ", sessionId = "s1"))
            assertEquals(VoiceLivePhase.SPEAKING, delegate.uiState.value.phase)
            assertEquals(listOf("del-1" to "It is sunny in Lisbon."), transport.spokenLines)

            delegate.onWsEvent(
                WsEvent.MessageComplete(
                    text = "It is sunny in Lisbon. Expect 22 degrees.",
                    sessionId = "s1",
                ),
            )
            assertEquals(
                listOf(
                    "del-1" to "It is sunny in Lisbon.",
                    "del-1" to "Expect 22 degrees.",
                ),
                transport.spokenLines,
            )
            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
            assertNull(delegate.uiState.value.activeToolStatus)
            delegate.endCall()
        }

    @Test
    fun `voiceStopped result closes call cleanly`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val service = FakeServiceController()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    serviceController = service,
                    submitPrompt = { _, _, _ -> VoiceLiveSubmitResult(accepted = true, voiceStopped = true) },
                )

            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            delegate.startCall()
            advanceUntilIdle()

            transport.handlers!!.onDelegation(
                delegationId = "del-stop",
                context = listOf(LiveTranscriptFragment(LiveSpeaker.USER, "Check logs", 0L, 100L)),
                options = VoiceLiveDelegationOptions(request = "Check logs", action = VoiceLiveDelegationAction.ASK),
            )
            advanceUntilIdle()

            assertEquals(VoiceLivePhase.IDLE, delegate.uiState.value.phase)
            assertTrue(transport.closed)
            assertFalse(service.running)
        }

    @Test
    fun `steer bumps generation, drops queued speech, and ignores superseded tokens`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                )

            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            delegate.startCall()
            advanceUntilIdle()

            transport.handlers!!.onDelegation(
                delegationId = "del-1",
                context = listOf(LiveTranscriptFragment(LiveSpeaker.USER, "Check Paris", 0L, 100L)),
                options = VoiceLiveDelegationOptions(request = "Check Paris", action = VoiceLiveDelegationAction.ASK),
            )
            advanceUntilIdle()
            val gen1 = delegate.currentDelegationGeneration

            delegate.onWsEvent(
                WsEvent.MessageToken(token = "Paris is rainy. Bring ", sessionId = "s1"),
                generation = gen1,
            )
            assertEquals(1, transport.spokenLines.size)

            // User steers to Rome -> generation bumps, queued speech dropped.
            transport.handlers!!.onDelegation(
                delegationId = "del-1",
                context = listOf(LiveTranscriptFragment(LiveSpeaker.USER, "Check Rome instead", 200L, 400L)),
                options =
                    VoiceLiveDelegationOptions(
                        request = "Check Rome instead",
                        action = VoiceLiveDelegationAction.STEER,
                    ),
            )
            advanceUntilIdle()
            val gen2 = delegate.currentDelegationGeneration
            assertTrue(gen2 > gen1)
            assertTrue(transport.droppedQueuedCount >= 1)

            // Late token from superseded generation gen1 is ignored.
            delegate.onWsEvent(
                WsEvent.MessageToken(token = "Paris stays wet. Carry ", sessionId = "s1"),
                generation = gen1,
            )
            assertEquals(1, transport.spokenLines.size)

            // Token from active generation gen2 is spoken.
            delegate.onWsEvent(
                WsEvent.MessageToken(token = "Rome is sunny. Enjoy ", sessionId = "s1"),
                generation = gen2,
            )
            assertEquals(2, transport.spokenLines.size)
            assertEquals("Rome is sunny.", transport.spokenLines.last().second)
            delegate.endCall()
        }

    @Test
    fun `audio focus loss and scope switch tear down call and stop foreground service`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val service = FakeServiceController()
            val audioPlatform = FakeCallAudioPlatform()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    serviceController = service,
                    audioPlatform = audioPlatform,
                )

            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            delegate.startCall()
            advanceUntilIdle()
            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)

            // Permanent audio focus loss tears down call cleanly.
            audioPlatform.emitFocusChange(AudioManager.AUDIOFOCUS_LOSS)
            advanceUntilIdle()
            assertEquals(VoiceLivePhase.IDLE, delegate.uiState.value.phase)
            assertTrue(transport.closed)
            assertFalse(service.running)

            // Start again and switch scope -> tears down call cleanly.
            val transport2 = FakeVoiceLiveTransport()
            val delegate2 =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport2,
                    serviceController = service,
                )
            delegate2.refreshStatus(scopeA)
            advanceUntilIdle()
            delegate2.startCall()
            advanceUntilIdle()
            assertEquals(VoiceLivePhase.LISTENING, delegate2.uiState.value.phase)

            delegate2.onScopeChanged(scopeB)
            advanceUntilIdle()
            assertEquals(VoiceLivePhase.IDLE, delegate2.uiState.value.phase)
            assertTrue(transport2.closed)
            assertFalse(service.running)
        }

    private fun geminiAvailableStatus(): VoiceLiveStatusResponse =
        VoiceLiveStatusResponse(
            ok = true,
            mode = "gemini-live",
            selected = "gemini-live",
            available = true,
            engines =
                mapOf(
                    "gemini-live" to LiveEngineStatus(available = true, model = "gemini-3.1", voice = "Kore"),
                ),
        )

    private fun buildDelegate(
        testScope: TestScope,
        fetchStatus: suspend (DataScope) -> NetworkResult<VoiceLiveStatusResponse>,
        grantCache: VoiceLiveGrantCache =
            VoiceLiveGrantCache(
                mint = { engine, _, _ ->
                    NetworkResult.Success(VoiceLiveSessionResponse(ok = true, engine = engine.wire, token = "t"))
                },
            ),
        transport: FakeVoiceLiveTransport = FakeVoiceLiveTransport(),
        serviceController: FakeServiceController = FakeServiceController(),
        audioPlatform: FakeCallAudioPlatform = FakeCallAudioPlatform(),
        history: List<VoiceLiveHistoryMessage> = emptyList(),
        submitPrompt: suspend (String, String?, Long) -> VoiceLiveSubmitResult = { _, _, _ ->
            VoiceLiveSubmitResult(accepted = true)
        },
    ): ChatVoiceLiveDelegate =
        ChatVoiceLiveDelegate(
            fetchStatus = fetchStatus,
            grantCache = grantCache,
            transportFactory =
                VoiceLiveTransportFactory { _, _, handlers, _ ->
                    transport.handlers = handlers
                    transport
                },
            audioRouterFactory = { onFocusLost -> CallAudioRouter(audioPlatform, onFocusLost) },
            serviceController = serviceController,
            scopeProvider = { scopeA },
            historyProvider = { history },
            submitDelegatedPrompt = submitPrompt,
            coroutineScope = testScope,
            enableElapsedTicker = false,
        )

    private class FakeVoiceLiveTransport : VoiceLiveTransport {
        var handlers: VoiceLiveHandlers? = null
        var startedHistory: List<VoiceLiveHistoryMessage>? = null
        val thoughtNotes = mutableListOf<Pair<String?, String>>()
        val spokenLines = mutableListOf<Pair<String?, String>>()
        var droppedQueuedCount = 0
        var closed = false
        override var connected: Boolean = false
        override var sessionId: String? = "fake-session"
        override var activeDelegationId: String? = null

        override suspend fun start(history: List<VoiceLiveHistoryMessage>) {
            startedHistory = history
            connected = true
        }

        override fun think(
            delegationId: String?,
            content: String,
        ) {
            thoughtNotes += delegationId to content
        }

        override fun speak(
            delegationId: String?,
            content: String,
        ) {
            spokenLines += delegationId to content
        }

        override fun progress(
            delegationId: String?,
            note: String?,
        ) {}

        override fun wrapUp(
            delegationId: String?,
            fullAnswer: String,
            remainingItems: Int,
        ) {}

        override fun instruct(content: String) {}

        override fun setMuted(muted: Boolean) {}

        override fun dropQueuedSpeech() {
            droppedQueuedCount += 1
        }

        override fun contextWindow(): List<LiveTranscriptFragment> = emptyList()

        override fun close() {
            connected = false
            closed = true
        }
    }

    private class FakeServiceController : VoiceLiveCallServiceController {
        var startCalls = 0
        var running = false

        override fun start(
            engineLabel: String,
            isMuted: Boolean,
        ): Boolean {
            startCalls += 1
            running = true
            return true
        }

        override fun update(
            engineLabel: String,
            isMuted: Boolean,
        ) {}

        override fun stop() {
            running = false
        }
    }

    private class FakeCallAudioPlatform : CallAudioPlatform {
        private var audioMode: Int = AudioManager.MODE_NORMAL
        private var active: CallAudioRoute = CallAudioRoute.EARPIECE
        private var focusListener: ((Int) -> Unit)? = null

        override fun currentMode(): Int = audioMode

        override fun setMode(mode: Int) {
            audioMode = mode
        }

        override fun requestFocus(
            gain: Int,
            listener: (Int) -> Unit,
        ): Int {
            focusListener = listener
            return AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }

        override fun abandonFocus() {
            focusListener = null
        }

        override fun availableRoutes(): Set<CallAudioRoute> = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER)

        override fun activeRoute(): CallAudioRoute = active

        override fun selectRoute(route: CallAudioRoute): Boolean {
            active = route
            return true
        }

        override fun clearRoute() {
            active = CallAudioRoute.EARPIECE
        }

        fun emitFocusChange(change: Int) {
            focusListener?.invoke(change)
        }
    }
}
