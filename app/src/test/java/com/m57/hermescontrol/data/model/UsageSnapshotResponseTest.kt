package com.m57.hermescontrol.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Parser tests for the `session.usage` WS RPC result.
 *
 * The WS event parser (`JsonRpcModels.toAny`) decodes JSON numbers as Double,
 * so the parser reads counts through [Number] — tests use Double literals to
 * mirror the real wire shape.
 */
class UsageSnapshotResponseTest {
    private fun completePayload(): Map<String, Any?> =
        mapOf(
            "model" to "provider/model",
            "provider" to "openrouter",
            "input" to 13_000L,
            "output" to 2_700L,
            "reasoning" to 1_100L,
            "prompt" to 48_000L,
            "completion" to 2_700L,
            "total" to 50_700L,
            "calls" to 5L,
            "compressions" to 2,
            "context_used" to 12_345L,
            "context_max" to 200_000L,
            "context_percent" to 6,
            "context_source" to "compressor",
            "context_estimated" to true,
            "cache_hit_pct" to 42,
            "cache_read" to 1_200L,
            "cache_write" to 300L,
            "avg_latency_s" to 0.75,
            "avg_tps" to 42.5,
            "active_subagents" to 1,
            "dev_credits_spent_micros" to 9_000L,
            "cost_usd" to 0.0125,
            "cost_status" to "estimated",
            "cost_source" to "gateway",
            "credits_lines" to listOf("line one", "line two"),
        )

    @Test
    fun `complete direct payload maps every usage field`() {
        val parsed = parseUsageSnapshot(completePayload())

        assertEquals("provider/model", parsed?.model)
        assertEquals("openrouter", parsed?.provider)
        assertEquals(13_000L, parsed?.inputTokens)
        assertEquals(2_700L, parsed?.outputTokens)
        assertEquals(1_100L, parsed?.reasoningTokens)
        assertEquals(48_000L, parsed?.promptTokens)
        assertEquals(2_700L, parsed?.completionTokens)
        assertEquals(50_700L, parsed?.totalTokens)
        assertEquals(5L, parsed?.apiCalls)
        assertEquals(2, parsed?.compressions)
        assertEquals(12_345L, parsed?.contextUsed)
        assertEquals(200_000L, parsed?.contextMax)
        assertEquals(6, parsed?.contextPercent)
        assertEquals("compressor", parsed?.contextSource)
        assertEquals(true, parsed?.contextEstimated)
        assertEquals(42, parsed?.cacheHitPercent)
        assertEquals(1_200L, parsed?.cacheReadTokens)
        assertEquals(300L, parsed?.cacheWriteTokens)
        assertEquals(0.75, parsed?.avgLatencySeconds ?: 0.0, 0.001)
        assertEquals(42.5, parsed?.avgTps ?: 0.0, 0.001)
        assertEquals(1, parsed?.activeSubagents)
        assertEquals(9_000L, parsed?.devCreditsSpentMicros)
        assertEquals(0.0125, parsed?.costUsd ?: 0.0, 0.0001)
        assertEquals("estimated", parsed?.costStatus)
        assertEquals("gateway", parsed?.costSource)
        assertEquals(listOf("line one", "line two"), parsed?.creditsLines)
    }

    @Test
    fun `nested usage envelope and JsonObject map correctly`() {
        val json =
            Json.parseToJsonElement(
                """{"usage":{"model":"m","input":100,"output":200,"reasoning":50,"prompt":300,"completion":200,"total":300,"calls":2,"context_used":400,"context_max":1000,"avg_tps":12.5,"context_estimated":false,"credits_lines":["credit"]}}""",
            ) as JsonObject

        val parsed = parseUsageSnapshot(json)

        assertEquals("m", parsed?.model)
        assertEquals(100L, parsed?.inputTokens)
        assertEquals(200L, parsed?.outputTokens)
        assertEquals(50L, parsed?.reasoningTokens)
        assertEquals(2L, parsed?.apiCalls)
        assertEquals(12.5, parsed?.avgTps ?: 0.0, 0.001)
        assertEquals(false, parsed?.contextEstimated)
        assertEquals(listOf("credit"), parsed?.creditsLines)
    }

    @Test
    fun `estimated cost alias and provider map correctly`() {
        val parsed =
            parseUsageSnapshot(
                mapOf(
                    "provider" to "openrouter",
                    "estimated_cost_usd" to 0.0813,
                    "cost_status" to "estimated",
                    "cost_source" to "gateway",
                ),
            )

        assertEquals("openrouter", parsed?.provider)
        assertEquals(0.0813, parsed?.costUsd ?: 0.0, 0.0001)
        assertEquals("estimated", parsed?.costStatus)
        assertEquals("gateway", parsed?.costSource)
    }

    @Test
    fun `numeric strings booleans and large Long values are preserved`() {
        val parsed =
            parseUsageSnapshot(
                mapOf(
                    "input" to "2147483648",
                    "output" to JsonPrimitive("9223372036854770000"),
                    "context_estimated" to "true",
                    "avg_tps" to "42.25",
                ),
            )

        assertEquals(2_147_483_648L, parsed?.inputTokens)
        assertEquals(9_223_372_036_854_770_000L, parsed?.outputTokens)
        assertEquals(true, parsed?.contextEstimated)
        assertEquals(42.25, parsed?.avgTps ?: 0.0, 0.001)
    }

    @Test
    fun `missing and malformed optional fields remain unavailable`() {
        val parsed =
            parseUsageSnapshot(
                buildJsonObject {
                    put("input", JsonPrimitive("not-a-number"))
                    put("context_estimated", JsonPrimitive("maybe"))
                    put("avg_tps", JsonPrimitive("NaN"))
                    put("credits_lines", JsonPrimitive("not-a-list"))
                },
            )

        assertNull(parsed?.inputTokens)
        assertNull(parsed?.outputTokens)
        assertNull(parsed?.contextEstimated)
        assertNull(parsed?.avgTps)
        assertNull(parsed?.creditsLines)
    }

    @Test
    fun `compressions parses from Double and Int`() {
        assertEquals(2, parseUsageSnapshot(mapOf("compressions" to 2.0))?.compressions)
        assertEquals(0, parseUsageSnapshot(mapOf("compressions" to 0))?.compressions)
    }

    @Test
    fun `missing compressions key parses to null`() {
        val parsed = parseUsageSnapshot(mapOf("calls" to 12.0, "total" to 5000.0))
        assertNull(parsed?.compressions)
    }

    @Test
    fun `non-map result returns null`() {
        assertNull(parseUsageSnapshot(null))
        assertNull(parseUsageSnapshot("oops"))
        assertNull(parseUsageSnapshot(listOf(1.0)))
    }

    @Test
    fun `JsonObject and JsonPrimitive payloads parse successfully`() {
        val json =
            kotlinx.serialization.json.buildJsonObject {
                put("compressions", kotlinx.serialization.json.JsonPrimitive(3))
                put("context_used", kotlinx.serialization.json.JsonPrimitive(12000))
                put("context_max", kotlinx.serialization.json.JsonPrimitive(200000))
                put("total", kotlinx.serialization.json.JsonPrimitive(50000))
                put("avg_tps", kotlinx.serialization.json.JsonPrimitive(45.5))
            }

        val parsed = parseUsageSnapshot(json)

        assertEquals(3, parsed?.compressions)
        assertEquals(12000L, parsed?.contextUsed)
        assertEquals(200000L, parsed?.contextMax)
        assertEquals(50000L, parsed?.totalTokens)
        assertEquals(45.5, parsed?.avgTps ?: 0.0, 0.001)
    }

    @Test
    fun `deltaFrom derives independent cumulative fields and copies rolling values`() {
        val baseline =
            UsageSnapshotResponse(
                inputTokens = 10_000,
                outputTokens = 2_000,
                reasoningTokens = 800,
                promptTokens = 40_000,
                completionTokens = 2_000,
                totalTokens = 42_000,
                apiCalls = 3,
                cacheReadTokens = 100,
                cacheWriteTokens = 50,
                costUsd = 1.0,
            )
        val final =
            UsageSnapshotResponse(
                inputTokens = 13_000,
                outputTokens = 2_700,
                reasoningTokens = 1_100,
                promptTokens = 48_000,
                completionTokens = 2_700,
                totalTokens = 50_700,
                apiCalls = 5,
                cacheReadTokens = 180,
                cacheWriteTokens = 75,
                costUsd = 1.25,
                avgTps = 42.5,
                avgLatencySeconds = 0.75,
            )

        val turn = final.deltaFrom(baseline)

        assertEquals(3_000L, turn.inputTokens)
        assertEquals(700L, turn.outputTokens)
        assertEquals(300L, turn.reasoningTokens)
        assertEquals(8_000L, turn.promptTokens)
        assertEquals(700L, turn.completionTokens)
        assertEquals(8_700L, turn.totalTokens)
        assertEquals(2L, turn.apiCalls)
        assertEquals(80L, turn.cacheReadTokens)
        assertEquals(25L, turn.cacheWriteTokens)
        assertEquals(0.25, turn.costUsd ?: 0.0, 0.001)
        assertEquals(42.5, turn.avgTps ?: 0.0, 0.001)
    }

    @Test
    fun `deltaFrom treats missing reset and equal counters correctly`() {
        val baseline = UsageSnapshotResponse(outputTokens = 5_000, inputTokens = 10, totalTokens = 10)
        val reset = UsageSnapshotResponse(outputTokens = 100, inputTokens = 20, totalTokens = 20)
        val equal = UsageSnapshotResponse(outputTokens = 5_000, inputTokens = 10, totalTokens = 10)

        assertNull(reset.deltaFrom(baseline).outputTokens)
        assertNull(UsageSnapshotResponse(outputTokens = 6).deltaFrom(baseline).outputTokens)
        assertEquals(0L, equal.deltaFrom(baseline).outputTokens)
        assertEquals(0L, equal.deltaFrom(baseline).inputTokens)
        assertEquals(0L, equal.deltaFrom(baseline).totalTokens)
    }

    @Test
    fun `parses the session stats field names`() {
        val stats =
            parseUsageSnapshot(
                buildJsonObject {
                    put("model", "m")
                    put("input_tokens", 10)
                    put("output_tokens", 20)
                    put("total_tokens", 30)
                    put("api_calls", 2)
                    put("compression_count", 3)
                    put("context_tokens", 400)
                    put("context_length", 1000)
                    put("tokens_per_s", 12.5)
                },
            )
        assertEquals(10L, stats?.inputTokens)
        assertEquals(20L, stats?.outputTokens)
        assertEquals(30L, stats?.totalTokens)
        assertEquals(2L, stats?.apiCalls)
        assertEquals(3, stats?.compressions)
        assertEquals(400L, stats?.contextUsed)
        assertEquals(1000L, stats?.contextMax)
        assertEquals(12.5, stats?.avgTps)
    }

    private fun cacheMissPayload(observed: String = "miss"): Map<String, Any?> =
        mapOf(
            "scope" to "main",
            "observed" to observed,
            "requests" to 12.0,
            "expected" to 1.0,
            "surprises" to 2.0,
            "recached_tokens" to 4096.0,
            "written_tokens" to 2048.0,
            "writes_unknown" to 1.0,
            "last" to
                mapOf(
                    "at" to 1_734_999_000.25,
                    "kind" to "surprise",
                    "cause" to "tools_changed",
                    "confidence" to "likely",
                    "read_tokens" to 1024.0,
                    "write_tokens" to null,
                    "prompt_tokens" to 8192.0,
                    "diverged_at" to "tools",
                ),
            "children" to
                mapOf(
                    "expected" to 0.0,
                    "surprises" to 1.0,
                    "written_tokens" to 512.0,
                    "last" to null,
                ),
        )

    @Test
    fun `nested usage cache_miss parses the full prompt cache ledger`() {
        val parsed =
            parseUsageSnapshot(
                mapOf(
                    "usage" to
                        mapOf(
                            "calls" to 4L,
                            "cache_warm_until" to 1_735_000_000.5,
                            "cache_miss" to cacheMissPayload(),
                        ),
                ),
            )

        assertEquals(1_735_000_000.5, parsed?.promptCacheWarmUntil ?: 0.0, 0.001)
        val miss = parsed?.promptCacheMiss
        assertNotNull(miss)
        assertEquals("main", miss?.scope)
        assertEquals("miss", miss?.observed)
        assertEquals(12L, miss?.requests)
        assertEquals(1L, miss?.expected)
        assertEquals(2L, miss?.surprises)
        assertEquals(4096L, miss?.recachedTokens)
        assertEquals(2048L, miss?.writtenTokens)
        assertEquals(1L, miss?.writesUnknown)
        val last = miss?.last
        assertNotNull(last)
        assertEquals(1_734_999_000.25, last?.at ?: 0.0, 0.001)
        assertEquals("surprise", last?.kind)
        assertEquals("tools_changed", last?.cause)
        assertEquals("likely", last?.confidence)
        assertEquals(1024L, last?.readTokens)
        assertNull(last?.writeTokens)
        assertEquals(8192L, last?.promptTokens)
        assertEquals("tools", last?.divergedAt)
        assertEquals(0L, miss?.children?.expected)
        assertEquals(1L, miss?.children?.surprises)
        assertEquals(512L, miss?.children?.writtenTokens)
        assertNull(miss?.children?.last)
    }

    @Test
    fun `top-level prompt_cache_miss and stats spelling parse too`() {
        val parsed =
            parseUsageSnapshot(
                mapOf(
                    "api_calls" to 1L,
                    "prompt_cache_warm_until" to 99.0,
                    "prompt_cache_miss" to
                        mapOf(
                            "scope" to "child",
                            "observed" to "unreported",
                            "requests" to 0L,
                            "expected" to 0L,
                            "surprises" to 0L,
                            "recached_tokens" to 0L,
                        ),
                ),
            )

        assertEquals(99.0, parsed?.promptCacheWarmUntil ?: 0.0, 0.001)
        assertEquals("child", parsed?.promptCacheMiss?.scope)
        assertEquals("unreported", parsed?.promptCacheMiss?.observed)
        assertEquals(0L, parsed?.promptCacheMiss?.writtenTokens)
        assertNull(parsed?.promptCacheMiss?.last)
        assertNull(parsed?.promptCacheMiss?.children)
    }

    @Test
    fun `malformed cache ledger is ignored instead of rendering zero counts`() {
        val missingRequired = mapOf("scope" to "main", "observed" to "miss")

        assertNull(parseUsageSnapshot(mapOf("cache_miss" to missingRequired))?.promptCacheMiss)
        assertNull(parseUsageSnapshot(mapOf("cache_miss" to "oops"))?.promptCacheMiss)
    }

    @Test
    fun `mergeWith keeps partial tick cache fields but a complete tick clears or replaces them`() {
        val previousMiss = parsePromptCacheMiss(cacheMissPayload())!!
        val previous =
            UsageSnapshotResponse(
                apiCalls = 2,
                promptCacheWarmUntil = 100.0,
                promptCacheMiss = previousMiss,
            )

        val partial = UsageSnapshotResponse(outputTokens = 300)
        val kept = partial.mergeWith(previous)
        assertEquals(100.0, kept.promptCacheWarmUntil ?: 0.0, 0.001)
        assertEquals(previousMiss, kept.promptCacheMiss)

        val completeWithoutCache = UsageSnapshotResponse(apiCalls = 3)
        val cleared = completeWithoutCache.mergeWith(previous)
        assertNull(cleared.promptCacheWarmUntil)
        assertNull(cleared.promptCacheMiss)

        val replacementMiss = parsePromptCacheMiss(cacheMissPayload(observed = "hit"))!!
        val completeWithCache =
            UsageSnapshotResponse(
                apiCalls = 4,
                promptCacheWarmUntil = 200.0,
                promptCacheMiss = replacementMiss,
            )
        val replaced = completeWithCache.mergeWith(previous)
        assertEquals(200.0, replaced.promptCacheWarmUntil ?: 0.0, 0.001)
        assertEquals(replacementMiss, replaced.promptCacheMiss)
    }
}
