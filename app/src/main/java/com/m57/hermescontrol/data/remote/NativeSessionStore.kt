package com.m57.hermescontrol.data.remote

import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl

/** Separate from the WebSocket ticket and the password-login cookie jar. */
internal object NativeSessionStore {
    private var preferences: SharedPreferences? = null
    private val sessions = mutableMapOf<String, Session?>()

    @Serializable
    class Session(
        val baseUrl: String,
        val tokens: NativeTokens,
        @Transient val lineage: Any = Any(),
    )

    @Synchronized
    fun initialize(prefs: SharedPreferences) {
        preferences = prefs
        sessions.clear()
    }

    fun get(
        profileId: String,
        baseUrl: HttpUrl,
    ): NativeTokens? = getSession(profileId, baseUrl)?.tokens

    @Synchronized
    fun getSession(
        profileId: String,
        baseUrl: HttpUrl,
    ): Session? {
        val entry =
            if (sessions.containsKey(profileId)) {
                sessions[profileId]
            } else {
                val value = preferences?.getString(key(profileId), null)
                value?.let { runCatching { Json.decodeFromString<Session>(it) }.getOrNull() }.also {
                    if (preferences != null) sessions[profileId] = it
                }
            }
        return entry?.takeIf { it.baseUrl == baseUrl.toString() }
    }

    @Synchronized
    fun install(
        profileId: String,
        baseUrl: HttpUrl,
        tokens: NativeTokens,
    ) {
        save(profileId, Session(baseUrl.toString(), tokens))
    }

    @Synchronized
    fun rotate(
        profileId: String,
        baseUrl: HttpUrl,
        previous: Session,
        next: NativeTokens,
    ): Boolean {
        // Logout/password sign-in or a newer browser login may have won while refresh was in flight.
        if (getSession(profileId, baseUrl) !== previous) return false
        save(profileId, Session(baseUrl.toString(), next, previous.lineage))
        return true
    }

    @Synchronized
    fun clear(profileId: String) {
        preferences?.edit()?.remove(key(profileId))?.apply()
        sessions.remove(profileId)
    }

    private fun save(
        profileId: String,
        session: Session,
    ) {
        checkNotNull(preferences).edit().putString(key(profileId), Json.encodeToString(session)).apply()
        sessions[profileId] = session
    }

    private fun key(profileId: String): String = "native_oidc_session_$profileId"
}
