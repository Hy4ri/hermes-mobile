package com.m57.hermescontrol.data.ws.contract

import com.m57.hermescontrol.data.model.SessionMessage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SessionCreateParams(
    @SerialName("source") val source: String? = null,
    @SerialName("profile") val profile: String? = null,
    @SerialName("title") val title: String? = null,
    @SerialName("hidden") val hidden: Boolean? = null,
    @SerialName("cwd") val cwd: String? = null,
    @SerialName("cwd_explicit") val cwdExplicit: Boolean? = null,
    // A model picked in a new-chat draft is set when the session is created, as on Desktop.
    @SerialName("model") val model: String? = null,
    @SerialName("provider") val provider: String? = null,
    // Reasoning and fast mode picked in a draft. These are the legacy names. For a gateway with
    // a session authority, RpcChannel renames them to `reasoning` and `service_tier`.
    @SerialName("reasoning_effort") val reasoningEffort: String? = null,
    @SerialName("fast") val fast: Boolean? = null,
)

/**
 * The `source` this client declares for every session it mints or resumes.
 *
 * Mobile presents the desktop surface, so it claims `"desktop"` on BOTH `session.create` and
 * `session.resume`. The gateway resolves an omitted `source` from the host environment
 * (`_resolve_session_source`), which on a headless backend is `"tui"`; a resumed runtime then
 * reads as a surface switch and loses the `desktop_ui` toolset (#1450). One constant so the
 * create and resume call sites cannot drift apart again.
 *
 * The session-authority gateway accepts only creation labels on `session.create`; there the
 * Desktop surface is `"gui"` (stored as `"desktop"`). A create it refuses for `source` is sent
 * again once with [GUI_CREATE_SOURCE], and that host keeps the label (#1711, `RpcChannel`).
 */
const val DESKTOP_SESSION_SOURCE = "desktop"

/** The gateway's `session.create` label for the Desktop surface (`session_policy.SURFACES`). */
const val GUI_CREATE_SOURCE = "gui"

/** `prompt.submit` surface for turns delegated from a Live Voice call. */
const val VOICE_LIVE_SURFACE = "voice-live"

@Serializable
data class SessionResumeParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("source") val source: String? = null,
    @SerialName("omit_messages") val omitMessages: Boolean? = null,
    @SerialName("profile") val profile: String? = null,
)

@Serializable
data class PromptSubmitParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("text") val text: String,
    @SerialName("queued") val queued: Boolean? = null,
    @SerialName("clarify_batch") val clarifyBatch: Boolean? = null,
    val attachments: List<PromptImageRef>? = null,
    @SerialName("submission_id") val submissionId: String? = null,
    @SerialName("surface") val surface: String? = null,
    @SerialName("voice_context") val voiceContext: String? = null,
    @SerialName("voice_turn") val voiceTurn: Boolean? = null,
    @SerialName("goal_resume") val goalResume: String? = null,
    @SerialName("reply_to") val replyTo: com.m57.hermescontrol.data.model.ReplyToTarget? = null,
)

/** A staged gateway image, bound to this turn only on the session-authority route. */
@Serializable
data class PromptImageRef(
    val path: String,
    val mime: String,
)

// tolerant readers: all nullable with null defaults, only fields callers read
@Serializable
data class SessionCreateResult(
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("stored_session_id") val storedSessionId: String? = null,
)

@Serializable
data class SessionResumeResult(
    @SerialName("session_id") val sessionId: String? = null,
    val messages: List<SessionMessage>? = null,
    val info: kotlinx.serialization.json.JsonElement? = null,
)

@Serializable
data class PromptSubmitResult(
    val status: String? = null,
    @SerialName("voice_stopped") val voiceStopped: Boolean? = null,
    @SerialName("admission_id") val admissionId: String? = null,
)
