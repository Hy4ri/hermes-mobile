package com.m57.hermescontrol.voice.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCallCommandTest {
    @Test
    fun `natural ways of ending the call are understood`() {
        listOf(
            "Hermes, end the call.",
            "Hermes can you end the call now?",
            "Hermes hang up please",
            "Hey Hermes, could you hang up?",
            "Hermes, end the call. Thanks, bye!",
        ).forEach { assertEquals(it, VoiceCallCommand.END, VoiceCallCommand.of(it)) }
    }

    @Test
    fun `natural ways of muting are understood`() {
        listOf("Hermes mute me", "Hey Hermes, can you mute my mic please?", "Hermes, mute").forEach {
            assertEquals(it, VoiceCallCommand.MUTE, VoiceCallCommand.of(it))
        }
    }

    @Test
    fun `talking about the call is not a command`() {
        listOf(
            "",
            "Don't end the call",
            "Why didn't you end the call?",
            "End the call recording feature in the app",
            "Can you end the call now? Actually wait, one more thing.",
            "Yeah. Uh, no, that's all good. Can you end the call now?",
            "Hang up",
            "Mute me",
            "Hang up, Hermes",
            "The sign says this. Hermes, hang up.",
            "'Hermes, hang up.'",
            "‘Hermes, mute me.’",
            "＂Hermes, hang up.＂",
            "You didn't actually end the call",
            "Mute the TV",
            "Unmute me",
            "Thanks, bye",
            "Please say ‘mute me’ in the recording",
            "The script says \"end the call\" at the end",
        ).forEach { assertNull(it, VoiceCallCommand.of(it)) }
    }
}
