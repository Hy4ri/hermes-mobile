package com.m57.hermescontrol.data.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * `voice.voice_chat_mode` values and the live engines `speech/voice/live_engines.py` serves.
 *
 * `auto` is resolved by the gateway into the first available live engine (or `chained`);
 * the gateway stays the source of truth for which engine the next call mounts.
 */
@Serializable
enum class VoiceLiveMode(
    val wire: String,
) {
    @SerialName("auto")
    AUTO("auto"),

    @SerialName("chained")
    CHAINED("chained"),

    @SerialName("gpt-live")
    GPT_LIVE("gpt-live"),

    @SerialName("grok-live")
    GROK_LIVE("grok-live"),

    @SerialName("gemini-live")
    GEMINI_LIVE("gemini-live"),

    @SerialName("elevenlabs-live")
    ELEVENLABS_LIVE("elevenlabs-live"),
    ;

    val isLiveEngine: Boolean
        get() = this == GPT_LIVE || this == GROK_LIVE || this == GEMINI_LIVE || this == ELEVENLABS_LIVE

    companion object {
        val LIVE_ENGINES: List<VoiceLiveMode> = listOf(GPT_LIVE, GROK_LIVE, GEMINI_LIVE, ELEVENLABS_LIVE)

        /** Mirror of `speech/voice/live_engines.py::AUTO_ORDER` (ElevenLabs is opt-in only). */
        val AUTO_ORDER: List<VoiceLiveMode> = listOf(GPT_LIVE, GROK_LIVE, GEMINI_LIVE)

        /** Engine grant prewarming (`voice-live-grant.ts`): GPT-Live starts billing on session create. */
        val PREWARMABLE: Set<VoiceLiveMode> = setOf(GEMINI_LIVE, GROK_LIVE, ELEVENLABS_LIVE)

        fun fromWire(raw: String?): VoiceLiveMode? {
            val normalized = raw?.trim()?.lowercase()?.replace('_', '-') ?: return null
            return entries.firstOrNull { it.wire == normalized }
        }
    }
}

@Serializable
data class LiveEngineCredentials(
    val subscription: Boolean = false,
    @SerialName("api_key") val apiKey: Boolean = false,
    val nous: Boolean? = null,
)

@Serializable
data class LiveEngineStatus(
    val available: Boolean = false,
    val reason: String? = null,
    val source: String? = null,
    val auth: String? = null,
    val credentials: LiveEngineCredentials? = null,
    @SerialName("nous_login") val nousLogin: String? = null,
    val model: String = "",
    val voice: String = "",
)

/**
 * Answer of `GET /api/audio/voice-live/status`.
 *
 * Modern gateways report every engine under `engines`; older GPT-Live-only gateways report the
 * top-level fields alone. [normalized] synthesizes the legacy `gpt-live` row so callers only ever
 * read the multi-engine shape.
 */
@Serializable
data class VoiceLiveStatusResponse(
    val ok: Boolean = false,
    val selected: String? = null,
    val mode: String? = null,
    val available: Boolean = false,
    val reason: String? = null,
    val source: String? = null,
    val auth: String? = null,
    val credentials: LiveEngineCredentials? = null,
    @SerialName("nous_login") val nousLogin: String? = null,
    val model: String? = null,
    val voice: String? = null,
    val greeting: Boolean = false,
    val engines: Map<String, LiveEngineStatus> = emptyMap(),
) {
    val selectedMode: VoiceLiveMode
        get() = VoiceLiveMode.fromWire(selected) ?: VoiceLiveMode.CHAINED

    val resolvedMode: VoiceLiveMode
        get() = VoiceLiveMode.fromWire(mode) ?: VoiceLiveMode.CHAINED

    /** The engine the next call would mount, when it is a live engine the profile can start. */
    val activeLiveEngine: VoiceLiveMode?
        get() {
            val resolved = resolvedMode
            if (!resolved.isLiveEngine) return null
            val engineStatus = engines[resolved.wire] ?: return resolved.takeIf { available }
            return resolved.takeIf { engineStatus.available }
        }

    /** True when the composer's Live Call trigger should be offered. */
    val hasAvailableLiveEngine: Boolean
        get() = activeLiveEngine != null

    val availableLiveEngines: List<VoiceLiveMode>
        get() = VoiceLiveMode.LIVE_ENGINES.filter { engines[it.wire]?.available == true }

    fun statusOf(engine: VoiceLiveMode): LiveEngineStatus? = engines[engine.wire]

    /** Normalize legacy GPT-Live-only payloads and unknown engine keys. */
    fun normalized(): VoiceLiveStatusResponse {
        val parsedEngines = LinkedHashMap<String, LiveEngineStatus>()
        for (engine in VoiceLiveMode.LIVE_ENGINES) {
            engines[engine.wire]?.let { parsedEngines[engine.wire] = it }
        }
        val legacy = engines.isEmpty()
        val top =
            LiveEngineStatus(
                available = available,
                reason = reason,
                source = source,
                auth = auth,
                credentials = credentials,
                nousLogin = nousLogin,
                model = model.orEmpty(),
                voice = voice.orEmpty(),
            )
        val legacyMode = if (legacy) (if (available) VoiceLiveMode.GPT_LIVE else VoiceLiveMode.CHAINED) else null
        if (legacy) parsedEngines[VoiceLiveMode.GPT_LIVE.wire] = top

        val rawSelected = VoiceLiveMode.fromWire(selected)
        val rawMode = VoiceLiveMode.fromWire(mode)
        val resolvedSelected =
            when {
                rawSelected != null -> rawSelected
                rawMode == VoiceLiveMode.AUTO -> VoiceLiveMode.AUTO
                rawMode != null -> rawMode
                legacyMode != null -> legacyMode
                else -> VoiceLiveMode.CHAINED
            }
        val resolvedMode =
            when {
                rawMode == VoiceLiveMode.AUTO -> resolveAutoMode(parsedEngines)
                rawMode != null -> rawMode
                rawSelected == VoiceLiveMode.AUTO -> resolveAutoMode(parsedEngines)
                rawSelected != null -> rawSelected
                legacyMode != null -> legacyMode
                else -> VoiceLiveMode.CHAINED
            }
        return copy(
            selected = resolvedSelected.wire,
            mode = resolvedMode.wire,
            engines = parsedEngines,
        )
    }

    private fun resolveAutoMode(engines: Map<String, LiveEngineStatus>): VoiceLiveMode =
        VoiceLiveMode.AUTO_ORDER.firstOrNull { engines[it.wire]?.available == true }
            ?: VoiceLiveMode.CHAINED
}

/** One message of the chat history seed the gateway bakes into the live session persona. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class VoiceLiveHistoryMessage(
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val type: String = "message",
    val role: String,
    val content: List<VoiceLiveHistoryContent>,
)

@Serializable
data class VoiceLiveHistoryContent(
    val type: String,
    val text: String,
)

@Serializable
data class VoiceLiveSessionRequest(
    val engine: String,
    val sdp: String = "",
    val history: List<VoiceLiveHistoryMessage>? = null,
    val model: String? = null,
    val voice: String? = null,
    @SerialName("resume_handle") val resumeHandle: String = "",
    @SerialName("no_search") val noSearch: Boolean = false,
)

@Serializable
data class VoiceLiveWebRtcSession(
    val id: String? = null,
)

@Serializable
data class VoiceLiveTransportDescription(
    val type: String? = null,
    val sdp: String? = null,
)

@Serializable
data class LiveAuthFallback(
    val reason: String? = null,
    val detail: String? = null,
    val from: String? = null,
    val to: String? = null,
)

/**
 * Answer of `POST /api/audio/voice-live/session`, shared by every engine.
 *
 * WebRTC (`gpt-live`) answers `session` / `transport` / `protocol` / `release_id`;
 * WebSocket engines answer `token` / `url` or `ws_url` / `session_update` / `model` / `voice`.
 * `greeting` and `auth_fallback` ride on every engine's answer.
 */
@Serializable
data class VoiceLiveSessionResponse(
    val ok: Boolean = false,
    val engine: String? = null,
    val greeting: String? = null,
    val session: VoiceLiveWebRtcSession? = null,
    val transport: VoiceLiveTransportDescription? = null,
    val protocol: String? = null,
    @SerialName("release_id") val releaseId: String? = null,
    val token: String? = null,
    val url: String? = null,
    @SerialName("ws_url") val wsUrl: String? = null,
    @SerialName("session_update") val sessionUpdate: JsonElement? = null,
    @SerialName("expires_at") val expiresAt: JsonElement? = null,
    val model: String? = null,
    val voice: String? = null,
    val resumed: Boolean? = null,
    @SerialName("auth_fallback") val authFallback: LiveAuthFallback? = null,
)

@Serializable
data class VoiceLiveReleaseRequest(
    val engine: String,
    @SerialName("release_id") val releaseId: String,
)

@Serializable
data class VoiceLiveReleaseResponse(
    val ok: Boolean = false,
    val outcome: String? = null,
    val usage: JsonElement? = null,
)

object VoiceLiveReleaseOutcome {
    const val CONFIRMED = "confirmed"
    const val HANDED_OFF = "handed_off"
    const val UNCONFIRMED = "unconfirmed"
    const val UNKNOWN = "unknown"
}

@Serializable
data class GeminiLiveModel(
    val id: String,
    val label: String = "",
    val description: String = "",
    val conversational: Boolean = true,
)

@Serializable
data class GeminiLiveModelsResponse(
    val ok: Boolean = false,
    val available: Boolean = false,
    val models: List<GeminiLiveModel> = emptyList(),
    @SerialName("default") val defaultModel: String? = null,
)

/** Structured FastAPI `502` detail the gateway returns when a vendor rejects an API key. */
data class VoiceLiveApiKeyRejected(
    val kind: String,
    val message: String,
    val key: String? = null,
) {
    companion object {
        const val KIND = "api_key_rejected"

        fun fromDetail(detail: JsonObject?): VoiceLiveApiKeyRejected? {
            if (detail == null) return null
            val kind = (detail["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            if (kind != KIND) return null
            val message = (detail["message"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            val key = (detail["key"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            return VoiceLiveApiKeyRejected(kind = kind, message = message, key = key)
        }
    }
}
