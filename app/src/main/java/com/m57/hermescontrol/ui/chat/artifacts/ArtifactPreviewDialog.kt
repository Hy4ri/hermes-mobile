package com.m57.hermescontrol.ui.chat.artifacts

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.m57.hermescontrol.ExternalActivityLifecycleGuard
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.Dialog
import com.m57.hermescontrol.launchExternalActivityWithLease
import com.m57.hermescontrol.ui.chat.MediaExportHelper
import com.m57.hermescontrol.ui.chat.acceptedSaveDestination
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen artifact preview (Claude-artifact style): renders a previewable
 * fenced code block (HTML / SVG / Mermaid diagram) in a sandboxed WebView.
 *
 * Mirrors [com.m57.hermescontrol.ui.chat.components.MediaViewerDialog]'s
 * chrome — top bar with back / download / share — over a surface background.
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

@Composable
private fun ArtifactPreviewContent(
    artifact: ArtifactModel,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isBusy by remember { mutableStateOf(false) }
    var showSource by remember { mutableStateOf(false) }

    val saveFailed = stringResource(R.string.media_player_save_failed)
    val shareFailed = stringResource(R.string.media_player_share_failed)
    val shareTitle = stringResource(R.string.media_player_share_title)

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
                val staged = result.data?.getStringExtra(EXTRA_STAGED_URI)?.let { android.net.Uri.parse(it) }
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
                            // Returns true when the artifact was written to
                            // MediaStore (API 29+); false when the caller must
                            // launch the SAF picker (API 26–28).
                            try {
                                ArtifactExportHelper.save(context, artifact) { stagedUri, fileName, mime ->
                                    // API 26-28: hand the staged file to the SAF picker. The
                                    // staged URI rides along as an extra so the result
                                    // handler can stream it into the picked document.
                                    val intent =
                                        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                            addCategory(Intent.CATEGORY_OPENABLE)
                                            type = mime
                                            putExtra(Intent.EXTRA_TITLE, fileName)
                                            putExtra(EXTRA_STAGED_URI, stagedUri.toString())
                                        }
                                    try {
                                        launchExternalActivity { saveDocumentLauncher.launch(intent) }
                                    } catch (_: Exception) {
                                        scope.launch(Dispatchers.Main) {
                                            Toast.makeText(context, saveFailed, Toast.LENGTH_SHORT).show()
                                        }
                                        isBusy = false
                                    }
                                }.let { true }
                            } catch (_: ArtifactExportHelper.SafPickRequired) {
                                false
                            }
                        }
                    if (savedDirectly) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.media_player_saved),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        isBusy = false
                    }
                    // SAF path: isBusy clears in the launcher callback.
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

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = modifier.fillMaxSize().testTag("artifact_preview_dialog"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (showSource) {
                    ArtifactSourceView(
                        artifact = artifact,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    ArtifactWebView(
                        artifact = artifact,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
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
                    Text(
                        text =
                            when (artifact.kind) {
                                ArtifactKind.HTML -> "HTML preview"
                                ArtifactKind.SVG -> "SVG preview"
                                ArtifactKind.MERMAID -> "Diagram preview"
                            },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp).padding(horizontal = 8.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        IconButton(
                            onClick = { showSource = !showSource },
                            modifier = Modifier.testTag("artifact_source_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Code,
                                contentDescription =
                                    if (showSource) {
                                        stringResource(R.string.artifact_show_preview)
                                    } else {
                                        stringResource(R.string.artifact_show_source)
                                    },
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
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
            }
        }
    }
}

/** Extra key carrying the staged share-cache URI into the SAF result handler. */
private const val EXTRA_STAGED_URI = "artifact_staged_uri"

/**
 * Plain scrollable source view (the code as the agent wrote it) — the
 * "show me what rendered this" toggle.
 */
@Composable
private fun ArtifactSourceView(
    artifact: ArtifactModel,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.layout.Column(
        modifier =
            modifier
                .statusBarsPadding()
                .padding(top = 56.dp, start = 16.dp, end = 16.dp, bottom = 16.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border =
                BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant,
                ),
            modifier = Modifier.fillMaxSize().testTag("artifact_source_view"),
        ) {
            Text(
                text = artifact.source,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
            )
        }
    }
}
