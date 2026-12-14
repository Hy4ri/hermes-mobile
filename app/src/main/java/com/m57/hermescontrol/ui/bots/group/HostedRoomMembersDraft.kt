package com.m57.hermescontrol.ui.bots.group

import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedEvent
import com.m57.hermescontrol.data.ws.HostedRoom
import com.m57.hermescontrol.data.ws.HostedRoomMember
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

const val HOSTED_ROOM_MIN_MEMBERS = 2
const val HOSTED_ROOM_MAX_MEMBERS = 6

data class HostedMemberCandidate(
    val member: HostedRoomMember,
    val key: String,
    val label: String,
    val handle: String,
    val isPeer: Boolean = false,
    val isLead: Boolean = false,
    val isConflict: Boolean = false,
    val isUnavailable: Boolean = false,
) {
    val isLocked: Boolean
        get() = isPeer || isLead
}

data class HostedMemberCandidatesResult(
    val candidates: Map<String, HostedMemberCandidate>,
    val conflicts: List<HostedMemberCandidate>,
)

data class HostedMembersDraftValidation(
    val selectedMembers: List<HostedRoomMember>,
    val changed: Boolean,
    val hasUnavailable: Boolean,
    val belowMin: Boolean,
    val aboveMax: Boolean,
    val canSave: Boolean,
)

enum class HostedMembersErrorKind {
    BUSY,
    CONFLICT,
    IDENTITY,
    PEER,
    LEAD,
    DRIVER_UNAVAILABLE,
    OTHER,
}

data class HostedMembersError(
    val kind: HostedMembersErrorKind,
    val message: String,
    val retryableWithSameEventId: Boolean,
)

data class HostedMembersChangedSummary(
    val added: List<String>,
    val removed: List<String>,
)

fun HostedRoomMember.canonicalKey(): String =
    memberId?.takeIf { it.isNotBlank() }
        ?: profile?.takeIf { it.isNotBlank() }
        ?: handle?.takeIf { it.isNotBlank() }
        ?: ""

fun HostedRoomMember.canonicalLabel(): String =
    displayName?.takeIf { it.isNotBlank() }
        ?: profile?.takeIf { it.isNotBlank() }
        ?: handle?.takeIf { it.isNotBlank() }
        ?: memberId?.takeIf { it.isNotBlank() }
        ?: ""

fun HostedRoomMember.canonicalHandle(): String =
    handle?.takeIf { it.isNotBlank() }
        ?: profile?.takeIf { it.isNotBlank() }
        ?: memberId?.takeIf { it.isNotBlank() }
        ?: ""

fun canonicalLocalHostedMember(
    profileName: String,
    displayName: String? = null,
): HostedRoomMember {
    val normalized = profileName.trim()
    val handle = if (normalized == "default") "hermes" else normalized
    val display = displayName?.trim()?.takeIf { it.isNotEmpty() }
    return HostedRoomMember(
        memberId = normalized,
        profile = normalized,
        handle = handle,
        displayName = display,
        target =
            buildJsonObject {
                put("kind", "local")
                put("profile", normalized)
            },
    )
}

fun canonicalLocalHostedMember(profile: ProfileInfo): HostedRoomMember =
    canonicalLocalHostedMember(
        profileName = profile.name,
        displayName = profile.display_name,
    )

/**
 * Builds the live candidate roster for the Manage members editor.
 * Existing room members retain their exact wire descriptors; seatable local profiles join as
 * candidates or handle/ID conflicts; previously picked candidates that drop out of the live roster
 * stay checked as unavailable so Save is blocked rather than silently dropping them.
 */
fun buildHostedMemberCandidates(
    room: HostedRoom,
    leadMemberId: String?,
    profiles: List<ProfileInfo>,
    seatableProfiles: Set<String>?,
    selectedKeys: Set<String>,
    pickedSnapshots: Map<String, HostedMemberCandidate>,
): HostedMemberCandidatesResult {
    val candidates = linkedMapOf<String, HostedMemberCandidate>()
    for (member in room.members) {
        val key = member.canonicalKey()
        if (key.isEmpty()) continue
        candidates[key] =
            HostedMemberCandidate(
                member = member,
                key = key,
                label = member.canonicalLabel(),
                handle = member.canonicalHandle(),
                isPeer = member.isPeer,
                isLead = !leadMemberId.isNullOrBlank() && member.memberId == leadMemberId,
            )
    }

    val seatedLocallyByProfile =
        room.members
            .filter { !it.isPeer && !it.profile.isNullOrBlank() }
            .associate { it.profile!!.trim() to it.canonicalKey() }

    val occupiedIds = room.members.mapNotNull { it.memberId?.lowercase() }.toSet()
    val occupiedHandles = room.members.mapNotNull { it.handle?.lowercase() }.toSet()
    val conflicts = mutableListOf<HostedMemberCandidate>()

    for (profile in profiles) {
        val profileName = profile.name.trim()
        if (profileName.isEmpty()) continue
        val seatedKey = seatedLocallyByProfile[profileName]
        val liveLabel = profile.display_name?.trim()?.takeIf { it.isNotEmpty() } ?: profileName

        if (seatedKey != null) {
            val existing = candidates[seatedKey]
            if (existing != null && existing.member.displayName.isNullOrBlank()) {
                candidates[seatedKey] = existing.copy(label = liveLabel)
            }
        } else if (seatableProfiles != null && profileName in seatableProfiles) {
            val localMember = canonicalLocalHostedMember(profile)
            val key = localMember.canonicalKey()
            val idConflict = localMember.memberId?.lowercase() in occupiedIds
            val handleConflict = localMember.handle?.lowercase() in occupiedHandles
            if (idConflict || handleConflict) {
                conflicts +=
                    HostedMemberCandidate(
                        member = localMember,
                        key = key,
                        label = liveLabel,
                        handle = localMember.canonicalHandle(),
                        isConflict = true,
                    )
            } else if (key !in candidates) {
                candidates[key] =
                    HostedMemberCandidate(
                        member = localMember,
                        key = key,
                        label = liveLabel,
                        handle = localMember.canonicalHandle(),
                    )
            }
        }
    }

    for ((key, pick) in pickedSnapshots) {
        if (key in selectedKeys && key !in candidates) {
            candidates[key] = pick.copy(isUnavailable = true)
        }
    }

    return HostedMemberCandidatesResult(candidates = candidates, conflicts = conflicts)
}

fun validateHostedMembersDraft(
    room: HostedRoom,
    candidates: Map<String, HostedMemberCandidate>,
    selectedKeys: Set<String>,
    roomBusy: Boolean,
    saving: Boolean,
): HostedMembersDraftValidation {
    val selectedEntries = candidates.values.filter { it.key in selectedKeys }
    val selectedMembers = selectedEntries.map { it.member }
    val hasUnavailable = selectedEntries.any { it.isUnavailable }
    val belowMin = selectedMembers.size < HOSTED_ROOM_MIN_MEMBERS
    val aboveMax = selectedMembers.size > HOSTED_ROOM_MAX_MEMBERS
    val changed =
        selectedMembers.size != room.members.size ||
            selectedMembers.zip(room.members).any { (proposed, current) -> proposed != current }
    val canSave =
        !roomBusy && !saving && !hasUnavailable && !belowMin && !aboveMax && changed && room.revision != null
    return HostedMembersDraftValidation(
        selectedMembers = selectedMembers,
        changed = changed,
        hasUnavailable = hasUnavailable,
        belowMin = belowMin,
        aboveMax = aboveMax,
        canSave = canSave,
    )
}

fun classifyHostedMembersError(error: Throwable): HostedMembersError {
    val rpc = error as? HermesWsClient.HermesRpcException
    val dataObj = rpc?.data as? JsonObject
    val reason = (dataObj?.get("reason") as? JsonPrimitive)?.contentOrNull
    val detail = (dataObj?.get("detail") as? JsonPrimitive)?.contentOrNull
    val message = detail ?: error.message ?: "Could not update group members"

    val kind =
        when (reason) {
            "room_membership_busy" -> {
                HostedMembersErrorKind.BUSY
            }

            "room_membership_conflict" -> {
                HostedMembersErrorKind.CONFLICT
            }

            "room_membership_identity" -> {
                HostedMembersErrorKind.IDENTITY
            }

            "room_membership_peer" -> {
                HostedMembersErrorKind.PEER
            }

            "room_membership_lead" -> {
                HostedMembersErrorKind.LEAD
            }

            "runtime_coordination_required" -> {
                HostedMembersErrorKind.DRIVER_UNAVAILABLE
            }

            else -> {
                val lower = message.lowercase()
                when {
                    "room_membership_busy" in lower -> HostedMembersErrorKind.BUSY
                    "room_membership_conflict" in lower -> HostedMembersErrorKind.CONFLICT
                    "room_membership_identity" in lower -> HostedMembersErrorKind.IDENTITY
                    "room_membership_peer" in lower -> HostedMembersErrorKind.PEER
                    "room_membership_lead" in lower -> HostedMembersErrorKind.LEAD
                    "runtime_coordination_required" in lower -> HostedMembersErrorKind.DRIVER_UNAVAILABLE
                    else -> HostedMembersErrorKind.OTHER
                }
            }
        }

    // Deterministic server refusals must not replay the same stale revision/event_id; uncertain failures may retry.
    val retryableWithSameEventId = kind == HostedMembersErrorKind.OTHER && (rpc == null || rpc.code == 0)
    return HostedMembersError(
        kind = kind,
        message = message,
        retryableWithSameEventId = retryableWithSameEventId,
    )
}

fun parseMembersChangedEvent(event: HostedEvent): HostedMembersChangedSummary? {
    if (event.kind != "room.members_changed") return null
    val previousArray = event.payload["previous_members"] as? JsonArray ?: return null
    val nextArray = event.payload["members"] as? JsonArray ?: return null

    fun parseRow(element: JsonObject): Pair<String, String>? {
        val id = (element["member_id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val profile = (element["profile"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val handle = (element["handle"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val display = (element["display_name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val key = id ?: profile ?: handle ?: return null
        val label = display ?: handle ?: profile ?: id ?: key
        return key to label
    }

    val before = linkedMapOf<String, String>()
    previousArray.forEach { el ->
        (el as? JsonObject)?.let(::parseRow)?.let { (k, v) -> before[k] = v }
    }
    val after = linkedMapOf<String, String>()
    nextArray.forEach { el ->
        (el as? JsonObject)?.let(::parseRow)?.let { (k, v) -> after[k] = v }
    }

    val removed = before.filterKeys { it !in after }.values.toList()
    val added = after.filterKeys { it !in before }.values.toList()
    if (added.isEmpty() && removed.isEmpty()) return null
    return HostedMembersChangedSummary(added = added, removed = removed)
}
