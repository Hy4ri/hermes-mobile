package com.m57.hermescontrol.ui.pet

import android.content.Context
import android.net.Uri
import java.io.IOException
import java.io.OutputStream
import java.util.Base64

data class PendingPetExport(
    val slug: String,
    val filename: String,
    val zipBase64: String,
)

/**
 * Decodes a gateway `pet.export` base64 zip payload and writes it to an output stream
 * (typically opened from a Storage Access Framework `CreateDocument` [Uri]).
 */
object PetExport {
    const val MIME_TYPE_ZIP = "application/zip"

    fun decodeAndWrite(
        zipBase64: String,
        openOutputStream: () -> OutputStream?,
    ): Result<Int> {
        val cleaned = zipBase64.trim()
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Empty export payload"))
        }
        val bytes =
            try {
                Base64.getDecoder().decode(cleaned)
            } catch (e: IllegalArgumentException) {
                return Result.failure(IllegalArgumentException("Invalid base64 export payload", e))
            }
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Empty export archive"))
        }
        return try {
            val stream =
                openOutputStream()
                    ?: return Result.failure(IOException("Could not open destination file for writing"))
            stream.use { out ->
                out.write(bytes)
                out.flush()
            }
            Result.success(bytes.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun writeToUri(
        context: Context,
        uri: Uri,
        zipBase64: String,
    ): Result<Int> =
        decodeAndWrite(zipBase64) {
            context.contentResolver.openOutputStream(uri)
        }
}
