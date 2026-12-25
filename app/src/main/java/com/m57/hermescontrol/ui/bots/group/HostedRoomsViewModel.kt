package com.m57.hermescontrol.ui.bots.group

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesHostedRoomsSource
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedAttachmentBytes
import com.m57.hermescontrol.data.ws.HostedAttachmentManifestEntry
import com.m57.hermescontrol.data.ws.HostedRoomSnapshot
import com.m57.hermescontrol.data.ws.HostedRoomsSource
import com.m57.hermescontrol.data.ws.HostedTask
import com.m57.hermescontrol.data.ws.contract.HostedRoomMemberInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class HostedMembersEditorLoad(
    val snapshot: HostedRoomSnapshot,
    val seatableProfiles: Set<String>?,
    val profiles: List<ProfileInfo>,
    val profilesLoadFailed: Boolean = false,
)

class HostedRoomsViewModel : ViewModel() {
    private val source: HostedRoomsSource = HermesHostedRoomsSource()
    private val controller =
        HostedRoomsController(source, ownerProvider = {
            AuthManager.currentDataScope()?.let {
                HostedOwner(
                    scopeKey = it.inMemoryKey(),
                    profile = it.activeProfileId,
                    generation = HermesWsClient.connectionGeneration,
                    connected = HermesWsClient.connectionStatus.value == ConnectionStatus.CONNECTED,
                )
            }
        })
    val state = controller.state

    suspend fun refresh() = controller.refresh()

    fun syncOwner() = controller.syncOwner()

    /** Every opening reads fresh server state and rejects completion for a different owner or room. */
    suspend fun loadContext(
        owner: HostedOwner,
        roomId: String,
    ): Result<HostedRoomSnapshot> =
        contextResult {
            requireContextScope(owner, roomId)
            controller.refresh()
            requireContextScope(owner, roomId)
            val current = state.value
            check(current.error == null) { current.error.orEmpty() }
            check(current.capabilities?.contextSupported == true) { "Room settings are unavailable" }
            requireNotNull(current.snapshot).also {
                check(it.room.roomId == roomId && it.context != null) { "Room settings are unavailable" }
            }
        }

    suspend fun saveContext(
        owner: HostedOwner,
        roomId: String,
        purpose: String,
        notes: String,
        routing: String?,
        leadMemberId: String?,
        retry: Boolean,
    ): Result<Unit> =
        contextResult {
            requireContextScope(owner, roomId)
            check(state.value.contextWritable) { "Room settings are not writable" }
            val previousReceipt = state.value.contextSavedEventId
            val pending = state.value.pendingContextSave
            if (
                retry &&
                pending != null &&
                pending.purpose == purpose &&
                pending.notes == notes &&
                pending.routing == routing &&
                pending.leadMemberId == leadMemberId
            ) {
                controller.retryContextSave()
            } else {
                controller.saveContext(purpose, notes, routing, leadMemberId)
            }
            requireContextScope(owner, roomId)
            check(state.value.contextSavedEventId != previousReceipt) {
                state.value.contextError ?: "Room settings save was not confirmed"
            }
        }

    /** Loads fresh room state, capabilities, and local profiles for the Manage members editor. */
    suspend fun loadMembersEditor(
        owner: HostedOwner,
        roomId: String,
    ): Result<HostedMembersEditorLoad> =
        contextResult {
            requireContextScope(owner, roomId)
            controller.refresh()
            requireContextScope(owner, roomId)
            val current = state.value
            check(current.error == null) { current.error.orEmpty() }
            val capabilities = current.capabilities
            check(capabilities?.membersUpdateSupported == true) { "Manage members is unavailable" }
            val snapshot =
                requireNotNull(current.snapshot).also {
                    check(it.room.roomId == roomId && it.room.revision != null) { "Manage members is unavailable" }
                }
            val seatable = capabilities.seatableProfiles?.toSet()
            var profilesLoadFailed = seatable == null
            val profiles =
                try {
                    source.listProfiles()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    profilesLoadFailed = true
                    emptyList()
                }
            requireContextScope(owner, roomId)
            HostedMembersEditorLoad(
                snapshot = snapshot,
                seatableProfiles = seatable,
                profiles = profiles,
                profilesLoadFailed = profilesLoadFailed,
            )
        }

    suspend fun saveMembers(
        owner: HostedOwner,
        roomId: String,
        expectedRevision: Int,
        members: List<HostedRoomMemberInput>,
        retry: Boolean,
    ): Result<Unit> =
        contextResult {
            requireContextScope(owner, roomId)
            check(state.value.membersWritable) {
                if (!state.value.roomIdle) {
                    "Wait for the group chat to finish before editing members"
                } else {
                    "Group members cannot be edited right now"
                }
            }
            val previousReceipt = state.value.membersSavedEventId
            val pending = state.value.pendingMembersUpdate
            if (
                retry &&
                pending != null &&
                pending.expectedRevision == expectedRevision &&
                pending.members == members
            ) {
                controller.retryMembersSave()
            } else {
                controller.saveMembers(expectedRevision = expectedRevision, members = members)
            }
            requireContextScope(owner, roomId)
            check(state.value.membersSavedEventId != previousReceipt) {
                state.value.membersError?.message ?: "Member update was not confirmed"
            }
        }

    private fun requireContextScope(
        owner: HostedOwner,
        roomId: String,
    ) {
        controller.syncOwner()
        check(state.value.owner == owner && owner.connected && state.value.selectedRoomId == roomId) {
            "The hosted room connection changed"
        }
    }

    private suspend fun <T> contextResult(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    fun select(roomId: String?) {
        controller.select(roomId)
        viewModelScope.launch { controller.refresh() }
    }

    fun send(text: String) {
        viewModelScope.launch { controller.send(text) }
    }

    fun retrySend() {
        viewModelScope.launch { controller.retryPendingSend() }
    }

    fun cancelPendingSend() {
        controller.cancelPendingSend()
    }

    fun stop() {
        viewModelScope.launch { controller.stop() }
    }

    fun retry(task: HostedTask) {
        viewModelScope.launch { controller.retry(task) }
    }

    fun approve(
        task: HostedTask,
        choice: String,
    ) {
        viewModelScope.launch { controller.approve(task, choice) }
    }

    fun continueDiscussion() {
        viewModelScope.launch { controller.continueDiscussion() }
    }

    suspend fun renameRoom(
        owner: HostedOwner,
        roomId: String,
        newName: String,
    ): Result<Unit> =
        contextResult {
            requireContextScope(owner, roomId)
            controller.rename(newName).getOrThrow()
        }

    suspend fun uploadAttachment(
        name: String,
        mime: String?,
        bytes: ByteArray,
    ): Result<HostedAttachmentManifestEntry> = controller.uploadAttachment(name, mime, bytes)

    fun removeStagedAttachment(attachmentId: String) {
        controller.removeStagedAttachment(attachmentId)
    }

    suspend fun downloadAttachment(
        eventId: String,
        attachmentId: String,
    ): Result<HostedAttachmentBytes> = controller.downloadAttachment(eventId, attachmentId)
}
