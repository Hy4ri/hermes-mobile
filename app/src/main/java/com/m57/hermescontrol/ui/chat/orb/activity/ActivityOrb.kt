package com.m57.hermescontrol.ui.chat.orb.activity

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.m57.hermescontrol.ui.chat.orb.ORB_SIZE
import com.m57.hermescontrol.ui.chat.orb.Orb
import com.m57.hermescontrol.ui.chat.orb.OrbFrame
import com.m57.hermescontrol.ui.chat.orb.blend
import com.m57.hermescontrol.ui.chat.orb.smooth
import com.m57.hermescontrol.ui.pet.isReduceMotionEnabled
import kotlinx.coroutines.delay
import kotlin.math.pow

private const val FRAME_MS = 34L
private const val HOLD_MS = 3400L
private const val MORPH_MS = 800L
private const val PERIOD_MS = HOLD_MS + MORPH_MS

/** One continuous timeline per live tail, independent of tool and token events. */
internal fun activityFrame(elapsedMs: Long): OrbFrame {
    val index = (elapsedMs / PERIOD_MS % Orb.entries.size).toInt()
    val seconds = elapsedMs / 1000.0
    val current = Orb.entries[index]
    val frame = current.frame(seconds * current.speed)
    val transition = elapsedMs % PERIOD_MS - HOLD_MS
    if (transition <= 0) return frame
    val next = Orb.entries[(index + 1) % Orb.entries.size]
    return blend(frame, next.frame(seconds * next.speed), smooth(transition.toDouble() / MORPH_MS))
}

@Composable
internal fun ActivityOrb(
    listState: LazyListState,
    contentDescription: String? = null,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val elapsed = remember { mutableLongStateOf(0L) }
    // Prefetched and retained lazy items can be composed outside the viewport.
    val visible by remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.any { it.key == "agent_status" } }
    }
    LaunchedEffect(lifecycle, visible, context) {
        if (!visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (isReduceMotionEnabled(context)) {
                elapsed.longValue = 0L
                return@repeatOnLifecycle
            }
            var previous = SystemClock.uptimeMillis()
            while (true) {
                delay(FRAME_MS)
                val now = SystemClock.uptimeMillis()
                elapsed.longValue += now - previous
                previous = now
            }
        }
    }
    val ink = MaterialTheme.colorScheme.primary
    val canvasModifier =
        if (contentDescription != null) {
            Modifier.size(20.dp).semantics { this.contentDescription = contentDescription }
        } else {
            Modifier.size(20.dp)
        }
    Canvas(modifier = canvasModifier) {
        val unit = size.minDimension / ORB_SIZE.toFloat()
        val frame = activityFrame(elapsed.longValue).visible()
        frame.lines.forEach {
            drawLine(
                color = ink.faded(it.white, it.alpha),
                start = Offset(it.x1.toFloat(), it.y1.toFloat()) * unit,
                end = Offset(it.x2.toFloat(), it.y2.toFloat()) * unit,
                strokeWidth = it.width.toFloat() * unit,
            )
        }
        frame.dots.forEach {
            drawCircle(
                color = ink.faded(it.white, it.alpha),
                radius = it.r.toFloat() * unit,
                center = Offset(it.x.toFloat(), it.y.toFloat()) * unit,
            )
        }
    }
}

private fun Color.faded(
    white: Double,
    opacity: Double,
) = copy(alpha = ((1 - white.coerceIn(0.0, 1.0)).pow(0.38) * opacity).toFloat().coerceIn(0f, 1f))
