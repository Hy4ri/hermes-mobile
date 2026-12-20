package com.m57.hermescontrol.data.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * OAuth provider catalog entry returned by `GET /api/providers/oauth`.
 *
 * Wire schema (hermes_cli/web_server.py `list_oauth_providers`, ~:8415):
 *   id, name, flow ("pkce" | "device_code" | "external"), cli_command,
 *   docs_url, disconnect_hint, disconnect_command, disconnectable, status.
 *
 * `expires_at` / `last_refresh` come back as an ISO string or a numeric epoch depending on the
 * credential source, so they decode through [LenientStringSerializer].
 */
@Serializable
data class OAuthProvider(
    val id: String,
    val name: String,
    val flow: String,
    @SerialName("cli_command") val cliCommand: String = "",
    @SerialName("docs_url") val docsUrl: String? = null,
    @SerialName("disconnect_hint") val disconnectHint: String? = null,
    @SerialName("disconnect_command") val disconnectCommand: String? = null,
    val disconnectable: Boolean = true,
    val status: OAuthProviderStatus = OAuthProviderStatus(),
    /** Install sentence for an external CLI that resolves nowhere on the gateway host. */
    @SerialName("cli_missing") val cliMissing: String? = null,
    /** Present when the gateway can run the external CLI's own sign-in in-app (`oauth_cli_login`). */
    @SerialName("cli_login") val cliLogin: OAuthCliLogin? = null,
)

/** `cli_login.accounts` is true when the provider profile can pool more than one login. */
@Serializable
data class OAuthCliLogin(
    val accounts: Boolean = false,
)

val OAuthProvider.isCliLoginCapable: Boolean
    get() = cliLogin != null

@Serializable
data class OAuthProviderStatus(
    @SerialName("logged_in") val loggedIn: Boolean = false,
    /** For external-process providers: whether a login actually exists (absent on older payloads). */
    @SerialName("auth_verified") val authVerified: Boolean? = null,
    val source: String? = null,
    @SerialName("source_label") val sourceLabel: String? = null,
    @SerialName("token_preview") val tokenPreview: String? = null,
    @SerialName("expires_at")
    @Serializable(with = LenientStringSerializer::class)
    val expiresAt: String? = null,
    @SerialName("has_refresh_token") val hasRefreshToken: Boolean? = null,
    @SerialName("last_refresh")
    @Serializable(with = LenientStringSerializer::class)
    val lastRefresh: String? = null,
    val error: String? = null,
) {
    /** `logged_in` is structural for external CLIs; `auth_verified == false` means signed out. */
    val isEffectivelyLoggedIn: Boolean
        get() = loggedIn && authVerified != false

    /**
     * Parses [expiresAt] (ISO-8601 or numeric epoch seconds/millis) and returns whole days left
     * when at or below [warningDays] (0 when expired), or null when unset / outside the window.
     */
    fun daysUntilExpiryWithin(
        warningDays: Long = 7L,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Int? {
        val raw = expiresAt?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val expiryMs =
            raw.toDoubleOrNull()?.let { numeric ->
                if (numeric < 10_000_000_000.0) (numeric * 1000.0).toLong() else numeric.toLong()
            } ?: runCatching {
                java.time.Instant
                    .parse(raw)
                    .toEpochMilli()
            }.getOrNull()
                ?: return null
        val diffMs = expiryMs - nowEpochMs
        if (diffMs <= 0L) return 0
        val dayMs = 86_400_000L
        val daysLeft = (diffMs + dayMs - 1L) / dayMs
        return if (daysLeft <= warningDays) daysLeft.toInt() else null
    }
}

@Serializable
data class OAuthProvidersResponse(
    val providers: List<OAuthProvider> = emptyList(),
)

/**
 * `POST /api/providers/oauth/{provider_id}/start`
 *
 * Discriminated by `flow`:
 *   - pkce:         { session_id, flow:"pkce", auth_url, expires_in }
 *   - device_code:  { session_id, flow:"device_code", user_code,
 *                     verification_url, expires_in, poll_interval }
 *
 * `expires_in` is an int (seconds). We keep the union fields nullable so a
 * single model parses both shapes.
 */
@Serializable
data class OAuthStartResponse(
    @SerialName("session_id") val sessionId: String = "",
    val flow: String = "",
    @SerialName("auth_url") val authUrl: String? = null,
    @SerialName("user_code") val userCode: String? = null,
    @SerialName("verification_url") val verificationUrl: String? = null,
    @SerialName("expires_in") val expiresIn: Int? = null,
    @SerialName("poll_interval") val pollInterval: Int? = null,
    /** `cli_login` flows only: the account being signed in (`primary`, `new`, or a pool entry id). */
    val account: String? = null,
)

/** `POST /api/providers/oauth/{provider_id}/start` body: `new` adds a pooled account, an entry id re-signs-in. */
@Serializable
data class OAuthStartRequest(
    val account: String? = null,
)

@Serializable
data class OAuthSubmitRequest(
    @SerialName("session_id") val sessionId: String,
    val code: String,
)

/** `POST /api/providers/oauth/{provider_id}/submit` */
@Serializable
data class OAuthSubmitResponse(
    val ok: Boolean = false,
    val status: String? = null,
    val message: String? = null,
)

/**
 * `GET /api/providers/oauth/{provider_id}/poll/{session_id}`
 *
 * `expires_at` is a float epoch (web_server.py `time.time()`), kept as Double?.
 */
@Serializable
data class OAuthPollResponse(
    @SerialName("session_id") val sessionId: String = "",
    val status: String = "pending",
    @SerialName("error_message") val errorMessage: String? = null,
    @SerialName("expires_at") val expiresAt: Double? = null,
    // `cli_login` relay fields: the sign-in URL/session the CLI published plus its latest prompt line.
    val account: String? = null,
    @SerialName("auth_url") val authUrl: String? = null,
    @SerialName("callback_url") val callbackUrl: String? = null,
    @SerialName("cli_message") val cliMessage: String? = null,
    @SerialName("entry_id") val entryId: String? = null,
)

/** One pooled account row from `GET /api/providers/oauth/{provider_id}/accounts`. */
@Serializable
data class OAuthCliAccount(
    val id: String,
    val label: String? = null,
    val state: String? = null,
    @SerialName("reset_at") val resetAt: Double? = null,
    @SerialName("can_sign_in") val canSignIn: Boolean = false,
)

@Serializable
data class OAuthCliAccountsResponse(
    val provider: String = "",
    val accounts: List<OAuthCliAccount> = emptyList(),
)

@Serializable
data class OAuthRemoveAccountResponse(
    val ok: Boolean = false,
    val provider: String = "",
)

/** `DELETE /api/providers/oauth/sessions/{session_id}` */
@Serializable
data class OAuthCancelResponse(
    val ok: Boolean = false,
    @SerialName("session_id") val sessionId: String? = null,
    val message: String? = null,
)

/** Decodes a JSON string or number (e.g. epoch millis) into its string form; null stays null. */
@OptIn(ExperimentalSerializationApi::class)
object LenientStringSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("LenientString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String? {
        if (decoder is JsonDecoder) {
            val element = decoder.decodeJsonElement()
            return if (element is JsonPrimitive && element !is JsonNull) element.content else null
        }
        return decoder.decodeString()
    }

    override fun serialize(
        encoder: Encoder,
        value: String?,
    ) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value)
    }
}
