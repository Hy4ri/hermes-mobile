package com.m57.hermescontrol.ui.cron

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.SwrCache
import com.m57.hermescontrol.data.model.CreateCronJobRequest
import com.m57.hermescontrol.data.model.CronBlueprint
import com.m57.hermescontrol.data.model.CronJob
import com.m57.hermescontrol.data.model.DeliveryTarget
import com.m57.hermescontrol.data.model.InstantiateBlueprintRequest
import com.m57.hermescontrol.data.model.UpdateCronJobRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.CronInboxBadgeStore
import com.m57.hermescontrol.data.ws.CronInboxSource
import com.m57.hermescontrol.data.ws.WsCronInboxSource
import com.m57.hermescontrol.data.ws.contract.InboxItem
import com.m57.hermescontrol.data.ws.isInboxMethodUnsupported
import com.m57.hermescontrol.data.ws.toJsonElement
import com.m57.hermescontrol.ui.common.ToastHost
import com.m57.hermescontrol.ui.common.refreshOnChange
import com.m57.hermescontrol.ui.common.safeLaunchLoad
import com.m57.hermescontrol.ui.common.safeLaunchSwrLoad
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class CronSection {
    JOBS,
    INBOX,
}

data class CronJobsUiState(
    val isLoading: Boolean = false,
    val jobs: List<CronJob> = emptyList(),
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val stoppingJobIds: Set<String> = emptySet(),
    // Delete-confirm state (non-null while the confirm dialog is up)
    val deleteTarget: CronJob? = null,
    // Editor state
    val editorState: CronJobEditorState = CronJobEditorState(),
    // Profile-scoped Cron Inbox state (board #1145)
    val activeSection: CronSection = CronSection.JOBS,
    val inboxSupported: Boolean = false,
    val inboxLoading: Boolean = false,
    val inboxItems: List<InboxItem> = emptyList(),
    val inboxUnreadCount: Int = 0,
    val inboxErrorMessage: String? = null,
    val pendingInboxReadIds: Set<String> = emptySet(),
)

data class CronJobEditorState(
    val isOpen: Boolean = false,
    val isNew: Boolean = false,
    val jobId: String? = null,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val toastMessage: String? = null,
    // Inline field errors. scheduleError: null = none, blank = required, else server line.
    val promptError: Boolean = false,
    val scheduleError: String? = null,
    // Form fields
    val name: String = "",
    val schedule: String = "",
    val prompt: String = "",
    val deliver: String = "local",
    val skills: String = "",
    val model: String = "",
    val provider: String = "",
    val base_url: String = "",
    val script: String = "",
    val workdir: String = "",
    val timezone: String = "",
    val grace_minutes: String = "",
    val catch_up: String = "default", // "default" | "run" | "skip"
    val enabled: Boolean = true,
    val no_agent: Boolean = false,
    // Run continuity: when true, the job's own previous output is injected
    // into each subsequent run via context_from=["self"] (backend cron
    // self-continuity). Only meaningful for recurring jobs.
    val runContinuity: Boolean = false,
    // Monitor mode: one of monitor_script / monitor_url set at a time
    // (mutually exclusive on the backend; incompatible with no_agent).
    val monitorMode: String = "off", // "off" | "script" | "url"
    val monitor_script: String = "",
    val monitor_url: String = "",
    // Blueprint start-from state (new jobs only)
    val blueprints: List<CronBlueprint> = emptyList(),
    val deliveryTargets: List<DeliveryTarget> = emptyList(),
    val selectedBlueprintKey: String? = null,
    val blueprintValues: Map<String, String> = emptyMap(),
    val inboxSupported: Boolean = false,
) {
    val selectedBlueprint: CronBlueprint?
        get() = blueprints.firstOrNull { it.key == selectedBlueprintKey }

    /** Delivery ids offered by the picker: origin, inbox (when supported & agent job), then local + connected platforms. */
    val deliveryOptions: List<String>
        get() =
            buildList {
                add("origin")
                if (inboxSupported && !no_agent && deliveryTargets.none { it.id == "inbox" }) {
                    add("inbox")
                }
                addAll(deliveryTargets.map { it.id }.filter { !no_agent || it != "inbox" })
                if (deliveryTargets.none { it.id == "local" }) {
                    add("local")
                }
            }
}

class CronJobsViewModel(
    application: Application,
) : AndroidViewModel(application),
    ToastHost {
    private val _uiState = MutableStateFlow(CronJobsUiState())
    val uiState: StateFlow<CronJobsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var inboxLoadJob: Job? = null
    private var inboxGeneration: Long = 0L
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    internal var inboxSource: CronInboxSource = WsCronInboxSource
    internal var scopeProvider: () -> DataScope? = { runCatching { AuthManager.currentDataScope() }.getOrNull() }
    private val jobsCache = SwrCache<String, List<CronJob>>()

    fun clearScopeOwnedState() {
        inboxLoadJob?.cancel()
        inboxLoadJob = null
        inboxGeneration += 1
        _uiState.update {
            it.copy(
                isLoading = false,
                jobs = emptyList(),
                errorMessage = null,
                stoppingJobIds = emptySet(),
                deleteTarget = null,
                editorState = CronJobEditorState(),
                activeSection = CronSection.JOBS,
                inboxSupported = false,
                inboxLoading = false,
                inboxItems = emptyList(),
                inboxUnreadCount = 0,
                inboxErrorMessage = null,
                pendingInboxReadIds = emptySet(),
            )
        }
    }

    init {
        // Issue #784: gateway broadcasts cron.changed — refresh the list
        // silently on change instead of waiting for a manual pull.
        refreshOnChange(
            eventType = ChangeEvents.CRON,
            apiCall = { safeApiRead { ApiClient.hermesApi.getCronJobs() } },
            onSuccess = { data ->
                val jobs = data.orEmpty()
                val requestScope = scopeProvider()
                if (requestScope != null) jobsCache.put(requestScope.inMemoryKey("default"), jobs)
                _uiState.update { it.copy(jobs = jobs) }
            },
        )
        viewModelScope.launch {
            ChangeEventHub.events
                .filter { it.type == ChangeEvents.CRON || it.type == ChangeEvents.SESSIONS }
                .collect {
                    if (_uiState.value.inboxSupported) {
                        loadInbox(silent = true)
                    }
                }
        }
    }

    fun selectSection(section: CronSection) {
        if (section == CronSection.INBOX && !_uiState.value.inboxSupported) return
        _uiState.update { it.copy(activeSection = section) }
        if (section == CronSection.INBOX) {
            loadInbox(silent = _uiState.value.inboxItems.isNotEmpty())
        }
    }

    fun loadInbox(silent: Boolean = false) {
        val requestScope = scopeProvider()
        if (requestScope == null) {
            _uiState.update {
                it.copy(
                    inboxLoading = false,
                    inboxItems = emptyList(),
                    inboxUnreadCount = 0,
                    inboxErrorMessage = null,
                    inboxSupported = false,
                    activeSection = CronSection.JOBS,
                )
            }
            return
        }
        val generation = ++inboxGeneration
        inboxLoadJob?.cancel()
        if (!silent) {
            _uiState.update { it.copy(inboxLoading = true, inboxErrorMessage = null) }
        }
        val profile = requestScope.activeProfileId.takeIf { it.isNotBlank() }
        inboxLoadJob =
            viewModelScope.launch {
                try {
                    val result = withContext(ioDispatcher) { inboxSource.list(profile = profile) }
                    if (generation != inboxGeneration || scopeProvider() != requestScope) return@launch
                    val unreadCount = result.unreadCount.coerceAtLeast(0)
                    _uiState.update {
                        it.copy(
                            inboxSupported = true,
                            inboxLoading = false,
                            inboxItems = result.items,
                            inboxUnreadCount = unreadCount,
                            inboxErrorMessage = null,
                            editorState = it.editorState.copy(inboxSupported = true),
                        )
                    }
                    CronInboxBadgeStore.publish(requestScope, supported = true, unreadCount = unreadCount)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (generation != inboxGeneration || scopeProvider() != requestScope) return@launch
                    if (isInboxMethodUnsupported(e)) {
                        _uiState.update {
                            it.copy(
                                inboxSupported = false,
                                inboxLoading = false,
                                inboxItems = emptyList(),
                                inboxUnreadCount = 0,
                                inboxErrorMessage = null,
                                activeSection = CronSection.JOBS,
                                editorState = it.editorState.copy(inboxSupported = false),
                            )
                        }
                        CronInboxBadgeStore.publish(requestScope, supported = false, unreadCount = 0)
                    } else {
                        _uiState.update { state ->
                            state.copy(
                                inboxLoading = false,
                                inboxErrorMessage =
                                    if (!silent || state.inboxSupported) {
                                        e.message ?: "Failed to load inbox"
                                    } else {
                                        state.inboxErrorMessage
                                    },
                            )
                        }
                    }
                }
            }
    }

    fun markInboxItemRead(
        sessionId: String,
        read: Boolean,
    ) {
        val requestScope = scopeProvider() ?: return
        val previousItems = _uiState.value.inboxItems
        val target = previousItems.firstOrNull { it.sessionId == sessionId } ?: return
        val nextUnread = !read
        if (target.unread == nextUnread) return
        val previousUnread = _uiState.value.inboxUnreadCount
        val optimisticUnread =
            (previousUnread + if (nextUnread) 1 else -1).coerceAtLeast(0)
        val optimisticItems =
            previousItems.map { item ->
                if (item.sessionId == sessionId) item.copy(unread = nextUnread) else item
            }
        _uiState.update {
            it.copy(
                inboxItems = optimisticItems,
                inboxUnreadCount = optimisticUnread,
                pendingInboxReadIds = it.pendingInboxReadIds + sessionId,
            )
        }
        CronInboxBadgeStore.publish(requestScope, supported = true, unreadCount = optimisticUnread)
        val profile = requestScope.activeProfileId.takeIf { it.isNotBlank() }
        viewModelScope.launch {
            try {
                val receipt =
                    withContext(ioDispatcher) {
                        inboxSource.markRead(profile = profile, sessionId = sessionId, read = read)
                    }
                if (scopeProvider() != requestScope) return@launch
                _uiState.update { state ->
                    val reconciledItems =
                        state.inboxItems.map { item ->
                            if (item.sessionId == receipt.sessionId) {
                                item.copy(unread = receipt.unread)
                            } else {
                                item
                            }
                        }
                    val currentItemUnread =
                        state.inboxItems.firstOrNull { it.sessionId == receipt.sessionId }?.unread
                    val adjustedCount =
                        when {
                            currentItemUnread == null -> state.inboxUnreadCount
                            currentItemUnread == receipt.unread -> state.inboxUnreadCount
                            receipt.unread -> state.inboxUnreadCount + 1
                            else -> (state.inboxUnreadCount - 1).coerceAtLeast(0)
                        }
                    CronInboxBadgeStore.publish(requestScope, supported = true, unreadCount = adjustedCount)
                    state.copy(
                        inboxItems = reconciledItems,
                        inboxUnreadCount = adjustedCount,
                        pendingInboxReadIds = state.pendingInboxReadIds - sessionId,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (scopeProvider() != requestScope) return@launch
                _uiState.update { state ->
                    state.copy(
                        inboxItems = previousItems,
                        inboxUnreadCount = previousUnread,
                        pendingInboxReadIds = state.pendingInboxReadIds - sessionId,
                        toastMessage = "Failed to update read state: ${e.message ?: "Unknown error"}",
                    )
                }
                CronInboxBadgeStore.publish(requestScope, supported = true, unreadCount = previousUnread)
            }
        }
    }

    fun openInboxItem(
        item: InboxItem,
        onOpenChat: (sessionId: String, readOnly: Boolean) -> Unit,
    ) {
        if (item.unread) {
            markInboxItemRead(item.sessionId, read = true)
        }
        onOpenChat(item.sessionId, item.running)
    }

    fun loadCronJobs(forceRefresh: Boolean = false) {
        loadJob =
            safeLaunchSwrLoad(
                cache = jobsCache,
                forceRefresh = forceRefresh,
                currentJob = loadJob,
                onCacheHit = { cached ->
                    _uiState.update { it.copy(isLoading = false, jobs = cached, errorMessage = null) }
                },
                apiCall = { safeApiRead { ApiClient.hermesApi.getCronJobs() } },
                onStart = { _uiState.update { it.copy(isLoading = true, errorMessage = null) } },
                onSuccess = { data ->
                    _uiState.update { it.copy(isLoading = false, jobs = data.orEmpty()) }
                },
                onError = { errorMsg ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Failed to load cron jobs: $errorMsg",
                        )
                    }
                },
            )
    }

    fun pauseCronJob(id: String) {
        val originalJobs = _uiState.value.jobs
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        _uiState.update { state ->
            state.copy(
                jobs =
                    state.jobs.map {
                        if (it.id == id) it.copy(state = "paused") else it
                    },
            )
        }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.pauseCronJob(id) }
                }
            val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
            if (requestScope != null && currentScope != requestScope) return@launch
            if (result is NetworkResult.Success) {
                if (requestScope != null) {
                    jobsCache.put(requestScope.scopedKey("default"), _uiState.value.jobs)
                }
            } else if (result is NetworkResult.Failure) {
                revertJobs(originalJobs, "Failed to pause cron job: ${result.error.message}")
                if (requestScope != null) {
                    jobsCache.put(requestScope.scopedKey("default"), _uiState.value.jobs)
                }
            }
        }
    }

    fun resumeCronJob(id: String) {
        val originalJobs = _uiState.value.jobs
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        _uiState.update { state ->
            state.copy(
                jobs =
                    state.jobs.map {
                        if (it.id == id) it.copy(state = "scheduled") else it
                    },
            )
        }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.resumeCronJob(id) }
                }
            val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
            if (requestScope != null && currentScope != requestScope) return@launch
            if (result is NetworkResult.Success) {
                if (requestScope != null) {
                    jobsCache.put(requestScope.scopedKey("default"), _uiState.value.jobs)
                }
            } else if (result is NetworkResult.Failure) {
                revertJobs(originalJobs, "Failed to resume cron job: ${result.error.message}")
                if (requestScope != null) {
                    jobsCache.put(requestScope.scopedKey("default"), _uiState.value.jobs)
                }
            }
        }
    }

    fun triggerCronJob(id: String) {
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.triggerCronJob(id) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(toastMessage = "Job triggered successfully") }
                }

                is NetworkResult.Failure -> {
                    _uiState.update { it.copy(toastMessage = "Failed to trigger cron job: ${result.error.message}") }
                }
            }
        }
    }

    fun stopCronJob(id: String) {
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        if (_uiState.value.stoppingJobIds.contains(id)) return
        _uiState.update { it.copy(stoppingJobIds = it.stoppingJobIds + id) }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.cancelCronJob(id) }
                }
            val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
            if (requestScope != null && currentScope != requestScope) {
                // Request finished after scope switched; do not clear newer scope's state
                return@launch
            }
            when (result) {
                is NetworkResult.Success -> {
                    val cancelRes = result.data
                    val message =
                        if (cancelRes.cancelled) {
                            getApplication<Application>().getString(com.m57.hermescontrol.R.string.cron_stop_requested)
                        } else {
                            cancelRes.detail
                                ?: getApplication<Application>().getString(
                                    com.m57.hermescontrol.R.string.cron_stop_nothing_to_stop,
                                )
                        }
                    _uiState.update {
                        it.copy(
                            stoppingJobIds = it.stoppingJobIds - id,
                            toastMessage = message,
                        )
                    }
                    loadCronJobs(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            stoppingJobIds = it.stoppingJobIds - id,
                            toastMessage =
                                getApplication<Application>().getString(
                                    com.m57.hermescontrol.R.string.cron_stop_failed,
                                    result.error.message,
                                ),
                        )
                    }
                }
            }
        }
    }

    fun deleteCronJob(id: String) {
        val originalJobs = _uiState.value.jobs
        val requestScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
        _uiState.update { state ->
            state.copy(jobs = state.jobs.filter { it.id != id })
        }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiCall { ApiClient.hermesApi.deleteCronJob(id) }
                }
            val currentScope = runCatching { AuthManager.currentDataScope() }.getOrNull()
            if (requestScope != null && currentScope != requestScope) return@launch
            if (result is NetworkResult.Success) {
                if (requestScope != null) {
                    jobsCache.put(requestScope.scopedKey("default"), _uiState.value.jobs)
                }
            } else if (result is NetworkResult.Failure) {
                revertJobs(originalJobs, "Failed to delete cron job: ${result.error.message}")
                if (requestScope != null) {
                    jobsCache.put(requestScope.scopedKey("default"), _uiState.value.jobs)
                }
            }
        }
    }

    fun requestDeleteJob(job: CronJob) {
        _uiState.update { it.copy(deleteTarget = job) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(deleteTarget = null) }
    }

    fun confirmDeleteJob() {
        val target = _uiState.value.deleteTarget ?: return
        _uiState.update { it.copy(deleteTarget = null) }
        deleteCronJob(target.id)
    }

    // ── Editor ──

    fun openNewJobDialog() {
        _uiState.update {
            it.copy(
                editorState =
                    CronJobEditorState(
                        isOpen = true,
                        isNew = true,
                        inboxSupported = it.inboxSupported,
                    ),
            )
        }
        loadEditorBlueprints()
        loadDeliveryTargets()
    }

    fun loadEditorBlueprints() {
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getCronBlueprints() }
                }
            when (result) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(editorState = it.editorState.copy(blueprints = result.data.blueprints))
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            editorState =
                                it.editorState.copy(
                                    toastMessage = "Failed to load blueprints: ${result.error.message}",
                                ),
                        )
                    }
                }
            }
        }
    }

    fun loadDeliveryTargets() {
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getCronDeliveryTargets() }
                }
            if (result is NetworkResult.Success) {
                _uiState.update {
                    it.copy(editorState = it.editorState.copy(deliveryTargets = result.data.targets))
                }
            }
            // Failure: editor keeps working; the deliver picker falls back to origin/local.
        }
    }

    fun openEditJobDialog(id: String) {
        _uiState.update {
            it.copy(
                editorState =
                    CronJobEditorState(
                        isOpen = true,
                        isNew = false,
                        jobId = id,
                        isLoading = true,
                        inboxSupported = it.inboxSupported,
                    ),
            )
        }
        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    safeApiRead { ApiClient.hermesApi.getCronJob(id) }
                }
            when (result) {
                is NetworkResult.Success -> {
                    val job = result.data
                    _uiState.update {
                        it.copy(
                            editorState =
                                CronJobEditorState(
                                    isOpen = true,
                                    isNew = false,
                                    jobId = id,
                                    name = job.name,
                                    schedule = extractScheduleString(job),
                                    prompt = job.prompt.orEmpty(),
                                    deliver = job.deliver ?: "local",
                                    skills = (job.skills ?: emptyList()).joinToString("\n"),
                                    model = job.model.orEmpty(),
                                    provider = job.provider.orEmpty(),
                                    base_url = job.base_url.orEmpty(),
                                    script = job.script.orEmpty(),
                                    workdir = job.workdir.orEmpty(),
                                    timezone = job.timezone.orEmpty(),
                                    grace_minutes = job.grace_minutes?.toString().orEmpty(),
                                    catch_up =
                                        when (job.catch_up) {
                                            true -> "run"
                                            false -> "skip"
                                            null -> "default"
                                        },
                                    enabled = job.enabled ?: true,
                                    no_agent = job.no_agent ?: false,
                                    runContinuity = job.context_from?.contains("self") ?: false,
                                    monitorMode =
                                        when {
                                            !job.monitor_script.isNullOrBlank() -> "script"
                                            !job.monitor_url.isNullOrBlank() -> "url"
                                            else -> "off"
                                        },
                                    monitor_script = job.monitor_script.orEmpty(),
                                    monitor_url = job.monitor_url.orEmpty(),
                                    inboxSupported = it.inboxSupported,
                                ),
                        )
                    }
                }

                is NetworkResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            editorState =
                                CronJobEditorState(
                                    isOpen = true,
                                    isNew = false,
                                    jobId = id,
                                    toastMessage = "Failed to load job: ${result.error.message}",
                                ),
                        )
                    }
                }
            }
        }
        loadDeliveryTargets()
    }

    fun closeEditor() {
        _uiState.update { it.copy(editorState = CronJobEditorState()) }
    }

    /** Pick a start-from blueprint (null = blank job); seeds its slot defaults. */
    fun selectBlueprint(key: String?) {
        _uiState.update { state ->
            val editor = state.editorState
            val blueprint = key?.let { k -> editor.blueprints.firstOrNull { it.key == k } }
            val values = blueprint?.fields?.associate { it.name to it.defaultText }.orEmpty()
            state.copy(
                editorState =
                    editor.copy(
                        selectedBlueprintKey = key,
                        blueprintValues = values,
                        toastMessage = null,
                    ),
            )
        }
    }

    fun updateBlueprintValue(
        name: String,
        value: String,
    ) {
        _uiState.update { state ->
            state.copy(
                editorState =
                    state.editorState.copy(
                        blueprintValues = state.editorState.blueprintValues + (name to value),
                        toastMessage = null,
                    ),
            )
        }
    }

    fun updateEditorField(
        name: String,
        value: String,
    ) {
        _uiState.update { state ->
            state.copy(
                editorState =
                    state.editorState.applyFieldChange(name, value).copy(
                        toastMessage = null,
                        promptError =
                            state.editorState.promptError && name != "prompt" && name != "script" && name != "skills",
                        scheduleError = state.editorState.scheduleError.takeIf { name != "schedule" },
                    ),
            )
        }
    }

    fun saveEditor() {
        val editor = _uiState.value.editorState
        if (editor.selectedBlueprintKey == null && editor.schedule.isBlank()) {
            _uiState.update { it.copy(editorState = editor.copy(scheduleError = "")) }
            return
        }
        if (editor.isNew && editor.selectedBlueprintKey == null && isCronWorkMissing(editor)) {
            _uiState.update { it.copy(editorState = editor.copy(promptError = true)) }
            return
        }
        val validatedGrace =
            if (editor.grace_minutes.isNotBlank()) {
                val parsed = editor.grace_minutes.trim().toIntOrNull()
                if (parsed == null || parsed !in 0..1440) {
                    _uiState.update {
                        it.copy(
                            editorState =
                                editor.copy(
                                    toastMessage =
                                        getApplication<Application>().getString(
                                            com.m57.hermescontrol.R.string.cron_edit_error_grace_minutes,
                                        ),
                                ),
                        )
                    }
                    return
                }
                parsed
            } else {
                null
            }
        _uiState.update { it.copy(editorState = editor.copy(isSaving = true)) }

        viewModelScope.launch {
            val result =
                withContext(ioDispatcher) {
                    if (editor.isNew && editor.selectedBlueprintKey != null) {
                        safeApiCall {
                            ApiClient.hermesApi.instantiateBlueprint(
                                InstantiateBlueprintRequest(
                                    blueprint = editor.selectedBlueprintKey,
                                    values = editor.blueprintValues,
                                ),
                            )
                        }
                    } else if (editor.isNew) {
                        createNewJobWithMonitor(editor, validatedGrace)
                    } else {
                        val updates = mutableMapOf<String, Any?>()
                        if (editor.name.isNotEmpty()) updates["name"] = editor.name
                        updates["schedule"] = editor.schedule
                        updates["prompt"] = editor.prompt
                        updates["deliver"] = editor.deliver
                        updates["skills"] = parseLines(editor.skills)
                        updates["model"] = editor.model.ifBlank { null }
                        updates["provider"] = editor.provider.ifBlank { null }
                        updates["base_url"] = editor.base_url.ifBlank { null }
                        updates["script"] = editor.script.ifBlank { null }
                        updates["workdir"] = editor.workdir.ifBlank { null }
                        updates["timezone"] = editor.timezone.ifBlank { null }
                        updates["grace_minutes"] = validatedGrace
                        updates["catch_up"] =
                            when (editor.catch_up) {
                                "run" -> true
                                "skip" -> false
                                else -> null
                            }
                        updates["no_agent"] = editor.no_agent
                        // Run continuity: send ["self"] when on, null (clears) when off.
                        updates["context_from"] = if (editor.runContinuity) listOf("self") else null
                        // Blank clears the monitor source on the backend (empty
                        // string or null both mean "clear the field").
                        updates["monitor_script"] = editor.monitor_script.ifBlank { null }
                        updates["monitor_url"] = editor.monitor_url.ifBlank { null }
                        safeApiCall {
                            ApiClient.hermesApi.updateCronJob(
                                editor.jobId ?: "",
                                UpdateCronJobRequest(updates = updates.mapValues { it.value.toJsonElement() }),
                            )
                        }
                    }
                }
            when (result) {
                is NetworkResult.Success -> {
                    closeEditor()
                    loadCronJobs(forceRefresh = true)
                }

                is NetworkResult.Failure -> {
                    val mapped = mapCronSaveError(result.error.message)
                    _uiState.update {
                        it.copy(
                            editorState =
                                it.editorState.copy(
                                    isSaving = false,
                                    promptError = mapped is CronSaveError.Prompt,
                                    scheduleError = (mapped as? CronSaveError.Schedule)?.line,
                                    toastMessage =
                                        if (mapped == null) "Failed to save: ${result.error.message}" else null,
                                ),
                        )
                    }
                }
            }
        }
    }

    fun clearEditorToast() {
        _uiState.update { it.copy(editorState = it.editorState.copy(toastMessage = null)) }
    }

    /**
     * Create a blank job, then apply monitor mode via a follow-up PUT.
     *
     * The backend REST create model (CronJobCreate) does not carry
     * monitor_script/monitor_url yet — a POST alone would silently drop them.
     * The PUT updates path accepts them (verified against web_server.py
     * _update_cron_job_sync / cron.jobs.update_job), so create first, then
     * apply. If the monitor update fails, the just-created job is rolled back
     * (deleted) — a half-configured job is worse than no job.
     */
    private suspend fun createNewJobWithMonitor(
        editor: CronJobEditorState,
        validatedGrace: Int? = null,
    ): NetworkResult<CronJob> {
        val createdResult =
            safeApiCall {
                ApiClient.hermesApi.createCronJob(
                    CreateCronJobRequest(
                        name = editor.name,
                        schedule = editor.schedule,
                        prompt = editor.prompt,
                        deliver = editor.deliver,
                        skills = parseLines(editor.skills),
                        model = editor.model.ifBlank { null },
                        provider = editor.provider.ifBlank { null },
                        base_url = editor.base_url.ifBlank { null },
                        script = editor.script.ifBlank { null },
                        workdir = editor.workdir.ifBlank { null },
                        timezone = editor.timezone.ifBlank { null },
                        grace_minutes = validatedGrace,
                        catch_up =
                            when (editor.catch_up) {
                                "run" -> true
                                "skip" -> false
                                else -> null
                            },
                        no_agent = editor.no_agent,
                        context_from = if (editor.runContinuity) listOf("self") else null,
                        monitor_script = editor.monitor_script.ifBlank { null },
                        monitor_url = editor.monitor_url.ifBlank { null },
                    ),
                )
            }
        val monitorUpdates = editorMonitorUpdates(editor)
        if (createdResult !is NetworkResult.Success || monitorUpdates.isEmpty()) {
            return createdResult
        }
        val applyResult =
            safeApiCall {
                ApiClient.hermesApi.updateCronJob(
                    createdResult.data.id,
                    UpdateCronJobRequest(updates = monitorUpdates.mapValues { it.value.toJsonElement() }),
                )
            }
        if (applyResult is NetworkResult.Success) {
            return createdResult
        }
        // Roll back: the job exists but is missing its monitor source.
        safeApiCall { ApiClient.hermesApi.deleteCronJob(createdResult.data.id) }
        return applyResult
    }

    override fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun revertJobs(
        originalJobs: List<CronJob>,
        errorMsg: String,
    ) {
        _uiState.update { it.copy(jobs = originalJobs, toastMessage = errorMsg) }
    }

    private fun extractScheduleString(job: CronJob): String {
        val s = job.schedule
        return when (s) {
            is JsonPrimitive -> s.content
            is JsonObject -> (s["value"] as? JsonPrimitive)?.content ?: job.scheduleText
            else -> job.scheduleText
        }
    }

    private fun parseLines(skills: String): List<String> =
        skills
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun CronJobEditorState.applyFieldChange(
        name: String,
        value: String,
    ): CronJobEditorState =
        when (name) {
            "name" -> copy(name = value)

            "schedule" -> copy(schedule = value)

            "prompt" -> copy(prompt = value)

            "deliver" -> copy(deliver = value)

            "skills" -> copy(skills = value)

            "model" -> copy(model = value)

            "provider" -> copy(provider = value)

            "base_url" -> copy(base_url = value)

            "script" -> copy(script = value)

            "workdir" -> copy(workdir = value)

            "timezone" -> copy(timezone = value)

            "grace_minutes" -> copy(grace_minutes = value)

            "catch_up" -> copy(catch_up = value)

            "run_continuity" -> copy(runContinuity = value.toBooleanStrictOrNull() ?: false)

            // Monitor fields are mutually exclusive: entering one clears the other.
            "monitor_script" -> copy(monitor_script = value, monitor_url = if (value.isNotBlank()) "" else monitor_url)

            "monitor_url" -> copy(monitor_url = value, monitor_script = if (value.isNotBlank()) "" else monitor_script)

            else -> this
        }

    fun toggleRunContinuity() {
        _uiState.update {
            it.copy(
                editorState =
                    it.editorState.copy(
                        runContinuity = !it.editorState.runContinuity,
                        toastMessage = null,
                    ),
            )
        }
    }

    fun toggleNoAgent() {
        _uiState.update {
            val enablingNoAgent = !it.editorState.no_agent
            it.copy(
                editorState =
                    it.editorState.copy(
                        no_agent = enablingNoAgent,
                        deliver =
                            if (enablingNoAgent && it.editorState.deliver == "inbox") {
                                "local"
                            } else {
                                it.editorState.deliver
                            },
                        // Monitor mode is incompatible with no_agent on the backend
                        // (cron/jobs.py _validate_job_mode_invariants) — clear it so
                        // a stale value can't 400 the save. Clear when turning
                        // no_agent ON (old value false).
                        monitorMode = if (enablingNoAgent) "off" else it.editorState.monitorMode,
                        monitor_script = if (enablingNoAgent) "" else it.editorState.monitor_script,
                        monitor_url = if (enablingNoAgent) "" else it.editorState.monitor_url,
                    ),
            )
        }
    }

    /**
     * Switch the editor's monitor mode. Selecting a different source clears
     * the other one (backend invariant: monitor_script XOR monitor_url);
     * selecting "off" clears both.
     */
    fun setMonitorMode(mode: String) {
        _uiState.update { state ->
            val editor = state.editorState
            state.copy(
                editorState =
                    editor.copy(
                        monitorMode = mode,
                        monitor_script = if (mode != "script") "" else editor.monitor_script,
                        monitor_url = if (mode != "url") "" else editor.monitor_url,
                    ),
            )
        }
    }

    /** Monitor fields configured in the editor (at most one is non-blank). */
    private fun editorMonitorUpdates(editor: CronJobEditorState): Map<String, String> =
        buildMap {
            if (editor.monitor_script.isNotBlank()) {
                put("monitor_script", editor.monitor_script.trim())
            }
            if (editor.monitor_url.isNotBlank()) {
                put("monitor_url", editor.monitor_url.trim())
            }
        }
}

/** A save failure that belongs to one form field instead of a toast. */
sealed interface CronSaveError {
    data object Prompt : CronSaveError

    data class Schedule(
        val line: String,
    ) : CronSaveError
}

internal fun isCronWorkMissing(editor: CronJobEditorState): Boolean =
    editor.prompt.isBlank() && editor.skills.isBlank() && editor.script.isBlank()

/** Maps a backend save error to the field it describes; null means show a toast. */
internal fun mapCronSaveError(message: String?): CronSaveError? {
    val text = message.orEmpty().trim()
    return when {
        text.contains("require a prompt, skill, or script", ignoreCase = true) -> {
            CronSaveError.Prompt
        }

        text.contains("Invalid schedule", ignoreCase = true) -> {
            CronSaveError.Schedule(
                text
                    .lineSequence()
                    .first()
                    .trim()
                    .removeSuffix("Use:")
                    .trim()
                    .trimEnd('.'),
            )
        }

        else -> {
            null
        }
    }
}
