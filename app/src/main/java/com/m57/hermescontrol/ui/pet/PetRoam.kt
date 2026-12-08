package com.m57.hermescontrol.ui.pet

import com.m57.hermescontrol.data.pet.PetUiInfo
import kotlin.math.abs
import kotlin.random.Random

enum class RoamDirection {
    LEFT,
    RIGHT,
}

data class RoamSpriteChoice(
    val rowNameOverride: String?,
    val mirrored: Boolean,
)

data class PetRoamState(
    val xPx: Float,
    val yPx: Float,
    val isWalking: Boolean = false,
    val direction: RoamDirection = RoamDirection.LEFT,
    val targetXPx: Float = xPx,
    val restRemainingMs: Long = 0L,
)

/**
 * Pure, deterministic state machine for optional idle roaming along the chat bottom edge.
 *
 * Rules:
 * - Walks horizontally only while [PetState.IDLE], [roamEnabled] is true,
 *   [reduceMotion] is false, and the user is not dragging the pet.
 * - Immediately freezes in place whenever any non-idle state starts.
 * - Rests 4 to 12 seconds between walks.
 * - Never leaves the provided `[minX, maxX]` x `[minY, maxY]` clamp rect.
 * - Picks directional `running-left` / `running-right` rows on Codex sheets and
 *   falls back to `running` or `run` (mirrored when walking right) on legacy sheets.
 */
object PetRoamEngine {
    const val MIN_REST_MS = 4_000L
    const val MAX_REST_MS = 12_000L
    const val WALK_SPEED_DP_PER_SEC = 48f
    const val TICK_MS = 32L
    private const val MIN_TRAVEL_FRACTION = 0.2f

    fun pickRestMs(nextRandom: () -> Float = { Random.nextFloat() }): Long {
        val r = nextRandom().coerceIn(0f, 1f)
        return MIN_REST_MS + ((MAX_REST_MS - MIN_REST_MS) * r).toLong()
    }

    fun initial(
        xPx: Float,
        yPx: Float,
        minX: Float,
        maxX: Float,
        minY: Float,
        maxY: Float,
        nextRandom: () -> Float = { Random.nextFloat() },
    ): PetRoamState {
        val clampedX = clampCoord(xPx, minX, maxX)
        val clampedY = clampCoord(yPx, minY, maxY)
        return PetRoamState(
            xPx = clampedX,
            yPx = clampedY,
            isWalking = false,
            direction = RoamDirection.LEFT,
            targetXPx = clampedX,
            restRemainingMs = pickRestMs(nextRandom),
        )
    }

    fun cancelWalk(
        xPx: Float,
        yPx: Float,
        minX: Float,
        maxX: Float,
        minY: Float,
        maxY: Float,
        nextRandom: () -> Float = { Random.nextFloat() },
    ): PetRoamState {
        val clampedX = clampCoord(xPx, minX, maxX)
        val clampedY = clampCoord(yPx, minY, maxY)
        return PetRoamState(
            xPx = clampedX,
            yPx = clampedY,
            isWalking = false,
            direction = RoamDirection.LEFT,
            targetXPx = clampedX,
            restRemainingMs = pickRestMs(nextRandom),
        )
    }

    @Suppress("LongParameterList")
    fun step(
        current: PetRoamState,
        dtMs: Long,
        petState: PetState,
        roamEnabled: Boolean,
        reduceMotion: Boolean,
        isDragging: Boolean,
        minX: Float,
        maxX: Float,
        minY: Float,
        maxY: Float,
        speedPxPerSec: Float,
        nextRandom: () -> Float = { Random.nextFloat() },
    ): PetRoamState {
        val clampedX = clampCoord(current.xPx, minX, maxX)
        val clampedY = clampCoord(current.yPx, minY, maxY)

        if (!roamEnabled || reduceMotion || isDragging || petState != PetState.IDLE) {
            return current.copy(
                xPx = clampedX,
                yPx = clampedY,
                isWalking = false,
                targetXPx = clampedX,
                restRemainingMs =
                    if (current.isWalking || current.restRemainingMs <= 0L) {
                        pickRestMs(nextRandom)
                    } else {
                        current.restRemainingMs
                    },
            )
        }

        val spanX = (maxX - minX).coerceAtLeast(0f)
        if (spanX <= 1f) {
            return current.copy(
                xPx = clampedX,
                yPx = clampedY,
                isWalking = false,
                targetXPx = clampedX,
            )
        }

        val clampedDt = dtMs.coerceAtLeast(0L)
        if (current.isWalking) {
            val targetX = clampCoord(current.targetXPx, minX, maxX)
            val delta = targetX - clampedX
            val stepPx = (speedPxPerSec.coerceAtLeast(1f) * clampedDt) / 1_000f
            return if (abs(delta) <= stepPx) {
                current.copy(
                    xPx = targetX,
                    yPx = clampedY,
                    isWalking = false,
                    targetXPx = targetX,
                    restRemainingMs = pickRestMs(nextRandom),
                )
            } else {
                val nextX = clampCoord(clampedX + if (delta > 0f) stepPx else -stepPx, minX, maxX)
                val direction = if (delta >= 0f) RoamDirection.RIGHT else RoamDirection.LEFT
                current.copy(
                    xPx = nextX,
                    yPx = clampedY,
                    isWalking = true,
                    direction = direction,
                    targetXPx = targetX,
                    restRemainingMs = 0L,
                )
            }
        }

        val remainingRest = (current.restRemainingMs - clampedDt).coerceAtLeast(0L)
        if (remainingRest > 0L) {
            return current.copy(
                xPx = clampedX,
                yPx = clampedY,
                isWalking = false,
                targetXPx = clampedX,
                restRemainingMs = remainingRest,
            )
        }

        val targetX = pickTargetX(clampedX, minX, maxX, nextRandom)
        if (abs(targetX - clampedX) <= 1f) {
            return current.copy(
                xPx = clampedX,
                yPx = clampedY,
                isWalking = false,
                targetXPx = clampedX,
                restRemainingMs = pickRestMs(nextRandom),
            )
        }
        val direction = if (targetX >= clampedX) RoamDirection.RIGHT else RoamDirection.LEFT
        return current.copy(
            xPx = clampedX,
            yPx = clampedY,
            isWalking = true,
            direction = direction,
            targetXPx = targetX,
            restRemainingMs = 0L,
        )
    }

    fun resolveWalkSprite(
        info: PetUiInfo,
        sheetHeightPx: Int,
        direction: RoamDirection,
    ): RoamSpriteChoice {
        val rows = PetSheetLayout.effectiveRows(info, sheetHeightPx)
        val directionalRow =
            when (direction) {
                RoamDirection.LEFT -> "running-left"
                RoamDirection.RIGHT -> "running-right"
            }
        if (rows.contains(directionalRow)) {
            return RoamSpriteChoice(rowNameOverride = directionalRow, mirrored = false)
        }
        val fallbackRow =
            when {
                rows.contains("running") -> "running"
                rows.contains("run") -> "run"
                else -> null
            }
        // Non-directional sprites face left by default; mirror when walking right.
        return RoamSpriteChoice(
            rowNameOverride = fallbackRow,
            mirrored = direction == RoamDirection.RIGHT,
        )
    }

    private fun pickTargetX(
        currentX: Float,
        minX: Float,
        maxX: Float,
        nextRandom: () -> Float,
    ): Float {
        val span = (maxX - minX).coerceAtLeast(0f)
        val candidate = minX + span * nextRandom().coerceIn(0f, 1f)
        val minTravel = span * MIN_TRAVEL_FRACTION
        if (abs(candidate - currentX) >= minTravel) {
            return clampCoord(candidate, minX, maxX)
        }
        // Push toward the farther edge so short hops still look intentional.
        val distToMin = currentX - minX
        val distToMax = maxX - currentX
        return if (distToMax >= distToMin) {
            clampCoord(currentX + minTravel, minX, maxX)
        } else {
            clampCoord(currentX - minTravel, minX, maxX)
        }
    }

    private fun clampCoord(
        value: Float,
        min: Float,
        max: Float,
    ): Float {
        val effectiveMax = max.coerceAtLeast(min)
        return value.coerceIn(min, effectiveMax)
    }
}
