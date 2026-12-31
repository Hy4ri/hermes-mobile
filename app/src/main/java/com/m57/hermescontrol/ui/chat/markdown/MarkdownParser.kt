package com.m57.hermescontrol.ui.chat.markdown

private val FN_DEF_RE = Regex("""^\[\^([^\]]+)\]:\s*(.*)$""")
private val TASK_LINE_RE = Regex("""^(\s*)[-*+]\s+\[([ xX])\]\s+(.*)$""")
private val BULLET_LINE_RE = Regex("""^(\s*)[-*+]\s+(.*)$""")
private val ORDERED_LINE_RE = Regex("""^(\s*)(\d+)\.\s+(.*)$""")
private val LIST_ITEM_LINE_RE = Regex("""^(\s*)(?:[-*+]\s+(?:\[([ xX])\]\s+)?|(\d+)\.\s+)(.*)$""")
private val IMAGE_RE =
    Regex("""^\s*!\[([^\]]*)\]\(\s*(?:<([^>\n]+)>|([^\s)]+))(?:\s+(?:"[^"]*"|'[^']*'))?\s*\)\s*$""")
private val INLINE_IMAGE_RE =
    Regex("""!\[([^\]]*)\]\(\s*(?:<([^>\n]+)>|([^\s)]+))(?:\s+(?:"[^"]*"|'[^']*'))?\s*\)""")
private val DIRECTIVE_LINE_RE =
    Regex("""^\s*::([a-zA-Z][a-zA-Z0-9_-]*)(?:\{([^}]*)\})?\s*$""")
private val DIRECTIVE_ATTR_RE =
    Regex("""([a-zA-Z_][a-zA-Z0-9_-]*)\s*=\s*(?:"((?:\\.|[^"\\])*)"|'((?:\\.|[^'\\])*)'|([^\s,}]+))""")

/** Splits `$…$` without treating escaped dollars or inline-code contents as math. */
fun splitInlineMath(text: String): List<InlineMathSegment> {
    val segments = mutableListOf<InlineMathSegment>()
    var plainStart = 0
    var i = 0

    while (i < text.length) {
        if (text[i] == '`' && !text.isEscaped(i)) {
            val codeEnd = text.indexOf('`', i + 1)
            i = if (codeEnd == -1) text.length else codeEnd + 1
            continue
        }
        if (text.startsWith("\\(", i)) {
            val end = text.indexOf("\\)", i + 2)
            if (end != -1 && end > i + 2) {
                if (plainStart < i) segments.add(InlineMathSegment.Text(text.substring(plainStart, i)))
                segments.add(InlineMathSegment.Math(text.substring(i + 2, end)))
                i = end + 2
                plainStart = i
                continue
            }
        }
        if (text[i] != '$' || text.isEscaped(i) || text.getOrNull(i + 1) == '$') {
            i++
            continue
        }

        var end = i + 1
        while (end < text.length && (text[end] != '$' || text.isEscaped(end))) end++
        if (end >= text.length || end == i + 1 || text[end - 1].isWhitespace()) {
            i++
            continue
        }

        if (plainStart < i) segments.add(InlineMathSegment.Text(text.substring(plainStart, i)))
        segments.add(InlineMathSegment.Math(text.substring(i + 1, end)))
        i = end + 1
        plainStart = i
    }

    if (plainStart < text.length) segments.add(InlineMathSegment.Text(text.substring(plainStart)))
    return segments.ifEmpty { listOf(InlineMathSegment.Text(text)) }
}

private fun String.isEscaped(index: Int): Boolean {
    var slashes = 0
    var i = index - 1
    while (i >= 0 && this[i] == '\\') {
        slashes++
        i--
    }
    return slashes % 2 == 1
}

private fun tryParseDisplayMath(
    lines: List<String>,
    start: Int,
): Pair<MdBlock.Math, Int>? {
    val first = lines[start].trim()
    if (first.startsWith("\\[")) {
        if (first.length > 4 && first.endsWith("\\]")) {
            val latex = first.substring(2, first.length - 2).trim()
            return latex.takeIf { it.isNotEmpty() }?.let { MdBlock.Math(it) to start + 1 }
        }
        if (first != "\\[") return null
        val end = (start + 1 until lines.size).firstOrNull { lines[it].trim() == "\\]" } ?: return null
        val latex = lines.subList(start + 1, end).joinToString("\n").trim()
        return latex.takeIf { it.isNotEmpty() }?.let { MdBlock.Math(it) to end + 1 }
    }
    if (!first.startsWith("$$")) return null
    if (first.length > 4 && first.endsWith("$$")) {
        val latex = first.substring(2, first.length - 2).trim()
        return latex.takeIf { it.isNotEmpty() }?.let { MdBlock.Math(it) to start + 1 }
    }
    if (first != "$$") return null

    val end = (start + 1 until lines.size).firstOrNull { lines[it].trim() == "$$" } ?: return null
    val latex = lines.subList(start + 1, end).joinToString("\n").trim()
    return latex.takeIf { it.isNotEmpty() }?.let { MdBlock.Math(it) to end + 1 }
}

/**
 * Result of splitting a streaming Markdown document into an immutable settled
 * prefix (completed top-level blocks) and a live tail that is still receiving
 * tokens.
 */
internal data class StreamingMarkdownSplit(
    val settled: String,
    val tail: String,
)

/**
 * Splits [src] at the last safe top-level block boundary so streaming renders
 * can memoize completed blocks above the active tail without changing the
 * parsed block list.
 *
 * A blank line is only treated as a safe boundary when:
 * - No fenced code block or display math block is open.
 * - No footnote definition has appeared (footnotes hoist to the end).
 * - The next non-blank line exists and does not continue a list, indented
 *   block, definition list, or footnote definition.
 */
internal fun splitStreamingMarkdown(src: String): StreamingMarkdownSplit {
    if (src.isEmpty()) return StreamingMarkdownSplit("", "")
    val lines = src.lines()
    var openFence: CodeFenceInfo? = null
    var openMathDelimiter: String? = null
    var settledEndLineIndex = 0
    var tailStartLineIndex = 0
    var i = 0

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (openFence != null) {
            if (isCodeFenceEnd(line, openFence)) {
                openFence = null
            }
            i++
            continue
        }

        if (openMathDelimiter != null) {
            if (trimmed == openMathDelimiter) {
                openMathDelimiter = null
            }
            i++
            continue
        }

        val fenceStart = parseCodeFenceStart(line)
        if (fenceStart != null) {
            openFence = fenceStart
            i++
            continue
        }

        if (trimmed == "$$") {
            openMathDelimiter = "$$"
            i++
            continue
        }
        if (trimmed == "\\[") {
            openMathDelimiter = "\\]"
            i++
            continue
        }

        if (FN_DEF_RE.matchAt(line, 0) != null) {
            // Footnote definitions hoist to the end of parseBlocks(); keep unsplit.
            return StreamingMarkdownSplit("", src)
        }

        if (line.isBlank()) {
            var nextIdx = i + 1
            while (nextIdx < lines.size && lines[nextIdx].isBlank()) {
                nextIdx++
            }
            if (nextIdx < lines.size) {
                val nextLine = lines[nextIdx]
                val nextIndent = computeIndent(nextLine.takeWhile { it == ' ' || it == '\t' })
                val continuesPrevious =
                    LIST_ITEM_LINE_RE.matches(nextLine) ||
                        nextIndent >= 2 ||
                        nextLine.trim().startsWith(":") ||
                        FN_DEF_RE.matchAt(nextLine, 0) != null
                if (!continuesPrevious) {
                    settledEndLineIndex = i
                    tailStartLineIndex = nextIdx
                }
            }
            i = nextIdx
            continue
        }

        i++
    }

    if (tailStartLineIndex <= 0) {
        return StreamingMarkdownSplit("", src)
    }
    return StreamingMarkdownSplit(
        settled = lines.subList(0, settledEndLineIndex).joinToString("\n"),
        tail = lines.subList(tailStartLineIndex, lines.size).joinToString("\n"),
    )
}

/**
 * Splits source text into Markdown blocks. Fenced code blocks (```...```) are extracted first;
 * everything else is grouped into headings, lists, tables, rules, footnotes, or paragraphs.
 */
fun parseBlocks(src: String): List<MdBlock> {
    val lines = src.lines()
    val blocks = mutableListOf<MdBlock>()
    val footnotes = mutableListOf<Footnote>()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]

        // Footnote definition: [^id]: text  (collected, not rendered inline)
        val fnMatch = FN_DEF_RE.matchAt(line, 0)
        if (fnMatch != null) {
            footnotes.add(Footnote(fnMatch.groupValues[1], fnMatch.groupValues[2]))
            i++
            continue
        }

        val displayMath = tryParseDisplayMath(lines, i)
        if (displayMath != null) {
            blocks.add(displayMath.first)
            i = displayMath.second
            continue
        }

        val codeFence = parseCodeFenceStart(line)
        when {
            codeFence != null -> {
                val end = (i + 1 until lines.size).firstOrNull { isCodeFenceEnd(lines[it], codeFence) }
                if (end != null) {
                    blocks.add(
                        MdBlock.Code(
                            code = lines.subList(i + 1, end).joinToString("\n"),
                            language = codeFence.language,
                        ),
                    )
                    i = end + 1
                } else {
                    blocks.add(
                        MdBlock.Code(
                            code = lines.subList(i + 1, lines.size).joinToString("\n"),
                            language = codeFence.language,
                        ),
                    )
                    i = lines.size
                }
            }

            line.isBlank() -> {
                i++
            }

            isHorizontalRule(line) -> {
                blocks.add(MdBlock.Hr)
                i++
            }

            // Heading: requires a space after the '#' run so "#572" stays a paragraph
            isValidHeading(line) -> {
                val level = line.takeWhile { it == '#' }.length.coerceIn(1, 6)
                blocks.add(MdBlock.Heading(level, line.substring(level).trim()))
                i++
            }

            isTableStart(lines, i) -> {
                val (header, alignments, body) = parseTable(lines, i)
                blocks.add(MdBlock.Table(header, alignments, body))
                i += body.size + 2
            }

            line.startsWith(">") -> {
                val quote = mutableListOf<String>()
                while (i < lines.size && lines[i].startsWith(">")) {
                    quote.add(lines[i].removePrefix(">").removePrefix(" "))
                    i++
                }
                blocks.add(MdBlock.Quote(quote.joinToString("\n")))
            }

            // Definition list: term line followed by one+ ": definition" lines
            isDefListStart(lines, i) -> {
                val term = line.trim()
                val defs = mutableListOf<String>()
                i++
                while (i < lines.size && lines[i].trim().startsWith(":")) {
                    defs.add(lines[i].trim().removePrefix(":").trim())
                    i++
                }
                blocks.add(MdBlock.DefList(listOf(DefItem(term, defs))))
            }

            LIST_ITEM_LINE_RE.matches(line) -> {
                val (listBlocks, nextIndex) = parseList(lines, i)
                blocks.addAll(listBlocks)
                i = nextIndex
            }

            // Standalone Markdown image: ![alt](uri) on its own line.
            line.isNotBlank() && tryParseVideo(line) != null -> {
                blocks.add(tryParseVideo(line)!!)
                i++
            }

            line.isNotBlank() && tryParseImage(line) != null -> {
                blocks.add(tryParseImage(line)!!)
                i++
            }

            line.isNotBlank() && tryParseDirective(line) != null -> {
                blocks.add(tryParseDirective(line)!!)
                i++
            }

            else -> {
                i = fallthroughToParagraph(lines, i, blocks)
            }
        }
    }

    if (footnotes.isNotEmpty()) {
        blocks.add(MdBlock.Footnotes(footnotes.map { FnNote(it.id, it.text) }))
    }
    return blocks
}

private sealed interface ParsedItem {
    val indent: Int
    val continuationLines: MutableList<String>

    data class Bullet(
        override val indent: Int,
        val text: String,
        override val continuationLines: MutableList<String> = mutableListOf(),
    ) : ParsedItem

    data class Task(
        override val indent: Int,
        val checked: Boolean,
        val text: String,
        override val continuationLines: MutableList<String> = mutableListOf(),
    ) : ParsedItem

    data class Ordered(
        override val indent: Int,
        val rawNumber: Int,
        val text: String,
        override val continuationLines: MutableList<String> = mutableListOf(),
    ) : ParsedItem
}

private fun computeIndent(prefix: String): Int {
    var count = 0
    for (ch in prefix) {
        if (ch == '\t') {
            count += 4 - (count % 4)
        } else {
            count++
        }
    }
    return count
}

private fun parseList(
    lines: List<String>,
    startIndex: Int,
): Pair<List<MdBlock>, Int> {
    val items = mutableListOf<ParsedItem>()
    var j = startIndex

    while (j < lines.size) {
        val line = lines[j]

        val taskMatch = TASK_LINE_RE.matchEntire(line)
        val bulletMatch = if (taskMatch == null) BULLET_LINE_RE.matchEntire(line) else null
        val orderedMatch = if (taskMatch == null && bulletMatch == null) ORDERED_LINE_RE.matchEntire(line) else null

        if (taskMatch != null) {
            val indent = computeIndent(taskMatch.groupValues[1])
            val checked = taskMatch.groupValues[2].equals("x", ignoreCase = true)
            val text = taskMatch.groupValues[3]
            items.add(ParsedItem.Task(indent, checked, text))
            j++
        } else if (bulletMatch != null) {
            val indent = computeIndent(bulletMatch.groupValues[1])
            val text = bulletMatch.groupValues[2]
            items.add(ParsedItem.Bullet(indent, text))
            j++
        } else if (orderedMatch != null) {
            val indent = computeIndent(orderedMatch.groupValues[1])
            val num = orderedMatch.groupValues[2].toIntOrNull() ?: 1
            val text = orderedMatch.groupValues[3]
            items.add(ParsedItem.Ordered(indent, num, text))
            j++
        } else if (line.isBlank()) {
            // Check if there is a following list item
            var lookahead = j + 1
            while (lookahead < lines.size && lines[lookahead].isBlank()) {
                lookahead++
            }
            if (lookahead < lines.size && LIST_ITEM_LINE_RE.matches(lines[lookahead])) {
                j = lookahead
            } else if (items.isNotEmpty() && lookahead < lines.size &&
                computeIndent(lines[lookahead].takeWhile { it == ' ' || it == '\t' }) >= 2
            ) {
                items.last().continuationLines.add("")
                j = lookahead
            } else {
                break
            }
        } else {
            // Check if this is a continuation line for the previous list item
            val indent = computeIndent(line.takeWhile { it == ' ' || it == '\t' })
            if (items.isNotEmpty() && (indent >= 2 || line.startsWith("    "))) {
                items.last().continuationLines.add(line.trim())
                j++
            } else {
                break
            }
        }
    }

    if (items.isEmpty()) {
        return emptyList<MdBlock>() to j
    }

    val blocks = mutableListOf<MdBlock>()

    // Track state of list items and their relative nesting depth using an indent stack
    val indentStack = mutableListOf<Int>() // maps level (index) -> base indent
    var lastItemWasOrdered = false
    var currentSequenceNumber = 1
    var lastLevel = -1

    for (item in items) {
        // Resolve level using the indent stack
        val level: Int
        if (indentStack.isEmpty() || item.indent == 0) {
            indentStack.clear()
            indentStack.add(item.indent)
            level = 0
        } else if (item.indent > indentStack.last()) {
            indentStack.add(item.indent)
            level = indentStack.size - 1
        } else if (item.indent == indentStack.last()) {
            level = indentStack.size - 1
        } else {
            // Unwind stack to the matching or nearest smaller indent
            while (indentStack.size > 1 && indentStack.last() > item.indent) {
                indentStack.removeAt(indentStack.size - 1)
            }
            level = indentStack.size - 1
        }

        val base =
            when (item) {
                is ParsedItem.Bullet -> item.text
                is ParsedItem.Task -> item.text
                is ParsedItem.Ordered -> item.text
            }
        val nestedSource =
            if (item.continuationLines.any(::startsNestedBlock)) {
                item.continuationLines.joinToString("\n")
            } else {
                ""
            }
        val fullText =
            if (nestedSource.isNotEmpty()) {
                base
            } else {
                (listOf(base) + item.continuationLines).joinToString(" ").trim()
            }

        when (item) {
            is ParsedItem.Bullet -> {
                blocks.add(MdBlock.Bullet(fullText, level = level, nestedSource = nestedSource))
                lastItemWasOrdered = false
                lastLevel = level
            }

            is ParsedItem.Task -> {
                blocks.add(MdBlock.Task(item.checked, fullText, level = level, nestedSource = nestedSource))
                lastItemWasOrdered = false
                lastLevel = level
            }

            is ParsedItem.Ordered -> {
                val indexToUse =
                    if (level == lastLevel && lastItemWasOrdered) {
                        if (item.rawNumber > currentSequenceNumber) {
                            currentSequenceNumber = item.rawNumber
                        } else {
                            currentSequenceNumber++
                        }
                        currentSequenceNumber
                    } else {
                        currentSequenceNumber = item.rawNumber
                        currentSequenceNumber
                    }
                blocks.add(MdBlock.Ordered(indexToUse, fullText, level = level, nestedSource = nestedSource))
                lastItemWasOrdered = true
                lastLevel = level
            }
        }
    }

    return blocks to j
}

/** Preserve block syntax in indented list continuations instead of flattening it into prose. */
private fun startsNestedBlock(line: String): Boolean =
    parseCodeFenceStart(line) != null ||
        isValidHeading(line) ||
        line.startsWith(">") ||
        isHorizontalRule(line) ||
        line.startsWith("$$") ||
        line.startsWith("\\[")

private fun isHorizontalRule(line: String): Boolean {
    val trimmed = line.trim()
    if (trimmed.length < 3) return false
    val c = trimmed[0]
    return (c == '-' || c == '*' || c == '_') && trimmed.all { it == c }
}

private fun isTableStart(
    lines: List<String>,
    i: Int,
): Boolean {
    val l = lines[i]
    if (!l.contains('|')) return false
    if (i + 1 >= lines.size) return false
    return isTableSeparator(lines[i + 1])
}

private fun isTableSeparator(line: String): Boolean {
    val t = line.trim().trim('|')
    if (t.isEmpty()) return false
    // every cell must be only dashes/colons/spaces, with at least one dash
    return t.split('|').all { cell ->
        val c = cell.trim()
        c.isNotEmpty() && c.all { it == '-' || it == ':' || it == ' ' } && c.any { it == '-' }
    }
}

private fun parseTable(
    lines: List<String>,
    i: Int,
): Triple<List<String>, List<TableAlign>, List<List<String>>> {
    val header = splitRow(lines[i])
    val alignments =
        splitRow(lines[i + 1]).map { cell ->
            val c = cell.trim()
            when {
                c.startsWith(":") && c.endsWith(":") -> TableAlign.CENTER
                c.endsWith(":") -> TableAlign.RIGHT
                c.startsWith(":") -> TableAlign.LEFT
                else -> TableAlign.LEFT
            }
        }
    val body = mutableListOf<List<String>>()
    var j = i + 2
    while (j < lines.size && lines[j].contains('|') && lines[j].trim().isNotEmpty()) {
        body.add(splitRow(lines[j]))
        j++
    }
    return Triple(header, alignments, body)
}

private fun splitRow(line: String): List<String> {
    val trimmed = line.trim().trim('|')
    return trimmed.split('|').map { it.trim() }
}

private data class CodeFenceInfo(
    val fenceChar: Char,
    val fenceLength: Int,
    val language: String?,
)

private fun parseCodeFenceStart(line: String): CodeFenceInfo? {
    val trimmed = line.trimStart()
    if (trimmed.length < 3) return null
    val firstChar = trimmed[0]
    if (firstChar != '`' && firstChar != '~') return null
    val count = trimmed.takeWhile { it == firstChar }.length
    if (count < 3) return null
    val rest = trimmed.substring(count).trim()
    if (firstChar == '`' && rest.contains('`')) return null
    return CodeFenceInfo(
        fenceChar = firstChar,
        fenceLength = count,
        language = rest.ifBlank { null },
    )
}

private fun isCodeFenceEnd(
    line: String,
    fence: CodeFenceInfo,
): Boolean {
    val trimmed = line.trimStart()
    val count = trimmed.takeWhile { it == fence.fenceChar }.length
    if (count < fence.fenceLength) return false
    val rest = trimmed.substring(count).trim()
    return rest.isEmpty()
}

private fun isDefListStart(
    lines: List<String>,
    i: Int,
): Boolean {
    val l = lines[i].trim()
    if (l.isBlank() || l.startsWith("#") || l.startsWith(">") || parseCodeFenceStart(l) != null) return false
    if (LIST_ITEM_LINE_RE.matches(lines[i])) return false
    if (i + 1 >= lines.size) return false
    return lines[i + 1].trim().startsWith(":")
}

private fun isValidHeading(line: String): Boolean {
    if (!line.startsWith("#")) return false
    val level = line.takeWhile { it == '#' }.length.coerceIn(1, 6)
    return level < line.length && line[level] == ' '
}

private fun matchImageSpec(line: String): Pair<String, String>? {
    val m = IMAGE_RE.matchEntire(line) ?: return null
    val uri = m.groupValues[2].ifEmpty { m.groupValues[3] }.trim()
    if (uri.isEmpty()) return null
    return m.groupValues[1].trim() to uri
}

private fun isVideoDestination(uri: String): Boolean {
    val cleanUri = uri.substringBefore('#').substringBefore('?')
    val ext = cleanUri.substringAfterLast('.', "").lowercase()
    return ext in listOf("mp4", "webm", "mkv", "mov", "avi", "3gp") || uri.contains("video/", ignoreCase = true)
}

private fun tryParseImage(line: String): MdBlock.Image? {
    val (alt, uri) = matchImageSpec(line) ?: return null
    return MdBlock.Image(uri = uri, alt = alt)
}

private fun tryParseVideo(line: String): MdBlock.Video? {
    val (alt, uri) = matchImageSpec(line) ?: return null
    return if (isVideoDestination(uri)) MdBlock.Video(uri = uri, alt = alt) else null
}

/**
 * Parses a standalone plugin directive line (`::name{key="value" ...}` or `::name`).
 * Matches the Hermes desktop directive syntax used by `hermes-next-steps` (`::nextsteps{...}`),
 * `hermes-genui` (`::blocks{id="..."}`), and `genui` (`::genui{...}`).
 */
internal fun tryParseDirective(line: String): MdBlock.Directive? {
    val match = DIRECTIVE_LINE_RE.matchEntire(line) ?: return null
    val name = match.groupValues[1]
    val rawAttrs = match.groupValues[2]
    val attrs = linkedMapOf<String, String>()
    if (rawAttrs.isNotBlank()) {
        for (m in DIRECTIVE_ATTR_RE.findAll(rawAttrs)) {
            val key = m.groupValues[1]
            val value =
                when {
                    m.groups[2] != null -> m.groupValues[2].replace("\\\"", "\"").replace("\\\\", "\\")
                    m.groups[3] != null -> m.groupValues[3].replace("\\'", "'").replace("\\\\", "\\")
                    else -> m.groupValues[4]
                }
            attrs[key] = value
        }
    }
    return MdBlock.Directive(name = name, attrs = attrs, raw = line.trim())
}

private fun fallthroughToParagraph(
    lines: List<String>,
    start: Int,
    blocks: MutableList<MdBlock>,
): Int {
    var i = start
    val para = mutableListOf<String>()
    while (i < lines.size && isParagraphContinuationLine(lines, i)) {
        para.add(lines[i])
        i++
    }
    if (para.isNotEmpty()) emitParagraphWithInlineMedia(para.joinToString("\n"), blocks)
    return i
}

private fun isParagraphContinuationLine(
    lines: List<String>,
    index: Int,
): Boolean {
    val line = lines[index]
    return when {
        line.isBlank() -> false
        parseCodeFenceStart(line) != null -> false
        isValidHeading(line) -> false
        line.startsWith(">") -> false
        LIST_ITEM_LINE_RE.matches(line) -> false
        isHorizontalRule(line) -> false
        isTableStart(lines, index) -> false
        isDefListStart(lines, index) -> false
        tryParseDisplayMath(lines, index) != null -> false
        tryParseVideo(line) != null -> false
        tryParseImage(line) != null -> false
        tryParseDirective(line) != null -> false
        FN_DEF_RE.matchAt(line, 0) != null -> false
        else -> true
    }
}

/**
 * Splits inline `![alt](uri)` tokens out of a paragraph (outside inline code
 * spans) so artifact images embedded beside prose render instead of showing
 * raw markdown syntax.
 */
private fun emitParagraphWithInlineMedia(
    text: String,
    blocks: MutableList<MdBlock>,
) {
    if (!text.contains("![")) {
        blocks.add(MdBlock.Paragraph(text))
        return
    }
    var cursor = 0
    var i = 0
    var emittedAny = false
    while (i < text.length) {
        if (text[i] == '`' && !text.isEscaped(i)) {
            val codeEnd = text.indexOf('`', i + 1)
            i = if (codeEnd == -1) text.length else codeEnd + 1
            continue
        }
        if (text[i] == '!' && i + 1 < text.length && text[i + 1] == '[' && !text.isEscaped(i)) {
            val match = INLINE_IMAGE_RE.matchAt(text, i)
            if (match != null) {
                val uri = match.groupValues[2].ifEmpty { match.groupValues[3] }.trim()
                if (uri.isNotEmpty()) {
                    val before = text.substring(cursor, i).trim()
                    if (before.isNotEmpty()) blocks.add(MdBlock.Paragraph(before))
                    val alt = match.groupValues[1].trim()
                    if (isVideoDestination(uri)) {
                        blocks.add(MdBlock.Video(uri = uri, alt = alt))
                    } else {
                        blocks.add(MdBlock.Image(uri = uri, alt = alt))
                    }
                    emittedAny = true
                    i = match.range.last + 1
                    cursor = i
                    continue
                }
            }
        }
        i++
    }
    if (!emittedAny) {
        blocks.add(MdBlock.Paragraph(text))
        return
    }
    val trailing = text.substring(cursor).trim()
    if (trailing.isNotEmpty()) blocks.add(MdBlock.Paragraph(trailing))
}
