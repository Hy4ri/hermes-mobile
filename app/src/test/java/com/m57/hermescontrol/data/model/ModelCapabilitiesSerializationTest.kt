package com.m57.hermescontrol.data.model

import com.m57.hermescontrol.data.remote.OkHttpProvider
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelCapabilitiesSerializationTest {
    private val json = OkHttpProvider.json

    // #421: daybreak is new in v0.22.7. Since #420 Mobile consumes `daybreak`
    // (eligibility only); `ultrafast` is still not consumed.
    @Test
    fun mergedWithCanonical_preservesDaybreakFromCatalog() {
        val catalog = ModelCapabilities(fast = true, reasoning = true, daybreak = true)
        val canonical =
            ModelCapabilities(
                supports_vision = true,
                context_window = 128_000L,
            )

        val merged = catalog.mergedWithCanonical(canonical)

        assertEquals(true, merged?.daybreak)
        assertEquals(true, merged?.fast)
        assertEquals(true, merged?.supports_vision)
        assertEquals(128_000L, merged?.context_window)
    }

    @Test
    fun canonicalReasoning_takesPrecedenceOverLegacyField() {
        val value =
            json.decodeFromString<ModelOptionsResponse>(
                """
                {"providers":[{"slug":"test","name":"Test","capabilities":{
                  "model":{"reasoning":true,"supports_reasoning":false}
                }}]}
                """.trimIndent(),
            )

        assertEquals(
            false,
            value.providers
                .single()
                .capabilities
                ?.get("model")
                ?.reasoningSupport,
        )
    }

    @Test
    fun modelInfoCapabilities_enrichOnlyMatchingCatalogModel() {
        val catalog =
            listOf(
                ModelProvider(
                    slug = "openai",
                    name = "OpenAI",
                    models = listOf("gpt-5", "gpt-4o"),
                    capabilities =
                        mapOf(
                            "gpt-5" to ModelCapabilities(fast = true, reasoning = true),
                            "gpt-4o" to ModelCapabilities(fast = false, reasoning = false),
                        ),
                ),
            )
        val info =
            ModelInfoResponse(
                model = "gpt-5",
                provider = "openai",
                capabilities =
                    ModelCapabilities(
                        supports_tools = false,
                        supports_vision = true,
                        supports_reasoning = true,
                        context_window = 128000,
                        max_output_tokens = 4096,
                        model_family = "gpt-5",
                    ),
            )

        val enriched = catalog.withModelInfoCapabilities(info)

        val active = enriched.single().capabilities?.get("gpt-5")
        assertEquals(true, active?.fast)
        assertEquals(false, active?.supports_tools)
        assertEquals(true, active?.supports_vision)
        assertEquals(128000L, active?.context_window)
        assertEquals("gpt-5", active?.model_family)
        assertEquals(
            ModelCapabilities(fast = false, reasoning = false),
            enriched.single().capabilities?.get("gpt-4o"),
        )
    }

    @Test
    fun modelInfoCapabilities_doNotBleedIntoDifferentProviderOrModel() {
        val catalog =
            listOf(
                ModelProvider(
                    slug = "openai",
                    name = "OpenAI",
                    models = listOf("gpt-5"),
                    capabilities = mapOf("gpt-5" to ModelCapabilities(reasoning = true)),
                ),
            )
        val otherProfileInfo =
            ModelInfoResponse(
                model = "claude-sonnet-4-5",
                provider = "anthropic",
                capabilities = ModelCapabilities(supports_vision = true),
            )

        assertEquals(catalog, catalog.withModelInfoCapabilities(otherProfileInfo))
    }

    @Test
    fun reasoningEfforts_decodesWhenPresentAndDefaultsNullWhenAbsent() {
        val value =
            json.decodeFromString<ModelOptionsResponse>(
                """
                {"providers":[{"slug":"custom","name":"Custom","capabilities":{
                  "restricted":{"reasoning":true,"reasoning_efforts":["none","low","high","xhigh"]},
                  "legacy":{"reasoning":true}
                }}]}
                """.trimIndent(),
            )
        val caps = value.providers.single().capabilities
        assertEquals(listOf("none", "low", "high", "xhigh"), caps?.get("restricted")?.reasoning_efforts)
        assertNull(caps?.get("legacy")?.reasoning_efforts)
    }

    @Test
    fun mergedWithCanonical_preservesReasoningEffortsAcrossCatalogAndCanonical() {
        val catalog =
            ModelCapabilities(
                fast = true,
                reasoning = true,
                reasoning_efforts = listOf("none", "low", "high", "xhigh"),
            )
        val canonicalWithoutEfforts =
            ModelCapabilities(
                supports_vision = true,
                context_window = 128_000L,
            )
        val mergedFromCatalog = catalog.mergedWithCanonical(canonicalWithoutEfforts)
        assertEquals(listOf("none", "low", "high", "xhigh"), mergedFromCatalog?.reasoning_efforts)

        val canonicalWithEmpty = ModelCapabilities(reasoning_efforts = emptyList())
        assertEquals(
            listOf("none", "low", "high", "xhigh"),
            catalog.mergedWithCanonical(canonicalWithEmpty)?.reasoning_efforts,
        )

        val canonicalWithOverride = ModelCapabilities(reasoning_efforts = listOf("low", "high"))
        assertEquals(
            listOf("low", "high"),
            catalog.mergedWithCanonical(canonicalWithOverride)?.reasoning_efforts,
        )
    }

    @Test
    fun normalizeAdvertisedReasoningEfforts_filtersCanonicalOrderAndFallsBackOnEmpty() {
        assertNull(normalizeAdvertisedReasoningEfforts(null))
        assertNull(normalizeAdvertisedReasoningEfforts(emptyList()))
        assertNull(normalizeAdvertisedReasoningEfforts(listOf("bogus", " ")))
        assertEquals(
            listOf("none", "low", "high", "xhigh"),
            normalizeAdvertisedReasoningEfforts(listOf(" XHIGH ", "low", "unknown", "NONE", "High", "low")),
        )
    }

    @Test
    fun configuredEffort_decodesAndMergesAcrossCatalogAndCanonical() {
        val value =
            json.decodeFromString<ModelOptionsResponse>(
                """
                {"providers":[{"slug":"custom","name":"Custom","capabilities":{
                  "preset":{"reasoning":true,"configured_effort":"high"},
                  "legacy":{"reasoning":true}
                }}]}
                """.trimIndent(),
            )
        val caps = value.providers.single().capabilities
        assertEquals("high", caps?.get("preset")?.configured_effort)
        assertNull(caps?.get("legacy")?.configured_effort)

        val catalog = ModelCapabilities(reasoning = true, configured_effort = "medium")
        val canonicalWithout = ModelCapabilities(supports_vision = true)
        assertEquals("medium", catalog.mergedWithCanonical(canonicalWithout)?.configured_effort)

        val canonicalWith = ModelCapabilities(configured_effort = "xhigh")
        assertEquals("xhigh", catalog.mergedWithCanonical(canonicalWith)?.configured_effort)
    }
}
