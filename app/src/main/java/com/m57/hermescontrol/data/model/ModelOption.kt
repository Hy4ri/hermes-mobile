package com.m57.hermescontrol.data.model
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PickerFallbackRoute(
    val model: String,
    val provider: String,
)

@Serializable
data class ModelOptionsResponse(
    val providers: List<ModelProvider>,
    val model: String = "",
    val provider: String = "",
    @SerialName("serving_fallback") val servingFallback: PickerFallbackRoute? = null,
)

@Serializable
data class ModelProvider(
    val slug: String,
    val name: String,
    val is_current: Boolean? = null,
    val is_user_defined: Boolean? = null,
    val models: List<String>? = null,
    val total_models: Int? = null,
    val source: String? = null,
    val authenticated: Boolean? = null,
    val auth_type: String? = null,
    val warning: String? = null,
    val selection_warnings: Map<String, String>? = null,
    val capabilities: Map<String, ModelCapabilities>? = null,
    val usage: ProviderUsage? = null,
    val limit: ProviderLimit? = null,
)

@Serializable
data class ProviderUsage(
    val windows: List<UsageWindow>? = null,
    val accounts: List<ProviderUsageAccount>? = null,
    val on_demand: Boolean? = null,
    val unavailable: Boolean? = null,
    val model_shares: List<ProviderUsageShare>? = null,
    val display_mode: String? = null,
    val precision: Int? = null,
    val warn_used_percent: Double? = null,
    val danger_used_percent: Double? = null,
    val show_unavailable: Boolean? = null,
    val summary_label: String? = null,
)

@Serializable
data class ProviderUsageAccount(
    val id: String? = null,
    val label: String? = null,
    val windows: List<UsageWindow>? = null,
    val state: String? = null,
    val resets_at: String? = null,
)

@Serializable
data class ProviderUsageShare(
    val model_id: String,
    val percent: Double,
)

@Serializable
data class UsageWindow(
    val label: String? = null,
    val used_percent: Double? = null,
    val resets_at: String? = null,
    val scope: String? = null,
)

@Serializable
data class ProviderLimit(
    val resets_at: String? = null,
    val scope: String? = null,
    val models: Map<String, String>? = null,
)

@Serializable
data class ModelCapabilities(
    val fast: Boolean? = null,
    val reasoning: Boolean? = null,
    /**
     * Daybreak eligibility (issue #420): the account's Codex catalog lists this model for
     * `daybreak_blue`. Present-and-true means the profile-wide Daybreak switch may be shown;
     * it does NOT mean Daybreak is enabled (`agent.daybreak` is read via config.get).
     */
    val daybreak: Boolean? = null,
    val can_disable_reasoning: Boolean? = null,
    val reasoning_efforts: List<String>? = null,
    val configured_effort: String? = null,
    val supports_tools: Boolean? = null,
    val supports_vision: Boolean? = null,
    val supports_reasoning: Boolean? = null,
    val context_window: Long? = null,
    val max_output_tokens: Long? = null,
    val model_family: String? = null,
)

val CANONICAL_REASONING_EFFORTS: List<String> =
    listOf("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra")

fun normalizeAdvertisedReasoningEfforts(raw: List<String>?): List<String>? {
    if (raw.isNullOrEmpty()) return null
    val advertised =
        raw.mapNotNull { it.trim().lowercase().takeIf(String::isNotEmpty) }.toSet()
    val filtered = CANONICAL_REASONING_EFFORTS.filter { it in advertised }
    return filtered.takeIf { it.isNotEmpty() }
}

val ModelCapabilities.normalizedReasoningEfforts: List<String>?
    get() = normalizeAdvertisedReasoningEfforts(reasoning_efforts)

val ModelCapabilities.reasoningSupport: Boolean?
    get() = supports_reasoning ?: reasoning

fun ModelCapabilities?.mergedWithCanonical(canonical: ModelCapabilities?): ModelCapabilities? {
    if (canonical == null) return this
    val catalog = this
    return ModelCapabilities(
        fast = catalog?.fast,
        reasoning = catalog?.reasoning,
        daybreak = catalog?.daybreak,
        can_disable_reasoning = catalog?.can_disable_reasoning,
        reasoning_efforts = canonical.reasoning_efforts?.takeIf { it.isNotEmpty() } ?: catalog?.reasoning_efforts,
        configured_effort = canonical.configured_effort?.takeIf { it.isNotBlank() } ?: catalog?.configured_effort,
        supports_tools = canonical.supports_tools ?: catalog?.supports_tools,
        supports_vision = canonical.supports_vision ?: catalog?.supports_vision,
        supports_reasoning = canonical.supports_reasoning ?: catalog?.supports_reasoning,
        context_window = canonical.context_window ?: catalog?.context_window,
        max_output_tokens = canonical.max_output_tokens ?: catalog?.max_output_tokens,
        model_family = canonical.model_family ?: catalog?.model_family,
    )
}

fun List<ModelProvider>.withModelInfoCapabilities(info: ModelInfoResponse?): List<ModelProvider> {
    val providerSlug = info?.provider?.takeIf { it.isNotBlank() } ?: return this
    val modelName = info.model?.takeIf { it.isNotBlank() } ?: return this
    val canonical = info.capabilities ?: return this
    var changed = false
    val enriched =
        map { provider ->
            if (
                provider.slug.equals(providerSlug, ignoreCase = true) &&
                provider.models.orEmpty().contains(modelName)
            ) {
                changed = true
                provider.copy(
                    capabilities =
                        provider.capabilities.orEmpty() +
                            (
                                modelName to
                                    (provider.capabilities?.get(modelName).mergedWithCanonical(canonical) ?: canonical)
                            ),
                )
            } else {
                provider
            }
        }
    return if (changed) enriched else this
}

@Serializable
data class PinnedModel(
    val providerSlug: String,
    val modelName: String,
)
