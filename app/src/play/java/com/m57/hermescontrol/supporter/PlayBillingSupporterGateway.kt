package com.m57.hermescontrol.supporter

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

internal class PlayBillingSupporterGateway(
    context: Context,
) : SupporterBillingGateway,
    PurchasesUpdatedListener {
    override val isSupported: Boolean = true

    private val connectMutex = Mutex()
    private val _purchaseUpdates =
        MutableSharedFlow<BillingOutcome<List<SupporterPurchaseRecord>>>(extraBufferCapacity = 16)
    override val purchaseUpdates: Flow<BillingOutcome<List<SupporterPurchaseRecord>>> =
        _purchaseUpdates.asSharedFlow()

    @Volatile
    private var cachedProductDetails: ProductDetails? = null

    @Volatile
    private var cachedOfferToken: String? = null

    private val billingClient: BillingClient =
        BillingClient
            .newBuilder(context.applicationContext)
            .setListener(this)
            .enablePendingPurchases(
                PendingPurchasesParams
                    .newBuilder()
                    .enableOneTimeProducts()
                    .build(),
            ).enableAutoServiceReconnection()
            .build()

    override fun onPurchasesUpdated(
        billingResult: BillingResult,
        purchases: MutableList<Purchase>?,
    ) {
        if (billingResult.responseCode == BillingResponseCode.OK) {
            val mapped = purchases.orEmpty().map(::toSupporterPurchaseRecord)
            _purchaseUpdates.tryEmit(BillingOutcome.Success(mapped))
        } else {
            _purchaseUpdates.tryEmit(billingResult.toFailure())
        }
    }

    override suspend fun queryProduct(): BillingOutcome<SupporterProductOffer> {
        val connected = ensureConnected()
        if (connected is BillingOutcome.Failure) return connected

        val product =
            QueryProductDetailsParams.Product
                .newBuilder()
                .setProductId(SUPPORTER_PACK_PRODUCT_ID)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        val params =
            QueryProductDetailsParams
                .newBuilder()
                .setProductList(listOf(product))
                .build()

        val result = billingClient.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingResponseCode.OK) {
            return result.billingResult.toFailure()
        }

        val details =
            result.productDetailsList
                ?.firstOrNull { it.productId == SUPPORTER_PACK_PRODUCT_ID }
                ?: return BillingOutcome.Failure(
                    kind = BillingFailureKind.ItemUnavailable,
                    responseCode = BillingResponseCode.ITEM_UNAVAILABLE,
                    debugMessage = "Product $SUPPORTER_PACK_PRODUCT_ID not returned by Google Play",
                )

        val offerDetails =
            details.oneTimePurchaseOfferDetails
                ?: details.oneTimePurchaseOfferDetailsList?.firstOrNull()
                ?: return BillingOutcome.Failure(
                    kind = BillingFailureKind.ItemUnavailable,
                    responseCode = BillingResponseCode.ITEM_UNAVAILABLE,
                    debugMessage = "No one-time purchase offer returned for $SUPPORTER_PACK_PRODUCT_ID",
                )

        cachedProductDetails = details
        cachedOfferToken = offerDetails.offerToken?.takeIf { it.isNotBlank() }

        return BillingOutcome.Success(toSupporterProductOffer(details, offerDetails))
    }

    override suspend fun queryPurchases(): BillingOutcome<List<SupporterPurchaseRecord>> {
        val connected = ensureConnected()
        if (connected is BillingOutcome.Failure) return connected

        val params =
            QueryPurchasesParams
                .newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        val result = billingClient.queryPurchasesAsync(params)
        if (result.billingResult.responseCode != BillingResponseCode.OK) {
            return result.billingResult.toFailure()
        }
        return BillingOutcome.Success(result.purchasesList.map(::toSupporterPurchaseRecord))
    }

    override suspend fun launchPurchase(activity: Activity): BillingOutcome<Unit> {
        val connected = ensureConnected()
        if (connected is BillingOutcome.Failure) return connected

        val details =
            cachedProductDetails ?: run {
                val loaded = queryProduct()
                if (loaded is BillingOutcome.Failure) return loaded
                cachedProductDetails
            } ?: return BillingOutcome.Failure(
                kind = BillingFailureKind.ItemUnavailable,
                responseCode = BillingResponseCode.ITEM_UNAVAILABLE,
                debugMessage = "Product details unavailable for launch",
            )

        val productParamsBuilder =
            BillingFlowParams.ProductDetailsParams
                .newBuilder()
                .setProductDetails(details)
        cachedOfferToken?.let { token ->
            productParamsBuilder.setOfferToken(token)
        }
        val flowParams =
            BillingFlowParams
                .newBuilder()
                .setProductDetailsParamsList(listOf(productParamsBuilder.build()))
                .build()

        val result =
            withContext(Dispatchers.Main.immediate) {
                billingClient.launchBillingFlow(activity, flowParams)
            }
        return if (result.responseCode == BillingResponseCode.OK) {
            BillingOutcome.Success(Unit)
        } else {
            result.toFailure()
        }
    }

    override suspend fun acknowledgePurchase(purchaseToken: String): BillingOutcome<Unit> {
        val connected = ensureConnected()
        if (connected is BillingOutcome.Failure) return connected

        val params =
            AcknowledgePurchaseParams
                .newBuilder()
                .setPurchaseToken(purchaseToken)
                .build()
        val result = billingClient.acknowledgePurchase(params)
        return if (result.responseCode == BillingResponseCode.OK) {
            BillingOutcome.Success(Unit)
        } else {
            result.toFailure()
        }
    }

    override fun close() {
        cachedProductDetails = null
        cachedOfferToken = null
        billingClient.endConnection()
    }

    private suspend fun ensureConnected(): BillingOutcome<Unit> =
        connectMutex.withLock {
            if (billingClient.isReady) {
                return BillingOutcome.Success(Unit)
            }
            suspendCancellableCoroutine { continuation ->
                val settled = AtomicBoolean(false)
                billingClient.startConnection(
                    object : BillingClientStateListener {
                        override fun onBillingSetupFinished(billingResult: BillingResult) {
                            if (!settled.compareAndSet(false, true)) return
                            if (billingResult.responseCode == BillingResponseCode.OK) {
                                continuation.resume(BillingOutcome.Success(Unit))
                            } else {
                                continuation.resume(billingResult.toFailure())
                            }
                        }

                        override fun onBillingServiceDisconnected() {
                            // Auto-service reconnection handles transient disconnections.
                        }
                    },
                )
            }
        }
}

internal fun BillingResult.toFailure(): BillingOutcome.Failure =
    BillingOutcome.Failure(
        kind = mapBillingResponseCode(responseCode),
        responseCode = responseCode,
        debugMessage = debugMessage,
    )

// Legacy BillingResponseCode.SERVICE_TIMEOUT (-3), deprecated in Play Billing 8/9 in favor of SERVICE_UNAVAILABLE.
private const val LEGACY_SERVICE_TIMEOUT_CODE = -3

internal fun mapBillingResponseCode(responseCode: Int): BillingFailureKind =
    when (responseCode) {
        BillingResponseCode.USER_CANCELED -> BillingFailureKind.UserCancelled

        BillingResponseCode.ITEM_ALREADY_OWNED -> BillingFailureKind.ItemAlreadyOwned

        BillingResponseCode.BILLING_UNAVAILABLE,
        BillingResponseCode.FEATURE_NOT_SUPPORTED,
        -> BillingFailureKind.BillingUnavailable

        BillingResponseCode.SERVICE_UNAVAILABLE,
        BillingResponseCode.SERVICE_DISCONNECTED,
        LEGACY_SERVICE_TIMEOUT_CODE,
        -> BillingFailureKind.ServiceUnavailable

        BillingResponseCode.NETWORK_ERROR -> BillingFailureKind.NetworkError

        BillingResponseCode.ITEM_UNAVAILABLE -> BillingFailureKind.ItemUnavailable

        BillingResponseCode.DEVELOPER_ERROR -> BillingFailureKind.DeveloperError

        else -> BillingFailureKind.Unknown
    }

internal fun mapPurchaseState(purchaseState: Int): SupporterPurchaseRecordState =
    when (purchaseState) {
        Purchase.PurchaseState.PURCHASED -> SupporterPurchaseRecordState.Purchased
        Purchase.PurchaseState.PENDING -> SupporterPurchaseRecordState.Pending
        else -> SupporterPurchaseRecordState.Unspecified
    }

internal fun toSupporterPurchaseRecord(purchase: Purchase): SupporterPurchaseRecord =
    SupporterPurchaseRecord(
        purchaseToken = purchase.purchaseToken,
        orderId = purchase.orderId?.takeIf { it.isNotBlank() },
        productIds = purchase.products.toList(),
        state = mapPurchaseState(purchase.purchaseState),
        isAcknowledged = purchase.isAcknowledged,
        purchaseTimeMs = purchase.purchaseTime,
    )

internal fun toSupporterProductOffer(
    details: ProductDetails,
    offer: ProductDetails.OneTimePurchaseOfferDetails,
): SupporterProductOffer =
    SupporterProductOffer(
        productId = details.productId,
        title = details.name.ifBlank { details.title },
        description = details.description,
        formattedPrice = offer.formattedPrice,
        priceCurrencyCode = offer.priceCurrencyCode,
        priceAmountMicros = offer.priceAmountMicros,
    )
