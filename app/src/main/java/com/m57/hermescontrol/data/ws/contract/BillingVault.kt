package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data object EmptyParams

@Serializable
data class SubscriptionPreviewParams(
    @SerialName("subscription_type_id") val subscriptionTypeId: String? = null,
)

@Serializable
data class SubscriptionChangeParams(
    @SerialName("subscription_type_id") val subscriptionTypeId: String? = null,
    @SerialName("cancel") val cancel: Boolean? = null,
)

@Serializable
data class SubscriptionUpgradeParams(
    @SerialName("subscription_type_id") val subscriptionTypeId: String? = null,
)

@Serializable
data class VaultSourceSetParams(
    @SerialName("name") val name: String? = null,
    @SerialName("enabled") val enabled: Boolean? = null,
)

@Serializable
data class VaultUnlockParams(
    @SerialName("name") val name: String? = null,
    @SerialName("password") val password: String? = null,
)

@Serializable
data class VaultLockParams(
    @SerialName("name") val name: String? = null,
)

/**
 * `vault.update` params. Every field except the caller's intent is optional: a null is omitted
 * on the wire, and the gateway keeps the stored value. [secret] is partial the same way.
 * An empty password must never be sent (the gateway rejects it). An empty optional secret
 * field would delete the stored one, so the client omits those too.
 */
@Serializable
data class VaultUpdateParams(
    val id: String? = null,
    val label: String? = null,
    val origin: String? = null,
    val secret: JsonObject? = null,
    val profile: String? = null,
)

@Serializable
data class VaultUpdateResult(
    val id: String = "",
)
