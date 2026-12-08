package com.m57.hermescontrol.notification.push

import android.util.Log
import com.m57.hermescontrol.data.local.AuthManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * Non-exported UnifiedPush [PushService] receiving endpoint updates and encrypted
 * `hermes-mobile-app-connector` notifications without any Google Play Services dependency.
 */
class HermesUnifiedPushService : PushService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewEndpoint(
        endpoint: PushEndpoint,
        instance: String,
    ) {
        val appContext = applicationContext
        serviceScope.launch {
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
        serviceScope.launch {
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

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun awaitAuthReady() {
        if (AuthManager.initializationState.value != AuthManager.InitializationState.Ready) {
            AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
        }
    }

    private companion object {
        const val TAG = "HermesUnifiedPush"
    }
}
