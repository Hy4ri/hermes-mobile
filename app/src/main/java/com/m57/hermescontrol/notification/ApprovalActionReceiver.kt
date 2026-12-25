package com.m57.hermescontrol.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.m57.hermescontrol.applock.AppLockStore
import com.m57.hermescontrol.data.local.AuthManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles the Approve once / Deny notification actions. Not exported; reached
 * only through immutable explicit PendingIntents that name one request.
 */
class ApprovalActionReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ACTION_TOKEN = "extra_action_token"
        const val EXTRA_REQUEST_KEY = "extra_request_key"
        const val EXTRA_CHOICE = "extra_choice"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val token = intent.getStringExtra(EXTRA_ACTION_TOKEN) ?: return
        val (key, choice) = RequestNoticeCoordinator.resolveActionToken(token) ?: return
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                val owner = AuthManager.currentDataScope() ?: return@launch
                val enrollment = AuthManager.notificationEnrollment(owner) ?: return@launch
                val scopeId = replyNotificationScopeId(owner)
                val notice = RequestNoticeCoordinator.notices.find(key)?.first
                val outcome =
                    ApprovalActionHandler.handle(
                        key = key,
                        choice = choice,
                        currentScopeId = scopeId,
                        appLocked = AppLockStore.blocksNotificationReplies(app),
                        transport = HermesApprovalTransport(owner),
                    )
                if (AuthManager.currentDataScope() == owner &&
                    AuthManager.notificationEnrollment(
                        owner,
                    ) == enrollment &&
                    outcome != ApprovalActionOutcome.SCOPE_CHANGED &&
                    !ChatNotificationService.isAppInForeground()
                ) {
                    RequestNotifications.postOutcome(app, key, notice, choice, outcome, enrollment)
                } else {
                    RequestNotifications.cancel(app, key)
                }
            } catch (e: Exception) {
                android.util.Log.e("ApprovalAction", "Failed to process approval action", e)
            } finally {
                pending.finish()
            }
        }
    }
}
