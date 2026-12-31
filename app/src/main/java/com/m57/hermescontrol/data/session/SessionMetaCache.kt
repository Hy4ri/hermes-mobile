package com.m57.hermescontrol.data.session

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.ui.sessions.activityEpochSeconds
import com.m57.hermescontrol.ui.sessions.bestTitle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** What a finished session's row needs besides its status: the title and when it was last active. */
@Serializable
data class SessionMeta(
    val title: String,
    val lastActive: Double? = null,
)

/**
 * Last known meta for sessions this phone holds a Done/Failed mark for.
 *
 * The Activity sheet and Inbox rank [SessionAttentionStore] marks, but a finished session leaves
 * the gateway's `session.active_list` snapshot and may sit on a History page the app never loaded,
 * so both title lookups missed and the row fell back to "Untitled". [fetchSessionMeta] reads the
 * session from the REST API once and the answer is kept here, per data scope, across restarts.
 */
object SessionMetaCache {
    private const val PREFS_NAME = "hermes_session_meta"
    private const val MAX_ENTRIES_PER_SCOPE = 200

    private val serializer = MapSerializer(String.serializer(), SessionMeta.serializer())

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var cache: Map<String, Map<String, SessionMeta>> = emptyMap()

    private val _entries = MutableStateFlow<Map<String, Map<String, SessionMeta>>>(emptyMap())

    /** Emits updated per-scope cached metadata whenever [put] or [clearAll] mutates the store. */
    val entries: StateFlow<Map<String, Map<String, SessionMeta>>> = _entries.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                }
            }
        }
    }

    /** Returns all cached metadata for [scopeKey], decoding from disk at most once per scope. */
    fun forScope(scopeKey: String): Map<String, SessionMeta> {
        cache[scopeKey]?.let { return it }
        synchronized(this) {
            cache[scopeKey]?.let { return it }
            val loaded = readScopeFromPrefs(scopeKey)
            cache = cache + (scopeKey to loaded)
            return loaded
        }
    }

    fun get(
        scopeKey: String,
        sessionId: String,
    ): SessionMeta? = forScope(scopeKey)[sessionId]

    @Synchronized
    fun put(
        scopeKey: String,
        sessionId: String,
        meta: SessionMeta,
    ) {
        val current = cache[scopeKey] ?: readScopeFromPrefs(scopeKey)
        if (current[sessionId] == meta) return
        val updated = (current - sessionId) + (sessionId to meta)
        val trimmed =
            if (updated.size > MAX_ENTRIES_PER_SCOPE) {
                updated.entries.drop(updated.size - MAX_ENTRIES_PER_SCOPE).associate { it.key to it.value }
            } else {
                updated
            }
        cache = cache + (scopeKey to trimmed)
        _entries.value = _entries.value + (scopeKey to trimmed)
        val p = prefs ?: return
        try {
            p.edit().putString(scopeKey, OkHttpProvider.json.encodeToString(serializer, trimmed)).apply()
        } catch (_: Exception) {
            // Ignore serialization issues on cache save
        }
    }

    @Synchronized
    fun clearAll() {
        cache = emptyMap()
        _entries.value = emptyMap()
        prefs?.edit()?.clear()?.apply()
    }

    private fun readScopeFromPrefs(scopeKey: String): Map<String, SessionMeta> {
        val raw = prefs?.getString(scopeKey, null) ?: return emptyMap()
        return try {
            OkHttpProvider.json.decodeFromString(serializer, raw)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    @VisibleForTesting
    @Synchronized
    internal fun resetForTesting(testPrefs: SharedPreferences? = null) {
        prefs = testPrefs
        cache = emptyMap()
        _entries.value = emptyMap()
    }
}

/**
 * Reads a stored session's meta from the gateway REST API. Null when the session is gone, the
 * request fails, or the session has no usable title (never cache an empty title).
 */
suspend fun fetchSessionMeta(
    scope: DataScope,
    sessionId: String,
): SessionMeta? {
    val info =
        when (
            val result =
                safeApiRead(retries = 0) { ApiClient.hermesApi.getSessionInfo(sessionId, scope.activeProfileId) }
        ) {
            is NetworkResult.Success -> result.data
            is NetworkResult.Failure -> null
        } ?: return null
    val title = info.bestTitle() ?: return null
    return SessionMeta(title = title, lastActive = info.activityEpochSeconds())
}
