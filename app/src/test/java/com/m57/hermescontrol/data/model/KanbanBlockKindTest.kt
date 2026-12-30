package com.m57.hermescontrol.data.model

import com.m57.hermescontrol.data.remote.OkHttpProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KanbanBlockKindTest {
    @Test
    fun `the typed kinds of a blocked card are read as sent`() {
        assertEquals(KanbanBlockKind.NEEDS_INPUT, KanbanBlockKind.of("blocked", "needs_input"))
        assertEquals(KanbanBlockKind.CAPABILITY, KanbanBlockKind.of("blocked", "capability"))
        assertEquals(KanbanBlockKind.TRANSIENT, KanbanBlockKind.of("Blocked", " TRANSIENT "))
    }

    @Test
    fun `an untyped, legacy or unknown kind is a plain block, not a guess`() {
        assertEquals(KanbanBlockKind.UNKNOWN, KanbanBlockKind.of("blocked", null))
        assertEquals(KanbanBlockKind.UNKNOWN, KanbanBlockKind.of("blocked", ""))
        assertEquals(KanbanBlockKind.UNKNOWN, KanbanBlockKind.of("blocked", "dependency"))
        assertEquals(KanbanBlockKind.UNKNOWN, KanbanBlockKind.of("blocked", "waiting_on_vendor"))
    }

    @Test
    fun `a kind left on a card after it was unblocked is ignored`() {
        assertNull(KanbanBlockKind.of("todo", "needs_input"))
        assertNull(KanbanBlockKind.of("ready", "capability"))
        assertNull(KanbanBlockKind.of("archived", "needs_input"))
    }

    @Test
    fun `a board from a gateway with or without block_kind decodes`() {
        val board =
            OkHttpProvider.json.decodeFromString<KanbanBoardResponse>(
                """
                {"columns": [{"name": "blocked", "tasks": [
                  {"id": "t_new", "title": "a", "status": "blocked", "block_kind": "needs_input"},
                  {"id": "t_future", "title": "b", "status": "blocked", "block_kind": "some_new_kind"},
                  {"id": "t_old", "title": "c", "status": "blocked"}
                ]}]}
                """.trimIndent(),
            )
        val kinds =
            board.columns
                .single()
                .tasks
                .map { KanbanBlockKind.of(it.status, it.blockKind) }
        assertEquals(listOf(KanbanBlockKind.NEEDS_INPUT, KanbanBlockKind.UNKNOWN, KanbanBlockKind.UNKNOWN), kinds)
    }
}
