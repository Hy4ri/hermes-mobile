package com.m57.hermescontrol.ui.chat.artifacts

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.m57.hermescontrol.ExternalActivityLifecycleGuard
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.Dialog
import com.m57.hermescontrol.launchExternalActivityWithLease
import com.m57.hermescontrol.theme.CodeTerminalBg
import com.m57.hermescontrol.theme.CodeTerminalBorder
import com.m57.hermescontrol.theme.CodeTerminalText
import com.m57.hermescontrol.ui.chat.MediaExportHelper
import com.m57.hermescontrol.ui.chat.acceptedSaveDestination
import com.m57.hermescontrol.ui.chat.components.highlightSyntax
import com.m57.hermescontrol.ui.chat.components.rememberCopyFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen preview dialog for Claude-style chat artifacts (HTML / SVG / Mermaid).
 *
 * Uses a non-overlapping top app bar + segmented Preview / Source toggle above the
 * sandboxed [ArtifactWebView] or syntax-highlighted source viewer, with reload, copy,
 * save (MediaStore / SAF), and share actions.
 */
@Composable
fun ArtifactPreviewDialog(
    artifact: ArtifactModel,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    key(artifact) {
        ArtifactPreviewContent(
            artifact = artifact,
            onDismissRequest = onDismissRequest,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtifactPreviewContent(
    artifact: ArtifactModel,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var isBusy by remember { mutableStateOf(false) }
    var showSource by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var reloadSignal by remember { mutableIntStateOf(0) }
    var consoleError by remember { mutableStateOf<String?>(null) }
    var pendingStagedUri by remember { mutableStateOf<Uri?>(null) }
    var copied by rememberCopyFeedback()

    val saveFailed = stringResource(R.string.media_player_save_failed)
    val shareFailed = stringResource(R.string.media_player_share_failed)
    val shareTitle = stringResource(R.string.media_player_share_title)
    val defaultTitle =
        when (artifact.kind) {
            ArtifactKind.HTML -> stringResource(R.string.artifact_preview_html_title)
            ArtifactKind.SVG -> stringResource(R.string.artifact_preview_svg_title)
            ArtifactKind.MERMAID -> stringResource(R.string.artifact_preview_mermaid_title)
        }
    val displayTitle = artifact.title ?: defaultTitle

    val launchExternalActivity: (() -> Unit) -> Unit = { launch ->
        launchExternalActivityWithLease(context, launch)
    }

    val saveDocumentLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            try {
                ExternalActivityLifecycleGuard.externalActivityReturned()
                val destination = acceptedSaveDestination(result.resultCode, result.data?.data)
                val staged = pendingStagedUri
                pendingStagedUri = null
                if (destination != null && staged != null) {
                    scope.launch {
                        try {
                            val msg =
                                MediaExportHelper.saveMediaToUri(
                                    context = context,
                                    sourceUri = staged.toString(),
                                    targetUri = destination,
                                    fallbackMime = artifact.kind.mimeType,
                                )
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, saveFailed, Toast.LENGTH_SHORT).show()
                            }
                        } finally {
                            isBusy = false
                        }
                    }
                } else {
                    isBusy = false
                }
            } catch (e: Throwable) {
                pendingStagedUri = null
                isBusy = false
                if (e is CancellationException) throw e
            }
        }

    val onSave: () -> Unit = {
        if (!isBusy) {
            isBusy = true
            scope.launch {
                try {
                    val savedDirectly =
                        withContext(Dispatchers.IO) {
                            try {
                                ArtifactExportHelper
                                    .save(context, artifact) { stagedUri, fileName, mime ->
                                        val intent =
                                            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                                addCategory(Intent.CATEGORY_OPENABLE)
                                                type = mime
                                                putExtra(Intent.EXTRA_TITLE, fileName)
                                            }
                                        scope.launch(Dispatchers.Main) {
                                            pendingStagedUri = stagedUri
                                            try {
                                                launchExternalActivity { saveDocumentLauncher.launch(intent) }
                                            } catch (_: Exception) {
                                                pendingStagedUri = null
                                                Toast.makeText(context, saveFailed, Toast.LENGTH_SHORT).show()
                                                isBusy = false
                                            }
                                        }
                                    }.let { true }
                            } catch (_: ArtifactExportHelper.SafPickRequired) {
                                false
                            }
                        }
                    if (savedDirectly) {
                        withContext(Dispatchers.Main) {
                            Toast
                                .makeText(
                                    context,
                                    context.getString(R.string.media_player_saved),
                                    Toast.LENGTH_SHORT,
                                ).show()
                        }
                        isBusy = false
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, saveFailed, Toast.LENGTH_SHORT).show()
                    }
                    isBusy = false
                }
            }
        }
    }

    val onShare: () -> Unit = {
        if (!isBusy) {
            isBusy = true
            scope.launch {
                try {
                    val staged = withContext(Dispatchers.IO) { ArtifactExportHelper.stageForShare(context, artifact) }
                    withContext(Dispatchers.Main) {
                        if (staged != null) {
                            val intent = ArtifactExportHelper.shareIntent(staged, artifact)
                            try {
                                launchExternalActivity {
                                    context.startActivity(Intent.createChooser(intent, shareTitle))
                                }
                            } catch (_: Exception) {
                                Toast.makeText(context, shareFailed, Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(context, shareFailed, Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, shareFailed, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    isBusy = false
                }
            }
        }
    }

    val onCopySource: () -> Unit = {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(artifact.fileName, artifact.source)))
        }
        copied = true
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = modifier.fillMaxSize().testTag("artifact_preview_dialog"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 2.dp,
                ) {
                    Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = onDismissRequest,
                                modifier = Modifier.testTag("artifact_close_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.image_viewer_close),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                            ) {
                                Text(
                                    text = displayTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = artifact.fileName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!showSource) {
                                IconButton(
                                    onClick = {
                                        consoleError = null
                                        reloadSignal += 1
                                    },
                                    modifier = Modifier.testTag("artifact_reload_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = stringResource(R.string.artifact_reload),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            IconButton(
                                onClick = onCopySource,
                                modifier = Modifier.testTag("artifact_copy_button"),
                            ) {
                                Icon(
                                    imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                    contentDescription =
                                        stringResource(
                                            if (copied) R.string.artifact_copied else R.string.artifact_copy_source,
                                        ),
                                    tint =
                                        if (copied) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                )
                            }
                            if (isBusy) {
                                Box(
                                    modifier = Modifier.size(48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = onSave,
                                    modifier = Modifier.testTag("artifact_save_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Download,
                                        contentDescription = stringResource(R.string.image_viewer_save),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                IconButton(
                                    onClick = onShare,
                                    modifier = Modifier.testTag("artifact_share_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Share,
                                        contentDescription = stringResource(R.string.image_viewer_share),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }

                        SingleChoiceSegmentedButtonRow(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                        ) {
                            SegmentedButton(
                                selected = !showSource,
                                onClick = { showSource = false },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                modifier = Modifier.testTag("artifact_tab_preview"),
                            ) {
                                Text(text = stringResource(R.string.artifact_tab_preview))
                            }
                            SegmentedButton(
                                selected = showSource,
                                onClick = { showSource = true },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                modifier = Modifier.testTag("artifact_source_button"),
                            ) {
                                Text(text = stringResource(R.string.artifact_tab_source))
                            }
                        }
                    }
                }

                if (!showSource && isLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().testTag("artifact_loading_bar"),
                    )
                } else {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                val activeError = consoleError
                if (!showSource && activeError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth().testTag("artifact_error_banner"),
                    ) {
                        Row(
                            modifier =
                                Modifier.fillMaxWidth().padding(
                                    start = 16.dp,
                                    end = 4.dp,
                                    top = 6.dp,
                                    bottom = 6.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = activeError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { consoleError = null },
                                modifier = Modifier.testTag("artifact_dismiss_error"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.artifact_dismiss_error),
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                ) {
                    if (showSource) {
                        ArtifactSourceView(
                            artifact = artifact,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        ArtifactWebView(
                            artifact = artifact,
                            isDarkTheme = isDarkTheme,
                            reloadSignal = reloadSignal,
                            onLoadingChanged = { loading -> isLoading = loading },
                            onError = { message -> consoleError = message },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Syntax-highlighted, selectable source viewer with vertical and horizontal scroll.
 */
@Composable
private fun ArtifactSourceView(
    artifact: ArtifactModel,
    modifier: Modifier = Modifier,
) {
    val highlighted by produceState(
        initialValue = remember(artifact.source) { AnnotatedString(artifact.source) },
        key1 = artifact.source,
    ) {
        value = withContext(Dispatchers.Default) { highlightSyntax(artifact.source) }
    }

    Box(modifier = modifier.padding(16.dp)) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = CodeTerminalBg,
            border = BorderStroke(1.dp, CodeTerminalBorder),
            modifier = Modifier.fillMaxSize().testTag("artifact_source_view"),
        ) {
            SelectionContainer {
                Text(
                    text = highlighted,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = CodeTerminalText,
                    softWrap = false,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                )
            }
        }
    }
}
