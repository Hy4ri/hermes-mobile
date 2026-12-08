package com.m57.hermescontrol.ui.pet

import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.data.pet.PetThumbCache
import com.m57.hermescontrol.data.ws.contract.HermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.PetGalleryEntry
import com.m57.hermescontrol.data.ws.contract.PetGalleryParams
import com.m57.hermescontrol.data.ws.contract.PetRenameParams
import com.m57.hermescontrol.data.ws.contract.PetSlugParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

enum class PetGalleryFilter {
    ALL,
    INSTALLED,
    CREATED,
}

data class PetGalleryUiState(
    val entries: List<PetGalleryEntry> = emptyList(),
    val filteredEntries: List<PetGalleryEntry> = emptyList(),
    val activeSlug: String = "",
    val enabled: Boolean = false,
    val searchQuery: String = "",
    val filter: PetGalleryFilter = PetGalleryFilter.ALL,
    val isLoadingInitial: Boolean = true,
    val isLoadingRemote: Boolean = false,
    val loadError: String? = null,
    val remoteManifestOffline: Boolean = false,
    val busySlugs: Set<String> = emptySet(),
    val actionError: String? = null,
    val actionNotice: String? = null,
    val pendingExport: PendingPetExport? = null,
    val thumbs: Map<String, ImageBitmap> = emptyMap(),
)

/**
 * Drives the Petdex gallery: local-first load + remote manifest merge, ranked
 * case/diacritics-insensitive search, visible-item thumbnail LRU loading, adoption,
 * rename, remove/uninstall, and zip export via SAF.
 */
class PetGalleryViewModel(
    private val rpcCaller: TypedRpcCaller = HermesRpcCaller,
    val thumbCache: PetThumbCache = PetThumbCache(rpcCaller = rpcCaller),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val coroutineScopeOverride: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScopeOverride ?: viewModelScope

    private val _uiState = MutableStateFlow(PetGalleryUiState())
    val uiState: StateFlow<PetGalleryUiState> = _uiState.asStateFlow()

    private val _adoptedEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val adoptedEvents: SharedFlow<String> = _adoptedEvents.asSharedFlow()

    private val _activePetRemovedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val activePetRemovedEvents: SharedFlow<Unit> = _activePetRemovedEvents.asSharedFlow()

    private var loadJob: Job? = null

    fun load() {
        loadJob?.cancel()
        loadJob =
            scope.launch {
                val hadEntries = _uiState.value.entries.isNotEmpty()
                _uiState.update {
                    it.copy(
                        isLoadingInitial = !hadEntries,
                        isLoadingRemote = true,
                        loadError = null,
                        remoteManifestOffline = false,
                    )
                }

                // Phase 1: localOnly = true so installed pets appear immediately.
                var localSucceeded = false
                try {
                    val local = rpcCaller.call(RpcMethods.PET_GALLERY, PetGalleryParams(localOnly = true))
                    localSucceeded = true
                    _uiState.update { state ->
                        val merged = rankEntries(local.pets)
                        state.copy(
                            entries = merged,
                            filteredEntries = filterEntries(merged, state.searchQuery, state.filter),
                            activeSlug = local.active,
                            enabled = local.enabled,
                            isLoadingInitial = false,
                            loadError = null,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!hadEntries) {
                        _uiState.update {
                            it.copy(
                                isLoadingInitial = false,
                                isLoadingRemote = false,
                                loadError = e.message ?: "Failed to load pets",
                            )
                        }
                        return@launch
                    }
                }

                // Phase 2: remote manifest merge (localOnly = false).
                try {
                    val remote = rpcCaller.call(RpcMethods.PET_GALLERY, PetGalleryParams(localOnly = false))
                    _uiState.update { state ->
                        val merged = mergeEntries(state.entries, remote.pets)
                        state.copy(
                            entries = merged,
                            filteredEntries = filterEntries(merged, state.searchQuery, state.filter),
                            activeSlug = remote.active.ifBlank { state.activeSlug },
                            enabled = remote.enabled,
                            isLoadingInitial = false,
                            isLoadingRemote = false,
                            remoteManifestOffline = false,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _uiState.update { state ->
                        if (localSucceeded || state.entries.isNotEmpty()) {
                            state.copy(
                                isLoadingInitial = false,
                                isLoadingRemote = false,
                                remoteManifestOffline = true,
                            )
                        } else {
                            state.copy(
                                isLoadingInitial = false,
                                isLoadingRemote = false,
                                loadError = e.message ?: "Failed to load pets",
                            )
                        }
                    }
                }
            }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                filteredEntries = filterEntries(state.entries, query, state.filter),
            )
        }
    }

    fun setFilter(filter: PetGalleryFilter) {
        _uiState.update { state ->
            state.copy(
                filter = filter,
                filteredEntries = filterEntries(state.entries, state.searchQuery, filter),
            )
        }
    }

    fun clearActionError() {
        _uiState.update { it.copy(actionError = null) }
    }

    fun clearActionNotice() {
        _uiState.update { it.copy(actionNotice = null) }
    }

    fun requestThumb(entry: PetGalleryEntry) {
        val slug = entry.slug
        if (_uiState.value.thumbs.containsKey(slug)) return
        thumbCache.getCached(slug)?.let { cached ->
            _uiState.update { it.copy(thumbs = it.thumbs + (slug to cached)) }
            return
        }
        scope.launch {
            val bitmap = thumbCache.getOrLoad(slug = slug, url = entry.spritesheetUrl) ?: return@launch
            _uiState.update { state ->
                if (state.thumbs[slug] === bitmap) state else state.copy(thumbs = state.thumbs + (slug to bitmap))
            }
        }
    }

    fun adopt(slug: String) {
        if (slug in _uiState.value.busySlugs) return
        val previousState = _uiState.value
        _uiState.update {
            it.copy(
                busySlugs = it.busySlugs + slug,
                actionError = null,
                actionNotice = null,
            )
        }
        scope.launch {
            try {
                val result = rpcCaller.call(RpcMethods.PET_SELECT, PetSlugParams(slug = slug))
                val resolvedSlug = result.slug.ifBlank { slug }
                _uiState.update { state ->
                    val updatedEntries =
                        rankEntries(
                            state.entries.map { entry ->
                                if (entry.slug == slug || entry.slug == resolvedSlug) {
                                    entry.copy(
                                        slug = resolvedSlug,
                                        displayName =
                                            result.displayName?.takeIf { it.isNotBlank() } ?: entry.displayName,
                                        installed = true,
                                    )
                                } else {
                                    entry
                                }
                            },
                        )
                    state.copy(
                        entries = updatedEntries,
                        filteredEntries = filterEntries(updatedEntries, state.searchQuery, state.filter),
                        activeSlug = resolvedSlug,
                        enabled = true,
                        busySlugs = state.busySlugs - slug,
                        actionError = null,
                    )
                }
                _adoptedEvents.tryEmit(resolvedSlug)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        activeSlug = previousState.activeSlug,
                        enabled = previousState.enabled,
                        busySlugs = state.busySlugs - slug,
                        actionError = e.message ?: "Failed to adopt pet",
                    )
                }
            }
        }
    }

    fun rename(
        slug: String,
        newName: String,
    ) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(actionError = "Pet name cannot be blank") }
            return
        }
        if (slug in _uiState.value.busySlugs) return
        _uiState.update {
            it.copy(
                busySlugs = it.busySlugs + slug,
                actionError = null,
                actionNotice = null,
            )
        }
        scope.launch {
            try {
                val result = rpcCaller.call(RpcMethods.PET_RENAME, PetRenameParams(slug = slug, name = trimmed))
                val nextSlug = result.slug.ifBlank { slug }
                val nextName = result.displayName?.takeIf { it.isNotBlank() } ?: trimmed
                if (nextSlug != slug) {
                    thumbCache.evict(slug)
                }
                _uiState.update { state ->
                    val wasActive = state.activeSlug == slug
                    val updatedEntries =
                        rankEntries(
                            state.entries.map { entry ->
                                if (entry.slug == slug) {
                                    entry.copy(slug = nextSlug, displayName = nextName)
                                } else {
                                    entry
                                }
                            },
                        )
                    val updatedThumbs =
                        if (nextSlug != slug && state.thumbs.containsKey(slug)) {
                            val bmp = state.thumbs[slug]!!
                            (state.thumbs - slug) + (nextSlug to bmp)
                        } else {
                            state.thumbs
                        }
                    state.copy(
                        entries = updatedEntries,
                        filteredEntries = filterEntries(updatedEntries, state.searchQuery, state.filter),
                        activeSlug = if (wasActive) nextSlug else state.activeSlug,
                        busySlugs = state.busySlugs - slug,
                        thumbs = updatedThumbs,
                        actionError = null,
                    )
                }
                if (_uiState.value.activeSlug == nextSlug) {
                    _adoptedEvents.tryEmit(nextSlug)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        busySlugs = state.busySlugs - slug,
                        actionError = e.message ?: "Failed to rename pet",
                    )
                }
            }
        }
    }

    fun remove(slug: String) {
        if (slug in _uiState.value.busySlugs) return
        _uiState.update {
            it.copy(
                busySlugs = it.busySlugs + slug,
                actionError = null,
                actionNotice = null,
            )
        }
        scope.launch {
            try {
                rpcCaller.call(RpcMethods.PET_REMOVE, PetSlugParams(slug = slug))
                val wasActive = _uiState.value.activeSlug == slug
                _uiState.update { state ->
                    val updatedEntries =
                        rankEntries(
                            state.entries.mapNotNull { entry ->
                                if (entry.slug != slug) {
                                    entry
                                } else if (entry.generated || entry.spritesheetUrl.isBlank()) {
                                    null
                                } else {
                                    entry.copy(installed = false)
                                }
                            },
                        )
                    val stillPresent = updatedEntries.any { it.slug == slug }
                    if (!stillPresent) {
                        thumbCache.evict(slug)
                    }
                    state.copy(
                        entries = updatedEntries,
                        filteredEntries = filterEntries(updatedEntries, state.searchQuery, state.filter),
                        activeSlug = if (wasActive) "" else state.activeSlug,
                        enabled = if (wasActive) false else state.enabled,
                        busySlugs = state.busySlugs - slug,
                        thumbs = if (stillPresent) state.thumbs else state.thumbs - slug,
                        actionError = null,
                    )
                }
                if (wasActive) {
                    _activePetRemovedEvents.tryEmit(Unit)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        busySlugs = state.busySlugs - slug,
                        actionError = e.message ?: "Failed to remove pet",
                    )
                }
            }
        }
    }

    fun prepareExport(slug: String) {
        if (slug in _uiState.value.busySlugs) return
        _uiState.update {
            it.copy(
                busySlugs = it.busySlugs + slug,
                actionError = null,
                actionNotice = null,
            )
        }
        scope.launch {
            try {
                val result = rpcCaller.call(RpcMethods.PET_EXPORT, PetSlugParams(slug = slug))
                if (result.zipBase64.isBlank()) {
                    _uiState.update { state ->
                        state.copy(
                            busySlugs = state.busySlugs - slug,
                            actionError = "Export returned an empty archive",
                        )
                    }
                    return@launch
                }
                val filename = result.filename.ifBlank { "$slug.zip" }
                _uiState.update { state ->
                    state.copy(
                        busySlugs = state.busySlugs - slug,
                        pendingExport =
                            PendingPetExport(
                                slug = slug,
                                filename = filename,
                                zipBase64 = result.zipBase64,
                            ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        busySlugs = state.busySlugs - slug,
                        actionError = e.message ?: "Failed to export pet",
                    )
                }
            }
        }
    }

    fun cancelExport() {
        _uiState.update { it.copy(pendingExport = null) }
    }

    fun completeExport(
        export: PendingPetExport,
        writer: () -> Result<Int>,
    ) {
        _uiState.update { it.copy(pendingExport = null, actionError = null, actionNotice = null) }
        scope.launch {
            val result = withContext(ioDispatcher) { writer() }
            result
                .onSuccess {
                    _uiState.update { it.copy(actionNotice = export.filename) }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(actionError = err.message ?: "Failed to save exported pet")
                    }
                }
        }
    }

    companion object {
        private val DIACRITICS_REGEX = Regex("\\p{Mn}+")

        internal fun normalizeForSearch(raw: String): String {
            val nfd = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
            return DIACRITICS_REGEX.replace(nfd, "").lowercase(Locale.ROOT)
        }

        internal fun rankEntries(entries: List<PetGalleryEntry>): List<PetGalleryEntry> =
            entries.sortedWith(
                compareBy<PetGalleryEntry>(
                    {
                        when {
                            it.installed -> 0
                            it.curated == true -> 1
                            else -> 2
                        }
                    },
                    { it.displayName.lowercase(Locale.ROOT) },
                    { it.slug.lowercase(Locale.ROOT) },
                ),
            )

        internal fun mergeEntries(
            existing: List<PetGalleryEntry>,
            incoming: List<PetGalleryEntry>,
        ): List<PetGalleryEntry> {
            val bySlug = LinkedHashMap<String, PetGalleryEntry>(existing.size + incoming.size)
            for (item in existing) {
                bySlug[item.slug] = item
            }
            for (item in incoming) {
                val prev = bySlug[item.slug]
                bySlug[item.slug] =
                    if (prev != null) {
                        item.copy(
                            installed = item.installed || prev.installed,
                            generated = item.generated || prev.generated,
                            spritesheetUrl = item.spritesheetUrl.ifBlank { prev.spritesheetUrl },
                        )
                    } else {
                        item
                    }
            }
            return rankEntries(bySlug.values.toList())
        }

        internal fun filterEntries(
            entries: List<PetGalleryEntry>,
            query: String,
            filter: PetGalleryFilter,
        ): List<PetGalleryEntry> {
            val byFilter =
                when (filter) {
                    PetGalleryFilter.ALL -> entries
                    PetGalleryFilter.INSTALLED -> entries.filter { it.installed }
                    PetGalleryFilter.CREATED -> entries.filter { it.generated }
                }
            val needle = normalizeForSearch(query)
            if (needle.isEmpty()) return byFilter
            return byFilter.filter { entry ->
                normalizeForSearch(entry.displayName).contains(needle) ||
                    normalizeForSearch(entry.slug).contains(needle)
            }
        }

        fun removeActionLabel(generated: Boolean): String = if (generated) "Delete" else "Uninstall"

        fun factory(): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = PetGalleryViewModel() as T
            }
    }
}
