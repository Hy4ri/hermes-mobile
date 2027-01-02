package com.m57.hermescontrol.ui.chat.orb.welcome

import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.MessageProvenance
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.fullbleed.TranscriptUiState
import com.m57.hermescontrol.ui.chat.fullbleed.isHiddenSessionCreatedMarker
import com.m57.hermescontrol.ui.chat.fullbleed.isSyntheticSystemRow
import com.m57.hermescontrol.ui.chat.fullbleed.isTimelineMarker
import com.m57.hermescontrol.ui.chat.orb.ORB_SIZE
import com.m57.hermescontrol.ui.chat.orb.Orb
import com.m57.hermescontrol.ui.chat.orb.OrbFrame
import com.m57.hermescontrol.ui.chat.orb.blend
import com.m57.hermescontrol.ui.chat.orb.smooth
import com.m57.hermescontrol.ui.pet.isReduceMotionEnabled
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

private const val DURATION_MS = 1100
private const val STEPS = 33
private const val IDLE_FRAME_MS = 33L
private const val IDLE_HOLD_MS = 5200L
private const val IDLE_MORPH_MS = 1200L
private const val IDLE_PERIOD_MS = IDLE_HOLD_MS + IDLE_MORPH_MS
private const val IDLE_PACE = 0.55

private val WELCOME_ORBS =
    listOf(
        Orb.Searching,
        Orb.Working,
        Orb.Breathing,
        Orb.Listening,
        Orb.Weaving,
    )

internal fun TranscriptUiState.canScatter(): Boolean {
    val first = messages.firstOrNull { !it.isHiddenSessionCreatedMarker() } ?: return false
    return !isLoading &&
        first.role == MessageRole.USER &&
        first.messageProvenance == MessageProvenance.LOCAL_PENDING &&
        !first.isTimelineMarker() &&
        !first.isSyntheticSystemRow()
}

/**
 * Continuous idle timeline for the welcome orb: smoothly spins the particle globe and
 * gently morphs through calm dot formations.
 */
internal fun welcomeOrbFrame(elapsedMs: Long): OrbFrame {
    val clamped = elapsedMs.coerceAtLeast(0L)
    val index = ((clamped / IDLE_PERIOD_MS) % WELCOME_ORBS.size).toInt()
    val seconds = (clamped / 1000.0) * IDLE_PACE
    val current = WELCOME_ORBS[index]
    val frame = current.large(seconds * current.largeSpeed)
    val transition = clamped % IDLE_PERIOD_MS - IDLE_HOLD_MS
    if (transition <= 0L) return frame
    val next = WELCOME_ORBS[(index + 1) % WELCOME_ORBS.size]
    return blend(frame, next.large(seconds * next.largeSpeed), smooth(transition.toDouble() / IDLE_MORPH_MS))
}

/** A sibling behind the list. Never keep the empty state itself alive to play the exit. */
@Composable
internal fun WelcomeOrb(
    transcript: TranscriptUiState,
    empty: Boolean,
    hasReplyError: Boolean,
) {
    // Sending a draft mints its session ID, so it must not restart the animation.
    var present by remember { mutableStateOf(false) }
    if (!empty && !present) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val reduced = remember(context, empty) { isReduceMotionEnabled(context) }
    val scatter = !empty && !reduced && !hasReplyError && transcript.canScatter()
    val amount = remember { Animatable(if (reduced) 0f else 1f) }
    val elapsed = remember { mutableLongStateOf(0L) }

    LaunchedEffect(empty, scatter) {
        if (empty) present = true
        if (!reduced && (empty || scatter)) {
            amount.animateTo(if (empty) 0f else 1f, tween(DURATION_MS, easing = LinearEasing))
        }
        if (!empty) present = false
    }

    LaunchedEffect(lifecycle, empty, reduced) {
        if (!empty || reduced) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previous = SystemClock.uptimeMillis()
            while (true) {
                delay(IDLE_FRAME_MS)
                val now = SystemClock.uptimeMillis()
                elapsed.longValue += (now - previous).coerceIn(0L, 250L)
                previous = now
            }
        }
    }

    if (empty || scatter) {
        ParticleSphere(
            empty = empty,
            reduced = reduced,
            elapsedMs = { elapsed.longValue },
            amount = { amount.value },
        )
    }
}

@Composable
private fun ParticleSphere(
    empty: Boolean,
    reduced: Boolean,
    elapsedMs: () -> Long,
    amount: () -> Float,
) {
    val step by remember(amount) { derivedStateOf { (amount() * STEPS).roundToInt() } }
    val color = MaterialTheme.colorScheme.primary
    val title = stringResource(R.string.chat_empty_title)
    val subtitle = stringResource(R.string.chat_empty_subtitle)
    val description = if (empty) Modifier.semantics { contentDescription = "$title. $subtitle" } else Modifier
    Canvas(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer()
            .then(description),
    ) {
        val elapsed = if (reduced) 0L else elapsedMs()
        val seconds = elapsed / 1000.0
        val progress = step.toDouble() / STEPS
        val pulse = if (reduced) 1f else (1f + 0.02f * sin(seconds * 1.1).toFloat())
        val bobY = if (reduced) 0f else (sin(seconds * 1.4).toFloat() * size.minDimension * 0.015f)
        val scaledDim = size.minDimension * pulse
        val unit = scaledDim / ORB_SIZE.toFloat()
        val origin = center + Offset(0f, bobY) - Offset(scaledDim / 2f, scaledDim / 2f)
        val frame = welcomeOrbFrame(elapsed).dust(progress)
        val alphaFade = (1.0 - progress).coerceIn(0.0, 1.0)
        frame.lines.forEach { line ->
            val alpha = (line.alpha * (1.0 - line.white) * alphaFade).toFloat().coerceIn(0f, 1f)
            if (alpha >= 0.01f) {
                drawLine(
                    color = color,
                    start = origin + Offset(line.x1.toFloat(), line.y1.toFloat()) * unit,
                    end = origin + Offset(line.x2.toFloat(), line.y2.toFloat()) * unit,
                    strokeWidth = line.width.toFloat() * unit,
                    alpha = alpha,
                )
            }
        }
        frame.dots.forEach { dot ->
            drawCircle(
                color = color,
                radius = dot.r.toFloat() * unit,
                center = origin + Offset(dot.x.toFloat(), dot.y.toFloat()) * unit,
                alpha = (dot.alpha * (1.0 - dot.white) * alphaFade).toFloat().coerceIn(0f, 1f),
            )
        }
    }
}

@Preview(name = "WelcomeOrb Light", widthDp = 320, heightDp = 320)
@Preview(name = "WelcomeOrb Dark", widthDp = 320, heightDp = 320, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WelcomeOrbPreview() {
    HermesControlTheme {
        Surface {
            Box(modifier = Modifier.size(320.dp)) {
                ParticleSphere(
                    empty = true,
                    reduced = false,
                    elapsedMs = { 2400L },
                    amount = { 0f },
                )
            }
        }
    }
}
