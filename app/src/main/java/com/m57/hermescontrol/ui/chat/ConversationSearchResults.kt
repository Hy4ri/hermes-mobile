@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.m57.hermescontrol.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class SearchExcerpt(
    val text: String,
    val highlights: List<IntRange>,
)

internal fun searchExcerpt(
    text: String,
    query: String,
    offset: Int,
): SearchExcerpt {
    if (query.isBlank()) return SearchExcerpt("", emptyList())
    var start = (offset - 48).coerceAtLeast(0)
    if (start > 0 && text[start].isLowSurrogate()) start--
    var end = (offset + query.length + 88).coerceAtMost(text.length)
    if (end < text.length && text[end].isLowSurrogate()) end++
    val excerpt = (if (start > 0) "…" else "") + text.substring(start, end) + (if (end < text.length) "…" else "")
    val ranges = mutableListOf<IntRange>()
    var hit = excerpt.indexOf(query, ignoreCase = true)
    while (hit >= 0) {
        ranges.add(hit until hit + query.length)
        hit = excerpt.indexOf(query, hit + query.length, ignoreCase = true)
    }
    return SearchExcerpt(excerpt.replace('\n', ' '), ranges)
}

@Composable
internal fun ConversationSearchResults(
    state: ChatSearchState,
    messages: List<ChatMessage>,
    onSelect: (ChatMessage, SearchMatch) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val quiet = colors.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val dateFormat = remember { DateTimeFormatter.ofPattern("d MMM") }
    val today = LocalDate.now()
    val query = state.query
    val reveal = remember { Animatable(0f) }
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val hasResults = state.matchIndices.isNotEmpty()
    LaunchedEffect(hasResults) {
        if (hasResults) reveal.animateTo(1f, effects) else reveal.snapTo(0f)
    }
    // Block taps from reaching the composer beneath the search layer.
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .pointerInput(Unit) {}
            .imePadding(),
    ) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(state.matchIndices.size, key = { index ->
                val row = state.matchIndices[index]
                val id = messages.getOrNull(row)?.id ?: "missing-$row"
                "$id-${state.matchTargets[index]}-${state.matchOffsets[index]}"
            }) { index ->
                val messageIndex = state.matchIndices.getOrNull(index) ?: return@items
                val message = messages.getOrNull(messageIndex) ?: return@items
                if (message.id !in state.matchedIds) return@items
                val target = state.matchTargets[index]
                val offset = state.matchOffsets[index]
                val excerpt =
                    remember(message, target, query, offset) {
                        val text = searchTextFor(message, target)
                        if (text.regionMatches(offset, query, 0, query.length, ignoreCase = true)) {
                            searchExcerpt(text, query, offset)
                        } else {
                            null
                        }
                    } ?: return@items
                val date = Instant.ofEpochMilli(message.timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val delay = index.coerceAtMost(4) * 0.06f
                            val progress = ((reveal.value - delay) / (1f - delay)).coerceIn(0f, 1f)
                            alpha = progress
                            translationY = 8.dp.toPx() * (1f - progress)
                        }.testTag("search_result")
                        .clickable {
                            onSelect(message, SearchMatch(messageIndex, offset, target))
                        }.padding(horizontal = 22.dp, vertical = 12.dp),
                ) {
                    Row(Modifier.fillMaxWidth()) {
                        val author =
                            if (message.role ==
                                MessageRole.USER
                            ) {
                                R.string.hosted_actor_you
                            } else {
                                R.string.phone_hermes
                            }
                        Text(
                            stringResource(author),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (date == today) stringResource(R.string.phone_search_today) else date.format(dateFormat),
                            style = small,
                            color = quiet,
                        )
                    }
                    HighlightedExcerpt(excerpt)
                }
                if (index < state.matchIndices.lastIndex) {
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = colors.outlineVariant)
                }
            }
            if (state.matchCapped) {
                item {
                    Text(
                        stringResource(R.string.phone_search_cap, state.matchIndices.size),
                        Modifier.padding(22.dp),
                        color = quiet,
                    )
                }
            }
        }
    }
}

@Composable
private fun HighlightedExcerpt(excerpt: SearchExcerpt) {
    var layout by remember(excerpt) { mutableStateOf<TextLayoutResult?>(null) }
    val highlight = remember(excerpt) { Animatable(0f) }
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    LaunchedEffect(highlight) { highlight.animateTo(1f, effects) }
    val fill = MaterialTheme.colorScheme.surfaceContainerHigh
    Text(
        excerpt.text,
        style = MaterialTheme.typography.bodyLarge,
        onTextLayout = { layout = it },
        modifier =
            Modifier.padding(top = 4.dp).drawBehind {
                val result = layout ?: return@drawBehind
                for (range in excerpt.highlights) {
                    var start = range.first
                    while (start <= range.last) {
                        val line = result.getLineForOffset(start)
                        val end = minOf(range.last + 1, result.getLineEnd(line))
                        if (end <= start) break
                        val bounds = result.getPathForRange(start, end).getBounds()
                        drawRoundRect(
                            fill.copy(alpha = highlight.value),
                            bounds.topLeft,
                            bounds.size,
                            CornerRadius(4.dp.toPx()),
                        )
                        start = end
                    }
                }
            },
    )
}
