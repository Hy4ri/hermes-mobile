package com.m57.hermescontrol.data.pet

import com.m57.hermescontrol.data.local.DataScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

@Serializable
data class CachedPetMeta(
    val slug: String,
    val displayName: String,
    val spritesheetRevision: String,
    val mime: String? = null,
    val frameW: Int = PetUiInfo.DEFAULT_FRAME_W,
    val frameH: Int = PetUiInfo.DEFAULT_FRAME_H,
    val framesPerState: Int = PetUiInfo.DEFAULT_FRAMES_PER_STATE,
    val framesByState: Map<String, Int> = emptyMap(),
    val framesByRow: Map<String, Int> = emptyMap(),
    val loopMs: Int = PetUiInfo.DEFAULT_LOOP_MS,
    val scale: Float = PetUiInfo.DEFAULT_SCALE,
    val stateRows: List<String>? = null,
)

data class CachedPetSheet(
    val meta: CachedPetMeta,
    val imageBytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CachedPetSheet) return false
        return meta == other.meta && imageBytes.contentEquals(other.imageBytes)
    }

    override fun hashCode(): Int = 31 * meta.hashCode() + imageBytes.contentHashCode()
}

/**
 * Per-[DataScope] disk cache for the active pet's spritesheet and metadata.
 *
 * Stored under `<cacheRoot>/pets/<scopeHash>/` so switching profiles, servers, or
 * endpoints never leaks spritesheets across boundaries. Writing a new revision
 * cleans up older `.img` files in the same scope directory.
 */
class PetSheetCache(
    private val cacheRoot: File,
) {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun read(scope: DataScope): CachedPetSheet? {
        val dir = scopeDir(scope)
        val metaFile = File(dir, META_FILE)
        if (!metaFile.isFile) return null
        val meta =
            runCatching { json.decodeFromString<CachedPetMeta>(metaFile.readText()) }
                .getOrNull() ?: return null
        val imageFile = File(dir, imageFileName(meta.slug, meta.spritesheetRevision))
        if (!imageFile.isFile) return null
        val bytes = runCatching { imageFile.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        return CachedPetSheet(meta = meta, imageBytes = bytes)
    }

    fun write(
        scope: DataScope,
        meta: CachedPetMeta,
        imageBytes: ByteArray,
    ) {
        if (imageBytes.isEmpty()) return
        val dir = scopeDir(scope)
        dir.mkdirs()
        val targetName = imageFileName(meta.slug, meta.spritesheetRevision)
        val targetFile = File(dir, targetName)
        writeAtomically(targetFile, imageBytes)
        writeAtomically(File(dir, META_FILE), json.encodeToString(meta).toByteArray(Charsets.UTF_8))

        // Delete older revision image files for this scope.
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(IMG_SUFFIX) && file.name != targetName) {
                file.delete()
            }
        }
    }

    fun updateMeta(
        scope: DataScope,
        meta: CachedPetMeta,
    ) {
        val dir = scopeDir(scope)
        if (!dir.isDirectory) return
        val targetName = imageFileName(meta.slug, meta.spritesheetRevision)
        val targetFile = File(dir, targetName)
        if (!targetFile.isFile) {
            // Keep existing image bytes under the new revision filename when server reports unchanged sheet.
            val existing = dir.listFiles()?.firstOrNull { it.name.endsWith(IMG_SUFFIX) && it.isFile }
            if (existing != null && existing.name != targetName) {
                existing.renameTo(targetFile)
            }
        }
        writeAtomically(File(dir, META_FILE), json.encodeToString(meta).toByteArray(Charsets.UTF_8))
    }

    fun clear(scope: DataScope) {
        scopeDir(scope).deleteRecursively()
    }

    private fun scopeDir(scope: DataScope): File =
        File(File(cacheRoot, "pets"), sha256Short(scope.persistentKey("pet")))

    private fun imageFileName(
        slug: String,
        revision: String,
    ): String {
        val safeSlug = sanitize(slug).ifEmpty { "pet" }
        val safeRev = sanitize(revision).ifEmpty { "rev" }
        return "$safeSlug-$safeRev$IMG_SUFFIX"
    }

    private fun sanitize(value: String): String =
        value
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(64)

    private fun writeAtomically(
        target: File,
        bytes: ByteArray,
    ) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val META_FILE = "meta.json"
        const val IMG_SUFFIX = ".img"
    }
}
