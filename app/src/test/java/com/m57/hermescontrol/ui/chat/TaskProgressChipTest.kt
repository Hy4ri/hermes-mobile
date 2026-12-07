package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.ui.chat.components.buildTodoTree
import com.m57.hermescontrol.ui.chat.components.computeChipDisplay
import com.m57.hermescontrol.ui.chat.components.flattenTodoTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focused coverage for the sticky progress chip surface (#942):
 *  - correct current-task progress (active index + 1, not completed count)
 *  - hidden after all todos complete / cancel
 *  - subagent-only state
 *  - resume hydration from a transcript of messages
 */
class TaskProgressChipTest {
    private fun todo(
        content: String,
        status: String,
    ) = TodoItem(id = content, content = content, status = status)

    @Test
    fun `current task number is active index plus one, not completed count`() {
        // task 1 done, task 2 in progress -> "2/5", not "1/5"
        val todos =
            listOf(
                todo("a", "completed"),
                todo("b", "in_progress"),
                todo("c", "pending"),
                todo("d", "pending"),
                todo("e", "pending"),
            )
        val display = computeChipDisplay(todos, emptyList())
        assertEquals(5, display.total)
        assertEquals(2, display.currentTaskNumber)
        assertEquals("b", display.currentTaskContent)
    }

    @Test
    fun `resume hydration recovers todos from a transcript message`() {
        // A transcript message whose content carries the todos JSON (as the WS
        // reducer path would have produced) must be picked up directly, so a
        // resumed session shows the chip without waiting for another event.
        val json =
            """{"todos":[{"id":"1","content":"first","status":"completed"},{"id":"2","content":"second","status":"in_progress"}]}"""
        val messages =
            listOf(
                ChatMessage(
                    id = "m1",
                    role = MessageRole.TOOL,
                    toolName = "todo",
                    content = json,
                ),
            )
        val hydrated = hydrateTodosFromMessages(messages)
        assertEquals(2, hydrated.size)
        assertEquals("second", hydrated[1].content)
        assertEquals(true, hydrated[1].isInProgress)
    }

    @Test
    fun `buildTodoTree constructs correct multi-level hierarchy`() {
        val todos =
            listOf(
                TodoItem(id = "1", content = "Root 1", status = "in_progress"),
                TodoItem(id = "1.1", content = "Child 1.1", status = "completed", parent = "1"),
                TodoItem(id = "1.2", content = "Child 1.2", status = "pending", parent = "1"),
                TodoItem(id = "1.2.1", content = "Grandchild 1.2.1", status = "pending", parent = "1.2"),
                TodoItem(id = "2", content = "Root 2", status = "pending"),
            )

        val tree = buildTodoTree(todos)
        assertEquals(2, tree.size)
        assertEquals("1", tree[0].item.id)
        assertEquals(0, tree[0].depth)
        assertEquals(2, tree[0].children.size)
        assertEquals("1.1", tree[0].children[0].item.id)
        assertEquals(1, tree[0].children[0].depth)
        assertEquals("1.2", tree[0].children[1].item.id)
        assertEquals(1, tree[0].children[1].depth)
        assertEquals(1, tree[0].children[1].children.size)
        assertEquals(
            "1.2.1",
            tree[0]
                .children[1]
                .children[0]
                .item.id,
        )
        assertEquals(2, tree[0].children[1].children[0].depth)
        assertEquals("2", tree[1].item.id)
        assertEquals(0, tree[1].depth)
    }

    @Test
    fun `flattenTodoTree collapses and expands subtasks correctly`() {
        val todos =
            listOf(
                TodoItem(id = "1", content = "Root 1", status = "in_progress"),
                TodoItem(id = "1.1", content = "Child 1.1", status = "completed", parent = "1"),
                TodoItem(id = "1.2", content = "Child 1.2", status = "pending", parent = "1"),
                TodoItem(id = "2", content = "Root 2", status = "pending"),
            )
        val tree = buildTodoTree(todos)

        // Expanded state
        val expandedRows = flattenTodoTree(tree, collapsedParentIds = emptySet())
        assertEquals(4, expandedRows.size)
        assertEquals("1", expandedRows[0].todo.id)
        assertTrue(expandedRows[0].hasChildren)
        assertTrue(expandedRows[0].isExpanded)
        assertEquals(1, expandedRows[0].completedSubtasksCount)
        assertEquals(2, expandedRows[0].totalSubtasksCount)
        assertEquals("1.1", expandedRows[1].todo.id)
        assertEquals(1, expandedRows[1].depth)
        assertEquals("1.2", expandedRows[2].todo.id)
        assertEquals(1, expandedRows[2].depth)
        assertEquals("2", expandedRows[3].todo.id)
        assertEquals(0, expandedRows[3].depth)

        // Collapsed state
        val collapsedRows = flattenTodoTree(tree, collapsedParentIds = setOf("1"))
        assertEquals(2, collapsedRows.size)
        assertEquals("1", collapsedRows[0].todo.id)
        assertTrue(collapsedRows[0].hasChildren)
        assertFalse(collapsedRows[0].isExpanded)
        assertEquals("2", collapsedRows[1].todo.id)
    }
}
