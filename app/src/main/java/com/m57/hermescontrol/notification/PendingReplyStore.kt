package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.NotificationCheckpointEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class PendingReplyEntry(
    val sessionId: String,
    val admissionId: String,
    val expiresAtMs: Long,
)

class PendingReplyStore(
    private val dao: NotificationDeliveryDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val epochProvider: (DataScope) -> String? = { AuthManager.notificationEnrollment(it) },
    private val maxEntriesPerScope: Int = DEFAULT_MAX_ENTRIES,
    private val defaultTtlMs: Long = DEFAULT_TTL_MS,
) {
    private val scopeLocks = ConcurrentHashMap<String, Mutex>()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(
        owner: DataScope,
        epoch: String,
    ): List<PendingReplyEntry> {
        val scopeKey = owner.persistentKey(NOTIFICATION_SCOPE_LOCAL_KEY)
        return lockFor(scopeKey).withLock {
            if (!isEpochValid(owner, epoch)) return@withLock emptyList()
            readUnexpiredEntries(scopeKey, epoch, clock())
        }
    }

    suspend fun loadAll(owners: Iterable<DataScope>): Map<DataScope, List<PendingReplyEntry>> {
        val result = LinkedHashMap<DataScope, List<PendingReplyEntry>>()
        for (owner in owners) {
            val epoch = epochProvider(owner)?.takeIf { it.isNotBlank() } ?: continue
            val entries = load(owner, epoch)
            if (entries.isNotEmpty()) {
                result[owner] = entries
            }
        }
        return result
    }

    suspend fun upsert(
        owner: DataScope,
        epoch: String,
        sessionId: String,
        admissionId: String,
        expiresAtMs: Long = clock() + defaultTtlMs,
    ): Boolean {
        if (sessionId.isBlank() || admissionId.isBlank()) return false
        val scopeKey = owner.persistentKey(NOTIFICATION_SCOPE_LOCAL_KEY)
        return lockFor(scopeKey).withLock {
            val now = clock()
            if (!isEpochValid(owner, epoch)) return@withLock false
            val existing = readUnexpiredEntries(scopeKey, epoch, now)
            if (expiresAtMs <= now) {
                val filtered = existing.filterNot { it.sessionId == sessionId && it.admissionId == admissionId }
                if (filtered.size != existing.size) {
                    writeEntries(scopeKey, epoch, filtered, now)
                }
                return@withLock false
            }
            val updated =
                (
                    existing.filterNot { it.sessionId == sessionId && it.admissionId == admissionId } +
                        PendingReplyEntry(
                            sessionId = sessionId,
                            admissionId = admissionId,
                            expiresAtMs = expiresAtMs,
                        )
                ).takeLast(maxEntriesPerScope)
            if (!isEpochValid(owner, epoch)) return@withLock false
            writeEntries(scopeKey, epoch, updated, now)
            true
        }
    }

    suspend fun remove(
        owner: DataScope,
        epoch: String,
        sessionId: String,
        admissionId: String,
        terminal: Boolean = false,
    ): Boolean {
        val scopeKey = owner.persistentKey(NOTIFICATION_SCOPE_LOCAL_KEY)
        return lockFor(scopeKey).withLock {
            val now = clock()
            if (!isEpochValid(owner, epoch)) return@withLock false
            val existing = readUnexpiredEntries(scopeKey, epoch, now)
            val filtered = existing.filterNot { it.sessionId == sessionId && it.admissionId == admissionId }
            if (filtered.size == existing.size) return@withLock false
            if (!isEpochValid(owner, epoch)) return@withLock false
            val checkpoint = makeCheckpoint(scopeKey, epoch, filtered, now)
            if (terminal) {
                val observation =
                    NotificationEvent(
                        owner,
                        epoch,
                        replyCompletionSourceKey(sessionId, admissionId),
                        "reply",
                        sessionId,
                        now,
                    )
                // If live/detached already posted this turn, insert-or-ignore preserves that outcome.
                dao.recordEventAndCheckpoint(
                    observation.toLedgerRow().copy(state = NotificationDeliveryState.SUPPRESSED),
                    checkpoint,
                )
            } else {
                dao.upsertCheckpoint(checkpoint)
            }
            true
        }
    }

    private fun lockFor(scopeKey: String): Mutex = scopeLocks.getOrPut(scopeKey) { Mutex() }

    private fun isEpochValid(
        owner: DataScope,
        epoch: String,
    ): Boolean = epoch.isNotBlank() && epochProvider(owner) == epoch

    private suspend fun readUnexpiredEntries(
        scopeKey: String,
        epoch: String,
        nowMs: Long,
    ): List<PendingReplyEntry> {
        val checkpoint = dao.getCheckpoint(scopeKey, epoch, STREAM_KEY) ?: return emptyList()
        if (checkpoint.epoch != epoch) return emptyList()
        val decoded =
            runCatching {
                json.decodeFromString<List<PendingReplyEntry>>(checkpoint.cursor)
            }.getOrDefault(emptyList())
        return decoded.filter { it.expiresAtMs > nowMs }.takeLast(maxEntriesPerScope)
    }

    private suspend fun writeEntries(
        scopeKey: String,
        epoch: String,
        entries: List<PendingReplyEntry>,
        nowMs: Long,
    ) = dao.upsertCheckpoint(makeCheckpoint(scopeKey, epoch, entries, nowMs))

    private fun makeCheckpoint(
        scopeKey: String,
        epoch: String,
        entries: List<PendingReplyEntry>,
        nowMs: Long,
    ) = NotificationCheckpointEntity(scopeKey, epoch, STREAM_KEY, json.encodeToString(entries), nowMs)

    companion object {
        const val STREAM_KEY = "pending_replies"
        const val NOTIFICATION_SCOPE_LOCAL_KEY = "notifications"
        const val DEFAULT_MAX_ENTRIES = 8
        const val DEFAULT_TTL_MS = 30L * 60L * 1000L
    }
}
