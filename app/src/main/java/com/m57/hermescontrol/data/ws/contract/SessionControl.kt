package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class SessionInterruptParams(
    @SerialName("session_id") val sessionId: String,
    /**
     * Hold the owner's shared queue after this stop (desktop Stop parity, #1142).
     *
     * The shared contract has no such key, so it stays out of the typed schema
     * and travels as [AuthorityWireExtras] on the authority route only.
     */
    @Transient val holdQueue: Boolean = false,
) : AuthorityWireExtras {
    override fun extras(): Map<String, JsonElement> =
        if (holdQueue) mapOf("hold_queue" to JsonPrimitive(true)) else emptyMap()
}

@Serializable
data class SessionCorrectionParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("text") val text: String,
)

@Serializable
data class SessionInterruptResult(
    val status: String? = null,
)

@Serializable
data class SessionCorrectionResult(
    val status: String? = null,
    val text: String? = null,
)
