package com.m57.hermescontrol.ui.chat

import android.content.Context
import android.content.SharedPreferences
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.ws.JsonRpcError
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** The receipt stays on device until REST confirms a user row; a gateway queue is only volatile. */
@Serializable
data class PendingSend(
    val id: String,
    val scope: String,
    val sessionId: String,
    val text: String,
    val attachments: List<Attachment> = emptyList(),
    val mode: BusySendMode,
    val state: PendingSendState = PendingSendState.QUEUED,
    val createdAt: Long = System.currentTimeMillis(),
    val attempts: Int = 0,
    /** Legacy source URIs are retained for an explicit user retry, never auto-dispatched. */
    val requiresAttachmentRecovery: Boolean = false,
    /** `prompt.submit` `user_row_id` receipt (#1285); null means unproven, not rejected. */
    val userRowId: Long? = null,
    /** Restore and reconnect require exact REST identity, never inferred text. */
    val requiresExactReconciliation: Boolean = false,
    /** Local acknowledgment is not proof of delivery and never gates queue draining. */
    val userOrderingReleased: Boolean = false,
    /** Machine-readable gateway refusal; absent in receipts stored by older app versions. */
    val refusalReason: String? = null,
    /**
     * Set once a session authority took the text into a running turn: the id of the row it becomes when read, or
     * this row's own id when the gateway named none. Only the reader sends such a text again.
     */
    val correctionId: String? = null,
)

@Serializable
enum class PendingSendState {
    QUEUED,
    PARKED,
    SENDING,
    ACCEPTED,
    UNKNOWN,
    REJECTED,
}

/**
 * Reconcile only identities that the transcript merge already mapped to a durable REST row.
 * Content matching belongs to [matchTranscriptMessages], which normalizes gateway wrappers and
 * consumes duplicate occurrences once; repeating that matching against receipts can acknowledge
 * more sends than the history page actually contains.
 */
internal fun pendingSendIdsConfirmedByDurableAliases(
    confirmedAliases: List<ChatMessage>,
    pending: List<PendingSend>,
): Set<String> {
    val durableUserRows =
        confirmedAliases
            .asSequence()
            .filter { it.role == MessageRole.USER && it.canonicalRestId != null }
            .toList()
    val durableUserAliasIds = durableUserRows.mapTo(mutableSetOf()) { it.id }
    // A canonical cache row may own the REST identity instead of the missing optimistic UUID.
    // Only an exact server receipt can bridge that gap; same text is not proof of delivery.
    val durableUserRowIds = durableUserRows.mapNotNullTo(mutableSetOf()) { it.serverRowId }
    val durableSubmissionIds = durableUserRows.mapNotNullTo(mutableSetOf()) { it.submissionId }
    return pending
        .asSequence()
        .filter {
            it.state in
                setOf(PendingSendState.SENDING, PendingSendState.ACCEPTED, PendingSendState.UNKNOWN)
        }.filter {
            // Never allow a content alias to override an exact receipt or idless UNKNOWN.
            when {
                it.userRowId != null -> {
                    it.userRowId in durableUserRowIds
                }

                it.id in durableSubmissionIds -> {
                    true
                }

                else -> {
                    it.state != PendingSendState.UNKNOWN &&
                        !it.requiresExactReconciliation &&
                        it.id in durableUserAliasIds
                }
            }
        }.map { it.id }
        .toSet()
}

/**
 * #1427: the `prompt.submit` `user_row_id` is the exact gateway row for that send, so a history
 * page containing it proves delivery even when the merge could not alias the local bubble.
 */
internal fun pendingSendIdsConfirmedByRowIds(
    pageRowIds: Set<Long>,
    pending: List<PendingSend>,
): Set<String> =
    pending
        .asSequence()
        .filter {
            it.state in setOf(PendingSendState.SENDING, PendingSendState.ACCEPTED, PendingSendState.UNKNOWN)
        }.filter { it.userRowId != null && it.userRowId in pageRowIds }
        .map { it.id }
        .toSet()

/**
 * Session-authority gateways persist `display_metadata.submission_id` on the stored user row
 * instead of returning `user_row_id` on `prompt.submit`. A history page containing that exact
 * submission id proves delivery even when the local bubble was removed or text was rewritten.
 */
internal fun pendingSendIdsConfirmedBySubmissionIds(
    pageSubmissionIds: Set<String>,
    pending: List<PendingSend>,
): Set<String> =
    pending
        .asSequence()
        .filter {
            it.state in setOf(PendingSendState.SENDING, PendingSendState.ACCEPTED, PendingSendState.UNKNOWN)
        }.filter { it.id in pageSubmissionIds || it.correctionId in pageSubmissionIds }
        .map { it.id }
        .toSet()

/** #1427: a receipt holding a gateway `user_row_id` is stored server-side and must never become UNKNOWN. */
internal fun canDemoteAcceptedReceipt(receipt: PendingSend): Boolean = receipt.userRowId == null

/** Synchronous writes keep the queue recoverable when Android kills the process just after a tap. */
class ChatSendStore(
    private val prefs: SharedPreferences? = null,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("chat_send_outbox", Context.MODE_PRIVATE),
    )

    private val json = Json { ignoreUnknownKeys = true }
    private var rows: List<PendingSend> =
        prefs?.getString("rows", null)?.let { raw ->
            runCatching { json.decodeFromString<List<PendingSend>>(raw) }.getOrDefault(emptyList())
        } ?: emptyList()

    init {
        // A request may have reached the gateway before process death. Never replay it automatically.
        replace(
            rows.map {
                it.quarantineLegacyAttachments().let { quarantined ->
                    when (quarantined.state) {
                        PendingSendState.SENDING -> quarantined.copy(state = PendingSendState.UNKNOWN)
                        PendingSendState.ACCEPTED -> quarantined.copy(requiresExactReconciliation = true)
                        else -> quarantined
                    }
                }
            },
        )
    }

    private fun PendingSend.quarantineLegacyAttachments(): PendingSend =
        if (attachments.any { !it.uri.startsWith("file:", ignoreCase = true) }) {
            copy(state = PendingSendState.REJECTED, requiresAttachmentRecovery = true)
        } else {
            this
        }

    @Synchronized
    fun all(): List<PendingSend> = rows

    @Synchronized
    fun put(row: PendingSend) {
        replace(rows.filterNot { it.id == row.id } + row.quarantineLegacyAttachments())
    }

    @Synchronized
    fun remove(id: String) {
        replace(rows.filterNot { it.id == id })
    }

    @Synchronized
    fun update(
        id: String,
        transform: (PendingSend) -> PendingSend,
    ) {
        replace(rows.map { if (it.id == id) transform(it) else it })
    }

    /** For a write that failed: shows now what the next start of the app would make of the stored row. */
    @Synchronized
    fun markUnknownInMemory(
        id: String,
        correctionId: String,
    ) {
        rows =
            rows.map {
                if (it.id == id) {
                    it.copy(
                        state = PendingSendState.UNKNOWN,
                        correctionId = correctionId,
                        requiresExactReconciliation = true,
                    )
                } else {
                    it
                }
            }
    }

    /** Compare the entire captured receipt; a stale UI snapshot must not remove a changed send. */
    @Synchronized
    fun dismissReleasedUnknown(snapshot: PendingSend): Boolean {
        if (snapshot.state != PendingSendState.UNKNOWN || !snapshot.userOrderingReleased) return false
        if (rows.firstOrNull { it.id == snapshot.id } != snapshot) return false
        replace(rows.filterNot { it.id == snapshot.id })
        return true
    }

    @Synchronized
    fun promote(id: String) {
        val row = rows.firstOrNull { it.id == id } ?: return
        replace(
            listOf(row.copy(state = PendingSendState.QUEUED, userOrderingReleased = false, correctionId = null)) +
                rows.filterNot { it.id == id },
        )
    }

    @Synchronized
    fun park(
        scope: String,
        sessionId: String,
    ) {
        replace(
            rows.map {
                if (it.scope == scope && it.sessionId == sessionId && it.state == PendingSendState.QUEUED) {
                    it.copy(state = PendingSendState.PARKED)
                } else {
                    it
                }
            },
        )
    }

    /** Hold everything queued for [scope], in every session. */
    @Synchronized
    fun parkAll(scope: String) {
        if (rows.none { it.scope == scope && it.state == PendingSendState.QUEUED }) return
        replace(
            rows.map {
                if (it.scope == scope && it.state == PendingSendState.QUEUED) {
                    it.copy(state = PendingSendState.PARKED)
                } else {
                    it
                }
            },
        )
    }

    /** Return rows a Stop parked to the queue; the next drain submits them in order. */
    @Synchronized
    fun unpark(
        scope: String,
        sessionId: String,
    ) {
        replace(
            rows.map {
                if (it.scope == scope && it.sessionId == sessionId && it.state == PendingSendState.PARKED) {
                    it.copy(state = PendingSendState.QUEUED)
                } else {
                    it
                }
            },
        )
    }

    private fun replace(next: List<PendingSend>) {
        if (prefs != null && !prefs.edit().putString("rows", json.encodeToString(next)).commit()) {
            error("Could not save chat send queue")
        }
        rows = next
    }
}

/** #1427: uncertain receipt bubbles live in recovery UI, not after their server transcript counterpart. */
internal fun messagesWithoutUnconfirmedReceipts(
    messages: List<ChatMessage>,
    pending: List<PendingSend>,
): List<ChatMessage> {
    val recoveryIds =
        pending
            .filter {
                it.state == PendingSendState.UNKNOWN || it.state == PendingSendState.REJECTED
            }.mapTo(mutableSetOf()) { it.id }
    if (recoveryIds.isEmpty()) return messages
    return messages.filterNot { it.id in recoveryIds && it.canonicalRestId == null }
}

/** #1427: normal submission/acceptance stays in the transcript, not in recovery. */
internal val PendingSend.needsRecovery: Boolean
    get() = state != PendingSendState.SENDING && state != PendingSendState.ACCEPTED

internal const val SESSION_NOT_OWNED = "SESSION_NOT_OWNED"

/** Refusal reason when a cron session is still running or cannot be continued from this surface. */
internal const val CRON_SESSION_READ_ONLY = "cron_session_read_only"

/** The owner did not confirm in time; the message may already be queued there, so delivery is uncertain. */
internal const val SESSION_OWNER_UNCONFIRMED = "SESSION_OWNER_UNCONFIRMED"

/** Only a string-valued reason in an object is part of the gateway refusal contract. */
internal fun refusalReasonOf(error: JsonRpcError): String? = refusalReasonOf(error.data)

internal fun refusalReasonOf(data: JsonElement?): String? {
    val reason = (data as? JsonObject)?.get("reason") as? JsonPrimitive ?: return null
    return reason.takeIf { it.isString }?.content
}

/**
 * Fresh `execution_generation` named on a `stale_generation` refusal (#1418).
 * Present only when the turn's generation moved; absent when the turn is no longer running.
 */
internal fun refusalExecutionGenerationOf(error: Any?): Int? =
    when (error) {
        is JsonRpcError -> {
            if (refusalReasonOf(error) != "stale_generation") {
                null
            } else {
                val raw = (error.data as? JsonObject)?.get("execution_generation") as? JsonPrimitive
                raw?.takeUnless { it.isString }?.intOrNull
            }
        }

        is Map<*, *> -> {
            val data = error["data"] as? Map<*, *>
            if (data?.get("reason") != "stale_generation") {
                null
            } else {
                (data["execution_generation"] as? Number)?.toInt()
            }
        }

        else -> {
            null
        }
    }
