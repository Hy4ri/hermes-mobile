package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.ws.contract.InboxListParams
import com.m57.hermescontrol.data.ws.contract.InboxListResult
import com.m57.hermescontrol.data.ws.contract.InboxReadParams
import com.m57.hermescontrol.data.ws.contract.InboxReadResult
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val JSON_RPC_METHOD_NOT_FOUND = -32601

/** Transport boundary for the profile-scoped Cron Inbox (`inbox.list` / `inbox.read`, board #1145). */
interface CronInboxSource {
    suspend fun list(
        profile: String?,
        limit: Int = 50,
    ): InboxListResult

    suspend fun markRead(
        profile: String?,
        sessionId: String,
        read: Boolean,
    ): InboxReadResult
}

/**
 * Default WebSocket implementation. Uses `suppressErrorEvent = true` so probing
 * old gateways that do not register `inbox.list` fails quietly without flashing
 * a global error banner.
 */
object WsCronInboxSource : CronInboxSource {
    override suspend fun list(
        profile: String?,
        limit: Int,
    ): InboxListResult {
        if (HermesWsClient.connectionStatus.value != ConnectionStatus.CONNECTED) {
            throw HermesWsClient.HermesRpcException("WebSocket not connected")
        }
        return HermesWsClient.call(
            RpcMethods.INBOX_LIST,
            InboxListParams(profile = profile, limit = limit),
            suppressErrorEvent = true,
        )
    }

    override suspend fun markRead(
        profile: String?,
        sessionId: String,
        read: Boolean,
    ): InboxReadResult {
        if (HermesWsClient.connectionStatus.value != ConnectionStatus.CONNECTED) {
            throw HermesWsClient.HermesRpcException("WebSocket not connected")
        }
        return HermesWsClient.call(
            RpcMethods.INBOX_READ,
            InboxReadParams(profile = profile, sessionId = sessionId, read = read),
            suppressErrorEvent = true,
        )
    }
}

/** True when the backend rejected `inbox.*` as an unimplemented RPC method (old gateway). */
fun isInboxMethodUnsupported(error: Throwable): Boolean {
    if (error !is HermesWsClient.HermesRpcException) return false
    if (error.code == JSON_RPC_METHOD_NOT_FOUND) return true
    val msg = error.message.orEmpty().lowercase()
    return "method not found" in msg || "unknown method" in msg
}

/**
 * Scope-fenced snapshot of the Cron Inbox unread badge for the navigation drawer.
 *
 * Pure Kotlin (no Android or [HermesWsClient] static init) so ViewModels and
 * unit tests can update and observe it safely.
 */
data class CronInboxBadgeState(
    val scope: DataScope? = null,
    val supported: Boolean = false,
    val unreadCount: Int = 0,
) {
    fun unreadCountFor(activeScope: DataScope?): Int =
        if (supported && activeScope != null && scope == activeScope) unreadCount.coerceAtLeast(0) else 0
}

object CronInboxBadgeStore {
    private val _state = MutableStateFlow(CronInboxBadgeState())
    val state: StateFlow<CronInboxBadgeState> = _state.asStateFlow()

    fun publish(
        scope: DataScope,
        supported: Boolean,
        unreadCount: Int,
    ) {
        _state.value =
            CronInboxBadgeState(
                scope = scope,
                supported = supported,
                unreadCount = if (supported) unreadCount.coerceAtLeast(0) else 0,
            )
    }

    fun clear(scope: DataScope? = null) {
        if (scope == null || _state.value.scope != scope) {
            _state.value = CronInboxBadgeState(scope = scope)
        }
    }
}
