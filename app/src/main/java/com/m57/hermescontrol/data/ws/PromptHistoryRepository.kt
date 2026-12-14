package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.ws.contract.PromptHistoryAddParams
import com.m57.hermescontrol.data.ws.contract.PromptHistoryListParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SilentHermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.CancellationException

private const val JSON_RPC_METHOD_NOT_FOUND = -32601

/**
 * The owner's shared typed-prompt history (`prompt.history.list` / `.add`): the same
 * `.hermes_history` the CLI, TUI and Desktop complete from, so composer suggestions
 * follow the user across surfaces. Best-effort: older gateways without the verbs
 * fail quietly without surfacing an RPC error banner (issue #2069) and latch
 * unsupported until the next connection/profile switch.
 */
class PromptHistoryRepository(
    private val caller: TypedRpcCaller = SilentHermesRpcCaller,
) {
    @Volatile
    private var unsupported: Boolean = false

    /** Clear the cached `-32601` latch when reconnecting or switching servers/profiles. */
    fun resetSupportState() {
        unsupported = false
    }

    /**
     * Fetch shared prompt history. Returns `null` when unavailable or unsupported so
     * reconnects on older gateways preserve locally recorded in-session entries.
     */
    suspend fun list(profile: String? = null): List<String>? {
        if (unsupported) return null
        return try {
            caller.call(RpcMethods.PROMPT_HISTORY_LIST, PromptHistoryListParams(profile = profile)).entries
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (isMethodUnsupported(e)) unsupported = true
            null
        }
    }

    suspend fun add(
        text: String,
        profile: String? = null,
    ): Boolean {
        if (unsupported) return false
        return try {
            caller.call(RpcMethods.PROMPT_HISTORY_ADD, PromptHistoryAddParams(text = text, profile = profile)).ok
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (isMethodUnsupported(e)) unsupported = true
            false
        }
    }

    private fun isMethodUnsupported(error: Throwable): Boolean {
        if (error !is HermesWsClient.HermesRpcException) return false
        if (error.code == JSON_RPC_METHOD_NOT_FOUND) return true
        val msg = error.message.orEmpty().lowercase()
        return "method not found" in msg || "unknown method" in msg
    }
}
