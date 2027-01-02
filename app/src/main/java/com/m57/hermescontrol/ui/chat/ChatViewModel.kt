package com.m57.hermescontrol.ui.chat

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.assistant.discardScreenCaptureUris
import com.m57.hermescontrol.assistant.isScreenCapturePath
import com.m57.hermescontrol.assistant.panel.AssistantPanelPresence
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.local.SlashUsageStore
import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.DelegationOutcome
import com.m57.hermescontrol.data.model.McpServer
import com.m57.hermescontrol.data.model.ModelCapabilities
import com.m57.hermescontrol.data.model.ModelInfoResponse
import com.m57.hermescontrol.data.model.ModelProvider
import com.m57.hermescontrol.data.model.PickerFallbackRoute
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.ProcessInfo
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.ProjectMembershipEdit
import com.m57.hermescontrol.data.model.SessionCompressResponse
import com.m57.hermescontrol.data.model.SessionMessage
import com.m57.hermescontrol.data.model.SessionMessagesResponse
import com.m57.hermescontrol.data.model.SessionRenameRequest
import com.m57.hermescontrol.data.model.SessionTimelineEntry
import com.m57.hermescontrol.data.model.Toolset
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.UsageSnapshotResponse
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.data.model.VoiceLiveHistoryContent
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveStatusResponse
import com.m57.hermescontrol.data.model.launchCwd
import com.m57.hermescontrol.data.model.parseContextBreakdown
import com.m57.hermescontrol.data.model.parseSlashUsageAccountUsage
import com.m57.hermescontrol.data.model.parseUsageSnapshot
import com.m57.hermescontrol.data.model.reasoningSupport
import com.m57.hermescontrol.data.model.startable
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.GatewayFileClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.repository.VoiceLiveGrantCache
import com.m57.hermescontrol.data.repository.VoiceLiveRepository
import com.m57.hermescontrol.data.repository.VoiceNoteRepository
import com.m57.hermescontrol.data.session.ActiveSessionHolder
import com.m57.hermescontrol.data.session.DeletedSessionEvents
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.session.fenceMovedSessionPatch
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.CommandBlocklist
import com.m57.hermescontrol.data.ws.CommandCatalog
import com.m57.hermescontrol.data.ws.ConnectionOperationParser
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.EventParser
import com.m57.hermescontrol.data.ws.GateAdmission
import com.m57.hermescontrol.data.ws.HermesProjectsSource
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.JsonRpcError
import com.m57.hermescontrol.data.ws.MALFORMED_APPROVAL_CODE
import com.m57.hermescontrol.data.ws.MALFORMED_APPROVAL_MESSAGE
import com.m57.hermescontrol.data.ws.ModelOptionsRepository
import com.m57.hermescontrol.data.ws.ProjectsSource
import com.m57.hermescontrol.data.ws.PromptHistoryRepository
import com.m57.hermescontrol.data.ws.StreamSegmentGate
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.CommandDispatchParams
import com.m57.hermescontrol.data.ws.contract.CommandsCatalogParams
import com.m57.hermescontrol.data.ws.contract.ConfigGetParams
import com.m57.hermescontrol.data.ws.contract.ConfigSetParams
import com.m57.hermescontrol.data.ws.contract.DESKTOP_SESSION_SOURCE
import com.m57.hermescontrol.data.ws.contract.DelegationPauseParams
import com.m57.hermescontrol.data.ws.contract.EmptyParams
import com.m57.hermescontrol.data.ws.contract.FileAttachParams
import com.m57.hermescontrol.data.ws.contract.ImageAttachBytesParams
import com.m57.hermescontrol.data.ws.contract.ImageAttachParams
import com.m57.hermescontrol.data.ws.contract.ImageDetachParams
import com.m57.hermescontrol.data.ws.contract.MediaAttachBytesParams
import com.m57.hermescontrol.data.ws.contract.MediaAttachParams
import com.m57.hermescontrol.data.ws.contract.PetScaleParams
import com.m57.hermescontrol.data.ws.contract.PetSlugParams
import com.m57.hermescontrol.data.ws.contract.ProcessStopParams
import com.m57.hermescontrol.data.ws.contract.PromptBackgroundParams
import com.m57.hermescontrol.data.ws.contract.PromptBtwParams
import com.m57.hermescontrol.data.ws.contract.PromptImageRef
import com.m57.hermescontrol.data.ws.contract.ReloadMcpParams
import com.m57.hermescontrol.data.ws.contract.RollbackDiffParams
import com.m57.hermescontrol.data.ws.contract.RollbackListParams
import com.m57.hermescontrol.data.ws.contract.RollbackRestoreParams
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionBranchParams
import com.m57.hermescontrol.data.ws.contract.SessionBranchWholeParams
import com.m57.hermescontrol.data.ws.contract.SessionCompressParams
import com.m57.hermescontrol.data.ws.contract.SessionControlArgs
import com.m57.hermescontrol.data.ws.contract.SessionCorrectionParams
import com.m57.hermescontrol.data.ws.contract.SessionCreateParams
import com.m57.hermescontrol.data.ws.contract.SessionIdParams
import com.m57.hermescontrol.data.ws.contract.SessionInterruptParams
import com.m57.hermescontrol.data.ws.contract.SessionListParams
import com.m57.hermescontrol.data.ws.contract.SessionMutateParams
import com.m57.hermescontrol.data.ws.contract.SessionResumeParams
import com.m57.hermescontrol.data.ws.contract.SessionWorkspaceMoveParams
import com.m57.hermescontrol.data.ws.contract.SideAttachment
import com.m57.hermescontrol.data.ws.contract.SkillsReloadParams
import com.m57.hermescontrol.data.ws.contract.SlashExecParams
import com.m57.hermescontrol.data.ws.contract.SubagentInterruptParams
import com.m57.hermescontrol.data.ws.contract.SubagentSteerParams
import com.m57.hermescontrol.data.ws.contract.TypedRpcSender
import com.m57.hermescontrol.data.ws.contract.VOICE_LIVE_SURFACE
import com.m57.hermescontrol.data.ws.parseApprovalKindFields
import com.m57.hermescontrol.data.ws.toAny
import com.m57.hermescontrol.data.ws.toJsonElement
import com.m57.hermescontrol.notification.ReplyNotificationTracker
import com.m57.hermescontrol.notification.RequestNoticeCoordinator
import com.m57.hermescontrol.notification.captureTurnBoundary
import com.m57.hermescontrol.notification.correlationScopeId
import com.m57.hermescontrol.notification.replyNotificationScopeId
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.share.IncomingShare
import com.m57.hermescontrol.share.describeFailedShares
import com.m57.hermescontrol.ui.chat.fullbleed.TranscriptUiState
import com.m57.hermescontrol.ui.chat.tool.ToolViewCache
import com.m57.hermescontrol.ui.common.HermesUpdateController
import com.m57.hermescontrol.ui.pet.PetActivity
import com.m57.hermescontrol.ui.pet.PetActivityController
import com.m57.hermescontrol.ui.pet.PetState
import com.m57.hermescontrol.ui.pet.toPetSignals
import com.m57.hermescontrol.voice.audio.AndroidCallAudioPlatform
import com.m57.hermescontrol.voice.audio.CallAudioRoute
import com.m57.hermescontrol.voice.audio.CallAudioRouter
import com.m57.hermescontrol.voice.live.AndroidVoiceLiveCallServiceController
import com.m57.hermescontrol.voice.live.DefaultVoiceLiveTransportFactory
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "ChatViewModel"
private const val MESSAGE_PAGE_SIZE = 150
private const val TIMELINE_PAGE_SIZE = 500
private const val HISTORY_WINDOW_SIZE = 120
private const val MAX_PENDING_RECEIPT_LOOKUPS = 8
private const val PROMPT_HISTORY_LOCAL_CAP = 100
private const val ACCOUNT_USAGE_REFRESH_MS = 30_000L

/** The gateway's "not right now" answers to a mid-turn correction. */
private val REQUEUED_CORRECTION_CODES = setOf(4001, 4009, 4010)
private const val VOICE_NOTE_OFFLINE_MESSAGE = "Voice note not sent — not connected"
private const val VOICE_NOTE_EMPTY_MESSAGE = "No speech detected in the voice note"
private const val VOICE_NOTE_FAILED_MESSAGE =
    "Voice note transcription failed (check gateway STT setup, or switch to On-device in Settings → Chat)"
private const val VOICE_NOTE_UNSENT_MESSAGE =
    "Voice note not sent — transcript kept in the input field"

private val REASONING_EFFORT_LEVELS =
    setOf("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra")

private data class ReasoningSlashArgs(
    val value: String,
    val scopeName: String?,
)

/** Mirrors Desktop's reasoningSlashParams(): flags may appear in any order. */
private fun parseReasoningSlashArgs(arg: String): ReasoningSlashArgs? {
    var scopeName: String? = null
    val values = mutableListOf<String>()

    arg
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .forEach { part ->
            when (part.lowercase()) {
                "--global", "-g", "global" -> scopeName = "global"
                "--session", "-s", "session" -> scopeName = "session"
                else -> values += part
            }
        }

    if (values.isEmpty()) return null
    return ReasoningSlashArgs(values.joinToString(" "), scopeName)
}

private fun rpcResultMap(result: Any?): Map<*, *>? =
    when (result) {
        is JsonElement -> result.toAny() as? Map<*, *>
        is Map<*, *> -> result
        else -> null
    }

/** Exactly one of [encodedFile] (inline Base64 for the frame) or [staged] (already on the gateway). */
private data class PreparedAttachment(
    val attachment: Attachment,
    val encodedFile: File?,
    val staged: GatewayStagedAttachment? = null,
)

private typealias AttachmentRequest = suspend (() -> CompletableDeferred<Any?>) -> CompletableDeferred<Any?>?

/** How the gateway took the attachments of one turn. */
private class AcceptedAttachments {
    /** `@file:` references for the prompt text. */
    val fileRefs = mutableListOf<String>()

    /** Images named by the prompt itself (session authority). */
    val imageRefs = mutableListOf<PromptImageRef>()

    /** Waiting in the session for whatever prompt comes next; null when the gateway did not say under which path. */
    val queuedPaths = mutableListOf<String?>()

    /** Staged files the gateway uses where they are. */
    val keptStagingPaths = mutableSetOf<String>()
}

private sealed interface PrepareAttachmentResult {
    data class Success(
        val prepared: PreparedAttachment,
    ) : PrepareAttachmentResult

    data class TooLarge(
        val message: String,
    ) : PrepareAttachmentResult

    data class Unreadable(
        val message: String,
    ) : PrepareAttachmentResult
}

data class AutoSpeakEvent(
    val sessionId: String?,
    val messageId: String,
    val content: String,
    val speechGeneration: Long,
)

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val currentSessionId: String? = null,
    val composerScope: DataScope? = null,
    /**
     * Endpoint, profile and login this conversation was opened under. Unlike [composerScope] it does not follow a
     * later login, so a mismatch means the transcript belongs to an earlier one.
     */
    val conversationScope: DataScope? = null,
    val composerSessionId: String? = null,
    val composerGeneration: Long = 0L,
    val sessions: List<SessionUi> = emptyList(),
    /** Blank means untitled: the chat screen shows the agent name instead (#1747). */
    val chatTitle: String = "",
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val isAgentTyping: Boolean = false,
    val isMainTurnBusy: Boolean = false,
    val isSending: Boolean = false,
    val busySendMode: BusySendMode = BusySendMode.CORRECT,
    val voiceInputMode: VoiceInputMode = VoiceInputMode.GATEWAY,
    val ttsMode: TtsMode = TtsMode.GATEWAY,
    val autoSpeakReplies: Boolean = false,
    val promptSuggestionsEnabled: Boolean = true,
    val promptHistorySuggestionsEnabled: Boolean = true,
    val pendingSends: List<PendingSend> = emptyList(),
    /** The owner's shared queue is held after a Stop; a Resume or a new prompt releases it. */
    val queueHeld: Boolean = false,
    val isThinking: Boolean = false,
    val thinkingText: String = "",
    /** True while a recorded voice note uploads for server-side transcription. */
    val isTranscribingVoiceNote: Boolean = false,
    /** True when viewing a running Cron Inbox transcript where sending is disabled (board #1145). */
    val isReadOnlyTranscript: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingOlder: Boolean = false,
    val hasOlderMessages: Boolean = false,
    /**
     * Real per-turn tool-call budget (agent.max_turns) from GET /api/config.
     * Null when it could not be fetched — the tool-call dividers then degrade
     * to a bare count instead of a hardcoded default.
     */
    val maxToolCallsPerTurn: Int? = null,
    /** Standalone streaming message — rendered after the main list. */
    val streamingMessage: ChatMessage? = null,
    val errorMessage: String? = null,
    /** Persistent until dismissed/new turn; distinct from one-shot RPC/network snackbars. */
    val replyFailure: ReplyFailure? = null,
    /** Identity of the single non-durable failed assistant projection for this session lifecycle. */
    val replyFailureProjection: ReplyFailureProjection? = null,
    // Background job completion toast (issue #527) — non-blocking snackbar
    val backgroundCompleteMessage: String? = null,
    // Attachment feedback — surfaced as a non-blocking snackbar (issue #724)
    val openError: String? = null,
    val savingAttachmentPath: String? = null,
    // Gateway file currently being downloaded for open — drives the inline
    // loading indicator on the attachment card (issue #913 follow-up).
    val openingAttachmentPath: String? = null,
    val clarifyRequest: ClarifyUi? = null,
    // Sudo / secret prompts — surfaced as dialogs (issue #524)
    val sudoPrompt: SudoPromptUi? = null,
    val secretPrompt: SecretPromptUi? = null,
    // Credential vault prompts — interactive prompt cards (issue #1090)
    val vaultUnlockPrompt: VaultUnlockPromptUi? = null,
    val vaultSaveLoginPrompt: VaultSaveLoginPromptUi? = null,
    val vaultCodePrompt: VaultCodePromptUi? = null,
    val showSessionPicker: Boolean = false,
    // /update confirm dialog (issue #862) — the command is handled client-side
    // Search state lives in ChatSearchState (searchDelegate.searchState) — a
    // snapshot-backed holder, so search updates don't recompose the whole UI.
    // Cached settings
    val typingEffectEnabled: Boolean = true,
    val autoScrollEnabled: Boolean = false,
    val typingEffectDelayMs: Int = 30,
    val messageStatsEnabled: Boolean = false,
    val showUserMessageTokens: Boolean = true,
    val showAssistantMessageTokens: Boolean = true,
    val showTokensPerSecond: Boolean = true,
    val showModelProvider: Boolean = false,
    val groupConsecutiveTools: Boolean = false,
    val welcomeOrbEnabled: Boolean = false,
    val activityOrb: Boolean = false,
    // Commands catalog
    val commandCatalog: CommandCatalog = CommandCatalog(),
    // Per-command usage counts for the slash-autocomplete ranking (issue
    // #865). Empty until the local store loads; commands without recorded
    // usage keep their catalog order.
    val slashUsageCounts: Map<String, Int> = emptyMap(),
    // Shared typed-prompt history (prompt.history.list), newest first, for composer
    // autocomplete. Empty on gateways without the verbs.
    val promptHistory: List<String> = emptyList(),
    // Transient nav request from /resume and /history (issue #864): the
    // screen consumes it by navigating to the history tab, then clears it.
    val openHistoryRequested: Boolean = false,
    // Transient nav requests from /pet and /hatch (issue #2005).
    val openPetSettingsRequested: Boolean = false,
    val openPetCreatePrompt: String? = null,
    // In-session model picker (issue #589) — surfaced when the user types /model
    // (or taps the top-bar model chip). Mirror of the global model screen's
    // picker, but the selection hot-swaps the CURRENT session via the slash path.
    val showModelPicker: Boolean = false,
    val modelPickerProviders: List<ModelProvider> = emptyList(),
    val modelPickerPinned: List<PinnedModel> = emptyList(),
    val modelPickerLoading: Boolean = false,
    val modelPickerServingFallback: PickerFallbackRoute? = null,
    val modelSwitchConfirmMessage: String? = null,
    // #1588: multi-turn /undo N waits here for confirmation before command.dispatch.
    val undoConfirmCount: Int? = null,
    // No gateway pin-state field exists. Offer the idempotent action for any live session.
    val modelPickerCanUseDefault: Boolean = false,
    val isModelResetPending: Boolean = false,
    // Active model label shown in the chip: provider/model when known, otherwise the model-only identifier.
    val currentSessionModel: String? = null,
    // Per-model reasoning capabilities for the current session's model
    // (issue #946). Null when unknown — UI offers full scale.
    val currentModelCapabilities: ModelCapabilities? = null,
    // Reasoning effort level for the current session
    val reasoningLevel: String? = null,
    // Gateway-reported effective effort on the active route (clamped level, e.g. "max" when requested was "ultra")
    val reasoningWireLevel: String? = null,
    // In-flight reasoning effort currently applying via config.set
    val pendingReasoningLevel: String? = null,
    // Fast mode / Priority processing state for the current session
    val fastMode: Boolean = false,
    val isFastModeChanging: Boolean = false,
    // Daybreak: profile-wide `agent.daybreak` (issue #420). [daybreakEnabled] is the
    // optimistic/confirmed display value; eligibility comes from catalog
    // `capabilities.daybreak`, never from this flag.
    val daybreakEnabled: Boolean = false,
    val daybreakPending: Boolean = false,
    val terminalBackend: String? = null,
    // Context-window meter (issue #756): tokens currently used by the session
    // prompt (numerator) and the active model's full context window (denominator).
    // Both null until the first successful fetch.
    val usedContextTokens: Long? = null,
    val fullContextTokens: Long? = null,
    // Detailed token breakdown for the context meter's detail sheet (null until
    // the first successful session-detail fetch).
    val contextBreakdown: ContextBreakdown? = null,
    val isContextDetailLoading: Boolean = false,
    val contextDetailError: String? = null,
    // How many times the current session has been context-compressed (null
    // until the first successful session.usage fetch) — drives the
    // "compressed ×N" badge on the context chip.
    val compressionCount: Int? = null,
    val isCompressing: Boolean = false,
    val compressionStatus: String? = null,
    /** Rolling output tokens/sec over the last ~10 calls. */
    val latestTps: Double? = null,
    /** Latest cumulative backend usage snapshot for the current session. */
    val sessionUsage: UsageSnapshotResponse? = null,
    /** Provider account blocks for the current session route, when the gateway/provider supports them. */
    val accountUsage: AccountUsageResponse? = null,
    val accountUsageFetchedAtMs: Long? = null,
    val isAccountUsageLoading: Boolean = false,
    // Attachment state
    val pendingAttachments: List<Attachment> = emptyList(),
    /** One-shot composer recovery after an attachment is rejected before send. */
    val composerTextToRestore: String? = null,
    // Reaction animation — set when a reaction WS event arrives, auto-clears
    val reactionKind: String? = null,
    /** Monotonic trigger ID so consecutive same-kind reactions re-animate. */
    val reactionTriggerId: Long = 0L,
    /** Side-question state for /btw (issue #1015). */
    val btwState: BtwUiState? = null,
    /** Subagent delegation indicators (issue #538) — transient UI state. */
    val subagentIndicators: List<SubagentIndicator> = emptyList(),
    /** Settled async delegation task outcomes for the active session (`subagent.list` `outcomes`). */
    val delegationOutcomes: List<DelegationOutcome> = emptyList(),
    /** Currently inspected subagent ID for live transcript tail (issue #1089). */
    val inspectingSubagentId: String? = null,
    /** Transient live transcript tail state for the inspected subagent (issue #1089). */
    val subagentTranscript: SubagentTranscriptUiState? = null,
    /** Agent todo / plan items (issue #736). */
    val todos: List<TodoItem> = emptyList(),
    /** Running background processes of the active session, from `process.list` (issue #1503). */
    val backgroundProcesses: List<ProcessInfo> = emptyList(),
    /** Process id currently being killed (drives the in-row spinner). */
    val killingProcessId: String? = null,
    // Session resume recovery (desktop parity: bounded auto-retry + error UI)
    val isSessionReady: Boolean = false,
    /**
     * A new chat without a server session yet (a draft, as on Desktop): the composer is enabled
     * and `session.create` is sent only with the first action that needs a session.
     */
    val isDraftSession: Boolean = false,
    /** Project the not-yet-prompted chat will run in (#1527); null = default workspace. */
    val stagedProject: ProjectInfo? = null,
    /** Projects a new chat can start in, from `projects.list`; empty hides the picker. */
    val startableProjects: List<ProjectInfo> = emptyList(),
    /** Every non-archived project, including folder-less projects for chat membership. */
    val allProjects: List<ProjectInfo> = emptyList(),
    /** Id of the named project owning the live session's cwd (`session.info.project`); null = default workspace. */
    val sessionProjectId: String? = null,
    /**
     * Tri-state persisted project membership (`sessions.project_id`):
     * null = infer from [sessionProjectId] / cwd, "" = explicitly detached, non-empty = explicit project id.
     */
    val explicitProjectId: String? = null,
    /** True while `session.workspace.move` is in flight. */
    val isMovingProject: Boolean = false,
    val failedProjectAssignmentId: String? = null,
    val resumeError: String? = null,
    val isResumeRetrying: Boolean = false,
    /** Text staged to prefill the composer (e.g. from /undo). */
    val pendingPrefillText: String? = null,
    /** Shared-in text (#1601), appended to the live draft by the screen; never replaces it. */
    val pendingSharedText: String? = null,
    /** Tap-to-fill composer prompt suggestion for the latest finished turn. */
    val promptSuggestion: String? = null,
    val replyTarget: com.m57.hermescontrol.data.model.ReplyToTarget? = null,
    val freeTierLimitCard: com.m57.hermescontrol.data.model.FreeTierNotice? = null,
    val freeTierTrayNotice: com.m57.hermescontrol.data.model.FreeTierNotice? = null,
) {
    /** Convenience — derived from [connectionStatus]. */
    val isConnected: Boolean get() = connectionStatus == ConnectionStatus.CONNECTED

    /** False until the user (or agent) says something; the "Session created" marker does not count (#1527). */
    val hasConversation: Boolean get() = messages.any { !it.isSessionStartMarker() }

    // #1605: an unprompted gateway session disappears on restart; keep its draft in the new-chat slot.
    val composerDraftSessionId: String?
        get() = composerSessionId ?: currentSessionId.takeIf { messages.any { it.role == MessageRole.USER } }

    /**
     * True only while a generation can actually be interrupted: typing can
     * start during session preparation, before any runtime session exists,
     * and `session.interrupt` has nothing to stop then. The composer derives
     * its Stop affordance from this instead of [isAgentTyping] alone
     * (review, PR #1250).
     */
    val canInterrupt: Boolean get() = isAgentTyping && isSessionReady
}

data class ChatTimelineState(
    val isOpen: Boolean = false,
    val entries: List<SessionTimelineEntry> = emptyList(),
    val isLoading: Boolean = false,
    val hasMore: Boolean = false,
    val nextCursor: Int? = null,
    val errorMessage: String? = null,
    val jumpingRowId: Int? = null,
    val windowErrorMessage: String? = null,
    val historyMessages: List<ChatMessage>? = null,
    val historyAnchorRowId: Int? = null,
    val historyHasOlder: Boolean = false,
    val historyHasNewer: Boolean = false,
) {
    val isHistorical: Boolean get() = historyMessages != null
}

data class SessionUi(
    val id: String,
    val title: String,
    val messageCount: Int = 0,
    val parentSessionId: String? = null,
    val depth: Int = 0,
)

data class ClarifyQuestionUi(
    val qid: String = "q0",
    val question: String = "",
    val choices: List<String> = emptyList(),
    val multiSelect: Boolean = false,
)

data class ClarifyUi(
    val text: String,
    val options: List<String> = emptyList(),
    val clarifyId: String? = null,
    val questionId: String? = null,
    val multiSelect: Boolean = false,
    val questions: List<ClarifyQuestionUi> = emptyList(),
    val serverRequestId: String? = null,
    val lockedAnswers: Map<String, String> = emptyMap(),
    /** Runtime session that asked; canonical `clarify.respond` must name it (#1779). */
    val sessionId: String? = null,
    /** Canonical owner prompt fence; non-null means `clarify.respond` uses the canonical params. */
    val executionGeneration: Int? = null,
) {
    /** Every id that names this request: the server request id and the clarify/prompt id. */
    val requestIds: Set<String>
        get() = setOfNotNull(serverRequestId, clarifyId)

    /**
     * Normalized list of questions to display. Guarantees at least one question
     * entry even for legacy single-question clarify events.
     */
    val resolvedQuestions: List<ClarifyQuestionUi>
        get() =
            if (questions.isNotEmpty()) {
                questions
            } else {
                listOf(
                    ClarifyQuestionUi(
                        qid = questionId ?: "q0",
                        question = text,
                        choices = options,
                        multiSelect = multiSelect,
                    ),
                )
            }
}

/**
 * State for the context-aware side-question bottom sheet (issue #1015, `/btw`).
 */
data class BtwUiState(
    val taskId: String? = null,
    val question: String = "",
    val answer: String? = null,
    val isLoading: Boolean = true,
    val error: String? = null,
    val attachments: List<Attachment> = emptyList(),
)

/**
 * String sent to the agent when a clarify prompt is dismissed (the Dismiss
 * button). This is a *reject* — "I'm not answering this question" — NOT an
 * instruction to proceed. Deliberately NOT the CLI's interrupt sentinel
 * ("...Use your best judgement to proceed."): a mobile Dismiss is a
 * skip-the-question gesture, not an interrupt of the whole turn. The agent is
 * unblocked but told no answer was given, so it re-asks or backs off rather
 * than charging ahead.
 */
private const val CLARIFY_DISMISS_RESPONSE = "The user cancelled — no answer provided."

/** Transient — not persisted. Holds a pending sudo.password request. */
data class SudoPromptUi(
    val requestId: String?,
    val sessionId: String?,
    val serverRequestId: String? = null,
)

/** Transient — not persisted. Holds a pending secret (token/password) request. */
data class SecretPromptUi(
    val requestId: String?,
    val sessionId: String?,
    val envVar: String? = null,
    val prompt: String? = null,
    val serverRequestId: String? = null,
)

/** Transient — not persisted. Holds a pending vault unlock request (issue #1090). */
data class VaultUnlockPromptUi(
    val requestId: String?,
    val sessionId: String?,
    val backend: String? = null,
    val displayName: String? = null,
    val serverRequestId: String? = null,
)

/** Transient — not persisted. Holds a pending vault save login request (issue #1090). */
data class VaultSaveLoginPromptUi(
    val requestId: String?,
    val sessionId: String?,
    val origin: String? = null,
    val site: String? = null,
    val serverRequestId: String? = null,
)

/** Transient — not persisted. Holds a pending vault 2FA/MFA code request (issue #1090). */
data class VaultCodePromptUi(
    val requestId: String?,
    val sessionId: String?,
    val site: String? = null,
    val hint: String? = null,
    val serverRequestId: String? = null,
)

/**
 * Token breakdown backing the context meter's detail sheet. All values are
 * cumulative lifetime token counts sourced from `GET /api/sessions/{id}`
 * (`input_tokens`, `output_tokens`, `cache_read_tokens`, `cache_write_tokens`,
 * `reasoning_tokens`, `message_count`) — verified present on the live
 * gateway's `sessions` table. Informational accounting only; the meter's
 * live used/full values come from the `session.context_breakdown` RPC
 * (issue #756).
 */
data class ContextBreakdown(
    val inputTokens: Long,
    val outputTokens: Long,
    val cacheReadTokens: Long,
    val cacheWriteTokens: Long,
    val reasoningTokens: Long,
    val messageCount: Int,
)

class ChatViewModel(
    application: Application,
    private val startCleanup: Boolean,
    repo: ChatPersistenceRepository =
        ChatPersistenceRepository {
            HermesDatabase.get(application).chatMessageDao()
        },
    slashUsageStore: SlashUsageStore = SlashUsageStore(application.applicationContext),
    searchDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO,
    private val historyDispatcher: kotlinx.coroutines.CoroutineDispatcher = searchDispatcher,
    private val sendStore: ChatSendStore = ChatSendStore(application),
    private val voiceNoteRepository: VoiceNoteRepository = VoiceNoteRepository(),
    private val voiceLiveRepository: VoiceLiveRepository = VoiceLiveRepository(),
    internal val onCompressionHistoryReplacedForTest: (() -> Unit)? = null,
    private val projectsSource: ProjectsSource = HermesProjectsSource(),
    private val promptHistoryRepository: PromptHistoryRepository = PromptHistoryRepository(),
    private val attachmentStager: ChatAttachmentStager = HttpChatAttachmentStager(),
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, startCleanup = true)

    private val connectionOperationDelegate =
        ChatConnectionOperationDelegate { action ->
            when (action) {
                is ConnectionOperationRequest.Respond -> {
                    HermesWsClient.call(RpcMethods.CONNECTION_RESPOND, action.params)
                }

                is ConnectionOperationRequest.Wake -> {
                    HermesWsClient.call(RpcMethods.CONNECTORS_OPERATION_WAKE, action.params)
                }

                is ConnectionOperationRequest.SignIn -> {
                    HermesWsClient.call(RpcMethods.CONNECTION_SIGN_IN, action.params, suppressErrorEvent = true)
                }
            }
        }

    // ── Internal state ───────────────────────────────────────────────────
    private val _uiState =
        MutableStateFlow(
            runCatching { AuthManager.currentDataScope() }.getOrNull().let {
                ChatUiState(composerScope = it, conversationScope = it)
            },
        )
    private val localTranscriptAppendLock = Any()
    private var localTranscriptPersistenceTail: Job? = null

    /** Guarded by localTranscriptAppendLock; advanced only after the RPC replacement commits. */
    private val compressedHistoryEpochs = mutableMapOf<String, Pair<Long, Long>>()
    val connectionOperationState: StateFlow<ConnectionOperationUiState> = connectionOperationDelegate.state

    private val voiceLiveGrantCache = VoiceLiveGrantCache(voiceLiveRepository)
    private val voiceLiveDelegate =
        ChatVoiceLiveDelegate(
            repository = voiceLiveRepository,
            grantCache = voiceLiveGrantCache,
            transportFactory =
                DefaultVoiceLiveTransportFactory(
                    context = application.applicationContext,
                    repository = voiceLiveRepository,
                    grantCache = voiceLiveGrantCache,
                ),
            audioRouterFactory = { onFocusLost ->
                CallAudioRouter(
                    platform = AndroidCallAudioPlatform(application.applicationContext),
                    onFocusLostPermanent = onFocusLost,
                )
            },
            serviceController = AndroidVoiceLiveCallServiceController(application.applicationContext),
            scopeProvider = { runCatching { AuthManager.currentDataScope() }.getOrNull() },
            historyProvider = ::buildVoiceLiveSeedHistory,
            submitDelegatedPrompt = ::submitVoiceLiveDelegationPrompt,
            onUserWords = { heard -> if (!heard) captureVoiceAttachmentsBeforeCall() },
            spokenCallConsent = AuthManager::spokenCallControlsConsent,
            coroutineScope = viewModelScope,
            prewarmHistoryProvider = {
                if (AuthManager.isLiveCallNewChatEnabled()) emptyList() else buildVoiceLiveSeedHistory()
            },
            transportScope = liveTransportScope,
            holdConnection = HermesWsClient::holdForCall,
            releaseConnection = HermesWsClient::releaseCallHold,
        )
    val voiceLiveStatus: StateFlow<VoiceLiveStatusResponse?> = voiceLiveDelegate.status
    val voiceLiveStatusSettled: StateFlow<Boolean> = voiceLiveDelegate.statusSettled
    internal val voiceLiveStatusWasLimited: Boolean get() = voiceLiveDelegate.statusWasLimited
    val voiceLiveState: StateFlow<VoiceLiveUiState> = voiceLiveDelegate.uiState

    private val _autoSpeakEvents = MutableSharedFlow<AutoSpeakEvent>(extraBufferCapacity = 4)
    val autoSpeakEvents: Flow<AutoSpeakEvent> = _autoSpeakEvents.asSharedFlow()

    fun refreshVoiceLiveStatus(): Job? = voiceLiveDelegate.refreshStatus()

    fun startLiveCall(engineOverride: VoiceLiveMode? = null) =
        voiceLiveDelegate.startCall(
            engineOverride = engineOverride,
            prepareSession = if (AuthManager.isLiveCallNewChatEnabled()) ::openLiveCallSession else null,
        )

    /**
     * Starts a call in the chat that is open now, whatever the "new chat" setting says. A draft has no session
     * for the call's turns yet, so that session is created first.
     */
    fun startLiveCallInOpenChat() =
        voiceLiveDelegate.startCall(prepareSession = if (draftSession) ::openLiveCallSession else null)

    /**
     * Opens the chat a new call runs in and waits until the gateway confirms its session. An unused new
     * chat is reused. Returns null when the session is ready, else the error to show.
     */
    @androidx.annotation.VisibleForTesting
    internal suspend fun openLiveCallSession(): String? {
        val error = getApplication<Application>().getString(R.string.voice_live_new_chat_failed)
        // A disconnected socket queues session.create; do not leave the current chat for that.
        if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED) return error
        if (!isUnusedNewChat()) createNewSession(setLoading = false, mintNow = true)
        mintDraftSession()
        val generation = sessionGeneration
        val settled =
            withTimeoutOrNull(LIVE_CALL_SESSION_TIMEOUT_MS) {
                // An invalid session.create reply reports resumeError and stays in Minting.
                _uiState.first { conversation !is ActiveConversation.Minting || it.resumeError != null }
            }
        if (settled == null) {
            // Same recovery as a lost socket: reject the late reply and keep the draft usable for a retry.
            sessionGeneration++
            restorePendingInitialPrompt(null)
            reopenDraftAfterFailedCreate()
            return error
        }
        val bound = conversation as? ActiveConversation.Bound
        return if (bound?.runtimeId != null && bound.generation == generation) null else error
    }

    /** True for a new chat that nobody has used yet: a draft, or a session holding only its start marker. */
    private fun isUnusedNewChat(): Boolean {
        val state = _uiState.value
        return when (val current = conversation) {
            is ActiveConversation.Draft -> {
                true
            }

            is ActiveConversation.Minting -> {
                state.resumeError == null && pendingInitialPrompt == null && afterDraftMintActions.isEmpty()
            }

            // Only a freshly minted, unconfirmed session with no messages is unused;
            // a resuming existing session has hasServerPresence == true or isLoading == true.
            is ActiveConversation.Bound -> {
                current.runtimeId != null &&
                    state.isSessionReady &&
                    !state.isLoading &&
                    !mainTurnBusy &&
                    !current.hasServerPresence &&
                    state.messages.all { it.role == MessageRole.SYSTEM && it.content == "Session created" }
            }

            is ActiveConversation.Unbound -> {
                false
            }
        }
    }

    fun endLiveCall() = voiceLiveDelegate.endCall("user_hangup")

    fun toggleLiveCallMute() = voiceLiveDelegate.toggleMute()

    fun toggleLiveCallVoice() = voiceLiveDelegate.toggleVoiceSilenced()

    /** Flips the saved "read replies out loud" setting and the chat state that follows it. */
    fun toggleAutoSpeakReplies() {
        val enabled = !AuthManager.isAutoSpeakRepliesEnabled()
        AuthManager.setAutoSpeakRepliesEnabled(enabled)
        _uiState.update { it.copy(autoSpeakReplies = enabled) }
    }

    fun setLiveCallExpanded(expanded: Boolean) = voiceLiveDelegate.setExpanded(expanded)

    fun selectLiveCallAudioRoute(route: CallAudioRoute) = voiceLiveDelegate.selectAudioRoute(route)

    fun dismissLiveCallError() = voiceLiveDelegate.dismissError()

    private fun buildVoiceLiveSeedHistory(): List<VoiceLiveHistoryMessage> {
        val out = ArrayDeque<VoiceLiveHistoryMessage>()
        var budget = 6_000
        for (msg in _uiState.value.messages.asReversed()) {
            val role =
                when (msg.role) {
                    MessageRole.USER -> "user"
                    MessageRole.ASSISTANT -> "assistant"
                    else -> continue
                }
            val text =
                msg.content
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(1_200)
            if (text.isEmpty()) continue
            if (out.size >= 24 || budget - text.length < 0) break
            budget -= text.length
            val type = if (role == "assistant") "output_text" else "input_text"
            out.addFirst(
                VoiceLiveHistoryMessage(
                    role = role,
                    content = listOf(VoiceLiveHistoryContent(type = type, text = text)),
                ),
            )
        }
        return out.toList()
    }

    /**
     * Whether spoken requests take the staged attachments along. On only while the assistant panel shows the call; in
     * the full app they wait in the composer for a typed message.
     */
    internal var voiceCarriesAttachments = false

    /** Only attachments known to predate the microphone. Transcript/tool delivery is not an input timestamp. */
    @Volatile
    private var attachmentsBeforeCall: List<Attachment> = emptyList()

    /** A spoken request with attachments: being uploaded, or the last one that was never sent. */
    private class VoiceTurn(
        val generation: Long,
        val sessionGeneration: Long,
        val sendScope: String,
        val sessionId: String,
        var words: String,
        var attachments: List<Attachment>,
    ) {
        var upload: Job? = null
        var isSent = false
        val finished = CompletableDeferred<Unit>()

        /** True when the user went on talking before this was sent. A cancel or hang-up in between skips a number. */
        fun isContinuedBy(next: VoiceTurn): Boolean =
            !isSent && next.generation == generation + 1 &&
                next.sessionGeneration == sessionGeneration && next.sendScope == sendScope
    }

    private var voiceTurn: VoiceTurn? = null

    /**
     * Legacy gateways queue an attached picture for whichever `prompt.submit` comes next. Held from that attach until
     * this turn's own prompt, or `image.detach`, so a typed send cannot take the picture.
     */
    private val legacyPromptOrder = Mutex()

    /** Waits until a spoken upload has sent its prompt or detached, so a switch does not leave it queued. */
    internal suspend fun awaitSpokenAttachmentRelease() {
        voiceTurn?.finished?.await()
    }

    private fun voiceSessionId(): String? = runtimeSessionId ?: _uiState.value.currentSessionId

    /** Later additions require Send: there is no common capture-time utterance ID across the live providers. */
    @androidx.annotation.VisibleForTesting
    internal fun captureVoiceAttachmentsBeforeCall() {
        // Screen previews always wait for an explicit Send, even across calls.
        attachmentsBeforeCall = _uiState.value.pendingAttachments.filterNot { isScreenCapturePath(it.uri) }
    }

    @androidx.annotation.VisibleForTesting
    internal suspend fun submitVoiceLiveDelegationPrompt(
        prompt: String,
        voiceContext: String?,
        generation: Long,
    ): VoiceLiveSubmitResult {
        // Do not infer attachment consent from the order the vendor delivers ASR or tool callbacks.
        val spokenWith = attachmentsBeforeCall
        val showing =
            if (voiceCarriesAttachments) {
                _uiState.value.pendingAttachments.filter { candidate -> spokenWith.any { it === candidate } }
            } else {
                emptyList()
            }
        if (showing.isEmpty() && voiceTurn == null) {
            val sessionId = voiceSessionId() ?: return VoiceLiveSubmitResult(false)
            val turn = VoiceTurn(generation, sessionGeneration, sendScope(), sessionId, prompt, showing)
            return legacyPromptOrder.withLock {
                // A typed picture may have been waiting for its own prompt when this transcript arrived.
                if (!isCurrentVoiceTurn(turn) || voiceSessionId() != sessionId) {
                    return@withLock VoiceLiveSubmitResult(false)
                }
                sendVoicePrompt(prompt, voiceContext)
            }
        }
        // Not in the caller's scope: hanging up cancels that one, and the attachments must still come back.
        return viewModelScope.async { submitVoiceTurn(prompt, voiceContext, generation, showing) }.await()
    }

    /** The call, the request and the chat are still the ones the user spoke to. */
    private fun isCurrentVoiceTurn(turn: VoiceTurn): Boolean =
        voiceLiveDelegate.currentDelegationGeneration == turn.generation && isInChatOf(turn)

    private fun isInChatOf(turn: VoiceTurn): Boolean =
        sessionGeneration == turn.sessionGeneration && sendScope() == turn.sendScope

    /**
     * Uploads [showing] and sends it with the words. An attachment that cannot be uploaded goes back to the composer
     * and the words go without it. A request that is over by then sends nothing and gives everything back.
     */
    private suspend fun submitVoiceTurn(
        prompt: String,
        voiceContext: String?,
        generation: Long,
        showing: List<Attachment>,
    ): VoiceLiveSubmitResult {
        val sessionId = voiceSessionId() ?: return VoiceLiveSubmitResult(false)
        val turn = VoiceTurn(generation, sessionGeneration, sendScope(), sessionId, prompt, showing)
        val previous = voiceTurn
        voiceTurn = turn
        val prepared = mutableListOf<PreparedAttachment>()
        val keptStagingPaths = mutableSetOf<String>()
        var watcher: Job? = null
        try {
            if (previous != null) {
                previous.upload?.cancel()
                previous.finished.await()
                if (previous.isContinuedBy(turn)) {
                    turn.words = previous.words + "\n" + prompt
                    turn.attachments = (previous.attachments + showing).distinct()
                }
            }

            fun wanted(candidate: Attachment) = turn.attachments.any { it === candidate }
            val taken =
                _uiState
                    .getAndUpdate { it.copy(pendingAttachments = it.pendingAttachments.filterNot(::wanted)) }
                    .pendingAttachments
                    .filter(::wanted)
            if (taken.isNotEmpty()) clearError()
            val isAuthority = wsClient.sessionAuthority

            val results = mutableListOf<Pair<Attachment, PrepareAttachmentResult>>()
            val upload =
                viewModelScope.launch(ioDispatcher) {
                    taken.forEach { results += it to prepareAttachment(it) }
                }
            turn.upload = upload
            watcher =
                viewModelScope.launch {
                    voiceLiveState.first { !isCurrentVoiceTurn(turn) }
                    upload.cancel()
                }
            upload.join()

            results.forEach { (_, result) ->
                if (result is PrepareAttachmentResult.Success) prepared += result.prepared
            }
            return legacyPromptOrder.withLock {
                val batch = attachVoiceBatch(turn, results, isAuthority, keptStagingPaths)
                finishVoiceTurn(turn, taken, batch, isAuthority, voiceContext)
            }
        } finally {
            watcher?.cancel()
            releasePrepared(prepared, keptStagingPaths)
            if (turn.isSent && voiceTurn === turn) voiceTurn = null
            turn.finished.complete(Unit)
        }
    }

    private class VoiceBatch {
        val carried = mutableListOf<Pair<Attachment, AcceptedAttachments>>()
        var problem: String? = null
    }

    private suspend fun attachVoiceBatch(
        turn: VoiceTurn,
        results: List<Pair<Attachment, PrepareAttachmentResult>>,
        isAuthority: Boolean,
        keptStagingPaths: MutableSet<String>,
    ): VoiceBatch {
        val batch = VoiceBatch()
        for ((attachment, result) in results) {
            when (result) {
                is PrepareAttachmentResult.Success -> {
                    val accepted = AcceptedAttachments()
                    try {
                        if (attachToVoiceTurn(turn, result.prepared, isAuthority, accepted)) {
                            batch.carried += attachment to accepted
                            keptStagingPaths += accepted.keptStagingPaths
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.e(TAG, "Failed to upload an attachment for a call", e)
                        batch.problem = batch.problem ?: "Upload failed: ${attachment.name}"
                    }
                }

                is PrepareAttachmentResult.TooLarge -> {
                    batch.problem = batch.problem ?: result.message
                }

                is PrepareAttachmentResult.Unreadable -> {
                    batch.problem = batch.problem ?: result.message
                }
            }
        }

        return batch
    }

    private suspend fun finishVoiceTurn(
        turn: VoiceTurn,
        taken: List<Attachment>,
        batch: VoiceBatch,
        isAuthority: Boolean,
        voiceContext: String?,
    ): VoiceLiveSubmitResult {
        val carried = batch.carried
        var problem = batch.problem
        val stuck = mutableSetOf<Attachment>()
        // A new socket has its own session, which knows nothing of these uploads.
        if (!isCurrentVoiceTurn(turn) || voiceSessionId() != turn.sessionId ||
            wsClient.sessionAuthority != isAuthority
        ) {
            for ((attachment, accepted) in carried) {
                if (!takeBackFromSession(turn.sessionId, accepted)) {
                    stuck += attachment
                    problem =
                        getApplication<Application>().getString(
                            R.string.voice_live_attachment_queued,
                            attachment.name,
                        )
                }
            }
            carried.clear()
        }
        if (isInChatOf(turn)) {
            val sent = carried.mapTo(mutableSetOf()) { it.first }
            val back = taken.filterNot { it in sent || it in stuck }
            _uiState.update {
                it.copy(
                    pendingAttachments = back + it.pendingAttachments,
                    errorMessage = problem ?: it.errorMessage,
                )
            }
        }
        if (!isCurrentVoiceTurn(turn) || voiceSessionId() != turn.sessionId ||
            isAuthority != wsClient.sessionAuthority
        ) {
            return VoiceLiveSubmitResult(false)
        }
        turn.isSent = true
        return sendVoicePrompt(
            prompt = turn.words,
            voiceContext = voiceContext,
            attachments = carried.map { it.first },
            fileRefs = carried.flatMap { it.second.fileRefs },
            imageRefs = carried.flatMap { it.second.imageRefs },
        )
    }

    private suspend fun attachToVoiceTurn(
        turn: VoiceTurn,
        prepared: PreparedAttachment,
        isAuthority: Boolean,
        accepted: AcceptedAttachments,
    ): Boolean =
        isCurrentVoiceTurn(turn) &&
            withContext(ioDispatcher) {
                attachToSession(
                    prepared = prepared,
                    sessionId = turn.sessionId,
                    authorityMedia = isAuthority,
                    accepted = accepted,
                    request = { action ->
                        withContext(Dispatchers.Main.immediate) { if (isCurrentVoiceTurn(turn)) action() else null }
                    },
                )
            }

    /**
     * Undoes an upload that no prompt used. A picture or clip that waits in the session would go with the next prompt
     * by itself, so returning it to the composer as well would send it twice. False when it is still waiting there.
     */
    private suspend fun takeBackFromSession(
        sessionId: String,
        accepted: AcceptedAttachments,
    ): Boolean =
        accepted.queuedPaths.all { path ->
            path != null &&
                try {
                    val request =
                        wsClient.requestTyped(
                            RpcMethods.IMAGE_DETACH,
                            ImageDetachParams(sessionId = sessionId, path = path),
                        )
                    attachReply(request.await())?.get("detached") == true
                } catch (e: Exception) {
                    if (e is CancellationException) currentCoroutineContext().ensureActive()
                    false
                }
        }

    private fun sendVoicePrompt(
        prompt: String,
        voiceContext: String?,
        attachments: List<Attachment> = emptyList(),
        fileRefs: List<String> = emptyList(),
        imageRefs: List<PromptImageRef> = emptyList(),
    ): VoiceLiveSubmitResult {
        val sessionId = voiceSessionId() ?: return VoiceLiveSubmitResult(false)
        val userMessage =
            ChatMessage(
                role = MessageRole.USER,
                content = prompt,
                attachments = attachments.ifEmpty { null },
                tokenCount = TokenEstimator.estimate(prompt).takeIf { it > 0 },
                messageProvenance = MessageProvenance.LOCAL_PENDING,
            )
        _uiState.update { state ->
            state.copy(messages = state.messages + userMessage)
        }
        val queued = mainTurnBusy
        val text = if (fileRefs.isEmpty()) prompt else fileRefs.joinToString("\n") + "\n\n" + prompt
        if (imageRefs.isNotEmpty()) {
            wsClient.sendMessageWithImages(
                sessionId = sessionId,
                text = text,
                attachments = imageRefs,
                queued = queued,
                submissionId = userMessage.id,
                surface = VOICE_LIVE_SURFACE,
                voiceContext = voiceContext,
                voiceTurn = true,
            )
        } else if (wsClient.sessionAuthority) {
            wsClient.sendMessage(
                sessionId = sessionId,
                text = text,
                onSent = null,
                queued = queued,
                submissionId = userMessage.id,
                surface = VOICE_LIVE_SURFACE,
                voiceContext = voiceContext,
                voiceTurn = true,
            )
        } else {
            wsClient.sendMessage(
                sessionId = sessionId,
                text = text,
                onSent = null,
                queued = queued,
                surface = VOICE_LIVE_SURFACE,
                voiceContext = voiceContext,
                voiceTurn = true,
            )
        }
        return VoiceLiveSubmitResult(accepted = true)
    }

    private val connectionBrowserReturnTracker = BrowserReturnTracker()

    fun connectionBrowserLaunched(operationId: String) = connectionBrowserReturnTracker.start(operationId)

    fun connectionBrowserLaunchFailed() = connectionBrowserReturnTracker.cancel()

    fun connectionBrowserPaused() = connectionBrowserReturnTracker.onPause()

    fun connectionBrowserReturned(): String? = connectionBrowserReturnTracker.onResume()?.operationId

    fun abandonConnectionBrowser(): Boolean = connectionBrowserReturnTracker.abandon()

    private val _streamingState = MutableStateFlow(StreamingState())

    // Issue #382: application-boundary stream deduplication gate
    private val streamSegmentGate =
        StreamSegmentGate(
            scopeKeyProvider = {
                runCatching { AuthManager.currentDataScope()?.inMemoryKey() }.getOrNull() ?: "default"
            },
        )

    /** Maps an in-flight RPC id to its method for UI error labeling. */
    private val idToMethod = ConcurrentHashMap<String, String>()

    /** #1556: identity a catalog result belongs to; results for any other owner are dropped. */
    private data class CatalogOwner(
        val scope: DataScope?,
        val profile: String?,
        val runtimeSessionId: String?,
        val cwd: String?,
        val scopeGeneration: Long,
    )

    // Declared before init: handleGatewayReady() can run from the constructor.
    private val catalogRequestOwners = ConcurrentHashMap<String, CatalogOwner>()
    private var catalogInFlightOwner: CatalogOwner? = null
    private var catalogLoadedOwner: CatalogOwner? = null
    private var catalogCwd: String? = null

    private data class SessionRequest(
        val generation: Long,
        val resumeSequence: Long = 0L,
        val sessionId: String? = null,
        val connectionCheckpoint: ConnectionResumeCheckpoint? = null,
        val receiptScope: String? = null,
        val receiptAttempt: Int? = null,
    )

    private data class SendOwner(
        val scope: String,
        val storageSessionId: String,
        val agentSessionId: String,
        val generation: Long,
    )

    private data class HardInterruptRequest(
        val messageId: String,
        val mainTurnEpoch: Long,
        val owner: SendOwner,
        val generationRetried: Boolean = false,
    )

    /** A Stop interrupt; tracks queue-hold fallback (#1142) and one-shot generation retry (#1418). */
    private data class StopInterrupt(
        val mainTurnEpoch: Long,
        val agentSessionId: String,
        val holdQueue: Boolean,
        val generationRetried: Boolean = false,
        val holdRetried: Boolean = false,
    )

    private data class PendingSendReservation(
        val pending: PendingSend,
        val userMessage: ChatMessage,
        val wasStreaming: Boolean,
        val storageSessionId: String,
        val agentSessionId: String,
        val scope: String,
        val generation: Long,
        val mainTurnEpoch: Long,
        val originalPending: PendingSend? = null,
        val recoveryReceipt: PendingSend? = null,
    )

    private data class PendingBranchRequest(
        val generation: Long,
        val params: SessionBranchWholeParams,
    )

    private val sessionRequestById = ConcurrentHashMap<String, SessionRequest>()
    private val branchWholeRequests = ConcurrentHashMap<String, PendingBranchRequest>()
    private val outgoingRequestById = ConcurrentHashMap<String, String>()

    /**
     * #1779: ids of clarify requests this client answered or saw settle. Replays
     * (`open_requests`, `pending_clarify`, event catch-up) can re-deliver a request
     * after it closed; a card for one of these ids is never shown again.
     */
    private val settledClarifyIds = SettledClarifyIds()
    private val acceptedTurnEpochById = ConcurrentHashMap<String, Long>()
    private val hardInterruptRequestById = ConcurrentHashMap<String, HardInterruptRequest>()
    private val stopInterruptById = ConcurrentHashMap<String, StopInterrupt>()
    private val queuedStagingIds = ConcurrentHashMap.newKeySet<String>()
    private val pendingSendReservationLock = Any()
    private val pendingSendReservations = mutableListOf<PendingSendReservation>()
    private var pendingSendReservationJob: Job? = null
    private var queueDrainJob: Job? = null

    /** Resume sequence captured when Stop held the queue. Older snapshots cannot clear it. */
    private var queueHoldFence = 0L

    /** Stops per send scope and chat. A resume reply older than the chat's latest Stop releases nothing. */
    private val stopCounts = ConcurrentHashMap<Pair<String, String>, Int>()

    /** A host plugin paused the reply (`message.complete` `paused`) and will continue it itself. */
    private var replyPaused = false
    private var replyPauseJob: Job? = null
    private var mainTurnBusy = false
        set(busy) {
            field = busy
            _uiState.update { state ->
                if (state.isMainTurnBusy == busy) state else state.copy(isMainTurnBusy = busy)
            }
        }

    private var activeMainTurnId: String? = null
    private var lastCompletedMainTurnId: String? = null
    private var lastMainCompletionAt = 0L
    private var lastSubmissionKey: String? = null
    private var lastSubmissionAt = 0L
    private var sessionGeneration = 0L
    private var scopeGeneration = 0L
    private var mainTurnEpoch = 0L
    private var refreshSessionsJob: Job? = null
    private var refreshProjectsJob: Job? = null
    private var lastPendingSendCreatedAt = 0L

    private var resumeRequestSequence = 0L
    private var activeResumeRequestSequence = 0L
    private var hydrationRequestSequence = 0L
    private var activeHydrationRequestSequence = 0L
    private var resumedGeneration = -1L
    private var hydratedGeneration = -1L

    /** Like [hydratedGeneration], but not for a history the gateway does not have (404). */
    private var historyReadGeneration = -1L

    /** Monotonic start of the current resume, for the recovery timing log (issue #1701). */
    private var resumeStartedAtNanos = 0L

    private fun resumeElapsedMs(): Long = (System.nanoTime() - resumeStartedAtNanos) / 1_000_000L

    /**
     * Single source of truth for the active chat viewport's session lifecycle
     * (`Unbound` / `Draft` / `Minting` / `Bound`).
     */
    private var conversation: ActiveConversation = ActiveConversation.Unbound(generation = 0L)

    /** Runtime TUI session returned by session.create/session.resume; null in drafts or while disconnected. */
    private val runtimeSessionId: String?
        get() = (conversation as? ActiveConversation.Bound)?.runtimeId

    /** True while the new chat is a purely local draft (no server session exists yet). */
    private val draftSession: Boolean
        get() = conversation is ActiveConversation.Draft

    /** Whether the gateway has confirmed a persisted DB row for the bound session. */
    private val sessionHasServerPresence: Boolean
        get() = (conversation as? ActiveConversation.Bound)?.hasServerPresence == true

    /** Whether the bound session can be resumed on reconnect without creating a duplicate. */
    private val canResumeBoundSessionOnReconnect: Boolean
        get() = (conversation as? ActiveConversation.Bound)?.canResumeOnReconnect == true

    private fun bindRuntime(
        storageId: String,
        runtimeId: String,
        persistence: SessionPersistence,
    ) {
        val readOnly = (conversation as? ActiveConversation.Bound)?.readOnly == true
        conversation =
            ActiveConversation.Bound(
                generation = sessionGeneration,
                storageId = storageId,
                runtimeId = runtimeId,
                persistence = persistence,
                readOnly = readOnly,
            )
    }

    private fun markSessionServerPresence() {
        val bound = conversation as? ActiveConversation.Bound ?: return
        if (bound.persistence != SessionPersistence.CONFIRMED) {
            conversation = bound.copy(persistence = SessionPersistence.CONFIRMED)
        }
    }

    private fun clearBoundRuntimeId(newGeneration: Long = sessionGeneration) {
        val bound = conversation as? ActiveConversation.Bound ?: return
        conversation = bound.copy(generation = newGeneration, runtimeId = null)
    }

    /** Issue #969: Prompt staged before session.create resolves. */
    private data class PendingPrompt(
        val text: String,
        val attachments: List<Attachment>,
        val wasStreaming: Boolean,
        val userMessage: ChatMessage,
        val createdAt: Long,
        val mainTurnEpoch: Long,
    )

    /**
     * A draft's initial prompt whose `session.create` was still in flight when the user tapped `+`
     * or switched away. When the reply lands, the prompt is dispatched to the minted session in
     * the background without touching the active viewport.
     */
    private data class DetachedMint(
        val scope: String,
        val prompt: PendingPrompt,
    )

    private var pendingInitialPrompt: PendingPrompt? = null
    private var pendingNewConversationSend: PendingSend? = null
    private val detachedMintsByGeneration = ConcurrentHashMap<Long, DetachedMint>()

    /** Actions that wait for the draft's session. They run after the `session.create` reply. */
    private val afterDraftMintActions = mutableListOf<() -> Unit>()

    /** Shared content waiting for the new session it was routed to (#1601); survives session resets. */
    private var stagedShare: IncomingShare? = null

    /** Dedupe guard for [recoverGoneSession] (WS reject + REST 404 land together). */
    private var sessionGoneRecoveryInFlight = false

    /** Show the "session gone" notice once the recovery create lands (create wipes messages). */
    private var pendingGoneSessionNotice = false
    private var loadedMessageOffset = 0

    /**
     * True once the backend honored `order=latest` on the initial page (the
     * pagination echo came back). Offsets then count BACK from the newest
     * message and older pages INCREASE the offset; a full page means more
     * older messages exist. False on legacy backends (no `order` param) —
     * offsets stay absolute and decrease toward 0 (issue #859).
     */
    private var latestPaging = false

    /** #1568: true once this session's REST paging protocol is known (hydration or a sync probe). */
    private var pagingProtocolProbed = false
    private var isSyncingMessages = false

    /** #2251: a sync asked for while one is in flight runs once more when that sync ends. */
    private var syncRequested = false
    private var cacheCursor: ChatPersistenceRepository.Cursor? = null
    private var cacheHasOlder = false
    private var cacheLoaded = false
    private var serverHasOlder = false
    private var cacheJob: Job? = null
    private var hydrationJob: Job? = null
    private var olderJob: Job? = null
    private var syncJob: Job? = null
    private var receiptLookupJob: Job? = null
    private var receiptLookupCursor = 0L
    private val historyFetchMutex = Mutex()
    private var timelineJob: Job? = null
    private var historyWindowJob: Job? = null
    private var timelineRequestSequence = 0L
    private var activeTimelineRequestSequence = 0L
    private var historyWindowRequestSequence = 0L
    private var activeHistoryWindowRequestSequence = 0L
    private val _timelineState = MutableStateFlow(ChatTimelineState())

    // ── Session resume recovery (desktop parity) ────────────────────────
    // Bounded auto-retry with exponential backoff, mirroring the desktop's
    // use-route-resume: a failed session.resume retries 1s→2s→4s→8s up to
    // MAX_RESUME_RETRIES, then surfaces an explicit error + manual Retry
    // instead of latching the spinner forever.
    private var resumeRetrySessionId: String? = null
    private var resumeRetryAttempt = 0
    private var resumeRetryJob: Job? = null
    val streamingState: StateFlow<StreamingState> = _streamingState.asStateFlow()
    val timelineState: StateFlow<ChatTimelineState> = _timelineState.asStateFlow()

    /** Tracks the auto-clear coroutine for reaction animations. */
    private var reactionClearJob: Job? = null

    /** Last confirmed model label from backend session metadata or accepted live usage (issue #1103, #1721). */
    private var lastConfirmedSessionModel: String? = null

    /** Model generation counter to prevent stale context writes across switches (issue #1103). */
    private var modelGeneration: Long = 0L

    /** Generation at the last main-turn start; retained until the next start to reject late usage (#1721). */
    private var activeTurnModelGeneration: Long = 0L

    private fun confirmModelIfChanged(
        oldModel: String?,
        newModel: String?,
    ) {
        if (newModel != null && !newModel.equals(oldModel, ignoreCase = true) &&
            newModel.equals(_uiState.value.currentSessionModel, ignoreCase = true) &&
            !modelSwitchDelegate.isSwitchPending()
        ) {
            lastConfirmedSessionModel = newModel
            modelSwitchDelegate.onModelConfirmed(newModel)
        }
    }

    /** Request sequence counter for fetchContextUsage calls. */
    private var contextFetchSequence: Long = 0L

    /** Tracks the latest context-usage poll or refetch job. */
    private var contextUsageJob: Job? = null

    private data class ContextUsageOwner(
        val sessionId: String,
        val runtimeId: String?,
        val scope: DataScope?,
        val sessionGeneration: Long,
        val modelGeneration: Long,
        val model: String?,
        val profile: String?,
    )

    private var contextUsageOwner: ContextUsageOwner? = null

    private data class ContextModelKey(
        val scope: DataScope?,
        val model: String?,
        val generation: Long,
        val profile: String?,
    )

    private var contextModelInfoCache: Pair<ContextModelKey, ModelInfoResponse>? = null

    private var contextDetailJob: Job? = null

    private data class ContextDetailOwner(
        val sessionId: String,
        val scope: DataScope?,
        val generation: Long,
        val profile: String?,
    )

    private var contextDetailOwner: ContextDetailOwner? = null

    /** #1558: cumulative accounting is fetched only when the detail surface explicitly requests it. */
    fun fetchSessionDetailBreakdown() {
        val sessionId = _uiState.value.currentSessionId ?: return
        val scope = AuthManager.currentDataScope()
        val profile = scope?.activeProfileId ?: AuthManager.activeProfileId.value
        val owner = ContextDetailOwner(sessionId, scope, sessionGeneration, profile)
        if (contextDetailJob?.isCompleted == false && contextDetailOwner == owner) return
        val service = ApiClient.hermesApi
        contextDetailJob?.cancel()
        contextDetailOwner = owner

        fun ownsDetail(): Boolean =
            contextDetailOwner == owner && sessionGeneration == owner.generation &&
                _uiState.value.currentSessionId == sessionId && AuthManager.currentDataScope() == scope &&
                (scope != null || AuthManager.activeProfileId.value == profile)

        val job =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val result =
                        withContext(ioDispatcher) {
                            safeApiCall(retries = 0) { service.getSessionDetail(sessionId, profile) }
                        }
                    if (!ownsDetail()) return@launch
                    when (result) {
                        is NetworkResult.Success -> {
                            val detail = result.data
                            val input = detail.input_tokens
                            if (input == null) {
                                _uiState.update {
                                    it.copy(contextDetailError = "Token accounting is not available for this session")
                                }
                            } else {
                                _uiState.update {
                                    it.copy(
                                        contextBreakdown =
                                            ContextBreakdown(
                                                inputTokens = input,
                                                outputTokens = detail.output_tokens ?: 0L,
                                                cacheReadTokens = detail.cache_read_tokens ?: 0L,
                                                cacheWriteTokens = detail.cache_write_tokens ?: 0L,
                                                reasoningTokens = detail.reasoning_tokens ?: 0L,
                                                messageCount = detail.message_count ?: 0,
                                            ),
                                    )
                                }
                            }
                        }

                        is NetworkResult.Failure -> {
                            _uiState.update { it.copy(contextDetailError = result.error.message) }
                        }
                    }
                } finally {
                    if (contextDetailOwner == owner) {
                        contextDetailOwner = null
                        contextDetailJob = null
                        _uiState.update { it.copy(isContextDetailLoading = false) }
                    }
                }
            }
        contextDetailJob = job
        _uiState.update { it.copy(isContextDetailLoading = true, contextDetailError = null) }
        job.start()
    }

    private val wsClient = HermesWsClient
    private var accountUsageJob: Job? = null
    private var accountUsageLastFetchKey: String? = null
    private var accountUsageLastFetchMs: Long = 0L
    private val accountUsageRequestSequence = AtomicLong(0L)
    private val projectMembershipRevision = AtomicLong(0L)

    // ── Session persistence ──────────────────────────────────────────────
    private val repo: ChatPersistenceRepository = repo
    private val slashUsageStore: SlashUsageStore = slashUsageStore
    private val slashDispatcher = SlashCommandDispatcher()

    /**
     * Progress popup for `/update` from chat (issue #862). The backend `/update`
     * handler is interactive + session-exiting and can never answer the slash
     * worker (45s timeout), so the command is intercepted client-side and
     * routed through the same REST action + shared popup as the System screen.
     */
    val serverUpdate = HermesUpdateController(scope = viewModelScope)
    private val searchDelegate =
        ChatSearchDelegate(
            scope = viewModelScope,
            uiState = _uiState,
            dispatcher = searchDispatcher,
        )

    /** Snapshot-backed in-chat search state (see [ChatSearchDelegate]). */
    val searchState: ChatSearchState
        get() = searchDelegate.searchState
    private val attachmentsDelegate = ChatAttachmentsDelegate(uiState = _uiState)

    private val mediaDelegate =
        ChatMediaDelegate(
            uiState = _uiState,
            getApplication = { getApplication() },
            scope = viewModelScope,
            ioDispatcher = ioDispatcher,
            // Gated mode: an expired cookie needs a sign-in; token mode already refreshed and retried.
            onSessionExpired = { if (AuthManager.isGatedMode()) relogin.open() },
        )

    /** In-chat re-login dialog: matches the gateway's sign-in providers (issue #1641). */
    val relogin =
        ChatReloginController(
            scope = viewModelScope,
            backend =
                com.m57.hermescontrol.data.remote
                    .ChatReloginAuthenticator(context = application.applicationContext, ioDispatcher = ioDispatcher),
            browserErrorText = { result ->
                com.m57.hermescontrol.ui.authlogin
                    .browserLoginErrorText(getApplication(), result)
            },
            onAuthenticated = { reconnect() },
        )

    val reloginState: StateFlow<ReloginUiState> = relogin.state

    private val modelSwitchDelegate =
        ChatModelSwitchDelegate(
            scope = viewModelScope,
            ioDispatcher = ioDispatcher,
            uiState = _uiState,
            runtimeSessionId = { runtimeSessionId },
            canResetModel = {
                when (val conv = conversation) {
                    is ActiveConversation.Draft -> conv.settings.modelPick != null
                    is ActiveConversation.Bound -> conv.runtimeId != null
                    else -> false
                }
            },
            wsSend = { params, onSent -> wsClient.send(RpcMethods.CONFIG_SET, params, onSent) },
            trackRequest = { id, method -> trackRequest(id, method) },
            addAssistantMessage = { text -> addAssistantMessage(text) },
            fetchContextUsage = { fetchContextUsage() },
            onModelSwitchInitiated = { onModelSwitchInitiated() },
            wsRequest = { params -> wsClient.call(RpcMethods.CONFIG_SET, params) },
            wsGetRequest = { params -> wsClient.call(RpcMethods.CONFIG_GET, params) },
            getSessionServingFallback = { sessionId ->
                ModelOptionsRepository().loadSessionServingFallback(sessionId)
            },
        ).apply {
            attachScopeObserver(viewModelScope)
        }

    private val credentialPromptsDelegate =
        ChatCredentialPromptsDelegate(
            scope = viewModelScope,
            ioDispatcher = ioDispatcher,
            uiState = _uiState,
            wsSend = { method, params, onSent -> wsClient.send(method, params, onSent) },
            trackRequest = { id, method -> trackRequest(id, method) },
            respondToServerRequest = { id, result -> wsClient.respondToServerRequest(id, result) },
        )

    private val approvalsDelegate =
        ChatApprovalsDelegate(
            scope = viewModelScope,
            ioDispatcher = ioDispatcher,
            uiState = _uiState,
            runtimeSessionId = { runtimeSessionId },
            rpc =
                object : TypedRpcSender {
                    override fun <P> send(
                        method: RpcMethod<P, *>,
                        params: P,
                        onSent: ((String) -> Unit)?,
                    ): String = wsClient.send(method, params, onSent)
                },
            trackRequest = { id, method -> trackRequest(id, method) },
            addSystemMessage = { text -> addSystemMessage(text) },
            respondToServerRequest = { id, result -> wsClient.respondToServerRequest(id, result) },
        )

    private val clarifyDelegate =
        ChatClarifyDelegate(
            uiState = _uiState,
            scope = viewModelScope,
            ioDispatcher = ioDispatcher,
            persistMessage = { msg, sid -> repo.persistMessage(msg, sid) },
            wsClient = wsClient,
            trackRequest = { id, method -> trackRequest(id, method) },
            respondToServerRequest = { id, result -> wsClient.respondToServerRequest(id, result) },
            markClarifySettled = { ids -> settledClarifyIds.addAll(ids) },
            isClarifySettled = { id -> id in settledClarifyIds },
        )

    private val subagentsDelegate =
        ChatSubagentsDelegate(
            uiState = _uiState,
            scope = viewModelScope,
            ioDispatcher = ioDispatcher,
            // Session-scoped gateway RPCs accept only the live runtime id. The stored id is always
            // rejected, so no fallback (issue #1701).
            runtimeSessionId = { runtimeSessionId },
        )

    private val processesDelegate =
        ChatProcessesDelegate(
            uiState = _uiState,
            scope = viewModelScope,
            ioDispatcher = ioDispatcher,
            // Session-scoped gateway RPCs accept only the live runtime id. The stored id is always
            // rejected, so no fallback (issue #1701).
            runtimeSessionId = { runtimeSessionId },
        )

    private val sessionControlDelegate =
        ChatSessionControlDelegate(
            scope = viewModelScope,
            ioDispatcher = ioDispatcher,
            runtimeSessionId = { runtimeSessionId },
            onGoalResumeDispatch = { message, goalResumeToken ->
                submitPrompt(
                    text = message,
                    queued = mainTurnBusy,
                    goalResume = goalResumeToken,
                )
            },
        )

    private val freeTierNoticesSource =
        com.m57.hermescontrol.data.ws
            .FreeTierNoticesSource()

    fun refreshFreeTierNotices() {
        viewModelScope.launch(ioDispatcher) {
            freeTierNoticesSource.refresh()
            publishFreeTierNotices()
        }
    }

    fun dismissFreeTierNotice(noticeId: String) {
        freeTierNoticesSource.dismiss(noticeId)
        publishFreeTierNotices()
    }

    private fun publishFreeTierNotices() {
        _uiState.update {
            it.copy(
                freeTierLimitCard = freeTierNoticesSource.activeLimitCard(),
                freeTierTrayNotice = freeTierNoticesSource.activeTrayNotice(),
            )
        }
    }

    val sessionControlState: StateFlow<SessionControlUiState> = sessionControlDelegate.state

    private val streamingController =
        ChatStreamingController(
            scope = viewModelScope,
            uiState = _uiState,
            streamingState = _streamingState,
            isCurrentSession = { sessionId -> isCurrentSession(sessionId) },
            isTestEnvironment = { isTestEnvironment() },
        )

    private val mcpDelegate = ChatMcpDelegate(scope = viewModelScope, ioDispatcher = ioDispatcher)
    val mcpState: StateFlow<McpQuickToggleUiState> = mcpDelegate.state

    fun openMcpToggle() = mcpDelegate.open()

    fun toggleMcpToolset(toolset: Toolset) = mcpDelegate.toggleToolset(toolset)

    fun toggleMcpServer(server: McpServer) = mcpDelegate.toggleMcpServer(server)

    // ── Public state ─────────────────────────────────────────────────────

    /**
     * Combined UI state: merges internal state with the WS connection status
     * flow so there is a single source of truth for connection state.
     */
    val uiState: StateFlow<ChatUiState> =
        combine(
            _uiState,
            wsClient.connectionStatus,
        ) { state, connStatus ->
            state.copy(connectionStatus = connStatus)
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            _uiState.value,
        )

    val transcriptState: StateFlow<TranscriptUiState> =
        combine(uiState, timelineState, streamingState) { chat, timeline, streaming ->
            TranscriptUiState.resolve(chat, timeline, streaming, savingAttachmentPath = null, speakingMessageId = null)
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            TranscriptUiState.resolve(_uiState.value, _timelineState.value, _streamingState.value, null, null),
        )

    private val petActivityController = PetActivityController(viewModelScope)
    val petActivity: StateFlow<PetActivity> = petActivityController.activity
    val petState: StateFlow<PetState> = petActivityController.state
    val petUnread: StateFlow<Boolean> = petActivityController.unread

    fun setPetChatVisible(visible: Boolean) = petActivityController.setChatVisible(visible)

    fun clearPetUnread() = petActivityController.clearUnread()

    init {
        viewModelScope.launch {
            combine(_uiState, _streamingState) { chat, streaming ->
                chat.toPetSignals(streaming)
            }.distinctUntilChanged().collect { signals ->
                petActivityController.onChatSnapshot(signals)
            }
        }

        // Parse tool payloads off the main thread before the transcript
        // composes them (issue #1327); ToolBubble then reads a cache hit.
        viewModelScope.launch(searchDispatcher) {
            _uiState
                .map { it.messages }
                .distinctUntilChanged()
                .conflate()
                .collect { messages ->
                    for (message in messages) {
                        if (message.role == MessageRole.TOOL) {
                            ToolViewCache.prewarm(message.content, message.toolName, message.isToolRunning)
                        }
                    }
                }
        }
    }

    /**
     * Session ID to resume when the WebSocket connects. Set synchronously by
     * [ChatScreen] via `SideEffect` during composition — before any WS event
     * can be processed. This prevents the race where [GatewayReady] fires
     * before ChatScreen's `LaunchedEffect` can call [switchSession], causing
     * [createNewSession] to create an empty chat that overwrites the
     * notification session (issue #240).
     */
    var initialSessionId: String? = null

    init {
        refreshSettings()
        refreshMaxToolCallsPerTurn()

        connectWebSocket(setLoading = false)
        viewModelScope.launch {
            wsClient.events.collect { event ->
                try {
                    handleWsEvent(event)
                } catch (e: Exception) {
                    android.util.Log.e("ChatVM", "Uncaught in event loop", e)
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
        // An approval answered from the notification shade: retire its chat card.
        viewModelScope.launch {
            RequestNoticeCoordinator.answeredServerRequests.collect { id ->
                approvalsDelegate.cancelServerRequest(id)
            }
        }
        // B7 (Jun 30 2026, kanban t_connection_loading): clear loading state on connection failure or status change
        viewModelScope.launch {
            wsClient.connectionStatus.collect { status ->
                if (status == ConnectionStatus.DISCONNECTED ||
                    status == ConnectionStatus.RECONNECTING ||
                    status == ConnectionStatus.NO_NETWORK ||
                    status == ConnectionStatus.AUTH_EXPIRED
                ) {
                    mainTurnBusy = false
                    // A gateway acceptance is not a durable REST acknowledgement. Recover even
                    // receipts whose RPC correlation was already removed, without resending them.
                    sendStore
                        .all()
                        .filter { it.scope == sendScope() && it.state == PendingSendState.ACCEPTED }
                        .forEach { accepted ->
                            sendStore.update(accepted.id) { it.copy(requiresExactReconciliation = true) }
                        }
                    publishPendingSends()
                    (outgoingRequestById.values + hardInterruptRequestById.values.map { it.messageId })
                        .distinct()
                        .forEach { messageId ->
                            if (sendStore.all().any { it.id == messageId && it.state == PendingSendState.SENDING }) {
                                markPendingSend(messageId, PendingSendState.UNKNOWN)
                                removeUnconfirmedBubble(messageId)
                            }
                        }
                    _uiState.update { it.copy(isLoading = false) }
                    subagentsDelegate.closeSubagentTranscript()
                    sessionControlDelegate.reset()
                    freeTierNoticesSource.reset()
                    publishFreeTierNotices()
                    // The runtime session id is only valid while the socket
                    // owns it — a dropped connection may mean the gateway
                    // closed/pruned the session (or restarted, wiping the
                    // runtime registry). Clear it so session-scoped RPCs can't
                    // fire with a stale id and 4001 "session not found";
                    // handleGatewayReady rebinds it on the re-resume.
                    resumedGeneration = -1L
                    hydratedGeneration = -1L
                    activeResumeRequestSequence = ++resumeRequestSequence
                    activeHydrationRequestSequence = ++hydrationRequestSequence
                    // Preserve metadata so late results and errors are rejected as stale.
                    sessionGeneration++
                    detachedMintsByGeneration.clear()
                    when (val current = conversation) {
                        is ActiveConversation.Bound -> {
                            clearBoundRuntimeId(sessionGeneration)
                        }

                        is ActiveConversation.Minting -> {
                            // The reply of a draft's session.create is lost with the socket:
                            // reopen the draft with its settings and return the prompt to the composer.
                            restorePendingInitialPrompt(null)
                            reopenDraftAfterFailedCreate(sessionGeneration)
                        }

                        is ActiveConversation.Draft -> {
                            conversation = current.copy(generation = sessionGeneration)
                        }

                        is ActiveConversation.Unbound -> {
                            conversation = current.copy(generation = sessionGeneration)
                        }
                    }
                    queueDrainJob?.cancel()
                    queueDrainJob = null
                    // #129: invalidate and cancel paged work together, including its busy flags.
                    hydrationJob?.cancel()
                    olderJob?.cancel()
                    syncJob?.cancel()
                    cacheJob?.cancel()
                    isSyncingMessages = false
                    syncRequested = false
                    resetTimelineState()
                    cancelResumeRetry()
                    pendingDraftModelPick = null
                    modelSwitchDelegate.resetTransientOperations()
                    _uiState.update {
                        it.copy(isSessionReady = false, isLoadingOlder = false, isResumeRetrying = false)
                    }
                    _uiState.value.currentSessionId?.let { sessionId ->
                        if (!cacheLoaded) loadCachedMessages(sessionId, sessionGeneration)
                    }
                }
            }
        }
        // A session was deleted in History. Stop replaying it after a reconnect.
        // If it is the open chat, leave it: every poll for it would fail with 4001 not_found or 404.
        viewModelScope.launch {
            DeletedSessionEvents.events.collect { ids ->
                val openDeleted = _uiState.value.currentSessionId in ids
                // Older gateways name events by runtime id, which can differ from the stored id.
                val runtimeId = runtimeSessionId.takeIf { openDeleted }
                wsClient.forgetDeletedSessions(if (runtimeId != null) ids + runtimeId else ids)
                if (openDeleted) createNewSession(setLoading = false)
            }
        }
        // Desktop parity (requestFreshSession): when the profile switch
        // coordinator fires, wipe the open conversation. The re-dialed socket
        // then delivers gateway.ready → handleGatewayReady loads the new
        // profile's session list and auto-creates a FRESH session, so the
        // previous profile's context never leaks into the new profile's chat.
        viewModelScope.launch {
            ProfileSwitchCoordinator.switched.collect { wipeForSwitch() }
        }
        // Same wipe when the CONNECTION profile changes (different server):
        // without it, gateway.ready on the re-dialed socket tries to resume
        // the OLD server's session on the NEW server and fails (split-brain
        // after connection-profile switch, reproduced live 2026-08-12).
        viewModelScope.launch {
            ProfileSwitchCoordinator.connectionSwitched.collect { wipeForSwitch() }
        }
        // Slash-command usage ranking (issue #865): mirror the local usage
        // counts into state so the autocomplete can surface most-used
        // commands first. Best-effort — the store never throws.
        viewModelScope.launch {
            slashUsageStore.counts().collect { counts ->
                _uiState.update { it.copy(slashUsageCounts = counts) }
            }
        }
        if (wsClient.connectionStatus.value == ConnectionStatus.CONNECTED) {
            handleGatewayReady()
        }
    }

    // ── Connection ───────────────────────────────────────────────────────

    private fun connectWebSocket(setLoading: Boolean = false) {
        // In loopback (token) mode the session token is the WS credential and
        // must be present before connecting. In gated (ticket) mode the ticket
        // is minted fresh by HermesWsClient.refreshWsTicketIfNeeded() from the
        // persisted session cookie, so getToken() is expected to be empty here
        // and must NOT block the connect (issue #640: chat showed "reconnect"
        // immediately after basic-auth login because this guard returned early).
        val isGated =
            runCatching { AuthManager.serverStore.getLatestState().wsAuthParam == "ticket" }
                .getOrNull() ?: false
        if (!isGated) {
            val token = AuthManager.getToken() ?: return
            if (token.isBlank()) return
        }

        // Don't disturb an already-working (or already-recovering) connection.
        // HermesWsClient is a global singleton shared by every tab; the chat tab
        // is recreated on every open, so calling connect() here must be a no-op
        // unless the singleton is in a terminal state. Re-entering connect() while
        // it is CONNECTING/RECONNECTING races the in-flight socket and can leave
        // the status stuck on RECONNECTING (see HermesWsClient.connect).
        val status = wsClient.connectionStatus.value
        if (status == ConnectionStatus.CONNECTING ||
            status == ConnectionStatus.RECONNECTING ||
            status == ConnectionStatus.AUTH_EXPIRED
        ) {
            return
        }

        if (setLoading) {
            _uiState.update { it.copy(isLoading = true) }
        }

        viewModelScope.launch(ioDispatcher) {
            wsClient.connect()
        }

        // B7 (Jun 30 2026, kanban t_connection_loading): safety timeout to clear spinner if connection hangs
        if (!isTestEnvironment()) {
            viewModelScope.launch {
                delay(10_000L)
                if (_uiState.value.isLoading) {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    // ── WS Event Handling ────────────────────────────────────────────────

    /**
     * A socket can come back on another server, because the address of the selected connection was edited, or under
     * another login. A chat of another server is dropped like after a switch. After a login on the same server the
     * open chat stays, but nothing queued before it is sent without the user.
     */
    private fun dropWorkOfPreviousOwner(owner: DataScope?) {
        val state = _uiState.value
        val previous = state.conversationScope ?: return
        if (owner == null) return
        if (previous.copy(inMemoryAuthGeneration = 0L) != owner.copy(inMemoryAuthGeneration = 0L)) {
            wipeForSwitch()
        } else if (state.composerScope?.inMemoryAuthGeneration != owner.inMemoryAuthGeneration) {
            sendStore.parkAll(sendScope())
            publishPendingSends()
        }
    }

    /** Leaves nothing of the previous agent or gateway in the chat. */
    private fun wipeForSwitch() {
        scopeGeneration++
        invalidateCommandCatalog(clearCatalog = true)
        promptHistoryRepository.resetSupportState()
        _uiState.update { it.copy(promptHistory = emptyList()) }
        refreshSessionsJob?.cancel()
        refreshSessionsJob = null
        refreshProjectsJob?.cancel()
        refreshProjectsJob = null
        pendingGoneSessionNotice = false
        detachedMintsByGeneration.clear()
        resetSessionState(sessionId = null, title = "", isLoading = true, preserveDetachedMint = false)
    }

    private fun handleGatewayReady() {
        // A (re)connect is a fresh start: clear any stale resume error and
        // cancel a pending retry — the re-resume below rebinds the session
        // on the new socket (desktop parity: gatewayBecameOpen re-resumes
        // even when the route looks already active).
        // #1605: an activity-scoped VM can survive logout/login. Never retain its revoked draft owner.
        val composerScope = AuthManager.currentDataScope()
        dropWorkOfPreviousOwner(composerScope)
        _uiState.update {
            it.copy(
                isLoading = false,
                resumeError = null,
                isResumeRetrying = false,
                composerScope = composerScope,
                conversationScope = it.conversationScope ?: composerScope,
            )
        }
        cancelResumeRetry()
        refreshFreeTierNotices()
        promptHistoryRepository.resetSupportState()
        loadPromptHistory()
        loadSessions()
        // A new socket orphans in-flight catalog requests; refetch for the draft owner.
        invalidateCommandCatalog(clearCatalog = false)
        fetchCommandCatalog()
        modelSwitchDelegate.preloadModelOptions()
        voiceLiveDelegate.onScopeChanged(composerScope)
        val currentId = _uiState.value.currentSessionId
        if (currentId != null) {
            // The gateway saved this session when it was created, so resume it. Do not create another.
            if (canResumeBoundSessionOnReconnect) {
                resumeSession(currentId, sessionGeneration)
            } else {
                // Issue #969: No server-side row yet — the gateway dropped the
                // ephemeral unpersisted session when the old socket closed.
                // Re-create the session on the new socket so runtimeSessionId is
                // refreshed and ready for prompts.
                createNewSession(setLoading = false, project = _uiState.value.stagedProject)
            }
        } else {
            val initial = initialSessionId
            if (!initial.isNullOrBlank()) {
                initialSessionId = null
                switchSession(initial)
            } else if (draftSession) {
                // A draft is already open and has no session. Create nothing and reset nothing,
                // so the typed text and the attachments are kept.
            } else if (AuthManager.isRestoreLastSession()) {
                val restoredId = AuthManager.getLastOpenedSessionId()
                if (!restoredId.isNullOrBlank()) {
                    switchSession(restoredId)
                } else {
                    createNewSession(setLoading = false)
                }
            } else {
                createNewSession(setLoading = false)
            }
        }
    }

    private fun handleWsEvent(event: WsEvent) {
        // #1779: a re-delivered clarify for a request that already closed must not
        // re-create its card (or stop the typing indicator of the running turn).
        if (event is WsEvent.ClarifyRequest && isClosedClarify(event)) return
        // Clarify ids are unique per request, so record a close from any session
        // before the firewall drops foreign-session events.
        if (event is WsEvent.ClarifyExpire) event.clarifyId?.let { settledClarifyIds.add(it) }
        if (event is WsEvent.ServerRequestCancelled && event.method == "clarify") {
            settledClarifyIds.add(event.id)
        }
        // Fail-closed firewall: drop any session-scoped event when in Draft/Minting/Unbound
        // or when it targets a different session.
        if (!ChatWsEventFirewall.shouldAccept(
                event = event,
                conversation = conversation,
                allowUnscopedLegacyEvents = !wsClient.sessionAuthority,
            )
        ) {
            return
        }
        // Filter explicitly scoped terminal/start events before buffer resets and reduction.
        // Legacy unscoped failures are ambiguous across sessions, so fail closed: gateways
        // must include session_id for failed replies to be surfaced by this client.
        val turnSessionId =
            when (event) {
                is WsEvent.MessageStart -> event.sessionId
                is WsEvent.MessageComplete -> event.sessionId
                is WsEvent.MessageDone -> event.sessionId
                else -> null
            }
        if (turnSessionId != null && !isCurrentSession(turnSessionId)) return
        if (event is WsEvent.MessageComplete &&
            event.rawPayload?.get("status") == "error" &&
            event.sessionId == null
        ) {
            return
        }

        // Guard both response types before reduction or any receipt/stream effects.
        val responseId =
            when (event) {
                is WsEvent.RpcResult -> event.id
                is WsEvent.RpcError -> event.id
                else -> null
            }
        if (responseId != null &&
            (!ownsTrackedResponseReceipt(responseId) || hasAcceptedTrackedResponseReceipt(responseId))
        ) {
            outgoingRequestById.remove(responseId)
            hardInterruptRequestById.remove(responseId)
            stopInterruptById.remove(responseId)
            forgetRequest(responseId)
            return
        }
        // RpcError is reduced before ViewModel request handling. A stale
        // session error may settle its own receipt but must not touch this UI.
        // Neither must a refused correction that goes back in the queue: it is still on its way.
        if (event is WsEvent.RpcError && shouldBypassRpcErrorReducer(event)) {
            handleRpcError(event.id, event.error)
            return
        }

        if (event is WsEvent.ConnectionRequest) {
            if (!isCurrentSession(event.snapshot.sessionId)) return
            connectionOperationDelegate.acceptRequest(event.snapshot)
        } else if (event is WsEvent.ConnectionUpdate) {
            if (!isCurrentSession(event.snapshot.sessionId)) return
            connectionOperationDelegate.acceptUpdate(event.snapshot)
        } else if (event is WsEvent.SessionControlUpdated) {
            if (!isCurrentSession(event.sessionId)) return
            sessionControlDelegate.applyUpdate(event.control)
        }

        // The interrupted partial is already sealed. Discard trailing deltas before
        // gate admission so cancelled tokens never advance the applied offset cursor.
        if (event is WsEvent.MessageToken &&
            _streamingState.value.interruptedMessage != null &&
            isCurrentSession(event.sessionId)
        ) {
            return
        }

        // Issue #382: Gate stream tokens/starts at the accepted application boundary,
        // immediately before reduction and synchronous text streaming.
        val effectiveEvent =
            if (isCurrentSession(turnSessionId ?: (event as? WsEvent.MessageToken)?.sessionId)) {
                when (val admission = streamSegmentGate.evaluate(event)) {
                    is GateAdmission.Accept -> {
                        admission.event
                    }

                    is GateAdmission.Drop -> {
                        return
                    }

                    is GateAdmission.GapDetected -> {
                        Log.w(
                            TAG,
                            "Stream gap detected in session ${admission.sessionId} turn ${admission.turnId}: " +
                                "expected offset ${admission.expectedOffset}, got ${admission.incomingOffset}. " +
                                "Quarantining turn and requesting transcript resync.",
                        )
                        val storageId =
                            ActiveSessionHolder.resolveStoredSessionId(admission.sessionId) ?: admission.sessionId
                        // Bounded recovery: only trigger if hydration is not already in flight
                        if (hydrationJob?.isActive != true) {
                            loadSessionMessages(storageId, sessionGeneration)
                        }
                        return
                    }
                }
            } else {
                event
            }

        // Flush any throttled reasoning before a state transition so the
        // finalized/orphan message carries the latest reasoning text.
        when (effectiveEvent) {
            is WsEvent.MessageStart,
            is WsEvent.MessageInterim,
            is WsEvent.MessageComplete,
            is WsEvent.MessageDone,
            is WsEvent.ToolStart,
            -> {
                streamingController.flushPendingTransition()
            }

            else -> {}
        }

        val isSwitchPending = modelSwitchDelegate.isSwitchPending()
        val isStaleTurnUsage = activeTurnModelGeneration != modelGeneration
        val allowModelUpdate = !isSwitchPending && !isStaleTurnUsage

        // Reduce inside update {} so the result is applied to the state it was
        // computed from. A concurrent off-main write (e.g. context detail on ioDispatcher)
        // makes the CAS fail and re-runs the pure reducer on the fresh state instead of
        // being overwritten by a stale snapshot. Only the winning attempt is kept.
        var oldModel: String? = null
        lateinit var result: ReducerResult
        _uiState.update { current ->
            oldModel = current.currentSessionModel
            result =
                ChatWsEventReducer.reduce(
                    current,
                    _streamingState.value,
                    effectiveEvent,
                    runtimeSessionId ?: current.currentSessionId,
                    alternateSessionId = current.currentSessionId,
                    // #1696: resolve MEDIA: directives inside the reduction so every
                    // seal path derives attachments synchronously.
                    mediaUrl = ::gatewayMediaUrl,
                    allowModelUpdate = allowModelUpdate,
                )
            result.state
        }
        _streamingState.update { result.streamingState }

        confirmModelIfChanged(oldModel, result.state.currentSessionModel)

        // Process side-effects from the reducer
        dispatchReducerEffects(result.effects)

        // Forward active-session stream events to Live Voice when a delegation is in flight.
        forwardVoiceEvent(effectiveEvent)

        // Handle complex events that need ViewModel-specific context
        when (event) {
            is WsEvent.GatewayReady -> {
                handleGatewayReady()
            }

            is WsEvent.SessionInfo -> {
                if (isCurrentSession(event.sessionId)) {
                    handleSessionInfo(event.data)
                    // A workspace change alters which skills/commands the catalog exposes.
                    val cwd = event.data?.get("cwd") as? String
                    if (cwd != null && cwd != catalogCwd) {
                        catalogCwd = cwd
                        fetchCommandCatalog()
                    }
                }
            }

            is WsEvent.MessageToken -> {
                if (isCurrentSession(event.sessionId)) {
                    mainTurnBusy = true
                    dismissPromptSuggestion()
                }
                streamingController.handleMessageToken(effectiveEvent as WsEvent.MessageToken)
            }

            is WsEvent.ThinkingDelta -> {
                if (isCurrentSession(event.sessionId)) {
                    mainTurnBusy = true
                    dismissPromptSuggestion()
                }
                streamingController.handleThinkingDelta(event)
            }

            is WsEvent.ReasoningDelta -> {
                if (isCurrentSession(event.sessionId)) {
                    mainTurnBusy = true
                    dismissPromptSuggestion()
                }
                streamingController.handleReasoningDelta(event)
            }

            is WsEvent.ReasoningStarted -> {
                if (isCurrentSession(event.sessionId)) {
                    mainTurnBusy = true
                    dismissPromptSuggestion()
                }
            }

            is WsEvent.MessageStart -> {
                if (isCurrentSession(event.sessionId)) {
                    if (replyPaused) continueReplyPause()
                    mainTurnEpoch++
                    mainTurnBusy = true
                    activeMainTurnId = event.turnId
                    dismissPromptSuggestion()
                    activeTurnModelGeneration = modelGeneration
                    // The server accepted a prompt for this session — its DB row
                    // now exists (created lazily at prompt.submit), so a reconnect
                    // resume will succeed.
                    markSessionServerPresence()
                    streamingController.beginStreamingMessage()
                }
            }

            is WsEvent.MessageComplete -> {
                if (isCurrentSession(event.sessionId)) {
                    if (event.paused) {
                        pauseReply()
                    } else if (replyPaused) {
                        endReplyPause(continued = true)
                    }
                    mainTurnBusy = false
                    lastMainCompletionAt = System.currentTimeMillis()
                    val completedTurnId =
                        (event.rawPayload?.get("turn_id") as? String)?.takeIf { it.isNotEmpty() }
                    lastCompletedMainTurnId = completedTurnId ?: activeMainTurnId
                    activeMainTurnId = null
                    event.sessionId?.let { sid ->
                        completedTurnId?.let { tid ->
                            streamSegmentGate.markTurnCompleted(sid, tid)
                        }
                    }
                    retireReceiptForPersistedTurn(parsePersistedTurn(event.rawPayload))
                    refreshSendReceipts()
                    sessionControlDelegate.refreshAfterTurn(event.sessionId ?: runtimeSessionId)
                    // Buffers cleared before reduce; ViewModel resets them after
                    streamingController.resetStreaming()
                }
            }

            is WsEvent.MessageDone -> {
                if (isCurrentSession(event.sessionId)) {
                    mainTurnBusy = false
                    lastMainCompletionAt = System.currentTimeMillis()
                    if (activeMainTurnId != null) {
                        lastCompletedMainTurnId = activeMainTurnId
                        activeMainTurnId = null
                    }
                    refreshSendReceipts()
                    streamingController.resetStreaming()
                }
            }

            is WsEvent.PromptSuggestion -> {
                if (
                    _uiState.value.promptSuggestionsEnabled &&
                    isCurrentSession(event.sessionId) &&
                    !mainTurnBusy &&
                    lastCompletedMainTurnId != null &&
                    event.turnId == lastCompletedMainTurnId &&
                    event.text.isNotBlank()
                ) {
                    _uiState.update { it.copy(promptSuggestion = event.text) }
                }
            }

            is WsEvent.MessageInterim -> {
                if (isCurrentSession(event.sessionId)) {
                    mainTurnBusy = true
                    dismissPromptSuggestion()
                    streamingController.clearStreamingBuffers()
                }
            }

            is WsEvent.ToolStart -> {
                if (isCurrentSession(event.sessionId)) {
                    mainTurnBusy = true
                    dismissPromptSuggestion()
                    // Issue #771: the reducer keeps the streaming message (and its
                    // reasoning) alive across the tool call so the finalized answer
                    // retains the thinking card. Only the token buffers are cleared
                    // here — resetStreaming() would wipe streamingMessage +
                    // reasoningText and re-introduce the mid-turn reasoning vanish.
                    streamingController.clearStreamingBuffers()
                }
            }

            is WsEvent.RpcResult -> {
                handleRpcResult(event.id, event.result)
            }

            is WsEvent.RpcError -> {
                handleRpcError(event.id, event.error)
            }

            is WsEvent.ChangeEvent -> {
                when (event.type) {
                    ChangeEvents.SESSIONS -> coalescedSilentLoadSessions()
                    ChangeEvents.PROJECTS -> coalescedSilentLoadStartableProjects()
                    else -> Unit
                }
            }

            is WsEvent.SessionUpdated -> {
                loadSessions()
            }

            is WsEvent.SessionReclaimed -> {
                handleSessionReclaimed(event)
            }

            is WsEvent.TranscriptResyncRequired -> {
                val current = runtimeSessionId ?: _uiState.value.currentSessionId
                if (current != null && (current == event.sessionId || event.sessionId.isEmpty())) {
                    val storageId = ActiveSessionHolder.resolveStoredSessionId(current) ?: current
                    loadSessionMessages(storageId, sessionGeneration)
                }
            }

            is WsEvent.ClarifyRequest -> {
                _uiState.update {
                    it.copy(
                        isAgentTyping = false,
                    )
                }
                _streamingState.update { StreamingState() }
                streamingController.resetStreaming()
            }

            is WsEvent.ServerRequest -> {
                handleServerRequest(event)
            }

            is WsEvent.ServerRequestCancelled -> {
                handleServerRequestCancelled(event)
            }

            is WsEvent.ApprovalRequest -> {
                approvalsDelegate.handleApprovalRequest(event)
            }

            is WsEvent.SudoRequest -> {
                credentialPromptsDelegate.handleSudoRequest(event)
            }

            is WsEvent.SudoExpire -> {
                credentialPromptsDelegate.handleSudoExpire(event)
            }

            is WsEvent.SecretRequest -> {
                credentialPromptsDelegate.handleSecretRequest(event)
            }

            is WsEvent.SecretExpire -> {
                credentialPromptsDelegate.handleSecretExpire(event)
            }

            is WsEvent.VaultUnlockRequest -> {
                credentialPromptsDelegate.handleVaultUnlockRequest(event)
            }

            is WsEvent.VaultUnlockExpire -> {
                credentialPromptsDelegate.handleVaultUnlockExpire(event)
            }

            is WsEvent.VaultSaveLoginRequest -> {
                credentialPromptsDelegate.handleVaultSaveLoginRequest(event)
            }

            is WsEvent.VaultSaveLoginExpire -> {
                credentialPromptsDelegate.handleVaultSaveLoginExpire(event)
            }

            is WsEvent.VaultCodeRequest -> {
                credentialPromptsDelegate.handleVaultCodeRequest(event)
            }

            is WsEvent.VaultCodeExpire -> {
                credentialPromptsDelegate.handleVaultCodeExpire(event)
            }

            is WsEvent.GatewayError -> {
                voiceLiveDelegate.onWsEvent(event)
            }

            is WsEvent.BackgroundComplete -> {
                // Reducer already set backgroundCompleteMessage; the UI observes
                // it via a LaunchedEffect and triggers the snackbar.
            }

            is WsEvent.ReactionEvent -> {
                // Cancel any previous auto-clear to avoid race (agy finding #1)
                reactionClearJob?.cancel()
                _uiState.update {
                    it.copy(
                        reactionKind = event.kind,
                        reactionTriggerId = it.reactionTriggerId + 1L,
                    )
                }
                // Auto-clear after the animation duration
                reactionClearJob =
                    viewModelScope.launch {
                        delay(2_000L)
                        _uiState.update { it.copy(reactionKind = null) }
                    }
            }

            else -> { /* reducer handles these */ }
        }
    }

    private fun forwardVoiceEvent(effectiveEvent: WsEvent) {
        val voiceEventSessionId =
            when (effectiveEvent) {
                is WsEvent.MessageToken -> effectiveEvent.sessionId
                is WsEvent.MessageComplete -> effectiveEvent.sessionId
                is WsEvent.MessageDone -> effectiveEvent.sessionId
                is WsEvent.ToolStart -> effectiveEvent.sessionId
                is WsEvent.ToolComplete -> effectiveEvent.sessionId
                is WsEvent.ToolProgress -> effectiveEvent.sessionId
                else -> return
            }
        if (isCurrentSession(voiceEventSessionId)) voiceLiveDelegate.onWsEvent(effectiveEvent)
    }

    private fun isClosedClarify(event: WsEvent.ClarifyRequest): Boolean {
        val ids = listOfNotNull(event.serverRequestId, event.clarifyId)
        if (ids.any(::isClosedClarifyId)) return true
        // A replay whose locked answers cover every question has nothing left to ask.
        return event.questions.isNotEmpty() && event.lockedAnswers.keys.containsAll(event.questions.map { it.qid })
    }

    /** True when the request is answered, closed, or its answers are in flight (#1815). */
    private fun isClosedClarifyId(id: String): Boolean = id in settledClarifyIds || clarifyDelegate.isSubmitting(id)

    /** Route the generic transport event into the existing prompt delegates. */
    private fun handleServerRequest(request: WsEvent.ServerRequest) {
        val params = request.params
        val sessionId = params["session_id"] as? String
        when (request.method) {
            "clarify" -> {
                @Suppress("UNCHECKED_CAST")
                val rawQuestions = params["questions"] as? List<*>

                @Suppress("UNCHECKED_CAST")
                val lockedAnswers =
                    (params["answers"] as? Map<*, *>)
                        ?.entries
                        ?.mapNotNull { (key, value) ->
                            if (key is String && value is String) key to value else null
                        }?.toMap()
                        .orEmpty()
                val questions =
                    rawQuestions.orEmpty().mapIndexedNotNull { index, item ->
                        val map = item as? Map<*, *> ?: return@mapIndexedNotNull null
                        val question = map["question"] as? String ?: return@mapIndexedNotNull null

                        @Suppress("UNCHECKED_CAST")
                        val choices = (map["choices"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                        WsEvent.ClarifyQuestion(
                            qid = map["qid"] as? String ?: "q$index",
                            question = question,
                            choices = choices,
                            multiSelect = map["multi_select"] as? Boolean ?: false,
                        )
                    }
                // Replay `answers` keys include skipped (null) questions: every key is answered.
                val answeredQids = (params["answers"] as? Map<*, *>)?.keys?.filterIsInstance<String>().orEmpty()
                if (questions.isNotEmpty() && answeredQids.containsAll(questions.map { it.qid })) {
                    settledClarifyIds.add(request.id)
                    return
                }
                val first = questions.firstOrNull()
                handleWsEvent(
                    WsEvent.ClarifyRequest(
                        text = first?.question ?: params["question"] as? String,
                        options = first?.choices ?: (params["choices"] as? List<*>)?.filterIsInstance<String>(),
                        clarifyId =
                            params["clarify_id"] as? String
                                ?: params["request_id"] as? String
                                ?: params["prompt_id"] as? String,
                        sessionId = sessionId,
                        questionId = first?.qid,
                        multiSelect = first?.multiSelect ?: (params["multi_select"] as? Boolean ?: false),
                        questions = questions,
                        serverRequestId = request.id,
                        lockedAnswers = lockedAnswers,
                    ),
                )
            }

            "approval" -> {
                // A folder/site request that names no folder or site is refused: no card, no ack.
                val kindFields = parseApprovalKindFields(params)
                if (kindFields == null) {
                    wsClient.respondToServerRequestError(
                        request.id,
                        MALFORMED_APPROVAL_CODE,
                        MALFORMED_APPROVAL_MESSAGE,
                    )
                    return
                }

                @Suppress("UNCHECKED_CAST")
                val choices = (params["choices"] as? List<*>)?.filterIsInstance<String>()
                handleWsEvent(
                    WsEvent.ApprovalRequest(
                        command = params["command"] as? String,
                        description = params["description"] as? String,
                        patternKeys = (params["pattern_keys"] as? List<*>)?.filterIsInstance<String>(),
                        sessionId = sessionId,
                        requestId = params["request_id"] as? String,
                        serverRequestId = request.id,
                        choices = choices,
                        allowPermanent = params["allow_permanent"] as? Boolean,
                        smartDenied = params["smart_denied"] as? Boolean,
                        kind = kindFields.kind,
                        path = kindFields.path,
                        access = kindFields.access,
                        host = kindFields.host,
                        label = kindFields.label,
                        risk = kindFields.risk,
                        jobs = kindFields.jobs,
                    ),
                )
            }

            "sudo" -> {
                handleWsEvent(
                    WsEvent.SudoRequest(
                        requestId = params["request_id"] as? String,
                        sessionId = sessionId,
                        serverRequestId = request.id,
                    ),
                )
            }

            "secret" -> {
                handleWsEvent(
                    WsEvent.SecretRequest(
                        requestId = params["request_id"] as? String,
                        sessionId = sessionId,
                        envVar = params["env_var"] as? String,
                        prompt = params["prompt"] as? String,
                        serverRequestId = request.id,
                    ),
                )
            }

            "vault.code" -> {
                handleWsEvent(
                    WsEvent.VaultCodeRequest(
                        requestId = params["request_id"] as? String,
                        sessionId = sessionId,
                        site = params["site"] as? String,
                        hint = params["hint"] as? String,
                        serverRequestId = request.id,
                    ),
                )
            }

            "vault.save_login" -> {
                handleWsEvent(
                    WsEvent.VaultSaveLoginRequest(
                        requestId = params["request_id"] as? String,
                        sessionId = sessionId,
                        origin = params["origin"] as? String,
                        site = params["site"] as? String,
                        serverRequestId = request.id,
                    ),
                )
            }

            "vault.unlock_prompt" -> {
                handleWsEvent(
                    WsEvent.VaultUnlockRequest(
                        requestId = params["request_id"] as? String,
                        sessionId = sessionId,
                        backend = params["backend"] as? String,
                        displayName = params["display_name"] as? String,
                        serverRequestId = request.id,
                    ),
                )
            }

            "preview.read", "preview.act", "preview.tab", "terminal.read", "window.read", "tour" -> {
                if (wsClient.declinesNotShown) {
                    wsClient.respondToServerRequestError(
                        request.id,
                        4404,
                        "This chat is not shown in any Hermes Desktop window, so its preview, terminal and tour are out of reach. Ask the user to open this chat in the Desktop app, then retry.",
                    )
                }
            }

            else -> {
                wsClient.respondToServerRequestError(
                    request.id,
                    -32601,
                    "no handler for server request: ${request.method}",
                )
            }
        }
    }

    private fun handleServerRequestCancelled(event: WsEvent.ServerRequestCancelled) {
        when (event.method) {
            "clarify" -> {
                // Any reason (resolved, timeout, interrupted) closes the request for good.
                settledClarifyIds.add(event.id)
                if (_uiState.value.clarifyRequest
                        ?.requestIds
                        ?.contains(event.id) == true
                ) {
                    _uiState.update { it.copy(clarifyRequest = null) }
                    streamingController.resetStreaming()
                }
            }

            "approval" -> {
                approvalsDelegate.cancelServerRequest(event.id)
            }

            "sudo" -> {
                credentialPromptsDelegate.handleSudoExpire(
                    WsEvent.SudoExpire(null, event.sessionId, serverRequestId = event.id),
                )
            }

            "secret" -> {
                credentialPromptsDelegate.handleSecretExpire(
                    WsEvent.SecretExpire(null, event.sessionId, serverRequestId = event.id),
                )
            }

            "vault.code" -> {
                credentialPromptsDelegate.handleVaultCodeExpire(
                    WsEvent.VaultCodeExpire(null, event.sessionId, serverRequestId = event.id),
                )
            }

            "vault.save_login" -> {
                credentialPromptsDelegate.handleVaultSaveLoginExpire(
                    WsEvent.VaultSaveLoginExpire(null, event.sessionId, serverRequestId = event.id),
                )
            }

            "vault.unlock_prompt" -> {
                credentialPromptsDelegate.handleVaultUnlockExpire(
                    WsEvent.VaultUnlockExpire(null, event.sessionId, serverRequestId = event.id),
                )
            }
        }
    }

    // ── Message streaming ────────────────────────────────────────────────

    fun dismissReplyFailure(id: String) {
        _uiState.update { state ->
            if (state.replyFailure?.id == id) state.copy(replyFailure = null) else state
        }
    }

    /** Checks if an incoming WS event belongs to the currently bound session. */
    private fun isCurrentSession(eventSessionId: String?): Boolean {
        val bound = conversation as? ActiveConversation.Bound ?: return false
        if (eventSessionId == null) return !wsClient.sessionAuthority
        return bound.matchesSessionId(eventSessionId)
    }

    private fun dispatchReducerEffects(effects: List<ReducerEffect>) {
        for (effect in effects) {
            when (effect) {
                is ReducerEffect.PersistMessage -> {
                    viewModelScope.launch(ioDispatcher) {
                        repo.persistMessage(effect.message, effect.sessionId)
                    }
                }

                is ReducerEffect.CreateNewSession -> {
                    createNewSession()
                }

                is ReducerEffect.LoadSessions -> {
                    loadSessions()
                }

                is ReducerEffect.RefreshSessions -> {
                    loadSessions()
                }

                is ReducerEffect.RefreshContextUsage -> {
                    // Streaming finished — refresh the context meter now rather
                    // than waiting up to 5s for the next session-sync poll.
                    viewModelScope.launch { fetchContextUsage() }
                }

                is ReducerEffect.SyncCurrentSession -> {
                    val sid = _uiState.value.currentSessionId
                    if (sid != null) {
                        if (sessionHasServerPresence) {
                            syncCurrentSession()
                        } else {
                            loadSessionMessages(sid, sessionGeneration)
                        }
                    }
                }

                is ReducerEffect.DeleteLocalMessage -> {
                    viewModelScope.launch(ioDispatcher) { repo.deleteMessage(effect.messageId) }
                }

                is ReducerEffect.AutoSpeakReply -> {
                    val gate = AssistantPanelPresence.speech.value
                    if (_uiState.value.autoSpeakReplies && !voiceLiveState.value.isActive && !gate.suppressed) {
                        _autoSpeakEvents.tryEmit(
                            AutoSpeakEvent(
                                sessionId = _uiState.value.currentSessionId,
                                messageId = effect.messageId,
                                content = effect.content,
                                speechGeneration = gate.generation,
                            ),
                        )
                    }
                }

                is ReducerEffect.FollowContinuedSession -> {
                    if (effect.sessionId != _uiState.value.currentSessionId) {
                        switchSession(effect.sessionId)
                    }
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun handleSessionInfo(info: Map<String, Any?>?) {
        // session.resume/session.info carries the open operation so a mobile client
        // that missed connection.request can reconstruct the backend-authoritative card.
        val pendingConnection = info?.get("pending_connection") as? Map<String, Any?>
        if (pendingConnection != null) {
            ConnectionOperationParser
                .parse(
                    pendingConnection,
                    runtimeSessionId ?: _uiState.value.currentSessionId,
                )?.let(connectionOperationDelegate::acceptRequest)
        }
        // Session info pushed by backend when config changes
        // (model switch, reasoning level, etc.)
        if (info != null) {
            (info["running"] as? Boolean)?.let { running ->
                mainTurnBusy = running
                if (!isAwaitingUserInput(info)) reconcileServerRunState(running)
            }
            if (info.containsKey("cwd")) {
                val projectId = (info["project"] as? Map<*, *>)?.get("id") as? String
                _uiState.update { it.copy(sessionProjectId = projectId) }
            }
            val model = info["model"] as? String
            val provider = info["provider"] as? String
            val reasoningEffort = info["reasoning_effort"] as? String
            val reasoningEffortWire = info["reasoning_effort_wire"] as? String
            val terminalBackend = info["terminal_backend"] as? String
            val serviceTier = (info["service_tier"] as? String)?.trim()?.lowercase()
            val fastFlag =
                (info["fast"] as? Boolean)
                    ?: (if (serviceTier != null) serviceTier == "priority" else null)
            val newModelLabel =
                if (model != null && provider != null) {
                    "$provider/$model"
                } else {
                    model
                }
            // Issue #817 & #1103: on a REAL model swap the meter's denominator
            // still belongs to the old model until the next fetch.
            // Check against both lastConfirmedSessionModel and optimisticPreviousModel
            // so optimistic model updates in sendSlashModel don't defeat swap detection.
            val optimisticPrevious = modelSwitchDelegate.consumeOptimisticPreviousModel()
            val previousModel =
                lastConfirmedSessionModel
                    ?: optimisticPrevious
                    ?: _uiState.value.currentSessionModel
            val modelSwapped =
                previousModel != null &&
                    newModelLabel != null &&
                    !newModelLabel.equals(previousModel, ignoreCase = true)
            val initialHydration = previousModel == null && newModelLabel != null
            val meterEmpty = _uiState.value.fullContextTokens == null
            lastConfirmedSessionModel = newModelLabel ?: lastConfirmedSessionModel
            if (newModelLabel != null) {
                modelSwitchDelegate.onModelConfirmed(newModelLabel)
            }
            _uiState.update { state ->
                val newEffort =
                    if (reasoningEffort != null) {
                        if (reasoningEffort.isEmpty()) null else reasoningEffort
                    } else {
                        state.reasoningLevel
                    }
                val newWire =
                    if (reasoningEffortWire != null) {
                        if (reasoningEffortWire.isEmpty()) null else reasoningEffortWire
                    } else if (newEffort != state.reasoningLevel || modelSwapped) {
                        null
                    } else {
                        state.reasoningWireLevel
                    }
                state.copy(
                    currentSessionModel = newModelLabel ?: state.currentSessionModel,
                    reasoningLevel = newEffort,
                    reasoningWireLevel = newWire,
                    fastMode = fastFlag ?: state.fastMode,
                    isFastModeChanging = if (fastFlag != null) false else state.isFastModeChanging,
                    terminalBackend = terminalBackend ?: state.terminalBackend,
                    fullContextTokens = if (modelSwapped) null else state.fullContextTokens,
                )
            }
            modelSwitchDelegate.syncCurrentModelCapabilities()
            if (modelSwapped) {
                modelGeneration++
                contextUsageJob?.cancel()
                contextUsageJob = null
                // Issue #817 & #1103: after a swap the REST model/info window is
                // PROFILE-scoped and may describe the old model (e.g. a
                // session-scoped swap) — the meter must not fall back to
                // it. Wait for the RPC's live context_max instead; the
                // chip stays hidden until the real window lands.
                viewModelScope.launch { fetchContextUsage(skipRestFallback = true) }
            } else if ((initialHydration || meterEmpty) &&
                newModelLabel != null &&
                contextUsageJob?.isActive != true
            ) {
                viewModelScope.launch { fetchContextUsage() }
            }
            // Session.info can carry `pending_approval` (reconnect
            // reconciliation) — surface it unless already on screen.
            val pendingApproval = info["pending_approval"] as? Map<*, *>
            if (pendingApproval != null) {
                approvalsDelegate.maybeSurfacePendingApproval(
                    pendingApproval,
                    runtimeSessionId ?: _uiState.value.currentSessionId,
                )
            }
            // Session.info can carry "pending_clarify" the same way — restore
            // the clarify bubble so a question asked while detached stays
            // answerable after leaving and re-entering the chat.
            val pendingClarify = info["pending_clarify"] as? Map<*, *>
            if (pendingClarify != null) {
                surfacePendingClarify(
                    pendingClarify,
                    runtimeSessionId ?: _uiState.value.currentSessionId,
                )
            }
        }
    }

    /**
     * Restore a pending clarify from the "pending_clarify" replay payload that
     * "session.resume" / "session.info" carry while a clarify blocks the turn
     * server-side (gateway _live_session_payload). Without this, leaving and
     * re-entering a chat shows the "waiting for input" status with no way to
     * answer: the live "clarify.request" event only reached whatever client
     * was attached when the agent asked.
     *
     * The payload has the same shape as a live "clarify.request" event (batch
     * "questions" or legacy "question"/"choices", plus the "request_id" the
     * answer must reference), so reuse [EventParser] and feed the typed event
     * through [handleWsEvent] — the exact path a live question takes. Batch
     * replays may also carry locked per-question "answers".
     */
    private fun surfacePendingClarify(
        payload: Map<*, *>,
        sessionId: String?,
    ) {
        val clarifyId = (payload["clarify_id"] ?: payload["request_id"] ?: payload["prompt_id"]) as? String
        if (clarifyId != null && isClosedClarifyId(clarifyId)) return
        if (clarifyId != null && _uiState.value.clarifyRequest?.clarifyId == clarifyId) {
            // Already on screen — avoid clobbering in-progress answer state.
            return
        }
        val clarifyPayload: Map<String, Any?> = payload.entries.associate { (k, v) -> k.toString() to v }
        val event =
            EventParser.parseParams(
                mapOf(
                    "type" to "clarify.request",
                    "session_id" to sessionId,
                    "payload" to clarifyPayload,
                ),
            ) as? WsEvent.ClarifyRequest ?: return
        if (event.questions.isEmpty() && event.text.isNullOrBlank() && event.options.isNullOrEmpty()) {
            return
        }
        // "answers" is replay-only (locked batch answers); mirror it into the
        // event so restored questions render their answered state.
        val lockedAnswers =
            (clarifyPayload["answers"] as? Map<*, *>)
                ?.mapNotNull { (qid, answer) ->
                    val id = qid as? String ?: return@mapNotNull null
                    val text = answer as? String ?: return@mapNotNull null
                    id to text
                }?.toMap()
                ?: emptyMap()
        handleWsEvent(event.copy(lockedAnswers = lockedAnswers))
    }

    private fun restoreResumeClarifyRequest(
        result: Map<String, Any?>,
        runtimeId: String,
    ) {
        // RpcChannel replays open requests before the resume result binds the runtime ID.
        // A distinct stored ID makes the reducer reject that early replay. Retry only the
        // validated resume snapshot, without replacing a prompt already accepted live.
        if (_uiState.value.clarifyRequest != null) return
        val openRequests = result["open_requests"] as? List<*> ?: return
        for (item in openRequests) {
            val replay = item as? Map<*, *> ?: continue
            if (replay["method"] != "clarify") continue
            val id = (replay["id"] as? String)?.takeIf { it.isNotBlank() } ?: continue

            @Suppress("UNCHECKED_CAST")
            val params = replay["params"] as? Map<String, Any?> ?: continue
            if (params["session_id"] != runtimeId) continue
            handleServerRequest(WsEvent.ServerRequest(id, "clarify", params, replayed = true))
            if (_uiState.value.clarifyRequest != null) return
        }
    }

    /**
     * Canonical owners list still-pending one-question prompts in the resume `prompts`
     * snapshot (`{kind:"clarify", prompt_id, execution_generation, question, choices}`).
     * Surface a clarify one when no card is on screen (#1779).
     */
    private fun restoreResumeClarifyPrompt(
        result: Map<String, Any?>,
        runtimeId: String,
    ) {
        val prompts = result["prompts"] as? List<*> ?: return
        for (item in prompts) {
            val prompt = item as? Map<*, *> ?: continue
            when (prompt["kind"]) {
                "clarify" -> {
                    if (_uiState.value.clarifyRequest == null) {
                        surfacePendingClarify(prompt, runtimeId)
                    }
                }

                "approval" -> {
                    approvalsDelegate.maybeSurfacePendingApproval(prompt, runtimeId)
                }
            }
        }
    }

    // ── RPC response handling ────────────────────────────────────────────

    /**
     * #2251: the session authority answers `prompt.submit` with an `AdmissionReceipt.status` of
     * `queued`, `started`, `unknown`, or `terminal` plus an `outcome`. A replayed submission (frame
     * re-sent after a lost ack, or a manual retry of the same submission id) answers `started` or
     * `terminal` from the existing admission, so both prove the input was admitted unless the
     * terminal outcome cancelled or rejected it. `unknown` stays uncertain.
     */
    private fun isAcceptedOutgoingStatus(
        method: String,
        status: String?,
        outcome: String? = null,
    ): Boolean =
        when (method) {
            WsMethods.SESSION_REDIRECT -> {
                status == "redirected" || status == "queued"
            }

            WsMethods.SESSION_STEER -> {
                status == "queued" || status == "steered"
            }

            WsMethods.PROMPT_SUBMIT -> {
                status in setOf("streaming", "queued", "redirected", "steered", "started") ||
                    (status == "terminal" && outcome !in setOf("cancelled", "rejected"))
            }

            else -> {
                false
            }
        }

    private fun isRejectedOutgoingStatus(
        method: String,
        status: String?,
        outcome: String? = null,
    ): Boolean =
        method == WsMethods.PROMPT_SUBMIT &&
            (
                status == "cancelled" ||
                    (status == "terminal" && outcome in setOf("cancelled", "rejected"))
            )

    /** A stale UI generation does not invalidate an exact ACK for its original receipt. */
    private fun ownsOutgoingReceipt(
        request: SessionRequest,
        messageId: String,
    ): Boolean =
        sendStore.all().any {
            it.id == messageId && it.scope == request.receiptScope &&
                it.sessionId == request.sessionId && it.attempts == request.receiptAttempt
        }

    private fun ownsTrackedResponseReceipt(id: String): Boolean {
        val messageId = outgoingRequestById[id] ?: hardInterruptRequestById[id]?.messageId ?: return true
        val request = sessionRequestById[id] ?: return false
        return ownsOutgoingReceipt(request, messageId)
    }

    private fun hasAcceptedTrackedResponseReceipt(id: String): Boolean {
        val messageId = outgoingRequestById[id] ?: hardInterruptRequestById[id]?.messageId ?: return false
        return sendStore.all().any { it.id == messageId && it.state == PendingSendState.ACCEPTED }
    }

    private fun settleStaleOutgoingResult(
        requestId: String,
        method: String,
        result: Any?,
        request: SessionRequest,
    ) {
        val messageId = outgoingRequestById.remove(requestId) ?: return
        val receipt = sendStore.all().firstOrNull { it.id == messageId } ?: return
        if (receipt.scope != request.receiptScope || receipt.sessionId != request.sessionId ||
            receipt.attempts != request.receiptAttempt
        ) {
            return
        }
        val resultMap = rpcResultMap(result)
        val status = resultMap?.get("status") as? String
        val outcome = resultMap?.get("outcome") as? String
        if (!isAcceptedOutgoingStatus(method, status, outcome)) {
            if (receipt.state == PendingSendState.SENDING) {
                markPendingSend(
                    messageId,
                    if (isRejectedOutgoingStatus(method, status, outcome)) {
                        PendingSendState.REJECTED
                    } else {
                        PendingSendState.UNKNOWN
                    },
                    correctionId = correctionIdOf(method, resultMap, messageId),
                )
            }
            return
        }
        sendStore.update(messageId) {
            it.copy(
                state = PendingSendState.ACCEPTED,
                userRowId = positiveRowId(resultMap?.get("user_row_id")) ?: it.userRowId,
                requiresExactReconciliation = true,
                correctionId = correctionIdOf(method, resultMap, messageId),
            )
        }
        publishPendingSends()
        if (receipt.sessionId == _uiState.value.currentSessionId) {
            if (method != WsMethods.PROMPT_SUBMIT && !mainTurnBusy) refreshSendReceipts()
            drainPendingQueue()
        }
    }

    /** Null for a prompt, and on a legacy gateway, which runs by itself what the turn did not read. */
    private fun correctionIdOf(
        method: String,
        ack: Map<*, *>?,
        messageId: String,
    ): String? =
        (ack?.get("submission_id") as? String ?: messageId)
            .takeIf { method != WsMethods.PROMPT_SUBMIT && ack?.get("execution_generation") != null }

    /** A session authority adds `delivered: false` when no agent saw it. Its plain `rejected` may follow delivery. */
    private fun isProvenUnread(ack: Map<*, *>?): Boolean =
        ack?.get("status") == "rejected" && (ack["delivered"] == false || ack["execution_generation"] == null)

    /** No turn is running or paused, so a correction still not in the history may never have been read. */
    private fun showUnreadCorrections() {
        if (mainTurnBusy || replyPaused) return
        val sessionId = _uiState.value.currentSessionId
        sendStore
            .all()
            .filter {
                it.scope == sendScope() && it.sessionId == sessionId &&
                    it.state == PendingSendState.ACCEPTED && it.correctionId != null
            }.forEach { markPendingSend(it.id, PendingSendState.UNKNOWN) }
    }

    /** Whether the turn this accepted send belongs to may have ended already, so the history can tell. */
    private fun isTurnOver(
        messageId: String,
        method: String,
        status: String?,
    ): Boolean {
        if (status == "terminal") return true
        // Two sends in one millisecond date the later one past the completion it belongs to.
        if (method != WsMethods.PROMPT_SUBMIT && !mainTurnBusy) return true
        return sendStore.all().any { it.id == messageId && lastMainCompletionAt >= it.createdAt }
    }

    private fun settleOutgoingResult(
        requestId: String,
        method: String,
        result: Any?,
    ) {
        val messageId = outgoingRequestById.remove(requestId) ?: return
        val resultMap = rpcResultMap(result)
        val status = resultMap?.get("status") as? String
        val outcome = resultMap?.get("outcome") as? String
        val accepted = isAcceptedOutgoingStatus(method, status, outcome)
        when {
            accepted -> {
                // #1427: a gateway-queued prompt belongs to a future turn, not the
                // completion currently on screen. Keep it live until that turn is verified.
                // #2251: a terminal authority receipt belongs to the turn that already ran.
                val receipt = sendStore.all().firstOrNull { it.id == messageId }
                acceptedTurnEpochById[messageId] =
                    if (status == "terminal") {
                        mainTurnEpoch
                    } else if (status == "queued" ||
                        (!mainTurnBusy && (receipt == null || lastMainCompletionAt < receipt.createdAt))
                    ) {
                        mainTurnEpoch + 1
                    } else {
                        mainTurnEpoch
                    }
                // #1285: the submit ack names the row written for THIS input. Absent = unproven.
                positiveRowId(resultMap?.get("user_row_id"))?.let { rowId ->
                    sendStore.update(messageId) { it.copy(userRowId = rowId) }
                    _uiState.update { state ->
                        state.copy(
                            messages =
                                state.messages.map {
                                    if (it.id == messageId &&
                                        it.serverRowId == null
                                    ) {
                                        it.copy(serverRowId = rowId)
                                    } else {
                                        it
                                    }
                                },
                        )
                    }
                }
                markPendingSend(
                    messageId,
                    PendingSendState.ACCEPTED,
                    correctionId = correctionIdOf(method, resultMap, messageId),
                )
                if (method == WsMethods.PROMPT_SUBMIT) setQueueHeld(false)
                if (isTurnOver(messageId, method, status)) refreshSendReceipts()
            }

            method != WsMethods.PROMPT_SUBMIT && isProvenUnread(resultMap) -> {
                removeUnconfirmedBubble(messageId)
                sendStore.update(messageId) { it.copy(mode = BusySendMode.QUEUE, state = PendingSendState.QUEUED) }
                publishPendingSends()
                drainPendingQueue()
            }

            (status == "rejected" && method == WsMethods.PROMPT_SUBMIT) ||
                isRejectedOutgoingStatus(method, status, outcome) -> {
                markPendingSend(messageId, PendingSendState.REJECTED)
                removeUnconfirmedBubble(messageId)
            }

            else -> {
                // A plain `rejected` may still name the row the text became.
                markPendingSend(
                    messageId,
                    PendingSendState.UNKNOWN,
                    correctionId = correctionIdOf(method, resultMap, messageId),
                )
                removeUnconfirmedBubble(messageId)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun handleRpcResult(
        id: String,
        result: Any?,
    ) {
        if (!ownsTrackedResponseReceipt(id)) {
            outgoingRequestById.remove(id)
            hardInterruptRequestById.remove(id)
            forgetRequest(id)
            return
        }
        val method = idToMethod.remove(id) ?: return
        val request = sessionRequestById.remove(id)
        branchWholeRequests.remove(id)
        if (request != null && isStaleSessionRequest(request)) {
            if (method == WsMethods.SESSION_CREATE) {
                val detached = detachedMintsByGeneration.remove(request.generation)
                if (detached != null && detached.scope == sendScope()) {
                    val resultMap = result as? Map<String, Any?>
                    val runtimeId = (resultMap?.get("session_id") as? String)?.takeIf { it.isNotBlank() }
                    if (runtimeId != null) {
                        val storageId = resultMap["stored_session_id"] as? String ?: runtimeId
                        dispatchDetachedMintPrompt(detached, storageId, runtimeId, request.generation)
                    }
                }
            }
            settleStaleOutgoingResult(id, method, result, request)
            hardInterruptRequestById.remove(id)?.let { tracked ->
                val receipt = sendStore.all().firstOrNull { it.id == tracked.messageId }
                if (receipt?.state == PendingSendState.SENDING) {
                    markPendingSend(tracked.messageId, PendingSendState.UNKNOWN)
                }
            }
            return
        }
        if (method == WsMethods.PROMPT_SUBMIT ||
            method == WsMethods.SESSION_REDIRECT ||
            method == WsMethods.SESSION_STEER
        ) {
            settleOutgoingResult(id, method, result)
        }
        when (method) {
            WsMethods.SESSION_CREATE -> {
                val resultMap = result as? Map<String, Any?>
                val runtimeId = (resultMap?.get("session_id") as? String)?.takeIf { it.isNotBlank() }
                if (runtimeId == null) {
                    _uiState.update {
                        it.copy(isLoading = false, resumeError = "Invalid session creation response")
                    }
                    return
                }
                val storageId = resultMap["stored_session_id"] as? String ?: runtimeId
                // A reply with `authority_epoch` comes from the session authority, which already saved the session.
                // Legacy gateways persist the row lazily on the first prompt.
                val persistence =
                    if (resultMap.containsKey("authority_epoch")) {
                        SessionPersistence.AUTHORITY_PERSISTED
                    } else {
                        SessionPersistence.EPHEMERAL
                    }
                bindRuntime(storageId, runtimeId, persistence)
                applyQueueHeld(resultMap, Long.MAX_VALUE)
                connectionOperationDelegate.bindSession(runtimeId)
                fetchCommandCatalog()
                sessionGoneRecoveryInFlight = false
                cancelAccountUsageRefresh()
                _uiState.update {
                    it.copy(
                        currentSessionId = storageId,
                        isSessionReady = true,
                        isLoading = false,
                        messages = if (pendingInitialPrompt != null) it.messages else emptyList(),
                        chatTitle = "",
                        usedContextTokens = null,
                        fullContextTokens = null,
                        contextBreakdown = null,
                        isContextDetailLoading = false,
                        contextDetailError = null,
                        compressionCount = null,
                        sessionUsage = null,
                        accountUsage = null,
                        accountUsageFetchedAtMs = null,
                        isAccountUsageLoading = false,
                        isCompressing = false,
                        compressionStatus = null,
                    )
                }
                publishPendingSends()
                // A gone-session recovery just landed — announce it now that
                // the message list has been reset by the create.
                if (pendingGoneSessionNotice) {
                    pendingGoneSessionNotice = false
                    addSystemMessage("Previous session is no longer available on the server — starting a new chat")
                }
                // Mirror the active session id app-wide so session-scoped
                // drawer screens (e.g. Processes, issue #532) can issue
                // session-scoped RPCs. See ActiveSessionHolder.
                ActiveSessionHolder.set(runtimeId, storageId)
                _streamingState.update { StreamingState() }
                stagedShare?.let { share ->
                    stagedShare = null
                    applySharedContent(share)
                }
                loadSessions()
                fetchContextUsage()

                val recovery = pendingNewConversationSend
                pendingNewConversationSend = null
                if (recovery != null && recovery.scope == sendScope()) {
                    queueRecoveredSend(recovery, storageId, runtimeId)
                }

                // Issue #969: Drain prompt queued while session creation was in-flight.
                val pending = pendingInitialPrompt
                pendingInitialPrompt = null
                if (pending != null) {
                    enqueuePendingSendReservation(
                        PendingSendReservation(
                            pending =
                                PendingSend(
                                    id = pending.userMessage.id,
                                    scope = sendScope(),
                                    sessionId = storageId,
                                    text = pending.text,
                                    attachments = pending.attachments,
                                    mode = BusySendMode.CORRECT,
                                    state = PendingSendState.SENDING,
                                    createdAt = pending.createdAt,
                                ),
                            userMessage = pending.userMessage,
                            wasStreaming = pending.wasStreaming,
                            storageSessionId = storageId,
                            agentSessionId = runtimeId,
                            scope = sendScope(),
                            generation = sessionGeneration,
                            mainTurnEpoch = pending.mainTurnEpoch,
                        ),
                    )
                }

                // Run the draft actions (for example a slash command) that waited for this session.
                val deferred = afterDraftMintActions.toList()
                afterDraftMintActions.clear()
                deferred.forEach { it() }
            }

            WsMethods.SESSION_BRANCH,
            WsMethods.SESSION_BRANCH_WHOLE,
            -> {
                val resultMap = result as? Map<String, Any?> ?: return
                // The result carries BOTH ids: `session_id` is the runtime
                // registry id, `stored_session_id` is the DB key. currentSessionId
                // must stay the storage key — storing the runtime id here made
                // every later resume 4007 "session not found" (the DB lookup
                // misses) and the REST transcript 404.
                val runtimeId = (resultMap["session_id"] as? String)?.takeIf { it.isNotBlank() } ?: return
                val storageId = resultMap["stored_session_id"] as? String ?: runtimeId
                val generation =
                    resetSessionState(
                        sessionId = storageId,
                        title = (resultMap["title"] as? String)?.takeIf { it.isNotBlank() }.orEmpty(),
                        isLoading = false,
                    )
                bindRuntime(storageId, runtimeId, SessionPersistence.EPHEMERAL)
                connectionOperationDelegate.bindSession(runtimeId)
                fetchCommandCatalog()
                resumedGeneration = generation
                ActiveSessionHolder.set(runtimeId, storageId)
                sessionGoneRecoveryInFlight = false
                addSystemMessage("Session branched", persist = true)
                if (resultMap["branched_session_id"] is String) {
                    // #541: the authority creates a stored child, not a subscription for this socket.
                    // Resume it to bind its events and publish readiness only after hydration + ack.
                    resumeSession(storageId, generation)
                } else {
                    loadSessionMessages(storageId, generation)
                }
                loadSessions()
                fetchContextUsage()
            }

            WsMethods.SESSION_LIST -> {
                val resultMap = result as? Map<String, Any?> ?: return
                val sessionsList = resultMap["sessions"] as? List<Map<String, Any?>> ?: return
                val sessions =
                    sessionsList.map { s ->
                        SessionUi(
                            id = s["id"] as? String ?: "",
                            // Blank titles fall through to the agent-name fallback in the top bar (#1747).
                            title = (s["title"] as? String).orEmpty(),
                            messageCount = (s["message_count"] as? Double)?.toInt() ?: 0,
                        )
                    }
                _uiState.update { state ->
                    val newTitle = sessions.find { s -> s.id == state.currentSessionId }?.title
                    val currentRow = sessionsList.firstOrNull { (it["id"] as? String) == state.currentSessionId }
                    val updatedExplicitProject =
                        if (currentRow != null && currentRow.containsKey("project_id")) {
                            currentRow["project_id"] as? String
                        } else {
                            state.explicitProjectId
                        }
                    state.copy(
                        sessions = sessions,
                        chatTitle = newTitle ?: state.chatTitle,
                        explicitProjectId = updatedExplicitProject,
                    )
                }
            }

            WsMethods.SESSION_RESUME -> {
                val resultMap = result as? Map<String, Any?>
                // A resume response may carry retained terminal state. Correlate the
                // exact request and stored session before binding the runtime id or
                // projecting any failure; a late response must not touch the new chat.
                val resumeRequest = request ?: return
                val sessionId = resumeRequest.sessionId ?: return
                if (sessionId != _uiState.value.currentSessionId) return
                val resumedStoredId = (resultMap?.get("resumed") as? String)?.takeIf { it.isNotBlank() }
                if (resumedStoredId != null && resumedStoredId != sessionId) return
                val runtimeId = (resultMap?.get("session_id") as? String)?.takeIf { it.isNotBlank() }
                if (runtimeId == null) {
                    handleResumeFailure(sessionId, resumeRequest.generation, "Invalid session resume response")
                    return
                }
                // Resume succeeded — the gateway confirmed the DB row.
                bindRuntime(sessionId, runtimeId, SessionPersistence.CONFIRMED)
                Log.i(TAG, "session.resume bound runtime after ${resumeElapsedMs()}ms")
                applyQueueHeld(resultMap, resumeRequest.resumeSequence)
                connectionOperationDelegate.bindSession(runtimeId)
                fetchCommandCatalog()
                val running = resultMap["running"] as? Boolean
                mainTurnBusy = running ?: false
                if (running != null && !isAwaitingUserInput(resultMap)) reconcileServerRunState(running)
                if (resultMap.containsKey("wait_notice")) {
                    val waitNotice = if (running == false) null else resultMap["wait_notice"] as? String
                    val progress = waitNotice?.let(::parseLocalModelProgress)
                    _streamingState.update { state ->
                        state.copy(
                            localModelProgress = progress,
                            isThinking = if (progress != null) true else state.isThinking,
                        )
                    }
                }

                // Parse session info from backend — model, provider, reasoning_effort
                val infoMap = resultMap["info"] as? Map<String, Any?>
                val model = infoMap?.get("model") as? String
                val provider = infoMap?.get("provider") as? String
                val reasoningEffort = infoMap?.get("reasoning_effort") as? String
                val reasoningEffortWire = infoMap?.get("reasoning_effort_wire") as? String
                val terminalBackend = infoMap?.get("terminal_backend") as? String
                val serviceTier = (infoMap?.get("service_tier") as? String)?.trim()?.lowercase()
                val fastFlag =
                    (infoMap?.get("fast") as? Boolean)
                        ?: (if (serviceTier != null) serviceTier == "priority" else null)

                // B8 (Jun 20 2026, kanban t_session_resume): do NOT reload
                // cached messages here — switchSession() already did so before
                // the WS round-trip. Calling loadCachedMessages() here would
                // overwrite any message the user sent between switchSession() and
                // the server ack, making the chat appear to go blank.
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = null,
                        currentSessionId = sessionId,
                        currentSessionModel =
                            if (model != null && provider != null) {
                                "$provider/$model"
                            } else {
                                model ?: it.currentSessionModel
                            },
                        reasoningLevel =
                            if (reasoningEffort.isNullOrEmpty()) {
                                null
                            } else {
                                reasoningEffort
                            },
                        reasoningWireLevel =
                            if (reasoningEffortWire.isNullOrEmpty()) {
                                null
                            } else {
                                reasoningEffortWire
                            },
                        fastMode = fastFlag ?: false,
                        isFastModeChanging = false,
                        terminalBackend = terminalBackend ?: it.terminalBackend,
                    )
                }
                val resumedModelLabel =
                    if (model != null && provider != null) {
                        "$provider/$model"
                    } else {
                        model
                    }
                if (resumedModelLabel != null) {
                    if (lastConfirmedSessionModel != null &&
                        !resumedModelLabel.equals(lastConfirmedSessionModel, ignoreCase = true)
                    ) {
                        modelGeneration++
                        contextUsageJob?.cancel()
                        contextUsageJob = null
                        _uiState.update { it.copy(fullContextTokens = null) }
                    }
                    lastConfirmedSessionModel = resumedModelLabel
                }
                modelSwitchDelegate.syncCurrentModelCapabilities()
                // Mirror the active runtime session id app-wide (issue #532).
                ActiveSessionHolder.set(runtimeSessionId ?: sessionId, sessionId)
                // Adopt `CanonicalSnapshot.wait_notice` so "Waiting for network" / local-model
                // progress survives reconnects; older gateways omit the key, so keep current state.
                if (resultMap.containsKey("wait_notice")) {
                    val waitNotice = (resultMap["wait_notice"] as? String)?.trim().orEmpty()
                    val progress = parseLocalModelProgress(waitNotice)
                    val waitHost = if (progress == null) parseNetworkWaitHost(waitNotice) else null
                    _streamingState.update {
                        it.copy(
                            localModelProgress = progress,
                            networkWaitHost = waitHost,
                        )
                    }
                }
                fetchContextUsage()
                projectRetainedReplyFailure(resultMap["inflight"] as? Map<String, Any?>, runtimeId)
                val generation = resumeRequest.generation
                resumedGeneration = generation
                finishResumeWhenHydrated(generation)
                publishPendingSends()
                subagentsDelegate.hydrateSubagents(runtimeSessionId ?: sessionId)
                sessionControlDelegate.hydrate(runtimeSessionId ?: sessionId, background = true)
                // Reconnect replay: resume payload can carry `pending_approval`
                // (server `_session_info_payload`); surface it, then ask for
                // the full queue in case more are parked.
                val pendingApproval = resultMap["pending_approval"] as? Map<*, *>
                if (pendingApproval != null) {
                    approvalsDelegate.maybeSurfacePendingApproval(
                        pendingApproval,
                        runtimeSessionId ?: sessionId,
                    )
                }
                // Reconnect replay: resume payload can carry "pending_clarify"
                // (server _live_session_payload) — restore the clarify bubble
                // so questions asked while the client was detached remain
                // answerable after leaving and re-entering the session.
                val pendingClarify = resultMap["pending_clarify"] as? Map<*, *>
                if (pendingClarify != null) {
                    surfacePendingClarify(
                        pendingClarify,
                        runtimeSessionId ?: sessionId,
                    )
                }
                restoreResumeClarifyRequest(resultMap, runtimeId)
                restoreResumeClarifyPrompt(resultMap, runtimeId)
                val activeSessionId = runtimeSessionId ?: sessionId
                // Reconnect replay: the backend-owned connector operation is
                // authoritative and uses the same full snapshot as the live
                // connection.request event. Feed it through the seq guard so
                // a late resume response cannot regress a newer live update.
                val pendingConnection = resultMap["pending_connection"] as? Map<String, Any?>
                val pendingSnapshot =
                    pendingConnection?.let { ConnectionOperationParser.parse(it, activeSessionId) }
                request.connectionCheckpoint?.let { checkpoint ->
                    connectionOperationDelegate.reconcileResume(pendingSnapshot, checkpoint)
                }
                approvalsDelegate.replayPendingApproval(activeSessionId)
            }

            WsMethods.SESSION_INTERRUPT -> {
                val held = stopInterruptById.remove(id)?.takeIf { it.holdQueue }
                val hardInterrupt = hardInterruptRequestById.remove(id)
                val resultMap = rpcResultMap(result)
                val status = resultMap?.get("status")
                val targetsCurrentTurn = hardInterrupt == null || hardInterrupt.mainTurnEpoch == mainTurnEpoch
                if (targetsCurrentTurn && status in setOf("interrupted", "not_interrupted")) {
                    // Never let a late result for an older same-session turn
                    // erase a newer stream or make its replacement race it.
                    streamingController.flushPendingTransition()
                    val interruptedStream = _streamingState.value
                    sealStreamingMessageIfAny()
                    val interruptedMessage =
                        interruptedStream.streamingMessage?.let { stream ->
                            _uiState.value.messages.firstOrNull { it.id == stream.id }
                        }
                    _uiState.update { it.copy(isAgentTyping = false) }
                    _streamingState.update {
                        interruptedStream.copy(
                            streamingMessage = null,
                            interruptedMessage = interruptedMessage,
                            isThinking = false,
                            thinkingText = "",
                            isReasoning = false,
                        )
                    }
                    streamingController.resetStreaming()
                    if (status == "interrupted") addSystemMessage("Session interrupted")
                    mainTurnBusy = false
                }
                if (held != null && resultMap?.get("hold_stored") == false) {
                    addSystemMessage(
                        "Queue hold could not be saved; an owner restart will release queued messages",
                    )
                }
                hardInterrupt?.let { tracked ->
                    val messageId = tracked.messageId
                    val row = sendStore.all().firstOrNull { it.id == messageId } ?: return@let
                    when {
                        !targetsCurrentTurn && status in setOf("interrupted", "not_interrupted") -> {
                            // The replacement is known unsent, but this successful interrupt
                            // result belongs to an older turn. Wait behind the newer turn.
                            sendStore.update(messageId) {
                                it.copy(state = PendingSendState.QUEUED, mode = BusySendMode.QUEUE)
                            }
                            publishPendingSends()
                        }

                        status == "interrupted" -> {
                            val message =
                                _uiState.value.messages.firstOrNull { it.id == row.id }
                                    ?: ChatMessage(
                                        id = row.id,
                                        role = MessageRole.USER,
                                        content = row.text,
                                        attachments = row.attachments,
                                    )
                            dispatchPrompt(
                                text = row.text,
                                attachments = row.attachments,
                                wasStreaming = false,
                                storageSessionId = row.sessionId,
                                agentSessionId = tracked.owner.agentSessionId,
                                userMessage = message,
                                mode = BusySendMode.INTERRUPT,
                                queued = true,
                                owner = tracked.owner,
                                pendingReceipt = row,
                                outboundAlreadyStarted = true,
                            )
                        }

                        status == "not_interrupted" -> {
                            sendStore.update(messageId) {
                                it.copy(state = PendingSendState.QUEUED, mode = BusySendMode.QUEUE)
                            }
                            publishPendingSends()
                            drainPendingQueue()
                        }

                        else -> {
                            markPendingSend(messageId, PendingSendState.UNKNOWN)
                            removeUnconfirmedBubble(messageId)
                        }
                    }
                }
            }

            WsMethods.COMMANDS_CATALOG -> {
                val owner = catalogRequestOwners[id]
                if (!settleCatalogRequest(id)) return
                val map = result as? Map<*, *> ?: return
                val catalog = parseCommandCatalog(map)
                if (catalog != null) {
                    catalogLoadedOwner = owner
                    _uiState.update { it.copy(commandCatalog = catalog) }
                }
            }

            WsMethods.COMMAND_DISPATCH -> {
                handleDispatchResult(result)
            }

            WsMethods.APPROVAL_RESPOND -> {
                approvalsDelegate.handleApprovalRespondResult(result)
            }

            WsMethods.APPROVAL_PENDING -> {
                approvalsDelegate.handleApprovalPendingResult(result)
            }

            WsMethods.CONFIG_SET -> {
                modelSwitchDelegate.handleConfigSetResult(id, result)
            }
        }
    }

    /**
     * Replays a gateway-retained failed turn through the same reducer path as a
     * live terminal `message.complete(status=error)`. The assistant field is
     * the partial display projection; user/transcript fields are never exported
     * as diagnostics, and reducer effects intentionally do not persist it.
     */
    private fun projectRetainedReplyFailure(
        inflight: Map<String, Any?>?,
        runtimeId: String,
    ) {
        if (inflight?.get("status") != "error") return
        val result =
            ChatWsEventReducer.reduceRetainedReplyFailure(
                _uiState.value,
                inflight,
                runtimeId,
                // #1696: retained failure projections derive media like any other seal.
                mediaUrl = ::gatewayMediaUrl,
            )
        _uiState.value = result.state
        _streamingState.value = result.streamingState
        dispatchReducerEffects(result.effects)
        streamingController.resetStreaming()
    }

    @Suppress("UNCHECKED_CAST")
    private fun handleDispatchResult(
        result: Any?,
        attachments: List<PromptImageRef> = emptyList(),
    ) {
        val map = result as? Map<*, *> ?: return
        val type = map["type"] as? String ?: return
        val goalResume = (map["goal_resume"] as? String)?.takeIf(String::isNotBlank)
        when (type) {
            "send" -> {
                val message = map["message"] as? String ?: ""
                submitPrompt(message, goalResume = goalResume, attachments = attachments)
            }

            "exec" -> {
                val output = map["output"] as? String ?: map["message"] as? String ?: ""
                addAssistantMessage(output)
            }

            "skill" -> {
                val message = map["message"] as? String ?: ""
                submitPrompt(message, goalResume = goalResume, attachments = attachments)
            }

            "plugin" -> {
                val output = map["output"] as? String ?: ""
                addAssistantMessage(output)
            }

            "alias" -> {
                val target = map["target"] as? String ?: return
                handleSlashCommand(target)
            }

            "prefill" -> {
                val message = map["message"] as? String ?: ""
                val notice = map["notice"] as? String ?: ""
                handlePrefillResult(message, notice)
            }

            else -> {
                val output = map["output"] as? String ?: map.toString()
                addAssistantMessage(output)
            }
        }
    }

    /** A mid-turn correction the gateway could not take right now. It is sent as an ordinary message instead. */
    private fun isRequeuedCorrection(event: WsEvent.RpcError): Boolean {
        val method = idToMethod[event.id]
        return (method == WsMethods.SESSION_REDIRECT || method == WsMethods.SESSION_STEER) &&
            outgoingRequestById.containsKey(event.id) &&
            (event.error as? JsonRpcError)?.code in REQUEUED_CORRECTION_CODES
    }

    private fun shouldBypassRpcErrorReducer(event: WsEvent.RpcError): Boolean =
        isStaleSessionRequest(event.id) || isRequeuedCorrection(event) || isRetriableStopInterrupt(event)

    private fun isRetriableStopInterrupt(event: WsEvent.RpcError): Boolean {
        if (refusalExecutionGenerationOf(event.error) == null) return false
        val stop = stopInterruptById[event.id]
        if (stop != null) {
            return !stop.generationRetried &&
                stop.mainTurnEpoch == mainTurnEpoch &&
                stop.agentSessionId == runtimeSessionId
        }
        val hard = hardInterruptRequestById[event.id] ?: return false
        return !hard.generationRetried &&
            hard.mainTurnEpoch == mainTurnEpoch &&
            hard.owner.agentSessionId == runtimeSessionId
    }

    private fun handleStopInterruptError(
        id: String,
        error: Any?,
        errorCode: Int?,
    ): Boolean {
        val stop = stopInterruptById.remove(id) ?: return false
        val sameTurn = stop.mainTurnEpoch == mainTurnEpoch && stop.agentSessionId == runtimeSessionId
        val freshGeneration = refusalExecutionGenerationOf(error)
        // A Stop that lost the turn-claim race retries once against the refusal's generation
        // without adopting it into RpcChannel.generations (#1418).
        if (freshGeneration != null && !stop.generationRetried && sameTurn) {
            viewModelScope.launch(ioDispatcher) {
                wsClient.send(
                    RpcMethods.SESSION_INTERRUPT,
                    SessionInterruptParams(
                        sessionId = stop.agentSessionId,
                        holdQueue = stop.holdQueue,
                        executionGeneration = freshGeneration,
                    ),
                    onSent = { retryId ->
                        trackRequest(retryId, WsMethods.SESSION_INTERRUPT)
                        stopInterruptById[retryId] = stop.copy(generationRetried = true)
                    },
                )
            }
            return true
        }
        if (stop.holdQueue) {
            setQueueHeld(false)
            val refusalReason =
                (error as? JsonRpcError)?.let(::refusalReasonOf)
                    ?: ((error as? Map<*, *>)?.get("data") as? Map<*, *>)?.get("reason") as? String
            val canRetryWithoutHold = errorCode == 4001 && refusalReason != "stale_generation"
            // An owner that predates the hold refuses `hold_queue`; still stop the turn.
            if (canRetryWithoutHold && !stop.holdRetried && sameTurn) {
                viewModelScope.launch(ioDispatcher) {
                    wsClient.send(
                        RpcMethods.SESSION_INTERRUPT,
                        SessionInterruptParams(stop.agentSessionId),
                        onSent = { retryId ->
                            trackRequest(retryId, WsMethods.SESSION_INTERRUPT)
                            stopInterruptById[retryId] = stop.copy(holdQueue = false, holdRetried = true)
                        },
                    )
                }
            }
        }
        return false
    }

    private fun handleHardInterruptError(
        id: String,
        error: Any?,
    ): Boolean {
        val tracked = hardInterruptRequestById.remove(id) ?: return false
        val sameTurn = tracked.mainTurnEpoch == mainTurnEpoch && tracked.owner.agentSessionId == runtimeSessionId
        val freshGeneration = refusalExecutionGenerationOf(error)
        if (freshGeneration != null && !tracked.generationRetried && sameTurn) {
            viewModelScope.launch(ioDispatcher) {
                wsClient.send(
                    RpcMethods.SESSION_INTERRUPT,
                    SessionInterruptParams(
                        sessionId = tracked.owner.agentSessionId,
                        executionGeneration = freshGeneration,
                    ),
                    onSent = { retryId ->
                        trackHardInterrupt(
                            requestId = retryId,
                            messageId = tracked.messageId,
                            owner = tracked.owner,
                            interruptedTurnEpoch = tracked.mainTurnEpoch,
                            generationRetried = true,
                        )
                    },
                )
            }
            return true
        }
        markPendingSend(tracked.messageId, PendingSendState.UNKNOWN)
        removeUnconfirmedBubble(tracked.messageId)
        return false
    }

    private fun handleRpcError(
        id: String,
        error: Any?,
    ) {
        if (!ownsTrackedResponseReceipt(id) || hasAcceptedTrackedResponseReceipt(id)) {
            outgoingRequestById.remove(id)
            hardInterruptRequestById.remove(id)
            stopInterruptById.remove(id)
            forgetRequest(id)
            return
        }
        val method = idToMethod.remove(id) ?: return
        val errorCode =
            (error as? JsonRpcError)?.code
                ?: (error as? Map<*, *>)?.get("code") as? Int
        if (handleStopInterruptError(id, error, errorCode)) return
        // A failed catalog fetch releases the coalescing guard so a later trigger can retry.
        if (method == WsMethods.COMMANDS_CATALOG) settleCatalogRequest(id)
        val request = sessionRequestById.remove(id)
        val pendingBranch = branchWholeRequests.remove(id)
        if (request != null && isStaleSessionRequest(request)) {
            if (method == WsMethods.SESSION_CREATE) {
                detachedMintsByGeneration.remove(request.generation)
            }
            outgoingRequestById.remove(id)?.let { messageId ->
                if (ownsOutgoingReceipt(request, messageId) &&
                    sendStore.all().any { it.id == messageId && it.state == PendingSendState.SENDING }
                ) {
                    markPendingSend(messageId, PendingSendState.UNKNOWN)
                }
            }
            hardInterruptRequestById.remove(id)?.let { tracked ->
                val receipt = sendStore.all().firstOrNull { it.id == tracked.messageId }
                if (ownsOutgoingReceipt(request, tracked.messageId) &&
                    receipt?.state == PendingSendState.SENDING
                ) {
                    markPendingSend(tracked.messageId, PendingSendState.UNKNOWN)
                }
            }
            return
        }
        val errorMsg =
            when (error) {
                is Map<*, *> -> error["message"] as? String ?: error.toString()
                else -> error.toString()
            }

        val messageId = outgoingRequestById.remove(id)
        if (messageId != null) {
            val code = (error as? JsonRpcError)?.code
            val correction = method == WsMethods.SESSION_REDIRECT || method == WsMethods.SESSION_STEER
            if (correction && code in REQUEUED_CORRECTION_CODES) {
                removeUnconfirmedBubble(messageId)
                sendStore.update(messageId) { it.copy(mode = BusySendMode.QUEUE, state = PendingSendState.QUEUED) }
                publishPendingSends()
                drainPendingQueue()
                // It is on its way as an ordinary message, so the refusal is not the user's problem.
                hardInterruptRequestById.remove(id)
                return
            } else {
                val reason = (error as? JsonRpcError)?.let(::refusalReasonOf)
                markPendingSend(
                    messageId,
                    if (code != null && code in 4000..4999 && reason != SESSION_OWNER_UNCONFIRMED) {
                        PendingSendState.REJECTED
                    } else {
                        PendingSendState.UNKNOWN
                    },
                    refusalReason = reason,
                )
                removeUnconfirmedBubble(messageId)
            }
        }
        if (!handleHardInterruptError(id, error)) {
            finishRpcError(id, method, request, pendingBranch, error, errorMsg)
        }
    }

    private fun finishRpcError(
        id: String,
        method: String,
        request: SessionRequest?,
        pendingBranch: PendingBranchRequest?,
        error: Any?,
        errorMsg: String,
    ) {
        if (method == WsMethods.PROMPT_SUBMIT && !mainTurnBusy) {
            // A prompt rejection can arrive before message.start, leaving the
            // UI with only the optimistic typing state. Clear the live tail so
            // a failed generation cannot leave stale dots or reasoning behind.
            sealStreamingMessageIfAny()
            _uiState.update { it.copy(isAgentTyping = mainTurnBusy) }
            _streamingState.update { StreamingState() }
            streamingController.resetStreaming()
        }

        // Session resume failures go through the bounded retry (desktop
        // parity) instead of a one-shot snackbar — the session may be
        // mid-flush on the gateway or the WS may have just rebound, and a
        // brief backoff usually clears it. Persistent failure ends in the
        // explicit error + Retry state.
        if (method == WsMethods.SESSION_RESUME) {
            val sessionId = request?.sessionId ?: _uiState.value.currentSessionId
            if (sessionId != null) {
                val generation = request?.generation ?: sessionGeneration
                if (resumedGeneration == generation) resumedGeneration = -1L
                handleResumeFailure(sessionId, generation, errorMsg)
            }
            return
        }

        if (method == WsMethods.CONFIG_SET) {
            modelSwitchDelegate.handleConfigSetError(id, error)
        }

        if (method == WsMethods.SESSION_CREATE) {
            pendingNewConversationSend = null
            restorePendingInitialPrompt("Failed to create session: $errorMsg")
            reopenDraftAfterFailedCreate()
        }

        if (method == WsMethods.SESSION_BRANCH_WHOLE) {
            val code =
                (error as? JsonRpcError)?.code
                    ?: (error as? Map<*, *>)?.get("code") as? Int
            if (code == -32601 && pendingBranch != null && pendingBranch.generation == sessionGeneration) {
                val p = pendingBranch.params
                val generation = pendingBranch.generation
                viewModelScope.launch(ioDispatcher) {
                    wsClient.send(
                        RpcMethods.SESSION_BRANCH,
                        SessionBranchParams(sessionId = p.sessionId, name = p.name),
                        onSent = { branchId ->
                            trackSessionRequest(branchId, WsMethods.SESSION_BRANCH, generation)
                        },
                    )
                }
                return
            }
        }

        // Surface error in UI (these are server-pushed RpcError for
        // fire-and-forget RPCs — awaited RPCs handle their own failure
        // via the HermesWsClient.request() deferred).
        _uiState.update {
            it.copy(
                isLoading = false,
                errorMessage = "Error ($method): $errorMsg",
                // A draft that was reopened stays usable, so it shows no resume error.
                resumeError = if (method == WsMethods.SESSION_CREATE && !draftSession) errorMsg else it.resumeError,
            )
        }
    }

    /**
     * Takes back the first prompt that waited for a `session.create` that failed: the message
     * bubble is removed and its text and attachments return to the composer.
     */
    private fun restorePendingInitialPrompt(errorMessage: String?) {
        val pending = pendingInitialPrompt
        pendingInitialPrompt = null
        publishPendingSends()
        if (pending == null) return
        _uiState.update {
            it.copy(
                messages = it.messages.filterNot { message -> message.id == pending.userMessage.id },
                pendingAttachments = pending.attachments + it.pendingAttachments,
                composerTextToRestore = pending.text,
                isAgentTyping = false,
                errorMessage = errorMessage ?: it.errorMessage,
            )
        }
    }

    /**
     * After a failed `session.create` that was sent from a draft, opens the draft again with the
     * settings it had. Actions queued in [afterDraftMintActions] stay queued and run after the
     * next successful create.
     */
    private fun reopenDraftAfterFailedCreate(generation: Long = sessionGeneration) {
        val minting = conversation as? ActiveConversation.Minting ?: return
        conversation = ActiveConversation.Draft(generation = generation, settings = minting.settings)
        _uiState.update { it.copy(isDraftSession = true, resumeError = null) }
    }

    /**
     * Submits a prompt from a draft whose `session.create` resolved after the user had already
     * tapped `+` or switched to another conversation. Never touches the active viewport state.
     */
    private fun dispatchDetachedMintPrompt(
        detached: DetachedMint,
        storageId: String,
        runtimeId: String,
        mintGeneration: Long,
    ) {
        val prompt = detached.prompt
        val receipt =
            PendingSend(
                id = prompt.userMessage.id,
                scope = detached.scope,
                sessionId = storageId,
                text = prompt.text,
                attachments = prompt.attachments,
                mode = BusySendMode.CORRECT,
                state = PendingSendState.SENDING,
                createdAt = prompt.createdAt,
            )
        viewModelScope.launch(ioDispatcher) {
            try {
                sendStore.put(receipt)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Failed to persist detached mint receipt for $storageId", e)
            }
            runCatching { repo.persistMessage(prompt.userMessage, storageId) }
            val onSent: (String) -> Unit = { reqId ->
                trackSessionRequest(
                    id = reqId,
                    method = WsMethods.PROMPT_SUBMIT,
                    generation = mintGeneration,
                    sessionId = storageId,
                    receiptScope = detached.scope,
                    receiptAttempt = receipt.attempts,
                )
                outgoingRequestById[reqId] = prompt.userMessage.id
            }
            try {
                legacyPromptOrder.withLock {
                    wsClient.sendMessage(
                        runtimeId,
                        prompt.text,
                        onSent = onSent,
                    )
                }
                loadSessions()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Failed to submit detached mint prompt for $storageId", e)
                sendStore.update(prompt.userMessage.id) { it.copy(state = PendingSendState.UNKNOWN) }
            }
        }
    }

    // ── Send message ─────────────────────────────────────────────────────

    /** Authenticated gateway URL for a host `MEDIA:` path; kept out of the pure mapper (#1337). */
    private fun gatewayMediaUrl(path: String): String? =
        GatewayFileClient.buildMediaUrl(
            AuthManager.getBaseUrl(),
            AuthManager.getToken().orEmpty(),
            path,
            AuthManager.activeProfileId.value,
        )

    private fun sendScope(): String =
        listOf(
            AuthManager.getBaseUrl(),
            AuthManager.getSelectedProfileId() ?: AuthManager.DEFAULT_PROFILE_ID,
            AuthManager.activeProfileId.value ?: AuthManager.DEFAULT_PROFILE_ID,
        ).joinToString("\u001f")

    private fun isCurrentSendContext(
        scope: String,
        storageSessionId: String,
        agentSessionId: String,
        generation: Long,
    ): Boolean =
        generation == sessionGeneration &&
            scope == sendScope() &&
            storageSessionId == _uiState.value.currentSessionId &&
            agentSessionId == runtimeSessionId

    private fun isCurrentSendContext(owner: SendOwner): Boolean =
        isCurrentSendContext(
            owner.scope,
            owner.storageSessionId,
            owner.agentSessionId,
            owner.generation,
        )

    private fun captureSendOwner(
        storageSessionId: String,
        agentSessionId: String,
        scope: String = sendScope(),
        generation: Long = sessionGeneration,
    ): SendOwner = SendOwner(scope, storageSessionId, agentSessionId, generation)

    /** Context invalidation and synchronous WS enqueue are serialized on Main. */
    private suspend fun <T> withCurrentSendOwner(
        owner: SendOwner,
        action: () -> T,
    ): T? =
        withContext(Dispatchers.Main.immediate) {
            if (isCurrentSendContext(owner)) action() else null
        }

    private fun restoreKnownUnsentReceipt(
        attempted: PendingSend,
        rollback: PendingSend?,
        deleteSnapshot: Boolean,
    ) {
        if (rollback != null) sendStore.put(rollback) else sendStore.remove(attempted.id)
        publishPendingSends()
        if (deleteSnapshot && rollback?.attachments.orEmpty().none { it.uri.startsWith("file:", ignoreCase = true) }) {
            viewModelScope.launch(ioDispatcher) { deleteQueuedAttachmentSnapshot(attempted.id) }
        }
    }

    /** Commit/claim and enqueue the first RPC without releasing Main ownership. */
    private suspend fun <T> commitReceiptAndEnqueue(
        owner: SendOwner,
        attempted: PendingSend,
        rollback: PendingSend?,
        deleteSnapshotOnRollback: Boolean,
        enqueue: () -> T,
    ): T? =
        withContext(Dispatchers.Main.immediate) {
            if (!isCurrentSendContext(owner)) {
                restoreKnownUnsentReceipt(attempted, rollback, deleteSnapshotOnRollback)
                return@withContext null
            }
            sendStore.put(attempted)
            publishPendingSends()
            // Store callbacks can re-enter profile selection.
            if (!isCurrentSendContext(owner)) {
                restoreKnownUnsentReceipt(attempted, rollback, deleteSnapshotOnRollback)
                return@withContext null
            }
            enqueue()
        }

    private fun deleteQueuedAttachmentSnapshot(messageId: String) {
        File(getApplication<Application>().filesDir, "chat-send/$messageId").deleteRecursively()
    }

    @Synchronized
    private fun nextPendingSendCreatedAt(): Long {
        lastPendingSendCreatedAt = maxOf(System.currentTimeMillis(), lastPendingSendCreatedAt + 1L)
        return lastPendingSendCreatedAt
    }

    private fun hasPendingSendReservation(
        scope: String,
        sessionId: String?,
    ): Boolean =
        synchronized(pendingSendReservationLock) {
            pendingSendReservations.any { it.scope == scope && it.storageSessionId == sessionId }
        }

    private fun enqueuePendingSendReservation(reservation: PendingSendReservation) {
        synchronized(pendingSendReservationLock) { pendingSendReservations += reservation }
        startPendingSendReservationDrain()
    }

    @Synchronized
    private fun startPendingSendReservationDrain() {
        if (pendingSendReservationJob?.isActive == true) return
        pendingSendReservationJob =
            viewModelScope.launch(ioDispatcher) {
                try {
                    while (true) {
                        val reservation =
                            synchronized(pendingSendReservationLock) { pendingSendReservations.firstOrNull() }
                                ?: break
                        try {
                            processPendingSendReservation(reservation)
                        } finally {
                            synchronized(pendingSendReservationLock) {
                                pendingSendReservations.removeAll { it.pending.id == reservation.pending.id }
                            }
                        }
                    }
                } finally {
                    pendingSendReservationJob = null
                    if (synchronized(pendingSendReservationLock) { pendingSendReservations.isNotEmpty() }) {
                        startPendingSendReservationDrain()
                    } else {
                        drainPendingQueue()
                    }
                }
            }
    }

    private suspend fun processPendingSendReservation(reservation: PendingSendReservation) {
        val owner =
            captureSendOwner(
                reservation.storageSessionId,
                reservation.agentSessionId,
                reservation.scope,
                reservation.generation,
            )
        try {
            var staged = stageQueuedAttachments(reservation.pending).copy(requiresAttachmentRecovery = false)
            kotlinx.coroutines.yield()
            if (withCurrentSendOwner(owner) { true } != true) {
                if (reservation.originalPending == null) deleteQueuedAttachmentSnapshot(reservation.pending.id)
                return
            }
            if (reservation.wasStreaming &&
                staged.mode == BusySendMode.INTERRUPT &&
                reservation.mainTurnEpoch != mainTurnEpoch
            ) {
                staged = staged.copy(mode = BusySendMode.QUEUE, state = PendingSendState.QUEUED)
            }
            val stagedMessage =
                reservation.userMessage.copy(
                    attachments = staged.attachments.takeIf { it.isNotEmpty() },
                )
            if (withCurrentSendOwner(owner) {
                    _uiState.update { state ->
                        val messages =
                            if (state.messages.any { it.id == stagedMessage.id }) {
                                state.messages.map { if (it.id == stagedMessage.id) stagedMessage else it }
                            } else {
                                state.messages + stagedMessage
                            }
                        state.copy(messages = messages, isSending = true)
                    }
                    true
                } != true
            ) {
                if (reservation.originalPending == null) deleteQueuedAttachmentSnapshot(staged.id)
                return
            }

            when {
                staged.state == PendingSendState.QUEUED -> {
                    val committed =
                        withContext(Dispatchers.Main.immediate) {
                            if (!isCurrentSendContext(owner)) return@withContext false
                            sendStore.put(staged)
                            publishPendingSends()
                            if (!isCurrentSendContext(owner)) {
                                restoreKnownUnsentReceipt(
                                    staged,
                                    reservation.originalPending,
                                    deleteSnapshot = reservation.originalPending != null,
                                )
                                false
                            } else {
                                true
                            }
                        }
                    if (committed) repo.persistMessage(stagedMessage, owner.storageSessionId)
                }

                reservation.wasStreaming && staged.mode == BusySendMode.INTERRUPT -> {
                    commitReceiptAndEnqueue(
                        owner,
                        staged,
                        reservation.originalPending,
                        deleteSnapshotOnRollback = true,
                    ) {
                        wsClient.send(
                            RpcMethods.SESSION_INTERRUPT,
                            SessionInterruptParams(owner.agentSessionId),
                            onSent = { id -> trackHardInterrupt(id, staged.id, owner, reservation.mainTurnEpoch) },
                        )
                    }
                }

                else -> {
                    dispatchPrompt(
                        text = staged.text,
                        attachments = staged.attachments,
                        composerAttachments = reservation.pending.attachments,
                        wasStreaming = reservation.wasStreaming,
                        storageSessionId = owner.storageSessionId,
                        agentSessionId = owner.agentSessionId,
                        userMessage = stagedMessage,
                        mode = if (reservation.wasStreaming) staged.mode else BusySendMode.CORRECT,
                        owner = owner,
                        pendingReceipt = staged,
                        rollbackReceipt = reservation.originalPending,
                        deleteSnapshotOnRollback = true,
                        onSubmitted = reservation.recoveryReceipt?.let { row -> { completeRecoveredSend(row) } },
                    ).join()
                }
            }
        } catch (e: Exception) {
            if (reservation.originalPending != null) {
                sendStore.put(reservation.originalPending)
            } else {
                sendStore.remove(reservation.pending.id)
                deleteQueuedAttachmentSnapshot(reservation.pending.id)
            }
            publishPendingSends()
            if (e is CancellationException) throw e
            if (withCurrentSendOwner(owner) { true } == true) {
                if (reservation.originalPending == null) {
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages.filterNot { it.id == reservation.pending.id },
                            pendingAttachments = reservation.pending.attachments + state.pendingAttachments,
                            composerTextToRestore = reservation.pending.text,
                            errorMessage = "Could not retain attachment",
                        )
                    }
                }
                publishPendingSends()
            }
        }
    }

    private fun publishPendingSends() {
        val sessionId = _uiState.value.currentSessionId
        val scope = sendScope()
        val current = sendStore.all().filter { it.scope == scope && it.sessionId == sessionId }
        _uiState.update {
            it.copy(
                pendingSends = current,
                isSending =
                    pendingInitialPrompt != null || current.any { row -> row.state == PendingSendState.SENDING },
            )
        }
    }

    private fun trackOutgoingRequest(
        requestId: String,
        messageId: String,
        method: String,
        generation: Long,
        sessionId: String,
    ) {
        outgoingRequestById[requestId] = messageId
        val receipt = sendStore.all().firstOrNull { it.id == messageId }
        trackSessionRequest(
            requestId,
            method,
            generation,
            sessionId = sessionId,
            receiptScope = receipt?.scope,
            receiptAttempt = receipt?.attempts,
        )
        if (!isTestEnvironment()) {
            viewModelScope.launch {
                delay(30_000L)
                expireOutgoingRequest(requestId)
            }
        }
    }

    internal fun expireOutgoingRequest(requestId: String) {
        val messageId =
            outgoingRequestById[requestId]
                ?: hardInterruptRequestById[requestId]?.messageId
                ?: return
        val request = sessionRequestById[requestId] ?: return
        if (!ownsOutgoingReceipt(request, messageId)) return
        if (sendStore.all().any { it.id == messageId && it.state == PendingSendState.SENDING }) {
            markPendingSend(messageId, PendingSendState.UNKNOWN)
            if (!isStaleSessionRequest(request)) removeUnconfirmedBubble(messageId)
        }
    }

    private fun trackHardInterrupt(
        requestId: String,
        messageId: String,
        owner: SendOwner,
        interruptedTurnEpoch: Long,
        generationRetried: Boolean = false,
    ) {
        hardInterruptRequestById[requestId] =
            HardInterruptRequest(messageId, interruptedTurnEpoch, owner, generationRetried)
        val receipt = sendStore.all().firstOrNull { it.id == messageId }
        trackSessionRequest(
            requestId,
            WsMethods.SESSION_INTERRUPT,
            owner.generation,
            sessionId = owner.storageSessionId,
            receiptScope = receipt?.scope,
            receiptAttempt = receipt?.attempts,
        )
        if (!isTestEnvironment()) {
            viewModelScope.launch {
                delay(30_000L)
                expireOutgoingRequest(requestId)
            }
        }
    }

    private fun markPendingSend(
        messageId: String,
        state: PendingSendState,
        refusalReason: String? = null,
        correctionId: String? = null,
    ) {
        sendStore.update(messageId) {
            val name = correctionId ?: it.correctionId
            // Without an id from the gateway only the words can confirm a correction.
            val isExact = if (correctionId == null) it.requiresExactReconciliation else correctionId != messageId
            it.copy(
                state = state,
                refusalReason = refusalReason,
                correctionId = name,
                // A prompt always has its own id: sent again, the words of this attempt must not confirm it.
                requiresExactReconciliation = isExact || (state == PendingSendState.UNKNOWN && name != null),
            )
        }
        if (correctionId != null) {
            // The row it becomes finds its bubble by this id.
            _uiState.update { ui ->
                ui.copy(
                    messages = ui.messages.map { if (it.id == messageId) it.copy(submissionId = correctionId) else it },
                )
            }
        }
        if (state != PendingSendState.ACCEPTED) acceptedTurnEpochById.remove(messageId)
        publishPendingSends()
        // #1427: settled/uncertain receipts remain recoverable, but cannot freeze later sends.
        if (state != PendingSendState.SENDING) drainPendingQueue()
    }

    private fun removePendingSend(messageId: String) {
        acceptedTurnEpochById.remove(messageId)
        sendStore.remove(messageId)
        // #1459: the receipt is settled, but a visible bubble may still load this private file.
        // Release it only once the transcript no longer references it (see releaseUnreferencedSnapshots).
        if (!visibleBubbleReferencesSnapshot(messageId)) {
            viewModelScope.launch(ioDispatcher) { deleteQueuedAttachmentSnapshot(messageId) }
        }
        publishPendingSends()
    }

    private fun visibleBubbleReferencesSnapshot(messageId: String): Boolean =
        _uiState.value.messages.any { message ->
            message.id == messageId && message.attachments.orEmpty().any { it.uri.startsWith("file:", true) }
        }

    /**
     * Delete staged snapshots that no receipt, reservation or visible bubble can still read. Called after a
     * history merge, when a confirmed gateway image may have replaced the local file source.
     */
    private fun releaseUnreferencedSnapshots() {
        viewModelScope.launch(ioDispatcher) {
            // Best-effort housekeeping: never let it disturb the history merge that triggered it.
            val root = runCatching { File(getApplication<Application>().filesDir, "chat-send") }.getOrNull()
            val dirs = root?.listFiles { file -> file.isDirectory } ?: return@launch
            val receipts = sendStore.all().mapTo(mutableSetOf()) { it.id }
            dirs.forEach { dir ->
                val id = dir.name
                val reserved =
                    synchronized(pendingSendReservationLock) { pendingSendReservations.any { it.pending.id == id } }
                if (id in receipts || reserved || queuedStagingIds.contains(id)) return@forEach
                if (withContext(Dispatchers.Main.immediate) { visibleBubbleReferencesSnapshot(id) }) return@forEach
                dir.deleteRecursively()
            }
        }
    }

    /**
     * #1285 / #2251: only a complete receipt proves the whole turn is durable, and only the receipt
     * bound to that exact `user_row_id` or to the persisted `submission_id` is retired. Session
     * authority admission receipts carry no `user_row_id`, so the client submission id echoed in
     * `persisted_turn.submission_id` is their exact anchor. Partial or id-less receipts leave every
     * local row to REST reconciliation; no row is ever inferred from text or position.
     */
    private fun retireReceiptForPersistedTurn(turn: PersistedTurn?) {
        if (turn?.complete != true) return
        val userRowId = turn.userRowId
        val submissionId = turn.submissionId
        if (userRowId == null && submissionId == null) return
        val sessionId = _uiState.value.currentSessionId ?: return
        val scope = sendScope()
        sendStore
            .all()
            .filter {
                it.scope == scope &&
                    it.sessionId == sessionId &&
                    it.state in setOf(PendingSendState.SENDING, PendingSendState.ACCEPTED, PendingSendState.UNKNOWN) &&
                    (
                        (userRowId != null && it.userRowId == userRowId) ||
                            (submissionId != null && it.id == submissionId)
                    )
            }.forEach { removePendingSend(it.id) }
    }

    private fun removeUnconfirmedBubble(messageId: String) {
        val row = _uiState.value.messages.firstOrNull { it.id == messageId && it.canonicalRestId == null } ?: return
        _uiState.update { state -> state.copy(messages = state.messages.filterNot { it.id == row.id }) }
        viewModelScope.launch(ioDispatcher) { repo.deleteMessage(row.id) }
    }

    private fun failOutgoingBeforeSubmit(
        messageId: String,
        reason: String,
        generation: Long = sessionGeneration,
    ) {
        markPendingSend(messageId, PendingSendState.REJECTED)
        if (generation != sessionGeneration) return
        removeUnconfirmedBubble(messageId)
        _uiState.update { it.copy(errorMessage = reason, isAgentTyping = mainTurnBusy) }
    }

    /** #1427: serialize submissions, not durable-history reconciliation; never replay uncertain rows. */
    @Synchronized
    private fun drainPendingQueue() {
        val sessionId = _uiState.value.currentSessionId ?: return
        val runtimeId = runtimeSessionId ?: return
        val scope = sendScope()
        if (mainTurnBusy ||
            replyPaused ||
            !_uiState.value.isSessionReady ||
            wsClient.connectionStatus.value != ConnectionStatus.CONNECTED
        ) {
            return
        }
        if (queueDrainJob?.isActive == true) return
        if (hasPendingSendReservation(scope, sessionId)) return
        val rows = sendStore.all().filter { it.scope == scope && it.sessionId == sessionId }
        if (rows.any { it.state == PendingSendState.SENDING }) {
            return
        }
        val next = rows.firstOrNull { it.state == PendingSendState.QUEUED } ?: return
        if (queuedStagingIds.contains(next.id)) return
        val owner = captureSendOwner(sessionId, runtimeId, scope, sessionGeneration)
        queueDrainJob =
            viewModelScope.launch(ioDispatcher) {
                try {
                    val staged = stageQueuedAttachments(next)
                    if (withCurrentSendOwner(owner) { true } != true) return@launch
                    val message =
                        _uiState.value.messages.firstOrNull { it.id == next.id }
                            ?: ChatMessage(
                                id = next.id,
                                role = MessageRole.USER,
                                content = next.text,
                                attachments = staged.attachments,
                            )
                    dispatchPrompt(
                        text = next.text,
                        attachments = staged.attachments,
                        wasStreaming = false,
                        storageSessionId = owner.storageSessionId,
                        agentSessionId = owner.agentSessionId,
                        userMessage = message,
                        mode = BusySendMode.QUEUE,
                        queued = true,
                        owner = owner,
                        pendingReceipt =
                            staged.copy(
                                state = PendingSendState.SENDING,
                                attempts = next.attempts + 1,
                            ),
                        rollbackReceipt = next,
                    ).join()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    failOutgoingBeforeSubmit(next.id, "Could not retain queued attachment")
                } finally {
                    if (queueDrainJob === currentCoroutineContext()[Job]) {
                        queueDrainJob = null
                        // Preparation can restore the same known-unsent row. Leave it for explicit recovery.
                        val restored = sendStore.all().any { it.id == next.id && it.state == PendingSendState.QUEUED }
                        if (currentCoroutineContext().isActive && !restored) drainPendingQueue()
                    }
                }
            }
    }

    private fun stageQueuedAttachments(row: PendingSend): PendingSend {
        if (row.attachments.isEmpty()) return row
        val context = getApplication<Application>()
        val dir = File(context.filesDir, "chat-send/${row.id}")
        if (!dir.exists() && !dir.mkdirs()) error("Could not create attachment snapshot")
        val staged =
            row.attachments.mapIndexed { index, attachment ->
                val uri = Uri.parse(attachment.uri)
                val target = File(dir, index.toString())
                if (target.exists()) {
                    attachment.copy(uri = Uri.fromFile(target).toString(), size = target.length())
                } else {
                    val partial = File(dir, "$index.part")
                    var copied = 0L
                    try {
                        val input = context.contentResolver.openInputStream(uri) ?: error("Attachment unavailable")
                        input.use { source ->
                            // No size cap: the gateway enforces its own limit when the snapshot is sent.
                            partial.outputStream().use { output -> copied = source.copyTo(output) }
                        }
                        if (!partial.renameTo(target)) error("Could not save attachment snapshot")
                        attachment.copy(uri = Uri.fromFile(target).toString(), size = copied)
                    } catch (e: Exception) {
                        partial.delete()
                        throw e
                    }
                }
            }
        return row.copy(attachments = staged)
    }

    private fun refreshSendReceipts() {
        val sessionId = _uiState.value.currentSessionId ?: return
        if (sendStore.all().any {
                it.scope == sendScope() &&
                    it.sessionId == sessionId &&
                    it.state in setOf(PendingSendState.SENDING, PendingSendState.ACCEPTED, PendingSendState.UNKNOWN)
            }
        ) {
            if (sessionHasServerPresence) syncCurrentSession() else loadSessionMessages(sessionId, sessionGeneration)
        } else {
            drainPendingQueue()
        }
    }

    /** Discard is destructive; uncertain sends retain their conversation and receipt. */
    @Synchronized
    fun discardPendingSend(id: String) {
        val row = sendStore.all().firstOrNull { it.id == id } ?: return
        if (row.scope != sendScope() ||
            row.sessionId != _uiState.value.currentSessionId ||
            row.state == PendingSendState.SENDING ||
            row.state == PendingSendState.UNKNOWN ||
            synchronized(pendingSendReservationLock) { pendingSendReservations.any { it.pending.id == id } }
        ) {
            return
        }
        removeUnconfirmedBubble(id)
        removePendingSend(id)
        drainPendingQueue()
    }

    /** Acknowledgment is local metadata, not a delivery receipt or a queue release barrier. */
    @Synchronized
    fun acknowledgePendingSend(id: String) {
        val snapshot = sendStore.all().firstOrNull { it.id == id } ?: return
        val state = _uiState.value
        val generation = sessionGeneration
        if (snapshot.state != PendingSendState.UNKNOWN ||
            snapshot.userOrderingReleased ||
            snapshot.scope != sendScope() ||
            snapshot.sessionId != state.currentSessionId ||
            !isCurrentSessionRequest(snapshot.sessionId, generation) ||
            runtimeSessionId == null ||
            !state.isSessionReady ||
            wsClient.connectionStatus.value != ConnectionStatus.CONNECTED ||
            mainTurnBusy ||
            queueDrainJob?.isActive == true ||
            queuedStagingIds.contains(id) ||
            sendStore.all().any {
                it.scope == snapshot.scope &&
                    it.sessionId == snapshot.sessionId &&
                    it.state == PendingSendState.SENDING
            } ||
            synchronized(pendingSendReservationLock) {
                pendingSendReservations.any { it.scope == snapshot.scope && it.storageSessionId == snapshot.sessionId }
            }
        ) {
            return
        }
        // Recheck the captured identity just before persisting; no REST/WS call or queue drain.
        if (generation != sessionGeneration || sendStore.all().firstOrNull { it.id == id } != snapshot) return
        try {
            sendStore.update(id) { it.copy(userOrderingReleased = true) }
        } catch (_: IllegalStateException) {
            _uiState.update {
                it.copy(
                    errorMessage = getApplication<Application>().getString(R.string.chat_pending_acknowledge_failed),
                )
            }
            return
        }
        publishPendingSends()
    }

    /** Forget only the captured local receipt; leave conversation and attachment files untouched. */
    @Synchronized
    fun removeAcknowledgedPendingSend(snapshot: PendingSend) {
        val generation = sessionGeneration
        if (snapshot.scope != sendScope() ||
            snapshot.sessionId != _uiState.value.currentSessionId ||
            !isCurrentSessionRequest(snapshot.sessionId, generation) ||
            synchronized(pendingSendReservationLock) { pendingSendReservations.any { it.pending.id == snapshot.id } }
        ) {
            return
        }
        val removed =
            try {
                sendStore.dismissReleasedUnknown(snapshot)
            } catch (_: IllegalStateException) {
                _uiState.update {
                    it.copy(errorMessage = getApplication<Application>().getString(R.string.chat_pending_remove_failed))
                }
                return
            }
        if (!removed) return
        publishPendingSends()
    }

    /** A refused chat cannot accept this send. Keep its receipt until the new send is queued. */
    @Synchronized
    fun sendPendingInNewConversation(id: String) {
        val row = sendStore.all().firstOrNull { it.id == id } ?: return
        if (pendingNewConversationSend != null ||
            row.scope != sendScope() ||
            row.sessionId != _uiState.value.currentSessionId ||
            row.state != PendingSendState.REJECTED ||
            row.refusalReason != SESSION_NOT_OWNED ||
            wsClient.connectionStatus.value != ConnectionStatus.CONNECTED ||
            !_uiState.value.isSessionReady ||
            mainTurnBusy ||
            queueDrainJob?.isActive == true ||
            sendStore.all().any {
                it.scope == row.scope && it.sessionId == row.sessionId && it.state == PendingSendState.SENDING
            } ||
            synchronized(pendingSendReservationLock) { pendingSendReservations.isNotEmpty() }
        ) {
            return
        }
        if (row.requiresAttachmentRecovery && row.text.isBlank()) {
            _uiState.update {
                it.copy(
                    errorMessage =
                        getApplication<Application>().getString(
                            R.string.chat_pending_attachments_not_carried,
                        ),
                )
            }
            return
        }
        // The carried-over send is dispatched from the session.create reply, so create the session now.
        createNewSession(project = _uiState.value.stagedProject, mintNow = true)
        pendingNewConversationSend = row
    }

    private fun queueRecoveredSend(
        row: PendingSend,
        storageId: String,
        runtimeId: String,
    ) {
        val attachments = if (row.requiresAttachmentRecovery) emptyList() else row.attachments
        val message =
            ChatMessage(
                role = MessageRole.USER,
                content = row.text,
                attachments = attachments.takeIf { it.isNotEmpty() },
                messageProvenance = MessageProvenance.LOCAL_PENDING,
            )
        enqueuePendingSendReservation(
            PendingSendReservation(
                pending =
                    PendingSend(
                        id = message.id,
                        scope = row.scope,
                        sessionId = storageId,
                        text = row.text,
                        attachments = attachments,
                        mode = BusySendMode.QUEUE,
                        state = PendingSendState.SENDING,
                        createdAt = nextPendingSendCreatedAt(),
                    ),
                userMessage = message,
                wasStreaming = false,
                storageSessionId = storageId,
                agentSessionId = runtimeId,
                scope = row.scope,
                generation = sessionGeneration,
                mainTurnEpoch = mainTurnEpoch,
                recoveryReceipt = row,
            ),
        )
    }

    private fun completeRecoveredSend(row: PendingSend) {
        // The new private snapshots and receipt are already durable, and prompt.submit is queued.
        if (sendStore.all().firstOrNull { it.id == row.id } != row) return
        try {
            removePendingSend(row.id)
        } catch (_: IllegalStateException) {
            _uiState.update {
                it.copy(errorMessage = getApplication<Application>().getString(R.string.chat_pending_remove_failed))
            }
            return
        }
        if (row.requiresAttachmentRecovery && row.attachments.isNotEmpty()) {
            addSystemMessage(getApplication<Application>().getString(R.string.chat_pending_attachments_not_carried))
        }
    }

    /** A manual promotion is the only path that may retry an uncertain send. */
    @Synchronized
    fun sendQueuedNow(id: String) {
        val row = sendStore.all().firstOrNull { it.id == id } ?: return
        if (row.scope != sendScope() ||
            row.sessionId != _uiState.value.currentSessionId ||
            runtimeSessionId == null ||
            !_uiState.value.isSessionReady ||
            wsClient.connectionStatus.value != ConnectionStatus.CONNECTED
        ) {
            return
        }
        if (row.state !in
            setOf(
                PendingSendState.QUEUED,
                PendingSendState.PARKED,
                PendingSendState.REJECTED,
                PendingSendState.UNKNOWN,
                PendingSendState.ACCEPTED,
            )
        ) {
            return
        }
        if (queueDrainJob?.isActive == true ||
            synchronized(pendingSendReservationLock) { pendingSendReservations.any { it.pending.id == id } }
        ) {
            return
        }
        val others =
            sendStore.all().any {
                it.id != id &&
                    it.scope == row.scope &&
                    it.sessionId == row.sessionId &&
                    it.state == PendingSendState.SENDING
            }
        if (others) {
            _uiState.update { it.copy(errorMessage = "Wait for the current send to settle") }
            return
        }
        if (row.attachments.isNotEmpty()) {
            val runtimeId = runtimeSessionId ?: return
            val generation = sessionGeneration
            val wasStreaming = mainTurnBusy
            val message =
                _uiState.value.messages.firstOrNull { it.id == row.id }
                    ?: ChatMessage(
                        id = row.id,
                        role = MessageRole.USER,
                        content = row.text,
                        attachments = row.attachments,
                    )
            enqueuePendingSendReservation(
                PendingSendReservation(
                    pending =
                        row.copy(
                            mode = if (wasStreaming) BusySendMode.INTERRUPT else BusySendMode.QUEUE,
                            state = PendingSendState.SENDING,
                            attempts = row.attempts + 1,
                            correctionId = null,
                            // A retry is a new attempt; the earlier local acknowledgment is not transferable.
                            userOrderingReleased = false,
                        ),
                    userMessage = message,
                    wasStreaming = wasStreaming,
                    storageSessionId = row.sessionId,
                    agentSessionId = runtimeId,
                    scope = row.scope,
                    generation = generation,
                    mainTurnEpoch = mainTurnEpoch,
                    originalPending = row,
                ),
            )
            return
        }
        sendStore.promote(id)
        publishPendingSends()
        if (mainTurnBusy) {
            val runtimeId = runtimeSessionId ?: return
            val owner = captureSendOwner(row.sessionId, runtimeId, row.scope, sessionGeneration)
            val interruptedTurnEpoch = mainTurnEpoch
            viewModelScope.launch {
                commitReceiptAndEnqueue(
                    owner,
                    row.copy(
                        state = PendingSendState.SENDING,
                        attempts = row.attempts + 1,
                        userOrderingReleased = false,
                        correctionId = null,
                    ),
                    row,
                    deleteSnapshotOnRollback = false,
                ) {
                    wsClient.send(
                        RpcMethods.SESSION_INTERRUPT,
                        SessionInterruptParams(owner.agentSessionId),
                        onSent = { requestId -> trackHardInterrupt(requestId, id, owner, interruptedTurnEpoch) },
                    )
                }
            }
        } else {
            drainPendingQueue()
        }
    }

    fun reportComposerDraftFailure() {
        _uiState.update {
            it.copy(errorMessage = getApplication<Application>().getString(R.string.chat_draft_storage_error))
        }
    }

    /** Load the shared prompt history for composer autocomplete (best-effort). */
    private fun loadPromptHistory() {
        val expectedGeneration = scopeGeneration
        viewModelScope.launch {
            val entries = promptHistoryRepository.list() ?: return@launch
            if (scopeGeneration != expectedGeneration) return@launch
            _uiState.update { it.copy(promptHistory = entries) }
        }
    }

    /**
     * Mirror a sent prompt into the shared history: prepend locally right away and
     * append server-side (the gateway skips repeats of the newest entry).
     */
    private fun recordPromptHistory(text: String) {
        if (text.isBlank()) return
        _uiState.update { state ->
            val rest = state.promptHistory.filterNot { it == text }
            state.copy(promptHistory = (listOf(text) + rest).take(PROMPT_HISTORY_LOCAL_CAP))
        }
        viewModelScope.launch { promptHistoryRepository.add(text) }
    }

    /**
     * Send a user prompt, uploading any pending attachments to the backend
     * first via their dedicated RPC methods.
     *
     * Flow:
     * 1. Snapshot pending attachments (then clear them from UI)
     * 2. Add user message to UI immediately (optimistic UX)
     * 3. If session creation is still in flight (currentSessionId/runtimeSessionId null),
     *    queue the prompt into [pendingInitialPrompt] to be dispatched as soon as
     *    SESSION_CREATE resolves (issue #969).
     * 4. Persist user message to DB
     * 5. Upload images; legacy queues them, session authority returns refs for this turn
     * 6. For each file → await `file.attach` (requires session_id), collect @file: refs
     * 7. Send `prompt.submit` with text + @file: refs and any authority image refs
     */
    fun dismissPromptSuggestion() {
        if (_uiState.value.promptSuggestion != null) {
            _uiState.update { it.copy(promptSuggestion = null) }
        }
    }

    fun setReplyToMessage(message: ChatMessage) {
        val excerpt = message.content.trim()
        if (excerpt.isEmpty()) return
        val author = if (message.role == MessageRole.ASSISTANT) "assistant" else "user"
        val target =
            com.m57.hermescontrol.data.model
                .ReplyToTarget(
                    author = author,
                    excerpt = excerpt,
                    messageId = message.restId ?: message.id,
                    rowId = message.serverRowId,
                ).normalized() ?: return
        _uiState.update { it.copy(replyTarget = target) }
    }

    fun clearReplyTarget() {
        if (_uiState.value.replyTarget != null) {
            _uiState.update { it.copy(replyTarget = null) }
        }
    }

    fun sendMessage(
        text: String,
        modeOverride: BusySendMode? = null,
    ): Boolean {
        if (!canSubmitMessage()) return false
        if (text.isBlank() && _uiState.value.pendingAttachments.isEmpty()) return false
        dismissPromptSuggestion()

        val trimmed = text.trim()
        if (trimmed.startsWith("/", ignoreCase = true)) {
            // Issue #589: a bare "/model" (no argument) opens the picker instead
            // of requiring the user to hand-type the provider/model.
            if (modelSwitchDelegate.isModelPickerCommand(trimmed)) {
                openModelPicker()
                return true
            }
            // A command that needs a session creates the draft's session first. Local commands do not.
            if (slashNeedsSession(trimmed)) {
                runWithSession { handleSlashCommand(trimmed) }
            } else {
                handleSlashCommand(trimmed)
            }
            return true
        }

        val attachments = _uiState.value.pendingAttachments.toList()
        val submissionKey =
            listOf(_uiState.value.currentSessionId, text, attachments.joinToString { it.uri }).joinToString("\u001f")
        val now = System.nanoTime()
        if (submissionKey == lastSubmissionKey && now - lastSubmissionAt < 500_000_000L) return false

        recordPromptHistory(trimmed)
        val wasStreaming = mainTurnBusy
        val clickedMainTurnEpoch = mainTurnEpoch
        val hasOutstandingDelivery =
            sendStore.all().any {
                it.scope == sendScope() &&
                    it.sessionId == _uiState.value.currentSessionId &&
                    it.state == PendingSendState.SENDING
            } ||
                hasPendingSendReservation(sendScope(), _uiState.value.currentSessionId)
        val busy = wasStreaming || hasOutstandingDelivery || replyPaused
        val selectedMode = modeOverride ?: _uiState.value.busySendMode
        val mode =
            when {
                // The paused reply continues by itself: a send waits in the local queue, never steers or interrupts it.
                replyPaused -> {
                    BusySendMode.QUEUE
                }

                // A turn may end before reading a correction. Keep files for a separate prompt.
                wasStreaming && attachments.isNotEmpty() && selectedMode != BusySendMode.INTERRUPT -> {
                    BusySendMode.QUEUE
                }

                selectedMode == BusySendMode.INTERRUPT && !wasStreaming && hasOutstandingDelivery -> {
                    BusySendMode.QUEUE
                }

                busy &&
                    selectedMode != BusySendMode.INTERRUPT &&
                    !wasStreaming -> {
                    BusySendMode.QUEUE
                }

                else -> {
                    selectedMode
                }
            }

        val replyTo = _uiState.value.replyTarget?.normalized()
        val userMessage =
            ChatMessage(
                role = MessageRole.USER,
                content = text,
                attachments = if (attachments.isNotEmpty()) attachments else null,
                tokenCount = TokenEstimator.estimate(text).takeIf { it > 0 },
                messageProvenance = MessageProvenance.LOCAL_PENDING,
                replyTo = replyTo,
            )

        val storageSessionId = _uiState.value.currentSessionId
        val agentSessionId = runtimeSessionId
        val scope = sendScope()
        val createdAt = nextPendingSendCreatedAt()
        if (storageSessionId != null &&
            agentSessionId != null &&
            (attachments.isNotEmpty() || hasPendingSendReservation(scope, storageSessionId))
        ) {
            val generation = sessionGeneration
            val pending =
                PendingSend(
                    id = userMessage.id,
                    scope = scope,
                    sessionId = storageSessionId,
                    text = text,
                    attachments = attachments,
                    mode = mode,
                    state =
                        if (busy && mode == BusySendMode.QUEUE) {
                            PendingSendState.QUEUED
                        } else {
                            PendingSendState.SENDING
                        },
                    createdAt = createdAt,
                )
            lastSubmissionKey = submissionKey
            lastSubmissionAt = now
            clearAttachments()
            clearReplyTarget()
            enqueuePendingSendReservation(
                PendingSendReservation(
                    pending = pending,
                    userMessage = userMessage,
                    wasStreaming = wasStreaming,
                    storageSessionId = storageSessionId,
                    agentSessionId = agentSessionId,
                    scope = scope,
                    generation = generation,
                    mainTurnEpoch = clickedMainTurnEpoch,
                ),
            )
            return true
        }
        if (storageSessionId != null && agentSessionId != null && busy && mode == BusySendMode.QUEUE) {
            try {
                sendStore.put(
                    PendingSend(
                        id = userMessage.id,
                        scope = scope,
                        sessionId = storageSessionId,
                        text = text,
                        attachments = attachments,
                        mode = mode,
                        createdAt = createdAt,
                        state =
                            if (busy && mode == BusySendMode.QUEUE) {
                                PendingSendState.QUEUED
                            } else {
                                PendingSendState.SENDING
                            },
                    ),
                )
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Could not save message for delivery") }
                return false
            }
        }
        lastSubmissionKey = submissionKey
        lastSubmissionAt = now
        clearAttachments()
        clearReplyTarget()

        _uiState.update { state ->
            state.copy(
                messages = state.messages + userMessage,
                isSending = true,
            )
        }
        publishPendingSends()

        if (storageSessionId == null || agentSessionId == null) {
            // Issue #969: Session creation is still in-flight. Hold the prompt
            // so it is dispatched automatically the moment SESSION_CREATE lands.
            pendingInitialPrompt =
                PendingPrompt(text, attachments, wasStreaming, userMessage, createdAt, clickedMainTurnEpoch)
            publishPendingSends()
            // This is the first message of a draft: create the session now.
            mintDraftSession()
            return true
        }

        if (busy && mode == BusySendMode.QUEUE) {
            queuedStagingIds.add(userMessage.id)
            viewModelScope.launch(ioDispatcher) {
                try {
                    stageQueuedAttachments(sendStore.all().first { it.id == userMessage.id })
                    repo.persistMessage(userMessage, storageSessionId)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    failOutgoingBeforeSubmit(userMessage.id, "Could not retain queued attachment")
                } finally {
                    queuedStagingIds.remove(userMessage.id)
                    drainPendingQueue()
                }
            }
            return true
        }

        if (wasStreaming && mode == BusySendMode.INTERRUPT) {
            val owner = captureSendOwner(storageSessionId, agentSessionId, scope, sessionGeneration)
            val interruptedTurnEpoch = mainTurnEpoch
            val receipt =
                PendingSend(
                    id = userMessage.id,
                    scope = scope,
                    sessionId = storageSessionId,
                    text = text,
                    attachments = attachments,
                    mode = mode,
                    state = PendingSendState.SENDING,
                    createdAt = createdAt,
                )
            viewModelScope.launch {
                commitReceiptAndEnqueue(owner, receipt, null, deleteSnapshotOnRollback = false) {
                    wsClient.send(
                        RpcMethods.SESSION_INTERRUPT,
                        SessionInterruptParams(owner.agentSessionId),
                        onSent = { id -> trackHardInterrupt(id, userMessage.id, owner, interruptedTurnEpoch) },
                    )
                }
            }
            return true
        }

        dispatchPrompt(
            text = text,
            attachments = attachments,
            wasStreaming = wasStreaming,
            storageSessionId = storageSessionId,
            agentSessionId = agentSessionId,
            userMessage = userMessage,
            mode = if (wasStreaming) mode else BusySendMode.CORRECT,
            owner = captureSendOwner(storageSessionId, agentSessionId, scope),
            pendingReceipt =
                PendingSend(
                    id = userMessage.id,
                    scope = scope,
                    sessionId = storageSessionId,
                    text = text,
                    attachments = attachments,
                    mode = if (wasStreaming) mode else BusySendMode.CORRECT,
                    state = PendingSendState.SENDING,
                    createdAt = createdAt,
                ),
        )
        return true
    }

    /** True while a voice-note transcription owns the mic-to-send pipeline. */
    private var voiceNoteTranscriptionInFlight = false

    /**
     * Transcribe a recorded voice note through the dashboard's server-side
     * STT relay (`POST /api/audio/transcribe` — the desktop client's voice
     * path) and submit the transcript as the next message. The profile's
     * configured STT provider answers, not the phone's on-device recognizer.
     *
     * The recording belongs to the session that was active when it was taken:
     * transcription takes long enough for the socket, the profile, or the user
     * to move on, so a transcript that can no longer land in that session or
     * connection/profile scope is preserved in the composer instead of being
     * dropped. Only one
     * transcription runs at a time — [voiceNoteTranscriptionInFlight] keeps
     * every branch below single-flight (review, PR #1250).
     */
    fun sendVoiceNote(file: File) {
        if (voiceNoteTranscriptionInFlight) {
            file.delete()
            return
        }
        if (!canSubmitMessage()) {
            file.delete()
            _uiState.update { it.copy(errorMessage = VOICE_NOTE_OFFLINE_MESSAGE) }
            return
        }
        val recordedSessionId = _uiState.value.currentSessionId
        val recordedRuntimeSessionId = runtimeSessionId
        // The recording also belongs to the connection/profile scope it was
        // taken on: both session IDs can still be null/null across a scope
        // switch while a replacement session create is pending, so the data
        // scope is the deciding identity for that window (review, PR #1250).
        val recordedDataScope = AuthManager.currentDataScope()
        voiceNoteTranscriptionInFlight = true
        viewModelScope.launch {
            _uiState.update { it.copy(isTranscribingVoiceNote = true) }
            try {
                val result =
                    withContext(ioDispatcher) {
                        try {
                            voiceNoteRepository.transcribe(file)
                        } finally {
                            file.delete()
                        }
                    }
                when (result) {
                    is NetworkResult.Success -> {
                        val transcript = result.data.trim()
                        if (transcript.isEmpty()) {
                            _uiState.update { it.copy(errorMessage = VOICE_NOTE_EMPTY_MESSAGE) }
                        } else {
                            deliverVoiceTranscript(
                                transcript = transcript,
                                recordedSessionId = recordedSessionId,
                                recordedRuntimeSessionId = recordedRuntimeSessionId,
                                recordedDataScope = recordedDataScope,
                            )
                        }
                    }

                    is NetworkResult.Failure -> {
                        Log.w(TAG, "Voice note transcription failed: ${result.error.message}")
                        _uiState.update {
                            it.copy(errorMessage = "$VOICE_NOTE_FAILED_MESSAGE: ${result.error.message}")
                        }
                    }
                }
            } finally {
                // Always release the single-flight flag and the composer's
                // transcription state, even if a branch above throws.
                voiceNoteTranscriptionInFlight = false
                _uiState.update { it.copy(isTranscribingVoiceNote = false) }
            }
        }
    }

    /**
     * Submits a transcribed voice note, or keeps the transcript in the input
     * field when it can no longer land where it was recorded. The recording
     * file is already deleted by now, so a rejected send restores the text
     * instead of losing it.
     */
    private fun deliverVoiceTranscript(
        transcript: String,
        recordedSessionId: String?,
        recordedRuntimeSessionId: String?,
        recordedDataScope: DataScope?,
    ) {
        val sessionChanged =
            _uiState.value.currentSessionId != recordedSessionId ||
                runtimeSessionId != recordedRuntimeSessionId
        // A connection/profile switch can leave the session IDs null on both
        // sides of the recording (a replacement session create may still be
        // pending), so the data scope is the ownership check that catches
        // that move (review, PR #1250).
        val scopeChanged = AuthManager.currentDataScope() != recordedDataScope
        if (sessionChanged || scopeChanged || !sendMessage(transcript)) {
            _uiState.update {
                it.copy(
                    composerTextToRestore = transcript,
                    errorMessage = VOICE_NOTE_UNSENT_MESSAGE,
                )
            }
        }
    }

    /** `message.complete` `paused`: hold sends in the local queue until the continuation completes (or the cap passes). */
    private fun pauseReply() {
        replyPaused = true
        armReplyPauseCap()
    }

    /** The continuation's `message.start` arrived: drop "Continuing…", keep holding sends until it completes. */
    private fun continueReplyPause() {
        removeContinuingNotice(restoreStopped = false)
        armReplyPauseCap()
    }

    private fun armReplyPauseCap() {
        replyPauseJob?.cancel()
        val generation = sessionGeneration
        replyPauseJob =
            viewModelScope.launch {
                delay(REPLY_PAUSE_CAP_MS)
                if (generation == sessionGeneration && replyPaused) {
                    endReplyPause(continued = false)
                    refreshSendReceipts()
                }
            }
    }

    /**
     * End the pause. [continued] false (cap passed, or Stop) means the reply never went on: its notice reads as
     * stopped again. Queued sends then go as their own turn.
     */
    private fun endReplyPause(
        continued: Boolean,
        drain: Boolean = true,
    ) {
        replyPauseJob?.cancel()
        replyPauseJob = null
        replyPaused = false
        removeContinuingNotice(restoreStopped = !continued)
        if (drain) drainPendingQueue()
    }

    private fun removeContinuingNotice(restoreStopped: Boolean) {
        _uiState.update { state ->
            if (state.messages.none { it.role == MessageRole.SYSTEM && it.content == GatewayNotice.CONTINUING }) {
                state
            } else {
                state.copy(
                    messages =
                        state.messages.mapNotNull {
                            if (it.role == MessageRole.SYSTEM && it.content == GatewayNotice.CONTINUING) {
                                if (restoreStopped) {
                                    it.copy(
                                        content = GatewayNotice.OPERATION_INTERRUPTED_TEXT,
                                    )
                                } else {
                                    null
                                }
                            } else {
                                it
                            }
                        },
                )
            }
        }
    }

    private fun canSubmitMessage(): Boolean =
        !_uiState.value.isReadOnlyTranscript &&
            _uiState.value.pendingReasoningLevel == null &&
            wsClient.connectionStatus.value == ConnectionStatus.CONNECTED &&
            (
                (_uiState.value.isSessionReady && runtimeSessionId != null) ||
                    // Draft: sending the first message creates the session (see sendMessage).
                    (draftSession && pendingInitialPrompt == null) ||
                    (
                        _uiState.value.currentSessionId == null &&
                            pendingInitialPrompt == null &&
                            idToMethod.any { (id, method) ->
                                method == WsMethods.SESSION_CREATE &&
                                    sessionRequestById[id]?.let { !isStaleSessionRequest(it) } == true
                            }
                    )
            )

    private fun dispatchPrompt(
        text: String,
        attachments: List<Attachment>,
        // What a refused send gives back to the composer: the picked files, not private snapshots.
        composerAttachments: List<Attachment> = attachments,
        wasStreaming: Boolean,
        storageSessionId: String,
        agentSessionId: String,
        userMessage: ChatMessage? = null,
        mode: BusySendMode = BusySendMode.CORRECT,
        queued: Boolean = false,
        owner: SendOwner = captureSendOwner(storageSessionId, agentSessionId),
        pendingReceipt: PendingSend? = null,
        rollbackReceipt: PendingSend? = null,
        deleteSnapshotOnRollback: Boolean = false,
        outboundAlreadyStarted: Boolean = false,
        onSubmitted: (() -> Unit)? = null,
    ): Job {
        val dispatchGeneration = owner.generation
        AuthManager.setLastOpenedSessionId(storageSessionId)
        val msgToPersist =
            userMessage ?: ChatMessage(
                role = MessageRole.USER,
                content = text,
                attachments = if (attachments.isNotEmpty()) attachments else null,
                tokenCount = TokenEstimator.estimate(text).takeIf { it > 0 },
                messageProvenance = MessageProvenance.LOCAL_PENDING,
            )
        val isCorrection = wasStreaming && mode != BusySendMode.QUEUE && mode != BusySendMode.INTERRUPT && !queued
        val receipt =
            pendingReceipt
                ?: sendStore.all().firstOrNull { it.id == msgToPersist.id }?.copy(state = PendingSendState.SENDING)
                ?: PendingSend(
                    id = msgToPersist.id,
                    scope = owner.scope,
                    sessionId = owner.storageSessionId,
                    text = text,
                    attachments = attachments,
                    mode = mode,
                    state = PendingSendState.SENDING,
                )

        // A correction's answer names its row; another message may have the same words.
        val attemptedReceipt =
            if (isCorrection && wsClient.sessionAuthority) receipt.copy(requiresExactReconciliation = true) else receipt

        // PR #1254: callers draining FIFO work retain ownership until preparation/enqueue ends.
        return viewModelScope.launch(ioDispatcher) {
            val accepted = AcceptedAttachments()
            val fileRefs = accepted.fileRefs
            val imageRefs = accepted.imageRefs
            val hasNativeMedia = attachments.any { it.isImage || it.isAudio || it.isVideo }
            // The session authority has no media.attach: images, audio and video all travel as prompt attachments.
            val authorityMedia = hasNativeMedia && wsClient.sessionAuthority
            val preparedAttachments = mutableListOf<PreparedAttachment>()
            var receiptCommitted = outboundAlreadyStarted
            var outboundStarted = outboundAlreadyStarted
            var submitted = false

            suspend fun <T> enqueueOwned(action: () -> T): T? {
                val value =
                    if (!receiptCommitted) {
                        commitReceiptAndEnqueue(
                            owner,
                            attemptedReceipt,
                            rollbackReceipt,
                            deleteSnapshotOnRollback,
                            action,
                        )
                    } else {
                        withCurrentSendOwner(owner, action)
                    }
                if (value == null) {
                    if (outboundStarted) {
                        sendStore.update(msgToPersist.id) { it.copy(state = PendingSendState.UNKNOWN) }
                        publishPendingSends()
                    }
                    return null
                }
                receiptCommitted = true
                outboundStarted = true
                return value
            }

            try {
                for (attachment in attachments) {
                    when (val result = prepareAttachment(attachment)) {
                        is PrepareAttachmentResult.Success -> {
                            preparedAttachments += result.prepared
                        }

                        is PrepareAttachmentResult.TooLarge -> {
                            if (!outboundStarted) {
                                restoreKnownUnsentReceipt(
                                    attemptedReceipt,
                                    rollbackReceipt,
                                    deleteSnapshotOnRollback,
                                )
                            }
                            if (!outboundStarted && rollbackReceipt != null) {
                                withCurrentSendOwner(owner) {
                                    removeUnconfirmedBubble(msgToPersist.id)
                                    _uiState.update { it.copy(errorMessage = result.message) }
                                }
                            } else {
                                rejectOversizedAttachment(
                                    attachment,
                                    result.message,
                                    composerAttachments,
                                    msgToPersist,
                                    wasStreaming,
                                    dispatchGeneration,
                                )
                            }
                            return@launch
                        }

                        is PrepareAttachmentResult.Unreadable -> {
                            if (!outboundStarted) {
                                restoreKnownUnsentReceipt(
                                    attemptedReceipt,
                                    rollbackReceipt,
                                    deleteSnapshotOnRollback,
                                )
                            }
                            if (!outboundStarted && rollbackReceipt != null) {
                                withCurrentSendOwner(owner) {
                                    removeUnconfirmedBubble(msgToPersist.id)
                                    _uiState.update {
                                        it.copy(
                                            errorMessage = result.message,
                                            isAgentTyping = mainTurnBusy,
                                        )
                                    }
                                }
                            } else {
                                failOutgoingBeforeSubmit(
                                    msgToPersist.id,
                                    result.message,
                                    dispatchGeneration,
                                )
                            }
                            return@launch
                        }
                    }
                }

                if (withCurrentSendOwner(owner) { true } != true) {
                    if (!outboundStarted) {
                        restoreKnownUnsentReceipt(
                            attemptedReceipt,
                            rollbackReceipt,
                            deleteSnapshotOnRollback,
                        )
                    }
                    return@launch
                }
                try {
                    repo.persistMessage(msgToPersist, owner.storageSessionId)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e(TAG, "Failed to persist outgoing message", e)
                    if (outboundStarted) {
                        sendStore.update(msgToPersist.id) { it.copy(state = PendingSendState.UNKNOWN) }
                    } else {
                        restoreKnownUnsentReceipt(attemptedReceipt, rollbackReceipt, deleteSnapshotOnRollback)
                    }
                    if (isCurrentSendContext(owner)) {
                        _uiState.update { state ->
                            state.copy(
                                messages = state.messages.filterNot { it.id == msgToPersist.id },
                                pendingAttachments = attachments + state.pendingAttachments,
                                composerTextToRestore = msgToPersist.content,
                                errorMessage = "Failed to save message",
                                isAgentTyping = wasStreaming,
                            )
                        }
                    }
                    return@launch
                }

                // Legacy media belongs to the next prompt, including when a spoken turn has no attachments.
                if (hasNativeMedia && !authorityMedia) legacyPromptOrder.lock(accepted)
                for (prepared in preparedAttachments) {
                    try {
                        val attached =
                            attachToSession(
                                prepared = prepared,
                                sessionId = owner.agentSessionId,
                                authorityMedia = authorityMedia,
                                accepted = accepted,
                                request = { action -> enqueueOwned(action) },
                            )
                        if (!attached) return@launch
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.e(TAG, "Failed to upload attachment ${prepared.attachment.name}", e)
                        failOutgoingBeforeSubmit(
                            msgToPersist.id,
                            "Upload failed: ${prepared.attachment.name}",
                            dispatchGeneration,
                        )
                        return@launch
                    }
                }

                val fullText =
                    if (fileRefs.isEmpty()) {
                        text
                    } else {
                        fileRefs.joinToString("\n") +
                            if (text.isNotBlank()) "\n\n$text" else ""
                    }
                if (isCurrentSendContext(owner)) {
                    ActiveSessionHolder.set(
                        owner.agentSessionId,
                        owner.storageSessionId,
                    )
                }
                captureTurnUsageBaselineIfNeeded()
                if (isCorrection) {
                    val sent =
                        if (mode == BusySendMode.GUIDE) {
                            enqueueOwned {
                                wsClient.send(
                                    RpcMethods.SESSION_STEER,
                                    SessionCorrectionParams(owner.agentSessionId, fullText),
                                    onSent = { id ->
                                        trackOutgoingRequest(
                                            id,
                                            msgToPersist.id,
                                            WsMethods.SESSION_STEER,
                                            dispatchGeneration,
                                            owner.storageSessionId,
                                        )
                                    },
                                )
                            }
                        } else {
                            enqueueOwned {
                                wsClient.sendRedirect(
                                    owner.agentSessionId,
                                    fullText,
                                    onSent = { id ->
                                        trackOutgoingRequest(
                                            id,
                                            msgToPersist.id,
                                            WsMethods.SESSION_REDIRECT,
                                            dispatchGeneration,
                                            owner.storageSessionId,
                                        )
                                    },
                                )
                            }
                        }
                    if (sent == null) return@launch
                } else {
                    if (!queued) prepareTurnCorrelation(owner.storageSessionId)
                    if (!legacyPromptOrder.holdsLock(accepted)) legacyPromptOrder.lock(accepted)
                    val sent =
                        enqueueOwned {
                            if (hasNativeMedia && authorityMedia != wsClient.sessionAuthority) {
                                // Don't submit a text-only turn if the socket changed routes after staging.
                                failOutgoingBeforeSubmit(
                                    msgToPersist.id,
                                    getApplication<Application>().getString(R.string.chat_pending_rejected),
                                    dispatchGeneration,
                                )
                                return@enqueueOwned false
                            }
                            val onSent: (String) -> Unit = { id ->
                                submitted = true
                                trackOutgoingRequest(
                                    id,
                                    msgToPersist.id,
                                    WsMethods.PROMPT_SUBMIT,
                                    dispatchGeneration,
                                    owner.storageSessionId,
                                )
                            }
                            if (imageRefs.isEmpty()) {
                                if (wsClient.sessionAuthority) {
                                    wsClient.sendMessage(
                                        owner.agentSessionId,
                                        fullText,
                                        onSent,
                                        queued,
                                        msgToPersist.id,
                                        replyTo = userMessage?.replyTo,
                                    )
                                } else {
                                    wsClient.sendMessage(
                                        owner.agentSessionId,
                                        fullText,
                                        onSent,
                                        queued,
                                        replyTo = userMessage?.replyTo,
                                    )
                                }
                            } else {
                                wsClient.sendMessageWithImages(
                                    owner.agentSessionId,
                                    fullText,
                                    imageRefs,
                                    onSent,
                                    queued,
                                    msgToPersist.id,
                                    replyTo = userMessage?.replyTo,
                                )
                            }
                            accepted.queuedPaths.clear()
                            true
                        }
                    if (sent != true) return@launch
                }
                if (onSubmitted != null) {
                    withCurrentSendOwner(owner) {
                        if (submitted) {
                            onSubmitted()
                        } else {
                            failOutgoingBeforeSubmit(
                                msgToPersist.id,
                                getApplication<Application>().getString(R.string.chat_pending_rejected),
                                dispatchGeneration,
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                if (onSubmitted == null || submitted || e is CancellationException) throw e
                Log.e(TAG, "Failed to queue recovered message", e)
                withCurrentSendOwner(owner) {
                    // A failed outbox write must not hide the failure or retire the source receipt.
                    runCatching { markPendingSend(msgToPersist.id, PendingSendState.REJECTED) }
                    if (isCurrentSendContext(owner)) {
                        removeUnconfirmedBubble(msgToPersist.id)
                        _uiState.update {
                            it.copy(
                                errorMessage = getApplication<Application>().getString(R.string.chat_pending_rejected),
                                isAgentTyping = mainTurnBusy,
                            )
                        }
                    }
                }
            } finally {
                try {
                    if (accepted.queuedPaths.isNotEmpty() && isCurrentSendContext(owner)) {
                        takeBackFromSession(owner.agentSessionId, accepted)
                    }
                } finally {
                    if (legacyPromptOrder.holdsLock(accepted)) legacyPromptOrder.unlock(accepted)
                    releasePrepared(preparedAttachments, accepted.keptStagingPaths)
                }
            }
        }
    }

    private fun releasePrepared(
        prepared: List<PreparedAttachment>,
        keptStagingPaths: Set<String>,
    ) = prepared.forEach { item ->
        item.encodedFile?.delete()
        item.staged
            ?.cleanupPath
            ?.takeUnless { it in keptStagingPaths }
            ?.let(::discardStagedAttachment)
    }

    /**
     * Hands one prepared attachment to the gateway session and notes in [accepted] how the next prompt names it.
     * [request] enqueues an RPC, or returns null when the send lost its owner; then this returns false. Throws when
     * the gateway does not take the attachment.
     */
    private suspend fun attachToSession(
        prepared: PreparedAttachment,
        sessionId: String,
        authorityMedia: Boolean,
        accepted: AcceptedAttachments,
        request: AttachmentRequest,
    ): Boolean {
        val attachment = prepared.attachment
        val staged = prepared.staged
        val dataUrl =
            prepared.encodedFile?.let {
                "data:${attachment.mimeType};base64,${it.readText(
                    Charsets.US_ASCII,
                )}"
            }
        val isClip = (attachment.isAudio || attachment.isVideo) && staged?.cleanupPath == null
        if (attachment.isImage || isClip) {
            if (staged != null && authorityMedia) {
                acceptPromptMedia(attachment, staged.path, staged.mimeType, accepted)
                return true
            }
            try {
                val deferred = request { uploadMedia(sessionId, prepared, dataUrl) } ?: return false
                val reply = attachReply(deferred.await())
                if (reply?.get("attached") != true) error("Media attachment was not accepted")
                val path = reply["path"] as? String ?: staged?.path
                if (authorityMedia) {
                    acceptPromptMedia(attachment, path, reply["mime"] as? String, accepted)
                } else {
                    accepted.queuedPaths += path
                }
                return true
            } catch (e: HermesWsClient.HermesRpcException) {
                // Older gateways accept clips only as files. Never retry an ambiguous upload.
                if (!isClip || e.code != -32601) throw e
            }
        }
        return attachFile(sessionId, prepared, dataUrl, accepted, request)
    }

    private fun acceptPromptMedia(
        attachment: Attachment,
        path: String?,
        mime: String?,
        accepted: AcceptedAttachments,
    ) {
        val fallback = mime?.takeIf { it.isNotBlank() } ?: attachment.mimeType
        // #2226: the session authority names clips in the prompt, just like images.
        accepted.imageRefs += requireImageRef(path, if (attachment.isImage) mime else fallback)
    }

    private fun uploadMedia(
        sessionId: String,
        prepared: PreparedAttachment,
        dataUrl: String?,
    ): CompletableDeferred<Any?> {
        val item = prepared.attachment
        val staged = prepared.staged
        return when {
            staged != null && item.isImage -> {
                wsClient.requestTyped(RpcMethods.IMAGE_ATTACH, ImageAttachParams(sessionId, staged.path))
            }

            staged != null -> {
                wsClient.requestTyped(RpcMethods.MEDIA_ATTACH, MediaAttachParams(sessionId, staged.path))
            }

            item.isImage -> {
                wsClient.requestTyped(
                    RpcMethods.IMAGE_ATTACH_BYTES,
                    ImageAttachBytesParams(sessionId, dataUrl, item.name, item.fileExtension),
                )
            }

            else -> {
                wsClient.requestTyped(
                    RpcMethods.MEDIA_ATTACH_BYTES,
                    MediaAttachBytesParams(sessionId, dataUrl, item.name, item.fileExtension),
                )
            }
        }
    }

    private suspend fun attachFile(
        sessionId: String,
        prepared: PreparedAttachment,
        dataUrl: String?,
        accepted: AcceptedAttachments,
        request: AttachmentRequest,
    ): Boolean {
        val staged = prepared.staged
        val params =
            FileAttachParams(sessionId, path = staged?.path, dataUrl = dataUrl, name = prepared.attachment.name)
        val deferred = request { wsClient.requestTyped(RpcMethods.FILE_ATTACH, params) } ?: return false
        val reply = attachReply(deferred.await())
        val refText = reply?.get("ref_text") as? String
        if (refText.isNullOrBlank()) error("File attachment was not accepted")
        accepted.fileRefs.add(refText)
        // Inside the session workspace the gateway references the staged file in place.
        if (reply["uploaded"] == false) staged?.cleanupPath?.let(accepted.keptStagingPaths::add)
        return true
    }

    private fun attachReply(response: Any?): Map<*, *>? =
        (if (response is JsonElement) response.toAny() else response) as? Map<*, *>

    /**
     * Arms the reply-notification turn boundary for a prompt about to be
     * submitted. Best-effort by design: sending chat never depends on REST
     * health, so a failed read only makes this turn's reply notification
     * uncorrelatable — it stays active instead of being dismissed by a guess.
     */
    private suspend fun prepareTurnCorrelation(storageSessionId: String?) {
        if (storageSessionId.isNullOrBlank()) return
        captureTurnBoundary(scopeId = correlationScopeId(), sessionId = storageSessionId)
    }

    private fun captureTurnUsageBaselineIfNeeded() {
        if (_streamingState.value.turnUsageBaselineCaptured) return
        _streamingState.update {
            if (it.turnUsageBaselineCaptured) {
                it
            } else {
                it.copy(
                    turnUsageBaseline = _uiState.value.sessionUsage,
                    turnUsageBaselineCaptured = true,
                )
            }
        }
    }

    private fun requireImageRef(
        path: String?,
        mime: String?,
    ): PromptImageRef {
        require(!path.isNullOrBlank() && !mime.isNullOrBlank()) { "Gateway returned no image path or MIME type" }
        return PromptImageRef(path, mime)
    }

    /**
     * Snapshot one URI for the inline frame, or stage it on the gateway over HTTP when it is
     * larger than a frame can carry. The gateway alone decides how large is too large.
     */
    private suspend fun prepareAttachment(attachment: Attachment): PrepareAttachmentResult {
        var encodedFile: File? = null
        var photo: PreparedPhoto? = null
        return try {
            val context = getApplication<Application>()
            val uri = Uri.parse(attachment.uri)
            if (!attachment.sendOriginal && attachment.canOptimizePhoto()) {
                photo =
                    try {
                        preparePhotoUpload(attachment, context.cacheDir) {
                            context.contentResolver.openInputStream(uri)
                        }
                            ?: return unreadableAttachment(attachment)
                    } catch (_: PhotoSourceTooLarge) {
                        // Too large to optimize on the phone: send the original and let the gateway decide.
                        null
                    }
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val prepared = photo?.attachment ?: attachment
            val open: () -> java.io.InputStream? = {
                photo?.file?.inputStream() ?: context.contentResolver.openInputStream(uri)
            }
            encodedFile = File.createTempFile("chat-attachment-", ".b64", context.cacheDir)
            val result =
                open()?.use { input ->
                    encodedFile.outputStream().buffered().use { output ->
                        encodeAttachmentBase64(input, output)
                    }
                } ?: return unreadableAttachment(attachment).also { encodedFile.delete() }

            when (result) {
                AttachmentSizeResult.WITHIN_LIMIT -> {
                    PrepareAttachmentResult.Success(PreparedAttachment(prepared, encodedFile))
                }

                AttachmentSizeResult.TOO_LARGE -> {
                    encodedFile.delete()
                    stageOnGateway(prepared, open)
                }
            }
        } catch (e: Exception) {
            encodedFile?.delete()
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.e(TAG, "Failed to prepare attachment: ${e.message}", e)
            unreadableAttachment(attachment)
        } finally {
            photo?.file?.delete()
        }
    }

    private suspend fun stageOnGateway(
        attachment: Attachment,
        open: () -> java.io.InputStream?,
    ): PrepareAttachmentResult =
        when (val staged = attachmentStager.stage(attachment, open)) {
            is GatewayStageResult.Staged -> {
                PrepareAttachmentResult.Success(PreparedAttachment(attachment, null, staged.staged))
            }

            is GatewayStageResult.TooLarge -> {
                PrepareAttachmentResult.TooLarge("Attachment too large: ${attachment.name} (${staged.detail})")
            }

            // An older gateway without the upload routes: only the inline frame remains.
            GatewayStageResult.Unsupported -> {
                PrepareAttachmentResult.TooLarge("Attachment too large: ${attachment.name} (maximum 10 MB)")
            }

            is GatewayStageResult.Failed -> {
                PrepareAttachmentResult.Unreadable("Upload failed: ${attachment.name} (${staged.message})")
            }
        }

    private fun unreadableAttachment(attachment: Attachment) =
        PrepareAttachmentResult.Unreadable("Attachment unavailable: ${attachment.name}")

    private fun discardStagedAttachment(path: String) {
        // The send may already be cancelled; cleanup is best-effort and must not inherit that.
        viewModelScope.launch(ioDispatcher + NonCancellable) { attachmentStager.discard(path) }
    }

    private fun rejectOversizedAttachment(
        attachment: Attachment,
        message: String,
        attachments: List<Attachment>,
        chatMessage: ChatMessage,
        wasStreaming: Boolean,
        generation: Long,
    ) {
        Log.w(TAG, "Rejecting oversized attachment: ${attachment.name}")
        if (generation != sessionGeneration) return
        removePendingSend(chatMessage.id)
        _uiState.update { state ->
            state.copy(
                messages = state.messages.filterNot { it.id == chatMessage.id },
                pendingAttachments = attachments + state.pendingAttachments,
                composerTextToRestore = chatMessage.content,
                errorMessage = message,
                isAgentTyping = wasStreaming,
            )
        }
    }

    // ── Attachment management ─────────────────────────────────────────────

    /**
     * Add a picked file as a pending attachment.
     * [uri] should be a content:// URI string; the ViewModel will read
     * the content and encode it for sending.
     */
    fun addAttachment(
        uri: String,
        name: String,
        mimeType: String,
        size: Long,
    ) = attachmentsDelegate.addAttachment(uri, name, mimeType, size)

    fun addAttachments(attachments: List<Attachment>) = attachmentsDelegate.addAttachments(attachments)

    fun setAttachmentSendOriginal(
        index: Int,
        sendOriginal: Boolean,
    ) = attachmentsDelegate.setSendOriginal(index, sendOriginal)

    /** Clipboard reads are asynchronous: bind them to this exact session generation and server. */
    internal fun captureAttachmentTarget(): ChatAttachmentTarget? {
        val state = _uiState.value
        // A draft has no session id yet. Its own generation still stops a late image from landing in another chat.
        val sessionId = state.currentSessionId
        if (sessionId == null && !draftSession) return null
        // Connection status is combined into public uiState, not written to _uiState.
        if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED ||
            !(state.isSessionReady || draftSession) || _timelineState.value.isHistorical
        ) {
            return null
        }
        return ChatAttachmentTarget(
            sessionId = sessionId,
            generation = sessionGeneration,
            baseUrl = AuthManager.getBaseUrl(),
            connectionProfileId = AuthManager.getSelectedProfileId(),
            agentProfileId = AuthManager.activeProfileId.value,
        )
    }

    internal fun addPastedAttachments(
        target: ChatAttachmentTarget,
        attachments: List<Attachment>,
    ): Boolean {
        if (captureAttachmentTarget() != target) return false
        attachmentsDelegate.addAttachments(attachments)
        return true
    }

    fun removeAttachment(index: Int) {
        val uri =
            _uiState.value.pendingAttachments
                .getOrNull(index)
                ?.uri
        attachmentsDelegate.removeAttachment(index)
        // The full app and the panel share this list. A screen picture that leaves it does not stay in the cache.
        if (uri != null && isScreenCapturePath(uri)) {
            discardScreenCaptureUris(getApplication<Application>().cacheDir, listOf(uri))
        }
    }

    /** A screen picture that is no longer on the composer does not stay in the cache. Other files are left alone. */
    private fun discardUnsentScreenCaptures() {
        val uris = _uiState.value.pendingAttachments.map { it.uri }
        if (uris.none(::isScreenCapturePath)) return
        discardScreenCaptureUris(getApplication<Application>().cacheDir, uris)
    }

    fun openAttachment(attachment: Attachment) = mediaDelegate.openAttachment(attachment)

    fun saveAttachment(
        attachment: Attachment,
        destination: android.net.Uri,
    ) = mediaDelegate.saveAttachment(attachment, destination)

    fun clearOpenError() {
        _uiState.update { it.copy(openError = null) }
    }

    fun consumeComposerTextRestore() {
        _uiState.update { it.copy(composerTextToRestore = null) }
    }

    fun gatewayPathFor(attachment: Attachment): String = mediaDelegate.gatewayPathFor(attachment)

    fun clearAttachments() = attachmentsDelegate.clearAttachments()

    private fun handleSlashCommand(command: String) {
        // Classify FIRST (pure logic) — /queue's optimistic bubble must show
        // the queued TEXT (prefix stripped, see QueuePrompt.displayContent) so
        // it matches the server echo and the transcript sync dedupes instead
        // of rendering a duplicate below its answer.
        val result = slashDispatcher.dispatch(command)

        if (result is SlashResult.SideQuestion) {
            handleSideQuestionCommand(result.question)
            return
        }

        val displayContent =
            if (result is SlashResult.QueuePrompt) result.displayContent else command
        val userMsg =
            appendLocalTranscriptEvent(
                message =
                    ChatMessage(
                        role = MessageRole.USER,
                        content = displayContent,
                        tokenCount = TokenEstimator.estimate(displayContent).takeIf { it > 0 },
                        // Follow-up to #1253: stripped /queue text is an unconfirmed prompt,
                        // not a permanently-local command or an ambiguous legacy cache row.
                        messageProvenance =
                            if (result is SlashResult.QueuePrompt && displayContent != command) {
                                MessageProvenance.LOCAL_PENDING
                            } else {
                                MessageProvenance.UNKNOWN
                            },
                    ),
                // Fix #1437 follow-up: an empty /queue is local feedback, not a staged prompt.
                // Only stripped, nonempty queue prompts defer persistence to the send pipeline.
                persist = result !is SlashResult.QueuePrompt || displayContent == command,
            )

        if (result is SlashResult.Undo) {
            handleUndoCommand(result.count)
            return
        }

        // Block desktop/CLI-only + TUI-only commands that don't function on
        // mobile (issue #576, deliverable #3). These are also hidden from the
        // suggestion menu, but a user can still type one — intercept it here
        // (before any RPC fires) with a clear message instead of a doomed call.
        // #1643: commands that can change the agent or server need the owner while a profile lock is on.
        if (!ProfileLock.allowsSlashCommand(command)) {
            addAssistantMessage(
                "${command.split(
                    " ",
                    limit = 2,
                )[0]} is locked on this device. The owner must turn off the profile lock first.",
            )
            return
        }

        val activeCatalog = _uiState.value.commandCatalog
        if (CommandBlocklist.contains(command) || CommandBlocklist.isBlockedByCatalog(command, activeCatalog)) {
            addAssistantMessage(
                "${CommandBlocklist.blockedLabel(command, activeCatalog)} is not supported on mobile",
            )
            return
        }

        // Track per-command usage for the slash-autocomplete ranking (issue
        // #865). Counted here, AFTER the blocklist guard, so commands that
        // can never dispatch don't climb the ranking. Best-effort — a store
        // failure must never block the dispatch itself.
        val commandName = command.split(" ", limit = 2)[0].lowercase()
        viewModelScope.launch {
            slashUsageStore.recordUse(commandName)
        }

        when (result) {
            is SlashResult.Interrupt -> {
                interruptSession()
            }

            is SlashResult.Stop -> {
                stopSessionAndProcesses()
            }

            is SlashResult.NewSession -> {
                val currentTitle = _uiState.value.chatTitle
                val sessionId = _uiState.value.currentSessionId
                val activeScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
                val isCanonicalBotChat =
                    currentTitle.equals("Bot Chat", ignoreCase = true) ||
                        com.m57.hermescontrol.data.session.CanonicalBotChatRegistry.isCanonicalBotChat(
                            activeScope,
                            sessionId,
                            runtimeSessionId,
                        )
                if (isCanonicalBotChat) {
                    // Bot Chat is a canonical forever-conversation — compact instead of creating an orphan
                    if (!sessionId.isNullOrBlank()) {
                        addAssistantMessage(
                            "Bot chats are one continuous conversation — compacting instead. " +
                                "For a throwaway session, create a standard chat.",
                        )
                        dispatchViaRpc("/compact")
                    } else {
                        createNewSession()
                    }
                } else {
                    createNewSession()
                }
            }

            is SlashResult.SessionBranch -> {
                branchSession(command)
            }

            is SlashResult.ModelSwitch -> {
                modelSwitchDelegate.handleModelSwitch(command)
            }

            is SlashResult.ReasoningSwitch -> {
                handleReasoningSlashCommand(result.level)
            }

            is SlashResult.Update -> {
                serverUpdate.openConfirmation()
            }

            is SlashResult.OpenHistory -> {
                // Client-side: open the session history tab so the user can
                // pick a past session to resume (issue #864) — no gateway
                // round-trip (the backend slash worker can't answer /resume).
                _uiState.update { it.copy(openHistoryRequested = true) }
            }

            is SlashResult.QueuePrompt -> {
                handleQueueCommand(command, userMsg)
            }

            is SlashResult.QueueManage -> {
                addAssistantMessage("/queue ${result.verb} is not supported on mobile; use /queue <prompt> to add one")
            }

            is SlashResult.SideQuestion -> {
                handleSideQuestionCommand(result.question)
            }

            is SlashResult.Undo -> {
                handleUndoCommand(result.count)
            }

            is SlashResult.Retry -> {
                performRetry()
            }

            is SlashResult.Steer -> {
                handleSteerCommand(result.text)
            }

            is SlashResult.Background -> {
                handleBackgroundCommand(result.text)
            }

            is SlashResult.ReloadMcp -> {
                handleReloadMcpCommand(confirm = result.confirm, always = result.always)
            }

            is SlashResult.ReloadSkills -> {
                handleReloadSkillsCommand()
            }

            is SlashResult.Rollback -> {
                handleRollbackCommand(result.arg)
            }

            is SlashResult.Agents -> {
                handleAgentsCommand(result.arg)
            }

            is SlashResult.Compress -> {
                compressSession(result.focusTopic)
            }

            is SlashResult.Pet -> {
                handlePetSlashCommand(result.action)
            }

            is SlashResult.Hatch -> {
                _uiState.update { it.copy(openPetCreatePrompt = result.prompt) }
            }

            is SlashResult.RpcDispatch -> {
                dispatchViaRpc(command)
            }
        }
    }

    /**
     * Queue a prompt to run after the current turn (backend contract
     * `prompt.submit` `queued=true` — hermes-agent methods_prompt.py:147,
     * _handle_busy_submit). The gateway then enqueues it as the next turn
     * and NEVER redirects/interrupts the live turn, regardless of
     * `display.busy_input_mode`. Intercepted client-side because the
     * `command.dispatch` `queue` shim only echoes the text back as a plain
     * submit, which loses the queued flag and hijacks the live turn.
     */
    private fun handleQueueCommand(
        command: String,
        userMessage: ChatMessage,
    ) {
        val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
        if (arg.isBlank()) {
            addAssistantMessage("usage: /queue <prompt>")
            return
        }
        val storageId = _uiState.value.currentSessionId ?: return
        val runtimeId = runtimeSessionId ?: return
        val busy =
            mainTurnBusy ||
                sendStore.all().any {
                    it.scope == sendScope() && it.sessionId == storageId && it.state == PendingSendState.SENDING
                }
        try {
            sendStore.put(
                PendingSend(
                    id = userMessage.id,
                    scope = sendScope(),
                    sessionId = storageId,
                    text = arg,
                    mode = BusySendMode.QUEUE,
                    state = if (busy) PendingSendState.QUEUED else PendingSendState.SENDING,
                ),
            )
        } catch (e: Exception) {
            removeUnconfirmedBubble(userMessage.id)
            _uiState.update { it.copy(errorMessage = "Could not save message for delivery") }
            return
        }
        publishPendingSends()
        if (busy) {
            viewModelScope.launch(ioDispatcher) { repo.persistMessage(userMessage, storageId) }
        } else {
            dispatchPrompt(
                text = arg,
                attachments = emptyList(),
                wasStreaming = false,
                storageSessionId = storageId,
                agentSessionId = runtimeId,
                userMessage = userMessage,
                mode = BusySendMode.QUEUE,
                queued = true,
            )
        }
    }

    private fun handleReasoningSlashCommand(arg: String) {
        val sessionId = runtimeSessionId
        if (sessionId.isNullOrBlank()) {
            addAssistantMessage("Reasoning controls require an active session.")
            return
        }

        val parsed = parseReasoningSlashArgs(arg)

        // Bare `/reasoning` is a status query, matching Desktop/TUI semantics.
        if (parsed == null) {
            viewModelScope.launch(ioDispatcher) {
                try {
                    val result =
                        wsClient.call(
                            RpcMethods.CONFIG_GET,
                            ConfigGetParams(key = "reasoning", sessionId = sessionId),
                        )
                    val map = rpcResultMap(result) ?: error("Invalid reasoning config.get response")
                    val value = (map["value"] as? String)?.takeIf { it.isNotBlank() } ?: "unknown"
                    val display = (map["display"] as? String)?.takeIf { it.isNotBlank() } ?: "unknown"
                    addAssistantMessage("reasoning: $value · display $display")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    addAssistantMessage("Could not read reasoning status: ${e.message ?: e.toString()}")
                }
            }
            return
        }

        val value = parsed.value.trim().lowercase()

        // Effort changes use the acknowledged delegate so the composer shows
        // pending state and prompt submission remains gated until config.set
        // succeeds. A global preference may target a future model, so do not
        // reject it based on only the current model's capabilities.
        if (value in REASONING_EFFORT_LEVELS) {
            if (parsed.scopeName != "global") {
                val caps = _uiState.value.currentModelCapabilities
                if (caps?.reasoningSupport == false) {
                    addAssistantMessage("Reasoning is not supported for the current model.")
                    return
                }
                if (value == "none" && caps?.can_disable_reasoning == false) {
                    addAssistantMessage("Reasoning cannot be disabled for this model (always on).")
                    return
                }
            }
            modelSwitchDelegate.setReasoningLevel(
                value,
                scopeName = parsed.scopeName ?: "session",
                enforceCapabilities = parsed.scopeName != "global",
            )
            return
        }

        // Display controls (`show`/`hide`/`full`/`clamp` and backend aliases)
        // and future config.set reasoning values go through the canonical
        // backend parser instead of a client-maintained allowlist. Invalid
        // values therefore surface the real 4002 error instead of being eaten
        // locally. Scope flags are forwarded exactly like Desktop.
        viewModelScope.launch(ioDispatcher) {
            try {
                val params =
                    ConfigSetParams(
                        key = "reasoning",
                        value = parsed.value,
                        sessionId = sessionId,
                        scope = parsed.scopeName,
                    )
                val result = wsClient.call(RpcMethods.CONFIG_SET, params)
                val map = rpcResultMap(result) ?: error("Invalid reasoning config.set response")
                val responseKey = map["key"] as? String
                val responseValue = map["value"] as? String
                if (responseKey != "reasoning" || responseValue.isNullOrBlank()) {
                    error("Invalid reasoning config.set response")
                }
                addAssistantMessage("reasoning: $responseValue")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                addAssistantMessage("Could not change reasoning: ${e.message ?: e.toString()}")
            }
        }
    }

    // ── Side Questions via /btw (issue #1015) ─────────────────────────────

    fun dismissBtw() {
        _uiState.update { it.copy(btwState = null) }
    }

    private fun isInvalidParamsError(
        code: Int?,
        message: String?,
    ): Boolean = code == 4000 || message?.contains("invalid_params", ignoreCase = true) == true

    fun submitSideQuestion(
        question: String,
        attachments: List<Attachment> = emptyList(),
    ) {
        val trimmed = question.trim()
        if (trimmed.isBlank() && attachments.isEmpty()) {
            addAssistantMessage(
                "Usage: `/btw <question>` — Ask a side question about this session without mutating its history.",
            )
            return
        }
        val sessionId = runtimeSessionId ?: _uiState.value.currentSessionId
        if (sessionId.isNullOrBlank()) {
            if (attachments.isNotEmpty()) {
                _uiState.update { it.copy(pendingAttachments = attachments + it.pendingAttachments) }
            }
            addAssistantMessage("No active session for side questions. Start a chat first.")
            return
        }

        _uiState.update {
            it.copy(
                btwState =
                    BtwUiState(
                        question = trimmed,
                        isLoading = true,
                        attachments = attachments,
                    ),
            )
        }

        viewModelScope.launch(ioDispatcher) {
            val preparedAttachments = mutableListOf<PreparedAttachment>()
            val keptStagingPaths = mutableSetOf<String>()
            val sideAttachments = mutableListOf<SideAttachment>()
            val fileRefs = mutableListOf<String>()
            var dispatched = false
            try {
                for (attachment in attachments) {
                    val prepared =
                        when (val result = prepareAttachment(attachment)) {
                            is PrepareAttachmentResult.Success -> result.prepared
                            is PrepareAttachmentResult.TooLarge -> error(result.message)
                            is PrepareAttachmentResult.Unreadable -> error(result.message)
                        }
                    preparedAttachments += prepared
                    val isMedia = attachment.isAudio || attachment.isVideo
                    val staged = prepared.staged
                    if (staged != null && (attachment.isImage || isMedia)) {
                        sideAttachments +=
                            SideAttachment(
                                staged.path,
                                staged.mimeType?.takeIf { it.isNotBlank() } ?: attachment.mimeType,
                            )
                        staged.cleanupPath?.let(keptStagingPaths::add)
                        continue
                    }
                    if (staged != null) {
                        val response =
                            wsClient
                                .requestTyped(
                                    RpcMethods.FILE_ATTACH,
                                    FileAttachParams(
                                        sessionId = sessionId,
                                        path = staged.path,
                                        name = attachment.name,
                                    ),
                                ).await()
                        val reply = (if (response is JsonElement) response.toAny() else response) as? Map<*, *>
                        val refText = reply?.get("ref_text") as? String
                        if (refText.isNullOrBlank()) error("File attachment was not accepted")
                        fileRefs += refText
                        if (reply["uploaded"] == false) staged.cleanupPath?.let(keptStagingPaths::add)
                        continue
                    }
                    val b64 = requireNotNull(prepared.encodedFile).readText(Charsets.US_ASCII)
                    if (attachment.isImage) {
                        val response =
                            wsClient
                                .requestTyped(
                                    RpcMethods.IMAGE_ATTACH_BYTES,
                                    ImageAttachBytesParams(
                                        sessionId = sessionId,
                                        contentBase64 = "data:${attachment.mimeType};base64,$b64",
                                        filename = attachment.name,
                                        ext = attachment.fileExtension,
                                    ),
                                ).await()
                        val reply =
                            (if (response is JsonElement) response.toAny() else response) as? Map<*, *>
                                ?: error("Invalid image attachment response")
                        if (reply["attached"] != true) error("Image attachment was not accepted")
                        val path = reply["path"] as? String
                        val mime = (reply["mime"] as? String)?.takeIf { it.isNotBlank() } ?: attachment.mimeType
                        if (path.isNullOrBlank()) error("Gateway returned no image path")
                        sideAttachments += SideAttachment(path, mime)
                    } else if (isMedia) {
                        val mediaAttached =
                            try {
                                val response =
                                    wsClient
                                        .requestTyped(
                                            RpcMethods.MEDIA_ATTACH_BYTES,
                                            MediaAttachBytesParams(
                                                sessionId = sessionId,
                                                contentBase64 = "data:${attachment.mimeType};base64,$b64",
                                                filename = attachment.name,
                                                ext = attachment.fileExtension,
                                            ),
                                        ).await()
                                val reply =
                                    (if (response is JsonElement) response.toAny() else response) as? Map<*, *>
                                        ?: error("Invalid media attachment response")
                                if (reply["attached"] != true) error("Media attachment was not accepted")
                                val path = reply["path"] as? String
                                val mime = (reply["mime"] as? String)?.takeIf { it.isNotBlank() } ?: attachment.mimeType
                                if (path.isNullOrBlank()) error("Gateway returned no media path")
                                sideAttachments += SideAttachment(path, mime)
                                true
                            } catch (e: HermesWsClient.HermesRpcException) {
                                if (e.code == -32601) false else throw e
                            }
                        if (!mediaAttached) {
                            val response =
                                wsClient
                                    .requestTyped(
                                        RpcMethods.FILE_ATTACH,
                                        FileAttachParams(
                                            sessionId = sessionId,
                                            dataUrl = "data:${attachment.mimeType};base64,$b64",
                                            name = attachment.name,
                                        ),
                                    ).await()
                            val reply = (if (response is JsonElement) response.toAny() else response) as? Map<*, *>
                            val refText = reply?.get("ref_text") as? String
                            if (refText.isNullOrBlank()) error("File attachment was not accepted")
                            fileRefs += refText
                        }
                    } else {
                        val response =
                            wsClient
                                .requestTyped(
                                    RpcMethods.FILE_ATTACH,
                                    FileAttachParams(
                                        sessionId = sessionId,
                                        dataUrl = "data:${attachment.mimeType};base64,$b64",
                                        name = attachment.name,
                                    ),
                                ).await()
                        val reply = (if (response is JsonElement) response.toAny() else response) as? Map<*, *>
                        val refText = reply?.get("ref_text") as? String
                        if (refText.isNullOrBlank()) error("File attachment was not accepted")
                        fileRefs += refText
                    }
                }
                val fullText =
                    if (fileRefs.isEmpty()) {
                        trimmed
                    } else {
                        fileRefs.joinToString("\n") + if (trimmed.isNotBlank()) "\n\n$trimmed" else ""
                    }
                val taskId =
                    wsClient
                        .call(
                            RpcMethods.PROMPT_BTW,
                            PromptBtwParams(
                                sessionId = sessionId,
                                text = fullText,
                                attachments = sideAttachments.takeIf { it.isNotEmpty() },
                            ),
                        ).taskId
                dispatched = true
                if (!taskId.isNullOrBlank()) {
                    _uiState.update { state ->
                        state.btwState?.let { current ->
                            state.copy(btwState = current.copy(taskId = taskId))
                        } ?: state
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (attachments.isNotEmpty()) {
                    _uiState.update { it.copy(pendingAttachments = attachments + it.pendingAttachments) }
                }
                val unsupportedAttachments =
                    sideAttachments.isNotEmpty() &&
                        e is HermesWsClient.HermesRpcException &&
                        isInvalidParamsError(e.code, e.message)
                val message =
                    if (unsupportedAttachments) {
                        "This gateway does not support attachments on /btw side questions. " +
                            "Attachments were returned to the composer."
                    } else {
                        e.message ?: "Failed to dispatch side question"
                    }
                _uiState.update { state ->
                    state.btwState?.let { current ->
                        state.copy(
                            btwState =
                                current.copy(
                                    isLoading = false,
                                    error = message,
                                ),
                        )
                    } ?: state
                }
            } finally {
                preparedAttachments.forEach { prepared ->
                    prepared.encodedFile?.delete()
                    if (!dispatched) {
                        prepared.staged
                            ?.cleanupPath
                            ?.takeUnless { it in keptStagingPaths }
                            ?.let(::discardStagedAttachment)
                    }
                }
            }
        }
    }

    private fun handleSideQuestionCommand(question: String) {
        viewModelScope.launch {
            slashUsageStore.recordUse("btw")
        }
        val attachments = _uiState.value.pendingAttachments.toList()
        if (attachments.isNotEmpty()) {
            clearAttachments()
        }
        submitSideQuestion(question, attachments)
    }

    // ── Update from chat (issue #862) ────────────────────────────────────
    // `/update` can't travel via the slash worker (the backend handler is
    // interactive + session-exiting → guaranteed 45s timeout). Intercept it
    // client-side: confirm, then trigger the same REST action the System
    // screen uses and track it in the shared ActionProgressDialog.

    /**
     * Fork the active conversation via the lightweight session.branch_whole WS RPC (issue #1289).
     * Falls back to session.branch if the gateway answers -32601 (unknown method).
     * The optional arg becomes the new branch's title.
     */
    private fun branchSession(command: String) {
        val sessionId = runtimeSessionId
        if (sessionId == null) {
            addAssistantMessage("No active session. Use `/new` to create one.")
            return
        }
        val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
        val params = SessionBranchWholeParams(sessionId = sessionId, name = arg.takeIf { it.isNotBlank() })
        val generation = sessionGeneration
        viewModelScope.launch(ioDispatcher) {
            wsClient.send(
                RpcMethods.SESSION_BRANCH_WHOLE,
                params,
                onSent = { id ->
                    branchWholeRequests[id] = PendingBranchRequest(generation, params)
                    trackSessionRequest(id, WsMethods.SESSION_BRANCH_WHOLE, generation)
                },
            )
        }
    }

    private fun dispatchViaRpc(command: String) {
        val sessionId = runtimeSessionId
        if (sessionId == null) {
            addAssistantMessage("No active session. Use `/new` to create one.")
            return
        }
        val parts = command.split(" ", limit = 2)
        val name = parts[0].lowercase().removePrefix("/")
        val arg = parts.getOrElse(1) { "" }
        val pendingAttachments = _uiState.value.pendingAttachments.toList()
        viewModelScope.launch(ioDispatcher) {
            val sideAttachments = mutableListOf<SideAttachment>()
            val preparedToClean = mutableListOf<PreparedAttachment>()
            var attachmentsCleared = false
            try {
                // Stage image/media attachments for slash.exec commands such as /goal, /plan, /skill (#171704).
                for (attachment in pendingAttachments) {
                    if (!attachment.isImage && !attachment.isAudio && !attachment.isVideo) continue
                    val prepared =
                        when (val r = prepareAttachment(attachment)) {
                            is PrepareAttachmentResult.Success -> r.prepared
                            is PrepareAttachmentResult.TooLarge -> error(r.message)
                            is PrepareAttachmentResult.Unreadable -> error(r.message)
                        }
                    preparedToClean += prepared
                    val staged = prepared.staged
                    if (staged != null) {
                        sideAttachments +=
                            SideAttachment(
                                staged.path,
                                staged.mimeType?.takeIf(String::isNotBlank) ?: attachment.mimeType,
                            )
                    } else {
                        val b64 = requireNotNull(prepared.encodedFile).readText(Charsets.US_ASCII)
                        val rpcMethod =
                            if (attachment.isImage) RpcMethods.IMAGE_ATTACH_BYTES else RpcMethods.MEDIA_ATTACH_BYTES
                        val replyElement =
                            if (attachment.isImage) {
                                wsClient
                                    .requestTyped(
                                        RpcMethods.IMAGE_ATTACH_BYTES,
                                        ImageAttachBytesParams(
                                            sessionId = sessionId,
                                            contentBase64 = "data:${attachment.mimeType};base64,$b64",
                                            filename = attachment.name,
                                            ext = attachment.fileExtension,
                                        ),
                                    ).await()
                            } else {
                                wsClient
                                    .requestTyped(
                                        RpcMethods.MEDIA_ATTACH_BYTES,
                                        MediaAttachBytesParams(
                                            sessionId = sessionId,
                                            contentBase64 = "data:${attachment.mimeType};base64,$b64",
                                            filename = attachment.name,
                                            ext = attachment.fileExtension,
                                        ),
                                    ).await()
                            }
                        val reply =
                            (if (replyElement is JsonElement) replyElement.toAny() else replyElement) as? Map<*, *>
                                ?: error("Invalid attachment response for $rpcMethod")
                        if (reply["attached"] != true) error("Attachment was not accepted")
                        val path = reply["path"] as? String
                        val mime = (reply["mime"] as? String)?.takeIf(String::isNotBlank) ?: attachment.mimeType
                        if (!path.isNullOrBlank()) sideAttachments += SideAttachment(path, mime)
                    }
                }
                val promptRefs = sideAttachments.map { PromptImageRef(path = it.path, mime = it.mime) }
                // Desktop parity: slash.exec owns generic commands. Handle errors here,
                // not again through the shared RpcError banner (/usage regression).
                val result =
                    wsClient.call(
                        RpcMethods.SLASH_EXEC,
                        SlashExecParams(
                            sessionId = sessionId,
                            command = command.removePrefix("/"),
                            attachments = sideAttachments.takeIf { it.isNotEmpty() },
                        ),
                        suppressErrorEvent = true,
                    )
                val map = result.toAny() as? Map<*, *>
                val dispatchType = map?.get("type") as? String
                val consumed =
                    map?.get("attachments_used") == true ||
                        (dispatchType in setOf("send", "skill") && promptRefs.isNotEmpty())
                if (consumed && sideAttachments.isNotEmpty()) {
                    clearAttachments()
                    attachmentsCleared = true
                }
                if (dispatchType != null) {
                    handleDispatchResult(map, attachments = if (consumed) promptRefs else emptyList())
                } else {
                    val output = (map?.get("output") as? String).orEmpty().ifBlank { "/$name: no output" }
                    val warning = (map?.get("warning") as? String).orEmpty()
                    val unusedNote =
                        if (map?.get("attachments_used") == false) {
                            "warning: attachments were not used by /$name"
                        } else {
                            ""
                        }
                    val combined =
                        listOfNotNull(
                            warning.takeIf { it.isNotBlank() }?.let { "warning: $it" },
                            unusedNote.takeIf { it.isNotBlank() },
                            output,
                        ).joinToString("\n")
                    addAssistantMessage(combined)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                try {
                    val result =
                        wsClient.call(
                            RpcMethods.COMMAND_DISPATCH,
                            CommandDispatchParams(name = name, arg = arg, sessionId = sessionId),
                            suppressErrorEvent = true,
                        )
                    val map = result.toAny() as? Map<*, *>
                    val dispatchType = map?.get("type") as? String
                    if (dispatchType != null) {
                        val promptRefs = sideAttachments.map { PromptImageRef(path = it.path, mime = it.mime) }
                        if (dispatchType in setOf("send", "skill") && promptRefs.isNotEmpty()) {
                            clearAttachments()
                            attachmentsCleared = true
                        }
                        handleDispatchResult(
                            map,
                            attachments = if (attachmentsCleared) promptRefs else emptyList(),
                        )
                    } else {
                        addAssistantMessage("/$name: invalid response: command.dispatch")
                    }
                } catch (fallback: CancellationException) {
                    throw fallback
                } catch (fallback: Exception) {
                    val registryMiss =
                        Regex("not a quick/plugin/(?:bundle/)?skill command", RegexOption.IGNORE_CASE)
                            .containsMatchIn(fallback.message.orEmpty())
                    val failure = if (registryMiss) e else fallback
                    addAssistantMessage("/$name: ${failure.message}")
                }
            } finally {
                preparedToClean.forEach { it.encodedFile?.delete() }
            }
        }
    }

    /**
     * Submits [text] as a prompt to the current session via WS, without
     * adding a duplicate user message. Used by [handleDispatchResult] when
     * a slash command resolves to a normal user prompt (e.g. `/init` → "Scan this repo").
     */
    private fun submitPrompt(
        text: String,
        queued: Boolean = false,
        goalResume: String? = null,
        attachments: List<PromptImageRef> = emptyList(),
    ) {
        if (text.isBlank() && attachments.isEmpty()) return
        val sessionId = runtimeSessionId ?: return
        val storageSessionId = _uiState.value.currentSessionId
        _uiState.update { it.copy(isAgentTyping = true) }
        viewModelScope.launch(ioDispatcher) {
            // A queued prompt runs behind a turn that is already in flight, so
            // no clean lower bound exists for it (see /queue). It stays
            // uncorrelated rather than borrowing the running turn's boundary.
            if (!queued) {
                prepareTurnCorrelation(storageSessionId)
            }
            legacyPromptOrder.withLock {
                if (attachments.isNotEmpty()) {
                    wsClient.sendMessageWithImages(
                        sessionId,
                        text,
                        attachments,
                        onSent = { id -> trackRequest(id, WsMethods.PROMPT_SUBMIT) },
                        queued = queued,
                        goalResume = goalResume,
                    )
                } else {
                    wsClient.sendMessage(
                        sessionId,
                        text,
                        onSent = { id -> trackRequest(id, WsMethods.PROMPT_SUBMIT) },
                        queued = queued,
                        goalResume = goalResume,
                    )
                }
            }
        }
    }

    /** Record producer order before IO scheduling can invert command and feedback writes. */
    private fun appendLocalTranscriptEvent(
        message: ChatMessage,
        persist: Boolean = true,
    ): ChatMessage {
        val (placed, persistenceJob) =
            synchronized(localTranscriptAppendLock) {
                var placed = message
                var sessionId: String? = null
                _uiState.update { state ->
                    placed = message.withLocalTranscriptAnchor(state.messages)
                    sessionId = state.currentSessionId
                    state.copy(messages = state.messages + placed)
                }
                val capturedMessage = placed
                val capturedSessionId = sessionId
                val previousWrite = localTranscriptPersistenceTail
                val capturedEpoch = capturedSessionId?.let { compressedHistoryEpochs[it]?.first } ?: 0L
                val job =
                    if (persist && capturedSessionId != null) {
                        viewModelScope
                            .launch(ioDispatcher, start = CoroutineStart.LAZY) {
                                previousWrite?.join()
                                val reanchor =
                                    synchronized(localTranscriptAppendLock) {
                                        compressedHistoryEpochs[capturedSessionId]
                                            ?.takeIf { it.first != capturedEpoch }
                                            ?.second
                                    }
                                val persisted =
                                    if (reanchor != null && capturedMessage.isPermanentlyLocal() &&
                                        !capturedMessage.isSessionStartMarker()
                                    ) {
                                        capturedMessage.copy(localAnchorOrder = reanchor, localPredecessorId = null)
                                    } else {
                                        capturedMessage
                                    }
                                repo.persistMessage(persisted, capturedSessionId)
                                if (reanchor != null && persisted !== capturedMessage) {
                                    _uiState.update { state ->
                                        if (state.currentSessionId != capturedSessionId) {
                                            state
                                        } else {
                                            state.copy(
                                                messages =
                                                    state.messages.map { current ->
                                                        if (current.id == capturedMessage.id) {
                                                            current.copy(
                                                                localAnchorOrder = reanchor,
                                                                localPredecessorId = null,
                                                            )
                                                        } else {
                                                            current
                                                        }
                                                    },
                                            )
                                        }
                                    }
                                }
                            }.also { localTranscriptPersistenceTail = it }
                    } else {
                        null
                    }
                placed to job
            }
        // No database access inside the StateFlow transform or append lock.
        persistenceJob?.start()
        return placed
    }

    private fun addAssistantMessage(text: String) {
        appendLocalTranscriptEvent(
            ChatMessage(
                role = MessageRole.ASSISTANT,
                content = text,
                displayKind = DisplayKind.LOCAL_FEEDBACK,
            ),
        )
    }

    /**
     * Host status (compression result, refresh notices) is a compact SYSTEM row, not assistant prose.
     * It must carry no displayKind: FullBleedChatList routes any SYSTEM row with a kind to TimelineMarkerChip,
     * which draws nothing for kinds it does not know, so the notice would be invisible.
     */
    private fun addLocalSystemNotice(text: String) {
        appendLocalTranscriptEvent(
            ChatMessage(role = MessageRole.SYSTEM, content = text),
        )
    }

    private fun handleUndoCommand(count: String) {
        if (runtimeSessionId == null) {
            addAssistantMessage("No active session to undo.")
            return
        }
        // #1588: rewinding more than one turn archives history, so ask first.
        val turns = count.substringBefore(' ').toIntOrNull()
        if (turns != null && turns > 1) {
            _uiState.update { it.copy(undoConfirmCount = turns) }
            return
        }
        performUndo(count)
    }

    fun confirmUndo() {
        val turns = _uiState.value.undoConfirmCount ?: return
        _uiState.update { it.copy(undoConfirmCount = null) }
        performUndo(turns.toString())
    }

    fun dismissUndoConfirm() {
        _uiState.update { it.copy(undoConfirmCount = null) }
    }

    private fun performUndo(count: String) {
        val sessionId = runtimeSessionId
        if (sessionId == null) {
            addAssistantMessage("No active session to undo.")
            return
        }
        viewModelScope.launch {
            slashUsageStore.recordUse("/undo")
        }
        if (wsClient.sessionAuthority) {
            val trimmed = count.trim()
            val turns =
                if (trimmed.isEmpty()) {
                    1
                } else {
                    trimmed.toIntOrNull()?.takeIf { it > 0 }
                        ?: run {
                            addAssistantMessage("Usage: /undo [N]")
                            return
                        }
                }
            val target = findRewindTargetMessage(turns)
            if (target == null) {
                addAssistantMessage("Nothing to undo in this session.")
                return
            }
            val targetRowId = target.serverRowId
            if (targetRowId == null || targetRowId <= 0L) {
                addAssistantMessage("Wait for the last message to finish saving, then try /undo again.")
                return
            }
            viewModelScope.launch(ioDispatcher) {
                try {
                    val result = callAuthorityRewind(sessionId, targetRowId)
                    val prefill =
                        (result["target_message"] as? JsonPrimitive)
                            ?.contentOrNull
                            ?.takeIf { it.isNotBlank() }
                            ?: target.content
                    val rewound = (result["rewound_count"] as? JsonPrimitive)?.intOrNull
                    val notice =
                        if (rewound != null && rewound > 0) {
                            "Rewound $rewound message${if (rewound == 1) "" else "s"}."
                        } else {
                            ""
                        }
                    handlePrefillResult(prefill, notice)
                } catch (e: HermesWsClient.HermesRpcException) {
                    addAssistantMessage(e.message ?: "Failed to undo.")
                } catch (e: Exception) {
                    addAssistantMessage(e.message ?: "Failed to undo.")
                }
            }
            return
        }
        viewModelScope.launch(ioDispatcher) {
            try {
                val legacyVerb = "undo"
                val result =
                    wsClient.call(
                        RpcMethods.COMMAND_DISPATCH,
                        CommandDispatchParams(name = legacyVerb, arg = count, sessionId = sessionId),
                    )
                handleDispatchResult(result.toAny())
            } catch (e: HermesWsClient.HermesRpcException) {
                addAssistantMessage(e.message ?: "Failed to undo.")
            } catch (e: Exception) {
                addAssistantMessage(e.message ?: "Failed to undo.")
            }
        }
    }

    private fun performRetry() {
        val sessionId = runtimeSessionId
        if (sessionId == null) {
            addAssistantMessage("No active session to retry.")
            return
        }
        val target = findRewindTargetMessage(turns = 1)
        if (target == null) {
            addAssistantMessage("Nothing to retry in this session.")
            return
        }
        if (wsClient.sessionAuthority) {
            val targetRowId = target.serverRowId
            if (targetRowId == null || targetRowId <= 0L) {
                addAssistantMessage("Wait for the last message to finish saving, then try /retry again.")
                return
            }
            val storageSessionId = _uiState.value.currentSessionId
            val generation = sessionGeneration
            viewModelScope.launch(ioDispatcher) {
                try {
                    val result = callAuthorityRewind(sessionId, targetRowId)
                    val promptText =
                        (result["target_message"] as? JsonPrimitive)
                            ?.contentOrNull
                            ?.takeIf { it.isNotBlank() }
                            ?: target.content
                    if (storageSessionId != null) {
                        repo.clearMessagesForSession(storageSessionId)
                        _uiState.update { it.copy(messages = emptyList()) }
                        loadSessionMessages(storageSessionId, generation)
                    }
                    withContext(Dispatchers.Main) {
                        submitPrompt(promptText)
                    }
                } catch (e: HermesWsClient.HermesRpcException) {
                    addAssistantMessage(e.message ?: "Failed to retry.")
                } catch (e: Exception) {
                    addAssistantMessage(e.message ?: "Failed to retry.")
                }
            }
            return
        }
        dispatchViaRpc("/retry")
    }

    /**
     * Find the N-th newest live user message eligible for `session.mutate(operation="rewind")` (#2055):
     * `role == USER`, not a timeline marker (`displayKind` empty or `"steer"`), and not the local
     * `/undo` or `/retry` command bubble itself.
     */
    private fun findRewindTargetMessage(turns: Int): ChatMessage? {
        val eligible =
            _uiState.value.messages.filter { msg ->
                msg.role == MessageRole.USER &&
                    (msg.displayKind.isNullOrEmpty() || msg.displayKind == "steer") &&
                    msg.serverRowId != null &&
                    msg.serverRowId > 0L
            }
        if (eligible.size < turns) return null
        return eligible[eligible.size - turns]
    }

    private suspend fun callAuthorityRewind(
        sessionId: String,
        targetRowId: Long,
    ): JsonObject {
        val params =
            SessionMutateParams(
                sessionId = sessionId,
                operation = "rewind",
                payload = buildJsonObject { put("target_message_id", targetRowId) },
            )
        val raw =
            try {
                wsClient.call(RpcMethods.SESSION_MUTATE, params)
            } catch (e: HermesWsClient.HermesRpcException) {
                val reason = ((e.data as? JsonObject)?.get("reason") as? JsonPrimitive)?.contentOrNull
                if (reason == "revision_conflict" || reason == "stale_generation") {
                    wsClient.call(RpcMethods.SESSION_MUTATE, params)
                } else {
                    throw e
                }
            }
        return raw as? JsonObject ?: JsonObject(emptyMap())
    }

    private fun handleSteerCommand(text: String) {
        if (text.isBlank()) {
            addAssistantMessage("Usage: /steer <message>")
            return
        }
        val sessionId = runtimeSessionId
        if (sessionId == null) {
            addAssistantMessage("No active session to steer.")
            return
        }
        // The command shows no bubble: without this the text is gone if the turn ends before reading it.
        val kept =
            try {
                _uiState.value.currentSessionId
                    ?.takeIf { wsClient.sessionAuthority }
                    ?.let { keepSteer(it, text) }
            } catch (e: IllegalStateException) {
                addAssistantMessage("/steer: ${e.message}")
                return
            }
        viewModelScope.launch(ioDispatcher) {
            try {
                val result =
                    wsClient.call(
                        RpcMethods.SESSION_STEER,
                        SessionCorrectionParams(sessionId = sessionId, text = text),
                        timeoutMs = 30_000L,
                    )
                when {
                    kept == null -> Unit
                    result.status == "queued" -> settleSteer(kept, PendingSendState.ACCEPTED, result.submissionId)
                    result.delivered == false -> settleSteer(kept, PendingSendState.REJECTED)
                    else -> settleSteer(kept, PendingSendState.UNKNOWN, result.submissionId)
                }
                val status = result.status?.takeIf { it.isNotBlank() } ?: "steered"
                addAssistantMessage("Steered active turn ($status).")
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val refusal = e as? HermesWsClient.HermesRpcException
                val reason = refusalReasonOf(refusal?.data)
                // An unconfirmed owner may already have queued it (#1734).
                val isRefused = refusal?.code in 4000..4999 && reason != SESSION_OWNER_UNCONFIRMED
                kept?.let {
                    settleSteer(
                        it,
                        if (isRefused) PendingSendState.REJECTED else PendingSendState.UNKNOWN,
                        refusalReason = reason,
                    )
                }
                addAssistantMessage("/steer: ${e.message ?: "failed"}")
            }
        }
    }

    private fun keepSteer(
        sessionId: String,
        text: String,
    ): String {
        val row =
            PendingSend(
                id = UUID.randomUUID().toString(),
                scope = sendScope(),
                sessionId = sessionId,
                text = text,
                mode = BusySendMode.GUIDE,
                state = PendingSendState.SENDING,
                createdAt = nextPendingSendCreatedAt(),
                requiresExactReconciliation = true,
            )
        sendStore.put(row)
        publishPendingSends()
        return row.id
    }

    private suspend fun settleSteer(
        id: String,
        state: PendingSendState,
        submissionId: String? = null,
        refusalReason: String? = null,
    ) = withContext(Dispatchers.Main.immediate) {
        // No turn took a refused text, so it has no row to be named after.
        val correctionId = (submissionId ?: id).takeIf { state != PendingSendState.REJECTED }
        try {
            markPendingSend(id, state, refusalReason, correctionId)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Could not store what became of a steer: ${e.message}")
            sendStore.markUnknownInMemory(id, submissionId ?: id)
            publishPendingSends()
        }
        // The turn may have ended before this answer came. This also lets the queue go on.
        if (!mainTurnBusy) refreshSendReceipts()
    }

    private fun handleBackgroundCommand(text: String) {
        if (text.isBlank()) {
            addAssistantMessage("Usage: /bg <prompt>")
            return
        }
        val sessionId = runtimeSessionId
        if (sessionId == null) {
            addAssistantMessage("No active session for background prompt.")
            return
        }
        viewModelScope.launch(ioDispatcher) {
            try {
                val raw =
                    wsClient.call(
                        RpcMethods.PROMPT_BACKGROUND,
                        PromptBackgroundParams(sessionId = sessionId, text = text),
                    )
                val taskId = ((raw as? JsonObject)?.get("task_id") as? JsonPrimitive)?.contentOrNull
                addAssistantMessage(
                    if (!taskId.isNullOrBlank()) {
                        "Started background task $taskId."
                    } else {
                        "Started background prompt."
                    },
                )
            } catch (e: Exception) {
                addAssistantMessage("/bg: ${e.message ?: "failed"}")
            }
        }
    }

    private fun handleReloadMcpCommand(
        confirm: Boolean,
        always: Boolean,
    ) {
        val sessionId = runtimeSessionId
        viewModelScope.launch(ioDispatcher) {
            try {
                val raw =
                    wsClient.call(
                        RpcMethods.RELOAD_MCP,
                        ReloadMcpParams(
                            sessionId = sessionId,
                            confirm = if (confirm) true else null,
                            always = if (always) true else null,
                        ),
                    )
                val obj = raw as? JsonObject
                val message = (obj?.get("message") as? JsonPrimitive)?.contentOrNull
                val status = (obj?.get("status") as? JsonPrimitive)?.contentOrNull
                addAssistantMessage(
                    message?.takeIf { it.isNotBlank() }
                        ?: status?.takeIf { it.isNotBlank() }?.let { "MCP reload: $it" }
                        ?: "MCP servers reloaded.",
                )
            } catch (e: Exception) {
                addAssistantMessage("/reload mcp: ${e.message ?: "failed"}")
            }
        }
    }

    private fun handleReloadSkillsCommand() {
        val sessionId = runtimeSessionId
        viewModelScope.launch(ioDispatcher) {
            try {
                val raw =
                    wsClient.call(
                        RpcMethods.SKILLS_RELOAD,
                        SkillsReloadParams(sessionId = sessionId),
                    )
                val obj = raw as? JsonObject
                val output =
                    (obj?.get("output") as? JsonPrimitive)?.contentOrNull
                        ?: (obj?.get("result") as? JsonPrimitive)?.contentOrNull
                addAssistantMessage(output?.takeIf { it.isNotBlank() } ?: "Skills reloaded.")
            } catch (e: Exception) {
                addAssistantMessage("/reload skills: ${e.message ?: "failed"}")
            }
        }
    }

    private fun handleRollbackCommand(arg: String) {
        val sessionId = runtimeSessionId
        if (sessionId == null) {
            addAssistantMessage("No active session for rollback.")
            return
        }
        val tokens = arg.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        viewModelScope.launch(ioDispatcher) {
            try {
                when {
                    tokens.isEmpty() || tokens[0].equals("list", ignoreCase = true) -> {
                        val raw = wsClient.call(RpcMethods.ROLLBACK_LIST, RollbackListParams(sessionId = sessionId))
                        val obj = raw as? JsonObject
                        val checkpoints = obj?.get("checkpoints") as? JsonArray
                        if (checkpoints.isNullOrEmpty()) {
                            addAssistantMessage("No filesystem checkpoints available.")
                        } else {
                            val lines =
                                checkpoints.mapNotNull { el ->
                                    val cp = el as? JsonObject ?: return@mapNotNull null
                                    val hash = (cp["hash"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                                    val label =
                                        (cp["message"] as? JsonPrimitive)?.contentOrNull
                                            ?: (cp["summary"] as? JsonPrimitive)?.contentOrNull
                                            ?: ""
                                    if (label.isNotBlank()) "- `$hash`: $label" else "- `$hash`"
                                }
                            addAssistantMessage(
                                if (lines.isEmpty()) {
                                    "No filesystem checkpoints available."
                                } else {
                                    "Checkpoints:\n" + lines.joinToString("\n")
                                },
                            )
                        }
                    }

                    tokens[0].equals("diff", ignoreCase = true) -> {
                        val hash = tokens.getOrNull(1)
                        if (hash.isNullOrBlank()) {
                            addAssistantMessage("Usage: /rollback diff <hash>")
                            return@launch
                        }
                        val raw =
                            wsClient.call(
                                RpcMethods.ROLLBACK_DIFF,
                                RollbackDiffParams(sessionId = sessionId, hash = hash),
                            )
                        val obj = raw as? JsonObject
                        val rendered =
                            (obj?.get("rendered") as? JsonPrimitive)?.contentOrNull
                                ?: (obj?.get("diff") as? JsonPrimitive)?.contentOrNull
                                ?: (obj?.get("stat") as? JsonPrimitive)?.contentOrNull
                        addAssistantMessage(rendered?.takeIf { it.isNotBlank() } ?: "No diff for checkpoint $hash.")
                    }

                    else -> {
                        val isRestoreKeyword = tokens[0].equals("restore", ignoreCase = true)
                        val hash = if (isRestoreKeyword) tokens.getOrNull(1) else tokens[0]
                        val filePath = if (isRestoreKeyword) tokens.getOrNull(2) else tokens.getOrNull(1)
                        if (hash.isNullOrBlank()) {
                            addAssistantMessage("Usage: /rollback [list | diff <hash> | <hash> [file]]")
                            return@launch
                        }
                        val raw =
                            wsClient.call(
                                RpcMethods.ROLLBACK_RESTORE,
                                RollbackRestoreParams(
                                    sessionId = sessionId,
                                    hash = hash,
                                    filePath = filePath,
                                ),
                            )
                        val obj = raw as? JsonObject
                        val error = (obj?.get("error") as? JsonPrimitive)?.contentOrNull
                        val restoredTo = (obj?.get("restored_to") as? JsonPrimitive)?.contentOrNull ?: hash
                        val reason = (obj?.get("reason") as? JsonPrimitive)?.contentOrNull
                        addAssistantMessage(
                            when {
                                !error.isNullOrBlank() -> "/rollback: $error"
                                !reason.isNullOrBlank() -> "Rollback ($restoredTo): $reason"
                                else -> "Restored checkpoint $restoredTo."
                            },
                        )
                    }
                }
            } catch (e: Exception) {
                addAssistantMessage("/rollback: ${e.message ?: "failed"}")
            }
        }
    }

    private fun handleAgentsCommand(arg: String) {
        val verb = arg.trim().lowercase()
        viewModelScope.launch(ioDispatcher) {
            try {
                if (verb == "pause" || verb == "resume") {
                    val raw =
                        wsClient.call(
                            RpcMethods.DELEGATION_PAUSE,
                            DelegationPauseParams(paused = verb == "pause"),
                        )
                    val paused = ((raw as? JsonObject)?.get("paused") as? JsonPrimitive)?.contentOrNull
                    addAssistantMessage(
                        if (paused == "true" || verb == "pause") "Delegations paused." else "Delegations resumed.",
                    )
                    return@launch
                }
                val sessionId = runtimeSessionId
                if (sessionId == null) {
                    addAssistantMessage("No active session.")
                    return@launch
                }
                val raw = wsClient.call(RpcMethods.SUBAGENT_LIST, SessionIdParams(sessionId = sessionId))
                val obj = raw as? JsonObject
                val subagents = (obj?.get("subagents") as? JsonArray).orEmpty()
                val delegations = (obj?.get("delegations") as? JsonArray).orEmpty()
                if (subagents.isEmpty() && delegations.isEmpty()) {
                    addAssistantMessage("No active subagents or delegations.")
                } else {
                    addAssistantMessage(
                        "Active subagents: ${subagents.size}, delegations: ${delegations.size}. " +
                            "Use `/agents pause` or `/agents resume` to control delegation.",
                    )
                }
            } catch (e: Exception) {
                addAssistantMessage("/agents: ${e.message ?: "failed"}")
            }
        }
    }

    private fun compressSession(focusTopic: String) {
        val sessionId = _uiState.value.currentSessionId
        // Fix #1437: session.compress resolves a runtime ID, not the persisted history key.
        // Keep the stored ID below for generation guards and transcript persistence.
        val rpcSessionId = runtimeSessionId
        if (sessionId == null || rpcSessionId == null) {
            addAssistantMessage("No active session to compress.")
            return
        }
        if (_uiState.value.isCompressing) return
        val generation = sessionGeneration
        val current = { isCurrentSessionRequest(sessionId, generation) }
        _uiState.update { it.copy(isCompressing = true, compressionStatus = "⏳ Compressing context...") }
        viewModelScope.launch(ioDispatcher) {
            try {
                val result =
                    wsClient.call(
                        RpcMethods.SESSION_COMPRESS,
                        SessionCompressParams(
                            sessionId = rpcSessionId,
                            focusTopic = focusTopic.takeIf { it.isNotBlank() },
                        ),
                        timeoutMs = 300_000L,
                    )
                if (current()) handleCompressionResult(result, sessionId, generation)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current()) addAssistantMessage("/compress: ${e.message ?: "compression failed"}")
            } finally {
                if (current()) _uiState.update { it.copy(isCompressing = false, compressionStatus = null) }
            }
        }
    }

    /** Serialize authoritative RPC replacement with local append writes. */
    private suspend fun applyCompressedHistory(
        sessionId: String,
        generation: Long,
        replacement: List<ChatMessage>,
    ): Boolean {
        if (!isCurrentSessionRequest(sessionId, generation)) return false
        val replacementTail =
            replacement
                .mapNotNull { it.canonicalRestId?.substringAfterLast('-')?.toLongOrNull() }
                .maxOrNull() ?: -1L
        val barrier =
            synchronized(localTranscriptAppendLock) {
                val predecessor = localTranscriptPersistenceTail
                viewModelScope
                    .async(ioDispatcher, start = CoroutineStart.LAZY) {
                        predecessor?.join()
                        if (!isCurrentSessionRequest(sessionId, generation)) return@async false
                        val retained =
                            repo
                                .replaceCanonicalHistory(sessionId, replacement)
                                // #1696: retained rows come from Room with the raw
                                // directive; derive against the current connection.
                                .map { it.withHostMedia(::gatewayMediaUrl) }
                        onCompressionHistoryReplacedForTest?.invoke()
                        if (!isCurrentSessionRequest(sessionId, generation)) return@async false
                        val retainedById = retained.associateBy { it.id }
                        synchronized(localTranscriptAppendLock) {
                            val nextEpoch = (compressedHistoryEpochs[sessionId]?.first ?: 0L) + 1L
                            compressedHistoryEpochs[sessionId] = nextEpoch to replacementTail
                            _uiState.update { state ->
                                if (!isCurrentSessionRequest(sessionId, generation)) {
                                    state
                                } else {
                                    val visible = state.messages.filter { it.canonicalRestId == null }
                                    val visibleLocals =
                                        visible.map { message ->
                                            retainedById[message.id]?.let { row ->
                                                message.copy(
                                                    localAnchorOrder = row.localAnchorOrder,
                                                    localPredecessorId = row.localPredecessorId,
                                                )
                                            } ?: if (message.isPermanentlyLocal() && !message.isSessionStartMarker()) {
                                                message.copy(
                                                    localAnchorOrder = replacementTail,
                                                    localPredecessorId = null,
                                                )
                                            } else {
                                                message
                                            }
                                        }
                                    state.copy(messages = replacement + (visibleLocals + retained).distinctBy { it.id })
                                }
                            }
                        }
                        true
                    }.also { localTranscriptPersistenceTail = it }
            }
        barrier.start()
        return barrier.await()
    }

    private suspend fun handleCompressionResult(
        result: Any?,
        sessionId: String,
        generation: Long,
    ) {
        val response =
            try {
                OkHttpProvider.json.decodeFromJsonElement<SessionCompressResponse>(result.toJsonElement())
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode session.compress response", e)
                null
            }
        if (!isCurrentSessionRequest(sessionId, generation)) return
        if (response == null ||
            (response.status != null && response.status !in setOf("ok", "compressed", "preview", "noop")) ||
            (
                response.status == null && response.messages == null && response.summary == null &&
                    response.message == null && response.compressed == null && response.target_session_id == null
            )
        ) {
            throw IllegalStateException("Unrecognized session.compress response; history was not reconciled")
        }
        if (response.status == "preview" || response.status == "noop") {
            val feedback =
                response.lines?.joinToString("\n")?.takeIf { it.isNotBlank() }
                    ?: listOfNotNull(
                        response.summary?.headline?.takeIf { it.isNotBlank() },
                        response.summary?.token_line?.takeIf { it.isNotBlank() },
                        response.summary?.note?.takeIf { it.isNotBlank() },
                    ).takeIf { it.isNotEmpty() }?.joinToString("\n")
                    ?: response.message ?: "No changes from compression."
            addLocalSystemNotice(feedback)
            return
        }
        // The target is a physical transcript tip; resume resolves its logical owner.
        val resumed =
            response.target_session_id?.let { target ->
                wsClient.call(
                    RpcMethods.SESSION_RESUME,
                    SessionResumeParams(sessionId = target, source = DESKTOP_SESSION_SOURCE),
                )
            }
        if (!isCurrentSessionRequest(sessionId, generation)) return
        if (resumed != null) {
            val runtimeId =
                resumed.sessionId?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Compression committed, but session resume returned no session id")
            bindRuntime(sessionId, runtimeId, SessionPersistence.CONFIRMED)
            connectionOperationDelegate.bindSession(runtimeId)
            ActiveSessionHolder.set(runtimeId, sessionId)
        }
        val messages = resumed?.messages ?: response.messages
        val incompleteFallback = messages != null && latestPaging && messages.any { it.id == null }
        if (messages != null && !incompleteFallback) {
            val replacement =
                withContext(historyDispatcher) {
                    mapServerMessages(
                        sessionId = sessionId,
                        messages = messages,
                        offset = 0,
                        latestPaging = latestPaging,
                        liveMessages = emptyList(),
                        activeReplyTarget =
                            ReplyNotificationTracker.getTarget(
                                getApplication(),
                                replyNotificationScopeId(),
                                sessionId,
                            ),
                        mediaUrl = ::gatewayMediaUrl,
                    )
                }
            if (!applyCompressedHistory(sessionId, generation, replacement)) return
        } else if (incompleteFallback || resumed != null) {
            // An id-less latest-page response needs the REST protocol's paging negotiation.
            // loadSessionMessages starts a child job; joining it is essential before feedback.
            hydratedGeneration = -1L
            loadSessionMessages(sessionId, generation).join()
            if (!isCurrentSessionRequest(sessionId, generation)) return
        }
        if (!isCurrentSessionRequest(sessionId, generation)) return
        val summary = response.summary
        val feedback =
            listOfNotNull(
                summary?.headline?.takeIf { it.isNotBlank() },
                summary?.token_line?.takeIf { it.isNotBlank() },
                summary?.note?.takeIf { it.isNotBlank() },
            ).takeIf { it.isNotEmpty() }?.joinToString("\n") ?: response.message ?: "Context compressed."
        addLocalSystemNotice(
            if (incompleteFallback) "$feedback\nHistory refresh incomplete; cached history retained." else feedback,
        )
        if (!isCurrentSessionRequest(sessionId, generation)) return
        fetchContextUsage()
        loadSessions()
        if (!isCurrentSessionRequest(sessionId, generation)) return
        (resumed?.info ?: response.info)?.let { infoElement ->
            val infoMap =
                (infoElement.toAny() as? Map<*, *>)
                    ?.entries
                    ?.mapNotNull { (k, v) -> (k as? String)?.let { it to v } }
                    ?.toMap()
                    // #1844: the compress reply's info is snapshotted inside the gateway's
                    // manual-compress turn (running=true), and the running=false edge arrives
                    // before the reply. Its run state is stale; only a fresh resume is current.
                    ?.let { if (resumed == null) it - "running" else it }
            handleSessionInfo(infoMap)
        }
        if (isCurrentSessionRequest(sessionId, generation)) markSessionServerPresence()
    }

    private fun handlePrefillResult(
        message: String,
        notice: String,
    ) {
        val storageSessionId = _uiState.value.currentSessionId
        if (message.isNotBlank()) {
            _uiState.update { it.copy(pendingPrefillText = message) }
        }
        val feedback =
            when {
                notice.isNotBlank() && message.isNotBlank() -> "$notice (Rewound to: \"$message\")"
                notice.isNotBlank() -> notice
                message.isNotBlank() -> "↶ Rewound to: \"$message\""
                else -> "↶ Rewound"
            }
        if (storageSessionId != null) {
            val generation = sessionGeneration
            viewModelScope.launch {
                withContext(ioDispatcher) {
                    repo.clearMessagesForSession(storageSessionId)
                }
                _uiState.update { it.copy(messages = emptyList()) }
                loadSessionMessages(storageSessionId, generation)
                addSystemMessage(feedback, persist = true)
                fetchContextUsage()
            }
        } else {
            addSystemMessage(feedback, persist = false)
        }
    }

    fun consumePendingPrefill() {
        _uiState.update { it.copy(pendingPrefillText = null) }
    }

    fun consumePendingSharedText() {
        _uiState.update { it.copy(pendingSharedText = null) }
    }

    /**
     * Stages content shared into the app (#1601) in a new chat, never sending it. A chat that
     * has no conversation yet is reused. The session reset wipes pending attachments, so any the
     * user already queued ride along and are restored with the share.
     */
    internal fun stageSharedContent(share: IncomingShare) {
        val state = _uiState.value
        if (!state.hasConversation &&
            (state.isSessionReady || draftSession) &&
            !_timelineState.value.isHistorical
        ) {
            applySharedContent(share)
            return
        }
        val carried = share.copy(attachments = state.pendingAttachments + share.attachments)
        stagedShare = stagedShare?.plus(carried) ?: carried
        createNewSession(setLoading = false)
        // The new chat is a draft, so no session.create was sent. Apply the share now.
        if (draftSession) {
            stagedShare?.let { staged ->
                stagedShare = null
                applySharedContent(staged)
            }
        }
    }

    private fun applySharedContent(share: IncomingShare) {
        val failure =
            share.failed.takeIf { it.isNotEmpty() }?.let {
                getApplication<Application>().getString(R.string.share_attach_failed, describeFailedShares(it))
            }
        _uiState.update { state ->
            state.copy(
                pendingAttachments = (state.pendingAttachments + share.attachments).distinctBy { it.uri },
                pendingSharedText =
                    share.text?.let { text -> state.pendingSharedText?.let { "$it\n\n$text" } ?: text }
                        ?: state.pendingSharedText,
                errorMessage = failure ?: state.errorMessage,
            )
        }
    }

    // ── Session management ───────────────────────────────────────────────

    fun interruptSession() {
        // The user's own Stop wins over a pending continuation.
        val wasPaused = replyPaused
        if (wasPaused) endReplyPause(continued = false, drain = false)
        val sessionId = runtimeSessionId ?: return
        _uiState.value.currentSessionId?.let { storageId ->
            val scope = sendScope()
            stopCounts.merge(scope to storageId, 1, Int::plus)
            sendStore.park(scope, storageId)
            publishPendingSends()
        }
        if (wasPaused) refreshSendReceipts()
        // Stop holds the owner's shared queue; send-now keeps its plain interrupt.
        val epoch = mainTurnEpoch
        val hold = wsClient.sessionAuthority
        if (hold) {
            // A resume that started at or before this Stop cannot clear the hold.
            queueHoldFence = activeResumeRequestSequence
            setQueueHeld(true)
        }
        viewModelScope.launch(ioDispatcher) {
            wsClient.send(
                RpcMethods.SESSION_INTERRUPT,
                SessionInterruptParams(sessionId, holdQueue = hold),
                onSent = { id ->
                    trackRequest(id, WsMethods.SESSION_INTERRUPT)
                    stopInterruptById[id] = StopInterrupt(epoch, sessionId, holdQueue = hold)
                },
            )
        }
    }

    /** Release a Stop's hold on the owner's shared queue and continue this device's parked sends. */
    fun resumeQueue() {
        val sessionId = runtimeSessionId ?: return
        if (!wsClient.sessionAuthority) {
            setQueueHeld(false)
            return
        }
        val scope = sendScope()
        val storageId = _uiState.value.currentSessionId ?: return
        val stops = stopCounts[scope to storageId]
        viewModelScope.launch(ioDispatcher) {
            try {
                wsClient.call(RpcMethods.PROMPT_RESUME_QUEUE, SessionIdParams(sessionId))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(
                        errorMessage = "Could not resume the queue: ${e.message ?: e.javaClass.simpleName}",
                    )
                }
                return@launch
            }
            // On Main, so a Stop or a chat switch cannot land between the checks and the release.
            withContext(Dispatchers.Main.immediate) {
                if (stops != stopCounts[scope to storageId]) return@withContext
                sendStore.unpark(scope, storageId)
                if (scope != sendScope() || storageId != _uiState.value.currentSessionId) return@withContext
                setQueueHeld(false)
                publishPendingSends()
                drainPendingQueue()
            }
        }
    }

    private fun setQueueHeld(held: Boolean) {
        if (_uiState.value.queueHeld == held) return
        _uiState.update { it.copy(queueHeld = held) }
    }

    /**
     * Owner snapshots are the source of truth, except a snapshot that started before this
     * Stop: that one cannot lift the hold the Stop just set (#1142).
     */
    private fun applyQueueHeld(
        result: Map<String, Any?>?,
        snapshotSequence: Long,
    ) {
        if (result == null) return
        val held = result.containsKey("queue_held") && result["queue_held"] as? Boolean == true
        if (!held && _uiState.value.queueHeld && snapshotSequence <= queueHoldFence) return
        setQueueHeld(held)
    }

    /**
     * `/stop`, matching the desktop app: interrupt the active turn (same path as the composer Stop button), then
     * kill every background process via `process.stop`. The button stays interrupt-only.
     */
    private fun stopSessionAndProcesses() {
        interruptSession()
        viewModelScope.launch(ioDispatcher) {
            val message =
                try {
                    val killed = wsClient.call(RpcMethods.PROCESS_STOP, ProcessStopParams).killed ?: 0
                    when {
                        killed > 0 -> "Stopped $killed background process${if (killed == 1) "" else "es"}."
                        else -> "No background processes to stop."
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    "Could not stop background processes: ${e.message ?: e.javaClass.simpleName}"
                }
            addSystemMessage(message)
        }
    }

    /** Queue guidance for one exact child, never slash-command text on the parent (issue #1618). */
    fun steerSubagent(
        indicator: SubagentIndicator,
        message: String,
    ) {
        val text = message.trim()
        if (text.isBlank()) return
        controlSubagent(indicator, SubagentControlState.STEERING) { sessionId, childId ->
            val result =
                wsClient.call(
                    RpcMethods.SUBAGENT_STEER,
                    SubagentSteerParams(sessionId, childId, text),
                    suppressErrorEvent = true,
                )
            require(result.subagentId == childId) { "Unexpected child control response" }
            when (result.status) {
                "queued" -> SubagentControlState.STEER_QUEUED
                "rejected" -> SubagentControlState.STEER_REJECTED
                else -> SubagentControlState.ERROR
            }
        }
    }

    /** Acknowledgement means interruption requested; live events own terminal status (issue #1618). */
    fun stopSubagent(indicator: SubagentIndicator) {
        controlSubagent(indicator, SubagentControlState.STOPPING) { sessionId, childId ->
            val result =
                wsClient.call(
                    RpcMethods.SUBAGENT_INTERRUPT,
                    SubagentInterruptParams(sessionId, childId),
                    suppressErrorEvent = true,
                )
            require(result.subagentId == childId) { "Unexpected child control response" }
            when (result.found) {
                true -> SubagentControlState.STOP_REQUESTED
                false -> SubagentControlState.NOT_FOUND
                null -> SubagentControlState.ERROR
            }
        }
    }

    private fun controlSubagent(
        indicator: SubagentIndicator,
        pending: SubagentControlState,
        request: suspend (String, String) -> SubagentControlState,
    ) {
        val childId = indicator.subagentId?.takeIf { it.isNotBlank() } ?: return
        val storageId = _uiState.value.currentSessionId ?: return
        val runtimeId = runtimeSessionId ?: return
        val owner = captureSendOwner(storageId, runtimeId)
        val dataScope = AuthManager.currentDataScope()
        val child = _uiState.value.subagentIndicators.firstOrNull { it.subagentId == childId } ?: return
        if (!child.isRunning || child.isControlPending || child.controlsUnavailable) return

        fun isOwner(): Boolean = isCurrentSendContext(owner) && AuthManager.currentDataScope() == dataScope

        fun publish(state: SubagentControlState?) {
            if (!isOwner()) return
            _uiState.update { current ->
                current.copy(
                    subagentIndicators =
                        current.subagentIndicators.map { item ->
                            if (item.subagentId == childId && item.isRunning) {
                                item.copy(controlState = state)
                            } else {
                                item
                            }
                        },
                )
            }
        }

        publish(pending)
        // Main serializes ownership validation with the synchronous RPC enqueue (issue #1618).
        viewModelScope.launch {
            if (!isOwner()) return@launch
            if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED) {
                publish(SubagentControlState.ERROR)
                return@launch
            }
            val current = _uiState.value.subagentIndicators.firstOrNull { it.subagentId == childId }
            if (current?.isRunning != true || current.controlState != pending) return@launch
            try {
                publish(request(runtimeId, childId))
            } catch (e: CancellationException) {
                publish(null)
                throw e
            } catch (e: Exception) {
                publish(
                    if (e is HermesWsClient.HermesRpcException && e.code == -32601) {
                        SubagentControlState.UNSUPPORTED
                    } else {
                        SubagentControlState.ERROR
                    },
                )
            }
        }
    }

    fun hydrateSubagents(sessionId: String? = null) {
        subagentsDelegate.hydrateSubagents(sessionId ?: runtimeSessionId)
    }

    fun hydrateSessionControl(background: Boolean = false) {
        sessionControlDelegate.hydrate(runtimeSessionId, background = background)
    }

    fun runSessionControlAction(
        action: String,
        args: SessionControlArgs? = null,
    ) {
        sessionControlDelegate.runAction(action, args)
    }

    fun dismissSessionControlError() {
        sessionControlDelegate.dismissError()
    }

    fun dismissSessionControlNotice() {
        sessionControlDelegate.dismissNotice()
    }

    fun refreshBackgroundProcesses() {
        processesDelegate.refresh()
    }

    fun killBackgroundProcess(processId: String) {
        processesDelegate.kill(processId)
    }

    fun toggleSubagentTranscript(subagentId: String) {
        subagentsDelegate.toggleSubagentTranscript(subagentId)
    }

    fun retrySubagentTranscript() {
        subagentsDelegate.retryTranscript()
    }

    fun closeSubagentTranscript() {
        subagentsDelegate.closeSubagentTranscript()
    }

    /** Opens a fresh chat; with a [project] it runs in that project's folder (#1527). */
    fun startNewChat(project: ProjectInfo?) {
        createNewSession(project = project?.takeIf { it.launchCwd != null })
    }

    /** Loads active projects (`allProjects` for membership, `startableProjects` for new-chat launch). */
    fun loadStartableProjects() {
        val currentScope = AuthManager.currentDataScope()
        val currentGen = scopeGeneration
        viewModelScope.launch(ioDispatcher) {
            val active = projectsSource.fetchProjects()?.filterNot { it.isArchived } ?: return@launch
            if (scopeGeneration == currentGen && AuthManager.currentDataScope() == currentScope) {
                _uiState.update { it.copy(startableProjects = active.startable(), allProjects = active) }
            }
        }
    }

    private fun coalescedSilentLoadStartableProjects() {
        if (refreshProjectsJob?.isActive == true) return
        val currentScope = AuthManager.currentDataScope()
        val currentGen = scopeGeneration
        refreshProjectsJob =
            viewModelScope.launch(ioDispatcher) {
                // #1562: events landing while this job is active fold into this single refresh.
                delay(CHANGE_COALESCE_MS)
                val active = projectsSource.fetchProjects()?.filterNot { it.isArchived } ?: return@launch
                if (scopeGeneration == currentGen && AuthManager.currentDataScope() == currentScope) {
                    _uiState.update { it.copy(startableProjects = active.startable(), allProjects = active) }
                }
            }
    }

    private fun coalescedSilentLoadSessions() {
        if (refreshSessionsJob?.isActive == true) return
        refreshSessionsJob =
            viewModelScope.launch(ioDispatcher) {
                delay(CHANGE_COALESCE_MS)
                wsClient.send(
                    RpcMethods.SESSION_LIST,
                    SessionListParams,
                    onSent = { id -> trackRequest(id, WsMethods.SESSION_LIST) },
                )
            }
    }

    /**
     * Re-homes the open chat into [project]'s folder via `session.workspace.move` (the stored session id is the
     * gateway's `session_key`). Refused while a turn runs: the agent's cwd would change under a live tool call.
     * The folder moves first, so a refused move leaves the chat's project alone.
     */
    fun moveSessionToProject(project: ProjectInfo) {
        val state = _uiState.value
        val storageId = state.currentSessionId ?: return
        val cwd = project.launchCwd ?: return
        val isExplicitElsewhere = state.explicitProjectId != null && state.explicitProjectId != project.id
        val retryAssignment = state.failedProjectAssignmentId == project.id && state.explicitProjectId == null
        if (state.isMovingProject) return
        if (state.sessionProjectId == project.id && !isExplicitElsewhere && !retryAssignment) return
        val app = getApplication<Application>()
        if (state.isMainTurnBusy || mainTurnBusy) {
            _uiState.update { it.copy(errorMessage = app.getString(R.string.chat_project_move_busy)) }
            return
        }
        val currentGen = scopeGeneration
        val owner = AuthManager.currentDataScope()
        val api = ApiClient.hermesApi
        _uiState.update { it.copy(isMovingProject = true) }
        viewModelScope.launch(ioDispatcher) {
            try {
                wsClient.call(
                    RpcMethods.SESSION_WORKSPACE_MOVE,
                    SessionWorkspaceMoveParams(sessionKey = storageId, cwd = cwd),
                    suppressErrorEvent = true,
                )
                if (scopeGeneration == currentGen && _uiState.value.currentSessionId == storageId) {
                    _uiState.update { it.copy(sessionProjectId = project.id) }
                }
                // A server switch rebuilds the API client before scopeGeneration moves, so compare the owner too.
                if (scopeGeneration == currentGen && AuthManager.currentDataScope() == owner) {
                    assignMovedSession(api, owner, storageId, project.id, state.explicitProjectId, currentGen)
                }
                if (scopeGeneration == currentGen && _uiState.value.currentSessionId == storageId) {
                    _uiState.update { it.copy(isMovingProject = false) }
                }
                coalescedSilentLoadSessions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
                _uiState.update {
                    it.copy(
                        isMovingProject = false,
                        errorMessage = app.getString(R.string.chat_project_move_failed, reason),
                    )
                }
            }
        }
    }

    /** Files the chat under [projectId], as Desktop does after a move; a stored project outranks the folder. */
    private suspend fun assignMovedSession(
        api: HermesApiService,
        owner: DataScope?,
        storageId: String,
        projectId: String,
        previousExplicitId: String?,
        capturedGen: Long,
    ) {
        val edit =
            SessionRenameRequest(
                projectMembership = ProjectMembershipEdit.assigned(projectId),
                profile = owner?.activeProfileId ?: AuthManager.activeProfileId.value,
            )
        val patch = fenceMovedSessionPatch(api, storageId, edit)
        // The user may have switched server or profile while the revision was being read.
        if (scopeGeneration != capturedGen || AuthManager.currentDataScope() != owner) return
        val result =
            when (patch) {
                is NetworkResult.Failure -> {
                    patch
                }

                is NetworkResult.Success -> {
                    // Older gateways have no fence and no stored project: there the folder alone decides.
                    if (patch.data.requestId == null && previousExplicitId == null) return
                    safeApiCall { api.setSessionProject(storageId, patch.data) }
                }
            }
        if (scopeGeneration != capturedGen || AuthManager.currentDataScope() != owner) return
        if (_uiState.value.currentSessionId != storageId) return

        // Checked inside the update, so opening another chat at this moment never changes that one.
        fun updateIfOpen(change: (ChatUiState) -> ChatUiState) =
            _uiState.update { if (it.currentSessionId == storageId) change(it) else it }
        when (result) {
            is NetworkResult.Success -> {
                projectMembershipRevision.incrementAndGet()
                updateIfOpen { it.copy(explicitProjectId = projectId, failedProjectAssignmentId = null) }
            }

            is NetworkResult.Failure -> {
                val message =
                    getApplication<Application>().getString(
                        R.string.chat_project_move_membership_failed,
                        result.error.message,
                    )
                updateIfOpen { it.copy(errorMessage = message, failedProjectAssignmentId = projectId) }
            }
        }
    }

    /**
     * Picks (or clears) the project of a chat that has not been prompted yet. The cwd is bound when the
     * gateway session is minted, so the unprompted session is re-minted; once a message exists it is locked.
     */
    fun selectStagedProject(project: ProjectInfo?) {
        val state = _uiState.value
        if (state.hasConversation || sessionHasServerPresence) return
        if (state.stagedProject?.id == project?.id) return
        if (draftSession) {
            // A draft has no session yet. Only remember the project. Its cwd is sent in session.create.
            _uiState.update { it.copy(stagedProject = project?.takeIf { p -> p.launchCwd != null }) }
            return
        }
        createNewSession(setLoading = false, project = project)
    }

    /**
     * Opens a new chat. By default it is a draft and no `session.create` is sent;
     * [mintDraftSession] creates the session when the first action needs it.
     * With [mintNow] = true the session is created at once. Use it when the caller waits for the
     * `session.create` reply.
     */
    fun createNewSession(
        setLoading: Boolean = true,
        project: ProjectInfo? = null,
        mintNow: Boolean = false,
    ) {
        val state = _uiState.value
        val currentDraft = conversation as? ActiveConversation.Draft
        val cwd = project?.launchCwd
        if (!mintNow &&
            currentDraft != null &&
            currentDraft.settings.isDefault &&
            state.stagedProject == null &&
            cwd == null &&
            state.messages.isEmpty() &&
            state.pendingAttachments.isEmpty() &&
            state.pendingSharedText == null &&
            state.errorMessage == null &&
            state.resumeError == null
        ) {
            return
        }
        val generation = resetSessionState(sessionId = null, title = "", isLoading = setLoading && mintNow)
        _uiState.update { it.copy(stagedProject = project.takeIf { cwd != null }) }
        if (!mintNow) {
            conversation = ActiveConversation.Draft(generation = generation)
            _uiState.update { it.copy(isDraftSession = true) }
            loadDraftDefaultModel(generation)
            return
        }
        conversation = ActiveConversation.Minting(generation = generation)
        sendSessionCreate(generation, cwd, setLoading)
    }

    /** Shows the profile's configured model on a draft pill until the first send (card #637). */
    private fun loadDraftDefaultModel(generation: Long) {
        val profile = AuthManager.activeProfileId.value
        viewModelScope.launch {
            val info =
                withContext(ioDispatcher) {
                    runCatching {
                        when (val result = safeApiRead { ApiClient.hermesApi.getModelInfo(profile) }) {
                            is NetworkResult.Success -> result.data
                            is NetworkResult.Failure -> null
                        }
                    }.getOrNull()
                }
            val label = draftDefaultModelLabel(info) ?: return@launch
            val currentDraft = conversation as? ActiveConversation.Draft ?: return@launch
            if (generation != sessionGeneration || currentDraft.settings.modelPick != null) return@launch
            _uiState.update { if (it.currentSessionModel == null) it.copy(currentSessionModel = label) else it }
        }
    }

    /**
     * Sends `session.create` for the draft. It does nothing when the chat is not a draft.
     * It is `internal` so tests can simulate the user's first action.
     */
    @androidx.annotation.VisibleForTesting
    internal fun mintDraftSession() {
        val draft = conversation as? ActiveConversation.Draft ?: return
        val settings = draft.settings
        conversation = ActiveConversation.Minting(generation = sessionGeneration, settings = settings)
        _uiState.update { it.copy(isDraftSession = false) }
        sendSessionCreate(
            sessionGeneration,
            _uiState.value.stagedProject?.launchCwd,
            setLoading = false,
            modelPick = settings.modelPick,
            reasoning = settings.reasoning,
            // Send fast mode only when it is on. Off is the same as leaving the field out.
            fast = settings.fast?.takeIf { it },
        )
    }

    /**
     * Tells whether a command needs a server session. These commands do not: local ones (new
     * chat, /update, history, queue management, interrupt without a turn) and ones the app
     * refuses itself (blocklist, profile lock). They must not create the draft's session.
     */
    private fun slashNeedsSession(command: String): Boolean {
        if (
            !ProfileLock.allowsSlashCommand(command) ||
            CommandBlocklist.contains(command) ||
            CommandBlocklist.isBlockedByCatalog(command, _uiState.value.commandCatalog)
        ) {
            return false
        }
        return when (slashDispatcher.dispatch(command)) {
            SlashResult.NewSession,
            SlashResult.Update,
            SlashResult.OpenHistory,
            SlashResult.Interrupt,
            SlashResult.Stop,
            is SlashResult.QueueManage,
            is SlashResult.Pet,
            is SlashResult.Hatch,
            -> false

            else -> true
        }
    }

    /** Runs [action] now. In a draft it runs after the session is created. */
    private fun runWithSession(action: () -> Unit) {
        if (!draftSession) {
            action()
            return
        }
        afterDraftMintActions += action
        mintDraftSession()
    }

    private fun sendSessionCreate(
        generation: Long,
        cwd: String?,
        setLoading: Boolean,
        modelPick: DraftModelPick? = null,
        reasoning: String? = null,
        fast: Boolean? = null,
    ) {
        viewModelScope.launch(ioDispatcher) {
            wsClient.send(
                RpcMethods.SESSION_CREATE,
                SessionCreateParams(
                    source = DESKTOP_SESSION_SOURCE,
                    cwd = cwd,
                    cwdExplicit = if (cwd != null) true else null,
                    model = modelPick?.model,
                    provider = modelPick?.provider,
                    reasoningEffort = reasoning,
                    fast = fast,
                ),
                onSent = { id -> trackSessionRequest(id, WsMethods.SESSION_CREATE, generation) },
            )
        }
        // B7 safety timeout: clear loading state if RPC response never arrives
        if (setLoading && !isTestEnvironment()) {
            viewModelScope.launch {
                delay(10_000L)
                // Only clear if no newer session creation has started — prevents a
                // stale timeout from wiping the loading flag of a subsequent request.
                if (generation == sessionGeneration && _uiState.value.isLoading) {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    internal fun onChatTitleRenamed(
        owner: DataScope,
        sessionId: String,
        title: String,
    ) {
        if (AuthManager.currentDataScope() != owner) return
        _uiState.update { state ->
            state.copy(
                chatTitle = if (state.currentSessionId == sessionId) title else state.chatTitle,
                sessions = state.sessions.map { if (it.id == sessionId) it.copy(title = title) else it },
            )
        }
    }

    internal fun onChatArchived(
        owner: DataScope,
        sessionId: String,
    ) {
        if (AuthManager.currentDataScope() == owner && _uiState.value.currentSessionId == sessionId) {
            createNewSession()
        }
    }

    internal fun onSessionProjectChanged(
        owner: DataScope,
        sessionId: String,
        storedProjectId: String?,
    ) {
        if (AuthManager.currentDataScope() != owner || _uiState.value.currentSessionId != sessionId) return
        projectMembershipRevision.incrementAndGet()
        _uiState.update { state ->
            state.copy(
                explicitProjectId = storedProjectId,
                failedProjectAssignmentId = null,
                stagedProject = if (storedProjectId != null) null else state.stagedProject,
            )
        }
    }

    fun loadSessions() {
        viewModelScope.launch(ioDispatcher) {
            wsClient.send(
                RpcMethods.SESSION_LIST,
                SessionListParams,
                onSent = { id -> trackRequest(id, WsMethods.SESSION_LIST) },
            )
        }
    }

    private fun currentCatalogOwner(): CatalogOwner {
        val scope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        return CatalogOwner(
            scope = scope,
            profile = scope?.activeProfileId ?: AuthManager.activeProfileId.value,
            runtimeSessionId = runtimeSessionId,
            cwd = catalogCwd,
            scopeGeneration = scopeGeneration,
        )
    }

    private fun invalidateCommandCatalog(clearCatalog: Boolean) {
        catalogRequestOwners.clear()
        catalogInFlightOwner = null
        catalogLoadedOwner = null
        if (clearCatalog) _uiState.update { it.copy(commandCatalog = CommandCatalog()) }
    }

    private fun fetchCommandCatalog() {
        val owner = currentCatalogOwner()
        // Same owner already loaded or in flight: coalesce instead of resending.
        if (owner == catalogInFlightOwner || owner == catalogLoadedOwner) return
        catalogInFlightOwner = owner
        viewModelScope.launch(ioDispatcher) {
            wsClient.send(
                RpcMethods.COMMANDS_CATALOG,
                // Storage IDs are never sent: only a registered runtime session binds the workspace.
                CommandsCatalogParams(sessionId = owner.runtimeSessionId, profile = owner.profile),
                onSent = { id ->
                    catalogRequestOwners[id] = owner
                    trackRequest(id, WsMethods.COMMANDS_CATALOG)
                },
            )
        }
    }

    /** Returns true when [id]'s result still belongs to the current catalog owner. */
    private fun settleCatalogRequest(id: String): Boolean {
        val owner = catalogRequestOwners.remove(id) ?: return false
        if (catalogInFlightOwner == owner) catalogInFlightOwner = null
        return owner == currentCatalogOwner()
    }

    fun refreshCurrentSession() {
        val sessionId = _uiState.value.currentSessionId ?: return
        // No server-side copy yet (created but never prompted): the REST
        // transcript 404s and would burn the resume retry budget for nothing.
        if (!sessionHasServerPresence) return
        loadSessionMessages(sessionId, sessionGeneration)
    }

    fun refreshSettings() {
        _uiState.update { state ->
            state.copy(
                typingEffectEnabled = AuthManager.isTypingEffectEnabled(),
                autoScrollEnabled = AuthManager.isAutoScrollEnabled(),
                busySendMode = AuthManager.getBusySendMode(),
                voiceInputMode = AuthManager.getVoiceInputMode(),
                ttsMode = AuthManager.getTtsMode(),
                autoSpeakReplies = AuthManager.isAutoSpeakRepliesEnabled(),
                promptSuggestionsEnabled = AuthManager.isPromptSuggestionsEnabled(),
                promptHistorySuggestionsEnabled = AuthManager.isPromptHistorySuggestionsEnabled(),
                promptSuggestion =
                    if (AuthManager.isPromptSuggestionsEnabled()) state.promptSuggestion else null,
                typingEffectDelayMs = AuthManager.getTypingEffectDelayMs(),
                messageStatsEnabled = AuthManager.isMessageStatsEnabled(),
                showUserMessageTokens = AuthManager.isUserMessageTokensEnabled(),
                showAssistantMessageTokens = AuthManager.isAssistantMessageTokensEnabled(),
                showTokensPerSecond = AuthManager.isTokensPerSecondEnabled(),
                showModelProvider = AuthManager.isModelProviderShown(),
                groupConsecutiveTools = AuthManager.isGroupConsecutiveTools(),
                welcomeOrbEnabled = AuthManager.isWelcomeOrbEnabled(),
                activityOrb = AuthManager.isActivityOrb(),
            )
        }
        publishPendingSends()
    }

    /**
     * Fetch the real per-turn tool-call budget (`agent.max_turns` — falling back
     * to the legacy top-level `max_turns`) from GET /api/config so the chat's
     * tool-call dividers can render `count/max` against the actual backend
     * limit. Never hardcoded. Null on failure — the divider degrades to a
     * bare count.
     */
    private fun refreshMaxToolCallsPerTurn() {
        viewModelScope.launch(ioDispatcher) {
            try {
                val response = ApiClient.hermesApi.getConfig()
                if (!response.isSuccessful) return@launch
                val config = response.body() ?: return@launch
                val agent = config["agent"] as? JsonObject
                val max =
                    (agent?.get("max_turns")?.jsonPrimitive?.intOrNull)
                        ?: config["max_turns"]?.jsonPrimitive?.intOrNull
                if (max != null && max > 0) {
                    _uiState.update { it.copy(maxToolCallsPerTurn = max) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to fetch max tool calls per turn", e)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseCommandCatalog(map: Map<*, *>): CommandCatalog? =
        try {
            val jsonElement = map.toJsonElement()
            OkHttpProvider.json.decodeFromJsonElement<CommandCatalog>(jsonElement)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse command catalog", e)
            null
        }

    // ── In-session model picker (issue #589) ─────────────────────────────

    // In a draft the picker does not create a session. The pick is only staged (see sendSlashModel).
    fun openModelPicker() = modelSwitchDelegate.openModelPicker()

    fun refreshModelOptions() = modelSwitchDelegate.refreshModelOptions()

    fun closeModelPicker() = modelSwitchDelegate.closeModelPicker()

    fun togglePinModel(
        providerSlug: String,
        modelName: String,
    ) = modelSwitchDelegate.togglePinModel(providerSlug, modelName)

    private inline fun updateDraftSettings(transform: (DraftSettings) -> DraftSettings) {
        val draft = conversation as? ActiveConversation.Draft ?: return
        conversation = draft.copy(settings = transform(draft.settings))
    }

    private data class PendingDraftModelPick(
        val provider: String,
        val model: String,
        val sessionGeneration: Long,
    )

    private var pendingDraftModelPick: PendingDraftModelPick? = null

    private fun lookupDraftModelSelectionWarning(
        provider: String,
        model: String,
    ): String? =
        _uiState.value.modelPickerProviders
            .firstOrNull { it.slug.equals(provider, ignoreCase = true) }
            ?.selection_warnings
            ?.get(model)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun applyDraftModelPick(
        draft: ActiveConversation.Draft,
        provider: String,
        model: String,
    ) {
        // Draft: there is no session yet, so session.create sets the model (model and provider)
        // instead of a separate switch. A pick alone never creates an empty session.
        val labelBeforePick = draft.settings.modelPick?.labelBeforePick ?: _uiState.value.currentSessionModel
        updateDraftSettings { it.copy(modelPick = DraftModelPick(provider, model, labelBeforePick)) }
        _uiState.update {
            it.copy(
                showModelPicker = false,
                modelPickerLoading = false,
                currentSessionModel = "$provider/$model",
            )
        }
        dropUnsupportedDraftSettings()
    }

    fun sendSlashModel(
        provider: String,
        model: String,
    ) {
        val draft = conversation as? ActiveConversation.Draft
        if (draft == null) {
            pendingDraftModelPick = null
            modelSwitchDelegate.sendSlashModel(provider, model)
            return
        }
        val selectionWarning = lookupDraftModelSelectionWarning(provider, model)
        if (selectionWarning != null) {
            pendingDraftModelPick = PendingDraftModelPick(provider, model, sessionGeneration)
            _uiState.update {
                it.copy(
                    showModelPicker = false,
                    modelPickerLoading = false,
                    modelSwitchConfirmMessage = selectionWarning,
                )
            }
            return
        }
        pendingDraftModelPick = null
        applyDraftModelPick(draft, provider, model)
    }

    /**
     * Forgets a staged reasoning level or fast mode that the model shown in the draft does not
     * support. When the capabilities of that model are not known, the staged values stay.
     */
    private fun dropUnsupportedDraftSettings() {
        modelSwitchDelegate.syncCurrentModelCapabilities()
        val caps = _uiState.value.currentModelCapabilities ?: return
        val settings = (conversation as? ActiveConversation.Draft)?.settings ?: return
        if (caps.fast != true && settings.fast != null) {
            updateDraftSettings { it.copy(fast = null) }
            _uiState.update { it.copy(fastMode = false) }
        }
        val level = settings.reasoning
        if (level != null &&
            (caps.reasoningSupport == false || (level == "none" && caps.can_disable_reasoning == false))
        ) {
            updateDraftSettings { it.copy(reasoning = null) }
            _uiState.update { it.copy(reasoningLevel = null, reasoningWireLevel = null) }
        }
    }

    fun resetSessionModel() {
        val draft = conversation as? ActiveConversation.Draft
        if (draft == null) {
            modelSwitchDelegate.resetSessionModel()
            return
        }
        // Draft: there is no session to reset. Forget the staged pick and show the model the
        // draft had before it. No request is sent.
        pendingDraftModelPick = null
        val pick = draft.settings.modelPick ?: return
        updateDraftSettings { it.copy(modelPick = null) }
        _uiState.update { it.copy(currentSessionModel = pick.labelBeforePick) }
        dropUnsupportedDraftSettings()
    }

    fun dismissModelSwitchConfirm() {
        if (pendingDraftModelPick != null) {
            pendingDraftModelPick = null
            _uiState.update { it.copy(modelSwitchConfirmMessage = null) }
            return
        }
        modelSwitchDelegate.dismissModelSwitchConfirm()
    }

    fun confirmModelSwitchExpensive() {
        val pending = pendingDraftModelPick
        if (pending != null) {
            pendingDraftModelPick = null
            _uiState.update { it.copy(modelSwitchConfirmMessage = null) }
            val draft = conversation as? ActiveConversation.Draft
            if (draft != null && pending.sessionGeneration == sessionGeneration) {
                applyDraftModelPick(draft, pending.provider, pending.model)
            }
            return
        }
        modelSwitchDelegate.confirmModelSwitchExpensive()
    }

    // In a draft, reasoning and fast mode are only staged and sent in session.create,
    // like the model. Picking them never creates an empty session.
    fun setReasoningLevel(level: String?) {
        if (!draftSession) {
            modelSwitchDelegate.setReasoningLevel(level)
            return
        }
        if (level == null) return
        val caps = _uiState.value.currentModelCapabilities
        // Apply the same capability checks as for an existing session.
        if (caps?.reasoningSupport == false) return
        if (level == "none" && caps?.can_disable_reasoning == false) return
        updateDraftSettings { it.copy(reasoning = level) }
        _uiState.update { it.copy(reasoningLevel = level, reasoningWireLevel = null) }
    }

    fun toggleFastMode() {
        if (!draftSession) {
            modelSwitchDelegate.toggleFastMode()
            return
        }
        val state = _uiState.value
        // Like an existing session: only models that support fast mode can use it.
        if (state.currentModelCapabilities?.fast != true) return
        val target = !state.fastMode
        updateDraftSettings { it.copy(fast = target) }
        _uiState.update { it.copy(fastMode = target) }
    }

    fun setDaybreak(on: Boolean) = modelSwitchDelegate.setDaybreak(on)

    fun syncDaybreak() = modelSwitchDelegate.syncDaybreak()

    fun getModelCapabilities(
        providerSlug: String,
        modelName: String,
    ): ModelCapabilities? = modelSwitchDelegate.getModelCapabilities(providerSlug, modelName)

    fun getCurrentModelCapabilities(): ModelCapabilities? = modelSwitchDelegate.getCurrentModelCapabilities()

    fun openTimeline() {
        if (_uiState.value.currentSessionId == null || _timelineState.value.isOpen) return
        searchDelegate.clearSearch()
        _timelineState.update {
            it.copy(
                isOpen = true,
                entries = emptyList(),
                isLoading = false,
                hasMore = false,
                nextCursor = null,
                errorMessage = null,
                windowErrorMessage = null,
            )
        }
        loadTimelinePage(reset = true)
    }

    fun closeTimeline() {
        timelineJob?.cancel()
        historyWindowJob?.cancel()
        activeTimelineRequestSequence = ++timelineRequestSequence
        activeHistoryWindowRequestSequence = ++historyWindowRequestSequence
        _timelineState.update {
            it.copy(
                isOpen = false,
                isLoading = false,
                jumpingRowId = null,
            )
        }
    }

    fun retryTimeline() {
        if (!_timelineState.value.isOpen) return
        _timelineState.update { it.copy(windowErrorMessage = null) }
        loadTimelinePage(reset = true)
    }

    fun loadMoreTimeline() {
        val state = _timelineState.value
        if (!state.isOpen || state.isLoading || !state.hasMore || state.nextCursor == null) return
        loadTimelinePage(reset = false)
    }

    private fun loadTimelinePage(reset: Boolean) {
        val sessionId = _uiState.value.currentSessionId ?: return
        val generation = sessionGeneration
        val profile = AuthManager.activeProfileId.value
        val cursor = if (reset) 0 else _timelineState.value.nextCursor ?: return
        val requestSequence = ++timelineRequestSequence
        activeTimelineRequestSequence = requestSequence
        timelineJob?.cancel()
        _timelineState.update {
            it.copy(
                isLoading = true,
                errorMessage = null,
                entries = if (reset) emptyList() else it.entries,
                hasMore = if (reset) false else it.hasMore,
                nextCursor = if (reset) null else it.nextCursor,
            )
        }
        val valid = {
            generation == sessionGeneration &&
                sessionId == _uiState.value.currentSessionId &&
                profile == AuthManager.activeProfileId.value &&
                requestSequence == activeTimelineRequestSequence
        }
        timelineJob =
            viewModelScope.launch {
                try {
                    val result =
                        withContext(ioDispatcher) {
                            safeApiRead {
                                ApiClient.hermesApi.getSessionTimeline(
                                    sessionId = sessionId,
                                    profile = profile,
                                    limit = TIMELINE_PAGE_SIZE,
                                    afterRowId = cursor,
                                )
                            }
                        }
                    if (!valid()) return@launch
                    when (result) {
                        is NetworkResult.Success -> {
                            val page = result.data
                            val nextCursor = page.pagination.next_cursor
                            _timelineState.update { current ->
                                if (!valid()) {
                                    current
                                } else {
                                    val entries =
                                        (if (reset) page.entries else current.entries + page.entries)
                                            .distinctBy { it.row_id }
                                    current.copy(
                                        entries = entries,
                                        hasMore = page.pagination.has_more && nextCursor != null,
                                        nextCursor = nextCursor,
                                        errorMessage = null,
                                    )
                                }
                            }
                        }

                        is NetworkResult.Failure -> {
                            _timelineState.update {
                                if (valid()) {
                                    it.copy(errorMessage = "Failed to load timeline: ${result.error.message}")
                                } else {
                                    it
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (valid()) {
                        _timelineState.update { it.copy(errorMessage = "Failed to load timeline: ${e.message}") }
                    }
                } finally {
                    if (valid()) _timelineState.update { it.copy(isLoading = false) }
                }
            }
    }

    fun jumpToTimelineEntry(rowId: Int) {
        if (rowId <= 0) return
        val sessionId = _uiState.value.currentSessionId ?: return
        val generation = sessionGeneration
        val profile = AuthManager.activeProfileId.value
        val requestSequence = ++historyWindowRequestSequence
        activeHistoryWindowRequestSequence = requestSequence
        historyWindowJob?.cancel()
        _timelineState.update {
            it.copy(
                jumpingRowId = rowId,
                windowErrorMessage = null,
            )
        }
        val valid = {
            generation == sessionGeneration &&
                sessionId == _uiState.value.currentSessionId &&
                profile == AuthManager.activeProfileId.value &&
                requestSequence == activeHistoryWindowRequestSequence
        }
        historyWindowJob =
            viewModelScope.launch {
                try {
                    val result =
                        withContext(ioDispatcher) {
                            safeApiRead {
                                ApiClient.hermesApi.getSessionMessagesAround(
                                    sessionId = sessionId,
                                    rowId = rowId,
                                    profile = profile,
                                    limit = HISTORY_WINDOW_SIZE,
                                )
                            }
                        }
                    if (!valid()) return@launch
                    when (result) {
                        is NetworkResult.Success -> {
                            val response = result.data
                            if (response.messages.size > HISTORY_WINDOW_SIZE) {
                                _timelineState.update {
                                    it.copy(windowErrorMessage = "History response exceeded the page limit.")
                                }
                                return@launch
                            }
                            val page =
                                withContext(historyDispatcher) {
                                    mapServerMessages(
                                        sessionId = sessionId,
                                        messages = response.messages,
                                        offset = response.pagination.offset,
                                        latestPaging = false,
                                        liveMessages = _uiState.value.messages,
                                        isPagingOlder = true,
                                        stableRowIds = true,
                                        activeReplyTarget =
                                            ReplyNotificationTracker.getTarget(
                                                getApplication(),
                                                replyNotificationScopeId(),
                                                sessionId,
                                            ),
                                        mediaUrl = ::gatewayMediaUrl,
                                    )
                                }
                            if (!valid()) return@launch
                            val targetId = RestMessageId.of(sessionId, rowId)
                            if (page.none { it.id == targetId || it.canonicalRestId == targetId }) {
                                _timelineState.update {
                                    it.copy(windowErrorMessage = "The selected prompt is no longer available.")
                                }
                                return@launch
                            }
                            if (!valid()) return@launch
                            _timelineState.update {
                                it.copy(
                                    isOpen = false,
                                    historyMessages = page,
                                    historyAnchorRowId = rowId,
                                    historyHasOlder = response.pagination.has_older,
                                    historyHasNewer = response.pagination.has_newer,
                                    windowErrorMessage = null,
                                )
                            }
                        }

                        is NetworkResult.Failure -> {
                            _timelineState.update {
                                if (valid()) {
                                    it.copy(windowErrorMessage = "Failed to load message: ${result.error.message}")
                                } else {
                                    it
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (valid()) {
                        _timelineState.update { it.copy(windowErrorMessage = "Failed to load message: ${e.message}") }
                    }
                } finally {
                    if (valid()) _timelineState.update { it.copy(jumpingRowId = null) }
                }
            }
    }

    fun returnToLatestMessages() {
        historyWindowJob?.cancel()
        activeHistoryWindowRequestSequence = ++historyWindowRequestSequence
        _timelineState.update {
            it.copy(
                jumpingRowId = null,
                windowErrorMessage = null,
                historyMessages = null,
                historyAnchorRowId = null,
                historyHasOlder = false,
                historyHasNewer = false,
            )
        }
    }

    fun switchSession(
        sessionId: String,
        readOnly: Boolean = false,
    ) {
        if (sessionId == _uiState.value.currentSessionId) {
            if (_uiState.value.isReadOnlyTranscript != readOnly) {
                _uiState.update { it.copy(isReadOnlyTranscript = readOnly) }
            }
            return
        }

        sessionGoneRecoveryInFlight = false
        pendingGoneSessionNotice = false
        val title =
            _uiState.value.sessions
                .find { it.id == sessionId }
                ?.title
                .orEmpty()
        val generation = resetSessionState(sessionId, title, isLoading = true, isReadOnlyTranscript = readOnly)
        // The id came from the gateway's own session list / picker — its row
        // is expected to exist, so resume it optimistically on reconnect even
        // before the REST page confirms (a transient 500 must not strand the
        // user on an un-resumable session). Only VM-created (never prompted)
        // sessions stay unconfirmed: see createNewSession.
        conversation =
            ActiveConversation.Bound(
                generation = generation,
                storageId = sessionId,
                runtimeId = null,
                persistence = SessionPersistence.CONFIRMED,
                readOnly = readOnly,
            )
        AuthManager.setLastOpenedSessionId(sessionId)
        viewModelScope.launch {
            // Warm-cache fast-path (desktop parity): paint the cached Room
            // transcript immediately so the screen never sits blank, then load
            // the fresh server transcript in parallel. If the cache is empty
            // the spinner stays up until the server page lands.
            loadCachedMessages(sessionId, generation)
            // Resume the selected desktop session and hydrate its transcript.
            resumeSession(sessionId, generation)
            loadSessions()
        }
    }

    /**
     * CPU work never runs in StateFlow.update: it may retry. If a WS event or another
     * page changes the transcript during compute, recompute against that newer snapshot.
     */
    private suspend fun mergeHistoryPage(
        isCurrent: () -> Boolean,
        cached: Boolean = false,
        prepend: Boolean = false,
        pageIsNewest: Boolean = false,
        pageIsComplete: Boolean = false,
        mapPage: (List<ChatMessage>) -> List<ChatMessage>,
    ): List<ChatMessage>? {
        while (isCurrent()) {
            val snapshot = _uiState.value
            // Receipt bubbles can be absent after rejection/reconnect. Offer their identities
            // to the canonical matcher without displaying unconfirmed messages again.
            val visibleIds = snapshot.messages.map { it.id }.toSet()
            val currentSendScope = sendScope()
            val receiptRows =
                sendStore
                    .all()
                    .filter { it.scope == currentSendScope && it.sessionId == snapshot.currentSessionId }
            val receiptsById = receiptRows.associateBy { it.id }
            val receiptBackedIds =
                receiptRows
                    .filter {
                        it.state in
                            setOf(PendingSendState.SENDING, PendingSendState.ACCEPTED, PendingSendState.UNKNOWN)
                    }.mapTo(mutableSetOf()) { it.id }
            // Fix #1446 follow-up: a restored legacy ACK is not a newly observed live turn.
            // Placement is independent of delivery proof; retain the exact-only receipt.
            val restoredAcceptedReceiptIds =
                receiptRows
                    .filter { it.state == PendingSendState.ACCEPTED && it.requiresExactReconciliation }
                    .mapTo(mutableSetOf()) { it.id }
            val receiptCandidates =
                if (cached) {
                    emptyList()
                } else {
                    receiptRows
                        .filter {
                            it.id !in visibleIds &&
                                // Do not let an idless uncertain receipt claim a repeated REST row by text.
                                (
                                    (it.state != PendingSendState.UNKNOWN && !it.requiresExactReconciliation) ||
                                        it.userRowId != null
                                ) &&
                                it.state in
                                setOf(PendingSendState.SENDING, PendingSendState.ACCEPTED, PendingSendState.UNKNOWN)
                        }.map {
                            ChatMessage(
                                id = it.id,
                                role = MessageRole.USER,
                                content = it.text,
                                attachments = it.attachments,
                                timestamp = it.createdAt,
                                serverRowId = it.userRowId,
                            )
                        }
                }
            val receiptCandidateIds = receiptCandidates.map { it.id }.toSet()
            val exactOnlyIds =
                receiptRows
                    .filter { it.state == PendingSendState.UNKNOWN || it.requiresExactReconciliation }
                    .mapTo(mutableSetOf()) { it.id }
            // A restored, unanchored pending row must not claim an unrelated same-text
            // canonical occurrence, even when it has no receipt at all.
            exactOnlyIds.addAll(
                snapshot.messages
                    .filter { it.isRestoredUnconfirmed && it.messageProvenance == MessageProvenance.LOCAL_PENDING }
                    .map { it.id },
            )
            val computed =
                withContext(historyDispatcher) {
                    val mapped = mapPage(snapshot.messages)
                    val currentById = snapshot.messages.associateBy { it.id }
                    // Durable provenance distinguishes new unsent prompts after process death.
                    // Legacy UUID-only USER rows remain unconfirmed, but restored placement is
                    // independent of delivery: UNKNOWN must not pin old prompts after fresh replies.
                    val page =
                        if (cached) {
                            mapped.map { message ->
                                val receipt = receiptsById[message.id]
                                val coldPendingOrphan =
                                    message.role == MessageRole.USER &&
                                        message.messageProvenance == MessageProvenance.LOCAL_PENDING &&
                                        message.canonicalRestId == null &&
                                        message.localAnchorOrder == null &&
                                        message.localPredecessorId == null &&
                                        !message.isPermanentlyLocal() &&
                                        (
                                            receipt == null ||
                                                (
                                                    receipt.state == PendingSendState.ACCEPTED &&
                                                        receipt.requiresExactReconciliation
                                                )
                                        )
                                message.copy(
                                    isHistoricalCache =
                                        when {
                                            currentById[message.id]?.isHistoricalCache == false -> false
                                            message.isPermanentlyLocal() -> false
                                            message.messageProvenance == MessageProvenance.LOCAL_PENDING -> false
                                            message.canonicalRestId != null -> true
                                            message.role == MessageRole.USER -> false
                                            else -> true
                                        },
                                    isRestoredUnconfirmed =
                                        when {
                                            message.role != MessageRole.USER ||
                                                message.canonicalRestId != null ||
                                                message.isPermanentlyLocal() ||
                                                (
                                                    message.messageProvenance == MessageProvenance.LOCAL_PENDING &&
                                                        !coldPendingOrphan
                                                ) ||
                                                (
                                                    message.id in receiptBackedIds &&
                                                        message.id !in restoredAcceptedReceiptIds
                                                ) -> {
                                                false
                                            }

                                            currentById[message.id] != null -> {
                                                currentById.getValue(message.id).isRestoredUnconfirmed
                                            }

                                            else -> {
                                                true
                                            }
                                        },
                                )
                            }
                        } else {
                            mapped
                        }
                    // Protect both incoming and existing candidates in every matching pass,
                    // including cache-local deduplication when REST arrived first.
                    val contentMatchExcludedIds =
                        exactOnlyIds +
                            page
                                .filter {
                                    it.isRestoredUnconfirmed &&
                                        it.messageProvenance == MessageProvenance.LOCAL_PENDING
                                }.map { it.id }
                    val merged =
                        if (cached) {
                            mergeCachedTranscriptPage(
                                page,
                                snapshot.messages,
                                contentMatchExcludedIds = contentMatchExcludedIds,
                            )
                        } else {
                            val offered = snapshot.messages + receiptCandidates
                            mergeTranscriptWithLive(
                                page,
                                offered,
                                chronological = !prepend,
                                preserveLiveIds = true,
                                contentMatchExcludedIds = contentMatchExcludedIds,
                                // #1520: a fresh server page proves which displayed row ids were re-issued;
                                // receipt-only candidates have no bubble, so they cannot duplicate.
                                supersededRowIds =
                                    if (prepend) {
                                        emptySet()
                                    } else {
                                        reissuedRowIds(page, snapshot.messages, pageIsNewest, pageIsComplete)
                                    },
                            ).filterNot { it.id in receiptCandidateIds && it.canonicalRestId == null }
                        }
                    val stableMessages = if (merged == snapshot.messages) snapshot.messages else merged
                    Triple(page, stableMessages, hydrateTodosFromMessages(merged).ifEmpty { snapshot.todos })
                }
            if (!isCurrent()) return null
            var applied = false
            _uiState.update { current ->
                applied = isCurrent() && current.messages === snapshot.messages && current.todos === snapshot.todos
                if (applied) current.copy(messages = computed.second, todos = computed.third) else current
            }
            if (applied) {
                ChatImageDiagnostics.history(snapshot.messages, computed.first, computed.second, cached)
                if (!cached) releaseUnreferencedSnapshots()
                return computed.first
            }
        }
        return null
    }

    private fun publishHistoryAvailability() {
        _uiState.update { it.copy(hasOlderMessages = cacheHasOlder || serverHasOlder) }
    }

    private fun resetTimelineState() {
        timelineJob?.cancel()
        historyWindowJob?.cancel()
        receiptLookupJob?.cancel()
        receiptLookupJob = null
        receiptLookupCursor = 0L
        activeTimelineRequestSequence = ++timelineRequestSequence
        activeHistoryWindowRequestSequence = ++historyWindowRequestSequence
        _timelineState.value = ChatTimelineState()
    }

    private suspend fun readCachedPage(
        sessionId: String,
        generation: Long,
        isCurrent: () -> Boolean = { isCurrentSessionRequest(sessionId, generation) },
    ): Boolean {
        val before = cacheCursor
        // Room suspend queries own their IO executor; entity mapping/dedup runs on Default.
        val page = withContext(historyDispatcher) { repo.loadPage(sessionId, before, MESSAGE_PAGE_SIZE) }
        val valid = { isCurrent() && cacheCursor == before }
        if (!valid()) return false
        mergeHistoryPage(valid, cached = true) {
            // #1432: Room retains host references, not connection-bound download URLs.
            page.messages.map { message ->
                when {
                    message.role == MessageRole.USER && message.attachments.isNullOrEmpty() -> {
                        message.copy(
                            attachments =
                                userImageAttachments(
                                    message.content,
                                    ::gatewayMediaUrl,
                                ).takeIf { it.isNotEmpty() },
                        )
                    }

                    // #1696: Room keeps the raw MEDIA: directive — derive the
                    // attachment against the current connection, like REST rows.
                    message.role == MessageRole.ASSISTANT -> {
                        message.withHostMedia(::gatewayMediaUrl)
                    }

                    else -> {
                        message
                    }
                }
            }
        } ?: return false
        if (!valid()) return false
        cacheCursor = page.cursor
        cacheHasOlder = page.hasOlder
        cacheLoaded = true
        publishHistoryAvailability()
        return true
    }

    private fun loadCachedMessages(
        sessionId: String,
        generation: Long,
    ): Job {
        cacheJob?.cancel()
        return viewModelScope
            .launch {
                try {
                    readCachedPage(sessionId, generation)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isCurrentSessionRequest(sessionId, generation)) {
                        // The first read can be retried by the same older-history action.
                        cacheHasOlder = true
                        publishHistoryAvailability()
                        _uiState.update { it.copy(errorMessage = "Failed to load cached messages: ${e.message}") }
                    }
                } finally {
                    if (isCurrentSessionRequest(sessionId, generation) && _uiState.value.messages.isNotEmpty()) {
                        _uiState.update { it.copy(isLoading = false) }
                    }
                }
            }.also { cacheJob = it }
    }

    private fun loadSessionMessages(
        sessionId: String,
        generation: Long,
    ): Job {
        if (activeHydrationRequestSequence != 0L && cacheJob?.isActive == true) {
            cacheJob?.cancel()
            if (!cacheLoaded) loadCachedMessages(sessionId, generation)
        }
        val requestSequence = ++hydrationRequestSequence
        activeHydrationRequestSequence = requestSequence
        hydrationJob?.cancel()
        receiptLookupJob?.cancel()
        receiptLookupJob = null
        olderJob?.cancel()
        syncJob?.cancel()
        isSyncingMessages = false
        syncRequested = false
        _uiState.update { it.copy(isLoadingOlder = false) }
        val valid = { isCurrentHydration(sessionId, generation, requestSequence) }
        return viewModelScope
            .launch {
                try {
                    val latestResult = fetchMessagePage(sessionId, 0, MESSAGE_PAGE_SIZE, order = "latest")
                    if (!valid()) return@launch
                    // Backends without stable latest IDs use the legacy absolute-position protocol.
                    val useLatest =
                        latestResult is NetworkResult.Success &&
                            latestResult.data.pagination?.order == "latest" &&
                            latestResult.data.messages.all { it.id != null }
                    val (result, requestedOffset) =
                        if (useLatest || latestResult is NetworkResult.Failure) {
                            latestResult to 0
                        } else {
                            val count = fetchServerMessageCount(sessionId, generation, requestSequence)
                            if (!valid()) return@launch
                            val offset = (count - MESSAGE_PAGE_SIZE).coerceAtLeast(0)
                            fetchMessagePage(sessionId, offset, MESSAGE_PAGE_SIZE) to offset
                        }
                    if (!valid()) return@launch
                    when (result) {
                        is NetworkResult.Success -> {
                            val serverOffset = result.data.pagination?.offset ?: result.data.offset ?: requestedOffset
                            val raw = result.data.messages
                            val page =
                                mergeHistoryPage(
                                    valid,
                                    pageIsNewest = useLatest && serverOffset == 0,
                                    pageIsComplete = raw.size < MESSAGE_PAGE_SIZE,
                                ) { current ->
                                    mapServerMessages(
                                        sessionId,
                                        raw,
                                        serverOffset,
                                        useLatest,
                                        current,
                                        activeReplyTarget =
                                            ReplyNotificationTracker.getTarget(
                                                getApplication(),
                                                replyNotificationScopeId(),
                                                sessionId,
                                            ),
                                        mediaUrl = ::gatewayMediaUrl,
                                    )
                                } ?: return@launch
                            persistHistoryPage(page, sessionId, raw.userSubmissionIds())
                            if (!valid()) return@launch
                            latestPaging = useLatest
                            pagingProtocolProbed = true
                            // Cursor counts RAW rows, including hidden reasoning/placeholder rows.
                            loadedMessageOffset = if (useLatest) serverOffset + raw.size else serverOffset
                            serverHasOlder = raw.isNotEmpty() &&
                                if (useLatest) raw.size >= MESSAGE_PAGE_SIZE else serverOffset > 0
                            markSessionServerPresence()
                            publishHistoryAvailability()
                            hydratedGeneration = generation
                            historyReadGeneration = generation
                            Log.i(
                                TAG,
                                "transcript page (${raw.size} rows) loaded, ${resumeElapsedMs()}ms since resume start",
                            )
                            finishResumeWhenHydrated(generation)
                        }

                        is NetworkResult.Failure -> {
                            val error = result.error.message
                            if (error.contains("404", ignoreCase = true) ||
                                error.contains("not found", ignoreCase = true)
                            ) {
                                serverHasOlder = false
                                publishHistoryAvailability()
                                hydratedGeneration = generation
                                historyReadGeneration = -1L
                                finishResumeWhenHydrated(generation)
                            } else {
                                if (hydratedGeneration == generation) hydratedGeneration = -1L
                                handleResumeFailure(sessionId, generation, "Failed to load messages: $error")
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (valid()) {
                        hydratedGeneration = -1L
                        handleResumeFailure(sessionId, generation, "Failed to load messages: ${e.message}")
                    }
                } finally {
                    if (valid()) _uiState.update { it.copy(isLoading = false) }
                }
            }.also { hydrationJob = it }
    }

    /** Only a user row can confirm a send. */
    private fun List<SessionMessage>.userSubmissionIds(): List<String> =
        filter { it.role == "user" }.flatMap { it.submissionIds }

    private suspend fun persistHistoryPage(
        page: List<ChatMessage>,
        sessionId: String,
        submissionIds: List<String>,
    ) {
        val scope = sendScope()
        val generation = sessionGeneration
        // A mapped page can reuse a live WS message. Never overwrite its newer persisted
        // version with the snapshot used for mapping; WS owns persistence of those IDs.
        val pageIds = page.mapNotNull { it.canonicalRestId }.toSet()
        val aliases = _uiState.value.messages.filter { it.restId in pageIds && !RestMessageId.isRest(it.id) }
        withContext(historyDispatcher) {
            repo.persistMessages(
                page.mapNotNull { message -> message.canonicalRestId?.let { message.copy(id = it, restId = null) } },
                sessionId,
            )
            repo.confirmIdentities(aliases, sessionId)
        }
        if (!isCurrentSessionRequest(sessionId, generation) || scope != sendScope()) return
        val scopedPending =
            sendStore.all().filter { it.scope == scope && it.sessionId == sessionId }
        val pageRowIds = page.mapNotNull { it.serverRowId }.toSet()
        val pageSubmissionIds = submissionIds.toSet()
        // Canonical rows can prove restored receipts by exact row or submission identity.
        (
            pendingSendIdsConfirmedByDurableAliases(aliases + page, scopedPending) +
                pendingSendIdsConfirmedByRowIds(pageRowIds, scopedPending) +
                pendingSendIdsConfirmedBySubmissionIds(pageSubmissionIds, scopedPending)
        ).forEach { id ->
            removePendingSend(id)
            // Read together with another one, it has no row of its own.
            if (scopedPending.any { it.id == id && it.correctionId != null }) removeUnconfirmedBubble(id)
        }
        publishPendingSends()
        drainPendingQueue()
        reconcileOlderPendingReceipts(sessionId)
    }

    /** Confirm acknowledged rows outside the latest page without replacing the visible transcript. */
    private fun reconcileOlderPendingReceipts(sessionId: String) {
        if (receiptLookupJob?.isActive == true) return
        val scope = sendScope()
        val generation = sessionGeneration
        val requestSequence = activeHydrationRequestSequence
        val profile = AuthManager.activeProfileId.value ?: AuthManager.DEFAULT_PROFILE_ID
        val api = ApiClient.hermesApi
        val eligibleStates = setOf(PendingSendState.SENDING, PendingSendState.ACCEPTED, PendingSendState.UNKNOWN)
        val candidates =
            sendStore.all().filter {
                it.scope == scope && it.sessionId == sessionId && it.state in eligibleStates &&
                    it.userRowId != null && it.userRowId in 1L..Int.MAX_VALUE.toLong()
            }
        val rowIds = candidates.mapNotNull { it.userRowId }.distinct().sorted()
        // Rotate a bounded batch so one unavailable old row cannot starve later receipts.
        val batch =
            (rowIds.filter { it > receiptLookupCursor } + rowIds.filter { it <= receiptLookupCursor })
                .take(MAX_PENDING_RECEIPT_LOOKUPS)
        if (batch.isEmpty()) return
        val valid = {
            isCurrentHydration(sessionId, generation, requestSequence) && scope == sendScope()
        }
        receiptLookupJob =
            viewModelScope.launch {
                for (rowId in batch) {
                    if (!valid()) return@launch
                    receiptLookupCursor = rowId
                    try {
                        val result =
                            withContext(ioDispatcher) {
                                safeApiRead {
                                    api.getSessionMessagesAround(sessionId, rowId.toInt(), profile, limit = 1)
                                }
                            }
                        if (!valid()) return@launch
                        if (result !is NetworkResult.Success) continue
                        val response = result.data
                        if ((response.session_id != null && response.session_id != sessionId) ||
                            (response.profile != null && response.profile != profile) ||
                            (response.pagination.row_id != null && response.pagination.row_id.toLong() != rowId) ||
                            response.messages.size != 1 ||
                            response.messages.none { it.id?.toLong() == rowId && it.role == "user" }
                        ) {
                            continue
                        }
                        // Only retire the captured receipt, not a replacement created during the request.
                        val proven = candidates.filter { it.userRowId == rowId }
                        sendStore
                            .all()
                            .filter { current ->
                                current in proven && current.state in eligibleStates
                            }.forEach { removePendingSend(it.id) }
                        drainPendingQueue()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Missing/unsupported endpoints and transient failures leave delivery unknown.
                    }
                }
            }
    }

    // ── Session resume recovery (desktop parity) ─────────────────────────

    /**
     * Persists the in-flight streaming message as-is (isStreaming=false) so an
     * interrupted turn keeps the text the user already saw on screen. No-op
     * when there is no streaming content/reasoning to save. (Issue #842
     * follow-up: replaces the old tool.start orphan seal — the streaming
     * message now survives tool calls, so interrupts are the only path that
     * would otherwise drop the partial text.)
     */
    private fun sealStreamingMessageIfAny(): ChatMessage? {
        val streaming = _streamingState.value.streamingMessage ?: return null
        if (streaming.content.isBlank() && streaming.reasoningText.isBlank()) return null
        val finalized =
            streaming
                .copy(
                    isStreaming = false,
                    finishTimestamp = System.currentTimeMillis(),
                ).withHostMedia(::gatewayMediaUrl)
        _uiState.update { it.copy(messages = (it.messages + finalized).dedupeById()) }
        val sid = _uiState.value.currentSessionId
        if (sid != null) {
            viewModelScope.launch(ioDispatcher) {
                repo.persistMessage(finalized, sid)
            }
        }
        return finalized
    }

    /**
     * A clarify or approval wait keeps the gateway `running` while the agent
     * waits for the user. The run-state reconciliation must not re-arm typing
     * under the prompt card. `_session_info` does not carry `pending_approval`,
     * so the open approval card in the current turn is the live-path signal.
     */
    private fun isAwaitingUserInput(payload: Map<*, *>): Boolean {
        if (payload["pending_clarify"] != null || payload["pending_approval"] != null) return true
        val state = _uiState.value
        if (state.clarifyRequest != null) return true
        val turnStart = state.messages.indexOfLast { it.isUserTurnBoundary() } + 1
        return state.messages.drop(turnStart).any { it.approvalInfo != null }
    }

    /**
     * The gateway's live `session.info.running` is authoritative. A reconnect can
     * miss `message.complete`; without this reconciliation the transcript keeps
     * the old typing tail forever even though the server has already finished.
     *
     * `running=true` re-arms the live tail after a mid-turn resume. `running=false`
     * drains any buffered tail into the transcript and retires the streaming state.
     */
    private fun reconcileServerRunState(running: Boolean) {
        if (running) {
            if (_streamingState.value.streamingMessage == null) {
                _uiState.update { state ->
                    if (state.isAgentTyping || state.clarifyRequest != null) {
                        state
                    } else {
                        state.copy(isAgentTyping = true)
                    }
                }
            }
            return
        }

        val state = _uiState.value
        val streaming = _streamingState.value
        val hasLiveTail =
            state.isAgentTyping ||
                streaming.streamingMessage != null ||
                streaming.isThinking ||
                streaming.isReasoning
        if (!hasLiveTail) return

        streamingController.flushPendingTransition()
        val live = _streamingState.value.streamingMessage
        var fallback: ChatMessage? = null
        if (live != null && live.content.isNotBlank()) {
            val latest = _uiState.value
            val turnStart = latest.messages.indexOfLast { it.isUserTurnBoundary() } + 1
            val matching =
                latest.messages.drop(turnStart).lastOrNull { existing ->
                    val liveText = live.content.trim()
                    existing.role == MessageRole.ASSISTANT &&
                        (existing.id == live.id || existing.content.trim().startsWith(liveText))
                }
            fallback = matching ?: sealStreamingMessageIfAny()
        }

        // Keep the sealed row as the base for a late authoritative completion.
        // Otherwise `message.complete` would mint a second row for the same answer.
        _streamingState.update { StreamingState(interruptedMessage = fallback) }
        streamingController.resetStreaming()
        _uiState.update {
            it.copy(
                isAgentTyping = false,
                isThinking = false,
                thinkingText = "",
            )
        }
    }

    private fun resetSessionState(
        sessionId: String?,
        title: String,
        isLoading: Boolean,
        isReadOnlyTranscript: Boolean = false,
        preserveDetachedMint: Boolean = true,
    ): Long {
        // Switching chat or agent drops the composer. An unsent screen picture goes with it.
        discardUnsentScreenCaptures()
        val previousGeneration = sessionGeneration
        val departingPrompt = pendingInitialPrompt
        if (preserveDetachedMint &&
            conversation is ActiveConversation.Minting &&
            departingPrompt != null
        ) {
            detachedMintsByGeneration[previousGeneration] =
                DetachedMint(
                    scope = sendScope(),
                    prompt = departingPrompt,
                )
        }
        val generation = ++sessionGeneration
        replyPauseJob?.cancel()
        replyPauseJob = null
        replyPaused = false
        val composerScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        // A slow drain belongs to the old session and must not block the resumed queue.
        queueDrainJob?.cancel()
        queueDrainJob = null
        connectionOperationDelegate.reset()
        subagentsDelegate.closeSubagentTranscript()
        sessionControlDelegate.reset()
        mainTurnBusy = false
        activeMainTurnId = null
        lastCompletedMainTurnId = null
        lastMainCompletionAt = 0L
        cancelResumeRetry()
        contextUsageJob?.cancel()
        contextUsageJob = null
        modelGeneration++
        activeTurnModelGeneration = modelGeneration
        contextDetailJob?.cancel()
        contextDetailJob = null
        contextDetailOwner = null
        cancelAccountUsageRefresh()
        lastConfirmedSessionModel = null
        pendingDraftModelPick = null
        modelSwitchDelegate.reset()
        resumedGeneration = -1L
        hydratedGeneration = -1L
        catalogCwd = null
        pendingInitialPrompt = null
        pendingNewConversationSend = null
        // A reset always ends the previous conversation; callers immediately bind Draft/Minting/Bound as needed.
        conversation = ActiveConversation.Unbound(generation = generation)
        afterDraftMintActions.clear()
        ActiveSessionHolder.clear()
        cacheJob?.cancel()
        hydrationJob?.cancel()
        olderJob?.cancel()
        syncJob?.cancel()
        resetTimelineState()
        activeHydrationRequestSequence = 0L
        cacheCursor = null
        cacheHasOlder = false
        cacheLoaded = false
        serverHasOlder = false
        loadedMessageOffset = 0
        latestPaging = false
        pagingProtocolProbed = false
        isSyncingMessages = false
        syncRequested = false
        streamingController.resetStreaming()
        _streamingState.value = StreamingState()
        _uiState.update {
            it.copy(
                messages = emptyList(),
                isSessionReady = false,
                isDraftSession = false,
                isReadOnlyTranscript = isReadOnlyTranscript,
                currentSessionId = sessionId,
                composerScope = composerScope,
                conversationScope = composerScope,
                composerSessionId = sessionId,
                composerGeneration = generation,
                chatTitle = title,
                isAgentTyping = false,
                isSending = false,
                queueHeld = false,
                isThinking = false,
                thinkingText = "",
                isLoading = isLoading,
                isLoadingOlder = false,
                hasOlderMessages = false,
                streamingMessage = null,
                errorMessage = null,
                replyFailure = null,
                replyFailureProjection = null,
                openError = null,
                clarifyRequest = null,
                sudoPrompt = null,
                secretPrompt = null,
                showSessionPicker = false,
                showModelPicker = false,
                modelPickerLoading = false,
                modelSwitchConfirmMessage = null,
                undoConfirmCount = null,
                modelPickerCanUseDefault = false,
                isModelResetPending = false,
                currentSessionModel = null,
                currentModelCapabilities = null,
                reasoningLevel = null,
                reasoningWireLevel = null,
                pendingReasoningLevel = null,
                fastMode = false,
                isFastModeChanging = false,
                terminalBackend = null,
                usedContextTokens = null,
                fullContextTokens = null,
                contextBreakdown = null,
                isContextDetailLoading = false,
                contextDetailError = null,
                compressionCount = null,
                sessionUsage = null,
                accountUsage = null,
                accountUsageFetchedAtMs = null,
                isAccountUsageLoading = false,
                // #1433: compaction state belongs to the session being left.
                isCompressing = false,
                compressionStatus = null,
                pendingAttachments = emptyList(),
                composerTextToRestore = null,
                reactionKind = null,
                subagentIndicators = emptyList(),
                delegationOutcomes = emptyList(),
                todos = emptyList(),
                backgroundProcesses = emptyList(),
                killingProcessId = null,
                resumeError = null,
                isResumeRetrying = false,
                pendingPrefillText = null,
                promptSuggestion = null,
                replyTarget = null,
                stagedProject = null,
                sessionProjectId = null,
                explicitProjectId = null,
                failedProjectAssignmentId = null,
                isMovingProject = false,
            )
        }
        projectMembershipRevision.incrementAndGet()
        publishPendingSends()
        return generation
    }

    private fun resumeSession(
        sessionId: String,
        generation: Long,
    ) {
        resumedGeneration = -1L
        hydratedGeneration = -1L
        resumeStartedAtNanos = System.nanoTime()
        _uiState.update { it.copy(isSessionReady = false) }
        val requestSequence = ++resumeRequestSequence
        activeResumeRequestSequence = requestSequence
        val connectionCheckpoint = connectionOperationDelegate.resumeCheckpoint()
        val profile = AuthManager.activeProfileId.value
        val params =
            SessionResumeParams(
                sessionId = sessionId,
                source = DESKTOP_SESSION_SOURCE,
                omitMessages = true,
                profile = profile?.takeIf { it.isNotBlank() },
            )
        viewModelScope.launch(ioDispatcher) {
            wsClient.send(
                RpcMethods.SESSION_RESUME,
                params,
                onSent = { id ->
                    trackSessionRequest(
                        id = id,
                        method = WsMethods.SESSION_RESUME,
                        generation = generation,
                        resumeSequence = requestSequence,
                        sessionId = sessionId,
                        connectionCheckpoint = connectionCheckpoint,
                    )
                },
            )
        }
        loadSessionMessages(sessionId, generation)
    }

    private fun cancelResumeRetry() {
        resumeRetryJob?.cancel()
        resumeRetryJob = null
        resumeRetrySessionId = null
        resumeRetryAttempt = 0
    }

    private fun finishResumeWhenHydrated(generation: Long) {
        if (generation != sessionGeneration ||
            resumedGeneration != generation ||
            hydratedGeneration != generation
        ) {
            return
        }
        cancelResumeRetry()
        Log.i(TAG, "session ready after ${resumeElapsedMs()}ms")
        _uiState.update {
            it.copy(
                isLoading = false,
                isResumeRetrying = false,
                resumeError = null,
                errorMessage = null,
                isSessionReady = runtimeSessionId != null,
            )
        }
        if (historyReadGeneration == generation) showUnreadCorrections()
        drainPendingQueue()
    }

    private fun resumeRetryDelayMs(attempt: Int): Long =
        minOf(RESUME_RETRY_MAX_MS, RESUME_RETRY_BASE_MS * (1L shl attempt))

    /**
     * Bounded auto-retry for a failed session resume (mirrors the desktop's
     * use-route-resume). A failed resume — gateway RPC reject or REST
     * transcript failure — retries with exponential backoff (1s→2s→4s→8s),
     * capped at [MAX_RESUME_RETRIES]. After exhaustion the UI gets an
     * explicit error + manual Retry ([retryResumeSession]) instead of an
     * infinite spinner.
     *
     * Failures that PROVE the session is gone server-side — the resume RPC's
     * 4007 "session not found" (DB miss) and the REST transcript's 404 — are
     * terminal: retrying can never succeed, so they recover immediately with
     * a fresh chat ([recoverGoneSession]) instead of burning the budget.
     */

    private fun isDefinitiveSessionGone(message: String): Boolean =
        message.contains("session not found", ignoreCase = true) ||
            message.contains("404", ignoreCase = true)

    /**
     * The gateway definitively has no row for this session. Recover by
     * starting a fresh chat instead of dead-ending on a Retry button that
     * re-sends the same doomed key (the pre-fix behavior: 4007 popup whose
     * Retry never fixed anything). Dedupe: the WS reject and the REST 404 for
     * the same resume land close together — the first recovery switches
     * currentSessionId (on the create result), so a second call no-ops on the
     * sessionId guard; [sessionGoneRecoveryInFlight] closes the window before
     * that result lands.
     */
    private fun recoverGoneSession(sessionId: String) {
        if (_uiState.value.currentSessionId != sessionId) return
        if (sessionGoneRecoveryInFlight) return
        if (_uiState.value.messages.isNotEmpty()) {
            cancelResumeRetry()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isResumeRetrying = false,
                    resumeError = "Session not found on server (displaying cached messages)",
                )
            }
            return
        }
        sessionGoneRecoveryInFlight = true
        cancelResumeRetry()
        if (AuthManager.getLastOpenedSessionId() == sessionId) {
            AuthManager.clearLastOpenedSessionId()
        }
        _uiState.update {
            it.copy(
                isLoading = false,
                isResumeRetrying = false,
                resumeError = null,
            )
        }
        // createNewSession() clears messages immediately — queue the notice
        // until its result lands so the user actually sees it.
        pendingGoneSessionNotice = true
        // The gone-session notice is shown from the session.create reply, so create the session now.
        createNewSession(setLoading = false, mintNow = true)
    }

    /**
     * Issue #1463: the gateway reclaimed a live runtime (broadcast to every client). Invalidate ONLY the runtime
     * this chat is bound to: the event must name it explicitly, and a stored id alone never matches, so a newer
     * runtime already resumed for the same conversation survives a late reclaim. History, drafts and pending-send
     * receipts are kept; the existing resume error + Retry ([retryResumeSession]) rebinds the stored session.
     */
    private fun handleSessionReclaimed(event: WsEvent.SessionReclaimed) {
        val boundRuntime = runtimeSessionId ?: return
        if (event.sessionId != boundRuntime) return
        val current = _uiState.value.currentSessionId
        if (event.storedSessionId != null && current != null && event.storedSessionId != current) return
        mainTurnBusy = false
        clearBoundRuntimeId(sessionGeneration)
        ActiveSessionHolder.clear()
        resumedGeneration = -1L
        hydratedGeneration = -1L
        activeResumeRequestSequence = ++resumeRequestSequence
        // Late results/errors tied to the reclaimed runtime are rejected as stale.
        sessionGeneration++
        queueDrainJob?.cancel()
        queueDrainJob = null
        cancelResumeRetry()
        _uiState.update {
            it.copy(
                isSessionReady = false,
                isLoading = false,
                isAgentTyping = false,
                isThinking = false,
                isResumeRetrying = false,
                resumeError = "Live session was reclaimed by the server. Retry to reconnect.",
            )
        }
    }

    private fun handleResumeFailure(
        sessionId: String,
        generation: Long,
        errorMessage: String,
    ) {
        // Only handle if still on this session.
        if (!isCurrentSessionRequest(sessionId, generation)) return
        _uiState.update { it.copy(errorMessage = null, isSessionReady = false) }

        // New session → reset the counter for a fresh backoff cycle.
        if (resumeRetrySessionId != sessionId) {
            resumeRetrySessionId = sessionId
            resumeRetryAttempt = 0
        }

        // A definitive "session not found" (4007 RPC / 404 REST) is permanent:
        // no backoff will fix it — recover with a fresh chat right away.
        if (isDefinitiveSessionGone(errorMessage)) {
            recoverGoneSession(sessionId)
            return
        }

        if (resumeRetryAttempt >= MAX_RESUME_RETRIES) {
            // Exhausted — surface the error + manual Retry affordance.
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isResumeRetrying = false,
                    resumeError = errorMessage,
                    errorMessage = null,
                )
            }
            return
        }

        // A WS RPC reject and the REST transcript failure for the same resume
        // land close together — treat them as ONE failure: if a retry is
        // already armed for this session, don't double-count or re-schedule.
        if (resumeRetrySessionId == sessionId && resumeRetryJob?.isActive == true) {
            return
        }

        val delayMs = resumeRetryDelayMs(resumeRetryAttempt)
        resumeRetryAttempt++
        Log.w(TAG, "resume attempt failed after ${resumeElapsedMs()}ms; retry $resumeRetryAttempt in ${delayMs}ms")

        _uiState.update {
            it.copy(
                isLoading = false,
                isResumeRetrying = true,
                resumeError = null,
                errorMessage = null,
            )
        }

        resumeRetryJob?.cancel()
        resumeRetryJob =
            viewModelScope.launch {
                delay(delayMs)
                // Re-check liveness at fire time: the user may have switched
                // sessions or the gateway may have reconnected meanwhile.
                if (!isCurrentSessionRequest(sessionId, generation)) return@launch

                _uiState.update { it.copy(isResumeRetrying = false) }
                if (_uiState.value.messages.isEmpty()) {
                    _uiState.update { it.copy(isLoading = true) }
                }
                // Retry the full resume: rebind the runtime via WS + refresh
                // the transcript via REST. Both are idempotent.
                resumeSession(sessionId, generation)
            }
    }

    /**
     * Manual retry after the bounded auto-retry exhausted. Clears the
     * exhausted latch and starts a fresh backoff cycle (mirrors the desktop's
     * resumeSession: reconnect / reselect / Retry all reset the counter).
     */
    fun retryResumeSession() {
        val sessionId = _uiState.value.currentSessionId
        if (sessionId == null) {
            createNewSession()
            return
        }
        val generation = sessionGeneration
        cancelResumeRetry()
        _uiState.update {
            it.copy(
                resumeError = null,
                isResumeRetrying = false,
                isLoading = true,
            )
        }
        resumeSession(sessionId, generation)
    }

    fun loadOlderMessages() {
        val state = _uiState.value
        val sessionId = state.currentSessionId ?: return
        if (!state.hasOlderMessages || state.isLoadingOlder || olderJob?.isActive == true) return
        if (cacheJob?.isActive == true) return
        val fromCache = cacheHasOlder || !cacheLoaded
        if (!fromCache && (hydrationJob?.isActive == true || isSyncingMessages || !serverHasOlder)) return
        val generation = sessionGeneration
        val requestSequence = activeHydrationRequestSequence
        val valid = { isCurrentHydration(sessionId, generation, requestSequence) }
        _uiState.update { it.copy(isLoadingOlder = true) }
        olderJob =
            viewModelScope.launch {
                try {
                    while (cacheHasOlder || !cacheLoaded) {
                        val beforeMessages = _uiState.value.messages
                        if (!readCachedPage(sessionId, generation, valid)) return@launch
                        val afterMessages = _uiState.value.messages
                        val addedRows =
                            withContext(historyDispatcher) {
                                val previousIds = beforeMessages.mapTo(HashSet()) { it.id }
                                afterMessages.any { it.id !in previousIds }
                            }
                        if (!valid()) return@launch
                        if (addedRows) return@launch
                        // Hydration persists canonical rows behind the local cache cursor. Consume
                        // those already-visible echoes without spending another older-history action.
                    }
                    if (hydrationJob?.isActive == true || isSyncingMessages || !serverHasOlder) return@launch
                    // Cache reads may suspend through hydration/sync; use the current server cursor.
                    val useLatest = latestPaging
                    val oldOffset = loadedMessageOffset
                    val offset = if (useLatest) oldOffset else (oldOffset - MESSAGE_PAGE_SIZE).coerceAtLeast(0)
                    val limit = if (useLatest) MESSAGE_PAGE_SIZE else oldOffset - offset
                    if (limit <= 0) return@launch
                    val result = fetchMessagePage(sessionId, offset, limit, order = if (useLatest) "latest" else null)
                    if (!valid()) return@launch
                    when (result) {
                        is NetworkResult.Success -> {
                            val returnedOffset = result.data.pagination?.offset ?: result.data.offset ?: offset
                            val raw = result.data.messages
                            val page =
                                mergeHistoryPage(valid, prepend = true) { current ->
                                    mapServerMessages(
                                        sessionId,
                                        raw,
                                        returnedOffset,
                                        useLatest,
                                        current,
                                        isPagingOlder = true,
                                        activeReplyTarget =
                                            ReplyNotificationTracker.getTarget(
                                                getApplication(),
                                                replyNotificationScopeId(),
                                                sessionId,
                                            ),
                                        mediaUrl = ::gatewayMediaUrl,
                                    )
                                } ?: return@launch
                            persistHistoryPage(page, sessionId, raw.userSubmissionIds())
                            if (!valid()) return@launch
                            loadedMessageOffset = if (useLatest) returnedOffset + raw.size else returnedOffset
                            serverHasOlder = raw.isNotEmpty() &&
                                if (useLatest) {
                                    loadedMessageOffset > oldOffset && raw.size >= limit
                                } else {
                                    returnedOffset < oldOffset && returnedOffset > 0
                                }
                            publishHistoryAvailability()
                        }

                        is NetworkResult.Failure -> {
                            _uiState.update {
                                it.copy(
                                    errorMessage = "Failed to load older messages: ${result.error.message}",
                                )
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (valid()) {
                        _uiState.update {
                            it.copy(
                                errorMessage = "Failed to load older messages: ${e.message}",
                            )
                        }
                    }
                } finally {
                    if (valid()) _uiState.update { it.copy(isLoadingOlder = false) }
                }
            }
    }

    fun syncCurrentSession() {
        if (!sessionHasServerPresence) return
        val state = _uiState.value
        val sessionId = state.currentSessionId ?: return
        if (isSyncingMessages) {
            // #2251: a completion can land while an earlier sync is still in flight, and that
            // sync's page may predate the delivery it must confirm. Run one more pass after it.
            syncRequested = true
            return
        }
        if (hydrationJob?.isActive == true || state.isLoading) return
        if (state.isLoadingOlder || state.isAgentTyping) return
        if (_streamingState.value.streamingMessage != null) return
        val generation = sessionGeneration
        val requestSequence = activeHydrationRequestSequence
        val valid = { isCurrentHydration(sessionId, generation, requestSequence) }
        // #1427: acceptance alone is normal live UX. Only a completed turn followed by
        // successful history verification can move its still-unmatched receipts into recovery.
        // Capture the rows before suspending so a later prompt/retry cannot be quarantined.
        val completionAt = lastMainCompletionAt
        val completedTurnEpoch = mainTurnEpoch
        val unverifiedAccepted =
            sendStore.all().filter {
                it.scope == sendScope() &&
                    it.sessionId == sessionId &&
                    it.state == PendingSendState.ACCEPTED &&
                    it.createdAt <= completionAt &&
                    acceptedTurnEpochById[it.id]?.let { epoch -> epoch <= completedTurnEpoch } == true
            }
        val nextOffset =
            if (latestPaging) {
                0
            } else {
                state.messages
                    .mapNotNull { serverMessageIndex(it.canonicalRestId ?: it.id, sessionId) }
                    .maxOrNull()
                    ?.plus(1)
                    ?: loadedMessageOffset
            }
        isSyncingMessages = true
        syncJob =
            viewModelScope.launch {
                try {
                    var useLatest = latestPaging
                    var switchedToLatest = false
                    // #1568: a chat created in-app is never hydrated, so its first sync would persist
                    // absolute-position ids that a cold start (order=latest row ids) cannot match.
                    var probed: NetworkResult<SessionMessagesResponse>? = null
                    if (!useLatest && !pagingProtocolProbed) {
                        val probe = fetchMessagePage(sessionId, 0, MESSAGE_PAGE_SIZE, "latest")
                        if (!valid()) return@launch
                        if (probe is NetworkResult.Success) {
                            if (probe.data.pagination?.order == "latest" && probe.data.messages.all { it.id != null }) {
                                useLatest = true
                                switchedToLatest = true
                                probed = probe
                            } else {
                                pagingProtocolProbed = true
                            }
                        }
                    }
                    val result =
                        probed ?: fetchMessagePage(
                            sessionId,
                            if (useLatest) 0 else nextOffset,
                            MESSAGE_PAGE_SIZE,
                            if (useLatest) "latest" else null,
                        )
                    if (!valid()) return@launch
                    if (result is NetworkResult.Success) {
                        val offset = result.data.pagination?.offset ?: result.data.offset ?: nextOffset
                        val page =
                            mergeHistoryPage(
                                valid,
                                pageIsNewest = useLatest && offset == 0,
                                pageIsComplete = result.data.messages.size < MESSAGE_PAGE_SIZE,
                            ) { current ->
                                mapServerMessages(
                                    sessionId,
                                    result.data.messages,
                                    offset,
                                    useLatest,
                                    current,
                                    // Sync fetches recent replies, so confirm live completion identities.
                                    isPagingOlder = false,
                                    activeReplyTarget =
                                        ReplyNotificationTracker.getTarget(
                                            getApplication(),
                                            replyNotificationScopeId(),
                                            sessionId,
                                        ),
                                    mediaUrl = ::gatewayMediaUrl,
                                )
                            } ?: return@launch
                        persistHistoryPage(page, sessionId, result.data.messages.userSubmissionIds())
                        if (switchedToLatest && valid()) {
                            latestPaging = true
                            pagingProtocolProbed = true
                            // Same cursor bookkeeping as hydration: counts RAW rows from the end.
                            loadedMessageOffset = offset + result.data.messages.size
                            serverHasOlder = result.data.messages.size >= MESSAGE_PAGE_SIZE
                            publishHistoryAvailability()
                        }
                        val isIdle = !mainTurnBusy && !replyPaused
                        if (valid() && isIdle && mainTurnEpoch == completedTurnEpoch) {
                            unverifiedAccepted.forEach { receipt ->
                                // A gateway-issued user_row_id means the row is stored: never walk back to UNKNOWN.
                                if (canDemoteAcceptedReceipt(receipt) && sendStore.all().any { it == receipt }) {
                                    markPendingSend(receipt.id, PendingSendState.UNKNOWN)
                                }
                            }
                            // An answer that came during this sync asked for another: this page may be too old.
                            if (!syncRequested) showUnreadCorrections()
                        }
                        // Never derive the older cursor from displayed rows or reset it to this latest page.
                        // Append-only growth shifts from-end offsets toward newer rows: the next older
                        // request may overlap, but stable IDs remove echoes without skipping any history.
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (valid()) _uiState.update { it.copy(errorMessage = "Failed to sync messages: ${e.message}") }
                } finally {
                    if (valid()) isSyncingMessages = false
                    if (syncRequested) {
                        syncRequested = false
                        if (valid()) syncCurrentSession()
                    }
                }
            }
    }

    internal fun onModelSwitchInitiated() {
        modelGeneration++
        contextUsageJob?.cancel()
        contextUsageJob = null
        _uiState.update { it.copy(fullContextTokens = null) }
    }

    private fun isCurrentContextOwner(
        sessionId: String,
        targetSessionGeneration: Long,
        targetModelGeneration: Long,
        targetRequestSequence: Long,
    ): Boolean =
        targetSessionGeneration == sessionGeneration &&
            targetModelGeneration == modelGeneration &&
            targetRequestSequence == contextFetchSequence &&
            _uiState.value.currentSessionId == sessionId &&
            contextUsageOwner?.let { owner ->
                owner.scope == AuthManager.currentDataScope() && owner.runtimeId == runtimeSessionId &&
                    (owner.scope != null || owner.profile == AuthManager.activeProfileId.value)
            } == true

    private fun isCurrentContextFetch(
        sessionId: String,
        targetSessionGeneration: Long,
        targetModelGeneration: Long,
        targetRequestSequence: Long,
    ): Boolean =
        isCurrentContextOwner(
            sessionId,
            targetSessionGeneration,
            targetModelGeneration,
            targetRequestSequence,
        ) && contextUsageOwner?.model == _uiState.value.currentSessionModel

    internal fun isMatchingModel(
        currentModel: String?,
        info: com.m57.hermescontrol.data.model.ModelInfoResponse?,
    ): Boolean {
        if (currentModel.isNullOrBlank() || info == null || info.model.isNullOrBlank()) {
            return false
        }
        val restModel = info.model
        val restProvider = info.provider
        return if (currentModel.contains('/')) {
            val curProvider = currentModel.substringBefore('/')
            val curModel = currentModel.substringAfter('/')
            if (!restProvider.isNullOrBlank()) {
                curProvider.equals(restProvider, ignoreCase = true) &&
                    curModel.equals(restModel, ignoreCase = true)
            } else {
                curModel.equals(restModel, ignoreCase = true)
            }
        } else {
            currentModel.equals(restModel, ignoreCase = true)
        }
    }

    internal fun isMatchingRpcModel(
        currentModel: String?,
        rpcModel: String?,
    ): Boolean {
        if (currentModel.isNullOrBlank() || rpcModel.isNullOrBlank()) return false
        if (currentModel.equals(rpcModel, ignoreCase = true)) return true
        return currentModel.contains('/') &&
            currentModel.substringAfter('/').equals(rpcModel, ignoreCase = true)
    }

    private data class AccountUsageDetail(
        val costUsd: Double?,
        val costStatus: String?,
        val provider: String?,
        val projectId: String?,
    )

    private suspend fun fetchAccountUsage(runtimeId: String): AccountUsageResponse? {
        if (wsClient.sessionAuthority) {
            try {
                return wsClient.call(
                    RpcMethods.SESSION_ACCOUNT_USAGE,
                    SessionIdParams(runtimeId),
                    suppressErrorEvent = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: HermesWsClient.HermesRpcException) {
                if (e.code != -32601) {
                    Log.d(TAG, "account usage: session.account_usage failed (code=${e.code})")
                    return null
                }
                Log.d(TAG, "account usage: session.account_usage unsupported (-32601), falling back to slash.exec")
            } catch (e: Exception) {
                Log.d(TAG, "account usage: session.account_usage failed: ${e.message}")
                return null
            }
        }
        return try {
            val result =
                wsClient.call(
                    RpcMethods.SLASH_EXEC,
                    SlashExecParams(sessionId = runtimeId, command = "usage"),
                    suppressErrorEvent = true,
                )
            val output = (result as? JsonObject)?.get("output")?.jsonPrimitive?.contentOrNull
            if (output == null) {
                Log.d(TAG, "account usage: slash.exec /usage returned no output")
                return null
            }
            parseSlashUsageAccountUsage(output) ?: run {
                Log.d(TAG, "account usage: slash.exec /usage had no account block for active route")
                AccountUsageResponse()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "account usage: slash.exec /usage failed: ${e.message}")
            null
        }
    }

    fun refreshAccountUsage(force: Boolean = false) {
        val state = _uiState.value
        val sessionId = state.currentSessionId ?: return
        val runtimeId = runtimeSessionId ?: return
        if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED || !state.isSessionReady ||
            state.isAgentTyping
        ) {
            return
        }

        val scope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        val profile = scope?.activeProfileId ?: AuthManager.activeProfileId.value
        val capturedGeneration = sessionGeneration
        val key =
            listOf(
                scope?.toString().orEmpty(),
                sessionId,
                runtimeId,
                capturedGeneration.toString(),
                state.currentSessionModel.orEmpty(),
                state.sessionUsage
                    ?.apiCalls
                    ?.toString()
                    .orEmpty(),
            ).joinToString("\u001f")
        val now = System.currentTimeMillis()
        if (!force && key == accountUsageLastFetchKey && now - accountUsageLastFetchMs < ACCOUNT_USAGE_REFRESH_MS) {
            return
        }

        accountUsageLastFetchKey = key
        accountUsageLastFetchMs = now
        accountUsageJob?.cancel()
        val requestSequence = accountUsageRequestSequence.incrementAndGet()
        val capturedProjectRev = projectMembershipRevision.get()
        if (force) {
            _uiState.update { current ->
                if (current.currentSessionId == sessionId && sessionGeneration == capturedGeneration) {
                    current.copy(isAccountUsageLoading = true)
                } else {
                    current
                }
            }
        }
        accountUsageJob =
            viewModelScope.launch(ioDispatcher) {
                try {
                    val accountDeferred = async { fetchAccountUsage(runtimeId) }
                    val detailDeferred =
                        async {
                            try {
                                when (
                                    val detailResult =
                                        safeApiRead {
                                            ApiClient.hermesApi.getSessionDetail(
                                                sessionId,
                                                profile,
                                            )
                                        }
                                ) {
                                    is NetworkResult.Success -> {
                                        val detail = detailResult.data
                                        val actual = detail.actual_cost_usd?.takeIf { it.isFinite() && it >= 0.0 }
                                        val estimated = detail.estimated_cost_usd?.takeIf { it.isFinite() && it > 0.0 }
                                        val (costUsd, costStatus) =
                                            when {
                                                actual != null -> actual to "actual"
                                                estimated != null -> estimated to "estimated"
                                                else -> null to null
                                            }
                                        val provider = detail.billing_provider?.trim()?.takeIf { it.isNotBlank() }
                                        AccountUsageDetail(
                                            costUsd = costUsd,
                                            costStatus = costStatus,
                                            provider = provider,
                                            projectId = detail.project_id,
                                        )
                                    }

                                    is NetworkResult.Failure -> {
                                        null
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        }
                    val accountResult = accountDeferred.await()
                    val detailInfo = detailDeferred.await()
                    if (accountResult == null && detailInfo == null) return@launch
                    val fetchedAtMs = if (accountResult != null) System.currentTimeMillis() else null
                    _uiState.update { current ->
                        if (
                            requestSequence != accountUsageRequestSequence.get() ||
                            current.currentSessionId != sessionId ||
                            runtimeSessionId != runtimeId ||
                            sessionGeneration != capturedGeneration ||
                            runCatching { AuthManager.currentDataScope() }.getOrNull() != scope
                        ) {
                            current
                        } else {
                            val hasUsageDetail =
                                detailInfo != null && (detailInfo.costUsd != null || detailInfo.provider != null)
                            val updatedUsage =
                                if (hasUsageDetail) {
                                    val base = current.sessionUsage ?: UsageSnapshotResponse()
                                    base.copy(
                                        provider = detailInfo.provider ?: base.provider,
                                        costUsd = detailInfo.costUsd ?: base.costUsd,
                                        costStatus = detailInfo.costStatus ?: base.costStatus,
                                    )
                                } else {
                                    current.sessionUsage
                                }
                            val updatedExplicitProject =
                                if (detailInfo != null && projectMembershipRevision.get() == capturedProjectRev) {
                                    detailInfo.projectId
                                } else {
                                    current.explicitProjectId
                                }
                            current.copy(
                                accountUsage = accountResult ?: current.accountUsage,
                                accountUsageFetchedAtMs = fetchedAtMs ?: current.accountUsageFetchedAtMs,
                                sessionUsage = updatedUsage,
                                explicitProjectId = updatedExplicitProject,
                            )
                        }
                    }
                } finally {
                    _uiState.update { current ->
                        if (requestSequence == accountUsageRequestSequence.get() && current.isAccountUsageLoading) {
                            current.copy(isAccountUsageLoading = false)
                        } else {
                            current
                        }
                    }
                }
            }
    }

    private fun cancelAccountUsageRefresh() {
        accountUsageJob?.cancel()
        accountUsageJob = null
        accountUsageLastFetchKey = null
        accountUsageLastFetchMs = 0L
        accountUsageRequestSequence.incrementAndGet()
        _uiState.update { if (it.isAccountUsageLoading) it.copy(isAccountUsageLoading = false) else it }
    }

    /**
     * Refresh the context meter: used / full tokens for the current session.
     *
     * The numerator comes from the `session.context_breakdown` WS RPC — the
     * same RPC the Hermes desktop app's status-bar meter uses. It reports the
     * live agent's actual prompt occupancy (compressor `last_prompt_tokens`,
     * falling back to an estimate of the live system prompt + tools +
     * history), so it DROPS after context compression. The previous numerator,
     * `GET /api/sessions/{id}` `input_tokens`, is a cumulative lifetime
     * counter that never resets on compression (issue #756).
     *
     * The denominator comes from the RPC's `context_max` (the compressor's
     * real context window) when present, else `GET /api/model/info`
     * `effective_context_length`. Cumulative session-detail accounting is loaded
     * separately by [fetchSessionDetailBreakdown], only on an explicit request.
     *
     * Both calls are independent and best-effort: a failure on one must not
     * wipe the other's already-shown value, and neither blocks the chat. The
     * two fetches are launched separately so a slow/erroring one can't starve
     * the other. Polled from [syncCurrentSession] via the 30s loop and re-fired
     * on model switch (the denominator changes).
     */
    fun fetchContextUsage(skipRestFallback: Boolean = false) {
        val sessionId = _uiState.value.currentSessionId ?: return
        val scope = AuthManager.currentDataScope()
        val profile = scope?.activeProfileId ?: AuthManager.activeProfileId.value
        val targetSessionGeneration = sessionGeneration
        val targetModelGeneration = modelGeneration
        val owner =
            ContextUsageOwner(
                sessionId,
                runtimeSessionId,
                scope,
                targetSessionGeneration,
                targetModelGeneration,
                _uiState.value.currentSessionModel,
                profile,
            )
        if (contextUsageJob?.isActive == true && contextUsageOwner == owner) return
        val targetRequestSequence = ++contextFetchSequence
        val isSwitchPending = modelSwitchDelegate.isSwitchPending()
        val service = ApiClient.hermesApi

        contextUsageJob?.cancel()
        contextUsageOwner = owner
        contextUsageJob =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                // Numerator: live context occupancy from the gateway's live agent,
                // via the same RPC the desktop meter uses. `context_used` is the
                // real current prompt size (drops after compression); `context_max`
                // is the compressor's actual window. Any failure keeps the last
                // known values — never blank the meter over a transient RPC error.
                //
                // These RPCs resolve the session against the gateway's LIVE runtime
                // registry (_sess_nowait) — the storage session id 4001s "session
                // not found" until session.resume has registered it. ChatScreen's
                // sync effect fires this immediately on session switch, before the
                // resume result lands, so skip the RPCs until resume confirms the
                // runtime id. The REST parts below stay live (they key on the
                // storage id).
                var rpcUsed: Long? = null
                var rpcMax: Long? = null
                val rpcSessionId = owner.runtimeId
                if (rpcSessionId != null) {
                    // #1558: start both live reads before awaiting either; failures are independent.
                    val breakdownDeferred =
                        async(ioDispatcher) {
                            if (!isCurrentContextFetch(
                                    sessionId,
                                    targetSessionGeneration,
                                    targetModelGeneration,
                                    targetRequestSequence,
                                )
                            ) {
                                return@async null
                            }
                            try {
                                wsClient.call(
                                    RpcMethods.SESSION_CONTEXT_BREAKDOWN,
                                    SessionIdParams(rpcSessionId),
                                    suppressErrorEvent = true,
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        }
                    val usageDeferred =
                        async(ioDispatcher) {
                            if (!isCurrentContextFetch(
                                    sessionId,
                                    targetSessionGeneration,
                                    targetModelGeneration,
                                    targetRequestSequence,
                                )
                            ) {
                                return@async null
                            }
                            if (isSwitchPending) {
                                null
                            } else {
                                try {
                                    wsClient.call(
                                        RpcMethods.SESSION_USAGE,
                                        SessionIdParams(rpcSessionId),
                                        suppressErrorEvent = true,
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    null
                                }
                            }
                        }
                    try {
                        val result = breakdownDeferred.await()
                        coroutineContext.ensureActive()
                        val ctx = result?.let { parseContextBreakdown(it) }
                        if (ctx != null) {
                            val currentModel = _uiState.value.currentSessionModel
                            val modelMatches =
                                if (ctx.model != null) {
                                    isMatchingRpcModel(currentModel, ctx.model)
                                } else {
                                    !isSwitchPending
                                }
                            if (modelMatches) {
                                rpcUsed = ctx.contextUsed?.takeIf { it >= 0L }
                                rpcMax = ctx.contextMax?.takeIf { it > 0L }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Best-effort: RPC error/timeout/disconnect — keep last values.
                    }
                    if (!isCurrentContextFetch(
                            sessionId,
                            targetSessionGeneration,
                            targetModelGeneration,
                            targetRequestSequence,
                        )
                    ) {
                        usageDeferred.cancel()
                        return@launch
                    }
                    // Compression count: how many times this session has been compacted
                    // (session.usage → compressions). Feeds the "compressed ×N" badge —
                    // the same usage snapshot the desktop status bar reads.
                    if (!isSwitchPending) {
                        try {
                            val usage = usageDeferred.await()
                            coroutineContext.ensureActive()
                            val snapshot = usage?.let { parseUsageSnapshot(it) }
                            if (snapshot != null) {
                                val previousState =
                                    _uiState.getAndUpdate { current ->
                                        if (!isCurrentContextFetch(
                                                sessionId,
                                                targetSessionGeneration,
                                                targetModelGeneration,
                                                targetRequestSequence,
                                            )
                                        ) {
                                            current
                                        } else {
                                            applyUsageSnapshot(
                                                current,
                                                snapshot,
                                                allowModelUpdate = !modelSwitchDelegate.isSwitchPending(),
                                            )
                                        }
                                    }
                                val committedState = _uiState.value
                                val trimmedModel = snapshot.model?.trim()
                                val isAcceptedSnapshotModel =
                                    !trimmedModel.isNullOrBlank() &&
                                        committedState.currentSessionModel?.equals(trimmedModel, ignoreCase = true) ==
                                        true
                                if (isCurrentContextOwner(
                                        sessionId,
                                        targetSessionGeneration,
                                        targetModelGeneration,
                                        targetRequestSequence,
                                    ) &&
                                    isAcceptedSnapshotModel &&
                                    !modelSwitchDelegate.isSwitchPending()
                                ) {
                                    confirmModelIfChanged(
                                        previousState.currentSessionModel,
                                        committedState.currentSessionModel,
                                    )
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Best-effort: keep the last known badge value.
                        }
                    }
                }
                coroutineContext.ensureActive()
                if (!isCurrentContextFetch(
                        sessionId,
                        targetSessionGeneration,
                        targetModelGeneration,
                        targetRequestSequence,
                    )
                ) {
                    return@launch
                }
                // REST is a conditional, owner-bound fallback, never a speculative parallel fetch.
                var restFull: Long? = null
                if (rpcMax == null && !skipRestFallback && !isSwitchPending) {
                    val cacheKey = ContextModelKey(scope, owner.model, targetModelGeneration, profile)
                    val cached = contextModelInfoCache?.takeIf { it.first == cacheKey }?.second
                    val info =
                        cached ?: withContext(ioDispatcher) {
                            when (val result = safeApiRead { service.getModelInfo(profile) }) {
                                is NetworkResult.Success -> result.data
                                is NetworkResult.Failure -> null
                            }
                        }
                    if (!isCurrentContextFetch(
                            sessionId,
                            targetSessionGeneration,
                            targetModelGeneration,
                            targetRequestSequence,
                        )
                    ) {
                        return@launch
                    }
                    if (info != null && isMatchingModel(owner.model, info)) {
                        restFull =
                            listOfNotNull(
                                info.effective_context_length,
                                info.auto_context_length,
                                info.config_context_length,
                            ).firstOrNull { it > 0L }
                        if (restFull != null) contextModelInfoCache = cacheKey to info
                        modelSwitchDelegate.applyModelInfo(info, scope)
                    }
                }
                // Issue #817 & #1103: single atomic denominator write. The RPC's live
                // context_max wins, REST model/info is the fallback, and a stale
                // value from a pre-swap fetch can never overwrite a fresh one —
                // the meter always shows ONE coherent window.
                _uiState.update { current ->
                    if (!isCurrentContextFetch(
                            sessionId,
                            targetSessionGeneration,
                            targetModelGeneration,
                            targetRequestSequence,
                        )
                    ) {
                        current
                    } else {
                        val fallbackFull =
                            if (skipRestFallback) current.fullContextTokens else restFull ?: current.fullContextTokens
                        current.copy(
                            usedContextTokens = rpcUsed ?: current.usedContextTokens,
                            fullContextTokens = rpcMax ?: fallbackFull,
                        )
                    }
                }
            }
        val job = contextUsageJob ?: return
        job.invokeOnCompletion {
            if (contextUsageJob === job) {
                contextUsageJob = null
                contextUsageOwner = null
            }
        }
        job.start()
    }

    private suspend fun fetchServerMessageCount(
        sessionId: String,
        generation: Long,
        requestSequence: Long,
    ): Int {
        val known =
            _uiState.value.sessions
                .find { it.id == sessionId }
                ?.messageCount
        if (known != null) return known
        val result =
            withContext(ioDispatcher) {
                // Backend caps limit at 100 (sessions.py Query le=100) — 500
                // 422'd (seen in device logcat after a branch). Sessions are
                // ordered "recent", so the target is always in the top page.
                safeApiRead { ApiClient.hermesApi.getSessions(limit = 100, offset = 0, order = "recent") }
            }
        if (result is NetworkResult.Success) {
            val sessions = result.data.sessions.orEmpty()
            val count = sessions.find { it.id == sessionId }?.message_count
            if (count != null) {
                _uiState.update { current ->
                    if (isCurrentHydration(sessionId, generation, requestSequence)) {
                        current.copy(
                            sessions =
                                current.sessions.map {
                                    if (it.id == sessionId) {
                                        it.copy(messageCount = count)
                                    } else {
                                        it
                                    }
                                },
                        )
                    } else {
                        current
                    }
                }
                return count
            }
        }
        return known
            ?: if (isCurrentHydration(sessionId, generation, requestSequence)) {
                _uiState.value.messages.size
            } else {
                0
            }
    }

    private suspend fun fetchMessagePage(
        sessionId: String,
        offset: Int,
        limit: Int,
        order: String? = null,
    ) = historyFetchMutex.withLock {
        withContext(ioDispatcher) {
            safeApiRead {
                ApiClient.hermesApi.getSessionMessages(
                    sessionId = sessionId,
                    limit = limit,
                    offset = offset,
                    includeCompacted = true,
                    order = order,
                )
            }
        }
    }

    // ── UI actions ───────────────────────────────────────────────────────

    /**
     * Dismiss the active clarify prompt and reject it (tell the agent no answer
     * was given).
     *
     * The backend's clarify tool blocks the agent thread waiting for a response
     * (CLI timeout is 120s). A silent dismiss would leave the agent hanging
     * until that timeout, so we send an empty result frame for new gateways or
     * the legacy cancel sentinel for old notification-based gateways.
     *
     * This is a *reject*, not an instruction to proceed — the agent is told no
     * answer was provided and should re-ask or back off, NOT charge ahead.
     *
     * Unlike [respondToClarify] we do NOT append a user chat bubble: a dismiss
     * is not something the user typed, so faking a USER message would be
     * dishonest. We instead surface a short SYSTEM note so the dismissal is
     * visible in the transcript.
     */
    fun dismissClarify() {
        val sessionId = _uiState.value.currentSessionId ?: return
        val clarify = _uiState.value.clarifyRequest
        val clarifyId = clarify?.clarifyId
        val serverRequestId = clarify?.serverRequestId
        // Raw batch questions (non-empty only for true batch payloads).
        // Legacy singles keep questions empty and rely on questionId (nullable).
        val isBatch = !clarify?.questions.isNullOrEmpty()
        val displayQuestions = clarify?.resolvedQuestions.orEmpty()
        clarify?.let { settledClarifyIds.addAll(it.requestIds) }
        _uiState.update { it.copy(clarifyRequest = null) }

        addSystemMessage("Clarify dismissed — no answer sent", persist = true)

        viewModelScope.launch(ioDispatcher) {
            if (serverRequestId != null) {
                wsClient.respondToServerRequest(serverRequestId, buildJsonObject {})
                return@launch
            }
            // Canonical owner: an empty answer means skipped (#1779).
            val canonicalParams = canonicalClarifyRespondParams(sessionId, clarify, answer = "")
            if (isBatch && canonicalParams == null) {
                // Send dismissal for every question in the batch
                for (q in displayQuestions) {
                    val params =
                        mutableMapOf<String, Any>(
                            "session_id" to sessionId,
                            "response" to CLARIFY_DISMISS_RESPONSE,
                            "answer" to CLARIFY_DISMISS_RESPONSE,
                            "question_id" to q.qid,
                        )
                    if (clarifyId != null) {
                        params["clarify_id"] = clarifyId
                        params["request_id"] = clarifyId
                    }
                    wsClient.send(
                        method = WsMethods.CLARIFY_RESPOND,
                        params = params,
                        onSent = { id -> trackRequest(id, WsMethods.CLARIFY_RESPOND) },
                    )
                }
            } else {
                // Legacy: only send question_id when the original payload had one.
                val questionId = clarify?.questionId
                val params =
                    canonicalParams ?: buildMap {
                        put("session_id", sessionId)
                        put("response", CLARIFY_DISMISS_RESPONSE)
                        put("answer", CLARIFY_DISMISS_RESPONSE)
                        if (clarifyId != null) {
                            put("clarify_id", clarifyId)
                            put("request_id", clarifyId)
                        }
                        if (questionId != null) put("question_id", questionId)
                    }
                wsClient.send(
                    method = WsMethods.CLARIFY_RESPOND,
                    params = params,
                    onSent = { id -> trackRequest(id, WsMethods.CLARIFY_RESPOND) },
                )
            }
        }
    }

    fun respondToClarify(option: String) = clarifyDelegate.respondToClarify(option)

    fun respondToClarifyBatch(
        answers: Map<String, String>,
        singleFallbackAnswer: String? = null,
    ) = clarifyDelegate.respondToClarifyBatch(answers, singleFallbackAnswer)

    fun reportClarifyActivity() = clarifyDelegate.reportActivity()

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearBackgroundComplete() {
        _uiState.update { it.copy(backgroundCompleteMessage = null) }
    }

    /** Consume the /resume · /history navigation request (issue #864). */
    fun consumeOpenHistoryRequest() {
        _uiState.update { it.copy(openHistoryRequested = false) }
    }

    /** Consume the /pet settings navigation request (issue #2005). */
    fun consumeOpenPetSettingsRequest() {
        _uiState.update { it.copy(openPetSettingsRequested = false) }
    }

    /** Consume the /hatch create navigation request (issue #2005). */
    fun consumeOpenPetCreateRequest() {
        _uiState.update { it.copy(openPetCreatePrompt = null) }
    }

    /** Post a plain local SYSTEM notice (displayKind = null so FullBleedChatList renders it, #1870). */
    fun postLocalNotice(text: String) {
        addSystemMessage(text)
    }

    private fun handlePetSlashCommand(action: PetSlashAction) {
        when (action) {
            PetSlashAction.OpenSettings -> {
                _uiState.update { it.copy(openPetSettingsRequested = true) }
            }

            PetSlashAction.Disable -> {
                viewModelScope.launch(ioDispatcher) {
                    try {
                        wsClient.call(RpcMethods.PET_DISABLE, EmptyParams)
                        addSystemMessage("Pet disabled")
                    } catch (e: Exception) {
                        addSystemMessage("Could not disable pet: ${e.message ?: "request failed"}")
                    }
                }
            }

            is PetSlashAction.Select -> {
                viewModelScope.launch(ioDispatcher) {
                    try {
                        val res = wsClient.call(RpcMethods.PET_SELECT, PetSlugParams(slug = action.slug))
                        val label = res.displayName?.takeIf { it.isNotBlank() } ?: res.slug.ifBlank { action.slug }
                        addSystemMessage("Switched pet to $label")
                    } catch (e: Exception) {
                        addSystemMessage("Could not select pet '${action.slug}': ${e.message ?: "request failed"}")
                    }
                }
            }

            is PetSlashAction.SetScale -> {
                val clamped = action.scale.coerceIn(0.1, 3.0)
                viewModelScope.launch(ioDispatcher) {
                    try {
                        val res = wsClient.call(RpcMethods.PET_SCALE, PetScaleParams(scale = clamped))
                        addSystemMessage(String.format(java.util.Locale.US, "Pet scale set to %.2fx", res.scale))
                    } catch (e: Exception) {
                        addSystemMessage("Could not update pet scale: ${e.message ?: "request failed"}")
                    }
                }
            }

            is PetSlashAction.InvalidScale -> {
                addSystemMessage("Usage: /pet scale <0.1-3.0>")
            }
        }
    }

    // ── Approval flow ───────────────────────────────────────────────────

    fun respondToApproval(
        action: String,
        requestId: String? = null,
        reason: String? = null,
        include: List<Int>? = null,
    ) = approvalsDelegate.respondToApproval(action, requestId, reason, include)

    // ── Sudo / secret prompt flow (issue #524) ──────────────────────────

    fun dismissSudo() = credentialPromptsDelegate.dismissSudo()

    fun dismissSecret() = credentialPromptsDelegate.dismissSecret()

    fun respondToSudo(password: String) = credentialPromptsDelegate.respondToSudo(password)

    fun respondToSecret(value: String) = credentialPromptsDelegate.respondToSecret(value)

    // ── Vault prompt flow (issue #1090) ──────────────────────────────────

    fun dismissVaultUnlock() = credentialPromptsDelegate.dismissVaultUnlock()

    fun respondToVaultUnlock(password: String) = credentialPromptsDelegate.respondToVaultUnlock(password)

    fun dismissVaultSaveLogin() = credentialPromptsDelegate.dismissVaultSaveLogin()

    fun respondToVaultSaveLogin(
        identifier: String,
        password: String,
    ) = credentialPromptsDelegate.respondToVaultSaveLogin(identifier, password)

    fun dismissVaultCode() = credentialPromptsDelegate.dismissVaultCode()

    fun respondToVaultCode(code: String) = credentialPromptsDelegate.respondToVaultCode(code)

    fun reconnect() {
        _uiState.update {
            it.copy(
                isLoading = true,
                errorMessage = null,
            )
        }
        viewModelScope.launch(ioDispatcher) {
            wsClient.rejectAllPending()
            wsClient.disconnect()
        }
        viewModelScope.launch {
            delay(500)
            connectWebSocket(setLoading = true)
        }
    }

    private fun addSystemMessage(
        text: String,
        persist: Boolean = false,
    ) {
        val msg = ChatMessage(role = MessageRole.SYSTEM, content = text)
        val sessionId = _uiState.value.currentSessionId

        _uiState.update { it.copy(messages = it.messages + msg) }

        // Persist — OUTSIDE update{}
        if (persist && sessionId != null) {
            viewModelScope.launch(ioDispatcher) {
                repo.persistMessage(msg, sessionId)
            }
        }
    }

    // ── Pending request tracking ─────────────────────────────────────────

    private fun trackRequest(
        id: String,
        method: String,
    ) {
        idToMethod[id] = method
    }

    private fun trackSessionRequest(
        id: String,
        method: String,
        generation: Long,
        resumeSequence: Long = 0L,
        sessionId: String? = null,
        connectionCheckpoint: ConnectionResumeCheckpoint? = null,
        receiptScope: String? = null,
        receiptAttempt: Int? = null,
    ) {
        sessionRequestById[id] =
            SessionRequest(
                generation = generation,
                resumeSequence = resumeSequence,
                sessionId = sessionId,
                connectionCheckpoint = connectionCheckpoint,
                receiptScope = receiptScope,
                receiptAttempt = receiptAttempt,
            )
        trackRequest(id, method)
    }

    private fun isCurrentSessionRequest(
        sessionId: String,
        generation: Long,
    ): Boolean = generation == sessionGeneration && sessionId == _uiState.value.currentSessionId

    private fun isCurrentHydration(
        sessionId: String,
        generation: Long,
        requestSequence: Long,
    ): Boolean = requestSequence == activeHydrationRequestSequence && isCurrentSessionRequest(sessionId, generation)

    private fun isStaleSessionRequest(id: String): Boolean =
        sessionRequestById[id]?.let(::isStaleSessionRequest) == true

    private fun isStaleSessionRequest(request: SessionRequest): Boolean =
        request.generation != sessionGeneration ||
            (request.receiptScope != null && request.receiptScope != sendScope()) ||
            (request.sessionId != null && request.sessionId != _uiState.value.currentSessionId) ||
            (request.resumeSequence != 0L && request.resumeSequence != activeResumeRequestSequence)

    private fun forgetRequest(id: String) {
        idToMethod.remove(id)
        sessionRequestById.remove(id)
        branchWholeRequests.remove(id)
    }

    // ── Search ────────────────────────────────────────────────────────────
    // Compatibility façade: stable public API around ChatSearchDelegate.
    // These thin delegates keep ChatViewModel's public surface intact while
    // the search logic now lives in the delegate. Safe to remove once all
    // callers migrate directly to the delegate.

    fun onLocaleObserved(localeTag: String) = searchDelegate.onLocaleObserved(localeTag)

    fun toggleSearch() = searchDelegate.toggleSearch()

    fun setSearchQuery(query: String) = searchDelegate.setSearchQuery(query)

    fun navigateSearchMatch(direction: Int) = searchDelegate.navigateSearchMatch(direction)

    fun clearSearch() = searchDelegate.clearSearch()

    private var isTestEnv: Boolean? = null

    private fun isTestEnvironment(): Boolean {
        if (isTestEnv == null) {
            isTestEnv =
                try {
                    Class.forName("org.junit.Test")
                    true
                } catch (e: ClassNotFoundException) {
                    false
                }
        }
        return isTestEnv == true
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────

    fun respondToConnection(
        target: String,
        env: Map<String, String>,
        approved: Boolean,
    ) {
        // #1643: providing credentials needs the owner while a profile lock is on; declining stays open.
        if (approved && ProfileLock.isLocked) return
        viewModelScope.launch { connectionOperationDelegate.respond(target, env, approved) }
    }

    fun continueConnectionOperation() {
        viewModelScope.launch { connectionOperationDelegate.continueOperation() }
    }

    fun wakeConnectionOperation(operationId: String) {
        viewModelScope.launch { connectionOperationDelegate.wake(operationId) }
    }

    fun signInConnection(
        targetName: String,
        fallbackUrl: String?,
        onUrlReady: (operationId: String, url: String) -> Unit,
    ) {
        val opId =
            connectionOperationDelegate.state.value.operation
                ?.opId
                ?: return
        viewModelScope.launch {
            val url = connectionOperationDelegate.signIn(targetName, fallbackUrl)
            if (!url.isNullOrBlank()) {
                onUrlReady(opId, url)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceLiveDelegate.endCall("viewmodel_cleared")
        subagentsDelegate.closeSubagentTranscript()
        sessionControlDelegate.reset()
        // PERF-16: Don't disconnect the global HermesWsClient singleton when
        // leaving the Chat screen — it's used by background notification reply.
    }

    companion object {
        /** A paused reply that never starts or completes its continuation reads as stopped after this long. */
        const val REPLY_PAUSE_CAP_MS = 120_000L

        /** A hang-up releases its vendor session after the chat may be gone, so calls do not use viewModelScope. */
        private val liveTransportScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

        /** How long a Live Voice call waits for its new chat session before it gives up. */
        const val LIVE_CALL_SESSION_TIMEOUT_MS = 20_000L

        /** Max auto-retry attempts for a failed session.resume (desktop parity). */
        const val MAX_RESUME_RETRIES = 4

        /** Base backoff for resume retries — doubles per attempt, capped at 8s. */
        const val CHANGE_COALESCE_MS = 250L
        const val RESUME_RETRY_BASE_MS = 1_000L

        /** Upper bound for the resume retry backoff delay. */
        const val RESUME_RETRY_MAX_MS = 8_000L
    }
}

/** The `provider/model` label the pill uses, from `GET /api/model/info`; null when unknown. */
internal fun draftDefaultModelLabel(info: ModelInfoResponse?): String? {
    val model = info?.model?.takeIf { it.isNotBlank() } ?: return null
    val provider = info.provider?.takeIf { it.isNotBlank() }
    return if (provider != null) "$provider/$model" else model
}
