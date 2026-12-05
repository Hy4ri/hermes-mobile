package com.m57.hermescontrol.ui.chat.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.hrm.latex.renderer.measure.LatexMeasurerState
import com.m57.hermescontrol.theme.SearchHighlightColors
import com.m57.hermescontrol.util.BidiUtils

@Composable
fun MarkdownTable(
    block: MdBlock.Table,
    textColor: Color,
    latexMeasurer: LatexMeasurerState,
    searchQuery: String,
    isCurrentMatch: Boolean,
    linkColor: Color,
    highlights: SearchHighlightColors,
    modifier: Modifier = Modifier,
) {
    val isRtl =
        remember(block) {
            block.header.any { BidiUtils.isRtlText(it) } ||
                block.rows.any { row -> row.any { BidiUtils.isRtlText(it) } }
        }
    val tableDirection = if (isRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
    val headerBg = textColor.copy(alpha = 0.08f)
    val alignments = block.alignments
    val cellStyle = MaterialTheme.typography.bodySmall
    // Header cells render bold, so their intrinsic width must be measured with
    // the same weight; measuring everything as body text under-sizes headers.
    val headerStyle = cellStyle.copy(fontWeight = FontWeight.Bold)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val intrinsicWidths =
        remember(block, cellStyle, headerStyle, density, textMeasurer) {
            val padding = with(density) { MarkdownTableLayout.CELL_PADDING.roundToPx() }
            val minimum = with(density) { MarkdownTableLayout.MIN_CELL_WIDTH.roundToPx() }
            val maximum = with(density) { MarkdownTableLayout.MAX_CELL_WIDTH.roundToPx() }
            val columnCount = maxOf(block.header.size, block.rows.maxOfOrNull { it.size } ?: 0)
            List(columnCount) { column ->
                val headerWidth =
                    block.header.getOrNull(column)?.let { cell ->
                        textMeasurer.measure(text = cell.take(128), style = headerStyle, maxLines = 1).size.width
                    } ?: 0
                val bodyWidth =
                    block.rows
                        .mapNotNull { it.getOrNull(column) }
                        .maxOfOrNull { cell ->
                            textMeasurer.measure(text = cell.take(128), style = cellStyle, maxLines = 1).size.width
                        } ?: 0
                val contentWidth = maxOf(headerWidth, bodyWidth)
                with(density) { (contentWidth + padding).coerceIn(minimum, maximum).toDp() }
            }
        }
    CompositionLocalProvider(LocalLayoutDirection provides tableDirection) {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val layoutResult =
                remember(intrinsicWidths, maxWidth) {
                    MarkdownTableLayout.computeColumnWidths(
                        columnCount = intrinsicWidths.size,
                        contentWidths = intrinsicWidths,
                        availableWidth = maxWidth,
                    )
                }
            val columnWidths = layoutResult.widths
            val scrollState = rememberScrollState()
            val scrollModifier =
                if (layoutResult.requiresScroll) {
                    Modifier.horizontalScroll(scrollState)
                } else {
                    Modifier
                }

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(scrollModifier)
                        .padding(vertical = 4.dp),
            ) {
                Row(modifier = Modifier.background(headerBg), verticalAlignment = Alignment.Top) {
                    block.header.forEachIndexed { idx, cell ->
                        MarkdownInlineText(
                            text = cell,
                            textColor = textColor,
                            latexMeasurer = latexMeasurer,
                            style =
                                MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    textAlign = tableTextAlign(alignments.getOrNull(idx)),
                                ),
                            searchQuery = searchQuery,
                            isCurrentMatch = isCurrentMatch,
                            linkColor = linkColor,
                            highlights = highlights,
                            modifier =
                                Modifier
                                    .width(columnWidths[idx])
                                    .testTag("markdown_table_header_$idx")
                                    .padding(6.dp),
                        )
                    }
                }
                HorizontalDivider(color = textColor.copy(alpha = 0.25f))
                // Body rows
                block.rows.forEachIndexed { rowIndex, row ->
                    Row(verticalAlignment = Alignment.Top) {
                        row.forEachIndexed { idx, cell ->
                            MarkdownInlineText(
                                text = cell,
                                textColor = textColor,
                                latexMeasurer = latexMeasurer,
                                style =
                                    MaterialTheme.typography.bodySmall.copy(
                                        textAlign = tableTextAlign(alignments.getOrNull(idx)),
                                    ),
                                searchQuery = searchQuery,
                                isCurrentMatch = isCurrentMatch,
                                linkColor = linkColor,
                                highlights = highlights,
                                modifier =
                                    Modifier
                                        .width(columnWidths[idx])
                                        .testTag("markdown_table_cell_${rowIndex}_$idx")
                                        .padding(6.dp),
                            )
                        }
                    }
                    HorizontalDivider(color = textColor.copy(alpha = 0.1f))
                }
            }
        }
    }
}

private fun tableTextAlign(align: TableAlign?): TextAlign =
    when (align) {
        TableAlign.CENTER -> TextAlign.Center
        TableAlign.RIGHT -> TextAlign.End
        else -> TextAlign.Start
    }
