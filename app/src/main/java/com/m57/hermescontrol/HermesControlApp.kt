package com.m57.hermescontrol

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.m57.hermescontrol.assistant.SCREEN_CAPTURE_DIRECTORY
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.BotLocalAvatarStore
import com.m57.hermescontrol.data.local.ComposerDraftStore
import com.m57.hermescontrol.data.local.SessionListCacheStore
import com.m57.hermescontrol.data.remote.CertificateImageInterceptor
import com.m57.hermescontrol.data.remote.ClientCertificates
import com.m57.hermescontrol.data.remote.MediaDataSourceProvider
import com.m57.hermescontrol.data.remote.NetworkMonitor
import com.m57.hermescontrol.data.remote.ServerCaRestrictions
import com.m57.hermescontrol.data.remote.ServerTrust
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.session.SessionAttentionTracker
import com.m57.hermescontrol.data.session.SessionMetaCache
import com.m57.hermescontrol.data.tunnel.SshTunnelController
import com.m57.hermescontrol.notification.NotificationChannels
import com.m57.hermescontrol.notification.NotificationEnrollmentCleanup
import com.m57.hermescontrol.notification.ReplyNotificationActions
import com.m57.hermescontrol.notification.TurnCorrelationTracker
import com.m57.hermescontrol.notification.push.ConnectorPushManager
import com.m57.hermescontrol.notification.startCronBackgroundAlerts
import com.m57.hermescontrol.notification.startDetachedReplyAlerts
import com.m57.hermescontrol.plugins.PluginHostRuntime
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.share.SHARE_INBOX_DIRECTORY
import com.m57.hermescontrol.shortcuts.LauncherShortcuts
import com.m57.hermescontrol.ui.chat.cleanStalePastedImages
import com.m57.hermescontrol.widget.AnalyticsWidgetLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HermesControlApp :
    Application(),
    SingletonImageLoader.Factory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val startupTimeMs = System.currentTimeMillis()
        appScope.launch(Dispatchers.IO) {
            cleanStalePastedImages(cacheDir, startupTimeMs)
            cleanStalePastedImages(cacheDir, startupTimeMs, SHARE_INBOX_DIRECTORY)
            cleanStalePastedImages(cacheDir, startupTimeMs, SCREEN_CAPTURE_DIRECTORY)
        }
        ServerTrust.initialize(this)
        ServerCaRestrictions.initialize(this)
        ClientCertificates.initialize(this)
        SshTunnelController.initialize(this)
        // #1643: load the profile lock before AuthManager so restored selections respect it.
        ProfileLock.init(this)
        AuthManager.init(this)
        AgentDisplayName.init(this)
        BotLocalAvatarStore.init(this)
        ComposerDraftStore.get(this)
        LauncherShortcuts.initialize(this, appScope)
        AnalyticsWidgetLifecycle.initialize(this, appScope)
        NetworkMonitor.init(this)
        SessionListCacheStore.init(this)
        SessionMetaCache.init(this)
        // Issue #1642: "finished, not opened yet" marks for History.
        SessionAttentionStore.init(this)
        SessionAttentionTracker.start(appScope)
        // Ensure all 5 Android notification channels exist before any transport posts.
        NotificationChannels.ensureAll(this)
        // Reply-notification turn boundaries and action bindings survive process death.
        TurnCorrelationTracker.attach(this)
        ReplyNotificationActions.process.attach(this)
        NotificationEnrollmentCleanup.start(this, appScope)
        ConnectorPushManager.warmRegisteredEndpoints(this, appScope)
        startDetachedReplyAlerts(this, appScope)
        startCronBackgroundAlerts(this, appScope)
        PluginHostRuntime.initialize(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader
            .Builder(context)
            .components {
                add(CertificateImageInterceptor())
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { MediaDataSourceProvider.mediaOkHttpClient },
                    ),
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }.crossfade(true)
            .build()
}
