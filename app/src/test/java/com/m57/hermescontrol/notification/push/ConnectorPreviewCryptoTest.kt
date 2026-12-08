package com.m57.hermescontrol.notification.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class ConnectorPreviewCryptoTest {
    private fun seal(
        plaintextJson: String,
        keyBytes: ByteArray,
        installId: String,
    ): ConnectorSealedBox {
        val nonce = ByteArray(12) { (it + 1).toByte() }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD("hermes-preview-v1:$installId".toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))
        val combined = nonce + ciphertext
        return ConnectorSealedBox(v = 1, data = Base64.getEncoder().encodeToString(combined))
    }

    @Test
    fun decryptsValidV1SealedPreviewMatchingUpstreamContract() {
        val installKey = ConnectorPreviewCrypto.generateInstallKey()
        assertTrue(ConnectorPreviewCrypto.isValidInstallKey(installKey))
        val installId = ConnectorPreviewCrypto.sha256Hex(installKey)
        val previewKeyBytes = ByteArray(32) { (it * 3 + 7).toByte() }
        val previewKeyB64 = Base64.getEncoder().encodeToString(previewKeyBytes)

        val payload =
            """{"title":"Hermes","subtitle":"default","body":"Build passed!","thread_id":"t1","hermes":{"profile":"default","session_id":"sess_42","kind":"reply"},"issued_at":1700000000}"""
        val box = seal(payload, previewKeyBytes, installId)

        val decrypted = ConnectorPreviewCrypto.decryptSealedPreview(box, previewKeyB64, installId)
        assertNotNull(decrypted)
        assertEquals("Hermes", decrypted!!.title)
        assertEquals("Build passed!", decrypted.body)
        assertEquals("default", decrypted.hermes.profile)
        assertEquals("sess_42", decrypted.hermes.sessionId)
        assertEquals("reply", decrypted.hermes.kind)
    }

    @Test
    fun failsClosedOnWrongKeyWrongInstallIdTamperOrBadVersion() {
        val installId = ConnectorPreviewCrypto.sha256Hex("k".repeat(43))
        val keyBytes = ByteArray(32) { 0x11 }
        val wrongKeyB64 = Base64.getEncoder().encodeToString(ByteArray(32) { 0x22 })
        val validKeyB64 = Base64.getEncoder().encodeToString(keyBytes)

        val box = seal("""{"title":"T","body":"B","hermes":{"session_id":"s1"}}""", keyBytes, installId)

        assertNull(ConnectorPreviewCrypto.decryptSealedPreview(box, wrongKeyB64, installId))
        assertNull(ConnectorPreviewCrypto.decryptSealedPreview(box, validKeyB64, "other-install-id"))
        assertNull(ConnectorPreviewCrypto.decryptSealedPreview(box.copy(v = 2), validKeyB64, installId))

        val tampered =
            Base64.getDecoder().decode(box.data).also {
                it[it.lastIndex] =
                    (it[it.lastIndex].toInt() xor 0xFF).toByte()
            }
        assertNull(
            ConnectorPreviewCrypto.decryptSealedPreview(
                ConnectorSealedBox(v = 1, data = Base64.getEncoder().encodeToString(tampered)),
                validKeyB64,
                installId,
            ),
        )
    }

    @Test
    fun relayUrlValidationMatchesUpstreamRules() {
        assertEquals("https://push.example.com", ConnectorPreviewCrypto.normalizeRelayUrl("https://push.example.com/"))
        assertEquals("http://127.0.0.1:8787", ConnectorPreviewCrypto.normalizeRelayUrl("http://127.0.0.1:8787/"))
        assertEquals("http://localhost:8787", ConnectorPreviewCrypto.normalizeRelayUrl("http://localhost:8787"))

        assertNull(ConnectorPreviewCrypto.normalizeRelayUrl("http://push.example.com"))
        assertNull(ConnectorPreviewCrypto.normalizeRelayUrl("https://user:pass@push.example.com"))
        assertNull(ConnectorPreviewCrypto.normalizeRelayUrl("https://push.example.com?foo=bar"))
        assertNull(ConnectorPreviewCrypto.normalizeRelayUrl("https://push.example.com#frag"))
        assertNull(ConnectorPreviewCrypto.normalizeRelayUrl("https://push.example.com/a b"))
        assertFalse(ConnectorPreviewCrypto.isValidInstallKey("too-short"))
    }
}
