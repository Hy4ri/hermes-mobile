@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.m57.hermescontrol.ui.chat.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import kotlin.math.PI
import kotlin.math.sin

/**
 * The call's level meter: a row of ink bars, as in the "Still" voice screen chosen in the A/B.
 *
 * Bars follow whoever is talking: the microphone while you speak, Hermes while it replies. At
 * rest they settle to a low, slowly drifting line so the call never looks frozen. With
 * [reducedMotion] the drift stops and only the level changes the bar heights.
 */
@Composable
fun VoiceLiveWaveform(
    phase: VoiceLivePhase,
    micLevel: Float,
    assistantLevel: Float,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp,
    reducedMotion: Boolean = false,
) {
    val target =
        when (phase) {
            VoiceLivePhase.SPEAKING -> assistantLevel
            VoiceLivePhase.CONNECTING, VoiceLivePhase.ERROR -> 0f
            else -> micLevel
        }.coerceIn(0f, 1f)
    val still = reducedMotion || !android.animation.ValueAnimator.areAnimatorsEnabled()
    val effects = if (still) snap<Float>() else MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val level by animateFloatAsState(target, effects, label = "voice_wave_level")
    val drift =
        if (still) {
            0f
        } else {
            val t by rememberInfiniteTransition(label = "voice_wave").animateFloat(
                initialValue = 0f,
                targetValue = 2f * PI.toFloat(),
                animationSpec = infiniteRepeatable(tween(2_400, easing = LinearEasing), RepeatMode.Restart),
                label = "voice_wave_phase",
            )
            t
        }
    val ink = MaterialTheme.colorScheme.onSurface
    val faded = phase == VoiceLivePhase.CONNECTING || phase == VoiceLivePhase.THINKING
    val opacity by animateFloatAsState(if (faded) 0.35f else 1f, effects, label = "voice_wave_opacity")
    Canvas(modifier.width(8.dp * BAR_COUNT).height(height)) {
        val gap = size.width / BAR_COUNT
        val bar = gap * 0.5f
        BAR_SHAPE.forEachIndexed { i, shape ->
            val wobble = 0.5f + 0.5f * sin(drift + i * 0.55f)
            val fraction = (0.08f + shape * (0.18f * wobble + 0.82f * level)).coerceIn(0.08f, 1f)
            val h = size.height * fraction
            drawRoundRect(
                color = ink.copy(alpha = opacity),
                topLeft = Offset(i * gap + (gap - bar) / 2f, (size.height - h) / 2f),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 2f),
            )
        }
    }
}

private const val BAR_COUNT = 23

// Taller in the middle, like the mockup's bars, so a single level still reads as a voice.
private val BAR_SHAPE =
    List(BAR_COUNT) { i ->
        val x = (i - (BAR_COUNT - 1) / 2f) / ((BAR_COUNT - 1) / 2f)
        (1f - 0.65f * x * x) * (0.75f + 0.25f * sin(i * 1.7f))
    }
