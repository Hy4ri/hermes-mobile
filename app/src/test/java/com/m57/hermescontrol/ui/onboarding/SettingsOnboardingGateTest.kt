package com.m57.hermescontrol.ui.onboarding

import com.m57.hermescontrol.AddGatewayScreen
import com.m57.hermescontrol.AuthLoginScreen
import com.m57.hermescontrol.ChatScreen
import com.m57.hermescontrol.ClientCertificatesScreen
import com.m57.hermescontrol.ConnectionsScreen
import com.m57.hermescontrol.HistoryScreen
import com.m57.hermescontrol.LandingScreen
import com.m57.hermescontrol.SettingsScreen
import com.m57.hermescontrol.data.config.ServerStoreSerializer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class SettingsOnboardingGateTest {
    @Test
    fun `never shows before login on landing or auth screens`() {
        assertFalse(
            shouldShowSettingsOnboarding(
                hasToken = false,
                onboardingCompleted = false,
                currentScreen = LandingScreen,
                hasPendingExternalAction = false,
            ),
        )
        assertFalse(
            shouldShowSettingsOnboarding(
                hasToken = false,
                onboardingCompleted = false,
                currentScreen = AuthLoginScreen,
                hasPendingExternalAction = false,
            ),
        )
    }

    @Test
    fun `never shows on connection or gateway setup routes even with a token`() {
        listOf(
            LandingScreen,
            AuthLoginScreen,
            AddGatewayScreen,
            ConnectionsScreen,
            ClientCertificatesScreen,
        ).forEach { route ->
            assertFalse(
                "Expected onboarding hidden on $route",
                shouldShowSettingsOnboarding(
                    hasToken = true,
                    onboardingCompleted = false,
                    currentScreen = route,
                    hasPendingExternalAction = false,
                    alreadyOpen = true,
                ),
            )
        }
    }

    @Test
    fun `shows once inside chat or history after login when unseen`() {
        assertTrue(
            shouldShowSettingsOnboarding(
                hasToken = true,
                onboardingCompleted = false,
                currentScreen = ChatScreen,
                hasPendingExternalAction = false,
            ),
        )
        assertTrue(
            shouldShowSettingsOnboarding(
                hasToken = true,
                onboardingCompleted = false,
                currentScreen = HistoryScreen,
                hasPendingExternalAction = false,
            ),
        )
    }

    @Test
    fun `never shows again once completed`() {
        assertFalse(
            shouldShowSettingsOnboarding(
                hasToken = true,
                onboardingCompleted = true,
                currentScreen = ChatScreen,
                hasPendingExternalAction = false,
                alreadyOpen = true,
            ),
        )
    }

    @Test
    fun `defers when an external intent is pending unless already open`() {
        assertFalse(
            shouldShowSettingsOnboarding(
                hasToken = true,
                onboardingCompleted = false,
                currentScreen = ChatScreen,
                hasPendingExternalAction = true,
                alreadyOpen = false,
            ),
        )
        assertTrue(
            shouldShowSettingsOnboarding(
                hasToken = true,
                onboardingCompleted = false,
                currentScreen = ChatScreen,
                hasPendingExternalAction = true,
                alreadyOpen = true,
            ),
        )
    }

    @Test
    fun `stays hidden on secondary screens unless already open`() {
        assertFalse(
            shouldShowSettingsOnboarding(
                hasToken = true,
                onboardingCompleted = false,
                currentScreen = SettingsScreen,
                hasPendingExternalAction = false,
                alreadyOpen = false,
            ),
        )
        assertTrue(
            shouldShowSettingsOnboarding(
                hasToken = true,
                onboardingCompleted = false,
                currentScreen = SettingsScreen,
                hasPendingExternalAction = false,
                alreadyOpen = true,
            ),
        )
    }

    @Test
    fun `stage progression walks through all four stages cleanly`() {
        val stages = OnboardingStage.entries
        assertEquals(4, stages.size)
        assertTrue(OnboardingStage.THEME.isFirst)
        assertNull(OnboardingStage.THEME.previous())
        assertEquals(OnboardingStage.CHAT, OnboardingStage.THEME.next())
        assertEquals(OnboardingStage.NAVIGATION_AND_ALERTS, OnboardingStage.CHAT.next())
        assertEquals(OnboardingStage.EXTRAS, OnboardingStage.NAVIGATION_AND_ALERTS.next())
        assertTrue(OnboardingStage.EXTRAS.isLast)
        assertNull(OnboardingStage.EXTRAS.next())
        assertEquals(OnboardingStage.NAVIGATION_AND_ALERTS, OnboardingStage.EXTRAS.previous())
        assertEquals(1, OnboardingStage.THEME.stepNumber)
        assertEquals(4, OnboardingStage.EXTRAS.stepNumber)
    }

    @Test
    fun `existing users deserializing older store state default to onboarding unseen`() =
        runTest {
            val legacyJson = """{"host":"10.0.0.2","port":9119,"themePreset":"GRUVBOX"}"""
            val restored = ServerStoreSerializer.readFrom(ByteArrayInputStream(legacyJson.toByteArray()))
            assertFalse(restored.settingsOnboardingCompleted)
        }
}
