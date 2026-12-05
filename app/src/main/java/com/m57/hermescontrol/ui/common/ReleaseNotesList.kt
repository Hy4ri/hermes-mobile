package com.m57.hermescontrol.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.update.ReleaseNoteGroup
import com.m57.hermescontrol.data.update.ReleaseNoteSection
import com.m57.hermescontrol.data.update.ReleaseNotes

/** Scrollable rounded container rendering parsed [ReleaseNotes] with grouped headings and footer. */
@Composable
internal fun ReleaseNotesBox(
    notes: ReleaseNotes,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ReleaseNotesList(notes)
    }
}

@Composable
internal fun ReleaseNotesList(notes: ReleaseNotes) {
    notes.sections.forEach { section ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            section.heading()?.let { heading ->
                Text(
                    text = heading,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            section.items.forEach { item -> ReleaseNoteItem(item) }
        }
    }
    val footer =
        listOfNotNull(
            notes.internalChanges.takeIf { it > 0 }?.let {
                pluralStringResource(R.plurals.whats_new_internal_changes, it, it)
            },
            notes.contributors.takeIf { it.isNotEmpty() }?.let { authors ->
                stringResource(R.string.whats_new_thanks, authors.joinToString(", ") { "@$it" })
            },
        )
    if (footer.isNotEmpty()) {
        Text(
            text = footer.joinToString("\n"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReleaseNoteSection.heading(): String? =
    when (group) {
        ReleaseNoteGroup.FEATURES -> stringResource(R.string.whats_new_section_features)
        ReleaseNoteGroup.IMPROVEMENTS -> stringResource(R.string.whats_new_section_improvements)
        ReleaseNoteGroup.FIXES -> stringResource(R.string.whats_new_section_fixes)
        null -> title
    }

@Composable
private fun ReleaseNoteItem(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
