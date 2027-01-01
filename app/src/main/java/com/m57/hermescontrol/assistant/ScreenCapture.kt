package com.m57.hermescontrol.assistant

import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * One screenshot for the panel's Screen action.
 *
 * Assist data stays disabled. Android may supply an unlocked gesture preview, held only in [GestureScreen] until
 * lock, panel close or its ten-minute timeout. The fallback capture below needs a one-time token from a Screen tap.
 *
 * onPrepareShow (and, on API 34+, the
 * service's onPrepareToShowSession) runs before the system reads the disabled-context flags for that show. A null or
 * empty bitmap means screenshots are off, or the app underneath is protected. The capture show turns its own window
 * off, and the panel activity moves behind the current app first: the screenshot is of the focused activity, not of
 * what is composited behind a translucent window.
 */
internal const val SCREEN_CAPTURE_DIRECTORY = "screen_captures"

internal const val SCREEN_CAPTURE_TOKEN = "hm_screen_capture"

private val SCREEN_CAPTURE_FILE =
    Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\.jpg")

/** Shown only when this app is the assistant and the phone is unlocked. */
internal fun canOfferScreenCapture(
    isActiveAssistant: Boolean,
    isPhoneUnlocked: Boolean,
): Boolean = isActiveAssistant && isPhoneUnlocked

/**
 * Flags passed to setDisabledShowContext for a panel gesture or an explicit fallback capture.
 */
internal fun disabledShowContext(
    allowScreenshot: Boolean,
    assistFlag: Int,
    screenshotFlag: Int,
): Int = if (allowScreenshot) assistFlag else assistFlag or screenshotFlag

/** The one token a capture show must present. A gesture, or a second show, does not match. */
internal class ScreenCapturePermit {
    private var token: String? = null

    fun issue(): String {
        val issued = UUID.randomUUID().toString()
        token = issued
        return issued
    }

    fun allows(presented: String?): Boolean = presented != null && presented == token

    /** True once. A mismatch leaves the outstanding token in place, so a gesture cannot burn it. */
    fun claim(presented: String?): Boolean {
        if (!allows(presented)) return false
        token = null
        return true
    }

    fun clear() {
        token = null
    }
}

internal fun screenCaptureDirectory(cacheDir: File): File = File(cacheDir, SCREEN_CAPTURE_DIRECTORY)

internal fun isScreenCapturePath(path: String): Boolean {
    val slash = path.lastIndexOf('/')
    if (slash <= 0) return false
    val name = path.substring(slash + 1).substringBefore('?')
    if (!SCREEN_CAPTURE_FILE.matches(name)) return false
    val parent = path.substring(0, slash)
    return parent.endsWith("/$SCREEN_CAPTURE_DIRECTORY") || parent.endsWith("\\$SCREEN_CAPTURE_DIRECTORY")
}

/** The cache file named by a content Uri this app created, or null when [uri] is anything else. */
internal fun screenCaptureFileFromUri(
    cacheDir: File,
    uri: String,
): File? {
    if (!isScreenCapturePath(uri)) return null
    val name = uri.substringAfterLast('/').substringBefore('?')
    val file = File(screenCaptureDirectory(cacheDir), name)
    return file.takeIf { isScreenCapturePath(it.path) }
}

/**
 * Writes [bytes] into the private cache folder and nowhere else. Empty input, a bad id, or the wrong folder writes
 * nothing. The name is a random id, never a path taken from outside.
 */
internal fun writeScreenCapture(
    directory: File,
    bytes: ByteArray,
    newId: () -> String = { UUID.randomUUID().toString() },
): File? {
    if (bytes.isEmpty() || directory.name != SCREEN_CAPTURE_DIRECTORY) return null
    val name = "${newId()}.jpg"
    if (!SCREEN_CAPTURE_FILE.matches(name)) return null
    if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) return null
    val file = File(directory, name)
    return try {
        file.writeBytes(bytes)
        file.takeIf { it.isFile && it.length() > 0L && isScreenCapturePath(it.path) }
    } catch (_: IOException) {
        if (isScreenCapturePath(file.path)) file.delete()
        null
    }
}

/** Deletes a file only when it is one of ours. Anything else is left untouched. */
internal fun deleteScreenCaptureFile(file: File): Boolean {
    if (!isScreenCapturePath(file.path)) return false
    return file.isFile && file.delete()
}

/** Deletes the screen pictures named by [uris]. A photo, a file, or a missing picture is left untouched. */
internal fun discardScreenCaptureUris(
    cacheDir: File,
    uris: Iterable<String>,
) {
    for (uri in uris) {
        screenCaptureFileFromUri(cacheDir, uri)?.let { deleteScreenCaptureFile(it) }
    }
}

/**
 * The in-process handoff between the panel and the capture session. All of it is main-thread: the session callbacks
 * are delivered on the main looper, and the panel calls in from its activity.
 */
internal object ScreenCaptures {
    private val permit = ScreenCapturePermit()
    private var onBytes: ((ByteArray?) -> Unit)? = null
    private var onDone: (() -> Unit)? = null
    private var sessionFinisher: ((Boolean) -> Unit)? = null
    private var settled = false
    private var launchStarted = false
    private var expectingReturn = false
    private var issued: String? = null

    /** Starts one attempt. A later tap replaces an attempt that already settled; it does not stack. */
    fun arm(
        onBytes: (ByteArray?) -> Unit,
        onDone: () -> Unit,
    ): String {
        this.onBytes = onBytes
        this.onDone = onDone
        sessionFinisher = null
        settled = false
        launchStarted = false
        expectingReturn = false
        issued = permit.issue()
        return issued ?: ""
    }

    fun token(): String? = issued?.takeIf { permit.allows(it) }

    /** True the first time the hidden panel is ready to ask for the picture. */
    fun markLaunch(): Boolean {
        if (settled || launchStarted || issued == null) return false
        launchStarted = true
        return true
    }

    fun allows(token: String?): Boolean = !settled && permit.allows(token)

    fun claim(token: String?): Boolean {
        if (settled || !permit.claim(token)) return false
        issued = null
        return true
    }

    /** True while a capture is waiting, so a gesture must not open the panel or start a call. */
    fun blocksGesture(): Boolean = !settled && (onBytes != null || sessionFinisher != null)

    fun attachSession(finisher: (bringBack: Boolean) -> Unit) {
        if (settled) {
            finisher(false)
        } else {
            sessionFinisher = finisher
        }
    }

    /** The picture, or null when there was none. Brings the panel back exactly once. */
    fun deliver(bytes: ByteArray?) {
        if (settled) return
        settled = true
        val callback = onBytes
        onBytes = null
        issued = null
        permit.clear()
        callback?.invoke(bytes)
        finish(bringBack = true)
    }

    /**
     * Ends the attempt with no picture. [bringBack] is false when the panel is already going away on its own, so a
     * capture session must not start it again.
     */
    fun abandon(bringBack: Boolean) {
        if (settled) return
        settled = true
        val callback = onBytes
        onBytes = null
        issued = null
        permit.clear()
        if (bringBack) callback?.invoke(null)
        finish(bringBack)
    }

    fun noteReturn() {
        expectingReturn = true
    }

    fun consumeReturn(): Boolean {
        val was = expectingReturn
        expectingReturn = false
        return was
    }

    fun resetForTest() {
        permit.clear()
        onBytes = null
        onDone = null
        sessionFinisher = null
        settled = false
        launchStarted = false
        expectingReturn = false
        issued = null
    }

    private fun finish(bringBack: Boolean) {
        val finisher = sessionFinisher
        sessionFinisher = null
        launchStarted = false
        if (finisher != null) {
            finisher(bringBack)
        } else if (bringBack) {
            onDone?.invoke()
        }
        onDone = null
    }
}
