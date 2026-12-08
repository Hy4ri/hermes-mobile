package com.m57.hermescontrol.notification.push

import kotlinx.serialization.json.Json
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic and validation primitives matching upstream
 * `hermes-mobile-app-connector/push/privacy.py` and `push/pairing.py`.
 */
internal object ConnectorPreviewCrypto {
    private const val SEALED_VERSION = 1
    private const val NONCE_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
    private const val PREVIEW_KEY_BYTES = 32
    private const val AAD_PREFIX = "hermes-preview-v1:"
    private val LOOPBACK_HOSTS = setOf("127.0.0.1", "localhost", "::1", "[::1]")
    private val INSTALL_KEY_REGEX = Regex("^[A-Za-z0-9_-]{32,256}$")
    private val secureRandom = SecureRandom()

    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Generates a 43-character URL-safe install key matching Python `secrets.token_urlsafe(32)`. */
    fun generateInstallKey(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun isValidInstallKey(key: String): Boolean = INSTALL_KEY_REGEX.matches(key)

    /**
     * Validates a push relay URL according to upstream `pairing.py` rules:
     * - `https://` required (`http://` allowed only for localhost/loopback)
     * - no userinfo, query string, fragment, or control characters
     * - valid port (1..65535) if specified
     *
     * Returns the normalized URL (trailing slash trimmed) or `null` if invalid.
     */
    fun normalizeRelayUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }) return null
        if ('?' in trimmed || '#' in trimmed) return null
        val uri =
            try {
                URI(trimmed)
            } catch (_: Exception) {
                return null
            }
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.rawUserInfo != null) return null
        if (uri.port != -1 && uri.port !in 1..65535) return null
        val schemeAllowed =
            when (scheme) {
                "https" -> true
                "http" -> host in LOOPBACK_HOSTS
                else -> false
            }
        if (!schemeAllowed) return null
        return trimmed
    }

    /**
     * Decrypts a v1 AES-256-GCM sealed preview envelope using the paired profile's
     * 32-byte `preview_key` and AAD `hermes-preview-v1:<install_id>`.
     *
     * Fails closed (returns `null`) on version mismatch, bad key length, authentication
     * tag failure, or malformed JSON.
     */
    fun decryptSealedPreview(
        sealed: ConnectorSealedBox,
        previewKeyBase64: String,
        installId: String,
    ): SealedConnectorPreview? {
        if (sealed.v != SEALED_VERSION || sealed.data.isBlank() || installId.isBlank()) return null
        val keyBytes =
            try {
                Base64.getDecoder().decode(previewKeyBase64)
            } catch (_: IllegalArgumentException) {
                return null
            }
        if (keyBytes.size != PREVIEW_KEY_BYTES) return null

        val raw =
            try {
                Base64.getDecoder().decode(sealed.data)
            } catch (_: IllegalArgumentException) {
                return null
            }
        if (raw.size <= NONCE_BYTES + GCM_TAG_BYTES) return null

        val nonce = raw.copyOfRange(0, NONCE_BYTES)
        val ciphertext = raw.copyOfRange(NONCE_BYTES, raw.size)
        val aad = (AAD_PREFIX + installId).toByteArray(Charsets.UTF_8)

        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, nonce),
            )
            cipher.updateAAD(aad)
            val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            json.decodeFromString(SealedConnectorPreview.serializer(), plaintext)
        } catch (_: Exception) {
            null
        }
    }
}
