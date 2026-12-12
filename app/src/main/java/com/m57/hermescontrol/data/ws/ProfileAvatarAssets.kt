package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.ProfileInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches gateway-stored bot avatars (`profiles.get_asset`, #2040) for profiles whose
 * avatar exists only as a server asset (`.hermes/assets/avatar.*`, set by Desktop or
 * `profiles.set_asset`) and attaches them to [ProfileInfo] as a display-only
 * `serverAvatarDataUrl`. The asset is never copied into `ui_meta`: that rides every
 * roster paint and is capped at 64 KB gateway-side, so large images would fail to save.
 *
 * Fetched data URLs are cached in memory per server scope + profile name, so repeat
 * loads (group-chat sends re-fetch the roster) do not re-hit the gateway. Pass
 * `forceRefresh = true` on an explicit user refresh to bypass the cache once.
 */
object ProfileAvatarAssets {
    /** Gateway cap for a profile asset (`profiles.get_asset`): 2 MB decoded. */
    const val MAX_ASSET_BYTES = 2 * 1024 * 1024

    private val cache = ConcurrentHashMap<String, String>()

    /**
     * Returns [profiles] with server avatars attached where needed: `has_avatar` is
     * true and ui_meta has no `avatar.image_url` yet. A failing or missing asset leaves
     * that profile unchanged and never fails the whole load.
     */
    suspend fun enrich(
        profiles: List<ProfileInfo>,
        forceRefresh: Boolean = false,
        scopeKey: () -> String = { defaultScopeKey() },
        fetch: suspend (profileName: String) -> String?,
    ): List<ProfileInfo> {
        if (profiles.isEmpty()) return profiles
        val scope = scopeKey()
        return coroutineScope {
            profiles
                .map { profile ->
                    async {
                        if (!profile.needsServerAvatar()) {
                            profile
                        } else {
                            val key = "$scope/${profile.name}"
                            val url =
                                (if (forceRefresh) null else cache[key])
                                    ?: fetchSafely(fetch, profile.name)?.also { cache[key] = it }
                            if (url == null) profile else profile.withServerAvatarDataUrl(url)
                        }
                    }
                }.awaitAll()
        }
    }

    /**
     * Normalizes a `profiles.get_asset` result to a renderable data URL, or null when
     * the asset is absent or over the gateway's 2 MB cap. Bare base64 is wrapped with
     * the reported mime type; data URLs pass through (size-checked by payload length
     * when the gateway did not report a size).
     */
    fun dataUrlOrNull(
        found: Boolean,
        mime: String?,
        size: Int?,
        data: String?,
    ): String? {
        if (!found) return null
        if (size != null && size > MAX_ASSET_BYTES) return null
        val raw = data?.takeIf { it.isNotBlank() } ?: return null
        if (raw.startsWith("data:")) {
            // No reported size: estimate decoded bytes from the base64 payload (~3/4 of chars).
            if (size == null) {
                val payloadLength = raw.substringAfter(',', "").length
                if (payloadLength * 3 / 4 > MAX_ASSET_BYTES) return null
            }
            return raw
        }
        val imageMime = mime?.takeIf { it.startsWith("image/") } ?: "image/png"
        // Bare base64 inflates ~4/3x; reject payloads that cannot decode within the cap.
        if (raw.length * 3 / 4 > MAX_ASSET_BYTES) return null
        return "data:$imageMime;base64,$raw"
    }

    /** Records an avatar this client just wrote via `profiles.set_asset`, so the next load shows it without a refetch. */
    fun cachePut(
        profileName: String,
        dataUrl: String,
        scopeKey: () -> String = { defaultScopeKey() },
    ) {
        cache["${scopeKey()}/$profileName"] = dataUrl
    }

    /** Drops a cached avatar (e.g. after `profiles.set_asset` with `clear = true`). */
    fun cacheRemove(
        profileName: String,
        scopeKey: () -> String = { defaultScopeKey() },
    ) {
        cache.remove("${scopeKey()}/$profileName")
    }

    fun clearCacheForTests() {
        cache.clear()
    }

    private fun ProfileInfo.needsServerAvatar(): Boolean =
        has_avatar == true &&
            serverAvatarDataUrl.isNullOrBlank() &&
            botMeta()?.avatar?.image_url.isNullOrBlank()

    private suspend fun fetchSafely(
        fetch: suspend (String) -> String?,
        profileName: String,
    ): String? =
        try {
            fetch(profileName)?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private fun defaultScopeKey(): String =
        runCatching { AuthManager.currentDataScope()?.baseUrl }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: "unscoped"
}
