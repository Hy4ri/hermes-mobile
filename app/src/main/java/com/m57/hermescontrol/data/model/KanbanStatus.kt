package com.m57.hermescontrol.data.model

/**
 * The Kanban task statuses the gateway sends in `status` (hermes-agent `kanban_workflow.DEFAULT_STATUSES`).
 * Not an enum: a workflow can define its own statuses, and those must still pass through untouched.
 */
object KanbanStatus {
    const val TRIAGE = "triage"
    const val TODO = "todo"
    const val SCHEDULED = "scheduled"
    const val READY = "ready"
    const val RUNNING = "running"
    const val BLOCKED = "blocked"
    const val REVIEW = "review"
    const val DONE = "done"
    const val ARCHIVED = "archived"

    /** Statuses whose cards are finished: not live work and not shown as open. */
    val CLOSED = setOf(DONE, ARCHIVED)
}
