package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Live OAuth provider auth-health snapshot (`tui_gateway/methods_provider_auth.py`). */
@Serializable
data class ProviderAuthHealth(
    @SerialName("provider") val provider: String,
    @SerialName("provider_label") val providerLabel: String,
    /** `healthy`, `stale`, or `absent`. */
    @SerialName("status") val status: String,
    @SerialName("cli_command") val cliCommand: String,
    @SerialName("checked_at") val checkedAt: Double,
    @SerialName("reason") val reason: String? = null,
    @SerialName("detail") val detail: String? = null,
    @SerialName("profile") val profile: String? = null,
) {
    val isHealthy: Boolean get() = status == "healthy"
    val isStale: Boolean get() = status == "stale"
}

@Serializable
data class ProviderAuthStatusParams(
    @SerialName("profile") val profile: String? = null,
)

@Serializable
data class ProviderAuthStatusResult(
    @SerialName("providers") val providers: List<ProviderAuthHealth> = emptyList(),
)

@Serializable
data class ProviderAuthRefreshParams(
    @SerialName("provider") val provider: String,
    @SerialName("profile") val profile: String? = null,
)

@Serializable
data class ProviderAuthRefreshResult(
    @SerialName("health") val health: ProviderAuthHealth,
)

internal fun parseProviderAuthHealth(map: Map<*, *>): ProviderAuthHealth? {
    val provider = (map["provider"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val providerLabel = (map["provider_label"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: provider
    val status = (map["status"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val cliCommand = (map["cli_command"] as? String)?.trim().orEmpty()
    val checkedAt = (map["checked_at"] as? Number)?.toDouble() ?: 0.0
    return ProviderAuthHealth(
        provider = provider,
        providerLabel = providerLabel,
        status = status,
        cliCommand = cliCommand,
        checkedAt = checkedAt,
        reason = (map["reason"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
        detail = (map["detail"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
        profile = (map["profile"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
    )
}
