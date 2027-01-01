package com.m57.hermescontrol.ui.pairing

import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.PairingApproveRequest
import com.m57.hermescontrol.data.model.PairingItem
import com.m57.hermescontrol.data.model.PairingResponse
import com.m57.hermescontrol.data.model.PairingRevokeRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class PairingViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val mockApi = mockk<HermesApiService>(relaxed = true)

    private fun createViewModel(): PairingViewModel {
        val vm = PairingViewModel()
        vm.ioDispatcher = testDispatcher
        testDispatcher.scheduler.advanceUntilIdle()
        return vm
    }

    private fun settle() {
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private fun stubPairing(
        pending: List<PairingItem> = emptyList(),
        approved: List<PairingItem> = emptyList(),
    ) {
        coEvery { mockApi.getPairing() } returns
            Response.success(PairingResponse(pending = pending, approved = approved))
    }

    @Before
    fun setUp() {
        AuthManager.resetAuthStateForTest()
        Dispatchers.setMain(testDispatcher)
        mockkObject(ApiClient)
        every { ApiClient.hermesApi } returns mockApi
    }

    @After
    fun tearDown() {
        AuthManager.resetAuthStateForTest()
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `approvePairing sends request id and captures active profile`() {
        AuthManager.setActiveProfileId("work")
        val requestSlot = slot<PairingApproveRequest>()
        coEvery { mockApi.approvePairing(capture(requestSlot)) } returns Response.success(Unit)
        stubPairing()
        val vm = createViewModel()

        vm.approvePairing("telegram", "req-1")
        settle()

        assertEquals("telegram", requestSlot.captured.platform)
        assertEquals("req-1", requestSlot.captured.requestId)
        assertEquals("work", requestSlot.captured.profile)
        assertNull(requestSlot.captured.code)
        coVerify(exactly = 1) { mockApi.getPairing() }
        assertEquals(R.string.pairing_approved, vm.uiState.value.toastRes)
    }

    @Test
    fun `revokePairing sends platform and user id and captures active profile`() {
        AuthManager.setActiveProfileId("work")
        val requestSlot = slot<PairingRevokeRequest>()
        coEvery { mockApi.revokePairing(capture(requestSlot)) } returns Response.success(Unit)
        stubPairing()
        val vm = createViewModel()

        vm.revokePairing("discord", "u2")
        settle()

        assertEquals("discord", requestSlot.captured.platform)
        assertEquals("u2", requestSlot.captured.userId)
        assertEquals("work", requestSlot.captured.profile)
        coVerify(exactly = 1) { mockApi.getPairing() }
        assertEquals(R.string.pairing_revoked, vm.uiState.value.toastRes)
        assertEquals(listOf<Any>("u2"), vm.uiState.value.toastArgs)
    }

    @Test
    fun `switch scope before async action completes uses captured profile not new ambient and guards reload`() {
        AuthManager.setActiveProfileId("profile-initial")
        val requestSlot = slot<PairingApproveRequest>()
        coEvery { mockApi.approvePairing(capture(requestSlot)) } returns Response.success(Unit)
        stubPairing()
        val vm = createViewModel()

        // Set up custom test dispatcher behavior or switch profile before action finishes
        vm.approvePairing("telegram", "req-99")
        // Switch profile in AuthManager while action is queued / before settle
        AuthManager.setActiveProfileId("profile-switched")
        settle()

        // Request must have used captured profile
        assertEquals("profile-initial", requestSlot.captured.profile)
        // Since profile/scope switched, old-scope completion must NOT contaminate state or reload pairing
        coVerify(exactly = 0) { mockApi.getPairing() }
        assertNull(vm.uiState.value.toastMessage)
        assertEquals(0, vm.uiState.value.toastRes)
        assertNull(vm.uiState.value.actionKey)
    }
}
