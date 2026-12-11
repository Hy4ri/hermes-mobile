package com.m57.hermescontrol.data.model
import kotlinx.serialization.Serializable

@Serializable
data class UpdateChannelRequest(
    val channel: String,
)

@Serializable
data class UpdateCheckResponse(
    val install_method: String? = null,
    val current_version: String? = null,
    val behind: Int? = null,
    val update_available: Boolean? = null,
    val can_apply: Boolean? = null,
    val update_command: String? = null,
    val message: String? = null,
    val rollback_to: String? = null,
    val held: String? = null,
    val channel: String? = null,
    val channel_selectable: Boolean? = null,
) {
    val canSelectChannel: Boolean
        get() = channel_selectable == true
    val offer: HermesUpdateOffer
        get() =
            when {
                update_available == true && !rollback_to.isNullOrBlank() -> HermesUpdateOffer.ROLLBACK
                update_available == true -> HermesUpdateOffer.UPDATE
                !held.isNullOrBlank() -> HermesUpdateOffer.HELD
                behind == 0 && update_available == false -> HermesUpdateOffer.CURRENT
                else -> HermesUpdateOffer.UNKNOWN
            }

    val externalCommand: String?
        get() = update_command?.takeIf { can_apply == false && it.isNotBlank() }

    val canApply: Boolean
        get() = can_apply == true && (offer == HermesUpdateOffer.UPDATE || offer == HermesUpdateOffer.ROLLBACK)
}

enum class HermesUpdateOffer {
    UNKNOWN,
    CURRENT,
    HELD,
    UPDATE,
    ROLLBACK,
}
