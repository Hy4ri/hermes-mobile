package com.m57.hermescontrol.ui.pet

import com.m57.hermescontrol.data.pet.PetUiInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PetRoamTest {
    private val minX = 12f
    private val maxX = 412f
    private val minY = 12f
    private val maxY = 700f
    private val speedPxPerSec = 100f

    private fun initialState(
        x: Float = maxX,
        y: Float = maxY,
        restMs: Long = 5_000L,
    ) = PetRoamState(
        xPx = x,
        yPx = y,
        isWalking = false,
        direction = RoamDirection.LEFT,
        targetXPx = x,
        restRemainingMs = restMs,
    )

    @Test
    fun walksOnlyDuringIdleAndRestsBetween4And12Seconds() {
        var state = initialState(x = maxX, restMs = 4_000L)
        // Still resting at 3.9s
        state =
            PetRoamEngine.step(
                current = state,
                dtMs = 3_900L,
                petState = PetState.IDLE,
                roamEnabled = true,
                reduceMotion = false,
                isDragging = false,
                minX = minX,
                maxX = maxX,
                minY = minY,
                maxY = maxY,
                speedPxPerSec = speedPxPerSec,
                nextRandom = { 0f },
            )
        assertFalse(state.isWalking)
        assertEquals(maxX, state.xPx, 0.01f)

        // Rest expires -> starts walking left toward minX (random=0 -> minX)
        state =
            PetRoamEngine.step(
                current = state,
                dtMs = 100L,
                petState = PetState.IDLE,
                roamEnabled = true,
                reduceMotion = false,
                isDragging = false,
                minX = minX,
                maxX = maxX,
                minY = minY,
                maxY = maxY,
                speedPxPerSec = speedPxPerSec,
                nextRandom = { 0f },
            )
        assertTrue(state.isWalking)
        assertEquals(RoamDirection.LEFT, state.direction)
        assertEquals(minX, state.targetXPx, 0.01f)

        // Advance 1s at 100px/s -> moves 100px left
        state =
            PetRoamEngine.step(
                current = state,
                dtMs = 1_000L,
                petState = PetState.IDLE,
                roamEnabled = true,
                reduceMotion = false,
                isDragging = false,
                minX = minX,
                maxX = maxX,
                minY = minY,
                maxY = maxY,
                speedPxPerSec = speedPxPerSec,
                nextRandom = { 0.5f },
            )
        assertTrue(state.isWalking)
        assertEquals(maxX - 100f, state.xPx, 0.01f)

        // Advance 5s -> arrives at minX and enters rest between 4s and 12s
        state =
            PetRoamEngine.step(
                current = state,
                dtMs = 5_000L,
                petState = PetState.IDLE,
                roamEnabled = true,
                reduceMotion = false,
                isDragging = false,
                minX = minX,
                maxX = maxX,
                minY = minY,
                maxY = maxY,
                speedPxPerSec = speedPxPerSec,
                nextRandom = { 0.5f },
            )
        assertFalse(state.isWalking)
        assertEquals(minX, state.xPx, 0.01f)
        assertTrue(
            "Rest ${state.restRemainingMs}ms must be within 4..12s",
            state.restRemainingMs in PetRoamEngine.MIN_REST_MS..PetRoamEngine.MAX_REST_MS,
        )
    }

    @Test
    fun stopsAndHoldsImmediatelyWhenNonIdleStateStarts() {
        var state =
            PetRoamState(
                xPx = 250f,
                yPx = maxY,
                isWalking = true,
                direction = RoamDirection.LEFT,
                targetXPx = minX,
                restRemainingMs = 0L,
            )

        for (nonIdle in listOf(
            PetState.RUN,
            PetState.REVIEW,
            PetState.WAITING,
            PetState.WAVE,
            PetState.JUMP,
            PetState.FAILED,
        )) {
            val halted =
                PetRoamEngine.step(
                    current = state,
                    dtMs = 500L,
                    petState = nonIdle,
                    roamEnabled = true,
                    reduceMotion = false,
                    isDragging = false,
                    minX = minX,
                    maxX = maxX,
                    minY = minY,
                    maxY = maxY,
                    speedPxPerSec = speedPxPerSec,
                    nextRandom = { 0.5f },
                )
            assertFalse("Must stop walking on $nonIdle", halted.isWalking)
            assertEquals("Must hold X position on $nonIdle", 250f, halted.xPx, 0.01f)
        }
    }

    @Test
    fun staysStillWhenReduceMotionEnabledOrRoamDisabled() {
        val walking =
            PetRoamState(
                xPx = 200f,
                yPx = maxY,
                isWalking = true,
                direction = RoamDirection.RIGHT,
                targetXPx = maxX,
                restRemainingMs = 0L,
            )

        val reduced =
            PetRoamEngine.step(
                current = walking,
                dtMs = 1_000L,
                petState = PetState.IDLE,
                roamEnabled = true,
                reduceMotion = true,
                isDragging = false,
                minX = minX,
                maxX = maxX,
                minY = minY,
                maxY = maxY,
                speedPxPerSec = speedPxPerSec,
                nextRandom = { 0.5f },
            )
        assertFalse(reduced.isWalking)
        assertEquals(200f, reduced.xPx, 0.01f)

        val disabled =
            PetRoamEngine.step(
                current = walking,
                dtMs = 1_000L,
                petState = PetState.IDLE,
                roamEnabled = false,
                reduceMotion = false,
                isDragging = false,
                minX = minX,
                maxX = maxX,
                minY = minY,
                maxY = maxY,
                speedPxPerSec = speedPxPerSec,
                nextRandom = { 0.5f },
            )
        assertFalse(disabled.isWalking)
        assertEquals(200f, disabled.xPx, 0.01f)
    }

    @Test
    fun userDragCancelsWalkAndClampsWithinBounds() {
        val walking =
            PetRoamState(
                xPx = 200f,
                yPx = maxY,
                isWalking = true,
                direction = RoamDirection.RIGHT,
                targetXPx = maxX,
                restRemainingMs = 0L,
            )

        val cancelled =
            PetRoamEngine.cancelWalk(
                xPx = 999f,
                yPx = 999f,
                minX = minX,
                maxX = maxX,
                minY = minY,
                maxY = maxY,
                nextRandom = { 0.25f },
            )
        assertFalse(cancelled.isWalking)
        assertEquals(maxX, cancelled.xPx, 0.01f)
        assertEquals(maxY, cancelled.yPx, 0.01f)
        assertTrue(cancelled.restRemainingMs in PetRoamEngine.MIN_REST_MS..PetRoamEngine.MAX_REST_MS)

        // Also never leaves clamp rect during normal stepping
        var state = walking.copy(xPx = -50f, targetXPx = 900f)
        repeat(20) {
            state =
                PetRoamEngine.step(
                    current = state,
                    dtMs = 500L,
                    petState = PetState.IDLE,
                    roamEnabled = true,
                    reduceMotion = false,
                    isDragging = false,
                    minX = minX,
                    maxX = maxX,
                    minY = minY,
                    maxY = maxY,
                    speedPxPerSec = speedPxPerSec,
                    nextRandom = { 1f },
                )
            assertTrue("x=${state.xPx} out of [$minX, $maxX]", state.xPx in minX..maxX)
            assertTrue("y=${state.yPx} out of [$minY, $maxY]", state.yPx in minY..maxY)
        }
    }

    @Test
    fun picksDirectionalRowsOnCodexSheetAndFallsBackToRunOnLegacySheet() {
        val codexInfo =
            PetUiInfo(
                enabled = true,
                slug = "boba",
                stateRows = PetSheetLayout.CODEX_STATE_ROWS,
                frameW = 192,
                frameH = 208,
            )
        val codexLeft =
            PetRoamEngine.resolveWalkSprite(
                codexInfo,
                sheetHeightPx = 9 * 208,
                direction = RoamDirection.LEFT,
            )
        assertEquals("running-left", codexLeft.rowNameOverride)
        assertFalse(codexLeft.mirrored)

        val codexRight =
            PetRoamEngine.resolveWalkSprite(
                codexInfo,
                sheetHeightPx = 9 * 208,
                direction = RoamDirection.RIGHT,
            )
        assertEquals("running-right", codexRight.rowNameOverride)
        assertFalse(codexRight.mirrored)

        val legacyInfo =
            PetUiInfo(
                enabled = true,
                slug = "classic",
                stateRows = PetSheetLayout.LEGACY_STATE_ROWS,
                frameW = 192,
                frameH = 208,
            )
        val legacyLeft =
            PetRoamEngine.resolveWalkSprite(
                legacyInfo,
                sheetHeightPx = 8 * 208,
                direction = RoamDirection.LEFT,
            )
        assertEquals("run", legacyLeft.rowNameOverride)
        assertFalse(legacyLeft.mirrored)

        val legacyRight =
            PetRoamEngine.resolveWalkSprite(
                legacyInfo,
                sheetHeightPx = 8 * 208,
                direction = RoamDirection.RIGHT,
            )
        assertEquals("run", legacyRight.rowNameOverride)
        assertTrue(legacyRight.mirrored)

        // Sheet with "running" but without directional variants
        val runningOnlyInfo =
            PetUiInfo(
                enabled = true,
                slug = "runner",
                stateRows = listOf("idle", "running", "failed"),
                frameW = 192,
                frameH = 208,
            )
        val runnerRight =
            PetRoamEngine.resolveWalkSprite(
                runningOnlyInfo,
                sheetHeightPx = 3 * 208,
                direction = RoamDirection.RIGHT,
            )
        assertEquals("running", runnerRight.rowNameOverride)
        assertTrue(runnerRight.mirrored)
    }
}
