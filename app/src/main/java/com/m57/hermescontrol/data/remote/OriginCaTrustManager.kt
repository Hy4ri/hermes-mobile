package com.m57.hermescontrol.data.remote

import java.net.Socket
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/** The socket supplies the real destination host and port, including redirect destinations. */
internal class OriginCaTrustManager(
    private val global: X509TrustManager,
    private val bindings: CertificateBindings,
    private val origin: CertificateOrigin,
    private val selected: (String) -> X509TrustManager,
) : X509ExtendedTrustManager() {
    override fun getAcceptedIssuers(): Array<X509Certificate> = global.acceptedIssuers

    override fun checkClientTrusted(
        chain: Array<X509Certificate>,
        authType: String,
    ) = global.checkClientTrusted(chain, authType)

    override fun checkClientTrusted(
        chain: Array<X509Certificate>,
        authType: String,
        socket: Socket?,
    ) {
        if (global is X509ExtendedTrustManager) {
            global.checkClientTrusted(chain, authType, socket)
        } else {
            global.checkClientTrusted(chain, authType)
        }
    }

    override fun checkClientTrusted(
        chain: Array<X509Certificate>,
        authType: String,
        engine: SSLEngine?,
    ) {
        if (global is X509ExtendedTrustManager) {
            global.checkClientTrusted(chain, authType, engine)
        } else {
            global.checkClientTrusted(chain, authType)
        }
    }

    override fun checkServerTrusted(
        chain: Array<X509Certificate>,
        authType: String,
    ) = verifyServer { it.checkServerTrusted(chain, authType) }

    override fun checkServerTrusted(
        chain: Array<X509Certificate>,
        authType: String,
        socket: Socket?,
    ) = verifyServer { tm ->
        if (tm is X509ExtendedTrustManager) {
            tm.checkServerTrusted(chain, authType, socket)
        } else {
            tm.checkServerTrusted(chain, authType)
        }
    }

    override fun checkServerTrusted(
        chain: Array<X509Certificate>,
        authType: String,
        engine: SSLEngine?,
    ) = verifyServer { tm ->
        if (tm is X509ExtendedTrustManager) {
            tm.checkServerTrusted(chain, authType, engine)
        } else {
            tm.checkServerTrusted(chain, authType)
        }
    }

    private fun verifyServer(verify: (X509TrustManager) -> Unit) {
        try {
            bindings.checkedBinding(origin) { present, reference ->
                if (!present) {
                    verify(global)
                } else {
                    try {
                        // #1518: selected() first intersects installed anchors with the active source policy.
                        // Two independently successful path validations would not establish this intersection.
                        verify(selected(requireNotNull(reference)))
                    } catch (e: Exception) {
                        throw CertificateException("Server chain does not satisfy selected CA", e)
                    }
                }
            }
        } catch (e: CertificateException) {
            throw e
        }
    }
}
