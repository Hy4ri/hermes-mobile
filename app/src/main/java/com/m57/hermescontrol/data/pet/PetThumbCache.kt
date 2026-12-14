package com.m57.hermescontrol.data.pet

import androidx.compose.ui.graphics.ImageBitmap
import com.m57.hermescontrol.data.ws.contract.PetThumbParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SilentHermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Base64

/**
 * In-memory LRU cache for gallery pet thumbnails (pet.thumb).
 *
 * - Holds at most [maxEntries] (default 120) decoded [ImageBitmap]s.
 * - Deduplicates concurrent requests for the same slug.
 * - Enforces a [timeoutMs] (default 15 s) per fetch.
 * - Never caches failures, timeouts, or undecodable payloads.
 */
class PetThumbCache(
    private val rpcCaller: TypedRpcCaller = SilentHermesRpcCaller,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val decodeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val decodeBitmap: (ByteArray) -> ImageBitmap? = ::defaultDecodeImageBitmap,
) {
    private val lock = Any()
    private val lru =
        object : LinkedHashMap<String, ImageBitmap>(maxEntries + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                size > maxEntries
        }
    private val inFlight = mutableMapOf<String, Deferred<ImageBitmap?>>()

    fun getCached(slug: String): ImageBitmap? = synchronized(lock) { lru[slug] }

    fun size(): Int = synchronized(lock) { lru.size }

    fun evict(slug: String) {
        synchronized(lock) {
            lru.remove(slug)
        }
    }

    fun clear() {
        synchronized(lock) {
            lru.clear()
        }
    }

    suspend fun getOrLoad(
        slug: String,
        url: String? = null,
    ): ImageBitmap? {
        val existing: Deferred<ImageBitmap?>?
        val ownedDeferred: CompletableDeferred<ImageBitmap?>?
        synchronized(lock) {
            lru[slug]?.let { return it }
            val current = inFlight[slug]
            if (current != null) {
                existing = current
                ownedDeferred = null
            } else {
                val created = CompletableDeferred<ImageBitmap?>()
                inFlight[slug] = created
                existing = null
                ownedDeferred = created
            }
        }

        if (existing != null) {
            return existing.await()
        }

        val deferred = ownedDeferred!!
        var loaded: ImageBitmap? = null
        try {
            loaded =
                withTimeoutOrNull(timeoutMs) {
                    val result =
                        rpcCaller.call(
                            RpcMethods.PET_THUMB,
                            PetThumbParams(
                                slug = slug,
                                url = url?.takeIf { it.isNotBlank() },
                            ),
                        )
                    if (!result.ok) return@withTimeoutOrNull null
                    val dataUri = result.dataUri?.takeIf { it.isNotBlank() } ?: return@withTimeoutOrNull null
                    withContext(decodeDispatcher) {
                        val bytes = decodeDataUriBytes(dataUri) ?: return@withContext null
                        decodeBitmap(bytes)
                    }
                }
            if (loaded != null) {
                synchronized(lock) {
                    lru[slug] = loaded
                }
            }
            deferred.complete(loaded)
            return loaded
        } catch (e: CancellationException) {
            deferred.complete(null)
            throw e
        } catch (_: Exception) {
            deferred.complete(null)
            return null
        } finally {
            synchronized(lock) {
                if (inFlight[slug] === deferred) {
                    inFlight.remove(slug)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 120
        const val DEFAULT_TIMEOUT_MS = 15_000L

        internal fun decodeDataUriBytes(dataUri: String): ByteArray? {
            val commaIdx = dataUri.indexOf(',')
            val base64Part = if (commaIdx >= 0) dataUri.substring(commaIdx + 1) else dataUri
            val cleaned = base64Part.trim()
            if (cleaned.isEmpty()) return null
            return runCatching { Base64.getDecoder().decode(cleaned) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
        }
    }
}
