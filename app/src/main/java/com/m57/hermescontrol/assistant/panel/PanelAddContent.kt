package com.m57.hermescontrol.assistant.panel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.Dialog
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveTextButton
import com.m57.hermescontrol.ui.common.HermesIconButton

/** The Add button with its menu. */
@Composable
internal fun PanelAddButton(
    enabled: Boolean,
    onPick: (PanelPick) -> Unit,
    onSkills: () -> Unit,
    onPlugins: () -> Unit,
    modifier: Modifier = Modifier,
    screenCapture: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        HermesIconButton(
            imageVector = Icons.Filled.Add,
            label = stringResource(R.string.assistant_panel_add),
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.size(48.dp).testTag("assistant_panel_add"),
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            @Composable
            fun Entry(
                icon: ImageVector,
                label: Int,
                tag: String,
                onClick: () -> Unit,
            ) = DropdownMenuItem(
                text = { Text(stringResource(label)) },
                leadingIcon = { Icon(icon, contentDescription = null) },
                onClick = {
                    expanded = false
                    onClick()
                },
                modifier = Modifier.testTag("assistant_panel_add_$tag"),
            )
            Entry(Icons.Filled.CameraAlt, R.string.chat_attachment_camera, "camera") { onPick(PanelPick.CAMERA) }
            Entry(Icons.Filled.PhotoLibrary, R.string.chat_attachment_photos, "photos") { onPick(PanelPick.PHOTOS) }
            if (screenCapture) {
                Entry(Icons.Outlined.Screenshot, R.string.assistant_panel_screen, "screen") { onPick(PanelPick.SCREEN) }
            }
            Entry(Icons.AutoMirrored.Filled.InsertDriveFile, R.string.assistant_panel_files, "files") {
                onPick(PanelPick.FILES)
            }
            Entry(Icons.Filled.AutoAwesome, R.string.assistant_panel_skills, "skills", onSkills)
            Entry(Icons.Filled.Extension, R.string.assistant_panel_plugins, "plugins", onPlugins)
        }
    }
}

internal val PanelThumbnailHeight = 72.dp

/** What goes with the next message: everything staged for this chat, also from the full app. */
@Composable
internal fun PanelAttachmentChips(
    attachments: List<Attachment>,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("assistant_panel_chips"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        attachments.forEachIndexed { index, attachment ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(start = if (attachment.isImage) 8.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (attachment.isImage) {
                        val viewLabel = stringResource(R.string.assistant_panel_view_attachment, attachment.name)
                        AsyncImage(
                            model = attachment.uri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier =
                                Modifier
                                    .size(96.dp, PanelThumbnailHeight)
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable(role = Role.Button, onClick = { viewing = attachment })
                                    .semantics { contentDescription = viewLabel }
                                    .testTag("assistant_panel_view_$index"),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = attachment.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 160.dp),
                    )
                    HermesIconButton(
                        imageVector = Icons.Filled.Close,
                        label = stringResource(R.string.assistant_panel_remove_attachment, attachment.name),
                        onClick = { onRemove(index) },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp).testTag("assistant_panel_remove_$index"),
                    )
                }
            }
        }
    }
    viewing?.let { attachment -> PanelImagePreview(attachment) { viewing = null } }
}

/** The picture, large enough to recognise, with no way to save it out of the app. */
@Composable
private fun PanelImagePreview(
    attachment: Attachment,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.scrim) {
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = attachment.uri,
                    contentDescription = attachment.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(16.dp).testTag("assistant_panel_image"),
                )
                HermesIconButton(
                    imageVector = Icons.Filled.Close,
                    label = stringResource(R.string.image_viewer_close),
                    onClick = onClose,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .size(48.dp)
                            .testTag("assistant_panel_image_close"),
                )
            }
        }
    }
}

/** One named row in the list skills and plugins share. */
private data class PanelCatalogRow(
    val name: String,
    val description: String?,
    val enabled: Boolean,
)

/**
 * The agent's skills with a filter box. It scrolls as a whole, so with the keyboard open or in landscape every part
 * stays reachable. [status] is the panel's status line, which stays in view above the list.
 */
@Composable
internal fun PanelSkillPicker(
    agent: PanelAgent?,
    skills: PanelSkills,
    onLoad: () -> Unit,
    onPick: (Skill) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    status: @Composable () -> Unit = {},
) {
    PanelCatalogPicker(
        agent = agent,
        title = stringResource(R.string.assistant_panel_skills),
        closeLabel = stringResource(R.string.assistant_panel_skills_close),
        loadingLabel = stringResource(R.string.assistant_panel_skills_loading),
        failedLabel = stringResource(R.string.assistant_panel_skills_failed),
        emptyLabel = stringResource(R.string.assistant_panel_skills_empty, agent?.name.orEmpty()),
        noMatchLabel = stringResource(R.string.assistant_panel_skills_no_match),
        searchPlaceholder = stringResource(R.string.skills_search_placeholder),
        listTag = "assistant_panel_skills",
        closeTag = "assistant_panel_skills_close",
        filterTag = "assistant_panel_skills_filter",
        rowTag = { "assistant_panel_skill_$it" },
        rows = skills.items?.map { PanelCatalogRow(it.name, it.description, it.enabled) },
        hasFailed = skills.hasFailed,
        onLoad = onLoad,
        onPick = { name -> skills.items?.firstOrNull { it.enabled && it.name == name }?.let(onPick) },
        onClose = onClose,
        modifier = modifier,
        status = status,
    )
}

/** The agent's installed, enabled plugins. Same list as skills: filter, and tapping only writes a prompt. */
@Composable
internal fun PanelPluginPicker(
    agent: PanelAgent?,
    plugins: PanelPlugins,
    onLoad: () -> Unit,
    onPick: (PluginInfo) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    status: @Composable () -> Unit = {},
) {
    PanelCatalogPicker(
        agent = agent,
        title = stringResource(R.string.assistant_panel_plugins),
        closeLabel = stringResource(R.string.assistant_panel_plugins_close),
        loadingLabel = stringResource(R.string.assistant_panel_plugins_loading),
        failedLabel = stringResource(R.string.assistant_panel_plugins_failed),
        emptyLabel = stringResource(R.string.assistant_panel_plugins_empty, agent?.name.orEmpty()),
        noMatchLabel = stringResource(R.string.assistant_panel_plugins_no_match),
        searchPlaceholder = stringResource(R.string.assistant_panel_plugins_search),
        listTag = "assistant_panel_plugins",
        closeTag = "assistant_panel_plugins_close",
        filterTag = "assistant_panel_plugins_filter",
        rowTag = { "assistant_panel_plugin_$it" },
        rows = plugins.items?.map { PanelCatalogRow(it.name, it.description, it.enabled) },
        hasFailed = plugins.hasFailed,
        onLoad = onLoad,
        onPick = { name -> plugins.items?.firstOrNull { it.enabled && it.name == name }?.let(onPick) },
        onClose = onClose,
        modifier = modifier,
        status = status,
    )
}

@Composable
private fun PanelCatalogPicker(
    agent: PanelAgent?,
    title: String,
    closeLabel: String,
    loadingLabel: String,
    failedLabel: String,
    emptyLabel: String,
    noMatchLabel: String,
    searchPlaceholder: String,
    listTag: String,
    closeTag: String,
    filterTag: String,
    rowTag: (String) -> String,
    rows: List<PanelCatalogRow>?,
    hasFailed: Boolean,
    onLoad: () -> Unit,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    status: @Composable () -> Unit = {},
) {
    BackHandler(onBack = onClose)
    LaunchedEffect(agent?.ref) { onLoad() }
    var filter by rememberSaveable(agent?.ref?.toString()) { mutableStateOf("") }
    val shown =
        remember(rows, filter) {
            rows?.matchingEnabled(filter, { it.enabled }, { it.name }, { it.description })
        }
    LazyColumn(
        modifier = modifier.fillMaxWidth().heightIn(max = 420.dp).testTag(listTag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item { status() }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                HermesIconButton(
                    imageVector = Icons.Filled.Close,
                    label = closeLabel,
                    onClick = onClose,
                    modifier = Modifier.size(48.dp).testTag(closeTag),
                )
            }
        }
        item {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                singleLine = true,
                placeholder = { Text(searchPlaceholder) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag(filterTag),
            )
        }
        when {
            hasFailed -> {
                item {
                    CatalogNotice(failedLabel) {
                        ExpressiveTextButton(onClick = onLoad) { Text(stringResource(R.string.action_retry)) }
                    }
                }
            }

            shown == null -> {
                item {
                    CatalogNotice(loadingLabel) {
                        ExpressiveCircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }

            shown.isEmpty() -> {
                item { CatalogNotice(if (filter.isBlank()) emptyLabel else noMatchLabel) }
            }

            else -> {
                items(shown, key = { it.name }) { row -> CatalogRow(row, rowTag(row.name)) { onPick(row.name) } }
            }
        }
    }
}

@Composable
private fun CatalogNotice(
    text: String,
    extra: @Composable () -> Unit = {},
) {
    Column(
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        extra()
    }
}

@Composable
private fun CatalogRow(
    row: PanelCatalogRow,
    tag: String,
    onClick: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .testTag(tag),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(row.name, style = MaterialTheme.typography.bodyLarge)
        row.description?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
