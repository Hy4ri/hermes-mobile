package com.m57.hermescontrol.supporter

import android.app.Activity
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SupporterPackControllerTest {
    private val activity: Activity = mockk(relaxed = true)

    private val localizedOffer =
        SupporterProductOffer(
            productId = SUPPORTER_PACK_PRODUCT_ID,
            title = "Supporter Pack",
            description = "One-time Supporter Pack",
            formattedPrice = "€5.49",
            priceCurrencyCode = "EUR",
            priceAmountMicros = 5_490_000L,
        )

    private fun purchasedRecord(
        acknowledged: Boolean = false,
        orderId: String? = "GPA.3381-1111-2222-33333",
        productIds: List<String> = listOf(SUPPORTER_PACK_PRODUCT_ID),
    ) = SupporterPurchaseRecord(
        purchaseToken = "tok_supporter_1",
        orderId = orderId,
        productIds = productIds,
        state = SupporterPurchaseRecordState.Purchased,
        isAcknowledged = acknowledged,
        purchaseTimeMs = 1_700_000_000_000L,
    )

    private fun pendingRecord() =
        SupporterPurchaseRecord(
            purchaseToken = "tok_pending_1",
            orderId = null,
            productIds = listOf(SUPPORTER_PACK_PRODUCT_ID),
            state = SupporterPurchaseRecordState.Pending,
            isAcknowledged = false,
            purchaseTimeMs = 1_700_000_000_000L,
        )

    @Test
    fun fossBuildLeavesSupporterPackAccessUntouchedAndMarksBillingUnsupported() =
        runTest {
            val published = mutableListOf<SupporterAccess>()
            val gateway = FakeBillingGateway(isSupported = false)
            val storage = InMemoryEntitlementStorage()
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = storage,
                    scope = backgroundScope,
                    publishAccess = published::add,
                )

            controller.start()
            runCurrent()

            assertTrue(published.isEmpty())
            assertEquals(SupporterAccess.NotOwned, controller.uiState.value.access)
            assertEquals(SupporterStoreAvailability.NotSupportedInBuild, controller.uiState.value.availability)
            assertFalse(controller.uiState.value.canPurchase)
            assertEquals(0, gateway.queryProductCalls)
            assertEquals(0, gateway.queryPurchasesCalls)
        }

    @Test
    fun coldStartLoadsLocalizedPriceAndResolvesNotOwnedWhenUnpurchased() =
        runTest {
            val published = mutableListOf<SupporterAccess>()
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(emptyList()),
                )
            val storage = InMemoryEntitlementStorage()
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = storage,
                    scope = backgroundScope,
                    publishAccess = published::add,
                    clock = { 10_000L },
                )

            controller.start()
            runCurrent()

            assertEquals(listOf(SupporterAccess.Unverified, SupporterAccess.NotOwned), published)
            val state = controller.uiState.value
            assertEquals(SupporterAccess.NotOwned, state.access)
            assertEquals("€5.49", state.formattedPrice)
            assertTrue(state.canPurchase)
            assertEquals(SupporterPurchaseStatus.Idle, state.purchaseStatus)
            assertEquals(10_000L, state.lastVerifiedAtMs)
        }

    @Test
    fun purchaseSuccessAcknowledgesUnacknowledgedPurchaseAndGrantsEntitlement() =
        runTest {
            val published = mutableListOf<SupporterAccess>()
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(emptyList()),
                )
            val storage = InMemoryEntitlementStorage()
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = storage,
                    scope = backgroundScope,
                    publishAccess = published::add,
                    clock = { 20_000L },
                )

            controller.start()
            runCurrent()

            controller.buyNow(activity)
            assertEquals(SupporterPurchaseStatus.Launching, controller.uiState.value.purchaseStatus)
            assertEquals(1, gateway.launchCalls)

            gateway.emitUpdate(BillingOutcome.Success(listOf(purchasedRecord(acknowledged = false))))
            runCurrent()

            assertEquals(listOf("tok_supporter_1"), gateway.acknowledgedTokens)
            val state = controller.uiState.value
            assertEquals(SupporterAccess.Granted, state.access)
            assertTrue(state.isEntitled)
            assertFalse(state.canPurchase)
            assertEquals(SupporterPurchaseStatus.Purchased, state.purchaseStatus)
            assertEquals("GPA.3381-1111-2222-33333", state.orderId)
            assertTrue(storage.read().wasGranted)
            assertEquals(SupporterAccess.Granted, published.last())
        }

    @Test
    fun acknowledgmentFailureHoldsRestoreRequiredUntilRetryAcknowledges() =
        runTest {
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(emptyList()),
                    ackOutcome = BillingOutcome.Failure(BillingFailureKind.NetworkError, 12, "offline"),
                )
            val storage = InMemoryEntitlementStorage()
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = storage,
                    scope = backgroundScope,
                )

            controller.start()
            runCurrent()

            gateway.emitUpdate(BillingOutcome.Success(listOf(purchasedRecord(acknowledged = false))))
            runCurrent()

            assertEquals(SupporterAccess.RestoreRequired, controller.uiState.value.access)
            assertEquals(
                SupporterPurchaseStatus.AcknowledgmentPending(BillingFailureKind.NetworkError),
                controller.uiState.value.purchaseStatus,
            )
            assertFalse(storage.read().wasGranted)

            // Network returns; user taps Restore purchase.
            gateway.purchasesOutcome = BillingOutcome.Success(listOf(purchasedRecord(acknowledged = false)))
            gateway.ackOutcome = BillingOutcome.Success(Unit)
            controller.refreshNow(userInitiated = true)

            assertEquals(SupporterAccess.Granted, controller.uiState.value.access)
            assertEquals(SupporterPurchaseStatus.Restored, controller.uiState.value.purchaseStatus)
            assertTrue(storage.read().wasGranted)
        }

    @Test
    fun purchaseCancellationKeepsNotOwnedAndReportsCancelledWithoutError() =
        runTest {
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(emptyList()),
                )
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = InMemoryEntitlementStorage(),
                    scope = backgroundScope,
                )

            controller.start()
            runCurrent()

            controller.buyNow(activity)
            gateway.emitUpdate(BillingOutcome.Failure(BillingFailureKind.UserCancelled, 1, "cancelled"))
            runCurrent()

            val state = controller.uiState.value
            assertEquals(SupporterAccess.NotOwned, state.access)
            assertEquals(SupporterPurchaseStatus.Cancelled, state.purchaseStatus)
            assertTrue(state.canPurchase)
        }

    @Test
    fun pendingPaymentDoesNotGrantUntilGooglePlayConfirmsPurchase() =
        runTest {
            var now = 1_000L
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(emptyList()),
                )
            val storage = InMemoryEntitlementStorage()
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = storage,
                    scope = backgroundScope,
                    clock = { now },
                )

            controller.start()
            runCurrent()

            controller.buyNow(activity)
            gateway.emitUpdate(BillingOutcome.Success(listOf(pendingRecord())))
            runCurrent()

            val pendingState = controller.uiState.value
            assertEquals(SupporterAccess.NotOwned, pendingState.access)
            assertTrue(pendingState.isPendingPayment)
            assertFalse(pendingState.canPurchase)
            assertFalse(storage.read().wasGranted)
            assertTrue(gateway.acknowledgedTokens.isEmpty())

            // Pending clears to purchased when user returns to foreground (no throttle blocks pending check).
            now += 1_000L
            gateway.purchasesOutcome = BillingOutcome.Success(listOf(purchasedRecord(acknowledged = false)))
            controller.refreshOnForeground()
            runCurrent()

            assertEquals(SupporterAccess.Granted, controller.uiState.value.access)
            assertEquals(SupporterPurchaseStatus.Purchased, controller.uiState.value.purchaseStatus)
            assertEquals(listOf("tok_supporter_1"), gateway.acknowledgedTokens)
            assertTrue(storage.read().wasGranted)
        }

    @Test
    fun expiredPendingPaymentClearsBackToNotOwnedWithPendingCleared() =
        runTest {
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(listOf(pendingRecord())),
                )
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = InMemoryEntitlementStorage(),
                    scope = backgroundScope,
                )

            controller.start()
            runCurrent()
            assertTrue(controller.uiState.value.isPendingPayment)

            gateway.purchasesOutcome = BillingOutcome.Success(emptyList())
            controller.refreshOnForeground()
            runCurrent()

            assertEquals(SupporterAccess.NotOwned, controller.uiState.value.access)
            assertEquals(SupporterPurchaseStatus.PendingCleared, controller.uiState.value.purchaseStatus)
            assertTrue(controller.uiState.value.canPurchase)
        }

    @Test
    fun restoreOnReinstallUnlocksAutomaticallyAndExplicitRestoreReportsRestored() =
        runTest {
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(listOf(purchasedRecord(acknowledged = true))),
                )
            val storage = InMemoryEntitlementStorage()
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = storage,
                    scope = backgroundScope,
                )

            controller.start()
            runCurrent()

            assertEquals(SupporterAccess.Granted, controller.uiState.value.access)
            assertTrue(gateway.acknowledgedTokens.isEmpty())
            assertTrue(storage.read().wasGranted)

            controller.refreshNow(userInitiated = true)
            assertEquals(SupporterAccess.Granted, controller.uiState.value.access)
            assertEquals(SupporterPurchaseStatus.Restored, controller.uiState.value.purchaseStatus)
        }

    @Test
    fun explicitRestoreWithNoMatchingPurchaseReportsNothingToRestore() =
        runTest {
            val unrelated = purchasedRecord(acknowledged = true, productIds = listOf("other_sku"))
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(listOf(unrelated)),
                )
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = InMemoryEntitlementStorage(),
                    scope = backgroundScope,
                )

            controller.start()
            runCurrent()

            controller.refreshNow(userInitiated = true)
            assertEquals(SupporterAccess.NotOwned, controller.uiState.value.access)
            assertEquals(SupporterPurchaseStatus.NothingToRestore, controller.uiState.value.purchaseStatus)
        }

    @Test
    fun itemAlreadyOwnedOnBuyTriggersAutomaticRestore() =
        runTest {
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(emptyList()),
                    launchOutcome = BillingOutcome.Failure(BillingFailureKind.ItemAlreadyOwned, 7, "already owned"),
                )
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = InMemoryEntitlementStorage(),
                    scope = backgroundScope,
                )

            controller.start()
            runCurrent()

            gateway.purchasesOutcome = BillingOutcome.Success(listOf(purchasedRecord(acknowledged = true)))
            controller.buyNow(activity)

            assertEquals(SupporterAccess.Granted, controller.uiState.value.access)
            assertEquals(SupporterPurchaseStatus.Restored, controller.uiState.value.purchaseStatus)
        }

    @Test
    fun refundOrRevocationRevokesEntitlementClearsCacheAndTriggersCallback() =
        runTest {
            val now = 10_000L
            var revocations = 0
            val published = mutableListOf<SupporterAccess>()
            val storage =
                InMemoryEntitlementStorage(
                    SupporterEntitlementSnapshot(wasGranted = true, lastVerifiedAtMs = 5_000L, lastOrderId = "GPA.1"),
                )
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(emptyList()),
                )
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = storage,
                    scope = backgroundScope,
                    publishAccess = published::add,
                    onEntitlementRevoked = { revocations++ },
                    clock = { now },
                )

            controller.start()
            runCurrent()

            assertEquals(1, revocations)
            assertEquals(SupporterAccess.NotOwned, controller.uiState.value.access)
            assertEquals(SupporterPurchaseStatus.Revoked, controller.uiState.value.purchaseStatus)
            assertNull(controller.uiState.value.orderId)
            assertFalse(storage.read().wasGranted)
            assertEquals(SupporterAccess.NotOwned, published.last())
        }

    @Test
    fun offlineOrPlayServiceErrorFailsClosedWithoutRevokingPersistedEntitlementOrIcon() =
        runTest {
            var revocations = 0
            val storage =
                InMemoryEntitlementStorage(
                    SupporterEntitlementSnapshot(wasGranted = true, lastVerifiedAtMs = 5_000L, lastOrderId = "GPA.1"),
                )
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Failure(BillingFailureKind.ServiceUnavailable, 2, "offline"),
                    purchasesOutcome = BillingOutcome.Failure(BillingFailureKind.ServiceUnavailable, 2, "offline"),
                )
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = storage,
                    scope = backgroundScope,
                    onEntitlementRevoked = { revocations++ },
                )

            controller.start()
            runCurrent()

            assertEquals(0, revocations)
            assertEquals(SupporterAccess.RestoreRequired, controller.uiState.value.access)
            assertTrue(storage.read().wasGranted)

            // Play comes back online: entitlement recovers cleanly to Granted.
            gateway.productOutcome = BillingOutcome.Success(localizedOffer)
            gateway.purchasesOutcome = BillingOutcome.Success(listOf(purchasedRecord(acknowledged = true)))
            controller.refreshOnForeground()
            runCurrent()

            assertEquals(0, revocations)
            assertEquals(SupporterAccess.Granted, controller.uiState.value.access)
        }

    @Test
    fun foregroundRefreshThrottlesHealthyStateButImmediatelyRefreshesAfterWindow() =
        runTest {
            var now = 1_000L
            val gateway =
                FakeBillingGateway(
                    productOutcome = BillingOutcome.Success(localizedOffer),
                    purchasesOutcome = BillingOutcome.Success(listOf(purchasedRecord(acknowledged = true))),
                )
            val controller =
                SupporterPackController(
                    gateway = gateway,
                    storage = InMemoryEntitlementStorage(),
                    scope = backgroundScope,
                    clock = { now },
                )

            controller.start()
            runCurrent()
            assertEquals(1, gateway.queryPurchasesCalls)

            // Within 5s throttle: skipped.
            now += 2_000L
            controller.refreshOnForeground()
            runCurrent()
            assertEquals(1, gateway.queryPurchasesCalls)

            // Past 5s throttle: refreshes and detects revocation.
            now += 5_000L
            gateway.purchasesOutcome = BillingOutcome.Success(emptyList())
            controller.refreshOnForeground()
            runCurrent()
            assertEquals(2, gateway.queryPurchasesCalls)
            assertEquals(SupporterAccess.NotOwned, controller.uiState.value.access)
            assertEquals(SupporterPurchaseStatus.Revoked, controller.uiState.value.purchaseStatus)
        }

    private class InMemoryEntitlementStorage(
        private var snapshot: SupporterEntitlementSnapshot = SupporterEntitlementSnapshot(),
    ) : SupporterEntitlementStorage {
        override fun read(): SupporterEntitlementSnapshot = snapshot

        override fun recordGranted(
            verifiedAtMs: Long,
            orderId: String?,
        ) {
            snapshot =
                SupporterEntitlementSnapshot(wasGranted = true, lastVerifiedAtMs = verifiedAtMs, lastOrderId = orderId)
        }

        override fun clearGranted(verifiedAtMs: Long) {
            snapshot =
                SupporterEntitlementSnapshot(wasGranted = false, lastVerifiedAtMs = verifiedAtMs, lastOrderId = null)
        }
    }

    private class FakeBillingGateway(
        override val isSupported: Boolean = true,
        var productOutcome: BillingOutcome<SupporterProductOffer> =
            BillingOutcome.Failure(BillingFailureKind.ItemUnavailable, 4),
        var purchasesOutcome: BillingOutcome<List<SupporterPurchaseRecord>> = BillingOutcome.Success(emptyList()),
        var launchOutcome: BillingOutcome<Unit> = BillingOutcome.Success(Unit),
        var ackOutcome: BillingOutcome<Unit> = BillingOutcome.Success(Unit),
    ) : SupporterBillingGateway {
        private val updates = MutableSharedFlow<BillingOutcome<List<SupporterPurchaseRecord>>>(extraBufferCapacity = 8)
        override val purchaseUpdates: Flow<BillingOutcome<List<SupporterPurchaseRecord>>> = updates

        var queryProductCalls = 0
        var queryPurchasesCalls = 0
        var launchCalls = 0
        val acknowledgedTokens = mutableListOf<String>()

        suspend fun emitUpdate(outcome: BillingOutcome<List<SupporterPurchaseRecord>>) {
            updates.emit(outcome)
        }

        override suspend fun queryProduct(): BillingOutcome<SupporterProductOffer> {
            queryProductCalls++
            return productOutcome
        }

        override suspend fun queryPurchases(): BillingOutcome<List<SupporterPurchaseRecord>> {
            queryPurchasesCalls++
            return purchasesOutcome
        }

        override suspend fun launchPurchase(activity: Activity): BillingOutcome<Unit> {
            launchCalls++
            return launchOutcome
        }

        override suspend fun acknowledgePurchase(purchaseToken: String): BillingOutcome<Unit> {
            acknowledgedTokens += purchaseToken
            return ackOutcome
        }
    }
}
