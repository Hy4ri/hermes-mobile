package com.m57.hermescontrol.data.pet

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.EmptyParams
import com.m57.hermescontrol.data.ws.contract.PetGalleryParams
import com.m57.hermescontrol.data.ws.contract.PetGalleryResult
import com.m57.hermescontrol.data.ws.contract.PetInfoMetaResult
import com.m57.hermescontrol.data.ws.contract.PetInfoParams
import com.m57.hermescontrol.data.ws.contract.PetInfoResult
import com.m57.hermescontrol.data.ws.contract.PetScaleParams
import com.m57.hermescontrol.data.ws.contract.PetSlugParams
import com.m57.hermescontrol.data.ws.contract.PetSlugResult
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SilentHermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.Base64

data class PetUiInfo(
    val enabled: Boolean = false,
    val slug: String? = null,
    val displayName: String? = null,
    val spritesheetRevision: String? = null,
    val scale: Float = DEFAULT_SCALE,
    val frameW: Int = DEFAULT_FRAME_W,
    val frameH: Int = DEFAULT_FRAME_H,
    val framesPerState: Int = DEFAULT_FRAMES_PER_STATE,
    val framesByState: Map<String, Int> = emptyMap(),
    val framesByRow: Map<String, Int> = emptyMap(),
    val loopMs: Int = DEFAULT_LOOP_MS,
    val stateRows: List<String>? = null,
    val bitmap: ImageBitmap? = null,
) {
    val isRenderable: Boolean
        get() = enabled && bitmap != null

    companion object {
        const val DEFAULT_FRAME_W = 192
        const val DEFAULT_FRAME_H = 208
        const val DEFAULT_FRAMES_PER_STATE = 6
        const val DEFAULT_LOOP_MS = 1100
        const val DEFAULT_SCALE = 0.33f
        const val MIN_SCALE = 0.1f
        const val MAX_SCALE = 3.0f

        val DISABLED = PetUiInfo(enabled = false)

        fun clampScale(scale: Float): Float = scale.coerceIn(MIN_SCALE, MAX_SCALE)
    }
}

/**
 * Fetches and caches the active pet's spritesheet and metadata for a [DataScope].
 *
 * Uses a meta-first handshake (`pet.info.meta` -> `pet.info` with `knownRevision`) so
 * multi-MB spritesheets are transferred once per revision per scope. Falls back to
 * `pet.info` on older gateways that lack `pet.info.meta`.
 */
class PetRepository(
    private val rpcCaller: TypedRpcCaller = SilentHermesRpcCaller,
    private val cache: PetSheetCache,
    private val decodeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val decodeBitmap: (ByteArray) -> ImageBitmap? = ::defaultDecodeImageBitmap,
) {
    private val _petInfo = MutableStateFlow(PetUiInfo.DISABLED)
    val petInfo: StateFlow<PetUiInfo> = _petInfo.asStateFlow()

    @Volatile
    private var activeScope: DataScope? = null

    suspend fun refresh(scope: DataScope): PetUiInfo {
        val meta =
            try {
                rpcCaller.call(RpcMethods.PET_INFO_META, EmptyParams)
            } catch (_: HermesWsClient.HermesRpcException) {
                // Older gateway without pet.info.meta: fall back directly to full pet.info.
                return fetchFullPetInfo(scope, knownRevision = knownRevisionFor(scope, slug = null))
            }
        return applyMeta(scope, meta)
    }

    /**
     * Applies a `pet.info.meta`-shaped update (from `pet.info.meta` or `pet.changed`).
     * Reuses the in-memory or disk-cached spritesheet whenever the revision matches,
     * avoiding a full `pet.info` download.
     */
    suspend fun applyMeta(
        scope: DataScope,
        meta: PetInfoMetaResult,
    ): PetUiInfo {
        if (!meta.enabled) {
            activeScope = scope
            _petInfo.value = PetUiInfo.DISABLED
            return PetUiInfo.DISABLED
        }

        val rev = meta.spritesheetRevision?.takeIf { it.isNotBlank() }
        val current = _petInfo.value
        val sameScope = activeScope == scope

        // Fast path 1: in-memory bitmap already matches slug + revision.
        if (
            sameScope &&
            current.enabled &&
            current.bitmap != null &&
            current.slug == meta.slug &&
            rev != null &&
            current.spritesheetRevision == rev
        ) {
            val nextScale = meta.scale?.toFloat()?.let(PetUiInfo::clampScale) ?: current.scale
            val nextName = meta.displayName ?: current.displayName
            val updated = current.copy(displayName = nextName, scale = nextScale)
            if (updated != current) {
                _petInfo.value = updated
            }
            return updated
        }

        // Fast path 2: disk cache for this scope matches slug + revision.
        val cached = withContext(decodeDispatcher) { cache.read(scope) }
        if (
            cached != null &&
            cached.meta.slug == meta.slug &&
            rev != null &&
            cached.meta.spritesheetRevision == rev
        ) {
            val bitmap = withContext(decodeDispatcher) { decodeBitmap(cached.imageBytes) }
            if (bitmap != null) {
                val info =
                    cached.meta.toUiInfo(bitmap).copy(
                        displayName = meta.displayName ?: cached.meta.displayName,
                        scale = meta.scale?.toFloat()?.let(PetUiInfo::clampScale) ?: cached.meta.scale,
                    )
                activeScope = scope
                _petInfo.value = info
                return info
            }
        }

        val knownRev = knownRevisionFor(scope, slug = meta.slug, diskCache = cached)
        return fetchFullPetInfo(scope, knownRevision = knownRev, diskCache = cached)
    }

    fun clearMemory() {
        activeScope = null
        _petInfo.value = PetUiInfo.DISABLED
    }

    /**
     * Disables the pet on the gateway. Hides the in-memory pet immediately and
     * rolls back if the RPC fails.
     */
    suspend fun disable() {
        val previous = _petInfo.value
        _petInfo.value = PetUiInfo.DISABLED
        try {
            rpcCaller.call(RpcMethods.PET_DISABLE, EmptyParams)
        } catch (e: Exception) {
            _petInfo.value = previous
            throw e
        }
    }

    suspend fun loadLocalGallery(): PetGalleryResult =
        rpcCaller.call(RpcMethods.PET_GALLERY, PetGalleryParams(localOnly = true))

    suspend fun select(
        scope: DataScope,
        slug: String,
    ): PetSlugResult {
        val result = rpcCaller.call(RpcMethods.PET_SELECT, PetSlugParams(slug = slug))
        refresh(scope)
        return result
    }

    suspend fun setScale(scale: Float): Float {
        val clamped = PetUiInfo.clampScale(scale)
        val result = rpcCaller.call(RpcMethods.PET_SCALE, PetScaleParams(scale = clamped.toDouble()))
        val serverScale = PetUiInfo.clampScale(result.scale.toFloat())
        val current = _petInfo.value
        if (current.enabled) {
            _petInfo.value = current.copy(scale = serverScale)
        }
        return serverScale
    }

    private fun knownRevisionFor(
        scope: DataScope,
        slug: String?,
        diskCache: CachedPetSheet? = null,
    ): String? {
        val current = _petInfo.value
        if (activeScope == scope && current.bitmap != null && (slug == null || current.slug == slug)) {
            current.spritesheetRevision?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val cached = diskCache ?: cache.read(scope)
        if (cached != null && (slug == null || cached.meta.slug == slug)) {
            return cached.meta.spritesheetRevision.takeIf { it.isNotBlank() }
        }
        return null
    }

    private suspend fun fetchFullPetInfo(
        scope: DataScope,
        knownRevision: String?,
        diskCache: CachedPetSheet? = null,
    ): PetUiInfo {
        val result = rpcCaller.call(RpcMethods.PET_INFO, PetInfoParams(knownRevision = knownRevision))
        if (!result.enabled) {
            activeScope = scope
            _petInfo.value = PetUiInfo.DISABLED
            return PetUiInfo.DISABLED
        }

        val slug = result.slug.orEmpty()
        val rev = result.spritesheetRevision.orEmpty()
        val scale = result.scale?.toFloat()?.let(PetUiInfo::clampScale) ?: PetUiInfo.DEFAULT_SCALE
        val meta =
            CachedPetMeta(
                slug = slug,
                displayName = result.displayName ?: slug,
                spritesheetRevision = rev,
                mime = result.mime,
                frameW = result.frameW?.takeIf { it > 0 } ?: PetUiInfo.DEFAULT_FRAME_W,
                frameH = result.frameH?.takeIf { it > 0 } ?: PetUiInfo.DEFAULT_FRAME_H,
                framesPerState = result.framesPerState?.takeIf { it > 0 } ?: PetUiInfo.DEFAULT_FRAMES_PER_STATE,
                framesByState = result.framesByState.orEmpty(),
                framesByRow = result.framesByRow.orEmpty(),
                loopMs = result.loopMs?.takeIf { it > 0 } ?: PetUiInfo.DEFAULT_LOOP_MS,
                scale = scale,
                stateRows = result.stateRows,
            )

        if (result.spritesheetUnchanged == true || result.spritesheetBase64.isNullOrBlank()) {
            val reusedBitmap =
                if (activeScope == scope && _petInfo.value.bitmap != null) {
                    _petInfo.value.bitmap
                } else {
                    val cached = diskCache ?: withContext(decodeDispatcher) { cache.read(scope) }
                    cached?.let { withContext(decodeDispatcher) { decodeBitmap(it.imageBytes) } }
                }
            if (reusedBitmap != null) {
                if (rev.isNotBlank()) {
                    withContext(decodeDispatcher) { cache.updateMeta(scope, meta) }
                }
                val info = meta.toUiInfo(reusedBitmap)
                activeScope = scope
                _petInfo.value = info
                return info
            }
            activeScope = scope
            _petInfo.value = PetUiInfo.DISABLED
            return PetUiInfo.DISABLED
        }

        val decoded =
            withContext(decodeDispatcher) {
                val bytes =
                    runCatching { Base64.getDecoder().decode(result.spritesheetBase64) }
                        .getOrNull()
                        ?.takeIf { it.isNotEmpty() }
                        ?: return@withContext null
                val bmp = decodeBitmap(bytes) ?: return@withContext null
                if (slug.isNotBlank() && rev.isNotBlank()) {
                    cache.write(scope, meta, bytes)
                }
                bmp
            }

        if (decoded == null) {
            activeScope = scope
            _petInfo.value = PetUiInfo.DISABLED
            return PetUiInfo.DISABLED
        }

        val info = meta.toUiInfo(decoded)
        activeScope = scope
        _petInfo.value = info
        return info
    }

    private fun CachedPetMeta.toUiInfo(bitmap: ImageBitmap): PetUiInfo =
        PetUiInfo(
            enabled = true,
            slug = slug,
            displayName = displayName,
            spritesheetRevision = spritesheetRevision,
            scale = scale,
            frameW = frameW,
            frameH = frameH,
            framesPerState = framesPerState,
            framesByState = framesByState,
            framesByRow = framesByRow,
            loopMs = loopMs,
            stateRows = stateRows,
            bitmap = bitmap,
        )
}

internal fun defaultDecodeImageBitmap(bytes: ByteArray): ImageBitmap? =
    runCatching {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
