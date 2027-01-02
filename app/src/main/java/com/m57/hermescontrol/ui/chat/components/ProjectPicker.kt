package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.ProjectsScreen
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.parseProjectColor
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

private fun ProjectInfo.displayName(): String = name.trim().ifEmpty { slug ?: id }

@Composable
private fun ProjectDot(color: String?) {
    val parsed = remember(color) { parseProjectColor(color) }
    if (parsed != null) {
        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(parsed))
    }
}

/**
 * Workspace chip for a chat that has no messages yet: opens a project picker. Renders nothing when the
 * gateway offers no startable project, so users without projects see no extra control.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectPickerChip(
    projects: List<ProjectInfo>,
    selected: ProjectInfo?,
    onSelect: (ProjectInfo?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (projects.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Surface(
        onClick = { open = true },
        modifier = modifier.testTag("chat_project_chip"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            selected?.let { ProjectDot(it.color) }
            Text(
                text = selected?.displayName() ?: stringResource(R.string.chat_project_default),
                style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Content),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
    }
    if (open) {
        ProjectPickerSheet(
            title = stringResource(R.string.chat_project_picker_title),
            projects = projects,
            selected = selected,
            allowDefault = true,
            onSelect = onSelect,
            onDismiss = { open = false },
        )
    }
}

/** Bottom sheet listing [projects]; [allowDefault] adds the "no project" row (invalid for a move: it needs a folder). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectPickerSheet(
    title: String,
    projects: List<ProjectInfo>,
    selected: ProjectInfo?,
    allowDefault: Boolean,
    onSelect: (ProjectInfo?) -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = LocalSpacing.current
    // Open fully expanded: on long project lists, dragging Material3 1.5.0's ModalBottomSheet
    // up from PartiallyExpanded via its drag handle/header wedges row clicks and upward scroll.
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        // #1741: with enough projects the sheet is taller than the screen and ModalBottomSheet
        // does not scroll its content, so the rows past the fold used to be unreachable.
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = spacing.lg),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
            )
            if (allowDefault) {
                ProjectRow(stringResource(R.string.chat_project_default), null, selected == null) {
                    onDismiss()
                    onSelect(null)
                }
            }
            projects.forEach { project ->
                ProjectRow(project.displayName(), project.color, selected?.id == project.id) {
                    onDismiss()
                    onSelect(project)
                }
            }
        }
    }
}

@Composable
private fun ProjectLeadingMarker(color: String?) {
    val parsed = remember(color) { parseProjectColor(color) }
    Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        if (parsed != null) {
            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(parsed))
        } else {
            Icon(
                imageVector = Icons.Filled.Workspaces,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Bottom sheet to attach or detach a chat's explicit project membership (`project_membership`
 * `assigned` / `detached`) without altering its working folder.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectMembershipSheet(
    projects: List<ProjectInfo>,
    selectedProjectId: String?,
    hasAttachedProject: Boolean,
    onSelectProject: (ProjectInfo) -> Unit,
    onRemoveProject: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        ProjectMembershipSheetContent(
            projects = projects,
            selectedProjectId = selectedProjectId,
            hasAttachedProject = hasAttachedProject,
            onSelectProject = { project ->
                onDismiss()
                if (project.id != selectedProjectId) onSelectProject(project)
            },
            onRemoveProject = {
                onDismiss()
                onRemoveProject()
            },
            onOpenProjects = {
                onDismiss()
                NavigationController.navigateTo(ProjectsScreen)
            },
        )
    }
}

@Composable
internal fun ProjectMembershipSheetContent(
    projects: List<ProjectInfo>,
    selectedProjectId: String?,
    hasAttachedProject: Boolean,
    onSelectProject: (ProjectInfo) -> Unit,
    onRemoveProject: () -> Unit,
    onOpenProjects: () -> Unit,
) {
    val spacing = LocalSpacing.current
    val transparentRowColors = ListItemDefaults.colors(containerColor = Color.Transparent)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = spacing.lg)
                .testTag("project_membership_sheet"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm),
        ) {
            Text(
                text =
                    stringResource(
                        if (hasAttachedProject) {
                            R.string.sessions_project_change_title
                        } else {
                            R.string.sessions_project_attach_title
                        },
                    ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.sessions_project_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = spacing.xs),
            )
        }

        if (projects.isEmpty()) {
            Text(
                text = stringResource(R.string.sessions_project_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.md),
            )
            TextButton(
                onClick = onOpenProjects,
                modifier = Modifier.padding(horizontal = spacing.md).testTag("project_membership_open_projects"),
            ) {
                Text(stringResource(R.string.screen_projects))
            }
        } else {
            projects.forEach { project ->
                val isSelected = selectedProjectId == project.id
                ListItem(
                    colors = transparentRowColors,
                    leadingContent = { ProjectLeadingMarker(project.color) },
                    trailingContent = {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = stringResource(R.string.sessions_project_selected),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    modifier =
                        Modifier
                            .clickable { onSelectProject(project) }
                            .testTag("project_membership_item_${project.id}"),
                ) {
                    Text(
                        text = project.displayName(),
                        style =
                            MaterialTheme.typography.bodyLarge.copy(
                                textDirection = TextDirection.Content,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        color =
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (hasAttachedProject) {
            HorizontalDivider(modifier = Modifier.padding(vertical = spacing.xs))
            ListItem(
                colors = transparentRowColors,
                leadingContent = {
                    Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.LinkOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.sessions_project_remove_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                modifier =
                    Modifier
                        .clickable(onClick = onRemoveProject)
                        .testTag("project_membership_remove"),
            ) {
                Text(
                    text = stringResource(R.string.sessions_project_remove),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Preview(name = "Attached (Light)", widthDp = 360)
@Preview(name = "Attached (Dark)", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow RTL, large text", widthDp = 320, fontScale = 1.5f, locale = "ar")
@Composable
private fun ProjectMembershipSheetPreview() {
    val direction =
        if (LocalConfiguration.current.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) {
            LayoutDirection.Rtl
        } else {
            LayoutDirection.Ltr
        }
    val sampleProjects =
        listOf(
            ProjectInfo(id = "p1", name = "Hermes Mobile", color = "#3B82F6"),
            ProjectInfo(id = "p2", name = "Homelab Infrastructure", color = "#10B981"),
            ProjectInfo(id = "p3", name = "Quick Notes"),
        )
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        HermesControlTheme {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                ProjectMembershipSheetContent(
                    projects = sampleProjects,
                    selectedProjectId = "p1",
                    hasAttachedProject = true,
                    onSelectProject = {},
                    onRemoveProject = {},
                    onOpenProjects = {},
                )
            }
        }
    }
}

@Preview(name = "Unattached (Dark)", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ProjectMembershipSheetUnattachedPreview() {
    val sampleProjects =
        listOf(
            ProjectInfo(id = "p1", name = "Hermes Mobile", color = "#3B82F6"),
            ProjectInfo(id = "p2", name = "Quick Notes"),
        )
    HermesControlTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            ProjectMembershipSheetContent(
                projects = sampleProjects,
                selectedProjectId = null,
                hasAttachedProject = false,
                onSelectProject = {},
                onRemoveProject = {},
                onOpenProjects = {},
            )
        }
    }
}

@Composable
private fun ProjectRow(
    label: String,
    color: String?,
    checked: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        leadingContent = { ProjectDot(color) },
        trailingContent = { if (checked) Icon(Icons.Filled.Check, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
    }
}

/**
 * Project marker once the first message has locked the chat's workspace. [project] null is the default workspace.
 * With [onLongClick] the badge is the entry point for moving the chat to another project (long-press, also
 * exposed to accessibility services under [R.string.chat_project_move_action_label]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProjectBadge(
    project: ProjectInfo?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val spacing = LocalSpacing.current
    val gesture =
        if (onLongClick != null) {
            Modifier.combinedClickable(
                onClick = {},
                onLongClick = onLongClick,
                onLongClickLabel = stringResource(R.string.chat_project_move_action_label),
            )
        } else {
            Modifier
        }
    Row(
        modifier = modifier.then(gesture).padding(vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProjectDot(project?.color)
        if (project?.color != null) Spacer(modifier = Modifier.width(spacing.sm))
        Text(
            project?.displayName() ?: stringResource(R.string.chat_project_default),
            style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Content),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // #2030: single-line ellipsized badge, never one character per line
            // when the footer row leaves it a narrow share.
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
