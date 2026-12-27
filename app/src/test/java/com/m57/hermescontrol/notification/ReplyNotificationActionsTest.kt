package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.local.DataScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyNotificationActionsTest {
    private val owner = DataScope("connection-a", "https://a.example", "default")
    private val other = DataScope("connection-b", "https://b.example", "default")
    private var sequence = 0
    private var now = 1_000L
    private val actions =
        ReplyNotificationActions(
            newToken = { (++sequence).toString() },
            nowMs = { now },
            ttlMs = 60_000L,
        )

    @Test
    fun `equal session IDs on different gateways have distinct one-shot actions`() {
        val first = actions.replace(owner, "chat", true)
        val second = actions.replace(other, "chat", true)
        assertNotEquals(first, second)
        assertNull(actions.claim(first, other))
        val claimedFirst = actions.claim(first, owner)
        assertNotNull(claimedFirst)
        assertEquals(owner, claimedFirst?.owner)
        assertEquals("chat", claimedFirst?.sessionId)
        assertNull(actions.claim(first, owner))
        val claimedSecond = actions.claim(second, other)
        assertNotNull(claimedSecond)
        assertEquals(other, claimedSecond?.owner)
        assertEquals("chat", claimedSecond?.sessionId)
    }

    @Test
    fun `replacement invalidates the older turn and an auth change rejects the new action`() {
        val first = actions.replace(owner, "chat", true)
        val second = actions.replace(owner, "chat", true)
        assertNull(actions.claim(first, owner))
        assertNull(actions.claim(second, owner.copy(inMemoryAuthGeneration = 1)))
        actions.replace(owner, "chat", false)
        assertNull(actions.claim(second, owner))
    }

    @Test
    fun `persisted actions survive process restart and enforce enrollment and ttl`() {
        val memoryStore =
            object : ReplyActionStore {
                var rows: List<PersistedReplyAction> = emptyList()

                override fun read(): List<PersistedReplyAction> = rows

                override fun write(actions: List<PersistedReplyAction>) {
                    rows = actions
                }
            }

        val firstProcess =
            ReplyNotificationActions(
                newToken = { "tok-1" },
                nowMs = { now },
                ttlMs = 10_000L,
            )
        firstProcess.attachStore(memoryStore)
        val address = firstProcess.replace(owner, "chat-42", true, enrollment = "epoch-1")
        assertNotNull(address)

        // Simulate cold process restart with a fresh ReplyNotificationActions instance.
        val restartedProcess =
            ReplyNotificationActions(
                newToken = { "tok-2" },
                nowMs = { now },
                ttlMs = 10_000L,
            )
        restartedProcess.attachStore(memoryStore)

        // Wrong enrollment must be rejected without consuming the action.
        assertNull(restartedProcess.claim(address, owner, currentEnrollment = "epoch-2"))

        // Matching enrollment succeeds after restart and consumes the action.
        val claimed = restartedProcess.claim(address, owner, currentEnrollment = "epoch-1")
        assertNotNull(claimed)
        assertEquals("chat-42", claimed?.sessionId)
        assertNull(restartedProcess.claim(address, owner, currentEnrollment = "epoch-1"))

        // Expired actions are pruned and rejected.
        val expiringAddress = restartedProcess.replace(owner, "chat-99", true, enrollment = "epoch-1")
        now += 15_000L
        assertNull(restartedProcess.claim(expiringAddress, owner, currentEnrollment = "epoch-1"))
    }
}
