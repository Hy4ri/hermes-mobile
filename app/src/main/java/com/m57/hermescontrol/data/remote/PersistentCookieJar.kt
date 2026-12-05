package com.m57.hermescontrol.data.remote

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * OkHttp [CookieJar] backed by an in-memory [ConcurrentHashMap] cache plus
 * encrypted [CookieStore] persistence.
 *
 * Design notes (issue #470):
 * - **Memory cache** keyed by host for O(1) reads on every request.
 * - **Async persistence** — writes are dispatched to [storeScope] and never
 *   block the calling OkHttp thread.
 * - **Atomic server scoping** via [useStore] — callers (login, profile switch)
 *   flip the active server id; subsequent load/save target that scope. Guarded
 *   by [scopeMutex] so a swap can't race a mid-flight load.
 * - **Lazy load** — the first request for a server scope triggers a one-shot
 *   [CookieStore.load] (double-checked through [loadedScopes]).
 * - **Pruning** — [pruneServerCache] evicts expired cookies to bound growth.
 *
 * The session cookie (`hermes_session_at`) is explicitly retained across
 * pruning because its lifetime is owned server-side, not by client expiry.
 */
class PersistentCookieJar(
    private val store: CookieStore,
    private val storeScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    initialServerId: String = DEFAULT_SERVER_ID,
    /** Extra hosts (e.g. the active base URL host) allowed to receive wildcard session cookies. */
    private val trustedHosts: () -> Set<String> = { emptySet() },
) : CookieJar {
    // serverId -> (host -> cookies)
    private val cache = ConcurrentHashMap<String, MutableMap<String, MutableList<Cookie>>>()
    private val loadedScopes = ConcurrentHashMap.newKeySet<String>()
    private val loadLatches = ConcurrentHashMap<String, CountDownLatch>()

    @Volatile private var currentServerId = AtomicReference(initialServerId)

    private val scopeMutex = Mutex()
    private val persistenceLock = Any()
    private var pendingPersistence: Job? = null

    /** Atomically switch the active server scope and ensure its cookies are loaded. */
    suspend fun useStore(serverId: String) {
        scopeMutex.withLock {
            synchronized(persistenceLock) { pendingPersistence }?.join()
            currentServerId.set(serverId)
            ensureLoaded(serverId)
        }
    }

    /** Current active server scope id. */
    fun currentServer(): String = currentServerId.get()

    /**
     * Return the live [Cookie] with [name] from the active server scope, or
     * null if absent. Scans every host bucket; the session cookie is typically
     * host-scoped to the dashboard host.
     */
    fun getCookie(name: String): Cookie? {
        val serverId = currentServerId.get()
        if (!loadedScopes.contains(serverId)) {
            loadLatches[serverId]?.await(5, TimeUnit.SECONDS)
        }
        val hosts = cache[serverId] ?: return null
        for (bucket in hosts.values) {
            synchronized(bucket) {
                val match = bucket.firstOrNull { it.name == name }
                if (match != null) return match
            }
        }
        return null
    }

    /**
     * Find the highest-priority cookie matching [rankOf] (lowest non-null rank wins:
     * `0` = `__Host-`, `1` = `__Secure-`, `2` = bare) in the active server scope.
     */
    internal fun findCookieByPriority(rankOf: (String) -> Int?): Cookie? {
        val serverId = currentServerId.get()
        if (!loadedScopes.contains(serverId)) {
            loadLatches[serverId]?.await(5, TimeUnit.SECONDS)
        }
        val hosts = cache[serverId] ?: return null
        var best: Cookie? = null
        var bestRank = Int.MAX_VALUE
        for (bucket in hosts.values) {
            synchronized(bucket) {
                for (cookie in bucket) {
                    val rank = rankOf(cookie.name) ?: continue
                    if (rank < bestRank) {
                        best = cookie
                        bestRank = rank
                        if (rank == 0) return best
                    }
                }
            }
        }
        return best
    }

    /**
     * Convenience: value of the dashboard session cookie.
     *
     * Prefers the strictest `__Host-` / `__Secure-` prefix first and recognizes both bare
     * (`hermes_session_at`) and Gateway Webapp suffixed (`hermes_session_at_<16hex>`) names.
     */
    fun getSessionCookieValue(): String? = findCookieByPriority { cookiePrefixRank(it, SESSION_COOKIE_NAME) }?.value

    /**
     * Convenience: value of the dashboard session provider hint cookie, recognizing both bare
     * (`hermes_session_provider`) and Gateway Webapp suffixed (`hermes_session_provider_<16hex>`)
     * names.
     */
    fun getSessionProviderValue(): String? =
        findCookieByPriority { cookiePrefixRank(it, SESSION_PROVIDER_COOKIE_NAME) }?.value

    override fun saveFromResponse(
        url: HttpUrl,
        cookies: List<Cookie>,
    ) {
        saveToScope(currentServerId.get(), url, cookies, url.host in trustedHosts())
    }

    /** Seed a freshly generated profile ID before switching the live cookie scope. */
    internal fun stageNewProfile(
        profileId: String,
        url: HttpUrl,
        cookies: List<Cookie>,
    ) {
        if (cookies.isEmpty()) return
        saveToScope(profileId, url, cookies, trustedHost = true)
        loadedScopes.add(profileId)
    }

    private fun saveToScope(
        serverId: String,
        url: HttpUrl,
        cookies: List<Cookie>,
        trustedHost: Boolean,
    ) {
        if (cookies.isEmpty()) return
        val hostKey = url.host
        val bucket =
            cache
                .getOrPut(serverId) { ConcurrentHashMap() }
                .getOrPut(hostKey) { mutableListOf() }
        synchronized(bucket) {
            for (cookie in cookies) {
                val idx = bucket.indexOfFirst { it.name == cookie.name && it.path == cookie.path }
                if (idx >= 0) bucket[idx] = cookie else bucket.add(cookie)
            }
        }
        // Session cookies are host-agnostic: mirror every dashboard session
        // cookie into the WILDCARD_HOST bucket (the same place the legacy
        // migration buckets blank-domain cookies) so the authenticated
        // session survives a host switch. Without this, logging in over one
        // reachable address (e.g. Tailscale 100.x) and later talking to the
        // same dashboard over another (e.g. LAN 192.168.x) loses the cookie
        // entirely — every authenticated download / API call then 401s even
        // though the WebSocket (dialed on the current host) keeps working.
        // GHSA-2h88-cr8p-qm6g: only a configured server host may feed the wildcard bucket.
        // A third-party host (image CDN, ...) can name a cookie like the session cookie.
        val sessionCookies = if (trustedHost) cookies.filter { isGatewayAuthCookie(it) } else emptyList()
        if (sessionCookies.isNotEmpty()) {
            val wildcard =
                cache
                    .getOrPut(serverId) { ConcurrentHashMap() }
                    .getOrPut(WILDCARD_HOST) { mutableListOf() }
            synchronized(wildcard) {
                for (cookie in sessionCookies) {
                    val idx = wildcard.indexOfFirst { it.name == cookie.name && it.path == cookie.path }
                    if (idx >= 0) wildcard[idx] = cookie else wildcard.add(cookie)
                }
            }
        }
        // Persist the whole server scope asynchronously.
        persist(serverId)
    }

    /**
     * Drop every cookie named in [removeNames] from the active scope, then save [cookies]; persisted
     * once. A stale `__Host-` variant from an earlier login would otherwise shadow the new cookies,
     * because the dashboard reads the strictest variant first.
     */
    fun replaceCookies(
        url: HttpUrl,
        cookies: List<Cookie>,
        removeNames: Set<String>,
    ) {
        cache[currentServerId.get()]?.values?.forEach { bucket ->
            synchronized(bucket) { bucket.removeAll { it.name in removeNames } }
        }
        saveFromResponse(url, cookies)
    }

    /** Read without selecting, loading or migrating the active cookie store. */
    internal suspend fun snapshotForRequest(
        serverId: String,
        url: HttpUrl,
    ): List<Cookie> {
        val snapshot =
            if (loadedScopes.contains(serverId)) {
                cache[serverId]?.get(url.host)?.let { synchronized(it) { it.toList() } }.orEmpty()
            } else {
                store.loadPersisted(serverId)
            }
        val now = System.currentTimeMillis()
        return snapshot.filter {
            it.domain == url.host && (it.expiresAt > now || isGatewayAuthCookie(it)) && it.matches(url)
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val serverId = currentServerId.get()
        if (!loadedScopes.contains(serverId)) {
            loadLatches[serverId]?.await(5, TimeUnit.SECONDS)
        }
        val hostKey = url.host
        val hosts = cache[serverId] ?: return emptyList()
        val now = System.currentTimeMillis()
        // The WILDCARD bucket holds session cookies that must be usable on
        // ANY host of this server scope (the dashboard is reachable over
        // several IPs). They are exempted from the host-only domain match —
        // OkHttp would reject them for a different host — but never sent to
        // other servers because the scope itself is per-server.
        // GHSA-jwpq-cqr7-4xf2: the wildcard bucket is only for hosts that belong to
        // this server (the active base URL host). Any other host (GitHub, image CDNs, ...)
        // must never receive the session. Having stored a cookie from a host does NOT make
        // it trusted (GHSA-2h88-cr8p-qm6g).
        val trusted = hostKey in trustedHosts()
        val buckets = listOfNotNull(hosts[hostKey], if (trusted) hosts[WILDCARD_HOST] else null)
        val seen = mutableSetOf<Pair<String, String>>()
        synchronized(buckets) {
            return buckets.flatMap { bucket ->
                synchronized(bucket) {
                    bucket.filter { cookie ->
                        val alive = cookie.expiresAt > now || isGatewayAuthCookie(cookie)
                        val schemeOk = !cookie.secure || url.isHttps
                        val pathOk =
                            url.encodedPath == cookie.path ||
                                (
                                    url.encodedPath.startsWith(cookie.path) &&
                                        (cookie.path.endsWith("/") || url.encodedPath[cookie.path.length] == '/')
                                )
                        val usable =
                            (trusted && isGatewayAuthCookie(cookie) && schemeOk && pathOk) || cookie.matches(url)
                        val key = cookie.name to cookie.path
                        alive && usable && seen.add(key)
                    }
                }
            }
        }
    }

    private suspend fun ensureLoaded(serverId: String) {
        if (loadedScopes.contains(serverId)) return
        val latch = loadLatches.computeIfAbsent(serverId) { CountDownLatch(1) }
        try {
            val persisted = store.load(serverId)
            val byHost = ConcurrentHashMap<String, MutableList<Cookie>>()
            for (cookie in persisted) {
                // Legacy sessions use "*". Retain the blank-domain fallback for older stores.
                // The wildcard bucket is only returned to trusted hosts.
                val host = cookie.domain.removePrefix(".").ifBlank { WILDCARD_HOST }
                byHost.getOrPut(host) { mutableListOf() }.add(cookie)
            }
            cache[serverId] = byHost
            loadedScopes.add(serverId)
        } finally {
            latch.countDown()
        }
    }

    private fun persist(serverId: String) {
        val snapshot =
            cache[serverId]?.values?.flatMap { bucket -> synchronized(bucket) { bucket.toList() } } ?: return
        enqueuePersistence { store.save(serverId, snapshot) }
    }

    /** Keep saves and clears in order, even when a store operation suspends. */
    private fun enqueuePersistence(operation: suspend () -> Unit) {
        synchronized(persistenceLock) {
            val previous = pendingPersistence
            pendingPersistence =
                storeScope.launch {
                    previous?.join()
                    runCatching { operation() }
                        .onFailure { Log.w(TAG, "Unable to persist cookies", it) }
                }
        }
    }

    /**
     * Evict expired cookies for the active (or all) server scopes to prevent
     * unbounded growth. Session cookies are preserved.
     */
    fun pruneServerCache(allScopes: Boolean = false) {
        val now = System.currentTimeMillis()
        val scopeKeys =
            if (allScopes) cache.keys.toList() else listOf(currentServerId.get())
        for (scope in scopeKeys) {
            val hosts = cache[scope] ?: continue
            for ((host, bucket) in hosts) {
                synchronized(bucket) {
                    bucket.removeAll { it.expiresAt <= now && !isGatewayAuthCookie(it) }
                }
                if (bucket.isEmpty()) hosts.remove(host)
            }
            persist(scope)
        }
    }

    /** Clear the active server scope's in-memory + persisted cookies. */
    fun clearActive() {
        val scope = currentServerId.get()
        cache.remove(scope)
        loadedScopes.remove(scope)
        loadLatches.remove(scope)
        enqueuePersistence { store.clear(scope) }
    }

    /** Clear every server scope (logout / full reset). */
    fun clearAll() {
        cache.clear()
        loadedScopes.clear()
        loadLatches.clear()
        enqueuePersistence { store.clearAll() }
    }

    companion object {
        private const val TAG = "PersistentCookieJar"

        const val DEFAULT_SERVER_ID = "default"

        /** Bucket key for migrated sessions, returned only to trusted hosts. */
        const val WILDCARD_HOST = "*"
    }
}
