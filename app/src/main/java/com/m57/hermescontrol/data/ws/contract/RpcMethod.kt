package com.m57.hermescontrol.data.ws.contract

import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedApproveReceipt
import com.m57.hermescontrol.data.ws.HostedAttachmentBytes
import com.m57.hermescontrol.data.ws.HostedAttachmentReceipt
import com.m57.hermescontrol.data.ws.HostedCapabilitiesWire
import com.m57.hermescontrol.data.ws.HostedContextReceipt
import com.m57.hermescontrol.data.ws.HostedContinueReceipt
import com.m57.hermescontrol.data.ws.HostedCreateReceipt
import com.m57.hermescontrol.data.ws.HostedDisbandReceipt
import com.m57.hermescontrol.data.ws.HostedLogPage
import com.m57.hermescontrol.data.ws.HostedMembersUpdateReceipt
import com.m57.hermescontrol.data.ws.HostedRenameReceipt
import com.m57.hermescontrol.data.ws.HostedRetryReceipt
import com.m57.hermescontrol.data.ws.HostedRoomList
import com.m57.hermescontrol.data.ws.HostedRoomSnapshot
import com.m57.hermescontrol.data.ws.HostedSendReceipt
import com.m57.hermescontrol.data.ws.HostedStopReceipt
import com.m57.hermescontrol.data.ws.WsMethods
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement

class RpcMethod<P, R>(
    val name: String,
    val params: KSerializer<P>,
    val result: KSerializer<R>,
)

interface TypedRpcSender {
    fun <P> send(
        method: RpcMethod<P, *>,
        params: P,
        onSent: ((String) -> Unit)? = null,
    ): String
}

interface TypedRpcCaller {
    suspend fun <P, R> call(
        method: RpcMethod<P, R>,
        params: P,
    ): R

    suspend fun <P, R> call(
        method: RpcMethod<P, R>,
        params: P,
        timeoutMs: Long,
    ): R = call(method, params)
}

object HermesRpcCaller : TypedRpcCaller {
    override suspend fun <P, R> call(
        method: RpcMethod<P, R>,
        params: P,
    ): R = HermesWsClient.call(method, params)

    override suspend fun <P, R> call(
        method: RpcMethod<P, R>,
        params: P,
        timeoutMs: Long,
    ): R = HermesWsClient.call(method, params, timeoutMs = timeoutMs)
}

/**
 * [TypedRpcCaller] for background or best-effort RPC probes that handle their own
 * errors/fallbacks. Passes `suppressErrorEvent = true` so `-32601` or transient
 * failures never broadcast a global `WsEvent.RpcError` banner into chat (issue #2069).
 */
object SilentHermesRpcCaller : TypedRpcCaller {
    override suspend fun <P, R> call(
        method: RpcMethod<P, R>,
        params: P,
    ): R = HermesWsClient.call(method, params, suppressErrorEvent = true)

    override suspend fun <P, R> call(
        method: RpcMethod<P, R>,
        params: P,
        timeoutMs: Long,
    ): R = HermesWsClient.call(method, params, timeoutMs = timeoutMs, suppressErrorEvent = true)
}

object RpcMethods {
    val SESSION_EVENTS_SINCE: RpcMethod<SessionEventsSinceParams, SessionEventsSinceResult> =
        RpcMethod(
            WsMethods.SESSION_EVENTS_SINCE,
            SessionEventsSinceParams.serializer(),
            SessionEventsSinceResult.serializer(),
        )

    val SESSION_CREATE: RpcMethod<SessionCreateParams, SessionCreateResult> =
        RpcMethod(
            WsMethods.SESSION_CREATE,
            SessionCreateParams.serializer(),
            SessionCreateResult.serializer(),
        )

    val SESSION_RESUME: RpcMethod<SessionResumeParams, SessionResumeResult> =
        RpcMethod(
            WsMethods.SESSION_RESUME,
            SessionResumeParams.serializer(),
            SessionResumeResult.serializer(),
        )

    val PROMPT_SUBMIT: RpcMethod<PromptSubmitParams, PromptSubmitResult> =
        RpcMethod(
            WsMethods.PROMPT_SUBMIT,
            PromptSubmitParams.serializer(),
            PromptSubmitResult.serializer(),
        )

    val PROMPT_CANCEL: RpcMethod<PromptCancelParams, AdmissionStatusResult> =
        RpcMethod(
            WsMethods.PROMPT_CANCEL,
            PromptCancelParams.serializer(),
            AdmissionStatusResult.serializer(),
        )

    val PROMPT_RECEIPT: RpcMethod<PromptReceiptParams, PromptReceiptResult> =
        RpcMethod(
            WsMethods.PROMPT_RECEIPT,
            PromptReceiptParams.serializer(),
            PromptReceiptResult.serializer(),
        )

    val CLARIFY_LOCK: RpcMethod<ClarifyLockParams, ClarifyLockResult> =
        RpcMethod(
            WsMethods.CLARIFY_LOCK,
            ClarifyLockParams.serializer(),
            ClarifyLockResult.serializer(),
        )

    val CLARIFY_ACTIVITY: RpcMethod<ClarifyActivityParams, ClarifyActivityResult> =
        RpcMethod(
            WsMethods.CLARIFY_ACTIVITY,
            ClarifyActivityParams.serializer(),
            ClarifyActivityResult.serializer(),
        )

    val SESSION_INTERRUPT: RpcMethod<SessionInterruptParams, SessionInterruptResult> =
        RpcMethod(
            WsMethods.SESSION_INTERRUPT,
            SessionInterruptParams.serializer(),
            SessionInterruptResult.serializer(),
        )

    val SESSION_CONTROL_READ: RpcMethod<SessionControlReadParams, SessionControlReadResult> =
        RpcMethod(
            WsMethods.SESSION_CONTROL_READ,
            SessionControlReadParams.serializer(),
            SessionControlReadResult.serializer(),
        )

    val SESSION_CONTROL: RpcMethod<SessionControlParams, SessionControlResult> =
        RpcMethod(
            WsMethods.SESSION_CONTROL,
            SessionControlParams.serializer(),
            SessionControlResult.serializer(),
        )

    val SESSION_STEER: RpcMethod<SessionCorrectionParams, SessionCorrectionResult> =
        RpcMethod(
            WsMethods.SESSION_STEER,
            SessionCorrectionParams.serializer(),
            SessionCorrectionResult.serializer(),
        )

    val SESSION_REDIRECT: RpcMethod<SessionCorrectionParams, SessionCorrectionResult> =
        RpcMethod(
            WsMethods.SESSION_REDIRECT,
            SessionCorrectionParams.serializer(),
            SessionCorrectionResult.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val SESSION_LIST: RpcMethod<SessionListParams, JsonElement> =
        RpcMethod(
            WsMethods.SESSION_LIST,
            SessionListParams.serializer(),
            JsonElement.serializer(),
        )

    val SESSION_BRANCH: RpcMethod<SessionBranchParams, JsonElement> =
        RpcMethod(
            WsMethods.SESSION_BRANCH,
            SessionBranchParams.serializer(),
            JsonElement.serializer(),
        )

    val SESSION_BRANCH_WHOLE: RpcMethod<SessionBranchWholeParams, JsonElement> =
        RpcMethod(
            WsMethods.SESSION_BRANCH_WHOLE,
            SessionBranchWholeParams.serializer(),
            JsonElement.serializer(),
        )

    val SESSION_COMPRESS: RpcMethod<SessionCompressParams, JsonElement> =
        RpcMethod(
            WsMethods.SESSION_COMPRESS,
            SessionCompressParams.serializer(),
            JsonElement.serializer(),
        )

    val SESSION_CONTEXT_BREAKDOWN: RpcMethod<SessionIdParams, JsonElement> =
        RpcMethod(
            WsMethods.SESSION_CONTEXT_BREAKDOWN,
            SessionIdParams.serializer(),
            JsonElement.serializer(),
        )

    val SESSION_USAGE: RpcMethod<SessionIdParams, JsonElement> =
        RpcMethod(
            WsMethods.SESSION_USAGE,
            SessionIdParams.serializer(),
            JsonElement.serializer(),
        )

    val SESSION_ACCOUNT_USAGE: RpcMethod<SessionIdParams, AccountUsageResponse> =
        RpcMethod(
            WsMethods.SESSION_ACCOUNT_USAGE,
            SessionIdParams.serializer(),
            AccountUsageResponse.serializer(),
        )

    val SESSION_WORKSPACE_MOVE: RpcMethod<SessionWorkspaceMoveParams, SessionWorkspaceMoveResult> =
        RpcMethod(
            WsMethods.SESSION_WORKSPACE_MOVE,
            SessionWorkspaceMoveParams.serializer(),
            SessionWorkspaceMoveResult.serializer(),
        )

    val SESSION_EXPORT: RpcMethod<SessionExportParams, SessionExportResult> =
        RpcMethod(
            WsMethods.SESSION_EXPORT,
            SessionExportParams.serializer(),
            SessionExportResult.serializer(),
        )

    val SESSION_TITLE: RpcMethod<SessionTitleParams, SessionTitleResult> =
        RpcMethod(
            WsMethods.SESSION_TITLE,
            SessionTitleParams.serializer(),
            SessionTitleResult.serializer(),
        )

    val SESSION_ARCHIVE: RpcMethod<SessionArchiveParams, SessionArchiveResult> =
        RpcMethod(
            WsMethods.SESSION_ARCHIVE,
            SessionArchiveParams.serializer(),
            SessionArchiveResult.serializer(),
        )

    val PROMPT_BTW: RpcMethod<PromptBtwParams, PromptBtwResult> =
        RpcMethod(
            WsMethods.PROMPT_BTW,
            PromptBtwParams.serializer(),
            PromptBtwResult.serializer(),
        )

    /** Session-authority only: releases the queue a Stop held. */
    val PROMPT_RESUME_QUEUE: RpcMethod<SessionIdParams, JsonElement> =
        RpcMethod(
            WsMethods.PROMPT_RESUME_QUEUE,
            SessionIdParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val APPROVAL_PENDING: RpcMethod<ApprovalPendingParams, JsonElement> =
        RpcMethod(
            WsMethods.APPROVAL_PENDING,
            ApprovalPendingParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val APPROVAL_RECEIVED: RpcMethod<ApprovalReceivedParams, JsonElement> =
        RpcMethod(
            WsMethods.APPROVAL_RECEIVED,
            ApprovalReceivedParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val APPROVAL_RESPOND: RpcMethod<ApprovalRespondParams, JsonElement> =
        RpcMethod(
            WsMethods.APPROVAL_RESPOND,
            ApprovalRespondParams.serializer(),
            JsonElement.serializer(),
        )

    val APPROVAL_SAVE_RULE: RpcMethod<ApprovalSaveRuleParams, ApprovalSaveRuleResult> =
        RpcMethod(
            WsMethods.APPROVAL_SAVE_RULE,
            ApprovalSaveRuleParams.serializer(),
            ApprovalSaveRuleResult.serializer(),
        )

    val PROVIDER_AUTH_STATUS: RpcMethod<ProviderAuthStatusParams, ProviderAuthStatusResult> =
        RpcMethod(
            WsMethods.PROVIDER_AUTH_STATUS,
            ProviderAuthStatusParams.serializer(),
            ProviderAuthStatusResult.serializer(),
        )

    val PROVIDER_AUTH_REFRESH: RpcMethod<ProviderAuthRefreshParams, ProviderAuthRefreshResult> =
        RpcMethod(
            WsMethods.PROVIDER_AUTH_REFRESH,
            ProviderAuthRefreshParams.serializer(),
            ProviderAuthRefreshResult.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val SESSION_ACTIVE_LIST: RpcMethod<SessionActiveListParams, JsonElement> =
        RpcMethod(
            WsMethods.SESSION_ACTIVE_LIST,
            SessionActiveListParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val SUBSCRIPTION_STATE: RpcMethod<EmptyParams, JsonElement> =
        RpcMethod(
            WsMethods.SUBSCRIPTION_STATE,
            EmptyParams.serializer(),
            JsonElement.serializer(),
        )

    val SUBSCRIPTION_PREVIEW: RpcMethod<SubscriptionPreviewParams, JsonElement> =
        RpcMethod(
            WsMethods.SUBSCRIPTION_PREVIEW,
            SubscriptionPreviewParams.serializer(),
            JsonElement.serializer(),
        )

    val SUBSCRIPTION_CHANGE: RpcMethod<SubscriptionChangeParams, JsonElement> =
        RpcMethod(
            WsMethods.SUBSCRIPTION_CHANGE,
            SubscriptionChangeParams.serializer(),
            JsonElement.serializer(),
        )

    val SUBSCRIPTION_UPGRADE: RpcMethod<SubscriptionUpgradeParams, JsonElement> =
        RpcMethod(
            WsMethods.SUBSCRIPTION_UPGRADE,
            SubscriptionUpgradeParams.serializer(),
            JsonElement.serializer(),
        )

    val SUBSCRIPTION_RESUME: RpcMethod<EmptyParams, JsonElement> =
        RpcMethod(
            WsMethods.SUBSCRIPTION_RESUME,
            EmptyParams.serializer(),
            JsonElement.serializer(),
        )

    val USAGE_BARS: RpcMethod<EmptyParams, JsonElement> =
        RpcMethod(
            WsMethods.USAGE_BARS,
            EmptyParams.serializer(),
            JsonElement.serializer(),
        )

    val VAULT_LIST: RpcMethod<EmptyParams, JsonElement> =
        RpcMethod(
            WsMethods.VAULT_LIST,
            EmptyParams.serializer(),
            JsonElement.serializer(),
        )

    val VAULT_SOURCES: RpcMethod<EmptyParams, JsonElement> =
        RpcMethod(
            WsMethods.VAULT_SOURCES,
            EmptyParams.serializer(),
            JsonElement.serializer(),
        )

    val VAULT_SOURCE_SET: RpcMethod<VaultSourceSetParams, JsonElement> =
        RpcMethod(
            WsMethods.VAULT_SOURCE_SET,
            VaultSourceSetParams.serializer(),
            JsonElement.serializer(),
        )

    val VAULT_UNLOCK: RpcMethod<VaultUnlockParams, JsonElement> =
        RpcMethod(
            WsMethods.VAULT_UNLOCK,
            VaultUnlockParams.serializer(),
            JsonElement.serializer(),
        )

    val VAULT_LOCK: RpcMethod<VaultLockParams, JsonElement> =
        RpcMethod(
            WsMethods.VAULT_LOCK,
            VaultLockParams.serializer(),
            JsonElement.serializer(),
        )

    val VAULT_UPDATE: RpcMethod<VaultUpdateParams, VaultUpdateResult> =
        RpcMethod(
            WsMethods.VAULT_UPDATE,
            VaultUpdateParams.serializer(),
            VaultUpdateResult.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_LIST: RpcMethod<ConnectorsListParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_LIST,
            ConnectorsListParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_CONNECT: RpcMethod<ConnectorsConnectParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_CONNECT,
            ConnectorsConnectParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_OPERATION_STATUS: RpcMethod<ConnectorsOperationStatusParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_OPERATION_STATUS,
            ConnectorsOperationStatusParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_CATALOG: RpcMethod<ConnectorsCatalogParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_CATALOG,
            ConnectorsCatalogParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_ACCOUNTS: RpcMethod<ConnectorsAccountsParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_ACCOUNTS,
            ConnectorsAccountsParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_ACCOUNTS_REMOVE: RpcMethod<ConnectorsAccountsRemoveParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_ACCOUNTS_REMOVE,
            ConnectorsAccountsRemoveParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_POLICY_GET: RpcMethod<ConnectorsPolicyGetParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_POLICY_GET,
            ConnectorsPolicyGetParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_POLICY_SET: RpcMethod<ConnectorsPolicySetParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_POLICY_SET,
            ConnectorsPolicySetParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_TOOLS: RpcMethod<ConnectorsToolsParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_TOOLS,
            ConnectorsToolsParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTION_RESPOND: RpcMethod<ConnectionRespondParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTION_RESPOND,
            ConnectionRespondParams.serializer(),
            JsonElement.serializer(),
        )

    val CONNECTION_SIGN_IN: RpcMethod<ConnectionSignInParams, ConnectionSignInResult> =
        RpcMethod(
            WsMethods.CONNECTION_SIGN_IN,
            ConnectionSignInParams.serializer(),
            ConnectionSignInResult.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy parsers.
    val CONNECTORS_OPERATION_WAKE: RpcMethod<ConnectorsOperationStatusParams, JsonElement> =
        RpcMethod(
            WsMethods.CONNECTORS_OPERATION_WAKE,
            ConnectorsOperationStatusParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val SUBAGENT_LIST: RpcMethod<SessionIdParams, JsonElement> =
        RpcMethod(
            WsMethods.SUBAGENT_LIST,
            SessionIdParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val SUBAGENT_TAIL: RpcMethod<SubagentTailParams, JsonElement> =
        RpcMethod(
            WsMethods.SUBAGENT_TAIL,
            SubagentTailParams.serializer(),
            JsonElement.serializer(),
        )

    val SUBAGENT_INTERRUPT: RpcMethod<SubagentInterruptParams, SubagentInterruptResult> =
        RpcMethod(
            WsMethods.SUBAGENT_INTERRUPT,
            SubagentInterruptParams.serializer(),
            SubagentInterruptResult.serializer(),
        )

    val SUBAGENT_STEER: RpcMethod<SubagentSteerParams, SubagentSteerResult> =
        RpcMethod(
            WsMethods.SUBAGENT_STEER,
            SubagentSteerParams.serializer(),
            SubagentSteerResult.serializer(),
        )

    // Passthrough JsonElement result: SubagentRosterDecoder tolerates partial rows (#387).
    val SUBAGENT_ROSTER: RpcMethod<SubagentRosterParams, JsonElement> =
        RpcMethod(
            WsMethods.SUBAGENT_ROSTER,
            SubagentRosterParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement result: McpRuntimeStatusDecoder tolerates partial rows (#419).
    val MCP_SERVERS_STATUS: RpcMethod<McpServersStatusParams, JsonElement> =
        RpcMethod(
            WsMethods.MCP_SERVERS_STATUS,
            McpServersStatusParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val PROCESS_LIST: RpcMethod<SessionIdParams, JsonElement> =
        RpcMethod(
            WsMethods.PROCESS_LIST,
            SessionIdParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val PROCESS_KILL: RpcMethod<ProcessKillParams, JsonElement> =
        RpcMethod(
            WsMethods.PROCESS_KILL,
            ProcessKillParams.serializer(),
            JsonElement.serializer(),
        )

    val PROCESS_STOP: RpcMethod<ProcessStopParams, ProcessStopResult> =
        RpcMethod(
            WsMethods.PROCESS_STOP,
            ProcessStopParams.serializer(),
            ProcessStopResult.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val PLUGINS_MANAGE: RpcMethod<PluginsManageParams, JsonElement> =
        RpcMethod(
            WsMethods.PLUGINS_MANAGE,
            PluginsManageParams.serializer(),
            JsonElement.serializer(),
        )

    val PLUGINS_CATALOG_LOOKUP: RpcMethod<PluginCatalogLookupParams, JsonElement> =
        RpcMethod(
            WsMethods.PLUGINS_CATALOG_LOOKUP,
            PluginCatalogLookupParams.serializer(),
            JsonElement.serializer(),
        )

    val I18N_LANGUAGES: RpcMethod<I18nLanguagesParams, JsonElement> =
        RpcMethod(
            WsMethods.I18N_LANGUAGES,
            I18nLanguagesParams.serializer(),
            JsonElement.serializer(),
        )

    val I18N_CATALOG: RpcMethod<I18nCatalogParams, JsonElement> =
        RpcMethod(
            WsMethods.I18N_CATALOG,
            I18nCatalogParams.serializer(),
            JsonElement.serializer(),
        )

    val COMPLETE_PATH: RpcMethod<CompletePathParams, JsonElement> =
        RpcMethod(
            WsMethods.COMPLETE_PATH,
            CompletePathParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val PROJECTS_LIST: RpcMethod<ProjectsListParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_LIST,
            ProjectsListParams.serializer(),
            JsonElement.serializer(),
        )

    val PROJECTS_CREATE: RpcMethod<ProjectsCreateParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_CREATE,
            ProjectsCreateParams.serializer(),
            JsonElement.serializer(),
        )

    val PROJECTS_UPDATE: RpcMethod<ProjectsUpdateParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_UPDATE,
            ProjectsUpdateParams.serializer(),
            JsonElement.serializer(),
        )

    val PROJECTS_DELETE: RpcMethod<ProjectIdParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_DELETE,
            ProjectIdParams.serializer(),
            JsonElement.serializer(),
        )

    val PROJECTS_ARCHIVE: RpcMethod<ProjectsArchiveParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_ARCHIVE,
            ProjectsArchiveParams.serializer(),
            JsonElement.serializer(),
        )

    val PROJECTS_ADD_FOLDER: RpcMethod<ProjectsAddFolderParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_ADD_FOLDER,
            ProjectsAddFolderParams.serializer(),
            JsonElement.serializer(),
        )

    val PROJECTS_REMOVE_FOLDER: RpcMethod<ProjectFolderParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_REMOVE_FOLDER,
            ProjectFolderParams.serializer(),
            JsonElement.serializer(),
        )

    val PROJECTS_SET_PRIMARY: RpcMethod<ProjectFolderParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_SET_PRIMARY,
            ProjectFolderParams.serializer(),
            JsonElement.serializer(),
        )

    val PROJECTS_SET_AGENTS: RpcMethod<ProjectsSetAgentsParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_SET_AGENTS,
            ProjectsSetAgentsParams.serializer(),
            JsonElement.serializer(),
        )

    val PROJECTS_DISCOVER_REPOS: RpcMethod<ProjectsDiscoverReposParams, JsonElement> =
        RpcMethod(
            WsMethods.PROJECTS_DISCOVER_REPOS,
            ProjectsDiscoverReposParams.serializer(),
            JsonElement.serializer(),
        )

    val FREE_TIER_STATUS: RpcMethod<FreeTierStatusParams, JsonElement> =
        RpcMethod(
            WsMethods.FREE_TIER_STATUS,
            FreeTierStatusParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val PROFILES_LIST: RpcMethod<ProfilesListParams, JsonElement> =
        RpcMethod(
            WsMethods.PROFILES_LIST,
            ProfilesListParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val PROFILES_CONFIGURE: RpcMethod<ProfilesConfigureParams, JsonElement> =
        RpcMethod(
            WsMethods.PROFILES_CONFIGURE,
            ProfilesConfigureParams.serializer(),
            JsonElement.serializer(),
        )

    val PROFILES_SET_ASSET: RpcMethod<ProfilesSetAssetParams, JsonElement> =
        RpcMethod(
            WsMethods.PROFILES_SET_ASSET,
            ProfilesSetAssetParams.serializer(),
            JsonElement.serializer(),
        )

    val PROFILES_GET_ASSET: RpcMethod<ProfilesGetAssetParams, ProfilesGetAssetResult> =
        RpcMethod(
            WsMethods.PROFILES_GET_ASSET,
            ProfilesGetAssetParams.serializer(),
            ProfilesGetAssetResult.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val CONFIG_SET: RpcMethod<ConfigSetParams, JsonElement> =
        RpcMethod(
            WsMethods.CONFIG_SET,
            ConfigSetParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val CONFIG_GET: RpcMethod<ConfigGetParams, JsonElement> =
        RpcMethod(
            WsMethods.CONFIG_GET,
            ConfigGetParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val MODEL_OPTIONS: RpcMethod<ModelOptionsParams, JsonElement> =
        RpcMethod(
            WsMethods.MODEL_OPTIONS,
            ModelOptionsParams.serializer(),
            JsonElement.serializer(),
        )

    val PROMPT_HISTORY_LIST: RpcMethod<PromptHistoryListParams, PromptHistoryListResult> =
        RpcMethod(
            WsMethods.PROMPT_HISTORY_LIST,
            PromptHistoryListParams.serializer(),
            PromptHistoryListResult.serializer(),
        )

    val PROMPT_HISTORY_ADD: RpcMethod<PromptHistoryAddParams, PromptHistoryAddResult> =
        RpcMethod(
            WsMethods.PROMPT_HISTORY_ADD,
            PromptHistoryAddParams.serializer(),
            PromptHistoryAddResult.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val CLIENT_CAPABILITIES: RpcMethod<ClientCapabilitiesParams, JsonElement> =
        RpcMethod(
            WsMethods.CLIENT_CAPABILITIES,
            ClientCapabilitiesParams.serializer(),
            JsonElement.serializer(),
        )

    val CLIENT_HELLO: RpcMethod<ClientHelloParams, SessionResumedResult> =
        RpcMethod(
            WsMethods.CLIENT_HELLO,
            ClientHelloParams.serializer(),
            SessionResumedResult.serializer(),
        )

    val CLIENT_ACTIVITY: RpcMethod<ClientActivityParams, JsonElement> =
        RpcMethod(
            WsMethods.CLIENT_ACTIVITY,
            ClientActivityParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val COMMANDS_CATALOG: RpcMethod<CommandsCatalogParams, JsonElement> =
        RpcMethod(
            WsMethods.COMMANDS_CATALOG,
            CommandsCatalogParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val COMMAND_DISPATCH: RpcMethod<CommandDispatchParams, JsonElement> =
        RpcMethod(
            WsMethods.COMMAND_DISPATCH,
            CommandDispatchParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val SLASH_EXEC: RpcMethod<SlashExecParams, JsonElement> =
        RpcMethod(
            WsMethods.SLASH_EXEC,
            SlashExecParams.serializer(),
            JsonElement.serializer(),
        )

    /** Authority-only fenced session mutation (`session.mutate`, e.g. `rewind` #2055). */
    val SESSION_MUTATE: RpcMethod<SessionMutateParams, JsonElement> =
        RpcMethod(
            WsMethods.SESSION_MUTATE,
            SessionMutateParams.serializer(),
            JsonElement.serializer(),
        )

    val PROMPT_BACKGROUND: RpcMethod<PromptBackgroundParams, JsonElement> =
        RpcMethod(
            WsMethods.PROMPT_BACKGROUND,
            PromptBackgroundParams.serializer(),
            JsonElement.serializer(),
        )

    val RELOAD_MCP: RpcMethod<ReloadMcpParams, JsonElement> =
        RpcMethod(
            WsMethods.RELOAD_MCP,
            ReloadMcpParams.serializer(),
            JsonElement.serializer(),
        )

    val SKILLS_RELOAD: RpcMethod<SkillsReloadParams, JsonElement> =
        RpcMethod(
            WsMethods.SKILLS_RELOAD,
            SkillsReloadParams.serializer(),
            JsonElement.serializer(),
        )

    val ROLLBACK_LIST: RpcMethod<RollbackListParams, JsonElement> =
        RpcMethod(
            WsMethods.ROLLBACK_LIST,
            RollbackListParams.serializer(),
            JsonElement.serializer(),
        )

    val ROLLBACK_DIFF: RpcMethod<RollbackDiffParams, JsonElement> =
        RpcMethod(
            WsMethods.ROLLBACK_DIFF,
            RollbackDiffParams.serializer(),
            JsonElement.serializer(),
        )

    val ROLLBACK_RESTORE: RpcMethod<RollbackRestoreParams, JsonElement> =
        RpcMethod(
            WsMethods.ROLLBACK_RESTORE,
            RollbackRestoreParams.serializer(),
            JsonElement.serializer(),
        )

    val DELEGATION_PAUSE: RpcMethod<DelegationPauseParams, JsonElement> =
        RpcMethod(
            WsMethods.DELEGATION_PAUSE,
            DelegationPauseParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val FILE_ATTACH: RpcMethod<FileAttachParams, JsonElement> =
        RpcMethod(
            WsMethods.FILE_ATTACH,
            FileAttachParams.serializer(),
            JsonElement.serializer(),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val IMAGE_ATTACH_BYTES: RpcMethod<ImageAttachBytesParams, JsonElement> =
        RpcMethod(
            WsMethods.IMAGE_ATTACH_BYTES,
            ImageAttachBytesParams.serializer(),
            JsonElement.serializer(),
        )

    val MEDIA_ATTACH_BYTES: RpcMethod<MediaAttachBytesParams, JsonElement> =
        RpcMethod(
            WsMethods.MEDIA_ATTACH_BYTES,
            MediaAttachBytesParams.serializer(),
            JsonElement.serializer(),
        )

    val GROUPS_CAPABILITIES: RpcMethod<HostedCapabilitiesParams, HostedCapabilitiesWire> =
        RpcMethod(
            WsMethods.GROUPS_CAPABILITIES,
            HostedCapabilitiesParams.serializer(),
            HostedCapabilitiesWire.serializer(),
        )

    val GROUPS_LIST: RpcMethod<HostedListParams, HostedRoomList> =
        RpcMethod(
            WsMethods.GROUPS_LIST,
            HostedListParams.serializer(),
            HostedRoomList.serializer(),
        )

    val GROUPS_LIST_ALL: RpcMethod<HostedListParams, HostedRoomList> =
        RpcMethod(
            WsMethods.GROUPS_LIST_ALL,
            HostedListParams.serializer(),
            HostedRoomList.serializer(),
        )

    val GROUPS_CREATE: RpcMethod<HostedCreateParams, HostedCreateReceipt> =
        RpcMethod(
            WsMethods.GROUPS_CREATE,
            HostedCreateParams.serializer(),
            HostedCreateReceipt.serializer(),
        )

    val GROUPS_DISBAND: RpcMethod<HostedDisbandParams, HostedDisbandReceipt> =
        RpcMethod(
            WsMethods.GROUPS_DISBAND,
            HostedDisbandParams.serializer(),
            HostedDisbandReceipt.serializer(),
        )

    val GROUPS_RENAME: RpcMethod<HostedRenameParams, HostedRenameReceipt> =
        RpcMethod(
            WsMethods.GROUPS_RENAME,
            HostedRenameParams.serializer(),
            HostedRenameReceipt.serializer(),
        )

    val GROUPS_CONTINUE: RpcMethod<HostedContinueParams, HostedContinueReceipt> =
        RpcMethod(
            WsMethods.GROUPS_CONTINUE,
            HostedContinueParams.serializer(),
            HostedContinueReceipt.serializer(),
        )

    val GROUPS_ATTACHMENT_UPLOAD: RpcMethod<HostedAttachmentUploadParams, HostedAttachmentReceipt> =
        RpcMethod(
            WsMethods.GROUPS_ATTACHMENT_UPLOAD,
            HostedAttachmentUploadParams.serializer(),
            HostedAttachmentReceipt.serializer(),
        )

    val GROUPS_ATTACHMENT_DOWNLOAD: RpcMethod<HostedAttachmentDownloadParams, HostedAttachmentBytes> =
        RpcMethod(
            WsMethods.GROUPS_ATTACHMENT_DOWNLOAD,
            HostedAttachmentDownloadParams.serializer(),
            HostedAttachmentBytes.serializer(),
        )

    val GROUPS_STATE: RpcMethod<HostedStateParams, HostedRoomSnapshot> =
        RpcMethod(
            WsMethods.GROUPS_STATE,
            HostedStateParams.serializer(),
            HostedRoomSnapshot.serializer(),
        )

    val GROUPS_CONTEXT: RpcMethod<HostedContextParams, HostedContextReceipt> =
        RpcMethod(
            "groups.context",
            HostedContextParams.serializer(),
            HostedContextReceipt.serializer(),
        )

    val GROUPS_MEMBERS_UPDATE: RpcMethod<HostedMembersUpdateParams, HostedMembersUpdateReceipt> =
        RpcMethod(
            WsMethods.GROUPS_MEMBERS_UPDATE,
            HostedMembersUpdateParams.serializer(),
            HostedMembersUpdateReceipt.serializer(),
        )

    val GROUPS_LOG: RpcMethod<HostedLogParams, HostedLogPage> =
        RpcMethod(
            WsMethods.GROUPS_LOG,
            HostedLogParams.serializer(),
            HostedLogPage.serializer(),
        )

    val GROUPS_SEND: RpcMethod<HostedSendParams, HostedSendReceipt> =
        RpcMethod(
            WsMethods.GROUPS_SEND,
            HostedSendParams.serializer(),
            HostedSendReceipt.serializer(),
        )

    val GROUPS_STOP: RpcMethod<HostedStopParams, HostedStopReceipt> =
        RpcMethod(
            WsMethods.GROUPS_STOP,
            HostedStopParams.serializer(),
            HostedStopReceipt.serializer(),
        )

    val GROUPS_RETRY: RpcMethod<HostedRetryParams, HostedRetryReceipt> =
        RpcMethod(
            WsMethods.GROUPS_RETRY,
            HostedRetryParams.serializer(),
            HostedRetryReceipt.serializer(),
        )

    val GROUPS_APPROVE: RpcMethod<HostedApproveParams, HostedApproveReceipt> =
        RpcMethod(
            WsMethods.GROUPS_APPROVE,
            HostedApproveParams.serializer(),
            HostedApproveReceipt.serializer(),
        )

    // ── Cron Inbox (board #1145) ────────────────────────────────────────
    val INBOX_LIST: RpcMethod<InboxListParams, InboxListResult> =
        RpcMethod(
            WsMethods.INBOX_LIST,
            InboxListParams.serializer(),
            InboxListResult.serializer(),
        )

    val INBOX_READ: RpcMethod<InboxReadParams, InboxReadResult> =
        RpcMethod(
            WsMethods.INBOX_READ,
            InboxReadParams.serializer(),
            InboxReadResult.serializer(),
        )

    // ── Petdex companion (issue #2005) ──────────────────────────────────
    val PET_INFO: RpcMethod<PetInfoParams, PetInfoResult> =
        RpcMethod(
            WsMethods.PET_INFO,
            PetWireSerializer(PetInfoParams.serializer()),
            PetWireSerializer(PetInfoResult.serializer()),
        )

    val PET_INFO_META: RpcMethod<EmptyParams, PetInfoMetaResult> =
        RpcMethod(
            WsMethods.PET_INFO_META,
            EmptyParams.serializer(),
            PetWireSerializer(PetInfoMetaResult.serializer()),
        )

    val PET_GALLERY: RpcMethod<PetGalleryParams, PetGalleryResult> =
        RpcMethod(
            WsMethods.PET_GALLERY,
            PetWireSerializer(PetGalleryParams.serializer()),
            PetWireSerializer(PetGalleryResult.serializer()),
        )

    val PET_SELECT: RpcMethod<PetSlugParams, PetSlugResult> =
        RpcMethod(
            WsMethods.PET_SELECT,
            PetWireSerializer(PetSlugParams.serializer()),
            PetWireSerializer(PetSlugResult.serializer()),
        )

    val PET_REMOVE: RpcMethod<PetSlugParams, PetSlugResult> =
        RpcMethod(
            WsMethods.PET_REMOVE,
            PetWireSerializer(PetSlugParams.serializer()),
            PetWireSerializer(PetSlugResult.serializer()),
        )

    val PET_RENAME: RpcMethod<PetRenameParams, PetSlugResult> =
        RpcMethod(
            WsMethods.PET_RENAME,
            PetWireSerializer(PetRenameParams.serializer()),
            PetWireSerializer(PetSlugResult.serializer()),
        )

    val PET_EXPORT: RpcMethod<PetSlugParams, PetExportResult> =
        RpcMethod(
            WsMethods.PET_EXPORT,
            PetWireSerializer(PetSlugParams.serializer()),
            PetWireSerializer(PetExportResult.serializer()),
        )

    val PET_THUMB: RpcMethod<PetThumbParams, PetThumbResult> =
        RpcMethod(
            WsMethods.PET_THUMB,
            PetWireSerializer(PetThumbParams.serializer()),
            PetWireSerializer(PetThumbResult.serializer()),
        )

    val PET_DISABLE: RpcMethod<EmptyParams, PetOkResult> =
        RpcMethod(
            WsMethods.PET_DISABLE,
            EmptyParams.serializer(),
            PetWireSerializer(PetOkResult.serializer()),
        )

    val PET_SCALE: RpcMethod<PetScaleParams, PetScaleResult> =
        RpcMethod(
            WsMethods.PET_SCALE,
            PetWireSerializer(PetScaleParams.serializer()),
            PetWireSerializer(PetScaleResult.serializer()),
        )

    val PET_CANCEL: RpcMethod<PetCancelParams, PetOkResult> =
        RpcMethod(
            WsMethods.PET_CANCEL,
            PetWireSerializer(PetCancelParams.serializer()),
            PetWireSerializer(PetOkResult.serializer()),
        )

    val PET_GENERATE_STATUS: RpcMethod<EmptyParams, PetGenerateStatusResult> =
        RpcMethod(
            WsMethods.PET_GENERATE_STATUS,
            EmptyParams.serializer(),
            PetWireSerializer(PetGenerateStatusResult.serializer()),
        )

    val PET_GENERATE: RpcMethod<PetGenerateParams, PetGenerateResult> =
        RpcMethod(
            WsMethods.PET_GENERATE,
            PetWireSerializer(PetGenerateParams.serializer()),
            PetWireSerializer(PetGenerateResult.serializer()),
        )

    val PET_HATCH: RpcMethod<PetHatchParams, PetHatchResult> =
        RpcMethod(
            WsMethods.PET_HATCH,
            PetWireSerializer(PetHatchParams.serializer()),
            PetWireSerializer(PetHatchResult.serializer()),
        )

    // Passthrough JsonElement results: callers keep their existing legacy decoders.
    val IMAGE_ATTACH: RpcMethod<ImageAttachParams, JsonElement> =
        RpcMethod(
            WsMethods.IMAGE_ATTACH,
            ImageAttachParams.serializer(),
            JsonElement.serializer(),
        )

    val IMAGE_DETACH: RpcMethod<ImageDetachParams, JsonElement> =
        RpcMethod(
            WsMethods.IMAGE_DETACH,
            ImageDetachParams.serializer(),
            JsonElement.serializer(),
        )

    val MEDIA_ATTACH: RpcMethod<MediaAttachParams, JsonElement> =
        RpcMethod(
            WsMethods.MEDIA_ATTACH,
            MediaAttachParams.serializer(),
            JsonElement.serializer(),
        )

    /** Every typed method. GatewayContractTest iterates this; future migrations append here. */
    val all: List<RpcMethod<*, *>> =
        listOf(
            SESSION_EVENTS_SINCE,
            SESSION_CREATE,
            SESSION_RESUME,
            PROMPT_SUBMIT,
            PROMPT_CANCEL,
            PROMPT_RECEIPT,
            CLARIFY_LOCK,
            CLARIFY_ACTIVITY,
            SESSION_INTERRUPT,
            SESSION_CONTROL_READ,
            SESSION_CONTROL,
            SESSION_STEER,
            SESSION_REDIRECT,
            SESSION_LIST,
            SESSION_BRANCH,
            SESSION_BRANCH_WHOLE,
            SESSION_COMPRESS,
            SESSION_CONTEXT_BREAKDOWN,
            SESSION_USAGE,
            SESSION_ACCOUNT_USAGE,
            SESSION_WORKSPACE_MOVE,
            SESSION_EXPORT,
            SESSION_ARCHIVE,
            SESSION_TITLE,
            PROMPT_BTW,
            PROMPT_RESUME_QUEUE,
            APPROVAL_PENDING,
            APPROVAL_RECEIVED,
            APPROVAL_RESPOND,
            APPROVAL_SAVE_RULE,
            PROVIDER_AUTH_STATUS,
            PROVIDER_AUTH_REFRESH,
            SESSION_ACTIVE_LIST,
            SUBSCRIPTION_STATE,
            SUBSCRIPTION_PREVIEW,
            SUBSCRIPTION_CHANGE,
            SUBSCRIPTION_UPGRADE,
            SUBSCRIPTION_RESUME,
            USAGE_BARS,
            VAULT_LIST,
            VAULT_SOURCES,
            VAULT_SOURCE_SET,
            VAULT_UNLOCK,
            VAULT_LOCK,
            VAULT_UPDATE,
            CONNECTORS_LIST,
            CONNECTORS_CONNECT,
            CONNECTORS_OPERATION_STATUS,
            CONNECTORS_CATALOG,
            CONNECTORS_ACCOUNTS,
            CONNECTORS_ACCOUNTS_REMOVE,
            CONNECTORS_POLICY_GET,
            CONNECTORS_POLICY_SET,
            CONNECTORS_TOOLS,
            CONNECTION_RESPOND,
            CONNECTION_SIGN_IN,
            CONNECTORS_OPERATION_WAKE,
            SUBAGENT_LIST,
            SUBAGENT_TAIL,
            SUBAGENT_INTERRUPT,
            SUBAGENT_STEER,
            SUBAGENT_ROSTER,
            MCP_SERVERS_STATUS,
            PROCESS_LIST,
            PROCESS_KILL,
            PROCESS_STOP,
            PLUGINS_MANAGE,
            PLUGINS_CATALOG_LOOKUP,
            I18N_LANGUAGES,
            I18N_CATALOG,
            COMPLETE_PATH,
            PROJECTS_LIST,
            PROJECTS_CREATE,
            PROJECTS_UPDATE,
            PROJECTS_DELETE,
            PROJECTS_ARCHIVE,
            PROJECTS_ADD_FOLDER,
            PROJECTS_REMOVE_FOLDER,
            PROJECTS_SET_PRIMARY,
            PROJECTS_SET_AGENTS,
            PROJECTS_DISCOVER_REPOS,
            FREE_TIER_STATUS,
            PROFILES_LIST,
            PROFILES_CONFIGURE,
            PROFILES_SET_ASSET,
            PROFILES_GET_ASSET,
            CONFIG_SET,
            CONFIG_GET,
            MODEL_OPTIONS,
            PROMPT_HISTORY_LIST,
            PROMPT_HISTORY_ADD,
            CLIENT_CAPABILITIES,
            CLIENT_HELLO,
            CLIENT_ACTIVITY,
            COMMANDS_CATALOG,
            COMMAND_DISPATCH,
            SLASH_EXEC,
            PROMPT_BACKGROUND,
            RELOAD_MCP,
            SKILLS_RELOAD,
            ROLLBACK_LIST,
            ROLLBACK_DIFF,
            ROLLBACK_RESTORE,
            DELEGATION_PAUSE,
            FILE_ATTACH,
            IMAGE_ATTACH_BYTES,
            MEDIA_ATTACH_BYTES,
            GROUPS_CAPABILITIES,
            GROUPS_LIST,
            GROUPS_LIST_ALL,
            GROUPS_CREATE,
            GROUPS_DISBAND,
            GROUPS_RENAME,
            GROUPS_CONTINUE,
            GROUPS_ATTACHMENT_UPLOAD,
            GROUPS_ATTACHMENT_DOWNLOAD,
            GROUPS_STATE,
            GROUPS_CONTEXT,
            GROUPS_MEMBERS_UPDATE,
            GROUPS_LOG,
            GROUPS_SEND,
            GROUPS_STOP,
            GROUPS_RETRY,
            GROUPS_APPROVE,
            INBOX_LIST,
            INBOX_READ,
            PET_INFO,
            PET_INFO_META,
            PET_GALLERY,
            PET_SELECT,
            PET_REMOVE,
            PET_RENAME,
            PET_EXPORT,
            PET_THUMB,
            PET_DISABLE,
            PET_SCALE,
            PET_CANCEL,
            PET_GENERATE_STATUS,
            PET_GENERATE,
            PET_HATCH,
            IMAGE_ATTACH,
            IMAGE_DETACH,
            MEDIA_ATTACH,
        )
}
