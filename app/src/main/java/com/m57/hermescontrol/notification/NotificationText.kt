package com.m57.hermescontrol.notification

private const val MAX_NOTIFICATION_TEXT = 400

/** Bounds the work on a very long reply, with room to spare for link targets that are dropped. */
private const val MAX_MARKDOWN_READ = MAX_NOTIFICATION_TEXT * 5

private val WHITESPACE = Regex("""\s+""")

/**
 * Markdown syntax and what replaces it, in this order. The push connector cleans its previews with the same rules
 * (it also turns bullets into "•"), so the live and the pushed copy of one reply end up with the same text. The one
 * difference, "__" inside words, is left to [SessionReplyCoalescer].
 * The length limits keep unclosed markers cheap.
 */
private val MARKDOWN_SYNTAX =
    listOf(
        // Quotes first, as they can hold any of the rest. ">5" is not a quote here.
        Regex("""(?m)^[ \t]*(?:>[ \t]*){0,50}>(?:[ \t]+|$)""") to "",
        // Fence lines with more than a language name. Only when a line follows: a preview already joined into one line
        // starts the same way, and would be lost whole.
        Regex("""(?m)^[ \t]*(?:`{3,}[^`\n]*|~{3}[^\n]*)$(?=\s)""") to " ",
        // Other fence lines and horizontal rules.
        Regex("""(?m)^[ \t]*(?:(?:`{3,}|~{3,})[^\s`~]*[ \t]*|([-*_])[ \t]*\1[ \t]*\1[-*_ \t]*)$""") to " ",
        Regex("""(?m)^[ \t]*#{1,6}[ \t]+""") to "",
        Regex("""(?m)^[ \t]*[-*+][ \t]+""") to "• ",
        Regex("""!\[([^\]]{0,100})]\([^)]{0,1000}\)""") to "$1",
        Regex("""\[([^\]]{1,100})]\([^)]{0,1000}\)""") to "$1",
        // A fence inside a line, as in previews the gateway already joined into one.
        Regex("""`{3,}""") to "",
        Regex("""(?<!`)``(?!`)(.{1,500}?)(?<!`)``(?!`)""") to "$1",
        Regex("""`([^`\n]+)`""") to "$1",
        Regex("""\*\*(?=\S)(.{1,500}?)(?<=\S)\*\*""") to "$1",
        Regex("""~~(?=\S)(.{1,500}?)(?<=\S)~~""") to "$1",
        // Only around whole words, so snake_case, foo__bar__baz and 2 * 3 stay as they are.
        Regex("""(?<!\w)__(?=\S)(.{1,500}?)(?<=\S)__(?!\w)""") to "$1",
        Regex("""(?<![\w*])\*(?=\S)([^*\n]+)(?<=\S)\*(?![\w*])""") to "$1",
        Regex("""(?<!\w)_(?=\S)([^_\n]+)(?<=\S)_(?!\w)""") to "$1",
    )

/**
 * [markdown] as the one plain paragraph a notification can show. Text that is nothing but syntax, such as an image
 * without a description, stays as written: an empty result would read as a generic "New message".
 */
internal fun notificationText(markdown: String): String {
    val source = markdown.trim().take(MAX_MARKDOWN_READ)
    return MARKDOWN_SYNTAX
        .fold(source) { text, (syntax, plain) -> text.replace(syntax, plain) }
        .ifBlank { source }
        .replace(WHITESPACE, " ")
        .trim()
        .take(MAX_NOTIFICATION_TEXT)
}
