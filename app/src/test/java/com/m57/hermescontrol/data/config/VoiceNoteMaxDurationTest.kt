package com.m57.hermescontrol.data.config

import com.m57.hermescontrol.ui.chat.VoiceNoteRecorder
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The voice-note cap flows Settings → ChatScreen → rememberChatMediaLaunchers →
 * the recording timer. These assertions pin the unit conversion that path
 * relies on, and that the recorder default matches the shortest selectable cap.
 */
class VoiceNoteMaxDurationTest {
    @Test
    fun durationMsMatchesSeconds() {
        assertEquals(120_000L, VoiceNoteMaxDuration.TWO_MINUTES.durationMs)
        assertEquals(300_000L, VoiceNoteMaxDuration.FIVE_MINUTES.durationMs)
        assertEquals(600_000L, VoiceNoteMaxDuration.TEN_MINUTES.durationMs)
    }

    @Test
    fun recorderDefaultCapIsTheShortestSelectableCap() {
        assertEquals(VoiceNoteMaxDuration.TWO_MINUTES.durationMs, VoiceNoteRecorder.MAX_DURATION_MS)
        assertEquals(120_000L, VoiceNoteRecorder.MAX_DURATION_MS)
    }
}
