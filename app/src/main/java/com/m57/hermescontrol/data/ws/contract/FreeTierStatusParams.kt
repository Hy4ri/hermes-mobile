package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `free_tier.status`: read the focused profile's free-tier identity state and notices. */
@Serializable
data class FreeTierStatusParams(
    @SerialName("profile") val profile: String? = null,
)
