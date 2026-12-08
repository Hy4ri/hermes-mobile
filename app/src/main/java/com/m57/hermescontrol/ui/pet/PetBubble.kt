package com.m57.hermescontrol.ui.pet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import kotlin.random.Random

/**
 * Picks a short status phrase for [state] from [options], avoiding repeating [previous]
 * when more than one option is available.
 */
internal fun pickPetBubbleLine(
    options: Array<String>,
    previous: String?,
    random: Random = Random.Default,
): String {
    if (options.isEmpty()) return ""
    if (options.size == 1) return options[0]
    val candidates = options.filter { it != previous }
    val pool = if (candidates.isNotEmpty()) candidates else options.toList()
    return pool[random.nextInt(pool.size)]
}

/**
 * Speech bubble + status glyph above the chat pet, mirroring desktop `pet-bubble.tsx`.
 *
 * Hidden at [PetState.IDLE]; shown for active/transient states (`RUN`, `REVIEW`,
 * `WAITING`, `FAILED`, `WAVE`, `JUMP`).
 */
@Composable
fun PetBubble(
    state: PetState,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
) {
    if (!visible || state == PetState.IDLE) return

    val arrayRes =
        when (state) {
            PetState.RUN -> R.array.pet_bubble_run
            PetState.REVIEW -> R.array.pet_bubble_review
            PetState.WAITING -> R.array.pet_bubble_waiting
            PetState.WAVE -> R.array.pet_bubble_wave
            PetState.JUMP -> R.array.pet_bubble_jump
            PetState.FAILED -> R.array.pet_bubble_failed
            PetState.IDLE -> return
        }
    val options = stringArrayResource(arrayRes)
    var line by remember { mutableStateOf("") }
    LaunchedEffect(state, options.contentHashCode()) {
        line = pickPetBubbleLine(options, previous = line)
    }
    val displayLine = line.ifEmpty { options.firstOrNull().orEmpty() }
    if (displayLine.isBlank()) return

    val containerColor =
        when (state) {
            PetState.FAILED -> MaterialTheme.colorScheme.errorContainer
            PetState.WAITING -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val contentColor =
        when (state) {
            PetState.FAILED -> MaterialTheme.colorScheme.onErrorContainer
            PetState.WAITING -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurface
        }
    val glyph =
        when (state) {
            PetState.FAILED -> Icons.Rounded.ErrorOutline
            PetState.WAITING -> Icons.Rounded.Schedule
            else -> null
        }

    Surface(
        modifier =
            modifier
                .widthIn(max = 180.dp)
                .testTag(TEST_TAG_BUBBLE),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (glyph != null) {
                Icon(
                    imageVector = glyph,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = displayLine,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal const val TEST_TAG_BUBBLE = "chat_pet_bubble"
