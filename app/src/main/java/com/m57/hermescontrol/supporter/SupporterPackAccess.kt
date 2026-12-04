package com.m57.hermescontrol.supporter

import androidx.compose.runtime.compositionLocalOf

/**
 * Shared UI contract for Supporter Pack features. The app root must provide verified access
 * from the purchase/restore source (#1052). Until it does, production fails closed.
 */
internal val LocalSupporterPackEntitled = compositionLocalOf { false }
