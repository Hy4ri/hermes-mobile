package com.m57.hermescontrol.assistant.panel

import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.CanonicalSessionInfo
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.repository.VoiceLiveRepository
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.profilelock.FakeSharedPreferences
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.profilelock.ProfileLockStore
import com.m57.hermescontrol.profilelock.ProfileLockTarget
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Runs the panel's switch over the real [ProfileSwitchCoordinator]. */
@OptIn(ExperimentalCoroutinesApi::class)
class PanelAgentsTest {
    private val dispatcher = StandardTestDispatcher()
    private var connection = "pc"
    private var profile: String? = null
    private val tokens = mutableMapOf<String, String?>("pc" to "token-pc", "laptop" to "token-laptop")
    private var remembered: PanelAgentRef? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        ProfileSwitchCoordinator.ioDispatcher = dispatcher
        mockkObject(AuthManager)
        mockkObject(HermesWsClient)
        mockkObject(ApiClient)
        every { ApiClient.rebuild() } returns Unit
        every { HermesWsClient.disconnect(any()) } returns Unit
        every { HermesWsClient.connect() } returns Unit
        every { AuthManager.authGenerationFlow } returns MutableStateFlow(0L)
        every { AuthManager.getConnectionProfiles() } returns
            listOf(
                ConnectionProfile("pc", "PC", baseUrl = "https://pc.test/", wsAuthParam = "token"),
                ConnectionProfile("laptop", "Laptop", baseUrl = "https://laptop.test/", wsAuthParam = "ticket"),
            )
        every { AuthManager.getSelectedProfileId() } answers { connection }
        every { AuthManager.getProfileToken(any()) } answers { tokens[firstArg()] }
        every { AuthManager.getToken() } answers { tokens[connection] }
        every { AuthManager.isGatedMode() } answers { connection == "laptop" }
        every { AuthManager.getAssistantPanelAgent() } answers { remembered }
        every { AuthManager.currentDataScope() } answers {
            DataScope(connection, "https://$connection.test", profile ?: AuthManager.DEFAULT_PROFILE_ID)
        }
        coEvery { AuthManager.syncCookieStoreForProfile(any()) } returns Unit
        // As in AuthManager: a new connection starts on its default agent, and a lock refuses the change.
        every { AuthManager.setSelectedProfileId(any()) } answers {
            val id = firstArg<String?>()
            if (ProfileLock.allowsConnection(id)) {
                if (id != connection) profile = null
                connection = requireNotNull(id)
            }
        }
        every { AuthManager.setActiveProfileId(any()) } answers { profile = firstArg() }
        ProfileLock.setStoreForTest(null)
    }

    @After
    fun tearDown() {
        ProfileSwitchCoordinator.ioDispatcher = Dispatchers.IO
        ProfileLock.setStoreForTest(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun lockTo(
        connectionId: String,
        profileName: String,
    ) {
        ProfileLock.setStoreForTest(ProfileLockStore(FakeSharedPreferences()))
        assertTrue(ProfileLock.enable(ProfileLockTarget(connectionId, profileName), "1234"))
    }

    @Test
    fun `an agent on the same gateway or another one is reached with one dial`() =
        runTest(dispatcher) {
            val targets =
                listOf(
                    PanelAgentRef("pc", "coder"),
                    PanelAgentRef("laptop", "default"),
                    PanelAgentRef("pc", "coder"),
                )
            targets.forEachIndexed { index, target ->
                assertTrue(switchToPanelAgent(target) { true })
                assertEquals(target, selectedPanelAgent())
                verify(exactly = index + 1) { HermesWsClient.connect() }
            }
        }

    @Test
    fun `a switch the user left finishes the selection without dialing`() =
        runTest(dispatcher) {
            assertTrue(switchToPanelAgent(PanelAgentRef("laptop", "coder")) { false })

            assertEquals(PanelAgentRef("laptop", "coder"), selectedPanelAgent())
            verify(atLeast = 1) { HermesWsClient.disconnect(clearPendingMessages = true) }
            verify(exactly = 0) { HermesWsClient.connect() }
        }

    @Test
    fun `selecting the same agent again wipes its chat and signs in again`() =
        runTest(dispatcher) {
            val wiped = mutableListOf<String>()
            backgroundScope.launch { ProfileSwitchCoordinator.switched.collect { wiped += it } }
            runCurrent()

            assertTrue(switchToPanelAgent(PanelAgentRef("pc", "default")) { true })
            runCurrent()

            assertEquals(listOf("default"), wiped)
            verify(exactly = 1) { HermesWsClient.disconnect(clearPendingMessages = true) }
            verify(exactly = 1) { HermesWsClient.connect() }
        }

    @Test
    fun `a connection switch that is refused never selects the profile on the old gateway`() =
        runTest(dispatcher) {
            lockTo("pc", "coder")

            assertFalse(switchToPanelAgent(PanelAgentRef("laptop", "coder")) { true })

            assertEquals(PanelAgentRef("pc", "default"), selectedPanelAgent())
            verify(exactly = 0) { AuthManager.setActiveProfileId(any()) }
            verify(exactly = 0) { HermesWsClient.connect() }
        }

    @Test
    fun `profile lock decides the first agent and refuses every other one`() {
        remembered = PanelAgentRef("laptop", "default")
        lockTo("pc", "default")

        assertEquals(PanelAgentRef("pc", "default"), initialPanelAgent())
        assertNull(panelAgentRefusal(PanelAgentRef("pc", "default")))
        assertEquals(PanelProblem.PROFILE_LOCKED, panelAgentRefusal(PanelAgentRef("laptop", "default")))
        assertEquals(PanelProblem.PROFILE_LOCKED, panelAgentRefusal(PanelAgentRef("pc", "coder")))
    }

    @Test
    fun `the last pick opens first unless its gateway was removed`() {
        remembered = PanelAgentRef("laptop", "default")
        assertEquals(remembered, initialPanelAgent())

        remembered = PanelAgentRef("removed", "default")
        assertEquals(PanelAgentRef("pc", "default"), initialPanelAgent())
    }

    @Test
    fun `a gateway without a stored sign-in is refused and marked in the list`() {
        tokens["laptop"] = null

        val laptop = PanelAgentRef("laptop", "default")
        assertEquals(PanelProblem.SIGNED_OUT, panelAgentRefusal(laptop))
        assertFalse(describePanelAgent(laptop).signedIn)
    }

    @Test
    fun `the Bot Chat is the live tip of the registry row`() {
        val roster =
            listOf(
                ProfileInfo("default", canonical_session = CanonicalSessionInfo(id = "root", resolved_id = "tip")),
                ProfileInfo("coder", canonical_session = CanonicalSessionInfo(id = "root-2", resolved_id = " ")),
                ProfileInfo("new"),
            )

        assertEquals(PanelBotChat.Found("tip"), roster.botChatOf("default"))
        assertEquals(PanelBotChat.Found("root-2"), roster.botChatOf("coder"))
        assertEquals(PanelBotChat.None, roster.botChatOf("new"))
        assertEquals(PanelBotChat.AgentMissing, roster.botChatOf("deleted"))
    }

    @Test
    fun `reusing a connection id cannot authorize a delayed release against an old endpoint or login`() {
        val pc = DataScope("pc", "https://pc.test", "default")
        assertThrows(IllegalStateException::class.java) {
            VoiceLiveRepository.bearerFor(pc.copy(baseUrl = "https://old.test"))
        }
        every { AuthManager.authGenerationFlow } returns MutableStateFlow(1L)
        assertThrows(IllegalStateException::class.java) { VoiceLiveRepository.bearerFor(pc) }
        verify(exactly = 0) { AuthManager.getProfileToken(any()) }
    }

    @Test
    fun `a call released after a gateway switch never carries the other gateway's token`() {
        val pc = DataScope("pc", "https://pc.test", "default")
        val laptop = DataScope("laptop", "https://laptop.test", "default")

        assertEquals("token-pc", VoiceLiveRepository.bearerFor(pc))
        connection = "laptop"
        assertEquals("token-pc", VoiceLiveRepository.bearerFor(pc))
        assertNull("The laptop signs in with a cookie", VoiceLiveRepository.bearerFor(laptop))

        // Signed out of the PC while the laptop is selected: no substitute.
        tokens["pc"] = null
        assertNull(VoiceLiveRepository.bearerFor(pc))
        connection = "pc"
        assertNull(VoiceLiveRepository.bearerFor(laptop))
    }
}
