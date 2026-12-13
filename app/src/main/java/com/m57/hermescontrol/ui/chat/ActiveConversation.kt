package com.m57.hermescontrol.ui.chat

/**
 * A model picked in a draft before `session.create` runs.
 * [labelBeforePick] is the model label the draft showed before the first pick,
 * so resetting the draft model restores it locally without any RPC.
 */
internal data class DraftModelPick(
    val provider: String,
    val model: String,
    val labelBeforePick: String?,
)

/** Locally staged draft settings forwarded in `session.create` when the draft mints. */
internal data class DraftSettings(
    val modelPick: DraftModelPick? = null,
    val reasoning: String? = null,
    val fast: Boolean? = null,
) {
    val isDefault: Boolean
        get() = modelPick == null && reasoning == null && fast == null
}

/**
 * Server-side persistence state of a bound session.
 *
 * Legacy gateways create the DB row lazily on the first prompt ([EPHEMERAL] -> [CONFIRMED]).
 * Session-authority gateways persist on `session.create` and return `authority_epoch`
 * ([AUTHORITY_PERSISTED] -> [CONFIRMED]).
 */
internal enum class SessionPersistence {
    /** Created on a legacy gateway; no DB row exists until the first prompt. */
    EPHEMERAL,

    /** Created by a session-authority gateway (`authority_epoch` present); resumable on reconnect. */
    AUTHORITY_PERSISTED,

    /** Confirmed on the server via `message.start`, `session.resume`, or a REST 200 transcript. */
    CONFIRMED,
}

/**
 * Single source of truth for the chat viewport's session lifecycle.
 *
 * Replaces scattered draft/mint/runtime/persistence booleans so illegal combinations
 * (such as accepting live session events while in a draft) are unrepresentable.
 */
internal sealed interface ActiveConversation {
    val generation: Long

    /** No session yet and not in a draft (e.g. initial connect or profile switch wipe). */
    data class Unbound(
        override val generation: Long,
    ) : ActiveConversation

    /** Purely local new-chat draft. No server session exists and no session-scoped events may enter. */
    data class Draft(
        override val generation: Long,
        val settings: DraftSettings = DraftSettings(),
    ) : ActiveConversation

    /** `session.create` for a draft is in flight. Keeps [settings] for rollback on failure or disconnect. */
    data class Minting(
        override val generation: Long,
        val settings: DraftSettings = DraftSettings(),
    ) : ActiveConversation

    /** Attached to a backend session. [runtimeId] may be null while reconnecting or resuming. */
    data class Bound(
        override val generation: Long,
        val storageId: String,
        val runtimeId: String?,
        val persistence: SessionPersistence,
        val readOnly: Boolean = false,
    ) : ActiveConversation {
        fun matchesSessionId(sessionId: String): Boolean = sessionId == runtimeId || sessionId == storageId

        val canResumeOnReconnect: Boolean
            get() = persistence != SessionPersistence.EPHEMERAL

        val hasServerPresence: Boolean
            get() = persistence == SessionPersistence.CONFIRMED
    }
}
