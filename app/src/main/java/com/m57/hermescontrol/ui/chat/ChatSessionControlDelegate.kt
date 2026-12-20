package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionControlArgs
import com.m57.hermescontrol.data.ws.contract.SessionControlParams
import com.m57.hermescontrol.data.ws.contract.SessionControlReadParams
import com.m57.hermescontrol.data.ws.contract.SessionControlSnapshot
import com.m57.hermescontrol.data.ws.contract.SilentHermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** UI state for live session goal, loop, and heartbeat controls (#1247). */
data class SessionControlUiState(
    val snapshot: SessionControlSnapshot? = null,
    val isLoading: Boolean = false,
    val pendingAction: String? = null,
    val error: String? = null,
    val notice: String? = null,
    val unsupported: Boolean = false,
) {
    val hasActiveControl: Boolean
        get() = snapshot?.hasAny == true
}

/**
 * Session-scoped delegate managing `session.control.read`, `session.control`, and live
 * `session.control.update` push snapshots for the active chat (#1247).
 *
 * Uses generation fencing on session switch and an event-version counter so an in-flight
 * `session.control.read` never overwrites a newer `session.control.update` push.
 */
class ChatSessionControlDelegate(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val runtimeSessionId: () -> String?,
    private val rpcCaller: TypedRpcCaller = SilentHermesRpcCaller,
    private val onGoalResumeDispatch: ((message: String, goalResumeToken: String?) -> Unit)? = null,
) {
    companion object {
        private const val JSON_RPC_METHOD_NOT_FOUND = -32601
    }

    private val _state = MutableStateFlow(SessionControlUiState())
    val state: StateFlow<SessionControlUiState> = _state.asStateFlow()

    @Volatile
    private var generation = 0L

    @Volatile
    private var eventVersion = 0L

    private var hydrateJob: Job? = null
    private var actionJob: Job? = null

    fun reset() {
        generation++
        eventVersion = 0L
        hydrateJob?.cancel()
        hydrateJob = null
        actionJob?.cancel()
        actionJob = null
        _state.value = SessionControlUiState()
    }

    fun applyUpdate(snapshot: SessionControlSnapshot) {
        eventVersion++
        _state.update { current ->
            current.copy(
                snapshot = snapshot,
                isLoading = false,
                error = null,
                unsupported = false,
            )
        }
    }

    fun hydrate(
        sessionId: String? = runtimeSessionId(),
        background: Boolean = false,
    ) {
        val targetSession = sessionId?.trim()
        if (targetSession.isNullOrEmpty()) return
        if (background && _state.value.unsupported) return

        val gen = generation
        val startEventVersion = eventVersion
        hydrateJob?.cancel()
        if (!background) {
            _state.update { it.copy(isLoading = true, error = null) }
        }
        hydrateJob =
            scope.launch(ioDispatcher) {
                try {
                    val result =
                        rpcCaller.call(
                            RpcMethods.SESSION_CONTROL_READ,
                            SessionControlReadParams(sessionId = targetSession),
                        )
                    if (gen != generation) return@launch
                    if (eventVersion != startEventVersion) {
                        _state.update { it.copy(isLoading = false) }
                        return@launch
                    }
                    _state.update { current ->
                        current.copy(
                            snapshot = result.control,
                            isLoading = false,
                            error = null,
                            unsupported = false,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HermesWsClient.HermesRpcException) {
                    if (gen != generation) return@launch
                    if (e.code == JSON_RPC_METHOD_NOT_FOUND) {
                        _state.update { it.copy(isLoading = false, unsupported = true, error = null) }
                    } else if (!background) {
                        _state.update {
                            it.copy(
                                isLoading = false,
                                error = e.message?.takeIf(String::isNotBlank) ?: "Failed to load session controls",
                            )
                        }
                    } else {
                        _state.update { it.copy(isLoading = false) }
                    }
                } catch (e: Exception) {
                    if (gen != generation) return@launch
                    if (!background) {
                        _state.update {
                            it.copy(
                                isLoading = false,
                                error = e.message?.takeIf(String::isNotBlank) ?: "Failed to load session controls",
                            )
                        }
                    } else {
                        _state.update { it.copy(isLoading = false) }
                    }
                }
            }
    }

    fun refreshAfterTurn(sessionId: String? = runtimeSessionId()) {
        if (_state.value.unsupported) return
        hydrate(sessionId = sessionId, background = true)
    }

    fun runAction(
        action: String,
        args: SessionControlArgs? = null,
    ) {
        val targetSession = runtimeSessionId()?.trim()
        if (targetSession.isNullOrEmpty()) return
        if (_state.value.pendingAction != null) return

        val gen = generation
        actionJob?.cancel()
        _state.update { it.copy(pendingAction = action, error = null, notice = null) }
        actionJob =
            scope.launch(ioDispatcher) {
                try {
                    val result =
                        rpcCaller.call(
                            RpcMethods.SESSION_CONTROL,
                            SessionControlParams(
                                sessionId = targetSession,
                                action = action,
                                args = args,
                            ),
                        )
                    if (gen != generation) return@launch
                    eventVersion++
                    _state.update { current ->
                        current.copy(
                            snapshot = result.control,
                            isLoading = false,
                            pendingAction = null,
                            error = null,
                            notice = result.dispatch.primaryMessage(),
                            unsupported = false,
                        )
                    }
                    // On `goal.resume`, forward `dispatch.message` with the returned `goal_resume`
                    // token so turn count and progress are preserved instead of resetting (v1.0.8 #173484).
                    val resumeMessage =
                        result.dispatch.message
                            ?.trim()
                            ?.takeIf(String::isNotEmpty)
                    if (action == com.m57.hermescontrol.data.ws.contract.SessionControlAction.GOAL_RESUME &&
                        resumeMessage != null
                    ) {
                        onGoalResumeDispatch?.invoke(resumeMessage, result.goalResume)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HermesWsClient.HermesRpcException) {
                    if (gen != generation) return@launch
                    if (e.code == JSON_RPC_METHOD_NOT_FOUND) {
                        _state.update { it.copy(pendingAction = null, unsupported = true, error = null) }
                    } else {
                        _state.update {
                            it.copy(
                                pendingAction = null,
                                error = e.message?.takeIf(String::isNotBlank) ?: "Action failed",
                            )
                        }
                    }
                } catch (e: Exception) {
                    if (gen != generation) return@launch
                    _state.update {
                        it.copy(
                            pendingAction = null,
                            error = e.message?.takeIf(String::isNotBlank) ?: "Action failed",
                        )
                    }
                }
            }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    fun dismissNotice() {
        _state.update { it.copy(notice = null) }
    }
}
