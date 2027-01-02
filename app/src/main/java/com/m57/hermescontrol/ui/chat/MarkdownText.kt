package com.m57.hermescontrol.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.latex.renderer.LatexAutoWrap
import com.hrm.latex.renderer.measure.LatexMeasurerState
import com.hrm.latex.renderer.measure.rememberLatexMeasurer
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.GatewayFileClient
import com.m57.hermescontrol.plugins.PluginDirectiveBlock
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.SearchHighlightColors
import com.m57.hermescontrol.theme.searchHighlightColors
import com.m57.hermescontrol.ui.chat.artifacts.ArtifactModel
import com.m57.hermescontrol.ui.chat.markdown.BulletRun
import com.m57.hermescontrol.ui.chat.markdown.FnNote
import com.m57.hermescontrol.ui.chat.markdown.InlineMathSegment
import com.m57.hermescontrol.ui.chat.markdown.MarkdownInlineStyler
import com.m57.hermescontrol.ui.chat.markdown.MarkdownInlineText
import com.m57.hermescontrol.ui.chat.markdown.MarkdownMediaResolver
import com.m57.hermescontrol.ui.chat.markdown.MarkdownTable
import com.m57.hermescontrol.ui.chat.markdown.MdBlock
import com.m57.hermescontrol.ui.chat.markdown.TableAlign
import com.m57.hermescontrol.ui.chat.markdown.buildBulletRunText
import com.m57.hermescontrol.ui.chat.markdown.coalesceBulletRuns
import com.m57.hermescontrol.ui.chat.markdown.parseBlocks
import com.m57.hermescontrol.ui.chat.markdown.splitInlineMath
import com.m57.hermescontrol.ui.chat.markdown.splitStreamingMarkdown
import com.m57.hermescontrol.util.BidiUtils

private val URL_PATTERN = Regex("""https?://[^\s)>\[\]"'‘’]+""")

private fun bidiTextDirection(isRtl: Boolean): TextDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr

/**
 * Renders chat assistant text as Markdown, including while it streams. The
 * upstream token buffer coalesces deltas; parsing is memoized for identical text
 * so completion does not swap a plain-text row for a differently sized block tree.
 *
 * Supports: fenced ```code``` blocks (horizontal scroll + copy), inline `code`, **bold**, *italic*,
 * ***bold italic***, ~~strike~~, ==highlight==, ^sup^ / ~sub~, <kbd>keys</kbd>, headings,
 * bullet/ordered/task lists, > blockquotes, definition lists, tables, --- rules, footnotes, and
 * [links](url) / bare URLs, and inline/display LaTeX math using `$…$` / `$$…$$`.
 */
@Composable
fun MarkdownText(
    text: String,
    textColor: Color,
    isStreaming: Boolean = false,
    searchQuery: String = "",
    isCurrentMatch: Boolean = false,
    modifier: Modifier = Modifier,
    onImageClick: (ImageViewerModel) -> Unit = {},
    onArtifactClick: ((ArtifactModel) -> Unit)? = null,
) {
    val statusColors = LocalHermesStatusColors.current
    val highlights = searchHighlightColors(statusColors)
    val linkColor = MaterialTheme.colorScheme.primary
    val streamingSplit =
        remember(text, isStreaming) {
            if (isStreaming) splitStreamingMarkdown(text) else null
        }
    val settledBlocks =
        remember(streamingSplit?.settled) {
            val settled = streamingSplit?.settled
            if (!settled.isNullOrEmpty()) coalesceBulletRuns(parseBlocks(settled)) else emptyList()
        }
    val activeBlocks =
        remember(if (isStreaming) streamingSplit?.tail else text, isStreaming) {
            val source = if (isStreaming) streamingSplit?.tail.orEmpty() else text
            if (source.isNotEmpty()) coalesceBulletRuns(parseBlocks(source)) else emptyList()
        }
    val latexMeasurer = rememberLatexMeasurer()

    Column(modifier = modifier.fillMaxWidth()) {
        if (settledBlocks.isNotEmpty()) {
            MarkdownBlockList(
                blocks = settledBlocks,
                textColor = textColor,
                isStreaming = false,
                latexMeasurer = latexMeasurer,
                searchQuery = searchQuery,
                isCurrentMatch = isCurrentMatch,
                linkColor = linkColor,
                highlights = highlights,
                onImageClick = onImageClick,
                onArtifactClick = onArtifactClick,
            )
        }
        if (activeBlocks.isNotEmpty()) {
            MarkdownBlockList(
                blocks = activeBlocks,
                textColor = textColor,
                isStreaming = isStreaming,
                latexMeasurer = latexMeasurer,
                searchQuery = searchQuery,
                isCurrentMatch = isCurrentMatch,
                linkColor = linkColor,
                highlights = highlights,
                onImageClick = onImageClick,
                onArtifactClick = onArtifactClick,
            )
        }
    }
}

@Composable
private fun MarkdownBlockList(
    blocks: List<MdBlock>,
    textColor: Color,
    isStreaming: Boolean,
    latexMeasurer: LatexMeasurerState,
    searchQuery: String,
    isCurrentMatch: Boolean,
    linkColor: Color,
    highlights: SearchHighlightColors,
    onImageClick: (ImageViewerModel) -> Unit,
    onArtifactClick: ((ArtifactModel) -> Unit)?,
) {
    for (block in blocks) {
        when (block) {
            is MdBlock.Code -> {
                com.m57.hermescontrol.ui.chat.components.CodeBlockCard(
                    code = block.code,
                    language = block.language,
                    onCopy = { /* clipboard handled internally */ },
                    searchQuery = searchQuery,
                    isCurrentMatch = isCurrentMatch,
                    onPreview = onArtifactClick,
                )
            }

            is MdBlock.Math -> {
                LatexAutoWrap(
                    latex = block.latex,
                    config =
                        LatexConfig(
                            fontSize = 18.sp,
                            theme = LatexTheme.light(color = textColor, backgroundColor = Color.Transparent),
                            accessibilityEnabled = true,
                        ),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            }

            is MdBlock.Hr -> {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = textColor.copy(alpha = 0.25f),
                )
            }

            is MdBlock.Heading -> {
                val headingStyle =
                    when (block.level) {
                        1 -> MaterialTheme.typography.headlineMedium
                        2 -> MaterialTheme.typography.headlineSmall
                        3 -> MaterialTheme.typography.titleMedium
                        4 -> MaterialTheme.typography.titleSmall
                        5 -> MaterialTheme.typography.labelLarge
                        else -> MaterialTheme.typography.labelMedium
                    }
                val isRtl = remember(block.text) { BidiUtils.isRtlText(block.text) }
                val blockDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
                CompositionLocalProvider(LocalLayoutDirection provides blockDirection) {
                    MarkdownInlineText(
                        text = block.text,
                        isRtlOverride = isRtl,
                        textColor = textColor,
                        latexMeasurer = latexMeasurer,
                        style =
                            headingStyle.copy(
                                fontWeight = FontWeight.Bold,
                                textDirection = bidiTextDirection(isRtl),
                            ),
                        searchQuery = searchQuery,
                        isCurrentMatch = isCurrentMatch,
                        linkColor = linkColor,
                        highlights = highlights,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }

            is BulletRun -> {
                val density = LocalDensity.current
                val bodyStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr)
                val textMeasurer = rememberTextMeasurer()
                val runText =
                    remember(
                        block,
                        density,
                        bodyStyle,
                        textColor,
                        searchQuery,
                        isCurrentMatch,
                        linkColor,
                        highlights,
                    ) {
                        buildBulletRunText(
                            run = block,
                            density = density,
                            textColor = textColor,
                            searchQuery = searchQuery,
                            isCurrentMatch = isCurrentMatch,
                            linkColor = linkColor,
                            highlights = highlights,
                            prefixWidth = { prefix ->
                                with(density) {
                                    textMeasurer
                                        .measure(prefix, bodyStyle)
                                        .size.width
                                        .toSp()
                                }
                            },
                        )
                    }
                Text(
                    text = runText,
                    color = textColor,
                    style = bodyStyle,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                )
            }

            is MdBlock.Bullet -> {
                val indent = (block.level * 16).dp
                val isRtl = remember(block.text) { BidiUtils.isRtlText(block.text) }
                val blockDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
                CompositionLocalProvider(LocalLayoutDirection provides blockDirection) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(start = indent)
                                .padding(vertical = 1.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        val bulletChar =
                            when (block.level % 3) {
                                0 -> "•"
                                1 -> "◦"
                                else -> "▪"
                            }
                        Text(
                            text = bulletChar,
                            color = textColor,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            MarkdownInlineText(
                                text = block.text,
                                isRtlOverride = isRtl,
                                textColor = textColor,
                                latexMeasurer = latexMeasurer,
                                style =
                                    MaterialTheme.typography.bodyMedium.copy(
                                        textDirection = bidiTextDirection(isRtl),
                                    ),
                                searchQuery = searchQuery,
                                isCurrentMatch = isCurrentMatch,
                                linkColor = linkColor,
                                highlights = highlights,
                            )
                            if (block.nestedSource.isNotEmpty()) {
                                MarkdownText(
                                    text = block.nestedSource,
                                    textColor = textColor,
                                    searchQuery = searchQuery,
                                    isCurrentMatch = isCurrentMatch,
                                    onImageClick = onImageClick,
                                    onArtifactClick = onArtifactClick,
                                )
                            }
                        }
                    }
                }
            }

            is MdBlock.Task -> {
                val indent = (block.level * 16).dp
                val isRtl = remember(block.text) { BidiUtils.isRtlText(block.text) }
                val blockDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
                CompositionLocalProvider(LocalLayoutDirection provides blockDirection) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(start = indent)
                                .padding(vertical = 1.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector =
                                if (block.checked) {
                                    Icons.Outlined.CheckBox
                                } else {
                                    Icons.Outlined.CheckBoxOutlineBlank
                                },
                            contentDescription = null,
                            tint =
                                if (block.checked) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    textColor.copy(
                                        alpha = 0.6f,
                                    )
                                },
                            modifier = Modifier.size(18.dp).padding(top = 1.dp, end = 6.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            MarkdownInlineText(
                                text = block.text,
                                isRtlOverride = isRtl,
                                textColor = textColor,
                                latexMeasurer = latexMeasurer,
                                style =
                                    MaterialTheme.typography.bodyMedium.copy(
                                        textDirection = bidiTextDirection(isRtl),
                                    ),
                                searchQuery = searchQuery,
                                isCurrentMatch = isCurrentMatch,
                                linkColor = linkColor,
                                highlights = highlights,
                            )
                            if (block.nestedSource.isNotEmpty()) {
                                MarkdownText(
                                    text = block.nestedSource,
                                    textColor = textColor,
                                    searchQuery = searchQuery,
                                    isCurrentMatch = isCurrentMatch,
                                    onImageClick = onImageClick,
                                    onArtifactClick = onArtifactClick,
                                )
                            }
                        }
                    }
                }
            }

            is MdBlock.Ordered -> {
                val indent = (block.level * 16).dp
                val isRtl = remember(block.text) { BidiUtils.isRtlText(block.text) }
                val blockDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
                CompositionLocalProvider(LocalLayoutDirection provides blockDirection) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(start = indent)
                                .padding(vertical = 1.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "${block.index}.",
                            color = textColor,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            MarkdownInlineText(
                                text = block.text,
                                isRtlOverride = isRtl,
                                textColor = textColor,
                                latexMeasurer = latexMeasurer,
                                style =
                                    MaterialTheme.typography.bodyMedium.copy(
                                        textDirection = bidiTextDirection(isRtl),
                                    ),
                                searchQuery = searchQuery,
                                isCurrentMatch = isCurrentMatch,
                                linkColor = linkColor,
                                highlights = highlights,
                            )
                            if (block.nestedSource.isNotEmpty()) {
                                MarkdownText(
                                    text = block.nestedSource,
                                    textColor = textColor,
                                    searchQuery = searchQuery,
                                    isCurrentMatch = isCurrentMatch,
                                    onImageClick = onImageClick,
                                    onArtifactClick = onArtifactClick,
                                )
                            }
                        }
                    }
                }
            }

            is MdBlock.Quote -> {
                val isRtl = remember(block.text) { BidiUtils.isRtlText(block.text) }
                val blockDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
                val quoteBarColor = textColor.copy(alpha = 0.35f)
                CompositionLocalProvider(LocalLayoutDirection provides blockDirection) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .drawBehind {
                                    val barWidth = 3.dp.toPx()
                                    val barLeft =
                                        if (layoutDirection == LayoutDirection.Rtl) {
                                            size.width - barWidth
                                        } else {
                                            0f
                                        }
                                    drawRoundRect(
                                        color = quoteBarColor,
                                        topLeft = Offset(x = barLeft, y = 0f),
                                        size = Size(width = barWidth, height = size.height),
                                        cornerRadius = CornerRadius(2.dp.toPx()),
                                    )
                                }.padding(start = 11.dp),
                    ) {
                        val nestedBlocks = remember(block.text) { parseBlocks(block.text) }
                        if (nestedBlocks.size == 1 && nestedBlocks.single() is MdBlock.Paragraph) {
                            MarkdownInlineText(
                                text = block.text,
                                isRtlOverride = isRtl,
                                textColor = textColor,
                                latexMeasurer = latexMeasurer,
                                style =
                                    MaterialTheme.typography.bodyMedium.copy(
                                        fontStyle = FontStyle.Italic,
                                        textDirection = bidiTextDirection(isRtl),
                                    ),
                                searchQuery = searchQuery,
                                isCurrentMatch = isCurrentMatch,
                                linkColor = linkColor,
                                highlights = highlights,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            MarkdownText(
                                text = block.text,
                                textColor = textColor,
                                searchQuery = searchQuery,
                                isCurrentMatch = isCurrentMatch,
                                modifier = Modifier.fillMaxWidth(),
                                onImageClick = onImageClick,
                                onArtifactClick = onArtifactClick,
                            )
                        }
                    }
                }
            }

            is MdBlock.Video -> {
                val resolvedUri = remember(block.uri) { MarkdownMediaResolver.resolveImageUrl(block.uri) }
                var showVideoDialog by remember(block.uri) { mutableStateOf(false) }
                androidx.compose.foundation.layout.Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                ) {
                    com.m57.hermescontrol.ui.chat.components.InlineMediaPlayer(
                        uri = resolvedUri,
                        onFullScreenClick = { showVideoDialog = true },
                    )
                    if (showVideoDialog) {
                        com.m57.hermescontrol.ui.chat.components.MediaViewerDialog(
                            mediaUri = resolvedUri,
                            onDismissRequest = { showVideoDialog = false },
                        )
                    }
                }
            }

            is MdBlock.Image -> {
                val model: Any = remember(block.uri) { MarkdownMediaResolver.resolveImageUrl(block.uri) }
                val isGif =
                    remember(block.uri) {
                        block.uri.contains(".gif", ignoreCase = true) ||
                            block.uri.startsWith("data:image/gif", ignoreCase = true)
                    }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                ) {
                    com.m57.hermescontrol.ui.chat.components.GifImageThumbnail(
                        model = model,
                        contentDescription = block.alt.ifBlank { null },
                        isGif = isGif,
                        onClick = {
                            onImageClick(
                                ImageViewerModel(
                                    model = block.uri,
                                    name = block.alt,
                                    mimeType = if (isGif) "image/gif" else "image/*",
                                ),
                            )
                        },
                    )
                }
            }

            is MdBlock.DefList -> {
                val isRtl =
                    remember(block.items) {
                        block.items.any { item ->
                            BidiUtils.isRtlText(item.term) ||
                                item.definitions.any { BidiUtils.isRtlText(it) }
                        }
                    }
                val blockDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
                CompositionLocalProvider(LocalLayoutDirection provides blockDirection) {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        block.items.forEach { item ->
                            val itemRtl = BidiUtils.isRtlText(item.term)
                            Text(
                                text = if (itemRtl) BidiUtils.anchorTrailingRtl(item.term) else item.term,
                                color = textColor,
                                style =
                                    MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        textDirection = bidiTextDirection(itemRtl),
                                    ),
                            )
                            item.definitions.forEach { def ->
                                val defRtl = BidiUtils.isRtlText(def)
                                Text(
                                    text = if (defRtl) BidiUtils.anchorTrailingRtl(def) else def,
                                    color = textColor,
                                    style =
                                        MaterialTheme.typography.bodyMedium.copy(
                                            textDirection = bidiTextDirection(defRtl),
                                        ),
                                    modifier = Modifier.padding(start = 16.dp, bottom = 2.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                        }
                    }
                }
            }

            is MdBlock.Table -> {
                MarkdownTable(
                    block = block,
                    textColor = textColor,
                    latexMeasurer = latexMeasurer,
                    searchQuery = searchQuery,
                    isCurrentMatch = isCurrentMatch,
                    linkColor = linkColor,
                    highlights = highlights,
                )
            }

            is MdBlock.Footnotes -> {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 6.dp),
                    color = textColor.copy(alpha = 0.2f),
                )
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.chat_footnotes),
                        color = textColor,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                    block.notes.forEach { note ->
                        val isRtl = remember(note.text) { BidiUtils.isRtlText(note.text) }
                        val noteDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
                        CompositionLocalProvider(LocalLayoutDirection provides noteDirection) {
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                                Text(
                                    text = "[${note.id}] ",
                                    color = textColor,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                )
                                MarkdownInlineText(
                                    text = note.text,
                                    isRtlOverride = isRtl,
                                    textColor = textColor,
                                    latexMeasurer = latexMeasurer,
                                    style =
                                        MaterialTheme.typography.bodySmall.copy(
                                            textDirection = bidiTextDirection(isRtl),
                                        ),
                                    searchQuery = searchQuery,
                                    isCurrentMatch = isCurrentMatch,
                                    linkColor = linkColor,
                                    highlights = highlights,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            is MdBlock.Directive -> {
                PluginDirectiveBlock(
                    name = block.name,
                    attrs = block.attrs,
                    isStreaming = isStreaming,
                )
            }

            is MdBlock.Paragraph -> {
                val isRtl = remember(block.text) { BidiUtils.isRtlText(block.text) }
                val blockDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
                CompositionLocalProvider(LocalLayoutDirection provides blockDirection) {
                    MarkdownInlineText(
                        text = block.text,
                        isRtlOverride = isRtl,
                        textColor = textColor,
                        latexMeasurer = latexMeasurer,
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                textDirection = bidiTextDirection(isRtl),
                            ),
                        searchQuery = searchQuery,
                        isCurrentMatch = isCurrentMatch,
                        linkColor = linkColor,
                        highlights = highlights,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    )
                }
            }
        }
    }
}

internal fun parseInline(
    text: String,
    textColor: Color,
    searchQuery: String,
    isCurrentMatch: Boolean,
    linkColor: Color,
    highlights: SearchHighlightColors,
    isRtl: Boolean = BidiUtils.isRtlText(text),
): AnnotatedString =
    MarkdownInlineStyler.parseInline(
        text = text,
        textColor = textColor,
        searchQuery = searchQuery,
        isCurrentMatch = isCurrentMatch,
        linkColor = linkColor,
        highlights = highlights,
        isRtl = isRtl,
    )
