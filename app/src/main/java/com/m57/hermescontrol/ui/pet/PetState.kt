package com.m57.hermescontrol.ui.pet

/**
 * Animation state for the Petdex companion.
 *
 * Wire names match `agent/pet/constants.py:PetState` and desktop `apps/desktop/src/store/pet.ts`.
 */
enum class PetState(
    val wireName: String,
) {
    IDLE("idle"),
    WAVE("wave"),
    RUN("run"),
    FAILED("failed"),
    REVIEW("review"),
    JUMP("jump"),
    WAITING("waiting"),
}

data class PetActivity(
    val busy: Boolean = false,
    val awaitingInput: Boolean = false,
    val toolRunning: Boolean = false,
    val reasoning: Boolean = false,
    val error: Boolean = false,
    val justCompleted: Boolean = false,
    val celebrate: Boolean = false,
)

/**
 * Pure Kotlin port of `agent/pet/state.py:derive_pet_state`.
 *
 * Priority (highest first):
 * error -> celebrate -> justCompleted -> awaitingInput -> toolRunning -> reasoning -> busy -> idle.
 * `awaitingInput` outranks in-flight signals because the turn is paused on the user.
 */
fun derivePetState(activity: PetActivity): PetState =
    when {
        activity.error -> PetState.FAILED
        activity.celebrate -> PetState.JUMP
        activity.justCompleted -> PetState.WAVE
        activity.awaitingInput -> PetState.WAITING
        activity.toolRunning -> PetState.RUN
        activity.reasoning -> PetState.REVIEW
        activity.busy -> PetState.RUN
        else -> PetState.IDLE
    }

/**
 * True iff there is at least one todo status and every item is `completed` or `cancelled`.
 * Mirrors `agent/pet/state.py:todos_all_done`.
 */
fun todosAllDone(statuses: Collection<String>): Boolean =
    statuses.isNotEmpty() && statuses.all { it == "completed" || it == "cancelled" }
