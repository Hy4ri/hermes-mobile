package com.m57.hermescontrol.ui.sessions.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.parseProjectColor

@Composable
internal fun SessionActionMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 200.dp, max = 280.dp).testTag("session_action_menu"),
        shape = MaterialTheme.shapes.medium,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        content = content,
    )
}

@Composable
internal fun SessionActionItems(
    title: String,
    onDismiss: () -> Unit,
    isDeleting: Boolean,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    isPinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    isArchived: Boolean = false,
    onToggleArchive: (() -> Unit)? = null,
    projectLabel: String? = null,
    projectColor: String? = null,
    onChooseProject: (() -> Unit)? = null,
    onSelect: (() -> Unit)? = null,
    historyActionsEnabled: Boolean = true,
    canCloseSession: Boolean = true,
    canCloseSessionHint: String? = null,
) {
    val spacing = LocalSpacing.current
    val canDelete = !isDeleting && canCloseSession
    val deleteTint = MaterialTheme.colorScheme.error

    Text(
        text = title.ifBlank { stringResource(R.string.history_untitled) },
        modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.sessions_action_rename)) },
        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
        enabled = !isDeleting,
        onClick = {
            onDismiss()
            onRename()
        },
        modifier = Modifier.testTag("session_action_rename"),
    )
    if (onChooseProject != null) {
        val dotColor = remember(projectColor) { parseProjectColor(projectColor) }
        DropdownMenuItem(
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.sessions_action_project),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        if (dotColor != null) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(dotColor),
                            )
                        }
                        Text(
                            text = projectLabel ?: stringResource(R.string.sessions_action_project_none),
                            style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Content),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            leadingIcon = { Icon(Icons.Filled.Workspaces, contentDescription = null) },
            trailingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            enabled = historyActionsEnabled && !isDeleting,
            onClick = {
                onDismiss()
                onChooseProject()
            },
            modifier = Modifier.testTag("session_action_project"),
        )
    }
    if (onTogglePin != null) {
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(if (isPinned) R.string.sessions_action_unpin else R.string.sessions_action_pin),
                )
            },
            leadingIcon = {
                Icon(
                    if (isPinned) Icons.Outlined.PushPin else Icons.Filled.PushPin,
                    contentDescription = null,
                )
            },
            enabled = historyActionsEnabled && !isDeleting,
            onClick = {
                onDismiss()
                onTogglePin()
            },
        )
    }
    if (onToggleArchive != null) {
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (isArchived) R.string.sessions_action_unarchive else R.string.sessions_action_archive,
                    ),
                )
            },
            leadingIcon = {
                Icon(
                    if (isArchived) Icons.Filled.Unarchive else Icons.Filled.Archive,
                    contentDescription = null,
                )
            },
            enabled = historyActionsEnabled && !isDeleting && (isArchived || canCloseSession),
            onClick = {
                onDismiss()
                onToggleArchive()
            },
        )
    }
    if (onSelect != null) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.sessions_action_select)) },
            leadingIcon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
            enabled = !isDeleting,
            onClick = {
                onDismiss()
                onSelect()
            },
        )
    }
    HorizontalDivider(modifier = Modifier.padding(vertical = spacing.xs))
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_delete)) },
        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
        enabled = canDelete,
        colors = MenuDefaults.itemColors(textColor = deleteTint, leadingIconColor = deleteTint),
        onClick = {
            onDismiss()
            onDelete()
        },
        modifier = Modifier.testTag("session_action_delete"),
    )
    if (!canCloseSession && canCloseSessionHint != null) {
        Text(
            text = canCloseSessionHint,
            modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(name = "Chat actions", widthDp = 240)
@Preview(name = "History actions", widthDp = 240, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow RTL, large text", widthDp = 240, fontScale = 1.5f, locale = "ar")
@Composable
private fun SessionActionMenuPreview() {
    val isDark = androidx.compose.foundation.isSystemInDarkTheme()
    val direction =
        if (androidx.compose.ui.platform.LocalConfiguration.current.layoutDirection ==
            android.view.View.LAYOUT_DIRECTION_RTL
        ) {
            androidx.compose.ui.unit.LayoutDirection.Rtl
        } else {
            androidx.compose.ui.unit.LayoutDirection.Ltr
        }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides direction,
    ) {
        HermesControlTheme {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.padding(vertical = LocalSpacing.current.sm)) {
                    SessionActionItems(
                        title = stringResource(R.string.history_untitled),
                        onDismiss = {},
                        isDeleting = false,
                        onRename = {},
                        onDelete = {},
                        isPinned = isDark,
                        isArchived = isDark,
                        onTogglePin = {},
                        onToggleArchive = {},
                        projectLabel = if (isDark) "Hermes Mobile" else null,
                        projectColor = if (isDark) "#3B82F6" else null,
                        onChooseProject = {},
                        onSelect = if (isDark) ({}) else null,
                    )
                }
            }
        }
    }
}
