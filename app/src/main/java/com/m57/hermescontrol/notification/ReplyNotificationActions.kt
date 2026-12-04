package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.local.DataScope
import java.util.UUID

internal data class ReplyNotificationAction(
    val owner: DataScope,
    val sessionId: String,
)

internal class ReplyNotificationActions(
    private val newToken: () -> String = { UUID.randomUUID().toString() },
) {
    private val active = LinkedHashMap<String, ReplyNotificationAction>()

    @Synchronized
    fun replace(
        owner: DataScope,
        sessionId: String,
        allowReply: Boolean,
    ): String? {
        active.entries.removeAll { it.value.owner == owner && it.value.sessionId == sessionId }
        if (!allowReply) return null
        val address = "hermes-reply://action/${newToken()}"
        active[address] = ReplyNotificationAction(owner, sessionId)
        if (active.size > MAX_ACTIONS) active.remove(active.keys.first())
        return address
    }

    // A mutable RemoteInput intent conveys text only. The owner and target come
    // from the action we minted in this process, not from fill-in extras.
    @Synchronized
    fun claim(
        address: String?,
        owner: DataScope?,
    ): ReplyNotificationAction? {
        val action = active[address] ?: return null
        if (owner != action.owner) return null
        return active.remove(address)
    }

    companion object {
        private const val MAX_ACTIONS = 128
        val process = ReplyNotificationActions()
    }
}
