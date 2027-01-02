package com.m57.hermescontrol.ui.chat.orb.welcome

import com.m57.hermescontrol.data.config.ServerStoreState
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.ChatTimelineState
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.MessageProvenance
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.ui.chat.fullbleed.TranscriptUiState
import com.m57.hermescontrol.ui.chat.orb.Orb
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class WelcomeOrbTest {
    @Test
    fun legacySettingsKeepTheCurrentDesignAndOptInSurvivesReload() {
        val defaults = Json.decodeFromString<ServerStoreState>("{}")
        assertEquals(false, defaults.welcomeOrbEnabled)
        val saved = Json.encodeToString(defaults.copy(welcomeOrbEnabled = true))
        assertEquals(true, Json.decodeFromString<ServerStoreState>(saved).welcomeOrbEnabled)
    }

    @Test
    fun onlyARealFirstUserMessageCanScatterTheWelcome() {
        val chat = ChatUiState(welcomeOrbEnabled = true)
        val empty = TranscriptUiState.resolve(chat, ChatTimelineState(), StreamingState(), null, null)
        val message =
            ChatMessage(role = MessageRole.USER, content = "Hello", messageProvenance = MessageProvenance.LOCAL_PENDING)
        val sent = empty.copy(messages = listOf(message))
        assertEquals(true, sent.canScatter())
        assertEquals(false, empty.canScatter())
        val restored = message.copy(messageProvenance = MessageProvenance.UNKNOWN)
        assertEquals(false, sent.copy(messages = listOf(restored)).canScatter())
        assertEquals(false, sent.copy(isLoading = true).canScatter())
        assertEquals(false, sent.copy(messages = listOf(message.copy(role = MessageRole.ASSISTANT))).canScatter())
        assertEquals(false, sent.copy(messages = listOf(message.copy(displayKind = "model_switch"))).canScatter())
        val history = ChatTimelineState(historyMessages = listOf(message), historyAnchorRowId = 42)
        assertEquals(false, TranscriptUiState.resolve(chat, history, StreamingState(), null, null).welcomeOrbEnabled)
    }

    @Test
    fun dustGoesFromIntactToInvisible() {
        val frame = Orb.Searching.large(0.0)
        assertEquals(frame, frame.dust(0.0))
        val grains = frame.dust(0.5).dots
        assertEquals(true, grains.isNotEmpty() && grains.all { it.x.isFinite() && it.y.isFinite() })
        assertEquals(true, frame.dust(1.0).dots.isEmpty())
    }

    @Test
    fun welcomeOrbAnimatesAcrossHoldAndMorphPhases() {
        val start = welcomeOrbFrame(0L)
        val spinning = welcomeOrbFrame(2_000L)
        val morphing = welcomeOrbFrame(5_800L)
        val nextShape = welcomeOrbFrame(7_000L)

        assertEquals(true, start != spinning)
        assertEquals(true, morphing.dots.isNotEmpty() && morphing.dots.all { it.x.isFinite() && it.y.isFinite() })
        assertEquals(true, nextShape.dots.isNotEmpty() && nextShape.dots.all { it.x.isFinite() && it.y.isFinite() })
    }

    @Test
    fun legacySessionCreatedMarkerDoesNotBlockScatter() {
        val marker = ChatMessage(id = "sys", role = MessageRole.SYSTEM, content = "Session created")
        val prompt =
            ChatMessage(
                id = "u1",
                role = MessageRole.USER,
                content = "hi",
                messageProvenance = MessageProvenance.LOCAL_PENDING,
            )
        val state =
            TranscriptUiState.resolve(
                ChatUiState(messages = listOf(marker, prompt), welcomeOrbEnabled = true),
                ChatTimelineState(),
                StreamingState(),
                null,
                null,
            )
        assertEquals(true, state.canScatter())
    }
}
