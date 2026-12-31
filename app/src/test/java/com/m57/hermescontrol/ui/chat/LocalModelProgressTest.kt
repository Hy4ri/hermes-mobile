package com.m57.hermescontrol.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pins the mobile side of the `hermes-agent` managed-local wait frame contract
 * (`agent/chat_completion_local._managed_local_load_notice` and
 * `agent/chat_completion_stream_monitor._show_prompt_progress`), matching
 * Desktop's `parseModelLoadWait` tests.
 */
class LocalModelProgressTest {
    @Test
    fun parseLocalModelProgress_parsesModelLoadFrame() {
        val frame =
            "⏳ loading Qwen3.6-35B-A3B-UD-Q4_K_M into memory — 42% " +
                "(responses start once the model is loaded)"

        assertEquals(
            LocalModelProgress.LoadingModel(
                model = "Qwen3.6-35B-A3B-UD-Q4_K_M",
                percent = 42,
            ),
            parseLocalModelProgress(frame),
        )
    }

    @Test
    fun parseLocalModelProgress_parsesPrefillFrameWithAndWithoutVariationSelector() {
        assertEquals(
            LocalModelProgress.ProcessingPrompt(percent = 31),
            parseLocalModelProgress("⚙ processing prompt — 31%"),
        )
        assertEquals(
            LocalModelProgress.ProcessingPrompt(percent = 87),
            parseLocalModelProgress("⚙️ processing prompt — 87%"),
        )
    }

    @Test
    fun parseLocalModelProgress_parsesPercentlessPrefillAsNullPercent() {
        assertEquals(
            LocalModelProgress.ProcessingPrompt(percent = null),
            parseLocalModelProgress("⚙ processing prompt"),
        )
    }

    @Test
    fun parseLocalModelProgress_clampsOutOfRangePercents() {
        assertEquals(
            LocalModelProgress.LoadingModel(model = "m", percent = 100),
            parseLocalModelProgress("⏳ loading m into memory — 999%"),
        )
        assertEquals(
            LocalModelProgress.ProcessingPrompt(percent = 100),
            parseLocalModelProgress("⚙ processing prompt — 250%"),
        )
    }

    @Test
    fun parseLocalModelProgress_ignoresOtherWaitAndSpinnerFrames() {
        assertNull(parseLocalModelProgress("⏳ waiting on qwen — 30s with no output yet"))
        assertNull(parseLocalModelProgress("⚠ no output from provider for 900s — reconnecting..."))
        assertNull(parseLocalModelProgress("◉_◉ cogitating..."))
        assertNull(parseLocalModelProgress(""))
    }

    @Test
    fun parseNetworkWaitHost_extractsHostAndIgnoresOtherFrames() {
        assertEquals(
            "api.example.com:443",
            parseNetworkWaitHost("🌐 Waiting for network — can't reach api.example.com:443. The turn continues"),
        )
        assertEquals(
            "localhost:11434",
            parseNetworkWaitHost("🌐 Waiting for network — can't reach localhost:11434."),
        )
        assertNull(parseNetworkWaitHost("⏳ waiting on qwen3-coder — 30s with no output yet"))
        assertNull(parseNetworkWaitHost("🌐 Network back after 9s — continuing."))
        assertNull(parseNetworkWaitHost(""))
    }
}
