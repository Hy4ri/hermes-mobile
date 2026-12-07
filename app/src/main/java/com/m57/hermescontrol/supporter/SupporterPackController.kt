package com.m57.hermescontrol.supporter

import android.app.Activity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Single source of truth for Supporter Pack Play Billing purchase, restore, pending payments,
 * and refund/revocation reconciliation.
 */
internal class SupporterPackController(
    private val gateway: SupporterBillingGateway,
    private val storage: SupporterEntitlementStorage,
    private val scope: CoroutineScope,
    private val publishAccess: (SupporterAccess) -> Unit = SupporterPackAccess::publish,
    private val onEntitlementRevoked: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private var updatesJob: Job? = null
    private var started = false
    private var lastSuccessfulRefreshMs = 0L

    private val _uiState =
        MutableStateFlow(
            if (gateway.isSupported) {
                SupporterPackUiState(
                    access = SupporterAccess.Unverified,
                    availability = SupporterStoreAvailability.Checking,
                )
            } else {
                SupporterPackUiState(
                    access = SupporterAccess.NotOwned,
                    availability = SupporterStoreAvailability.NotSupportedInBuild,
                )
            },
        )
    val uiState: StateFlow<SupporterPackUiState> = _uiState.asStateFlow()

    /**
     * Starts observing Play Billing updates and triggers the initial product + purchase query.
     * In non-Play (GitHub/F-Droid) builds, intentionally leaves [SupporterPackAccess] untouched
     * so no billing source is registered and GitHub/F-Droid behavior stays unchanged.
     */
    fun start() {
        if (started) return
        started = true
        if (!gateway.isSupported) {
            _uiState.value =
                SupporterPackUiState(
                    access = SupporterAccess.NotOwned,
                    availability = SupporterStoreAvailability.NotSupportedInBuild,
                )
            return
        }

        publishAndRecordAccess(SupporterAccess.Unverified)
        updatesJob =
            scope.launch {
                gateway.purchaseUpdates.collect { outcome ->
                    handlePurchaseUpdate(outcome)
                }
            }
        scope.launch {
            refreshInternal(userInitiated = false)
        }
    }

    /**
     * Reconciles entitlement when returning to the foreground: picks up completed pending
     * payments, purchases made on another device, and Google Play refunds/revocations.
     */
    fun refreshOnForeground() {
        if (!gateway.isSupported) return
        scope.launch {
            val current = _uiState.value
            val now = clock()
            val shouldForce =
                current.access == SupporterAccess.Unverified ||
                    current.access == SupporterAccess.RestoreRequired ||
                    current.isPendingPayment ||
                    current.purchaseStatus == SupporterPurchaseStatus.Launching ||
                    current.purchaseStatus is SupporterPurchaseStatus.AcknowledgmentPending ||
                    current.availability is SupporterStoreAvailability.Checking ||
                    current.availability is SupporterStoreAvailability.Unavailable
            if (!shouldForce && lastSuccessfulRefreshMs > 0L &&
                now - lastSuccessfulRefreshMs < FOREGROUND_THROTTLE_MS
            ) {
                return@launch
            }
            refreshInternal(userInitiated = false)
        }
    }

    /** Explicitly restores purchases from Google Play and refreshes store pricing. */
    fun restore() {
        if (!gateway.isSupported) return
        scope.launch {
            refreshInternal(userInitiated = true)
        }
    }

    /** Retries loading the localized Play product offer and verifying current entitlement. */
    fun retryLoad() {
        if (!gateway.isSupported) return
        scope.launch {
            refreshInternal(userInitiated = false, forceProductRefresh = true)
        }
    }

    /** Launches the Google Play purchase flow for the Supporter Pack. */
    fun buy(activity: Activity) {
        if (!gateway.isSupported) return
        scope.launch {
            buyInternal(activity)
        }
    }

    internal suspend fun refreshNow(userInitiated: Boolean = false) {
        if (!gateway.isSupported) return
        refreshInternal(userInitiated = userInitiated)
    }

    internal suspend fun buyNow(activity: Activity) {
        if (!gateway.isSupported) return
        buyInternal(activity)
    }

    fun close() {
        updatesJob?.cancel()
        updatesJob = null
        gateway.close()
    }

    private suspend fun buyInternal(activity: Activity) {
        mutex.withLock {
            val current = _uiState.value
            if (current.isEntitled || current.isPendingPayment || current.isBusy) return
            _uiState.update { it.copy(purchaseStatus = SupporterPurchaseStatus.Launching) }

            when (val outcome = gateway.launchPurchase(activity)) {
                is BillingOutcome.Success -> {
                    // Wait for PurchasesUpdatedListener to deliver the outcome.
                }

                is BillingOutcome.Failure -> {
                    when (outcome.kind) {
                        BillingFailureKind.UserCancelled -> {
                            _uiState.update { it.copy(purchaseStatus = SupporterPurchaseStatus.Cancelled) }
                        }

                        BillingFailureKind.ItemAlreadyOwned -> {
                            reconcilePurchasesLocked(userInitiated = true)
                        }

                        else -> {
                            _uiState.update { it.copy(purchaseStatus = SupporterPurchaseStatus.Error(outcome.kind)) }
                        }
                    }
                }
            }
        }
    }

    private suspend fun refreshInternal(
        userInitiated: Boolean,
        forceProductRefresh: Boolean = false,
    ) {
        mutex.withLock {
            if (userInitiated) {
                _uiState.update { it.copy(purchaseStatus = SupporterPurchaseStatus.Restoring) }
            }
            val needsProduct =
                forceProductRefresh || _uiState.value.availability !is SupporterStoreAvailability.Available
            if (needsProduct) {
                if (_uiState.value.availability !is SupporterStoreAvailability.Available) {
                    _uiState.update { it.copy(availability = SupporterStoreAvailability.Checking) }
                }
                when (val productOutcome = gateway.queryProduct()) {
                    is BillingOutcome.Success -> {
                        _uiState.update {
                            it.copy(availability = SupporterStoreAvailability.Available(productOutcome.value))
                        }
                    }

                    is BillingOutcome.Failure -> {
                        _uiState.update {
                            it.copy(availability = SupporterStoreAvailability.Unavailable(productOutcome.kind))
                        }
                    }
                }
            }
            reconcilePurchasesLocked(userInitiated = userInitiated)
        }
    }

    private suspend fun handlePurchaseUpdate(outcome: BillingOutcome<List<SupporterPurchaseRecord>>) {
        mutex.withLock {
            when (outcome) {
                is BillingOutcome.Success -> {
                    val relevant = outcome.value.filter { SUPPORTER_PACK_PRODUCT_ID in it.productIds }
                    val purchased = relevant.firstOrNull { it.state == SupporterPurchaseRecordState.Purchased }
                    val pending = relevant.firstOrNull { it.state == SupporterPurchaseRecordState.Pending }
                    when {
                        purchased != null -> {
                            grantAfterAcknowledgeLocked(
                                record = purchased,
                                successStatus = SupporterPurchaseStatus.Purchased,
                            )
                        }

                        pending != null -> {
                            applyPendingLocked()
                        }

                        else -> {
                            // Unrelated or empty update: verify authoritatively with Google Play.
                            reconcilePurchasesLocked(userInitiated = false)
                        }
                    }
                }

                is BillingOutcome.Failure -> {
                    when (outcome.kind) {
                        BillingFailureKind.UserCancelled -> {
                            if (!_uiState.value.isEntitled) {
                                _uiState.update { it.copy(purchaseStatus = SupporterPurchaseStatus.Cancelled) }
                            }
                        }

                        BillingFailureKind.ItemAlreadyOwned -> {
                            reconcilePurchasesLocked(userInitiated = true)
                        }

                        else -> {
                            if (!_uiState.value.isEntitled) {
                                _uiState.update {
                                    it.copy(purchaseStatus = SupporterPurchaseStatus.Error(outcome.kind))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun reconcilePurchasesLocked(userInitiated: Boolean) {
        val previousSnapshot = storage.read()
        val wasEntitledBefore = previousSnapshot.wasGranted || _uiState.value.access == SupporterAccess.Granted
        val wasPendingBefore = _uiState.value.isPendingPayment

        when (val purchasesOutcome = gateway.queryPurchases()) {
            is BillingOutcome.Success -> {
                val now = clock()
                lastSuccessfulRefreshMs = now
                val relevant = purchasesOutcome.value.filter { SUPPORTER_PACK_PRODUCT_ID in it.productIds }
                val purchased = relevant.firstOrNull { it.state == SupporterPurchaseRecordState.Purchased }
                val pending = relevant.firstOrNull { it.state == SupporterPurchaseRecordState.Pending }

                when {
                    purchased != null -> {
                        val successStatus =
                            when {
                                userInitiated -> {
                                    SupporterPurchaseStatus.Restored
                                }

                                wasPendingBefore -> {
                                    SupporterPurchaseStatus.Purchased
                                }

                                _uiState.value.purchaseStatus == SupporterPurchaseStatus.Launching -> {
                                    SupporterPurchaseStatus.Purchased
                                }

                                _uiState.value.purchaseStatus == SupporterPurchaseStatus.Purchased -> {
                                    SupporterPurchaseStatus.Purchased
                                }

                                _uiState.value.purchaseStatus == SupporterPurchaseStatus.Restored -> {
                                    SupporterPurchaseStatus.Restored
                                }

                                else -> {
                                    SupporterPurchaseStatus.Idle
                                }
                            }
                        grantAfterAcknowledgeLocked(record = purchased, successStatus = successStatus)
                    }

                    pending != null -> {
                        if (wasEntitledBefore) {
                            storage.clearGranted(now)
                            onEntitlementRevoked()
                        }
                        applyPendingLocked(verifiedAtMs = now)
                    }

                    else -> {
                        // Authoritative OK from Play Billing with no active Supporter Pack purchase.
                        storage.clearGranted(now)
                        publishAndRecordAccess(SupporterAccess.NotOwned)
                        if (wasEntitledBefore) {
                            onEntitlementRevoked()
                        }
                        val nextStatus =
                            when {
                                wasEntitledBefore -> {
                                    SupporterPurchaseStatus.Revoked
                                }

                                wasPendingBefore -> {
                                    SupporterPurchaseStatus.PendingCleared
                                }

                                userInitiated -> {
                                    SupporterPurchaseStatus.NothingToRestore
                                }

                                _uiState.value.purchaseStatus == SupporterPurchaseStatus.Revoked -> {
                                    SupporterPurchaseStatus.Revoked
                                }

                                _uiState.value.purchaseStatus == SupporterPurchaseStatus.Cancelled -> {
                                    SupporterPurchaseStatus.Cancelled
                                }

                                else -> {
                                    SupporterPurchaseStatus.Idle
                                }
                            }
                        _uiState.update {
                            it.copy(
                                access = SupporterAccess.NotOwned,
                                purchaseStatus = nextStatus,
                                orderId = null,
                                lastVerifiedAtMs = now,
                            )
                        }
                    }
                }
            }

            is BillingOutcome.Failure -> {
                // Play could not be queried (offline / Play Services unavailable). Fail closed
                // without clearing [storage.wasGranted] or triggering revocation side-effects.
                publishAndRecordAccess(SupporterAccess.RestoreRequired)
                _uiState.update { current ->
                    val nextStatus =
                        if (userInitiated) {
                            SupporterPurchaseStatus.Error(purchasesOutcome.kind)
                        } else if (current.purchaseStatus == SupporterPurchaseStatus.Launching ||
                            current.purchaseStatus == SupporterPurchaseStatus.Restoring
                        ) {
                            SupporterPurchaseStatus.Error(purchasesOutcome.kind)
                        } else {
                            current.purchaseStatus
                        }
                    current.copy(
                        access = SupporterAccess.RestoreRequired,
                        purchaseStatus = nextStatus,
                    )
                }
            }
        }
    }

    private suspend fun grantAfterAcknowledgeLocked(
        record: SupporterPurchaseRecord,
        successStatus: SupporterPurchaseStatus,
    ) {
        if (!record.isAcknowledged) {
            val ack = gateway.acknowledgePurchase(record.purchaseToken)
            if (ack is BillingOutcome.Failure) {
                publishAndRecordAccess(SupporterAccess.RestoreRequired)
                _uiState.update {
                    it.copy(
                        access = SupporterAccess.RestoreRequired,
                        purchaseStatus = SupporterPurchaseStatus.AcknowledgmentPending(ack.kind),
                    )
                }
                return
            }
        }
        val now = clock()
        lastSuccessfulRefreshMs = now
        storage.recordGranted(verifiedAtMs = now, orderId = record.orderId)
        publishAndRecordAccess(SupporterAccess.Granted)
        _uiState.update {
            it.copy(
                access = SupporterAccess.Granted,
                purchaseStatus = successStatus,
                orderId = record.orderId?.takeIf { id -> id.isNotBlank() },
                lastVerifiedAtMs = now,
            )
        }
    }

    private fun applyPendingLocked(verifiedAtMs: Long? = null) {
        publishAndRecordAccess(SupporterAccess.NotOwned)
        _uiState.update {
            it.copy(
                access = SupporterAccess.NotOwned,
                purchaseStatus = SupporterPurchaseStatus.Pending,
                orderId = null,
                lastVerifiedAtMs = verifiedAtMs ?: it.lastVerifiedAtMs,
            )
        }
    }

    private fun publishAndRecordAccess(access: SupporterAccess) {
        publishAccess(access)
    }

    private companion object {
        const val FOREGROUND_THROTTLE_MS = 5_000L
    }
}
