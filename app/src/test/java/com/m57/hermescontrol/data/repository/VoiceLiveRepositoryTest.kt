package com.m57.hermescontrol.data.repository

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.VoiceLiveHistoryContent
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.voiceLiveKeyRejection
import com.m57.hermescontrol.data.ws.contract.PromptSubmitParams
import com.m57.hermescontrol.data.ws.contract.PromptSubmitResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceLiveRepositoryTest {
    private fun serviceFor(
        scope: DataScope,
        timeoutMs: Long,
    ): HermesApiService {
        assertTrue(timeoutMs > 0)
        return Retrofit
            .Builder()
            .baseUrl(ServerEndpoint.parseForBuild(scope.baseUrl).baseUrl)
            .addConverterFactory(OkHttpProvider.json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(HermesApiService::class.java)
    }

    private fun scopeFor(
        server: MockWebServer,
        profile: String = "work",
        connectionId: String = "conn",
    ): DataScope =
        DataScope(
            connectionProfileId = connectionId,
            baseUrl = server.url("/").toString().trimEnd('/'),
            activeProfileId = profile,
        )

    private fun jsonResponse(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    @Test
    fun fetchStatus_parsesModernMultiEnginePayload() =
        runTest {
            MockWebServer().use { server ->
                server.enqueue(
                    jsonResponse(
                        """
                        {
                          "ok": true,
                          "selected": "auto",
                          "mode": "grok-live",
                          "available": true,
                          "reason": null,
                          "source": "xAI API key",
                          "auth": "auto",
                          "credentials": {"subscription": false, "api_key": true},
                          "model": "grok-voice-latest",
                          "voice": "ara",
                          "greeting": true,
                          "engines": {
                            "gpt-live": {
                              "available": true, "reason": null, "source": "ChatGPT subscription",
                              "auth": "auto",
                              "credentials": {"subscription": true, "api_key": false, "nous": false},
                              "nous_login": "ready", "model": "gpt-live-1.1-codex", "voice": ""
                            },
                            "grok-live": {
                              "available": true, "reason": null, "source": "xAI API key", "auth": "auto",
                              "credentials": {"subscription": false, "api_key": true},
                              "model": "grok-voice-latest", "voice": "ara"
                            },
                            "gemini-live": {
                              "available": false, "reason": "no Gemini API key", "source": null,
                              "auth": "api_key",
                              "credentials": {"subscription": false, "api_key": false},
                              "model": "gemini-3.8-live", "voice": "Kore"
                            },
                            "elevenlabs-live": {
                              "available": false, "reason": "no ElevenLabs API key", "source": null,
                              "auth": "api_key",
                              "credentials": {"subscription": false, "api_key": false},
                              "model": "eleven_realtime_v1_mini", "voice": "brian"
                            }
                          }
                        }
                        """.trimIndent(),
                    ),
                )
                val scope = scopeFor(server)
                val repository =
                    VoiceLiveRepository(
                        scopeProvider = { scope },
                        serviceProvider = ::serviceFor,
                    )

                val result = repository.fetchStatus()
                val status = (result as NetworkResult.Success).data

                assertEquals("auto", status.selected)
                assertEquals("grok-live", status.mode)
                assertEquals(VoiceLiveMode.GROK_LIVE, status.activeLiveEngine)
                assertTrue(status.hasAvailableLiveEngine)
                assertEquals(4, status.engines.size)
                val gpt = status.engines["gpt-live"]
                assertNotNull(gpt)
                assertTrue(gpt!!.available)
                assertEquals("ready", gpt.nousLogin)
                assertFalse(gpt.credentials!!.nous!!)
                assertEquals("gpt-live-1.1-codex", gpt.model)
                assertEquals("Kore", status.engines["gemini-live"]!!.voice)
                assertNull(status.engines["gemini-live"]!!.source)
                assertTrue(status.greeting)

                val request = server.takeRequest()
                assertEquals("GET", request.method)
                assertEquals("/api/audio/voice-live/status", request.requestUrl?.encodedPath)
                assertEquals("work", request.requestUrl?.queryParameter("profile"))
            }
        }

    @Test
    fun fetchStatus_synthesizesLegacyGptLiveRow() =
        runTest {
            MockWebServer().use { server ->
                server.enqueue(
                    jsonResponse(
                        """
                        {
                          "ok": true,
                          "available": true,
                          "reason": null,
                          "model": "gpt-live-1.1-codex",
                          "voice": "cove",
                          "greeting": true,
                          "auth": "auto",
                          "credentials": {"subscription": true, "api_key": false, "nous": false}
                        }
                        """.trimIndent(),
                    ),
                )
                val scope = scopeFor(server)
                val repository =
                    VoiceLiveRepository(
                        scopeProvider = { scope },
                        serviceProvider = ::serviceFor,
                    )

                val status = (repository.fetchStatus() as NetworkResult.Success).data

                assertEquals(listOf("gpt-live"), status.engines.keys.toList())
                val gpt = status.engines["gpt-live"]!!
                assertTrue(gpt.available)
                assertEquals("gpt-live-1.1-codex", gpt.model)
                assertNull(gpt.source)
                assertEquals("gpt-live", status.mode)
                assertEquals("gpt-live", status.selected)
                assertEquals(VoiceLiveMode.GPT_LIVE, status.activeLiveEngine)
                assertTrue(status.hasAvailableLiveEngine)
            }
        }

    @Test
    fun fetchStatus_legacyUnavailableSynthesizesChainedMode() =
        runTest {
            MockWebServer().use { server ->
                server.enqueue(
                    jsonResponse(
                        """{"ok": true, "available": false, "reason": "sign in to ChatGPT", "greeting": false}""",
                    ),
                )
                val scope = scopeFor(server)
                val repository =
                    VoiceLiveRepository(
                        scopeProvider = { scope },
                        serviceProvider = ::serviceFor,
                    )

                val status = (repository.fetchStatus() as NetworkResult.Success).data

                assertEquals(listOf("gpt-live"), status.engines.keys.toList())
                assertFalse(status.engines["gpt-live"]!!.available)
                assertEquals("chained", status.mode)
                assertNull(status.activeLiveEngine)
                assertFalse(status.hasAvailableLiveEngine)
            }
        }

    @Test
    fun createSession_decodesStructured502ApiKeyRejected() =
        runTest {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse()
                        .setResponseCode(502)
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """
                            {"detail": {"kind": "api_key_rejected",
                                        "message": "Incorrect API key provided: sk-secret.",
                                        "key": "OPENAI_API_KEY"}}
                            """.trimIndent(),
                        ),
                )
                val scope = scopeFor(server)
                val repository =
                    VoiceLiveRepository(
                        scopeProvider = { scope },
                        serviceProvider = ::serviceFor,
                    )
                val sdp = "v=0\r\no=- 1 1 IN IP4 127.0.0.1\r\n"
                val history =
                    listOf(
                        VoiceLiveHistoryMessage(
                            role = "user",
                            content = listOf(VoiceLiveHistoryContent(type = "input_text", text = "hello")),
                        ),
                    )

                val result =
                    repository.createSession(
                        engine = VoiceLiveMode.GPT_LIVE,
                        sdp = sdp,
                        history = history,
                        scope = scope,
                    )

                val failure = result as NetworkResult.Failure
                val http = failure.error as NetworkError.Http
                assertEquals(502, http.code)
                assertEquals("Incorrect API key provided: sk-secret.", http.message)
                val rejected = http.voiceLiveKeyRejection()
                assertNotNull(rejected)
                assertEquals("api_key_rejected", rejected!!.kind)
                assertEquals("Incorrect API key provided: sk-secret.", rejected.message)
                assertEquals("OPENAI_API_KEY", rejected.key)

                val request = server.takeRequest()
                assertEquals("POST", request.method)
                assertEquals("/api/audio/voice-live/session", request.requestUrl?.encodedPath)
                assertEquals("work", request.requestUrl?.queryParameter("profile"))
                val sent = OkHttpProvider.json.parseToJsonElement(request.body.readUtf8()).jsonObject
                assertEquals("gpt-live", sent["engine"]?.jsonPrimitive?.content)
                assertEquals(sdp, sent["sdp"]?.jsonPrimitive?.content)
                val sentHistory = sent["history"]?.jsonArray
                assertNotNull(sentHistory)
                assertEquals(1, sentHistory!!.size)
                val first = sentHistory[0].jsonObject
                assertEquals("message", first["type"]?.jsonPrimitive?.content)
                assertEquals("user", first["role"]?.jsonPrimitive?.content)
                val part = first["content"]!!.jsonArray[0].jsonObject
                assertEquals("input_text", part["type"]?.jsonPrimitive?.content)
                assertEquals("hello", part["text"]?.jsonPrimitive?.content)
            }
        }

    @Test
    fun createSession_decodesWebSocketGrantAndAuthFallback() =
        runTest {
            MockWebServer().use { server ->
                server.enqueue(
                    jsonResponse(
                        """
                        {
                          "ok": true,
                          "engine": "grok-live",
                          "token": "xai-secret-token",
                          "expires_at": 1734300000,
                          "url": "wss://api.x.ai/v1/realtime?model=grok-voice-latest",
                          "model": "grok-voice-latest",
                          "voice": "ara",
                          "session_update": {
                            "type": "session.update",
                            "session": {"voice": "ara", "instructions": "You are Hermes."}
                          },
                          "auth_fallback": {
                            "reason": "quota",
                            "detail": "SuperGrok allowance spent",
                            "from": "subscription",
                            "to": "api_key"
                          },
                          "greeting": "Hey, what's up?"
                        }
                        """.trimIndent(),
                    ),
                )
                val scope = scopeFor(server)
                val repository =
                    VoiceLiveRepository(
                        scopeProvider = { scope },
                        serviceProvider = ::serviceFor,
                    )

                val result =
                    repository.createSession(
                        engine = VoiceLiveMode.GROK_LIVE,
                        scope = scope,
                    )
                val session = (result as NetworkResult.Success).data

                assertEquals("grok-live", session.engine)
                assertEquals("xai-secret-token", session.token)
                assertEquals("wss://api.x.ai/v1/realtime?model=grok-voice-latest", session.url)
                assertEquals("grok-voice-latest", session.model)
                assertEquals("ara", session.voice)
                assertNotNull(session.sessionUpdate)
                assertEquals("Hey, what's up?", session.greeting)
                assertEquals("quota", session.authFallback?.reason)
                assertEquals("subscription", session.authFallback?.from)
                assertEquals("api_key", session.authFallback?.to)
                assertEquals("SuperGrok allowance spent", session.authFallback?.detail)
                assertNotNull(session.expiresAt)
                val request = server.takeRequest()
                val sent = OkHttpProvider.json.parseToJsonElement(request.body.readUtf8()).jsonObject
                assertEquals("grok-live", sent["engine"]?.jsonPrimitive?.content)
            }
        }

    @Test
    fun createSession_decodesGeminiTokenAndForwardsReconnectKnobs() =
        runTest {
            MockWebServer().use { server ->
                server.enqueue(
                    jsonResponse(
                        """
                        {
                          "ok": true,
                          "engine": "gemini-live",
                          "token": "gemini-ephemeral",
                          "ws_url": "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContentConstrained",
                          "model": "gemini-3.8-live",
                          "voice": "Kore",
                          "expires_at": "2026-12-15T18:00:00Z",
                          "resumed": true,
                          "greeting": "Hi there!"
                        }
                        """.trimIndent(),
                    ),
                )
                val scope = scopeFor(server)
                val repository =
                    VoiceLiveRepository(
                        scopeProvider = { scope },
                        serviceProvider = ::serviceFor,
                    )

                val session =
                    (
                        repository.createSession(
                            engine = VoiceLiveMode.GEMINI_LIVE,
                            resumeHandle = "resume/handle-1",
                            noSearch = true,
                            model = "gemini-3.8-live",
                            voice = "Kore",
                            scope = scope,
                        ) as NetworkResult.Success
                    ).data

                assertEquals("gemini-ephemeral", session.token)
                assertTrue(session.wsUrl!!.startsWith("wss://generativelanguage.googleapis.com/"))
                assertEquals("gemini-3.8-live", session.model)
                assertEquals("Kore", session.voice)
                assertEquals(true, session.resumed)
                assertEquals("Hi there!", session.greeting)

                val sent =
                    OkHttpProvider.json
                        .parseToJsonElement(server.takeRequest().body.readUtf8())
                        .jsonObject
                assertEquals("gemini-live", sent["engine"]?.jsonPrimitive?.content)
                assertEquals("resume/handle-1", sent["resume_handle"]?.jsonPrimitive?.content)
                assertEquals(true, sent["no_search"]?.jsonPrimitive?.boolean)
                assertEquals("gemini-3.8-live", sent["model"]?.jsonPrimitive?.content)
                assertEquals("Kore", sent["voice"]?.jsonPrimitive?.content)
            }
        }

    @Test
    fun fetchGeminiModels_decodesCatalogueAndForwardsIncludeAll() =
        runTest {
            MockWebServer().use { server ->
                server.enqueue(
                    jsonResponse(
                        """
                        {
                          "ok": true,
                          "available": true,
                          "models": [
                            {"id": "gemini-3.8-live", "label": "Gemini 3.8 Live",
                             "description": "Conversational", "conversational": true}
                          ],
                          "default": "gemini-3.8-live"
                        }
                        """.trimIndent(),
                    ),
                )
                val scope = scopeFor(server)
                val repository =
                    VoiceLiveRepository(
                        scopeProvider = { scope },
                        serviceProvider = ::serviceFor,
                    )

                val data =
                    (
                        repository.fetchGeminiModels(
                            includeAll = true,
                            scope = scope,
                        ) as NetworkResult.Success
                    ).data

                assertTrue(data.available)
                assertEquals("gemini-3.8-live", data.defaultModel)
                assertEquals("gemini-3.8-live", data.models.single().id)
                val request = server.takeRequest()
                assertEquals("/api/audio/voice-live/gemini/models", request.requestUrl?.encodedPath)
                assertEquals("true", request.requestUrl?.queryParameter("include_all"))
                assertEquals("work", request.requestUrl?.queryParameter("profile"))
            }
        }

    @Test
    fun releaseSession_usesOpeningScopeAfterProfileSwitchAndFiresAtMostOnce() =
        runTest {
            MockWebServer().use { openingServer ->
                MockWebServer().use { currentServer ->
                    val openingScope = scopeFor(openingServer, profile = "work", connectionId = "conn-a")
                    val currentScope = scopeFor(currentServer, profile = "personal", connectionId = "conn-b")
                    openingServer.enqueue(
                        jsonResponse(
                            """{"ok": true, "outcome": "confirmed", "usage": {"seconds": 42.5}}""",
                        ),
                    )
                    currentServer.enqueue(jsonResponse("""{"ok": true, "outcome": "confirmed"}"""))
                    var activeScope = openingScope
                    val repository =
                        VoiceLiveRepository(
                            scopeProvider = { activeScope },
                            serviceProvider = ::serviceFor,
                        )
                    activeScope = currentScope

                    val first =
                        repository.releaseSession(
                            engine = VoiceLiveMode.GPT_LIVE,
                            releaseId = "release-1",
                            scope = openingScope,
                        )
                    val released = (first as NetworkResult.Success).data
                    assertTrue(released.ok)
                    assertEquals("confirmed", released.outcome)
                    assertNotNull(released.usage)

                    val request = openingServer.takeRequest()
                    assertEquals("POST", request.method)
                    assertEquals("/api/audio/voice-live/release", request.requestUrl?.encodedPath)
                    assertEquals("work", request.requestUrl?.queryParameter("profile"))
                    val body = OkHttpProvider.json.parseToJsonElement(request.body.readUtf8()).jsonObject
                    assertEquals("gpt-live", body["engine"]?.jsonPrimitive?.content)
                    assertEquals("release-1", body["release_id"]?.jsonPrimitive?.content)
                    assertEquals(0, currentServer.requestCount)

                    val duplicate =
                        repository.releaseSession(
                            engine = VoiceLiveMode.GPT_LIVE,
                            releaseId = "release-1",
                            scope = openingScope,
                        )
                    val duplicateBody = (duplicate as NetworkResult.Success).data
                    assertEquals("unknown", duplicateBody.outcome)
                    assertEquals(1, openingServer.requestCount)
                    assertEquals(0, currentServer.requestCount)
                }
            }
        }

    @Test
    fun releaseSession_tolerates404AndSkipsBlankIds() =
        runTest {
            MockWebServer().use { server ->
                val scope = scopeFor(server)
                val repository =
                    VoiceLiveRepository(
                        scopeProvider = { scope },
                        serviceProvider = ::serviceFor,
                    )

                val skipped =
                    repository.releaseSession(
                        engine = VoiceLiveMode.GPT_LIVE,
                        releaseId = "",
                        scope = scope,
                    )
                assertEquals("unknown", (skipped as NetworkResult.Success).data.outcome)
                assertEquals(0, server.requestCount)

                server.enqueue(
                    MockResponse()
                        .setResponseCode(404)
                        .setBody("""{"detail": "Not Found"}"""),
                )
                val missing =
                    repository.releaseSession(
                        engine = VoiceLiveMode.GPT_LIVE,
                        releaseId = "legacy-release",
                        scope = scope,
                    )
                assertEquals("unknown", (missing as NetworkResult.Success).data.outcome)
                assertEquals(1, server.requestCount)
            }
        }

    @Test
    fun grantCache_prewarmsOnlyWebSocketEnginesAndIsSingleUsePerScope() =
        runTest {
            var now = 1_000L
            var tokenSeq = 0
            val minted = mutableListOf<Pair<VoiceLiveMode, DataScope>>()
            val cache =
                VoiceLiveGrantCache(
                    mint = { engine, _, scope ->
                        minted += engine to scope
                        tokenSeq += 1
                        NetworkResult.Success(
                            VoiceLiveSessionResponse(
                                ok = true,
                                engine = engine.wire,
                                token = "grant-$tokenSeq",
                            ),
                        )
                    },
                    nowMs = { now },
                )
            val scopeA = DataScope("conn-a", "http://gateway-a.test:9119", "work")
            val otherProfile = DataScope("conn-a", "http://gateway-a.test:9119", "personal")
            val otherGateway = DataScope("conn-b", "http://gateway-b.test:9119", "work")
            val history =
                listOf(
                    VoiceLiveHistoryMessage(
                        role = "user",
                        content = listOf(VoiceLiveHistoryContent(type = "input_text", text = "hello")),
                    ),
                )

            assertNull(cache.prewarm(scopeA, VoiceLiveMode.GPT_LIVE, history, this))
            assertEquals(0, minted.size)

            val warmed = cache.prewarm(scopeA, VoiceLiveMode.GEMINI_LIVE, history, this)
            assertNotNull(warmed)
            advanceUntilIdle()
            val repeated = cache.prewarm(scopeA, VoiceLiveMode.GEMINI_LIVE, history, this)
            assertEquals(warmed, repeated)
            assertEquals(1, minted.size)

            val profileSwitch = cache.take(otherProfile, VoiceLiveMode.GEMINI_LIVE, history)
            assertEquals("grant-2", (profileSwitch as NetworkResult.Success).data.token)
            assertEquals(otherProfile, minted[1].second)

            val gatewaySwitch = cache.take(otherGateway, VoiceLiveMode.GEMINI_LIVE, history)
            assertEquals("grant-3", (gatewaySwitch as NetworkResult.Success).data.token)
            assertEquals(otherGateway, minted[2].second)

            val first = cache.take(scopeA, VoiceLiveMode.GEMINI_LIVE, history)
            assertEquals("grant-1", (first as NetworkResult.Success).data.token)
            assertEquals(3, minted.size)

            val second = cache.take(scopeA, VoiceLiveMode.GEMINI_LIVE, history)
            assertEquals("grant-4", (second as NetworkResult.Success).data.token)
            assertEquals(4, minted.size)
            assertEquals(scopeA, minted.last().second)
            assertEquals(VoiceLiveMode.GEMINI_LIVE, minted.last().first)
        }

    @Test
    fun grantCache_expiresStaleGrantsAndRejectsMismatchedHistoryOrFailedPrewarm() =
        runTest {
            var now = 10_000L
            var tokenSeq = 0
            var failMint = false
            val mintedHistory = mutableListOf<List<VoiceLiveHistoryMessage>>()
            val cache =
                VoiceLiveGrantCache(
                    mint = { engine, history, _ ->
                        mintedHistory += history
                        if (failMint) {
                            NetworkResult.Failure(NetworkError.Http(503, "no credential"))
                        } else {
                            tokenSeq += 1
                            NetworkResult.Success(
                                VoiceLiveSessionResponse(
                                    ok = true,
                                    engine = engine.wire,
                                    token = "token-$tokenSeq",
                                ),
                            )
                        }
                    },
                    nowMs = { now },
                )
            val scope = DataScope("conn-a", "http://gateway-a.test:9119", "work")
            val historyA =
                listOf(
                    VoiceLiveHistoryMessage(
                        role = "user",
                        content = listOf(VoiceLiveHistoryContent(type = "input_text", text = "first")),
                    ),
                )
            val historyB =
                listOf(
                    VoiceLiveHistoryMessage(
                        role = "user",
                        content = listOf(VoiceLiveHistoryContent(type = "input_text", text = "second")),
                    ),
                )

            cache.prewarm(scope, VoiceLiveMode.GEMINI_LIVE, historyA, this)
            advanceUntilIdle()
            now += VoiceLiveGrantCache.TTL_GEMINI_LIVE_MS
            val expired = cache.take(scope, VoiceLiveMode.GEMINI_LIVE, historyA)
            assertEquals("token-2", (expired as NetworkResult.Success).data.token)
            assertEquals(2, mintedHistory.size)

            cache.prewarm(scope, VoiceLiveMode.GEMINI_LIVE, historyA, this)
            advanceUntilIdle()
            val mismatched = cache.take(scope, VoiceLiveMode.GEMINI_LIVE, historyB)
            assertEquals("token-4", (mismatched as NetworkResult.Success).data.token)
            assertEquals(historyB, mintedHistory.last())

            val elevenStart = now
            now += 100_000L
            cache.prewarm(scope, VoiceLiveMode.ELEVENLABS_LIVE, historyA, this)
            advanceUntilIdle()
            now = elevenStart + VoiceLiveGrantCache.TTL_ELEVENLABS_LIVE_MS - 1
            val stillFresh = cache.take(scope, VoiceLiveMode.ELEVENLABS_LIVE, historyA)
            assertEquals("token-5", (stillFresh as NetworkResult.Success).data.token)
            assertEquals(5, mintedHistory.size)

            failMint = true
            cache.prewarm(scope, VoiceLiveMode.GEMINI_LIVE, historyA, this)
            advanceUntilIdle()
            failMint = false
            val retried = cache.take(scope, VoiceLiveMode.GEMINI_LIVE, historyA)
            assertEquals("token-6", (retried as NetworkResult.Success).data.token)
            assertEquals(7, mintedHistory.size)
        }

    @Test
    fun promptSubmitParams_serializesVoiceFieldsAndResultDecodesVoiceStopped() {
        val base =
            OkHttpProvider.json
                .encodeToJsonElement(
                    PromptSubmitParams.serializer(),
                    PromptSubmitParams(sessionId = "s1", text = "hello"),
                ).jsonObject
        assertFalse(base.containsKey("surface"))
        assertFalse(base.containsKey("voice_context"))
        assertFalse(base.containsKey("voice_turn"))

        val voiced: JsonObject =
            OkHttpProvider.json
                .encodeToJsonElement(
                    PromptSubmitParams.serializer(),
                    PromptSubmitParams(
                        sessionId = "s1",
                        text = "turn this",
                        surface = "voice-live",
                        voiceContext = "recent words",
                        voiceTurn = true,
                    ),
                ).jsonObject
        assertEquals("voice-live", voiced["surface"]?.jsonPrimitive?.content)
        assertEquals("recent words", voiced["voice_context"]?.jsonPrimitive?.content)
        assertEquals(true, voiced["voice_turn"]?.jsonPrimitive?.boolean)

        val result =
            OkHttpProvider.json.decodeFromJsonElement(
                PromptSubmitResult.serializer(),
                OkHttpProvider.json.parseToJsonElement("""{"status": "ok", "voice_stopped": true}"""),
            )
        assertEquals("ok", result.status)
        assertEquals(true, result.voiceStopped)
    }
}
