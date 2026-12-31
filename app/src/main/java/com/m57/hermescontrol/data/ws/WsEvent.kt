package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ConnectionOperationSnapshot
import com.m57.hermescontrol.data.ws.contract.SessionControlSnapshot
import com.m57.hermescontrol.ui.chat.TodoItem

/** Parsed WebSocket events emitted by [HermesWsClient]. */
sealed class WsEvent {
    // ── Gateway lifecycle ────────────────────────────────────────────────

    data class GatewayReady(
        val data: Map<String, Any?>?,
    ) : WsEvent()

    // ── Session information ──────────────────────────────────────────────

    data class SessionInfo(
        val data: Map<String, Any?>?,
        val sessionId: String? = null,
    ) : WsEvent()

    // ── Message streaming ────────────────────────────────────────────────

    data class MessageStart(
        val sessionId: String?,
        /** Prompt-turn identity (backend v0.22.6+); null on older backends. */
        val turnId: String? = null,
        /** Peer human prompt text carried on visible human admissions. */
        val userText: String? = null,
        /** Gateway attachment refs (`@image:/...`, `@file:/...`) carried alongside [userText]. */
        val userAttachmentRefs: List<String> = emptyList(),
        /** Client submission id for the peer/queued prompt, if present. */
        val userSubmissionId: String? = null,
        /** True when the prompt body was omitted (oversized or compiled batch) and must be hydrated. */
        val userPromptDeferred: Boolean = false,
        /** True when [userPromptDeferred] covers a combined multi-send queue batch. */
        val userPromptBatch: Boolean = false,
        /** Automation admission display kind (`process_complete`, `async_delegation_complete`, etc.). */
        val displayKind: String? = null,
        /** Concise human-readable display text carried on automation admissions. */
        val displayText: String? = null,
        val notificationCategory: String? = null,
        /** Raw prompt/card text carried on automation admissions. */
        val text: String? = null,
        val admissionId: String? = null,
    ) : WsEvent()

    data class MessageToken(
        val token: String,
        val sessionId: String?,
        /** Segment identity of a `message.delta` (backend v0.22.6+); null on older backends. */
        val stamp: SegmentStamp? = null,
    ) : WsEvent()

    /**
     * `message.interim`: the agent sealed one reply segment before a tool call.
     * When `alreadyStreamed` is false (the model emitted interim narration without
     * streaming `message.delta` tokens first), `text` carries the full narration
     * that must be sealed into the live transcript immediately.
     */
    data class MessageInterim(
        val sessionId: String?,
        val stamp: SegmentStamp?,
        val text: String = "",
        val alreadyStreamed: Boolean = false,
    ) : WsEvent()

    data class ThinkingDelta(
        val token: String,
        val sessionId: String?,
    ) : WsEvent()

    data class ReasoningDelta(
        val token: String,
        val sessionId: String?,
    ) : WsEvent()

    /** The model opened a thinking block; its text may arrive later or never (`reasoning.started`). */
    data class ReasoningStarted(
        val sessionId: String?,
    ) : WsEvent()

    data class ReasoningAvailable(
        val sessionId: String?,
        /**
         * Full reasoning text, emitted once reasoning finishes streaming
         * (`reasoning.available` payload `text`). The gateway sends the
         * complete trace here even when per-token `reasoning.delta` events
         * were throttled, dropped, or wiped by a mid-turn tool.start — the
         * client must use it as the authoritative fill for the card.
         */
        val text: String? = null,
    ) : WsEvent()

    data class MessageComplete(
        val text: String,
        val sessionId: String?,
        /**
         * Full reasoning trace for the completed message, carried in the
         * `message.complete` payload (`reasoning` key). Authoritative
         * fallback when per-token `reasoning.delta` events never arrived
         * (e.g. a tool call wiped the streaming buffer mid-turn).
         */
        val reasoning: String? = null,
        /** Stored session id captured before background disconnect clears the active mapping. */
        val storedSessionId: String? = null,
        /** Full raw payload map (including usage/avg_tps) emitted with message.complete. */
        val rawPayload: Map<String, Any?>? = null,
        /** Stable completion identity for notification and read-tracking correlation. */
        val completionId: String =
            java.util.UUID
                .randomUUID()
                .toString(),
        /**
         * True when a host plugin paused this turn (`session.interrupt` with
         * `resume`) and will continue the reply itself: it did not stop here.
         */
        val paused: Boolean = false,
        val admissionId: String? = null,
        val admissionOwner: DataScope? = null,
        /** True when a background wake ended without a reply; streamed thoughts are dropped. */
        val silent: Boolean = false,
        /** Optional `display.runtime_footer` rendered under the reply outside its text. */
        val runtimeFooter: String? = null,
        /** New ordinary session id when a reply typed into a scheduled job's chat continued elsewhere. */
        val continuedSessionId: String? = null,
    ) : WsEvent()

    data class MessageDone(
        val sessionId: String?,
    ) : WsEvent()

    /**
     * The model has answered; only end-of-turn work (hooks, saving) remains before
     * `message.complete` (#2207).
     */
    data class TurnFinishing(
        val sessionId: String? = null,
    ) : WsEvent()

    // ── Tool execution ───────────────────────────────────────────────────

    data class ToolStart(
        val name: String?,
        val data: Map<String, Any?>?,
        val sessionId: String? = null,
    ) : WsEvent()

    data class ToolComplete(
        val name: String?,
        val data: Map<String, Any?>?,
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * Backend flagged tool output as having potential risk (secrets, PII).
     * Emitted alongside tool.progress — carries risk level, findings, and
     * whether content was redacted.
     *
     * Events: `tool.output_risk`
     * Payload: `{ tool_id, name, risk, findings[], redacted }`
     */
    data class ToolOutputRisk(
        val toolId: String = "",
        val name: String = "",
        val risk: String = "low",
        val findings: List<String> = emptyList(),
        val redacted: Boolean = false,
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * Live tool execution progress with optional preview content.
     *
     * Events: `tool.progress`
     * Payload: `{ tool_id?: string, name?: string, preview?: string }`
     */
    data class ToolProgress(
        val name: String? = null,
        val preview: String? = null,
        val sessionId: String? = null,
        val toolId: String? = null,
    ) : WsEvent()

    /**
     * Tool generation active state.
     *
     * Events: `tool.generating`
     * Payload: `{ tool_id?: string, name?: string }`
     */
    data class ToolGenerating(
        val name: String? = null,
        val sessionId: String? = null,
        val toolId: String? = null,
    ) : WsEvent()

    /**
     * Subagent execution and delegation events.
     *
     * Events: `subagent.spawn_requested`, `subagent.start`, `subagent.progress`,
     * `subagent.thinking`, `subagent.tool`, `subagent.complete`
     * Payload includes goal, task_index, task_count, subagent_id, child_session_id,
     * text, status, summary, duration_seconds, tool_name, tool_preview, tool_count.
     */
    data class SubagentEvent(
        val type: String,
        val payload: Map<String, Any?>?,
        val sessionId: String? = null,
    ) : WsEvent()

    // ── Interactive ──────────────────────────────────────────────────────

    data class ClarifyQuestion(
        val qid: String = "q0",
        val question: String = "",
        val choices: List<String> = emptyList(),
        val multiSelect: Boolean = false,
    )

    data class ClarifyRequest(
        val text: String?,
        val options: List<String>?,
        val clarifyId: String? = null,
        val sessionId: String? = null,
        val questionId: String? = null,
        val multiSelect: Boolean = false,
        val questions: List<ClarifyQuestion> = emptyList(),
        val serverRequestId: String? = null,
        val lockedAnswers: Map<String, String> = emptyMap(),
        /** Canonical owner `clarify.request` fence: `clarify.respond` must echo it. */
        val executionGeneration: Int? = null,
    ) : WsEvent()

    /**
     * The prompt is gone server-side: `clarify.expire` (legacy) or `clarify.settled`
     * (canonical owner, published once the prompt resolves or ends). Both close the
     * request for good: the client never re-shows a card for that id (#1779). [settled]
     * marks the canonical event.
     */
    data class ClarifyExpire(
        val clarifyId: String? = null,
        val sessionId: String? = null,
        val settled: Boolean = false,
    ) : WsEvent()

    /**
     * Self-improvement background review summary event.
     * Emitted when background review patches a skill or saves a memory.
     * Payload: `{ text: "Self-improvement review: ..." }`
     */
    data class ReviewSummary(
        val text: String,
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * Context-aware side-question completion event (issue #1015).
     * Emitted when `prompt.btw` completes answering a side question.
     * Payload: `{ task_id: "...", question: "...", text: "..." }`
     */
    data class BtwComplete(
        val taskId: String = "",
        val question: String = "",
        val text: String = "",
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * Composer prompt suggestion emitted after a finished turn while the session is idle.
     * Accepting fills the composer draft and never auto-sends.
     * Payload: { text: "...", turn_id: "..." }
     */
    data class PromptSuggestion(
        val text: String,
        val turnId: String,
        val sessionId: String? = null,
    ) : WsEvent()

    data class ConnectionRequest(
        val snapshot: ConnectionOperationSnapshot,
    ) : WsEvent()

    data class ConnectionUpdate(
        val snapshot: ConnectionOperationSnapshot,
    ) : WsEvent()

    // ── Status ───────────────────────────────────────────────────────────

    data class StatusUpdate(
        val status: String?,
        val data: Map<String, Any?>?,
        val sessionId: String? = null,
        /** Closing compaction edge outcome (`compacted`, `deferred`, `skipped`, `failed`). */
        val outcome: String? = null,
    ) : WsEvent()

    data class SessionUpdated(
        val data: Map<String, Any?>?,
    ) : WsEvent()

    /**
     * Auto-titling renamed a session (issue #1463). Payload `session_id` is the STORED key, not the
     * runtime id; [sessionId] is the envelope's runtime id when the gateway sent one.
     */
    data class SessionTitle(
        val storedSessionId: String,
        val title: String,
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * The backend reclaimed a live runtime session (idle timeout / LRU / orphan reap), broadcast to
     * every client (issue #1463). The stored session survives; only [sessionId], the runtime binding, is gone.
     */
    data class SessionReclaimed(
        val sessionId: String?,
        val storedSessionId: String?,
        val reason: String?,
    ) : WsEvent()

    /**
     * Live token & compression usage snapshot emitted during a turn (issue #919).
     * Carried in `session.usage` push events (`tui_gateway/server.py` `_start_usage_ticker`).
     * Payload: `{ "usage": { "compressions": Int, "context_used": Long, "context_max": Long, ... } }`
     */
    data class SessionUsage(
        val data: Map<String, Any?>?,
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * Revisioned todo snapshot event emitted by backend todo tool updates (issue #1018).
     * Event: `todo.updated`
     * Payload: `{ "todos": [...], "revision": Int }`
     */
    data class TodoUpdated(
        val todos: List<TodoItem> = emptyList(),
        val revision: Int? = null,
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * Live session control snapshot push for active goals, loops, and heartbeats (#1247).
     * Event: `session.control.update`
     * Payload: `{ "control": SessionControlSnapshot }`
     */
    data class SessionControlUpdated(
        val control: SessionControlSnapshot,
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * Generic JSON-RPC server-to-client request. The gateway keeps the request
     * open until the client sends a response frame with this exact [id].
     */
    data class ServerRequest(
        val id: String,
        val method: String,
        val params: Map<String, Any?> = emptyMap(),
        val replayed: Boolean = false,
    ) : WsEvent()

    /** The gateway withdrew a still-open server request (timeout/interruption). */
    data class ServerRequestCancelled(
        val id: String,
        val method: String,
        val reason: String,
        val sessionId: String? = null,
    ) : WsEvent()

    // ── RPC responses ────────────────────────────────────────────────────

    data class RpcResult(
        val id: String,
        val result: Any?,
    ) : WsEvent()

    data class RpcError(
        val id: String,
        val error: JsonRpcError,
    ) : WsEvent()

    // ── Approval request ────────────────────────────────────────────────

    data class ApprovalRequest(
        val command: String?,
        val description: String?,
        val patternKeys: List<String>?,
        val sessionId: String?,
        /**
         * Backend `request_id` — unique across sessions. Sent back as
         * `request_id` in `approval.respond` so the gateway resolves the
         * EXACT pending instead of FIFO-oldest (desktop parity:
         * `prompts.ts` `receiveApprovalRequest` + `approval.tsx` respond).
         * Null on legacy payloads → omit, FIFO-compatible.
         */
        val requestId: String? = null,
        /**
         * Backend-advertised choices (e.g. `["once","session","always","deny"]`,
         * smart-denied → `["once","deny"]`). Null = legacy → UI falls back
         * to Run/Deny.
         */
        val choices: List<String>? = null,
        /**
         * False when the backend won't honor a permanent allow (tirith
         * warning) → hide "Always allow" (desktop `allowPermanent` parity).
         */
        val allowPermanent: Boolean? = null,
        /**
         * True when this is an owner override of a Smart DENY — backend
         * restricts to once/deny only (desktop `smartDenied` parity).
         */
        val smartDenied: Boolean? = null,
        /** JSON-RPC server-request id (`srq-*`) used for the response frame. */
        val serverRequestId: String? = null,
        /** `command` (default), or a sandbox `access` (folder) / `network` (site) request. */
        val kind: ApprovalKind = ApprovalKind.COMMAND,
        /** Folder path of an `access` request. */
        val path: String? = null,
        /** `read` or `read_write` for an `access` request. */
        val access: String? = null,
        /** Host of a `network` request. */
        val host: String? = null,
        /** Human label of the site or folder, when the sandbox supplies one. */
        val label: String? = null,
        /** One-line risk note shown under the card. */
        val risk: String? = null,
        /** Jobs of a batched `schedule` approval card (1-based `index`). */
        val jobs: List<ApprovalJob>? = null,
        /** Timing metadata from `CanonicalPendingPrompt` (v1.0.8). */
        val createdAt: Double? = null,
        val deadlineAt: Double? = null,
        val remainingSeconds: Double? = null,
        val restored: Boolean = false,
        /** Optional execution-boundary, explanation, connector effect, and rule proposal metadata. */
        val runsOn: String? = null,
        val boundary: ApprovalBoundary? = null,
        val why: String? = null,
        val ruleProposal: RuleProposal? = null,
        val effect: ApprovalEffect? = null,
    ) : WsEvent()

    // ── Sudo / secret requests ─────────────────────────────────────────

    /**
     * Backend needs the user's sudo password to continue a turn
     * New gateways use a same-ID JSON-RPC result frame; legacy gateways fall
     * back to `sudo.respond`.
     */
    data class SudoRequest(
        val requestId: String?,
        val sessionId: String?,
        val serverRequestId: String? = null,
    ) : WsEvent()

    /**
     * Backend sudo timeout (120s `_block`) — clears the matching dialog.
     * Payload: `{ request_id }`. Only clears when ids match so a late
     * expire for an old prompt never kills the current one (desktop parity).
     */
    data class SudoExpire(
        val requestId: String?,
        val sessionId: String?,
        val serverRequestId: String? = null,
    ) : WsEvent()

    /**
     * Backend needs a secret value (password / token) to continue a turn
     * New gateways use a same-ID JSON-RPC result frame; legacy gateways fall
     * back to `secret.respond`.
     * `envVar`/`prompt` mirror desktop: title = envVar ?: secretTitle,
     * body = prompt ?: secretDesc.
     */
    data class SecretRequest(
        val requestId: String?,
        val sessionId: String?,
        val envVar: String? = null,
        val prompt: String? = null,
        val serverRequestId: String? = null,
    ) : WsEvent()

    /**
     * Backend secret timeout — clears the matching dialog.
     * Payload: `{ request_id }`. Match-only clear like [SudoExpire].
     */
    data class SecretExpire(
        val requestId: String?,
        val sessionId: String?,
        val serverRequestId: String? = null,
    ) : WsEvent()

    // ── Credential Vault prompts (issue #1090) ──────────────────────────

    data class VaultUnlockRequest(
        val requestId: String?,
        val sessionId: String? = null,
        val backend: String? = null,
        val displayName: String? = null,
        val serverRequestId: String? = null,
    ) : WsEvent()

    data class VaultUnlockExpire(
        val requestId: String?,
        val sessionId: String? = null,
        val serverRequestId: String? = null,
    ) : WsEvent()

    data class VaultSaveLoginRequest(
        val requestId: String?,
        val sessionId: String? = null,
        val origin: String? = null,
        val site: String? = null,
        val serverRequestId: String? = null,
    ) : WsEvent()

    data class VaultSaveLoginExpire(
        val requestId: String?,
        val sessionId: String? = null,
        val serverRequestId: String? = null,
    ) : WsEvent()

    data class VaultCodeRequest(
        val requestId: String?,
        val sessionId: String? = null,
        val site: String? = null,
        val hint: String? = null,
        val serverRequestId: String? = null,
    ) : WsEvent()

    data class VaultCodeExpire(
        val requestId: String?,
        val sessionId: String? = null,
        val serverRequestId: String? = null,
    ) : WsEvent()

    // ── Gateway-level errors ───────────────────────────────────────────

    /**
     * Backend/unhandled failure surfaced by the gateway.
     *
     * Desktop shows these as red toasts (the gateway also writes
     * `[gateway.error]` lines to the console). Mobile was previously
     * dropping this event, so a crashing turn just silently stopped with no
     * explanation. Issue #527 surfaces it in the existing error banner.
     */
    data class GatewayError(
        val message: String?,
    ) : WsEvent()

    // ── Gateway change events ───────────────────────────────────────────

    /**
     * Backend "something changed" broadcast. The gateway advertises
     * `change_events: true` in the `gateway.ready` handshake and emits one of
     * these when its on-disk signatures move (see [ChangeEvents] for the
     * vocabulary), so screens can refresh on change instead of blind-polling.
     * Backends without the feature simply never broadcast — consumers stay
     * quiet.
     */
    data class ChangeEvent(
        val type: String,
        val data: Map<String, Any?>? = null,
    ) : WsEvent()

    /**
     * Hosted-room change push (`groups.changed`). [roomIds] null means something process-wide moved
     * and every open room re-reads. [broadcastId] names one broadcast: the same frame can reach a
     * client once per open socket, and a copy needs no second read.
     */
    data class GroupsChanged(
        val roomIds: List<String>?,
        val broadcastId: String?,
    ) : WsEvent()

    // ── Background job completion ──────────────────────────────────────

    /**
     * A scheduled/background job finished on the gateway.
     *
     * Desktop shows a "Background job finished" toast. Mobile surfaces this as
     * a non-blocking snackbar. The payload may carry `label`/`name` describing
     * the job. Issue #527.
     */
    data class BackgroundComplete(
        val data: Map<String, Any?>?,
    ) : WsEvent()

    // ── Reaction event ────────────────────────────────────────────────────

    /**
     * Backend emitted an affection reaction (ily / <3 / good bot).
     * Payload: `{ "kind": "<str>" }`. Purely cosmetic — play a hearts
     * animation in the chat UI; no persistence needed.
     */
    data class ReactionEvent(
        val kind: String = "",
    ) : WsEvent()

    /**
     * `message.reaction`: the agent (or another client) set/cleared a tapback on a stored
     * message. [reactions] is the row's full list after the write; [rowId] is the gateway
     * SQLite row id, matched against `ChatMessage.serverRowId`.
     */
    data class MessageReactionUpdated(
        val rowId: Long,
        val reactions: List<com.m57.hermescontrol.data.model.MessageReaction>,
        val role: String,
        val sessionId: String?,
    ) : WsEvent()

    // ── Notifications (issue #1563) ──────────────────────────────────────────

    /**
     * Show or replace a keyed out-of-band notice (`notification.show`).
     *
     * Text, level, and kind are required by the gateway contract; ttlMs, key, id,
     * and sessionId are optional contextual metadata.
     */
    data class NotificationShow(
        val text: String,
        val level: String,
        val kind: String,
        val ttlMs: Long? = null,
        val key: String? = null,
        val id: String? = null,
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * Withdraw a previously emitted keyed notice (`notification.clear`).
     */
    data class NotificationClear(
        val key: String,
        val sessionId: String? = null,
    ) : WsEvent()

    /**
     * `plugin.card`: a plugin posted a durable display-only card without a model turn.
     * [directiveName] and [directiveAttrs] are optional display metadata.
     */
    data class PluginCard(
        val sessionId: String?,
        val pluginId: String,
        val cardId: String,
        val text: String,
        val directiveName: String? = null,
        val directiveAttrs: Map<String, String> = emptyMap(),
    ) : WsEvent()

    // ── Replay resync (internal) ──────────────────────────────────────────

    /** Internal: replay could not cover the reconnect gap (truncated or epoch change) — UI must refetch history. */
    data class TranscriptResyncRequired(
        val sessionId: String,
    ) : WsEvent()

    // ── Pet creation progress (issue #2005) ──────────────────────────────

    /**
     * `pet.generate.progress`: init frame with `token` and `count` (so Stop can
     * cancel before any draft arrives), followed by one frame per draft.
     */
    data class PetGenerateProgress(
        val token: String,
        val count: Int,
        val index: Int? = null,
        val dataUri: String? = null,
    ) : WsEvent()

    /**
     * `pet.hatch.progress`: streaming row/phase progress while hatching a pet spritesheet.
     */
    data class PetHatchProgress(
        val event: String,
        val detail: String? = null,
        val state: String? = null,
        val done: Int? = null,
        val total: Int? = null,
    ) : WsEvent()

    // ── Provider OAuth health ────────────────────────────────────────────

    data class ProviderAuthChanged(
        val health: com.m57.hermescontrol.data.ws.contract.ProviderAuthHealth,
    ) : WsEvent()

    /**
     * `plugin.<id>.*`: custom notification pushed by a plugin's Python half (`ctx.emit_to_session` /
     * `broadcast_event`) for its frontend half (`ctx.onEvent`).
     */
    data class PluginEvent(
        val sessionId: String?,
        val pluginId: String,
        val eventType: String,
        val payloadJson: String,
    ) : WsEvent()

    // ── Fallback ─────────────────────────────────────────────────────────

    data class Unknown(
        val raw: String,
    ) : WsEvent()
}
