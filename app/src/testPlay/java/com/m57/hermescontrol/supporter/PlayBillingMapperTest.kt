package com.m57.hermescontrol.supporter

import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PlayBillingMapperTest {
    @Test
    fun mapsPlayBillingResponseCodesToDomainFailureKinds() {
        assertEquals(BillingFailureKind.UserCancelled, mapBillingResponseCode(BillingResponseCode.USER_CANCELED))
        assertEquals(
            BillingFailureKind.ItemAlreadyOwned,
            mapBillingResponseCode(BillingResponseCode.ITEM_ALREADY_OWNED),
        )
        assertEquals(
            BillingFailureKind.BillingUnavailable,
            mapBillingResponseCode(BillingResponseCode.BILLING_UNAVAILABLE),
        )
        assertEquals(
            BillingFailureKind.BillingUnavailable,
            mapBillingResponseCode(BillingResponseCode.FEATURE_NOT_SUPPORTED),
        )
        assertEquals(
            BillingFailureKind.ServiceUnavailable,
            mapBillingResponseCode(BillingResponseCode.SERVICE_UNAVAILABLE),
        )
        assertEquals(
            BillingFailureKind.ServiceUnavailable,
            mapBillingResponseCode(BillingResponseCode.SERVICE_DISCONNECTED),
        )
        assertEquals(BillingFailureKind.ServiceUnavailable, mapBillingResponseCode(-3))
        assertEquals(BillingFailureKind.NetworkError, mapBillingResponseCode(BillingResponseCode.NETWORK_ERROR))
        assertEquals(BillingFailureKind.ItemUnavailable, mapBillingResponseCode(BillingResponseCode.ITEM_UNAVAILABLE))
        assertEquals(BillingFailureKind.DeveloperError, mapBillingResponseCode(BillingResponseCode.DEVELOPER_ERROR))
        assertEquals(BillingFailureKind.Unknown, mapBillingResponseCode(BillingResponseCode.ERROR))
    }

    @Test
    fun mapsPlayPurchaseStatesCleanly() {
        assertEquals(SupporterPurchaseRecordState.Purchased, mapPurchaseState(Purchase.PurchaseState.PURCHASED))
        assertEquals(SupporterPurchaseRecordState.Pending, mapPurchaseState(Purchase.PurchaseState.PENDING))
        assertEquals(
            SupporterPurchaseRecordState.Unspecified,
            mapPurchaseState(Purchase.PurchaseState.UNSPECIFIED_STATE),
        )
    }

    @Test
    fun mapsPurchaseAndProductDetailsPreservingPlayLocalizedPrice() {
        val purchase =
            mockk<Purchase> {
                every { purchaseToken } returns "tok_abc"
                every { orderId } returns ""
                every { products } returns listOf(SUPPORTER_PACK_PRODUCT_ID)
                every { purchaseState } returns Purchase.PurchaseState.PENDING
                every { isAcknowledged } returns false
                every { purchaseTime } returns 123_456L
            }

        val mappedPurchase = toSupporterPurchaseRecord(purchase)
        assertEquals("tok_abc", mappedPurchase.purchaseToken)
        assertNull(mappedPurchase.orderId)
        assertEquals(listOf(SUPPORTER_PACK_PRODUCT_ID), mappedPurchase.productIds)
        assertEquals(SupporterPurchaseRecordState.Pending, mappedPurchase.state)
        assertFalse(mappedPurchase.isAcknowledged)

        val offer =
            mockk<ProductDetails.OneTimePurchaseOfferDetails> {
                every { formattedPrice } returns "JOD 3.55"
                every { priceCurrencyCode } returns "JOD"
                every { priceAmountMicros } returns 3_550_000L
            }
        val details =
            mockk<ProductDetails> {
                every { productId } returns SUPPORTER_PACK_PRODUCT_ID
                every { name } returns "Supporter Pack"
                every { title } returns "Supporter Pack (Hermes Mobile)"
                every { description } returns "One-time Supporter Pack"
            }

        val mappedOffer = toSupporterProductOffer(details, offer)
        assertEquals(SUPPORTER_PACK_PRODUCT_ID, mappedOffer.productId)
        assertEquals("Supporter Pack", mappedOffer.title)
        assertEquals("JOD 3.55", mappedOffer.formattedPrice)
        assertEquals("JOD", mappedOffer.priceCurrencyCode)
        assertEquals(3_550_000L, mappedOffer.priceAmountMicros)
    }
}
