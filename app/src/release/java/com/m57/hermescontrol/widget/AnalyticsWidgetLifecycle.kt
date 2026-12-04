package com.m57.hermescontrol.widget

import android.content.Context
import kotlinx.coroutines.CoroutineScope

/** Release does not register widgets before Supporter Pack entitlement is available. */
internal object AnalyticsWidgetLifecycle {
    @Suppress("UNUSED_PARAMETER")
    fun initialize(
        context: Context,
        scope: CoroutineScope,
    ) = Unit
}
