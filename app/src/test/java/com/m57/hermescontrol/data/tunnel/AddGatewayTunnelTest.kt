package com.m57.hermescontrol.data.tunnel

import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress

class AddGatewayTunnelTest {
    @After
    fun tearDown() {
        SshTunnelRouting.configure(null, 0)
        SshTunnelRouting.activate(null)
    }

    @Test
    fun `candidate tunnel routing is isolated from singleton SshTunnelRouting`() {
        SshTunnelRouting.configure("active.example.com", 9119)
        SshTunnelRouting.activate(SshTunnelRoute("active.example.com", 9119, 10001))

        val candidate = AddGatewayTunnel()
        candidate.routing.configure("candidate.example.com", 9119)
        candidate.routing.activate(SshTunnelRoute("candidate.example.com", 9119, 10002))

        // Active singleton routing is untouched.
        assertEquals(10001, SshTunnelRouting.current()?.localPort)
        assertTrue(SshTunnelRouting.covers("active.example.com", 9119))

        // Candidate routing has its own route.
        assertEquals(10002, candidate.routing.current()?.localPort)
        assertTrue(candidate.routing.covers("candidate.example.com", 9119))

        // Resetting candidate does not affect active singleton routing.
        candidate.reset()
        assertNull(candidate.routing.current())
        assertEquals(SshTunnelState.Disabled, candidate.state.value)
        assertNull(candidate.activeOrigin.value)
        assertEquals(10001, SshTunnelRouting.current()?.localPort)
        assertTrue(SshTunnelRouting.covers("active.example.com", 9119))
    }

    @Test
    fun `configure attaches candidate routing components instead of singleton`() {
        val candidate = AddGatewayTunnel()
        val client = candidate.configure(OkHttpClient.Builder().addInterceptor(SshTunnelInterceptor)).build()

        assertSame(candidate.routing.dns, client.dns)
        assertSame(candidate.routing.socketFactory, client.socketFactory)
        assertSame(candidate.routing.proxySelector, client.proxySelector)
        assertTrue(client.interceptors.contains(candidate.routing.interceptor))
        assertFalse(client.interceptors.contains(SshTunnelInterceptor))

        assertNotSame(SshTunnelDns, client.dns)
        assertNotSame(SshTunnelSocketFactory, client.socketFactory)
        assertNotSame(SshTunnelProxySelector, client.proxySelector)
    }

    @Test(expected = IOException::class)
    fun `candidate routing fails closed when desired destination is not yet covered`() {
        val candidate = AddGatewayTunnel()
        candidate.routing.configure("candidate.example.com", 9119)
        candidate.routing.remap(InetSocketAddress.createUnresolved("candidate.example.com", 9119))
    }
}
