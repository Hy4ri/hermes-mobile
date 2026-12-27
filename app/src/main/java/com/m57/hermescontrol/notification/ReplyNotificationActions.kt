package com.m57.hermescontrol.notification

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.m57.hermescontrol.data.local.DataScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

internal data class ReplyNotificationAction(
    val owner: DataScope,
    val sessionId: String,
    val enrollment: String? = null,
    val inMemoryAuthGeneration: Long? = owner.inMemoryAuthGeneration,
    val expiresAtMs: Long = Long.MAX_VALUE,
)

@Serializable
internal data class PersistedReplyAction(
    val address: String,
    val connectionProfileId: String,
    val baseUrl: String,
    val activeProfileId: String,
    val sessionId: String,
    val enrollment: String? = null,
    val expiresAtMs: Long,
)

internal interface ReplyActionStore {
    fun read(): List<PersistedReplyAction>

    fun write(actions: List<PersistedReplyAction>)
}

internal class PrefsReplyActionStore(
    context: Context,
) : ReplyActionStore {
    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun read(): List<PersistedReplyAction> {
        val raw = prefs.getString(KEY_ACTIONS, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<PersistedReplyAction>>(raw)
        }.getOrDefault(emptyList())
    }

    override fun write(actions: List<PersistedReplyAction>) {
        prefs.edit().putString(KEY_ACTIONS, json.encodeToString(actions)).apply()
    }

    internal companion object {
        const val PREFS_NAME = "hermes_reply_actions"
        private const val KEY_ACTIONS = "actions"
    }
}

internal class ReplyNotificationActions(
    private val newToken: () -> String = { UUID.randomUUID().toString() },
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = DEFAULT_TTL_MS,
) {
    private val active = LinkedHashMap<String, ReplyNotificationAction>()

    @Volatile
    private var store: ReplyActionStore? = null

    fun attach(context: Context) {
        synchronized(this) {
            if (store != null) return
            val prefsStore = runCatching { PrefsReplyActionStore(context) }.getOrNull() ?: return
            attachStoreLocked(prefsStore)
        }
    }

    @VisibleForTesting
    internal fun attachStore(store: ReplyActionStore?) {
        synchronized(this) {
            if (store == null) {
                this.store = null
                active.clear()
                return
            }
            attachStoreLocked(store)
        }
    }

    private fun attachStoreLocked(newStore: ReplyActionStore) {
        this.store = newStore
        val now = nowMs()
        val restored = runCatching { newStore.read() }.getOrDefault(emptyList())
        for (item in restored) {
            if (item.expiresAtMs <= now) continue
            if (item.address !in active) {
                active[item.address] =
                    ReplyNotificationAction(
                        owner =
                            DataScope(
                                connectionProfileId = item.connectionProfileId,
                                baseUrl = item.baseUrl,
                                activeProfileId = item.activeProfileId,
                            ),
                        sessionId = item.sessionId,
                        enrollment = item.enrollment,
                        inMemoryAuthGeneration = null,
                        expiresAtMs = item.expiresAtMs,
                    )
            }
        }
        pruneLocked(now)
    }

    @Synchronized
    fun replace(
        owner: DataScope,
        sessionId: String,
        allowReply: Boolean,
        enrollment: String? = null,
    ): String? {
        val now = nowMs()
        pruneLocked(now)
        active.entries.removeAll { sameTarget(it.value.owner, owner) && it.value.sessionId == sessionId }
        if (!allowReply) {
            persistLocked()
            return null
        }
        val address = "hermes-reply://action/${newToken()}"
        active[address] =
            ReplyNotificationAction(
                owner = owner,
                sessionId = sessionId,
                enrollment = enrollment,
                expiresAtMs = now + ttlMs,
            )
        pruneLocked(now)
        persistLocked()
        return address
    }

    // A mutable RemoteInput intent conveys text only. The owner and target come
    // from the action we minted (or restored from private storage), never from
    // fill-in extras.
    @Synchronized
    fun claim(
        address: String?,
        owner: DataScope?,
        currentEnrollment: String? = null,
    ): ReplyNotificationAction? {
        if (address.isNullOrBlank() || owner == null) return null
        val now = nowMs()
        pruneLocked(now)
        val action = active[address] ?: return null
        if (!sameTarget(action.owner, owner)) return null
        if (action.enrollment != null && currentEnrollment != null && action.enrollment != currentEnrollment) {
            return null
        }
        if (action.inMemoryAuthGeneration != null &&
            action.inMemoryAuthGeneration != owner.inMemoryAuthGeneration
        ) {
            return null
        }
        active.remove(address)
        persistLocked()
        return action.copy(owner = owner)
    }

    @VisibleForTesting
    @Synchronized
    fun resetForTest() {
        active.clear()
        store = null
    }

    private fun sameTarget(
        a: DataScope,
        b: DataScope,
    ): Boolean =
        a.connectionProfileId == b.connectionProfileId &&
            a.baseUrl.trimEnd('/') == b.baseUrl.trimEnd('/') &&
            a.activeProfileId == b.activeProfileId

    private fun pruneLocked(now: Long) {
        val iterator = active.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value.expiresAtMs <= now) {
                iterator.remove()
            }
        }
        while (active.size > MAX_ACTIONS) {
            active.remove(active.keys.first())
        }
    }

    private fun persistLocked() {
        val backing = store ?: return
        val rows =
            active.entries.map { (address, action) ->
                PersistedReplyAction(
                    address = address,
                    connectionProfileId = action.owner.connectionProfileId,
                    baseUrl = action.owner.baseUrl,
                    activeProfileId = action.owner.activeProfileId,
                    sessionId = action.sessionId,
                    enrollment = action.enrollment,
                    expiresAtMs = action.expiresAtMs,
                )
            }
        runCatching { backing.write(rows) }
    }

    companion object {
        private const val MAX_ACTIONS = 128
        private const val DEFAULT_TTL_MS = 24L * 60L * 60L * 1000L
        val process = ReplyNotificationActions()
    }
}
