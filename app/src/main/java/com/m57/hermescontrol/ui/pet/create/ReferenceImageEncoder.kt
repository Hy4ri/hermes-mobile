package com.m57.hermescontrol.ui.pet.create

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.math.max
import kotlin.math.roundToInt

data class EncodedReferenceImage(
    val dataUri: String,
    val mimeType: String,
    val byteCount: Int,
    val width: Int,
    val height: Int,
)

/**
 * Downscales a user-picked or captured reference photo to at most [MAX_LONG_EDGE_PX] on the
 * long edge, applies EXIF orientation while stripping all EXIF metadata on re-encode, caps
 * the payload under [MAX_ENCODED_BYTES] (4 MiB, well below the 16 MiB outbound WS cap), and
 * returns a `data:` URL.
 */
object ReferenceImageEncoder {
    const val MAX_LONG_EDGE_PX = 1024
    const val MAX_ENCODED_BYTES = 4 * 1024 * 1024

    private val jpegQualities = intArrayOf(90, 82, 74, 65, 55, 45)

    fun computeScaledSize(
        width: Int,
        height: Int,
        maxLongEdge: Int = MAX_LONG_EDGE_PX,
    ): Pair<Int, Int> {
        require(width > 0 && height > 0) { "Image dimensions must be positive: ${width}x$height" }
        require(maxLongEdge > 0) { "maxLongEdge must be positive: $maxLongEdge" }
        val longEdge = max(width, height)
        if (longEdge <= maxLongEdge) return width to height
        val scale = maxLongEdge.toDouble() / longEdge.toDouble()
        val scaledW = (width * scale).roundToInt().coerceAtLeast(1)
        val scaledH = (height * scale).roundToInt().coerceAtLeast(1)
        return scaledW to scaledH
    }

    fun computeInSampleSize(
        width: Int,
        height: Int,
        maxLongEdge: Int = MAX_LONG_EDGE_PX,
    ): Int {
        var sample = 1
        val longEdge = max(width, height)
        while (longEdge / (sample * 2) >= maxLongEdge) {
            sample *= 2
        }
        return sample
    }

    internal fun encodeWithSizeCap(
        width: Int,
        height: Int,
        hasAlpha: Boolean,
        maxLongEdge: Int = MAX_LONG_EDGE_PX,
        maxBytes: Int = MAX_ENCODED_BYTES,
        encodePng: (targetWidth: Int, targetHeight: Int) -> ByteArray?,
        encodeJpeg: (targetWidth: Int, targetHeight: Int, quality: Int) -> ByteArray?,
    ): EncodedReferenceImage {
        val (targetW, targetH) = computeScaledSize(width, height, maxLongEdge)

        if (hasAlpha) {
            val pngBytes = encodePng(targetW, targetH)
            if (pngBytes != null && pngBytes.isNotEmpty() && pngBytes.size <= maxBytes) {
                return buildResult("image/png", pngBytes, targetW, targetH)
            }
        }

        for (quality in jpegQualities) {
            val jpegBytes = encodeJpeg(targetW, targetH, quality)
            if (jpegBytes != null && jpegBytes.isNotEmpty() && jpegBytes.size <= maxBytes) {
                return buildResult("image/jpeg", jpegBytes, targetW, targetH)
            }
        }

        throw IllegalArgumentException("Reference image exceeds the 4 MiB upload limit")
    }

    private fun buildResult(
        mimeType: String,
        bytes: ByteArray,
        width: Int,
        height: Int,
    ): EncodedReferenceImage {
        val encoded = Base64.getEncoder().encodeToString(bytes)
        return EncodedReferenceImage(
            dataUri = "data:$mimeType;base64,$encoded",
            mimeType = mimeType,
            byteCount = bytes.size,
            width = width,
            height = height,
        )
    }

    suspend fun encodeUri(
        context: Context,
        uri: Uri,
    ): EncodedReferenceImage =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver

            val orientation =
                runCatching {
                    resolver.openInputStream(uri)?.use { stream ->
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL,
                        )
                    } ?: ExifInterface.ORIENTATION_NORMAL
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            } ?: throw IllegalArgumentException("Could not open selected image")

            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            if (rawW <= 0 || rawH <= 0) {
                throw IllegalArgumentException("Selected file is not a valid image")
            }

            val decodeOpts =
                BitmapFactory.Options().apply {
                    inSampleSize = computeInSampleSize(rawW, rawH, MAX_LONG_EDGE_PX)
                }
            val decoded =
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: throw IllegalArgumentException("Could not decode selected image")

            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) {
                decoded.recycle()
            }

            try {
                val (targetW, targetH) = computeScaledSize(oriented.width, oriented.height, MAX_LONG_EDGE_PX)
                val scaled =
                    if (oriented.width != targetW || oriented.height != targetH) {
                        Bitmap.createScaledBitmap(oriented, targetW, targetH, true)
                    } else {
                        oriented
                    }
                try {
                    encodeWithSizeCap(
                        width = scaled.width,
                        height = scaled.height,
                        hasAlpha = scaled.hasAlpha(),
                        encodePng = { _, _ -> compressBitmap(scaled, Bitmap.CompressFormat.PNG, 100) },
                        encodeJpeg = { _, _, quality -> compressBitmap(scaled, Bitmap.CompressFormat.JPEG, quality) },
                    )
                } finally {
                    if (scaled !== oriented) {
                        scaled.recycle()
                    }
                }
            } finally {
                oriented.recycle()
            }
        }

    private fun compressBitmap(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        quality: Int,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(format, quality, out)
        return out.toByteArray()
    }

    private fun applyExifOrientation(
        bitmap: Bitmap,
        orientation: Int,
    ): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                matrix.setScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_180 -> {
                matrix.setRotate(180f)
            }

            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setScale(1f, -1f)
            }

            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_90 -> {
                matrix.setRotate(90f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_270 -> {
                matrix.setRotate(-90f)
            }

            else -> {
                return bitmap
            }
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
