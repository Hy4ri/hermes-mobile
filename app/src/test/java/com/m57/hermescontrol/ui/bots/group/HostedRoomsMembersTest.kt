package com.m57.hermescontrol.ui.bots.group

import com.m57.hermescontrol.data.ws.HermesHostedRoomsSource
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedCapabilities
import com.m57.hermescontrol.data.ws.HostedContextReceipt
import com.m57.hermescontrol.data.ws.HostedDriverStatus
import com.m57.hermescontrol.data.ws.HostedEvent
import com.m57.hermescontrol.data.ws.HostedLogPage
import com.m57.hermescontrol.data.ws.HostedMembersUpdateReceipt
import com.m57.hermescontrol.data.ws.HostedRoom
import com.m57.hermescontrol.data.ws.HostedRoomList
import com.m57.hermescontrol.data.ws.HostedRoomMember
import com.m57.hermescontrol.data.ws.HostedRoomSnapshot
import com.m57.hermescontrol.data.ws.HostedRoomsSource
import com.m57.hermescontrol.data.ws.HostedTask
import com.m57.hermescontrol.data.ws.contract.HostedRoomMemberInput
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostedRoomsMembersTest {
    private val json = Json { ignoreUnknownKeys = true }

    private val alpha = HostedRoomMember(memberId = "alpha", profile = "alpha", handle = "alpha", displayName = "Alpha")
    private val beta = HostedRoomMember(memberId = "beta", profile = "beta", handle = "beta", displayName = "Beta")
    private val gamma = HostedRoomMember(memberId = "gamma", profile = "gamma", handle = "gamma", displayName = "Gamma")

    private fun testOwner(connected: Boolean = true) =
        HostedOwner(scopeKey = "gw-1", profile = "work", generation = 1, connected = connected)

    private class FakeMembersSource(
        var capabilities: HostedCapabilities =
            HostedCapabilities(
                supported = true,
                driver = true,
                maxLogLimit = 100,
                membersUpdateSupported = true,
                seatableProfiles = listOf("alpha", "beta", "gamma"),
            ),
        var room: HostedRoom = HostedRoom(roomId = "r1", name = "Release team", revision = 2, members = emptyList()),
        var driverStatus: HostedDriverStatus = HostedDriverStatus(running = true),
        var events: MutableList<HostedEvent> = mutableListOf(),
    ) : HostedRoomsSource {
        val updateCalls = mutableListOf<Triple<String, Int, List<HostedRoomMemberInput>>>()
        var nextUpdateError: Exception? = null

        override suspend fun capabilities(profile: String): HostedCapabilities = capabilities

        override suspend fun list(
            profile: String,
            offset: Int,
        ): HostedRoomList = HostedRoomList(listOf(room))

        override suspend fun state(
            profile: String,
            roomId: String,
        ): HostedRoomSnapshot = HostedRoomSnapshot(room = room, driverStatus = driverStatus)

        override suspend fun context(
            profile: String,
            roomId: String,
            eventId: String,
            purpose: String,
            notes: String,
            routing: String?,
            leadMemberId: String?,
        ): HostedContextReceipt = throw UnsupportedOperationException()

        override suspend fun log(
            profile: String,
            roomId: String,
            sinceSeq: Long,
            limit: Int,
        ): HostedLogPage {
            val filtered = events.filter { it.seq > sinceSeq }
            val maxSeq = events.maxOfOrNull { it.seq } ?: sinceSeq
            return HostedLogPage(events = filtered, cursor = maxSeq, latestSeq = maxSeq, hasMore = false)
        }

        override suspend fun send(
            profile: String,
            roomId: String,
            eventId: String,
            text: String,
        ) = Unit

        override suspend fun stop(
            profile: String,
            roomId: String,
            cancelId: String,
        ) = Unit

        override suspend fun retry(
            profile: String,
            roomId: String,
            task: HostedTask,
        ) = Unit

        override suspend fun approve(
            profile: String,
            roomId: String,
            task: HostedTask,
            requestId: String,
            choice: String,
        ) = Unit

        override suspend fun updateMembers(
            profile: String,
            roomId: String,
            eventId: String,
            expectedRevision: Int,
            members: List<HostedRoomMemberInput>,
        ): HostedMembersUpdateReceipt {
            updateCalls += Triple(eventId, expectedRevision, members)
            nextUpdateError?.let {
                nextUpdateError = null
                throw it
            }
            val updated =
                room.copy(
                    revision = expectedRevision + 1,
                    members =
                        members.map {
                            HostedRoomMember(
                                memberId = it.memberId,
                                profile = it.profile,
                                handle = it.handle,
                                displayName = it.displayName,
                                target = it.target,
                            )
                        },
                )
            room = updated
            return HostedMembersUpdateReceipt(room = updated)
        }
    }

    @Test
    fun `adding and removing members preserves room id and history and updates canonical roster`() =
        runTest {
            val initialEvent =
                HostedEvent(
                    seq = 1,
                    eventId = "ev-1",
                    roomId = "r1",
                    kind = "message.user",
                    payload = buildJsonObject { put("text", "Hello team") },
                    actor = buildJsonObject { put("kind", "user") },
                )
            val source =
                FakeMembersSource(
                    room =
                        HostedRoom(
                            roomId = "r1",
                            name = "Release team",
                            revision = 2,
                            members = listOf(alpha, beta),
                        ),
                    events = mutableListOf(initialEvent),
                )
            var nextId = 0
            val controller = HostedRoomsController(source, { testOwner() }, { "mut-${++nextId}" })

            controller.refresh()
            controller.select("r1")
            controller.refresh()
            assertTrue(controller.state.value.membersWritable)
            assertEquals(1, controller.state.value.events.size)

            controller.saveMembers(
                expectedRevision = 2,
                members = listOf(alpha.toInput(), beta.toInput(), gamma.toInput()),
            )

            assertEquals("r1", controller.state.value.selectedRoomId)
            assertEquals(1, controller.state.value.events.size)
            assertEquals(
                "ev-1",
                controller.state.value.events
                    .single()
                    .eventId,
            )
            assertEquals(
                listOf("alpha", "beta", "gamma"),
                controller.state.value.snapshot
                    ?.room
                    ?.members
                    ?.map { it.memberId },
            )
            assertEquals(
                3,
                controller.state.value.snapshot
                    ?.room
                    ?.revision,
            )
            assertEquals("mut-1", controller.state.value.membersSavedEventId)
            assertNull(controller.state.value.membersError)

            controller.saveMembers(
                expectedRevision = 3,
                members = listOf(alpha.toInput(), gamma.toInput()),
            )
            assertEquals(
                listOf("alpha", "gamma"),
                controller.state.value.snapshot
                    ?.room
                    ?.members
                    ?.map { it.memberId },
            )
            assertEquals(
                4,
                controller.state.value.snapshot
                    ?.room
                    ?.revision,
            )
            assertEquals("mut-2", controller.state.value.membersSavedEventId)
        }

    @Test
    fun `old gateway without groups_members_update keeps membersWritable false and busy room blocks writes`() =
        runTest {
            val oldSource =
                FakeMembersSource(
                    capabilities =
                        HostedCapabilities(
                            supported = true,
                            driver = true,
                            maxLogLimit = 100,
                            membersUpdateSupported = false,
                        ),
                    room =
                        HostedRoom(
                            roomId = "r1",
                            name = "Release team",
                            revision = 2,
                            members = listOf(alpha, beta),
                        ),
                )
            val oldController = HostedRoomsController(oldSource, { testOwner() })
            oldController.refresh()
            oldController.select("r1")
            oldController.refresh()
            assertFalse(oldController.state.value.membersWritable)
            oldController.saveMembers(2, listOf(alpha.toInput(), beta.toInput(), gamma.toInput()))
            assertTrue(oldSource.updateCalls.isEmpty())

            val busySource =
                FakeMembersSource(
                    room =
                        HostedRoom(
                            roomId = "r1",
                            name = "Release team",
                            revision = 2,
                            members = listOf(alpha, beta),
                        ),
                    driverStatus = HostedDriverStatus(running = true, working = true),
                )
            val busyController = HostedRoomsController(busySource, { testOwner() })
            busyController.refresh()
            busyController.select("r1")
            busyController.refresh()
            assertFalse(busyController.state.value.roomIdle)
            assertFalse(busyController.state.value.membersWritable)
            busyController.saveMembers(2, listOf(alpha.toInput(), beta.toInput(), gamma.toInput()))
            assertTrue(busySource.updateCalls.isEmpty())
        }

    @Test
    fun `uncertain failure retries with same event id while stale conflict clears pending identity`() =
        runTest {
            val source =
                FakeMembersSource(
                    room =
                        HostedRoom(
                            roomId = "r1",
                            name = "Release team",
                            revision = 2,
                            members = listOf(alpha, beta),
                        ),
                )
            var nextId = 0
            val controller = HostedRoomsController(source, { testOwner() }, { "mut-${++nextId}" })
            controller.refresh()
            controller.select("r1")
            controller.refresh()

            source.nextUpdateError = HermesWsClient.HermesRpcException("Socket closed", code = 0)
            controller.saveMembers(2, listOf(alpha.toInput(), beta.toInput(), gamma.toInput()))
            assertEquals(
                HostedMembersErrorKind.OTHER,
                controller.state.value.membersError
                    ?.kind,
            )
            assertEquals(
                "mut-1",
                controller.state.value.pendingMembersUpdate
                    ?.eventId,
            )

            controller.retryMembersSave()
            assertEquals(listOf("mut-1", "mut-1"), source.updateCalls.map { it.first })
            assertEquals("mut-1", controller.state.value.membersSavedEventId)
            assertNull(controller.state.value.pendingMembersUpdate)

            source.nextUpdateError =
                HermesWsClient.HermesRpcException(
                    message = "stale",
                    code = 4129,
                    data = buildJsonObject { put("reason", "room_membership_conflict") },
                )
            controller.saveMembers(3, listOf(alpha.toInput(), gamma.toInput()))
            assertEquals(
                HostedMembersErrorKind.CONFLICT,
                controller.state.value.membersError
                    ?.kind,
            )
            assertNull(controller.state.value.pendingMembersUpdate)
        }

    @Test
    fun `HermesHostedRoomsSource parses members capability and sends updateMembers params`() =
        runTest {
            var lastMethod = ""
            var lastParams: JsonObject? = null
            val caller =
                object : TypedRpcCaller {
                    override suspend fun <P, R> call(
                        method: RpcMethod<P, R>,
                        params: P,
                    ): R {
                        lastMethod = method.name
                        lastParams = json.encodeToJsonElement(method.params, params).jsonObject
                        val wire =
                            when (method.name) {
                                "groups.capabilities" -> {
                                    buildJsonObject {
                                        put("protocol_version", 2)
                                        put("driver", true)
                                        put("max_log_limit", 100)
                                        put(
                                            "methods",
                                            buildJsonArray {
                                                (HermesHostedRoomsSource.REQUIRED_METHODS + "groups.members.update")
                                                    .forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                                            },
                                        )
                                        put(
                                            "features",
                                            buildJsonArray {
                                                HermesHostedRoomsSource.REQUIRED_FEATURES
                                                    .forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                                            },
                                        )
                                        put(
                                            "seatable_profiles",
                                            buildJsonArray {
                                                add(kotlinx.serialization.json.JsonPrimitive("alpha"))
                                                add(kotlinx.serialization.json.JsonPrimitive("gamma"))
                                            },
                                        )
                                    }
                                }

                                "groups.members.update" -> {
                                    buildJsonObject {
                                        put(
                                            "room",
                                            buildJsonObject {
                                                put("room_id", "r1")
                                                put("name", "Release team")
                                                put("revision", 3)
                                                put("members", buildJsonArray {})
                                            },
                                        )
                                    }
                                }

                                else -> {
                                    error("Unexpected method ${method.name}")
                                }
                            }
                        return json.decodeFromJsonElement(method.result, wire)
                    }
                }

            val source = HermesHostedRoomsSource(caller)
            val caps = source.capabilities("work")
            assertTrue(caps.supported)
            assertTrue(caps.membersUpdateSupported)
            assertEquals(listOf("alpha", "gamma"), caps.seatableProfiles)

            val receipt = source.updateMembers("work", "r1", "ev-9", 2, listOf(alpha.toInput(), gamma.toInput()))
            assertEquals("groups.members.update", lastMethod)
            assertEquals("ev-9", lastParams?.get("event_id")?.toString()?.trim('"'))
            assertEquals("2", lastParams?.get("expected_revision")?.toString())
            assertEquals(3, receipt.room.revision)
        }
}
