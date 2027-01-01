package com.m57.hermescontrol.ui.settings

import com.m57.hermescontrol.assistant.AssistantLaunchMode
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.config.VoiceNoteMaxDuration
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.SessionStatsResponse
import com.m57.hermescontrol.data.model.StatusResponse
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import retrofit2.Response

/**
 * Tests for [SettingsViewModel] profile operations.
 *
 * TEST-05 (issue #292)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    private var storedSelectedProfileId: String? = null

    private val testProfiles =
        listOf(
            ConnectionProfile(id = "prof-1", name = "Work", baseUrl = "http://10.0.0.1:9119/"),
            ConnectionProfile(id = "prof-2", name = "Home", baseUrl = "http://10.0.0.2:9220/"),
        )

    private fun createViewModel(): SettingsViewModel {
        val vm = SettingsViewModel(ioDispatcher = testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()
        return vm
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        mockkObject(AuthManager)
        mockkObject(ApiClient)

        // Default stubs
        storedSelectedProfileId = null

        every { AuthManager.getHost() } returns "127.0.0.1"
        every { AuthManager.getPort() } returns 9119
        every { AuthManager.getBaseUrl() } returns "https://127.0.0.1:9119/"
        every { AuthManager.getAppLanguage() } returns "system"
        every { AuthManager.getToken() } returns ""
        every { AuthManager.isAutoReconnect() } returns true
        every { AuthManager.isRestoreLastSession() } returns false
        every { AuthManager.setRestoreLastSession(any()) } returns Unit
        every { AuthManager.getDefaultStartScreen() } returns DefaultStartScreen.CHAT
        every { AuthManager.setDefaultStartScreen(any()) } returns Unit
        every { AuthManager.isChatArtifactsButtonShown() } returns true
        every { AuthManager.setChatArtifactsButtonShown(any()) } returns Unit
        every { AuthManager.isChatActivityBellShown() } returns true
        every { AuthManager.setChatActivityBellShown(any()) } returns Unit
        every { AuthManager.getHiddenSidebarEntries() } returns emptyList()
        every { AuthManager.setSidebarEntryHidden(any(), any()) } returns Unit
        every { AuthManager.clearLastOpenedSessionIdsForConnection(any()) } returns Unit
        every { AuthManager.clearLastOpenedSessionId() } returns Unit
        every { AuthManager.getThemePreference() } returns ThemePreference.SYSTEM
        every { AuthManager.isUseDynamicColors() } returns true
        every { AuthManager.getThemePreset() } returns ThemePreset.DEFAULT
        every { AuthManager.isTypingEffectEnabled() } returns true
        every { AuthManager.isAutoScrollEnabled() } returns false
        every { AuthManager.isPromptSuggestionsEnabled() } returns true
        every { AuthManager.setPromptSuggestionsEnabled(any()) } returns Unit
        every { AuthManager.isPromptHistorySuggestionsEnabled() } returns true
        every { AuthManager.setPromptHistorySuggestionsEnabled(any()) } returns Unit
        every { AuthManager.getBusySendMode() } returns com.m57.hermescontrol.data.model.BusySendMode.CORRECT
        every { AuthManager.getVoiceInputMode() } returns com.m57.hermescontrol.data.model.VoiceInputMode.GATEWAY
        every { AuthManager.setVoiceInputMode(any()) } returns Unit
        every { AuthManager.getVoiceNoteMaxDuration() } returns VoiceNoteMaxDuration.TWO_MINUTES
        every { AuthManager.setVoiceNoteMaxDuration(any()) } returns Unit
        every { AuthManager.getAssistantLaunchMode() } returns AssistantLaunchMode.LIVE_VOICE
        every { AuthManager.setAssistantLaunchMode(any()) } returns Unit
        every { AuthManager.getTtsMode() } returns com.m57.hermescontrol.data.model.TtsMode.GATEWAY
        every { AuthManager.setTtsMode(any()) } returns Unit
        every { AuthManager.isAutoSpeakRepliesEnabled() } returns false
        every { AuthManager.isLiveCallNewChatEnabled() } returns false
        every { AuthManager.isSpokenCallControlsEnabled() } returns false
        every { AuthManager.isAssistantPanelEnabled() } returns true
        every { AuthManager.setAutoSpeakRepliesEnabled(any()) } returns Unit
        every { AuthManager.setBusySendMode(any()) } returns Unit
        every { AuthManager.getTypingEffectDelayMs() } returns 30
        every { AuthManager.getChatFontScale() } returns 1.0f
        every { AuthManager.isChatPinchZoomEnabled() } returns false
        every { AuthManager.isMessageStatsEnabled() } returns false
        every { AuthManager.isUserMessageTokensEnabled() } returns true
        every { AuthManager.isAssistantMessageTokensEnabled() } returns true
        every { AuthManager.isTokensPerSecondEnabled() } returns true
        every { AuthManager.isModelProviderShown() } returns false
        every { AuthManager.isGroupConsecutiveTools() } returns false
        every { AuthManager.isWelcomeOrbEnabled() } returns false
        every { AuthManager.isActivityOrb() } returns false
        every { AuthManager.isKeepScreenAwake() } returns false
        every { AuthManager.setKeepScreenAwake(any()) } returns Unit
        every { AuthManager.isKeepConnectedInBackground() } returns false
        every { AuthManager.isNotifyKanbanAlerts() } returns true
        every { AuthManager.setNotifyKanbanAlerts(any()) } returns Unit
        every { AuthManager.isNotifySessionCompletions() } returns false
        every { AuthManager.setNotifySessionCompletions(any()) } returns Unit
        every { AuthManager.isNotifySubagentCompletions() } returns true
        every { AuthManager.setNotifySubagentCompletions(any()) } returns Unit
        every { AuthManager.isNotifySessionPushOnly() } returns false
        every { AuthManager.setNotifySessionPushOnly(any()) } returns Unit
        every { AuthManager.isNotifyCronCompletions() } returns false
        every { AuthManager.isNotifyCronAcrossConnections() } returns false
        every { AuthManager.setNotifyCronCompletions(any()) } returns Unit
        every { AuthManager.getConnectionProfiles() } returns emptyList()
        every { AuthManager.getSelectedProfileId() } answers { storedSelectedProfileId }
        every { AuthManager.baseUrl() } returns "http://127.0.0.1:9119/"
        every { AuthManager.setBaseUrl(any()) } returns Unit
        every { AuthManager.setToken(any()) } returns Unit
        every { AuthManager.setAutoReconnect(any()) } returns Unit
        every { AuthManager.setThemePreference(any()) } returns Unit
        every { AuthManager.setUseDynamicColors(any()) } returns Unit
        every { AuthManager.setThemePreset(any()) } returns Unit
        every { AuthManager.setTypingEffectEnabled(any()) } returns Unit
        every { AuthManager.setAutoScrollEnabled(any()) } returns Unit
        every { AuthManager.setTypingEffectDelayMs(any()) } returns Unit
        every { AuthManager.setChatFontScale(any()) } returns Unit
        every { AuthManager.setChatPinchZoomEnabled(any()) } returns Unit
        every { AuthManager.setMessageStatsEnabled(any()) } returns Unit
        every { AuthManager.setUserMessageTokensEnabled(any()) } returns Unit
        every { AuthManager.setAssistantMessageTokensEnabled(any()) } returns Unit
        every { AuthManager.setTokensPerSecondEnabled(any()) } returns Unit
        every { AuthManager.setModelProviderShown(any()) } returns Unit
        every { AuthManager.setGroupConsecutiveTools(any()) } returns Unit
        every { AuthManager.setWelcomeOrbEnabled(any()) } returns Unit
        every { AuthManager.setActivityOrb(any()) } returns Unit
        every { AuthManager.setKeepConnectedInBackground(any()) } returns Unit
        every { AuthManager.setSelectedProfileId(any()) } answers {
            storedSelectedProfileId = firstArg()
        }
        every { AuthManager.saveConnectionProfiles(any()) } returns Unit
        every { AuthManager.setProfileToken(any(), any()) } returns Unit
        every { AuthManager.getProfileToken(any()) } returns null
        every { AuthManager.ensureDefaultProfile() } returns Unit

        // selectProfile/deleteProfile route the switch through the coordinator
        // (selection + Retrofit + WebSocket re-dial). Mirror the selection
        // side-effect like the real coordinator's setSelectedProfileId does,
        // so loadSettings() observes the new selection.
        mockkObject(ProfileSwitchCoordinator)
        coEvery { ProfileSwitchCoordinator.switchConnectionProfile(any()) } answers {
            storedSelectedProfileId = firstArg()
        }
        coEvery { ProfileSwitchCoordinator.prepareConnectionProfile(any()) } answers {
            storedSelectedProfileId = firstArg()
        }
        every { ApiClient.rebuild() } returns Unit
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun testSelectProfile_updatesAndRebuildsApi() {
        every { AuthManager.getConnectionProfiles() } returns testProfiles

        val viewModel = createViewModel()

        viewModel.selectProfile("prof-2")
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify { ProfileSwitchCoordinator.switchConnectionProfile("prof-2") }
        assertEquals("prof-2", viewModel.uiState.value.selectedProfileId)
        assertEquals("Home", viewModel.uiState.value.renameProfileName)
    }

    @Test
    fun testSelectProfile_nullFallsBackToDefault() {
        every { AuthManager.getConnectionProfiles() } returns testProfiles
        storedSelectedProfileId = "prof-1"

        val viewModel = createViewModel()

        viewModel.selectProfile(AuthManager.DEFAULT_PROFILE_ID)
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify { ProfileSwitchCoordinator.switchConnectionProfile(AuthManager.DEFAULT_PROFILE_ID) }
        assertEquals(AuthManager.DEFAULT_PROFILE_ID, viewModel.uiState.value.selectedProfileId)
    }

    @Test
    fun testDeleteProfile_removesProfileAndToken() {
        every { AuthManager.getConnectionProfiles() } returns testProfiles
        every { AuthManager.getSelectedProfileId() } returns "prof-1"

        val viewModel = createViewModel()

        viewModel.deleteProfile("prof-1")
        testDispatcher.scheduler.advanceUntilIdle()

        verify { AuthManager.saveConnectionProfiles(any()) }
        verify { AuthManager.setProfileToken("prof-1", null) }
        // The deleted profile was selected — the fallback switch re-homes
        // everything (selection + Retrofit + WebSocket) to default.
        coVerify { ProfileSwitchCoordinator.switchConnectionProfile(AuthManager.DEFAULT_PROFILE_ID) }
    }

    @Test
    fun testDeleteProfile_nonSelected_doesNotChangeSelectedId() {
        every { AuthManager.getConnectionProfiles() } returns testProfiles
        every { AuthManager.getSelectedProfileId() } returns "prof-1"

        val viewModel = createViewModel()

        viewModel.deleteProfile("prof-2")
        testDispatcher.scheduler.advanceUntilIdle()

        verify { AuthManager.saveConnectionProfiles(any()) }
        verify { AuthManager.setProfileToken("prof-2", null) }
        // Selected profile (prof-1) was NOT deleted — should NOT change selection
        verify(exactly = 0) { AuthManager.setSelectedProfileId(any()) }
        coVerify(exactly = 0) { ProfileSwitchCoordinator.switchConnectionProfile(any()) }
        verify { ApiClient.rebuild() }
    }

    @Test
    fun testSaveProfileFromDialog_activeEditPreparesConnectionAndInactiveEditDoesNotDial() {
        every { AuthManager.getConnectionProfiles() } returns testProfiles
        storedSelectedProfileId = "prof-1"
        val viewModel = createViewModel()

        viewModel.openEditProfile("prof-1")
        viewModel.onDialogProfileNameChange("Work LAN")
        viewModel.saveProfileFromDialog()
        testDispatcher.scheduler.advanceUntilIdle()
        coVerify { ProfileSwitchCoordinator.switchConnectionProfile("prof-1") }

        io.mockk.clearMocks(ProfileSwitchCoordinator, answers = false)
        viewModel.openEditProfile("prof-2")
        viewModel.onDialogProfileNameChange("Home LAN")
        viewModel.saveProfileFromDialog()
        testDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 0) { ProfileSwitchCoordinator.switchConnectionProfile(any()) }
    }

    @Test
    fun testDeleteProfile_clearsStoredSessionIdsForConnection() {
        val viewModel = createViewModel()

        viewModel.deleteProfile("prof-1")
        testDispatcher.scheduler.advanceUntilIdle()

        verify { AuthManager.clearLastOpenedSessionIdsForConnection("prof-1") }
    }

    @Test
    fun testTestConnection_wrongKeyAgainstPublicStatus_reportsAuthFailure401() =
        runTest {
            val mockApi = mockk<HermesApiService>()
            every { ApiClient.hermesApi } returns mockApi
            coEvery { mockApi.getStatus() } returns Response.success(StatusResponse(version = "1.0"))
            coEvery { mockApi.getSessionStats() } returns Response.error(401, "".toResponseBody(null))

            val viewModel = SettingsViewModel(ioDispatcher = testDispatcher)
            testDispatcher.scheduler.advanceUntilIdle()
            viewModel.onTokenChange("wrong-key")

            viewModel.testConnection()
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(false, viewModel.uiState.value.isTesting)
            assertEquals("❌ Key rejected by server (401 Unauthorized)", viewModel.uiState.value.testResult)
            coVerify(exactly = 1) { mockApi.getStatus() }
            coVerify(exactly = 1) { mockApi.getSessionStats() }
        }

    @Test
    fun testTestConnection_wrongKeyAgainstPublicStatus_reportsAuthFailure403() =
        runTest {
            val mockApi = mockk<HermesApiService>()
            every { ApiClient.hermesApi } returns mockApi
            coEvery { mockApi.getStatus() } returns Response.success(StatusResponse(version = "1.0"))
            coEvery { mockApi.getSessionStats() } returns Response.error(403, "".toResponseBody(null))

            val viewModel = SettingsViewModel(ioDispatcher = testDispatcher)
            testDispatcher.scheduler.advanceUntilIdle()
            viewModel.onTokenChange("wrong-key")

            viewModel.testConnection()
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(false, viewModel.uiState.value.isTesting)
            assertEquals("❌ Server refused access (403)", viewModel.uiState.value.testResult)
        }

    @Test
    fun testTestConnection_olderServerMissingSessionStats_reportsReachableUnverified() =
        runTest {
            val mockApi = mockk<HermesApiService>()
            every { ApiClient.hermesApi } returns mockApi
            coEvery { mockApi.getStatus() } returns Response.success(StatusResponse(version = "1.0"))
            coEvery { mockApi.getSessionStats() } returns Response.error(404, "".toResponseBody(null))

            val viewModel = SettingsViewModel(ioDispatcher = testDispatcher)
            testDispatcher.scheduler.advanceUntilIdle()
            viewModel.onTokenChange("valid-key")

            viewModel.testConnection()
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(false, viewModel.uiState.value.isTesting)
            assertEquals("✅ Reachable (auth not verified on older server)", viewModel.uiState.value.testResult)
        }

    @Test
    fun testTestConnection_validKey_reportsSuccess() =
        runTest {
            val mockApi = mockk<HermesApiService>()
            every { ApiClient.hermesApi } returns mockApi
            coEvery { mockApi.getStatus() } returns Response.success(StatusResponse(version = "1.0"))
            coEvery { mockApi.getSessionStats() } returns
                Response.success(SessionStatsResponse(total = 2, messages = 5))

            val viewModel = SettingsViewModel(ioDispatcher = testDispatcher)
            testDispatcher.scheduler.advanceUntilIdle()
            viewModel.onTokenChange("valid-key")

            viewModel.testConnection()
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(false, viewModel.uiState.value.isTesting)
            assertEquals("✅ Connected successfully", viewModel.uiState.value.testResult)
        }

    @Test
    fun refreshConnectionProfilesReconcilesExternalChanges() {
        val viewModel = createViewModel()
        val updated =
            listOf(
                ConnectionProfile(id = "prof-3", name = "Lab", baseUrl = "http://10.0.0.3:9119/"),
            )
        every { AuthManager.getConnectionProfiles() } returns updated
        every { AuthManager.getSelectedProfileId() } returns "prof-3"
        every { AuthManager.getBaseUrl() } returns "http://10.0.0.3:9119/"

        viewModel.refreshConnectionProfiles()

        assertEquals(updated, viewModel.uiState.value.profiles)
        assertEquals("prof-3", viewModel.uiState.value.selectedProfileId)
        assertEquals("http://10.0.0.3:9119/", viewModel.uiState.value.baseUrl)
    }

    @Test
    fun onVoiceInputModeChangePersistsAndUpdatesState() {
        val viewModel = createViewModel()
        assertEquals(VoiceInputMode.GATEWAY, viewModel.uiState.value.voiceInputMode)

        viewModel.onVoiceInputModeChange(VoiceInputMode.ON_DEVICE)

        assertEquals(VoiceInputMode.ON_DEVICE, viewModel.uiState.value.voiceInputMode)
        verify { AuthManager.setVoiceInputMode(VoiceInputMode.ON_DEVICE) }
    }

    @Test
    fun onVoiceNoteMaxDurationChangePersistsAndUpdatesState() {
        val viewModel = createViewModel()
        assertEquals(VoiceNoteMaxDuration.TWO_MINUTES, viewModel.uiState.value.voiceNoteMaxDuration)

        viewModel.onVoiceNoteMaxDurationChange(VoiceNoteMaxDuration.TEN_MINUTES)

        assertEquals(VoiceNoteMaxDuration.TEN_MINUTES, viewModel.uiState.value.voiceNoteMaxDuration)
        verify { AuthManager.setVoiceNoteMaxDuration(VoiceNoteMaxDuration.TEN_MINUTES) }
    }

    @Test
    fun onTtsModeChangePersistsAndUpdatesState() {
        val viewModel = createViewModel()
        assertEquals(TtsMode.GATEWAY, viewModel.uiState.value.ttsMode)

        viewModel.onTtsModeChange(TtsMode.ON_DEVICE)

        assertEquals(TtsMode.ON_DEVICE, viewModel.uiState.value.ttsMode)
        verify { AuthManager.setTtsMode(TtsMode.ON_DEVICE) }
    }

    @Test
    fun welcomeOrbOptInPersistsAndUpdatesState() {
        val viewModel = createViewModel()
        assertEquals(false, viewModel.uiState.value.welcomeOrbEnabled)

        viewModel.onWelcomeOrbEnabledChange(true)

        assertEquals(true, viewModel.uiState.value.welcomeOrbEnabled)
        verify { AuthManager.setWelcomeOrbEnabled(true) }
    }

    @Test
    fun onAutoSpeakRepliesChangePersistsAndUpdatesState() {
        val viewModel = createViewModel()
        assertEquals(false, viewModel.uiState.value.autoSpeakReplies)

        viewModel.onAutoSpeakRepliesChange(true)

        assertEquals(true, viewModel.uiState.value.autoSpeakReplies)
        verify { AuthManager.setAutoSpeakRepliesEnabled(true) }
    }

    @Test
    fun onPromptHistorySuggestionsEnabledChangePersistsAndUpdatesState() {
        val viewModel = createViewModel()
        assertEquals(true, viewModel.uiState.value.promptHistorySuggestionsEnabled)

        viewModel.onPromptHistorySuggestionsEnabledChange(false)

        assertEquals(false, viewModel.uiState.value.promptHistorySuggestionsEnabled)
        verify { AuthManager.setPromptHistorySuggestionsEnabled(false) }
    }
}
