package com.m57.hermescontrol.ui.profiles

import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.ActiveProfileResponse
import com.m57.hermescontrol.data.model.AgentCatalogEntry
import com.m57.hermescontrol.data.model.CatalogModelKey
import com.m57.hermescontrol.data.model.CatalogProfilesResponse
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.ProfileCatalogInstallRequest
import com.m57.hermescontrol.data.model.ProfileCatalogInstallResponse
import com.m57.hermescontrol.data.model.ProfileCatalogSetupRequest
import com.m57.hermescontrol.data.model.ProfileCatalogUpdateRequest
import com.m57.hermescontrol.data.model.ProfileDescribeAutoResponse
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.model.StatusResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.HermesWsClient
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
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

    @Test
    fun `loadCatalog marks unsupported on HTTP 404 without raw error`() {
        coEvery { mockApi.getProfileCatalog(any()) } returns errorResponse(404)

        val vm = createViewModel()
        vm.catalog.setTab(ProfilesTab.MARKETPLACE)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.uiState.value.catalogUnsupported)
        assertNull(vm.uiState.value.catalogErrorMessage)
        assertFalse(vm.uiState.value.isCatalogLoading)
    }

    @Test
    fun `installCatalogAgent rejects default profile name before calling backend`() {
        coEvery { mockApi.installCatalogProfile(any()) } throws IllegalStateException("should not be called")

        val vm = createViewModel()
        vm.catalog.installAgent(
            entry = AgentCatalogEntry(name = "research-brief", title = "Research Brief"),
            profileName = "default",
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(
            vm.uiState.value.toastMessage!!
                .contains("default", ignoreCase = true),
        )
    }

    @Test
    fun `installCatalogAgent forwards review guards and optional key flag then reloads`() {
        val captured = slot<ProfileCatalogInstallRequest>()
        val sha40 = "a".repeat(40)
        coEvery { mockApi.installCatalogProfile(capture(captured)) } returns
            Response.success(ProfileCatalogInstallResponse(name = "my-research", warnings = listOf("MCP off")))
        coEvery { mockApi.getProfileCatalog(any()) } returns
            Response.success(CatalogProfilesResponse(modelKey = CatalogModelKey("OPENROUTER_API_KEY")))

        var installedCallback: String? = null
        val vm = createViewModel()
        vm.catalog.installAgent(
            entry =
                AgentCatalogEntry(
                    name = "research-brief",
                    title = "Research Brief",
                    version = "1.2.0",
                    sha = sha40,
                ),
            profileName = "my-research",
            displayName = "Research Brief",
            copyModelKey = false,
            onSuccess = { installedCallback = it },
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("my-research", installedCallback)
        assertEquals("research-brief", captured.captured.id)
        assertEquals("1.2.0", captured.captured.expectedVersion)
        assertEquals(sha40, captured.captured.expectedSha)
        assertNull(captured.captured.useModelKey)
        assertTrue(
            vm.uiState.value.toastMessage!!
                .contains("1 warning(s)"),
        )
    }

    @Test
    fun `catalog wire JSON preserves camelCase fields under SnakeCase strategy and omits strict optional keys`() {
        val payload =
            """
            {
              "installed": [],
              "entries": [{
                "name": "daily-brief",
                "title": "Daily Brief",
                "description": "Summarizes news.",
                "notMyJob": "Does not send emails.",
                "tier": "official",
                "shaShort": "1234567",
                "manifestVersion": 2,
                "requiresHermes": "1.2.0",
                "mcpServers": [{"name": "rss", "url": "https://rss.example"}],
                "envRequires": [{"name": "NEWS_API_KEY", "required": true}]
              }]
            }
            """.trimIndent()
        val decoded = OkHttpProvider.json.decodeFromString<CatalogProfilesResponse>(payload)
        val entry = decoded.entries.single()
        assertEquals("Does not send emails.", entry.notMyJob)
        assertEquals("1234567", entry.shaShort)
        assertTrue(entry.needsNewerHermes)
        assertEquals("1.2.0", entry.requiresHermes)
        assertEquals("rss", entry.mcpServers.single().name)
        assertEquals("NEWS_API_KEY", entry.envRequires.single().name)

        // Backend uses ConfigDict(extra="forbid") and rejects capabilities/installed_ref outside approve.
        val prepareJson =
            OkHttpProvider.json
                .parseToJsonElement(
                    OkHttpProvider.json.encodeToString(
                        ProfileCatalogSetupRequest(
                            id = "daily-brief",
                            name = "my-brief",
                            plugin = "news",
                            ref = "b".repeat(40),
                            phase = "prepare",
                        ),
                    ),
                ).jsonObject
        assertFalse("capabilities" in prepareJson)
        assertFalse("installed_ref" in prepareJson)
        assertFalse("outcome" in prepareJson)

        val updateJson =
            OkHttpProvider.json
                .parseToJsonElement(
                    OkHttpProvider.json.encodeToString(
                        ProfileCatalogUpdateRequest(
                            id = "daily-brief",
                            name = "my-brief",
                            expectedToken = "tok-1",
                        ),
                    ),
                ).jsonObject
        assertFalse("keep_running" in updateJson)
        assertFalse("accept_source" in updateJson)
    }

    @Test
    fun `clearScopeOwnedState discards stale in-flight catalog load`() {
        val gate = CompletableDeferred<Response<CatalogProfilesResponse>>()
        coEvery { mockApi.getProfileCatalog(any()) } coAnswers { gate.await() }

        val vm = createViewModel()
        vm.catalog.loadCatalog()
        testDispatcher.scheduler.runCurrent()
        assertTrue(vm.uiState.value.isCatalogLoading)

        vm.clearScopeOwnedState()
        gate.complete(
            Response.success(
                CatalogProfilesResponse(
                    entries = listOf(AgentCatalogEntry(name = "stale-agent", title = "Stale")),
                ),
            ),
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(
            vm.uiState.value.catalogEntries
                .isEmpty(),
        )
        assertFalse(vm.uiState.value.catalogLoaded)
    }
}
