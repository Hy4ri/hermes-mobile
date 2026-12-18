@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.m57.hermescontrol.ui.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton

@Composable
fun CompactSearchInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    matchCount: Int? = null,
) {
    val textColor = MaterialTheme.colorScheme.onSurface

    // Value-based callback (value/onValueChange) compatibility boundary; keep BasicTextField(String) to preserve caller contract.
    @Suppress("DEPRECATION")
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape)
                .padding(start = 12.dp, end = if (value.isEmpty()) 12.dp else 0.dp),
        singleLine = true,
        cursorBrush = SolidColor(textColor),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = textColor),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        decorationBox = { innerTextField ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            text = stringResource(R.string.chat_search_placeholder),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    innerTextField()
                }
                if (value.isNotBlank() && matchCount != null) {
                    val countLabel = pluralStringResource(R.plurals.phone_search_count, matchCount, matchCount)
                    Text(
                        matchCount.toString(),
                        modifier = Modifier.clearAndSetSemantics { contentDescription = countLabel },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedVisibility(
                    visible = value.isNotEmpty(),
                    enter = fadeIn(effects) + scaleIn(effects, initialScale = 0.85f),
                    exit = fadeOut(effects) + scaleOut(effects, targetScale = 0.85f),
                ) {
                    val label = stringResource(R.string.chat_clear_search_desc)
                    HermesTooltip(label) {
                        IconButton(
                            onClick = { onValueChange("") },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = label,
                                modifier =
                                    Modifier
                                        .size(22.dp)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                                        .padding(4.dp),
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
fun SearchBarRow(
    searchQuery: String,
    onQueryChange: (String) -> Unit,
    searchMatchCount: Int = 0,
    searchMatchCapped: Boolean = false,
    currentMatchIndex: Int = -1,
    onNavigateUp: () -> Unit = {},
    onNavigateDown: () -> Unit = {},
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompactSearchInput(
            value = searchQuery,
            matchCount = searchMatchCount,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        Box(
            modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.phone_cancel), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
