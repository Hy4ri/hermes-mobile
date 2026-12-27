package com.m57.hermescontrol.ui.chat.markdown

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.GatewayFileClient
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object MarkdownMediaResolver {
    private const val MEDIA_HASH_PREFIX = "#media:"

    /**
     * Unwraps `#media:<encoded>` links, `file://` URIs, or angle-bracketed host
     * paths into a normalized gateway host path, or returns `null` when [uri]
     * is an external URL, a `/api/...` route, or not a host path.
     */
    fun extractHostMediaPath(uri: String): String? {
        val cleaned = unwrapDestination(uri)
        if (cleaned.isBlank()) return null

        if (cleaned.startsWith(MEDIA_HASH_PREFIX, ignoreCase = true)) {
            val encoded = cleaned.substring(MEDIA_HASH_PREFIX.length)
            val decoded = decodePercent(encoded)
            return GatewayFileClient.normalizePath(decoded)
        }

        if (cleaned.startsWith("file://", ignoreCase = true)) {
            val decoded = decodeFileUri(cleaned) ?: return null
            return GatewayFileClient.normalizePath(decoded)
        }

        if (isGatewayApiPath(cleaned)) return null
        return GatewayFileClient.normalizePath(cleaned)
    }

    fun resolveImageUrl(uri: String): String {
        val baseUrl = runCatching { AuthManager.getBaseUrl() }.getOrDefault("")
        val token = runCatching { AuthManager.getToken() }.getOrNull().orEmpty()
        val profile = runCatching { AuthManager.activeProfileId.value }.getOrNull()
        val isGated = runCatching { AuthManager.isGatedMode() }.getOrDefault(false)
        return resolveImageUrl(
            uri = uri,
            baseUrl = baseUrl,
            token = token,
            profile = profile,
            isGatedMode = isGated,
        )
    }

    internal fun resolveImageUrl(
        uri: String,
        baseUrl: String,
        token: String,
        profile: String? = null,
        isGatedMode: Boolean = false,
    ): String {
        val cleaned = unwrapDestination(uri)
        if (cleaned.isBlank()) return uri
        if (
            cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true) ||
            cleaned.startsWith("data:image/", ignoreCase = true) ||
            cleaned.startsWith("content://", ignoreCase = true)
        ) {
            return cleaned
        }

        // Resolve relative gateway `/api/...` routes before treating leading `/`
        // as a host filesystem path; otherwise `/api/media/...` gets wrapped in
        // `/api/files/download?path=%2Fapi%2Fmedia%2F...`.
        if (baseUrl.isNotBlank() && isGatewayApiPath(cleaned)) {
            val cleanPath = if (cleaned.startsWith("/")) cleaned else "/$cleaned"
            val sep = if (cleanPath.contains("?")) "&" else "?"
            return if (token.isNotBlank() && !isGatedMode && !cleanPath.contains("token=")) {
                "${baseUrl.trimEnd('/')}$cleanPath${sep}token=$token"
            } else {
                "${baseUrl.trimEnd('/')}$cleanPath"
            }
        }

        val hostPath = extractHostMediaPath(cleaned)
        if (hostPath != null) {
            val effectiveToken = if (isGatedMode) "" else token
            val mediaUrl = GatewayFileClient.buildMediaUrl(baseUrl, effectiveToken, hostPath, profile)
            if (mediaUrl != null) return mediaUrl
        }

        return uri
    }

    private fun unwrapDestination(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.length >= 2 && trimmed.startsWith("<") && trimmed.endsWith(">")) {
            trimmed.substring(1, trimmed.length - 1).trim()
        } else {
            trimmed
        }
    }

    private fun isGatewayApiPath(value: String): Boolean =
        value.startsWith("/api/", ignoreCase = true) || value.startsWith("api/", ignoreCase = true)

    private fun decodePercent(raw: String): String =
        runCatching {
            // Preserve literal `+` in filenames; only decode `%XX` sequences.
            URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(raw)

    private fun decodeFileUri(raw: String): String? =
        runCatching {
            val parsed = URI(raw)
            val path = parsed.path ?: return null
            // Convert `/C:/foo` from file:///C:/foo into `C:/foo`.
            if (path.length >= 3 && path[0] == '/' && path[1].isLetter() && path[2] == ':') {
                path.substring(1)
            } else {
                path
            }
        }.getOrElse {
            val stripped = raw.removePrefix("file://").removePrefix("FILE://")
            decodePercent(stripped)
        }
}
