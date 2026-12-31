package com.m57.hermescontrol.plugins

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.net.URI
import java.util.Locale

/**
 * Safe Android bridge for plugin-initiated exports (`blob:` / `data:` downloads like
 * `hermes-genui` PNG/CSV/Markdown/JSON exports), clipboard copies, and external URLs.
 */
object PluginExportBridge {
    private const val TAG = "PluginExportBridge"
    private const val MAX_EXPORT_BYTES = 16 * 1024 * 1024 // 16 MiB cap

    private val ALLOWED_EXTERNAL_SCHEMES = setOf("https", "http", "mailto")

    fun isSafeExternalUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        return scheme in ALLOWED_EXTERNAL_SCHEMES
    }

    fun openExternalUrl(
        context: Context,
        url: String,
    ): Boolean {
        if (!isSafeExternalUrl(url)) {
            Log.w(TAG, "Blocked unsafe external URL scheme: ${url.take(48)}")
            return false
        }
        return try {
            val intent =
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No activity for external URL: ${e.message}")
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Blocked opening external URL: ${e.message}")
            false
        }
    }

    fun copyToClipboard(
        context: Context,
        text: String,
        label: String = "Hermes Plugin",
    ) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        }.onFailure {
            Log.w(TAG, "Clipboard copy failed: ${it.message}")
        }
    }

    fun sanitizeFilename(raw: String?): String {
        val base =
            raw
                ?.trim()
                .orEmpty()
                .substringAfterLast('/')
                .substringAfterLast('\\')
        val cleaned = base.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.')
        return cleaned.takeIf { it.isNotEmpty() }?.take(120) ?: "export.bin"
    }

    /**
     * Saves a base64-encoded export payload into Downloads (API 29+) or shares via FileProvider.
     * Returns the saved filename on success or null on failure.
     */
    fun exportBase64(
        context: Context,
        filename: String,
        mimeType: String,
        base64Data: String,
        shareAfterSave: Boolean = true,
    ): String? {
        val safeName = sanitizeFilename(filename)
        val safeMime = mimeType.substringBefore(';').trim().ifEmpty { "application/octet-stream" }
        val bytes =
            runCatching { Base64.decode(base64Data, Base64.DEFAULT) }.getOrElse {
                Log.w(TAG, "Invalid base64 export payload: ${it.message}")
                return null
            }
        if (bytes.isEmpty() || bytes.size > MAX_EXPORT_BYTES) {
            Log.w(TAG, "Rejected export payload of size ${bytes.size}")
            return null
        }

        // Write to MediaStore Downloads on Android 10+ so the user always gets a durable copy
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values =
                    ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, safeMime)
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Hermes")
                    }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                }
            }.onFailure {
                Log.w(TAG, "MediaStore download save failed: ${it.message}")
            }
        }

        if (shareAfterSave) {
            runCatching {
                val exportDir = File(context.cacheDir, "plugin-exports").apply { mkdirs() }
                val outFile = File(exportDir, safeName)
                outFile.writeBytes(bytes)
                val uri =
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        outFile,
                    )
                val share =
                    Intent(Intent.ACTION_SEND).apply {
                        type = safeMime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, safeName)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                val chooser =
                    Intent.createChooser(share, safeName).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                context.startActivity(chooser)
            }.onFailure {
                Log.w(TAG, "Share sheet failed for $safeName: ${it.message}")
            }
        }
        return safeName
    }
}
