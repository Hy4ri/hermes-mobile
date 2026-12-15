package com.m57.hermescontrol.voice.live

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceLiveWireCodecTest {
    @Test
    fun `parses live and frameless_bidi wire protocols`() {
        assertEquals(LiveWireProtocol.FRAMELESS_BIDI, VoiceLiveWireCodec.parseProtocol("frameless_bidi"))
        assertEquals(LiveWireProtocol.LIVE, VoiceLiveWireCodec.parseProtocol("live"))
        assertEquals(LiveWireProtocol.LIVE, VoiceLiveWireCodec.parseProtocol(null))
        assertEquals(LiveWireProtocol.LIVE, VoiceLiveWireCodec.parseProtocol("unknown"))
    }

    @Test
    fun `live dialect passes client events through unchanged`() {
        val event =
            buildJsonObject {
                put("type", "session.commentary.append")
                put("event_id", "say_1")
                put("delegation_id", "del_1")
                put("content", "Hello world")
            }

        val encoded = VoiceLiveWireCodec.encodeClientEvent(LiveWireProtocol.LIVE, event)

        assertEquals(listOf(event), encoded)
    }

    @Test
    fun `frameless_bidi translates commentary, thinking, instructions, and mute events`() {
        val commentary =
            buildJsonObject {
                put("type", "session.commentary.append")
                put("event_id", "say_1")
                put("delegation_id", "del_42")
                put("content", "Sunny in Lisbon.")
            }
        val encodedSay = VoiceLiveWireCodec.encodeClientEvent(LiveWireProtocol.FRAMELESS_BIDI, commentary)
        assertEquals(1, encodedSay.size)
        val sayFrame = encodedSay.single()
        assertEquals("delegation.context.append", sayFrame["type"]!!.jsonPrimitive.content)
        assertEquals("del_42", sayFrame["delegation_item_id"]!!.jsonPrimitive.content)
        assertEquals("speakable", sayFrame["channel"]!!.jsonPrimitive.content)
        assertEquals("say_1", sayFrame["event_id"]!!.jsonPrimitive.content)
        assertEquals(
            "Sunny in Lisbon.",
            sayFrame["content"]!!
                .jsonArray[0]
                .jsonObject["text"]!!
                .jsonPrimitive.content,
        )

        val thinking =
            buildJsonObject {
                put("type", "session.thinking.append")
                put("event_id", "think_1")
                put("content", "Searching flights")
            }
        val thinkFrame = VoiceLiveWireCodec.encodeClientEvent(LiveWireProtocol.FRAMELESS_BIDI, thinking).single()
        assertEquals("session.context.append", thinkFrame["type"]!!.jsonPrimitive.content)
        assertEquals("commentary", thinkFrame["channel"]!!.jsonPrimitive.content)

        val instructions =
            buildJsonObject {
                put("type", "session.instructions.append")
                put("event_id", "instr_1")
                put("content", "Respond concisely.")
            }
        val instrFrame = VoiceLiveWireCodec.encodeClientEvent(LiveWireProtocol.FRAMELESS_BIDI, instructions).single()
        assertEquals("session.context.append", instrFrame["type"]!!.jsonPrimitive.content)
        assertEquals("commentary", instrFrame["channel"]!!.jsonPrimitive.content)

        val mute =
            VoiceLiveWireCodec
                .encodeClientEvent(
                    LiveWireProtocol.FRAMELESS_BIDI,
                    buildJsonObject { put("type", "session.input_audio.mute") },
                ).single()
        assertEquals("input_audio.pause", mute["type"]!!.jsonPrimitive.content)

        val unmute =
            VoiceLiveWireCodec
                .encodeClientEvent(
                    LiveWireProtocol.FRAMELESS_BIDI,
                    buildJsonObject { put("type", "session.input_audio.unmute") },
                ).single()
        assertEquals("input_audio.resume", unmute["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun `frameless_bidi splits long appends on UTF-8 boundaries under 500 bytes`() {
        // Each '€' is 3 bytes in UTF-8; 250 * 3 = 750 bytes -> must split into 2 pieces <= 500 bytes each.
        val text = "€".repeat(250)
        val chunks = VoiceLiveWireCodec.chunkUtf8(text, limitBytes = 500)

        assertEquals(2, chunks.size)
        assertEquals(text, chunks.joinToString(""))
        assertTrue(chunks.all { it.toByteArray(Charsets.UTF_8).size <= 500 })

        val event =
            buildJsonObject {
                put("type", "session.commentary.append")
                put("event_id", "say_9")
                put("content", text)
            }
        val frames = VoiceLiveWireCodec.encodeClientEvent(LiveWireProtocol.FRAMELESS_BIDI, event)
        assertEquals(2, frames.size)
        assertEquals("say_9", frames[0]["event_id"]!!.jsonPrimitive.content)
        assertEquals("say_9_1", frames[1]["event_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `decodes frameless_bidi server events into live dialect`() {
        val delegation =
            VoiceLiveWireCodec.decodeServerEvent(
                buildJsonObject {
                    put("type", "delegation.created")
                    put(
                        "item",
                        buildJsonObject {
                            put("id", "del_7")
                            put("type", "delegation")
                            put("target", "client")
                        },
                    )
                },
            )
        assertEquals("session.delegation.created", delegation["type"]!!.jsonPrimitive.content)
        assertEquals("del_7", delegation["delegation"]!!.jsonObject["id"]!!.jsonPrimitive.content)

        val ignored =
            VoiceLiveWireCodec.decodeServerEvent(
                buildJsonObject {
                    put("type", "delegation.created")
                    put(
                        "item",
                        buildJsonObject {
                            put("id", "del_8")
                            put("type", "delegation")
                            put("target", "server")
                        },
                    )
                },
            )
        assertEquals("delegation.ignored", ignored["type"]!!.jsonPrimitive.content)

        val input =
            VoiceLiveWireCodec.decodeServerEvent(
                buildJsonObject {
                    put("type", "input_transcript.added")
                    put("start_ms", 100)
                    put("end_ms", 450)
                    put("item", buildJsonObject { put("text", "check Rome") })
                },
            )
        assertEquals("session.input_transcript.delta", input["type"]!!.jsonPrimitive.content)
        assertEquals("check Rome", input["delta"]!!.jsonPrimitive.content)
        assertEquals("100", input["start_ms"]!!.jsonPrimitive.content)

        val output =
            VoiceLiveWireCodec.decodeServerEvent(
                buildJsonObject {
                    put("type", "output_transcript.added")
                    put("start_ms", 500)
                    put("end_ms", 900)
                    put("item", buildJsonObject { put("text", "On it.") })
                },
            )
        assertEquals("session.output_transcript.delta", output["type"]!!.jsonPrimitive.content)
        assertEquals("On it.", output["delta"]!!.jsonPrimitive.content)
    }
}
