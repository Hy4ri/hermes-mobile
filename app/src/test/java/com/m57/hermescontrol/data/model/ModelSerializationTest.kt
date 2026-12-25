package com.m57.hermescontrol.data.model

import com.m57.hermescontrol.data.remote.OkHttpProvider
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelSerializationTest {
    private val json = OkHttpProvider.json

    @Test
    fun testSessionInfoDeserialization_pinnedToleratesIntAndBooleanAndString() {
        // Backend returns integer 0 (SQLite style)
        val jsonIntZero = """{"id": "s1", "pinned": 0}"""
        val s1 = json.decodeFromString<SessionInfo>(jsonIntZero)
        assertEquals(false, s1.pinned)

        // Backend returns integer 1
        val jsonIntOne = """{"id": "s2", "pinned": 1}"""
        val s2 = json.decodeFromString<SessionInfo>(jsonIntOne)
        assertEquals(true, s2.pinned)

        // Backend returns boolean false
        val jsonBoolFalse = """{"id": "s3", "pinned": false}"""
        val s3 = json.decodeFromString<SessionInfo>(jsonBoolFalse)
        assertEquals(false, s3.pinned)

        // Backend returns boolean true
        val jsonBoolTrue = """{"id": "s4", "pinned": true}"""
        val s4 = json.decodeFromString<SessionInfo>(jsonBoolTrue)
        assertEquals(true, s4.pinned)

        // Backend returns null or omitted
        val jsonNull = """{"id": "s5", "pinned": null}"""
        val s5 = json.decodeFromString<SessionInfo>(jsonNull)
        assertNull(s5.pinned)

        val jsonOmitted = """{"id": "s6"}"""
        val s6 = json.decodeFromString<SessionInfo>(jsonOmitted)
        assertNull(s6.pinned)

        // Backend returns string "1" / "0" / "true" / "false"
        val jsonStrOne = """{"id": "s7", "pinned": "1"}"""
        val s7 = json.decodeFromString<SessionInfo>(jsonStrOne)
        assertEquals(true, s7.pinned)

        val jsonStrFalse = """{"id": "s8", "pinned": "false"}"""
        val s8 = json.decodeFromString<SessionInfo>(jsonStrFalse)
        assertEquals(false, s8.pinned)
    }

    @Test
    fun testSessionInfoDeserialization_hiddenToleratesIntAndBooleanAndString() {
        val s1 = json.decodeFromString<SessionInfo>("""{"id": "s1", "hidden": 0}""")
        assertEquals(false, s1.hidden)

        val s2 = json.decodeFromString<SessionInfo>("""{"id": "s2", "hidden": 1}""")
        assertEquals(true, s2.hidden)

        val s3 = json.decodeFromString<SessionInfo>("""{"id": "s3", "hidden": false}""")
        assertEquals(false, s3.hidden)

        val s4 = json.decodeFromString<SessionInfo>("""{"id": "s4", "hidden": true}""")
        assertEquals(true, s4.hidden)

        val s5 = json.decodeFromString<SessionInfo>("""{"id": "s5", "hidden": null}""")
        assertNull(s5.hidden)

        val s6 = json.decodeFromString<SessionInfo>("""{"id": "s6"}""")
        assertNull(s6.hidden)

        val s7 = json.decodeFromString<SessionInfo>("""{"id": "s7", "hidden": "1"}""")
        assertEquals(true, s7.hidden)

        val s8 = json.decodeFromString<SessionInfo>("""{"id": "s8", "hidden": "false"}""")
        assertEquals(false, s8.hidden)
    }

    @Test
    fun testStatusResponseDeserialization_pressureUnknownDegrades() {
        val jsonStr =
            """
            {
                "memory": {
                    "pressure": "unknown",
                    "gateway_rss_mb": null,
                    "last_boot_unclean": false,
                    "last_boot_suspected_oom": false
                },
                "disk": {
                    "pressure": "unknown"
                }
            }
            """.trimIndent()
        val response = json.decodeFromString<StatusResponse>(jsonStr)
        assertEquals("unknown", response.memory?.pressure)
        assertNull(response.memory?.system_total_mb)
        assertEquals(false, response.memory?.last_boot_unclean)
        assertEquals("unknown", response.disk?.pressure)
        assertNull(response.disk?.total_mb)
        assertNull(response.disk?.free_mb)
    }

    @Test
    fun testModelAssignmentRequestSerialization_triStateReasoningEffort() {
        val unchangedJson =
            json
                .parseToJsonElement(
                    json.encodeToString(
                        ModelAssignmentRequest(
                            scope = "auxiliary",
                            task = "vision",
                            provider = "openrouter",
                            model = "google/gemini-2.5-flash",
                            reasoning_effort = ReasoningEffortUpdate.Unchanged,
                        ),
                    ),
                ).jsonObject
        assertFalse(unchangedJson.containsKey("reasoning_effort"))

        val inheritJson =
            json
                .parseToJsonElement(
                    json.encodeToString(
                        ModelAssignmentRequest(
                            scope = "auxiliary",
                            task = "vision",
                            provider = "openrouter",
                            model = "google/gemini-2.5-flash",
                            reasoning_effort = ReasoningEffortUpdate.Inherit,
                        ),
                    ),
                ).jsonObject
        assertTrue(inheritJson.containsKey("reasoning_effort"))
        assertEquals(JsonNull, inheritJson["reasoning_effort"])

        val levelJson =
            json
                .parseToJsonElement(
                    json.encodeToString(
                        ModelAssignmentRequest(
                            scope = "auxiliary",
                            task = "compression",
                            provider = "auto",
                            model = "",
                            reasoning_effort = ReasoningEffortUpdate.Level("none"),
                        ),
                    ),
                ).jsonObject
        assertEquals("none", levelJson["reasoning_effort"]?.jsonPrimitive?.content)
    }
}
