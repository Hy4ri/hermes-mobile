package com.m57.hermescontrol.ui.bots.group

import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedEvent
import com.m57.hermescontrol.data.ws.HostedRoom
import com.m57.hermescontrol.data.ws.HostedRoomMember
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostedRoomMembersDraftTest {
    private val alpha =
        HostedRoomMember(
            memberId = "alpha",
            profile = "alpha",
            handle = "alpha",
            displayName = "Alpha",
            target =
                buildJsonObject {
                    put("kind", "local")
                    put("profile", "alpha")
                },
        )
    private val peerBeta =
        HostedRoomMember(
            memberId = "peer-beta",
            profile = "beta",
            handle = "beta",
            displayName = "Beta Peer",
            target =
                buildJsonObject {
                    put("kind", "peer")
                    put("peer_id", "remote-1")
                },
        )

    @Test
    fun `buildHostedMemberCandidates preserves seats locks peer and lead flags conflicts and unavailable picks`() {
        val room = HostedRoom(roomId = "r1", name = "Team", revision = 2, members = listOf(alpha, peerBeta))
        val profiles =
            listOf(
                ProfileInfo(name = "alpha", display_name = "Alpha"),
                ProfileInfo(name = "beta", display_name = "Local Beta"),
                ProfileInfo(name = "gamma", display_name = "Gamma"),
            )
        val droppedPick =
            HostedMemberCandidate(
                member = canonicalLocalHostedMember(ProfileInfo(name = "delta", display_name = "Delta")),
                key = "delta",
                label = "Delta",
                handle = "delta",
            )

        val result =
            buildHostedMemberCandidates(
                room = room,
                leadMemberId = "alpha",
                profiles = profiles,
                seatableProfiles = setOf("alpha", "beta", "gamma"),
                selectedKeys = setOf("alpha", "peer-beta", "delta"),
                pickedSnapshots = mapOf("delta" to droppedPick),
            )

        assertTrue(result.candidates.getValue("alpha").isLead)
        assertTrue(result.candidates.getValue("alpha").isLocked)
        assertTrue(result.candidates.getValue("peer-beta").isPeer)
        assertTrue(result.candidates.getValue("peer-beta").isLocked)
        assertEquals(peerBeta, result.candidates.getValue("peer-beta").member)
        assertNotNull(result.candidates["gamma"])
        assertEquals(1, result.conflicts.size)
        assertEquals("beta", result.conflicts.single().handle)
        assertTrue(result.candidates.getValue("delta").isUnavailable)

        val blocked =
            validateHostedMembersDraft(
                room = room,
                candidates = result.candidates,
                selectedKeys = setOf("alpha", "peer-beta", "delta"),
                roomBusy = false,
                saving = false,
            )
        assertTrue(blocked.hasUnavailable)
        assertFalse(blocked.canSave)

        val validAdd =
            validateHostedMembersDraft(
                room = room,
                candidates = result.candidates,
                selectedKeys = setOf("alpha", "peer-beta", "gamma"),
                roomBusy = false,
                saving = false,
            )
        assertFalse(validAdd.hasUnavailable)
        assertTrue(validAdd.changed)
        assertTrue(validAdd.canSave)
        assertEquals(listOf("alpha", "peer-beta", "gamma"), validAdd.selectedMembers.map { it.memberId })
    }

    @Test
    fun `validateHostedMembersDraft enforces 2 to 6 member bounds idle gate and unchanged guard`() {
        val seated =
            (1..2).map { i ->
                HostedRoomMember(memberId = "m$i", profile = "m$i", handle = "m$i", displayName = "M$i")
            }
        val room = HostedRoom(roomId = "r1", name = "Team", revision = 1, members = seated)
        val profiles = (1..7).map { i -> ProfileInfo(name = "m$i", display_name = "M$i") }
        val built =
            buildHostedMemberCandidates(
                room = room,
                leadMemberId = null,
                profiles = profiles,
                seatableProfiles = (1..7).map { "m$it" }.toSet(),
                selectedKeys = setOf("m1", "m2"),
                pickedSnapshots = emptyMap(),
            )

        assertFalse(validateHostedMembersDraft(room, built.candidates, setOf("m1", "m2"), false, false).canSave)
        assertTrue(validateHostedMembersDraft(room, built.candidates, setOf("m1"), false, false).belowMin)
        assertFalse(validateHostedMembersDraft(room, built.candidates, setOf("m1"), false, false).canSave)
        assertTrue(
            validateHostedMembersDraft(room, built.candidates, (1..7).map { "m$it" }.toSet(), false, false).aboveMax,
        )
        assertFalse(
            validateHostedMembersDraft(room, built.candidates, (1..7).map { "m$it" }.toSet(), false, false).canSave,
        )
        assertFalse(validateHostedMembersDraft(room, built.candidates, setOf("m1", "m2", "m3"), true, false).canSave)
        assertTrue(validateHostedMembersDraft(room, built.candidates, setOf("m1", "m2", "m3"), false, false).canSave)
    }

    @Test
    fun `classifyHostedMembersError separates deterministic refusals from retryable uncertain failures`() {
        val conflict =
            classifyHostedMembersError(
                HermesWsClient.HermesRpcException(
                    message = "stale",
                    code = 4129,
                    data = buildJsonObject { put("reason", "room_membership_conflict") },
                ),
            )
        assertEquals(HostedMembersErrorKind.CONFLICT, conflict.kind)
        assertFalse(conflict.retryableWithSameEventId)

        val busy =
            classifyHostedMembersError(
                HermesWsClient.HermesRpcException(
                    message = "busy",
                    code = 4129,
                    data = buildJsonObject { put("reason", "room_membership_busy") },
                ),
            )
        assertEquals(HostedMembersErrorKind.BUSY, busy.kind)
        assertFalse(busy.retryableWithSameEventId)

        val uncertain = classifyHostedMembersError(HermesWsClient.HermesRpcException("Connection dropped", code = 0))
        assertEquals(HostedMembersErrorKind.OTHER, uncertain.kind)
        assertTrue(uncertain.retryableWithSameEventId)
    }

    @Test
    fun `parseMembersChangedEvent extracts added and removed members`() {
        val event =
            HostedEvent(
                seq = 5,
                eventId = "ev-5",
                roomId = "r1",
                kind = "room.members_changed",
                actor = buildJsonObject { put("kind", "system") },
                payload =
                    buildJsonObject {
                        put(
                            "previous_members",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("member_id", "alpha")
                                        put("display_name", "Alpha")
                                    },
                                )
                                add(
                                    buildJsonObject {
                                        put("member_id", "beta")
                                        put("handle", "beta")
                                    },
                                )
                            },
                        )
                        put(
                            "members",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("member_id", "alpha")
                                        put("display_name", "Alpha")
                                    },
                                )
                                add(
                                    buildJsonObject {
                                        put("member_id", "gamma")
                                        put("display_name", "Gamma")
                                    },
                                )
                            },
                        )
                    },
            )
        val summary = parseMembersChangedEvent(event)
        assertNotNull(summary)
        assertEquals(listOf("Gamma"), summary?.added)
        assertEquals(listOf("beta"), summary?.removed)

        val unrelated =
            HostedEvent(
                seq = 6,
                eventId = "ev-6",
                roomId = "r1",
                kind = "message.user",
                payload = buildJsonObject {},
                actor = buildJsonObject { put("kind", "user") },
            )
        assertNull(parseMembersChangedEvent(unrelated))
    }
}
