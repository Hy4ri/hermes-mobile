package com.m57.hermescontrol.voice.live

import com.m57.hermescontrol.data.model.VoiceLiveMode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Per-vendor protocol table for OpenAI-Realtime-shaped WebSocket engines (`grok-live`,
 * `elevenlabs-live`), mirroring `apps/desktop/src/lib/realtime-socket-vendors.ts`.
 */
data class RealtimeSocketVendor(
    val engine: VoiceLiveMode,
    val label: String,
    val inputSampleRate: Int,
    val protocols: (token: String) -> List<String>,
    val sayEvents: (text: String) -> List<JsonObject>,
    val noteItem: (text: String) -> JsonObject,
    /** Send an empty `input_audio_buffer.append` after this many idle ms, or null if not needed. */
    val keepAliveMs: Long?,
    /** Hard server session cap in ms; a close near this mark maps to `session_limit`. */
    val sessionLimitMs: Long?,
)

object RealtimeSocketVendors {
    private val SYSTEM_TAG_REGEX = Regex("<(/?)system>", RegexOption.IGNORE_CASE)

    /** Operator text on the user channel, escaping nested `<system>` tags with a zero-width space. */
    fun systemTagged(text: String): String =
        "<system>${SYSTEM_TAG_REGEX.replace(text) { "<${it.groupValues[1]}system\u200b>" }}</system>"

    private fun messageItem(
        role: String,
        text: String,
    ): JsonObject =
        buildJsonObject {
            put("type", "conversation.item.create")
            put(
                "item",
                buildJsonObject {
                    put("type", "message")
                    put("role", role)
                    put(
                        "content",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "input_text")
                                    put("text", text)
                                },
                            )
                        },
                    )
                },
            )
        }

    val GROK_LIVE =
        RealtimeSocketVendor(
            engine = VoiceLiveMode.GROK_LIVE,
            label = "Grok Voice",
            inputSampleRate = 16_000,
            protocols = { token -> listOf("xai-client-secret.$token") },
            sayEvents = { text ->
                listOf(
                    buildJsonObject {
                        put("type", "conversation.item.create")
                        put(
                            "item",
                            buildJsonObject {
                                put("type", "force_message")
                                put("role", "assistant")
                                put("interruptible", true)
                                put(
                                    "content",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("type", "output_text")
                                                put("text", text)
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
            },
            noteItem = { text -> messageItem("system", text) },
            keepAliveMs = null,
            sessionLimitMs = null,
        )

    val ELEVENLABS_LIVE =
        RealtimeSocketVendor(
            engine = VoiceLiveMode.ELEVENLABS_LIVE,
            label = "ElevenLabs",
            inputSampleRate = 24_000,
            protocols = { token -> listOf("realtime", "openai-insecure-api-key.$token") },
            sayEvents = { text ->
                listOf(
                    messageItem("user", systemTagged("Say this to the user now, word for word, then stop: $text")),
                    buildJsonObject { put("type", "response.create") },
                )
            },
            noteItem = { text -> messageItem("user", systemTagged(text)) },
            keepAliveMs = 45_000L,
            sessionLimitMs = 600_000L,
        )

    fun forEngine(engine: VoiceLiveMode): RealtimeSocketVendor =
        when (engine) {
            VoiceLiveMode.GROK_LIVE -> GROK_LIVE
            VoiceLiveMode.ELEVENLABS_LIVE -> ELEVENLABS_LIVE
            else -> throw IllegalArgumentException("Unsupported realtime socket engine: $engine")
        }

    /** Why the server's close ended the call: normal end at the service cap, or lost link. */
    fun closeReason(
        code: Int,
        elapsedMs: Long,
        sessionLimitMs: Long?,
    ): String {
        if (sessionLimitMs != null && elapsedMs >= sessionLimitMs - 5_000L) {
            return "session_limit"
        }
        return if (code == 1000) "closed" else "connection_lost"
    }
}
