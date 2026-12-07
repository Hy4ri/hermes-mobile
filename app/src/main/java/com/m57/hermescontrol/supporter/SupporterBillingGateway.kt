package com.m57.hermescontrol.supporter

import android.app.Activity
import kotlinx.coroutines.flow.Flow

internal data class SupporterProductOffer(
    val productId: String,
    val title: String,
    val description: String,
    val formattedPrice: String,
    val priceCurrencyCode: String,
    val priceAmountMicros: Long,
)

internal enum class SupporterPurchaseRecordState {
    Purchased,
    Pending,
    Unspecified,
}

internal data class SupporterPurchaseRecord(
    val purchaseToken: String,
    val orderId: String?,
    val productIds: List<String>,
    val state: SupporterPurchaseRecordState,
    val isAcknowledged: Boolean,
    val purchaseTimeMs: Long,
)

internal enum class BillingFailureKind {
    UserCancelled,
    ItemAlreadyOwned,
    BillingUnavailable,
    ServiceUnavailable,
    NetworkError,
    ItemUnavailable,
    DeveloperError,
    Unknown,
}

internal sealed interface BillingOutcome<out T> {
    data class Success<T>(
        val value: T,
    ) : BillingOutcome<T>

    data class Failure(
        val kind: BillingFailureKind,
        val responseCode: Int,
        val debugMessage: String = "",
    ) : BillingOutcome<Nothing>
}

internal interface SupporterBillingGateway {
    /** True only in Google Play distribution builds that include Play Billing. */
    val isSupported: Boolean

    /** Live purchase updates delivered by Google Play's PurchasesUpdatedListener. */
    val purchaseUpdates: Flow<BillingOutcome<List<SupporterPurchaseRecord>>>

    /** Loads localized one-time product details for [SUPPORTER_PACK_PRODUCT_ID]. */
    suspend fun queryProduct(): BillingOutcome<SupporterProductOffer>

    /** Queries current non-consumable INAPP purchases owned or pending on this Play account. */
    suspend fun queryPurchases(): BillingOutcome<List<SupporterPurchaseRecord>>

    /** Launches Google Play's purchase flow for the Supporter Pack. */
    suspend fun launchPurchase(activity: Activity): BillingOutcome<Unit>

    /** Acknowledges a confirmed purchase so Google Play does not auto-refund it after 3 days. */
    suspend fun acknowledgePurchase(purchaseToken: String): BillingOutcome<Unit>

    /** Releases billing client resources. */
    fun close() {}
}
