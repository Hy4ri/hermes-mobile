package com.m57.hermescontrol.supporter

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * GitHub / F-Droid build factory: keeps Play Billing completely absent from the dependency graph
 * and APK while preserving the existing Ko-fi support flow.
 */
internal fun createSupporterBillingGateway(
    @Suppress("UNUSED_PARAMETER") context: Context,
): SupporterBillingGateway = UnsupportedSupporterBillingGateway

private object UnsupportedSupporterBillingGateway : SupporterBillingGateway {
    override val isSupported: Boolean = false
    override val purchaseUpdates: Flow<BillingOutcome<List<SupporterPurchaseRecord>>> = emptyFlow()

    override suspend fun queryProduct(): BillingOutcome<SupporterProductOffer> =
        BillingOutcome.Failure(BillingFailureKind.BillingUnavailable, -1, "Play Billing not included in this build")

    override suspend fun queryPurchases(): BillingOutcome<List<SupporterPurchaseRecord>> =
        BillingOutcome.Failure(BillingFailureKind.BillingUnavailable, -1, "Play Billing not included in this build")

    override suspend fun launchPurchase(activity: Activity): BillingOutcome<Unit> =
        BillingOutcome.Failure(BillingFailureKind.BillingUnavailable, -1, "Play Billing not included in this build")

    override suspend fun acknowledgePurchase(purchaseToken: String): BillingOutcome<Unit> =
        BillingOutcome.Failure(BillingFailureKind.BillingUnavailable, -1, "Play Billing not included in this build")
}
