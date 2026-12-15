package com.m57.hermescontrol.ui.chat.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 60 fps audio-reactive orb for Live Voice Mode using layered radial gradients and subtle rings.
 *
 * Uses semantic [MaterialTheme.colorScheme] tokens only. Respects [reducedMotion] by holding a
 * static amplitude-scaled ring without continuous orbital animation.
 */
@Composable
fun VoiceLiveOrb(
    phase: VoiceLivePhase,
    micLevel: Float,
    assistantLevel: Float,
    modifier: Modifier = Modifier,
    size: Dp = 188.dp,
    reducedMotion: Boolean = false,
) {
    val colorScheme = MaterialTheme.colorScheme
    val primaryColor =
        when (phase) {
            VoiceLivePhase.SPEAKING -> colorScheme.primary
            VoiceLivePhase.THINKING -> colorScheme.tertiary
            VoiceLivePhase.CONNECTING -> colorScheme.secondary
            VoiceLivePhase.ERROR -> colorScheme.error
            else -> colorScheme.primary
        }
    val secondaryColor =
        when (phase) {
            VoiceLivePhase.SPEAKING -> colorScheme.tertiary
            VoiceLivePhase.THINKING -> colorScheme.primary
            VoiceLivePhase.ERROR -> colorScheme.errorContainer
            else -> colorScheme.secondary
        }
    val coreHighlight = colorScheme.onPrimary.copy(alpha = 0.24f)

    val activeLevel =
        when (phase) {
            VoiceLivePhase.SPEAKING -> maxOf(assistantLevel, 0.25f)
            VoiceLivePhase.LISTENING -> maxOf(micLevel, 0.08f)
            VoiceLivePhase.THINKING -> 0.35f
            VoiceLivePhase.CONNECTING -> 0.2f
            else -> 0.05f
        }
    val smoothedLevel by animateFloatAsState(
        targetValue = activeLevel.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "voice_live_orb_level",
    )

    val transition = rememberInfiniteTransition(label = "voice_live_orb_loop")
    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 2_400, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "voice_live_orb_breath",
    )
    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 4_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "voice_live_orb_orbit",
    )

    val effectiveBreath = if (reducedMotion) 0.5f else breath
    val effectiveAngle = if (reducedMotion) 0f else orbitAngle

    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val maxRadius = minOf(this.size.width, this.size.height) / 2f
        val baseRadius = maxRadius * (0.46f + smoothedLevel * 0.18f + effectiveBreath * 0.04f)

        // Outer ambient bloom
        val haloRadius = maxRadius * (0.72f + smoothedLevel * 0.24f)
        drawCircle(
            brush =
                Brush.radialGradient(
                    colors =
                        listOf(
                            primaryColor.copy(alpha = 0.28f + smoothedLevel * 0.2f),
                            secondaryColor.copy(alpha = 0.10f),
                            Color.Transparent,
                        ),
                    center = center,
                    radius = haloRadius,
                ),
            radius = haloRadius,
            center = center,
        )

        // Subtle reactive outer ring
        drawCircle(
            color = primaryColor.copy(alpha = 0.26f + smoothedLevel * 0.3f),
            radius = baseRadius * (1.18f + effectiveBreath * 0.05f),
            center = center,
            style = Stroke(width = 2.dp.toPx()),
        )

        // Thinking orbital shimmer ring
        if (phase == VoiceLivePhase.THINKING || phase == VoiceLivePhase.CONNECTING) {
            val orbitRadius = baseRadius * 1.3f
            val dotCenter =
                Offset(
                    x = center.x + cos(effectiveAngle) * orbitRadius,
                    y = center.y + sin(effectiveAngle) * orbitRadius,
                )
            drawCircle(
                color = secondaryColor.copy(alpha = 0.85f),
                radius = 5.dp.toPx(),
                center = dotCenter,
            )
        }

        // Core layered orb
        drawCircle(
            brush =
                Brush.radialGradient(
                    colors = listOf(primaryColor, secondaryColor.copy(alpha = 0.88f)),
                    center =
                        Offset(
                            center.x - baseRadius * 0.18f,
                            center.y - baseRadius * 0.22f,
                        ),
                    radius = baseRadius * 1.2f,
                ),
            radius = baseRadius,
            center = center,
        )

        // Soft inner highlight
        drawCircle(
            brush =
                Brush.radialGradient(
                    colors = listOf(coreHighlight, Color.Transparent),
                    center =
                        Offset(
                            center.x - baseRadius * 0.25f,
                            center.y - baseRadius * 0.25f,
                        ),
                    radius = baseRadius * 0.65f,
                ),
            radius = baseRadius * 0.65f,
            center = Offset(center.x - baseRadius * 0.25f, center.y - baseRadius * 0.25f),
        )
    }
}
