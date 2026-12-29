package com.m57.hermescontrol.ui.chat.orb.welcome

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.chat.MessageProvenance
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.fullbleed.TranscriptUiState
import com.m57.hermescontrol.ui.chat.fullbleed.isSyntheticSystemRow
import com.m57.hermescontrol.ui.chat.fullbleed.isTimelineMarker
import com.m57.hermescontrol.ui.chat.orb.ORB_SIZE
import com.m57.hermescontrol.ui.chat.orb.Orb
import com.m57.hermescontrol.ui.pet.isReduceMotionEnabled
import kotlin.math.roundToInt

private const val DURATION_MS = 1100
private const val STEPS = 33

internal fun TranscriptUiState.canScatter(): Boolean {
    val first = messages.firstOrNull() ?: return false
    return !isLoading &&
        first.role == MessageRole.USER &&
        first.messageProvenance == MessageProvenance.LOCAL_PENDING &&
        !first.isTimelineMarker() &&
        !first.isSyntheticSystemRow()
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
    val reduced = remember(context, empty) { isReduceMotionEnabled(context) }
    val scatter = !empty && !reduced && !hasReplyError && transcript.canScatter()
    val amount = remember { Animatable(if (reduced) 0f else 1f) }
    LaunchedEffect(empty, scatter) {
        if (empty) present = true
        if (!reduced && (empty || scatter)) {
            amount.animateTo(if (empty) 0f else 1f, tween(DURATION_MS, easing = LinearEasing))
        }
        if (!empty) present = false
    }
    if (empty || scatter) ParticleSphere(empty) { amount.value }
}

@Composable
private fun ParticleSphere(
    empty: Boolean,
    amount: () -> Float,
) {
    // A finite Compose animation: at most 33 geometry updates per transition and none while idle.
    val step by remember(amount) { derivedStateOf { (amount() * STEPS).roundToInt() } }
    val sphere = remember { Orb.Searching.large(0.0) }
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
        val progress = step.toDouble() / STEPS
        val unit = size.minDimension / ORB_SIZE.toFloat()
        val origin = center - Offset(size.minDimension / 2, size.minDimension / 2)
        sphere.dust(progress).dots.forEach { dot ->
            drawCircle(
                color = color,
                radius = dot.r.toFloat() * unit,
                center = origin + Offset(dot.x.toFloat(), dot.y.toFloat()) * unit,
                alpha = (dot.alpha * (1 - dot.white) * (1 - progress)).toFloat().coerceIn(0f, 1f),
            )
        }
    }
}
