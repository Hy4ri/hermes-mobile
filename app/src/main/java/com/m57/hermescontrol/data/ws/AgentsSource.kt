package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.ProcessInfo
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionIdParams
import com.m57.hermescontrol.ui.chat.ChatProcessesDelegate

/**
 * Transport boundary for per-session background processes (`process.list`, board #1246).
 *
 * Uses the authority-served `process.list` RPC scoped to each profile conversation rather than the
 * process-global `agents.list` sidecar verb (which authority gateways block to preserve profile
 * isolation).
 */
interface AgentsSource {
    suspend fun listProcesses(sessionId: String): List<ProcessInfo>
}

object WsAgentsSource : AgentsSource {
    override suspend fun listProcesses(sessionId: String): List<ProcessInfo> {
        val result =
            HermesWsClient.call(
                RpcMethods.PROCESS_LIST,
                SessionIdParams(sessionId),
                suppressErrorEvent = true,
            )
        return ChatProcessesDelegate.parseProcessList(result.toAny())
    }
}

/** True when the gateway does not implement `process.list` (JSON-RPC -32601). */
internal fun isAgentsListUnsupported(error: Throwable): Boolean {
    if (error !is HermesWsClient.HermesRpcException) return false
    if (error.code == -32601) return true
    val msg = error.message.orEmpty()
    return msg.contains("Method not found", ignoreCase = true) ||
        msg.contains("Unknown method", ignoreCase = true)
}
