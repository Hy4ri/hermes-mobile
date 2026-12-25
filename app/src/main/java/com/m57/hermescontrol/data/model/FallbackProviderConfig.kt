package com.m57.hermescontrol.data.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull

/**
 * One entry in top-level `fallback_providers` (or legacy `fallback_model`) from `config.yaml`.
 *
 * Unknown per-entry keys (`key_env`, `api_mode`, `request_timeout_seconds`, `api_key`, ...)
 * are kept in [extraFields] so reordering or editing the chain over `PUT /api/config`
 * never strips advanced YAML options.
 */
data class FallbackProviderEntry(
    val provider: String,
    val model: String,
    val baseUrl: String? = null,
    val extraFields: Map<String, JsonElement> = emptyMap(),
) {
    fun routeKey(): Triple<String, String, String> =
        Triple(
            provider.trim().lowercase(),
            model.trim().lowercase(),
            baseUrl
                ?.trim()
                ?.trimEnd('/')
                ?.lowercase()
                .orEmpty(),
        )

    fun toJsonObject(): JsonObject =
        buildJsonObject {
            extraFields.forEach { (key, value) -> put(key, value) }
            put("provider", JsonPrimitive(provider.trim()))
            put("model", JsonPrimitive(model.trim()))
            val normalizedBaseUrl = baseUrl?.trim()?.trimEnd('/')
            if (!normalizedBaseUrl.isNullOrEmpty()) {
                put("base_url", JsonPrimitive(normalizedBaseUrl))
            }
        }
}

/**
 * Snapshot of the main-model fallback configuration from `GET /api/config`.
 */
data class FallbackProvidersConfig(
    val entries: List<FallbackProviderEntry> = emptyList(),
    val legacyEntries: List<FallbackProviderEntry> = emptyList(),
    val minSwitchResetSeconds: Double = 0.0,
) {
    /**
     * Build the minimal `PUT /api/config` patch for this state.
     *
     * `fallback_providers` is always sent because lists replace atomically on the backend.
     * `fallback.min_switch_reset_seconds` is only included when changed from
     * [previousMinSwitchResetSeconds] so untouched configs (and older gateways) stay clean.
     */
    fun toConfigPatch(previousMinSwitchResetSeconds: Double): Map<String, JsonElement> {
        val serializedEntries = JsonArray(entries.map { it.toJsonObject() })
        return buildMap {
            put("fallback_providers", serializedEntries)
            if (minSwitchResetSeconds != previousMinSwitchResetSeconds) {
                put(
                    "fallback",
                    buildJsonObject {
                        val number: Number =
                            if (minSwitchResetSeconds % 1.0 == 0.0) {
                                minSwitchResetSeconds.toLong()
                            } else {
                                minSwitchResetSeconds
                            }
                        put("min_switch_reset_seconds", JsonPrimitive(number))
                    },
                )
            }
        }
    }
}

private val FALLBACK_KNOWN_ENTRY_KEYS = setOf("provider", "model", "base_url")

private fun JsonObject.stringField(key: String): String? =
    (this[key] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

private fun parseFallbackEntry(element: JsonElement): FallbackProviderEntry? {
    val obj = element as? JsonObject ?: return null
    val provider = obj.stringField("provider") ?: return null
    val model = obj.stringField("model") ?: return null
    val baseUrl = obj.stringField("base_url")?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    val extras = obj.filterKeys { it !in FALLBACK_KNOWN_ENTRY_KEYS }
    return FallbackProviderEntry(
        provider = provider,
        model = model,
        baseUrl = baseUrl,
        extraFields = extras,
    )
}

private fun parseFallbackEntryList(raw: JsonElement?): List<FallbackProviderEntry> =
    when (raw) {
        is JsonArray -> raw.mapNotNull(::parseFallbackEntry)
        is JsonObject -> listOfNotNull(parseFallbackEntry(raw))
        else -> emptyList()
    }

/**
 * Parse `fallback_providers`, legacy `fallback_model`, and `fallback.min_switch_reset_seconds`
 * from a `GET /api/config` payload, matching `hermes_cli/fallback_config.py`.
 */
fun parseFallbackProvidersConfig(config: Map<String, JsonElement>): FallbackProvidersConfig {
    val entries =
        when (val raw = config["fallback_providers"]) {
            is JsonArray -> raw.mapNotNull(::parseFallbackEntry)
            else -> emptyList()
        }
    val legacyEntries = parseFallbackEntryList(config["fallback_model"])
    val fallbackSection = config["fallback"] as? JsonObject
    val resetSeconds =
        (fallbackSection?.get("min_switch_reset_seconds") as? JsonPrimitive)
            ?.doubleOrNull
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?: 0.0
    return FallbackProvidersConfig(
        entries = entries,
        legacyEntries = legacyEntries,
        minSwitchResetSeconds = resetSeconds,
    )
}

fun formatFallbackResetSeconds(seconds: Double): String =
    if (seconds % 1.0 == 0.0) {
        seconds.toLong().toString()
    } else {
        seconds.toString()
    }

/**
 * Parse user input for `fallback.min_switch_reset_seconds`.
 * Blank input maps to `0.0` (disabled / always switch); negative or non-numeric input returns `null`.
 */
fun parseFallbackResetSeconds(raw: String): Double? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return 0.0
    val parsed = trimmed.toDoubleOrNull() ?: return null
    return parsed.takeIf { it.isFinite() && it >= 0.0 }
}
