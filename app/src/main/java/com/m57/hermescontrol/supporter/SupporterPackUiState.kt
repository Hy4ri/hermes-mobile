package com.m57.hermescontrol.supporter

internal sealed interface SupporterStoreAvailability {
    data object Checking : SupporterStoreAvailability

    data class Available(
        val offer: SupporterProductOffer,
    ) : SupporterStoreAvailability

    data class Unavailable(
        val reason: BillingFailureKind,
    ) : SupporterStoreAvailability

    data object NotSupportedInBuild : SupporterStoreAvailability
}

internal sealed interface SupporterPurchaseStatus {
    data object Idle : SupporterPurchaseStatus

    data object Launching : SupporterPurchaseStatus

    data object Pending : SupporterPurchaseStatus

    data object PendingCleared : SupporterPurchaseStatus

    data object Cancelled : SupporterPurchaseStatus

    data object Purchased : SupporterPurchaseStatus

    data object Restoring : SupporterPurchaseStatus

    data object Restored : SupporterPurchaseStatus

    data object NothingToRestore : SupporterPurchaseStatus

    data object Revoked : SupporterPurchaseStatus

    data class AcknowledgmentPending(
        val reason: BillingFailureKind,
    ) : SupporterPurchaseStatus

    data class Error(
        val reason: BillingFailureKind,
    ) : SupporterPurchaseStatus
}

internal data class SupporterPackUiState(
    val access: SupporterAccess = SupporterAccess.Unverified,
    val availability: SupporterStoreAvailability = SupporterStoreAvailability.Checking,
    val purchaseStatus: SupporterPurchaseStatus = SupporterPurchaseStatus.Idle,
    val orderId: String? = null,
    val lastVerifiedAtMs: Long? = null,
) {
    val isEntitled: Boolean
        get() = access == SupporterAccess.Granted

    val isBusy: Boolean
        get() =
            purchaseStatus == SupporterPurchaseStatus.Launching ||
                purchaseStatus == SupporterPurchaseStatus.Restoring

    val isPendingPayment: Boolean
        get() = purchaseStatus == SupporterPurchaseStatus.Pending

    val formattedPrice: String?
        get() = (availability as? SupporterStoreAvailability.Available)?.offer?.formattedPrice

    val canPurchase: Boolean
        get() =
            !isEntitled &&
                !isBusy &&
                !isPendingPayment &&
                availability is SupporterStoreAvailability.Available
}
