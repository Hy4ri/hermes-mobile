package com.m57.hermescontrol.ui.bots

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.BotAvatarMeta
import com.m57.hermescontrol.data.model.BotRosterMeta
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedCapabilities
import com.m57.hermescontrol.data.ws.HostedContextReceipt
import com.m57.hermescontrol.data.ws.HostedCreateReceipt
import com.m57.hermescontrol.data.ws.HostedDisbandReceipt
import com.m57.hermescontrol.data.ws.HostedLogPage
import com.m57.hermescontrol.data.ws.HostedRoom
import com.m57.hermescontrol.data.ws.HostedRoomList
import com.m57.hermescontrol.data.ws.HostedRoomMember
import com.m57.hermescontrol.data.ws.HostedRoomSnapshot
import com.m57.hermescontrol.data.ws.HostedRoomTombstone
import com.m57.hermescontrol.data.ws.HostedRoomsSource
import com.m57.hermescontrol.data.ws.HostedTask
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.HostedRoomMemberInput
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
import kotlinx.serialization.json.contentOrNull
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
        every { AuthManager.currentDataScope() } returns null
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

    private class FakeHostedRoomsSource(
        var caps: HostedCapabilities =
            HostedCapabilities(
                supported = true,
                driver = true,
                maxLogLimit = 100,
                createSupported = true,
                disbandSupported = true,
            ),
        val rooms: MutableList<HostedRoom> = mutableListOf(),
        var createError: Throwable? = null,
    ) : HostedRoomsSource {
        val createdCalls = mutableListOf<Triple<String, String, List<HostedRoomMemberInput>>>()
        val disbandedRoomIds = mutableListOf<String>()

        override suspend fun capabilities(profile: String): HostedCapabilities = caps

        override suspend fun list(
            profile: String,
            offset: Int,
        ): HostedRoomList = HostedRoomList(rooms = rooms.toList(), nextOffset = null)

        override suspend fun state(
            profile: String,
            roomId: String,
        ): HostedRoomSnapshot = error("unused")

        override suspend fun context(
            profile: String,
            roomId: String,
            eventId: String,
            purpose: String,
            notes: String,
            routing: String?,
            leadMemberId: String?,
        ): HostedContextReceipt = error("unused")

        override suspend fun log(
            profile: String,
            roomId: String,
            sinceSeq: Long,
            limit: Int,
        ): HostedLogPage = error("unused")

        override suspend fun send(
            profile: String,
            roomId: String,
            eventId: String,
            text: String,
        ) = error("unused")

        override suspend fun stop(
            profile: String,
            roomId: String,
            cancelId: String,
        ) = error("unused")

        override suspend fun retry(
            profile: String,
            roomId: String,
            task: HostedTask,
        ) = error("unused")

        override suspend fun approve(
            profile: String,
            roomId: String,
            task: HostedTask,
            requestId: String,
            choice: String,
        ) = error("unused")

        override suspend fun create(
            profile: String,
            roomId: String,
            name: String,
            members: List<HostedRoomMemberInput>,
        ): HostedCreateReceipt {
            createError?.let { throw it }
            createdCalls += Triple(roomId, name, members)
            val room =
                HostedRoom(
                    roomId = roomId,
                    name = name,
                    members = members.map { HostedRoomMember(profile = it.profile, displayName = it.displayName) },
                )
            rooms.add(0, room)
            return HostedCreateReceipt(room = room)
        }

        override suspend fun disband(
            profile: String,
            roomId: String,
            cancelId: String?,
        ): HostedDisbandReceipt {
            disbandedRoomIds += roomId
            rooms.removeAll { it.roomId == roomId }
            return HostedDisbandReceipt(
                tombstone =
                    HostedRoomTombstone(
                        roomId = roomId,
                        disbandedAt = 100.0,
                        idempotent = false,
                    ),
            )
        }
    }

    @Test
    fun createGroupChatUsesHostedRoomWhenGatewaySupportsGroupsCreate() =
        runTest(testDispatcher) {
            val hosted = FakeHostedRoomsSource()
            val rpc = FakeRpcCaller { method, _ -> error("legacy RPC should not be called: $method") }
            val vm =
                BotsViewModel(
                    ioDispatcher = testDispatcher,
                    autoLoad = false,
                    rpcCaller = rpc,
                    hostedRoomsSource = hosted,
                    hostedRoomIdFactory = { "room-2027" },
                )

            var createdRoomId: String? = null
            vm.createGroupChat("Packaging Team", listOf("default", "lead")) { createdRoomId = it }
            advanceUntilIdle()

            assertEquals("room-2027", createdRoomId)
            assertEquals(1, hosted.createdCalls.size)
            assertEquals("room-2027", hosted.createdCalls.single().first)
            assertEquals("Packaging Team", hosted.createdCalls.single().second)
            val sentMembers = hosted.createdCalls.single().third
            assertEquals(listOf("default", "lead"), sentMembers.map { it.profile })
            // Regression #2070: groups.create requires member_id, profile, handle, and local target.
            assertEquals(listOf("default", "lead"), sentMembers.map { it.memberId })
            assertEquals(listOf("hermes", "lead"), sentMembers.map { it.handle })
            assertEquals(
                listOf("local" to "default", "local" to "lead"),
                sentMembers.map { member ->
                    val kind = (member.target?.get("kind") as? JsonPrimitive)?.contentOrNull
                    val profile = (member.target?.get("profile") as? JsonPrimitive)?.contentOrNull
                    kind to profile
                },
            )
            assertEquals(
                listOf("room-2027"),
                vm.uiState.value.displayHostedRooms
                    .map { it.roomId },
            )
            assertTrue(rpc.calls.isEmpty())
        }

    @Test
    fun createGroupChatDoesNotFallbackToLegacyWhenHostedCreateFails() =
        runTest(testDispatcher) {
            val hosted = FakeHostedRoomsSource(createError = RuntimeException("driver unavailable"))
            val rpc = FakeRpcCaller { method, _ -> error("legacy RPC should not be called: $method") }
            val vm =
                BotsViewModel(
                    ioDispatcher = testDispatcher,
                    autoLoad = false,
                    rpcCaller = rpc,
                    hostedRoomsSource = hosted,
                    hostedRoomIdFactory = { "room-err" },
                )

            var callbackCalled = false
            vm.createGroupChat("Packaging Team", listOf("default", "lead")) { callbackCalled = true }
            advanceUntilIdle()

            assertFalse(callbackCalled)
            assertEquals("driver unavailable", vm.uiState.value.toastMessage)
            assertTrue(rpc.calls.isEmpty())
        }

    @Test
    fun disbandHostedRoomRemovesRoomAndCallsDisbandRpc() =
        runTest(testDispatcher) {
            val hosted =
                FakeHostedRoomsSource(
                    rooms =
                        mutableListOf(
                            HostedRoom(roomId = "room-1", name = "Packaging Team"),
                            HostedRoom(roomId = "room-2", name = "Ops"),
                        ),
                )
            val vm =
                BotsViewModel(
                    ioDispatcher = testDispatcher,
                    autoLoad = false,
                    hostedRoomsSource = hosted,
                )
            vm.refreshHostedRooms()
            advanceUntilIdle()
            assertEquals(
                listOf("room-1", "room-2"),
                vm.uiState.value.displayHostedRooms
                    .map { it.roomId },
            )

            var disbanded = false
            vm.disbandHostedRoom("room-1") { disbanded = true }
            advanceUntilIdle()

            assertTrue(disbanded)
            assertEquals(listOf("room-1"), hosted.disbandedRoomIds)
            assertEquals(
                listOf("room-2"),
                vm.uiState.value.displayHostedRooms
                    .map { it.roomId },
            )
        }

    @Test
    fun refreshHostedRoomsFiltersDisbandedRooms() =
        runTest(testDispatcher) {
            val hosted =
                FakeHostedRoomsSource(
                    rooms =
                        mutableListOf(
                            HostedRoom(roomId = "live-1", name = "Live Room"),
                            HostedRoom(roomId = "dead-1", name = "Disbanded Room", disbandedAt = 1234.0),
                        ),
                )
            val vm =
                BotsViewModel(
                    ioDispatcher = testDispatcher,
                    autoLoad = false,
                    hostedRoomsSource = hosted,
                )
            vm.refreshHostedRooms()
            advanceUntilIdle()

            assertEquals(
                listOf("live-1"),
                vm.uiState.value.displayHostedRooms
                    .map { it.roomId },
            )
            assertEquals(1, vm.uiState.value.totalGroupsCount)
        }
}
