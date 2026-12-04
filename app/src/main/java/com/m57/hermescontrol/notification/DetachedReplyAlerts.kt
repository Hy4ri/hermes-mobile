package com.m57.hermescontrol.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.ServerStoreState
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private const val RECEIPT_INTERVAL_MS = 15_000L
private const val MAX_UNAVAILABLE_READS = 3

internal fun detachedReplyCandidates(
    settings: ServerStoreState,
    locked: Boolean,
    authGeneration: Long,
    admissions: List<ReplyAdmission>,
): List<ReplyAdmission> {
    if (!settings.notifySessionCompletions || locked || settings.selectedProfileId.isNullOrBlank()) return emptyList()
    return admissions.filter { admission ->
        val owner = admission.key.owner
        owner.activeProfileId == AuthManager.DEFAULT_PROFILE_ID &&
            owner.inMemoryAuthGeneration == authGeneration &&
            owner.connectionProfileId != settings.selectedProfileId &&
            settings.connectionProfiles.any {
                it.id == owner.connectionProfileId &&
                    it.baseUrl?.trimEnd('/') == owner.baseUrl.trimEnd('/')
            }
    }
}

internal fun startDetachedReplyAlerts(
    context: Context,
    scope: CoroutineScope,
) {
    scope.launch(Dispatchers.IO) {
        AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
        val admissions = DetachedReplyAdmissions.process
        combine(
            AuthManager.serverStore.stateFlow,
            ProfileLock.state,
            AuthManager.authGenerationFlow,
            admissions.pending,
        ) { settings, lock, generation, pending ->
            detachedReplyCandidates(settings, lock.locked, generation, pending)
        }.distinctUntilChanged()
            .collectLatest { pending ->
                val permits = Semaphore(2)
                coroutineScope {
                    pending.forEach { admission ->
                        launch { watchDetachedReply(context, admissions, admission, permits) }
                    }
                }
            }
    }
}

private suspend fun watchDetachedReply(
    context: Context,
    admissions: DetachedReplyAdmissions,
    admission: ReplyAdmission,
    permits: Semaphore,
) {
    val key = admission.key
    var unavailable = 0

    fun eligible() =
        detachedReplyCandidates(
            AuthManager.serverStore.getLatestState(),
            ProfileLock.isLocked,
            AuthManager.authGenerationFlow.value,
            listOf(admission),
        ).isNotEmpty() && NotificationManagerCompat.from(context).areNotificationsEnabled()
    while (System.nanoTime() / 1_000_000L < admission.deadlineMs && eligible()) {
        // Use the existing opt-in service in the background. Do not start a second FGS.
        if (ChatNotificationService.isAppInForeground() || ChatNotificationService.activeServiceInstance != null) {
            val receipt =
                permits.withPermit {
                    if (eligible()) readDetachedReceipt(key.owner, key.sessionId, key.admissionId) else null
                }
            if (!eligible()) return
            if (receipt == null) {
                if (++unavailable >= MAX_UNAVAILABLE_READS) break
            } else {
                unavailable = 0
                if (receipt.status == "terminal") {
                    val failure = receipt.outcome == "failed"
                    val willAlert = receipt.outcome == "completed" || failure
                    if (!willAlert) {
                        admissions.claimDetached(key, false)
                        return
                    }
                    val enrollment = AuthManager.notificationEnrollment(key.owner) ?: return
                    val result =
                        NotificationDeliveryCoordinator.process.deliver(
                            context,
                            NotificationEvent(
                                key.owner,
                                enrollment,
                                replyCompletionSourceKey(key.sessionId, key.admissionId),
                                "reply",
                                key.sessionId,
                            ),
                            isEligible = ::eligible,
                        ) { postDetachedReply(context, key, failure) }
                    if (result != DeliveryResult.UNAVAILABLE) {
                        admissions.claimDetached(
                            key,
                            result == DeliveryResult.POSTED || result == DeliveryResult.ALREADY_OBSERVED,
                        )
                        return
                    }
                }
                if (receipt.status != "queued" && receipt.status != "started") break
            }
        }
        delay(RECEIPT_INTERVAL_MS)
    }
    // A selection change is a handback, not cancellation of the server's admission.
    if (eligible()) admissions.drop(key)
}

private fun postDetachedReply(
    context: Context,
    key: ReplyAdmissionKey,
    failure: Boolean,
): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    val owner = key.owner
    ensureChatNotificationChannel(context, manager)
    val label =
        AuthManager
            .getConnectionProfiles()
            .firstOrNull { it.id == owner.connectionProfileId }
            ?.name
            ?.lineSequence()
            ?.firstOrNull()
            ?.take(80) ?: return false
    val target =
        DetachedReplyTarget(
            NotificationGatewayTarget(owner.connectionProfileId, owner.baseUrl, owner.activeProfileId),
            key.sessionId,
        )
    val contentIntent =
        PendingIntent.getActivity(
            context,
            0,
            target.notificationIntent(context),
            PendingIntent.FLAG_IMMUTABLE,
        )
    val message = if (failure) R.string.chat_reply_failed_title else R.string.notif_new_message
    val notification =
        NotificationCompat
            .Builder(context, ChatNotificationService.CHAT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(message))
            .setSubText(label)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .build()
    manager.notify(owner.persistentKey(key.admissionId), DETACHED_REPLY_NOTIFICATION_ID, notification)
    return true
}

private const val DETACHED_REPLY_NOTIFICATION_ID = 10_001

internal fun ensureChatNotificationChannel(
    context: Context,
    manager: NotificationManager,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(
            NotificationChannel(
                ChatNotificationService.CHAT_CHANNEL_ID,
                context.getString(R.string.notif_channel_chat_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notif_channel_chat_desc)
            },
        )
    }
}
