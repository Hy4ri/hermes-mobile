package com.m57.hermescontrol.data.remote

import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.Socket
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

class OriginCaTrustManagerTest {
    private val global = mockk<X509TrustManager>()
    private val origin = CertificateOrigin("example.test", 443)
    private val chain = arrayOf(mockk<X509Certificate>())

    private fun manager(
        bindings: Map<String, String?> = emptyMap(),
        delegate: X509TrustManager = global,
        selected: (String) -> X509TrustManager = { error("No selected trust expected") },
    ) = OriginCaTrustManager(
        delegate,
        CertificateBindings(bindings, persist = {
            _,
            _,
            ->
        }, invalidate = {}),
        origin,
        selected,
    )

    @Test
    fun `client checks and issuers delegate to global even with a selected binding`() {
        val failure = CertificateException("client rejected")
        every { global.acceptedIssuers } returns chain
        every { global.checkClientTrusted(chain, "RSA") } throws failure
        val manager = manager(mapOf(origin.storageKey to "selected"))
        assertSame(chain, manager.acceptedIssuers)
        assertSame(failure, assertThrows(CertificateException::class.java) { manager.checkClientTrusted(chain, "RSA") })
        verify(exactly = 1) { global.checkClientTrusted(chain, "RSA") }
    }

    @Test
    fun `unbound server rejection is propagated without wrapping`() {
        val failure = CertificateException("global rejected")
        every { global.checkServerTrusted(chain, "RSA") } throws failure
        assertSame(
            failure,
            assertThrows(CertificateException::class.java) { manager().checkServerTrusted(chain, "RSA") },
        )
    }

    @Test
    fun `selected failure keeps the handshake certificate boundary and direct cause without global fallback`() {
        val failure = IllegalArgumentException("invalid selected reference")
        val manager = manager(mapOf(origin.storageKey to "broken")) { throw failure }
        val rejected = assertThrows(CertificateException::class.java) { manager.checkServerTrusted(chain, "RSA") }
        assertEquals("Server chain does not satisfy selected CA", rejected.message)
        assertSame(failure, rejected.cause)
        verify(exactly = 0) { global.checkServerTrusted(any(), any()) }
    }

    @Test
    fun `hostname-aware socket and engine checks delegate to extended trust managers`() {
        val extendedGlobal = mockk<X509ExtendedTrustManager>()
        val extendedSelected = mockk<X509ExtendedTrustManager>()
        val socket = mockk<Socket>()
        val engine = mockk<SSLEngine>()
        every { extendedGlobal.checkServerTrusted(chain, "RSA", socket) } just runs
        every { extendedGlobal.checkServerTrusted(chain, "RSA", engine) } just runs
        every { extendedGlobal.checkClientTrusted(chain, "RSA", socket) } just runs
        every { extendedGlobal.checkClientTrusted(chain, "RSA", engine) } just runs
        every { extendedSelected.checkServerTrusted(chain, "RSA", socket) } just runs
        every { extendedSelected.checkServerTrusted(chain, "RSA", engine) } just runs

        val unbound = manager(delegate = extendedGlobal)
        unbound.checkServerTrusted(chain, "RSA", socket)
        unbound.checkServerTrusted(chain, "RSA", engine)
        unbound.checkClientTrusted(chain, "RSA", socket)
        unbound.checkClientTrusted(chain, "RSA", engine)

        verify(exactly = 1) { extendedGlobal.checkServerTrusted(chain, "RSA", socket) }
        verify(exactly = 1) { extendedGlobal.checkServerTrusted(chain, "RSA", engine) }
        verify(exactly = 1) { extendedGlobal.checkClientTrusted(chain, "RSA", socket) }
        verify(exactly = 1) { extendedGlobal.checkClientTrusted(chain, "RSA", engine) }
        verify(exactly = 0) { extendedGlobal.checkServerTrusted(chain, "RSA") }

        val bound = manager(mapOf(origin.storageKey to "ca-1"), delegate = extendedGlobal) { extendedSelected }
        bound.checkServerTrusted(chain, "RSA", socket)
        bound.checkServerTrusted(chain, "RSA", engine)

        verify(exactly = 1) { extendedSelected.checkServerTrusted(chain, "RSA", socket) }
        verify(exactly = 1) { extendedSelected.checkServerTrusted(chain, "RSA", engine) }
        verify(exactly = 0) { extendedSelected.checkServerTrusted(chain, "RSA") }
    }

    @Test
    fun `socket and engine checks fall back to two-arg delegate for plain trust managers`() {
        val socket = mockk<Socket>()
        val engine = mockk<SSLEngine>()
        every { global.checkServerTrusted(chain, "RSA") } just runs
        every { global.checkClientTrusted(chain, "RSA") } just runs

        val manager = manager()
        manager.checkServerTrusted(chain, "RSA", socket)
        manager.checkServerTrusted(chain, "RSA", engine)
        manager.checkClientTrusted(chain, "RSA", socket)
        manager.checkClientTrusted(chain, "RSA", engine)

        verify(exactly = 2) { global.checkServerTrusted(chain, "RSA") }
        verify(exactly = 2) { global.checkClientTrusted(chain, "RSA") }
    }
}
