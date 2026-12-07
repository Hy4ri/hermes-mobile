package com.m57.hermescontrol.data.config

import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.CustomThemeOptions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerStoreTest {
    @Test
    fun keepScreenAwakeDefaultsOffAndRoundTrips() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        assertFalse(json.decodeFromString<ServerStoreState>("{}").keepScreenAwake)
        val enabled = ServerStoreState(keepScreenAwake = true)
        val encoded = json.encodeToString(ServerStoreState.serializer(), enabled)
        assertTrue(json.decodeFromString<ServerStoreState>(encoded).keepScreenAwake)
    }

    @Test
    fun customBackgroundRoundTripsAndDefaultsToOffForLegacySettings() {
        val json = kotlinx.serialization.json.Json
        val legacy =
            json.decodeFromString<ServerStoreState>(
                """{"customAccentRgb":8000000,"chatBubbleStyle":"NEUTRAL"}""",
            )
        assertEquals(CustomThemeOptions(8000000, ChatBubbleStyle.NEUTRAL), legacy.customTheme)

        val updated = legacy.copy(customBackgroundRgb = 0xD9E4F8)
        val encoded = json.encodeToString(ServerStoreState.serializer(), updated)
        assertEquals(
            legacy.customTheme.copy(backgroundRgb = 0xD9E4F8),
            json.decodeFromString<ServerStoreState>(encoded).customTheme,
        )
    }

    @Test
    fun testDefaultValues() {
        val state = ServerStoreState()
        assertEquals("127.0.0.1", state.host)
        assertEquals(9119, state.port)
        assertTrue(state.autoReconnect)
        assertEquals("token", state.wsAuthParam)
        assertEquals(1.0f, state.chatFontScale)
        assertFalse(state.showModelProvider)
        assertFalse(state.keepConnectedInBackground)
        assertTrue(state.connectionProfiles.isEmpty())
        assertNull(state.selectedProfileId)
    }

    @Test
    fun testPureOps_addOrUpdate() {
        val state = ServerStoreState()
        val profile = ConnectionProfile(id = "1", name = "Test", host = "10.0.0.1", port = 8080)

        val newState = state.addOrUpdate(profile)
        assertEquals(1, newState.connectionProfiles.size)
        assertEquals(profile, newState.connectionProfiles[0])

        // Replace
        val updatedProfile = profile.copy(host = "10.0.0.2")
        val finalState = newState.addOrUpdate(updatedProfile)
        assertEquals(1, finalState.connectionProfiles.size)
        assertEquals("10.0.0.2", finalState.connectionProfiles[0].host)
    }

    @Test
    fun testPureOps_selfHealed() {
        // Test orphaned selected profile ID
        val state =
            ServerStoreState(
                connectionProfiles = emptyList(),
                selectedProfileId = "orphaned-id",
            )
        val healed = state.selfHealed()
        assertNull(healed.selectedProfileId)
    }

    @Test
    fun testResolvedHostAndPort() {
        val profile = ConnectionProfile(id = "prof-1", name = "Custom", host = "10.0.0.5", port = 8000)
        val state =
            ServerStoreState(
                host = "127.0.0.1",
                port = 9119,
                connectionProfiles = listOf(profile),
                selectedProfileId = "prof-1",
            )

        assertEquals("10.0.0.5", state.resolvedHost)
        assertEquals(8000, state.resolvedPort)

        // Unselected
        val unselectedState = state.copy(selectedProfileId = null)
        assertEquals("127.0.0.1", unselectedState.resolvedHost)
        assertEquals(9119, unselectedState.resolvedPort)
    }

    @Test
    fun testShowModelProviderUpdate() {
        val state = ServerStoreState()
        assertFalse(state.showModelProvider)
        val updated = state.copy(showModelProvider = true)
        assertTrue(updated.showModelProvider)
    }

    @Test
    fun testKeepConnectedInBackgroundUpdate() {
        val state = ServerStoreState()
        assertFalse(state.keepConnectedInBackground)
        val updated = state.copy(keepConnectedInBackground = true)
        assertTrue(updated.keepConnectedInBackground)
    }

    @Test
    fun testKeepConnectedInBackground_deserializationDefault() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val decoded = json.decodeFromString<ServerStoreState>("{}")
        assertFalse(decoded.keepConnectedInBackground)
    }

    @Test
    fun testCheckReleaseCandidateUpdatesDefaultsToStableOnly() {
        val state = ServerStoreState()
        assertFalse(state.checkReleaseCandidateUpdates)
        assertTrue(state.copy(checkReleaseCandidateUpdates = true).checkReleaseCandidateUpdates)
    }

    @Test
    fun testCheckReleaseCandidateUpdates_deserializationDefault() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val decoded = json.decodeFromString<ServerStoreState>("{}")
        assertFalse(decoded.checkReleaseCandidateUpdates)
    }
}
