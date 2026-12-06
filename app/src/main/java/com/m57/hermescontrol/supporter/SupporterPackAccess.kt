package com.m57.hermescontrol.supporter

import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared UI contract for Supporter Pack features. The app root must provide verified access
 * from the purchase/restore source (#1052). Until it does, production fails closed.
 */
internal val LocalSupporterPackEntitled = compositionLocalOf { false }

/** Shared decision contract for UI and launcher surfaces. Only the billing source may publish access. */
internal enum class SupporterAccess {
    Unverified,
    NotOwned,
    RestoreRequired,
    Granted,
}

internal object SupporterPackAccess {
    private val decision = MutableStateFlow<SupporterAccess?>(null)
    val state = decision.asStateFlow()

    // Null means the purchase/restore source is not installed in this build, not that access is granted.
    fun publish(access: SupporterAccess) {
        decision.value = access
    }
}
