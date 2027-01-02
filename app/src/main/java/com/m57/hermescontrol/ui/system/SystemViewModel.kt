package com.m57.hermescontrol.ui.system

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ActionResponse
import com.m57.hermescontrol.data.model.ActionStatusResponse
import com.m57.hermescontrol.data.model.BackupTriggerRequest
import com.m57.hermescontrol.data.model.CheckpointsResponse
import com.m57.hermescontrol.data.model.CredentialPoolAddRequest
import com.m57.hermescontrol.data.model.CredentialPoolProvider
import com.m57.hermescontrol.data.model.CuratorResponse
import com.m57.hermescontrol.data.model.DebugShareRequest
import com.m57.hermescontrol.data.model.DebugShareResponse
import com.m57.hermescontrol.data.model.DoctorResponse
import com.m57.hermescontrol.data.model.GatewayMigrationPlan
import com.m57.hermescontrol.data.model.HookCreateRequest
import com.m57.hermescontrol.data.model.HookDeleteRequest
import com.m57.hermescontrol.data.model.HookResponse
import com.m57.hermescontrol.data.model.PortalResponse
import com.m57.hermescontrol.data.model.StatusResponse
import com.m57.hermescontrol.data.model.SystemStatsResponse
import com.m57.hermescontrol.data.model.UpdateChannelRequest
import com.m57.hermescontrol.data.model.UpdateCheckResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.ui.common.ActionProgressController
import com.m57.hermescontrol.ui.common.HermesUpdateController
import com.m57.hermescontrol.ui.common.ToastHost
import com.m57.hermescontrol.util.StreamingUriRequestBody
import com.m57.hermescontrol.util.uploadMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

data class SystemUiState(
    val isLoading: Boolean = false,
    val stats: SystemStatsResponse? = null,
    val portal: PortalResponse? = null,
    val curator: CuratorResponse? = null,
    val credentials: List<CredentialPoolProvider> = emptyList(),
    val checkpoints: CheckpointsResponse? = null,
    val hooks: HookResponse? = null,
    val updateInfo: UpdateCheckResponse? = null,
    val status: StatusResponse? = null,
    val migrationPlan: GatewayMigrationPlan? = null,
    val migrationSupported: Boolean? = null,
    val activeAction: String? = null,
    val actionLog: ActionStatusResponse? = null,
    val backupArchive: String? = null,
    val downloadableBackup: String? = null,
    val debugShare: DebugShareResponse? = null,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    // Form states
    val credProvider: String = "openrouter",
    val credKey: String = "",
    val credLabel: String = "",
    val addingCred: Boolean = false,
    // Hook modal
    val hookModalOpen: Boolean = false,
    val hookEvent: String = "pre_tool_call",
    val hookCommand: String = "",
    val hookMatcher: String = "",
    val hookTimeout: String = "",
    val hookApprove: Boolean = true,
    val creatingHook: Boolean = false,
    // Import (issue #786): SAF-picked backup archive staged by the screen
    val importFileName: String? = null,
    val isImporting: Boolean = false,
    val importProgress: Float? = null,
    // True while the async backup-archive retry loop is running
    val isDownloading: Boolean = false,
    // Debug share
    val shareRedact: Boolean = true,
    val sharing: Boolean = false,
    // Update
    val checkingUpdate: Boolean = false,
    val changingUpdateChannel: Boolean = false,
)

class SystemViewModel(
    application: Application,
    private val migrationDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val getCurrentScope: () -> DataScope? = { runCatching { AuthManager.currentDataScope() }.getOrNull() },
    private val getApiService: () -> HermesApiService = { ApiClient.hermesApi },
) : AndroidViewModel(application),
    ToastHost {
    companion object {
        private const val TAG = "SystemViewModel"

        // The backup action is async — retry a 404 download until the zip
        // exists (up to ~3 minutes, 328MB backups took ~70s in testing).
        private const val DOWNLOAD_RETRY_DELAY_MS = 5_000L
        private const val MAX_DOWNLOAD_ATTEMPTS = 36
        private val ALLOWED_UPDATE_CHANNELS = setOf("stable", "canary", "main")
    }

    private val _uiState = MutableStateFlow(SystemUiState())
    val uiState: StateFlow<SystemUiState> = _uiState.asStateFlow()

    /**
     * Progress popup for the update flow (issue #863): after the trigger POST
     * returns, [ActionProgressController] polls the action status log until
     * the update exits, then refreshes the whole screen so the version row
     * and update badge reflect the new build.
     */
    val serverUpdate = HermesUpdateController(viewModelScope) { loadAll() }
    private var updateCheckJob: Job? = null

    /** Progress popup for the optional gateway migration action. */
    val migrationProgress =
        ActionProgressController(
            scope = viewModelScope,
            onFinished = { status -> onMigrationFinished(status) },
        )

    private var actionPollingJob: Job? = null
    private var downloadJob: Job? = null
    private var importJob: Job? = null

    @Volatile
    private var importGeneration: Int = 0

    // ── Full parallel data load ────────────────────────────────────────

    fun loadAll() {
        // Migration support is optional; probe it independently so an older or
        // slow backend cannot hold up the required System data.
        loadMigrationPlan()
        refreshUpdateInfo(force = false, userRequested = false)
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }

            coroutineScope {
                val statsDeferred = async(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getSystemStats() } }
                val statusDeferred = async(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getStatus() } }
                val portalDeferred = async(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getPortal() } }
                val curatorDeferred = async(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getCurator() } }

                val credDeferred = async(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getCredentialPool() } }
                val checkpointsDeferred = async(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getCheckpoints() } }
                val hooksDeferred = async(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getHooks() } }
                val statsResult = statsDeferred.await()
                val statusResult = statusDeferred.await()

                // Phase 1: Un-gate UI immediately with fast host stats & gateway status (~100-200ms)
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        stats = (statsResult as? NetworkResult.Success)?.data ?: state.stats,
                        status = (statusResult as? NetworkResult.Success)?.data ?: state.status,
                        errorMessage = null,
                    )
                }

                if (BuildConfig.DEBUG) {
                    if (statsResult is NetworkResult.Failure) {
                        Log.w(TAG, "stats endpoint: ${statsResult.error.message}")
                    }
                    if (statusResult is NetworkResult.Failure) {
                        Log.w(TAG, "status endpoint: ${statusResult.error.message}")
                    }
                }

                // Phase 2: Progressively hydrate remaining sections as each endpoint resolves
                launch {
                    val portalResult = portalDeferred.await()
                    if (portalResult is NetworkResult.Success) {
                        _uiState.update { it.copy(portal = portalResult.data) }
                    } else if (BuildConfig.DEBUG && portalResult is NetworkResult.Failure) {
                        Log.w(TAG, "portal endpoint: ${portalResult.error.message}")
                    }
                }

                launch {
                    val curatorResult = curatorDeferred.await()
                    if (curatorResult is NetworkResult.Success) {
                        _uiState.update { it.copy(curator = curatorResult.data) }
                    } else if (BuildConfig.DEBUG && curatorResult is NetworkResult.Failure) {
                        Log.w(TAG, "curator endpoint: ${curatorResult.error.message}")
                    }
                }

                launch {
                    val credResult = credDeferred.await()
                    if (credResult is NetworkResult.Success) {
                        _uiState.update { it.copy(credentials = credResult.data.providers.orEmpty()) }
                    } else if (BuildConfig.DEBUG && credResult is NetworkResult.Failure) {
                        Log.w(TAG, "credentials endpoint: ${credResult.error.message}")
                    }
                }

                launch {
                    val checkpointsResult = checkpointsDeferred.await()
                    if (checkpointsResult is NetworkResult.Success) {
                        _uiState.update { it.copy(checkpoints = checkpointsResult.data) }
                    } else if (BuildConfig.DEBUG && checkpointsResult is NetworkResult.Failure) {
                        Log.w(TAG, "checkpoints endpoint: ${checkpointsResult.error.message}")
                    }
                }

                launch {
                    val hooksResult = hooksDeferred.await()
                    if (hooksResult is NetworkResult.Success) {
                        _uiState.update { it.copy(hooks = hooksResult.data) }
                    } else if (BuildConfig.DEBUG && hooksResult is NetworkResult.Failure) {
                        Log.w(TAG, "hooks endpoint: ${hooksResult.error.message}")
                    }
                }
            }
        }
    }

    // ── Targeted Data Reloads ──────────────────────────────────────────

    fun loadCredentials() {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getCredentialPool() } }
            if (result is NetworkResult.Success) {
                _uiState.update { it.copy(credentials = result.data.providers ?: emptyList()) }
            }
        }
    }

    fun loadHooks() {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getHooks() } }
            if (result is NetworkResult.Success) {
                _uiState.update { it.copy(hooks = result.data) }
            }
        }
    }

    fun loadCurator() {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getCurator() } }
            if (result is NetworkResult.Success) {
                _uiState.update { it.copy(curator = result.data) }
            }
        }
    }

    fun loadStatus() {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { safeApiCall { ApiClient.hermesApi.getStatus() } }
            if (result is NetworkResult.Success) {
                _uiState.update { it.copy(status = result.data) }
            }
        }
    }

    /** Load optional migration capability state without affecting other System data. */
    fun loadMigrationPlan() {
        viewModelScope.launch {
            val result =
                withContext(migrationDispatcher) {
                    safeApiCall { ApiClient.hermesApi.getGatewayMigrationPlan() }
                }
            _uiState.update {
                it.copy(
                    migrationPlan = (result as? NetworkResult.Success)?.data,
                    migrationSupported = migrationSupport(result),
                )
            }
        }
    }

    /**
     * Start the backend migration only after the Gateway section's confirmation.
     * The POST starts an asynchronous `gateway-migrate` action; completion is
     * owned by [migrationProgress], not by the trigger response.
     */
    fun startMigration() {
        val plan = _uiState.value.migrationPlan ?: return
        if (plan.alreadyMultiplexed) {
            _uiState.update { it.copy(toastRes = R.string.system_gateway_multiplexed) }
            return
        }
        if (plan.blockers.isNotEmpty()) {
            _uiState.update { it.copy(toastRes = R.string.system_migration_blocked) }
            return
        }

        migrationProgress.open()
        viewModelScope.launch {
            val result =
                withContext(migrationDispatcher) {
                    safeApiCall { ApiClient.hermesApi.startGatewayMigration() }
                }
            when (result) {
                is NetworkResult.Success -> {
                    val response = result.data
                    val actionName = response.name
                    if (!response.ok) {
                        migrationProgress.fail("Migration was rejected by the backend")
                    } else if (actionName != null) {
                        migrationProgress.markStarted(actionName)
                    } else {
                        migrationProgress.fail(
                            "Migration was accepted but the backend did not report an action name",
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    migrationProgress.fail("Failed to start migration: ${result.error.message}")
                }
            }
        }
    }

    private fun onMigrationFinished(status: ActionStatusResponse?) {
        if (status?.exit_code == 0) {
            loadAll()
        }
    }

    // ── Gateway actions ────────────────────────────────────────────────

    fun startGateway() {
        runGatewayAction(R.string.system_gateway_started, R.string.system_gateway_start_failed) {
            safeApiCall { ApiClient.hermesApi.startGateway() }
        }
    }

    fun stopGateway() {
        runGatewayAction(R.string.system_gateway_stopped, R.string.system_gateway_stop_failed) {
            safeApiCall { ApiClient.hermesApi.stopGateway() }
        }
    }

    fun restartGateway() {
        runGatewayAction(R.string.system_gateway_restarted, R.string.system_gateway_restart_failed) {
            safeApiCall { ApiClient.hermesApi.restartGateway() }
        }
    }

    private fun runGatewayAction(
        successRes: Int,
        failureRes: Int,
        apiCall: suspend () -> NetworkResult<Unit>,
    ) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { apiCall() }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(toastRes = successRes) }
                    loadStatus()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = failureRes,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    // ── Update actions ─────────────────────────────────────────────────

    fun checkForUpdate() = refreshUpdateInfo(force = true, userRequested = true)

    fun setUpdateChannel(channel: String) {
        val normalized = channel.trim().lowercase()
        if (normalized !in ALLOWED_UPDATE_CHANNELS) return
        val current = _uiState.value
        if (current.changingUpdateChannel || current.checkingUpdate) return
        if (current.updateInfo?.channel.equals(normalized, ignoreCase = true)) return
        updateCheckJob?.cancel()
        _uiState.update { it.copy(changingUpdateChannel = true) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.setHermesUpdateChannel(UpdateChannelRequest(normalized)) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            changingUpdateChannel = false,
                            updateInfo = result.data,
                            toastRes = R.string.system_update_channel_set,
                            toastArgs = listOf(normalized),
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            changingUpdateChannel = false,
                            toastRes = R.string.system_update_channel_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    private fun refreshUpdateInfo(
        force: Boolean,
        userRequested: Boolean,
    ) {
        if (!userRequested && updateCheckJob?.isActive == true) return
        updateCheckJob?.cancel()
        _uiState.update { it.copy(checkingUpdate = userRequested) }
        updateCheckJob =
            viewModelScope.launch {
                val result =
                    withContext(ioDispatcher) {
                        safeApiCall { ApiClient.hermesApi.checkHermesUpdate(force) }
                    }
                when (result) {
                    is NetworkResult.Success -> {
                        _uiState.update { it.copy(checkingUpdate = false, updateInfo = result.data) }
                    }

                    is NetworkResult.Failure -> {
                        _uiState.update {
                            it.copy(
                                checkingUpdate = false,
                                updateInfo = null,
                                toastRes =
                                    if (userRequested) {
                                        R.string.system_update_check_failed
                                    } else {
                                        it.toastRes
                                    },
                                toastArgs =
                                    if (userRequested) {
                                        listOf(result.error.message)
                                    } else {
                                        it.toastArgs
                                    },
                                toastMessage = if (userRequested) null else it.toastMessage,
                            )
                        }
                    }
                }
            }
    }

    // ── Curator actions ────────────────────────────────────────────────

    fun toggleCuratorPaused() {
        val currentlyPaused = _uiState.value.curator?.paused ?: return
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.setCuratorPaused(mapOf("paused" to !currentlyPaused)) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            toastRes =
                                if (!currentlyPaused) {
                                    R.string.system_curator_paused
                                } else {
                                    R.string.system_curator_resumed
                                },
                        )
                    }
                    loadCurator()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.system_curator_toggle_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun runCuratorNow() {
        runOperation(
            apiCall = { safeApiCall { ApiClient.hermesApi.runCurator() } },
            labelRes = R.string.system_curator_run,
        )
    }

    // ── Credential pool actions ────────────────────────────────────────

    fun updateCredProvider(v: String) {
        _uiState.update { it.copy(credProvider = v) }
    }

    fun updateCredKey(v: String) {
        _uiState.update { it.copy(credKey = v) }
    }

    fun updateCredLabel(v: String) {
        _uiState.update { it.copy(credLabel = v) }
    }

    fun addCredential() {
        val state = _uiState.value
        if (state.credKey.isBlank()) {
            _uiState.update { it.copy(toastRes = R.string.system_cred_key_required) }
            return
        }
        _uiState.update { it.copy(addingCred = true) }
        viewModelScope.launch {
            val body =
                CredentialPoolAddRequest(
                    provider = state.credProvider,
                    apiKey = state.credKey,
                    label = state.credLabel.ifBlank { null },
                )
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.addCredentialPoolEntry(body) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            addingCred = false,
                            credKey = "",
                            credLabel = "",
                            toastRes = R.string.system_cred_added,
                        )
                    }
                    loadCredentials()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            addingCred = false,
                            toastRes = R.string.system_cred_add_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun removeCredential(
        provider: String,
        index: Int,
    ) {
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.removeCredentialPoolEntry(provider, index) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(toastRes = R.string.system_cred_removed) }
                    loadCredentials()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.system_cred_remove_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    // ── Operation actions ──────────────────────────────────────────────

    fun runDoctor() {
        runOperation(
            apiCall = {
                val doctorResult = safeApiCall(retries = 0) { ApiClient.hermesApi.runDoctor() }
                when (doctorResult) {
                    is NetworkResult.Success -> {
                        val report = doctorResult.data
                        if (report.ok) {
                            NetworkResult.Success(
                                ActionResponse(
                                    ok = true,
                                    name = report.name,
                                    pid = report.pid,
                                ),
                            )
                        } else {
                            NetworkResult.Failure(
                                NetworkError.Unknown(
                                    message = "Doctor reported failure",
                                    cause = IllegalStateException("Doctor reported failure"),
                                ),
                            )
                        }
                    }

                    is NetworkResult.Failure -> {
                        doctorResult
                    }
                }
            },
            labelRes = R.string.system_op_doctor,
        )
    }

    fun runSecurityAudit() {
        runOperation(
            apiCall = { safeApiCall { ApiClient.hermesApi.runSecurityAudit() } },
            labelRes = R.string.system_security_audit,
        )
    }

    fun runPromptSize() {
        runOperation(
            apiCall = { safeApiCall { ApiClient.hermesApi.runPromptSize() } },
            labelRes = R.string.system_prompt_size_check,
        )
    }

    fun runDump() {
        runOperation(
            apiCall = { safeApiCall { ApiClient.hermesApi.runDump() } },
            labelRes = R.string.system_dump,
        )
    }

    fun runConfigMigrate() {
        runOperation(
            apiCall = { safeApiCall { ApiClient.hermesApi.runConfigMigrate() } },
            labelRes = R.string.system_config_migrate,
        )
    }

    fun runUpdateSkills() {
        runOperation(
            apiCall = { safeApiCall { ApiClient.hermesApi.updateSkillsFromHub() } },
            labelRes = R.string.system_skills_update,
        )
    }

    // ── Backup actions ─────────────────────────────────────────────────

    fun triggerBackup() {
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall {
                        ApiClient.hermesApi.triggerBackup(BackupTriggerRequest())
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.system_backup_triggered,
                            backupArchive = result.data.archive,
                        )
                    }
                    loadAll()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.system_backup_trigger_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    /**
     * Download the triggered backup archive. The backup action is ASYNC — the
     * trigger returns the path instantly, but the zip (can be hundreds of MB)
     * takes a while to write. The backend 404s ("Backup not found") until the
     * file exists, so a 404 is retried with a delay instead of failing the tap.
     * The @Streaming body is handed to [onBody] — the screen streams it to
     * Downloads via MediaImageStore (never buffered in memory).
     */
    fun downloadBackup(onBody: (body: okhttp3.ResponseBody, fileName: String) -> Unit) {
        val archive =
            _uiState.value.backupArchive ?: run {
                _uiState.update { it.copy(toastRes = R.string.system_backup_none_available) }
                return
            }
        // Single-flight: a second tap while a retry loop is running must not
        // spawn a parallel loop (logcat showed interleaved duplicate requests).
        downloadJob?.cancel()
        downloadJob =
            viewModelScope.launch {
                _uiState.update { it.copy(isDownloading = true) }
                try {
                    var attempt = 0
                    while (attempt < MAX_DOWNLOAD_ATTEMPTS) {
                        val result =
                            withContext(ioDispatcher) {
                                safeApiCall { ApiClient.hermesApi.downloadBackup(archive) }
                            }
                        when (result) {
                            is NetworkResult.Success -> {
                                // @Streaming body — hand it off as-is; the screen
                                // streams it to Downloads (never bytes() — OOM).
                                onBody(result.data, archive.substringAfterLast('/'))
                                return@launch
                            }

                            is NetworkResult.Failure -> {
                                val code = (result.error as? NetworkError.Http)?.code
                                if (code == 404) {
                                    // Live countdown so the wait is visible —
                                    // 328MB backups took ~60s in testing.
                                    val elapsed = attempt * DOWNLOAD_RETRY_DELAY_MS / 1000
                                    _uiState.update {
                                        it.copy(
                                            toastRes = R.string.system_backup_waiting,
                                            toastArgs = listOf(elapsed),
                                        )
                                    }
                                    attempt++
                                    delay(DOWNLOAD_RETRY_DELAY_MS)
                                } else {
                                    _uiState.update {
                                        it.copy(
                                            toastRes = R.string.system_backup_download_failed,
                                            toastArgs = listOf(result.error.message),
                                        )
                                    }
                                    return@launch
                                }
                            }
                        }
                    }
                    _uiState.update { it.copy(toastRes = R.string.system_backup_still_creating) }
                } finally {
                    _uiState.update { it.copy(isDownloading = false) }
                }
            }
    }

    fun setImportFile(name: String) {
        _uiState.update { it.copy(importFileName = name) }
    }

    fun clearImportFile() {
        importJob?.cancel()
        importJob = null
        importGeneration++
        _uiState.update {
            it.copy(
                importFileName = null,
                isImporting = false,
                importProgress = null,
            )
        }
    }

    fun clearScopeOwnedState() {
        importJob?.cancel()
        importJob = null
        importGeneration++
        _uiState.update {
            it.copy(
                importFileName = null,
                isImporting = false,
                importProgress = null,
            )
        }
    }

    fun importArchive(
        uri: Uri,
        contentResolver: ContentResolver,
    ) {
        if (_uiState.value.isImporting) return
        val expectedScope = getCurrentScope()
        val capturedProfile =
            expectedScope?.activeProfileId
                ?: AuthManager.activeProfileId.value
                ?: AuthManager.DEFAULT_PROFILE_ID
        val service = getApiService()
        val gen = ++importGeneration

        _uiState.update {
            it.copy(
                isImporting = true,
                importProgress = null,
            )
        }

        importJob?.cancel()
        importJob =
            viewModelScope.launch {
                try {
                    val metadata =
                        withContext(ioDispatcher) {
                            contentResolver.uploadMetadata(uri, fallbackName = "backup.zip", dispatcher = ioDispatcher)
                        }

                    if (metadata.size > StreamingUriRequestBody.MAX_UPLOAD_BYTES) {
                        throw IOException("Selected file exceeds the upload size limit")
                    }

                    val forceBody = "false".toRequestBody("text/plain".toMediaTypeOrNull())
                    val requestBody =
                        StreamingUriRequestBody(
                            contentResolver = contentResolver,
                            uri = uri,
                            contentType = metadata.mimeType.toMediaTypeOrNull(),
                            contentLength = metadata.size,
                            maxBytes = StreamingUriRequestBody.MAX_UPLOAD_BYTES,
                            onProgress = { bytesWritten, totalBytes ->
                                if (gen == importGeneration && getCurrentScope() == expectedScope) {
                                    val progressFraction =
                                        if (totalBytes > 0L) {
                                            (bytesWritten.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                        } else {
                                            null
                                        }
                                    _uiState.update {
                                        if (gen == importGeneration && getCurrentScope() == expectedScope) {
                                            it.copy(importProgress = progressFraction)
                                        } else {
                                            it
                                        }
                                    }
                                }
                            },
                            isCancelled = { !coroutineContext[Job]!!.isActive || gen != importGeneration },
                        )
                    val part =
                        MultipartBody.Part.createFormData(
                            name = "file",
                            filename = metadata.name,
                            body = requestBody,
                        )

                    val result =
                        withContext(ioDispatcher) {
                            safeApiCall(retries = 0) {
                                service.importUpload(forceBody, part, profile = capturedProfile)
                            }
                        }

                    if (gen != importGeneration || getCurrentScope() != expectedScope) {
                        return@launch
                    }

                    when (result) {
                        is NetworkResult.Success -> {
                            if (result.data.ok == true) {
                                result.data.name?.let { pollActionStatus(it) }
                                _uiState.update {
                                    it.copy(
                                        importFileName = null,
                                        toastRes = R.string.system_import_started,
                                    )
                                }
                            } else {
                                _uiState.update {
                                    it.copy(
                                        toastRes = R.string.system_import_failed,
                                    )
                                }
                            }
                        }

                        is NetworkResult.Failure -> {
                            _uiState.update {
                                it.copy(
                                    toastRes = R.string.system_import_error,
                                    toastArgs = listOf(result.error.message),
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (gen == importGeneration && getCurrentScope() == expectedScope) {
                        _uiState.update {
                            it.copy(
                                toastRes = R.string.system_import_error,
                                toastArgs = listOf(e.message.orEmpty()),
                            )
                        }
                    }
                } finally {
                    if (gen == importGeneration) {
                        importJob = null
                        _uiState.update {
                            it.copy(
                                isImporting = false,
                                importProgress = null,
                            )
                        }
                    }
                }
            }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message, toastRes = 0, toastArgs = emptyList()) }
    }

    // ── Debug share actions ────────────────────────────────────────────

    fun toggleShareRedact() {
        _uiState.update { it.copy(shareRedact = !it.shareRedact) }
    }

    fun runDebugShare() {
        val shareRedact = _uiState.value.shareRedact
        _uiState.update { it.copy(sharing = true) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.runDebugShare(DebugShareRequest(redact = shareRedact)) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            sharing = false,
                            debugShare = result.data,
                            toastRes = R.string.system_debug_share_created,
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            sharing = false,
                            toastRes = R.string.system_debug_share_error,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    // ── Checkpoints actions ────────────────────────────────────────────

    fun pruneCheckpoints() {
        runOperation(
            apiCall = { safeApiCall { ApiClient.hermesApi.pruneCheckpoints() } },
            labelRes = R.string.system_checkpoint_prune,
        )
    }

    // ── Hook actions ───────────────────────────────────────────────────

    fun toggleHookModal() {
        _uiState.update { it.copy(hookModalOpen = !it.hookModalOpen) }
    }

    fun updateHookEvent(v: String) {
        _uiState.update { it.copy(hookEvent = v) }
    }

    fun updateHookCommand(v: String) {
        _uiState.update { it.copy(hookCommand = v) }
    }

    fun updateHookMatcher(v: String) {
        _uiState.update { it.copy(hookMatcher = v) }
    }

    fun updateHookTimeout(v: String) {
        _uiState.update { it.copy(hookTimeout = v) }
    }

    fun updateHookApprove(v: Boolean) {
        _uiState.update { it.copy(hookApprove = v) }
    }

    fun createHook() {
        val state = _uiState.value
        if (state.hookCommand.isBlank()) {
            _uiState.update { it.copy(toastRes = R.string.system_hook_command_required) }
            return
        }
        _uiState.update { it.copy(creatingHook = true) }
        viewModelScope.launch {
            val body =
                HookCreateRequest(
                    event = state.hookEvent,
                    command = state.hookCommand,
                    matcher = state.hookMatcher.ifBlank { null },
                    timeout = if (state.hookTimeout.isBlank()) null else state.hookTimeout.toIntOrNull() ?: 30,
                    approve = state.hookApprove,
                )
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.createHook(body) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            creatingHook = false,
                            hookModalOpen = false,
                            hookCommand = "",
                            hookMatcher = "",
                            hookTimeout = "",
                            toastRes = R.string.system_hook_created,
                        )
                    }
                    loadHooks()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            creatingHook = false,
                            toastRes = R.string.system_hook_create_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    fun deleteHook(
        event: String,
        command: String,
    ) {
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.deleteHook(HookDeleteRequest(event, command)) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(toastRes = R.string.system_hook_deleted) }
                    loadHooks()
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = R.string.system_hook_delete_failed,
                            toastArgs = listOf(result.error.message),
                        )
                    }
                }
            }
        }
    }

    // ── Action log polling ─────────────────────────────────────────────

    private fun pollActionStatus(name: String) {
        actionPollingJob?.cancel()
        _uiState.update { it.copy(activeAction = name, actionLog = null) }
        actionPollingJob =
            viewModelScope.launch {
                while (isActive) {
                    delay(1200)
                    val result =
                        withContext(ioDispatcher) {
                            safeApiCall { ApiClient.hermesApi.getActionStatus(name) }
                        }
                    if (result is NetworkResult.Success) {
                        _uiState.update { it.copy(actionLog = result.data) }
                        if (result.data.running != true) {
                            loadAll()
                            break
                        }
                    }
                }
            }
    }

    fun closeActionLog() {
        actionPollingJob?.cancel()
        _uiState.update { it.copy(activeAction = null, actionLog = null) }
    }

    // ── Helpers ────────────────────────────────────────────────────────

    private fun runOperation(
        apiCall: suspend () -> NetworkResult<ActionResponse>,
        @StringRes labelRes: Int,
    ) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { apiCall() }
            when (result) {
                is NetworkResult.Success -> {
                    result.data.name?.let { pollActionStatus(it) }
                    _uiState.update {
                        it.copy(
                            toastRes = 0,
                            toastArgs = emptyList(),
                            toastMessage =
                                getApplication<Application>().getString(
                                    R.string.system_action_started,
                                    getApplication<Application>().getString(labelRes),
                                ),
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            toastRes = 0,
                            toastArgs = emptyList(),
                            toastMessage =
                                getApplication<Application>().getString(
                                    R.string.system_action_failed,
                                    getApplication<Application>().getString(labelRes),
                                    result.error.message,
                                ),
                        )
                    }
                }
            }
        }
    }

    // ── Transient state ────────────────────────────────────────────────

    override fun onCleared() {
        super.onCleared()
        actionPollingJob?.cancel()
        downloadJob?.cancel()
        importJob?.cancel()
        importJob = null
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }
}

private fun migrationSupport(result: NetworkResult<GatewayMigrationPlan>): Boolean? =
    when (result) {
        is NetworkResult.Success -> {
            true
        }

        is NetworkResult.Failure -> {
            val code = (result.error as? NetworkError.Http)?.code
            if (code == 404 || code == 405) false else null
        }
    }
