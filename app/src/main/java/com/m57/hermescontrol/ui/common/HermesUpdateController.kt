package com.m57.hermescontrol.ui.common

import com.m57.hermescontrol.data.model.ActionStatusResponse
import com.m57.hermescontrol.data.model.UpdateActiveWorkUnit
import com.m57.hermescontrol.data.model.UpdateCheckResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface HermesUpdateConfirmation {
    data object Checking : HermesUpdateConfirmation

    data object CheckFailed : HermesUpdateConfirmation

    data class Checked(
        val info: UpdateCheckResponse,
        val activeWork: List<UpdateActiveWorkUnit> = emptyList(),
    ) : HermesUpdateConfirmation
}

/** Shared preflight and confirmation for System and Chat. */
class HermesUpdateController(
    private val scope: CoroutineScope,
    onFinished: ((ActionStatusResponse?) -> Unit)? = null,
) {
    val progress = ActionProgressController(scope = scope, onFinished = onFinished)

    private val _confirmation = MutableStateFlow<HermesUpdateConfirmation?>(null)
    val confirmation = _confirmation.asStateFlow()
    private var checkJob: Job? = null
    private var checkedService: HermesApiService? = null

    fun openConfirmation() {
        if (progress.state.value.visible || _confirmation.value != null) return
        _confirmation.value = HermesUpdateConfirmation.Checking
        checkJob =
            scope.launch {
                var service: HermesApiService? = null
                val result =
                    safeApiRead {
                        val api = service ?: ApiClient.hermesApi.also { service = it }
                        api.checkHermesUpdate(force = true)
                    }
                if (!isActive) return@launch
                when (result) {
                    is NetworkResult.Success -> {
                        val activeWork =
                            if (result.data.canApply) {
                                val workResult =
                                    safeApiRead {
                                        val api = service ?: ApiClient.hermesApi.also { service = it }
                                        api.getUpdateActiveWork()
                                    }
                                if (!isActive) return@launch
                                (workResult as? NetworkResult.Success)?.data?.active_work.orEmpty()
                            } else {
                                emptyList()
                            }
                        checkedService = service
                        _confirmation.value = HermesUpdateConfirmation.Checked(result.data, activeWork)
                    }

                    is NetworkResult.Failure -> {
                        checkedService = service
                        _confirmation.value = HermesUpdateConfirmation.CheckFailed
                    }
                }
            }
    }

    fun closeConfirmation() {
        checkJob?.cancel()
        checkedService = null
        _confirmation.value = null
    }

    fun applyConfirmedUpdate() {
        val checked = _confirmation.value as? HermesUpdateConfirmation.Checked ?: return
        if (!checked.info.canApply) return
        val service = checkedService ?: return
        closeConfirmation()
        progress.startHermesUpdate(confirmedService = service)
    }
}
