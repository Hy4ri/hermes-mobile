package com.m57.hermescontrol.data.remote

import com.m57.hermescontrol.data.local.AuthManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

/**
 * Client for the gateway's managed-files download endpoint
 * (`GET /api/files/download?path=<enc>&token=<enc>`), which streams the raw
 * bytes of any file that lives on the *gateway* host (images, audio, video,
 * CSV, PDF, arbitrary attachments).
 *
 * This is the mobile equivalent of the desktop app's
 * `mediaExternalUrl()` (`apps/desktop/src/lib/media.ts`): a gateway-local
 * path is rewritten into an authenticated URL the client can fetch over HTTP.
 * Unlike a host-local file read it works on a **remote phone** too.
 *
 * The endpoint is gated by the same gateway session token (passed as the
 * `?token=` query param, exactly like the WebSocket auth), and server-side
 * guards apply: path resolution (`_resolve_managed_path`), a sensitive-path
 * denylist (403), and a size cap (`_MANAGED_FILE_MAX_BYTES`, 413).
 *
 * Chat attachments use [fetchWorkspaceFile] instead: it reads through the
 * workspace route (`/api/fs/download`), which serves a file from the active
 * profile's SSH workspace when the profile has one (#1861).
 *
 * Mobile-only, backend untouched.
 */
object GatewayFileClient {
    private const val DOWNLOAD_PATH = "/api/files/download"
    private const val STREAM_PATH = "/api/files/stream"
    private const val WORKSPACE_DOWNLOAD_PATH = "/api/fs/download"

    /** Longest backend error detail shown in a failure message. */
    private const val MAX_ERROR_DETAIL_CHARS = 200

    /** Downloads are reused for this long before a fresh fetch is made. */
    private const val CACHE_REUSE_TTL_MS = 10 * 60 * 1000L

    /** Path → content-type map from the last download of that path, so cache
     * hits can still hand the viewer the right type (the header is only known
     * when the file is actually fetched). */
    private val mimeByPath = ConcurrentHashMap<String, String>()

    /**
     * Pure builder for the authenticated download URL.
     *
     * @return the full URL, or `null` if [baseUrl] is blank or [path] is not an
     * absolute (or `~/`) host path.
     */
    fun buildDownloadUrl(
        baseUrl: String,
        token: String,
        path: String,
    ): String? = buildUrl(baseUrl, token, path, DOWNLOAD_PATH)

    /**
     * Pure builder for the workspace download URL (`/api/fs/download`), which reads
     * the file from [profile]'s SSH workspace when it has one, else from the gateway
     * host (#1861). The route does not accept `?token=`: [downloadRequest] sends the
     * token as a header, and gated mode uses the session cookie.
     */
    fun buildWorkspaceDownloadUrl(
        baseUrl: String,
        path: String,
        profile: String?,
    ): String? {
        val url = buildUrl(baseUrl, token = "", path = path, endpointPath = WORKSPACE_DOWNLOAD_PATH) ?: return null
        return withProfile(url, profile)
    }

    private fun withProfile(
        url: String,
        profile: String?,
    ): String {
        val scope = profile?.takeIf { it.isNotBlank() } ?: return url
        return "$url&profile=${encodeQuery(scope)}"
    }

    /**
     * Pure builder for the authenticated media streaming URL (`/api/files/stream`).
     *
     * Supports HTTP Range requests and inline content disposition for seekable audio & video (issue #920).
     */
    fun buildStreamUrl(
        baseUrl: String,
        token: String,
        path: String,
    ): String? = buildUrl(baseUrl, token, path, STREAM_PATH)

    /**
     * Build the best URL for a gateway host file: `/api/files/stream` for seekable audio/video
     * with Range support (issue #920), and `/api/files/download` for images, documents, and other files.
     *
     * The stream URL carries [profile]: the stream route reads an SSH profile's clip from its
     * SSH machine, as Desktop's player does (#1861).
     */
    fun buildMediaUrl(
        baseUrl: String,
        token: String,
        path: String,
        profile: String? = null,
    ): String? {
        val kind =
            com.m57.hermescontrol.ui.chat
                .mediaKindForPath(path)
        val streamed =
            kind == com.m57.hermescontrol.ui.chat.MediaKind.AUDIO ||
                kind == com.m57.hermescontrol.ui.chat.MediaKind.VIDEO
        if (!streamed) return buildUrl(baseUrl, token, path, DOWNLOAD_PATH)
        return withProfile(buildUrl(baseUrl, token, path, STREAM_PATH) ?: return null, profile)
    }

    private fun buildUrl(
        baseUrl: String,
        token: String,
        path: String,
        endpointPath: String,
    ): String? {
        val trimmedBase = baseUrl.trimEnd('/')
        if (trimmedBase.isBlank()) return null
        val norm = normalizePath(path) ?: return null
        val encPath = encodeQuery(norm)
        // Gated (basic-auth) dashboards authenticate the download via the
        // session cookie in the shared CookieJar — a `?token=` query param is
        // not consulted (the WS ticket the app stores is meaningless here), so
        // don't stamp a bogus token into the URL. Loopback mode still needs it:
        // there the query token IS the auth (auth_middleware compares it to the
        // injected _SESSION_TOKEN).
        val authQuery =
            if (token.isNotBlank() && !runCatching { AuthManager.isGatedMode() }.getOrDefault(false)) {
                "&token=${encodeQuery(token)}"
            } else {
                ""
            }
        return "$trimmedBase$endpointPath?path=$encPath$authQuery"
    }

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    /**
     * Strip surrounding quotes/backticks and require an absolute path (`/...`,
     * `X:\...`/`X:/...`) or a home-relative one (`~`, `~/...`). Returns `null`
     * for other paths.
     *
     * A leading `~` is kept: the gateway expands it against the home of the
     * machine that owns the file (the gateway host or the SSH workspace). The
     * phone's own `HOME` names neither (#1861).
     */
    internal fun normalizePath(raw: String): String? {
        val trimmed =
            raw
                .trim()
                .removeSurrounding("`")
                .removeSurrounding("\"")
                .removeSurrounding("'")
        if (trimmed == "~" || trimmed.startsWith("~/")) return trimmed
        if (!trimmed.startsWith("/") &&
            !Pattern.compile("^[A-Za-z]:[/\\\\]").matcher(trimmed).find()
        ) {
            return null
        }
        return trimmed
    }

    /** Map an HTTP status to a non-success result; `null` means "let the
     * caller treat the body as a successful file." */
    internal fun classifyStatus(code: Int): GatewayFileResult? =
        when (code) {
            401 -> GatewayFileResult.Unauthorized
            403 -> GatewayFileResult.Forbidden
            404 -> GatewayFileResult.NotFound
            413 -> GatewayFileResult.TooLarge
            else -> null
        }

    /** Fetch a gateway-hosted file using the current [AuthManager] credentials,
     * streaming the response body straight to [cacheDir] so large files never
     * sit in the app heap (a ~100 MB download used to OOM: the whole body was
     * slurped into one [ByteArray] first). */
    suspend fun fetch(
        path: String,
        cacheDir: File,
    ): GatewayFileResult = fetch(path, AuthManager.getBaseUrl(), AuthManager.getToken().orEmpty(), cacheDir)

    /** Fetch a gateway-hosted file with explicit credentials (testable). */
    suspend fun fetch(
        path: String,
        baseUrl: String,
        token: String,
        cacheDir: File,
    ): GatewayFileResult =
        download(path, token, cacheDir, cacheNamespace = "") { buildDownloadUrl(baseUrl, token, path) }

    /**
     * Fetch a file the agent named in a chat with the current [AuthManager]
     * credentials and active server profile. See the explicit overload.
     */
    suspend fun fetchWorkspaceFile(
        path: String,
        cacheDir: File,
    ): GatewayFileResult =
        fetchWorkspaceFile(
            path = path,
            baseUrl = AuthManager.getBaseUrl(),
            token = AuthManager.getToken().orEmpty(),
            profile = AuthManager.activeProfileId.value,
            cacheDir = cacheDir,
        )

    /**
     * Fetch a file the agent named in a chat. The workspace route reads it where
     * the profile's tools run: its SSH machine when it has one, else the gateway
     * host (#1861), as Desktop's file save does. Only a gateway without that
     * route falls back to the managed route. A file missing on the SSH machine
     * stays "not found": the managed route reads the gateway host, which could
     * hold an unrelated file at the same path.
     */
    suspend fun fetchWorkspaceFile(
        path: String,
        baseUrl: String,
        token: String,
        profile: String?,
        cacheDir: File,
    ): GatewayFileResult {
        val namespace = "fs:${profile.orEmpty()}"
        val result =
            download(path, token, cacheDir, namespace, detectMissingRoute = true) {
                buildWorkspaceDownloadUrl(baseUrl, path, profile)
            }
        val routeMissing = result is GatewayFileResult.Failure && result.throwable is MissingRouteException
        return if (routeMissing) fetch(path, baseUrl, token, cacheDir) else result
    }

    @Volatile
    private var authenticatedClient: Pair<okhttp3.OkHttpClient, okhttp3.OkHttpClient>? = null

    /** [OkHttpProvider.base] plus the token refresher: in token mode a 401 refreshes the
     * dashboard token and retries once, as REST calls do. Rebuilt only when base changes. */
    private fun downloadClient(): okhttp3.OkHttpClient {
        val base = OkHttpProvider.base
        authenticatedClient?.takeIf { it.first === base }?.let { return it.second }
        return base
            .newBuilder()
            .authenticator(TokenRefreshAuthenticator)
            .build()
            .also { authenticatedClient = base to it }
    }

    /** The gateway has no such API route (a release older than the route). */
    private class MissingRouteException : IOException("gateway has no workspace download route")

    /** True for the 404 body of an unknown API route: `No such API endpoint: ...`
     * from the dashboard, or FastAPI's default `Not Found`. A missing file says
     * `File not found` instead. */
    internal fun isMissingRouteDetail(detail: String?): Boolean =
        detail != null && (detail == "Not Found" || detail.startsWith("No such API endpoint"))

    private suspend fun download(
        path: String,
        token: String,
        cacheDir: File,
        cacheNamespace: String,
        detectMissingRoute: Boolean = false,
        buildUrl: () -> String?,
    ): GatewayFileResult =
        withContext(Dispatchers.IO) {
            val url =
                try {
                    buildUrl()
                        ?: return@withContext GatewayFileResult.Failure(
                            IllegalArgumentException("not an absolute gateway path: $path"),
                        )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    return@withContext GatewayFileResult.Failure(e)
                }

            // Cache fast path: a recent download of this path is reused as-is, so
            // repeat opens skip the network entirely. Stale entries fall through
            // to a fresh fetch, which overwrites the cache file.
            val cacheName =
                try {
                    val key = ClientCertificates.cacheKey(url.toHttpUrl())
                    val namespace = if (cacheNamespace.isEmpty()) key else "$key|$cacheNamespace"
                    val name = cacheFileNameFor(path, namespace)
                    val fresh = File(cacheDir, name).takeIf { isFreshCacheFile(it) }
                    if (fresh != null) {
                        return@withContext GatewayFileResult.Success(
                            GatewayFile(
                                name = fileNameFromPath(path),
                                mimeType = mimeByPath[name] ?: "application/octet-stream",
                                cacheFile = fresh,
                            ),
                        )
                    }
                    name
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    return@withContext GatewayFileResult.Failure(e)
                }

            val call =
                try {
                    downloadClient().newCall(downloadRequest(url, token))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    return@withContext GatewayFileResult.Failure(e)
                }

            executeCancellable(call) { resp ->
                if (detectMissingRoute && resp.code == 404 && isMissingRouteDetail(errorDetail(peekBody(resp)))) {
                    return@executeCancellable GatewayFileResult.Failure(MissingRouteException())
                }
                classifyStatus(resp.code)?.let { return@executeCancellable it }
                if (!resp.isSuccessful) {
                    return@executeCancellable GatewayFileResult.Failure(IOException(httpFailureMessage(resp)))
                }
                val name =
                    resp.header("Content-Disposition")?.let { parseFilename(it) }
                        ?: fileNameFromPath(path)
                val mime = resp.header("Content-Type") ?: "application/octet-stream"
                val cacheFile =
                    streamBodyToCache(resp, cacheDir, cacheName)
                        ?: return@executeCancellable GatewayFileResult.Failure(
                            IOException("failed to write $name to cache"),
                        )
                mimeByPath[cacheName] = mime
                GatewayFileResult.Success(GatewayFile(name, mime, cacheFile))
            }
        }

    /** `HTTP <code>`, plus the gateway's `detail` text when the body has one
     * (for example `HTTP 503: SSH workspace is unavailable`). */
    private fun httpFailureMessage(resp: Response): String {
        val detail = errorDetail(peekBody(resp))
        return if (detail == null) "HTTP ${resp.code}" else "HTTP ${resp.code}: $detail"
    }

    private fun peekBody(resp: Response): String = runCatching { resp.peekBody(4096).string() }.getOrDefault("")

    /** The string `detail` of a FastAPI error body, shortened, or `null`. */
    internal fun errorDetail(body: String): String? {
        val element = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
        val detail = (element["detail"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        return detail
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_ERROR_DETAIL_CHARS)
            .takeIf { it.isNotEmpty() }
    }

    /** Download request. Token-mode dashboards behind an auth gate (`public_url`)
     * reject the `?token=` query on `/api/files/download` (`no_cookie`), so the
     * token also goes out as a Bearer header. Gated (cookie) mode stays
     * header-free: a Bearer there causes 401s (#470). */
    internal fun downloadRequest(
        url: String,
        token: String,
    ): Request =
        Request
            .Builder()
            .url(url)
            .apply {
                if (token.isNotBlank() && !AuthManager.isGatedMode()) header("Authorization", "Bearer $token")
            }.build()

    private suspend fun executeCancellable(
        call: Call,
        block: suspend (Response) -> GatewayFileResult,
    ): GatewayFileResult =
        coroutineScope {
            suspendCancellableCoroutine { continuation ->
                val worker =
                    launch {
                        try {
                            val result = call.await().use { response -> block(response) }
                            continuation.resume(result)
                        } catch (e: CancellationException) {
                            continuation.cancel(e)
                        } catch (e: Throwable) {
                            continuation.resume(GatewayFileResult.Failure(e))
                        }
                    }
                // #1553: cancellation must close a stalled body read, not wait for its catch block.
                continuation.invokeOnCancellation {
                    call.cancel()
                    worker.cancel()
                }
            }
        }

    /** Deterministic cache filename for a gateway path: the same path always
     * maps to the same file, so repeat opens reuse the download instead of
     * re-fetching (a random name would orphan every previous copy). */
    internal fun cacheFileNameFor(
        path: String,
        namespace: String = "",
    ): String {
        val identity = if (namespace.isEmpty()) path else "$namespace|$path"
        val key = UUID.nameUUIDFromBytes(identity.toByteArray(StandardCharsets.UTF_8)).toString().take(12)
        val safeName = fileNameFromPath(path).replace(Regex("[/\\\\]"), "_").ifBlank { "file" }
        return "$key-$safeName"
    }

    /** True when [file] is a regular file young enough to reuse (TTL). */
    internal fun isFreshCacheFile(
        file: File,
        now: Long = System.currentTimeMillis(),
    ): Boolean = file.isFile && now - file.lastModified() < CACHE_REUSE_TTL_MS

    /** Stream the response body into the deterministic [cacheName] file under
     * [cacheDir] in 64 KiB chunks (peak heap stays ~constant no matter the
     * file size), sweeping cache files older than a day first. The body is
     * written to a temp file and renamed into place only on success, so a
     * failed re-download never destroys a previously-good cache entry.
     * Cancellation-safe: the copy loop checks the calling coroutine's job,
     * and a cancelled fetch deletes the partial temp file. */
    private suspend fun streamBodyToCache(
        resp: okhttp3.Response,
        cacheDir: File,
        cacheName: String,
    ): File? {
        val body = resp.body
        val dir = cacheDir.also { it.mkdirs() }
        sweepOldCacheFiles(dir)
        val target = File(dir, cacheName)
        val tmp = File(dir, ".$cacheName.tmp-${UUID.randomUUID().toString().take(8)}")
        return try {
            body.byteStream().use { input ->
                tmp.outputStream().use { output ->
                    copyChunked(input, output)
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return null
            }
            target
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Throwable) {
            tmp.delete()
            null
        }
    }

    /** Copy [input] to [output] in 64 KiB chunks so peak heap stays constant
     * regardless of file size, aborting if the calling coroutine is cancelled
     * (used by both the download stream and save-to-document). */
    internal suspend fun copyChunked(
        input: java.io.InputStream,
        output: java.io.OutputStream,
    ) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            coroutineContext.ensureActive()
            output.write(buffer, 0, read)
        }
    }

    /** Best-effort cleanup of gateway cache files older than a day (the cache
     * dir is evictable by the OS anyway; this keeps it from growing forever). */
    private fun sweepOldCacheFiles(dir: File) {
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) file.delete()
        }
    }

    /** Best-effort filename pull from a `Content-Disposition: ...; filename="x"`
     * or `filename*=UTF-8''<pct-enc>` header. The captured value is URL-decoded
     * so `filename*=UTF-8''a%20b.png` yields `a b.png`. */
    internal fun parseFilename(header: String): String? {
        val m = FILENAME_RE.find(header) ?: return null
        val raw = m.groupValues[1].takeIf { it.isNotBlank() } ?: return null
        return runCatching { URLDecoder.decode(raw, StandardCharsets.UTF_8.name()) }.getOrDefault(raw)
    }

    private fun fileNameFromPath(path: String): String =
        path
            .split('/', '\\')
            .lastOrNull()
            ?.takeIf { it.isNotBlank() } ?: "file"

    private val FILENAME_RE = Regex("""filename\*?=(?:UTF-8'')?"?([^";]+)"?""", RegexOption.IGNORE_CASE)
}

/** A file fetched from the gateway, already streamed to disk under
 * [cacheFile] (never held in memory — see [GatewayFileClient.fetch]). */
data class GatewayFile(
    val name: String,
    val mimeType: String,
    val cacheFile: File,
)

/** Outcome of [GatewayFileClient.fetch]. */
sealed interface GatewayFileResult {
    data class Success(
        val file: GatewayFile,
    ) : GatewayFileResult

    data object NotFound : GatewayFileResult // 404 — file missing on gateway

    data object Forbidden : GatewayFileResult // 403 — sensitive path denied

    data object TooLarge : GatewayFileResult // 413 — exceeds managed-file cap

    data object Unauthorized : GatewayFileResult // 401 — bad/expired token

    data class Failure(
        val throwable: Throwable,
    ) : GatewayFileResult // network / unexpected
}
