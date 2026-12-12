package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * `profiles.get_asset` params for reading a profile asset (avatar) stored on the gateway.
 * Matches `ProfilesGetAssetParams` in the gateway contract: the asset is addressed by
 * profile name, not the injected active `profile`, so every bot's avatar can be fetched
 * without switching profiles.
 */
@Serializable
data class ProfilesGetAssetParams(
    @SerialName("name") val name: String,
    @SerialName("asset") val asset: String = "avatar",
)

/**
 * `profiles.get_asset` result: `found: false` when the profile has no such asset
 * (not an error). When found, [data] is the asset as a data URL (PNG/JPEG/WebP, <= 2 MB).
 */
@Serializable
data class ProfilesGetAssetResult(
    @SerialName("found") val found: Boolean,
    @SerialName("mime") val mime: String? = null,
    @SerialName("size") val size: Int? = null,
    @SerialName("data") val data: String? = null,
)
