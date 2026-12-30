package com.m57.hermescontrol.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLProtocolException

class ServerCertificateFailureTest {
    private val url = "https://example.test:8443/api/status".toHttpUrl()

    @Test
    fun `classifies untrusted server CA chain failures`() {
        val anchorFailure = CertPathValidatorException("Trust anchor for certification path not found.")
        val certPathFailure =
            SSLHandshakeException("Trust anchor for certification path not found.").apply {
                initCause(CertificateException(anchorFailure))
            }
        listOf(
            certPathFailure,
            SSLHandshakeException("CERTIFICATE_VERIFY_FAILED"),
            SSLHandshakeException("PKIX path building failed: unable to find valid certification path"),
            SSLException("Selected Android CA is unavailable"),
            IOException("wrapped", certPathFailure),
        ).forEach { failure ->
            assertEquals(
                failure.toString(),
                ServerCertificateFailure.UNTRUSTED_CHAIN,
                classifyServerCertificateFailure(url, failure),
            )
        }
    }

    @Test
    fun `classifies hostname mismatch and certificate validity failures separately`() {
        val expiredChain =
            SSLHandshakeException("CERTIFICATE_VERIFY_FAILED").apply {
                initCause(CertificateExpiredException("expired"))
            }
        val notYetValid =
            SSLHandshakeException("handshake failed").apply {
                initCause(CertificateNotYetValidException("not yet valid"))
            }
        listOf(
            expiredChain,
            notYetValid,
            SSLPeerUnverifiedException("Hostname example.test not verified"),
            SSLException("Hostname example.test not verified"),
            SSLException("certificate has expired"),
        ).forEach { failure ->
            assertEquals(
                failure.toString(),
                ServerCertificateFailure.VERIFICATION_FAILED,
                classifyServerCertificateFailure(url, failure),
            )
        }
    }

    @Test
    fun `excludes client certificate alerts, non-HTTPS URLs, and generic transport errors`() {
        listOf(
            SSLProtocolException("TLSV1_ALERT_CERTIFICATE_REQUIRED"),
            SSLProtocolException("SSLV3_ALERT_BAD_CERTIFICATE"),
            SSLHandshakeException("TLSV1_ALERT_UNKNOWN_CA"),
            SSLHandshakeException("Connection closed by peer"),
            SSLProtocolException("WRONG_VERSION_NUMBER"),
            SSLException("TLSV1_ALERT_ACCESS_DENIED"),
            ConnectException("Connection refused"),
            SocketTimeoutException("timeout"),
            IOException("offline"),
        ).forEach { failure ->
            assertNull(failure.toString(), classifyServerCertificateFailure(url, failure))
        }
        assertNull(
            classifyServerCertificateFailure(
                "http://example.test:9119/api/status".toHttpUrl(),
                SSLHandshakeException("CERTIFICATE_VERIFY_FAILED"),
            ),
        )
    }

    @Test
    fun `cyclic cause chain terminates cleanly`() {
        val first = IOException("first")
        val second = IOException("second", first)
        first.initCause(second)
        assertNull(classifyServerCertificateFailure(url, first))
    }
}
