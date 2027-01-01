package com.m57.hermescontrol.ui.model

import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ActiveProfileResponse
import com.m57.hermescontrol.data.model.AuxiliaryModelsResponse
import com.m57.hermescontrol.data.model.AuxiliaryTaskAssignment
import com.m57.hermescontrol.data.model.ConfigUpdateRequest
import com.m57.hermescontrol.data.model.FallbackProviderEntry
import com.m57.hermescontrol.data.model.FallbackProvidersConfig
import com.m57.hermescontrol.data.model.MainModelAssignment
import com.m57.hermescontrol.data.model.MoaConfigResponse
import com.m57.hermescontrol.data.model.MoaModelSlot
import com.m57.hermescontrol.data.model.ModelAssignmentRequest
import com.m57.hermescontrol.data.model.ModelAssignmentResponse
import com.m57.hermescontrol.data.model.ModelCapabilities
import com.m57.hermescontrol.data.model.ModelInfoResponse
import com.m57.hermescontrol.data.model.ModelOptionsResponse
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.model.ReasoningEffortUpdate
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.ws.ModelCatalogStore
import com.m57.hermescontrol.data.ws.ModelOptionsRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class ModelViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    private var storedPinnedModels: MutableList<PinnedModel> = mutableListOf()
    private var storedShowUnconfiguredProviders: Boolean = false

    private fun createViewModel(): ModelViewModel {
        val vm = ModelViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        return vm
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        mockkObject(AuthManager)

        storedPinnedModels = mutableListOf()

        every { AuthManager.getPinnedModels() } answers { storedPinnedModels.toList() }
        every { AuthManager.savePinnedModels(any()) } answers {
            storedPinnedModels = firstArg<List<PinnedModel>>().toMutableList()
        }

        storedShowUnconfiguredProviders = false

        every { AuthManager.getShowUnconfiguredProviders() } answers { storedShowUnconfiguredProviders }
        every { AuthManager.saveShowUnconfiguredProviders(any()) } answers {
            storedShowUnconfiguredProviders = firstArg<Boolean>()
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `pinModel prevents duplicate pins`() {
        val viewModel = createViewModel()
        viewModel.pinModel("openai", "gpt-4")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.pinnedModels.size)

        viewModel.pinModel("openai", "gpt-4")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.pinnedModels.size)
    }

    @Test
    fun `catalog scope reset clears providers from previous scope`() =
        runTest(testDispatcher) {
            var currentScope =
                DataScope(
                    connectionProfileId = "conn-1",
                    baseUrl = "http://localhost:9119",
                    activeProfileId = "default",
                    inMemoryAuthGeneration = 1L,
                )

            val response =
                ModelOptionsResponse(
                    providers =
                        listOf(
                            ModelProvider(
                                slug = "openai",
                                name = "OpenAI",
                                models = listOf("gpt-4o"),
                                capabilities = emptyMap(),
                            ),
                        ),
                )

            val store =
                ModelCatalogStore(
                    repository =
                        ModelOptionsRepository(
                            connected = { false },
                            rest = { _, _, _ -> NetworkResult.Success(response) },
                        ),
                    getCurrentScope = { currentScope },
                    scope = this,
                )

            val viewModel = ModelViewModel(catalogStore = store)

            store.ensureLoaded()
            advanceUntilIdle()
            assertEquals(response.providers, viewModel.uiState.value.providers)

            currentScope = currentScope.copy(activeProfileId = "work")
            store.onScopeChanged(currentScope)
            advanceUntilIdle()

            assertTrue(
                viewModel.uiState.value.providers
                    .isEmpty(),
            )
        }

    @Test
    fun `model info enriches active model and is cleared on profile switch`() =
        runTest(testDispatcher) {
            var currentScope =
                DataScope(
                    connectionProfileId = "conn-1",
                    baseUrl = "http://localhost:9119",
                    activeProfileId = "default",
                    inMemoryAuthGeneration = 1L,
                )
            val response =
                ModelOptionsResponse(
                    providers =
                        listOf(
                            ModelProvider(
                                slug = "openai",
                                name = "OpenAI",
                                models = listOf("gpt-5"),
                                capabilities = mapOf("gpt-5" to ModelCapabilities(reasoning = true)),
                            ),
                        ),
                )
            val store =
                ModelCatalogStore(
                    repository =
                        ModelOptionsRepository(
                            connected = { false },
                            rest = { _, _, _ -> NetworkResult.Success(response) },
                        ),
                    getCurrentScope = { currentScope },
                    scope = this,
                )
            val requestedProfiles = mutableListOf<String?>()
            val viewModel =
                ModelViewModel(
                    catalogStore = store,
                    getCurrentScope = { currentScope },
                    ioDispatcher = testDispatcher,
                    getModelInfoCall = { profile ->
                        requestedProfiles += profile
                        NetworkResult.Success(
                            ModelInfoResponse(
                                provider = "openai",
                                model = "gpt-5",
                                capabilities = ModelCapabilities(supports_vision = true),
                            ),
                        )
                    },
                )

            store.ensureLoaded()
            viewModel.loadModelCapabilities()
            advanceUntilIdle()

            assertEquals(listOf("default"), requestedProfiles)
            assertEquals(
                true,
                viewModel.uiState.value.providers
                    .single()
                    .capabilities
                    ?.get("gpt-5")
                    ?.supports_vision,
            )

            currentScope = currentScope.copy(activeProfileId = "work")
            store.onScopeChanged(currentScope)
            store.ensureLoaded()
            advanceUntilIdle()

            assertNull(
                viewModel.uiState.value.providers
                    .single()
                    .capabilities
                    ?.get("gpt-5")
                    ?.supports_vision,
            )
        }

    @Test
    fun `pinModel shows toast when max cap reached`() {
        val viewModel = createViewModel()

        // Pin 15 models to reach cap
        for (i in 1..15) {
            viewModel.pinModel("provider-$i", "model-$i")
        }
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(15, viewModel.uiState.value.pinnedModels.size)

        // Try pinning one more
        viewModel.pinModel("overflow", "too-many")
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(15, state.pinnedModels.size)
        assertNull(state.pinnedModels.find { it.providerSlug == "overflow" })

        // Toast should be set
        assertEquals(R.string.model_pin_limit, state.toastRes)
        assertEquals(listOf<Any>(15), state.toastArgs)
    }

    @Test
    fun `loadAll propagates refresh flag to REST model options`() =
        runTest {
            val mockApiService = mockk<HermesApiService>()
            mockkObject(ApiClient)
            every { ApiClient.hermesApi } returns mockApiService

            val provider = ModelProvider("ollama", "Ollama", false, true, listOf("llama3"), 1, null, true, null, null)
            val profile = ProfileInfo("default", null, true, "llama3", "ollama", null, null, null, null)

            val capturedRefresh = mutableListOf<Boolean>()
            val capturedPickerUsage = mutableListOf<Boolean>()
            coEvery { mockApiService.getModelOptions(any(), any(), any()) } answers {
                capturedRefresh += firstArg<Boolean>()
                capturedPickerUsage += thirdArg<Boolean>()
                Response.success(ModelOptionsResponse(listOf(provider)))
            }
            coEvery { mockApiService.getModelInfo(any()) } returns Response.success(ModelInfoResponse())
            val catalogStore =
                ModelCatalogStore(
                    repository = ModelOptionsRepository(connected = { false }),
                    getCurrentScope = { null },
                    scope = this,
                )

            coEvery { mockApiService.getActiveProfile() } returns
                Response.success(ActiveProfileResponse("default", null))
            coEvery { mockApiService.getProfiles() } returns Response.success(ProfilesResponse(listOf(profile)))
            coEvery { mockApiService.getAuxiliaryModels() } returns
                Response.success(
                    AuxiliaryModelsResponse(
                        tasks = emptyList(),
                        main = MainModelAssignment("openai", "gpt-4"),
                    ),
                )
            coEvery { mockApiService.getMoaModels() } returns
                Response.success<MoaConfigResponse>(
                    MoaConfigResponse(
                        presets = emptyMap(),
                        default_preset = "",
                        reference_models = emptyList(),
                        aggregator = MoaModelSlot("openai", "gpt-4"),
                        max_tokens = 4096,
                    ),
                )
            coEvery { mockApiService.getConfig() } returns Response.success(emptyMap())

            val viewModel =
                ModelViewModel(
                    catalogStore = catalogStore,
                    getCurrentScope = { null },
                    ioDispatcher = testDispatcher,
                )
            try {
                // Default loadAll() must call ensureLoaded with refresh = false
                viewModel.loadAll()
                advanceUntilIdle()

                // Pull-to-refresh path must call ensureLoaded with refresh = true
                viewModel.loadAll(refresh = true)
                advanceUntilIdle()

                // Picker-usage reads (third arg) ride along after each load; the catalog
                // reads are the ones that must propagate the refresh flag.
                assertEquals(
                    listOf(false, true),
                    capturedRefresh.zip(capturedPickerUsage).filterNot { it.second }.map { it.first },
                )
            } finally {
                viewModel.viewModelScope.coroutineContext.job.children
                    .toList()
                    .forEach { it.cancelAndJoin() }
            }
        }

    @Test
    fun `setShowUnconfiguredProviders persists and reloads catalog with flag`() =
        runTest(testDispatcher) {
            var currentScope =
                DataScope(
                    connectionProfileId = "conn-1",
                    baseUrl = "http://localhost:9119",
                    activeProfileId = "default",
                    inMemoryAuthGeneration = 1L,
                )

            val includeFlags = mutableListOf<Boolean>()
            val response =
                ModelOptionsResponse(
                    providers = emptyList(),
                )

            val store =
                ModelCatalogStore(
                    repository =
                        ModelOptionsRepository(
                            connected = { false },
                            rest = { _, includeUnconfigured, _ ->
                                includeFlags += includeUnconfigured
                                NetworkResult.Success(response)
                            },
                        ),
                    getCurrentScope = { currentScope },
                    scope = this,
                )

            val viewModel = ModelViewModel(catalogStore = store)

            assertFalse(viewModel.uiState.value.showUnconfiguredProviders)

            viewModel.setShowUnconfiguredProviders(true)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.showUnconfiguredProviders)
            assertTrue(storedShowUnconfiguredProviders)
            assertEquals(listOf(true), includeFlags)
        }

    @Test
    fun `issue 2145 summarizeAuxTasks and resolveAuxTaskInfo handle 11 overrides and dynamic plugin tasks`() {
        val elevenOverrides =
            listOf(
                "vision",
                "compression",
                "approval",
                "mcp",
                "title_generation",
                "review",
                "voice_chat",
                "triage_specifier",
                "kanban_decomposer",
                "profile_describer",
                "curator",
            ).map { key ->
                AuxiliaryTaskAssignment(
                    task = key,
                    provider = "openrouter",
                    model = "google/gemini-2.5-flash",
                    reasoning_effort = "low",
                )
            }

        val summary = summarizeAuxTasks(elevenOverrides)
        assertEquals(11, summary.totalCount)
        assertEquals(11, summary.overrideCount)
        assertEquals(0, summary.autoCount)

        val pluginTask =
            AuxiliaryTaskAssignment(
                task = "digest_plugin",
                provider = "auto",
                model = "",
                label = "Digest Builder",
                hint = "Daily thread summary",
                inherit_from = "compression",
            )
        val combinedSummary = summarizeAuxTasks(elevenOverrides + pluginTask)
        assertEquals(12, combinedSummary.totalCount)
        assertEquals(11, combinedSummary.overrideCount)
        assertEquals(1, combinedSummary.autoCount)

        val pluginInfo = resolveAuxTaskInfo(pluginTask)
        assertEquals("Digest Builder", pluginInfo.label)
        assertEquals("Daily thread summary", pluginInfo.hint)

        val unknownTask = AuxiliaryTaskAssignment(task = "future_router_slot", provider = "auto")
        val unknownInfo = resolveAuxTaskInfo(unknownTask)
        assertEquals("Future Router Slot", unknownInfo.label)
        assertEquals("", unknownInfo.hint)
    }

    @Test
    fun `issue 2145 computeReasoningEffortUpdate distinguishes unchanged inherit and level`() {
        assertEquals(ReasoningEffortUpdate.Unchanged, computeReasoningEffortUpdate(null, ""))
        assertEquals(ReasoningEffortUpdate.Unchanged, computeReasoningEffortUpdate("medium", "MEDIUM"))
        assertEquals(ReasoningEffortUpdate.Inherit, computeReasoningEffortUpdate("medium", ""))
        assertEquals(ReasoningEffortUpdate.Level("none"), computeReasoningEffortUpdate("medium", "none"))
        assertEquals(ReasoningEffortUpdate.Level("high"), computeReasoningEffortUpdate(null, "high"))
    }

    @Test
    fun `issue 2145 setAuxTask preserves reasoning effort across expensive confirmation and dismiss resets busy`() =
        runTest(testDispatcher) {
            val mockApiService = mockk<HermesApiService>()
            mockkObject(ApiClient)
            every { ApiClient.hermesApi } returns mockApiService

            val captured = mutableListOf<ModelAssignmentRequest>()
            coEvery { mockApiService.setModelAssignment(any()) } answers {
                val req = firstArg<ModelAssignmentRequest>()
                captured += req
                if (!req.confirm_expensive_model) {
                    Response.success(
                        ModelAssignmentResponse(
                            ok = false,
                            confirm_required = true,
                            confirm_message = "Expensive model",
                        ),
                    )
                } else {
                    Response.success(ModelAssignmentResponse(ok = true, scope = "auxiliary"))
                }
            }
            coEvery { mockApiService.getActiveProfile() } returns
                Response.success(ActiveProfileResponse("default", null))
            coEvery { mockApiService.getProfiles() } returns Response.success(ProfilesResponse(emptyList()))
            coEvery { mockApiService.getAuxiliaryModels() } returns
                Response.success(
                    AuxiliaryModelsResponse(
                        tasks =
                            listOf(
                                AuxiliaryTaskAssignment(
                                    task = "compression",
                                    provider = "anthropic",
                                    model = "claude-opus-4",
                                    reasoning_effort = "high",
                                ),
                            ),
                        main = MainModelAssignment("openai", "gpt-5"),
                    ),
                )

            val store =
                ModelCatalogStore(
                    repository =
                        ModelOptionsRepository(
                            connected = { false },
                            rest = { _, _, _ -> NetworkResult.Success(ModelOptionsResponse(emptyList())) },
                        ),
                    getCurrentScope = { null },
                    scope = this,
                )
            val viewModel =
                ModelViewModel(
                    catalogStore = store,
                    getCurrentScope = { null },
                    ioDispatcher = testDispatcher,
                    getModelInfoCall = { NetworkResult.Success(ModelInfoResponse()) },
                )

            // First attempt: dismiss confirmation must clear busy state without retrying.
            viewModel.setAuxTask(
                task = "compression",
                provider = "anthropic",
                model = "claude-opus-4",
                reasoningEffort = ReasoningEffortUpdate.Inherit,
            )
            advanceUntilIdle()
            assertEquals("Expensive model", viewModel.uiState.value.modelPickerConfirmMessage)

            viewModel.dismissModelPickerConfirm()
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.modelPickerConfirmMessage)
            assertFalse(viewModel.uiState.value.modelPickerBusy)
            assertEquals(1, captured.size)
            assertEquals(ReasoningEffortUpdate.Inherit, captured[0].reasoning_effort)

            // Second attempt: confirm retries with confirm_expensive_model = true and same effort update.
            viewModel.setAuxTask(
                task = "compression",
                provider = "anthropic",
                model = "claude-opus-4",
                reasoningEffort = ReasoningEffortUpdate.Level("high"),
            )
            advanceUntilIdle()
            viewModel.confirmModelPickerExpensive()
            advanceUntilIdle()

            assertEquals(3, captured.size)
            assertTrue(captured[2].confirm_expensive_model)
            assertEquals(ReasoningEffortUpdate.Level("high"), captured[2].reasoning_effort)
            assertNull(viewModel.uiState.value.editingAuxTaskKey)
            assertEquals(1, viewModel.uiState.value.auxTasks.size)
            assertEquals(
                "high",
                viewModel.uiState.value.auxTasks
                    .single()
                    .reasoning_effort,
            )
        }

    @Test
    fun `loadAll loads fallback config and saveFallbackConfig persists or keeps dialog open on error`() =
        runTest(testDispatcher) {
            val mockApiService = mockk<HermesApiService>()
            mockkObject(ApiClient)
            every { ApiClient.hermesApi } returns mockApiService

            val capturedUpdates = mutableListOf<ConfigUpdateRequest>()
            var failNextUpdate = false

            coEvery { mockApiService.getModelOptions(any(), any(), any()) } returns
                Response.success(ModelOptionsResponse(emptyList()))
            coEvery { mockApiService.getModelInfo(any()) } returns Response.success(ModelInfoResponse())
            coEvery { mockApiService.getActiveProfile() } returns
                Response.success(ActiveProfileResponse("default", null))
            coEvery { mockApiService.getProfiles() } returns Response.success(ProfilesResponse(emptyList()))
            coEvery { mockApiService.getAuxiliaryModels() } returns
                Response.success(
                    AuxiliaryModelsResponse(
                        tasks = emptyList(),
                        main = MainModelAssignment("openai", "gpt-5"),
                    ),
                )
            coEvery { mockApiService.getMoaModels() } returns Response.success(MoaConfigResponse())
            coEvery { mockApiService.getConfig() } returns
                Response.success(
                    mapOf(
                        "fallback_providers" to
                            JsonArray(
                                listOf(
                                    buildJsonObject {
                                        put("provider", JsonPrimitive("openrouter"))
                                        put("model", JsonPrimitive("anthropic/claude-sonnet-4"))
                                        put("key_env", JsonPrimitive("ALT_OR_KEY"))
                                    },
                                ),
                            ),
                        "fallback" to
                            buildJsonObject {
                                put("min_switch_reset_seconds", JsonPrimitive(60))
                            },
                    ),
                )
            coEvery { mockApiService.updateConfig(any()) } answers {
                val req = firstArg<ConfigUpdateRequest>()
                capturedUpdates += req
                if (failNextUpdate) {
                    Response.error(500, "boom".toResponseBody("text/plain".toMediaType()))
                } else {
                    Response.success(Unit)
                }
            }

            var currentScope =
                DataScope(
                    connectionProfileId = "conn-1",
                    baseUrl = "http://localhost:9119",
                    activeProfileId = "default",
                    inMemoryAuthGeneration = 1L,
                )
            val catalogStore =
                ModelCatalogStore(
                    repository = ModelOptionsRepository(connected = { false }),
                    getCurrentScope = { currentScope },
                    scope = this,
                )
            val viewModel =
                ModelViewModel(
                    catalogStore = catalogStore,
                    getCurrentScope = { currentScope },
                    ioDispatcher = testDispatcher,
                )

            try {
                viewModel.loadAll()
                advanceUntilIdle()

                assertTrue(viewModel.uiState.value.fallbackConfigLoaded)
                assertEquals(1, viewModel.uiState.value.fallbackConfig.entries.size)
                assertEquals(60.0, viewModel.uiState.value.fallbackConfig.minSwitchResetSeconds, 0.0)

                viewModel.openFallbackDialog()
                assertTrue(viewModel.uiState.value.showFallbackDialog)

                // Failure keeps dialog open so edits are not discarded
                failNextUpdate = true
                val edited =
                    FallbackProvidersConfig(
                        entries =
                            listOf(
                                FallbackProviderEntry("deepseek", "deepseek-chat"),
                                viewModel.uiState.value.fallbackConfig.entries
                                    .first(),
                            ),
                        minSwitchResetSeconds = 120.0,
                    )
                viewModel.saveFallbackConfig(edited)
                advanceUntilIdle()

                assertTrue(viewModel.uiState.value.showFallbackDialog)
                assertFalse(viewModel.uiState.value.modelPickerBusy)
                assertEquals(
                    R.string.model_fallback_save_failed,
                    viewModel.uiState.value.toastRes,
                )

                // Success updates state, preserves extra fields, and closes dialog
                failNextUpdate = false
                viewModel.saveFallbackConfig(edited)
                advanceUntilIdle()

                assertFalse(viewModel.uiState.value.showFallbackDialog)
                assertEquals(2, viewModel.uiState.value.fallbackConfig.entries.size)
                assertEquals(
                    "deepseek",
                    viewModel.uiState.value.fallbackConfig.entries[0]
                        .provider,
                )
                val sentEntries =
                    capturedUpdates
                        .last()
                        .config
                        .getValue("fallback_providers")
                        .jsonArray
                assertEquals("ALT_OR_KEY", sentEntries[1].jsonObject["key_env"]?.jsonPrimitive?.content)
                assertEquals(
                    "120",
                    capturedUpdates
                        .last()
                        .config
                        .getValue("fallback")
                        .jsonObject["min_switch_reset_seconds"]
                        ?.jsonPrimitive
                        ?.content,
                )

                // Switching DataScope resets loaded fallback state so stale entries cannot leak
                currentScope = currentScope.copy(activeProfileId = "work")
                catalogStore.onScopeChanged(currentScope)
                advanceUntilIdle()

                assertFalse(viewModel.uiState.value.fallbackConfigLoaded)
                assertTrue(
                    viewModel.uiState.value.fallbackConfig.entries
                        .isEmpty(),
                )
            } finally {
                viewModel.viewModelScope.coroutineContext.job.children
                    .toList()
                    .forEach { it.cancelAndJoin() }
            }
        }
}
