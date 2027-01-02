package com.m57.hermescontrol.data.remote

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.AchievementsResponse
import com.m57.hermescontrol.data.model.ActionResponse
import com.m57.hermescontrol.data.model.ActionStatusResponse
import com.m57.hermescontrol.data.model.ActiveProfileResponse
import com.m57.hermescontrol.data.model.AddMcpServerRequest
import com.m57.hermescontrol.data.model.AgentPluginInstallBody
import com.m57.hermescontrol.data.model.AnalyticsResponse
import com.m57.hermescontrol.data.model.AnalyticsTotals
import com.m57.hermescontrol.data.model.AudioTranscriptionRequest
import com.m57.hermescontrol.data.model.AudioTranscriptionResponse
import com.m57.hermescontrol.data.model.AuxiliaryModelsResponse
import com.m57.hermescontrol.data.model.BackupTriggerRequest
import com.m57.hermescontrol.data.model.BulkDeleteRequest
import com.m57.hermescontrol.data.model.BulkDeleteResponse
import com.m57.hermescontrol.data.model.CancelHermesUpdateRequest
import com.m57.hermescontrol.data.model.CancelUpdateResponse
import com.m57.hermescontrol.data.model.CatalogProfilesResponse
import com.m57.hermescontrol.data.model.CatalogSetupResponse
import com.m57.hermescontrol.data.model.ChatImageUploadResponse
import com.m57.hermescontrol.data.model.ChatMediaUploadResponse
import com.m57.hermescontrol.data.model.CheckpointsResponse
import com.m57.hermescontrol.data.model.ConfigIssuesResponse
import com.m57.hermescontrol.data.model.ConfigSchemaResponse
import com.m57.hermescontrol.data.model.ConfigUpdateRequest
import com.m57.hermescontrol.data.model.CreateCronJobRequest
import com.m57.hermescontrol.data.model.CreateProfileRequest
import com.m57.hermescontrol.data.model.CreateTaskBody
import com.m57.hermescontrol.data.model.CreateWebhookRequest
import com.m57.hermescontrol.data.model.CredentialPoolAddRequest
import com.m57.hermescontrol.data.model.CredentialPoolResponse
import com.m57.hermescontrol.data.model.CronBlueprintListResponse
import com.m57.hermescontrol.data.model.CronCancelResult
import com.m57.hermescontrol.data.model.CronJob
import com.m57.hermescontrol.data.model.CronJobRunsResponse
import com.m57.hermescontrol.data.model.CuratorResponse
import com.m57.hermescontrol.data.model.DebugShareRequest
import com.m57.hermescontrol.data.model.DebugShareResponse
import com.m57.hermescontrol.data.model.DeleteWebhookResponse
import com.m57.hermescontrol.data.model.DeliveryTargetsResponse
import com.m57.hermescontrol.data.model.DoctorResponse
import com.m57.hermescontrol.data.model.EmptySessionsCountResponse
import com.m57.hermescontrol.data.model.EmptySessionsDeleteResponse
import com.m57.hermescontrol.data.model.EnvVarConfig
import com.m57.hermescontrol.data.model.EnvVarDeleteRequest
import com.m57.hermescontrol.data.model.EnvVarRevealRequest
import com.m57.hermescontrol.data.model.EnvVarRevealResponse
import com.m57.hermescontrol.data.model.EnvVarUpdate
import com.m57.hermescontrol.data.model.GatewayMigrationPlan
import com.m57.hermescontrol.data.model.GatewayMigrationStartResponse
import com.m57.hermescontrol.data.model.GeminiLiveModelsResponse
import com.m57.hermescontrol.data.model.HealthStatus
import com.m57.hermescontrol.data.model.HookCreateRequest
import com.m57.hermescontrol.data.model.HookDeleteRequest
import com.m57.hermescontrol.data.model.HookResponse
import com.m57.hermescontrol.data.model.InstantiateBlueprintRequest
import com.m57.hermescontrol.data.model.KanbanBoardResponse
import com.m57.hermescontrol.data.model.KanbanBoardsResponse
import com.m57.hermescontrol.data.model.LatestDescendantResponse
import com.m57.hermescontrol.data.model.LearningGraphResponse
import com.m57.hermescontrol.data.model.LocalModelJobActionResponse
import com.m57.hermescontrol.data.model.LocalModelJobIdBody
import com.m57.hermescontrol.data.model.LocalModelJobsResponse
import com.m57.hermescontrol.data.model.LocalModelsHardware
import com.m57.hermescontrol.data.model.LocalModelsStatus
import com.m57.hermescontrol.data.model.LockSkillRequest
import com.m57.hermescontrol.data.model.LockSkillResponse
import com.m57.hermescontrol.data.model.LogResponse
import com.m57.hermescontrol.data.model.ManagedDirectoryCreate
import com.m57.hermescontrol.data.model.ManagedFileActionResponse
import com.m57.hermescontrol.data.model.ManagedFileDelete
import com.m57.hermescontrol.data.model.ManagedFileRead
import com.m57.hermescontrol.data.model.ManagedFileUpload
import com.m57.hermescontrol.data.model.ManagedFilesListResponse
import com.m57.hermescontrol.data.model.McpCatalogInstallRequest
import com.m57.hermescontrol.data.model.McpCatalogResponse
import com.m57.hermescontrol.data.model.McpOAuthCancelResponse
import com.m57.hermescontrol.data.model.McpOAuthFlowResponse
import com.m57.hermescontrol.data.model.McpServer
import com.m57.hermescontrol.data.model.McpServerAuthStatusResponse
import com.m57.hermescontrol.data.model.McpServerSignOutResponse
import com.m57.hermescontrol.data.model.McpServerTestResponse
import com.m57.hermescontrol.data.model.McpServerToggleRequest
import com.m57.hermescontrol.data.model.McpServersReplaceRequest
import com.m57.hermescontrol.data.model.McpServersResponse
import com.m57.hermescontrol.data.model.MemoryProviderConfigResponse
import com.m57.hermescontrol.data.model.MemoryProviderConfigUpdateRequest
import com.m57.hermescontrol.data.model.MemoryProviderConfigUpdateResponse
import com.m57.hermescontrol.data.model.MemoryProviderSetupRequest
import com.m57.hermescontrol.data.model.MemoryProviderSetupResponse
import com.m57.hermescontrol.data.model.MemoryResetRequest
import com.m57.hermescontrol.data.model.MemoryResetResponse
import com.m57.hermescontrol.data.model.MemoryResponse
import com.m57.hermescontrol.data.model.MessagingCatalogInstallRequest
import com.m57.hermescontrol.data.model.MessagingCatalogInstallResponse
import com.m57.hermescontrol.data.model.MessagingPlatformResponse
import com.m57.hermescontrol.data.model.MessagingPlatformTestResult
import com.m57.hermescontrol.data.model.MessagingPlatformUpdate
import com.m57.hermescontrol.data.model.MessagingPlatformUpdateResponse
import com.m57.hermescontrol.data.model.MoaConfigResponse
import com.m57.hermescontrol.data.model.ModelAssignmentRequest
import com.m57.hermescontrol.data.model.ModelAssignmentResponse
import com.m57.hermescontrol.data.model.ModelInfoResponse
import com.m57.hermescontrol.data.model.ModelOptionsResponse
import com.m57.hermescontrol.data.model.ModelsAnalyticsResponse
import com.m57.hermescontrol.data.model.OAuthCancelResponse
import com.m57.hermescontrol.data.model.OAuthCliAccountsResponse
import com.m57.hermescontrol.data.model.OAuthPollResponse
import com.m57.hermescontrol.data.model.OAuthProvidersResponse
import com.m57.hermescontrol.data.model.OAuthRemoveAccountResponse
import com.m57.hermescontrol.data.model.OAuthStartRequest
import com.m57.hermescontrol.data.model.OAuthStartResponse
import com.m57.hermescontrol.data.model.OAuthSubmitRequest
import com.m57.hermescontrol.data.model.OAuthSubmitResponse
import com.m57.hermescontrol.data.model.PairingApproveRequest
import com.m57.hermescontrol.data.model.PairingResponse
import com.m57.hermescontrol.data.model.PairingRevokeRequest
import com.m57.hermescontrol.data.model.PluginCatalogResponse
import com.m57.hermescontrol.data.model.PluginProvidersPutRequest
import com.m57.hermescontrol.data.model.PluginsHubResponse
import com.m57.hermescontrol.data.model.PortalResponse
import com.m57.hermescontrol.data.model.ProfileCatalogInstallRequest
import com.m57.hermescontrol.data.model.ProfileCatalogInstallResponse
import com.m57.hermescontrol.data.model.ProfileCatalogSetupRequest
import com.m57.hermescontrol.data.model.ProfileCatalogSetupResponse
import com.m57.hermescontrol.data.model.ProfileCatalogUpdateRequest
import com.m57.hermescontrol.data.model.ProfileCatalogUpdateResponse
import com.m57.hermescontrol.data.model.ProfileDescribeAutoRequest
import com.m57.hermescontrol.data.model.ProfileDescribeAutoResponse
import com.m57.hermescontrol.data.model.ProfileSetupCommandResponse
import com.m57.hermescontrol.data.model.ProfileSoulResponse
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.model.PruneRequest
import com.m57.hermescontrol.data.model.PruneResponse
import com.m57.hermescontrol.data.model.RawConfigResponse
import com.m57.hermescontrol.data.model.RecentUnlock
import com.m57.hermescontrol.data.model.RenameProfileRequest
import com.m57.hermescontrol.data.model.SaveSkillContentRequest
import com.m57.hermescontrol.data.model.ScanStatus
import com.m57.hermescontrol.data.model.SessionDetailResponse
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionListResponse
import com.m57.hermescontrol.data.model.SessionMessagesAroundResponse
import com.m57.hermescontrol.data.model.SessionMessagesResponse
import com.m57.hermescontrol.data.model.SessionMutationSnapshot
import com.m57.hermescontrol.data.model.SessionRenameRequest
import com.m57.hermescontrol.data.model.SessionSearchResponse
import com.m57.hermescontrol.data.model.SessionStatsResponse
import com.m57.hermescontrol.data.model.SessionTimelineResponse
import com.m57.hermescontrol.data.model.SetActiveProfileRequest
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.data.model.SkillContentResponse
import com.m57.hermescontrol.data.model.SkillHubInstallRequest
import com.m57.hermescontrol.data.model.SkillHubPreviewResponse
import com.m57.hermescontrol.data.model.SkillHubSearchResponse
import com.m57.hermescontrol.data.model.SkillHubSourcesResponse
import com.m57.hermescontrol.data.model.SkillHubUninstallRequest
import com.m57.hermescontrol.data.model.SkillScanResponse
import com.m57.hermescontrol.data.model.StatusResponse
import com.m57.hermescontrol.data.model.SystemStatsResponse
import com.m57.hermescontrol.data.model.TelegramOnboardingApplyRequest
import com.m57.hermescontrol.data.model.TelegramOnboardingApplyResponse
import com.m57.hermescontrol.data.model.TelegramOnboardingStartRequest
import com.m57.hermescontrol.data.model.TelegramOnboardingStartResponse
import com.m57.hermescontrol.data.model.TelegramOnboardingStatusResponse
import com.m57.hermescontrol.data.model.ToggleSkillRequest
import com.m57.hermescontrol.data.model.Toolset
import com.m57.hermescontrol.data.model.ToolsetConfigResponse
import com.m57.hermescontrol.data.model.ToolsetEnvUpdateRequest
import com.m57.hermescontrol.data.model.ToolsetEnvUpdateResponse
import com.m57.hermescontrol.data.model.ToolsetPostSetupRequest
import com.m57.hermescontrol.data.model.ToolsetPostSetupResponse
import com.m57.hermescontrol.data.model.ToolsetProviderSelectRequest
import com.m57.hermescontrol.data.model.ToolsetProviderSelectResponse
import com.m57.hermescontrol.data.model.ToolsetToggleRequest
import com.m57.hermescontrol.data.model.TtsSpeakRequest
import com.m57.hermescontrol.data.model.TtsSpeakResponse
import com.m57.hermescontrol.data.model.UpdateActiveWorkResponse
import com.m57.hermescontrol.data.model.UpdateChannelRequest
import com.m57.hermescontrol.data.model.UpdateCheckResponse
import com.m57.hermescontrol.data.model.UpdateCronJobRequest
import com.m57.hermescontrol.data.model.UpdateProfileDescriptionRequest
import com.m57.hermescontrol.data.model.UpdateProfileModelRequest
import com.m57.hermescontrol.data.model.UpdateProfileSoulRequest
import com.m57.hermescontrol.data.model.UpdateRawConfigRequest
import com.m57.hermescontrol.data.model.UpdateReceiptResponse
import com.m57.hermescontrol.data.model.VoiceLiveReleaseRequest
import com.m57.hermescontrol.data.model.VoiceLiveReleaseResponse
import com.m57.hermescontrol.data.model.VoiceLiveSessionRequest
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.model.VoiceLiveStatusResponse
import com.m57.hermescontrol.data.model.WebhookSubscription
import com.m57.hermescontrol.data.model.WebhookToggleSubscriptionRequest
import com.m57.hermescontrol.data.model.WebhooksResponse
import com.m57.hermescontrol.data.model.WebhooksToggleRequest
import kotlinx.serialization.json.JsonElement
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming
import retrofit2.http.Tag

interface HermesApiService : KanbanApiService {
    @GET("api/skills/content")
    suspend fun getSkillContent(
        @Query("name") name: String,
    ): Response<SkillContentResponse>

    @PUT("api/skills/content")
    suspend fun saveSkillContent(
        @Body body: SaveSkillContentRequest,
    ): Response<Unit>

    @GET("api/status")
    suspend fun getStatus(): Response<StatusResponse>

    @GET("api/health")
    suspend fun getHealth(): Response<HealthStatus>

    @GET("api/sessions")
    suspend fun getSessions(
        @Query("limit") limit: Int = 20,
        @Query("offset") offset: Int = 0,
        @Query("order") order: String = "recent",
        @Query("source") source: String? = null,
        @Query("exclude_sources") excludeSources: String? = null,
        // exclude (backend default) | include | only (issue #1496)
        @Query("archived") archived: String? = null,
    ): Response<SessionListResponse>

    @GET("api/sessions/search")
    suspend fun searchSessions(
        @Query("q") q: String,
        @Query("profile") profile: String? = null,
        @Query("source") source: String? = null,
        @Query("exclude_sources") excludeSources: String? = null,
        @Query("limit") limit: Int = 20,
        @Query("offset") offset: Int = 0,
    ): Response<SessionSearchResponse>

    @GET("api/sessions/{id}/messages")
    suspend fun getSessionMessages(
        // Preserve slashes in session IDs — backend generates IDs containing '/' characters (issue #468).
        // Contract: The server-generated sessionId must only contain URL-safe characters (no ?, #, or spaces).
        @Path("id", encoded = true) sessionId: String,
        @Query("limit") limit: Int? = null,
        @Query("offset") offset: Int = 0,
        // Issue #859: order=latest pages back from the newest message (offset
        // measured from the end, page returned chronologically). Omitted on
        // legacy backends that don't know the param — they ignore it.
        @Query("order") order: String? = null,
        @Query("include_compacted") includeCompacted: Boolean? = true,
        @Query("profile") profile: String? = null,
    ): Response<SessionMessagesResponse>

    @GET("api/sessions/{id}/timeline")
    suspend fun getSessionTimeline(
        @Path("id", encoded = true) sessionId: String,
        @Query("profile") profile: String? = null,
        @Query("limit") limit: Int = 500,
        @Query("after_row_id") afterRowId: Int = 0,
    ): Response<SessionTimelineResponse>

    @GET("api/sessions/{id}/messages/around")
    suspend fun getSessionMessagesAround(
        @Path("id", encoded = true) sessionId: String,
        @Query("row_id") rowId: Int,
        @Query("profile") profile: String? = null,
        @Query("limit") limit: Int = 120,
    ): Response<SessionMessagesAroundResponse>

    @GET("api/sessions/stats")
    suspend fun getSessionStats(): Response<SessionStatsResponse>

    // Rename is PATCH /api/sessions/{id} with {title} — the backend never
    // registered PUT .../rename (404; issue #785). Desktop uses the same PATCH.
    @PATCH("api/sessions/{id}")
    suspend fun renameSession(
        // Preserve slashes in session IDs — backend generates IDs containing '/' characters (issue #468).
        // Contract: The server-generated sessionId must only contain URL-safe characters (no ?, #, or spaces).
        @Path("id", encoded = true) sessionId: String,
        @Body body: SessionRenameRequest,
    ): Response<Unit>

    // Pin/unpin rides the same PATCH /api/sessions/{id} — body carries only
    // {pinned} plus the mutation fence (backend SessionRename model, any subset accepted).
    @PATCH("api/sessions/{id}")
    suspend fun setSessionPinned(
        @Path("id", encoded = true) sessionId: String,
        @Body body: SessionRenameRequest,
    ): Response<Unit>

    // Archive/unarchive rides the same PATCH /api/sessions/{id} — body carries only
    // {archived} plus the mutation fence (backend SessionRename model; issue #1496).
    @PATCH("api/sessions/{id}")
    suspend fun setSessionRead(
        @Path("id", encoded = true) sessionId: String,
        @Body body: SessionRenameRequest,
    ): Response<Unit>

    @PATCH("api/sessions/{id}")
    suspend fun setSessionArchived(
        @Path("id", encoded = true) sessionId: String,
        @Body body: SessionRenameRequest,
    ): Response<Unit>

    // Project attach/detach rides the same fenced PATCH /api/sessions/{id} with {project_membership}.
    @PATCH("api/sessions/{id}")
    suspend fun setSessionProject(
        @Path("id", encoded = true) sessionId: String,
        @Body body: SessionRenameRequest,
    ): Response<Unit>

    @POST("api/sessions/bulk-delete")
    suspend fun bulkDeleteSessions(
        @Body body: BulkDeleteRequest,
    ): Response<BulkDeleteResponse>

    @DELETE("api/sessions/{id}")
    suspend fun deleteSession(
        // Preserve slashes in session IDs — backend generates IDs containing '/' characters (issue #468).
        // Contract: The server-generated sessionId must only contain URL-safe characters (no ?, #, or spaces).
        @Path("id", encoded = true) sessionId: String,
        // Mutation identity. Current backends commit no unfenced destructive write
        // (409 client_upgrade_required), so callers quote the snapshot counters.
        // Omitted on older backends, which is what those accept.
        @Query("request_id") requestId: String? = null,
        @Query("expected_revision") expectedRevision: Int? = null,
        @Query("expected_generation") expectedGeneration: Int? = null,
    ): Response<Unit>

    @GET("api/sessions/{id}/mutation-snapshot")
    suspend fun getSessionMutationSnapshot(
        @Path("id", encoded = true) sessionId: String,
    ): Response<SessionMutationSnapshot>

    @POST("api/sessions/prune")
    suspend fun pruneSessions(
        @Body body: PruneRequest,
    ): Response<PruneResponse>

    // ── Admin: Empty-session cleanup + branch resolution (issue #787) ──
    @GET("api/sessions/empty/count")
    suspend fun getEmptySessionCount(): Response<EmptySessionsCountResponse>

    @DELETE("api/sessions/empty")
    suspend fun deleteEmptySessions(): Response<EmptySessionsDeleteResponse>

    @GET("api/sessions/{id}/latest-descendant")
    suspend fun getLatestDescendant(
        @Path("id", encoded = true) sessionId: String,
    ): Response<LatestDescendantResponse>

    @GET("api/sessions/{id}")
    suspend fun getSessionDetail(
        // Preserve slashes in session IDs — backend generates IDs containing '/' characters (issue #468).
        // Contract: The server-generated sessionId must only contain URL-safe characters (no ?, #, or spaces).
        @Path("id", encoded = true) sessionId: String,
        @Query("profile") profile: String? = null,
    ): Response<SessionDetailResponse>

    @GET("api/sessions/{id}")
    suspend fun getSessionInfo(
        @Path("id", encoded = true) sessionId: String,
        @Query("profile") profile: String? = null,
    ): Response<SessionInfo>

    @GET("api/model/info")
    suspend fun getModelInfo(
        @Query("profile") profile: String? = null,
    ): Response<ModelInfoResponse>

    @GET("api/system/stats")
    suspend fun getSystemStats(): Response<SystemStatsResponse>

    @GET("api/analytics/usage")
    suspend fun getAnalytics(
        @Query("days") days: Int,
        @Query("profile") profile: String? = null,
        @Tag scope: DataScope? = null,
    ): Response<AnalyticsResponse>

    @GET("api/analytics/models")
    suspend fun getModelsAnalytics(
        @Query("days") days: Int,
        @Query("profile") profile: String? = null,
        @Tag scope: DataScope? = null,
    ): Response<ModelsAnalyticsResponse>

    @GET("api/skills")
    suspend fun getSkills(): Response<List<Skill>>

    @GET("api/skills/hub/search")
    suspend fun searchSkillsHub(
        @Query("q") q: String,
        @Query("source") source: String? = null,
        @Query("limit") limit: Int? = null,
    ): Response<SkillHubSearchResponse>

    @GET("api/skills/hub/preview")
    suspend fun previewHubSkill(
        @Query("identifier") identifier: String,
    ): Response<SkillHubPreviewResponse>

    @GET("api/skills/hub/scan")
    suspend fun scanHubSkill(
        @Query("identifier") identifier: String,
    ): Response<SkillScanResponse>

    @POST("api/skills/hub/install")
    suspend fun installHubSkill(
        @Body body: SkillHubInstallRequest,
    ): Response<ActionResponse>

    @POST("api/skills/hub/uninstall")
    suspend fun uninstallHubSkill(
        @Body body: SkillHubUninstallRequest,
    ): Response<ActionResponse>

    @GET("api/skills/hub/sources")
    suspend fun getSkillHubSources(): Response<SkillHubSourcesResponse>

    @PUT("api/skills/toggle")
    suspend fun toggleSkill(
        @Body body: ToggleSkillRequest,
    ): Response<Unit>

    @PUT("api/skills/lock")
    suspend fun lockSkill(
        @Body body: LockSkillRequest,
    ): Response<LockSkillResponse>

    @GET("api/cron/jobs")
    suspend fun getCronJobs(
        @Query("profile") profile: String? = null,
    ): Response<List<CronJob>>

    @POST("api/cron/jobs/{id}/pause")
    suspend fun pauseCronJob(
        @Path("id") id: String,
    ): Response<Unit>

    @POST("api/cron/jobs/{id}/resume")
    suspend fun resumeCronJob(
        @Path("id") id: String,
    ): Response<Unit>

    @GET("api/cron/jobs/{id}")
    suspend fun getCronJob(
        @Path("id") id: String,
    ): Response<CronJob>

    @GET("api/cron/jobs/{id}/runs")
    suspend fun getCronJobRuns(
        @Path("id") id: String,
        @Query("limit") limit: Int? = null,
    ): Response<CronJobRunsResponse>

    @POST("api/cron/jobs")
    suspend fun createCronJob(
        @Body body: CreateCronJobRequest,
    ): Response<CronJob>

    @PUT("api/cron/jobs/{id}")
    suspend fun updateCronJob(
        @Path("id") id: String,
        @Body body: UpdateCronJobRequest,
    ): Response<CronJob>

    @POST("api/cron/jobs/{id}/trigger")
    suspend fun triggerCronJob(
        @Path("id") id: String,
    ): Response<Unit>

    @POST("api/cron/jobs/{id}/cancel")
    suspend fun cancelCronJob(
        @Path("id") id: String,
    ): Response<CronCancelResult>

    @DELETE("api/cron/jobs/{id}")
    suspend fun deleteCronJob(
        @Path("id") id: String,
    ): Response<Unit>

    @GET("api/cron/blueprints")
    suspend fun getCronBlueprints(): Response<CronBlueprintListResponse>

    @POST("api/cron/blueprints/instantiate")
    suspend fun instantiateBlueprint(
        @Body body: InstantiateBlueprintRequest,
    ): Response<CronJob>

    @GET("api/cron/delivery-targets")
    suspend fun getCronDeliveryTargets(): Response<DeliveryTargetsResponse>

    @POST("api/gateway/start")
    suspend fun startGateway(): Response<Unit>

    @POST("api/gateway/stop")
    suspend fun stopGateway(): Response<Unit>

    @POST("api/gateway/restart")
    suspend fun restartGateway(): Response<Unit>

    @GET("api/gateway/migrate/plan")
    suspend fun getGatewayMigrationPlan(): Response<GatewayMigrationPlan>

    @POST("api/gateway/migrate")
    suspend fun startGatewayMigration(): Response<GatewayMigrationStartResponse>

    @GET("api/profiles")
    suspend fun getProfiles(): Response<ProfilesResponse>

    @POST("api/profiles")
    suspend fun createProfile(
        @Body body: CreateProfileRequest,
    ): Response<Unit>

    @GET("api/profiles/active")
    suspend fun getActiveProfile(): Response<ActiveProfileResponse>

    @POST("api/profiles/active")
    suspend fun setActiveProfile(
        @Body body: SetActiveProfileRequest,
    ): Response<Unit>

    @GET("api/profiles/{name}/soul")
    suspend fun getProfileSoul(
        @Path("name") name: String,
    ): Response<ProfileSoulResponse>

    @PUT("api/profiles/{name}/soul")
    suspend fun updateProfileSoul(
        @Path("name") name: String,
        @Body body: UpdateProfileSoulRequest,
    ): Response<Unit>

    @PUT("api/profiles/{name}/model")
    suspend fun updateProfileModel(
        @Path("name") name: String,
        @Body body: UpdateProfileModelRequest,
    ): Response<Unit>

    @PUT("api/profiles/{name}/description")
    suspend fun updateProfileDescription(
        @Path("name") name: String,
        @Body body: UpdateProfileDescriptionRequest,
    ): Response<Unit>

    @PATCH("api/profiles/{name}")
    suspend fun renameProfile(
        @Path("name") name: String,
        @Body body: RenameProfileRequest,
    ): Response<Unit>

    @DELETE("api/profiles/{name}")
    suspend fun deleteProfile(
        @Path("name") name: String,
    ): Response<Unit>

    @POST("api/profiles/{name}/describe-auto")
    suspend fun describeProfileAuto(
        @Path("name") name: String,
        @Body body: ProfileDescribeAutoRequest,
    ): Response<ProfileDescribeAutoResponse>

    @GET("api/profiles/{name}/setup-command")
    suspend fun getProfileSetupCommand(
        @Path("name") name: String,
    ): Response<ProfileSetupCommandResponse>

    @GET("api/profiles/catalog")
    suspend fun getProfileCatalog(
        @Query("include_entries") includeEntries: Boolean? = null,
    ): Response<CatalogProfilesResponse>

    @POST("api/profiles/catalog")
    suspend fun installCatalogProfile(
        @Body request: ProfileCatalogInstallRequest,
    ): Response<ProfileCatalogInstallResponse>

    @GET("api/profiles/catalog/setup")
    suspend fun getProfileCatalogSetup(
        @Query("id") id: String,
        @Query("name") name: String? = null,
    ): Response<CatalogSetupResponse>

    @POST("api/profiles/catalog/setup")
    suspend fun checkProfileCatalogSetup(
        @Body request: ProfileCatalogSetupRequest,
    ): Response<ProfileCatalogSetupResponse>

    @POST("api/profiles/catalog/update")
    suspend fun updateCatalogProfile(
        @Body request: ProfileCatalogUpdateRequest,
    ): Response<ProfileCatalogUpdateResponse>

    @GET("api/tools/toolsets")
    suspend fun getToolsets(): Response<List<Toolset>>

    @PUT("api/tools/toolsets/{name}")
    suspend fun toggleToolset(
        @Path("name") name: String,
        @Body body: ToolsetToggleRequest,
    ): Response<Unit>

    // ── Per-toolset management (issue #782) ────────────────────────────
    @GET("api/tools/toolsets/{name}/config")
    suspend fun getToolsetConfig(
        @Path("name") name: String,
    ): Response<ToolsetConfigResponse>

    @PUT("api/tools/toolsets/{name}/provider")
    suspend fun selectToolsetProvider(
        @Path("name") name: String,
        @Body body: ToolsetProviderSelectRequest,
    ): Response<ToolsetProviderSelectResponse>

    @PUT("api/tools/toolsets/{name}/env")
    suspend fun saveToolsetEnv(
        @Path("name") name: String,
        @Body body: ToolsetEnvUpdateRequest,
    ): Response<ToolsetEnvUpdateResponse>

    @POST("api/tools/toolsets/{name}/post-setup")
    suspend fun runToolsetPostSetup(
        @Path("name") name: String,
        @Body body: ToolsetPostSetupRequest,
    ): Response<ToolsetPostSetupResponse>

    @GET("api/plugins/hermes-achievements/achievements")
    suspend fun getAchievements(): Response<AchievementsResponse>

    @GET("api/plugins/hermes-achievements/scan-status")
    suspend fun getAchievementScanStatus(): Response<ScanStatus>

    @POST("api/plugins/hermes-achievements/rescan")
    suspend fun rescanAchievements(): Response<AchievementsResponse>

    @POST("api/plugins/hermes-achievements/reset-state")
    suspend fun resetAchievementState(): Response<Unit>

    @GET("api/plugins/hermes-achievements/recent-unlocks")
    suspend fun getRecentUnlocks(): Response<List<RecentUnlock>>

    @GET("api/config/raw")
    suspend fun getRawConfig(): Response<RawConfigResponse>

    @PUT("api/config/raw")
    suspend fun updateRawConfig(
        @Body body: UpdateRawConfigRequest,
    ): Response<Unit>

    @GET("api/config")
    suspend fun getConfig(): Response<Map<String, JsonElement>>

    @GET("api/config")
    suspend fun getSavedConfig(
        @Query("profile") profile: String? = null,
        @Query("include_defaults") includeDefaults: Boolean = false,
    ): Response<Map<String, JsonElement>>

    @GET("api/config/schema")
    suspend fun getConfigSchema(): Response<ConfigSchemaResponse>

    @GET("api/config/defaults")
    suspend fun getConfigDefaults(): Response<Map<String, JsonElement>>

    @GET("api/config/issues")
    suspend fun getConfigIssues(): Response<ConfigIssuesResponse>

    @PUT("api/config")
    suspend fun updateConfig(
        @Body body: ConfigUpdateRequest,
    ): Response<Unit>

    @GET("api/mcp/servers")
    suspend fun getMcpServers(): Response<McpServersResponse>

    @PUT("api/mcp/servers/{name}/enabled")
    suspend fun toggleMcpServer(
        @Path("name") name: String,
        @Body body: McpServerToggleRequest,
    ): Response<Unit>

    @POST("api/mcp/servers/{name}/test")
    suspend fun testMcpServer(
        @Path("name") name: String,
    ): Response<McpServerTestResponse>

    @DELETE("api/mcp/servers/{name}")
    suspend fun deleteMcpServer(
        @Path("name") name: String,
    ): Response<Unit>

    @POST("api/mcp/servers")
    suspend fun addMcpServer(
        @Body body: AddMcpServerRequest,
    ): Response<McpServer>

    @PUT("api/mcp/servers")
    suspend fun replaceMcpServers(
        @Body body: McpServersReplaceRequest,
    ): Response<Unit>

    @GET("api/mcp/servers/{name}/auth")
    suspend fun getMcpServerAuthStatus(
        @Path("name") name: String,
    ): Response<McpServerAuthStatusResponse>

    @POST("api/mcp/servers/{name}/auth")
    suspend fun authMcpServer(
        @Path("name") name: String,
    ): Response<McpOAuthFlowResponse>

    @POST("api/mcp/servers/{name}/sign-out")
    suspend fun signOutMcpServer(
        @Path("name") name: String,
    ): Response<McpServerSignOutResponse>

    @GET("api/mcp/oauth/flows/{flow_id}")
    suspend fun getMcpOAuthFlowStatus(
        @Path("flow_id") flowId: String,
    ): Response<McpOAuthFlowResponse>

    @DELETE("api/mcp/oauth/flows/{flow_id}")
    suspend fun cancelMcpOAuthFlow(
        @Path("flow_id") flowId: String,
    ): Response<McpOAuthCancelResponse>

    @GET("api/mcp/catalog")
    suspend fun getMcpCatalog(): Response<McpCatalogResponse>

    @POST("api/mcp/catalog/install")
    suspend fun installMcpCatalogEntry(
        @Body body: McpCatalogInstallRequest,
    ): Response<ActionResponse>

    @GET("api/webhooks")
    suspend fun getWebhooks(): Response<WebhooksResponse>

    @POST("api/webhooks/enable")
    suspend fun toggleWebhooks(
        @Body body: WebhooksToggleRequest,
    ): Response<Unit>

    @POST("api/webhooks")
    suspend fun createWebhook(
        @Body body: CreateWebhookRequest,
    ): Response<WebhookSubscription>

    @DELETE("api/webhooks/{name}")
    suspend fun deleteWebhook(
        @Path("name") name: String,
    ): Response<DeleteWebhookResponse>

    @PUT("api/webhooks/{name}/enabled")
    suspend fun setWebhookEnabled(
        @Path("name") name: String,
        @Body body: WebhookToggleSubscriptionRequest,
    ): Response<Unit>

    @GET("api/model/options")
    suspend fun getModelOptions(
        @Query("refresh") refresh: Boolean = false,
        @Query("include_unconfigured") includeUnconfigured: Boolean = false,
        @Query("picker_usage") pickerUsage: Boolean = false,
    ): Response<ModelOptionsResponse>

    @GET("api/model/auxiliary")
    suspend fun getAuxiliaryModels(): Response<AuxiliaryModelsResponse>

    @GET("api/model/moa")
    suspend fun getMoaModels(): Response<MoaConfigResponse>

    @PUT("api/model/moa")
    suspend fun saveMoaModels(
        @Body body: MoaConfigResponse,
    ): Response<MoaConfigResponse>

    @POST("api/model/set")
    suspend fun setModelAssignment(
        @Body body: ModelAssignmentRequest,
    ): Response<ModelAssignmentResponse>

    @GET("api/local-models/status")
    suspend fun getLocalModelsStatus(): Response<LocalModelsStatus>

    @GET("api/local-models/hardware")
    suspend fun getLocalModelsHardware(): Response<LocalModelsHardware>

    @GET("api/local-models/jobs")
    suspend fun getLocalModelJobs(): Response<LocalModelJobsResponse>

    @POST("api/local-models/download/pause")
    suspend fun pauseLocalModelDownload(
        @Body body: LocalModelJobIdBody,
    ): Response<LocalModelJobActionResponse>

    @POST("api/local-models/download/resume")
    suspend fun resumeLocalModelDownload(
        @Body body: LocalModelJobIdBody,
    ): Response<LocalModelJobActionResponse>

    @GET("api/logs")
    suspend fun getLogs(
        @Query("file") file: String = "agent",
        @Query("lines") lines: Int = 100,
        @Query("level") level: String = "ALL",
        @Query("component") component: String = "all",
    ): Response<LogResponse>

    @GET("api/dashboard/plugins/hub")
    suspend fun getPlugins(): Response<PluginsHubResponse>

    @GET("api/dashboard/plugins/catalog")
    suspend fun getPluginCatalog(): Response<PluginCatalogResponse>

    @POST("api/dashboard/agent-plugins/install")
    suspend fun installPlugin(
        @Body body: AgentPluginInstallBody,
    ): Response<Unit>

    @POST("api/dashboard/agent-plugins/{name}/update")
    suspend fun updatePlugin(
        @Path("name", encoded = true) name: String,
        @Body body: com.m57.hermescontrol.data.model.PluginUpdateRequest,
    ): Response<com.m57.hermescontrol.data.model.PluginUpdateResult>

    @POST("api/dashboard/agent-plugins/{name}/enable")
    suspend fun enablePlugin(
        @Path("name", encoded = true) name: String,
    ): Response<Unit>

    @POST("api/dashboard/agent-plugins/{name}/disable")
    suspend fun disablePlugin(
        @Path("name", encoded = true) name: String,
    ): Response<Unit>

    @GET("api/dashboard/plugins/rescan")
    suspend fun rescanPlugins(): Response<Unit>

    @PUT("api/dashboard/plugin-providers")
    suspend fun savePluginProviders(
        @Body body: PluginProvidersPutRequest,
    ): Response<Unit>

    @POST("api/dashboard/plugins/{name}/visibility")
    suspend fun setPluginVisibility(
        @Path("name", encoded = true) name: String,
        @Body body: Map<String, Boolean>,
    ): Response<Unit>

    @GET("api/dashboard/plugins")
    suspend fun getDashboardPlugins(): Response<kotlinx.serialization.json.JsonElement>

    @GET("api/dashboard/themes")
    suspend fun getDashboardThemes(): Response<com.m57.hermescontrol.data.model.DashboardThemesResponse>

    @GET("api/desktop-plugins/root")
    suspend fun getDesktopPluginsRoot(): Response<com.m57.hermescontrol.data.model.DesktopPluginsRootResponse>

    @GET("api/desktop-plugins/list")
    suspend fun listDesktopPlugins(
        @Query("path") path: String,
    ): Response<com.m57.hermescontrol.data.model.DesktopPluginsListResponse>

    @GET("api/desktop-plugins/read")
    suspend fun readDesktopPluginFile(
        @Query("path") path: String,
    ): Response<com.m57.hermescontrol.data.model.DesktopPluginsReadResponse>

    @POST("api/desktop-plugins/reconcile")
    suspend fun reconcileDesktopPlugins(): Response<com.m57.hermescontrol.data.model.DesktopPluginsReconcileResponse>

    @POST("api/desktop-plugins/adopt")
    suspend fun adoptDesktopPluginHalf(
        @Body body: com.m57.hermescontrol.data.model.DesktopPluginsAdoptRequest,
    ): Response<com.m57.hermescontrol.data.model.DesktopPluginsAdoptResponse>

    @POST("api/webapp/socket-ticket")
    suspend fun mintPluginSocketTicket(
        @Query("socket") socket: String = "plugin",
        @Query("plugin") plugin: String,
        @Query("profile") profile: String? = null,
    ): Response<com.m57.hermescontrol.data.model.PluginSocketTicketResponse>

    @GET("api/messaging/platforms")
    suspend fun getMessagingPlatforms(
        @Query("profile") profile: String? = null,
    ): Response<MessagingPlatformResponse>

    @PUT("api/messaging/platforms/{platform_id}")
    suspend fun configurePlatform(
        @Path("platform_id") platformId: String,
        @Body config: MessagingPlatformUpdate,
    ): Response<MessagingPlatformUpdateResponse>

    /** Catalog install clones and resolves deps; call through [com.m57.hermescontrol.data.remote.ApiClient.messagingCatalogApi]. */
    @POST("api/messaging/catalog/{name}/install")
    suspend fun installMessagingCatalogPlatform(
        @Path("name") name: String,
        @Body body: MessagingCatalogInstallRequest = MessagingCatalogInstallRequest(),
    ): Response<MessagingCatalogInstallResponse>

    @POST("api/messaging/platforms/{platform_id}/test")
    suspend fun testMessagingPlatform(
        @Path("platform_id") platformId: String,
    ): Response<MessagingPlatformTestResult>

    @POST("api/messaging/telegram/onboarding/start")
    suspend fun startTelegramOnboarding(
        @Body body: TelegramOnboardingStartRequest,
    ): Response<TelegramOnboardingStartResponse>

    @GET("api/messaging/telegram/onboarding/{pairing_id}")
    suspend fun getTelegramOnboardingStatus(
        @Path("pairing_id") pairingId: String,
    ): Response<TelegramOnboardingStatusResponse>

    @POST("api/messaging/telegram/onboarding/{pairing_id}/apply")
    suspend fun applyTelegramOnboarding(
        @Path("pairing_id") pairingId: String,
        @Body body: TelegramOnboardingApplyRequest,
    ): Response<TelegramOnboardingApplyResponse>

    @HTTP(method = "DELETE", path = "api/messaging/telegram/onboarding/{pairing_id}", hasBody = false)
    suspend fun cancelTelegramOnboarding(
        @Path("pairing_id") pairingId: String,
    ): Response<Unit>

    // ── DM pairing management (issue #776) ──────────────────────────────
    // Approve/revoke messaging users who requested access via pairing
    // codes. Pending requests are approved by `request_id` (as returned by
    // GET /api/pairing); the `code` field is the one-time code a user
    // relays from their DM.

    @GET("api/pairing")
    suspend fun getPairing(): Response<PairingResponse>

    @POST("api/pairing/approve")
    suspend fun approvePairing(
        @Body body: PairingApproveRequest,
    ): Response<Unit>

    @POST("api/pairing/revoke")
    suspend fun revokePairing(
        @Body body: PairingRevokeRequest,
    ): Response<Unit>

    @POST("api/pairing/clear-pending")
    suspend fun clearPendingPairing(): Response<Unit>

    // ── OAuth provider management (issue #534) ──────────────────────────
    // Auth: the dashboard gates /start, /submit, /disconnect, /cancel via
    // `_require_token`, which accepts either `X-Hermes-Session-Token` OR the
    // legacy `Authorization: Bearer <token>`. ApiClient already injects the
    // Bearer token on every request, so no extra header code is needed here.
    // (poll is tokenless — read-only session state.)

    @GET("api/providers/oauth")
    suspend fun getOAuthProviders(): Response<OAuthProvidersResponse>

    @DELETE("api/providers/oauth/{provider_id}")
    suspend fun disconnectOAuthProvider(
        @Path("provider_id") providerId: String,
    ): Response<Unit>

    @POST("api/providers/oauth/{provider_id}/start")
    suspend fun startOAuthLogin(
        @Path("provider_id") providerId: String,
        // Retrofit rejects a null @Body before any request is sent, so the no-account
        // case sends OAuthStartRequest(account = null) instead of null.
        @Body body: OAuthStartRequest,
    ): Response<OAuthStartResponse>

    @GET("api/providers/oauth/{provider_id}/accounts")
    suspend fun getOAuthCliAccounts(
        @Path("provider_id") providerId: String,
    ): Response<OAuthCliAccountsResponse>

    @DELETE("api/providers/oauth/{provider_id}/accounts/{entry_id}")
    suspend fun removeOAuthCliAccount(
        @Path("provider_id") providerId: String,
        @Path("entry_id") entryId: String,
    ): Response<OAuthRemoveAccountResponse>

    @POST("api/providers/oauth/{provider_id}/submit")
    suspend fun submitOAuthCode(
        @Path("provider_id") providerId: String,
        @Body body: OAuthSubmitRequest,
    ): Response<OAuthSubmitResponse>

    @GET("api/providers/oauth/{provider_id}/poll/{session_id}")
    suspend fun pollOAuthSession(
        @Path("provider_id") providerId: String,
        @Path("session_id") sessionId: String,
    ): Response<OAuthPollResponse>

    @HTTP(method = "DELETE", path = "api/providers/oauth/sessions/{session_id}", hasBody = false)
    suspend fun cancelOAuthSession(
        @Path("session_id") sessionId: String,
    ): Response<OAuthCancelResponse>

    @GET("api/env")
    suspend fun getEnvVars(): Response<Map<String, EnvVarConfig>>

    @PUT("api/env")
    suspend fun updateEnvVar(
        @Body body: EnvVarUpdate,
    ): Response<Unit>

    @POST("api/env/reveal")
    suspend fun revealEnvVar(
        @Body request: EnvVarRevealRequest,
    ): Response<EnvVarRevealResponse>

    @HTTP(method = "DELETE", path = "api/env", hasBody = true)
    suspend fun deleteEnvVar(
        @Body request: EnvVarDeleteRequest,
    ): Response<Unit>

    // Backend requires a JSON body (BackupRequest) — bodyless POST 422s.
    @POST("api/ops/backup")
    suspend fun triggerBackup(
        @Body body: BackupTriggerRequest,
    ): Response<ActionResponse>

    @POST("api/ops/doctor")
    suspend fun runDoctor(): Response<DoctorResponse>

    @GET("api/plugins/kanban/boards")
    suspend fun getKanbanBoards(): Response<KanbanBoardsResponse>

    @GET("api/plugins/kanban/board")
    suspend fun getKanbanBoard(): Response<KanbanBoardResponse>

    @POST("api/plugins/kanban/boards/{slug}/switch")
    suspend fun switchKanbanBoard(
        @Path("slug") slug: String,
    ): Response<Unit>

    @PATCH("api/plugins/kanban/tasks/{id}")
    suspend fun updateKanbanTask(
        @Path("id") taskId: String,
        @Body body: Map<String, String?>,
    ): Response<Unit>

    @POST("api/plugins/kanban/tasks")
    suspend fun createKanbanTask(
        @Query("board") board: String?,
        @Body task: CreateTaskBody,
    ): Response<Unit>

    // ── Admin: Hermes update ──────────────────────────────────────────
    @GET("api/hermes/update/check")
    suspend fun checkHermesUpdate(
        @Query("force") force: Boolean = false,
    ): Response<UpdateCheckResponse>

    @POST("api/hermes/update/channel")
    suspend fun setHermesUpdateChannel(
        @Body body: UpdateChannelRequest,
    ): Response<UpdateCheckResponse>

    @POST("api/hermes/update")
    suspend fun updateHermes(): Response<ActionResponse>

    @GET("api/hermes/update/active-work")
    suspend fun getUpdateActiveWork(): Response<UpdateActiveWorkResponse>

    @POST("api/hermes/update/cancel")
    suspend fun cancelHermesUpdate(
        @Body body: CancelHermesUpdateRequest = CancelHermesUpdateRequest(),
    ): Response<CancelUpdateResponse>

    // ── Admin: Hermes update receipt (issue #958) ──
    // Returns the durable record of the last `hermes update` run. 404 when no
    // receipt exists yet (handled as "no info to show", not an error).
    @GET("api/hermes/update/receipt")
    suspend fun getUpdateReceipt(): Response<UpdateReceiptResponse>

    // ── Admin: Portal ─────────────────────────────────────────────────
    @GET("api/portal")
    suspend fun getPortal(): Response<PortalResponse>

    // ── Admin: Curator ────────────────────────────────────────────────
    @GET("api/learning/graph")
    suspend fun getLearningGraph(
        @Query("profile") profile: String? = null,
    ): Response<LearningGraphResponse>

    @GET("api/curator")
    suspend fun getCurator(): Response<CuratorResponse>

    @PUT("api/curator/paused")
    suspend fun setCuratorPaused(
        @Body body: Map<String, Boolean>,
    ): Response<ActionResponse>

    @POST("api/curator/run")
    suspend fun runCurator(): Response<ActionResponse>

    // ── Admin: Memory ─────────────────────────────────────────────────
    @GET("api/memory")
    suspend fun getMemory(): Response<MemoryResponse>

    @GET("api/memory/providers/{name}/config")
    suspend fun getMemoryProviderConfig(
        @Path("name") name: String,
    ): Response<MemoryProviderConfigResponse>

    @PUT("api/memory/providers/{name}/config")
    suspend fun updateMemoryProviderConfig(
        @Path("name") name: String,
        @Body body: MemoryProviderConfigUpdateRequest,
    ): Response<MemoryProviderConfigUpdateResponse>

    @POST("api/memory/providers/{name}/setup")
    suspend fun setupMemoryProvider(
        @Path("name") name: String,
        @Body body: MemoryProviderSetupRequest,
    ): Response<MemoryProviderSetupResponse>

    @POST("api/memory/reset")
    suspend fun resetMemory(
        @Body body: MemoryResetRequest,
    ): Response<MemoryResetResponse>

    // ── Admin: Credential pool ────────────────────────────────────────
    @GET("api/credentials/pool")
    suspend fun getCredentialPool(): Response<CredentialPoolResponse>

    @POST("api/credentials/pool")
    suspend fun addCredentialPoolEntry(
        @Body body: CredentialPoolAddRequest,
    ): Response<ActionResponse>

    @DELETE("api/credentials/pool/{provider}/{index}")
    suspend fun removeCredentialPoolEntry(
        @Path("provider") provider: String,
        @Path("index") index: Int,
    ): Response<ActionResponse>

    // ── Admin: Operations ─────────────────────────────────────────────
    @POST("api/ops/security-audit")
    suspend fun runSecurityAudit(): Response<ActionResponse>

    @POST("api/ops/prompt-size")
    suspend fun runPromptSize(): Response<ActionResponse>

    @POST("api/ops/dump")
    suspend fun runDump(): Response<ActionResponse>

    @POST("api/ops/config-migrate")
    suspend fun runConfigMigrate(): Response<ActionResponse>

    @POST("api/skills/hub/update")
    suspend fun updateSkillsFromHub(
        @Body body: Map<String, String> = emptyMap(),
    ): Response<ActionResponse>

    // ── Official Hermes Mobile connector (push notifications) ─────────
    @GET("api/plugins/hermes-mobile-app-connector/setup")
    suspend fun getMobileConnectorSetup(): Response<com.m57.hermescontrol.notification.push.ConnectorSetupResponse>

    @GET("api/plugins/hermes-mobile-app-connector/pair")
    suspend fun getMobileConnectorPairStatus():
        Response<com.m57.hermescontrol.notification.push.ConnectorPairStatusResponse>

    @POST("api/plugins/hermes-mobile-app-connector/pair")
    suspend fun pairMobileConnector(
        @Body body: com.m57.hermescontrol.notification.push.ConnectorPairRequest,
    ): Response<com.m57.hermescontrol.notification.push.ConnectorPairResponse>

    @DELETE("api/plugins/hermes-mobile-app-connector/pair")
    suspend fun unpairMobileConnector(): Response<com.m57.hermescontrol.notification.push.ConnectorPairStatusResponse>

    // ── Admin: Backup download ────────────────────────────────────────
    // @Streaming: backups are 300+ MB — Retrofit's default buffering of
    // ResponseBody OOMs the app (observed crash with a 327MB archive).
    @Streaming
    @GET("api/ops/backup/download")
    suspend fun downloadBackup(
        @Query("archive") archive: String,
    ): Response<ResponseBody>

    // ── Admin: Backup import ──────────────────────────────────────────
    // Multipart upload (issue #786): the path-based POST /api/ops/import
    // is useless on a phone (server-side path typed into the app); the
    // desktop's upload contract is the real one — file + force.
    @Multipart
    @POST("api/ops/import-upload")
    suspend fun importUpload(
        @Part("force") force: okhttp3.RequestBody,
        @Part file: okhttp3.MultipartBody.Part,
        @Query("profile") profile: String? = null,
    ): Response<ActionResponse>

    // ── Admin: Debug share ────────────────────────────────────────────
    @POST("api/ops/debug-share")
    suspend fun runDebugShare(
        @Body body: DebugShareRequest,
    ): Response<DebugShareResponse>

    // ── Admin: Checkpoints ────────────────────────────────────────────
    @GET("api/ops/checkpoints")
    suspend fun getCheckpoints(): Response<CheckpointsResponse>

    @POST("api/ops/checkpoints/prune")
    suspend fun pruneCheckpoints(): Response<ActionResponse>

    // ── Admin: Shell hooks ────────────────────────────────────────────
    @GET("api/ops/hooks")
    suspend fun getHooks(): Response<HookResponse>

    @POST("api/ops/hooks")
    suspend fun createHook(
        @Body body: HookCreateRequest,
    ): Response<ActionResponse>

    @HTTP(method = "DELETE", path = "api/ops/hooks", hasBody = true)
    suspend fun deleteHook(
        @Body body: HookDeleteRequest,
    ): Response<ActionResponse>

    // ── Admin: Action status (log viewer) ────────────────────────────
    @GET("api/actions/{name}/status")
    suspend fun getActionStatus(
        @Path("name") name: String,
        @Query("lines") lines: Int = 200,
        @Query("action_id") actionId: String? = null,
    ): Response<ActionStatusResponse>

    // ── Managed Files ──────────────────────────────────────────────────
    // Backed by hermes_cli/web_server.py /api/files* endpoints. The mobile app
    // talks to the dashboard (9120) and authenticates with the standard
    // Bearer/session-cookie middleware, so no ?token= query param is needed.
    @GET("api/files")
    suspend fun listManagedFiles(
        @Query("path") path: String? = null,
    ): Response<ManagedFilesListResponse>

    @GET("api/files/read")
    suspend fun readManagedFile(
        @Query("path") path: String,
    ): Response<ManagedFileRead>

    @POST("api/files/upload")
    suspend fun uploadManagedFile(
        @Body body: ManagedFileUpload,
    ): Response<ManagedFileActionResponse>

    @Multipart
    @POST("api/files/upload-stream")
    suspend fun uploadManagedFileStream(
        @Part("path") path: okhttp3.RequestBody,
        @Part("overwrite") overwrite: okhttp3.RequestBody,
        @Part file: okhttp3.MultipartBody.Part,
    ): Response<ManagedFileActionResponse>

    // `{"data_url", "filename"}` JSON, streamed by the caller so a large image never sits in memory.
    @POST("api/chat/image-upload")
    suspend fun uploadChatImage(
        @Query("profile") profile: String?,
        @Body body: okhttp3.RequestBody,
    ): Response<ChatImageUploadResponse>

    // `{"data_url", "filename"}` JSON, streamed by the caller so a large audio/video clip never sits in memory.
    @POST("api/chat/media-upload")
    suspend fun uploadChatMedia(
        @Query("profile") profile: String?,
        @Body body: okhttp3.RequestBody,
    ): Response<ChatMediaUploadResponse>

    @POST("api/files/mkdir")
    suspend fun createManagedDirectory(
        @Body body: ManagedDirectoryCreate,
    ): Response<ManagedFileActionResponse>

    @HTTP(method = "DELETE", path = "api/files", hasBody = true)
    suspend fun deleteManagedFile(
        @Body body: ManagedFileDelete,
    ): Response<ManagedFileActionResponse>

    // ── Audio: server-side transcription ────────────────────────────────
    // The dashboard's voice relay (hermes_cli/web_routers/audio.py) — the
    // same endpoint the desktop client's voice notes use. The clip rides
    // inline as a base64 data URL; the server resolves STT through the
    // active profile's configured provider.
    @POST("api/audio/transcribe")
    suspend fun transcribeAudio(
        @Body body: AudioTranscriptionRequest,
    ): Response<AudioTranscriptionResponse>

    @POST("api/auth/ws-ticket")
    suspend fun mintSpeechTicket(): Response<com.m57.hermescontrol.data.ws.WsTicketResponse>

    @POST("api/audio/speak")
    suspend fun speakText(
        @Body request: TtsSpeakRequest,
        @Query("profile") profile: String? = null,
    ): Response<TtsSpeakResponse>

    // ── Audio: Live Voice broker ─────────────────────────────────────────
    @GET("api/audio/voice-live/status")
    suspend fun getVoiceLiveStatus(
        @Query("profile") profile: String? = null,
    ): Response<VoiceLiveStatusResponse>

    @POST("api/audio/voice-live/session")
    suspend fun createVoiceLiveSession(
        @Body body: VoiceLiveSessionRequest,
        @Query("profile") profile: String? = null,
    ): Response<VoiceLiveSessionResponse>

    @POST("api/audio/voice-live/release")
    suspend fun releaseVoiceLiveSession(
        @Body body: VoiceLiveReleaseRequest,
        @Query("profile") profile: String? = null,
    ): Response<VoiceLiveReleaseResponse>

    @GET("api/audio/voice-live/gemini/models")
    suspend fun getGeminiLiveModels(
        @Query("include_all") includeAll: Boolean = false,
        @Query("profile") profile: String? = null,
    ): Response<GeminiLiveModelsResponse>
}
