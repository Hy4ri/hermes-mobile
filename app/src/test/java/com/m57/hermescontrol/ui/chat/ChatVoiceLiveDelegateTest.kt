@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.m57.hermescontrol.ui.chat

import android.media.AudioManager
import com.m57.hermescontrol.R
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
import com.m57.hermescontrol.voice.audio.LiveAudioEngine
import com.m57.hermescontrol.voice.audio.PlaybackBargeInTracker
import com.m57.hermescontrol.voice.live.LiveSpeaker
import com.m57.hermescontrol.voice.live.LiveTranscriptFragment
import com.m57.hermescontrol.voice.live.RealtimeSocketTransport
import com.m57.hermescontrol.voice.live.VoiceLiveCallController
import com.m57.hermescontrol.voice.live.VoiceLiveCallServiceController
import com.m57.hermescontrol.voice.live.VoiceLiveDelegationAction
import com.m57.hermescontrol.voice.live.VoiceLiveDelegationOptions
import com.m57.hermescontrol.voice.live.VoiceLiveHandlers
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveTransport
import com.m57.hermescontrol.voice.live.VoiceLiveTransportFactory
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatVoiceLiveDelegateTest {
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
    fun `toggleVoiceSilenced does not mute and a new call starts with the voice on`() =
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
            delegate.toggleVoiceSilenced()
            assertFalse(delegate.uiState.value.isVoiceSilenced)
            assertTrue(transport.silenced.isEmpty())

            delegate.startCall()
            advanceUntilIdle()
            assertFalse(delegate.uiState.value.isVoiceSilenced)
            assertEquals(listOf(false), transport.silenced)

            delegate.toggleVoiceSilenced()
            assertTrue(delegate.uiState.value.isVoiceSilenced)
            assertFalse(delegate.uiState.value.isMuted)
            assertEquals(listOf(false, true), transport.silenced)

            delegate.toggleMute()
            assertTrue(delegate.uiState.value.isMuted)
            assertTrue(delegate.uiState.value.isVoiceSilenced)
            assertEquals(listOf(false, true), transport.silenced)

            delegate.endCall()
            delegate.startCall()
            advanceUntilIdle()
            assertFalse(delegate.uiState.value.isVoiceSilenced)
            assertFalse(delegate.uiState.value.isMuted)
            assertEquals(false, transport.silenced.last())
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
            assertEquals(R.string.chat_voice_tool_running, delegate.uiState.value.activeToolStatusRes)
            assertEquals(listOf("web_search"), delegate.uiState.value.activeToolStatusArgs)
            assertTrue(transport.thoughtNotes.any { it.second.contains("web_search") })

            delegate.onWsEvent(WsEvent.ToolProgress(name = "web_search", preview = "Fetching Lisbon", sessionId = "s1"))
            assertTrue(transport.thoughtNotes.any { it.second.contains("Fetching Lisbon") })

            // Streaming reply tokens -> sentence ledger emits completed sentence once next begins -> speak().
            delegate.onWsEvent(WsEvent.MessageToken(token = "It is sunny in Lisbon. Expect ", sessionId = "s1"))
            assertEquals(VoiceLivePhase.THINKING, delegate.uiState.value.phase)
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
            assertNull(delegate.uiState.value.activeToolStatusRes)
            delegate.endCall()
        }

    @Test
    fun `speaker off hides playout immediately and unmuting restores only audio still playing`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val delegate = callInProgress(transport)
            val handlers = checkNotNull(transport.handlers)
            handlers.onSpeakingChange(true)
            assertEquals(VoiceLivePhase.SPEAKING, delegate.uiState.value.phase)

            delegate.toggleVoiceSilenced()
            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
            handlers.onSpeakingChange(true) // Remote WebRTC statistics still report decoded audio at zero gain.
            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
            delegate.toggleVoiceSilenced()
            assertEquals(VoiceLivePhase.SPEAKING, delegate.uiState.value.phase)

            delegate.toggleVoiceSilenced()
            handlers.onSpeakingChange(false)
            delegate.toggleVoiceSilenced()
            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
            delegate.endCall()
        }

    @Test
    fun `text completion and a user transcript do not hide audio that is still playing`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val delegate = callInProgress(transport)
            transport.handlers!!.onDelegation(
                delegationId = "del-1",
                context = listOf(LiveTranscriptFragment(LiveSpeaker.USER, "Check Lisbon weather", 0L, 100L)),
                options =
                    VoiceLiveDelegationOptions(
                        request = "Check Lisbon weather",
                        action = VoiceLiveDelegationAction.ASK,
                    ),
            )
            advanceUntilIdle()
            transport.handlers!!.onSpeakingChange(true)
            assertEquals(VoiceLivePhase.SPEAKING, delegate.uiState.value.phase)

            delegate.onWsEvent(WsEvent.MessageToken(token = "It is sunny in Lisbon. Expect ", sessionId = "s1"))
            delegate.onWsEvent(
                WsEvent.MessageComplete(
                    text = "It is sunny in Lisbon. Expect 22 degrees.",
                    sessionId = "s1",
                ),
            )
            assertEquals(VoiceLivePhase.SPEAKING, delegate.uiState.value.phase)

            transport.handlers!!.onUserSpeaking(true)
            assertEquals(VoiceLivePhase.SPEAKING, delegate.uiState.value.phase)

            transport.handlers!!.onSpeakingChange(false)
            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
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
}

class ChatVoiceSessionTest {
    @Test
    fun `call waits for its session, ignores a second tap, and carries no history or grant of the old chat`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val oldHistory = listOf(VoiceLiveHistoryMessage(role = "user", content = emptyList()))
            var history = oldHistory
            val grantCache =
                VoiceLiveGrantCache(
                    mint = { engine, seed, _ ->
                        val token = if (seed.isEmpty()) "fresh" else "old-chat"
                        NetworkResult.Success(VoiceLiveSessionResponse(ok = true, engine = engine.wire, token = token))
                    },
                )
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    grantCache = grantCache,
                    transport = transport,
                    historyProvider = { history },
                )
            // Worst case: a grant for the old chat is already waiting in the cache.
            delegate.refreshStatus(scopeA)
            advanceUntilIdle()

            val session = CompletableDeferred<String?>()
            var prepared = 0
            val prepare: suspend () -> String? = {
                prepared++
                session.await()
            }
            delegate.startCall(prepareSession = prepare)
            delegate.startCall(prepareSession = prepare)
            advanceUntilIdle()

            assertEquals(1, prepared)
            assertEquals(VoiceLivePhase.CONNECTING, delegate.uiState.value.phase)
            assertNull("No transport may exist before the session is confirmed", transport.handlers)

            history = emptyList()
            session.complete(null)
            advanceUntilIdle()

            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
            assertEquals(emptyList<VoiceLiveHistoryMessage>(), transport.startedHistory)
            val grant = grantCache.take(scopeA, VoiceLiveMode.GEMINI_LIVE, transport.startedHistory!!)
            assertEquals("fresh", (grant as NetworkResult.Success).data.token)
            delegate.endCall()
        }

    @Test
    fun `failed session preparation starts no call and leaves the user able to retry`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val service = FakeServiceController()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    serviceController = service,
                )
            delegate.refreshStatus(scopeA)
            advanceUntilIdle()

            delegate.startCall(prepareSession = { "no session" })
            advanceUntilIdle()

            assertEquals(VoiceLivePhase.ERROR, delegate.uiState.value.phase)
            assertEquals("no session", delegate.uiState.value.errorMessage)
            assertNull(transport.handlers)
            assertFalse(service.running)

            delegate.startCall(prepareSession = { null })
            advanceUntilIdle()
            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
            delegate.endCall()
        }

    @Test
    fun `hanging up while the session is created never starts the call`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val service = FakeServiceController()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    serviceController = service,
                )
            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            val session = CompletableDeferred<String?>()
            delegate.startCall(prepareSession = { session.await() })
            advanceUntilIdle()

            delegate.endCall()
            session.complete(null)
            advanceUntilIdle()

            assertEquals(VoiceLivePhase.IDLE, delegate.uiState.value.phase)
            assertNull(transport.handlers)
            assertFalse(service.running)
        }

    @Test
    fun `scope switch while the session is created never starts the call`() =
        runTest {
            // With and without the gateway-ready notification that normally follows a switch.
            for (notified in listOf(true, false)) {
                val transport = FakeVoiceLiveTransport()
                var scope = scopeA
                val delegate =
                    buildDelegate(
                        testScope = this,
                        fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                        transport = transport,
                        scopeProvider = { scope },
                    )
                delegate.refreshStatus(scopeA)
                advanceUntilIdle()
                val session = CompletableDeferred<String?>()
                delegate.startCall(prepareSession = { session.await() })
                advanceUntilIdle()

                scope = scopeB
                if (notified) delegate.onScopeChanged(scopeB)
                session.complete(null)
                advanceUntilIdle()

                assertEquals(VoiceLivePhase.IDLE, delegate.uiState.value.phase)
                assertNull(transport.handlers)
            }
        }

    @Test
    fun `no live engine or no audio focus prepares no session`() =
        runTest {
            var prepared = 0
            val prepare: suspend () -> String? = {
                prepared++
                null
            }
            val noEngine = buildDelegate(testScope = this, fetchStatus = { NetworkResult.Success(chainedStatus()) })
            noEngine.refreshStatus(scopeA)
            advanceUntilIdle()
            noEngine.startCall(prepareSession = prepare)
            advanceUntilIdle()
            assertEquals(VoiceLivePhase.IDLE, noEngine.uiState.value.phase)

            val noFocus =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    audioPlatform = FakeCallAudioPlatform(focusResult = AudioManager.AUDIOFOCUS_REQUEST_FAILED),
                )
            noFocus.refreshStatus(scopeA)
            advanceUntilIdle()
            noFocus.startCall(prepareSession = prepare)
            advanceUntilIdle()
            assertEquals(VoiceLivePhase.ERROR, noFocus.uiState.value.phase)

            assertEquals(0, prepared)
        }

    @Test
    fun `a call that is still closing cannot speak, prompt or hang up in the call that replaced it`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val submitted = mutableListOf<String>()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    submitPrompt = { prompt, _, _ ->
                        submitted += prompt
                        VoiceLiveSubmitResult(accepted = true)
                    },
                )
            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            delegate.startCall()
            advanceUntilIdle()
            val oldCall = transport.handlers!!
            delegate.endCall()
            delegate.startCall()
            advanceUntilIdle()

            val words = LiveTranscriptFragment(LiveSpeaker.USER, "Words for the first agent", 0L, 100L)
            oldCall.onTranscript(words)
            oldCall.onUserHearing(words.text)
            oldCall.onDelegation(
                delegationId = "late",
                context = listOf(words),
                options = VoiceLiveDelegationOptions(request = words.text, action = VoiceLiveDelegationAction.ASK),
            )
            oldCall.onError("late failure", fatal = true)
            oldCall.onClosed("closed", null)
            advanceUntilIdle()

            assertTrue(submitted.isEmpty())
            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
            assertTrue(
                delegate.uiState.value.captions
                    .isEmpty(),
            )
            assertEquals("", delegate.uiState.value.liveHearingText)
            delegate.endCall()
        }

    @Test
    fun `a status reply that lost the race with a switch mints no grant and picks no engine`() =
        runTest {
            val minted = mutableListOf<DataScope>()
            val slowStatus = CompletableDeferred<NetworkResult<VoiceLiveStatusResponse>>()
            var scope = scopeA
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { asked -> if (asked == scopeA) slowStatus.await() else awaitCancellation() },
                    grantCache =
                        VoiceLiveGrantCache(
                            mint = { engine, _, owner ->
                                minted += owner
                                NetworkResult.Success(VoiceLiveSessionResponse(ok = true, engine = engine.wire))
                            },
                        ),
                    scopeProvider = { scope },
                )
            delegate.refreshStatus(scopeA)
            scope = scopeB
            val pending = delegate.refreshStatus(scopeB)

            slowStatus.complete(NetworkResult.Success(geminiAvailableStatus()))
            advanceUntilIdle()

            assertTrue("The new agent's history must not reach the old gateway", minted.isEmpty())
            assertNull(delegate.status.value)
            assertFalse(delegate.statusSettled.value)
            pending?.cancel()
        }

    @Test
    fun `a grant is never reused after a new login or by another saved connection`() =
        runTest {
            val minted = mutableListOf<DataScope>()
            val grantCache =
                VoiceLiveGrantCache(
                    mint = { engine, _, owner ->
                        minted += owner
                        NetworkResult.Success(VoiceLiveSessionResponse(ok = true, engine = engine.wire))
                    },
                )
            grantCache.prewarm(scopeA, VoiceLiveMode.GEMINI_LIVE, emptyList(), this)
            advanceUntilIdle()

            val relogged = scopeA.copy(inMemoryAuthGeneration = 1L)
            val sameServer = scopeA.copy(connectionProfileId = "conn-c")
            grantCache.take(relogged, VoiceLiveMode.GEMINI_LIVE, emptyList())
            grantCache.take(sameServer, VoiceLiveMode.GEMINI_LIVE, emptyList())

            assertEquals(listOf(scopeA, relogged, sameServer), minted)
        }

    @Test
    fun `a call holds the connection from its start until it is over, and its notification can end it`() =
        runTest {
            val held = mutableListOf<DataScope?>()
            val transport = FakeVoiceLiveTransport()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    holdConnection = { held += it },
                    releaseConnection = { held += null },
                )
            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            val session = CompletableDeferred<String?>()
            delegate.startCall(prepareSession = { session.await() })
            advanceUntilIdle()
            assertEquals("Held while still connecting", listOf<DataScope?>(scopeA), held)
            session.complete(null)
            advanceUntilIdle()

            // What the service runs for the actions on the lock screen. No activity is involved.
            VoiceLiveCallController.onToggleMute!!.invoke()
            assertTrue(delegate.uiState.value.isMuted)
            assertEquals(listOf<DataScope?>(scopeA), held)
            VoiceLiveCallController.onHangUp!!.invoke()

            assertEquals(VoiceLivePhase.IDLE, delegate.uiState.value.phase)
            assertFalse(delegate.uiState.value.isMuted)
            assertEquals(listOf(scopeA, null), held)
            assertNull(VoiceLiveCallController.onHangUp)
        }

    @Test
    fun `a mute while the session is still opening is kept and applied when the mic opens`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val service = FakeServiceController()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    serviceController = service,
                )
            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            val session = CompletableDeferred<String?>()
            delegate.startCall(prepareSession = { session.await() })
            advanceUntilIdle()

            VoiceLiveCallController.onToggleMute!!.invoke()
            assertTrue(delegate.uiState.value.isMuted)
            assertEquals(listOf(true), service.muteUpdates)
            assertFalse("No mic exists yet", transport.micMuted)

            // The latest tap is the one the mic must open with.
            VoiceLiveCallController.onToggleMute!!.invoke()
            VoiceLiveCallController.onToggleMute!!.invoke()
            assertTrue(delegate.uiState.value.isMuted)
            session.complete(null)
            advanceUntilIdle()

            assertTrue(transport.micMuted)
            assertTrue(delegate.uiState.value.isMuted)
            assertEquals(VoiceLivePhase.LISTENING, delegate.uiState.value.phase)
            assertEquals(listOf(true, false, true), service.muteUpdates)
            delegate.endCall()
        }
}

class ChatVoiceInputTest {
    @Test
    fun `input retry survives partial captions and clears on an ordinary confirmed turn without delegation`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val delegate = callInProgress(transport)
            val handlers = checkNotNull(transport.handlers)

            handlers.onInputUnconfirmed()
            handlers.onTranscript(LiveTranscriptFragment(LiveSpeaker.ASSISTANT, "Try again.", 0L, 100L))
            handlers.onUserHearing("Can you")
            assertTrue(delegate.uiState.value.inputRetryRequired)

            assertFalse(handlers.onUserUtteranceFinished("Can you hear me?", mayBeEcho = false))
            assertFalse(delegate.uiState.value.inputRetryRequired)
            assertTrue(delegate.uiState.value.isActive)
            delegate.endCall()
        }

    @Test
    fun `spoken controls default off while tap controls still work`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val delegate = callInProgress(transport)
            val handlers = checkNotNull(transport.handlers)

            handlers.onUserUtteranceFinished("Hermes, mute me", mayBeEcho = false)
            handlers.onUserUtteranceFinished("Hermes, hang up", mayBeEcho = false)
            advanceUntilIdle()
            assertTrue(delegate.uiState.value.isActive)
            assertFalse(transport.micMuted)

            delegate.toggleMute()
            assertTrue(transport.micMuted)
            delegate.endCall()
            assertTrue(transport.closed)
        }

    @Test
    fun `stale addressed final cannot mute again after manual unmute and ID-less speech start`() =
        runTest {
            val socket = mockk<WebSocket>(relaxed = true)
            val audio = mockk<LiveAudioEngine>(relaxed = true)
            every { audio.isPlaybackIdle() } returns true
            every { audio.playback } returns PlaybackBargeInTracker()
            lateinit var listener: WebSocketListener
            val client = mockk<OkHttpClient>()
            every { client.newWebSocket(any(), any()) } answers {
                listener = secondArg()
                listener.onOpen(socket, mockk<Response>())
                socket
            }
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    spokenCallConsent = { optedIn },
                    transportFactory =
                        VoiceLiveTransportFactory { engine, dataScope, handlers, transportScope ->
                            RealtimeSocketTransport(
                                engine = engine,
                                scope = dataScope,
                                grantCache = null,
                                mintSession = {
                                    NetworkResult.Success(
                                        VoiceLiveSessionResponse(
                                            ok = true,
                                            engine = engine.wire,
                                            token = "test-token",
                                            url = "wss://example.test/realtime",
                                            sessionUpdate = buildJsonObject { put("type", "session.update") },
                                        ),
                                    )
                                },
                                audioEngine = audio,
                                handlers = handlers,
                                okHttpClient = client,
                                coroutineScope = transportScope,
                            )
                        },
                )
            try {
                delegate.startCall(engineOverride = VoiceLiveMode.GROK_LIVE)
                runCurrent()
                listener.onMessage(socket, """{"type":"session.updated"}""")
                val muteFinal =
                    buildJsonObject {
                        put("type", "input_audio_transcription.completed")
                        put("item_id", "old")
                        put("transcript", "Hermes, mute me.")
                    }.toString()
                listener.onMessage(socket, """{"type":"input_audio_buffer.speech_started","item_id":"old"}""")
                listener.onMessage(socket, muteFinal)
                runCurrent()
                assertTrue(delegate.uiState.value.isMuted)
                delegate.toggleMute()
                assertFalse(delegate.uiState.value.isMuted)

                listener.onMessage(socket, """{"type":"input_audio_buffer.speech_started"}""")
                listener.onMessage(socket, muteFinal)
                runCurrent()
                assertTrue(delegate.uiState.value.isActive)
                assertFalse(delegate.uiState.value.isMuted)
            } finally {
                delegate.endCall()
            }
        }

    @Test
    fun `revoking consent drops a queued command even after re-enabling`() =
        runTest {
            var consent: Any? = Any()
            val transport = FakeVoiceLiveTransport()
            val delegate = callInProgress(transport, spokenCallConsent = { consent })
            val handlers = checkNotNull(transport.handlers)
            assertTrue(handlers.onUserUtteranceFinished("Hermes, mute me", mayBeEcho = false))
            consent = null
            advanceUntilIdle()
            assertFalse(transport.micMuted)

            consent = Any()
            assertTrue(handlers.onUserUtteranceFinished("Hermes, hang up", mayBeEcho = false))
            consent = Any() // Disabled and enabled again before the main thread ran the command.
            advanceUntilIdle()
            assertTrue(delegate.uiState.value.isActive)
            delegate.endCall()
        }

    @Test
    fun `asking to end the call hangs up even when the voice never passes it on`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val service = FakeServiceController()
            val delegate = callInProgress(transport, service, spokenCallConsent = { optedIn })
            val handlers = checkNotNull(transport.handlers)

            transport.userSays("Hermes, end")
            transport.userSays("the call now?")
            advanceUntilIdle()

            assertTrue(delegate.uiState.value.isActive)
            assertTrue(handlers.onUserUtteranceFinished("Hermes, end the call now?", mayBeEcho = false))
            advanceUntilIdle()
            assertEquals(VoiceLivePhase.IDLE, delegate.uiState.value.phase)
            assertTrue(transport.closed)
            assertFalse(service.running)
        }

    @Test
    fun `a sentence that only starts like a command does not hang up`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val delegate = callInProgress(transport)

            transport.userSays("End the call")
            advanceUntilIdle() // A pause is not a final transcript.
            assertTrue(delegate.uiState.value.isActive)
            transport.userSays("recording feature, how does it work?")
            assertFalse(
                transport.handlers!!.onUserUtteranceFinished(
                    "End the call recording feature, how does it work?",
                    mayBeEcho = false,
                ),
            )
            advanceUntilIdle()

            assertFalse(transport.closed)
            assertTrue(delegate.uiState.value.isActive)
            delegate.endCall()
        }

    @Test
    fun `the voice's own goodbye does not hang up`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val delegate = callInProgress(transport, spokenCallConsent = { optedIn })
            val handlers = checkNotNull(transport.handlers)
            handlers.onTranscript(LiveTranscriptFragment(LiveSpeaker.ASSISTANT, "Hermes, hang up.", 0L, 100L))
            assertTrue(handlers.onUserUtteranceFinished("Hermes, hang up.", mayBeEcho = true))
            advanceUntilIdle()

            assertTrue(delegate.uiState.value.isActive)
            delegate.endCall()
        }

    @Test
    fun `hang up during playback is rejected even when playback drains before command dispatch`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val service = FakeServiceController()
            val audio = FakeCallAudioPlatform()
            val delegate = callInProgress(transport, service, audio, spokenCallConsent = { optedIn })
            val handlers = checkNotNull(transport.handlers)

            handlers.onSpeakingChange(true)
            assertTrue(handlers.onUserUtteranceFinished("Hermes, hang up.", mayBeEcho = false))
            handlers.onSpeakingChange(false)
            advanceUntilIdle()
            assertTrue(delegate.uiState.value.isActive)
            assertFalse(transport.closed)
            assertTrue(service.running)
            assertEquals(R.string.voice_live_hangup_rejected, delegate.uiState.value.commandRejection)
            assertEquals(1, audio.rejectionTones)

            assertTrue(handlers.onUserUtteranceFinished("Hermes, hang up.", mayBeEcho = false))
            advanceUntilIdle()
            assertTrue(transport.closed)
            assertFalse(service.running)
            assertNull(delegate.uiState.value.commandRejection)
            assertEquals(1, audio.rejectionTones)
        }

    @Test
    fun `echo flagged mute after playback is rejected until a clean retry`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val audio = FakeCallAudioPlatform()
            val delegate = callInProgress(transport, audioPlatform = audio, spokenCallConsent = { optedIn })
            val handlers = checkNotNull(transport.handlers)

            handlers.onSpeakingChange(true)
            handlers.onSpeakingChange(false)
            assertTrue(handlers.onUserUtteranceFinished("Hermes, mute me.", mayBeEcho = true))
            advanceUntilIdle()
            assertFalse(transport.micMuted)
            assertFalse(delegate.uiState.value.isMuted)
            assertEquals(R.string.voice_live_mute_rejected, delegate.uiState.value.commandRejection)
            assertEquals(1, audio.rejectionTones)

            handlers.onSpeakingChange(true)
            handlers.onSpeakingChange(false)
            assertEquals(R.string.voice_live_mute_rejected, delegate.uiState.value.commandRejection)
            assertFalse(transport.micMuted)

            assertTrue(handlers.onUserUtteranceFinished("Hermes, mute me.", mayBeEcho = false))
            advanceUntilIdle()
            assertTrue(transport.micMuted)
            assertTrue(delegate.uiState.value.isMuted)
            assertNull(delegate.uiState.value.commandRejection)
            assertEquals(1, audio.rejectionTones)
            delegate.endCall()
        }

    @Test
    fun `asking to be muted mutes once and never unmutes or mutes again by itself`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val delegate = callInProgress(transport, spokenCallConsent = { optedIn })
            val handlers = checkNotNull(transport.handlers)
            transport.userSays("Hermes, mute me.")
            assertTrue(handlers.onUserUtteranceFinished("Hermes, mute me.", mayBeEcho = false))
            advanceUntilIdle()
            assertTrue(transport.micMuted)

            delegate.toggleMute()
            transport.userSays("Thanks.")
            advanceUntilIdle()
            assertFalse(transport.micMuted)
            assertFalse(delegate.uiState.value.isMuted)
            delegate.endCall()
        }

    @Test
    fun `a model restatement is not carried out as a local command`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val prompts = mutableListOf<String>()
            val delegate =
                callInProgress(transport, spokenCallConsent = { optedIn }) { prompt, _, _ ->
                    prompts += prompt
                    VoiceLiveSubmitResult(accepted = true)
                }

            transport.handlers!!.onDelegation(
                delegationId = "del-end",
                context = emptyList(),
                options =
                    VoiceLiveDelegationOptions(
                        request = "Hermes, hang up",
                        action = VoiceLiveDelegationAction.ASK,
                    ),
            )
            advanceUntilIdle()

            assertTrue(prompts.isEmpty())
            assertTrue(delegate.uiState.value.isActive)
            delegate.endCall()
        }

    @Test
    fun `caption revision advances after the display history reaches its cap`() =
        runTest {
            val transport = FakeVoiceLiveTransport()
            val delegate = callInProgress(transport)
            val handlers = checkNotNull(transport.handlers)
            repeat(62) { index ->
                handlers.onTranscript(
                    LiveTranscriptFragment(LiveSpeaker.USER, "Words $index", 0L, 100L, item = "item-$index"),
                )
            }
            assertEquals(60, delegate.uiState.value.captions.size)
            assertEquals(62, delegate.uiState.value.transcriptRevision)
            assertEquals(
                "Words 61",
                delegate.uiState.value.captions
                    .last()
                    .text,
            )
            delegate.endCall()
        }

    @Test
    fun `user words are reported and reset on a new call`() =
        runTest {
            val heard = mutableListOf<Boolean>()
            val transport = FakeVoiceLiveTransport()
            val delegate =
                buildDelegate(
                    testScope = this,
                    fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
                    transport = transport,
                    onUserWords = heard::add,
                )
            delegate.refreshStatus(scopeA)
            advanceUntilIdle()
            delegate.startCall()
            advanceUntilIdle()
            transport.userSays("Hello there")
            assertEquals(listOf(false, true), heard)
            delegate.endCall()
            delegate.startCall()
            advanceUntilIdle()
            assertEquals(listOf(false, true, false), heard)
            delegate.endCall()
        }
}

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

private val optedIn = Any()

private fun TestScope.callInProgress(
    transport: FakeVoiceLiveTransport,
    service: FakeServiceController = FakeServiceController(),
    audioPlatform: FakeCallAudioPlatform = FakeCallAudioPlatform(),
    spokenCallConsent: () -> Any? = { null },
    submitPrompt: suspend (String, String?, Long) -> VoiceLiveSubmitResult = { _, _, _ ->
        VoiceLiveSubmitResult(accepted = true)
    },
): ChatVoiceLiveDelegate {
    val delegate =
        buildDelegate(
            testScope = this,
            fetchStatus = { NetworkResult.Success(geminiAvailableStatus()) },
            transport = transport,
            serviceController = service,
            audioPlatform = audioPlatform,
            submitPrompt = submitPrompt,
            spokenCallConsent = spokenCallConsent,
        )
    delegate.refreshStatus(scopeA)
    advanceUntilIdle()
    delegate.startCall()
    advanceUntilIdle()
    return delegate
}

private fun FakeVoiceLiveTransport.userSays(text: String) =
    handlers!!.onTranscript(LiveTranscriptFragment(LiveSpeaker.USER, text, 0L, 100L))

private fun chainedStatus(): VoiceLiveStatusResponse =
    VoiceLiveStatusResponse(ok = true, mode = "chained", selected = "chained", available = false)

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
    historyProvider: () -> List<VoiceLiveHistoryMessage> = { history },
    scopeProvider: () -> DataScope? = { scopeA },
    submitPrompt: suspend (String, String?, Long) -> VoiceLiveSubmitResult = { _, _, _ ->
        VoiceLiveSubmitResult(accepted = true)
    },
    holdConnection: (DataScope) -> Unit = {},
    releaseConnection: () -> Unit = {},
    onUserWords: (Boolean) -> Unit = {},
    spokenCallConsent: () -> Any? = { null },
    transportFactory: VoiceLiveTransportFactory =
        VoiceLiveTransportFactory { _, _, handlers, _ ->
            transport.handlers = handlers
            transport
        },
): ChatVoiceLiveDelegate =
    ChatVoiceLiveDelegate(
        fetchStatus = fetchStatus,
        grantCache = grantCache,
        transportFactory = transportFactory,
        audioRouterFactory = { onFocusLost -> CallAudioRouter(audioPlatform, onFocusLost) },
        serviceController = serviceController,
        scopeProvider = scopeProvider,
        historyProvider = historyProvider,
        submitDelegatedPrompt = submitPrompt,
        coroutineScope = testScope,
        enableElapsedTicker = false,
        holdConnection = holdConnection,
        releaseConnection = releaseConnection,
        onUserWords = onUserWords,
        spokenCallConsent = spokenCallConsent,
    )

private class FakeVoiceLiveTransport : VoiceLiveTransport {
    var handlers: VoiceLiveHandlers? = null
    var startedHistory: List<VoiceLiveHistoryMessage>? = null
    val thoughtNotes = mutableListOf<Pair<String?, String>>()
    val spokenLines = mutableListOf<Pair<String?, String>>()
    val silenced = mutableListOf<Boolean>()
    var droppedQueuedCount = 0
    var closed = false
    var micMuted = false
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
    ) = Unit

    override fun wrapUp(
        delegationId: String?,
        fullAnswer: String,
        remainingItems: Int,
    ) = Unit

    override fun instruct(content: String) = Unit

    override fun setMuted(muted: Boolean) {
        micMuted = muted
    }

    override fun setVoiceSilenced(silenced: Boolean) {
        this.silenced += silenced
    }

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
    val muteUpdates = mutableListOf<Boolean>()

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
    ) {
        muteUpdates += isMuted
    }

    override fun stop() {
        running = false
    }
}

private class FakeCallAudioPlatform(
    private val focusResult: Int = AudioManager.AUDIOFOCUS_REQUEST_GRANTED,
) : CallAudioPlatform {
    var rejectionTones = 0
        private set
    private var audioMode: Int = AudioManager.MODE_NORMAL
    private var active: CallAudioRoute = CallAudioRoute.EARPIECE
    private var focusListener: ((Int) -> Unit)? = null

    override fun playCommandRejected() {
        rejectionTones++
    }

    override fun currentMode(): Int = audioMode

    override fun setMode(mode: Int) {
        audioMode = mode
    }

    override fun requestFocus(
        gain: Int,
        listener: (Int) -> Unit,
    ): Int {
        focusListener = listener
        return focusResult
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
