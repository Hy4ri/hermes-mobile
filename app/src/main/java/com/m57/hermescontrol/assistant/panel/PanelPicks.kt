package com.m57.hermescontrol.assistant.panel

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.share.SHARE_INBOX_DIRECTORY
import com.m57.hermescontrol.share.isAcceptableShareUri
import com.m57.hermescontrol.ui.chat.components.cameraPhotoAttachment
import com.m57.hermescontrol.ui.chat.components.readPickedAttachments
import com.m57.hermescontrol.ui.chat.stagePastedImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal enum class PanelPick { CAMERA, PHOTOS, FILES, SCREEN }

/** Why nothing, or not everything, was attached. */
internal enum class PanelPickProblem {
    /** The agent, login or chat is not the one it was picked for. */
    DROPPED,
    FAILED,
    NOT_READY,

    /** The screen picture was empty, late, or never came back. */
    SCREEN,
}

internal class PanelPicked(
    val attachments: List<Attachment>,
    /** False when a chosen file could not be read. */
    val isComplete: Boolean = true,
)

/** The agent's skills that are turned on. [items] is null while they load and when they could not be loaded. */
internal data class PanelSkills(
    val items: List<Skill>? = null,
    val hasFailed: Boolean = false,
)

/** The agent's plugins. [items] is null while they load and when they could not be loaded. */
internal data class PanelPlugins(
    val items: List<PluginInfo>? = null,
    val hasFailed: Boolean = false,
)

/**
 * Reads what a picker returned. Every file is copied into the private cache, with no size cap, because Android takes
 * the permission to read it back when the panel closes, while the chip can go on in the full app. A file the inline
 * path refuses is uploaded over HTTP when it is sent.
 */
internal suspend fun readPanelPicks(
    context: Context,
    uris: List<Uri>,
): PanelPicked =
    withContext(Dispatchers.IO) {
        val acceptable = uris.filter { isAcceptableShareUri(it.toString(), "${context.packageName}.fileprovider") }
        val picked = readPickedAttachments(context, acceptable)
        PanelPicked(picked.map { it.copiedToCache(context) }, isComplete = picked.size == uris.size)
    }

/** The photo a camera app wrote. Its file is this app's own, so it needs no copy. */
internal suspend fun readPanelPhoto(
    context: Context,
    photo: Uri?,
): PanelPicked =
    withContext(Dispatchers.IO) {
        PanelPicked(listOfNotNull(photo?.let { runCatching { cameraPhotoAttachment(context, it) }.getOrNull() }))
    }

private fun Attachment.copiedToCache(context: Context): Attachment {
    val file =
        try {
            context.contentResolver.openInputStream(uri.toUri())?.let { input ->
                stagePastedImage(
                    input = input,
                    directory = File(context.cacheDir, SHARE_INBOX_DIRECTORY),
                    extension = fileExtension.takeIf { it.matches(Regex("[a-z0-9]{1,10}")) } ?: "bin",
                    enforceByteCap = false,
                )
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } ?: return this
    val privateUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    return copy(uri = privateUri.toString(), size = file.length())
}

/**
 * The entries that are turned on and match [filter], by name. Skills and plugins share this so a disabled one cannot
 * be offered from either list.
 */
internal fun <T> List<T>.matchingEnabled(
    filter: String,
    isEnabled: (T) -> Boolean,
    name: (T) -> String,
    description: (T) -> String?,
): List<T> {
    val wanted = filter.trim()
    return filter(isEnabled)
        .filter { row ->
            val label = name(row)
            val about = description(row).orEmpty()
            label.contains(wanted, ignoreCase = true) || about.contains(wanted, ignoreCase = true)
        }.sortedBy { name(it).lowercase() }
}

/** The skills that are turned on and match [filter], by name. */
@JvmName("enabledMatchingSkills")
internal fun List<Skill>.enabledMatching(filter: String): List<Skill> =
    matchingEnabled(filter, Skill::enabled, Skill::name, Skill::description)

/**
 * Installed plugins that are turned on and match [filter]. Enabled means installed: a disabled or not-installed
 * plugin is left out. Nothing here turns one on.
 */
@JvmName("enabledMatchingPlugins")
internal fun List<PluginInfo>.enabledMatching(filter: String): List<PluginInfo> =
    matchingEnabled(filter, { it.enabled }, PluginInfo::name, PluginInfo::description)

/** Puts [text] in front of what is typed already, once. Skills and plugins both use it. It is never sent by itself. */
internal fun TextFieldState.addSkillText(text: String) {
    if (this.text.startsWith(text)) return
    edit {
        insert(0, text)
        placeCursorAtEnd()
    }
}
