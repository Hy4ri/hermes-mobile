package com.m57.hermescontrol.ui.chat.orb

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Thinking Orbs by Jakub Antalik, https://github.com/Jakubantalik/thinking-orbs
 * MIT licence, assets/licenses/thinking-orbs-MIT.txt.
 *
 * Kotlin port of the engine. The inline tuning (size 20) is the one beside the live line, and
 * OrbGeometryTest compares every dot of it with the reference values the project publishes. The large
 * tuning fills the welcome screen: the same math with the engine's own fine density. Coordinates stay in
 * the inline square for both.
 */

/** Side of the square every coordinate below lives in. */
internal const val ORB_SIZE = 20.0

private const val TAU = 2 * PI
private const val CENTER = ORB_SIZE / 2
private val RADIUS_SCALE = (ORB_SIZE / 300).pow(0.6)

/** Dots of the large tuning, a touch heavier than the original so they hold on a phone. */
private const val LARGE = 1.25 * ORB_SIZE / 300

/** [white] is how far the ink fades towards the page: 0 is full ink. */
internal class OrbDot(
    val x: Double,
    val y: Double,
    val z: Double,
    val r: Double,
    val white: Double,
    val alpha: Double = 1.0,
)

internal class OrbLine(
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
    val white: Double,
    val alpha: Double,
    val width: Double,
)

/** One instant. Dots keep the same order from frame to frame, so one orb can turn into another. */
internal class OrbFrame(
    val dots: List<OrbDot>,
    val lines: List<OrbLine> = emptyList(),
) {
    /** What to draw: lines first, then dots from far to near, without what nobody could see. */
    fun visible() = OrbFrame(dots.filter { it.alpha >= 0.02 }.sortedBy { it.z }, lines.filter { it.alpha >= 0.02 })
}

/** [from] on its way to [to]: dots travel to their new places, and the ones left over fade in or out. */
internal fun blend(
    from: OrbFrame,
    to: OrbFrame,
    progress: Double,
): OrbFrame {
    val a = from.dots
    val b = to.dots
    val dots =
        List(max(a.size, b.size)) { i ->
            val p = a[i % a.size]
            val q = b[i % b.size]
            OrbDot(
                x = lerp(p.x, q.x, progress),
                y = lerp(p.y, q.y, progress),
                z = lerp(p.z, q.z, progress),
                r = lerp(p.r, q.r, progress),
                white = lerp(p.white, q.white, progress),
                alpha = lerp(if (i < a.size) p.alpha else 0.0, if (i < b.size) q.alpha else 0.0, progress),
            )
        }
    return OrbFrame(dots, from.lines.map { it.faded(1 - progress) } + to.lines.map { it.faded(progress) })
}

private fun OrbLine.faded(by: Double) = OrbLine(x1, y1, x2, y2, white, alpha * by, width)

internal enum class Orb(
    val speed: Double,
    val frame: (Double) -> OrbFrame,
    val largeSpeed: Double,
    val large: (Double) -> OrbFrame,
) {
    /** A ring slowly changing shape. */
    Breathing(3.78, {
        band(it, segments = 15, lanes = 8, ghosts = 0, radius = 1.7842, depth = 2.7574, wobble = 0.565, faceOn = true)
    }, 2.0, {
        band(
            it,
            segments = 56,
            lanes = 11,
            ghosts = 0,
            radius = 1.0516,
            depth = 1.6252,
            wobble = 0.368,
            faceOn = true,
            scale = LARGE,
        )
    }),

    /** A scan sweeping a globe. */
    Searching(
        2.665,
        { globe(it) },
        1.3,
        { globe(it, rings = 17, density = 44, near = 0.6, depth = 1.7, scale = LARGE) },
    ),

    /** Bands that scramble and click back into place. */
    Solving(1.95, {
        puzzle(it)
    }, 1.2, { puzzle(it, rings = 15, density = 40, near = 0.6, depth = 1.7, active = 0.3, scale = LARGE) }),

    /** A sash with a wave running along it. */
    Composing(3.12, {
        band(it, segments = 20, lanes = 10, ghosts = 8, radius = 1.1803, depth = 1.8241, wobble = 1.0, faceOn = false)
    }, 1.5, {
        band(
            it,
            segments = 56,
            lanes = 11,
            ghosts = 60,
            radius = 0.935,
            depth = 1.445,
            wobble = 1.0,
            faceOn = false,
            scale = LARGE,
        )
    }),

    /** A wave rolling through the rings. */
    Listening(3.998, { wave(it) }, 2.4, { wave(it, rings = 15, density = 40, near = 0.6, depth = 1.7, scale = LARGE) }),

    /** Three strands plaiting. */
    Weaving(2.75, { braid(it) }, 1.1, { braid(it, count = 52, ghosts = 150, near = 1.2, depth = 1.8, scale = LARGE) }),

    /** Nodes and the signals between them. */
    Connecting(6.63, { web(it) }, 2.1, { web(it, count = 41, signals = 7, near = 1.33, depth = 1.71, scale = LARGE) }),

    /** Particles on tilted orbits. */
    Working(3.9, {
        orbits(it)
    }, 1.3, { orbits(it, count = 12, trail = 40, ghost = 0.9, near = 1.2, depth = 1.6, scale = LARGE) }),

    /** An outline turning from circle to triangle to square. */
    Shaping(2.08, { morph(it) }, 1.5, { morph(it, count = 84, thickness = 0.0052) }),
}

private class Point(
    val x: Double,
    val y: Double,
    val z: Double,
) {
    operator fun times(k: Double) = Point(x * k, y * k, z * k)

    fun unit(): Point = this * (1 / max(1e-6, sqrt(x * x + y * y + z * z)))
}

/** Spin, tilt and flat projection. */
private class Projection(
    yaw: Double,
    tilt: Double,
    private val scale: Double = 1.0,
) {
    private val sinTilt = sin(tilt)
    private val cosTilt = cos(tilt)
    private val sinYaw = sin(yaw)
    private val cosYaw = cos(yaw)

    fun of(p: Point): Point {
        val x = p.x * cosYaw + p.z * sinYaw
        val z = -p.x * sinYaw + p.z * cosYaw
        return Point(CENTER + x * scale, CENTER - (p.y * cosTilt - z * sinTilt) * scale, p.y * sinTilt + z * cosTilt)
    }
}

private fun dot(
    p: Point,
    r: Double,
    white: Double,
    alpha: Double = 1.0,
    scale: Double = RADIUS_SCALE,
) = OrbDot(p.x, p.y, p.z, max(if (scale == RADIUS_SCALE) 0.3 else 0.02, r * scale), white, alpha)

private fun frac(x: Double) = x - floor(x)

internal fun hash(
    a: Double,
    b: Double,
) = frac(sin(a * 12.9898 + b * 78.233) * 43758.5453)

private fun noise(
    x: Double,
    y: Double,
): Double {
    val xi = floor(x)
    val yi = floor(y)
    val fx = smooth(x - xi)
    val fy = smooth(y - yi)
    val a = hash(xi, yi)
    val b = hash(xi + 1, yi)
    val c = hash(xi, yi + 1)
    val d = hash(xi + 1, yi + 1)
    return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy
}

internal fun smooth(x: Double) = x * x * (3 - 2 * x)

private fun lerp(
    a: Double,
    b: Double,
    f: Double,
) = a + (b - a) * f

/** Evenly spread directions on a sphere. */
private fun spread(
    i: Int,
    n: Int,
): Point {
    val y = 1 - 2 * (i + 0.5) / n
    val ring = sqrt(1 - y * y)
    val a = i * PI * (3 - sqrt(5.0))
    return Point(ring * cos(a), y, ring * sin(a))
}

/** The faint sphere behind some orbs. */
private fun ghosts(
    n: Int,
    radius: Double,
    view: Projection,
    scale: Double,
): List<OrbDot> =
    List(n) { i ->
        val p = view.of(spread(i, n) * radius)
        dot(p, 0.8, 0.78, 0.1 + 0.22 * (p.z / radius + 1) / 2, scale)
    }

/** Visits a latitude and longitude field: ring index, then a point of the unit sphere. */
private inline fun lattice(
    rings: Int,
    density: Int,
    visit: (Int, Double, Point) -> Unit,
) {
    for (ring in 0..rings) {
        val lat = -PI / 2 + ring.toDouble() / rings * PI
        val count = max(1, (abs(cos(lat)) * density).roundToInt())
        for (j in 0 until count) {
            val lon = j.toDouble() / count * TAU
            visit(ring, lon, Point(cos(lat) * cos(lon), sin(lat), cos(lat) * sin(lon)))
        }
    }
}

private fun globe(
    t: Double,
    rings: Int = 6,
    density: Int = 14,
    near: Double = 1.05,
    depth: Double = 2.975,
    scale: Double = RADIUS_SCALE,
): OrbFrame {
    val spin = 0.5
    val view = Projection(t * spin, 0.4 + 0.06 * sin(t * 0.35), CENTER * 0.82)
    val scan = t * (spin + (1.7 - spin) * 4.335)
    val dots = mutableListOf<OrbDot>()
    lattice(rings, density) { _, lon, point ->
        val p = view.of(point)
        val close = (p.z + 1) / 2
        val away = lon + t * spin - scan
        val d = atan2(sin(away), cos(away))
        val boost = exp(-(d * d) / 0.18) * max(0.0, p.z)
        dots += dot(p, near + depth * close + boost, 0.62 - 0.54 * close, 0.45 + 0.55 * min(1.0, boost), scale)
    }
    return OrbFrame(dots)
}

private class Turn(
    val axis: Int,
    val from: Double,
    val angle: Double,
)

private const val TURN_SECONDS = 0.42
private const val REST_SECONDS = 1.2
private val TURNS =
    List(14) { i ->
        Turn(
            axis = min(2, floor(hash(i.toDouble(), 2.3) * 3).toInt()),
            from = -1.0 + 0.5 * min(3.0, floor(hash(i.toDouble(), 5.9) * 4)),
            angle = if (hash(i.toDouble(), 7.7) < 0.5) PI / 2 else -PI / 2,
        )
    }

/** How far each turn has gone: they run in order, then back in reverse, then rest. */
private fun turnAmounts(t: Double): Pair<DoubleArray, Int> {
    val n = TURNS.size
    val amounts = DoubleArray(n)
    val at = t % (2 * n * TURN_SECONDS + REST_SECONDS)
    if (at >= 2 * n * TURN_SECONDS) return amounts to -1
    val slot = floor(at / TURN_SECONDS).toInt()
    val eased = 1 - (1 - min(1.0, (at - slot * TURN_SECONDS) / TURN_SECONDS / 0.7)).pow(3)
    val active = if (slot < n) slot else 2 * n - 1 - slot
    amounts.fill(1.0, 0, active)
    amounts[active] = if (slot < n) eased else 1 - eased
    return amounts to active
}

private fun puzzle(
    t: Double,
    rings: Int = 4,
    density: Int = 12,
    near: Double = 1.14,
    depth: Double = 3.23,
    active: Double = 0.57,
    scale: Double = RADIUS_SCALE,
): OrbFrame {
    val view = Projection(t * 0.55, 0.35 + 0.1 * sin(t * 0.9), CENTER * 0.82)
    val (amounts, current) = turnAmounts(t)
    val dots = mutableListOf<OrbDot>()
    lattice(rings, density) { _, _, start ->
        var (x, y, z) = Triple(start.x, start.y, start.z)
        var turning = false
        TURNS.forEachIndexed { i, turn ->
            if (amounts[i] <= 0) return@forEachIndexed
            val coord =
                if (turn.axis == 0) {
                    x
                } else if (turn.axis == 1) {
                    y
                } else {
                    z
                }
            if (coord < turn.from || coord >= turn.from + 0.5) return@forEachIndexed
            if (i == current) turning = true
            val c = cos(turn.angle * amounts[i])
            val s = sin(turn.angle * amounts[i])
            when (turn.axis) {
                0 -> y = (y * c - z * s).also { z = y * s + z * c }
                1 -> x = (x * c + z * s).also { z = -x * s + z * c }
                else -> x = (x * c - y * s).also { y = x * s + y * c }
            }
        }
        val p = view.of(Point(x, y, z))
        val close = (p.z + 1) / 2
        dots +=
            dot(
                p,
                near + depth * close + if (turning) active else 0.0,
                0.62 - 0.54 * close - if (turning) 0.14 else 0.0,
                scale = scale,
            )
    }
    return OrbFrame(dots)
}

private fun wave(
    t: Double,
    rings: Int = 5,
    density: Int = 13,
    near: Double = 0.96,
    depth: Double = 2.72,
    scale: Double = RADIUS_SCALE,
): OrbFrame {
    val radius = CENTER * 0.874
    val view = Projection(t * 0.18, 0.38)
    val dots = mutableListOf<OrbDot>()
    lattice(rings, density) { ring, _, point ->
        val w = 0.62 * sin(t * 2.1 - ring * 0.52) + 0.38 * sin(t * 1.27 + ring * 0.83)
        val p = view.of(point * (radius * (0.88 + 0.105 * w)))
        val close = (p.z / radius + 1) / 2
        val crest = max(0.0, w)
        dots += dot(p, (near + depth * close) * (1 + 0.4 * crest), 0.66 - 0.56 * close - 0.1 * crest, scale = scale)
    }
    return OrbFrame(dots)
}

/** Parallel strands around a circle. Face on, the wave moves the radius; otherwise it bends the band. */
private fun band(
    t: Double,
    segments: Int,
    lanes: Int,
    ghosts: Int,
    radius: Double,
    depth: Double,
    wobble: Double,
    faceOn: Boolean,
    scale: Double = RADIUS_SCALE,
): OrbFrame {
    val outer = CENTER * 0.78
    val cameraTilt = 0.3
    val view = Projection(0.0, cameraTilt)
    val tilt = if (faceOn) -cameraTilt else 0.55
    val base = if (faceOn) outer / (1 + 0.85 * 0.23 * wobble) else outer
    val middle = (lanes - 1) / 2.0
    val dots = ghosts(ghosts, outer, view, scale).toMutableList()
    for (lane in 0 until lanes) {
        val shift = (lane - middle) * 0.075
        val edge = abs(lane - middle) / max(1.0, middle)
        for (k in 0 until segments) {
            val a = k.toDouble() / segments * TAU
            val bend = (0.16 * sin(a * 3 - t * 1.7 + lane * 0.22) + 0.07 * sin(a * 5 + t * 1.1)) * wobble
            val off = if (faceOn) shift else shift + bend
            val on = Point(cos(a), cos(tilt) * sin(a) - sin(tilt) * off, sin(tilt) * sin(a) + cos(tilt) * off)
            val p = view.of(on.unit() * (base * if (faceOn) 1 + bend else 1.0))
            val near = (p.z / outer + 1) / 2
            dots +=
                dot(
                    p,
                    (radius + depth * near) * (1 - 0.25 * edge),
                    0.52 - 0.44 * near + 0.18 * edge,
                    0.4 + 0.6 * near,
                    scale,
                )
        }
    }
    return OrbFrame(dots)
}

private fun braid(
    t: Double,
    count: Int = 6,
    ghosts: Int = 17,
    near: Double = 1.632,
    depth: Double = 2.448,
    scale: Double = RADIUS_SCALE,
): OrbFrame {
    val radius = CENTER * 0.76
    val view = Projection(t * 0.4, 0.3)
    val dots = ghosts(ghosts, radius, view, scale).toMutableList()
    repeat(3) { strand ->
        val phase = strand / 3.0 * TAU
        repeat(count) { i ->
            val u = (frac(i.toDouble() / count + t * 0.045) * 2 - 1) * 0.96
            val a = u * PI * 3 + phase
            val weave = 1 + 0.075 * sin(u * PI * 6 + phase * 2 + t * 0.8)
            val ring = sqrt(max(0.0, 1 - u * u)) * radius * weave
            val p = view.of(Point(cos(a) * ring, u * radius * weave, sin(a) * ring))
            val close = (p.z / radius + 1) / 2
            val fade = min(1.0, (1 - abs(u)) / 0.1)
            dots += dot(p, near + depth * close, 0.55 - 0.45 * close, fade * (0.45 + 0.55 * close), scale)
        }
    }
    return OrbFrame(dots)
}

private fun web(
    t: Double,
    count: Int = 8,
    signals: Int = 1,
    near: Double = 2.128,
    depth: Double = 2.736,
    scale: Double = RADIUS_SCALE,
): OrbFrame {
    val reach = 0.72
    val view = Projection(t * 0.12, 0.32, CENTER * 0.8)
    val nodes =
        List(count) { i ->
            val d = spread(i, count)
            Point(
                d.x + 0.6 * (noise(i * 0.31 + 9, t * 0.24) - 0.5),
                d.y + 0.6 * (noise(i * 0.53 + 27, t * 0.21) - 0.5),
                d.z + 0.6 * (noise(i * 0.77 + 55, t * 0.27) - 0.5),
            ).unit()
        }
    val placed = nodes.map(view::of)
    val lines = mutableListOf<OrbLine>()
    for (i in 0 until count) {
        for (j in i + 1 until count) {
            val (a, b) = nodes[i] to nodes[j]
            val apart = sqrt((a.x - b.x).pow(2) + (a.y - b.y).pow(2) + (a.z - b.z).pow(2))
            if (apart >= reach) continue
            val (p, q) = placed[i] to placed[j]
            val close = ((p.z + q.z) / 2 + 1) / 2
            val alpha = (1 - apart / reach) * (0.3 + 0.55 * close)
            lines += OrbLine(p.x, p.y, q.x, q.y, 0.42, alpha, if (scale == RADIUS_SCALE) 0.6 else 0.8 * scale)
        }
    }
    val dots =
        placed
            .mapIndexed { i, p ->
                val close = (p.z + 1) / 2
                dot(p, (near + depth * close) * (1 + 0.25 * sin(t * 1.4 + i * 2.7)), 0.55 - 0.45 * close, scale = scale)
            }.toMutableList()
    repeat(signals) { s ->
        val at = t * 0.55 + s * 7.31
        val step = floor(at)
        val from = nodes[floor(hash(step, s * 3.1 + 1.7) * count).toInt()]
        val to = nodes[floor(hash(step, s * 5.7 + 4.2) * count).toInt()]
        if (from === to) return@repeat
        val f = frac(at)
        val p = view.of(Point(lerp(from.x, to.x, f), lerp(from.y, to.y, f), lerp(from.z, to.z, f)).unit())
        val close = (p.z + 1) / 2
        dots += dot(p, near * 1.5 + depth * close, 0.05, 0.5 + 0.5 * close, scale)
    }
    return OrbFrame(dots, lines)
}

private fun orbits(
    t: Double,
    count: Int = 3,
    trail: Int = 10,
    ghost: Double = 2.16,
    near: Double = 2.88,
    depth: Double = 3.84,
    scale: Double = RADIUS_SCALE,
): OrbFrame {
    val view = Projection(t * 0.12, 0.3)
    val dots = mutableListOf<OrbDot>()
    repeat(count) { orbit ->
        val h1 = hash(orbit.toDouble(), 1.7)
        val h2 = hash(orbit.toDouble(), 5.2)
        val h3 = hash(orbit.toDouble(), 8.9)
        val radius = CENTER * 0.82 * (0.45 + 0.52 * h1)
        val theta = h1 * TAU
        val phi = acos(2 * h2 - 1)
        val n = Point(sin(phi) * cos(theta), cos(phi), sin(phi) * sin(theta))
        val u = Point(-n.y, n.x, 0.0).unit()
        val v = Point(-n.z * u.y, n.z * u.x, n.x * u.y - n.y * u.x)

        fun at(a: Double) =
            view.of(Point(u.x * cos(a) + v.x * sin(a), u.y * cos(a) + v.y * sin(a), v.z * sin(a)) * radius)
        repeat(trail) { k ->
            val p = at(k.toDouble() / trail * TAU)
            dots += dot(p, ghost, 0.72, 0.5 * (0.4 + 0.6 * (p.z / radius + 1) / 2), scale)
        }
        val speed = (0.25 + 0.55 * h3) * if (h3 > 0.5) 1 else -1
        repeat(3) { m ->
            val p = at(t * speed + m / 3.0 * TAU + h2 * 6)
            val close = (p.z / radius + 1) / 2
            dots += dot(p, near + depth * close, 0.3 - 0.22 * close, scale = scale)
        }
    }
    return OrbFrame(dots)
}

private typealias Flat = Pair<Double, Double>

private const val OUTLINE_POINTS = 160
private const val HOLD_SECONDS = 1.4
private const val MORPH_SECONDS = 0.9

/** [count] evenly spaced points along a closed outline. */
private fun walk(
    corners: List<Flat>,
    count: Int,
): List<Flat> {
    val lengths =
        corners.indices.map { i ->
            val (a, b) = corners[i] to corners[(i + 1) % corners.size]
            hypot(b.first - a.first, b.second - a.second)
        }
    val total = lengths.sum()
    var side = 0
    var passed = 0.0
    return List(count) { k ->
        val target = k.toDouble() / count * total
        while (passed + lengths[side] < target && side < corners.size - 1) passed += lengths[side++]
        val (a, b) = corners[side] to corners[(side + 1) % corners.size]
        val f = if (lengths[side] > 0) min(1.0, (target - passed) / lengths[side]) else 0.0
        lerp(a.first, b.first, f) to lerp(a.second, b.second, f)
    }
}

private val OUTLINES: List<List<Flat>> =
    listOf(
        List(OUTLINE_POINTS) { i ->
            val a = -PI / 2 + i.toDouble() / OUTLINE_POINTS * TAU
            cos(a) * 0.24 to sin(a) * 0.24
        },
        walk(listOf(0.0 to -0.26, 0.24 to 0.16, -0.24 to 0.16), OUTLINE_POINTS),
        walk(listOf(0.0 to -0.2, 0.2 to -0.2, 0.2 to 0.2, -0.2 to 0.2, -0.2 to -0.2), OUTLINE_POINTS),
    )

private fun morph(
    t: Double,
    count: Int = 18,
    thickness: Double = 0.021231,
): OrbFrame {
    val step = HOLD_SECONDS + MORPH_SECONDS
    val at = t % (step * OUTLINES.size)
    val shape = floor(at / step).toInt()
    val local = at - shape * step
    val mix = if (local > HOLD_SECONDS) smooth((local - HOLD_SECONDS) / MORPH_SECONDS) else 0.0
    val next = OUTLINES[(shape + 1) % OUTLINES.size]
    val outline =
        OUTLINES[shape].mapIndexed { i, a -> lerp(a.first, next[i].first, mix) to lerp(a.second, next[i].second, mix) }
    val scale = 1.45 * (1 + 0.02 * sin(local * 3.1)) * ORB_SIZE
    val radius = thickness * 1.35 * 1.45 * ORB_SIZE
    return OrbFrame(
        walk(outline, count).map { (x, y) ->
            OrbDot(CENTER + x * scale, CENTER + y * scale, 0.0, radius, 0.1)
        },
    )
}
