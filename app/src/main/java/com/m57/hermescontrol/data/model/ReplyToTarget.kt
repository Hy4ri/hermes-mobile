package com.m57.hermescontrol.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Quote-reply context sent with `prompt.submit` (`reply_to`) and persisted in a user row's
 * `display_metadata.reply_to` (hermes-agent `agent/reply_quote.py`, HADESK-838).
 */
@Serializable
data class ReplyToTarget(
    val author: String,
    val excerpt: String,
    @SerialName("message_id") val messageId: String? = null,
    @SerialName("row_id") val rowId: Long? = null,
) {
    /** Normalized copy matching backend bounds, or null if invalid. */
    fun normalized(): ReplyToTarget? {
        val cleanAuthor = author.trim().lowercase()
        if (cleanAuthor !in ALLOWED_AUTHORS) return null
        val cleanExcerpt = excerpt.trim().take(MAX_EXCERPT_LENGTH)
        if (cleanExcerpt.isEmpty()) return null
        val cleanMsgId = messageId?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_MESSAGE_ID_LENGTH)
        val cleanRowId = rowId?.takeIf { it > 0L }
        if (cleanMsgId == null && cleanRowId == null) return null
        return ReplyToTarget(
            author = cleanAuthor,
            excerpt = cleanExcerpt,
            messageId = cleanMsgId,
            rowId = cleanRowId,
        )
    }

    companion object {
        private val ALLOWED_AUTHORS = setOf("assistant", "user")
        const val MAX_EXCERPT_LENGTH = 2000
        const val MAX_MESSAGE_ID_LENGTH = 256
    }
}

/** Parses `display_metadata.reply_to` on a REST transcript row; returns null if malformed. */
internal fun parseReplyTo(displayMetadata: JsonElement?): ReplyToTarget? {
    val obj = (displayMetadata as? JsonObject)?.get("reply_to") as? JsonObject ?: return null
    val author = (obj["author"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: return null
    val excerpt = (obj["excerpt"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: return null
    val messageId = (obj["message_id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    val rowId =
        (obj["row_id"] as? JsonPrimitive)
            ?.takeIf { !it.isString }
            ?.longOrNull
            ?.takeIf { it > 0L }
    return ReplyToTarget(
        author = author,
        excerpt = excerpt,
        messageId = messageId,
        rowId = rowId,
    ).normalized()
}
