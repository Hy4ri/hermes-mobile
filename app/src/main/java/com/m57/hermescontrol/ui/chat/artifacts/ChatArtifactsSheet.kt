package com.m57.hermescontrol.ui.chat.artifacts

import android.content.res.Configuration
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.AttachmentSource
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.chat.ImageViewerModel
import com.m57.hermescontrol.ui.chat.components.ChatActivityBellButton
import com.m57.hermescontrol.ui.chat.gatewayPathFromUrl
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.FilterChipRow
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Top-bar button that opens the per-chat [ChatArtifactsSheet], showing a count
 * badge whenever the active chat contains artifacts (#2162).
 */
@Composable
fun ChatArtifactsButton(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description =
        if (count > 0) {
            pluralStringResource(R.plurals.chat_artifacts_button_badge_desc, count, count)
        } else {
            stringResource(R.string.chat_artifacts_button_desc)
        }
    val icon = if (count > 0) Icons.Filled.Layers else Icons.Outlined.Layers

    HermesTooltip(description) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier,
        ) {
            IconButton(
                onClick = onClick,
                modifier = Modifier.testTag("chat_artifacts_button"),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = description,
                )
            }
            if (count > 0) {
                Badge(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 4.dp)
                            .testTag("chat_artifacts_badge"),
                ) {
                    Text(if (count > 99) "99+" else count.toString())
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatArtifactsSheet(
    artifacts: List<SessionArtifact>,
    savingAttachmentPath: String?,
    openingAttachmentPath: String?,
    onDismiss: () -> Unit,
    onOpenImage: (ImageViewerModel) -> Unit,
    onOpenPreview: (ArtifactModel) -> Unit,
    onOpenFile: (Attachment) -> Unit,
    onSaveAttachment: (Attachment) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onJumpToMessage: (String) -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("chat_artifacts_sheet"),
    ) {
        ChatArtifactsSheetContent(
            artifacts = artifacts,
            savingAttachmentPath = savingAttachmentPath,
            openingAttachmentPath = openingAttachmentPath,
            onOpenImage = { model ->
                onDismiss()
                onOpenImage(model)
            },
            onOpenPreview = { artifact ->
                onDismiss()
                onOpenPreview(artifact)
            },
            onOpenFile = onOpenFile,
            onSaveAttachment = onSaveAttachment,
            onOpenUrl = onOpenUrl,
            onCopyText = onCopyText,
            onJumpToMessage = { messageId ->
                onDismiss()
                onJumpToMessage(messageId)
            },
        )
    }
}

@Composable
internal fun ChatArtifactsSheetContent(
    artifacts: List<SessionArtifact>,
    savingAttachmentPath: String?,
    openingAttachmentPath: String?,
    onOpenImage: (ImageViewerModel) -> Unit,
    onOpenPreview: (ArtifactModel) -> Unit,
    onOpenFile: (Attachment) -> Unit,
    onSaveAttachment: (Attachment) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onJumpToMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalSpacing.current
    var selectedCategory by rememberSaveable { mutableStateOf(SessionArtifactCategory.ALL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val counts =
        remember(artifacts) {
            mapOf(
                SessionArtifactCategory.ALL to artifacts.size,
                SessionArtifactCategory.IMAGES to artifacts.count { it is SessionArtifact.Image },
                SessionArtifactCategory.FILES to artifacts.count { it is SessionArtifact.File },
                SessionArtifactCategory.PREVIEWS to artifacts.count { it is SessionArtifact.Preview },
                SessionArtifactCategory.LINKS to artifacts.count { it is SessionArtifact.Link },
            )
        }

    val visibleChips =
        remember(counts) {
            buildList {
                add(SessionArtifactCategory.ALL)
                listOf(
                    SessionArtifactCategory.IMAGES,
                    SessionArtifactCategory.PREVIEWS,
                    SessionArtifactCategory.FILES,
                    SessionArtifactCategory.LINKS,
                ).forEach { cat ->
                    if ((counts[cat] ?: 0) > 0) add(cat)
                }
            }
        }
    val activeCategory = if (selectedCategory in visibleChips) selectedCategory else SessionArtifactCategory.ALL

    val filtered =
        remember(artifacts, activeCategory, searchQuery) {
            val q = searchQuery.trim().lowercase()
            artifacts.filter { item ->
                val matchesCategory =
                    activeCategory == SessionArtifactCategory.ALL || item.category == activeCategory
                if (!matchesCategory) return@filter false
                if (q.isEmpty()) return@filter true
                item.title.lowercase().contains(q) ||
                    item.subtitle.lowercase().contains(q) ||
                    when (item) {
                        is SessionArtifact.Image -> {
                            item.rawLocation.lowercase().contains(q)
                        }

                        is SessionArtifact.File -> {
                            item.rawLocation.lowercase().contains(q)
                        }

                        is SessionArtifact.Preview -> {
                            item.artifact.fileName
                                .lowercase()
                                .contains(q)
                        }

                        is SessionArtifact.Link -> {
                            item.url.lowercase().contains(q)
                        }
                    }
            }
        }

    val images = remember(filtered) { filtered.filterIsInstance<SessionArtifact.Image>() }
    val previews = remember(filtered) { filtered.filterIsInstance<SessionArtifact.Preview>() }
    val files = remember(filtered) { filtered.filterIsInstance<SessionArtifact.File>() }
    val links = remember(filtered) { filtered.filterIsInstance<SessionArtifact.Link>() }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(min = 240.dp, max = 640.dp),
    ) {
        // Header
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.lg, vertical = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(
                text = stringResource(R.string.chat_artifacts_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (artifacts.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Text(
                        text = artifacts.size.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }
        }

        if (artifacts.isEmpty()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.lg, vertical = spacing.xl),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState(
                    icon = Icons.Outlined.Layers,
                    title = stringResource(R.string.chat_artifacts_empty_title),
                    subtitle = stringResource(R.string.chat_artifacts_empty_subtitle),
                )
            }
            return
        }

        // Search box
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            placeholder = {
                Text(
                    text = stringResource(R.string.chat_artifacts_search_placeholder),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                )
            },
            trailingIcon =
                if (searchQuery.isNotEmpty()) {
                    {
                        HermesIconButton(
                            imageVector = Icons.Filled.Close,
                            label = stringResource(R.string.chat_artifacts_clear_search),
                            onClick = { searchQuery = "" },
                        )
                    }
                } else {
                    null
                },
            shape = RoundedCornerShape(12.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.lg, vertical = spacing.xs)
                    .testTag("chat_artifacts_search"),
        )

        // Category chips (shown when more than just All exists)
        if (visibleChips.size > 2) {
            FilterChipRow(
                chips = visibleChips,
                selectedChip = activeCategory,
                onChipSelected = { selectedCategory = it },
                contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.xs),
                chipLabel = { category ->
                    val base = categoryLabel(category)
                    val count = counts[category] ?: 0
                    Text(
                        text = stringResource(R.string.chat_artifacts_filter_with_count, base, count),
                        maxLines = 1,
                    )
                },
            )
        }

        if (filtered.isEmpty()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.lg, vertical = spacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                EmptyState(
                    icon = Icons.Filled.Search,
                    title = stringResource(R.string.chat_artifacts_no_matches_title),
                    subtitle = stringResource(R.string.chat_artifacts_no_matches_subtitle),
                )
                TextButton(
                    onClick = {
                        searchQuery = ""
                        selectedCategory = SessionArtifactCategory.ALL
                    },
                ) {
                    Text(stringResource(R.string.chat_artifacts_clear_search))
                }
            }
            return
        }

        val showSectionHeaders = activeCategory == SessionArtifactCategory.ALL
        val imageRows = remember(images) { images.chunked(2) }

        LazyColumn(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .testTag("chat_artifacts_list"),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            if (images.isNotEmpty()) {
                if (showSectionHeaders) {
                    item(key = "section-images") {
                        ArtifactSectionHeader(
                            title = stringResource(R.string.chat_artifacts_section_images),
                            count = images.size,
                        )
                    }
                }
                items(
                    items = imageRows,
                    key = { pair -> "img-row-${pair.joinToString("|") { it.id }}" },
                ) { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        pair.forEach { image ->
                            ArtifactImageCard(
                                item = image,
                                onView = {
                                    onOpenImage(
                                        ImageViewerModel(
                                            model = image.displayUri,
                                            name = image.title,
                                            mimeType = image.mimeType,
                                        ),
                                    )
                                },
                                onSave = image.attachment?.let { att -> { onSaveAttachment(att) } },
                                onCopy = { onCopyText(image.rawLocation) },
                                onJump = { onJumpToMessage(image.messageId) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            if (previews.isNotEmpty()) {
                if (showSectionHeaders) {
                    item(key = "section-previews") {
                        ArtifactSectionHeader(
                            title = stringResource(R.string.chat_artifacts_section_previews),
                            count = previews.size,
                        )
                    }
                }
                items(items = previews, key = { it.id }) { preview ->
                    ArtifactPreviewRow(
                        item = preview,
                        onOpen = { onOpenPreview(preview.artifact) },
                        onCopy = { onCopyText(preview.artifact.source) },
                        onJump = { onJumpToMessage(preview.messageId) },
                    )
                }
            }

            if (files.isNotEmpty()) {
                if (showSectionHeaders) {
                    item(key = "section-files") {
                        ArtifactSectionHeader(
                            title = stringResource(R.string.chat_artifacts_section_files),
                            count = files.size,
                        )
                    }
                }
                items(items = files, key = { it.id }) { file ->
                    val attPath = file.attachment.gatewayUrl?.let(::gatewayPathFromUrl) ?: file.attachment.name
                    val isSaving = savingAttachmentPath != null && savingAttachmentPath == attPath
                    val isOpening = openingAttachmentPath != null && openingAttachmentPath == attPath
                    ArtifactFileRow(
                        item = file,
                        isSaving = isSaving,
                        isOpening = isOpening,
                        canSave = savingAttachmentPath == null,
                        onOpen = { onOpenFile(file.attachment) },
                        onSave = { onSaveAttachment(file.attachment) },
                        onCopy = { onCopyText(file.rawLocation) },
                        onJump = { onJumpToMessage(file.messageId) },
                    )
                }
            }

            if (links.isNotEmpty()) {
                if (showSectionHeaders) {
                    item(key = "section-links") {
                        ArtifactSectionHeader(
                            title = stringResource(R.string.chat_artifacts_section_links),
                            count = links.size,
                        )
                    }
                }
                items(items = links, key = { it.id }) { link ->
                    ArtifactLinkRow(
                        item = link,
                        onOpen = { onOpenUrl(link.url) },
                        onCopy = { onCopyText(link.url) },
                        onJump = { onJumpToMessage(link.messageId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun categoryLabel(category: SessionArtifactCategory): String =
    when (category) {
        SessionArtifactCategory.ALL -> stringResource(R.string.chat_artifacts_filter_all)
        SessionArtifactCategory.IMAGES -> stringResource(R.string.chat_artifacts_filter_images)
        SessionArtifactCategory.FILES -> stringResource(R.string.chat_artifacts_filter_files)
        SessionArtifactCategory.PREVIEWS -> stringResource(R.string.chat_artifacts_filter_previews)
        SessionArtifactCategory.LINKS -> stringResource(R.string.chat_artifacts_filter_links)
    }

@Composable
private fun ArtifactSectionHeader(
    title: String,
    count: Int,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
        )
    }
}

@Composable
private fun ArtifactImageCard(
    item: SessionArtifact.Image,
    onView: () -> Unit,
    onSave: (() -> Unit)?,
    onCopy: () -> Unit,
    onJump: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onView),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                SubcomposeAsyncImage(
                    model = item.displayUri,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Image,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    },
                    error = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.BrokenImage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    },
                )
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    HermesIconButton(
                        imageVector = Icons.Filled.MoreVert,
                        label = stringResource(R.string.chat_artifacts_action_more),
                        onClick = { menuExpanded = true },
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_artifacts_action_view)) },
                            leadingIcon = { Icon(Icons.Filled.Image, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onView()
                            },
                        )
                        if (onSave != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_artifacts_action_save)) },
                                leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onSave()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_artifacts_action_copy_path)) },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onCopy()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_artifacts_action_jump)) },
                            leadingIcon = { Icon(Icons.Filled.MyLocation, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onJump()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtifactPreviewRow(
    item: SessionArtifact.Preview,
    onOpen: () -> Unit,
    onCopy: () -> Unit,
    onJump: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val kindLabel =
        when (item.artifact.kind) {
            ArtifactKind.HTML -> stringResource(R.string.chat_artifacts_kind_html)
            ArtifactKind.SVG -> stringResource(R.string.chat_artifacts_kind_svg)
            ArtifactKind.MERMAID -> stringResource(R.string.chat_artifacts_kind_mermaid)
        }

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onOpen),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Icon(
                    imageVector = Icons.Filled.Code,
                    contentDescription = null,
                    modifier = Modifier.padding(9.dp).size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = kindLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (item.versionCount > 1) {
                        Text(
                            text = stringResource(R.string.chat_artifacts_version_badge, item.versionCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = item.artifact.fileName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                HermesIconButton(
                    imageVector = Icons.Filled.MoreVert,
                    label = stringResource(R.string.chat_artifacts_action_more),
                    onClick = { menuExpanded = true },
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.artifact_preview)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpen()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_artifacts_action_copy_source)) },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onCopy()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_artifacts_action_jump)) },
                        leadingIcon = { Icon(Icons.Filled.MyLocation, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onJump()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtifactFileRow(
    item: SessionArtifact.File,
    isSaving: Boolean,
    isOpening: Boolean,
    canSave: Boolean,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onCopy: () -> Unit,
    onJump: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onOpen),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(modifier = Modifier.padding(9.dp).size(20.dp), contentAlignment = Alignment.Center) {
                    if (isOpening || isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HermesIconButton(
                imageVector = Icons.Filled.Download,
                label = stringResource(R.string.chat_artifacts_action_save),
                enabled = canSave && !isSaving,
                onClick = onSave,
            )
            Box {
                HermesIconButton(
                    imageVector = Icons.Filled.MoreVert,
                    label = stringResource(R.string.chat_artifacts_action_more),
                    onClick = { menuExpanded = true },
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_artifacts_action_open)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpen()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_artifacts_action_copy_path)) },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onCopy()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_artifacts_action_jump)) },
                        leadingIcon = { Icon(Icons.Filled.MyLocation, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onJump()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtifactLinkRow(
    item: SessionArtifact.Link,
    onOpen: () -> Unit,
    onCopy: () -> Unit,
    onJump: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onOpen),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ) {
                Icon(
                    imageVector = Icons.Filled.Link,
                    contentDescription = null,
                    modifier = Modifier.padding(9.dp).size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                HermesIconButton(
                    imageVector = Icons.Filled.MoreVert,
                    label = stringResource(R.string.chat_artifacts_action_more),
                    onClick = { menuExpanded = true },
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_artifacts_action_open)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpen()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_artifacts_action_copy_url)) },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onCopy()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_artifacts_action_jump)) },
                        leadingIcon = { Icon(Icons.Filled.MyLocation, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onJump()
                        },
                    )
                }
            }
        }
    }
}

private fun sampleArtifacts(): List<SessionArtifact> =
    listOf(
        SessionArtifact.Image(
            id = "img:1",
            title = "architecture-diagram.png",
            subtitle = "/out/architecture-diagram.png",
            messageId = "m1",
            timestamp = 4000L,
            rawLocation = "/out/architecture-diagram.png",
            displayUri = "",
            mimeType = "image/png",
            attachment =
                Attachment(
                    uri = "http://localhost/api/files/download?path=%2Fout%2Farchitecture-diagram.png",
                    name = "architecture-diagram.png",
                    mimeType = "image/png",
                    gatewayUrl = "http://localhost/api/files/download?path=%2Fout%2Farchitecture-diagram.png",
                    source = AttachmentSource.GATEWAY,
                ),
        ),
        SessionArtifact.Image(
            id = "img:2",
            title = "benchmark-chart.webp",
            subtitle = "/tmp/hermes/benchmark-chart.webp",
            messageId = "m2",
            timestamp = 3500L,
            rawLocation = "/tmp/hermes/benchmark-chart.webp",
            displayUri = "",
            mimeType = "image/webp",
        ),
        SessionArtifact.Preview(
            id = "preview:html:dashboard.html",
            title = "Sales Dashboard",
            subtitle = "HTML",
            messageId = "m3",
            timestamp = 3000L,
            artifact =
                ArtifactModel(
                    source = "<html><body><h1>Sales</h1></body></html>",
                    kind = ArtifactKind.HTML,
                    fileName = "sales-dashboard.html",
                    title = "Sales Dashboard",
                ),
            versionCount = 2,
        ),
        SessionArtifact.File(
            id = "file:1",
            title = "quarterly-report.pdf",
            subtitle = "/reports/quarterly-report.pdf",
            messageId = "m4",
            timestamp = 2000L,
            rawLocation = "/reports/quarterly-report.pdf",
            mimeType = "application/pdf",
            attachment =
                Attachment(
                    uri = "http://localhost/api/files/download?path=%2Freports%2Fquarterly-report.pdf",
                    name = "quarterly-report.pdf",
                    mimeType = "application/pdf",
                    gatewayUrl = "http://localhost/api/files/download?path=%2Freports%2Fquarterly-report.pdf",
                    source = AttachmentSource.GATEWAY,
                ),
        ),
        SessionArtifact.Link(
            id = "link:1",
            title = "Hermes Agent Docs",
            subtitle = "hermes-agent.nousresearch.com/docs",
            messageId = "m5",
            timestamp = 1000L,
            url = "https://hermes-agent.nousresearch.com/docs",
        ),
    )

@Preview(name = "Light", widthDp = 360, heightDp = 640)
@Preview(name = "Dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow large font", widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Preview(name = "RTL Arabic", widthDp = 360, heightDp = 640, locale = "ar")
@Composable
private fun ChatArtifactsSheetPreview() {
    val rtl = LocalConfiguration.current.layoutDirection == View.LAYOUT_DIRECTION_RTL
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        HermesControlTheme {
            Surface {
                ChatArtifactsSheetContent(
                    artifacts = sampleArtifacts(),
                    savingAttachmentPath = null,
                    openingAttachmentPath = null,
                    onOpenImage = {},
                    onOpenPreview = {},
                    onOpenFile = {},
                    onSaveAttachment = {},
                    onOpenUrl = {},
                    onCopyText = {},
                    onJumpToMessage = {},
                )
            }
        }
    }
}

@Preview(name = "Empty Dark", widthDp = 360, heightDp = 420, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ChatArtifactsSheetEmptyPreview() {
    HermesControlTheme {
        Surface {
            ChatArtifactsSheetContent(
                artifacts = emptyList(),
                savingAttachmentPath = null,
                openingAttachmentPath = null,
                onOpenImage = {},
                onOpenPreview = {},
                onOpenFile = {},
                onSaveAttachment = {},
                onOpenUrl = {},
                onCopyText = {},
                onJumpToMessage = {},
            )
        }
    }
}

@Preview(name = "Top bar Light", widthDp = 360, heightDp = 96)
@Preview(name = "Top bar Dark", widthDp = 360, heightDp = 96, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ChatArtifactsTopBarPreview() {
    HermesControlTheme {
        HermesScaffold(
            showConnectionBanner = false,
            pinTopBar = true,
            title = {
                Text(
                    text = "Architecture review",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = NavIcon.Menu {},
            actions = {
                ChatArtifactsButton(count = 5, onClick = {})
                ChatActivityBellButton(badgeItems = emptyList(), onClick = {})
                HermesIconButton(
                    imageVector = Icons.Filled.Add,
                    label = stringResource(R.string.content_desc_new_chat),
                    onClick = {},
                )
                HermesIconButton(
                    imageVector = Icons.Filled.MoreVert,
                    label = stringResource(R.string.content_desc_session_options),
                    onClick = {},
                )
            },
        ) {
            Spacer(modifier = Modifier.fillMaxSize())
        }
    }
}
