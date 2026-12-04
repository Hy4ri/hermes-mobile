package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.local.DataScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyNotificationActionsTest {
    private val owner = DataScope("connection-a", "https://a.example", "default")
    private val other = DataScope("connection-b", "https://b.example", "default")
    private var sequence = 0
    private val actions = ReplyNotificationActions { (++sequence).toString() }

    @Test
    fun `equal session IDs on different gateways have distinct one-shot actions`() {
        val first = actions.replace(owner, "chat", true)
        val second = actions.replace(other, "chat", true)
        assertNotEquals(first, second)
        assertNull(actions.claim(first, other))
        assertEquals(ReplyNotificationAction(owner, "chat"), actions.claim(first, owner))
        assertNull(actions.claim(first, owner))
        assertEquals(ReplyNotificationAction(other, "chat"), actions.claim(second, other))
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
}
