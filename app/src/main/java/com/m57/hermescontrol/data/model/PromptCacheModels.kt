package com.m57.hermescontrol.data.model

import com.m57.hermescontrol.data.ws.toAny
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Local prompt-cache miss ledger for one agent (`PromptCacheMiss` in the gateway contract).
 *
 * `observed` is the latest reply's `hit` | `miss` | `first` | `unreported`; `scope` is
 * `main` or `child` (a subagent's own agent). `writtenTokens` is what the provider reported
 * writing on unexpected misses (`writesUnknown` of them named no write counter);
 * `recachedTokens` is Hermes' estimate of what they did not read.
 */
data class PromptCacheMiss(
    val scope: String,
    val observed: String,
    val requests: Long,
    val expected: Long,
    val surprises: Long,
    val recachedTokens: Long,
    val writtenTokens: Long = 0L,
    val writesUnknown: Long = 0L,
    val last: PromptCacheMissReport? = null,
    val children: PromptCacheMissChildren? = null,
)

/** Content-free report of the latest prompt-cache miss. */
data class PromptCacheMissReport(
    val at: Double,
    val kind: String,
    val cause: String,
    val confidence: String,
    val readTokens: Long,
    val writeTokens: Long? = null,
    val promptTokens: Long,
    val divergedAt: String,
)

/** Subagent misses folded into their root chat. */
data class PromptCacheMissChildren(
    val expected: Long,
    val surprises: Long,
    val writtenTokens: Long,
    val last: PromptCacheMissReport? = null,
)

/**
 * Parse the `PromptCacheMiss` object from a raw/decoded JSON value (`cache_miss` or
 * `prompt_cache_miss`). Returns null when the value is not an object or misses a required
 * field, so partial/malformed ledgers never render as real zero counts.
 */
fun parsePromptCacheMiss(value: Any?): PromptCacheMiss? {
    val map = value.promptCacheMap() ?: return null
    return PromptCacheMiss(
        scope = map["scope"].promptCacheText() ?: return null,
        observed = map["observed"].promptCacheText() ?: return null,
        requests = map["requests"].promptCacheLong() ?: return null,
        expected = map["expected"].promptCacheLong() ?: return null,
        surprises = map["surprises"].promptCacheLong() ?: return null,
        recachedTokens = map["recached_tokens"].promptCacheLong() ?: return null,
        writtenTokens = map["written_tokens"].promptCacheLong() ?: 0L,
        writesUnknown = map["writes_unknown"].promptCacheLong() ?: 0L,
        last = parsePromptCacheMissReport(map["last"]),
        children = parsePromptCacheMissChildren(map["children"]),
    )
}

private fun parsePromptCacheMissReport(value: Any?): PromptCacheMissReport? {
    val map = value.promptCacheMap() ?: return null
    return PromptCacheMissReport(
        at = map["at"].promptCacheDouble() ?: return null,
        kind = map["kind"].promptCacheText() ?: return null,
        cause = map["cause"].promptCacheText() ?: return null,
        confidence = map["confidence"].promptCacheText() ?: return null,
        readTokens = map["read_tokens"].promptCacheLong() ?: return null,
        writeTokens = map["write_tokens"].promptCacheLong(),
        promptTokens = map["prompt_tokens"].promptCacheLong() ?: return null,
        divergedAt = map["diverged_at"].promptCacheText() ?: return null,
    )
}

private fun parsePromptCacheMissChildren(value: Any?): PromptCacheMissChildren? {
    val map = value.promptCacheMap() ?: return null
    return PromptCacheMissChildren(
        expected = map["expected"].promptCacheLong() ?: return null,
        surprises = map["surprises"].promptCacheLong() ?: return null,
        writtenTokens = map["written_tokens"].promptCacheLong() ?: return null,
        last = parsePromptCacheMissReport(map["last"]),
    )
}

private fun Any?.promptCacheMap(): Map<*, *>? =
    when (this) {
        is Map<*, *> -> this
        is JsonElement -> if (this is JsonNull) null else toAny() as? Map<*, *>
        else -> null
    }

private fun Any?.promptCacheText(): String? =
    when (this) {
        is String -> this
        is JsonPrimitive -> if (this is JsonNull) null else content
        else -> null
    }

private fun Any?.promptCacheLong(): Long? {
    fun Double.toIntegralLong(): Long? =
        takeIf { isFinite() && this % 1.0 == 0.0 && this >= Long.MIN_VALUE && this <= Long.MAX_VALUE }?.toLong()

    return when (this) {
        is Byte, is Short, is Int, is Long -> (this as Number).toLong()
        is Float, is Double -> (this as Number).toDouble().toIntegralLong()
        is Number -> toDouble().toIntegralLong()
        is JsonPrimitive -> if (this is JsonNull) null else longOrNull ?: doubleOrNull?.toIntegralLong()
        is String -> toLongOrNull() ?: toDoubleOrNull()?.toIntegralLong()
        else -> null
    }
}

private fun Any?.promptCacheDouble(): Double? =
    when (this) {
        is Number -> toDouble()
        is JsonPrimitive -> if (this is JsonNull) null else doubleOrNull ?: longOrNull?.toDouble()
        is String -> toDoubleOrNull()
        else -> null
    }?.takeIf { it.isFinite() }
