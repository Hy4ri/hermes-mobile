package com.m57.hermescontrol.ui.onboarding

import androidx.navigation3.runtime.NavKey
import com.m57.hermescontrol.AddGatewayScreen
import com.m57.hermescontrol.AuthLoginScreen
import com.m57.hermescontrol.ChatScreen
import com.m57.hermescontrol.ClientCertificatesScreen
import com.m57.hermescontrol.ConnectionsScreen
import com.m57.hermescontrol.HistoryScreen
import com.m57.hermescontrol.LandingScreen

internal enum class OnboardingStage {
    THEME,
    CHAT,
    NAVIGATION_AND_ALERTS,
    EXTRAS,
    ;

    val stepNumber: Int get() = ordinal + 1
    val isFirst: Boolean get() = ordinal == 0
    val isLast: Boolean get() = ordinal == entries.lastIndex
    val progress: Float get() = (ordinal + 1).toFloat() / entries.size.toFloat()

    fun next(): OnboardingStage? = entries.getOrNull(ordinal + 1)

    fun previous(): OnboardingStage? = entries.getOrNull(ordinal - 1)
}

private val PRE_AGENT_SCREENS: Set<NavKey> =
    setOf(
        LandingScreen,
        AuthLoginScreen,
        AddGatewayScreen,
        ConnectionsScreen,
        ClientCertificatesScreen,
    )

/**
 * Decides whether the one-time post-login settings onboarding flow should be visible.
 *
 * - Never shown before sign-in or on login/connection setup screens.
 * - Never shown once completed or skipped.
 * - Deferred (without marking complete) when an external intent (notification, share,
 *   assistant launch, tile, or plugin deep link) is driving the launch, unless onboarding
 *   is already open.
 */
internal fun shouldShowSettingsOnboarding(
    hasToken: Boolean,
    onboardingCompleted: Boolean,
    currentScreen: NavKey,
    hasPendingExternalAction: Boolean,
    alreadyOpen: Boolean = false,
): Boolean =
    when {
        !hasToken || onboardingCompleted -> false
        currentScreen in PRE_AGENT_SCREENS -> false
        alreadyOpen -> true
        hasPendingExternalAction -> false
        else -> currentScreen == ChatScreen || currentScreen == HistoryScreen
    }
