package com.m57.hermescontrol.assistant.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.m57.hermescontrol.applock.LocalPrivateWindowsBlocked
import com.m57.hermescontrol.theme.OrbListeningOnDark
import com.m57.hermescontrol.theme.OrbListeningOnLight
import com.m57.hermescontrol.theme.OrbSpeakingOnDark
import com.m57.hermescontrol.theme.OrbSpeakingOnLight
import com.m57.hermescontrol.theme.OrbThinkingOnDark
import com.m57.hermescontrol.theme.OrbThinkingOnLight
import com.m57.hermescontrol.ui.pet.isReduceMotionEnabled
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin

private const val TWO_PI = (2.0 * PI).toFloat()
private const val WAVE_STEPS = 48

/** How far the empty part of the disc takes on the tide colour. Kept low so the tide stays readable. */
internal const val PANEL_ORB_DISC_TINT = 0.08f

/** How loud both sides of the call are now, as raw 0 to 1 signal levels. */
internal data class PanelOrbLevels(
    val mic: Float = 0f,
    val assistant: Float = 0f,
)

internal enum class PanelOrbTone { LISTENING, CONNECTING, THINKING, SPEAKING, QUIET }

/** What happens around the disc. It tells the phases apart even without colour. */
internal enum class PanelOrbHalo {
    NONE,

    /** A ring that jumps out with the user's voice. */
    VOICE,

    /** An arc that circles the disc while the agent works or the call connects. */
    ORBIT,

    /** Ripples that spread out while the agent speaks. */
    WAVES,
}

/**
 * How the orb looks in one phase. Shares are of the disc's height; [voice] is how far a loud voice lifts the tide.
 * [waves] is the count across the disc, so a still frame can be told apart without colour.
 */
internal data class PanelOrbLook(
    val tone: PanelOrbTone,
    val halo: PanelOrbHalo,
    val fill: Float,
    val ripple: Float,
    val turnsPerSecond: Float,
    val voice: Float,
    val waves: Float = 0f,
    /** Small crossed-out mic, drawn on top. Set whenever the mic is muted. */
    val mutedMark: Boolean = false,
)

/**
 * Muted listening, idle and error are grey and still: nothing else is happening.
 * Thinking, replying and connecting keep their usual tide and halo, with the mic mark added.
 * Connecting stays in motion while muted, because the call is still coming up.
 */
internal fun panelOrbLook(
    phase: VoiceLivePhase,
    isMuted: Boolean,
): PanelOrbLook {
    val live = liveOrbLook(phase)
    if (!isMuted) return live
    val busy =
        phase == VoiceLivePhase.THINKING ||
            phase == VoiceLivePhase.SPEAKING ||
            phase == VoiceLivePhase.CONNECTING
    return if (busy) live.copy(mutedMark = true) else mutedQuiet
}

private fun liveOrbLook(phase: VoiceLivePhase): PanelOrbLook =
    when (phase) {
        VoiceLivePhase.CONNECTING -> {
            look(PanelOrbTone.CONNECTING, PanelOrbHalo.ORBIT, 0.24f, 0.03f, 0.45f, waves = 2.1f)
        }

        VoiceLivePhase.LISTENING -> {
            look(PanelOrbTone.LISTENING, PanelOrbHalo.VOICE, 0.4f, 0.03f, 0.25f, 0.34f, waves = 1.4f)
        }

        VoiceLivePhase.THINKING -> {
            look(PanelOrbTone.THINKING, PanelOrbHalo.ORBIT, 0.52f, 0.07f, 0.8f, waves = 3.2f)
        }

        VoiceLivePhase.SPEAKING -> {
            look(PanelOrbTone.SPEAKING, PanelOrbHalo.WAVES, 0.64f, 0.05f, 0.5f, 0.28f, waves = 0.85f)
        }

        VoiceLivePhase.IDLE, VoiceLivePhase.ERROR -> {
            look(PanelOrbTone.LISTENING, PanelOrbHalo.NONE, fill = 0.1f)
        }
    }

private val mutedQuiet = look(PanelOrbTone.QUIET, PanelOrbHalo.NONE, fill = 0.16f, mutedMark = true)

private fun look(
    tone: PanelOrbTone,
    halo: PanelOrbHalo,
    fill: Float,
    ripple: Float = 0f,
    turnsPerSecond: Float = 0f,
    voice: Float = 0f,
    waves: Float = 0f,
    mutedMark: Boolean = false,
) = PanelOrbLook(tone, halo, fill, ripple, turnsPerSecond, voice, waves, mutedMark)

/**
 * The loudness that moves the orb. The agent's voice does it while a reply plays, even if the mic is muted.
 * The user's voice does it while listening. A muted mic, or a broken number, contributes nothing.
 */
internal fun panelOrbLevel(
    phase: VoiceLivePhase,
    isMuted: Boolean,
    levels: PanelOrbLevels,
): Float =
    when {
        phase == VoiceLivePhase.SPEAKING -> panelOrbLoudness(levels.assistant)
        isMuted -> 0f
        phase == VoiceLivePhase.LISTENING -> panelOrbLoudness(levels.mic)
        else -> 0f
    }

/**
 * A signal level as people hear it, 0 to 1. Speech is only a few percent of full scale, so on the raw scale the orb
 * hardly moves. A quiet room stays at 0.
 */
internal fun panelOrbLoudness(level: Float): Float {
    if (level.isNaN() || level <= 0f) return 0f
    val decibels = 20f * log10(level.coerceAtMost(1f))
    return ((decibels - QUIET_ROOM_DB) / (LOUD_VOICE_DB - QUIET_ROOM_DB)).coerceIn(0f, 1f)
}

/** Tide colour for the three call phases. Null for connecting and quiet, which follow the theme. */
internal fun panelOrbPhaseColor(
    tone: PanelOrbTone,
    onDark: Boolean,
): Color? =
    when (tone) {
        PanelOrbTone.LISTENING -> if (onDark) OrbListeningOnDark else OrbListeningOnLight
        PanelOrbTone.THINKING -> if (onDark) OrbThinkingOnDark else OrbThinkingOnLight
        PanelOrbTone.SPEAKING -> if (onDark) OrbSpeakingOnDark else OrbSpeakingOnLight
        PanelOrbTone.CONNECTING, PanelOrbTone.QUIET -> null
    }

/**
 * Where the moving surface is, and how loud the [voice] that moves it is, 0 to 1. Speed and voice glide to their
 * targets, so a new phase never makes it jump.
 */
internal data class PanelOrbMotion(
    var turn: Float = 0f,
    var speed: Float = 0f,
    var voice: Float = 0f,
) {
    /** A new snapshot. Tests use this so the previous one stays put. */
    fun step(
        look: PanelOrbLook,
        level: Float,
        seconds: Float,
    ): PanelOrbMotion = copy().also { it.advance(look, level, seconds) }

    /** Moves this object. The frame clock uses it so a frame does not allocate another one. */
    fun advance(
        look: PanelOrbLook,
        level: Float,
        seconds: Float,
    ) {
        // The first frame after a pause must not leap.
        val time = seconds.coerceIn(0f, MAX_STEP_SECONDS)
        val nextSpeed = glide(speed, look.turnsPerSecond, time, SPEED_GLIDE_SECONDS)
        // Only whole turns are dropped, so the wrap is not seen.
        turn = (turn + nextSpeed * time) % 1f
        speed = nextSpeed
        // Up at once, down slower, so that every syllable shows.
        voice =
            glide(
                from = voice,
                to = if (look.voice > 0f) level else 0f,
                time = time,
                glideSeconds = if (level > voice) VOICE_RISE_SECONDS else VOICE_FALL_SECONDS,
            )
    }

    /** True when further frames would draw the same picture. */
    fun isAtRest(look: PanelOrbLook): Boolean = look.turnsPerSecond == 0f && speed == 0f && voice == 0f

    private fun glide(
        from: Float,
        to: Float,
        time: Float,
        glideSeconds: Float,
    ): Float {
        val next = to + (from - to) * exp(-time / glideSeconds)
        return if (abs(next - to) < SETTLED) to else next
    }

    private companion object {
        const val MAX_STEP_SECONDS = 0.05f
        const val SPEED_GLIDE_SECONDS = 0.3f
        const val VOICE_RISE_SECONDS = 0.04f
        const val VOICE_FALL_SECONDS = 0.18f
        const val SETTLED = 0.001f
    }
}

/**
 * The panel's orb: a disc with a tide inside, and a halo that shows whose turn it is. Teal with a ring that follows
 * the user's voice while it listens, violet with a circling arc while the agent works, peach with spreading ripples
 * while it speaks. Listening is a slow mid tide, thinking is higher and choppy, replying is nearly full.
 * Muted thinking, replying and connecting keep that tide and add a small crossed-out mic. Muted and idle is low,
 * grey and still, with the same mic.
 *
 * [size] is the disc; the halo needs [ORB_ROOM] times that. [levels] and the frame clock are read while drawing, so
 * neither recomposes the panel. The clock stops when the tide is still, the window is covered, motion is reduced,
 * the screen is not started, or the orb is outside the window. The orb is decorative: the status line says the same.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
@NonRestartableComposable
internal fun PanelOrb(
    phase: VoiceLivePhase,
    isMuted: Boolean,
    levels: () -> PanelOrbLevels,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val durationScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val isStill = durationScale?.let { it.scaleFactor == 0f } ?: isReduceMotionEnabled(context)
    val isCovered = LocalPrivateWindowsBlocked.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val windowSize = LocalWindowInfo.current.containerSize
    val window = Rect(0f, 0f, windowSize.width.toFloat(), windowSize.height.toFloat())
    val currentWindow by rememberUpdatedState(window)
    val placement = remember { PanelOrbPlacement() }
    val onScreen = remember { mutableStateOf(false) }
    val look = panelOrbLook(phase, isMuted)
    val colors = MaterialTheme.colorScheme
    val onDark = colors.background.luminance() < 0.5f
    val empty = colors.surfaceContainerHighest
    val ink = colors.onSurface
    val tideTarget =
        panelOrbPhaseColor(look.tone, onDark)
            ?: if (look.tone == PanelOrbTone.CONNECTING) colors.secondary else colors.outline
    val motionScheme = MaterialTheme.motionScheme
    val badgeOnLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val effects: AnimationSpec<Color> = if (isStill) snap() else motionScheme.slowEffectsSpec()
    val floatEffects: AnimationSpec<Float> = if (isStill) snap() else motionScheme.slowEffectsSpec()
    val spatial: AnimationSpec<Float> = if (isStill) snap() else motionScheme.slowSpatialSpec()

    val tide = animateColorAsState(tideTarget, effects, label = "panel_orb_tide")
    val fill = animateFloatAsState(look.fill, spatial, label = "panel_orb_fill")
    val ripple = animateFloatAsState(look.ripple, floatEffects, label = "panel_orb_ripple")
    val lift = animateFloatAsState(look.voice, floatEffects, label = "panel_orb_lift")
    val ring = haloAlpha(look, PanelOrbHalo.VOICE, floatEffects)
    val orbit = haloAlpha(look, PanelOrbHalo.ORBIT, floatEffects)
    val ripples = haloAlpha(look, PanelOrbHalo.WAVES, floatEffects)

    val motion = remember { mutableStateOf(PanelOrbMotion(), neverEqualPolicy()) }
    val currentLevels by rememberUpdatedState(levels)
    LaunchedEffect(phase, isMuted, isStill, isCovered, onScreen.value, lifecycle) {
        if (isStill || isCovered || !onScreen.value) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!placement.onScreen(currentWindow)) {
                onScreen.value = false
                return@repeatOnLifecycle
            }
            runOrbMotion(motion, look, phase, isMuted, currentLevels) { placement.onScreen(currentWindow) }
            if (!placement.onScreen(currentWindow)) onScreen.value = false
        }
    }

    val surface = remember { Path() }
    val rim = remember { Path() }
    Canvas(
        modifier
            .size(size * ORB_ROOM)
            .onGloballyPositioned { coordinates ->
                placement.coordinates = coordinates
                val visible = placement.onScreen(currentWindow)
                if (onScreen.value != visible) onScreen.value = visible
            },
    ) {
        val now = if (isStill) stillMotion else motion.value
        val water = tide.value
        val radius = this.size.minDimension / ORB_ROOM / 2f
        val beat = radius * (1f + DISC_BEAT * now.voice * (ring.value + ripples.value))

        spreadingRipples(water, radius, now, ripples.value)
        voiceRing(water, beat, radius, now.voice, ring.value)
        orbitingArc(water, radius, now.turn, orbit.value)

        rim.rewind()
        rim.addOval(Rect(center, beat))
        clipPath(rim) {
            val top = center.y - beat
            val height = beat * 2f
            val disc = lerp(empty, water, PANEL_ORB_DISC_TINT)
            val rise = lift.value * now.voice
            val swell = (ripple.value + rise * 0.35f) * height
            val level = top + height * (1f - fill.value - rise * 0.65f)
            val bottom = top + height
            drawCircle(disc, beat)
            if (swell > FLAT_SWELL && look.waves > 0f) {
                waterPath(
                    surface,
                    level - swell * 0.6f,
                    swell * 0.9f,
                    look.waves * 0.75f,
                    1.9f - now.turn * TWO_PI,
                    beat,
                    bottom,
                )
                drawPath(surface, lerp(disc, water, 0.45f))
                waterPath(surface, level, swell, look.waves, now.turn * TWO_PI, beat, bottom)
                drawPath(surface, water)
            } else {
                drawRect(
                    water,
                    topLeft = Offset(center.x - beat, level),
                    size = Size(beat * 2f, (bottom - level).coerceAtLeast(0f)),
                )
            }
        }
        if (look.mutedMark) drawMutedMic(badgeOnLeft, ink, empty, radius)
    }
}

@Composable
private fun haloAlpha(
    look: PanelOrbLook,
    halo: PanelOrbHalo,
    spec: AnimationSpec<Float>,
): State<Float> =
    animateFloatAsState(
        if (look.halo == halo) 1f else 0f,
        spec,
        label = "panel_orb_${halo.name.lowercase()}",
    )

/** Three ripples leave the disc one after the other. A louder voice makes them stronger. */
private fun DrawScope.spreadingRipples(
    color: Color,
    radius: Float,
    now: PanelOrbMotion,
    alpha: Float,
) {
    if (alpha <= 0f) return
    val strokeWidth = radius * 0.09f
    repeat(RIPPLES) { index ->
        val share = (now.turn + index / RIPPLES.toFloat()) % 1f
        drawCircle(
            color = color,
            radius = radius * (1f + (ORB_ROOM - 1.06f) * share),
            alpha = alpha * (1f - share) * (0.3f + 0.6f * now.voice),
            style = Stroke(strokeWidth * (1f - share * 0.6f)),
        )
    }
}

/** Always there while it listens, so the orb looks ready, and thrown outwards by the user's voice. */
private fun DrawScope.voiceRing(
    color: Color,
    beat: Float,
    radius: Float,
    voice: Float,
    alpha: Float,
) {
    if (alpha <= 0f) return
    val reach = beat + radius * (0.07f + 0.25f * voice)
    drawCircle(color, reach, alpha = alpha * (0.08f + 0.22f * voice))
    drawCircle(
        color,
        reach,
        alpha = alpha * (0.35f + 0.6f * voice),
        style = Stroke(radius * (0.035f + 0.06f * voice)),
    )
}

private fun DrawScope.orbitingArc(
    color: Color,
    radius: Float,
    turn: Float,
    alpha: Float,
) {
    if (alpha <= 0f) return
    val reach = radius * 1.2f
    val line = Stroke(radius * 0.1f, cap = StrokeCap.Round)
    val arc = Size(reach * 2f, reach * 2f)
    val topLeft = Offset(center.x - reach, center.y - reach)
    drawCircle(color, reach, alpha = alpha * 0.16f, style = Stroke(radius * 0.05f))
    drawArc(
        color = color,
        startAngle = turn * 360f,
        sweepAngle = 70f,
        useCenter = false,
        topLeft = topLeft,
        size = arc,
        alpha = alpha,
        style = line,
    )
    drawArc(
        color = color,
        startAngle = 180f + turn * 360f,
        sweepAngle = 70f,
        useCenter = false,
        topLeft = topLeft,
        size = arc,
        alpha = alpha,
        style = line,
    )
}

/** True when [bounds] and the [window] share any area. Touching an edge, or an empty rect, does not count. */
internal fun panelOrbIntersectsWindow(
    bounds: Rect,
    window: Rect,
): Boolean {
    if (bounds.isEmpty || window.isEmpty) return false
    return bounds.overlaps(window)
}

/**
 * Plate radius in pixels. [minBadgePx] is the floor, so the keyboard's 36dp disc does not shrink the mic to a speck.
 * The 92dp disc is already above that floor. The result stays under [discRadiusPx], so the plate fits in the disc.
 */
internal fun panelOrbMuteBadgeRadius(
    discRadiusPx: Float,
    minBadgePx: Float,
): Float {
    if (discRadiusPx <= 0f) return 0f
    return max(discRadiusPx * MUTE_BADGE_SHARE, minBadgePx).coerceAtMost(discRadiusPx * MUTE_BADGE_CAP)
}

/** How far, in one axis, the plate's centre sits from the disc's centre. Keeps the plate inside the rim. */
internal fun panelOrbMuteBadgeReach(
    discRadiusPx: Float,
    badgePx: Float,
): Float = (discRadiusPx - badgePx).coerceAtLeast(0f) * CORNER

/** Share of the disc radius used at the 92dp size, where the mark is already readable. */
private const val MUTE_BADGE_SHARE = 0.28f

/** Never larger than this share of the disc, so a floor cannot cover the whole orb. */
private const val MUTE_BADGE_CAP = 0.7f

/** Smallest plate radius that still reads as a mic. Matches the 92dp mark, which is just above this. */
private val MinMuteBadge = 12.dp

private class PanelOrbPlacement {
    var coordinates: LayoutCoordinates? = null

    fun onScreen(window: Rect): Boolean {
        val placed = coordinates ?: return false
        if (!placed.isAttached) return false
        return panelOrbIntersectsWindow(placed.boundsInWindow(), window)
    }
}

internal const val ORB_ROOM = 1.5f

private const val DISC_BEAT = 0.09f
private const val RIPPLES = 3
private const val QUIET_ROOM_DB = -50f
private const val LOUD_VOICE_DB = -14f
private const val ORB_CYCLE_SECONDS = 60f
private const val FLAT_SWELL = 0.5f

/** Along the corner, so the badge stays inside the disc. 1 / sqrt(2). */
private const val CORNER = 0.70710677f

private val stillMotion = PanelOrbMotion()

/** Compose scales this clock with Android animations. Stop when the tide rests or leaves the screen. */
private suspend fun runOrbMotion(
    motion: MutableState<PanelOrbMotion>,
    look: PanelOrbLook,
    phase: VoiceLivePhase,
    isMuted: Boolean,
    levels: () -> PanelOrbLevels,
    isVisible: () -> Boolean,
) {
    if (!isVisible() || motion.value.isAtRest(look)) return
    var previous = 0f
    AnimationState(0f).animateTo(
        targetValue = ORB_CYCLE_SECONDS,
        animationSpec = infiniteRepeatable(tween(60_000, easing = LinearEasing)),
    ) {
        if (!isVisible() || motion.value.isAtRest(look)) {
            cancelAnimation()
        } else {
            val elapsed = if (value >= previous) value - previous else ORB_CYCLE_SECONDS - previous + value
            motion.value.advance(look, panelOrbLevel(phase, isMuted, levels()), elapsed)
            motion.value = motion.value
            previous = value
        }
    }
}

/** Fills [path] with the water below a wavy line at [level]. The wave flattens towards the rim of the disc. */
private fun DrawScope.waterPath(
    path: Path,
    level: Float,
    swell: Float,
    waves: Float,
    shift: Float,
    radius: Float,
    bottom: Float,
) {
    val left = center.x - radius
    path.rewind()
    path.moveTo(left, bottom)
    for (step in 0..WAVE_STEPS) {
        val share = step / WAVE_STEPS.toFloat()
        val height = swell * sin(share * waves * TWO_PI + shift) * sin(share * PI.toFloat())
        path.lineTo(left + share * radius * 2f, level + height)
    }
    path.lineTo(left + radius * 2f, bottom)
    path.close()
}

/** A small crossed-out mic in the bottom end corner of the disc. The plate keeps it readable on the tide. */
private fun DrawScope.drawMutedMic(
    onLeft: Boolean,
    ink: Color,
    plate: Color,
    discRadius: Float,
) {
    val badge = panelOrbMuteBadgeRadius(discRadius, MinMuteBadge.toPx())
    val reach = panelOrbMuteBadgeReach(discRadius, badge)
    val cx = center.x + (if (onLeft) -reach else reach)
    val cy = center.y + reach
    drawCircle(plate, badge, Offset(cx, cy))
    val glyph = badge * 0.92f
    val stroke = glyph * 0.16f
    drawRoundRect(
        color = ink,
        topLeft = Offset(cx - glyph * 0.22f, cy - glyph * 0.46f),
        size = Size(glyph * 0.44f, glyph * 0.5f),
        cornerRadius = CornerRadius(glyph * 0.22f, glyph * 0.22f),
    )
    drawLine(ink, Offset(cx, cy + glyph * 0.02f), Offset(cx, cy + glyph * 0.24f), stroke, StrokeCap.Round)
    drawLine(
        ink,
        Offset(cx - glyph * 0.3f, cy + glyph * 0.24f),
        Offset(cx + glyph * 0.3f, cy + glyph * 0.24f),
        stroke,
        StrokeCap.Round,
    )
    drawLine(
        ink,
        Offset(cx - glyph * 0.42f, cy + glyph * 0.42f),
        Offset(cx + glyph * 0.42f, cy - glyph * 0.46f),
        stroke,
        StrokeCap.Round,
    )
}
