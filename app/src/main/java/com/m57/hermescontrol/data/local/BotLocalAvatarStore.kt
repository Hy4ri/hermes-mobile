package com.m57.hermescontrol.data.local

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.exifinterface.media.ExifInterface
import com.m57.hermescontrol.data.model.BotAvatarMeta
import com.m57.hermescontrol.ui.chat.orientPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Device-local custom profile pictures for bots, one per connection + server profile (#2176).
 *
 * Images are copied into app-private storage (`filesDir/bot_avatars`) and never uploaded to
 * or serialized into the gateway. Resolution prefers the local picture over server/ui_meta
 * images, while preserving shape, color, and icon metadata.
 */
object BotLocalAvatarStore {
    const val MAX_EDGE_PX = 512
    const val MAX_SOURCE_BYTES = 25L * 1024L * 1024L
    private const val PREFS_NAME = "bot_local_avatars"
    private const val DIR_NAME = "bot_avatars"

    private var prefs: SharedPreferences? = null
    private var storageDir: File? = null
    private val _avatars = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Stored local avatar `file://` URIs, keyed by [key]. */
    val avatars: StateFlow<Map<String, String>> = _avatars.asStateFlow()

    fun init(context: Context) {
        val appContext = context.applicationContext
        val p = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val dir = File(appContext.filesDir, DIR_NAME)
        configure(p, dir)
    }

    private fun configure(
        preferences: SharedPreferences,
        dir: File,
    ) {
        prefs = preferences
        storageDir = dir
        val valid = mutableMapOf<String, String>()
        val staleKeys = mutableListOf<String>()
        preferences.all.forEach { (k, v) ->
            val raw = (v as? String)?.takeIf { it.isNotBlank() }
            if (raw == null) {
                staleKeys.add(k)
            } else {
                val file = fileFromUriString(raw)
                if (file != null && file.isFile && isInsideDir(file, dir)) {
                    valid[k] = raw
                } else {
                    staleKeys.add(k)
                }
            }
        }
        if (staleKeys.isNotEmpty()) {
            preferences.edit().apply { staleKeys.forEach { remove(it) } }.apply()
        }
        _avatars.value = valid
    }

    /** Stored local `file://` URI for one bot, or null when none is set. */
    fun get(
        connectionProfileId: String?,
        profileName: String?,
    ): String? = resolve(connectionProfileId, profileName, _avatars.value)

    /** Resolves a local `file://` URI from an [avatars] snapshot. */
    fun resolve(
        connectionProfileId: String?,
        profileName: String?,
        avatars: Map<String, String> = _avatars.value,
    ): String? = avatars[key(connectionProfileId, profileName)]?.takeIf { it.isNotBlank() }

    /**
     * Overlays [localUri] onto [avatar] for display, preserving shape/color/icon metadata.
     * Display only: never persist the returned metadata to the gateway.
     */
    fun withLocalAvatar(
        avatar: BotAvatarMeta?,
        localUri: String?,
    ): BotAvatarMeta? {
        val uri = localUri?.takeIf { it.isNotBlank() } ?: return avatar
        return (avatar ?: BotAvatarMeta()).copy(image_url = uri)
    }

    /**
     * Copies [sourceUri] into app-private storage, downscaled to [MAX_EDGE_PX] with EXIF
     * orientation applied, and saves it as the local avatar for the given bot.
     */
    suspend fun saveFromUri(
        context: Context,
        connectionProfileId: String?,
        profileName: String?,
        sourceUri: Uri,
    ): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = storageDir ?: error("BotLocalAvatarStore not initialized")
                if (!dir.exists() && !dir.mkdirs()) {
                    throw IOException("Could not create local avatar directory")
                }
                val tempSource = File.createTempFile("avatar-src-", ".tmp", dir)
                val tempOut = File.createTempFile("avatar-out-", ".tmp", dir)
                try {
                    val input =
                        context.contentResolver.openInputStream(sourceUri)
                            ?: throw IOException("Could not open selected image")
                    input.use { src ->
                        tempSource.outputStream().buffered().use { sink ->
                            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
                            var total = 0L
                            while (true) {
                                val read = src.read(buf)
                                if (read < 0) break
                                total += read
                                if (total > MAX_SOURCE_BYTES) {
                                    throw IOException("Selected image is too large")
                                }
                                sink.write(buf, 0, read)
                            }
                        }
                    }

                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(tempSource.path, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        throw IOException("Selected file is not a valid image")
                    }

                    val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE_PX)
                    val decoded =
                        BitmapFactory.decodeFile(
                            tempSource.path,
                            BitmapFactory.Options().apply { inSampleSize = sampleSize },
                        ) ?: throw IOException("Could not decode selected image")

                    val oriented =
                        try {
                            val orientation =
                                ExifInterface(tempSource.path)
                                    .getAttributeInt(
                                        ExifInterface.TAG_ORIENTATION,
                                        ExifInterface.ORIENTATION_NORMAL,
                                    )
                            orientPhoto(decoded, orientation)
                        } catch (_: IOException) {
                            decoded
                        }

                    val scaled = scaleDownIfNeeded(oriented, MAX_EDGE_PX)
                    try {
                        val written =
                            tempOut.outputStream().buffered().use { sink ->
                                scaled.compress(Bitmap.CompressFormat.PNG, 100, sink)
                            }
                        if (!written || tempOut.length() == 0L) {
                            throw IOException("Could not encode local avatar")
                        }
                    } finally {
                        if (scaled !== oriented && !scaled.isRecycled) scaled.recycle()
                        if (oriented !== decoded && !oriented.isRecycled) oriented.recycle()
                        if (!decoded.isRecycled) decoded.recycle()
                    }

                    val target =
                        File(
                            dir,
                            "${hashKey(key(connectionProfileId, profileName))}_${System.currentTimeMillis()}.png",
                        )
                    if (!tempOut.renameTo(target)) {
                        tempOut.copyTo(target, overwrite = true)
                        tempOut.delete()
                    }
                    setFile(connectionProfileId, profileName, target)
                } finally {
                    tempSource.delete()
                    if (tempOut.exists()) tempOut.delete()
                }
            }
        }

    /** Associates an already-saved file inside [storageDir] with the given bot. */
    @Synchronized
    fun setFile(
        connectionProfileId: String?,
        profileName: String?,
        file: File,
    ): String {
        val k = key(connectionProfileId, profileName)
        val uri = file.toURI().toString()
        val previous = _avatars.value[k]
        _avatars.value = _avatars.value + (k to uri)
        prefs?.edit()?.putString(k, uri)?.apply()
        if (previous != null && previous != uri) {
            deleteIfOwned(previous)
        }
        return uri
    }

    /** Removes the local avatar for the given bot and deletes its file from app storage. */
    @Synchronized
    fun remove(
        connectionProfileId: String?,
        profileName: String?,
    ) {
        val k = key(connectionProfileId, profileName)
        val previous = _avatars.value[k] ?: return
        _avatars.value = _avatars.value - k
        prefs?.edit()?.remove(k)?.apply()
        deleteIfOwned(previous)
    }

    /** Moves a local avatar entry after a server-side profile rename. */
    @Synchronized
    fun rename(
        connectionProfileId: String?,
        oldProfileName: String,
        newProfileName: String,
    ) {
        val oldKey = key(connectionProfileId, oldProfileName)
        val newKey = key(connectionProfileId, newProfileName)
        if (oldKey == newKey) return
        val existingUri = _avatars.value[oldKey] ?: return
        val overwrittenUri = _avatars.value[newKey]
        _avatars.value = (_avatars.value - oldKey) + (newKey to existingUri)
        prefs
            ?.edit()
            ?.remove(oldKey)
            ?.putString(newKey, existingUri)
            ?.apply()
        if (overwrittenUri != null && overwrittenUri != existingUri) {
            deleteIfOwned(overwrittenUri)
        }
    }

    @VisibleForTesting
    internal fun computeSampleSize(
        width: Int,
        height: Int,
        maxEdge: Int,
    ): Int {
        var sample = 1
        while (width / sample > maxEdge * 2 || height / sample > maxEdge * 2) {
            sample *= 2
        }
        return sample
    }

    private fun scaleDownIfNeeded(
        bitmap: Bitmap,
        maxEdge: Int,
    ): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val targetWidth = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetHeight = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    }

    private fun deleteIfOwned(uriString: String) {
        val dir = storageDir ?: return
        val file = fileFromUriString(uriString) ?: return
        if (isInsideDir(file, dir)) {
            file.delete()
        }
    }

    private fun fileFromUriString(uriString: String): File? =
        runCatching {
            val parsed = java.net.URI(uriString)
            if (parsed.scheme == "file") File(parsed) else null
        }.getOrNull()

    private fun isInsideDir(
        file: File,
        dir: File,
    ): Boolean =
        runCatching {
            val canonicalDir = dir.canonicalFile.toPath()
            val canonicalFile = file.canonicalFile.toPath()
            canonicalFile.startsWith(canonicalDir)
        }.getOrDefault(false)

    private fun hashKey(rawKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(rawKey.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    @VisibleForTesting
    internal fun key(
        connectionProfileId: String?,
        profileName: String?,
    ): String {
        val conn = connectionProfileId?.takeIf { it.isNotBlank() } ?: AuthManager.DEFAULT_PROFILE_ID
        val profile = profileName?.takeIf { it.isNotBlank() } ?: AuthManager.DEFAULT_PROFILE_ID
        return "${conn.length}:$conn|$profile"
    }

    @VisibleForTesting
    internal fun initForTest(
        preferences: SharedPreferences,
        dir: File,
    ) {
        configure(preferences, dir)
    }

    @VisibleForTesting
    internal fun resetForTest() {
        prefs = null
        storageDir = null
        _avatars.value = emptyMap()
    }
}
