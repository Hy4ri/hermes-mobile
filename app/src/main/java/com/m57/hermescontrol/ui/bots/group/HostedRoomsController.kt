package com.m57.hermescontrol.ui.bots.group

import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedAttachmentBytes
import com.m57.hermescontrol.data.ws.HostedAttachmentManifestEntry
import com.m57.hermescontrol.data.ws.HostedCapabilities
import com.m57.hermescontrol.data.ws.HostedEvent
import com.m57.hermescontrol.data.ws.HostedRoom
import com.m57.hermescontrol.data.ws.HostedRoomSnapshot
import com.m57.hermescontrol.data.ws.HostedRoomsSource
import com.m57.hermescontrol.data.ws.HostedTask
import com.m57.hermescontrol.data.ws.contract.HostedRoomMemberInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

/** A socket generation is transient; the authenticated connection/profile key owns the room and retry key. */
data class HostedOwner(
    val scopeKey: String,
    val profile: String,
    val generation: Int,
    val connected: Boolean,
)

data class HostedPendingSend(
    val eventId: String,
    val text: String,
    val attachments: List<HostedAttachmentManifestEntry> = emptyList(),
)

/** Unconfirmed save retained only for an explicit retry, never sent during refresh or reconnect. */
data class HostedPendingContextSave(
    val eventId: String,
    val purpose: String,
    val notes: String,
    val routing: String? = null,
    val leadMemberId: String? = null,
)

/** Unconfirmed roster update retained only for an explicit retry of an uncertain failure. */
data class HostedPendingMembersUpdate(
    val eventId: String,
    val expectedRevision: Int,
    val members: List<HostedRoomMemberInput>,
)

data class HostedRoomsState(
    val owner: HostedOwner? = null,
    val capabilities: HostedCapabilities? = null,
    val unsupported: Boolean = false,
    val rooms: List<HostedRoom> = emptyList(),
    val selectedRoomId: String? = null,
    val snapshot: HostedRoomSnapshot? = null,
    val events: List<HostedEvent> = emptyList(),
    val cursor: Long = 0,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val pendingSend: HostedPendingSend? = null,
    val error: String? = null,
    val contextSaving: Boolean = false,
    val contextError: String? = null,
    val pendingContextSave: HostedPendingContextSave? = null,
    val contextSavedEventId: String? = null,
    val membersSaving: Boolean = false,
    val membersError: HostedMembersError? = null,
    val pendingMembersUpdate: HostedPendingMembersUpdate? = null,
    val membersSavedEventId: String? = null,
    val renaming: Boolean = false,
    val stagedAttachments: List<HostedAttachmentManifestEntry> = emptyList(),
    val uploadingAttachment: Boolean = false,
    val downloadingAttachmentIds: Set<String> = emptySet(),
) {
    val writable: Boolean
        get() =
            owner?.connected == true &&
                capabilities?.supported == true &&
                capabilities.driver &&
                snapshot?.driverStatus?.running == true &&
                snapshot.room.disbandedAt == null &&
                error == null &&
                !loading &&
                !busy &&
                !contextSaving &&
                !membersSaving &&
                !renaming

    /** Settings do not require a running discussion driver; the server owns write authorization. */
    val contextWritable: Boolean
        get() =
            owner?.connected == true &&
                capabilities?.supported == true &&
                capabilities.contextSupported &&
                snapshot?.context != null &&
                snapshot.room.roomId == selectedRoomId &&
                snapshot.room.disbandedAt == null &&
                !loading &&
                !busy &&
                !contextSaving &&
                !membersSaving &&
                !renaming

    /** Renaming does not require a running discussion driver; the server owns write authorization. */
    val renameWritable: Boolean
        get() {
            val room = snapshot?.room ?: return false
            return owner?.connected == true &&
                capabilities?.supported == true &&
                capabilities.renameSupported &&
                room.roomId == selectedRoomId &&
                room.disbandedAt == null &&
                !loading &&
                !busy &&
                !contextSaving &&
                !membersSaving &&
                !renaming
        }

    /** Latest discussion_event_id paused at its round cap (room.activity bounded) and still continuable. */
    val pausedDiscussionEventId: String?
        get() = findPausedDiscussionEventId(events)

    /** True when the room has a bounded discussion that can be granted another round budget via groups.continue. */
    val canContinueDiscussion: Boolean
        get() = writable && capabilities?.continueSupported == true && pausedDiscussionEventId != null

    /** True when the room supports uploading attachments and has capacity for another staged attachment. */
    val attachmentsWritable: Boolean
        get() =
            writable &&
                capabilities?.attachmentsSupported == true &&
                !uploadingAttachment &&
                pendingSend == null &&
                stagedAttachments.size < MAX_HOSTED_ATTACHMENTS_PER_MESSAGE

    /** True when the room has no active or pending work that would block a membership edit. */
    val roomIdle: Boolean
        get() =
            !busy &&
                snapshot?.driverStatus?.working != true &&
                snapshot
                    ?.driverStatus
                    ?.pendingActions
                    .orEmpty()
                    .isEmpty()

    /** Roster edits require gateway advertisement, a known revision, and an idle room. */
    val membersWritable: Boolean
        get() {
            val room = snapshot?.room ?: return false
            return owner?.connected == true &&
                capabilities?.supported == true &&
                capabilities.membersUpdateSupported &&
                room.roomId == selectedRoomId &&
                room.disbandedAt == null &&
                room.revision != null &&
                !loading &&
                !contextSaving &&
                !membersSaving &&
                roomIdle
        }
}

/** No legacy sessions, profile metadata writes, or local discussion driver exist on this route. */
class HostedRoomsController(
    private val source: HostedRoomsSource,
    private val ownerProvider: () -> HostedOwner?,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val mutableState = MutableStateFlow(HostedRoomsState())
    val state = mutableState.asStateFlow()
    private val refreshLock = Mutex()
    private var revision = 0L
    private val suppressedMemberActivities = mutableMapOf<String, Set<MemberActivityIdentity>>()

    private data class MemberActivityIdentity(
        val threadId: String?,
        val roundIndex: Int?,
        val startedAt: Double?,
    )

    private fun reconcileMemberActivity(snapshot: HostedRoomSnapshot): HostedRoomSnapshot {
        val driverStatus = snapshot.driverStatus ?: return snapshot
        val memberActivity = driverStatus.memberActivity ?: return snapshot
        if (suppressedMemberActivities.isEmpty()) return snapshot

        // Keep suppression only while those exact old rows remain in a fresh, serialized snapshot.
        // A member can have more than one queued task, so a distinct row must not release older rows.
        suppressedMemberActivities.keys.toList().forEach { memberId ->
            val observed =
                memberActivity
                    .filter { it.memberId == memberId }
                    .map {
                        MemberActivityIdentity(it.threadId, it.roundIndex, it.startedAt)
                    }.toSet()
            val remaining = suppressedMemberActivities.getValue(memberId).intersect(observed)
            if (remaining.isEmpty()) {
                suppressedMemberActivities.remove(memberId)
            } else {
                suppressedMemberActivities[memberId] = remaining
            }
        }
        val reconciledList =
            memberActivity.filter { activity ->
                MemberActivityIdentity(activity.threadId, activity.roundIndex, activity.startedAt) !in
                    suppressedMemberActivities[activity.memberId].orEmpty()
            }

        return snapshot.copy(driverStatus = driverStatus.copy(memberActivity = reconciledList))
    }

    /** Called immediately on authentication/profile/socket changes, even while an RPC is in flight. */
    fun syncOwner() {
        val owner = ownerProvider()
        val old = state.value.owner
        if (old == owner) return
        revision++
        suppressedMemberActivities.clear()
        mutableState.value =
            if (owner == null || old == null || old.scopeKey != owner.scopeKey || old.profile != owner.profile) {
                HostedRoomsState(owner = owner)
            } else {
                state.value.copy(
                    owner = owner,
                    capabilities = null,
                    unsupported = false,
                    snapshot = null,
                    loading = false,
                    busy = false,
                    error = null,
                    contextSaving = false,
                    contextError = null,
                    contextSavedEventId = null,
                    membersSaving = false,
                    membersError = null,
                    pendingMembersUpdate = null,
                    membersSavedEventId = null,
                )
            }
    }

    fun select(roomId: String?) {
        syncOwner()
        if (roomId != null && state.value.rooms.none { it.roomId == roomId }) return
        if (state.value.selectedRoomId == roomId) return
        // Do not silently abandon an unacknowledged submission to select a different room.
        if (state.value.pendingSend != null) return
        revision++
        suppressedMemberActivities.clear()
        mutableState.update {
            it.copy(
                selectedRoomId = roomId,
                snapshot = null,
                events = emptyList(),
                cursor = 0,
                error = null,
                loading = false,
                busy = false,
                contextSaving = false,
                contextError = null,
                pendingContextSave = null,
                contextSavedEventId = null,
                membersSaving = false,
                membersError = null,
                pendingMembersUpdate = null,
                membersSavedEventId = null,
                renaming = false,
                stagedAttachments = emptyList(),
                uploadingAttachment = false,
                downloadingAttachmentIds = emptySet(),
            )
        }
    }

    private fun roomProfile(
        owner: HostedOwner,
        roomId: String,
    ): String =
        state.value.rooms
            .firstOrNull { it.roomId == roomId }
            ?.profile
            ?.takeIf { it.isNotBlank() }
            ?: owner.profile

    private fun owns(
        owner: HostedOwner,
        stamp: Long,
    ): Boolean {
        syncOwner()
        return revision == stamp && state.value.owner == owner && owner.connected
    }

    suspend fun refresh() {
        syncOwner()
        refreshLock.lock()
        syncOwner()
        val owner = state.value.owner
        if (owner?.connected != true) {
            refreshLock.unlock()
            return
        }
        val stamp = revision
        mutableState.update {
            it.copy(
                loading = it.capabilities == null || (it.selectedRoomId != null && it.snapshot == null),
            )
        }
        try {
            var capabilities = state.value.capabilities
            if (capabilities == null || (capabilities.supported && !capabilities.driver)) {
                capabilities = source.capabilities(owner.profile)
                if (!owns(owner, stamp)) return
                mutableState.update {
                    it.copy(
                        capabilities = capabilities,
                        unsupported = !capabilities.supported,
                        error = if (capabilities.supported) it.error else null,
                    )
                }
            }
            if (!capabilities.supported) return
            val roomId = state.value.selectedRoomId
            if (roomId == null) {
                val rooms = mutableListOf<HostedRoom>()
                var offset = 0
                do {
                    val page =
                        if (capabilities.listAllSupported) {
                            source.listAll(owner.profile, offset)
                        } else {
                            source.list(owner.profile, offset)
                        }
                    if (!owns(owner, stamp)) return
                    rooms += page.rooms
                    val next = page.nextOffset
                    require(next == null || next > offset) { "Hosted room list did not advance" }
                    offset = next ?: break
                } while (true)
                mutableState.update { it.copy(rooms = rooms.distinctBy(HostedRoom::roomId)) }
            } else {
                val targetProfile = roomProfile(owner, roomId)
                val rawSnapshot = source.state(targetProfile, roomId)
                if (!owns(owner, stamp)) return
                require(rawSnapshot.room.roomId == roomId) { "Hosted room identity mismatch" }
                val snapshot = reconcileMemberActivity(rawSnapshot)
                mutableState.update { it.copy(snapshot = snapshot) }
                do {
                    val before = state.value.cursor
                    val page = source.log(targetProfile, roomId, before, capabilities.maxLogLimit.coerceIn(1, 100))
                    if (!owns(owner, stamp)) return
                    // Validate the entire page before publishing it. Never hide a missing event behind a later cursor.
                    var expected = before + 1
                    for (event in page.events) {
                        require(
                            event.roomId == roomId && event.seq == expected,
                        ) { "Hosted room replay sequence mismatch" }
                        expected++
                    }
                    require(
                        page.cursor == expected - 1 && page.latestSeq >= page.cursor,
                    ) { "Invalid hosted replay cursor" }
                    require(!page.hasMore || page.cursor > before) { "Hosted room replay did not advance" }
                    mutableState.update {
                        val events = it.events + page.events
                        val pending = it.pendingSend
                        val confirmed =
                            pending != null && events.any { event -> event.eventId == wireEventId(pending.eventId) }
                        it.copy(events = events, cursor = page.cursor, pendingSend = if (confirmed) null else pending)
                    }
                } while (page.hasMore)
            }
            if (owns(owner, stamp)) mutableState.update { it.copy(error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (owns(owner, stamp)) {
                mutableState.update {
                    val clearedSnapshot =
                        it.snapshot?.let { snapshot ->
                            val driverStatus = snapshot.driverStatus
                            if (driverStatus?.memberActivity != null) {
                                snapshot.copy(driverStatus = driverStatus.copy(memberActivity = null))
                            } else {
                                snapshot
                            }
                        }
                    if (e is HermesWsClient.HermesRpcException && e.code == -32601 && it.capabilities == null) {
                        it.copy(unsupported = true, snapshot = clearedSnapshot)
                    } else {
                        it.copy(error = e.message ?: "Hosted room request failed", snapshot = clearedSnapshot)
                    }
                }
            }
        } finally {
            if (owns(owner, stamp)) mutableState.update { it.copy(loading = false) }
            refreshLock.unlock()
        }
    }

    /** Each intended save gets a fresh id; omitted routing stays omitted, not copied from a stale snapshot. */
    suspend fun saveContext(
        purpose: String,
        notes: String,
        routing: String? = null,
        leadMemberId: String? = null,
    ) {
        syncOwner()
        val current = state.value
        if (!current.contextWritable) return
        try {
            require(routing == null || routing in setOf("everyone", "lead")) { "Invalid hosted room routing" }
            require(routing != null || leadMemberId == null) { "Select routing when changing the lead" }
            if (routing == "lead") {
                require(
                    !leadMemberId.isNullOrBlank() &&
                        current.snapshot?.room?.members.orEmpty().any {
                            it.memberId == leadMemberId
                        },
                ) { "The lead must be a member of this hosted room" }
            }
        } catch (e: IllegalArgumentException) {
            mutableState.update { it.copy(contextError = e.message) }
            return
        }
        val pending =
            HostedPendingContextSave(
                eventId = newId(),
                purpose = purpose,
                notes = notes,
                routing = routing,
                leadMemberId = if (routing == "everyone") "" else leadMemberId,
            )
        submitContextSave(pending)
    }

    /** An uncertain save is retried only by the user, with the exact original identity and payload. */
    suspend fun retryContextSave() {
        syncOwner()
        val current = state.value
        if (!current.contextWritable) return
        val pending = current.pendingContextSave ?: return
        // Do not revalidate the roster: an already accepted id can be retried after its lead was removed.
        submitContextSave(pending)
    }

    private suspend fun submitContextSave(pending: HostedPendingContextSave) {
        val owner = state.value.owner ?: return
        val roomId = state.value.selectedRoomId ?: return
        val stamp = revision
        var locked = false
        var confirmed = false
        mutableState.update { it.copy(contextSaving = true, contextError = null, pendingContextSave = pending) }
        try {
            // A refresh started before this save must finish before its ACK can update the snapshot.
            refreshLock.lock()
            locked = true
            if (!owns(owner, stamp) || !state.value.copy(contextSaving = false).contextWritable) return
            val receipt =
                source.context(
                    profile = roomProfile(owner, roomId),
                    roomId = roomId,
                    eventId = pending.eventId,
                    purpose = pending.purpose,
                    notes = pending.notes,
                    routing = pending.routing,
                    leadMemberId = pending.leadMemberId,
                )
            if (!owns(owner, stamp)) return
            require(
                receipt.event.roomId == roomId &&
                    receipt.event.eventId == pending.eventId &&
                    receipt.event.kind == "room.context_set",
            ) { "Hosted room context receipt identity mismatch" }
            mutableState.update {
                it.copy(
                    snapshot = it.snapshot?.copy(context = receipt.context),
                    pendingContextSave = null,
                    contextSavedEventId = pending.eventId,
                    contextError = null,
                )
            }
            confirmed = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (owns(owner, stamp)) {
                mutableState.update { it.copy(contextError = e.message ?: "Hosted room settings save failed") }
            }
        } finally {
            if (owns(owner, stamp)) mutableState.update { it.copy(contextSaving = false) }
            if (locked) refreshLock.unlock()
        }
        if (confirmed && owns(owner, stamp)) refresh()
    }

    /** Each intended roster edit gets a fresh event id and checks expected_revision on the server. */
    suspend fun saveMembers(
        expectedRevision: Int,
        members: List<HostedRoomMemberInput>,
    ) {
        syncOwner()
        val current = state.value
        if (!current.membersWritable) return
        val pending =
            HostedPendingMembersUpdate(
                eventId = newId(),
                expectedRevision = expectedRevision,
                members = members,
            )
        submitMembersUpdate(pending)
    }

    /** Retries an uncertain roster update with its exact original event id and payload. */
    suspend fun retryMembersSave() {
        syncOwner()
        val current = state.value
        if (!current.membersWritable) return
        val pending = current.pendingMembersUpdate ?: return
        submitMembersUpdate(pending)
    }

    private suspend fun submitMembersUpdate(pending: HostedPendingMembersUpdate) {
        val owner = state.value.owner ?: return
        val roomId = state.value.selectedRoomId ?: return
        val stamp = revision
        var locked = false
        var confirmed = false
        mutableState.update {
            it.copy(
                membersSaving = true,
                membersError = null,
                pendingMembersUpdate = pending,
            )
        }
        try {
            refreshLock.lock()
            locked = true
            if (!owns(owner, stamp) || !state.value.copy(membersSaving = false).membersWritable) return
            val receipt =
                source.updateMembers(
                    profile = roomProfile(owner, roomId),
                    roomId = roomId,
                    eventId = pending.eventId,
                    expectedRevision = pending.expectedRevision,
                    members = pending.members,
                )
            if (!owns(owner, stamp)) return
            require(receipt.room.roomId == roomId) {
                "Hosted room members receipt room mismatch"
            }
            val updatedRoom = receipt.room
            mutableState.update { current ->
                current.copy(
                    rooms =
                        current.rooms.map {
                            if (it.roomId == roomId) {
                                updatedRoom.copy(profile = updatedRoom.profile ?: it.profile)
                            } else {
                                it
                            }
                        },
                    snapshot = current.snapshot?.copy(room = updatedRoom),
                    pendingMembersUpdate = null,
                    membersSavedEventId = pending.eventId,
                    membersError = null,
                )
            }
            confirmed = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (owns(owner, stamp)) {
                val classified = classifyHostedMembersError(e)
                mutableState.update {
                    it.copy(
                        membersError = classified,
                        pendingMembersUpdate = if (classified.retryableWithSameEventId) pending else null,
                    )
                }
            }
        } finally {
            if (owns(owner, stamp)) mutableState.update { it.copy(membersSaving = false) }
            if (locked) refreshLock.unlock()
        }
        if (confirmed && owns(owner, stamp)) refresh()
    }

    suspend fun send(text: String) {
        val attachments = state.value.stagedAttachments
        if ((text.isBlank() && attachments.isEmpty()) || state.value.pendingSend != null) return
        mutate { owner, roomId ->
            val pending = HostedPendingSend(newId(), text, attachments)
            mutableState.update { it.copy(pendingSend = pending) }
            source.send(roomProfile(owner, roomId), roomId, pending.eventId, pending.text, pending.attachments)
            mutableState.update {
                if (it.owner == owner) {
                    it.copy(pendingSend = null, stagedAttachments = emptyList())
                } else {
                    it
                }
            }
        }
    }

    /** Only explicit user action retransmits an uncertain send, always with its original id and payload. */
    suspend fun retryPendingSend() {
        val pending = state.value.pendingSend ?: return
        mutate { owner, roomId ->
            source.send(roomProfile(owner, roomId), roomId, pending.eventId, pending.text, pending.attachments)
            mutableState.update {
                if (it.owner == owner) {
                    it.copy(pendingSend = null, stagedAttachments = emptyList())
                } else {
                    it
                }
            }
        }
    }

    /**
     * The user's explicit withdrawal of an unconfirmed send. This forgets only the local delivery attempt:
     * it sends nothing and cancels no room work, and a message the gateway already accepted stays in the log.
     * It works while disconnected because forgetting a local copy needs no server round trip.
     */
    fun cancelPendingSend() {
        syncOwner()
        if (state.value.pendingSend == null) return
        mutableState.update { it.copy(pendingSend = null) }
    }

    suspend fun stop() = mutate { owner, roomId -> source.stop(roomProfile(owner, roomId), roomId, newId()) }

    suspend fun continueDiscussion() {
        val discussionEventId = state.value.pausedDiscussionEventId ?: return
        if (!state.value.canContinueDiscussion) return
        mutate { owner, roomId ->
            source.continueDiscussion(roomProfile(owner, roomId), roomId, discussionEventId)
        }
    }

    suspend fun rename(newName: String): Result<Unit> {
        syncOwner()
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return Result.failure(IllegalArgumentException("Room name cannot be empty"))
        val current = state.value
        if (!current.renameWritable) return Result.failure(IllegalStateException("Room rename is unavailable"))
        val owner = requireNotNull(current.owner)
        val roomId = current.selectedRoomId ?: return Result.failure(IllegalStateException("No room selected"))
        val stamp = revision
        var locked = false
        var confirmed = false
        mutableState.update { it.copy(renaming = true, error = null) }
        val result =
            try {
                refreshLock.lock()
                locked = true
                if (!owns(owner, stamp) || !state.value.copy(renaming = false).renameWritable) {
                    return Result.failure(IllegalStateException("The hosted room connection changed"))
                }
                val receipt =
                    source.rename(
                        profile = roomProfile(owner, roomId),
                        roomId = roomId,
                        eventId = newId(),
                        name = trimmed,
                    )
                if (!owns(owner, stamp)) {
                    return Result.failure(IllegalStateException("The hosted room connection changed"))
                }
                require(receipt.room.roomId == roomId) { "Hosted room rename receipt room mismatch" }
                val updatedRoom = receipt.room
                mutableState.update { state ->
                    state.copy(
                        rooms =
                            state.rooms.map {
                                if (it.roomId == roomId) {
                                    updatedRoom.copy(profile = updatedRoom.profile ?: it.profile)
                                } else {
                                    it
                                }
                            },
                        snapshot = state.snapshot?.copy(room = updatedRoom),
                        error = null,
                    )
                }
                confirmed = true
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                if (owns(owner, stamp)) mutableState.update { it.copy(renaming = false) }
                if (locked) refreshLock.unlock()
            }
        if (confirmed && owns(owner, stamp)) refresh()
        return result
    }

    suspend fun uploadAttachment(
        name: String,
        mime: String?,
        bytes: ByteArray,
    ): Result<HostedAttachmentManifestEntry> {
        syncOwner()
        val current = state.value
        if (!current.attachmentsWritable) {
            return Result.failure(IllegalStateException("Attachments are unavailable"))
        }
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Attachment is empty"))
        }
        if (bytes.size > MAX_HOSTED_ATTACHMENT_BYTES) {
            return Result.failure(IllegalArgumentException("Attachment exceeds 15 MB limit"))
        }
        val existingBytes = current.stagedAttachments.sumOf { it.size }
        if (existingBytes + bytes.size > MAX_HOSTED_MESSAGE_ATTACHMENT_BYTES) {
            return Result.failure(IllegalArgumentException("Attachments exceed 25 MB per-message limit"))
        }
        val owner = requireNotNull(current.owner)
        val roomId = current.selectedRoomId ?: return Result.failure(IllegalStateException("No room selected"))
        val stamp = revision
        val (kind, resolvedMime) = classifyHostedAttachment(bytes, mime)
        val safeName = name.trim().ifBlank { "attachment" }.take(255)
        mutableState.update { it.copy(uploadingAttachment = true, error = null) }
        return try {
            val encoded = Base64.getEncoder().encodeToString(bytes)
            val receipt =
                source.uploadAttachment(
                    profile = roomProfile(owner, roomId),
                    roomId = roomId,
                    uploadId = newId(),
                    kind = kind,
                    name = safeName,
                    mime = resolvedMime,
                    dataBase64 = encoded,
                )
            if (!owns(owner, stamp)) {
                Result.failure(IllegalStateException("The hosted room connection changed"))
            } else {
                val entry = receipt.toManifestEntry()
                mutableState.update { state ->
                    if (state.stagedAttachments.any { it.attachmentId == entry.attachmentId }) {
                        state
                    } else {
                        state.copy(stagedAttachments = state.stagedAttachments + entry)
                    }
                }
                Result.success(entry)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (owns(owner, stamp)) {
                mutableState.update { it.copy(error = e.message ?: "Attachment upload failed") }
            }
            Result.failure(e)
        } finally {
            if (owns(owner, stamp)) mutableState.update { it.copy(uploadingAttachment = false) }
        }
    }

    fun removeStagedAttachment(attachmentId: String) {
        mutableState.update { state ->
            state.copy(stagedAttachments = state.stagedAttachments.filterNot { it.attachmentId == attachmentId })
        }
    }

    suspend fun downloadAttachment(
        eventId: String,
        attachmentId: String,
    ): Result<HostedAttachmentBytes> {
        syncOwner()
        val current = state.value
        val owner = current.owner
        val roomId = current.selectedRoomId
        if (owner?.connected != true || roomId == null || current.capabilities?.attachmentsSupported != true) {
            return Result.failure(IllegalStateException("Attachment download is unavailable"))
        }
        val stamp = revision
        mutableState.update { it.copy(downloadingAttachmentIds = it.downloadingAttachmentIds + attachmentId) }
        return try {
            val bytes =
                source.downloadAttachment(
                    profile = roomProfile(owner, roomId),
                    roomId = roomId,
                    eventId = eventId,
                    attachmentId = attachmentId,
                )
            if (!owns(owner, stamp)) {
                Result.failure(IllegalStateException("The hosted room connection changed"))
            } else {
                Result.success(bytes)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (owns(owner, stamp)) {
                mutableState.update { it.copy(error = e.message ?: "Attachment download failed") }
            }
            Result.failure(e)
        } finally {
            if (owns(owner, stamp)) {
                mutableState.update { it.copy(downloadingAttachmentIds = it.downloadingAttachmentIds - attachmentId) }
            }
        }
    }

    suspend fun retry(task: HostedTask) {
        syncOwner()
        val current = state.value
        if (!current.writable) return
        val currentPending =
            current.snapshot
                ?.driverStatus
                ?.pendingActions
                .orEmpty()
        if (task.kind != "retry" || task !in currentPending) {
            mutableState.update { it.copy(error = "Hosted retry action is no longer available") }
            return
        }
        revision++
        val oldActivity =
            current.snapshot?.driverStatus?.memberActivity.orEmpty().filter {
                it.memberId == task.memberId
            }
        if (oldActivity.isNotEmpty()) {
            suppressedMemberActivities[task.memberId] =
                oldActivity
                    .map {
                        MemberActivityIdentity(it.threadId, it.roundIndex, it.startedAt)
                    }.toSet()
        }
        mutableState.update { state ->
            val snapshot = state.snapshot ?: return@update state
            val driverStatus = snapshot.driverStatus ?: return@update state
            val activity = driverStatus.memberActivity ?: return@update state
            val filteredActivity = activity.filterNot { it.memberId == task.memberId }
            state.copy(
                snapshot =
                    snapshot.copy(
                        driverStatus = driverStatus.copy(memberActivity = filteredActivity),
                    ),
            )
        }
        mutate { owner, roomId ->
            source.retry(roomProfile(owner, roomId), roomId, task)
        }
    }

    suspend fun approve(
        task: HostedTask,
        choice: String,
    ) = mutate { owner, roomId ->
        require(
            task.kind == "approval" &&
                task in
                state.value.snapshot
                    ?.driverStatus
                    ?.pendingActions
                    .orEmpty(),
        )
        require(choice in task.approval?.choices.orEmpty() && choice in setOf("once", "deny"))
        val requestId = requireNotNull(task.requestId).also { require(it.isNotBlank()) }
        source.approve(roomProfile(owner, roomId), roomId, task, requestId, choice)
    }

    private suspend fun mutate(block: suspend (HostedOwner, String) -> Unit) {
        syncOwner()
        val current = state.value
        if (!current.writable) return
        val owner = requireNotNull(current.owner)
        val roomId = current.selectedRoomId ?: return
        val stamp = revision
        var completed = false
        mutableState.update { it.copy(busy = true, error = null) }
        try {
            if (!owns(owner, stamp)) return
            block(owner, roomId)
            completed = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (owns(owner, stamp)) mutableState.update { it.copy(error = e.message ?: "Hosted room request failed") }
        } finally {
            if (owns(owner, stamp)) mutableState.update { it.copy(busy = false) }
        }
        if (completed && owns(owner, stamp)) refresh()
    }

    private fun wireEventId(id: String): String =
        "user:" +
            MessageDigest
                .getInstance("SHA-256")
                .digest(id.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
}

internal const val MAX_HOSTED_ATTACHMENTS_PER_MESSAGE = 8
internal const val MAX_HOSTED_ATTACHMENT_BYTES = 15_000_000
internal const val MAX_HOSTED_MESSAGE_ATTACHMENT_BYTES = 25_000_000

/**
 * Mirrors gateway `hosted_room_router.paused_discussion`: returns the latest `discussion_event_id`
 * whose latest `room.activity` outcome is `bounded` (after any prior `room.continued`) and which
 * has not been fenced by a subsequent `room.stop_requested`, `room.members_changed`, or newer
 * `message.user` on the same `thread_id`.
 */
internal fun findPausedDiscussionEventId(events: List<HostedEvent>): String? {
    val boundedByDiscussion = linkedMapOf<String, HostedEvent>()
    for (event in events) {
        val discussionId = (event.payload["discussion_event_id"] as? JsonPrimitive)?.contentOrNull ?: continue
        when (event.kind) {
            "room.continued" -> {
                boundedByDiscussion.remove(discussionId)
            }

            "room.activity" -> {
                val status = (event.payload["status"] as? JsonPrimitive)?.contentOrNull
                if (status == "bounded") {
                    boundedByDiscussion[discussionId] = event
                } else {
                    boundedByDiscussion.remove(discussionId)
                }
            }
        }
    }
    val candidate = boundedByDiscussion.entries.lastOrNull() ?: return null
    val discussionId = candidate.key
    val boundedEvent = candidate.value
    val threadId = (boundedEvent.payload["thread_id"] as? JsonPrimitive)?.contentOrNull
    val sourceSeq = events.firstOrNull { it.eventId == discussionId }?.seq ?: boundedEvent.seq
    val fenced =
        events.any { event ->
            event.seq > sourceSeq &&
                (
                    event.kind == "room.stop_requested" ||
                        event.kind == "room.members_changed" ||
                        (
                            event.kind == "message.user" &&
                                (event.payload["thread_id"] as? JsonPrimitive)?.contentOrNull == threadId
                        )
                )
        }
    return if (fenced) null else discussionId
}

/**
 * Classifies attachment bytes into gateway `(kind, mime)` matching `hosted_room_attachments._sniff_known_mime`.
 * For images, the gateway requires the declared MIME to match the sniffed magic bytes.
 */
internal fun classifyHostedAttachment(
    bytes: ByteArray,
    declaredMime: String?,
): Pair<String, String> {
    val sniffed = sniffHostedMime(bytes)
    return when {
        sniffed.startsWith("image/") -> {
            "image" to sniffed
        }

        sniffed == "application/pdf" -> {
            "pdf" to "application/pdf"
        }

        else -> {
            val clean =
                declaredMime
                    ?.trim()
                    ?.lowercase()
                    ?.takeIf { it.contains("/") && !it.startsWith("image/") && it.length <= 127 }
            "file" to (clean ?: sniffed)
        }
    }
}

private fun sniffHostedMime(bytes: ByteArray): String =
    when {
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte() -> "image/png"

        bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() -> "image/jpeg"

        bytes.size >= 6 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte() &&
            (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
            bytes[5] == 'a'.code.toByte() -> "image/gif"

        bytes.size >= 2 &&
            bytes[0] == 'B'.code.toByte() &&
            bytes[1] == 'M'.code.toByte() -> "image/bmp"

        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte() -> "image/webp"

        bytes.size >= 5 &&
            bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[4] == '-'.code.toByte() -> "application/pdf"

        else -> "application/octet-stream"
    }
