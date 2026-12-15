package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.ws.contract.HostedApproveParams
import com.m57.hermescontrol.data.ws.contract.HostedAttachmentDownloadParams
import com.m57.hermescontrol.data.ws.contract.HostedAttachmentUploadParams
import com.m57.hermescontrol.data.ws.contract.HostedCapabilitiesParams
import com.m57.hermescontrol.data.ws.contract.HostedContextParams
import com.m57.hermescontrol.data.ws.contract.HostedContinueParams
import com.m57.hermescontrol.data.ws.contract.HostedCreateParams
import com.m57.hermescontrol.data.ws.contract.HostedDisbandParams
import com.m57.hermescontrol.data.ws.contract.HostedListParams
import com.m57.hermescontrol.data.ws.contract.HostedLogParams
import com.m57.hermescontrol.data.ws.contract.HostedMembersUpdateParams
import com.m57.hermescontrol.data.ws.contract.HostedRenameParams
import com.m57.hermescontrol.data.ws.contract.HostedRetryParams
import com.m57.hermescontrol.data.ws.contract.HostedRoomMemberInput
import com.m57.hermescontrol.data.ws.contract.HostedSendParams
import com.m57.hermescontrol.data.ws.contract.HostedStateParams
import com.m57.hermescontrol.data.ws.contract.HostedStopParams
import com.m57.hermescontrol.data.ws.contract.ProfilesListParams
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put

/**
 * Default caller for hosted rooms probing with suppressErrorEvent = true.
 * Guards against queuing RPCs while offline so offline calls immediately fail fast.
 */
object HostedRoomsRpcCaller : TypedRpcCaller {
    override suspend fun <P, R> call(
        method: RpcMethod<P, R>,
        params: P,
    ): R {
        if (HermesWsClient.connectionStatus.value != ConnectionStatus.CONNECTED) {
            throw HermesWsClient.HermesRpcException("WebSocket not connected")
        }
        return HermesWsClient.call(method, params, suppressErrorEvent = true)
    }
}

/** Transport operations for hosted rooms (board #416). */
interface HostedRoomsSource {
    suspend fun capabilities(profile: String): HostedCapabilities

    suspend fun list(
        profile: String,
        offset: Int = 0,
    ): HostedRoomList

    suspend fun listAll(
        profile: String,
        offset: Int = 0,
    ): HostedRoomList = list(profile, offset)

    suspend fun state(
        profile: String,
        roomId: String,
    ): HostedRoomSnapshot

    suspend fun context(
        profile: String,
        roomId: String,
        eventId: String,
        purpose: String,
        notes: String,
        routing: String? = null,
        leadMemberId: String? = null,
    ): HostedContextReceipt

    suspend fun log(
        profile: String,
        roomId: String,
        sinceSeq: Long,
        limit: Int,
    ): HostedLogPage

    suspend fun send(
        profile: String,
        roomId: String,
        eventId: String,
        text: String,
    )

    suspend fun send(
        profile: String,
        roomId: String,
        eventId: String,
        text: String,
        attachments: List<HostedAttachmentManifestEntry>,
    ) = send(profile, roomId, eventId, text)

    suspend fun stop(
        profile: String,
        roomId: String,
        cancelId: String,
    )

    suspend fun retry(
        profile: String,
        roomId: String,
        task: HostedTask,
    )

    suspend fun approve(
        profile: String,
        roomId: String,
        task: HostedTask,
        requestId: String,
        choice: String,
    )

    suspend fun updateMembers(
        profile: String,
        roomId: String,
        eventId: String,
        expectedRevision: Int,
        members: List<HostedRoomMemberInput>,
    ): HostedMembersUpdateReceipt =
        throw UnsupportedOperationException("groups.members.update is not supported by this source")

    suspend fun create(
        profile: String,
        roomId: String,
        name: String,
        members: List<HostedRoomMemberInput>,
    ): HostedCreateReceipt = throw UnsupportedOperationException("groups.create is not supported by this source")

    suspend fun disband(
        profile: String,
        roomId: String,
        cancelId: String? = null,
    ): HostedDisbandReceipt = throw UnsupportedOperationException("groups.disband is not supported by this source")

    suspend fun rename(
        profile: String,
        roomId: String,
        eventId: String,
        name: String,
    ): HostedRenameReceipt = throw UnsupportedOperationException("groups.rename is not supported by this source")

    suspend fun continueDiscussion(
        profile: String,
        roomId: String,
        discussionEventId: String,
    ): HostedContinueReceipt = throw UnsupportedOperationException("groups.continue is not supported by this source")

    suspend fun uploadAttachment(
        profile: String,
        roomId: String,
        uploadId: String,
        kind: String,
        name: String,
        mime: String,
        dataBase64: String,
    ): HostedAttachmentReceipt =
        throw UnsupportedOperationException("groups.attachment.upload is not supported by this source")

    suspend fun downloadAttachment(
        profile: String,
        roomId: String,
        eventId: String,
        attachmentId: String,
    ): HostedAttachmentBytes =
        throw UnsupportedOperationException("groups.attachment.download is not supported by this source")

    suspend fun listProfiles(): List<ProfileInfo> = emptyList()
}

class HermesHostedRoomsSource(
    private val caller: TypedRpcCaller = HostedRoomsRpcCaller,
) : HostedRoomsSource {
    override suspend fun capabilities(profile: String): HostedCapabilities =
        try {
            val wire = caller.call(RpcMethods.GROUPS_CAPABILITIES, HostedCapabilitiesParams(profile = profile))
            val protocolValid = wire.protocolVersion == 2
            val hasRequiredMethods = REQUIRED_METHODS.all { it in wire.methods }
            val hasRequiredFeatures = REQUIRED_FEATURES.all { it in wire.features }
            val hasValidLimit = wire.maxLogLimit > 0
            val supported = protocolValid && hasRequiredMethods && hasRequiredFeatures && hasValidLimit
            HostedCapabilities(
                supported = supported,
                driver = wire.driver,
                maxLogLimit = wire.maxLogLimit,
                contextSupported = RpcMethods.GROUPS_CONTEXT.name in wire.methods,
                membersUpdateSupported = RpcMethods.GROUPS_MEMBERS_UPDATE.name in wire.methods,
                createSupported = RpcMethods.GROUPS_CREATE.name in wire.methods,
                disbandSupported = RpcMethods.GROUPS_DISBAND.name in wire.methods,
                renameSupported = RpcMethods.GROUPS_RENAME.name in wire.methods,
                continueSupported = RpcMethods.GROUPS_CONTINUE.name in wire.methods,
                attachmentsSupported =
                    RpcMethods.GROUPS_ATTACHMENT_UPLOAD.name in wire.methods &&
                        RpcMethods.GROUPS_ATTACHMENT_DOWNLOAD.name in wire.methods,
                listAllSupported = RpcMethods.GROUPS_LIST_ALL.name in wire.methods,
                seatableProfiles = wire.seatableProfiles,
                idempotentSendSupported = IDEMPOTENT_SEND_FEATURE in wire.features,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: HermesWsClient.HermesRpcException) {
            if (e.code == -32601) {
                HostedCapabilities(
                    supported = false,
                    driver = false,
                    maxLogLimit = 0,
                )
            } else {
                throw e
            }
        }

    override suspend fun list(
        profile: String,
        offset: Int,
    ): HostedRoomList = caller.call(RpcMethods.GROUPS_LIST, HostedListParams(profile = profile, offset = offset))

    override suspend fun listAll(
        profile: String,
        offset: Int,
    ): HostedRoomList = caller.call(RpcMethods.GROUPS_LIST_ALL, HostedListParams(profile = profile, offset = offset))

    override suspend fun state(
        profile: String,
        roomId: String,
    ): HostedRoomSnapshot = caller.call(RpcMethods.GROUPS_STATE, HostedStateParams(profile = profile, roomId = roomId))

    override suspend fun context(
        profile: String,
        roomId: String,
        eventId: String,
        purpose: String,
        notes: String,
        routing: String?,
        leadMemberId: String?,
    ): HostedContextReceipt =
        caller.call(
            RpcMethods.GROUPS_CONTEXT,
            HostedContextParams(
                profile = profile,
                roomId = roomId,
                eventId = eventId,
                purpose = purpose,
                notes = notes,
                routing = routing,
                leadMemberId = leadMemberId,
            ),
        )

    override suspend fun log(
        profile: String,
        roomId: String,
        sinceSeq: Long,
        limit: Int,
    ): HostedLogPage =
        caller.call(
            RpcMethods.GROUPS_LOG,
            HostedLogParams(profile = profile, roomId = roomId, sinceSeq = sinceSeq, limit = limit),
        )

    override suspend fun send(
        profile: String,
        roomId: String,
        eventId: String,
        text: String,
    ) {
        send(profile, roomId, eventId, text, emptyList())
    }

    override suspend fun send(
        profile: String,
        roomId: String,
        eventId: String,
        text: String,
        attachments: List<HostedAttachmentManifestEntry>,
    ) {
        val payload =
            buildJsonObject {
                put("text", text)
                if (attachments.isNotEmpty()) {
                    put(
                        "attachments",
                        JsonArray(
                            attachments.map { entry ->
                                buildJsonObject {
                                    put("attachment_id", entry.attachmentId)
                                    put("kind", entry.kind)
                                    put("name", entry.name)
                                    put("size", entry.size)
                                    put("mime", entry.mime)
                                }
                            },
                        ),
                    )
                }
            }
        val receipt =
            caller.call(
                RpcMethods.GROUPS_SEND,
                HostedSendParams(profile = profile, roomId = roomId, eventId = eventId, payload = payload),
            )
        if (!receipt.accepted) {
            throw HermesWsClient.HermesRpcException("Send rejected by hosted room")
        }
    }

    override suspend fun stop(
        profile: String,
        roomId: String,
        cancelId: String,
    ) {
        caller.call(
            RpcMethods.GROUPS_STOP,
            HostedStopParams(profile = profile, roomId = roomId, cancelId = cancelId),
        )
    }

    override suspend fun retry(
        profile: String,
        roomId: String,
        task: HostedTask,
    ) {
        val receipt =
            caller.call(
                RpcMethods.GROUPS_RETRY,
                HostedRetryParams(
                    profile = profile,
                    roomId = roomId,
                    taskId = task.taskId,
                    memberId = task.memberId.takeIf { it.isNotEmpty() },
                    executionGeneration = task.executionGeneration,
                ),
            )
        if (!receipt.retried) {
            throw HermesWsClient.HermesRpcException("Retry rejected by hosted room")
        }
    }

    override suspend fun approve(
        profile: String,
        roomId: String,
        task: HostedTask,
        requestId: String,
        choice: String,
    ) {
        val receipt =
            caller.call(
                RpcMethods.GROUPS_APPROVE,
                HostedApproveParams(
                    profile = profile,
                    roomId = roomId,
                    memberId = task.memberId,
                    taskId = task.taskId,
                    executionGeneration = task.executionGeneration,
                    choice = choice,
                    requestId = requestId,
                ),
            )
        if (!receipt.approved) {
            throw HermesWsClient.HermesRpcException("Approval rejected by hosted room")
        }
    }

    override suspend fun updateMembers(
        profile: String,
        roomId: String,
        eventId: String,
        expectedRevision: Int,
        members: List<HostedRoomMemberInput>,
    ): HostedMembersUpdateReceipt =
        caller.call(
            RpcMethods.GROUPS_MEMBERS_UPDATE,
            HostedMembersUpdateParams(
                profile = profile,
                roomId = roomId,
                eventId = eventId,
                expectedRevision = expectedRevision,
                members = members,
            ),
        )

    override suspend fun create(
        profile: String,
        roomId: String,
        name: String,
        members: List<HostedRoomMemberInput>,
    ): HostedCreateReceipt =
        caller.call(
            RpcMethods.GROUPS_CREATE,
            HostedCreateParams(
                profile = profile,
                roomId = roomId,
                name = name,
                members = members,
            ),
        )

    override suspend fun disband(
        profile: String,
        roomId: String,
        cancelId: String?,
    ): HostedDisbandReceipt =
        caller.call(
            RpcMethods.GROUPS_DISBAND,
            HostedDisbandParams(
                profile = profile,
                roomId = roomId,
                cancelId = cancelId,
            ),
        )

    override suspend fun rename(
        profile: String,
        roomId: String,
        eventId: String,
        name: String,
    ): HostedRenameReceipt =
        caller.call(
            RpcMethods.GROUPS_RENAME,
            HostedRenameParams(
                profile = profile,
                roomId = roomId,
                eventId = eventId,
                name = name,
            ),
        )

    override suspend fun continueDiscussion(
        profile: String,
        roomId: String,
        discussionEventId: String,
    ): HostedContinueReceipt =
        caller.call(
            RpcMethods.GROUPS_CONTINUE,
            HostedContinueParams(
                profile = profile,
                roomId = roomId,
                discussionEventId = discussionEventId,
            ),
        )

    override suspend fun uploadAttachment(
        profile: String,
        roomId: String,
        uploadId: String,
        kind: String,
        name: String,
        mime: String,
        dataBase64: String,
    ): HostedAttachmentReceipt =
        caller.call(
            RpcMethods.GROUPS_ATTACHMENT_UPLOAD,
            HostedAttachmentUploadParams(
                profile = profile,
                roomId = roomId,
                uploadId = uploadId,
                kind = kind,
                name = name,
                mime = mime,
                dataBase64 = dataBase64,
            ),
        )

    override suspend fun downloadAttachment(
        profile: String,
        roomId: String,
        eventId: String,
        attachmentId: String,
    ): HostedAttachmentBytes =
        caller.call(
            RpcMethods.GROUPS_ATTACHMENT_DOWNLOAD,
            HostedAttachmentDownloadParams(
                profile = profile,
                roomId = roomId,
                eventId = eventId,
                attachmentId = attachmentId,
            ),
        )

    override suspend fun listProfiles(): List<ProfileInfo> {
        val json = caller.call(RpcMethods.PROFILES_LIST, ProfilesListParams)
        if (json is JsonNull) return emptyList()
        return OkHttpProvider.json
            .decodeFromJsonElement<ProfilesResponse>(json)
            .profiles
            .orEmpty()
    }

    companion object {
        val REQUIRED_METHODS =
            setOf(
                RpcMethods.GROUPS_CAPABILITIES.name,
                RpcMethods.GROUPS_LIST.name,
                RpcMethods.GROUPS_STATE.name,
                RpcMethods.GROUPS_SEND.name,
                RpcMethods.GROUPS_LOG.name,
                RpcMethods.GROUPS_STOP.name,
                RpcMethods.GROUPS_RETRY.name,
                RpcMethods.GROUPS_APPROVE.name,
            )

        const val IDEMPOTENT_SEND_FEATURE = "idempotent_send"

        val REQUIRED_FEATURES =
            setOf(
                "monotonic_log",
                "room_identity",
            )
    }
}
