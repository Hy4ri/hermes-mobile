package com.m57.hermescontrol.data.remote

import okhttp3.HttpUrl
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.util.Collections
import java.util.IdentityHashMap
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

internal enum class ServerCertificateFailure {
    /** Untrusted certificate chain or missing CA anchor (may be resolved by trusting user CAs). */
    UNTRUSTED_CHAIN,

    /** Hostname mismatch or certificate validity failure (not resolved by trusting user CAs). */
    VERIFICATION_FAILED,
}

// Hostname or certificate validity failures that trusting user-installed CAs will not resolve.
private val verificationFailureMessage =
    Regex(
        "(?:Hostname .+ not verified|" +
            "No subject alternative|" +
            "certificate (?:has expired|is not yet valid))",
        RegexOption.IGNORE_CASE,
    )

// Server-side chain verification failures seen from Conscrypt/BoringSSL and custom Android CA lookup.
private val untrustedChainMessage =
    Regex(
        "(?:CERTIFICATE_VERIFY_FAILED|" +
            "Trust anchor for certification path not found|" +
            "Selected Android CA is unavailable|" +
            "PKIX path (?:building|validation) failed|" +
            "unable to find valid certification path|" +
            "certificate verify failed)",
        RegexOption.IGNORE_CASE,
    )

/**
 * Classifies HTTPS failures that stem from server certificate verification, excluding client-certificate
 * TLS alerts and generic transport/reachability errors.
 */
internal fun classifyServerCertificateFailure(
    url: HttpUrl,
    failure: Throwable,
): ServerCertificateFailure? {
    if (!url.isHttps) return null
    if (isClientCertificateAuthenticationFailure(url, failure)) return null
    val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var cause: Throwable? = failure
    var matchedUntrustedChain = false
    while (cause != null && seen.add(cause)) {
        if (cause is SSLPeerUnverifiedException ||
            cause is CertificateExpiredException ||
            cause is CertificateNotYetValidException
        ) {
            return ServerCertificateFailure.VERIFICATION_FAILED
        }
        val msg = cause.message.orEmpty()
        if ((cause is SSLException || cause is CertificateException) &&
            verificationFailureMessage.containsMatchIn(msg)
        ) {
            return ServerCertificateFailure.VERIFICATION_FAILED
        }
        if (cause is CertPathValidatorException || cause is CertificateException) {
            matchedUntrustedChain = true
        } else if (cause is SSLException && untrustedChainMessage.containsMatchIn(msg)) {
            matchedUntrustedChain = true
        }
        cause = cause.cause
    }
    return if (matchedUntrustedChain) ServerCertificateFailure.UNTRUSTED_CHAIN else null
}
