package com.m57.hermescontrol.data.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class EffectiveAuxiliaryRoute(
    val provider: String = "",
    val model: String = "",
    val base_url: String = "",
)

@Serializable
data class AuxiliaryTaskAssignment(
    val task: String,
    val provider: String = "auto",
    val model: String = "",
    val base_url: String? = null,
    val reasoning_effort: String? = null,
    val local_endpoint: Boolean? = null,
    val label: String? = null,
    val hint: String? = null,
    val plugin: String? = null,
    val inherit_from: String? = null,
    val effective: EffectiveAuxiliaryRoute? = null,
) {
    val isAuto: Boolean
        get() = provider.isBlank() || provider.equals("auto", ignoreCase = true)
}

@Serializable
data class AuxiliaryModelsResponse(
    val tasks: List<AuxiliaryTaskAssignment>,
    val main: MainModelAssignment,
)

@Serializable
data class MainModelAssignment(
    val provider: String,
    val model: String,
)

@Serializable
data class MoaModelSlot(
    val provider: String,
    val model: String,
    val reasoning_effort: String? = null,
    val enabled: Boolean = true,
)

@Serializable
data class MoaConfigPreset(
    val reference_models: List<MoaModelSlot>,
    val aggregator: MoaModelSlot,
    // null = omitted from API calls (provider default); the backend sends null when unset.
    val reference_temperature: Double? = null,
    val aggregator_temperature: Double? = null,
    val reference_timeout: Double? = null,
    val degraded_reference_policy: String = "loud",
    val fanout: String? = null,
    val max_tokens: Int = 4096,
    val enabled: Boolean = true,
)

@Serializable
data class MoaConfigResponse(
    val default_preset: String = "",
    val active_preset: String = "",
    val presets: Map<String, MoaConfigPreset> = emptyMap(),
    val reference_models: List<MoaModelSlot> = emptyList(),
    val aggregator: MoaModelSlot = MoaModelSlot("", ""),
    // null = omitted from API calls (provider default); the backend sends null when unset.
    val reference_temperature: Double? = null,
    val aggregator_temperature: Double? = null,
    val reference_timeout: Double? = null,
    val degraded_reference_policy: String = "loud",
    val fanout: String? = null,
    val max_tokens: Int = 4096,
    val enabled: Boolean = true,
)

/**
 * Tri-state update for `POST /api/model/set`'s `reasoning_effort` field on auxiliary slots.
 * The gateway inspects `model_fields_set` to distinguish an omitted field (leave existing value
 * untouched) from an explicit JSON `null` (clear override and inherit main effort).
 */
sealed interface ReasoningEffortUpdate {
    data object Unchanged : ReasoningEffortUpdate

    data object Inherit : ReasoningEffortUpdate

    data class Level(
        val value: String,
    ) : ReasoningEffortUpdate
}

@Serializable(with = ModelAssignmentRequestSerializer::class)
data class ModelAssignmentRequest(
    val confirm_expensive_model: Boolean = false,
    val scope: String,
    val provider: String,
    val model: String,
    val base_url: String? = null,
    val task: String? = null,
    val reasoning_effort: ReasoningEffortUpdate = ReasoningEffortUpdate.Unchanged,
)

object ModelAssignmentRequestSerializer : KSerializer<ModelAssignmentRequest> {
    override val descriptor: SerialDescriptor = JsonObject.serializer().descriptor

    override fun serialize(
        encoder: Encoder,
        value: ModelAssignmentRequest,
    ) {
        val jsonEncoder =
            encoder as? JsonEncoder
                ?: throw SerializationException("ModelAssignmentRequest supports JSON encoding only")
        val payload =
            buildJsonObject {
                if (value.confirm_expensive_model) {
                    put("confirm_expensive_model", JsonPrimitive(true))
                }
                put("scope", JsonPrimitive(value.scope))
                put("provider", JsonPrimitive(value.provider))
                put("model", JsonPrimitive(value.model))
                value.base_url?.let { put("base_url", JsonPrimitive(it)) }
                value.task?.let { put("task", JsonPrimitive(it)) }
                when (val effort = value.reasoning_effort) {
                    ReasoningEffortUpdate.Unchanged -> Unit
                    ReasoningEffortUpdate.Inherit -> put("reasoning_effort", JsonNull)
                    is ReasoningEffortUpdate.Level -> put("reasoning_effort", JsonPrimitive(effort.value))
                }
            }
        jsonEncoder.encodeJsonElement(payload)
    }

    override fun deserialize(decoder: Decoder): ModelAssignmentRequest {
        val jsonDecoder =
            decoder as? JsonDecoder
                ?: throw SerializationException("ModelAssignmentRequest supports JSON decoding only")
        val obj = jsonDecoder.decodeJsonElement().jsonObject
        val effort =
            if (!obj.containsKey("reasoning_effort")) {
                ReasoningEffortUpdate.Unchanged
            } else {
                val elem = obj["reasoning_effort"]
                if (elem == null || elem is JsonNull) {
                    ReasoningEffortUpdate.Inherit
                } else {
                    elem.jsonPrimitive.contentOrNull
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { ReasoningEffortUpdate.Level(it) }
                        ?: ReasoningEffortUpdate.Inherit
                }
            }
        return ModelAssignmentRequest(
            confirm_expensive_model = obj["confirm_expensive_model"]?.jsonPrimitive?.booleanOrNull ?: false,
            scope = obj["scope"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            provider = obj["provider"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            model = obj["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            base_url = obj["base_url"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull,
            task = obj["task"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull,
            reasoning_effort = effort,
        )
    }
}

@Serializable
data class ModelAssignmentResponse(
    val confirm_message: String? = null,
    val confirm_required: Boolean? = null,
    val ok: Boolean = false,
    val scope: String? = null,
    val provider: String? = null,
    val model: String? = null,
    val reasoning_effort: String? = null,
    val tasks: List<String>? = null,
    val reset: Boolean? = null,
)
