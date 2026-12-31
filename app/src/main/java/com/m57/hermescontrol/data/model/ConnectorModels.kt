package com.m57.hermescontrol.data.model

import com.m57.hermescontrol.util.ConnectorUrlValidator

/**
 * High-level connection status for a connector item.
 * Deliberate precedence: if [connected] is true, status resolves to [CONNECTED]
 * regardless of expired/revoked/stale statuses reported by backend.
 */
enum class ConnectorStatus {
    CONNECTED,
    INITIATED,
    EXPIRED,
    REVOKED,
    FAILED,
    DISCONNECTED,
    UNKNOWN,
    ;

    val isConnected: Boolean get() = this == CONNECTED

    companion object {
        fun from(
            connected: Boolean,
            rawStatus: String?,
        ): ConnectorStatus = from(connected = connected as Boolean?, rawStatus = rawStatus)

        fun from(
            connected: Boolean?,
            rawStatus: String?,
        ): ConnectorStatus {
            if (connected == true) return CONNECTED
            if (connected == false) {
                return when (rawStatus?.lowercase()?.trim()) {
                    "expired" -> EXPIRED
                    "revoked" -> REVOKED
                    "initiated" -> INITIATED
                    "failed", "error" -> FAILED
                    "disconnected" -> DISCONNECTED
                    null, "", "active", "connected", "authorized" -> DISCONNECTED
                    else -> UNKNOWN
                }
            }
            // Missing boolean: "authorized", "active", or "connected" yields effective CONNECTED
            return when (rawStatus?.lowercase()?.trim()) {
                "authorized", "active", "connected" -> CONNECTED
                "expired" -> EXPIRED
                "revoked" -> REVOKED
                "initiated" -> INITIATED
                "failed", "error" -> FAILED
                "disconnected" -> DISCONNECTED
                null, "" -> DISCONNECTED
                else -> UNKNOWN
            }
        }
    }
}

/**
 * Status resulting from a connect/reconnect initiation.
 */
enum class ConnectorConnectStatus {
    ACTIVE,
    INITIATED,
    FAILED,
    UNKNOWN,
    ;

    val isActive: Boolean get() = this == ACTIVE

    companion object {
        fun from(rawStatus: String?): ConnectorConnectStatus =
            when (rawStatus?.lowercase()?.trim()) {
                "active", "connected" -> ACTIVE
                "initiated" -> INITIATED
                "failed", "error" -> FAILED
                null, "" -> UNKNOWN
                else -> UNKNOWN
            }
    }
}

/**
 * Individual connector item returned by `connectors.list`.
 */
data class ConnectorItem(
    val connector: String,
    val name: String = connector,
    val connected: Boolean = false,
    val enabled: Boolean = true,
    val connectionStatus: String? = null,
    val status: ConnectorStatus = ConnectorStatus.from(connected, connectionStatus),
    val connectUrl: String? = null,
) {
    val isConnected: Boolean get() = connected || status.isConnected

    /** Safe validated HTTPS URL, or null if invalid or absent. */
    val safeConnectUrl: String?
        get() = if (ConnectorUrlValidator.isValidHttpsUrl(connectUrl)) connectUrl else null

    override fun toString(): String {
        val redactedUrl = if (connectUrl != null) "[REDACTED]" else "null"
        return "ConnectorItem(" +
            "connector=$connector, " +
            "name=$name, " +
            "connected=$connected, " +
            "enabled=$enabled, " +
            "status=$status, " +
            "connectUrl=$redactedUrl" +
            ")"
    }
}

/**
 * Result of a connect/reconnect action for an individual connector.
 * Instructions from arbitrary backends are intentionally not exposed for UI display.
 */
data class ConnectorConnectItem(
    val connector: String,
    val status: ConnectorConnectStatus,
    val connectUrl: String? = null,
) {
    val isConnectUrlValid: Boolean
        get() = ConnectorUrlValidator.isValidHttpsUrl(connectUrl)

    val safeConnectUrl: String?
        get() = if (isConnectUrlValid) connectUrl else null

    override fun toString(): String {
        val redactedUrl = if (connectUrl != null) "[REDACTED]" else "null"
        return "ConnectorConnectItem(" +
            "connector=$connector, " +
            "status=$status, " +
            "connectUrl=$redactedUrl, " +
            "isConnectUrlValid=$isConnectUrlValid" +
            ")"
    }
}

/**
 * Summary counts returned by `connectors.connect`.
 */
data class ConnectorConnectSummary(
    val total: Int = 0,
    val active: Int = 0,
    val initiated: Int = 0,
    val failed: Int = 0,
)

/**
 * Typed safe connector errors mapped from RPC codes and reasons.
 * Raw exceptions or auth tokens are never exposed.
 */
sealed interface ConnectorError {
    val message: String

    data class InvalidParams(
        override val message: String = "Invalid connector parameters.",
    ) : ConnectorError

    data class NotOwner(
        override val message: String = "Session is not owned by this transport.",
    ) : ConnectorError

    data class Unavailable(
        override val message: String = "Connectors are not available in this session.",
    ) : ConnectorError

    data class UnsupportedRuntime(
        override val message: String = "Connectors must be managed on the session's compute host.",
    ) : ConnectorError

    data class NoPublicAddress(
        override val message: String = "This gateway has no public address a browser on another device can return to.",
    ) : ConnectorError

    data class RequestFailed(
        override val message: String = "Connector request failed. Please try again.",
    ) : ConnectorError

    data class InvalidResponse(
        override val message: String = "Connector service returned an invalid response.",
    ) : ConnectorError

    data class UnsupportedBackend(
        override val message: String = "Connector service is not supported by this backend.",
    ) : ConnectorError

    data class MalformedEnvelope(
        override val message: String = "Malformed response envelope received from gateway.",
    ) : ConnectorError

    data class NetworkError(
        override val message: String = "Failed to communicate with gateway.",
    ) : ConnectorError

    data class Other(
        val code: Int = 0,
        override val message: String = "Connector operation failed.",
    ) : ConnectorError
}

/**
 * Result envelope for `connectors.list`.
 */
sealed interface ConnectorListResult {
    data class Success(
        val available: Boolean,
        val connectors: List<ConnectorItem>,
        val reason: String? = null,
    ) : ConnectorListResult {
        val needsNousAuth: Boolean
            get() = reason == REASON_NEEDS_NOUS_AUTH
    }

    data class Error(
        val error: ConnectorError,
    ) : ConnectorListResult

    fun getOrNull(): List<ConnectorItem>? = (this as? Success)?.connectors

    fun errorOrNull(): ConnectorError? = (this as? Error)?.error

    companion object {
        const val REASON_NEEDS_NOUS_AUTH = "NEEDS_NOUS_AUTH"
    }
}

/**
 * Result envelope for `connectors.connect`.
 */
sealed interface ConnectorConnectResult {
    data class Success(
        val results: List<ConnectorConnectItem>,
        val summary: ConnectorConnectSummary,
    ) : ConnectorConnectResult

    data class Error(
        val error: ConnectorError,
    ) : ConnectorConnectResult

    fun getOrNull(): List<ConnectorConnectItem>? = (this as? Success)?.results

    fun errorOrNull(): ConnectorError? = (this as? Error)?.error
}

/** Account-level connector records exposed outside the chat session lifecycle. */
data class ConnectorAccount(
    val connectionId: String,
    val connector: String,
    val status: String,
    val statusReason: String?,
    val label: String,
    val alias: String?,
    val active: Boolean,
    val createdAt: String,
    val updatedAt: String,
)

data class ConnectorCatalogEntry(
    val slug: String,
    val name: String,
    val description: String,
    val category: String,
)

data class ConnectorTool(
    val slug: String,
    val name: String,
    val description: String,
    val facet: String,
    val deprecated: Boolean,
    val hints: List<String> = emptyList(),
)

data class ConnectorPolicy(
    val revision: String,
    val mode: String,
    val connectors: List<String>,
    val disabledConnectors: List<String>,
    val tools: Map<String, List<String>>,
    val enabledTags: List<String> = emptyList(),
    val disabledTags: List<String> = emptyList(),
    val member: ConnectorPolicy? = null,
    val inherited: List<ConnectorPolicy> = emptyList(),
) {
    fun toolEnabled(
        slug: String,
        tool: ConnectorTool,
    ): Boolean =
        connectorEnabled(slug) && tool.slug !in tools[slug].orEmpty() &&
            disabledTags.none { it in tool.hints } && (enabledTags.isEmpty() || enabledTags.any { it in tool.hints })

    fun connectorEnabled(slug: String): Boolean =
        when (mode) {
            "unrestricted" -> true
            "deny-all" -> false
            "allow" -> slug in connectors
            "deny" -> slug !in disabledConnectors
            else -> false
        }
}

sealed interface AccountConnectorResult<out T> {
    data class Success<T>(
        val value: T,
    ) : AccountConnectorResult<T>

    data class Failure(
        val error: ConnectorError,
    ) : AccountConnectorResult<Nothing>
}
