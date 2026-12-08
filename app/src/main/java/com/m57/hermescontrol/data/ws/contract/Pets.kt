package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder

/**
 * Preserves exact camelCase `@SerialName` keys for `pet.*` RPC payloads when the
 * shared `OkHttpProvider.json` uses `JsonNamingStrategy.SnakeCase`.
 */
internal class PetWireSerializer<T>(
    private val delegate: KSerializer<T>,
) : KSerializer<T> {
    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun serialize(
        encoder: Encoder,
        value: T,
    ) {
        val jsonEncoder = encoder as? JsonEncoder
        if (jsonEncoder != null) {
            jsonEncoder.encodeJsonElement(plainJson.encodeToJsonElement(delegate, value))
        } else {
            delegate.serialize(encoder, value)
        }
    }

    override fun deserialize(decoder: Decoder): T {
        val jsonDecoder = decoder as? JsonDecoder
        return if (jsonDecoder != null) {
            plainJson.decodeFromJsonElement(delegate, jsonDecoder.decodeJsonElement())
        } else {
            delegate.deserialize(decoder)
        }
    }

    private companion object {
        val plainJson =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = false
            }
    }
}

@Serializable
data class PetInfoParams(
    @SerialName("knownRevision") val knownRevision: String? = null,
)

@Serializable
data class PetInfoResult(
    @SerialName("enabled") val enabled: Boolean = false,
    @SerialName("slug") val slug: String? = null,
    @SerialName("displayName") val displayName: String? = null,
    @SerialName("mime") val mime: String? = null,
    @SerialName("spritesheetBase64") val spritesheetBase64: String? = null,
    @SerialName("spritesheetRevision") val spritesheetRevision: String? = null,
    @SerialName("spritesheetUnchanged") val spritesheetUnchanged: Boolean? = null,
    @SerialName("frameW") val frameW: Int? = null,
    @SerialName("frameH") val frameH: Int? = null,
    @SerialName("framesPerState") val framesPerState: Int? = null,
    @SerialName("framesByState") val framesByState: Map<String, Int>? = null,
    @SerialName("framesByRow") val framesByRow: Map<String, Int>? = null,
    @SerialName("loopMs") val loopMs: Int? = null,
    @SerialName("scale") val scale: Double? = null,
    @SerialName("stateRows") val stateRows: List<String>? = null,
)

@Serializable
data class PetInfoMetaResult(
    @SerialName("enabled") val enabled: Boolean = false,
    @SerialName("slug") val slug: String? = null,
    @SerialName("displayName") val displayName: String? = null,
    @SerialName("scale") val scale: Double? = null,
    @SerialName("spritesheetRevision") val spritesheetRevision: String? = null,
)

@Serializable
data class PetGalleryParams(
    @SerialName("localOnly") val localOnly: Boolean = false,
)

@Serializable
data class PetGalleryEntry(
    @SerialName("slug") val slug: String,
    @SerialName("displayName") val displayName: String,
    @SerialName("installed") val installed: Boolean = false,
    @SerialName("spritesheetUrl") val spritesheetUrl: String = "",
    @SerialName("curated") val curated: Boolean? = null,
    @SerialName("generated") val generated: Boolean = false,
)

@Serializable
data class PetGalleryResult(
    @SerialName("enabled") val enabled: Boolean = false,
    @SerialName("active") val active: String = "",
    @SerialName("pets") val pets: List<PetGalleryEntry> = emptyList(),
)

@Serializable
data class PetSlugParams(
    @SerialName("slug") val slug: String,
)

@Serializable
data class PetSlugResult(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("slug") val slug: String = "",
    @SerialName("displayName") val displayName: String? = null,
)

@Serializable
data class PetRenameParams(
    @SerialName("slug") val slug: String,
    @SerialName("name") val name: String,
)

@Serializable
data class PetExportResult(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("filename") val filename: String = "",
    @SerialName("zipBase64") val zipBase64: String = "",
)

@Serializable
data class PetThumbParams(
    @SerialName("slug") val slug: String,
    @SerialName("url") val url: String? = null,
)

@Serializable
data class PetThumbResult(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("slug") val slug: String = "",
    @SerialName("dataUri") val dataUri: String? = null,
)

@Serializable
data class PetOkResult(
    @SerialName("ok") val ok: Boolean = true,
)

@Serializable
data class PetScaleParams(
    @SerialName("scale") val scale: Double? = null,
)

@Serializable
data class PetScaleResult(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("scale") val scale: Double = 0.33,
)

@Serializable
data class PetCancelParams(
    @SerialName("token") val token: String? = null,
)

@Serializable
data class PetGenProvider(
    @SerialName("name") val name: String,
    @SerialName("label") val label: String,
    @SerialName("default") val default: Boolean = false,
)

@Serializable
data class PetGenerateStatusResult(
    @SerialName("available") val available: Boolean = false,
    @SerialName("providers") val providers: List<PetGenProvider> = emptyList(),
)

@Serializable
data class PetGenerateParams(
    @SerialName("prompt") val prompt: String? = null,
    @SerialName("referenceImage") val referenceImage: String? = null,
    @SerialName("count") val count: Int? = null,
    @SerialName("style") val style: String? = null,
    @SerialName("provider") val provider: String? = null,
)

@Serializable
data class PetDraft(
    @SerialName("index") val index: Int,
    @SerialName("dataUri") val dataUri: String,
)

@Serializable
data class PetGenerateResult(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("token") val token: String = "",
    @SerialName("drafts") val drafts: List<PetDraft> = emptyList(),
)

@Serializable
data class PetHatchParams(
    @SerialName("token") val token: String,
    @SerialName("name") val name: String,
    @SerialName("cancelToken") val cancelToken: String? = null,
    @SerialName("index") val index: Int? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("prompt") val prompt: String? = null,
    @SerialName("style") val style: String? = null,
    @SerialName("provider") val provider: String? = null,
)

@Serializable
data class PetSpritePayload(
    @SerialName("slug") val slug: String? = null,
    @SerialName("displayName") val displayName: String? = null,
    @SerialName("mime") val mime: String? = null,
    @SerialName("spritesheetBase64") val spritesheetBase64: String? = null,
    @SerialName("spritesheetRevision") val spritesheetRevision: String? = null,
    @SerialName("frameW") val frameW: Int? = null,
    @SerialName("frameH") val frameH: Int? = null,
    @SerialName("framesPerState") val framesPerState: Int? = null,
    @SerialName("framesByState") val framesByState: Map<String, Int>? = null,
    @SerialName("framesByRow") val framesByRow: Map<String, Int>? = null,
    @SerialName("loopMs") val loopMs: Int? = null,
    @SerialName("scale") val scale: Double? = null,
    @SerialName("stateRows") val stateRows: List<String>? = null,
)

@Serializable
data class PetHatchResult(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("slug") val slug: String = "",
    @SerialName("displayName") val displayName: String = "",
    @SerialName("warnings") val warnings: List<String> = emptyList(),
    @SerialName("pet") val pet: PetSpritePayload? = null,
)
