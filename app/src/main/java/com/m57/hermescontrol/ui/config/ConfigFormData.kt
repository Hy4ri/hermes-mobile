package com.m57.hermescontrol.ui.config

import com.m57.hermescontrol.data.model.ConfigSchemaResponse
import com.m57.hermescontrol.data.model.SchemaField
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

const val OTHER_CATEGORY = "Other"

data class ConfigCategory(
    val id: String,
    val count: Int,
    val isOther: Boolean = false,
)

/**
 * One renderable row of the config form: a schema-driven field or an
 * uncovered ("Other") config path. All rows are FLAT dot-paths — the nested
 * config response is flattened once on load so the form does O(1) lookups.
 */
data class ConfigRow(
    val key: String,
    val field: SchemaField?,
    val value: JsonElement?,
) {
    /** Human label: last path segment, underscores -> spaces. */
    val label: String =
        key
            .split(".")
            .last()
            .replace("_", " ")
            .replaceFirstChar { it.uppercase() }

    /** Search/display text of the current value. */
    val valueText: String = value?.let(::jsonText) ?: ""

    val category: String = if (field == null) OTHER_CATEGORY else field.category ?: "general"

    val isUncovered: Boolean = field == null
}

/**
 * Flatten a nested config map into dot-path -> value pairs.
 * Paths listed in [objectKeys] (schema fields with `type == "object"`) and
 * empty `JsonObject` blocks are kept intact instead of disappearing during recursion.
 */
fun flattenConfig(
    nested: Map<String, JsonElement>,
    objectKeys: Set<String> = emptySet(),
): Map<String, JsonElement> {
    val flat = mutableMapOf<String, JsonElement>()

    fun walk(
        prefix: String,
        map: Map<String, JsonElement>,
    ) {
        for ((key, value) in map) {
            val dotPath = if (prefix.isEmpty()) key else "$prefix.$key"
            if (value is JsonObject && dotPath !in objectKeys && value.isNotEmpty()) {
                walk(dotPath, value)
            } else {
                flat[dotPath] = value
            }
        }
    }
    walk("", nested)
    return flat
}

/**
 * Build the complete category list for the schema plus optional "Other":
 * 1. Priority categories from [ConfigSchemaResponse.category_order] that exist in the schema.
 * 2. Unlisted schema categories sorted alphabetically (matches the backend contract).
 * 3. [OTHER_CATEGORY] with the real uncovered count when [uncoveredPaths] is non-empty.
 */
fun orderedCategories(
    schema: ConfigSchemaResponse?,
    uncoveredPaths: List<String>,
): List<ConfigCategory> {
    val categoryCounts =
        schema
            ?.fields
            ?.values
            ?.groupingBy { it.category ?: "general" }
            ?.eachCount()
            .orEmpty()

    val priorityOrder = schema?.category_order.orEmpty()
    val prioritySeen = mutableSetOf<String>()
    val result = mutableListOf<ConfigCategory>()

    for (cat in priorityOrder) {
        val count = categoryCounts[cat] ?: continue
        if (prioritySeen.add(cat)) {
            result.add(ConfigCategory(id = cat, count = count))
        }
    }

    categoryCounts.keys
        .filterNot { it in prioritySeen }
        .sorted()
        .forEach { cat ->
            result.add(ConfigCategory(id = cat, count = categoryCounts.getValue(cat)))
        }

    if (uncoveredPaths.isNotEmpty()) {
        result.add(ConfigCategory(id = OTHER_CATEGORY, count = uncoveredPaths.size, isOther = true))
    }

    return result
}

/** Human-readable category name ("tool_loop_guardrails" -> "Tool loop guardrails"). */
fun formatCategoryName(category: String): String =
    category
        .replace("_", " ")
        .replaceFirstChar { it.uppercase() }

/** True when [dotPath] is a schema key or lives under one (ancestor-or-self). */
fun isCoveredBySchema(
    dotPath: String,
    schemaKeys: Set<String>,
): Boolean = schemaKeys.any { dotPath == it || dotPath.startsWith("$it.") }

/** Flat dot-paths present in config but not covered by the schema (sorted). */
fun collectUncoveredPaths(
    flatValues: Map<String, JsonElement>,
    schemaKeys: Set<String>,
): List<String> =
    flatValues.keys
        .filterNot { isCoveredBySchema(it, schemaKeys) }
        .sorted()

/**
 * Match a row against a search query. Covers the key, human label, schema
 * description, category, the CURRENT VALUE, and every select option.
 */
fun rowMatchesQuery(
    row: ConfigRow,
    query: String,
): Boolean {
    if (query.isBlank()) return true
    val q = query.lowercase()
    if (row.key.lowercase().contains(q)) return true
    if (row.label.lowercase().contains(q)) return true
    row.field?.let { field ->
        if (field.description?.lowercase()?.contains(q) == true) return true
        if (field.category?.lowercase()?.contains(q) == true) return true
        field.options?.let { options ->
            if (options.any { it.lowercase().contains(q) }) return true
        }
    }
    return row.valueText.lowercase().contains(q)
}

/** Stable text form of a JSON value for display and search. */
fun jsonText(value: JsonElement): String =
    when (value) {
        is JsonPrimitive -> value.content
        is JsonArray -> value.toString()
        is JsonObject -> value.toString()
    }
