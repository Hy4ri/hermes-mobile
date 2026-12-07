package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Folded post-upgrade handshake (`client.hello`) params.
 *
 * Sent as the client's first frame once `gateway.ready` advertises
 * `resumed_handshake: true`. Schema forbids extra keys (`additionalProperties: false`),
 * so `client.hello` MUST NOT be added to `WsMethods.PROFILE_SCOPED_METHODS`; per-session
 * profiles ride in [sessionProfiles] instead.
 */
@Serializable
data class ClientHelloParams(
    val capabilities: ClientCapabilitiesParams? = null,
    @SerialName("replay_epoch") val replayEpoch: String? = null,
    val watermarks: Map<String, Int> = emptyMap(),
    @SerialName("session_epochs") val sessionEpochs: Map<String, String> = emptyMap(),
    @SerialName("session_profiles") val sessionProfiles: Map<String, String> = emptyMap(),
)

/**
 * One session's replay window inside [SessionResumedResult.perSessionReplay].
 * Tolerant reader: every field nullable/defaulted.
 */
@Serializable
data class SessionReplaySnapshot(
    @SerialName("session_id") val sessionId: String = "",
    val events: List<JsonElement>? = null,
    @SerialName("latest_seq") val latestSeq: Int? = null,
    @SerialName("last_sequence") val lastSequence: Int? = null,
    val epoch: String? = null,
    @SerialName("replay_epoch") val replayEpoch: String? = null,
    val truncated: Boolean? = null,
    @SerialName("snapshot_required") val snapshotRequired: Boolean? = null,
    val count: Int? = null,
    @SerialName("open_requests") val openRequests: List<JsonElement>? = null,
    val error: String? = null,
)

/**
 * Answer to `client.hello`: capabilities, skin identity, every watermarked session's
 * replay window, and the deduped union of still-open server→client requests.
 */
@Serializable
data class SessionResumedResult(
    @SerialName("capabilities_result") val capabilitiesResult: JsonObject? = null,
    @SerialName("skin_etag") val skinEtag: String = "",
    @SerialName("per_session_replay") val perSessionReplay: List<SessionReplaySnapshot> = emptyList(),
    @SerialName("open_requests") val openRequests: List<JsonElement> = emptyList(),
)
