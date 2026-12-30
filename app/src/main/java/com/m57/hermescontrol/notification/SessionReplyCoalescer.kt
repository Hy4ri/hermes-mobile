package com.m57.hermescontrol.notification

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.m57.hermescontrol.R

/**
 * Shared deterministic notification tag for all reply notifications targeting
 * the same `(scopeId, sessionId)` across WebSocket, UnifiedPush, and Detached
 * receipt recovery. Matches [ReplyNotificationTracker]'s tag format so all
 * transports occupy one Android shade slot instead of stacking duplicates.
 */
internal fun sharedSessionReplyTag(
    scopeId: String,
    sessionId: String,
): String = "chat-reply:${scopeId.length}:$scopeId:$sessionId"

/** Texts that only announce a reply, in English and in the app's language. They match any body. */
internal fun genericReplyTexts(context: Context): Set<String> =
    SessionReplyCoalescer.DEFAULT_GENERIC_PLACEHOLDERS +
        context.getString(R.string.notif_new_message).trim().lowercase()

internal enum class ReplyAlertTransport(
    val richness: Int,
) {
    /** Generic fallback ("New message") from background receipt polling. */
    DETACHED(1),

    /** Encrypted UnifiedPush preview (title + body, no inline reply). */
    PUSH(2),

    /** Live WebSocket foreign-session completion (title + body, no inline reply). */
    WS_FOREIGN(2),

    /** Live WebSocket reply with inline RemoteInput reply and read tracking. */
    WS_REPLY(3),
}

internal enum class ReplyCoalesceDecision {
    /** Distinct or first-seen reply: post normally with sound/alerting. */
    ALERT,

    /** Same reply from a richer transport, or repeated on the same one, within the coalesce window: update silently. */
    UPDATE_SILENT,

    /** Same reply already posted by an equal-or-richer transport: suppress. */
    SUPPRESS,
}

/**
 * Bounded in-memory cross-transport coalescer for session reply notifications.
 *
 * Same-transport deduplication is owned by the durable Room ledger (`eventId` /
 * `admissionId`). This coalescer prevents double-alerting or card stacking when
 * two *different* transports (for example WebSocket + UnifiedPush) deliver the
 * same reply within [windowMs], without blocking on live REST reads or falsely
 * dropping rapid back-to-back turns with different text.
 */
internal class SessionReplyCoalescer(
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private data class Key(
        val scopeId: String,
        val sessionId: String,
    )

    private data class Entry(
        val normalizedBody: String,
        val transport: ReplyAlertTransport,
        val postedAtMs: Long,
    )

    private val entries = LinkedHashMap<Key, Entry>()

    @Synchronized
    fun evaluate(
        scopeId: String,
        sessionId: String,
        body: String,
        transport: ReplyAlertTransport,
        genericPlaceholders: Set<String> = DEFAULT_GENERIC_PLACEHOLDERS,
    ): ReplyCoalesceDecision {
        if (scopeId.isBlank() || sessionId.isBlank()) return ReplyCoalesceDecision.ALERT
        val now = nowMs()
        pruneLocked(now)
        val key = Key(scopeId, sessionId)
        val normalized = normalizeBody(body, genericPlaceholders)
        val existing = entries[key]
        if (existing != null && existing.transport != transport && bodiesMatch(existing.normalizedBody, normalized)) {
            if (transport.richness > existing.transport.richness) {
                entries[key] =
                    Entry(
                        normalizedBody = normalized.ifEmpty { existing.normalizedBody },
                        transport = transport,
                        postedAtMs = now,
                    )
                return ReplyCoalesceDecision.UPDATE_SILENT
            }
            return ReplyCoalesceDecision.SUPPRESS
        }
        val isRepeat =
            existing != null && existing.transport == transport &&
                normalized.isNotEmpty() && existing.normalizedBody == normalized
        entries.remove(key)
        entries[key] = Entry(normalizedBody = normalized, transport = transport, postedAtMs = now)
        while (entries.size > maxEntries) {
            entries.remove(entries.keys.first())
        }
        // The same text again on the same transport is most likely a replay: refresh the card, but do not ring twice.
        return if (isRepeat) ReplyCoalesceDecision.UPDATE_SILENT else ReplyCoalesceDecision.ALERT
    }

    @Synchronized
    fun clear(
        scopeId: String,
        sessionId: String,
    ) {
        entries.remove(Key(scopeId, sessionId))
    }

    @VisibleForTesting
    @Synchronized
    fun resetForTest() {
        entries.clear()
    }

    private fun pruneLocked(now: Long) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().value.postedAtMs > windowMs) {
                iterator.remove()
            }
        }
    }

    private fun normalizeBody(
        raw: String,
        genericPlaceholders: Set<String>,
    ): String {
        // Live copies are already flattened, pushed ones may not be. Flattening until nothing changes gives both the
        // same text, even for syntax inside a code span, such as `> 5`.
        val collapsed =
            generateSequence(notificationText(raw)) { text -> notificationText(text).takeIf { it != text } }
                .last()
                .lowercase()
        if (collapsed.isEmpty() || collapsed in genericPlaceholders) return ""
        // A shortened preview ends in an ellipsis, which would keep it from being a prefix of the full reply.
        return collapsed.removeSuffix("…").trimEnd().ifEmpty { collapsed }
    }

    private fun bodiesMatch(
        first: String,
        second: String,
    ): Boolean {
        if (first.isEmpty() || second.isEmpty()) return true
        if (first == second) return true
        val one = withoutDoubleUnderscores(first)
        val other = withoutDoubleUnderscores(second)
        if (one == other) return true
        if (minOf(first.length, second.length) < MIN_PREFIX_MATCH_LEN) return false
        // The length limit can cut a "__" in half.
        return one.startsWith(other.removeSuffix("_")) || other.startsWith(one.removeSuffix("_"))
    }

    /** The push connector drops "__" even inside words, as in foo__bar__baz. */
    private fun withoutDoubleUnderscores(text: String): String = text.replace("__", "")

    companion object {
        private const val DEFAULT_WINDOW_MS = 30_000L
        private const val DEFAULT_MAX_ENTRIES = 64
        private const val MIN_PREFIX_MATCH_LEN = 16
        internal val DEFAULT_GENERIC_PLACEHOLDERS = setOf("new message", "new reply")

        val process = SessionReplyCoalescer()
    }
}
