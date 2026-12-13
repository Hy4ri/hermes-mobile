package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.ws.contract.HermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.PromptHistoryAddParams
import com.m57.hermescontrol.data.ws.contract.PromptHistoryListParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.CancellationException

/**
 * The owner's shared typed-prompt history (`prompt.history.list` / `.add`): the same
 * `.hermes_history` the CLI, TUI and Desktop complete from, so composer suggestions
 * follow the user across surfaces. Best-effort: older gateways without the verbs
 * degrade to an empty history.
 */
class PromptHistoryRepository(
    private val caller: TypedRpcCaller = HermesRpcCaller,
) {
    suspend fun list(profile: String? = null): List<String> =
        try {
            caller.call(RpcMethods.PROMPT_HISTORY_LIST, PromptHistoryListParams(profile = profile)).entries
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }

    suspend fun add(
        text: String,
        profile: String? = null,
    ): Boolean =
        try {
            caller.call(RpcMethods.PROMPT_HISTORY_ADD, PromptHistoryAddParams(text = text, profile = profile)).ok
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
}
