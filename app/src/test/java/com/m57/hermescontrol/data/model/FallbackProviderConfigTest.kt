package com.m57.hermescontrol.data.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackProviderConfigTest {
    @Test
    fun `parse preserves extra entry fields and skips malformed entries`() {
        val config =
            mapOf(
                "fallback_providers" to
                    JsonArray(
                        listOf(
                            JsonPrimitive("custom/raw-string-ignored"),
                            buildJsonObject {
                                put("provider", JsonPrimitive("openrouter"))
                                put("model", JsonPrimitive("anthropic/claude-sonnet-4"))
                                put("base_url", JsonPrimitive("https://openrouter.ai/api/v1/"))
                                put("key_env", JsonPrimitive("ALT_OR_KEY"))
                                put("request_timeout_seconds", JsonPrimitive(45))
                            },
                            buildJsonObject {
                                put("provider", JsonPrimitive("anthropic"))
                                // Missing model -> ignored by backend
                            },
                            buildJsonObject {
                                put("provider", JsonPrimitive("deepseek"))
                                put("model", JsonPrimitive("deepseek-chat"))
                            },
                        ),
                    ),
                "fallback" to
                    buildJsonObject {
                        put("min_switch_reset_seconds", JsonPrimitive(120))
                    },
            )

        val parsed = parseFallbackProvidersConfig(config)

        assertEquals(2, parsed.entries.size)
        assertEquals("openrouter", parsed.entries[0].provider)
        assertEquals("anthropic/claude-sonnet-4", parsed.entries[0].model)
        assertEquals("https://openrouter.ai/api/v1", parsed.entries[0].baseUrl)
        assertEquals(JsonPrimitive("ALT_OR_KEY"), parsed.entries[0].extraFields["key_env"])
        assertEquals(JsonPrimitive(45), parsed.entries[0].extraFields["request_timeout_seconds"])
        assertEquals(120.0, parsed.minSwitchResetSeconds, 0.0)
        assertTrue(parsed.legacyEntries.isEmpty())

        // Reordering and serializing keeps unknown per-entry fields intact
        val reordered = parsed.copy(entries = listOf(parsed.entries[1], parsed.entries[0]))
        val patch = reordered.toConfigPatch(previousMinSwitchResetSeconds = 120.0)
        assertFalse(patch.containsKey("fallback"))

        val serialized = patch.getValue("fallback_providers").jsonArray
        assertEquals(2, serialized.size)
        assertEquals("deepseek", serialized[0].jsonObject["provider"]?.jsonPrimitive?.content)
        val second = serialized[1].jsonObject
        assertEquals("openrouter", second["provider"]?.jsonPrimitive?.content)
        assertEquals("https://openrouter.ai/api/v1", second["base_url"]?.jsonPrimitive?.content)
        assertEquals("ALT_OR_KEY", second["key_env"]?.jsonPrimitive?.content)
        assertEquals(45, second["request_timeout_seconds"]?.jsonPrimitive?.content?.toInt())
    }

    @Test
    fun `parse reads legacy fallback_model as single object or array`() {
        val singleObj =
            parseFallbackProvidersConfig(
                mapOf(
                    "fallback_model" to
                        buildJsonObject {
                            put("provider", JsonPrimitive("anthropic"))
                            put("model", JsonPrimitive("claude-sonnet-4"))
                        },
                ),
            )
        assertEquals(1, singleObj.legacyEntries.size)
        assertEquals("anthropic", singleObj.legacyEntries.single().provider)

        val listObj =
            parseFallbackProvidersConfig(
                mapOf(
                    "fallback_model" to
                        JsonArray(
                            listOf(
                                buildJsonObject {
                                    put("provider", JsonPrimitive("openai"))
                                    put("model", JsonPrimitive("gpt-5"))
                                },
                                buildJsonObject {
                                    put("provider", JsonPrimitive("deepseek"))
                                    put("model", JsonPrimitive("deepseek-reasoner"))
                                },
                            ),
                        ),
                ),
            )
        assertEquals(2, listObj.legacyEntries.size)
        assertEquals("deepseek", listObj.legacyEntries[1].provider)
    }

    @Test
    fun `toConfigPatch writes fallback section only when minSwitchResetSeconds changes and allows empty clear`() {
        val cleared = FallbackProvidersConfig(entries = emptyList(), minSwitchResetSeconds = 90.0)
        val patch = cleared.toConfigPatch(previousMinSwitchResetSeconds = 0.0)

        assertEquals(JsonArray(emptyList()), patch["fallback_providers"])
        val fallbackSection = patch["fallback"] as JsonObject
        assertEquals("90", fallbackSection["min_switch_reset_seconds"]?.jsonPrimitive?.content)
    }

    @Test
    fun `parseFallbackResetSeconds handles blank, valid numbers, and invalid input`() {
        assertEquals(0.0, parseFallbackResetSeconds("")!!, 0.0)
        assertEquals(0.0, parseFallbackResetSeconds("   ")!!, 0.0)
        assertEquals(120.0, parseFallbackResetSeconds("120")!!, 0.0)
        assertEquals(2.5, parseFallbackResetSeconds("2.5")!!, 0.0)
        assertNull(parseFallbackResetSeconds("-5"))
        assertNull(parseFallbackResetSeconds("abc"))
        assertNull(parseFallbackResetSeconds("NaN"))
        assertNull(parseFallbackResetSeconds("Infinity"))
    }
}
