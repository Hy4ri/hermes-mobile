package com.m57.hermescontrol.ui.pet

import com.m57.hermescontrol.data.local.PetPositionFraction

data class PetOffsetPx(
    val x: Float,
    val y: Float,
)

/**
 * Pure geometry helpers for clamping, edge-snapping, and mirroring the chat pet
 * within its available container above the composer.
 */
object PetPositionMath {
    fun defaultPosition(isRtl: Boolean): PetPositionFraction =
        PetPositionFraction(
            xFraction = if (isRtl) 0f else 1f,
            yFraction = 1f,
        )

    fun toPixels(
        fraction: PetPositionFraction,
        containerW: Float,
        containerH: Float,
        petW: Float,
        petH: Float,
        marginPx: Float,
    ): PetOffsetPx {
        val minX = marginPx
        val maxX = (containerW - petW - marginPx).coerceAtLeast(minX)
        val minY = marginPx
        val maxY = (containerH - petH - marginPx).coerceAtLeast(minY)
        val x = minX + (maxX - minX) * fraction.xFraction.coerceIn(0f, 1f)
        val y = minY + (maxY - minY) * fraction.yFraction.coerceIn(0f, 1f)
        return PetOffsetPx(x, y)
    }

    fun clamp(
        x: Float,
        y: Float,
        containerW: Float,
        containerH: Float,
        petW: Float,
        petH: Float,
        marginPx: Float,
    ): PetOffsetPx {
        val minX = marginPx
        val maxX = (containerW - petW - marginPx).coerceAtLeast(minX)
        val minY = marginPx
        val maxY = (containerH - petH - marginPx).coerceAtLeast(minY)
        return PetOffsetPx(
            x = x.coerceIn(minX, maxX),
            y = y.coerceIn(minY, maxY),
        )
    }

    fun snapToSide(
        x: Float,
        y: Float,
        containerW: Float,
        containerH: Float,
        petW: Float,
        petH: Float,
        marginPx: Float,
    ): PetPositionFraction {
        val clamped = clamp(x, y, containerW, containerH, petW, petH, marginPx)
        val centerX = clamped.x + petW / 2f
        val xFraction = if (centerX < containerW / 2f) 0f else 1f
        val minY = marginPx
        val maxY = (containerH - petH - marginPx).coerceAtLeast(minY)
        val spanY = (maxY - minY).coerceAtLeast(1f)
        val yFraction = ((clamped.y - minY) / spanY).coerceIn(0f, 1f)
        return PetPositionFraction(xFraction = xFraction, yFraction = yFraction)
    }

    /**
     * Sprite art faces left by default; mirror when the pet sits on the left half
     * of the container so it always faces inward toward the chat content.
     */
    fun shouldMirror(
        leftX: Float,
        petW: Float,
        containerW: Float,
    ): Boolean = leftX + petW / 2f < containerW / 2f
}
