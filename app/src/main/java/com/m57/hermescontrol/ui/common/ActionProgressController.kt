package com.m57.hermescontrol.ui.common

import com.m57.hermescontrol.data.model.ActionStatusResponse
import com.m57.hermescontrol.data.model.UpdateReceiptResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.remote.safeApiRead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Lifecycle of a backend action tracked through [ActionProgressController]. */
enum class ActionProgressPhase {
    /** The trigger request is in flight (dialog shown, nothing to poll yet). */
    STARTING,

    /** The action is running; the controller is polling its status log. */
    RUNNING,

    /** The action exited with code 0. */
    SUCCEEDED,

    /** The action exited non-zero, the trigger was rejected, or tracking was lost. */
    FAILED,

    /** Tracking ended without evidence of the update's outcome. */
    UNKNOWN,
}

/**
 * UI state backing [ActionProgressDialog]. Driven exclusively by
 * [ActionProgressController]; screens read it via `controller.state`.
 */
data class ActionProgressState(
    val visible: Boolean = false,
    val phase: ActionProgressPhase = ActionProgressPhase.STARTING,
    val actionName: String? = null,
    val lines: List<String> = emptyList(),
    val exitCode: Int? = null,
    val error: String? = null,
    /**
     * Correlated receipt lines shown after the log tail once the action finishes.
     */
    val trailingLines: List<String> = emptyList(),
)

/**
 * Reusable tracker for backend actions spawned through the action API.
 *
 * The backend pattern is: the trigger POST (`/api/.../action`) returns
 * immediately with `{ok, name, ...}` and the work runs in the background;
 * `GET /api/actions/{name}/status?lines=N` exposes a live log tail
 * (`{running, exit_code, lines}`). This controller opens the dialog, polls
 * the status every [pollIntervalMs] while it runs, and settles on
 * [ActionProgressPhase.SUCCEEDED] / [ActionProgressPhase.FAILED] when the
 * action exits. [onFinished] fires once with the final status so the host
 * can refresh whatever the action mutated.
 *
 * Cancel-safe: [dismiss] and [open]/[markStarted] re-entry cancel the poll
 * job, and the host's [CoroutineScope] (e.g. `viewModelScope`) stops the
 * loop when the screen leaves composition. The backend action itself keeps
 * running — dismissing only stops tracking it.
 *
 * Host a dialog with [ActionProgressDialog] off [state].
 */
class ActionProgressController(
    private val scope: CoroutineScope,
    private val pollIntervalMs: Long = 1_500L,
    private val onFinished: ((ActionStatusResponse?) -> Unit)? = null,
) {
    private val _state = MutableStateFlow(ActionProgressState())
    val state: StateFlow<ActionProgressState> = _state.asStateFlow()

    private var pollJob: Job? = null
    private var triggerJob: Job? = null

    /** Show the dialog (starting phase) before firing the trigger request. */
    fun open() {
        triggerJob?.cancel()
        pollJob?.cancel()
        _state.value = ActionProgressState(visible = true)
    }

    /** A trigger HTTP response is not proof of admission or completion. */
    internal fun startHermesUpdate(confirmedService: HermesApiService? = null) {
        open()
        triggerJob =
            scope.launch {
                if (confirmedService != null && runCatching { ApiClient.hermesApi }.getOrNull() !== confirmedService) {
                    fail("The connection changed. Check for updates again.")
                    return@launch
                }
                var service = confirmedService
                val result =
                    safeApiCall {
                        val api = service ?: ApiClient.hermesApi.also { service = it }
                        api.updateHermes()
                    }
                if (!isActive) return@launch
                when (result) {
                    is NetworkResult.Success -> {
                        val response = result.data
                        val name = response.name
                        when {
                            response.ok == false -> {
                                val guidance =
                                    listOfNotNull(
                                        response.message,
                                        response.update_command?.takeUnless { response.message?.contains(it) == true },
                                    ).filter { it.isNotBlank() }
                                        .joinToString("\n")
                                fail(guidance.ifBlank { response.error ?: "The backend refused the update" })
                            }

                            response.ok == true && name == HERMES_UPDATE -> {
                                pollAction(name, response.action_id?.takeIf { it.isNotBlank() }, service)
                            }

                            else -> {
                                fail("The backend did not identify the update action")
                            }
                        }
                    }

                    is NetworkResult.Failure -> {
                        if (result.error is NetworkError.Connection) {
                            _state.update { it.copy(phase = ActionProgressPhase.UNKNOWN, error = result.error.message) }
                        } else {
                            fail("Failed to start update: ${result.error.message}")
                        }
                    }
                }
            }
    }

    /**
     * Trigger accepted; start polling the named action's status log.
     *
     * @param actionName action name returned by the trigger response.
     * @param actionId run identifier, if the backend supports update correlation.
     */
    fun markStarted(
        actionName: String,
        actionId: String? = null,
    ) = pollAction(actionName, actionId, null)

    private fun pollAction(
        actionName: String,
        actionId: String?,
        service: HermesApiService?,
    ) {
        pollJob?.cancel()
        _state.update {
            it.copy(
                phase = ActionProgressPhase.RUNNING,
                actionName = actionName,
                lines = emptyList(),
                exitCode = null,
                error = null,
                trailingLines = emptyList(),
            )
        }
        pollJob =
            scope.launch {
                val isUpdate = actionName == HERMES_UPDATE
                val missLimit = if (isUpdate) MAX_UPDATE_MISSES else MAX_CONSECUTIVE_FAILURES
                var consecutiveMisses = 0
                while (isActive) {
                    delay(pollIntervalMs)
                    val result =
                        safeApiRead {
                            (service ?: ApiClient.hermesApi).getActionStatus(
                                actionName,
                                actionId = actionId,
                            )
                        }
                    if (!isActive) break
                    val rawStatus = (result as? NetworkResult.Success)?.data
                    val status =
                        when {
                            actionId != null -> {
                                rawStatus?.forUpdateRun(actionId)
                            }

                            // Older Agents have no IDs. Keep their status-only behavior when
                            // they have an actual exit code, but don't use an unscoped receipt.
                            isUpdate -> {
                                rawStatus
                                    ?.takeIf { it.running == true || it.exit_code != null }
                                    ?.copy(receipt = null)
                            }

                            else -> {
                                rawStatus
                            }
                        }
                    if (status == null) {
                        if (++consecutiveMisses >= missLimit) {
                            val error = (result as? NetworkResult.Failure)?.error?.message
                            _state.update {
                                it.copy(
                                    phase = if (isUpdate) ActionProgressPhase.UNKNOWN else ActionProgressPhase.FAILED,
                                    error = error,
                                )
                            }
                            break
                        }
                        continue
                    }

                    consecutiveMisses = 0
                    val done = status.running != true
                    val receipt = status.receipt.takeIf { done }
                    val succeeded = receipt?.let { it.outcome == "success" } ?: (status.exit_code == 0)
                    _state.update {
                        it.copy(
                            lines = status.lines ?: it.lines,
                            exitCode = status.exit_code,
                            phase =
                                when {
                                    !done -> ActionProgressPhase.RUNNING
                                    succeeded -> ActionProgressPhase.SUCCEEDED
                                    else -> ActionProgressPhase.FAILED
                                },
                            trailingLines =
                                if (receipt == null) {
                                    emptyList()
                                } else {
                                    formatUpdateReceiptLines(UpdateReceiptResponse(summary = receipt))
                                },
                        )
                    }
                    if (done) {
                        onFinished?.invoke(status)
                        break
                    }
                }
            }
    }

    /** Trigger was rejected — surface the error in the dialog. */
    fun fail(error: String) {
        pollJob?.cancel()
        _state.update { it.copy(phase = ActionProgressPhase.FAILED, error = error) }
    }

    /** Stop tracking and hide the dialog. Safe mid-run (action keeps going). */
    fun dismiss() {
        triggerJob?.cancel()
        pollJob?.cancel()
        _state.value = ActionProgressState()
    }

    companion object {
        private const val HERMES_UPDATE = "hermes-update"
        private const val MAX_CONSECUTIVE_FAILURES = 5
        private const val MAX_UPDATE_MISSES = 20
    }
}

/**
 * The action_id query does not scope the whole response. Validate the
 * receipt and process evidence separately so neither may certify another run.
 */
private fun ActionStatusResponse.forUpdateRun(expectedId: String): ActionStatusResponse? {
    val sameRun = action_id == expectedId
    val finalReceipt =
        receipt?.takeIf {
            it.actionId == expectedId && !it.finishedAt.isNullOrBlank() &&
                !it.outcome.isNullOrBlank() && it.outcome != "running"
        }
    if (sameRun && running == true) return copy(receipt = null)
    if (finalReceipt != null) {
        return copy(
            action_id = expectedId,
            running = false,
            lines = lines.takeIf { sameRun },
            exit_code = exit_code.takeIf { sameRun },
            receipt = finalReceipt,
        )
    }
    return if (sameRun && running == false && exit_code != null) copy(receipt = null) else null
}
