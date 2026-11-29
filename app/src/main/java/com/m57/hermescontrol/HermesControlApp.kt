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
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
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
import com.m57.hermescontrol.data.tunnel.SshTunnelController
import com.m57.hermescontrol.notification.TurnCorrelationTracker
import com.m57.hermescontrol.notification.startDetachedReplyAlerts
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.share.SHARE_INBOX_DIRECTORY
import com.m57.hermescontrol.shortcuts.LauncherShortcuts
import com.m57.hermescontrol.ui.analytics.AnalyticsPreloader
import com.m57.hermescontrol.ui.chat.cleanStalePastedImages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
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
        }
        ServerTrust.initialize(this)
        ServerCaRestrictions.initialize(this)
        ClientCertificates.initialize(this)
        SshTunnelController.initialize(this)
        // #1643: load the profile lock before AuthManager so restored selections respect it.
        ProfileLock.init(this)
        AuthManager.init(this)
        AgentDisplayName.init(this)
        ComposerDraftStore.get(this)
        LauncherShortcuts.initialize(this, appScope)
        NetworkMonitor.init(this)
        SessionListCacheStore.init(this)
        // Issue #1642: "finished, not opened yet" marks for History.
        SessionAttentionStore.init(this)
        SessionAttentionTracker.start(appScope)
        // Reply-notification turn boundaries survive process death (armed before
        // each mobile prompt, consumed by the matching completion).
        TurnCorrelationTracker.attach(this)
        startDetachedReplyAlerts(this, appScope)
        appScope.launch {
            AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
            // Issue #537 follow-up (A): preload analytics in the background after launch
            // so the tab renders instantly when opened (the usage endpoint is slow on a
            // cold backend). Fire-and-forget; never blocks UI startup.
            AnalyticsPreloader.preload(this@HermesControlApp)
        }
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
