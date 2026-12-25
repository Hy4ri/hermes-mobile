package com.m57.hermescontrol.widget

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.SessionInfo
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.security.MessageDigest

internal const val SESSION_ACTIVITY_REFRESH_MS = 1_800_000L
private const val SESSION_ACTIVITY_COVERAGE = "canonical_admissions_v1"
private const val SECONDS_PER_DAY = 86_400L

internal data class SessionActivityToday(
    val finished: Int,
    val failed: Int,
)

internal data class SessionActivityPayload(
    val sampledAt: Long,
    val dayStart: Long,
    val dayEnd: Long,
    val running: Int,
    val waiting: Int,
    val today: SessionActivityToday?,
)

/** Reject any shape that could turn missing or malformed server data into a zero. */
internal fun parseSessionActivity(payload: JsonElement): SessionActivityPayload? {
    val root = payload as? JsonObject ?: return null
    if (root["coverage"] != JsonPrimitive(SESSION_ACTIVITY_COVERAGE)) return null

    fun long(name: String): Long? = (root[name] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
    val sampled = long("sampled_at") ?: return null
    val start = long("day_start") ?: return null
    val end = long("day_end") ?: return null
    if (start < 0 ||
        end > Long.MAX_VALUE / 1_000L ||
        end <= start ||
        end - start != SECONDS_PER_DAY ||
        start % SECONDS_PER_DAY != 0L ||
        sampled !in start until end
    ) {
        return null
    }
    val now = root["now"] as? JsonObject ?: return null

    fun count(value: JsonElement?): Int? =
        (value as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf {
            it >=
                0
        }
    val running = count(now["running"]) ?: return null
    val waiting = count(now["waiting"]) ?: return null
    val today =
        when (val value = root["today"]) {
            JsonNull -> {
                null
            }

            is JsonObject -> {
                SessionActivityToday(
                    count(value["finished"]) ?: return null,
                    count(value["failed"]) ?: return null,
                )
            }

            else -> {
                return null
            }
        }
    return SessionActivityPayload(sampled, start, end, running, waiting, today)
}

/**
 * Derive a [SessionActivityPayload] from the real `GET /api/sessions` response (#2057).
 * Running = `is_active == true`; waiting = inactive sessions with `unread == true`;
 * today's finished/failed = sessions whose `ended_at` falls in the current UTC day.
 */
internal fun summarizeSessionActivity(
    sessions: List<SessionInfo>,
    nowEpochSec: Long = System.currentTimeMillis() / 1_000L,
): SessionActivityPayload {
    val safeNow = nowEpochSec.coerceAtLeast(0L)
    val dayStart = (safeNow / SECONDS_PER_DAY) * SECONDS_PER_DAY
    val dayEnd = dayStart + SECONDS_PER_DAY
    var running = 0
    var waiting = 0
    var finished = 0
    var failed = 0
    for (session in sessions) {
        if (session.is_active == true) {
            running++
        } else if (session.unread == true) {
            waiting++
        }
        val endedAt = session.ended_at?.toLong()
        if (endedAt != null && endedAt in dayStart until dayEnd) {
            if (isFailedEndReason(session.end_reason)) {
                failed++
            } else {
                finished++
            }
        }
    }
    return SessionActivityPayload(
        sampledAt = safeNow,
        dayStart = dayStart,
        dayEnd = dayEnd,
        running = running,
        waiting = waiting,
        today = SessionActivityToday(finished = finished, failed = failed),
    )
}

private fun isFailedEndReason(reason: String?): Boolean {
    if (reason.isNullOrBlank()) return false
    val lower = reason.lowercase()
    return "error" in lower || "fail" in lower || "crash" in lower || "timeout" in lower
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
    val payload: SessionActivityPayload,
    val requestedAt: Long,
    val elapsedAt: Long,
) {
    fun todayExpiry(
        wallNow: Long,
        elapsedNow: Long,
    ): Long? {
        if (payload.today == null || elapsedNow < elapsedAt) return null
        val wallRemaining = payload.dayEnd * 1_000L - wallNow
        // Use request start and the latest instant in the sampled second for a conservative cutoff.
        val serverRemaining = (payload.dayEnd - payload.sampledAt - 1) * 1_000L - (elapsedNow - requestedAt)
        val remaining = minOf(wallRemaining, serverRemaining)
        return if (remaining > 0) elapsedNow + remaining else null
    }

    fun isStale(
        elapsedNow: Long,
        refreshFailed: Boolean = false,
    ): Boolean = refreshFailed || elapsedNow - elapsedAt >= SESSION_ACTIVITY_REFRESH_MS
}
