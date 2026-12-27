package com.m57.hermescontrol.notification.push

import android.content.Context
import android.os.PowerManager
import android.util.Log
import com.m57.hermescontrol.data.local.AuthManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * Non-exported UnifiedPush [PushService] receiving endpoint updates and encrypted
 * `hermes-mobile-app-connector` notifications without any Google Play Services dependency.
 *
 * `org.unifiedpush.android:connector` unbinds [PushService] on a 5-second timer, so
 * work is dispatched onto an app-scoped coroutine guarded by a bounded partial WakeLock
 * rather than a service-bound scope that [onDestroy] would cancel mid-flight.
 */
class HermesUnifiedPushService : PushService() {
    override fun onNewEndpoint(
        endpoint: PushEndpoint,
        instance: String,
    ) {
        val appContext = applicationContext
        dispatchWork(appContext, "new-endpoint") {
            awaitAuthReady()
            ConnectorPushManager.onUnifiedPushEndpoint(appContext, instance, endpoint.url)
        }
    }

    override fun onMessage(
        message: PushMessage,
        instance: String,
    ) {
        val appContext = applicationContext
        val bytes = message.content
        dispatchWork(appContext, "message") {
            awaitAuthReady()
            val outcome = ConnectorPushManager.deliveryHandler.handleIncoming(appContext, instance, bytes)
            Log.d(TAG, "Connector push handled: outcome=$outcome")
        }
    }

    override fun onRegistrationFailed(
        reason: FailedReason,
        instance: String,
    ) {
        ConnectorPushManager.onUnifiedPushFailed(reason, instance)
    }

    override fun onUnregistered(instance: String) {
        ConnectorPushManager.onUnifiedPushUnregistered(applicationContext, instance)
    }

    internal companion object {
        private const val TAG = "HermesUnifiedPush"
        private const val WAKELOCK_TIMEOUT_MS = 15_000L
        private const val WAKELOCK_TAG = "hermes:unifiedpush"

        internal var workScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        internal fun dispatchWork(
            context: Context,
            label: String,
            block: suspend () -> Unit,
        ) {
            val wakeLock = acquireWakeLock(context)
            workScope.launch {
                try {
                    block()
                } catch (e: Exception) {
                    Log.w(TAG, "UnifiedPush $label work failed: ${e.javaClass.simpleName}")
                } finally {
                    releaseWakeLock(wakeLock)
                }
            }
        }

        private fun acquireWakeLock(context: Context): PowerManager.WakeLock? =
            runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@runCatching null
                pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
                    setReferenceCounted(false)
                    acquire(WAKELOCK_TIMEOUT_MS)
                }
            }.getOrNull()

        private fun releaseWakeLock(wakeLock: PowerManager.WakeLock?) {
            runCatching {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
            }
        }

        private suspend fun awaitAuthReady() {
            if (AuthManager.initializationState.value != AuthManager.InitializationState.Ready) {
                AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
            }
        }
    }
}
