package com.m57.hermescontrol.ui.bots

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.BotAvatarMeta
import com.m57.hermescontrol.data.model.BotRosterMeta
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.PetGalleryEntry
import com.m57.hermescontrol.data.ws.contract.PetGalleryParams
import com.m57.hermescontrol.data.ws.contract.PetGalleryResult
import com.m57.hermescontrol.data.ws.contract.PetThumbParams
import com.m57.hermescontrol.data.ws.contract.PetThumbResult
import com.m57.hermescontrol.data.ws.contract.ProfilesConfigureParams
import com.m57.hermescontrol.data.ws.contract.ProfilesSetAssetParams
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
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
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class BotsViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var api: HermesApiService

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkObject(AuthManager)
        mockkObject(ApiClient)
        mockkObject(HermesWsClient)
        every { AuthManager.getHiddenProfiles() } returns emptyList()
        api = mockk(relaxed = true)
        every { ApiClient.hermesApi } returns api
        coEvery { api.getProfiles() } returns Response.success(ProfilesResponse(profiles = emptyList()))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private class FakeRpcCaller(
        private val handler: suspend (String, Any?) -> Any?,
    ) : TypedRpcCaller {
        val calls = mutableListOf<Pair<String, Any?>>()

        @Suppress("UNCHECKED_CAST")
        override suspend fun <P, R> call(
            method: RpcMethod<P, R>,
            params: P,
        ): R {
            calls += method.name to params
            return handler(method.name, params) as R
        }
    }

    @Test
    fun pickingPetWritesDesktopAvatarShapeAndSyncsProfileAsset() =
        runTest(testDispatcher) {
            val dataUri =
                "data:image/png;base64," +
                    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            val rpc =
                FakeRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_THUMB -> PetThumbResult(ok = true, slug = "boba", dataUri = dataUri)
                        WsMethods.PROFILES_CONFIGURE -> buildJsonObject { put("ok", JsonPrimitive(true)) }
                        WsMethods.PROFILES_SET_ASSET -> buildJsonObject { put("ok", JsonPrimitive(true)) }
                        else -> error("unexpected method: $method")
                    }
                }
            val vm = BotsViewModel(ioDispatcher = testDispatcher, autoLoad = false, rpcCaller = rpc)

            var pickedUri: String? = null
            vm.pickPetAvatar(slug = "boba", url = "https://cdn.example/boba.webp") { pickedUri = it }
            advanceUntilIdle()
            assertEquals(dataUri, pickedUri)

            var saved = false
            vm.updateBotMeta(
                name = "scout",
                title = "Scout",
                description = "Helper",
                shape = "circle",
                color = "#4F46E5",
                imageUrl = pickedUri,
            ) { saved = true }
            advanceUntilIdle()

            assertTrue(saved)
            val configureCall =
                rpc.calls
                    .first { it.first == WsMethods.PROFILES_CONFIGURE }
                    .second as ProfilesConfigureParams
            val hermesBots = configureCall.uiMeta!!["hermes-bots"]!!.jsonObject
            assertEquals("photo", hermesBots["imageKind"]!!.jsonPrimitive.content)
            val avatar = hermesBots["avatar"]!!.jsonObject
            assertEquals(dataUri, avatar["image_url"]!!.jsonPrimitive.content)

            val assetCall =
                rpc.calls
                    .first { it.first == WsMethods.PROFILES_SET_ASSET }
                    .second as ProfilesSetAssetParams
            assertEquals("scout", assetCall.name)
            assertEquals("avatar", assetCall.asset)
            assertEquals(dataUri, assetCall.data)
            assertNull(assetCall.clear)
        }

    @Test
    fun clearingPetAvatarBackToShapeClearsServerAsset() =
        runTest(testDispatcher) {
            val existingBot =
                ProfileInfo(
                    name = "scout",
                    ui_meta =
                        mapOf(
                            "hermes-bots" to
                                buildJsonObject {
                                    put(
                                        "avatar",
                                        buildJsonObject {
                                            put("shape", JsonPrimitive("circle"))
                                            put("color", JsonPrimitive("#4F46E5"))
                                            put("image_url", JsonPrimitive("data:image/png;base64,AA=="))
                                        },
                                    )
                                },
                        ),
                )
            coEvery { api.getProfiles() } returns Response.success(ProfilesResponse(profiles = listOf(existingBot)))

            val rpc =
                FakeRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PROFILES_CONFIGURE -> buildJsonObject { put("ok", JsonPrimitive(true)) }
                        WsMethods.PROFILES_SET_ASSET -> buildJsonObject { put("ok", JsonPrimitive(true)) }
                        else -> error("unexpected method: $method")
                    }
                }
            val vm = BotsViewModel(ioDispatcher = testDispatcher, autoLoad = false, rpcCaller = rpc)
            vm.loadBots()
            advanceUntilIdle()

            vm.updateBotMeta(
                name = "scout",
                title = "Scout",
                description = "",
                shape = "hexagon",
                color = "#0D9488",
                imageUrl = null,
            ) {}
            advanceUntilIdle()

            val configureCall =
                rpc.calls
                    .first { it.first == WsMethods.PROFILES_CONFIGURE }
                    .second as ProfilesConfigureParams
            val hermesBots = configureCall.uiMeta!!["hermes-bots"]!!.jsonObject
            assertEquals("shape", hermesBots["imageKind"]!!.jsonPrimitive.content)
            assertNull(hermesBots["avatar"]!!.jsonObject["image_url"])

            val assetCall =
                rpc.calls
                    .first { it.first == WsMethods.PROFILES_SET_ASSET }
                    .second as ProfilesSetAssetParams
            assertEquals("scout", assetCall.name)
            assertEquals("avatar", assetCall.asset)
            assertEquals(true, assetCall.clear)
            assertNull(assetCall.data)
        }

    @Test
    fun petThumbFailureSurfacesErrorWithoutChangingAvatar() =
        runTest(testDispatcher) {
            val rpc =
                FakeRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_THUMB -> throw RuntimeException("network timeout")
                        else -> error("unexpected method: $method")
                    }
                }
            val vm = BotsViewModel(ioDispatcher = testDispatcher, autoLoad = false, rpcCaller = rpc)

            var pickedCalled = false
            vm.pickPetAvatar(slug = "boba", url = null) { pickedCalled = true }
            advanceUntilIdle()

            assertFalse(pickedCalled)
            assertEquals(BotsViewModel.PET_LOAD_FAILED_MESSAGE, vm.petPickerState.value.error)
            assertEquals(BotsViewModel.PET_LOAD_FAILED_MESSAGE, vm.uiState.value.toastMessage)
            assertNull(vm.petPickerState.value.pickingSlug)
            assertTrue(rpc.calls.none { it.first == WsMethods.PROFILES_CONFIGURE })
        }

    @Test
    fun loadPetAvatarOptionsRanksInstalledThenCuratedAndFallsBackToLocalOnly() =
        runTest(testDispatcher) {
            val rpc =
                FakeRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_GALLERY -> {
                            val p = params as PetGalleryParams
                            if (!p.localOnly) throw RuntimeException("manifest offline")
                            PetGalleryResult(
                                enabled = true,
                                active = "boba",
                                pets =
                                    listOf(
                                        PetGalleryEntry(slug = "zebra", displayName = "Zebra"),
                                        PetGalleryEntry(slug = "owl", displayName = "Owl", curated = true),
                                        PetGalleryEntry(slug = "boba", displayName = "Boba", installed = true),
                                    ),
                            )
                        }

                        else -> {
                            error("unexpected method: $method")
                        }
                    }
                }
            val vm = BotsViewModel(ioDispatcher = testDispatcher, autoLoad = false, rpcCaller = rpc)
            vm.loadPetAvatarOptions()
            advanceUntilIdle()

            assertEquals(
                listOf("boba", "owl", "zebra"),
                vm.petPickerState.value.pets
                    .map { it.slug },
            )
            assertNull(vm.petPickerState.value.error)
        }
}
