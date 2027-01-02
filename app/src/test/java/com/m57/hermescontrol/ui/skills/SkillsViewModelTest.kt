package com.m57.hermescontrol.ui.skills

import android.app.Application
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.HubSkill
import com.m57.hermescontrol.data.model.LockSkillRequest
import com.m57.hermescontrol.data.model.LockSkillResponse
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.data.model.SkillHubPreviewResponse
import com.m57.hermescontrol.data.model.SkillHubSource
import com.m57.hermescontrol.data.model.SkillHubSourcesResponse
import com.m57.hermescontrol.data.model.SkillScanFinding
import com.m57.hermescontrol.data.model.SkillScanResponse
import com.m57.hermescontrol.data.model.ToggleSkillRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class SkillsViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val mockApi = mockk<HermesApiService>(relaxed = true)
    private val app = mockk<Application>(relaxed = true)

    private fun createViewModel(): SkillsViewModel = SkillsViewModel(app).also { it.ioDispatcher = testDispatcher }

    private fun settle() {
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private val sourcesResponse =
        SkillHubSourcesResponse(
            sources =
                listOf(
                    SkillHubSource(id = "hermes-index", label = "Hermes Index", available = true),
                    SkillHubSource(id = "github", label = "GitHub", rateLimited = true),
                ),
            indexAvailable = true,
            featured =
                listOf(
                    HubSkill(
                        name = "web-research",
                        description = "Find and verify current web facts",
                        source = "hermes-index",
                        identifier = "hermes-index:web-research",
                    ),
                ),
        )

    private val scanResponse =
        SkillScanResponse(
            identifier = "hermes-index:web-research",
            name = "web-research",
            source = "hermes-index",
            trustLevel = "trusted",
            verdict = "safe",
            summary = "No issues found",
            policy = "allow",
            policyReason = "No dangerous patterns detected.",
            findings =
                listOf(
                    SkillScanFinding(
                        severity = "low",
                        category = "network",
                        file = "scripts/fetch.py",
                        line = 12,
                        description = "Uses urllib without a timeout.",
                    ),
                ),
            severityCounts = mapOf("low" to 1),
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkObject(ApiClient)
        every { ApiClient.hermesApi } returns mockApi
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `previewHubSkill fences late preview response when identifier replaced`() {
        val firstDeferred = CompletableDeferred<Response<SkillHubPreviewResponse>>()
        val secondResponse =
            SkillHubPreviewResponse(
                name = "second-skill",
                skillMd = "# Second Skill\nContent 2",
                identifier = "hub:second",
            )

        coEvery { mockApi.previewHubSkill("hub:first") } coAnswers { firstDeferred.await() }
        coEvery { mockApi.previewHubSkill("hub:second") } returns Response.success(secondResponse)

        val vm = createViewModel()
        // Trigger first preview
        vm.previewHubSkill("hub:first")
        testDispatcher.scheduler.runCurrent()

        assertEquals("hub:first", vm.uiState.value.hubPreviewIdentifier)
        assertEquals(true, vm.uiState.value.isHubPreviewing)

        // Trigger second preview before first completes
        vm.previewHubSkill("hub:second")
        settle()

        assertEquals("hub:second", vm.uiState.value.hubPreviewIdentifier)
        assertEquals("# Second Skill\nContent 2", vm.uiState.value.hubPreviewContent)
        assertEquals(false, vm.uiState.value.isHubPreviewing)

        // Now first preview completes late
        firstDeferred.complete(
            Response.success(
                SkillHubPreviewResponse(
                    name = "first-skill",
                    skillMd = "# First Skill\nContent 1",
                    identifier = "hub:first",
                ),
            ),
        )
        settle()

        // State must retain the second skill and not be overwritten by late first response
        assertEquals("hub:second", vm.uiState.value.hubPreviewIdentifier)
        assertEquals("# Second Skill\nContent 2", vm.uiState.value.hubPreviewContent)
    }

    @Test
    fun `clearScopeOwnedState fences late preview response`() {
        val deferred = CompletableDeferred<Response<SkillHubPreviewResponse>>()
        val previewResponse =
            SkillHubPreviewResponse(
                name = "web-research",
                skillMd = "# Web Research\nContent",
                identifier = "hermes-index:web-research",
            )
        coEvery { mockApi.previewHubSkill("hermes-index:web-research") } coAnswers { deferred.await() }

        val vm = createViewModel()
        vm.previewHubSkill("hermes-index:web-research")
        testDispatcher.scheduler.runCurrent()

        assertEquals("hermes-index:web-research", vm.uiState.value.hubPreviewIdentifier)
        assertEquals(true, vm.uiState.value.isHubPreviewing)

        // Clear scope-owned state (e.g. profile/scope transition)
        vm.clearScopeOwnedState()
        assertNull(vm.uiState.value.hubPreviewIdentifier)
        assertNull(vm.uiState.value.hubPreviewContent)
        assertEquals(false, vm.uiState.value.isHubPreviewing)

        // Delayed response resolves
        deferred.complete(Response.success(previewResponse))
        settle()

        // Late response must not populate preview content
        assertNull(vm.uiState.value.hubPreviewIdentifier)
        assertNull(vm.uiState.value.hubPreviewContent)
        assertEquals(false, vm.uiState.value.isHubPreviewing)
    }

    // ── Installed skills and Hub operations ─────────────────────────────

    @Test
    fun `toggleSkill failure reverts optimistic update and surfaces toast error`() {
        val errorResponse = Response.error<Unit>(500, "".toResponseBody(null))
        val skill = Skill("Skill 1", "Description 1", "Category 1", false)
        coEvery { mockApi.getSkills() } returns Response.success(listOf(skill))
        coEvery { mockApi.toggleSkill(ToggleSkillRequest("Skill 1", true)) } returns errorResponse

        val vm = createViewModel()
        vm.loadSkills()
        settle()

        assertFalse(
            vm.uiState.value.skills[0]
                .enabled,
        )

        vm.toggleSkill(vm.uiState.value.skills[0])
        // Verify optimistic update
        assertTrue(
            vm.uiState.value.skills[0]
                .enabled,
        )

        settle()
        // Verify reverted state and toast error message
        assertFalse(
            vm.uiState.value.skills[0]
                .enabled,
        )
        assertEquals(R.string.skills_toggle_failed, vm.uiState.value.toastRes)
        assertTrue(
            vm.uiState.value.toastArgs
                .any { it.toString().contains("HTTP 500") },
        )
    }

    @Test
    fun `lockSkill leaves confirmed state unchanged while saving and updates confirmed state on success`() {
        val skill = Skill("Skill 1", "Description 1", "Category 1", true, locked = false)
        val deferredResponse = CompletableDeferred<Response<LockSkillResponse>>()
        coEvery { mockApi.getSkills() } returns Response.success(listOf(skill))
        coEvery {
            mockApi.lockSkill(
                LockSkillRequest(
                    name = "Skill 1",
                    locked = true,
                    profile = "default",
                ),
            )
        } coAnswers { deferredResponse.await() }

        val vm = createViewModel()
        vm.loadSkills()
        settle()

        assertEquals(
            false,
            vm.uiState.value.skills[0]
                .locked,
        )

        vm.lockSkill("Skill 1", true)
        // Verify confirmed state remains unchanged while saving (state-honest)
        assertEquals(
            false,
            vm.uiState.value.skills[0]
                .locked,
        )
        assertEquals(true, vm.uiState.value.isLocking)
        assertEquals("Skill 1", vm.uiState.value.lockingSkillName)

        // Complete network call
        deferredResponse.complete(
            Response.success(LockSkillResponse(ok = true, name = "Skill 1", locked = true)),
        )
        settle()

        // Verify confirmed state is updated only after successful response
        assertEquals(
            true,
            vm.uiState.value.skills[0]
                .locked,
        )
        assertEquals(false, vm.uiState.value.isLocking)
        assertNull(vm.uiState.value.lockingSkillName)
        assertNull(vm.uiState.value.toastMessage)
        assertEquals(0, vm.uiState.value.toastRes)
    }

    @Test
    fun `lockSkill failure leaves confirmed state unchanged and surfaces localized error`() {
        every { app.getString(com.m57.hermescontrol.R.string.skills_lock_failed, *anyVararg()) } answers {
            val formatArg = (args[1] as Array<*>)[0]
            "Failed to update lock: $formatArg"
        }
        val errorResponse =
            Response.error<LockSkillResponse>(
                500,
                """{"detail":"Could not lock 'Skill 1': skills/.usage.json is not writable."}""".toResponseBody(
                    "application/json".toMediaTypeOrNull(),
                ),
            )
        val skill = Skill("Skill 1", "Description 1", "Category 1", true, locked = false)
        coEvery { mockApi.getSkills() } returns Response.success(listOf(skill))
        coEvery {
            mockApi.lockSkill(
                LockSkillRequest(
                    name = "Skill 1",
                    locked = true,
                    profile = "default",
                ),
            )
        } returns errorResponse

        val vm = createViewModel()
        vm.loadSkills()
        settle()

        assertEquals(
            false,
            vm.uiState.value.skills[0]
                .locked,
        )

        vm.lockSkill("Skill 1", true)
        // Remains unchanged during saving
        assertEquals(
            false,
            vm.uiState.value.skills[0]
                .locked,
        )
        assertEquals(true, vm.uiState.value.isLocking)

        settle()
        // Still unchanged after failure
        assertEquals(
            false,
            vm.uiState.value.skills[0]
                .locked,
        )
        assertEquals(false, vm.uiState.value.isLocking)
        assertNull(vm.uiState.value.lockingSkillName)
        assertEquals(R.string.skills_lock_failed, vm.uiState.value.toastRes)
        assertTrue(
            vm.uiState.value.toastArgs
                .any { it.toString().contains("skills/.usage.json is not writable") },
        )
    }

    @Test
    fun `lockSkill populates active profile for non-default profile`() {
        val skill = Skill("Skill 1", "Description 1", "Category 1", true, locked = false)
        coEvery { mockApi.getSkills() } returns Response.success(listOf(skill))
        coEvery {
            mockApi.lockSkill(
                LockSkillRequest(
                    name = "Skill 1",
                    locked = true,
                    profile = "staging",
                ),
            )
        } returns Response.success(LockSkillResponse(ok = true, name = "Skill 1", locked = true))

        mockkObject(com.m57.hermescontrol.data.local.AuthManager)
        every {
            com.m57.hermescontrol.data.local.AuthManager
                .currentDataScope()
        } returns
            com.m57.hermescontrol.data.local.DataScope(
                connectionProfileId = "conn-1",
                baseUrl = "http://10.0.2.2:8000",
                activeProfileId = "staging",
            )

        val vm = createViewModel()
        vm.loadSkills()
        settle()

        vm.lockSkill("Skill 1", true)
        settle()

        assertEquals(
            true,
            vm.uiState.value.skills[0]
                .locked,
        )
        coVerify(exactly = 1) {
            mockApi.lockSkill(
                LockSkillRequest(
                    name = "Skill 1",
                    locked = true,
                    profile = "staging",
                ),
            )
        }
        unmockkObject(com.m57.hermescontrol.data.local.AuthManager)
    }

    @Test
    fun `lockSkill handles mismatched or ok false response safely`() {
        every { app.getString(com.m57.hermescontrol.R.string.skills_lock_failed, *anyVararg()) } answers {
            val formatArg = (args[1] as Array<*>)[0]
            "Failed to update lock: $formatArg"
        }
        val skill = Skill("Skill 1", "Description 1", "Category 1", true, locked = false)
        coEvery { mockApi.getSkills() } returns Response.success(listOf(skill))
        coEvery {
            mockApi.lockSkill(
                LockSkillRequest(
                    name = "Skill 1",
                    locked = true,
                    profile = "default",
                ),
            )
        } returns Response.success(LockSkillResponse(ok = false, name = "Skill 1", locked = false))

        val vm = createViewModel()
        vm.loadSkills()
        settle()

        vm.lockSkill("Skill 1", true)
        settle()

        assertEquals(
            false,
            vm.uiState.value.skills[0]
                .locked,
        )
        assertEquals(false, vm.uiState.value.isLocking)
        assertEquals(R.string.skills_lock_invalid_response, vm.uiState.value.toastRes)
    }

    @Test
    fun `lockSkill serializes mutations rejecting concurrent requests while one is pending`() {
        val skillA = Skill("Skill A", "Description A", "Category A", true, locked = false)
        val skillB = Skill("Skill B", "Description B", "Category B", true, locked = false)
        val deferredResponseA = CompletableDeferred<Response<LockSkillResponse>>()

        coEvery { mockApi.getSkills() } returns Response.success(listOf(skillA, skillB))
        coEvery {
            mockApi.lockSkill(
                LockSkillRequest(
                    name = "Skill A",
                    locked = true,
                    profile = "default",
                ),
            )
        } coAnswers { deferredResponseA.await() }

        val vm = createViewModel()
        vm.loadSkills()
        settle()

        // Dispatch first lock mutation on Skill A
        vm.lockSkill("Skill A", true)
        assertEquals(true, vm.uiState.value.isLocking)
        assertEquals("Skill A", vm.uiState.value.lockingSkillName)

        // Attempt concurrent lock mutation on Skill B while A is in flight
        vm.lockSkill("Skill B", true)
        // Guard must prevent Skill B from overwriting state or dispatching API call
        assertEquals(true, vm.uiState.value.isLocking)
        assertEquals("Skill A", vm.uiState.value.lockingSkillName)
        coVerify(exactly = 0) {
            mockApi.lockSkill(match { it.name == "Skill B" })
        }

        // Complete Skill A request
        deferredResponseA.complete(
            Response.success(LockSkillResponse(ok = true, name = "Skill A", locked = true)),
        )
        settle()

        assertEquals(false, vm.uiState.value.isLocking)
        assertNull(vm.uiState.value.lockingSkillName)
        assertEquals(
            true,
            vm.uiState.value.skills
                .first { it.name == "Skill A" }
                .locked,
        )
        assertEquals(
            false,
            vm.uiState.value.skills
                .first { it.name == "Skill B" }
                .locked,
        )
    }

    @Test
    fun `clearScopeOwnedState cancels in-flight lockJob and resets busy state so scope change allows new operation`() {
        val skill = Skill("Skill 1", "Description 1", "Category 1", true, locked = false)
        val deferredResponse = CompletableDeferred<Response<LockSkillResponse>>()
        coEvery { mockApi.getSkills() } returns Response.success(listOf(skill))
        coEvery {
            mockApi.lockSkill(
                LockSkillRequest(
                    name = "Skill 1",
                    locked = true,
                    profile = "default",
                ),
            )
        } coAnswers { deferredResponse.await() }

        val vm = createViewModel()
        vm.loadSkills()
        settle()

        vm.lockSkill("Skill 1", true)
        assertEquals(true, vm.uiState.value.isLocking)
        assertEquals("Skill 1", vm.uiState.value.lockingSkillName)

        // Scope changes (e.g. user switches connection or logs out)
        vm.clearScopeOwnedState()
        assertEquals(false, vm.uiState.value.isLocking)
        assertNull(vm.uiState.value.lockingSkillName)

        // Stale network response resolves after clearScopeOwnedState
        deferredResponse.complete(
            Response.success(LockSkillResponse(ok = true, name = "Skill 1", locked = true)),
        )
        settle()

        // Verify cancelled job never resurrects busy state or leaks data
        assertEquals(false, vm.uiState.value.isLocking)
        assertNull(vm.uiState.value.lockingSkillName)
    }
}
