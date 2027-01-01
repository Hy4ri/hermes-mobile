package com.m57.hermescontrol.assistant.panel

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import com.m57.hermescontrol.assistant.deleteScreenCaptureFile
import com.m57.hermescontrol.assistant.screenCaptureDirectory
import com.m57.hermescontrol.assistant.writeScreenCapture
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.ui.chat.MAX_CHAT_ATTACHMENT_BYTES
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * JPEG bytes for one screenshot, or null when the bitmap is empty or cannot be kept under the attachment limit.
 * The system bitmap is not recycled and is not logged. A hardware bitmap is copied first because it cannot be
 * compressed in place.
 */
internal fun bitmapToJpeg(
    bitmap: Bitmap,
    maxBytes: Long = MAX_CHAT_ATTACHMENT_BYTES,
): ByteArray? {
    if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
    val software =
        if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        } else {
            bitmap
        }
    try {
        for (quality in intArrayOf(85, 70, 50, 30)) {
            val out = ByteArrayOutputStream()
            val wrote =
                try {
                    software.compress(Bitmap.CompressFormat.JPEG, quality, out)
                } catch (_: Exception) {
                    false
                }
            if (wrote && out.size() > 0 && out.size().toLong() <= maxBytes) return out.toByteArray()
        }
        return null
    } finally {
        if (software !== bitmap) software.recycle()
    }
}

/**
 * Copies [bytes] into the app's private cache and returns a chip for them. Nothing is written to the gallery.
 * A failed write leaves no file.
 */
internal suspend fun readScreenCapture(
    context: Context,
    bytes: ByteArray,
    displayName: String,
): PanelPicked {
    // Keep ownership across the dispatcher handoff: cancellation may discard its return value.
    var stagedFile: File? = null
    try {
        val picked =
            withContext(Dispatchers.IO) {
                val file =
                    writeScreenCapture(screenCaptureDirectory(context.cacheDir), bytes)
                        ?: return@withContext PanelPicked(emptyList())
                stagedFile = file
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                PanelPicked(
                    listOf(
                        Attachment(
                            uri = uri.toString(),
                            name = displayName,
                            mimeType = "image/jpeg",
                            size = file.length(),
                        ),
                    ),
                )
            }
        stagedFile = null // The caller now owns it; no suspension between transfer and return.
        return picked
    } finally {
        stagedFile?.let { file -> withContext(NonCancellable + Dispatchers.IO) { deleteScreenCaptureFile(file) } }
    }
}
