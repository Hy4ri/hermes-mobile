package com.m57.hermescontrol.data.session

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.safeApiRead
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
 * Last known meta for sessions this phone holds a Done/Failed mark for (#2150).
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

    fun init(context: Context) {
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                }
            }
        }
    }

    fun get(
        scopeKey: String,
        sessionId: String,
    ): SessionMeta? = readScope(scopeKey)[sessionId]

    fun put(
        scopeKey: String,
        sessionId: String,
        meta: SessionMeta,
    ) {
        val p = prefs ?: return
        val entries = readScope(scopeKey) + (sessionId to meta)
        val trimmed =
            if (entries.size > MAX_ENTRIES_PER_SCOPE) {
                entries.entries.drop(entries.size - MAX_ENTRIES_PER_SCOPE).associate { it.key to it.value }
            } else {
                entries
            }
        try {
            p.edit().putString(scopeKey, OkHttpProvider.json.encodeToString(serializer, trimmed)).apply()
        } catch (_: Exception) {
            // Ignore serialization issues on cache save
        }
    }

    fun clearAll() {
        prefs?.edit()?.clear()?.apply()
    }

    private fun readScope(scopeKey: String): Map<String, SessionMeta> {
        val raw = prefs?.getString(scopeKey, null) ?: return emptyMap()
        return try {
            OkHttpProvider.json.decodeFromString(serializer, raw)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    @VisibleForTesting
    internal fun resetForTesting(testPrefs: SharedPreferences? = null) {
        synchronized(this) {
            prefs = testPrefs
        }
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
        when (val result = safeApiRead { ApiClient.hermesApi.getSessionInfo(sessionId, scope.activeProfileId) }) {
            is NetworkResult.Success -> result.data
            is NetworkResult.Failure -> null
        } ?: return null
    val title =
        info.title
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: info.display_name
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: info.preview
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.take(SESSION_META_PREVIEW_MAX)
            ?: return null
    return SessionMeta(title = title, lastActive = info.last_active ?: info.started_at)
}

private const val SESSION_META_PREVIEW_MAX = 80
