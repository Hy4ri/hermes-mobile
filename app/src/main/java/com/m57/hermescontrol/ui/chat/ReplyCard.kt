package com.m57.hermescontrol.ui.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val UI_FENCE = "```hermes-ui"
private const val MAX_PANEL_LENGTH = 16_384

/** Pure data. Only the app supplies event handlers, reply destinations and button labels. */
@Serializable
internal data class ReplyCard(
    val title: String,
    val blocks: List<ReplyBlock>,
) {
    fun readableText(): String = (listOf(title) + blocks.flatMap { it.words() }).joinToString("\n")

    fun draft(answers: Map<Int, String>): String =
        blocks
            .mapIndexedNotNull { index, block ->
                val value = answers[index]?.takeIf(String::isNotBlank) ?: return@mapIndexedNotNull null
                when (block) {
                    is ReplyBlock.Field -> "${block.label}: $value"
                    is ReplyBlock.Choice -> "${block.label}: $value"
                    else -> null
                }
            }.joinToString("\n")
}

@Serializable
internal sealed interface ReplyBlock {
    @Serializable
    @SerialName("screen")
    data object Screen : ReplyBlock

    @Serializable
    @SerialName("heading")
    data class Heading(
        val text: String,
    ) : ReplyBlock

    @Serializable
    @SerialName("text")
    data class Paragraph(
        val text: String,
    ) : ReplyBlock

    @Serializable
    @SerialName("fact")
    data class Fact(
        val label: String,
        val value: String,
    ) : ReplyBlock

    @Serializable
    @SerialName("metric")
    data class Metric(
        val label: String,
        val value: String,
    ) : ReplyBlock

    @Serializable
    @SerialName("event")
    data class Event(
        val time: String,
        val text: String,
    ) : ReplyBlock

    @Serializable
    @SerialName("details")
    data class Details(
        val label: String,
        val text: String,
    ) : ReplyBlock

    @Serializable
    @SerialName("bars")
    data class Bars(
        val points: List<Point>,
    ) : ReplyBlock

    @Serializable
    data class Point(
        val label: String,
        val value: Double,
    )

    @Serializable
    @SerialName("choice")
    data class Choice(
        val label: String,
        val options: List<String>,
        val multiple: Boolean = false,
    ) : ReplyBlock

    @Serializable
    @SerialName("field")
    data class Field(
        val label: String,
        val initial: String = "",
    ) : ReplyBlock
}

internal fun ReplyBlock.words(): List<String> =
    when (this) {
        ReplyBlock.Screen -> listOf("View Hermes’s screen")
        is ReplyBlock.Heading -> listOf(text)
        is ReplyBlock.Paragraph -> listOf(text)
        is ReplyBlock.Fact -> listOf(label, value)
        is ReplyBlock.Metric -> listOf(label, value)
        is ReplyBlock.Event -> listOf(time, text)
        is ReplyBlock.Details -> listOf(label, text)
        is ReplyBlock.Bars -> points.flatMap { listOf(it.label, it.value.toString().removeSuffix(".0")) }
        is ReplyBlock.Choice -> listOf(label) + options
        is ReplyBlock.Field -> listOf(label, initial)
    }

private fun String.validField(
    limit: Int,
    multiline: Boolean = false,
): Boolean =
    isNotBlank() && length <= limit &&
        none {
            (it.isISOControl() && !(multiline && it == '\n')) || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
        }

private fun ReplyBlock.valid(): Boolean =
    when (this) {
        ReplyBlock.Screen -> {
            true
        }

        is ReplyBlock.Heading -> {
            text.validField(100)
        }

        is ReplyBlock.Paragraph -> {
            text.validField(4000, multiline = true)
        }

        is ReplyBlock.Fact -> {
            label.validField(60) && value.validField(250)
        }

        is ReplyBlock.Metric -> {
            label.validField(60) && value.validField(50)
        }

        is ReplyBlock.Event -> {
            time.validField(40) && text.validField(250)
        }

        is ReplyBlock.Details -> {
            label.validField(80) && text.validField(4000, multiline = true)
        }

        is ReplyBlock.Bars -> {
            points.size in 1..8 && points.all { it.label.validField(60) && it.value in 0.0..1.0e12 }
        }

        is ReplyBlock.Choice -> {
            label.validField(80) && options.size in 1..8 &&
                options.distinct().size == options.size && options.all { it.validField(140) }
        }

        is ReplyBlock.Field -> {
            label.validField(80) && (initial.isEmpty() || initial.validField(2000, multiline = true))
        }
    }

internal fun parseReplyCard(text: String): ReplyCard? {
    if (text.length > MAX_PANEL_LENGTH || !text.trimStart().startsWith(UI_FENCE)) return null
    val source = text.trim().replace("\r\n", "\n")
    if (!source.startsWith("$UI_FENCE\n") || !source.endsWith("\n```")) return null
    val data = source.removePrefix("$UI_FENCE\n").removeSuffix("\n```")
    if ("```" in data) return null
    val card =
        try {
            Json.decodeFromString<ReplyCard>(data)
        } catch (_: IllegalArgumentException) {
            return null
        }
    return card.takeIf {
        it.title.validField(120) && it.blocks.size in 1..16 && it.blocks.all(ReplyBlock::valid) &&
            it.blocks.count { block -> block == ReplyBlock.Screen } <= 1
    }
}

internal sealed interface ReplyPart {
    data class Prose(
        val text: String,
    ) : ReplyPart

    data class Panel(
        val card: ReplyCard,
    ) : ReplyPart
}

/** Split whole fenced panels only. A partial stream must never expose half a form or its JSON. */
internal fun replyParts(
    text: String,
    streaming: Boolean = false,
): List<ReplyPart> {
    if (UI_FENCE !in text || text.length > 65_536) return listOf(ReplyPart.Prose(text))
    val lines = text.replace("\r\n", "\n").split('\n')
    val result = mutableListOf<ReplyPart>()
    var start = 0
    var index = 0
    var panels = 0

    fun prose(end: Int) {
        val value = lines.subList(start, end).joinToString("\n").trimEnd()
        if (value.isNotBlank()) result.add(ReplyPart.Prose(value))
    }
    while (index < lines.size && panels < 6) {
        val line = lines[index]
        if (!line.startsWith("```")) {
            index++
            continue
        }
        val open = index++
        val marker = line.takeWhile { it == '`' }
        while (index < lines.size && lines[index].trimEnd() != marker) index++
        if (line.trimEnd() == UI_FENCE) {
            if (index == lines.size) {
                if (streaming) {
                    prose(open)
                    return result
                }
                break
            }
            val card = parseReplyCard(lines.subList(open, index + 1).joinToString("\n"))
            if (card != null) {
                prose(open)
                result.add(ReplyPart.Panel(card))
                panels++
                start = index + 1
            }
        }
        index++
    }
    prose(lines.size)
    return result
}

internal fun searchableReplyText(text: String): String {
    if (UI_FENCE !in text) return text
    return replyParts(text).joinToString("\n") {
        when (it) {
            is ReplyPart.Panel -> it.card.readableText()
            is ReplyPart.Prose -> it.text
        }
    }
}
