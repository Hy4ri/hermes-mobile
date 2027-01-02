package com.m57.hermescontrol

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.m57.hermescontrol.data.config.DefaultStartScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Guards [rememberSessionNavigationState] persistence (#2260): `NavKeySerializer` resolves concrete
 * [NavKey] serializers reflectively at runtime, so a missing `@Serializable` compiles fine and
 * fails only on activity recreation / state save. Also verifies auth mismatch, removed key classes,
 * and empty stacks degrade cleanly to a fresh stack instead of crashing or leaking prior sessions.
 */
class NavBackStackSerializationTest {
    @Test
    fun `all registered screens and sub-screen NavKeys round-trip through session navigation state`() {
        val keys: List<NavKey> =
            buildList {
                addAll(ScreenRegistry.ALL_SCREENS.map { it.key })
                addAll(
                    listOf(
                        LandingScreen,
                        AuthLoginScreen,
                        AddGatewayScreen,
                        HostedRoomsKey(roomId = "room-42"),
                        ToolsetDetailKey(name = "web", label = "Web"),
                        MemoryProviderDetailKey(name = "honcho", label = "Honcho"),
                        PluginSurfaceKey(surfaceKind = "desktop", surfaceId = "surf-1", title = "Board"),
                        SystemLogsKey,
                        KanbanTaskDetailKey(boardSlug = "eng", taskId = "t_99"),
                        SettingsConnection,
                        SettingsAppearance,
                        PetScreen,
                        PetGalleryScreen,
                        SettingsLanguage,
                        SettingsChat,
                        SettingsBehavior,
                        SettingsSidebar,
                        SettingsNotifications,
                        SettingsSecurity,
                        SettingsVault,
                        SettingsAbout,
                        ClientCertificatesScreen,
                        PetCreateScreen,
                    ),
                )
            }
        val state =
            SessionNavigationState(
                hasToken = true,
                startScreenPref = DefaultStartScreen.HISTORY,
                startScreen = HistoryScreen,
                backStack = NavBackStack(*keys.toTypedArray()),
            )

        val encoded = encodeSessionNavigationState(state)
        val restored = decodeSessionNavigationState(encoded, expectedHasToken = true)

        assertNotNull(restored)
        assertEquals(DefaultStartScreen.HISTORY, restored!!.startScreenPref)
        assertEquals(HistoryScreen, restored.startScreen)
        assertEquals(keys, restored.backStack.toList())
    }

    @Test
    fun `auth mismatch rejects restored stack`() {
        val encoded =
            encodeSessionNavigationState(
                SessionNavigationState(
                    hasToken = true,
                    startScreenPref = DefaultStartScreen.CHAT,
                    startScreen = ChatScreen,
                    backStack = NavBackStack(ChatScreen, SettingsScreen, SettingsVault),
                ),
            )

        assertNull(decodeSessionNavigationState(encoded, expectedHasToken = false))
    }

    @Test
    fun `removed NavKey class or malformed payload falls back cleanly instead of throwing`() {
        val staleClassPayload =
            """{"hasToken":true,"startScreenPref":"CHAT","backStack":[""" +
                """{"type":"com.m57.hermescontrol.RemovedLegacyScreen","value":{}}]}"""

        assertNull(decodeSessionNavigationState(staleClassPayload, expectedHasToken = true))
        assertNull(decodeSessionNavigationState("not-json", expectedHasToken = true))
    }

    @Test
    fun `empty saved back stack is rejected`() {
        val emptyPayload = """{"hasToken":true,"startScreenPref":"CHAT","backStack":[]}"""

        assertNull(decodeSessionNavigationState(emptyPayload, expectedHasToken = true))
    }
}
