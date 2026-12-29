package com.m57.hermescontrol.ui.chat.orb.welcome

import com.m57.hermescontrol.ui.chat.orb.ORB_SIZE
import com.m57.hermescontrol.ui.chat.orb.OrbDot
import com.m57.hermescontrol.ui.chat.orb.OrbFrame
import com.m57.hermescontrol.ui.chat.orb.OrbLine
import com.m57.hermescontrol.ui.chat.orb.hash
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Orbs with few dots break into more grains than they have, or there would be nothing to see. */
private const val MIN_GRAINS = 420

/** Share of the time between the first grains leaving and the last. */
private const val STAGGER = 0.4

/**
 * The orb falling apart: whole at 0, gone at 1. It starts at the bottom, where the message was sent from,
 * and every grain flies outwards on its own curve, rising, shrinking and fading. Backwards, it assembles.
 */
internal fun OrbFrame.dust(progress: Double): OrbFrame {
    if (progress <= 0) return this
    if (progress >= 1 || dots.isEmpty()) return OrbFrame(emptyList())
    val copies = (MIN_GRAINS + dots.size - 1) / dots.size
    val grains = ArrayList<OrbDot>(dots.size * copies)
    dots.forEachIndexed { i, dot ->
        val start = STAGGER * (1 - dot.y / ORB_SIZE).coerceIn(0.0, 1.0)
        val gone = ((progress - start) / (1 - STAGGER)).coerceIn(0.0, 1.0)
        if (gone == 0.0) {
            grains += dot
            return@forEachIndexed
        }
        repeat(copies) { copy ->
            val a = hash(i * 0.37, copy + 1.3)
            val b = hash(i * 0.71, copy + 4.9)
            val away = atan2(dot.y - ORB_SIZE / 2, dot.x - ORB_SIZE / 2) + (a - 0.5) * PI * 0.8 + (b - 0.5) * 2 * gone
            val reach = (1 - (1 - gone).pow(2)) * (2 + 9 * b)
            grains +=
                OrbDot(
                    x = dot.x + cos(away) * reach,
                    y = dot.y + sin(away) * reach - 3 * gone * gone,
                    z = dot.z,
                    r = dot.r * (1 - 0.7 * gone),
                    white = dot.white * (1 - gone),
                    alpha = dot.alpha * (1 - gone).pow(1.4),
                )
        }
    }
    val threads = (1 - progress * 5).coerceAtLeast(0.0)
    return OrbFrame(grains, lines.map { OrbLine(it.x1, it.y1, it.x2, it.y2, it.white, it.alpha * threads, it.width) })
}
