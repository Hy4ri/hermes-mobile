package com.m57.hermescontrol.data.model

/**
 * Why a blocked card is blocked, from the gateway's `block_kind` (hermes-agent `VALID_BLOCK_KINDS`).
 * `dependency` never lands in `blocked` (it waits in `todo`), so it reads as [UNKNOWN] like any other value.
 */
enum class KanbanBlockKind {
    /** Waits on the user to answer a question. */
    NEEDS_INPUT,

    /** Waits on the user to grant a tool or access the worker lacks. */
    CAPABILITY,

    /** Stopped on a possibly flaky failure. */
    TRANSIENT,

    /** No kind, a legacy untyped block, or a kind this app does not know: shown as a plain block. */
    UNKNOWN,
    ;

    /** True for the kinds that wait on the user. */
    val needsUser: Boolean get() = this == NEEDS_INPUT || this == CAPABILITY

    companion object {
        /**
         * The kind of a blocked card, or null when the card is not blocked. The gateway keeps `block_kind`
         * after an unblock, so it only means something while the status is [KanbanStatus.BLOCKED].
         */
        fun of(
            status: String,
            blockKind: String?,
        ): KanbanBlockKind? {
            if (!status.trim().equals(KanbanStatus.BLOCKED, ignoreCase = true)) return null
            return when (blockKind?.trim()?.lowercase()) {
                "needs_input" -> NEEDS_INPUT
                "capability" -> CAPABILITY
                "transient" -> TRANSIENT
                else -> UNKNOWN
            }
        }
    }
}
