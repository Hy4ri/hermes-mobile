package com.m57.hermescontrol.supporter

import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared UI contract for Supporter Pack features. The app root provides entitlement from
 * [SupporterPackAccess.state]. No purchase source is installed, so production fails closed.
 */
internal val LocalSupporterPackEntitled = compositionLocalOf { false }

internal enum class SupporterAccess {
    Unverified,
    NotOwned,
    RestoreRequired,
    Granted,
}

internal object SupporterPackAccess {
    private val decision = MutableStateFlow<SupporterAccess?>(null)
    val state = decision.asStateFlow()
}
