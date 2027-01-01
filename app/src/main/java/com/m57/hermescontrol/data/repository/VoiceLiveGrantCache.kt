package com.m57.hermescontrol.data.repository

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ServerEndpoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.serialization.builtins.ListSerializer
import java.util.concurrent.ConcurrentHashMap

/**
 * Prewarmed session grants for the WebSocket live engines, mirroring
 * `apps/desktop/src/lib/voice-live-grant.ts`.
 *
 * A grant is single-use and scoped by `(connection, login, endpointBaseUrl, profile, engine)`: switching gateway
 * or profile, or signing in again, never reuses another scope's token, and the exact chat-history seed must match
 * because the gateway bakes it into the persona. GPT-Live is never prewarmed: creating its session from
 * the WebRTC offer starts vendor billing.
 */
class VoiceLiveGrantCache(
    private val mint: suspend (
        VoiceLiveMode,
        List<VoiceLiveHistoryMessage>,
        DataScope,
    ) -> NetworkResult<VoiceLiveSessionResponse>,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    constructor(
        repository: VoiceLiveRepository,
        nowMs: () -> Long = System::currentTimeMillis,
    ) : this(
        mint = { engine, history, scope ->
            repository.createSession(engine = engine, history = history, scope = scope)
        },
        nowMs = nowMs,
    )

    private data class CacheKey(
        val connectionProfileId: String,
        val authGeneration: Long,
        val endpointBaseUrl: String,
        val profile: String,
        val engine: VoiceLiveMode,
    )

    private data class CachedGrant(
        val historyKey: String,
        val mintedAtMs: Long,
        val grant: Deferred<NetworkResult<VoiceLiveSessionResponse>>,
    )

    private val grants = ConcurrentHashMap<CacheKey, CachedGrant>()

    /**
     * Mint now so the next call on [engine] starts without waiting. Idempotent while a fresh grant
     * for the same history waits. Returns null when [engine] cannot be prewarmed.
     */
    fun prewarm(
        scope: DataScope,
        engine: VoiceLiveMode,
        history: List<VoiceLiveHistoryMessage> = emptyList(),
        coroutineScope: CoroutineScope,
    ): Deferred<NetworkResult<VoiceLiveSessionResponse>>? {
        if (engine !in VoiceLiveMode.PREWARMABLE) return null
        val key = keyOf(scope, engine)
        val wantedHistory = historyKey(history)
        val now = nowMs()
        synchronized(grants) {
            purgeStaleLocked(now)
            val existing = grants[key]
            if (existing != null && existing.historyKey == wantedHistory && isFresh(existing, engine, now)) {
                return existing.grant
            }
            val grant =
                coroutineScope.async {
                    mint(engine, history, scope)
                }
            grants[key] = CachedGrant(wantedHistory, now, grant)
            return grant
        }
    }

    /** Take the prewarmed grant when it is fresh and was minted for this history, else mint fresh. */
    suspend fun take(
        scope: DataScope,
        engine: VoiceLiveMode,
        history: List<VoiceLiveHistoryMessage> = emptyList(),
    ): NetworkResult<VoiceLiveSessionResponse> {
        val key = keyOf(scope, engine)
        val wantedHistory = historyKey(history)
        val cached = synchronized(grants) { grants.remove(key) }
        if (cached != null && cached.historyKey == wantedHistory && isFresh(cached, engine, nowMs())) {
            val result = cached.grant.await()
            if (result is NetworkResult.Success) return result
        }
        return mint(engine, history, scope)
    }

    /** Drop every prewarmed grant (e.g. the profile's voice config revision changed). */
    fun clear() {
        grants.clear()
    }

    private fun purgeStaleLocked(now: Long) {
        val iterator = grants.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (!isFresh(entry.value, entry.key.engine, now)) {
                iterator.remove()
            }
        }
    }

    private fun isFresh(
        cached: CachedGrant,
        engine: VoiceLiveMode,
        now: Long,
    ): Boolean {
        val ttl = ttlMs(engine)
        if (ttl <= 0L) return false
        val age = now - cached.mintedAtMs
        return age >= 0L && age < ttl
    }

    private fun keyOf(
        scope: DataScope,
        engine: VoiceLiveMode,
    ): CacheKey =
        CacheKey(
            connectionProfileId = scope.connectionProfileId,
            authGeneration = scope.inMemoryAuthGeneration,
            endpointBaseUrl =
                runCatching { ServerEndpoint.parseForBuild(scope.baseUrl).baseUrl.toString() }
                    .getOrElse { scope.baseUrl.trimEnd('/') },
            profile = scope.activeProfileId.ifBlank { "default" },
            engine = engine,
        )

    private fun historyKey(history: List<VoiceLiveHistoryMessage>): String =
        OkHttpProvider.json.encodeToString(ListSerializer(VoiceLiveHistoryMessage.serializer()), history)

    companion object {
        /** Gemini: `newSessionExpireTime` is 2 minutes after minting. */
        const val TTL_GEMINI_LIVE_MS = 90_000L

        /** xAI and ElevenLabs client secrets are minted for 300 s. */
        const val TTL_GROK_LIVE_MS = 240_000L
        const val TTL_ELEVENLABS_LIVE_MS = 240_000L

        fun ttlMs(engine: VoiceLiveMode): Long =
            when (engine) {
                VoiceLiveMode.GEMINI_LIVE -> TTL_GEMINI_LIVE_MS
                VoiceLiveMode.GROK_LIVE -> TTL_GROK_LIVE_MS
                VoiceLiveMode.ELEVENLABS_LIVE -> TTL_ELEVENLABS_LIVE_MS
                else -> 0L
            }
    }
}
