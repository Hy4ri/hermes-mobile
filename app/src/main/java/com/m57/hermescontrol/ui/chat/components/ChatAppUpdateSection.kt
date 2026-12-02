package com.m57.hermescontrol.ui.chat.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.data.update.AppUpdateCache
import com.m57.hermescontrol.data.update.AppUpdateState
import com.m57.hermescontrol.data.update.PlayTestingNoticeStore
import com.m57.hermescontrol.data.update.UpdateNoticeManager
import com.m57.hermescontrol.data.update.releaseTag
import com.m57.hermescontrol.ui.common.AppUpdateDialog
import com.m57.hermescontrol.ui.common.PlayTestingNoticeBanner
import com.m57.hermescontrol.ui.common.UpdateNoticeBanner
import com.m57.hermescontrol.ui.settings.AppUpdateViewModel

@Composable
fun ChatAppUpdateSection() {
    if (BuildConfig.PLAY_DISTRIBUTION) return

    val updateNotice by AppUpdateCache.state.collectAsStateWithLifecycle()
    val appUpdateViewModel: AppUpdateViewModel =
        viewModel {
            val app =
                this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    ?: error("Application not available")
            AppUpdateViewModel(app)
        }
    val appUpdateState by appUpdateViewModel.state.collectAsStateWithLifecycle()
    val currentAppUpdateState by rememberUpdatedState(appUpdateState)

    val updateLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(updateLifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (currentAppUpdateState is AppUpdateState.NeedsUnknownSourcesPermission) {
                        appUpdateViewModel.resumeInstallAfterPermission()
                    } else {
                        appUpdateViewModel.reconcileInstallerReturn()
                    }
                }
            }
        updateLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            updateLifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val context = LocalContext.current
    var testingNoticeDismissed by remember(context) {
        mutableStateOf(PlayTestingNoticeStore.isDismissed(context))
    }
    val noticeTag = if (UpdateNoticeManager.enabled) UpdateNoticeManager.noticeTag() else null
    if (noticeTag != null) {
        UpdateNoticeBanner(
            latestTag = noticeTag,
            onUpdate = { AppUpdateCache.showDialog() },
            onDismiss = { AppUpdateCache.dismiss(noticeTag) },
        )
    } else if (
        PlayTestingNoticeStore.shouldShow(
            isPlayDistribution = BuildConfig.PLAY_DISTRIBUTION,
            isDismissed = testingNoticeDismissed,
            hasUpdateNotice = false,
        )
    ) {
        PlayTestingNoticeBanner(
            onJoin = { launchExternalUrl(context, PlayTestingNoticeStore.SIGNUP_URL) },
            onDismiss = {
                PlayTestingNoticeStore.dismiss(context)
                testingNoticeDismissed = true
            },
        )
    }

    if (AppUpdateCache.isDialogVisible) {
        val dialogState =
            if (appUpdateState !is AppUpdateState.Idle) {
                appUpdateState
            } else {
                updateNotice
            }
        AppUpdateDialog(
            state = dialogState,
            onDismiss = { AppUpdateCache.hideDialog() },
            onLater = {
                dialogState.releaseTag()?.let(AppUpdateCache::dismiss)
                AppUpdateCache.hideDialog()
            },
            onStartUpdate = { appUpdateViewModel.startUpdate() },
            onCancelDownload = { appUpdateViewModel.cancelDownload() },
            onNeverAskAgain = { appUpdateViewModel.dismissCurrentUpdate() },
            onOpenSettings = {
                launchUnknownAppSourcesSettings(context)
            },
            onCheckUpdate = { appUpdateViewModel.checkForUpdate() },
        )
    }
}

private fun launchExternalUrl(
    context: Context,
    url: String,
) {
    val intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        // Ignore if no browser is installed.
    }
}

private fun launchUnknownAppSourcesSettings(context: Context) {
    val intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        context.startActivity(
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }
}
