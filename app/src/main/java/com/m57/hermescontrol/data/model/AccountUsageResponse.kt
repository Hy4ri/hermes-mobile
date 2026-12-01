package com.m57.hermescontrol.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `session.account_usage`: account blocks for the provider route used by this session. */
@Serializable
data class AccountUsageResponse(
    val lines: List<String> = emptyList(),
    @SerialName("nous_lines") val nousLines: List<String> = emptyList(),
    @SerialName("nous_route") val nousRoute: Boolean = false,
    @SerialName("nous_usage") val nousUsage: NousUsageDollars? = null,
)

/** Structured dollar model returned for a Nous route; unknown optional values remain null. */
@Serializable
data class NousUsageDollars(
    val available: Boolean = false,
    val status: String = "free",
    @SerialName("plan_name") val planName: String? = null,
    @SerialName("renews_at") val renewsAt: String? = null,
    @SerialName("renews_display") val renewsDisplay: String? = null,
    @SerialName("subscription_remaining_usd") val subscriptionRemainingUsd: Double? = null,
    @SerialName("topup_remaining_usd") val topupRemainingUsd: Double? = null,
    @SerialName("total_spendable_usd") val totalSpendableUsd: Double? = null,
    @SerialName("plan_bar") val planBar: NousUsageBar? = null,
    @SerialName("topup_bar") val topupBar: NousUsageBar? = null,
)

@Serializable
data class NousUsageBar(
    val kind: String? = null,
    @SerialName("remaining_usd") val remainingUsd: Double,
    @SerialName("total_usd") val totalUsd: Double,
)
