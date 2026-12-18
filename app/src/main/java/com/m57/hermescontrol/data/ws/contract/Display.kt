package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DisplayViewerParams(
    @SerialName("viewer_id") val viewerId: String,
)

@Serializable
data class DisplayLease(
    val holder: String,
    @SerialName("viewer_hash") val viewerHash: String? = null,
    val epoch: Long,
)

@Serializable
data class DisplayLeaseResult(
    val lease: DisplayLease,
)

@Serializable
data class DisplayStatus(
    val supported: Boolean,
    val installed: Boolean,
    val running: Boolean,
    val lease: DisplayLease,
)

@Serializable
class DisplayObservation(
    @SerialName("viewer_id") val viewerId: String,
    val ticket: String,
    val lease: DisplayLease,
)
