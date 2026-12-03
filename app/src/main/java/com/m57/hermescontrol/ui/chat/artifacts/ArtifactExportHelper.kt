package com.m57.hermescontrol.ui.chat.artifacts

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.m57.hermescontrol.ui.chat.MediaExportHelper
import com.m57.hermescontrol.ui.chat.MediaSaveStrategy
import com.m57.hermescontrol.ui.chat.mediaSaveStrategy
import com.m57.hermescontrol.ui.chat.normalizeFrameworkMime
import java.io.File
import java.util.UUID

/**
 * Save/Share pipeline for chat artifacts (HTML / SVG / Mermaid source).
 *
 * The rendered preview is a one-shot WebView document; what the user keeps
 * is the *source* — written to a cache file first so the existing
 * [MediaExportHelper] MediaStore / SAF / FileProvider machinery (which
 * speaks `content://` URIs) can be reused instead of forked.
 */
object ArtifactExportHelper {
    /**
     * Thrown by [save] when the device needs the SAF create-document picker
     * (API 26–28): the [onSafPick] callback has been invoked and ownership of
     * completion (toast + busy flag) moves to the picker's result handler.
     * Using a control-flow exception keeps the caller's success path linear —
     * the alternative is a tri-state return that every caller must branch on.
     */
    class SafPickRequired : Exception()

    /**
     * Stages [artifact] source into `cache/artifact_share/<uuid>/<fileName>`
     * and returns the shareable `content://` URI, or null on failure.
     */
    fun stageForShare(
        context: Context,
        artifact: ArtifactModel,
    ): android.net.Uri? =
        runCatching {
            val dir = File(context.cacheDir, "artifact_share").also { it.mkdirs() }
            MediaExportHelper.sweepOldShareFiles(dir)
            val sessionDir = File(dir, UUID.randomUUID().toString()).also { it.mkdirs() }
            val file = File(sessionDir, sanitizeFileName(artifact.fileName))
            file.writeText(artifact.source)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()

    /** Builds an ACTION_SEND intent for the staged artifact file. */
    fun shareIntent(
        contentUri: android.net.Uri,
        artifact: ArtifactModel,
    ): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = normalizeFrameworkMime(artifact.kind.mimeType)
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, artifact.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    /**
     * Saves the artifact source to Downloads (API 29+) or invokes [onSafPick]
     * so the caller can launch the SAF create-document picker (API 26–28).
     *
     * Returns the MediaStore message on API 29+ after writing. On API 26–28
     * it invokes [onSafPick] and throws [SafPickRequired] — the picker's
     * result handler owns completion there (toast + busy flag).
     */
    suspend fun save(
        context: Context,
        artifact: ArtifactModel,
        onSafPick: (stagedUri: android.net.Uri, fileName: String, mime: String) -> Unit,
    ): String {
        val fileName = sanitizeFileName(artifact.fileName)
        return when (mediaSaveStrategy()) {
            MediaSaveStrategy.MEDIA_STORE -> {
                // Stage to a plain file, then stream via the media pipeline
                // (it accepts file paths — MediaStreamResolver handles them).
                val staged =
                    runCatching {
                        val dir = File(context.cacheDir, "artifact_share").also { it.mkdirs() }
                        val sessionDir = File(dir, UUID.randomUUID().toString()).also { it.mkdirs() }
                        File(sessionDir, fileName).also { it.writeText(artifact.source) }
                    }.getOrNull()
                        ?: throw java.io.IOException("Could not stage artifact for save")
                MediaExportHelper.saveMediaToDownloads(
                    context = context,
                    uri = staged.absolutePath,
                    fallbackMime = artifact.kind.mimeType,
                    displayName = fileName,
                )
            }

            MediaSaveStrategy.CREATE_DOCUMENT -> {
                val stagedUri =
                    stageForShare(context, artifact)
                        ?: throw java.io.IOException("Could not stage artifact for save")
                onSafPick(stagedUri, fileName, normalizeFrameworkMime(artifact.kind.mimeType))
                throw SafPickRequired()
            }
        }
    }

    internal fun sanitizeFileName(name: String): String {
        val leaf = name.split('/', '\\').lastOrNull { it.isNotBlank() } ?: "artifact"
        return leaf
            .replace(Regex("[^A-Za-z0-9_\\-.]"), "_")
            .trim('_', '.')
            .take(60)
            .ifBlank { "artifact" }
    }
}
