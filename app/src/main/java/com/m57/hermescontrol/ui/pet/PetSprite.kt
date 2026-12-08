package com.m57.hermescontrol.ui.pet

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.m57.hermescontrol.data.pet.PetUiInfo
import kotlinx.coroutines.delay

/**
 * Checks whether Android's system "Remove animations" setting is active
 * (`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`).
 */
fun isReduceMotionEnabled(context: Context): Boolean =
    runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }.getOrDefault(false)

/**
 * Draws the active pet's spritesheet frame on a Compose [Canvas] using nearest-neighbor
 * filtering ([FilterQuality.None]) so pixel art stays crisp.
 *
 * Frame ticking runs only while the lifecycle is [Lifecycle.State.RESUMED] and pauses
 * on frame 0 when Android's "Remove animations" setting is enabled.
 */
@Composable
fun PetSprite(
    info: PetUiInfo,
    state: PetState,
    modifier: Modifier = Modifier,
    rowNameOverride: String? = null,
    mirrored: Boolean = false,
    widthDp: Dp = PetSheetLayout.displayWidthDp(info.frameW, info.scale).dp,
    reduceMotion: Boolean? = null,
) {
    val bitmap = info.bitmap ?: return
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val effectiveReduceMotion = reduceMotion ?: remember(context) { isReduceMotionEnabled(context) }

    val resolved =
        remember(info, state, rowNameOverride, bitmap.height) {
            if (rowNameOverride != null) {
                PetSheetLayout.resolveRowName(info, rowNameOverride, bitmap.height)
            } else {
                PetSheetLayout.resolveRow(info, state, bitmap.height)
            }
        }

    val aspect = resolved.frameH.toFloat() / resolved.frameW.toFloat()
    val heightDp = widthDp * aspect

    var frameIndex by remember(resolved.rowIndex, resolved.frameCount, effectiveReduceMotion) {
        mutableIntStateOf(0)
    }

    LaunchedEffect(
        resolved.rowIndex,
        resolved.frameCount,
        info.loopMs,
        effectiveReduceMotion,
        lifecycleOwner,
    ) {
        frameIndex = 0
        if (effectiveReduceMotion || resolved.frameCount <= 1) return@LaunchedEffect
        val frameDelayMs = (info.loopMs.coerceAtLeast(100) / resolved.frameCount).coerceAtLeast(32).toLong()
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(frameDelayMs)
                frameIndex = (frameIndex + 1) % resolved.frameCount
            }
        }
    }

    Canvas(modifier = modifier.size(width = widthDp, height = heightDp)) {
        val maxCols = (bitmap.width / resolved.frameW).coerceAtLeast(1)
        val clampedCol = frameIndex.coerceIn(0, maxCols - 1)
        val maxRows = (bitmap.height / resolved.frameH).coerceAtLeast(1)
        val clampedRow = resolved.rowIndex.coerceIn(0, maxRows - 1)

        val srcOffset = IntOffset(clampedCol * resolved.frameW, clampedRow * resolved.frameH)
        val srcSize = IntSize(resolved.frameW, resolved.frameH)
        val dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))

        if (mirrored) {
            withTransform({
                scale(scaleX = -1f, scaleY = 1f, pivot = center)
            }) {
                drawImage(
                    image = bitmap,
                    srcOffset = srcOffset,
                    srcSize = srcSize,
                    dstSize = dstSize,
                    filterQuality = FilterQuality.None,
                )
            }
        } else {
            drawImage(
                image = bitmap,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstSize = dstSize,
                filterQuality = FilterQuality.None,
            )
        }
    }
}
