package com.m57.hermescontrol.ui.pet.create

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.pet.PetUiInfo
import com.m57.hermescontrol.ui.pet.PetSprite
import com.m57.hermescontrol.ui.pet.PetState
import com.m57.hermescontrol.ui.pet.isReduceMotionEnabled
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class StarParticle(
    val angleRad: Float,
    val distanceFactor: Float,
    val radiusDp: Float,
    val colorSlot: Int,
)

private val STAR_PARTICLES: List<StarParticle> =
    List(14) { i ->
        val angle = (i.toFloat() / 14f) * (2f * PI.toFloat())
        val distance = 0.58f + ((i % 3) * 0.14f)
        val radius = 3.5f + ((i % 4) * 1.1f)
        StarParticle(
            angleRad = angle,
            distanceFactor = distance,
            radiusDp = radius,
            colorSlot = i % 3,
        )
    }

/**
 * Reveal stage for a freshly hatched pet: egg crack -> waving [PetSprite] + star burst.
 *
 * When Android's "Remove animations" setting is active ([reduceMotion] = true), skips
 * the egg-crack and star-burst animations and displays the new pet immediately on frame 0
 * of [PetState.WAVE].
 */
@Composable
fun PetHatchCelebration(
    petInfo: PetUiInfo?,
    displayName: String,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean? = null,
) {
    val context = LocalContext.current
    val effectiveReduceMotion = reduceMotion ?: remember(context) { isReduceMotionEnabled(context) }

    var eggCracked by remember(effectiveReduceMotion) { mutableStateOf(effectiveReduceMotion) }
    val wobbleProgress = remember { Animatable(0f) }
    val revealScale = remember { Animatable(if (effectiveReduceMotion) 1f else 0.72f) }
    val burstProgress = remember { Animatable(if (effectiveReduceMotion) 1f else 0f) }

    LaunchedEffect(effectiveReduceMotion) {
        if (effectiveReduceMotion) {
            eggCracked = true
            revealScale.snapTo(1f)
            burstProgress.snapTo(1f)
            return@LaunchedEffect
        }
        eggCracked = false
        wobbleProgress.snapTo(0f)
        wobbleProgress.animateTo(1f, animationSpec = tween(durationMillis = 650))
        eggCracked = true
        revealScale.snapTo(0.72f)
        burstProgress.snapTo(0f)
        revealScale.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        )
        burstProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        )
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val eggFill = MaterialTheme.colorScheme.primaryContainer
    val eggStroke = MaterialTheme.colorScheme.primary

    Column(
        modifier = modifier.semantics { contentDescription = displayName },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(196.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!eggCracked) {
                EggCrackGraphic(
                    progress = wobbleProgress.value,
                    eggFill = eggFill,
                    eggStroke = eggStroke,
                    modifier = Modifier.size(132.dp),
                )
            } else {
                if (!effectiveReduceMotion && burstProgress.value < 1f) {
                    StarBurstOverlay(
                        progress = burstProgress.value,
                        primary = primaryColor,
                        secondary = secondaryColor,
                        tertiary = tertiaryColor,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Box(
                    modifier =
                        Modifier.graphicsLayer {
                            scaleX = revealScale.value
                            scaleY = revealScale.value
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (petInfo != null && petInfo.bitmap != null) {
                        PetSprite(
                            info = petInfo,
                            state = PetState.WAVE,
                            widthDp = 128.dp,
                            reduceMotion = effectiveReduceMotion,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier.size(72.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = displayName,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun EggCrackGraphic(
    progress: Float,
    eggFill: Color,
    eggStroke: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val wobbleDeg = sin(progress * 6f * PI.toFloat()) * 10f * (1f - progress * 0.35f)
        rotate(degrees = wobbleDeg, pivot = center) {
            val ovalW = size.width * 0.68f
            val ovalH = size.height * 0.84f
            val topLeft = Offset((size.width - ovalW) / 2f, (size.height - ovalH) / 2f)
            drawOval(
                color = eggFill,
                topLeft = topLeft,
                size = Size(ovalW, ovalH),
            )
            drawOval(
                color = eggStroke,
                topLeft = topLeft,
                size = Size(ovalW, ovalH),
                style = Stroke(width = 3.dp.toPx()),
            )

            // Zig-zag crack that grows as progress approaches 1.
            if (progress > 0.25f) {
                val crackFraction = ((progress - 0.25f) / 0.75f).coerceIn(0f, 1f)
                val midY = center.y
                val startX = topLeft.x + ovalW * 0.14f
                val span = ovalW * 0.72f * crackFraction
                val path =
                    Path().apply {
                        moveTo(startX, midY)
                        lineTo(startX + span * 0.28f, midY - 10.dp.toPx())
                        lineTo(startX + span * 0.56f, midY + 8.dp.toPx())
                        lineTo(startX + span * 0.82f, midY - 8.dp.toPx())
                        lineTo(startX + span, midY + 4.dp.toPx())
                    }
                drawPath(
                    path = path,
                    color = eggStroke,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
    }
}

@Composable
private fun StarBurstOverlay(
    progress: Float,
    primary: Color,
    secondary: Color,
    tertiary: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val maxRadius = size.minDimension * 0.46f
        val alpha = (1f - progress).coerceIn(0f, 1f)
        STAR_PARTICLES.forEach { particle ->
            val dist = maxRadius * particle.distanceFactor * progress
            val cx = center.x + cos(particle.angleRad) * dist
            val cy = center.y + sin(particle.angleRad) * dist
            val color =
                when (particle.colorSlot) {
                    0 -> primary
                    1 -> secondary
                    else -> tertiary
                }.copy(alpha = alpha)
            val r = particle.radiusDp.dp.toPx() * (0.6f + 0.4f * (1f - progress))
            drawStar4(center = Offset(cx, cy), radius = r, color = color)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStar4(
    center: Offset,
    radius: Float,
    color: Color,
) {
    val inner = radius * 0.38f
    val path =
        Path().apply {
            moveTo(center.x, center.y - radius)
            lineTo(center.x + inner, center.y - inner)
            lineTo(center.x + radius, center.y)
            lineTo(center.x + inner, center.y + inner)
            lineTo(center.x, center.y + radius)
            lineTo(center.x - inner, center.y + inner)
            lineTo(center.x - radius, center.y)
            lineTo(center.x - inner, center.y - inner)
            close()
        }
    drawPath(path = path, color = color)
}
