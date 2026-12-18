package com.m57.hermescontrol.ui.profiles

import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.CreateProfileRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class BotCreationTest {
    private val dispatcher = StandardTestDispatcher()
    private val api = mockk<HermesApiService>()
    private var scope = DataScope("home", "https://example.test", "work")
    private val switcher = AgentSwitcherViewModel(dispatcher)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(AuthManager, ApiClient, AgentDisplayName, ProfileSwitchCoordinator)
        every { AuthManager.currentDataScope() } answers { scope }
        every { AuthManager.activeProfileId } returns MutableStateFlow("work")
        every { ApiClient.hermesApi } returns api
        every { AgentDisplayName.set(any(), any(), any()) } just Runs
        every { AgentDisplayName.setMascot(any(), any(), any()) } just Runs
        coEvery { ProfileSwitchCoordinator.switchProfile(any()) } returns NetworkResult.Success(Unit)
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    fun failedCreationKeepsThreadAndAllowsExplicitRetryBeforeListLoads() {
        val requests = mutableListOf<CreateProfileRequest>()
        coEvery { api.createProfile(capture(requests)) } returnsMany
            listOf(Response.error(409, "Conflict".toResponseBody()), Response.success(Unit))

        switcher.createAgent("Work")
        switcher.createAgent("Work")
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, requests.size)
        assertNotNull(switcher.switchError.value)
        assertFalse(switcher.creating.value)
        coVerify(exactly = 0) { ProfileSwitchCoordinator.switchProfile(any()) }

        switcher.createAgent("Work", variant = 3)
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(switcher.switchError.value)
        assertEquals("work", requests.last().clone_from)
        assertEquals(
            "work-2",
            switcher.agentProfiles.value
                .single()
                .name,
        )
        verify(exactly = 1) { AgentDisplayName.setMascot("home", "work-2", 3) }
        coVerify(exactly = 1) { ProfileSwitchCoordinator.switchProfile("work-2") }
    }

    @Test
    fun lateSuccessAfterConnectionChangeCannotRenameOrSwitchAnotherGatewaysBot() {
        coEvery { api.createProfile(any()) } coAnswers {
            scope = scope.copy(connectionProfileId = "away")
            Response.success(Unit)
        }
        switcher.createAgent("Travel")
        dispatcher.scheduler.advanceUntilIdle()
        assertFalse(switcher.creating.value)
        assertEquals(0, switcher.agentProfiles.value.size)
        verify(exactly = 0) { AgentDisplayName.set(any(), any(), any()) }
        verify(exactly = 0) { AgentDisplayName.setMascot(any(), any(), any()) }
        coVerify(exactly = 0) { ProfileSwitchCoordinator.switchProfile(any()) }
    }
}
