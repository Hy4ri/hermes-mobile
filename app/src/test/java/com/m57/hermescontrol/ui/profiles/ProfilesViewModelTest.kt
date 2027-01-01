package com.m57.hermescontrol.ui.profiles

import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.ActiveProfileResponse
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.ProfileDescribeAutoResponse
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.model.StatusResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.HermesWsClient
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

/**
 * Issue #781 — Profiles screen delete/rename/auto-describe/setup-command.
 * Contracts verified against hermes-agent web_routers/profiles.py:
 * - PATCH  /api/profiles/{name} {new_name} -> {ok, name, path}
 * - DELETE /api/profiles/{name} -> {ok, path}
 * - POST   /api/profiles/{name}/describe-auto {overwrite} -> {ok, reason, description, description_auto}
 *   (generation failures come back as ok:false + reason, NOT an HTTP error)
 * - GET    /api/profiles/{name}/setup-command -> {command}
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfilesViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApi: HermesApiService
    private var storedPinnedModels: MutableList<PinnedModel> = mutableListOf()
    private var storedSelectedProfile: String? = null
    private var storedProfileToken: String? = null
    private var storedHiddenProfiles: MutableList<String> = mutableListOf()

    private fun stubProfilesLoad() {
        coEvery { mockApi.getProfiles() } returns
            Response.success(ProfilesResponse(listOf(ProfileInfo(name = "default", is_default = true))))
        coEvery { mockApi.getActiveProfile() } returns Response.success(ActiveProfileResponse(active = "default"))
        coEvery { mockApi.getStatus() } returns Response.success(StatusResponse())
    }

    @Before
    fun setUp() {
        // NOTE: no mockkStatic(Dispatchers) here — a static Dispatchers mock
        // bleeds into later test classes in the same JVM (see the same comment
        // in ProfileSwitchCoordinatorTest). setMain alone is safe: it only
        // affects Dispatchers.Main and is undone by resetMain in tearDown.
        Dispatchers.setMain(testDispatcher)

        mockkObject(AuthManager)
        storedPinnedModels = mutableListOf()
        storedSelectedProfile = null
        storedProfileToken = null
        every { AuthManager.getPinnedModels() } answers { storedPinnedModels.toList() }
        every { AuthManager.savePinnedModels(any()) } answers {
            storedPinnedModels = firstArg<List<PinnedModel>>().toMutableList()
        }
        every { AuthManager.getSelectedProfileId() } answers { storedSelectedProfile }
        every { AuthManager.setSelectedProfileId(any()) } answers {
            storedSelectedProfile = firstArg<String?>()
        }
        every { AuthManager.getToken() } answers { "tok-abc" }
        every { AuthManager.getProfileToken(any()) } answers { storedProfileToken }
        every { AuthManager.setProfileToken(any(), any()) } answers {
            storedProfileToken = secondArg<String?>()
        }
        every { AuthManager.getHiddenProfiles() } answers { storedHiddenProfiles.toList() }
        every { AuthManager.hideProfile(any()) } answers {
            val name = firstArg<String>()
            if (!storedHiddenProfiles.contains(name)) storedHiddenProfiles.add(name)
        }
        every { AuthManager.unhideProfile(any()) } answers {
            val name = firstArg<String>()
            storedHiddenProfiles.remove(name)
        }

        mockkObject(HermesWsClient)
        every { HermesWsClient.disconnect() } returns Unit
        every { HermesWsClient.connect() } returns Unit

        mockkObject(ProfileSwitchCoordinator)
        coEvery { ProfileSwitchCoordinator.switchProfile(any()) } returns NetworkResult.Success(Unit)

        mockkObject(ApiClient)
        mockApi = mockk(relaxed = true)
        every { ApiClient.hermesApi } returns mockApi

        stubProfilesLoad()
    }

    private fun <T> errorResponse(code: Int): Response<T> = Response.error(code, "{}".toResponseBody(null))

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createViewModel(): ProfilesViewModel {
        val vm = ProfilesViewModel(ioDispatcher = testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()
        return vm
    }

    @Test
    fun `renameProfile to same name is a no-op`() {
        // If the VM ever fired the API with an unchanged name, this stub throws
        // and the test fails — no fragile exactly=0 verification needed.
        coEvery { mockApi.renameProfile(any(), any()) } throws IllegalStateException("should not be called")

        val vm = createViewModel()
        vm.renameProfile("work", "work")
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.uiState.value.toastMessage)
    }

    @Test
    fun `autoDescribeProfile ok false surfaces backend reason`() {
        coEvery { mockApi.describeProfileAuto(any(), any()) } returns
            Response.success(ProfileDescribeAutoResponse(ok = false, reason = "no aux client configured"))

        val vm = createViewModel()
        vm.autoDescribeProfile("work")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(R.string.profiles_toast_auto_describe_reason, vm.uiState.value.toastRes)
        assertTrue(
            vm.uiState.value.toastArgs
                .contains("no aux client configured"),
        )
        assertFalse(vm.uiState.value.isAutoDescribing)
    }

    @Test
    fun `selectActiveProfile failure rolls back optimistic state`() {
        coEvery {
            ProfileSwitchCoordinator.switchProfile("work")
        } returns NetworkResult.Failure(NetworkError.Http(code = 500, message = "boom"))

        val vm = createViewModel()
        vm.selectActiveProfile("work")
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(vm.uiState.value.activeProfileName)
        assertEquals(R.string.profiles_toast_switch_failed, vm.uiState.value.toastRes)
    }

    @Test
    fun `loadProfiles keeps profiles usable when optional status request fails`() {
        coEvery { mockApi.getStatus() } returns errorResponse(404)

        val vm = createViewModel()
        vm.loadProfiles()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            listOf("default"),
            vm.uiState.value.profiles
                .map { it.name },
        )
        assertEquals("default", vm.uiState.value.activeProfileName)
        assertTrue(
            vm.uiState.value.sharedGatewayProfiles
                .isEmpty(),
        )
        assertNull(vm.uiState.value.errorMessage)
    }
}
