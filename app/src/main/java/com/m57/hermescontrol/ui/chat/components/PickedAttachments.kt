package com.m57.hermescontrol.ui.chat.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import com.m57.hermescontrol.data.model.Attachment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Describes the files a picker returned. One that cannot be read is skipped. */
internal fun readPickedAttachments(
    context: Context,
    uris: List<Uri>,
): List<Attachment> =
    uris.mapNotNull { uri ->
        runCatching {
            var name = uri.lastPathSegment ?: "file"
            var size = 0L
            context.contentResolver
                .query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
            Attachment(
                uri = uri.toString(),
                name = name,
                mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream",
                size = size,
            )
        }.onFailure { error ->
            Log.w("ChatScreen", "Skipping unreadable picked attachment", error)
        }.getOrNull()
    }

/** An empty private file for the camera app to write to. */
internal fun createCameraPhotoUri(context: Context): Uri {
    val photoFile = File.createTempFile("camera_${timeStamp()}_", ".jpg", context.cacheDir)
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
}

/** The photo the camera app wrote to [uri], which came from [createCameraPhotoUri]. */
internal fun cameraPhotoAttachment(
    context: Context,
    uri: Uri,
): Attachment {
    val inputStream = context.contentResolver.openInputStream(uri)
    val size = inputStream?.use { it.available().toLong() } ?: 0L
    return Attachment(uri = uri.toString(), name = "photo_${timeStamp()}.jpg", mimeType = "image/jpeg", size = size)
}

private fun timeStamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
