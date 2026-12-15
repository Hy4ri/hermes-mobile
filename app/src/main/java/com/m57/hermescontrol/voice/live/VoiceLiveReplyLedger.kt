package com.m57.hermescontrol.voice.live

/** One decision the ledger hands the transport for the turn currently streaming in. */
sealed interface VoiceLiveReplyAction {
    data class Speak(
        val text: String,
    ) : VoiceLiveReplyAction

    /** The spoken start of a long answer; the rest stays in the chat. */
    data class WrapUp(
        val fullAnswer: String,
        val remainingItems: Int,
    ) : VoiceLiveReplyAction
}

/**
 * Hermes' streaming reply as the sentences a live voice is handed.
 *
 * The reply is re-read on every tick and is not append-only: a steer seals the interrupted answer
 * and the redirected one follows it. So what was said is a ledger of sentences, never a character
 * offset into text that can change under it. A long answer is cut: its start is spoken and the rest
 * is pointed at in the chat.
 */
class VoiceLiveReplyLedger(
    private val spokenWordLimit: Int = DEFAULT_SPOKEN_WORD_LIMIT,
) {
    private val spoken = mutableMapOf<String, Int>()
    private var wrappedUp = false

    /**
     * Feed the current reply text. [final] means the turn stopped writing; [sealed] means it has
     * stayed stopped long enough that it is not a busy flicker.
     */
    fun update(
        text: String,
        final: Boolean,
        sealed: Boolean,
    ): List<VoiceLiveReplyAction> {
        val raw = text.trim()
        if (raw.isEmpty() || wrappedUp) return emptyList()

        val capped = LiveSpeechText.capSpokenReply(raw, streaming = !final, wordLimit = spokenWordLimit)
        val sentences =
            if (capped.cut) {
                LiveSpeechText.replySentences(capped.text, final = true, sealed = true)
            } else {
                LiveSpeechText.replySentences(raw, final = final, sealed = sealed)
            }

        val actions = mutableListOf<VoiceLiveReplyAction>()
        val seen = mutableMapOf<String, Int>()
        for (sentence in sentences) {
            val nth = (seen[sentence] ?: 0) + 1
            seen[sentence] = nth
            if (nth > (spoken[sentence] ?: 0)) {
                spoken[sentence] = (spoken[sentence] ?: 0) + 1
                actions += VoiceLiveReplyAction.Speak(sentence)
            }
        }

        if (capped.cut) {
            wrappedUp = true
            actions +=
                VoiceLiveReplyAction.WrapUp(
                    fullAnswer = LiveSpeechText.sanitize(raw),
                    remainingItems = capped.remainingItems,
                )
        }
        return actions
    }

    /** A new reply (or a new turn) starts with nothing said. */
    fun reset() {
        spoken.clear()
        wrappedUp = false
    }

    companion object {
        /** Words of an ordinary reply spoken before the wrap-up cut. */
        const val DEFAULT_SPOKEN_WORD_LIMIT = 60
    }
}

/** The cut of a long reply: what to speak and how much was left to the chat. */
internal data class CappedReply(
    val text: String,
    val cut: Boolean,
    val remainingItems: Int,
)

/**
 * Markdown-to-speech cleanup and the long-reply cut, mirroring the desktop's `speech-text.ts` and
 * `voice-reply-length.ts` closely enough that the phone and the desktop say the same thing.
 */
internal object LiveSpeechText {
    private val END_CHARS = ".!?…。！？؟"
    private val CLOSERS = "\"'\u201d\u2019)]"

    private val FENCED_CODE = Regex("```[\\s\\S]*?(?:```|$)")
    private val INLINE_CODE = Regex("`([^`]+)`")
    private val MARKDOWN_LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val URL = Regex("\\bhttps?://\\S+", RegexOption.IGNORE_CASE)
    private val MEDIA_PATH = Regex("[ \\t]*MEDIA:\\S+")
    private val HEADING = Regex("^#{1,6}\\s+", RegexOption.MULTILINE)
    private val LIST_MARKER = Regex("^\\s*[-+*]\\s+", RegexOption.MULTILINE)
    private val EMPHASIS = Regex("[*_~>#]")
    private val LINE_FINAL_COLON = Regex(":\\s*$", RegexOption.MULTILINE)
    private val PARAGRAPH_BREAK = Regex("\\n{2,}")
    private val WHITESPACE = Regex("\\s+")

    private val LIST_ITEM = Regex("^[ \\t]*(?:[-*\u2022]|\\d+[.)])[ \\t]+\\S.*$", RegexOption.MULTILINE)
    private val BLOCK_START = Regex("^[ \\t]*(?:\\||```)", RegexOption.MULTILINE)
    private val BOUNDARY = Regex("(?<!\\d)[.!?\u2026](?=\\s)|\\n")
    private val WORD_SPLIT = Regex("\\s+")
    private val TABLE_DELIMITER_CELL = Regex("^:?-{3,}:?$")

    /** Strip what a voice should not read: code, tables, links, markup, URLs and media paths. */
    fun sanitize(text: String): String {
        val withoutCode = FENCED_CODE.replace(text, " ")
        val withoutTables = stripTables(withoutCode)
        val withoutLinks = MARKDOWN_LINK.replace(withoutTables, "$1")
        val withoutInlineCode = INLINE_CODE.replace(withoutLinks, "$1")
        val withoutUrls = URL.replace(withoutInlineCode, " ")
        val withoutMedia = MEDIA_PATH.replace(withoutUrls, " ")
        return withoutMedia
            .replace(HEADING, "")
            .replace(LIST_MARKER, "")
            .replace(EMPHASIS, "")
            .replace(LINE_FINAL_COLON, ".")
            .replace(WHITESPACE, " ")
            .trim()
    }

    /**
     * The reply's speakable sentences, in order. A paragraph break ends a sentence, so every
     * paragraph before the last is spoken whole. Only the trailing paragraph may still be
     * streaming: its last sentence waits for the turn to stop, and an unpunctuated ending is
     * spoken once the turn is sealed.
     */
    fun replySentences(
        text: String,
        final: Boolean,
        sealed: Boolean,
    ): List<String> {
        val paragraphs = FENCED_CODE.replace(text, "\n\n").split(PARAGRAPH_BREAK)
        val sentences = mutableListOf<String>()
        paragraphs.forEachIndexed { index, paragraph ->
            val parts = splitSentences(sanitize(paragraph))
            if (parts.isEmpty()) return@forEachIndexed
            val last = index == paragraphs.lastIndex
            val tail = parts.last()
            if (!last || (final && (sealed || endsWithSentence(tail)))) {
                sentences += parts
            } else {
                sentences += parts.dropLast(1)
            }
        }
        return sentences
    }

    /** A long reply keeps only its start; the rest is left to the chat. */
    fun capSpokenReply(
        raw: String,
        streaming: Boolean,
        wordLimit: Int,
    ): CappedReply =
        listCut(raw) ?: blockCut(raw) ?: wordCut(raw, streaming, wordLimit)
            ?: CappedReply(raw, cut = false, remainingItems = 0)

    private fun listCut(raw: String): CappedReply? {
        val items = LIST_ITEM.findAll(raw).toList()
        val first = items.firstOrNull() ?: return null
        return cutAt(raw, first.range.last + 1, items.size - 1)
    }

    private fun blockCut(raw: String): CappedReply? {
        val block = BLOCK_START.find(raw) ?: return null
        val rows =
            raw
                .substring(block.range.first)
                .split("\n")
                .count { it.trim().startsWith("|") }
        return cutAt(raw, block.range.first, maxOf(0, rows - 2))
    }

    private fun wordCut(
        raw: String,
        streaming: Boolean,
        wordLimit: Int,
    ): CappedReply? {
        val threshold = if (streaming) wordLimit else (wordLimit * WORD_CUT_SLACK).toInt()
        if (wordCount(raw) < threshold) return null
        for (match in BOUNDARY.findAll(raw)) {
            val end = match.range.last + 1
            if (wordCount(raw.substring(0, end)) >= wordLimit) {
                return cutAt(raw, end, 0)
            }
        }
        return null
    }

    private fun cutAt(
        raw: String,
        end: Int,
        remainingItems: Int,
    ): CappedReply? {
        if (raw.substring(end).isBlank()) return null
        return CappedReply(raw.substring(0, end).trimEnd(), cut = true, remainingItems = remainingItems)
    }

    private fun wordCount(text: String): Int = text.split(WORD_SPLIT).count { it.isNotBlank() }

    private fun endsWithSentence(text: String): Boolean {
        var index = text.length - 1
        while (index >= 0 && text[index] in CLOSERS) index--
        return index >= 0 && text[index] in END_CHARS
    }

    /** Sentence split on terminal punctuation, optionally closed by a quote or bracket. */
    private fun splitSentences(text: String): List<String> {
        val sentences = mutableListOf<String>()
        val current = StringBuilder()
        var index = 0
        while (index < text.length) {
            val char = text[index]
            current.append(char)
            if (char in END_CHARS) {
                var next = index + 1
                while (next < text.length && text[next] in CLOSERS) {
                    current.append(text[next])
                    next++
                }
                if (next >= text.length || text[next].isWhitespace()) {
                    current
                        .toString()
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let(sentences::add)
                    current.setLength(0)
                    while (next < text.length && text[next].isWhitespace()) next++
                    index = next
                    continue
                }
                index = next
                continue
            }
            index++
        }
        current
            .toString()
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let(sentences::add)
        return sentences
    }

    /** A markdown table is announced by its header, not read cell by cell. */
    private fun stripTables(text: String): String {
        val lines = text.split('\n')
        val out = mutableListOf<String>()
        var index = 0
        while (index < lines.size) {
            val header = parseTableRow(lines[index])
            val delimiter = lines.getOrNull(index + 1)?.let(::parseTableRow)
            if (
                header != null &&
                delimiter != null &&
                header.size == delimiter.size &&
                delimiter.all { TABLE_DELIMITER_CELL.matches(it) }
            ) {
                val spoken = header.filter { it.isNotBlank() }.joinToString(", ")
                if (spoken.isNotEmpty()) {
                    out += if (spoken.last() in ".!?:") spoken else "$spoken."
                }
                index += 2
                while (index < lines.size && parseTableRow(lines[index]) != null) index++
                continue
            }
            out += lines[index]
            index++
        }
        return out.joinToString("\n")
    }

    private fun parseTableRow(line: String): List<String>? {
        val trimmed = line.trim()
        if (trimmed.length < 2 || !trimmed.startsWith("|") || !trimmed.endsWith("|")) return null
        val cells = trimmed.substring(1, trimmed.length - 1).split("|").map { it.trim() }
        return cells.ifEmpty { null }
    }

    /** Prose is cut only once it runs well past the cap, never at one word over. */
    private const val WORD_CUT_SLACK = 1.5
}
