package com.m57.hermescontrol.ui.chat.fullbleed

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.ui.chat.ChatMessage
import kotlinx.coroutines.delay

/**
 * Wraps a streaming [FullBleedAgentMessage] with a word-by-word typing reveal
 * effect (full-bleed counterpart to the removed bubble streaming wrapper).
 *
 * Shows words one at a time at [typingDelayMs] intervals while the message is
 * still streaming. When streaming completes the full text is shown
 * immediately. The underlying [ChatMessage.content] in state is never
 * modified — this is a display-only transformation.
 *
 * The blinking caret is drawn in a separate composable layer via
 * [graphicsLayer] rather than mutating the Markdown string, so caret blinks
 * never break inline Markdown syntax or re-trigger block parsing.
 */
@Composable
internal fun StreamingFullBleedWithTypingEffect(
    streaming: ChatMessage,
    typingDelayMs: Int,
    showReasoning: Boolean = true,
    onAnimationComplete: () -> Unit = {},
) {
    var visibleWordCount by remember { mutableIntStateOf(0) }
    val currentContent = rememberUpdatedState(streaming.content)
    val currentIsStreaming = rememberUpdatedState(streaming.isStreaming)
    val currentDelayMs = rememberUpdatedState(typingDelayMs)

    // Timer that ticks at the configured delay, incrementing the visible word
    // count each tick. Stops ticking when streaming ends, then shows all words.
    // Optimized: split is only called when waiting for new content, not per tick.
    LaunchedEffect(Unit) {
        var wordCount = 0
        while (true) {
            if (visibleWordCount < wordCount) {
                delay(currentDelayMs.value.toLong())
                visibleWordCount++
            } else {
                if (!currentIsStreaming.value) {
                    onAnimationComplete()
                    break
                }
                // Only split when we need to check for new content arriving
                val words = currentContent.value.split(" ")
                wordCount = words.size
                if (visibleWordCount < wordCount) continue
                delay(100)
            }
        }
        visibleWordCount = Int.MAX_VALUE
    }

    // Derive display text from the latest full content at each recomposition.
    // Never append a caret glyph to the Markdown source string.
    val words = remember(streaming.content) { streaming.content.split(" ") }
    val visibleCount =
        if (visibleWordCount >= Int.MAX_VALUE / 2) {
            words.size
        } else {
            visibleWordCount.coerceIn(0, words.size)
        }
    val isStreaming = currentIsStreaming.value
    val displayText =
        remember(words, visibleCount) {
            words.take(visibleCount.coerceAtLeast(1)).joinToString(" ")
        }

    val displayMessage =
        remember(streaming, displayText) {
            if (streaming.content == displayText) {
                streaming
            } else {
                streaming.copy(content = displayText)
            }
        }

    Column {
        FullBleedAgentMessage(
            message = displayMessage,
            showReasoning = showReasoning,
            searchQuery = "",
            isCurrentMatch = false,
        )
        if (isStreaming) {
            StreamingCaretBar(
                modifier = Modifier.padding(start = 16.dp, top = 2.dp),
            )
        }
    }
}

/**
 * Render-layer blinking caret bar. Uses [graphicsLayer] alpha animation so
 * blinking never recomposes the surrounding Markdown tree.
 */
@Composable
private fun StreamingCaretBar(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "streaming_caret")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 450, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "streaming_caret_alpha",
    )
    Box(
        modifier =
            modifier
                .size(width = 6.dp, height = 14.dp)
                .graphicsLayer { this.alpha = alpha }
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
                .testTag("streaming_caret"),
    )
}
