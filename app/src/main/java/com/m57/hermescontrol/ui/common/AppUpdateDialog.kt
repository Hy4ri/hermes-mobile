package com.m57.hermescontrol.ui.common

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.Dialog
import com.m57.hermescontrol.data.update.AppUpdateState
import com.m57.hermescontrol.data.update.parseReleaseNotes
import com.m57.hermescontrol.data.update.releaseTag
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.settings.components.KO_FI_URL
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
fun AppUpdateDialog(
    state: AppUpdateState,
    onDismiss: () -> Unit,
    onLater: () -> Unit = onDismiss,
    onStartUpdate: () -> Unit,
    onCancelDownload: () -> Unit,
    onNeverAskAgain: () -> Unit,
    onOpenSettings: () -> Unit,
    onCheckUpdate: () -> Unit = {},
) {
    Dialog(onDismissRequest = onDismiss) {
        AppUpdateCard(
            state = state,
            onDismiss = onDismiss,
            onLater = onLater,
            onStartUpdate = onStartUpdate,
            onCancelDownload = onCancelDownload,
            onNeverAskAgain = onNeverAskAgain,
            onOpenSettings = onOpenSettings,
            onCheckUpdate = onCheckUpdate,
        )
    }
}

@Composable
private fun AppUpdateCard(
    state: AppUpdateState,
    onDismiss: () -> Unit,
    onLater: () -> Unit = onDismiss,
    onStartUpdate: () -> Unit,
    onCancelDownload: () -> Unit,
    onNeverAskAgain: () -> Unit,
    onOpenSettings: () -> Unit,
    onCheckUpdate: () -> Unit = {},
) {
    val available = state as? AppUpdateState.UpdateAvailable
    var cachedAvailable by remember { mutableStateOf(available) }
    if (available != null) {
        cachedAvailable = available
    }
    val currentAvailable = available ?: cachedAvailable
    val tag = state.releaseTag() ?: currentAvailable?.latestTag.orEmpty()
    val sizeMb =
        currentAvailable?.let {
            val mb = it.sizeBytes / (1024 * 1024.0)
            "%.1f MB".format(mb)
        }
    val releaseNotes = currentAvailable?.releaseNotes?.trim().orEmpty()
    val parsedNotes = remember(releaseNotes) { parseReleaseNotes(releaseNotes) }
    val hasReleaseNotes = !parsedNotes.isEmpty || parsedNotes.internalChanges > 0
    val context = LocalContext.current

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.update_dialog_title, tag),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (sizeMb != null) {
                        Text(
                            text = sizeMb,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HermesTooltip(stringResource(R.string.action_dismiss)) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_dismiss),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Release notes / content preview
            if (hasReleaseNotes) {
                Text(
                    text = stringResource(R.string.update_dialog_changelog_header),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                ReleaseNotesBox(notes = parsedNotes, maxHeight = 260.dp)
                Spacer(modifier = Modifier.height(16.dp))
            }

            // Progress / Action States
            when (state) {
                AppUpdateState.Checking -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.settings_about_update_checking),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                is AppUpdateState.UpToDate -> {
                    Text(
                        text = stringResource(R.string.settings_about_update_uptodate, state.latestTag),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is AppUpdateState.Downloading -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val progressPercent = (state.progress * 100).toInt()
                            Text(
                                text =
                                    stringResource(
                                        R.string.settings_about_update_downloading,
                                        progressPercent,
                                    ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (currentAvailable != null && currentAvailable.sizeBytes > 0) {
                                val downloadedMb = (state.progress * currentAvailable.sizeBytes) / (1024 * 1024.0)
                                val totalMb = currentAvailable.sizeBytes / (1024 * 1024.0)
                                Text(
                                    text = "%.1f / %.1f MB".format(downloadedMb, totalMb),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        if (state.progress > 0f) {
                            LinearProgressIndicator(
                                progress = { state.progress },
                                modifier =
                                    Modifier
                                        .fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier =
                                    Modifier
                                        .fillMaxWidth(),
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onCancelDownload,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KO_FI_URL)))
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                            )
                            Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                            Text(stringResource(R.string.nav_drawer_support))
                        }
                    }
                }

                is AppUpdateState.Installing -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.settings_about_update_installing, tag),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            modifier =
                                Modifier
                                    .fillMaxWidth(),
                        )
                    }
                }

                is AppUpdateState.NeedsUnknownSourcesPermission -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.settings_about_update_allow_sources),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = onOpenSettings,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.settings_about_update_open_settings))
                        }
                    }
                }

                is AppUpdateState.Error -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = if (state.isCheckError) onCheckUpdate else onStartUpdate,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.settings_about_update_retry))
                        }
                    }
                }

                is AppUpdateState.UpdateAvailable -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onStartUpdate,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.update_dialog_action_install))
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TextButton(onClick = onLater) {
                                Text(stringResource(R.string.update_dialog_action_later))
                            }
                            TextButton(onClick = onNeverAskAgain) {
                                Text(
                                    text = stringResource(R.string.update_dialog_action_skip),
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                        }
                    }
                }

                AppUpdateState.Idle -> {
                    Button(onClick = onCheckUpdate, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_about_update_check))
                    }
                }
            }
        }
    }
}

@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow Arabic large text", widthDp = 320, fontScale = 1.5f, locale = "ar")
@Composable
private fun AppUpdateCardPreview() {
    val rtl = LocalConfiguration.current.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        HermesControlTheme {
            AppUpdateCard(
                state =
                    AppUpdateState.UpdateAvailable(
                        latestTag = "v3.4.0",
                        apkUrl = "https://github.com/o/r/releases/download/v3.4.0/app.apk",
                        sizeBytes = 24L * 1024 * 1024,
                        releaseNotes =
                            """
                            ## What's Changed
                            * feat(icon): recolor launcher icon to the Default theme by @Hy4ri in https://github.com/o/r/pull/1827
                            * fix(chat): seal reasoning-only segment at tool.start by @Hy4ri in https://github.com/o/r/pull/1833
                            * fix(chat): retire stale typing tail on idle reconciliation by @Erfan817 in https://github.com/o/r/pull/1834
                            * fix(chat): switch models via session.mutate and drop the /model bubble by @trigor74 in https://github.com/o/r/pull/1840
                            * chore: update gateway contract snapshot by @Hy4ri in https://github.com/o/r/pull/1843

                            **Full Changelog**: https://github.com/o/r/compare/v3.3.0...v3.4.0
                            """.trimIndent(),
                    ),
                onDismiss = {},
                onStartUpdate = {},
                onCancelDownload = {},
                onNeverAskAgain = {},
                onOpenSettings = {},
            )
        }
    }
}
