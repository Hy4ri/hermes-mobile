package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Params for `groups.capabilities`. Explicit [profile] string parameter. */
@Serializable
data class HostedCapabilitiesParams(
    @SerialName("profile") val profile: String,
)

/** Params for `groups.list`. Explicit [profile] string parameter. */
@Serializable
data class HostedListParams(
    @SerialName("profile") val profile: String,
    @SerialName("offset") val offset: Int = 0,
    @SerialName("limit") val limit: Int? = null,
    @SerialName("include_disbanded") val includeDisbanded: Boolean? = null,
)

/** Params for `groups.state`. Explicit [profile] string parameter. */
@Serializable
data class HostedStateParams(
    @SerialName("profile") val profile: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("include_disbanded") val includeDisbanded: Boolean? = null,
)

/** Params for `groups.log`. Explicit [profile] string parameter. */
@Serializable
data class HostedLogParams(
    @SerialName("profile") val profile: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("since_seq") val sinceSeq: Long = 0L,
    @SerialName("limit") val limit: Int = 100,
    @SerialName("include_disbanded") val includeDisbanded: Boolean? = null,
)

/** Params for `groups.send`. Appends a user message idempotently. */
@Serializable
data class HostedSendParams(
    @SerialName("profile") val profile: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("payload") val payload: JsonObject,
)

/** Params for `groups.stop`. Durably cancels queued or running work for a hosted room. */
@Serializable
data class HostedStopParams(
    @SerialName("profile") val profile: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("cancel_id") val cancelId: String,
)

/** Params for `groups.retry`. Retries one indeterminate room task. */
@Serializable
data class HostedRetryParams(
    @SerialName("profile") val profile: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("task_id") val taskId: String,
    @SerialName("member_id") val memberId: String? = null,
    @SerialName("execution_generation") val executionGeneration: Int? = null,
)

/** Params for `groups.approve`. Resolves one exact approval for a room task. */
@Serializable
data class HostedApproveParams(
    @SerialName("profile") val profile: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("member_id") val memberId: String,
    @SerialName("task_id") val taskId: String,
    @SerialName("execution_generation") val executionGeneration: Int,
    @SerialName("choice") val choice: String,
    @SerialName("request_id") val requestId: String,
)

/** Null routing fields are omitted to preserve the server's current routing atomically. */
@Serializable
data class HostedContextParams(
    @SerialName("profile") val profile: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("purpose") val purpose: String,
    @SerialName("notes") val notes: String,
    @SerialName("routing") val routing: String? = null,
    @SerialName("lead_member_id") val leadMemberId: String? = null,
)

/** One proposed roster row for `groups.members.update`. */
@Serializable
data class HostedRoomMemberInput(
    @SerialName("member_id") val memberId: String? = null,
    @SerialName("profile") val profile: String? = null,
    @SerialName("handle") val handle: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("target") val target: JsonObject? = null,
)

/** Params for `groups.members.update`. Replaces the local roster of an idle hosted room idempotently. */
@Serializable
data class HostedMembersUpdateParams(
    @SerialName("profile") val profile: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("expected_revision") val expectedRevision: Int,
    @SerialName("members") val members: List<HostedRoomMemberInput>,
)

/** Params for `groups.create`. Creates a hosted room idempotently on this gateway. */
@Serializable
data class HostedCreateParams(
    @SerialName("profile") val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("name") val name: String,
    @SerialName("members") val members: List<HostedRoomMemberInput>,
)

/** Params for `groups.disband`. Permanently tombstones a hosted room id. */
@Serializable
data class HostedDisbandParams(
    @SerialName("profile") val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("cancel_id") val cancelId: String? = null,
)

/** Params for `groups.rename`. Renames one hosted room atomically with its replay event. */
@Serializable
data class HostedRenameParams(
    @SerialName("profile") val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("name") val name: String,
)

/** Params for `groups.continue`. Grants a bounded discussion one more round budget. */
@Serializable
data class HostedContinueParams(
    @SerialName("profile") val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("discussion_event_id") val discussionEventId: String,
)

/** Params for `groups.attachment.upload`. Stores one attachment idempotently for a later groups.send manifest. */
@Serializable
data class HostedAttachmentUploadParams(
    @SerialName("profile") val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("upload_id") val uploadId: String,
    @SerialName("kind") val kind: String,
    @SerialName("name") val name: String,
    @SerialName("mime") val mime: String,
    @SerialName("data_base64") val dataBase64: String,
)

/** Params for `groups.attachment.download`. Reads one committed attachment for a live room viewer. */
@Serializable
data class HostedAttachmentDownloadParams(
    @SerialName("profile") val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("attachment_id") val attachmentId: String,
)
