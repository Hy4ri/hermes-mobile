package com.m57.hermescontrol.ui.chat.components

import com.m57.hermescontrol.data.model.LiveEngineStatus
import com.m57.hermescontrol.data.model.VoiceLiveStatusResponse
import com.m57.hermescontrol.voice.audio.CallAudioRoute
import com.m57.hermescontrol.voice.live.LiveSpeaker
import com.m57.hermescontrol.voice.live.VoiceLiveCaption
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceLiveSheetStateTest {
    @Test
    fun `live call button is visible only when connected, live engine available, and not recording`() {
        val availableStatus =
            VoiceLiveStatusResponse(
                ok = true,
                mode = "gemini-live",
                selected = "auto",
                available = true,
                engines = mapOf("gemini-live" to LiveEngineStatus(available = true, model = "gemini-3.1")),
            )
        val chainedStatus =
            VoiceLiveStatusResponse(
                ok = true,
                mode = "chained",
                selected = "chained",
                available = false,
                engines = mapOf("gpt-live" to LiveEngineStatus(available = true)),
            )

        assertTrue(
            shouldShowLiveCallButton(
                isConnected = true,
                status = availableStatus,
                isRecordingVoice = false,
                isTranscribingVoiceNote = false,
            ),
        )
        assertFalse(
            shouldShowLiveCallButton(
                isConnected = false,
                status = availableStatus,
                isRecordingVoice = false,
                isTranscribingVoiceNote = false,
            ),
        )
        assertFalse(
            shouldShowLiveCallButton(
                isConnected = true,
                status = availableStatus,
                isRecordingVoice = true,
                isTranscribingVoiceNote = false,
            ),
        )
        assertFalse(
            shouldShowLiveCallButton(
                isConnected = true,
                status = availableStatus,
                isRecordingVoice = false,
                isTranscribingVoiceNote = true,
            ),
        )
        assertFalse(
            shouldShowLiveCallButton(
                isConnected = true,
                status = chainedStatus,
                isRecordingVoice = false,
                isTranscribingVoiceNote = false,
            ),
        )
        assertFalse(
            shouldShowLiveCallButton(
                isConnected = true,
                status = null,
                isRecordingVoice = false,
                isTranscribingVoiceNote = false,
            ),
        )
    }

    @Test
    fun `caption window appends provisional liveHearingText without duplicating settled text`() {
        val settled =
            listOf(
                VoiceLiveCaption(id = "c1", speaker = LiveSpeaker.USER, text = "Check Lisbon weather"),
                VoiceLiveCaption(id = "c2", speaker = LiveSpeaker.ASSISTANT, text = "It is sunny.", itemId = "item-1"),
            )

        val withProvisional = buildVisibleLiveCaptions(settled, liveHearingText = "And Rome")
        assertEquals(3, withProvisional.size)
        assertTrue(withProvisional.last().isProvisional)
        assertEquals(LiveSpeaker.USER, withProvisional.last().speaker)
        assertEquals("And Rome", withProvisional.last().text)

        // When liveHearingText matches the already-settled last user caption, no duplicate is added.
        val settledUser = listOf(VoiceLiveCaption(id = "c3", speaker = LiveSpeaker.USER, text = "And Rome"))
        val deduped = buildVisibleLiveCaptions(settledUser, liveHearingText = "And Rome")
        assertEquals(1, deduped.size)
        assertFalse(deduped.first().isProvisional)

        // Blank hearing text leaves captions unchanged.
        assertEquals(settled, buildVisibleLiveCaptions(settled, liveHearingText = "   "))
    }

    @Test
    fun `expand and collapse preserve active call while switching sheet and pill visibility`() {
        val expanded = VoiceLiveUiState(phase = VoiceLivePhase.LISTENING, isExpanded = true)
        val collapsed = expanded.copy(isExpanded = false)

        assertTrue(expanded.isActive && expanded.isExpanded)
        assertTrue(collapsed.isActive && !collapsed.isExpanded)
        assertEquals("00:05", formatElapsedCallTime(5L))
        assertEquals("01:09", formatElapsedCallTime(69L))
        assertEquals("1:01:05", formatElapsedCallTime(3_665L))
    }

    @Test
    fun `audio route cycling and labels map cleanly for accessibility`() {
        val routes = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER, CallAudioRoute.BLUETOOTH)
        assertEquals(CallAudioRoute.SPEAKER, nextAudioRoute(CallAudioRoute.EARPIECE, routes))
        assertEquals(CallAudioRoute.BLUETOOTH, nextAudioRoute(CallAudioRoute.SPEAKER, routes))
        assertEquals(CallAudioRoute.EARPIECE, nextAudioRoute(CallAudioRoute.BLUETOOTH, routes))
    }
}
