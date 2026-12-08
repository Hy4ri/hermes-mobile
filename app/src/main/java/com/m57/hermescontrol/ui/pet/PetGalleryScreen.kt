package com.m57.hermescontrol.ui.pet

import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.ws.contract.PetGalleryEntry
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.ExpressiveButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.LoadingState
import com.m57.hermescontrol.ui.common.NavIcon

@Composable
fun PetGalleryScreen(
    onBack: () -> Unit,
    viewModel: PetGalleryViewModel =
        viewModel(factory = remember { PetGalleryViewModel.factory() }),
) {
    val context = LocalContext.current
    val petViewModel: PetViewModel =
        viewModel(factory = remember(context) { PetViewModel.factory(context) })
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current

    var exportPayloadForLauncher by remember { mutableStateOf<PendingPetExport?>(null) }
    val createDocumentLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument(PetExport.MIME_TYPE_ZIP),
        ) { uri ->
            val payload = exportPayloadForLauncher
            exportPayloadForLauncher = null
            if (payload == null) return@rememberLauncherForActivityResult
            if (uri == null) {
                viewModel.cancelExport()
            } else {
                viewModel.completeExport(payload) {
                    PetExport.writeToUri(context, uri, payload.zipBase64)
                }
            }
        }

    LaunchedEffect(Unit) {
        viewModel.load()
    }

    LaunchedEffect(viewModel) {
        viewModel.adoptedEvents.collect {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            petViewModel.refreshNow()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.activePetRemovedEvents.collect {
            petViewModel.onActivePetRemoved()
        }
    }

    LaunchedEffect(state.pendingExport) {
        val pending = state.pendingExport ?: return@LaunchedEffect
        exportPayloadForLauncher = pending
        createDocumentLauncher.launch(pending.filename)
    }

    HermesScaffold(
        title = { Text(stringResource(R.string.pet_gallery_title)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        PetGalleryContent(
            state = state,
            onRetry = viewModel::load,
            onSearchChange = viewModel::setSearchQuery,
            onFilterChange = viewModel::setFilter,
            onAdopt = viewModel::adopt,
            onRename = viewModel::rename,
            onRemove = viewModel::remove,
            onExport = viewModel::prepareExport,
            onRequestThumb = viewModel::requestThumb,
            onDismissActionError = viewModel::clearActionError,
            onDismissActionNotice = viewModel::clearActionNotice,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PetGalleryContent(
    state: PetGalleryUiState,
    onRetry: () -> Unit,
    onSearchChange: (String) -> Unit,
    onFilterChange: (PetGalleryFilter) -> Unit,
    onAdopt: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onRemove: (String) -> Unit,
    onExport: (String) -> Unit,
    onRequestThumb: (PetGalleryEntry) -> Unit,
    onDismissActionError: () -> Unit,
    onDismissActionNotice: () -> Unit = {},
) {
    var renameTarget by remember { mutableStateOf<PetGalleryEntry?>(null) }
    var removeTarget by remember { mutableStateOf<PetGalleryEntry?>(null) }

    when {
        state.isLoadingInitial -> {
            LoadingState(modifier = Modifier.fillMaxSize())
        }

        state.loadError != null && state.entries.isEmpty() -> {
            ErrorState(
                message = state.loadError,
                onRetry = onRetry,
                modifier = Modifier.fillMaxSize(),
            )
        }

        else -> {
            Column(modifier = Modifier.fillMaxSize()) {
                if (state.isLoadingRemote) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                    )
                }

                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.remoteManifestOffline) {
                        GalleryBanner(
                            icon = Icons.Filled.CloudOff,
                            message = stringResource(R.string.pet_gallery_offline_banner),
                            isError = false,
                            modifier = Modifier.testTag("pet_gallery_offline_banner"),
                        )
                    }

                    if (state.actionError != null) {
                        GalleryBanner(
                            icon = Icons.Filled.ErrorOutline,
                            message = state.actionError,
                            isError = true,
                            onDismiss = onDismissActionError,
                            modifier = Modifier.testTag("pet_gallery_action_error"),
                        )
                    }

                    if (state.actionNotice != null) {
                        GalleryBanner(
                            icon = Icons.Filled.CheckCircle,
                            message = stringResource(R.string.pet_export_saved, state.actionNotice),
                            isError = false,
                            onDismiss = onDismissActionNotice,
                            modifier = Modifier.testTag("pet_gallery_action_notice"),
                        )
                    }

                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchChange,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("pet_gallery_search"),
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.pet_gallery_search_hint)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                            )
                        },
                        trailingIcon =
                            if (state.searchQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { onSearchChange("") }) {
                                        Icon(
                                            imageVector = Icons.Filled.Clear,
                                            contentDescription = stringResource(R.string.pet_gallery_clear_search),
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = state.filter == PetGalleryFilter.ALL,
                            onClick = { onFilterChange(PetGalleryFilter.ALL) },
                            label = { Text(stringResource(R.string.pet_gallery_filter_all)) },
                            modifier = Modifier.testTag("pet_gallery_filter_all"),
                        )
                        FilterChip(
                            selected = state.filter == PetGalleryFilter.INSTALLED,
                            onClick = { onFilterChange(PetGalleryFilter.INSTALLED) },
                            label = { Text(stringResource(R.string.pet_gallery_filter_installed)) },
                            modifier = Modifier.testTag("pet_gallery_filter_installed"),
                        )
                        FilterChip(
                            selected = state.filter == PetGalleryFilter.CREATED,
                            onClick = { onFilterChange(PetGalleryFilter.CREATED) },
                            label = { Text(stringResource(R.string.pet_gallery_filter_created)) },
                            modifier = Modifier.testTag("pet_gallery_filter_created"),
                        )
                    }
                }

                if (state.filteredEntries.isEmpty()) {
                    EmptyState(
                        icon = Icons.Filled.Pets,
                        title = stringResource(R.string.pet_gallery_empty_title),
                        subtitle = stringResource(R.string.pet_gallery_empty_subtitle),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 96.dp),
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .testTag("pet_gallery_grid"),
                        contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(
                            items = state.filteredEntries,
                            key = { it.slug },
                        ) { entry ->
                            LaunchedEffect(entry.slug, entry.spritesheetUrl) {
                                onRequestThumb(entry)
                            }
                            PetGalleryCard(
                                entry = entry,
                                thumb = state.thumbs[entry.slug],
                                isActive = state.enabled && state.activeSlug == entry.slug,
                                isBusy = entry.slug in state.busySlugs,
                                onClick = { onAdopt(entry.slug) },
                                onRenameRequest = { renameTarget = entry },
                                onExportRequest = { onExport(entry.slug) },
                                onRemoveRequest = { removeTarget = entry },
                            )
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        RenamePetDialog(
            entry = target,
            onDismiss = { renameTarget = null },
            onConfirm = { nextName ->
                renameTarget = null
                onRename(target.slug, nextName)
            },
        )
    }

    removeTarget?.let { target ->
        RemovePetDialog(
            entry = target,
            onDismiss = { removeTarget = null },
            onConfirm = {
                removeTarget = null
                onRemove(target.slug)
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PetGalleryCard(
    entry: PetGalleryEntry,
    thumb: ImageBitmap?,
    isActive: Boolean,
    isBusy: Boolean,
    onClick: () -> Unit,
    onRenameRequest: () -> Unit,
    onExportRequest: () -> Unit,
    onRemoveRequest: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val activeSuffix =
        if (isActive) {
            stringResource(R.string.pet_gallery_active_badge)
        } else if (entry.installed) {
            stringResource(R.string.pet_gallery_installed_badge)
        } else {
            ""
        }
    val cardDescription =
        if (activeSuffix.isNotEmpty()) {
            "${entry.displayName}, $activeSuffix"
        } else {
            entry.displayName
        }

    val shape = RoundedCornerShape(14.dp)
    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = shape,
            color =
                if (isActive) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
            border =
                if (isActive) {
                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                } else {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .combinedClickable(
                        enabled = !isBusy,
                        onClick = onClick,
                        onLongClick =
                            if (entry.installed) {
                                { menuExpanded = true }
                            } else {
                                null
                            },
                    ).testTag("pet_gallery_card_${entry.slug}")
                    .semantics(mergeDescendants = true) {
                        contentDescription = cardDescription
                    },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.fillMaxSize().padding(4.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Pets,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp),
                        )
                    }

                    if (isBusy) {
                        CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(24.dp),
                        )
                    } else if (isActive) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier =
                                Modifier
                                    .align(Alignment.TopStart)
                                    .size(18.dp),
                        )
                    }

                    if (entry.installed && !isBusy) {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(28.dp)
                                    .testTag("pet_gallery_menu_${entry.slug}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.pet_manage_more_actions),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = entry.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    color =
                        if (isActive) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (entry.installed) {
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.pet_manage_rename)) },
                    leadingIcon = {
                        Icon(imageVector = Icons.Filled.Edit, contentDescription = null)
                    },
                    onClick = {
                        menuExpanded = false
                        onRenameRequest()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.pet_manage_export)) },
                    leadingIcon = {
                        Icon(imageVector = Icons.Filled.Download, contentDescription = null)
                    },
                    onClick = {
                        menuExpanded = false
                        onExportRequest()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text =
                                if (entry.generated) {
                                    stringResource(R.string.pet_manage_delete)
                                } else {
                                    stringResource(R.string.pet_manage_uninstall)
                                },
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onRemoveRequest()
                    },
                )
            }
        }
    }
}

@Composable
private fun RenamePetDialog(
    entry: PetGalleryEntry,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(entry.slug) { mutableStateOf(entry.displayName) }
    val trimmed = name.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pet_manage_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.pet_manage_rename_label)) },
                isError = trimmed.isEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("pet_rename_input"),
            )
        },
        confirmButton = {
            ExpressiveButton(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
                modifier = Modifier.testTag("pet_rename_confirm"),
            ) {
                Text(stringResource(R.string.pet_manage_rename_confirm))
            }
        },
        dismissButton = {
            ExpressiveTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun RemovePetDialog(
    entry: PetGalleryEntry,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val actionLabel =
        if (entry.generated) {
            stringResource(R.string.pet_manage_delete)
        } else {
            stringResource(R.string.pet_manage_uninstall)
        }
    val body =
        if (entry.generated) {
            stringResource(R.string.pet_manage_delete_body, entry.displayName)
        } else {
            stringResource(R.string.pet_manage_uninstall_body, entry.displayName)
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pet_manage_remove_title, actionLabel, entry.displayName)) },
        text = { Text(body) },
        confirmButton = {
            ExpressiveButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("pet_remove_confirm"),
            ) {
                Text(actionLabel)
            }
        },
        dismissButton = {
            ExpressiveTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun GalleryBanner(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color =
            if (isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        contentColor =
            if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                ExpressiveTextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.pet_settings_dismiss))
                }
            }
        }
    }
}

@Composable
private fun PetGalleryPreviewHarness(remoteOffline: Boolean = false) {
    HermesControlTheme {
        val sampleEntries =
            remember {
                listOf(
                    PetGalleryEntry(slug = "boba", displayName = "Boba", installed = true, curated = true),
                    PetGalleryEntry(slug = "fox", displayName = "Pixel Fox", installed = true, generated = true),
                    PetGalleryEntry(slug = "mochi", displayName = "Mochi", installed = false, curated = true),
                    PetGalleryEntry(slug = "kiko", displayName = "Kiko", installed = false, curated = false),
                    PetGalleryEntry(slug = "pip", displayName = "Pip", installed = false, curated = false),
                    PetGalleryEntry(slug = "nova", displayName = "Nova", installed = false, curated = true),
                )
            }
        HermesScaffold(
            title = { Text(stringResource(R.string.pet_gallery_title)) },
            navigationIcon = NavIcon.Back {},
            drawerGesturesEnabled = false,
        ) {
            PetGalleryContent(
                state =
                    PetGalleryUiState(
                        entries = sampleEntries,
                        filteredEntries = sampleEntries,
                        activeSlug = "boba",
                        enabled = true,
                        isLoadingInitial = false,
                        isLoadingRemote = false,
                        remoteManifestOffline = remoteOffline,
                    ),
                onRetry = {},
                onSearchChange = {},
                onFilterChange = {},
                onAdopt = {},
                onRename = { _, _ -> },
                onRemove = {},
                onExport = {},
                onRequestThumb = {},
                onDismissActionError = {},
            )
        }
    }
}

@Preview(name = "PetGallery Light", showBackground = true, widthDp = 390, heightDp = 760)
@Preview(
    name = "PetGallery Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 760,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Preview(name = "PetGallery Narrow 320dp", showBackground = true, widthDp = 320, heightDp = 760)
@Preview(name = "PetGallery Large Font", showBackground = true, widthDp = 390, heightDp = 840, fontScale = 1.5f)
@Preview(name = "PetGallery RTL Arabic", showBackground = true, widthDp = 390, heightDp = 760, locale = "ar")
@Composable
private fun PetGalleryPreview() {
    PetGalleryPreviewHarness()
}

@Preview(
    name = "PetGallery Offline",
    showBackground = true,
    widthDp = 390,
    heightDp = 760,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PetGalleryOfflinePreview() {
    PetGalleryPreviewHarness(remoteOffline = true)
}
