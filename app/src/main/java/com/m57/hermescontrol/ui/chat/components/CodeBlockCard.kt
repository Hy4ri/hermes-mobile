package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.CodeTerminalText
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.SearchHighlightColors
import com.m57.hermescontrol.theme.searchHighlightColors
import com.m57.hermescontrol.ui.chat.artifacts.ArtifactKind
import com.m57.hermescontrol.ui.chat.artifacts.ArtifactModel
import com.m57.hermescontrol.ui.chat.artifacts.detectArtifact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Terminal-style card for a fenced code block with syntax highlighting,
 * a language badge, and a copy button.
 *
 * Previewable blocks (HTML / SVG / Mermaid — Claude-artifact style) also get
 * a Preview button that opens [onPreview] with the detected artifact.
 */
@Composable
fun CodeBlockCard(
    code: String,
    language: String?,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    searchQuery: String = "",
    isCurrentMatch: Boolean = false,
    onPreview: ((ArtifactModel) -> Unit)? = null,
) {
    val highlights = searchHighlightColors(LocalHermesStatusColors.current)
    val highlighted by produceState(
        initialValue = remember(code) { AnnotatedString(code) },
        key1 = code,
    ) {
        value =
            withContext(Dispatchers.Default) {
                highlightSyntax(code)
            }
    }
    // Detection is a cheap string scan — no need to offload. Remembered per
    // block so recompositions don't rescan.
    val artifact = remember(code, language) { detectArtifact(language, code) }

    CodeTerminalCard(
        textToCopy = code,
        modifier = modifier,
        testTag = "code_block",
        title = language?.takeIf { it.isNotBlank() }?.uppercase(),
        onCopy = onCopy,
        copyContentDescription = "Copy code",
        headerActions =
            if (artifact != null && onPreview != null) {
                {
                    PreviewAction(artifact = artifact, onPreview = onPreview)
                }
            } else {
                null
            },
    ) {
        // Code is inherently LTR: force it so RTL layouts neither reorder the
        // text nor start the horizontal scroll at the right edge.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text =
                    remember(highlighted, searchQuery, isCurrentMatch, highlights) {
                        highlighted.withSearchHighlights(searchQuery, isCurrentMatch, highlights)
                    },
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = CodeTerminalText,
                softWrap = false,
                modifier =
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

/** Preview button shown in the header of previewable code blocks. */
@Composable
private fun PreviewAction(
    artifact: ArtifactModel,
    onPreview: (ArtifactModel) -> Unit,
) {
    TextButton(
        onClick = { onPreview(artifact) },
        modifier = Modifier.testTagForArtifactKind(artifact.kind),
    ) {
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text =
                when (artifact.kind) {
                    ArtifactKind.MERMAID -> stringResource(R.string.artifact_preview_diagram)
                    else -> stringResource(R.string.artifact_preview)
                },
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

private fun Modifier.testTagForArtifactKind(kind: ArtifactKind): Modifier =
    when (kind) {
        ArtifactKind.HTML -> this.testTag("artifact_preview_html")
        ArtifactKind.SVG -> this.testTag("artifact_preview_svg")
        ArtifactKind.MERMAID -> this.testTag("artifact_preview_mermaid")
    }

/** Overlay search-hit spans on an already syntax-highlighted string, keeping its existing styles. */
private fun AnnotatedString.withSearchHighlights(
    query: String,
    isCurrent: Boolean,
    highlights: SearchHighlightColors,
): AnnotatedString {
    if (query.isEmpty()) return this
    val (bg, fg) =
        if (isCurrent) {
            highlights.currentSearchBackground to highlights.currentSearchForeground
        } else {
            highlights.searchBackground to highlights.searchForeground
        }
    return buildAnnotatedString {
        append(this@withSearchHighlights)
        var from = 0
        while (true) {
            val hit = text.indexOf(query, from, ignoreCase = true)
            if (hit < 0) break
            addStyle(SpanStyle(background = bg, color = fg), hit, hit + query.length)
            from = hit + query.length
        }
    }
}
