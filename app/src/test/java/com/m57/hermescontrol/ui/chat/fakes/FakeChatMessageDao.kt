package com.m57.hermescontrol.ui.chat.fakes

import com.m57.hermescontrol.data.local.ChatMessageDao
import com.m57.hermescontrol.data.local.ChatMessageEntity
import com.m57.hermescontrol.data.local.canonicalMessageOrder
import com.m57.hermescontrol.data.local.isSessionStartMarker
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

/**
 * In-memory [ChatMessageDao] for use in tests.
 * Paging mirrors the DAO's numeric cursor; writes use its default order allocation methods.
 */
class FakeChatMessageDao : ChatMessageDao {
    private val messages: ConcurrentMap<String, ChatMessageEntity> = ConcurrentHashMap()

    private val ordering = compareBy<ChatMessageEntity> { it.sortGroup }.thenBy { it.sortOrder }.thenBy { it.id }

    private var insertionSequence = 0L

    var fullSessionReads = 0
        private set

    var beforeRead: suspend () -> Unit = {}

    override suspend fun sessionExists(sessionId: String): Boolean = messages.values.any { it.sessionId == sessionId }

    override suspend fun getMessagesForSession(sessionId: String): List<ChatMessageEntity> {
        fullSessionReads++
        beforeRead()
        return messages.values
            .filter { it.sessionId == sessionId && it.messageProvenance != "COMPRESSED_ALIAS" }
            .sortedWith(ordering)
    }

    val pageLimits = mutableListOf<Int>()

    override suspend fun getLatestMessagePage(
        sessionId: String,
        limit: Int,
    ): List<ChatMessageEntity> {
        pageLimits += limit
        beforeRead()
        return messages.values
            .filter { it.sessionId == sessionId && it.messageProvenance != "COMPRESSED_ALIAS" }
            .sortedWith(ordering.reversed())
            .take(limit)
    }

    override suspend fun getMessagePage(
        sessionId: String,
        beforeGroup: Int,
        beforeOrder: Long,
        beforeId: String,
        limit: Int,
    ): List<ChatMessageEntity> {
        pageLimits += limit
        beforeRead()
        return messages.values
            .filter {
                it.sessionId == sessionId &&
                    it.messageProvenance != "COMPRESSED_ALIAS" &&
                    (
                        it.sortGroup < beforeGroup ||
                            (
                                it.sortGroup == beforeGroup &&
                                    (it.sortOrder < beforeOrder || (it.sortOrder == beforeOrder && it.id < beforeId))
                            )
                    )
            }.sortedWith(ordering.reversed())
            .take(limit)
    }

    override suspend fun getMessage(id: String): ChatMessageEntity? = messages[id]

    override suspend fun nextLocalOrder(): Long = insertionSequence + 1

    override suspend fun latestCanonicalOrder(sessionId: String): Long? =
        messages.values.filter { it.sessionId == sessionId && it.sortGroup == 0 }.maxOfOrNull { it.sortOrder }

    override suspend fun insertMessage(message: ChatMessageEntity) {
        check(message.id !in messages) { "UNIQUE constraint failed: chat_messages.id (duplicate id=${message.id})" }
        insertionSequence++
        messages[message.id] = message
    }

    override suspend fun updateMessage(message: ChatMessageEntity) {
        if (message.id in messages) {
            messages[message.id] = message
        }
    }

    override suspend fun deleteCanonicalIds(
        sessionId: String,
        ids: List<String>,
    ) {
        ids.forEach { id -> if (messages[id]?.sessionId == sessionId) messages.remove(id) }
    }

    override suspend fun deleteMessagesForSession(sessionId: String) {
        messages.values.removeAll { it.sessionId == sessionId }
    }

    override suspend fun deleteUnconfirmedMessage(id: String) {
        if (messages[id]?.restId == null) messages.remove(id)
    }

    /** Direct access for test setup — bypasses the suspend modifier. */
    fun addMessageDirect(message: ChatMessageEntity) {
        val existing = messages[message.id]
        if (existing == null) insertionSequence++
        val order =
            if (message.isSessionStartMarker()) {
                -1L
            } else {
                canonicalMessageOrder(message.restId ?: message.id, message.sessionId)
            }
        messages[message.id] =
            message.copy(
                sortGroup = if (order != null) 0 else 1,
                sortOrder = order ?: existing?.sortOrder ?: insertionSequence,
            )
    }

    /** Reset all stored messages. */
    fun clear() {
        messages.clear()
        insertionSequence = 0L
    }

    fun idsForSession(sessionId: String): Set<String> =
        messages.values.filter { it.sessionId == sessionId }.mapTo(mutableSetOf()) { it.id }

    /** Returns the number of stored messages. */
    fun count(): Int = messages.size
}
