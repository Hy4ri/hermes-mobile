package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** #1556: session workspace and profile jointly own the available completion catalog. */
@Serializable
data class CommandsCatalogParams(
    @SerialName("session_id") val sessionId: String? = null,
    val profile: String? = null,
)

/** `arg` is sent whenever non-null, including an empty string, exactly like the old map payload. */
@Serializable
data class CommandDispatchParams(
    @SerialName("name") val name: String,
    @SerialName("arg") val arg: String? = null,
    @SerialName("session_id") val sessionId: String? = null,
)

/** One media file for a side agent (`prompt.btw`, `slash.exec`) in `prompt.submit`'s attachment shape. */
@Serializable
data class SideAttachment(
    @SerialName("path") val path: String,
    @SerialName("mime") val mime: String,
)

@Serializable
data class SlashExecParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("command") val command: String,
    @SerialName("attachments") val attachments: List<SideAttachment>? = null,
)

/** `data_url` carries the bytes for an uploaded file; `path` is for gateway-visible files. */
@Serializable
data class FileAttachParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("path") val path: String? = null,
    @SerialName("data_url") val dataUrl: String? = null,
    @SerialName("name") val name: String? = null,
)

/** `path` must be gateway-visible: the gateway references the image where it is. */
@Serializable
data class ImageAttachParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("path") val path: String,
)

/** The mobile client always sends the payload as `content_base64`; the `data` alias is not modelled. */
@Serializable
data class ImageAttachBytesParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("content_base64") val contentBase64: String? = null,
    @SerialName("filename") val filename: String? = null,
    @SerialName("ext") val ext: String? = null,
)

/** Drops a queued image or audio/video clip before a turn takes it. `path` is the one its attach reply named. */
@Serializable
data class ImageDetachParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("path") val path: String,
)

/** `path` must be gateway-visible: the gateway queues the audio/video file for the next turn. */
@Serializable
data class MediaAttachParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("path") val path: String,
)

/** The mobile client always sends the payload as `content_base64`; the `data` alias is not modelled. */
@Serializable
data class MediaAttachBytesParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("content_base64") val contentBase64: String? = null,
    @SerialName("filename") val filename: String? = null,
    @SerialName("ext") val ext: String? = null,
)

/**
 * Direct `session.mutate` request for canonical authority operations (such as `rewind`, #2055).
 * `request_id`, `expected_revision`, and `expected_generation` are populated and retained by
 * [com.m57.hermescontrol.data.ws.SessionMutations.prepare] on the authority route.
 */
@Serializable
data class SessionMutateParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("operation") val operation: String,
    @SerialName("payload") val payload: JsonObject = JsonObject(emptyMap()),
    @SerialName("request_id") val requestId: String = "",
    @SerialName("expected_revision") val expectedRevision: Int = 0,
    @SerialName("expected_generation") val expectedGeneration: Int? = null,
)

/** Canonical `/bg` prompt dispatch (`prompt.background`, #2058). */
@Serializable
data class PromptBackgroundParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("text") val text: String,
    @SerialName("profile") val profile: String? = null,
)

/** Canonical `/reload mcp` dispatch (`reload.mcp`, #2058). */
@Serializable
data class ReloadMcpParams(
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("confirm") val confirm: Boolean? = null,
    @SerialName("always") val always: Boolean? = null,
)

/** Canonical `/reload skills` dispatch (`skills.reload`, #2058). */
@Serializable
data class SkillsReloadParams(
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("profile") val profile: String? = null,
)

/** Canonical `/rollback` checkpoint listing (`rollback.list`, #2058). */
@Serializable
data class RollbackListParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("profile") val profile: String? = null,
)

/** Canonical `/rollback diff <hash>` (`rollback.diff`, #2058). */
@Serializable
data class RollbackDiffParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("hash") val hash: String,
    @SerialName("profile") val profile: String? = null,
)

/** Canonical `/rollback <hash>` restore (`rollback.restore`, #2058). */
@Serializable
data class RollbackRestoreParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("hash") val hash: String,
    @SerialName("file_path") val filePath: String? = null,
    @SerialName("profile") val profile: String? = null,
)

/** Canonical `/agents pause|resume` delegation toggle (`delegation.pause`, #2058). */
@Serializable
data class DelegationPauseParams(
    @SerialName("paused") val paused: Boolean? = null,
    @SerialName("profile") val profile: String? = null,
)
