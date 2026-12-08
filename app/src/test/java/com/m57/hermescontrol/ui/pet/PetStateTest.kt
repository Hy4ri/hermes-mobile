package com.m57.hermescontrol.ui.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PetStateTest {
    @Test
    fun derivePetStateRespectsExactPriorityOrder() {
        // idle when nothing is set
        assertEquals(PetState.IDLE, derivePetState(PetActivity()))

        // busy -> RUN
        assertEquals(PetState.RUN, derivePetState(PetActivity(busy = true)))

        // reasoning beats busy
        assertEquals(PetState.REVIEW, derivePetState(PetActivity(busy = true, reasoning = true)))

        // toolRunning beats reasoning and busy
        assertEquals(
            PetState.RUN,
            derivePetState(PetActivity(busy = true, reasoning = true, toolRunning = true)),
        )

        // awaitingInput beats toolRunning, reasoning, and busy
        assertEquals(
            PetState.WAITING,
            derivePetState(
                PetActivity(
                    busy = true,
                    reasoning = true,
                    toolRunning = true,
                    awaitingInput = true,
                ),
            ),
        )

        // justCompleted beats awaitingInput
        assertEquals(
            PetState.WAVE,
            derivePetState(
                PetActivity(
                    busy = true,
                    toolRunning = true,
                    awaitingInput = true,
                    justCompleted = true,
                ),
            ),
        )

        // celebrate beats justCompleted and awaitingInput
        assertEquals(
            PetState.JUMP,
            derivePetState(
                PetActivity(
                    awaitingInput = true,
                    justCompleted = true,
                    celebrate = true,
                ),
            ),
        )

        // error beats everything
        assertEquals(
            PetState.FAILED,
            derivePetState(
                PetActivity(
                    busy = true,
                    reasoning = true,
                    toolRunning = true,
                    awaitingInput = true,
                    justCompleted = true,
                    celebrate = true,
                    error = true,
                ),
            ),
        )
    }

    @Test
    fun todosAllDoneRequiresAtLeastOneAndAllCompletedOrCancelled() {
        assertFalse(todosAllDone(emptyList()))
        assertFalse(todosAllDone(listOf("completed", "in_progress")))
        assertFalse(todosAllDone(listOf("pending")))
        assertTrue(todosAllDone(listOf("completed")))
        assertTrue(todosAllDone(listOf("completed", "cancelled")))
    }
}
