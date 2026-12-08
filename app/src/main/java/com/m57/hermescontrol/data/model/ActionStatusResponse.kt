package com.m57.hermescontrol.data.model

import kotlinx.serialization.Serializable

@Serializable
data class ActionStatusResponse(
    val exit_code: Int? = null,
    val lines: List<String>? = null,
    val name: String? = null,
    val pid: Int? = null,
    val running: Boolean? = null,
    val action_id: String? = null,
    val receipt: UpdateReceiptSummary? = null,
    /** hermes-update only: true while waiting on in-flight work before pausing. */
    val waiting_for_idle: Boolean? = null,
    /** hermes-update only: true before checkout/package mutation begins. */
    val can_cancel: Boolean? = null,
    /** hermes-update only: true after cancel won the pre-commit gate while unwinding. */
    val cancelling: Boolean? = null,
    /** hermes-update only: true when the finished run ended via cancellation. */
    val cancelled: Boolean? = null,
    /** hermes-update only: remaining seconds reported in the current wait window. */
    val wait_remaining_s: Double? = null,
    /** hermes-update only: structured active work holding the pause. */
    val active_work: List<UpdateActiveWorkUnit>? = null,
)
