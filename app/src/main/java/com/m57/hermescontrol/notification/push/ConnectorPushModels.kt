package com.m57.hermescontrol.notification.push

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Response from `GET /api/plugins/hermes-mobile-app-connector/setup`.
 */
@Serializable
data class ConnectorSetupResponse(
    @SerialName("protocol_version") val protocolVersion: Int = 0,
    @SerialName("plugin_version") val pluginVersion: String = "",
    val state: String = "",
    val profiles: List<String> = emptyList(),
)

/**
 * Response from `GET` / `DELETE /api/plugins/hermes-mobile-app-connector/pair`.
 */
@Serializable
data class ConnectorPairStatusResponse(
    val paired: Boolean = false,
    @SerialName("install_id") val installId: String? = null,
    @SerialName("relay_url") val relayUrl: String? = null,
    val source: String? = null,
    @SerialName("notifications_ready") val notificationsReady: Boolean = false,
)

/**
 * Request body for `POST /api/plugins/hermes-mobile-app-connector/pair`.
 */
@Serializable
data class ConnectorPairRequest(
    @SerialName("relay_url") val relayUrl: String,
    @SerialName("install_key") val installKey: String? = null,
)

/**
 * Response from `POST /api/plugins/hermes-mobile-app-connector/pair`.
 * Contains secret key material (`install_key`, `preview_key`); never log this object.
 */
@Serializable
data class ConnectorPairResponse(
    @SerialName("install_key") val installKey: String,
    @SerialName("install_id") val installId: String,
    @SerialName("preview_key") val previewKey: String,
    @SerialName("relay_url") val relayUrl: String,
    val source: String? = null,
    @SerialName("notifications_ready") val notificationsReady: Boolean = false,
)

/**
 * Outer push envelope posted by `hermes-mobile-app-connector` to `POST {relay}/notify`
 * and forwarded verbatim to the paired device over UnifiedPush.
 */
@Serializable
data class ConnectorPushEnvelope(
    val title: String = "Hermes Agent",
    val body: String = "New activity. Open Hermes Agent to view.",
    val kind: String = "delivery",
    @SerialName("thread_id") val threadId: String? = null,
    val hermes: ConnectorPushPublicHermes = ConnectorPushPublicHermes(),
)

@Serializable
data class ConnectorPushPublicHermes(
    @SerialName("session_id") val sessionId: String? = null,
    val source: String? = null,
    @SerialName("is_subagent") val isSubagent: Boolean = false,
    @SerialName("desktop_active") val desktopActive: Boolean? = null,
    val sealed: ConnectorSealedBox? = null,
    @SerialName("event_id") val eventId: String? = null,
    @SerialName("private_preview_unavailable") val privatePreviewUnavailable: Boolean = false,
)

@Serializable
data class ConnectorSealedBox(
    val v: Int = 0,
    val data: String = "",
)

/**
 * Decrypted AES-256-GCM payload from [ConnectorSealedBox].
 */
@Serializable
data class SealedConnectorPreview(
    val title: String = "Hermes Agent",
    val subtitle: String = "",
    val body: String = "",
    @SerialName("thread_id") val threadId: String = "",
    val hermes: SealedConnectorHermesMeta = SealedConnectorHermesMeta(),
    @SerialName("issued_at") val issuedAt: Long = 0L,
)

@Serializable
data class SealedConnectorHermesMeta(
    val profile: String? = null,
    @SerialName("profile_name") val profileName: String? = null,
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("session_key") val sessionKey: String? = null,
    val kind: String? = null,
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("question_id") val questionId: String? = null,
    @SerialName("answer_mode") val answerMode: String? = null,
    val platform: String? = null,
    val source: String? = null,
)

/**
 * Encrypted local pairing record scoped strictly to one (gateway connection, baseUrl, Hermes profile).
 * Bound to [notificationEnrollment] so logout, profile removal, endpoint edit, or token rotation
 * immediately invalidates stale deliveries.
 */
@Serializable
data class ConnectorPushEnrollment(
    val scopeKey: String,
    val connectionProfileId: String,
    val baseUrl: String,
    val activeProfileId: String,
    val notificationEnrollment: String,
    val relayUrl: String,
    val installId: String,
    val installKey: String,
    val previewKeyBase64: String,
    val unifiedPushInstance: String,
    val unifiedPushEndpoint: String? = null,
    val relayRegistered: Boolean = false,
    val source: String? = null,
    val pairedAtMs: Long = 0L,
)
