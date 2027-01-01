package com.m57.hermescontrol.voice.live

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** GPT-Live data-channel dialect negotiated by `POST /api/audio/voice-live/session`. */
enum class LiveWireProtocol(
    val wire: String,
) {
    LIVE("live"),
    FRAMELESS_BIDI("frameless_bidi"),
}

/**
 * Dual data-channel codec for GPT-Live (`live` vs ChatGPT subscription `frameless_bidi`),
 * mirroring `apps/desktop/src/lib/voice-live-wire.ts`.
 */
object VoiceLiveWireCodec {
    /** Codex's per-append cap (`CONTEXT_APPEND_MAX_BYTES`). */
    const val FRAMELESS_APPEND_MAX_BYTES = 500

    private val FRAMELESS_APPEND_CHANNEL =
        mapOf(
            "session.commentary.append" to "speakable",
            "session.instructions.append" to "commentary",
            "session.thinking.append" to "commentary",
        )

    private val FRAMELESS_RENAMED =
        mapOf(
            "session.input_audio.mute" to "input_audio.pause",
            "session.input_audio.unmute" to "input_audio.resume",
        )

    fun parseProtocol(value: String?): LiveWireProtocol =
        if (value == LiveWireProtocol.FRAMELESS_BIDI.wire) {
            LiveWireProtocol.FRAMELESS_BIDI
        } else {
            LiveWireProtocol.LIVE
        }

    /** Split [text] into UTF-8-safe pieces of at most [limitBytes] bytes each. */
    fun chunkUtf8(
        text: String,
        limitBytes: Int = FRAMELESS_APPEND_MAX_BYTES,
    ): List<String> {
        require(limitBytes > 0) { "limitBytes must be positive: $limitBytes" }
        if (text.isEmpty()) return emptyList()
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        var currentBytes = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val charCount = Character.charCount(codePoint)
            val piece = text.substring(index, index + charCount)
            val pieceBytes = piece.toByteArray(Charsets.UTF_8).size
            if (currentBytes + pieceBytes > limitBytes && current.isNotEmpty()) {
                chunks += current.toString()
                current.setLength(0)
                currentBytes = 0
            }
            current.append(piece)
            currentBytes += pieceBytes
            index += charCount
        }
        if (current.isNotEmpty()) chunks += current.toString()
        return chunks
    }

    /** Encode one client event into wire frames for [protocol] (long appends split into several). */
    fun encodeClientEvent(
        protocol: LiveWireProtocol,
        event: JsonObject,
    ): List<JsonObject> {
        if (protocol == LiveWireProtocol.LIVE) return listOf(event)
        val type = event["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val channel = FRAMELESS_APPEND_CHANNEL[type]
        if (channel != null) {
            return encodeFramelessAppend(event, channel)
        }
        val renamed = FRAMELESS_RENAMED[type] ?: return listOf(event)
        return listOf(
            buildJsonObject {
                event.forEach { (k, v) -> if (k != "type") put(k, v) }
                put("type", renamed)
            },
        )
    }

    /** Decode a server event from either dialect into the Live API shape the transport handles. */
    fun decodeServerEvent(event: JsonObject): JsonObject =
        when (event["type"]?.jsonPrimitive?.contentOrNull) {
            "delegation.created" -> decodeFramelessDelegation(event)
            "input_transcript.added" -> decodeFramelessTranscript("session.input_transcript.delta", event)
            "output_transcript.added" -> decodeFramelessTranscript("session.output_transcript.delta", event)
            else -> event
        }

    private fun encodeFramelessAppend(
        event: JsonObject,
        channel: String,
    ): List<JsonObject> {
        val delegation = event["delegation_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
        val text = event["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val eventId = event["event_id"]?.jsonPrimitive?.contentOrNull
        return chunkUtf8(text).mapIndexed { index, piece ->
            buildJsonObject {
                if (eventId != null) {
                    put("event_id", if (index == 0) eventId else "${eventId}_$index")
                }
                if (delegation != null) {
                    put("type", "delegation.context.append")
                    put("delegation_item_id", delegation)
                } else {
                    put("type", "session.context.append")
                }
                put("channel", channel)
                put(
                    "content",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("type", "input_text")
                                put("text", piece)
                            },
                        )
                    },
                )
            }
        }
    }

    private fun decodeFramelessDelegation(event: JsonObject): JsonObject {
        val item = event["item"] as? JsonObject
        val type = item?.get("type")?.jsonPrimitive?.contentOrNull
        val target = item?.get("target")?.jsonPrimitive?.contentOrNull
        val id = item?.get("id")?.jsonPrimitive?.contentOrNull
        if (type != "delegation" || target != "client" || id.isNullOrEmpty()) {
            return buildJsonObject { put("type", "delegation.ignored") }
        }
        return buildJsonObject {
            put("type", "session.delegation.created")
            put(
                "delegation",
                buildJsonObject {
                    put("id", id)
                    put("type", "delegation")
                    put("target", "client")
                },
            )
        }
    }

    private fun decodeFramelessTranscript(
        liveType: String,
        event: JsonObject,
    ): JsonObject {
        val item = event["item"] as? JsonObject
        val text =
            item
                ?.get("text")
                ?.jsonPrimitive
                ?.contentOrNull
                .orEmpty()
        return buildJsonObject {
            put("type", liveType)
            put("delta", text)
            item?.get("id")?.let { put("item_id", it) }
            item?.get("status")?.let { put("status", it) }
            event["start_ms"]?.let { put("start_ms", it) }
            event["end_ms"]?.let { put("end_ms", it) }
        }
    }
}

/** Empty or malformed tool text must not become a prompt. */
internal fun JsonObject?.toolText(key: String): String? =
    (this?.get(key) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }
