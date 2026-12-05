package com.m57.hermescontrol.data.tunnel

import android.content.Context
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.Closeable

/**
 * Isolated SSH tunnel controller for the Add Gateway flow.
 *
 * Uses its own [SshTunnelRoutingInstance] and [SshTunnelManagerInstance] so probing
 * or configuring a candidate gateway never disrupts or closes sockets on the
 * active [SshTunnelController] / [SshTunnelManager] singleton.
 */
internal class AddGatewayTunnel(
    context: Context? = null,
    knownHostsProvider: () -> KnownHostsFile? = { SshTunnelManager.currentKnownHosts() },
) : SshTunnelHost,
    Closeable {
    companion object {
        private const val SETTLE_TIMEOUT_MS = 20_000L
    }

    internal val routing = SshTunnelRoutingInstance()
    internal val manager = SshTunnelManagerInstance(routing, knownHostsProvider, context)

    override val state: StateFlow<SshTunnelState> get() = manager.state
    override val activeOrigin: StateFlow<String?> get() = manager.activeOrigin

    /** Starts, restarts, or stops the candidate tunnel so it matches [baseUrl]. */
    override fun applyForBaseUrl(baseUrl: String?) {
        val parsed = baseUrl?.trim()?.toHttpUrlOrNull()
        if (parsed == null) {
            manager.apply(null)
            return
        }
        val origin = tunnelOrigin(parsed)
        val config = SshTunnelController.configFor(baseUrl)
        if (config == null) {
            manager.apply(null)
            return
        }
        manager.apply(SshTunnelManagerInstance.Target(origin, parsed.host, parsed.port, config))
    }

    /**
     * [applyForBaseUrl], then waits for the first settled state so a caller can
     * probe the candidate dashboard in the same breath.
     */
    suspend fun prepareForBaseUrl(
        baseUrl: String?,
        timeoutMs: Long = SETTLE_TIMEOUT_MS,
    ): SshTunnelState {
        applyForBaseUrl(baseUrl)
        val current = state.value
        if (current is SshTunnelState.Connected || current is SshTunnelState.Disabled) return current
        return withTimeoutOrNull(timeoutMs) {
            state.first { it !is SshTunnelState.Connecting }
        } ?: state.value
    }

    /** Configures a candidate [OkHttpClient.Builder] to route through this isolated tunnel. */
    fun configure(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        builder.interceptors().remove(SshTunnelInterceptor)
        return routing.configureOkHttp(builder.connectionPool(ConnectionPool()))
    }

    override fun acceptPendingHostKey(
        host: String,
        keyType: String,
        fingerprint: String,
    ) {
        manager.acceptPendingHostKey(host, keyType, fingerprint)
    }

    override fun forgetHostKey(
        host: String,
        port: Int,
    ) {
        manager.forgetHostKey(host, port)
    }

    /** Stops the candidate tunnel and clears its routing without affecting the active gateway. */
    fun reset() {
        manager.stop()
    }

    override fun close() {
        reset()
    }
}
