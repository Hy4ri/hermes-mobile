package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.local.DataScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class ReplyAdmissionKey(
    val owner: DataScope,
    val sessionId: String,
    val admissionId: String,
)

internal data class ReplyAdmission(
    val key: ReplyAdmissionKey,
    val deadlineMs: Long,
)

/** Only acknowledgments for requests armed on this phone may become a detached watch. */
internal class DetachedReplyAdmissions(
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private data class Sent(
        val owner: DataScope,
        val sessionId: String,
    )

    private val visibleCompletions = LinkedHashMap<String, ReplyAdmissionKey>()
    private val sent = LinkedHashMap<String, Sent>()
    private val settled = LinkedHashMap<ReplyAdmissionKey, Boolean>()
    private val _pending = MutableStateFlow<List<ReplyAdmission>>(emptyList())
    val pending = _pending.asStateFlow()

    @Synchronized
    fun sent(
        id: String,
        owner: DataScope,
        sessionId: String,
    ) {
        sent[id] = Sent(owner, sessionId)
        if (sent.size > MAX_TRACKED) sent.remove(sent.keys.first())
    }

    @Synchronized
    fun forgetRequest(id: String) {
        sent.remove(id)
    }

    @Synchronized
    fun forgetRequests() {
        sent.clear()
    }

    @Synchronized
    fun acknowledge(
        id: String,
        owner: DataScope?,
        sessionId: String?,
        admissionId: String?,
        status: String?,
    ) {
        val request = sent.remove(id) ?: return
        if (request.owner != owner ||
            request.sessionId != sessionId ||
            admissionId.isNullOrBlank() ||
            status !in setOf("queued", "started")
        ) {
            return
        }
        val key = ReplyAdmissionKey(request.owner, request.sessionId, admissionId)
        if (key in settled || _pending.value.any { it.key == key }) return
        val now = nowMs()
        _pending.value =
            (_pending.value.filter { it.deadlineMs > now } + ReplyAdmission(key, now + WINDOW_MS)).takeLast(MAX_TRACKED)
    }

    @Synchronized
    fun restore(admissions: List<ReplyAdmission>) {
        val now = nowMs()
        val merged = (_pending.value + admissions).distinctBy { it.key }
        _pending.value = merged.filter { it.deadlineMs > now && it.key !in settled }.takeLast(MAX_TRACKED)
    }

    fun hasPending(owner: DataScope?): Boolean =
        owner != null && _pending.value.any { it.key.owner == owner && it.deadlineMs > nowMs() }

    @Synchronized
    fun knows(key: ReplyAdmissionKey): Boolean = _pending.value.any { it.key == key } || key in settled

    @Synchronized
    fun recordLiveCompletion(
        key: ReplyAdmissionKey,
        completionId: String,
    ) {
        visibleCompletions[completionId] = key
        if (visibleCompletions.size > MAX_SETTLED) visibleCompletions.remove(visibleCompletions.keys.first())
    }

    @Synchronized
    fun markVisible(
        owner: DataScope,
        sessionId: String,
        completionId: String,
    ) {
        val key = visibleCompletions[completionId] ?: return
        if (owner != key.owner || sessionId != key.sessionId) return
        visibleCompletions.remove(completionId)
        primarySettled(key)
    }

    /** A fast live completion can beat its submit acknowledgment. Keep a bounded tombstone. */
    @Synchronized
    fun primarySettled(key: ReplyAdmissionKey) {
        remember(key)
        _pending.value = _pending.value.filterNot { it.key == key }
    }

    @Synchronized
    fun claimDetached(
        key: ReplyAdmissionKey,
        willAlert: Boolean,
    ): Boolean {
        if (key in settled || _pending.value.none { it.key == key && it.deadlineMs > nowMs() }) return false
        remember(key, willAlert)
        _pending.value = _pending.value.filterNot { it.key == key }
        return true
    }

    @Synchronized
    fun isSettled(key: ReplyAdmissionKey): Boolean = key in settled

    @Synchronized
    fun alreadyAlerted(key: ReplyAdmissionKey): Boolean = settled[key] == true

    @Synchronized
    fun drop(key: ReplyAdmissionKey) {
        _pending.value = _pending.value.filterNot { it.key == key }
    }

    private fun remember(
        key: ReplyAdmissionKey,
        alerted: Boolean = false,
    ) {
        if (key !in settled) settled[key] = alerted
        if (settled.size > MAX_SETTLED) settled.remove(settled.keys.first())
    }

    companion object {
        val process = DetachedReplyAdmissions()
        private const val MAX_TRACKED = 8
        private const val MAX_SETTLED = 64
        private const val WINDOW_MS = 30 * 60 * 1_000L
    }
}
