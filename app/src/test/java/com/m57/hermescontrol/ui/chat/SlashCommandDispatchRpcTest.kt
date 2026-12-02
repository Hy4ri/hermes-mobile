package com.m57.hermescontrol.ui.chat

import android.app.Application
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.model.ModelOptionsResponse
import com.m57.hermescontrol.data.model.PaginationInfo
import com.m57.hermescontrol.data.model.SessionMessagesResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.ConfigGetParams
import com.m57.hermescontrol.data.ws.contract.ConfigSetParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.ui.chat.fakes.FakeChatPersistenceRepository
import com.m57.hermescontrol.ui.chat.fakes.FakeSlashUsageStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

/**
 * Issue #549 — Layer 1+2 linkage: a non-hardcoded slash command must be
 * forwarded to the backend via [WsMethods.COMMAND_DISPATCH] with the EXACT
 * param shape the gateway expects: { name, arg, session_id }.
 *
 * Verified against the live backend (hermes-agent tui_gateway/server.py
 * @method("command.dispatch")): the gateway reads `params["name"]` and
 * `params["arg"]`. A `{"command": ...}` shape (used by an earlier probe)
 * resolves to an empty name and returns error 4018. So the mobile MUST send
 * name/arg, not command. This test locks that contract.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SlashCommandDispatchRpcTest {
    private val testDispatcher = StandardTestDispatcher()
    private val mockEventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 64)
    private val mockConnectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    private lateinit var app: Application
    private lateinit var fakeRepo: FakeChatPersistenceRepository
    private var reqCount = 0
    private var sessionCreateRequestId: String? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        reqCount = 0
        sessionCreateRequestId = null

        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any(), any()) } returns 0
        every { android.util.Log.i(any(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.e(any(), any(), any()) } returns 0

        // NOTE: no mockkStatic(Dispatchers) here — a static Dispatchers mock
        // bleeds JVM-wide and breaks later classes (the same poison removed
        // from ProfileSwitchCoordinatorTest / ProfilesViewModelTest; CI
        // 2026-08-06: this class's own static IO mock cross-wired
        // COMMAND_DISPATCH captures in suite order). setMain alone is safe —
        // the slash-dispatch send path is synchronous (no IO hop).
        mockkObject(AuthManager)
        // ChatModelSwitchDelegate.preloadModelOptions() reads pinned models
        // when the catalog load succeeds; without this stub the spy falls
        // through to the real AuthManager and throws "not initialized".
        every { AuthManager.getPinnedModels() } returns emptyList()
        // The delegate and the shared catalog store both collect this flow;
        // park them on a never-emitting state so a later real-AuthManager
        // emission cannot resume a stale Main-dispatched collector.
        every { AuthManager.dataScopeFlow } returns MutableStateFlow<DataScope?>(null)
        mockkObject(HermesWsClient)
        mockkObject(ApiClient)
        mockkObject(HermesDatabase)

        // Fix #1437 CI: GatewayReady preloads the catalog; isolate both transports
        // so background model discovery cannot outlive the AuthManager fixture.
        val api = mockk<HermesApiService>()
        every { ApiClient.hermesApi } returns api
        coEvery { api.getModelOptions(any(), any()) } returns Response.success(ModelOptionsResponse(emptyList()))
        coEvery { HermesWsClient.call(RpcMethods.MODEL_OPTIONS, any(), any(), any()) } returns
            buildJsonObject { putJsonArray("providers") {} }

        // ChatViewModel's init subscribes to ProfileSwitchCoordinator.switched
        // on viewModelScope. Without mocking the singleton, every VM created
        // here parks a collector on the REAL flow — when a later test class
        // emits on it, the stale-Main resumption crashes (DispatchException,
        // CI flakes). Stub it with a never-emitting mock flow (ChatViewModelTest
        // pattern) so the collectors park harmlessly.
        mockkObject(ProfileSwitchCoordinator)
        every { ProfileSwitchCoordinator.switched } returns MutableSharedFlow<String>()
        every { ProfileSwitchCoordinator.connectionSwitched } returns MutableSharedFlow<String>()

        app = mockk(relaxed = true)
        fakeRepo = FakeChatPersistenceRepository()

        mockConnectionStatus.value = ConnectionStatus.DISCONNECTED

        every { AuthManager.getToken() } returns "test-token"
        every { AuthManager.getPinnedModels() } returns emptyList()
        every { AuthManager.getBaseUrl() } returns "http://test.local/"
        every { AuthManager.getSelectedProfileId() } returns null
        every { AuthManager.getBusySendMode() } returns com.m57.hermescontrol.data.model.BusySendMode.CORRECT
        every { AuthManager.isTypingEffectEnabled() } returns true
        every { AuthManager.getTypingEffectDelayMs() } returns 30
        every { AuthManager.isMessageStatsEnabled() } returns false
        every { AuthManager.isUserMessageTokensEnabled() } returns true
        every { AuthManager.isAssistantMessageTokensEnabled() } returns true
        every { AuthManager.isTokensPerSecondEnabled() } returns true
        every { AuthManager.isModelProviderShown() } returns false
        every { AuthManager.isGroupConsecutiveTools() } returns false
        every { AuthManager.isChatStatusBarEnabled() } returns true
        every { AuthManager.isAutoReconnect() } returns false
        every { AuthManager.isRestoreLastSession() } returns false
        every { AuthManager.getLastOpenedSessionId() } returns null
        every { AuthManager.setLastOpenedSessionId(any()) } returns Unit
        every { AuthManager.clearLastOpenedSessionId() } returns Unit
        every { HermesWsClient.events } returns mockEventsFlow
        every { HermesWsClient.connectionStatus } returns mockConnectionStatus
        every { HermesWsClient.connect() } answers {
            mockConnectionStatus.value = ConnectionStatus.CONNECTING
        }
        every { HermesWsClient.disconnect() } returns Unit

        every { HermesWsClient.send(any(), any(), any()) } answers {
            reqCount++
            val id = "req-id-$reqCount"
            if (arg<String>(0) == WsMethods.SESSION_CREATE) {
                sessionCreateRequestId = id
            }
            arg<((String) -> Unit)?>(2)?.invoke(id)
            id
        }
        every { HermesWsClient.sendMessage(any(), any(), any(), any()) } answers {
            reqCount++
            val id = "req-msg-$reqCount"
            arg<((String) -> Unit)?>(2)?.invoke(id)
            id
        }
        // Catch-all for tests that don't stub request() explicitly: the real
        // implementation leaks a 120s timeout job on the singleton's real-IO
        // wsScope that fires after unmockkAll and crashes a later test with
        // MockK's "can't find stub". Mirror the real send() delegation (so
        // send-based verifications still see the call) but skip the timer.
        // Must COMPLETE (Unit): a never-completing deferred freezes the VM's
        // event collector at the SESSION_CREATE-triggered session.usage await,
        // and that completion then races the per-test capture stubs — the slot
        // can end up holding session.usage instead of command.dispatch (CI run
        // 31137581335 on 4645a2b: slash-focus flake).
        // Specific per-test request() stubs registered later take precedence.
        every { HermesWsClient.request(any(), any(), any(), any()) } answers {
            HermesWsClient.send(arg(0), arg(1)) {}
            CompletableDeferred<Any?>(Unit)
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private suspend fun TestScope.createViewModelWithSession(): Pair<ChatViewModel, String> {
        val vm =
            ChatViewModel(
                app,
                false,
                fakeRepo,
                FakeSlashUsageStore(),
                ioDispatcher = testDispatcher,
                sendStore = ChatSendStore(),
            )
        advanceUntilIdle()
        mockConnectionStatus.value = ConnectionStatus.CONNECTED
        mockEventsFlow.emit(WsEvent.GatewayReady(null))
        advanceUntilIdle()
        // GatewayReady opens a draft; simulate the first action that creates the session.
        vm.mintDraftSession()
        advanceUntilIdle()
        val createRequestId = requireNotNull(sessionCreateRequestId) { "session.create was not sent" }
        mockEventsFlow.emit(WsEvent.RpcResult(createRequestId, mapOf("session_id" to "session-xyz")))
        advanceUntilIdle()
        return Pair(vm, "session-xyz")
    }

    @Test
    fun `non-hardcoded slash command forwards command and session_id to SLASH_EXEC`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val methodCalls = mutableListOf<String>()
            val paramsCalls = mutableListOf<Map<String, Any>>()
            var captured = false
            every {
                HermesWsClient.request(capture(methodCalls), capture(paramsCalls), any(), any())
            } answers {
                captured = true
                CompletableDeferred<Any?>(Unit)
            }

            // /help is NOT client-special-cased -> RpcDispatch
            vm.sendMessage("/help")
            advanceUntilIdle()

            assertTrue("expected a COMMAND_DISPATCH request", captured)
            // Captures hold ALL requests — the create flow's session.usage /
            // context_breakdown can land after the dispatch one (capture race,
            // CI 2026-08-06 + 2026-08-07). Find the record, don't trust "last".
            val execIndex = methodCalls.indexOf(WsMethods.SLASH_EXEC)
            assertTrue("expected SLASH_EXEC, got $methodCalls", execIndex >= 0)
            assertTrue(WsMethods.COMMAND_DISPATCH !in methodCalls)
            val params = paramsCalls[execIndex]
            assertEquals(JsonPrimitive("help"), params["command"])
            assertEquals(JsonPrimitive(sessionId), params["session_id"])
        }

    @Test
    fun `usage renders warning and suppresses intermediate error events`() =
        runTest {
            val (vm, _) = createViewModelWithSession()
            every { HermesWsClient.request(WsMethods.SLASH_EXEC, any(), any(), true) } returns
                CompletableDeferred<Any?>(mapOf("output" to "Session Token Usage", "warning" to "estimated"))

            vm.sendMessage("/usage")
            advanceUntilIdle()

            verify(exactly = 1) { HermesWsClient.request(WsMethods.SLASH_EXEC, any(), any(), true) }
            verify(exactly = 0) { HermesWsClient.request(WsMethods.COMMAND_DISPATCH, any(), any(), any()) }
            assertEquals(
                "warning: estimated\nSession Token Usage",
                vm.uiState.value.messages
                    .last()
                    .content,
            )
            assertNull(vm.uiState.value.errorMessage)
        }

    @Test
    fun `slash failure falls back with name arg and suppresses both error events`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()
            val calls = mutableListOf<String>()
            val params = mutableListOf<Map<String, Any>>()
            every { HermesWsClient.request(capture(calls), capture(params), any(), true) } answers {
                if (arg<String>(0) == WsMethods.SLASH_EXEC) {
                    CompletableDeferred<Any?>().apply {
                        completeExceptionally(HermesWsClient.HermesRpcException("worker unavailable"))
                    }
                } else {
                    CompletableDeferred<Any?>(mapOf("type" to "plugin", "output" to "plugin result"))
                }
            }

            vm.sendMessage("/custom some args")
            advanceUntilIdle()

            assertEquals(listOf(WsMethods.SLASH_EXEC, WsMethods.COMMAND_DISPATCH), calls)
            assertEquals(JsonPrimitive("custom"), params[1]["name"])
            assertEquals(JsonPrimitive("some args"), params[1]["arg"])
            assertEquals(JsonPrimitive(sessionId), params[1]["session_id"])
            assertEquals(
                "plugin result",
                vm.uiState.value.messages
                    .last()
                    .content,
            )
            assertNull(vm.uiState.value.errorMessage)
        }

    @Test
    fun `slash queue submits the arg with queued=true instead of command dispatch`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val methodCalls = mutableListOf<String>()
            val paramsCalls = mutableListOf<Map<String, Any>>()
            val sentSession = slot<String>()
            val sentText = slot<String>()
            val sentQueued = slot<Boolean>()
            every {
                HermesWsClient.request(capture(methodCalls), capture(paramsCalls), any(), any())
            } answers {
                if (arg<String>(0) == WsMethods.SLASH_EXEC) {
                    CompletableDeferred<Any?>().apply {
                        completeExceptionally(HermesWsClient.HermesRpcException("slash unavailable"))
                    }
                } else {
                    CompletableDeferred<Any?>(Unit)
                }
            }
            every {
                HermesWsClient.sendMessage(
                    capture(sentSession),
                    capture(sentText),
                    any(),
                    capture(sentQueued),
                )
            } answers {
                "queued-msg-1"
            }

            vm.sendMessage("/queue do the thing")
            advanceUntilIdle()

            // /queue must NOT ride command.dispatch — the backend shim returns
            // a "send" payload that re-submits WITHOUT the queued flag, and a
            // busy session then redirects the live turn (verified on-device:
            // {"status":"redirected"} while sleep 60 was running, message lost).
            assertTrue(
                "expected NO command.dispatch for /queue, got $methodCalls",
                WsMethods.COMMAND_DISPATCH !in methodCalls,
            )
            assertEquals(sessionId, sentSession.captured)
            assertEquals("do the thing", sentText.captured)
            assertEquals(true, sentQueued.captured)
            // The optimistic bubble shows the queued TEXT (prefix stripped) so
            // the transcript sync dedupes it against the server echo.
            val userBubble =
                vm.uiState.value.messages
                    .lastOrNull { it.role == MessageRole.USER }
            assertEquals("do the thing", userBubble?.content)
        }

    @Test
    fun `reasoning effort with global flag uses acknowledged CONFIG_SET`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val setCalls = mutableListOf<ConfigSetParams>()
            coEvery {
                HermesWsClient.call(RpcMethods.CONFIG_SET, capture(setCalls), any(), any())
            } answers {
                kotlinx.serialization.json.buildJsonObject {
                    put("key", kotlinx.serialization.json.JsonPrimitive("reasoning"))
                    put("value", kotlinx.serialization.json.JsonPrimitive("high"))
                }
            }

            vm.sendMessage("/reasoning high --global")
            advanceUntilIdle()

            assertEquals("expected exactly one config.set, got $setCalls", 1, setCalls.size)
            val params = setCalls.single()
            assertEquals("reasoning", params.key)
            assertEquals("high", params.value)
            assertEquals(sessionId, params.sessionId)
            assertEquals("global", params.scope)
            assertEquals("high", vm.uiState.value.reasoningLevel)
            verify(exactly = 0) { HermesWsClient.send(WsMethods.COMMAND_DISPATCH, any(), any()) }
        }

    @Test
    fun `reasoning display word uses CONFIG_SET instead of rejecting locally`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val setCalls = mutableListOf<ConfigSetParams>()
            coEvery {
                HermesWsClient.call(RpcMethods.CONFIG_SET, capture(setCalls), any(), any())
            } answers {
                kotlinx.serialization.json.buildJsonObject {
                    put("key", kotlinx.serialization.json.JsonPrimitive("reasoning"))
                    put("value", kotlinx.serialization.json.JsonPrimitive("show"))
                }
            }

            vm.sendMessage("/reasoning show")
            advanceUntilIdle()

            assertEquals("expected exactly one config.set, got $setCalls", 1, setCalls.size)
            val params = setCalls.single()
            assertEquals("reasoning", params.key)
            assertEquals("show", params.value)
            assertEquals(sessionId, params.sessionId)
            assertNull(params.scope)
            verify(exactly = 0) { HermesWsClient.send(WsMethods.COMMAND_DISPATCH, any(), any()) }
            assertEquals(
                "reasoning: show",
                vm.uiState.value.messages
                    .lastOrNull { it.role == MessageRole.ASSISTANT }
                    ?.content,
            )
        }

    @Test
    fun `bare reasoning reads canonical CONFIG_GET status`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val getCalls = mutableListOf<ConfigGetParams>()
            coEvery {
                HermesWsClient.call(RpcMethods.CONFIG_GET, capture(getCalls), any(), any())
            } answers {
                kotlinx.serialization.json.buildJsonObject {
                    put("value", kotlinx.serialization.json.JsonPrimitive("ultra"))
                    put("display", kotlinx.serialization.json.JsonPrimitive("hide"))
                }
            }

            vm.sendMessage("/reasoning")
            advanceUntilIdle()

            assertEquals("expected exactly one config.get, got $getCalls", 1, getCalls.size)
            val params = getCalls.single()
            assertEquals("reasoning", params.key)
            assertEquals(sessionId, params.sessionId)
            verify(exactly = 0) { HermesWsClient.send(WsMethods.COMMAND_DISPATCH, any(), any()) }
            assertEquals(
                "reasoning: ultra · display hide",
                vm.uiState.value.messages
                    .lastOrNull { it.role == MessageRole.ASSISTANT }
                    ?.content,
            )
        }

    @Test
    fun `slash queue with no arg shows usage and sends nothing`() =
        runTest {
            val (vm, _) = createViewModelWithSession()

            val rpcMethods = mutableListOf<String>()
            var sendCalls = 0
            every {
                HermesWsClient.request(capture(rpcMethods), any(), any(), any())
            } answers {
                if (arg<String>(0) == WsMethods.SLASH_EXEC) {
                    CompletableDeferred<Any?>().apply {
                        completeExceptionally(HermesWsClient.HermesRpcException("slash unavailable"))
                    }
                } else {
                    CompletableDeferred<Any?>(Unit)
                }
            }
            every { HermesWsClient.sendMessage(any(), any(), any(), any()) } answers {
                sendCalls++
                "queued-msg-1"
            }

            vm.sendMessage("/queue")
            advanceUntilIdle()

            val last =
                vm.uiState.value.messages
                    .lastOrNull()
            assertEquals("usage: /queue <prompt>", last?.content)
            assertEquals(0, sendCalls)
            assertTrue(
                "expected NO command.dispatch for bare /queue, got $rpcMethods",
                WsMethods.COMMAND_DISPATCH !in rpcMethods,
            )
        }

    @Test
    fun `slash q alias queues the arg with queued=true`() =
        runTest {
            val (vm, _) = createViewModelWithSession()

            val sentText = slot<String>()
            val sentQueued = slot<Boolean>()
            every {
                HermesWsClient.sendMessage(any(), capture(sentText), any(), capture(sentQueued))
            } answers {
                "queued-msg-1"
            }

            vm.sendMessage("/q hey there")
            advanceUntilIdle()

            assertEquals("hey there", sentText.captured)
            assertEquals(true, sentQueued.captured)
        }

    @Test
    fun `actionable fallback error is surfaced`() =
        runTest {
            val (vm, _) = createViewModelWithSession()

            every {
                HermesWsClient.request(any(), any(), any(), any())
            } answers {
                val d = CompletableDeferred<Any?>()
                d.completeExceptionally(
                    // A real, actionable error (not the "not a command" 4018
                    // that triggers the slash.exec fallback).
                    HermesWsClient.HermesRpcException("session busy — /interrupt first"),
                )
                d
            }

            vm.sendMessage("/help")
            advanceUntilIdle()

            val last =
                vm.uiState.value.messages
                    .lastOrNull()
            assertEquals("/help: session busy — /interrupt first", last?.content)
        }

    @Test
    fun `slash exec success surfaces output without command dispatch`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val methodCalls = mutableListOf<String>()
            val paramsCalls = mutableListOf<Map<String, Any>>()
            every {
                HermesWsClient.request(capture(methodCalls), capture(paramsCalls), any(), any())
            } answers {
                // Read the method from THIS invocation, not from the shared
                // capture list: a concurrent request() landing between capture
                // and answer can leave .last() pointing at another call (CI:
                // "Value not yet captured" for the submitted prompt).
                val m = arg<String>(0)
                val d = CompletableDeferred<Any?>()
                if (m == WsMethods.COMMAND_DISPATCH) {
                    // Backend rejects /status with the registry-miss 4018 (issue #576).
                    d.completeExceptionally(
                        HermesWsClient.HermesRpcException(
                            "not a quick/plugin/bundle/skill command: status",
                        ),
                    )
                } else {
                    // slash.exec runs the full COMMAND_REGISTRY and returns output.
                    d.complete(mapOf("output" to "STATUS: gateway reachable"))
                }
                d
            }

            vm.sendMessage("/status")
            advanceUntilIdle()

            // Successful slash.exec must not need a fallback.
            // Captures hold ALL requests — find the records instead of trusting
            // "last" (create-flow session.usage can land after; capture race).
            assertTrue(WsMethods.COMMAND_DISPATCH !in methodCalls)
            val execIndex = methodCalls.indexOf(WsMethods.SLASH_EXEC)
            assertTrue("expected SLASH_EXEC, got $methodCalls", execIndex >= 0)
            val params = paramsCalls[execIndex]
            assertEquals(JsonPrimitive("status"), params["command"])
            assertEquals(JsonPrimitive(sessionId), params["session_id"])

            // And the slash.exec output must be surfaced to the user.
            val last =
                vm.uiState.value.messages
                    .lastOrNull()
            assertEquals("STATUS: gateway reachable", last?.content)
        }

    @Test
    fun `blocklisted cli_only or TUI-only command is rejected with friendly message and no RPC`() =
        runTest {
            val (vm, _) = createViewModelWithSession()

            val rpcMethods = mutableListOf<String>()
            every {
                HermesWsClient.request(capture(rpcMethods), any(), any(), any())
            } answers {
                if (arg<String>(0) == WsMethods.SLASH_EXEC) {
                    CompletableDeferred<Any?>().apply {
                        completeExceptionally(HermesWsClient.HermesRpcException("slash unavailable"))
                    }
                } else {
                    CompletableDeferred<Any?>(Unit)
                }
            }

            // /redraw is TUI-only (issue #574) — hidden from suggestions but a
            // user can still type it. It must be blocked before any RPC fires.
            vm.sendMessage("/redraw")
            advanceUntilIdle()

            val last =
                vm.uiState.value.messages
                    .lastOrNull()
            assertTrue(
                "expected a 'not supported on mobile' message, got: ${last?.content}",
                last?.content?.contains("not supported on mobile") == true,
            )
            // No command RPC may fire for a blocklisted command. The create
            // flow's session.usage/context_breakdown requests are unrelated
            // noise that can land in the capture window (capture race) — the
            // blocklist contract is about command dispatch, so assert on that.
            val commandRpc =
                rpcMethods.filter {
                    it == WsMethods.COMMAND_DISPATCH || it == WsMethods.SLASH_EXEC
                }
            assertEquals(
                "no RPC should fire for a blocklisted command, got $rpcMethods",
                emptyList<String>(),
                commandRpc,
            )
        }

    @Test
    fun `fallback registry miss preserves original slash exec error`() =
        runTest {
            val (vm, _) = createViewModelWithSession()

            every {
                HermesWsClient.request(any(), any(), any(), any())
            } answers {
                val m = arg<String>(0)
                val d = CompletableDeferred<Any?>()
                if (m == WsMethods.COMMAND_DISPATCH) {
                    // Registry miss -> triggers the slash.exec fallback.
                    d.completeExceptionally(
                        HermesWsClient.HermesRpcException(
                            "not a quick/plugin/bundle/skill command: status",
                        ),
                    )
                } else {
                    // slash.exec ALSO fails (e.g. worker can't start).
                    d.completeExceptionally(
                        HermesWsClient.HermesRpcException("slash worker start failed: boom"),
                    )
                }
                d
            }

            vm.sendMessage("/status")
            advanceUntilIdle()

            // A registry miss must not mask the original worker failure.
            val last =
                vm.uiState.value.messages
                    .lastOrNull()
            assertEquals("/status: slash worker start failed: boom", last?.content)
        }

    @Test
    fun `slash_exec blank output reports no output like desktop`() =
        runTest {
            val (vm, _) = createViewModelWithSession()

            every {
                HermesWsClient.request(any(), any(), any(), any())
            } answers {
                val m = arg<String>(0)
                val d = CompletableDeferred<Any?>()
                if (m == WsMethods.COMMAND_DISPATCH) {
                    d.completeExceptionally(
                        HermesWsClient.HermesRpcException(
                            "not a quick/plugin/bundle/skill command: status",
                        ),
                    )
                } else {
                    // slash.exec succeeded but returned no/empty output.
                    d.complete(mapOf("output" to ""))
                }
                d
            }

            val before = vm.uiState.value.messages.size
            vm.sendMessage("/status")
            advanceUntilIdle()

            // Desktop reports an explicit no-output notice rather than silently succeeding.
            assertEquals(before + 2, vm.uiState.value.messages.size)
            assertEquals(
                "/status: no output",
                vm.uiState.value.messages
                    .lastOrNull()
                    ?.content,
            )
        }

    @Test
    fun `slash init forwards name=init to COMMAND_DISPATCH`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val methodCalls = mutableListOf<String>()
            val paramsCalls = mutableListOf<Map<String, Any>>()
            every {
                HermesWsClient.request(capture(methodCalls), capture(paramsCalls), any(), any())
            } answers {
                if (arg<String>(0) == WsMethods.SLASH_EXEC) {
                    CompletableDeferred<Any?>().apply {
                        completeExceptionally(HermesWsClient.HermesRpcException("slash unavailable"))
                    }
                } else {
                    CompletableDeferred<Any?>(Unit)
                }
            }

            // /init generates-or-updates AGENTS.md (backend command.dispatch
            // name=="init" branch, hermes-agent tui_gateway/server.py ~L15451).
            // NOT client-special-cased -> RpcDispatch.
            vm.sendMessage("/init")
            advanceUntilIdle()

            // Find the dispatch record (capture race — see the /help test).
            val dispatchIndex = methodCalls.indexOf(WsMethods.COMMAND_DISPATCH)
            assertTrue("expected COMMAND_DISPATCH, got $methodCalls", dispatchIndex >= 0)
            val params = paramsCalls[dispatchIndex]
            assertEquals(JsonPrimitive("init"), params["name"])
            assertEquals(JsonPrimitive(""), params["arg"])
            assertEquals(JsonPrimitive(sessionId), params["session_id"])
        }

    @Test
    fun `slash init with extra arg forwards arg separately`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val methodCalls = mutableListOf<String>()
            val paramsCalls = mutableListOf<Map<String, Any>>()
            every {
                HermesWsClient.request(capture(methodCalls), capture(paramsCalls), any(), any())
            } answers {
                if (arg<String>(0) == WsMethods.SLASH_EXEC) {
                    CompletableDeferred<Any?>().apply {
                        completeExceptionally(HermesWsClient.HermesRpcException("slash unavailable"))
                    }
                } else {
                    CompletableDeferred<Any?>(Unit)
                }
            }

            vm.sendMessage("/init extra context here")
            advanceUntilIdle()

            // Find the dispatch record (capture race — see the /help test).
            val dispatchIndex = methodCalls.indexOf(WsMethods.COMMAND_DISPATCH)
            assertTrue("expected COMMAND_DISPATCH, got $methodCalls", dispatchIndex >= 0)
            val params = paramsCalls[dispatchIndex]
            assertEquals(JsonPrimitive("init"), params["name"])
            assertEquals(JsonPrimitive("extra context here"), params["arg"])
            assertEquals(JsonPrimitive(sessionId), params["session_id"])
        }

    @Test
    fun `slash focus forwards name=focus to COMMAND_DISPATCH`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val methodCalls = mutableListOf<String>()
            val paramsCalls = mutableListOf<Map<String, Any>>()
            every {
                HermesWsClient.request(capture(methodCalls), capture(paramsCalls), any(), any())
            } answers {
                if (arg<String>(0) == WsMethods.SLASH_EXEC) {
                    CompletableDeferred<Any?>().apply {
                        completeExceptionally(HermesWsClient.HermesRpcException("slash unavailable"))
                    }
                } else {
                    CompletableDeferred<Any?>(Unit)
                }
            }

            // /focus is the display-only focus view (backend command.dispatch
            // name=="focus" branch, hermes-agent tui_gateway/server.py ~L15522).
            // NOT client-special-cased -> RpcDispatch.
            vm.sendMessage("/focus")
            advanceUntilIdle()

            // Find the dispatch record (capture race — see the /help test).
            val dispatchIndex = methodCalls.indexOf(WsMethods.COMMAND_DISPATCH)
            assertTrue("expected COMMAND_DISPATCH, got $methodCalls", dispatchIndex >= 0)
            val params = paramsCalls[dispatchIndex]
            assertEquals(JsonPrimitive("focus"), params["name"])
            assertEquals(JsonPrimitive(""), params["arg"])
            assertEquals(JsonPrimitive(sessionId), params["session_id"])
        }

    @Test
    fun `slash focus on off status forwards arg to COMMAND_DISPATCH`() =
        runTest {
            val (vm, sessionId) = createViewModelWithSession()

            val methodCalls = mutableListOf<String>()
            val paramsCalls = mutableListOf<Map<String, Any>>()
            every {
                HermesWsClient.request(capture(methodCalls), capture(paramsCalls), any(), any())
            } answers {
                if (arg<String>(0) == WsMethods.SLASH_EXEC) {
                    CompletableDeferred<Any?>().apply {
                        completeExceptionally(HermesWsClient.HermesRpcException("slash unavailable"))
                    }
                } else {
                    CompletableDeferred<Any?>(Unit)
                }
            }

            vm.sendMessage("/focus on")
            advanceUntilIdle()

            // Find the dispatch record (capture race — see the /help test).
            val dispatchIndex = methodCalls.indexOf(WsMethods.COMMAND_DISPATCH)
            assertTrue("expected COMMAND_DISPATCH, got $methodCalls", dispatchIndex >= 0)
            val params = paramsCalls[dispatchIndex]
            assertEquals(JsonPrimitive("focus"), params["name"])
            assertEquals(JsonPrimitive("on"), params["arg"])
            assertEquals(JsonPrimitive(sessionId), params["session_id"])
        }

    @Test
    fun `slash exec type=send submits the returned prompt (init)`() =
        runTest {
            val (vm, _) = createViewModelWithSession()

            val methodCalls = mutableListOf<String>()
            val paramsCalls = mutableListOf<Map<String, Any>>()
            val sentText = slot<String>()
            every {
                HermesWsClient.request(capture(methodCalls), capture(paramsCalls), any(), any())
            } answers {
                val d = CompletableDeferred<Any?>()
                // Read the method from THIS invocation, not from the shared
                // capture list (see the 4018 test above).
                if (arg<String>(0) == WsMethods.SLASH_EXEC) {
                    // Backend /init returns type:"send" with the AGENTS.md prompt.
                    d.complete(mapOf("type" to "send", "message" to "Scan this repo and write AGENTS.md"))
                } else {
                    d.complete(mapOf("session_id" to "session-xyz"))
                }
                d
            }
            // submitPrompt() forwards the returned prompt via wsClient.sendMessage.
            every {
                HermesWsClient.sendMessage(any(), capture(sentText), any(), any())
            } answers {
                val id = "send-msg-1"
                arg<((String) -> Unit)?>(2)?.invoke(id)
                id
            }
            coEvery {
                ApiClient.hermesApi.getSessionMessages("session-xyz", any(), any(), any(), any())
            } returns
                retrofit2.Response.success(
                    SessionMessagesResponse(
                        messages = emptyList(),
                        pagination = PaginationInfo(order = "latest"),
                    ),
                )

            vm.sendMessage("/init")
            advanceUntilIdle()

            // type:"send" must be forwarded to the agent as a normal prompt turn.
            assertEquals("Scan this repo and write AGENTS.md", sentText.captured)
        }

    @Test
    fun `command dispatch type=exec surfaces output as a message (focus)`() =
        runTest {
            val (vm, _) = createViewModelWithSession()

            every {
                HermesWsClient.request(any(), any(), any(), any())
            } answers {
                val m = arg<String>(0)
                val d = CompletableDeferred<Any?>()
                if (m == WsMethods.COMMAND_DISPATCH) {
                    // Backend /focus returns type:"exec" with a notice line.
                    d.complete(mapOf("type" to "exec", "output" to "Focus view: ON (tool progress pinned off)"))
                } else {
                    d.completeExceptionally(HermesWsClient.HermesRpcException("slash unavailable"))
                }
                d
            }

            vm.sendMessage("/focus on")
            advanceUntilIdle()

            val last =
                vm.uiState.value.messages
                    .lastOrNull()
            assertEquals("Focus view: ON (tool progress pinned off)", last?.content)
        }
}
