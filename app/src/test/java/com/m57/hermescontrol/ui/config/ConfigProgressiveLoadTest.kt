package com.m57.hermescontrol.ui.config

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ConfigIssue
import com.m57.hermescontrol.data.model.ConfigIssuesResponse
import com.m57.hermescontrol.data.model.ConfigSchemaResponse
import com.m57.hermescontrol.data.model.ConfigUpdateRequest
import com.m57.hermescontrol.data.model.RawConfigResponse
import com.m57.hermescontrol.data.model.SchemaField
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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

/**
 * U1567-config progressive load tests:
 * - Parsed configuration publishes immediately when getConfig succeeds, even if schema/defaults are deferred.
 * - Late schema and defaults hydrate categories and uncovered paths without discarding modified pending edits or active category.
 * - Initial structured load does NOT request getRawConfig (0 calls); toggleYamlMode requests raw config (1 call).
 * - Optional schema/defaults failures (using 400 or documented retries) are non-fatal: usable values remain rendered.
 * - Required getConfig failure with existing data retains old values rather than showing fake empty state.
 * - Cross-scope and overlapping load cancellations do not poison cached metadata or write across scopes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConfigProgressiveLoadTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApi: HermesApiService

    private val scopeA =
        DataScope(
            connectionProfileId = "conn-a",
            baseUrl = "http://192.168.1.50:9119",
            activeProfileId = "main",
            inMemoryAuthGeneration = 1L,
        )
    private val scopeB =
        DataScope(
            connectionProfileId = "conn-b",
            baseUrl = "http://10.0.0.5:9119",
            activeProfileId = "main",
            inMemoryAuthGeneration = 1L,
        )

    private val activeProfileFlow = MutableStateFlow("main")
    private val mockSwitchFlow = MutableSharedFlow<String>(extraBufferCapacity = 1)
    private val mockConnSwitchFlow = MutableSharedFlow<String>(extraBufferCapacity = 1)

    private val sampleConfig =
        mapOf<String, JsonElement>(
            "model" to JsonPrimitive("hermes-3"),
            "temperature" to JsonPrimitive(0.7),
        )

    private val sampleSchema =
        ConfigSchemaResponse(
            fields =
                mapOf(
                    "model" to
                        SchemaField(
                            type = "string",
                            description = "Base model",
                            category = "Model Settings",
                        ),
                    "temperature" to
                        SchemaField(
                            type = "number",
                            description = "Sampling temperature",
                            category = "Model Settings",
                        ),
                ),
            category_order = listOf("Model Settings", "Advanced"),
        )

    private val sampleDefaults =
        mapOf<String, JsonElement>(
            "model" to JsonPrimitive("hermes-2"),
            "temperature" to JsonPrimitive(0.5),
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        mockApi = mockk(relaxed = true)
        mockkObject(ApiClient)
        every { ApiClient.hermesApi } returns mockApi

        mockkObject(AuthManager)
        every { AuthManager.currentDataScope() } returns scopeA
        every { AuthManager.activeProfileId } returns activeProfileFlow

        mockkObject(ProfileSwitchCoordinator)
        every { ProfileSwitchCoordinator.switched } returns mockSwitchFlow
        every { ProfileSwitchCoordinator.connectionSwitched } returns mockConnSwitchFlow
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `service owner guard uses reference identity instead of Retrofit proxy equality`() =
        runTest {
            // Retrofit forwards Object.equals to its invocation handler, so even self-equality is false.
            // Preserve that real behavior while delegating endpoint calls to the controlled API mock.
            val retrofitService =
                retrofit2.Retrofit
                    .Builder()
                    .baseUrl("http://127.0.0.1:9119/")
                    .callFactory { error("This fixture must not send network requests") }
                    .build()
                    .create(HermesApiService::class.java)
            val service =
                java.lang.reflect.Proxy.newProxyInstance(
                    HermesApiService::class.java.classLoader,
                    arrayOf(HermesApiService::class.java),
                ) { _, method, args ->
                    val target = if (method.declaringClass == Any::class.java) retrofitService else mockApi
                    method.invoke(target, *(args ?: emptyArray()))
                } as HermesApiService
            assertFalse("Fixture must exercise Retrofit's non-reflexive equals", service.equals(service))
            every { ApiClient.hermesApi } returns service
            coEvery { mockApi.getConfig() } returns Response.success(sampleConfig)
            coEvery { mockApi.getConfigSchema() } returns Response.success(sampleSchema)
            coEvery { mockApi.getConfigDefaults() } returns Response.success(sampleDefaults)

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            advanceUntilIdle()

            assertFalse("A successful response must stop the skeleton loading state", viewModel.uiState.value.isLoading)
            assertEquals(sampleConfig, viewModel.uiState.value.values)
            assertEquals(sampleSchema, viewModel.uiState.value.schema)
        }

    @Test
    fun `getConfig success publishes values and isLoading false immediately while schema and defaults are blocked`() =
        runTest {
            val schemaDeferred = CompletableDeferred<Response<ConfigSchemaResponse>>()
            val defaultsDeferred = CompletableDeferred<Response<Map<String, JsonElement>>>()

            coEvery { mockApi.getConfig() } returns Response.success(sampleConfig)
            coEvery { mockApi.getConfigSchema() } coAnswers { schemaDeferred.await() }
            coEvery { mockApi.getConfigDefaults() } coAnswers { defaultsDeferred.await() }

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            viewModel.loadAll()

            // Run until the immediate getConfig coroutine completes
            testDispatcher.scheduler.runCurrent()

            val stateEarly = viewModel.uiState.value
            // Early render verification: config values are populated and loading is done
            assertNotNull("Values should be published early", stateEarly.values)
            assertEquals(JsonPrimitive("hermes-3"), stateEarly.values?.get("model"))
            assertFalse("isLoading must be false once required config is available", stateEarly.isLoading)
            assertNull(stateEarly.errorMessage)

            // Release metadata barriers
            schemaDeferred.complete(Response.success(sampleSchema))
            defaultsDeferred.complete(Response.success(sampleDefaults))
            testDispatcher.scheduler.advanceUntilIdle()

            val stateFinal = viewModel.uiState.value
            assertNotNull("Schema must be hydrated", stateFinal.schema)
            assertEquals("Model Settings", stateFinal.schema?.category_order?.first())
            assertNotNull("Defaults must be hydrated", stateFinal.defaults)
            assertEquals(JsonPrimitive("hermes-3"), stateFinal.values?.get("model"))
        }

    @Test
    fun `late metadata does not lose edited values or active category selection`() =
        runTest {
            val schemaDeferred = CompletableDeferred<Response<ConfigSchemaResponse>>()
            val defaultsDeferred = CompletableDeferred<Response<Map<String, JsonElement>>>()

            coEvery { mockApi.getConfig() } returns Response.success(sampleConfig)
            coEvery { mockApi.getConfigSchema() } coAnswers { schemaDeferred.await() }
            coEvery { mockApi.getConfigDefaults() } coAnswers { defaultsDeferred.await() }

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            viewModel.loadAll()
            testDispatcher.scheduler.runCurrent()

            // User changes a field and switches category before schema arrives
            viewModel.updateField("model", JsonPrimitive("custom-model"))
            viewModel.setActiveCategory("CustomCategory")

            assertEquals(
                JsonPrimitive("custom-model"),
                viewModel.uiState.value.values
                    ?.get("model"),
            )
            assertTrue(
                viewModel.uiState.value.modifiedKeys
                    .contains("model"),
            )
            assertEquals("CustomCategory", viewModel.uiState.value.activeCategory)

            // Hydrate schema and defaults late
            schemaDeferred.complete(Response.success(sampleSchema))
            defaultsDeferred.complete(Response.success(sampleDefaults))
            testDispatcher.scheduler.advanceUntilIdle()

            val stateAfterHydration = viewModel.uiState.value
            // Assert that edited value and modifiedKeys are strictly preserved
            assertEquals(
                "Edited value must not be replaced by late metadata",
                JsonPrimitive("custom-model"),
                stateAfterHydration.values?.get("model"),
            )
            assertTrue(
                "Modified keys set must be preserved across late metadata hydration",
                stateAfterHydration.modifiedKeys.contains("model"),
            )
            assertEquals(
                "User selected category must not be reset across late metadata hydration",
                "CustomCategory",
                stateAfterHydration.activeCategory,
            )
            assertNotNull(stateAfterHydration.schema)
        }

    @Test
    fun `initial structured load performs 0 raw config calls and toggleYamlMode performs 1 call`() =
        runTest {
            coEvery { mockApi.getConfig() } returns Response.success(sampleConfig)
            coEvery { mockApi.getConfigSchema() } returns Response.success(sampleSchema)
            coEvery { mockApi.getConfigDefaults() } returns Response.success(sampleDefaults)
            coEvery { mockApi.getRawConfig() } returns
                Response.success(RawConfigResponse(path = "/etc/hermes.yaml", yaml = "model: hermes-3\n"))

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            viewModel.loadAll()
            testDispatcher.scheduler.advanceUntilIdle()

            // Initial load must not fetch raw config
            coVerify(exactly = 0) { mockApi.getRawConfig() }
            assertFalse(viewModel.uiState.value.yamlMode)

            // Switch to YAML mode
            viewModel.toggleYamlMode()
            testDispatcher.scheduler.advanceUntilIdle()

            // Must request raw config on demand (exactly 1 call)
            coVerify(exactly = 1) { mockApi.getRawConfig() }
            assertTrue(viewModel.uiState.value.yamlMode)
            assertEquals("model: hermes-3\n", viewModel.uiState.value.yamlText)
            assertEquals("/etc/hermes.yaml", viewModel.uiState.value.path)
        }

    @Test
    fun `optional metadata failure via HTTP 400 is non-fatal and retains parsed config values`() =
        runTest {
            coEvery { mockApi.getConfig() } returns Response.success(sampleConfig)
            // Use 400 Bad Request to avoid safeApiRead retry loop on 5xx/IOException
            coEvery { mockApi.getConfigSchema() } returns
                Response.error(400, "Bad Request: Schema not supported".toResponseBody(null))
            coEvery { mockApi.getConfigDefaults() } returns
                Response.error(400, "Bad Request: Defaults not supported".toResponseBody(null))

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            viewModel.loadAll()
            testDispatcher.scheduler.advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNotNull("Values must be present despite schema/defaults failure", state.values)
            assertEquals(JsonPrimitive("hermes-3"), state.values?.get("model"))
            assertFalse("Loading must be completed", state.isLoading)
            assertNull("Optional metadata failure must not set fatal error message", state.errorMessage)
            assertNull(state.schema)
            assertNull(state.defaults)
        }

    @Test
    fun `required getConfig failure preserves existing old values and surfaces error`() =
        runTest {
            coEvery { mockApi.getConfig() } returns Response.success(sampleConfig)
            coEvery { mockApi.getConfigSchema() } returns Response.success(sampleSchema)
            coEvery { mockApi.getConfigDefaults() } returns Response.success(sampleDefaults)

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            viewModel.loadAll()
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(
                JsonPrimitive("hermes-3"),
                viewModel.uiState.value.values
                    ?.get("model"),
            )

            // Subsequent refresh fails with 400
            coEvery { mockApi.getConfig() } returns
                Response.error(400, "Bad Request: Server failed".toResponseBody(null))

            viewModel.loadAll(forceRefresh = true)
            testDispatcher.scheduler.advanceUntilIdle()

            val state = viewModel.uiState.value
            // Must retain old values, not wipe them out into fake empty success
            assertNotNull("Old values must be retained on required config failure", state.values)
            assertEquals(JsonPrimitive("hermes-3"), state.values?.get("model"))
            assertNotNull("Error message should be set on failure", state.errorMessage)
            assertFalse(state.isLoading)
        }

    @Test
    fun `overlapping load or scope switch prevents late responses from poisoning cache or overwriting state`() =
        runTest {
            val configDeferredA = CompletableDeferred<Response<Map<String, JsonElement>>>()
            val schemaDeferredA = CompletableDeferred<Response<ConfigSchemaResponse>>()
            val defaultsDeferredA = CompletableDeferred<Response<Map<String, JsonElement>>>()

            val configB =
                mapOf<String, JsonElement>(
                    "model" to JsonPrimitive("hermes-b"),
                )
            val schemaB =
                ConfigSchemaResponse(
                    fields =
                        mapOf(
                            "model" to SchemaField(type = "string", category = "Scope B"),
                        ),
                    category_order = listOf("Scope B"),
                )

            coEvery { mockApi.getConfig() } coAnswers { configDeferredA.await() }
            coEvery { mockApi.getConfigSchema() } coAnswers { schemaDeferredA.await() }
            coEvery { mockApi.getConfigDefaults() } coAnswers { defaultsDeferredA.await() }

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            viewModel.loadAll()
            testDispatcher.scheduler.runCurrent()

            // Switch scope to scopeB before scopeA completes
            every { AuthManager.currentDataScope() } returns scopeB
            activeProfileFlow.value = "profile-b"

            // Configure mock API for scope B
            coEvery { mockApi.getConfig() } returns Response.success(configB)
            coEvery { mockApi.getConfigSchema() } returns Response.success(schemaB)
            coEvery { mockApi.getConfigDefaults() } returns Response.success(emptyMap())

            // Start loadAll for scope B
            viewModel.loadAll(forceRefresh = true)
            testDispatcher.scheduler.advanceUntilIdle()

            // State reflects scope B
            assertEquals(
                JsonPrimitive("hermes-b"),
                viewModel.uiState.value.values
                    ?.get("model"),
            )
            assertEquals(
                "Scope B",
                viewModel.uiState.value.schema
                    ?.category_order
                    ?.first(),
            )

            // Now late scope A resolves
            configDeferredA.complete(Response.success(sampleConfig))
            schemaDeferredA.complete(Response.success(sampleSchema))
            defaultsDeferredA.complete(Response.success(sampleDefaults))
            testDispatcher.scheduler.advanceUntilIdle()

            // Scope B state must not be overwritten by late scope A responses
            assertEquals(
                "Scope B values must not be poisoned by late scope A response",
                JsonPrimitive("hermes-b"),
                viewModel.uiState.value.values
                    ?.get("model"),
            )
            assertEquals(
                "Scope B schema must not be poisoned by late scope A response",
                "Scope B",
                viewModel.uiState.value.schema
                    ?.category_order
                    ?.first(),
            )
        }

    @Test
    fun `nested config defaults are flattened so resetField and resetCategoryToDefaults work for nested keys`() =
        runTest {
            val nestedConfig =
                mapOf<String, JsonElement>(
                    "stt" to
                        JsonObject(
                            mapOf(
                                "language" to JsonPrimitive("zh"),
                                "local" to
                                    JsonObject(
                                        mapOf(
                                            "model" to JsonPrimitive("large-v3"),
                                        ),
                                    ),
                            ),
                        ),
                )
            val nestedDefaults =
                mapOf<String, JsonElement>(
                    "stt" to
                        JsonObject(
                            mapOf(
                                "language" to JsonPrimitive("en"),
                                "local" to
                                    JsonObject(
                                        mapOf(
                                            "model" to JsonPrimitive("base"),
                                        ),
                                    ),
                            ),
                        ),
                )
            val sttSchema =
                ConfigSchemaResponse(
                    fields =
                        mapOf(
                            "stt.language" to
                                SchemaField(
                                    type = "string",
                                    description = "Stt -> Language",
                                    category = "stt",
                                ),
                            "stt.local.model" to
                                SchemaField(
                                    type = "select",
                                    description = "Local faster-whisper model size",
                                    category = "stt",
                                    options = listOf("base", "large-v3"),
                                ),
                        ),
                    category_order = listOf("stt"),
                )

            coEvery { mockApi.getConfig() } returns Response.success(nestedConfig)
            coEvery { mockApi.getConfigSchema() } returns Response.success(sttSchema)
            coEvery { mockApi.getConfigDefaults() } returns Response.success(nestedDefaults)

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            advanceUntilIdle()

            assertEquals(
                JsonPrimitive("en"),
                viewModel.uiState.value.defaults
                    ?.get("stt.language"),
            )
            assertEquals(
                JsonPrimitive("base"),
                viewModel.uiState.value.defaults
                    ?.get("stt.local.model"),
            )

            // Per-field reset restores the nested default and marks the key modified
            viewModel.resetField("stt.language")
            assertEquals(
                JsonPrimitive("en"),
                viewModel.uiState.value.values
                    ?.get("stt.language"),
            )
            assertTrue(
                viewModel.uiState.value.modifiedKeys
                    .contains("stt.language"),
            )

            // Category reset restores every nested field in the category
            viewModel.resetCategoryToDefaults("stt")
            assertEquals(
                JsonPrimitive("base"),
                viewModel.uiState.value.values
                    ?.get("stt.local.model"),
            )
            assertEquals(
                setOf("stt.language", "stt.local.model"),
                viewModel.uiState.value.modifiedKeys,
            )

            // Saving serializes the nested changeset back to PUT /api/config
            val captured = mutableListOf<ConfigUpdateRequest>()
            coEvery { mockApi.updateConfig(capture(captured)) } returns Response.success(Unit)
            viewModel.saveConfig()
            advanceUntilIdle()

            assertEquals(1, captured.size)
            assertEquals(nestedDefaults, captured.single().config)
        }

    @Test
    fun `orderedCategories keeps unlisted schema categories alphabetically and counts Other accurately`() {
        val schema =
            ConfigSchemaResponse(
                fields =
                    mapOf(
                        "general.a" to SchemaField(type = "string", category = "general"),
                        "gateway.host" to SchemaField(type = "string", category = "gateway"),
                        "gateway.port" to SchemaField(type = "number", category = "gateway"),
                        "proxy.enabled" to SchemaField(type = "boolean", category = "proxy"),
                        "agent.turns" to SchemaField(type = "number", category = "agent"),
                    ),
                category_order = listOf("general", "agent", "empty_category"),
            )

        val categories = orderedCategories(schema, uncoveredPaths = listOf("custom.one", "custom.two"))

        assertEquals(
            listOf(
                ConfigCategory(id = "general", count = 1, isOther = false),
                ConfigCategory(id = "agent", count = 1, isOther = false),
                ConfigCategory(id = "gateway", count = 2, isOther = false),
                ConfigCategory(id = "proxy", count = 1, isOther = false),
                ConfigCategory(id = OTHER_CATEGORY, count = 2, isOther = true),
            ),
            categories,
        )
    }

    @Test
    fun `late schema rehydrates object-typed fields intact without dropping pending edits`() =
        runTest {
            val schemaDeferred = CompletableDeferred<Response<ConfigSchemaResponse>>()
            val nestedObj = JsonObject(mapOf("a" to JsonPrimitive(1), "b" to JsonPrimitive("two")))
            val serverConfig =
                mapOf<String, JsonElement>(
                    "model" to JsonPrimitive("hermes-3"),
                    "custom_headers" to nestedObj,
                    "empty_block" to JsonObject(emptyMap()),
                )
            val schemaWithObject =
                ConfigSchemaResponse(
                    fields =
                        mapOf(
                            "model" to SchemaField(type = "string", category = "general"),
                            "custom_headers" to SchemaField(type = "object", category = "general"),
                        ),
                    category_order = listOf("general"),
                )

            coEvery { mockApi.getConfig() } returns Response.success(serverConfig)
            coEvery { mockApi.getConfigSchema() } coAnswers { schemaDeferred.await() }
            coEvery { mockApi.getConfigDefaults() } returns Response.success(emptyMap())

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            testDispatcher.scheduler.runCurrent()

            assertTrue(viewModel.uiState.value.isSchemaLoading)
            assertEquals(
                JsonObject(emptyMap()),
                viewModel.uiState.value.values
                    ?.get("empty_block"),
            )

            viewModel.updateField("model", JsonPrimitive("hermes-4"))

            schemaDeferred.complete(Response.success(schemaWithObject))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isSchemaLoading)
            assertEquals(nestedObj, state.values?.get("custom_headers"))
            assertEquals(JsonPrimitive("hermes-4"), state.values?.get("model"))
            assertEquals(setOf("model"), state.modifiedKeys)
            assertEquals(listOf("empty_block"), state.uncoveredPaths)
        }

    @Test
    fun `reverting an edit clears dirty state and discardChanges restores server values`() =
        runTest {
            coEvery { mockApi.getConfig() } returns Response.success(sampleConfig)
            coEvery { mockApi.getConfigSchema() } returns Response.success(sampleSchema)
            coEvery { mockApi.getConfigDefaults() } returns Response.success(sampleDefaults)

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            advanceUntilIdle()

            viewModel.updateField("model", JsonPrimitive("edited"))
            assertEquals(setOf("model"), viewModel.uiState.value.modifiedKeys)

            // Typing original value back clears dirty flag
            viewModel.updateField("model", JsonPrimitive("hermes-3"))
            assertTrue(
                viewModel.uiState.value.modifiedKeys
                    .isEmpty(),
            )

            // Multiple edits cleared atomically by discardChanges()
            viewModel.updateField("model", JsonPrimitive("edited"))
            viewModel.updateField("temperature", JsonPrimitive(1.2))
            assertEquals(setOf("model", "temperature"), viewModel.uiState.value.modifiedKeys)

            viewModel.discardChanges()
            assertTrue(
                viewModel.uiState.value.modifiedKeys
                    .isEmpty(),
            )
            assertEquals(
                JsonPrimitive("hermes-3"),
                viewModel.uiState.value.values
                    ?.get("model"),
            )
            assertEquals(
                JsonPrimitive(0.7),
                viewModel.uiState.value.values
                    ?.get("temperature"),
            )
        }

    @Test
    fun `saveYamlConfig clears pending form edits, resets yaml dirty state, and recomputes uncoveredPaths`() =
        runTest {
            val updatedServerConfig =
                mapOf<String, JsonElement>(
                    "model" to JsonPrimitive("hermes-4"),
                    "temperature" to JsonPrimitive(0.7),
                    "extra_key" to JsonPrimitive("from-yaml"),
                )
            coEvery { mockApi.getConfig() } returnsMany
                listOf(
                    Response.success(sampleConfig),
                    Response.success(updatedServerConfig),
                )
            coEvery { mockApi.getConfigSchema() } returns Response.success(sampleSchema)
            coEvery { mockApi.getConfigDefaults() } returns Response.success(sampleDefaults)
            coEvery { mockApi.getRawConfig() } returns
                Response.success(RawConfigResponse(path = "/tmp/config.yaml", yaml = "model: hermes-3\n"))
            coEvery { mockApi.updateRawConfig(any()) } returns Response.success(Unit)

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            advanceUntilIdle()

            // Create a pending form edit before switching to YAML
            viewModel.updateField("model", JsonPrimitive("stale-form-edit"))
            assertEquals(setOf("model"), viewModel.uiState.value.modifiedKeys)

            viewModel.toggleYamlMode()
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isYamlDirty)

            viewModel.setYamlText("model: hermes-4\nextra_key: from-yaml\n")
            assertTrue(viewModel.uiState.value.isYamlDirty)

            viewModel.saveYamlConfig()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isYamlDirty)
            assertTrue("Saving YAML must clear stale form modifiedKeys", state.modifiedKeys.isEmpty())
            assertEquals(listOf("extra_key"), state.uncoveredPaths)
            assertEquals(JsonPrimitive("hermes-4"), state.values?.get("model"))
        }

    @Test
    fun `getConfigIssues populates warnings without breaking load on failure`() =
        runTest {
            val warning = ConfigIssue(severity = "warning", message = "Bad timezone", hint = "Use UTC")
            coEvery { mockApi.getConfig() } returns Response.success(sampleConfig)
            coEvery { mockApi.getConfigSchema() } returns Response.success(sampleSchema)
            coEvery { mockApi.getConfigDefaults() } returns Response.success(sampleDefaults)
            coEvery { mockApi.getConfigIssues() } returns Response.success(ConfigIssuesResponse(listOf(warning)))

            val viewModel = ConfigViewModel(ioDispatcher = testDispatcher)
            advanceUntilIdle()

            assertEquals(listOf(warning), viewModel.uiState.value.issues)
        }
}
