package com.m57.hermescontrol.ui.chat

import android.app.Application
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.ui.chat.fakes.FakeChatPersistenceRepository
import com.m57.hermescontrol.ui.chat.fakes.FakeSlashUsageStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelPromptSuggestionTest {
    private val testDispatcher = StandardTestDispatcher()
    private val testViewModels = ChatTestViewModels(testDispatcher)
    private val mockEventsFlow = MutableSharedFlow<WsEvent>(extraBufferCapacity = 64)
    private val mockConnectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    private val mockDataScopeFlow = MutableStateFlow<DataScope?>(null)
    private val mockSwitchFlow = MutableSharedFlow<String>()

    private lateinit var app: Application
    private lateinit var fakeRepo: FakeChatPersistenceRepository
    private lateinit var fakeSlashUsageStore: FakeSlashUsageStore
    private lateinit var mockApi: HermesApiService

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

        mockkObject(AuthManager)
        every { AuthManager.getPinnedModels() } returns emptyList()
        every { AuthManager.getToken() } returns "test-token"
        every { AuthManager.getBaseUrl() } returns "http://test.local/"
        every { AuthManager.getSelectedProfileId() } returns null
        every { AuthManager.activeProfileId } returns MutableStateFlow<String?>(null)
        every { AuthManager.currentDataScope() } returns null
        every { AuthManager.dataScopeFlow } returns mockDataScopeFlow
        every { AuthManager.isTypingEffectEnabled() } returns true
        every { AuthManager.isAutoScrollEnabled() } returns false
        every { AuthManager.isPromptSuggestionsEnabled() } returns true
        every { AuthManager.isPromptHistorySuggestionsEnabled() } returns true
        every { AuthManager.getBusySendMode() } returns BusySendMode.CORRECT
        every { AuthManager.getVoiceInputMode() } returns VoiceInputMode.GATEWAY
        every { AuthManager.getTtsMode() } returns TtsMode.GATEWAY
        every { AuthManager.isAutoSpeakRepliesEnabled() } returns false
        every { AuthManager.getTypingEffectDelayMs() } returns 30
        every { AuthManager.isMessageStatsEnabled() } returns false
        every { AuthManager.isUserMessageTokensEnabled() } returns true
        every { AuthManager.isAssistantMessageTokensEnabled() } returns true
        every { AuthManager.isTokensPerSecondEnabled() } returns true
        every { AuthManager.isModelProviderShown() } returns false
        every { AuthManager.isGroupConsecutiveTools() } returns false
        every { AuthManager.isWelcomeOrbEnabled() } returns false
        every { AuthManager.isActivityOrb() } returns false
        every { AuthManager.isAutoReconnect() } returns false
        every { AuthManager.isRestoreLastSession() } returns false
        every { AuthManager.getLastOpenedSessionId() } returns null
        every { AuthManager.setLastOpenedSessionId(any()) } returns Unit
        every { AuthManager.clearLastOpenedSessionId() } returns Unit

        mockkObject(ProfileSwitchCoordinator)
        every { ProfileSwitchCoordinator.switched } returns mockSwitchFlow
        every { ProfileSwitchCoordinator.connectionSwitched } returns MutableSharedFlow<String>()

        mockkObject(HermesWsClient)
        every { HermesWsClient.events } returns mockEventsFlow
        every { HermesWsClient.connectionStatus } returns mockConnectionStatus
        every { HermesWsClient.connect() } answers {
            mockConnectionStatus.value = ConnectionStatus.CONNECTING
        }
        every { HermesWsClient.disconnect() } returns Unit
        every { HermesWsClient.rejectAllPending() } returns Unit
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
        every { HermesWsClient.request(any(), any(), any(), any()) } answers {
            CompletableDeferred<Any?>().apply { complete(null) }
        }

        mockkObject(ApiClient)
        mockApi = mockk(relaxed = true)
        every { ApiClient.hermesApi } returns mockApi
        mockkObject(HermesDatabase)

        app = mockk(relaxed = true)
        val cacheDir =
            java.nio.file.Files
                .createTempDirectory("chat-sugg-cache")
                .toFile()
        val filesDir =
            java.nio.file.Files
                .createTempDirectory("chat-sugg-files")
                .toFile()
        every { app.cacheDir } returns cacheDir
        every { app.filesDir } returns filesDir

        fakeRepo = FakeChatPersistenceRepository()
        fakeSlashUsageStore = FakeSlashUsageStore()
    }

    @After
    fun tearDown() {
        testViewModels.cancel()
        Dispatchers.resetMain()
        unmockkAll()
    }

    private suspend fun TestScope.createBoundViewModel(runtimeId: String = "runtime-1"): ChatViewModel {
        val vm =
            ChatViewModel(
                application = app,
                startCleanup = false,
                repo = fakeRepo,
                slashUsageStore = fakeSlashUsageStore,
                ioDispatcher = testDispatcher,
                sendStore = ChatSendStore(),
            ).also(testViewModels::track)
        advanceUntilIdle()
        mockConnectionStatus.value = ConnectionStatus.CONNECTED
        mockEventsFlow.emit(WsEvent.GatewayReady(null))
        advanceUntilIdle()
        vm.mintDraftSession()
        advanceUntilIdle()
        val createId = requireNotNull(sessionCreateRequestId)
        mockEventsFlow.emit(
            WsEvent.RpcResult(
                createId,
                mapOf("session_id" to runtimeId, "stored_session_id" to "stored-1"),
            ),
        )
        advanceUntilIdle()
        return vm
    }

    @Test
    fun suggestionShownOnlyForMatchingFinishedTurnWhileIdle() =
        runTest(testDispatcher) {
            val vm = createBoundViewModel("runtime-1")

            // Busy turn: suggestion must be ignored
            mockEventsFlow.emit(WsEvent.MessageStart(sessionId = "runtime-1", turnId = "turn-1"))
            advanceUntilIdle()
            mockEventsFlow.emit(
                WsEvent.PromptSuggestion(text = "Too early", turnId = "turn-1", sessionId = "runtime-1"),
            )
            advanceUntilIdle()
            assertNull(vm.uiState.value.promptSuggestion)

            // Complete turn-1: stale turn_id ignored, matching turn_id accepted
            mockEventsFlow.emit(
                WsEvent.MessageComplete(
                    text = "Done.",
                    sessionId = "runtime-1",
                    rawPayload = mapOf("turn_id" to "turn-1"),
                ),
            )
            advanceUntilIdle()

            mockEventsFlow.emit(
                WsEvent.PromptSuggestion(text = "Stale", turnId = "turn-0", sessionId = "runtime-1"),
            )
            advanceUntilIdle()
            assertNull(vm.uiState.value.promptSuggestion)

            mockEventsFlow.emit(
                WsEvent.PromptSuggestion(text = "Run tests now", turnId = "turn-1", sessionId = "runtime-1"),
            )
            advanceUntilIdle()
            assertEquals("Run tests now", vm.uiState.value.promptSuggestion)
        }

    @Test
    fun suggestionClearsOnNewTurnSendDismissAndNewSession() =
        runTest(testDispatcher) {
            val vm = createBoundViewModel("runtime-1")

            suspend fun completeTurnWithSuggestion(
                turnId: String,
                suggestion: String,
            ) {
                mockEventsFlow.emit(WsEvent.MessageStart(sessionId = "runtime-1", turnId = turnId))
                mockEventsFlow.emit(
                    WsEvent.MessageComplete(
                        text = "Answer",
                        sessionId = "runtime-1",
                        rawPayload = mapOf("turn_id" to turnId),
                    ),
                )
                advanceUntilIdle()
                mockEventsFlow.emit(
                    WsEvent.PromptSuggestion(text = suggestion, turnId = turnId, sessionId = "runtime-1"),
                )
                advanceUntilIdle()
                assertEquals(suggestion, vm.uiState.value.promptSuggestion)
            }

            // 1. Cleared by MessageStart
            completeTurnWithSuggestion("turn-1", "Follow up 1")
            mockEventsFlow.emit(WsEvent.MessageStart(sessionId = "runtime-1", turnId = "turn-2"))
            advanceUntilIdle()
            assertNull(vm.uiState.value.promptSuggestion)

            // 2. Cleared by explicit dismiss
            completeTurnWithSuggestion("turn-2", "Follow up 2")
            vm.dismissPromptSuggestion()
            advanceUntilIdle()
            assertNull(vm.uiState.value.promptSuggestion)

            // 3. Cleared by sendMessage
            completeTurnWithSuggestion("turn-3", "Follow up 3")
            assertTrue(vm.sendMessage("My own message"))
            advanceUntilIdle()
            assertNull(vm.uiState.value.promptSuggestion)

            // 4. Cleared by starting a new chat
            completeTurnWithSuggestion("turn-4", "Follow up 4")
            vm.startNewChat(project = null)
            advanceUntilIdle()
            assertNull(vm.uiState.value.promptSuggestion)
        }

    @Test
    fun refreshSettingsPropagatesPromptHistorySuggestionsPreference() =
        runTest(testDispatcher) {
            val vm = createBoundViewModel("runtime-1")
            assertEquals(true, vm.uiState.value.promptHistorySuggestionsEnabled)

            every { AuthManager.isPromptHistorySuggestionsEnabled() } returns false
            vm.refreshSettings()
            advanceUntilIdle()
            assertEquals(false, vm.uiState.value.promptHistorySuggestionsEnabled)

            every { AuthManager.isPromptHistorySuggestionsEnabled() } returns true
            vm.refreshSettings()
            advanceUntilIdle()
            assertEquals(true, vm.uiState.value.promptHistorySuggestionsEnabled)
        }
}
