package com.m57.hermescontrol.supporter

import android.content.Context

/**
 * Lightweight local snapshot of the last verified Supporter Pack state.
 *
 * This store is NEVER used to grant access on its own: entitlement always requires verification
 * from Google Play Billing. Recording [wasGranted] lets the controller distinguish an
 * authoritative refund/revocation (previously granted -> Play now reports not owned) from a
 * first-time unpurchased user, and preserves non-sensitive order reference metadata.
 */
internal data class SupporterEntitlementSnapshot(
    val wasGranted: Boolean = false,
    val lastVerifiedAtMs: Long = 0L,
    val lastOrderId: String? = null,
)

internal interface SupporterEntitlementStorage {
    fun read(): SupporterEntitlementSnapshot

    fun recordGranted(
        verifiedAtMs: Long,
        orderId: String?,
    )

    fun clearGranted(verifiedAtMs: Long)
}

internal class SharedPrefsSupporterEntitlementStorage(
    context: Context,
) : SupporterEntitlementStorage {
    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun read(): SupporterEntitlementSnapshot =
        SupporterEntitlementSnapshot(
            wasGranted = prefs.getBoolean(KEY_WAS_GRANTED, false),
            lastVerifiedAtMs = prefs.getLong(KEY_LAST_VERIFIED_AT_MS, 0L),
            lastOrderId = prefs.getString(KEY_LAST_ORDER_ID, null)?.takeIf { it.isNotBlank() },
        )

    override fun recordGranted(
        verifiedAtMs: Long,
        orderId: String?,
    ) {
        prefs
            .edit()
            .putBoolean(KEY_WAS_GRANTED, true)
            .putLong(KEY_LAST_VERIFIED_AT_MS, verifiedAtMs)
            .putString(KEY_LAST_ORDER_ID, orderId?.takeIf { it.isNotBlank() })
            .apply()
    }

    override fun clearGranted(verifiedAtMs: Long) {
        prefs
            .edit()
            .putBoolean(KEY_WAS_GRANTED, false)
            .putLong(KEY_LAST_VERIFIED_AT_MS, verifiedAtMs)
            .remove(KEY_LAST_ORDER_ID)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "supporter_pack_entitlement"
        const val KEY_WAS_GRANTED = "was_granted"
        const val KEY_LAST_VERIFIED_AT_MS = "last_verified_at_ms"
        const val KEY_LAST_ORDER_ID = "last_order_id"
    }
}
