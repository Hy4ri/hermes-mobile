package com.m57.hermescontrol.ui.pet

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.pet.PetUiInfo
import com.m57.hermescontrol.theme.HermesControlTheme

/**
 * Generates a small deterministic 9-row Codex fixture spritesheet (16x16 per cell)
 * where each row has a distinct color + pixel face so preview renders verify row slicing.
 */
internal fun createPreviewPetBitmap(
    frameW: Int = 24,
    frameH: Int = 26,
    cols: Int = 6,
    rows: Int = 9,
): ImageBitmap {
    val bmp = Bitmap.createBitmap(frameW * cols, frameH * rows, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val rowColors =
        intArrayOf(
            0xFF7CB342.toInt(), // idle - green
            0xFF29B6F6.toInt(), // running-right - sky
            0xFF26C6DA.toInt(), // running-left - cyan
            0xFFFFCA28.toInt(), // waving - amber
            0xFFAB47BC.toInt(), // jumping - purple
            0xFFEF5350.toInt(), // failed - red
            0xFFFFA726.toInt(), // waiting - orange
            0xFF42A5F5.toInt(), // running - blue
            0xFF5C6BC0.toInt(), // review - indigo
        )
    val bodyPaint = Paint().apply { isAntiAlias = false }
    val eyePaint =
        Paint().apply {
            isAntiAlias = false
            color = 0xFF1A1A1A.toInt()
        }
    for (r in 0 until rows) {
        bodyPaint.color = rowColors[r % rowColors.size]
        for (c in 0 until cols) {
            val left = c * frameW + 4f
            val top = r * frameH + 6f
            canvas.drawRect(left, top, left + frameW - 8f, top + frameH - 8f, bodyPaint)
            // Eyes facing left
            canvas.drawRect(left + 3f, top + 5f, left + 6f, top + 8f, eyePaint)
            canvas.drawRect(left + 9f, top + 5f, left + 12f, top + 8f, eyePaint)
        }
    }
    return bmp.asImageBitmap()
}

internal fun previewPetInfo(): PetUiInfo =
    PetUiInfo(
        enabled = true,
        slug = "boba",
        displayName = "Boba",
        spritesheetRevision = "preview:1",
        scale = 2.6f,
        frameW = 24,
        frameH = 26,
        framesPerState = 6,
        loopMs = 1100,
        stateRows = PetSheetLayout.CODEX_STATE_ROWS,
        bitmap = createPreviewPetBitmap(),
    )

@Preview(name = "PetSprite States Light", showBackground = true)
@Preview(name = "PetSprite States Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PetSpriteStatesPreview() {
    HermesControlTheme {
        val info = remember { previewPetInfo() }
        Surface(color = MaterialTheme.colorScheme.background) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    PetState.IDLE,
                    PetState.RUN,
                    PetState.REVIEW,
                    PetState.WAITING,
                    PetState.WAVE,
                    PetState.FAILED,
                ).forEach { st ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        PetSprite(info = info, state = st, widthDp = 48.dp, reduceMotion = true)
                        Text(text = st.wireName, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
