package com.m57.hermescontrol.plugins

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.ws.ContextCompletionItem
import com.m57.hermescontrol.data.ws.PluginManageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Extracts an active trailing `@<prefix>` context reference token from a composer draft,
 * returning `(tokenStartIndex, prefix)` or null when not editing an `@` reference.
 */
internal fun extractTrailingAtReference(text: CharSequence): Pair<Int, String>? {
    val s = text.toString()
    if (s.isEmpty()) return null
    val lastSpace = s.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
    val tokenStart = lastSpace + 1
    if (tokenStart >= s.length || s[tokenStart] != '@') return null
    val prefix = s.substring(tokenStart + 1)
    if (prefix.length > 120) return null
    return tokenStart to prefix
}

/**
 * Compact strip rendered above `ChatInputBar` providing:
 * 1. `@` workspace file/context reference completion via gateway `complete.path`.
 * 2. One-tap access to plugin-registered `PALETTE_AREA` commands when any desktop plugin
 *    contributes palette commands.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginComposerExtras(
    inputState: TextFieldState,
    isConnected: Boolean,
    modifier: Modifier = Modifier,
) {
    val hostSnapshot by PluginHostRuntime.snapshot.collectAsState()
    val repo = remember { PluginManageRepository() }
    var atSuggestions by remember { mutableStateOf<List<ContextCompletionItem>>(emptyList()) }
    var showPaletteSheet by remember { mutableStateOf(false) }

    val activeAt = extractTrailingAtReference(inputState.text)
    val activePrefix = activeAt?.second

    LaunchedEffect(activePrefix, isConnected) {
        if (activePrefix == null || !isConnected) {
            atSuggestions = emptyList()
            return@LaunchedEffect
        }
        delay(180L)
        atSuggestions =
            withContext(Dispatchers.IO) {
                runCatching { repo.completeContextPath(word = activePrefix).take(8) }.getOrElse { emptyList() }
            }
    }

    val paletteCommands = if (hostSnapshot.safeMode) emptyList() else hostSnapshot.paletteCommands

    if (atSuggestions.isNotEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 1.dp,
            modifier = modifier.fillMaxWidth(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                atSuggestions.forEach { item ->
                    val isDir = item.text.endsWith("/")
                    val display = item.display.ifBlank { item.text }
                    SuggestionChip(
                        onClick = {
                            val tokenStart = activeAt?.first ?: return@SuggestionChip
                            val suffix = if (isDir) "" else " "
                            val replacement = "@${item.text}$suffix"
                            inputState.edit {
                                replace(tokenStart, length, replacement)
                            }
                            if (!isDir) atSuggestions = emptyList()
                        },
                        icon = {
                            Icon(
                                imageVector = if (isDir) Icons.Filled.Folder else Icons.Filled.Description,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = {
                            Text(
                                text = display,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }
    } else if (paletteCommands.isNotEmpty()) {
        Row(
            modifier =
                modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AssistChip(
                onClick = { showPaletteSheet = true },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Extension,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text = "${stringResource(R.string.plugins_palette_title)} (${paletteCommands.size})",
                        maxLines = 1,
                    )
                },
            )
        }
    }

    if (showPaletteSheet) {
        ModalBottomSheet(onDismissRequest = { showPaletteSheet = false }) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
            ) {
                Text(
                    text = stringResource(R.string.plugins_palette_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                HorizontalDivider()
                if (paletteCommands.isEmpty()) {
                    Text(
                        text = stringResource(R.string.plugins_palette_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                } else {
                    paletteCommands.forEach { cmd ->
                        ListItem(
                            headlineContent = { Text(cmd.title) },
                            supportingContent =
                                if (cmd.subtitle.isNotBlank()) {
                                    { Text(cmd.subtitle) }
                                } else {
                                    { Text(cmd.category) }
                                },
                            leadingContent = {
                                Icon(Icons.Filled.Extension, contentDescription = null)
                            },
                            modifier =
                                Modifier.clickable {
                                    showPaletteSheet = false
                                    PluginHostRuntime.invokePaletteCommand(cmd.id)
                                },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
