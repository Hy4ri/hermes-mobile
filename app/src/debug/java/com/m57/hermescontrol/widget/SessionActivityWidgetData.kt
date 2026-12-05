package com.m57.hermescontrol.widget

import com.m57.hermescontrol.data.local.DataScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.security.MessageDigest

internal const val SESSION_ACTIVITY_LIVE_LIMIT = 200
internal const val SESSION_ACTIVITY_REFRESH_MS = 1_800_000L

/** Legacy session.list returns stored rows; only the canonical live result has running flags. */
internal fun runningSessionCount(payload: JsonElement): Int? {
    val result = payload as? JsonObject ?: return null
    if (result["scope"] != JsonPrimitive("live")) return null
    if (result["next_cursor"]?.let { it != JsonNull } == true) return null
    val rows = result["sessions"] as? JsonArray ?: return null
    // The live inventory silently truncates at the requested limit. There is no live cursor.
    if (rows.size >= SESSION_ACTIVITY_LIVE_LIMIT) return null
    val seen = mutableSetOf<String>()
    var running = 0
    for (element in rows) {
        val row = element as? JsonObject ?: return null
        val id = (row["session_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (id.isBlank() || !seen.add(id)) return null
        val flag = (row["running"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: return null
        if (flag) running++
    }
    return running
}

internal data class SessionActivityChoice(
    val connectionKey: String,
    val profile: String,
) {
    fun matches(
        owner: DataScope,
        hiddenProfiles: List<String>,
    ): Boolean = connectionKey == connectionKey(owner) && profile !in hiddenProfiles

    companion object {
        fun forProfile(
            owner: DataScope,
            profile: String,
        ): SessionActivityChoice = SessionActivityChoice(connectionKey(owner), profile)

        private fun connectionKey(owner: DataScope): String {
            val key = owner.copy(activeProfileId = "").persistentKey("session-activity-widget")
            return MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }
}

internal data class SessionActivitySnapshot(
    val running: Int,
    val updatedAt: Long,
    val elapsedAt: Long,
) {
    fun isStale(
        elapsedNow: Long,
        refreshFailed: Boolean = false,
    ): Boolean = refreshFailed || elapsedNow - elapsedAt >= SESSION_ACTIVITY_REFRESH_MS
}
